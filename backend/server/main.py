"""稿件上传、在线编辑、规则与 AI 核验、审核链流转与签发下载服务。"""

from __future__ import annotations

import difflib
import inspect
import re
import secrets
import sys
import threading
import time
from contextlib import asynccontextmanager
from pathlib import Path
from typing import Annotated, Any, Optional

from docx import Document
from fastapi import FastAPI, File, Form, Header, HTTPException, Query, Request, UploadFile
from fastapi.exception_handlers import request_validation_exception_handler
from fastapi.exceptions import RequestValidationError
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import FileResponse, JSONResponse
from pydantic import BaseModel, Field

BACKEND_ROOT = Path(__file__).resolve().parents[1]
if str(BACKEND_ROOT) not in sys.path:
    sys.path.insert(0, str(BACKEND_ROOT))

from ai import ai_review, rules, verification  # noqa: E402
from ai.ai_review import read_docx_paragraphs, read_material_text, review_docx_files  # noqa: E402

from . import config, contacts_api, seed, workflow  # noqa: E402
from .lexicon import LexiconStore  # noqa: E402
from .manuscript_docx import edit_docx  # noqa: E402
from .store import ArticleStore, NotFound, docx_metrics, now_iso, safe_filename  # noqa: E402

MAX_FILE_BYTES = 20 * 1024 * 1024
DISCLAIMER = (
    "AI 预检只是贯穿各级的辅助证据层：它不签字、不改变稿件状态。"
    "上传了参考材料时会给出可定位的出处，没上传时只标注疑点；"
    "每条批注都需由审核人逐条核对后再决定采纳与否。"
)

store = ArticleStore(config.data_dir(), config.mysql_url())
_lexicon_stores: dict[Path, LexiconStore] = {}
_auto_seeded_roots: set[Path] = set()
_jobs: dict[str, dict[str, Any]] = {}
_jobs_lock = threading.Lock()


def _lexicon_store() -> LexiconStore:
    root = store.root
    instance = _lexicon_stores.get(root)
    if instance is None:
        instance = LexiconStore(root)
        _lexicon_stores[root] = instance
    return instance


def _ensure_auto_seed() -> None:
    if not config.auto_seed():
        return
    root = store.root
    if root in _auto_seeded_roots:
        return
    with store.lock:
        if root in _auto_seeded_roots:
            return
        if not store.list_all():
            seed.seed_demo_data(store, _lexicon_store(), archive_existing=False)
        _auto_seeded_roots.add(root)


@asynccontextmanager
async def _lifespan(_app: FastAPI):
    _ensure_auto_seed()
    yield


app = FastAPI(
    title="AI 新闻稿审稿工作台 · 后端",
    version="2.0.0",
    description="上传与在线编辑稿件、词库规则与 AI 异步核验、动态审核链流转和签发下载。",
    lifespan=_lifespan,
)
app.include_router(contacts_api.router)
app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_methods=["*"],
    allow_headers=["*"],
)


@app.exception_handler(RequestValidationError)
async def validation_error(request: Request, exc: RequestValidationError):
    if request.url.path.rstrip("/") in ("/api/session", "/api/contacts"):
        # These request bodies can contain credentials, including in union validation errors.
        return JSONResponse(status_code=422, content={
            "detail": [{key: error[key] for key in ("loc", "msg", "type")} for error in exc.errors()],
        })
    return await request_validation_exception_handler(request, exc)


# ------------------------------------------------------------------ 请求模型


class CreateTextManuscriptRequest(BaseModel):
    title: str = Field(default="", max_length=200)
    paragraphs: list[str]


class UpdateContentRequest(BaseModel):
    title: str | None = Field(default=None, max_length=200)
    paragraphs: list[str]
    base_version: int = Field(ge=1)
    note: str | None = Field(default=None, max_length=500)


class DispositionRequest(BaseModel):
    state: str = Field(max_length=32)
    note: str = Field(default="", max_length=1000)
    add_to_whitelist: bool = False


class LexiconCreateRequest(BaseModel):
    word: str = Field(max_length=100)
    suggestion: str = Field(default="", max_length=300)
    replacement: str | None = Field(default=None, max_length=200)
    note: str = Field(default="", max_length=500)
    category: str = Field(max_length=32)
    level: str = Field(default="MEDIUM", max_length=16)
    enabled: bool = True


class LexiconUpdateRequest(BaseModel):
    word: str | None = Field(default=None, max_length=100)
    suggestion: str | None = Field(default=None, max_length=300)
    replacement: str | None = Field(default=None, max_length=200)
    note: str | None = Field(default=None, max_length=500)
    category: str | None = Field(default=None, max_length=32)
    level: str | None = Field(default=None, max_length=16)
    enabled: bool | None = None


# ------------------------------------------------------------------ 工具


def build_client() -> Any:
    """按环境变量建 DeepSeek 客户端，交给 ai_review 用。"""
    api_key = config.api_key()
    if not api_key:
        raise HTTPException(
            status_code=503,
            detail="后端没有配置 DEEPSEEK_API_KEY：在 backend/.env 里写上，或设成环境变量后重启服务。",
        )
    from openai import OpenAI

    try:
        return OpenAI(api_key=api_key, base_url=config.base_url(), timeout=config.timeout())
    except ImportError as exc:
        if "socksio" in str(exc).lower():
            import httpx

            return OpenAI(
                api_key=api_key,
                base_url=config.base_url(),
                timeout=config.timeout(),
                http_client=httpx.Client(trust_env=False, timeout=config.timeout()),
            )
        raise


def _read_upload(upload: UploadFile) -> bytes:
    blob = upload.file.read(MAX_FILE_BYTES + 1)
    upload.file.close()
    label = upload.filename or "未命名文件"
    if not blob:
        raise HTTPException(status_code=400, detail=f"上传的文件是空的：{label}")
    if len(blob) > MAX_FILE_BYTES:
        raise HTTPException(
            status_code=413,
            detail=f"文件超过 {MAX_FILE_BYTES // 1024 // 1024} MB 上限：{label}",
        )
    return blob


def _clean_paragraphs(paragraphs: list[str]) -> list[str]:
    cleaned = [text.strip() for text in paragraphs if isinstance(text, str) and text.strip()]
    if not cleaned:
        raise HTTPException(status_code=422, detail="正文是空的，先写点内容")
    return cleaned


def _load_or_404(article_id: str, role: str | None) -> dict[str, Any]:
    try:
        record = store.load(article_id)
        workflow.ensure_read(record, role)
        return record
    except NotFound as exc:
        raise HTTPException(status_code=404, detail=str(exc)) from exc


def _version_or_404(record: dict[str, Any], version: int, role: str | None) -> dict[str, Any]:
    try:
        entry = store.version_record(record, version)
    except NotFound as exc:
        raise HTTPException(status_code=404, detail=str(exc)) from exc
    if not workflow.is_version_visible(record, entry, role):
        raise HTTPException(status_code=404, detail="该修订尚未送审或不存在")
    return entry


def _enrich_version(record: dict[str, Any], item: dict[str, Any], numbers: dict[int, int]) -> dict[str, Any]:
    version = int(item["version"])
    submitted_no = numbers.get(version)
    owner = record.get("owner")
    author_role = item.get("author_role") or owner
    author = item.get("author") or workflow.account_name(author_role)
    sealed = workflow.is_sealed(record, item)
    excerpt = item.get("excerpt")
    word_count = item.get("word_count")
    if excerpt is None or word_count is None:
        try:
            computed_excerpt, computed_wc = docx_metrics(store.manuscript_path(record["article_id"], version))
        except NotFound:
            computed_excerpt, computed_wc = "", 0
        if excerpt is None:
            excerpt = computed_excerpt
        if word_count is None:
            word_count = computed_wc

    if submitted_no is not None:
        label = f"第 {submitted_no} 版"
    elif author_role != owner and author:
        label = f"{author}修订"
    else:
        label = "草稿"

    return {
        **item,
        "submitted_no": submitted_no,
        "label": label,
        "author_role": author_role,
        "author": author,
        "sealed": sealed,
        "word_count": int(word_count),
        "excerpt": excerpt,
        "edited_at": item.get("edited_at") or item.get("created_at"),
    }


def _manuscript_view(record: dict[str, Any], role: str | None) -> dict[str, Any]:
    numbers = workflow.submitted_version_numbers(record)
    versions = [
        _enrich_version(record, item, numbers)
        for item in record["versions"]
        if workflow.is_version_visible(record, item, role)
    ]
    current = versions[-1]
    return {
        "title": current.get("title") or record["title"],
        "versions": versions,
        "latest_version": current["version"],
        "is_current_draft": current["submitted_no"] is None,
        "latest_submitted_version_no": max(numbers.values(), default=None),
    }


def _check_matches_body(check: dict[str, Any], paragraphs: dict[str, str]) -> bool:
    saved_paragraphs = check.get("paragraphs")
    if isinstance(saved_paragraphs, dict):
        return saved_paragraphs == paragraphs
    return check.get("content_sha") == seed.content_sha(paragraphs)


def _enrich_issues_and_summary(
    record: dict[str, Any],
    entry: dict[str, Any],
    paragraphs: dict[str, str],
    preserved: dict[str, Any] | None,
) -> tuple[list[dict[str, Any]], dict[str, Any] | None]:
    """每次返回详情时对问题清单重新定位锚点，并补齐人工处置状态与统计摘要。"""
    if preserved is None:
        return [], None

    dispositions = record.get("dispositions") or {}
    enriched: list[dict[str, Any]] = []
    for raw in preserved.get("issues", []):
        if not isinstance(raw, dict):
            continue
        item = dict(raw)
        pid = item.get("paragraph_id") or ""
        quote = item.get("quote") or ""
        if quote and pid in paragraphs and (pos := paragraphs[pid].find(quote)) >= 0:
            item["char_start"] = pos
            item["char_end"] = pos + len(quote)
            item["anchor_state"] = "OK"
        else:
            found_pid = None
            found_pos = -1
            if quote:
                for other_pid, other_text in paragraphs.items():
                    idx = other_text.find(quote)
                    if idx >= 0:
                        found_pid = other_pid
                        found_pos = idx
                        break
            if found_pid is not None:
                item["paragraph_id"] = found_pid
                item["char_start"] = found_pos
                item["char_end"] = found_pos + len(quote)
                item["anchor_state"] = "MOVED"
            else:
                item["char_start"] = -1
                item["char_end"] = -1
                item["anchor_state"] = "LOST"

        issue_id = item.get("issue_id") or ""
        item["disposition"] = dispositions.get(issue_id)
        item.setdefault("replacement", None)
        item["source"] = item.get("source") or "AI"
        status = item.get("status") or "NEEDS_HUMAN"
        item["risk"] = item.get("risk") or verification.derive_risk(status)
        item["round"] = int(item.get("round") or 1)
        enriched.append(item)

    open_issues = [
        item for item in enriched
        if item["anchor_state"] != "LOST"
        and (item.get("disposition") or {}).get("state") not in ("CONFIRMED", "IGNORED", "FIXED")
    ]
    by_category: dict[str, int] = {}
    for item in enriched:
        cat = item.get("category") or "OTHER"
        by_category[cat] = by_category.get(cat, 0) + 1

    stale = not _check_matches_body(preserved, paragraphs)
    summary = {
        "rounds": int(preserved.get("check_round") or entry.get("check_rounds") or 1),
        "last_checked_at": preserved.get("checked_at") or entry.get("last_checked_at"),
        "total": len(enriched),
        "open": len(open_issues),
        "high": sum(1 for item in open_issues if item.get("risk") == "HIGH"),
        "medium": sum(1 for item in open_issues if item.get("risk") == "MEDIUM"),
        "low": sum(1 for item in open_issues if item.get("risk") == "LOW"),
        "by_category": by_category,
        "stale": stale,
        "model": preserved.get("model") or "",
        "degraded": bool(preserved.get("degraded", False)),
        "ai_error": preserved.get("ai_error"),
    }
    return enriched, summary


def _file_entry(entry: dict[str, Any], role: str | None) -> dict[str, Any]:
    """列表页给足卡片展示所需字段，避免进详情前二次请求。"""
    view = _manuscript_view(entry, role)
    current = view["versions"][-1]
    version = view["latest_version"]
    preserved = store.load_check(entry["article_id"], version)
    issue_open = 0
    issue_high = 0
    if preserved is not None:
        try:
            paragraphs = read_docx_paragraphs(store.manuscript_path(entry["article_id"], version))
            _, summary = _enrich_issues_and_summary(entry, current, paragraphs, preserved)
            if summary:
                issue_open = summary["open"]
                issue_high = summary["high"]
        except Exception:  # noqa: BLE001
            pass

    return {
        "article_id": entry["article_id"],
        "title": view["title"],
        "created_at": entry["created_at"],
        "updated_at": entry.get("updated_at"),
        "latest_version": version,
        "is_current_draft": view["is_current_draft"],
        "latest_submitted_version_no": view["latest_submitted_version_no"],
        "version_count": len(view["versions"]),
        "status": entry.get("status", "DRAFT"),
        "current_step": entry.get("current_step"),
        "channel": entry.get("channel"),
        "signed_version": entry.get("signed_version"),
        "handler": workflow.handler_of(entry),
        "chain_summary": workflow.chain_summary(entry),
        "can_delete": entry.get("status", "DRAFT") == "DRAFT" and role == entry.get("owner"),
        # v2 列表增强字段
        "excerpt": current.get("excerpt", ""),
        "word_count": current.get("word_count", 0),
        "owner_name": workflow.account_name(entry.get("owner")),
        "checked": bool(current.get("checked") or preserved is not None),
        "issue_open": issue_open,
        "issue_high": issue_high,
        "chain": workflow.chain_members(entry),
        "allowed_actions": workflow.allowed_actions(entry, role),
    }


def _created_payload(record: dict[str, Any], version: int) -> dict[str, Any]:
    entry = store.version_record(record, version)
    article_id = record["article_id"]
    return {
        "article_id": article_id,
        "version": version,
        "title": record["title"],
        "created_at": entry.get("created_at", record["created_at"]),
        "manuscript": {
            "name": entry["manuscript"]["name"],
            "size": entry["manuscript"]["size"],
        },
        # 参考材料保留原文件名：前端可以直接显示「这条证据来自签到汇总.docx」
        "materials": [{"name": item["name"], "size": item["size"]} for item in entry["materials"]],
        "check_url": f"/api/manuscripts/{article_id}/versions/{version}/check",
    }


def _validate_docx(article_id: str, version: int) -> None:
    """上传时就把 Word 解析一遍：解析不了的文件当场退回，别等到 AI 检查才爆。"""
    read_docx_paragraphs(store.manuscript_path(article_id, version))
    for path in store.material_paths(article_id, version):
        read_material_text(path)


def _reject_bad_docx(exc: Exception) -> HTTPException:
    """非 .docx 的文件在 python-docx 里抛的是 PackageNotFoundError，一并兜成 400。"""
    return HTTPException(
        status_code=400,
        detail=f"文件无法解析（{type(exc).__name__}）：{exc}",
    )


def _issue_key(issue: dict[str, Any]) -> tuple[Any, ...]:
    """判定"是不是同一条问题"的键：同一段、同一原句、同一核验类别即视为同一条。"""
    return (issue.get("paragraph_id"), issue.get("quote"), issue.get("category"))


def _apply_content_edit(
    record: dict[str, Any],
    role: str | None,
    clean_paragraphs: list[str],
    *,
    title: str | None = None,
    note: str | None = None,
) -> int:
    """正文编辑落盘核心逻辑：同作者未封存则就地覆写，否则新建版本并结转核验数据。"""
    article_id = record["article_id"]
    latest_v = store.latest_version(record)
    latest_entry = store.version_record(record, latest_v)
    latest_author_role = latest_entry.get("author_role") or record.get("owner")
    sealed = workflow.is_sealed(record, latest_entry)
    blob = edit_docx(store.manuscript_path(article_id, latest_v), clean_paragraphs)
    actor_name = workflow.account_name(role)

    if latest_author_role == role and not sealed:
        store.overwrite_version_manuscript(
            article_id,
            latest_v,
            blob,
            title=title,
            author_role=role,
            author=actor_name,
        )
        return latest_v

    manuscript_name = latest_entry["manuscript"]["name"]
    is_reviewer_edit = role != record.get("owner")
    resolved_note = (note or "").strip() or ("审稿修改" if is_reviewer_edit else "修改稿")
    updated = store.add_version(
        article_id,
        manuscript_name,
        blob,
        materials=None,
        note=resolved_note,
        title=title,
        author_role=role,
        author=actor_name,
        sealed=False,
    )
    new_v = store.latest_version(updated)
    store.carry_check(article_id, latest_v, new_v)
    if is_reviewer_edit and role is not None:
        reloaded = store.load(article_id)
        reloaded.setdefault("activity", []).append({
            "action": "REVIEW_EDIT",
            "role": role,
            "actor": actor_name or workflow._actor_name(role),
            "at": now_iso(),
            "version": new_v,
            "note": resolved_note,
            "paragraph_id": None,
            "quote": None,
        })
        reloaded["updated_at"] = now_iso()
        store.save_record(reloaded)
    return new_v


def _load_prior_issues(target_store: ArticleStore, article_id: str, version: int) -> tuple[list[dict[str, Any]], int]:
    """读取该版本已有的核验问题清单与下一轮次号（避免多轮叠加重复）。"""
    existing = target_store.load_check(article_id, version)
    previous_rounds = target_store.load_check_history(article_id, version)
    latest = previous_rounds[-1] if previous_rounds else existing
    if not latest:
        return [], 1
    last_round = int(latest.get("check_round") or len(previous_rounds) or 1)
    return list(latest.get("issues", [])), last_round + 1


def _merge_issues(
    prior_issues: list[dict[str, Any]],
    rule_issues: list[dict[str, Any]],
    ai_issues: list[dict[str, Any]],
    round_no: int,
) -> list[dict[str, Any]]:
    """按「只增不减不改」合并旧问题与两路新发现，规则 R / AI A 分别编号。

    同步与异步检查共用这一份逻辑，保证两边的 issue_id 规则与去重口径完全一致。
    """
    seen = {_issue_key(item) for item in prior_issues}
    used_ids = {item.get("issue_id") for item in prior_issues}
    merged = list(prior_issues)

    def _next_id(prefix: str, seq: int) -> tuple[str, int]:
        while f"{prefix}{round_no}-{seq:02d}" in used_ids:
            seq += 1
        iid = f"{prefix}{round_no}-{seq:02d}"
        used_ids.add(iid)
        return iid, seq + 1

    r_seq = 1
    for item in rule_issues:
        key = _issue_key(item)
        if key in seen:
            continue
        seen.add(key)
        iid, r_seq = _next_id("R", r_seq)
        merged.append({**item, "issue_id": iid, "round": round_no})

    a_seq = 1
    for item in ai_issues:
        key = _issue_key(item)
        if key in seen:
            continue
        seen.add(key)
        iid, a_seq = _next_id("A", a_seq)
        merged.append({**item, "issue_id": iid, "round": round_no})

    return merged


def _run_check(article_id: str, version: int, role: str | None) -> dict[str, Any]:
    with store.lock:
        record = _load_or_404(article_id, role)
        entry = _version_or_404(record, version, role)
        if record.get("owner") and version != _manuscript_view(record, role)["latest_version"]:
            raise HTTPException(409, "请检查当前稿件版本，历史批注可直接查询")
        if record.get("status") == "SIGNED":
            raise HTTPException(409, "已签发版本已锁定")
        manuscript_path = store.manuscript_path(article_id, version)
        material_paths = store.material_paths(article_id, version)
        paragraphs = read_docx_paragraphs(manuscript_path)
    previous_return = next(
        (event for event in reversed(record.get("timeline", []))
         if event["action"] == "RETURN" and event["version"] < version),
        None,
    )
    lexicon_store = _lexicon_store()
    lexicon_entries = lexicon_store.enabled_entries()
    unit_feedback = lexicon_store.select_few_shot_feedback(limit=5)
    client = build_client()

    started = time.perf_counter()
    try:
        result = _invoke_review(
            review_docx_files, client, manuscript_path, material_paths, paragraphs,
            previous_return["note"] if previous_return else None,
            unit_feedback=unit_feedback,
        )
    except ValueError as exc:
        # ai_review 的严格校验没过：模型返回的引用定位不到原文/材料。
        raise HTTPException(status_code=502, detail=f"AI 批注不可用（引用无法定位或格式不符）：{exc}") from exc
    except HTTPException:
        raise
    except Exception as exc:  # noqa: BLE001 - 网络/鉴权/超时统一兜住，把原因带给前端
        raise HTTPException(
            status_code=502,
            detail=f"调用 DeepSeek 失败：{type(exc).__name__}: {exc}",
        ) from exc
    finally:
        close = getattr(client, "close", None)
        if close:
            close()
    elapsed_ms = int((time.perf_counter() - started) * 1000)

    raw_issues = result.get("issues", []) if isinstance(result, dict) else []
    ai_issues = rules.filter_whitelisted_issues(
        verification.normalize_issues(raw_issues, paragraphs),
        lexicon_entries,
    )

    # 确定性规则扫描：同步检查与异步检查一致，同样带上词库/标点/日期/人数发现。
    raw_rule_issues = rules.scan_manuscript(paragraphs, lexicon_entries)
    rule_issues: list[dict[str, Any]] = []
    rule_seen: set[tuple[Any, ...]] = set()
    for item in raw_rule_issues:
        key = _issue_key(item)
        if key in rule_seen:
            continue
        rule_seen.add(key)
        rule_issues.append(item)
    rule_count = len(rule_issues)
    ai_count = len(ai_issues)

    with store.lock:
        current = _load_or_404(article_id, role)
        if (
            current.get("status") == "SIGNED"
            or (current.get("owner") and version != _manuscript_view(current, role)["latest_version"])
            or read_docx_paragraphs(manuscript_path) != paragraphs
        ):
            raise HTTPException(409, "稿件状态或版本已变化，请刷新后重试")
        prior_issues, round_no = _load_prior_issues(store, article_id, version)
        issues = rules.filter_whitelisted_issues(
            _merge_issues(prior_issues, rule_issues, ai_issues, round_no),
            lexicon_entries,
        )
        payload: dict[str, Any] = {
            "article_id": article_id,
            "version": version,
            "checked_at": now_iso(),
            "model": config.model(),
            "elapsed_ms": elapsed_ms,
            "manuscript": {
                "name": entry["manuscript"]["name"],
                "paragraph_count": len(paragraphs),
            },
            "materials": [{"name": item["name"]} for item in entry["materials"]],
            "paragraphs": paragraphs,
            "issue_count": len(issues),
            "issues": issues,
            "check_round": round_no,
            "new_issue_count": max(0, len(issues) - len(prior_issues)),
            "disclaimer": DISCLAIMER,
            "reviewed_return": previous_return,
            "content_sha": seed.content_sha(paragraphs),
            "degraded": False,
            "ai_error": None,
            "rule_count": rule_count,
            "ai_count": ai_count,
        }
        store.append_check(article_id, version, payload, round_no)
    return payload


def _public_job(job: dict[str, Any]) -> dict[str, Any]:
    return {k: v for k, v in job.items() if not k.startswith("_")}


def _feedback_actor_role(role: str | None) -> str:
    """将演示角色或成员 ID 归类为审稿人/写稿人角色标识，供反馈护栏判定可信度。"""
    if not role:
        return "WRITER"
    if role.startswith(workflow.MEMBER_PREFIX):
        profile = workflow.contact_profile(role)
        if profile and profile.get("can_review"):
            return "REVIEWER"
        return "WRITER"
    return role.strip().upper()


def _invoke_review(
    review_fn, client, manuscript_path, material_paths, paragraphs, review_note: str | None,
    *, strict: bool = True, unit_feedback: list[dict[str, Any]] | None = None,
) -> dict:
    """核验读取时的正文快照，同时兼容只接收文件参数的调用方。"""
    kwargs: dict[str, Any] = {}
    try:
        sig = inspect.signature(review_fn)
        has_var_kw = any(p.kind == inspect.Parameter.VAR_KEYWORD for p in sig.parameters.values())
        if not strict and (has_var_kw or "strict" in sig.parameters):
            kwargs["strict"] = False
        if has_var_kw or "paragraphs" in sig.parameters:
            kwargs["paragraphs"] = paragraphs
        if review_note and (has_var_kw or "review_note" in sig.parameters):
            kwargs["review_note"] = review_note
        if unit_feedback and (has_var_kw or "unit_feedback" in sig.parameters):
            kwargs["unit_feedback"] = unit_feedback
    except (TypeError, ValueError):
        if review_note:
            kwargs["review_note"] = review_note
    return review_fn(client, manuscript_path, material_paths, **kwargs)


def _execute_check_job(
    job_id: str,
    target_store: ArticleStore,
    target_lexicon: LexiconStore,
    client_factory,
    review_fn,
    article_id: str,
    version: int,
    role: str | None,
) -> None:
    def _update(**fields: Any) -> None:
        with _jobs_lock:
            job = _jobs.get(job_id)
            if job is not None:
                job.update(fields)

    started = time.perf_counter()
    try:
        # 阶段 1：读取正文与材料
        _update(stage="PARSE", stage_label="读取正文", progress=0.08)
        with target_store.lock:
            record = target_store.load(article_id)
            workflow.ensure_read(record, role)
            entry = target_store.version_record(record, version)
            if not workflow.is_version_visible(record, entry, role):
                raise RuntimeError("该修订尚未送审或不存在")
            manuscript_path = target_store.manuscript_path(article_id, version)
            material_paths = target_store.material_paths(article_id, version)
            paragraphs = read_docx_paragraphs(manuscript_path)
        c_sha = seed.content_sha(paragraphs)
        previous_return = next(
            (event for event in reversed(record.get("timeline", []))
             if event["action"] == "RETURN" and event["version"] < version),
            None,
        )

        # 阶段 2：确定性词库与规范规则扫描
        _update(stage="RULES", stage_label="词库与规范扫描", progress=0.25)
        lexicon_entries = target_lexicon.enabled_entries()
        raw_rule_issues = rules.scan_manuscript(paragraphs, lexicon_entries)
        rule_issues: list[dict[str, Any]] = []
        rule_seen: set[tuple[Any, ...]] = set()
        for item in raw_rule_issues:
            key = _issue_key(item)
            if key in rule_seen:
                continue
            rule_seen.add(key)
            rule_issues.append(item)
        rule_count = len(rule_issues)
        _update(rule_count=rule_count, found=rule_count)

        # 阶段 3：AI 通读核验（后台进度缓慢爬坡 0.25 -> 0.85）
        _update(stage="AI", stage_label="AI 通读核验", progress=0.26)
        stop_ticker = threading.Event()
        ai_started = time.perf_counter()

        def _ticker() -> None:
            while not stop_ticker.wait(0.5):
                elapsed = time.perf_counter() - ai_started
                prog = min(0.85, 0.25 + 0.60 * (elapsed / 25.0))
                _update(progress=round(prog, 3))

        ticker_thread = threading.Thread(target=_ticker, daemon=True)
        ticker_thread.start()

        degraded = False
        ai_error: str | None = None
        ai_raw: list[dict[str, Any]] = []
        unit_feedback = target_lexicon.select_few_shot_feedback(limit=5)
        client = None
        try:
            client = client_factory()
            ai_res = _invoke_review(
                review_fn,
                client,
                manuscript_path,
                material_paths,
                paragraphs,
                previous_return["note"] if previous_return else None,
                strict=False,
                unit_feedback=unit_feedback,
            )
            if isinstance(ai_res, dict) and isinstance(ai_res.get("issues"), list):
                ai_raw = ai_res["issues"]
        except Exception:  # noqa: BLE001 - AI 不可用时不失败任务，降级保留规则结果
            degraded = True
            ai_error = "AI 通读暂不可用，已完成词库与规范检查"
            ai_raw = []
        finally:
            stop_ticker.set()
            ticker_thread.join(timeout=1.0)
            close = getattr(client, "close", None)
            if close:
                try:
                    close()
                except Exception:  # noqa: BLE001
                    pass

        # 阶段 4：证据回溯定位与标准化（同步过滤已启用单位白名单）
        _update(stage="EVIDENCE", stage_label="证据回溯定位", progress=0.95, degraded=degraded, ai_error=ai_error)
        ai_issues = rules.filter_whitelisted_issues(
            verification.normalize_issues(ai_raw, paragraphs),
            lexicon_entries,
        )
        ai_count = len(ai_issues)
        _update(ai_count=ai_count, found=rule_count + ai_count)

        # 阶段 5：合并结果（只增不减）并落盘
        _update(stage="MERGE", stage_label="整理结果", progress=1.0)
        elapsed_ms = int((time.perf_counter() - started) * 1000)

        with target_store.lock:
            current = target_store.load(article_id)
            workflow.ensure_read(current, role)
            if current.get("status") == "SIGNED":
                raise RuntimeError("已签发版本已锁定")
            if (
                version != _manuscript_view(current, role)["latest_version"]
                or read_docx_paragraphs(manuscript_path) != paragraphs
            ):
                raise RuntimeError("稿件正文已变化，请重新核验")
            prior_issues, round_no = _load_prior_issues(target_store, article_id, version)
            merged = rules.filter_whitelisted_issues(
                _merge_issues(prior_issues, rule_issues, ai_issues, round_no),
                lexicon_entries,
            )

            payload: dict[str, Any] = {
                "article_id": article_id,
                "version": version,
                "checked_at": now_iso(),
                "model": config.model(),
                "elapsed_ms": elapsed_ms,
                "manuscript": {
                    "name": entry["manuscript"]["name"],
                    "paragraph_count": len(paragraphs),
                },
                "materials": [{"name": item["name"]} for item in entry["materials"]],
                "paragraphs": paragraphs,
                "issue_count": len(merged),
                "issues": merged,
                "check_round": round_no,
                "new_issue_count": max(0, len(merged) - len(prior_issues)),
                "disclaimer": DISCLAIMER,
                "reviewed_return": previous_return,
                "content_sha": c_sha,
                "degraded": degraded,
                "ai_error": ai_error,
                "rule_count": rule_count,
                "ai_count": ai_count,
            }
            target_store.append_check(article_id, version, payload, round_no)

        _update(
            status="DONE",
            stage="DONE",
            stage_label="检查完成",
            progress=1.0,
            found=len(merged),
            rule_count=rule_count,
            ai_count=ai_count,
            degraded=degraded,
            ai_error=ai_error,
            finished_at=now_iso(),
            result=payload,
        )
    except Exception as exc:  # noqa: BLE001
        _update(
            status="FAILED",
            stage="FAILED",
            stage_label="检查失败",
            error=str(exc),
            finished_at=now_iso(),
        )


# ------------------------------------------------------------------ 路由


@app.get("/", summary="服务概览")
def index() -> dict[str, Any]:
    return {
        "service": "AI 新闻稿审稿工作台 · 后端",
        "version": app.version,
        "api_version": "2.0",
        "model": config.model(),
        "endpoints": {
            "角色清单": "GET /api/accounts",
            "演示账号登录": "POST /api/session",
            "当前角色待审": "GET /api/manuscripts?pending=true",
            "在线新建文稿": "POST /api/manuscripts/text",
            "在线编辑正文": "PUT /api/manuscripts/{article_id}/content",
            "审批操作": "POST /api/manuscripts/{article_id}/actions",
            "下载签发版": "GET /api/manuscripts/{article_id}/signed",
            "上传稿件": "POST /api/manuscripts",
            "上传新版": "POST /api/manuscripts/{article_id}/versions",
            "删除本人草稿": "DELETE /api/manuscripts/{article_id}",
            "稿件列表": "GET /api/manuscripts",
            "稿件详情": "GET /api/manuscripts/{article_id}",
            "版本差异对比": "GET /api/manuscripts/{article_id}/diff",
            "消息通知箱": "GET /api/inbox",
            "审稿人实名名单": "GET /api/reviewers",
            "问题处置标记": "POST /api/manuscripts/{article_id}/issues/{issue_id}/disposition",
            "AI 建议采纳记录": "POST /api/manuscripts/{article_id}/adoptions",
            "发起异步检查": "POST /api/manuscripts/{article_id}/check-jobs",
            "查询异步检查": "GET /api/check-jobs/{job_id}",
            "词库管理": "GET /api/lexicon",
            "词库维护日志": "GET /api/lexicon/log",
            "演示数据重置": "POST /api/demo/reset",
        },
        "docs": "/docs",
    }


@app.get("/health", summary="健康检查")
def health() -> dict[str, Any]:
    return {
        "status": "ok",
        "api_version": "2.0",
        "require_check": config.require_check(),
        "model": config.model(),
        "ai_ready": bool(config.api_key()),
        "base_url": config.base_url(),
        "data_dir": str(store.root),
    }


@app.get("/api/accounts", summary="演示角色清单")
def list_accounts() -> dict[str, Any]:
    return {"accounts": workflow.ACCOUNT_PROFILES}


@app.post("/api/session", summary="登录成员账号或演示角色")
def login(request: workflow.LoginRequest) -> dict[str, str]:
    return workflow.login(request)


@app.post("/api/manuscripts", status_code=201, summary="上传稿件（一份 Word，参考材料可选）")
def create_manuscript(
    role: workflow.Account,
    manuscript: Annotated[UploadFile, File(description="一份 Word 稿件（.docx）")],
    materials: Annotated[Optional[list[UploadFile]], File(description="可选参考材料（.docx / .xlsx），可多选；不传也能核验")] = None,
    title: Annotated[Optional[str], Form(description="稿件标题，缺省取文件名")] = None,
) -> dict[str, Any]:
    if role != "WRITER" and (role is not None or config.demo_password()):
        raise HTTPException(401 if role is None else 403, "请以写稿人身份上传稿件")
    manuscript_name = safe_filename(manuscript.filename or "", "稿件.docx")
    manuscript_blob = _read_upload(manuscript)

    material_pairs: list[tuple[str, bytes]] = []
    for item in materials or []:
        material_pairs.append((safe_filename(item.filename or "", "材料.docx"), _read_upload(item)))

    with store.lock:
        record = store.create(
            manuscript_name,
            manuscript_blob,
            material_pairs,
            title=title,
            owner=role,
            author_role=role,
            author=workflow.account_name(role),
        )
        article_id = record["article_id"]
        try:
            _validate_docx(article_id, 1)
        except Exception as exc:
            store.delete(article_id)
            raise _reject_bad_docx(exc) from exc
        return _created_payload(record, 1)


@app.post("/api/manuscripts/text", status_code=201, summary="在线文本新建稿件")
def create_manuscript_text(
    request: CreateTextManuscriptRequest,
    role: workflow.Account,
) -> dict[str, Any]:
    if role != "WRITER" and (role is not None or config.demo_password()):
        raise HTTPException(401 if role is None else 403, "请以写稿人身份上传稿件")
    clean_paragraphs = _clean_paragraphs(request.paragraphs)
    resolved_title = request.title.strip() or clean_paragraphs[0][:30] or "未命名稿件"
    filename = safe_filename(f"{resolved_title}.docx", "稿件.docx")
    blob = seed.build_docx_bytes(clean_paragraphs)
    with store.lock:
        record = store.create(
            filename,
            blob,
            [],
            title=resolved_title,
            owner=role,
            author_role=role,
            author=workflow.account_name(role),
        )
        return _created_payload(record, 1)


@app.put("/api/manuscripts/{article_id}/content", summary="在线编辑正文内容")
def update_manuscript_content(
    article_id: str,
    request: UpdateContentRequest,
    role: workflow.Account,
) -> dict[str, Any]:
    if role is None and config.demo_password():
        raise HTTPException(401, "请先登录")
    clean_paragraphs = _clean_paragraphs(request.paragraphs)
    with store.lock:
        record = _load_or_404(article_id, role)
        if not workflow.can_edit(record, role):
            raise HTTPException(403, "当前不能修改正文")
        latest_v = store.latest_version(record)
        if request.base_version != latest_v:
            raise HTTPException(409, "稿件已被更新，请刷新后再改")
        _apply_content_edit(
            record,
            role,
            clean_paragraphs,
            title=request.title,
            note=request.note,
        )
        return get_manuscript(article_id, role)


@app.post("/api/manuscripts/{article_id}/versions", status_code=201, summary="上传新版稿件")
def create_version(
    article_id: str,
    role: workflow.Account,
    manuscript: Annotated[UploadFile, File(description="新版 Word 稿件（.docx）")],
    materials: Annotated[Optional[list[UploadFile]], File(description="可选的新版参考材料（.docx / .xlsx），不传就沿用上一版，原来也没有就继续不用")] = None,
    note: Annotated[Optional[str], Form(description="本版说明")] = None,
    title: Annotated[Optional[str], Form(description="新版标题")] = None,
) -> dict[str, Any]:
    workflow.ensure_author(_load_or_404(article_id, role), role)
    manuscript_name = safe_filename(manuscript.filename or "", "稿件.docx")
    manuscript_blob = _read_upload(manuscript)

    material_pairs: list[tuple[str, bytes]] | None = None
    if materials:
        material_pairs = [(safe_filename(item.filename or "", "材料.docx"), _read_upload(item)) for item in materials]

    def validate(article_id: str, version: int) -> None:
        try:
            _validate_docx(article_id, version)
        except Exception as exc:
            raise _reject_bad_docx(exc) from exc

    with store.lock:
        workflow.ensure_author(_load_or_404(article_id, role), role)
        record = store.add_version(
            article_id,
            manuscript_name,
            manuscript_blob,
            materials=material_pairs,
            note=(note or "").strip() or "上传新版",
            validate=validate,
            title=title,
            author_role=role,
            author=workflow.account_name(role),
        )
        return _created_payload(record, store.latest_version(record))


@app.get("/api/manuscripts", summary="稿件列表")
def list_manuscripts(role: workflow.Account, pending: bool = False) -> dict[str, Any]:
    _ensure_auto_seed()
    with store.lock:
        records = [record for record in store.list_all() if workflow.can_read(record, role)]
        if pending:
            records = [
                record for record in records
                if role is not None and (workflow.handler_of(record) or {}).get("role") == role
            ]
        return {"count": len(records), "articles": [_file_entry(record, role) for record in records]}


@app.get("/api/manuscripts/{article_id}", summary="稿件详情与审核记录")
def get_manuscript(article_id: str, role: workflow.Account) -> dict[str, Any]:
    with store.lock:
        record = _load_or_404(article_id, role)
        view = _manuscript_view(record, role)
        version = view["latest_version"]
        entry = store.version_record(record, version)
        paragraphs = read_docx_paragraphs(store.manuscript_path(article_id, version))
        preserved = store.load_check(article_id, version)
        enriched_issues, check_summary = _enrich_issues_and_summary(record, entry, paragraphs, preserved)
        word_count = sum(len(re.sub(r"\s+", "", text)) for text in paragraphs.values())
        return {
            **record,
            **view,
            "paragraphs": paragraphs,
            "issues": enriched_issues,
            "reviewed_return": preserved.get("reviewed_return") if preserved else None,
            "allowed_actions": workflow.allowed_actions(record, role),
            "handler": workflow.handler_of(record),
            "chain": workflow.chain_members(record),
            "sign_line": workflow.sign_line(record) or None,
            "check_round": (preserved or {}).get("check_round"),
            "adoptions": record.get("adoptions", []),
            # v2 详情增强字段
            "check_summary": check_summary,
            "can_edit": workflow.can_edit(record, role),
            "edit_mode": workflow.edit_mode(record, role),
            "owner_name": workflow.account_name(record.get("owner")),
            "word_count": word_count,
            "paragraph_count": len(paragraphs),
            "check_required": config.require_check(),
            "check_ready": preserved is not None,
            "check_fresh": preserved is not None and _check_matches_body(preserved, paragraphs),
            "activity": record.get("activity", []),
        }


@app.get("/api/manuscripts/{article_id}/diff", summary="两个版本的段落与字级差异对比")
def diff_versions(
    article_id: str,
    role: workflow.Account,
    from_version: int = Query(ge=1),
    to_version: int = Query(ge=1),
) -> dict[str, Any]:
    with store.lock:
        record = _load_or_404(article_id, role)
        _version_or_404(record, from_version, role)
        _version_or_404(record, to_version, role)
        view = _manuscript_view(record, role)
        labels = {int(v["version"]): v["label"] for v in view["versions"]}
        a_paras = list(read_docx_paragraphs(store.manuscript_path(article_id, from_version)).values())
        b_paras = list(read_docx_paragraphs(store.manuscript_path(article_id, to_version)).values())

    matcher = difflib.SequenceMatcher(None, a_paras, b_paras)
    diff_paragraphs: list[dict[str, Any]] = []
    stats = {"added": 0, "removed": 0, "changed": 0}

    for tag, i1, i2, j1, j2 in matcher.get_opcodes():
        if tag == "equal":
            for text in a_paras[i1:i2]:
                diff_paragraphs.append({"type": "same", "ops": [{"op": "equal", "text": text}]})
        elif tag == "delete":
            for text in a_paras[i1:i2]:
                diff_paragraphs.append({"type": "removed", "ops": [{"op": "delete", "text": text}]})
                stats["removed"] += 1
        elif tag == "insert":
            for text in b_paras[j1:j2]:
                diff_paragraphs.append({"type": "added", "ops": [{"op": "insert", "text": text}]})
                stats["added"] += 1
        elif tag == "replace":
            a_chunk = a_paras[i1:i2]
            b_chunk = b_paras[j1:j2]
            paired = min(len(a_chunk), len(b_chunk))
            for k in range(paired):
                pa, pb = a_chunk[k], b_chunk[k]
                char_matcher = difflib.SequenceMatcher(None, pa, pb)
                ops: list[dict[str, str]] = []
                for ctag, ci1, ci2, cj1, cj2 in char_matcher.get_opcodes():
                    if ctag == "equal":
                        ops.append({"op": "equal", "text": pa[ci1:ci2]})
                    elif ctag == "delete":
                        ops.append({"op": "delete", "text": pa[ci1:ci2]})
                    elif ctag == "insert":
                        ops.append({"op": "insert", "text": pb[cj1:cj2]})
                    elif ctag == "replace":
                        if ci1 < ci2:
                            ops.append({"op": "delete", "text": pa[ci1:ci2]})
                        if cj1 < cj2:
                            ops.append({"op": "insert", "text": pb[cj1:cj2]})
                diff_paragraphs.append({"type": "changed", "ops": ops})
                stats["changed"] += 1
            for text in a_chunk[paired:]:
                diff_paragraphs.append({"type": "removed", "ops": [{"op": "delete", "text": text}]})
                stats["removed"] += 1
            for text in b_chunk[paired:]:
                diff_paragraphs.append({"type": "added", "ops": [{"op": "insert", "text": text}]})
                stats["added"] += 1

    return {
        "from_version": from_version,
        "to_version": to_version,
        "from_label": labels.get(from_version, f"v{from_version}"),
        "to_label": labels.get(to_version, f"v{to_version}"),
        "stats": stats,
        "paragraphs": diff_paragraphs,
    }


@app.get("/api/inbox", summary="当前角色消息通知箱")
def get_inbox(role: workflow.Account) -> dict[str, Any]:
    if role is None and config.demo_password():
        raise HTTPException(401, "请先登录")
    _ensure_auto_seed()
    items: list[dict[str, Any]] = []
    with store.lock:
        records = [record for record in store.list_all() if workflow.can_read(record, role)]

    for rec in records:
        article_id = rec["article_id"]
        title = rec.get("title") or "未命名稿件"
        owner = rec.get("owner")
        chain_roles = {item.get("role") for item in workflow.review_chain(rec)}
        involved = (role == owner) or (role in chain_roles)

        for idx, ev in enumerate(rec.get("timeline", [])):
            ev_role = ev.get("role")
            if role is not None and ev_role == role:
                continue
            action = ev.get("action")
            to_role = ev.get("to_role")
            kind: str | None = None
            if action in workflow.SUBMISSION_ACTIONS:
                if to_role == role:
                    kind = "ASSIGNED"
            elif action == "PASS":
                if to_role == role:
                    kind = "ASSIGNED"
                elif involved:
                    kind = "PASSED"
            elif action == "RETURN":
                if involved:
                    kind = "RETURNED"
            elif action == "SIGN":
                if involved:
                    kind = "SIGNED"
            elif action == "COMMENT":
                if involved:
                    kind = "COMMENT"

            if kind:
                items.append({
                    "id": f"{article_id}-tl-{idx}",
                    "kind": kind,
                    "article_id": article_id,
                    "title": title,
                    "actor": ev.get("actor") or workflow.account_name(ev_role),
                    "at": ev.get("at") or "",
                    "note": ev.get("note") or "",
                })

        for idx, act in enumerate(rec.get("activity", [])):
            act_role = act.get("role")
            if role is not None and act_role == role:
                continue
            action = act.get("action")
            kind = None
            if action == "WITHDRAW":
                kind = "WITHDRAWN"
            elif action == "REVIEW_EDIT":
                if involved:
                    kind = "REVIEW_EDIT"
            if kind:
                items.append({
                    "id": f"{article_id}-act-{idx}",
                    "kind": kind,
                    "article_id": article_id,
                    "title": title,
                    "actor": act.get("actor") or workflow.account_name(act_role),
                    "at": act.get("at") or "",
                    "note": act.get("note") or "",
                })

    items.sort(key=lambda item: item.get("at") or "", reverse=True)
    return {"items": items[:60]}


@app.post("/api/manuscripts/{article_id}/actions", summary="送审、撤回、通过、批注、退回、重提或签发")
def review_action(article_id: str, request: workflow.ActionRequest, role: workflow.Account) -> dict[str, Any]:
    if role is None:
        raise HTTPException(401, "请先登录")
    with store.lock:
        record = _load_or_404(article_id, role)
        version = store.latest_version(record)
        if request.version != version:
            raise HTTPException(409, "稿件版本已变化，请刷新")
        if request.action not in workflow.allowed_actions(record, role):
            raise HTTPException(403, "当前角色或审核环节不能执行此操作")
        paragraphs = None
        if request.action in workflow.SUBMISSION_ACTIONS:
            if request.channel not in ("COLLEGE_WECHAT", "SCHOOL_SITE", "INNER_NOTICE"):
                raise HTTPException(422, "发布渠道无效")
            if config.require_check():
                check = store.load_check(article_id, version)
                if check is None:
                    raise HTTPException(409, "请先完成 AI 检查再送审")
                paragraphs = read_docx_paragraphs(store.manuscript_path(article_id, version))
                if not _check_matches_body(check, paragraphs):
                    raise HTTPException(409, "正文已修改，请重新核验后再送审")
        if request.paragraph_id is not None or request.quote is not None:
            if paragraphs is None:
                paragraphs = read_docx_paragraphs(store.manuscript_path(article_id, version))
            text = paragraphs.get(request.paragraph_id or "", "")
            if not text or not ai_review.quote_in(request.quote, text):
                raise HTTPException(422, "请选择正文段落和可定位的原句")
        workflow.transition(record, role, request, now_iso())
        if record.get("status") == "SIGNED" and request.action in ("SIGN", "PASS"):
            line = workflow.sign_line(record)
            document = Document(store.manuscript_path(article_id, version))
            if line:
                document.add_paragraph(line)
            signed = store.signed_path(article_id, version)
            temporary = signed.with_suffix(".tmp")
            document.save(temporary)
            temporary.replace(signed)
            record["signers"] = {item["level_label"]: item["name"] for item in workflow.review_chain(record)}
            record["sign_line"] = line
        store.save_record(record)
        return get_manuscript(article_id, role)


@app.get("/api/manuscripts/{article_id}/signed", summary="下载锁定的签发版")
def download_signed(article_id: str, role: workflow.Account) -> FileResponse:
    record = _load_or_404(article_id, role)
    version = record.get("signed_version")
    if version is None:
        raise HTTPException(404, "稿件尚未签发")
    return FileResponse(
        store.signed_path(article_id, version),
        filename=f"{safe_filename(record['title'], '稿件')}-签发版.docx",
        media_type="application/vnd.openxmlformats-officedocument.wordprocessingml.document",
    )


@app.get("/api/reviewers", summary="审稿人实名名单（送审选人用）")
def list_reviewers(
    team: bool = False, article_id: str | None = None,
    authorization: Annotated[str | None, Header()] = None,
) -> dict[str, Any]:
    if team:
        actor_id = contacts_api.require_actor(workflow.account(authorization))
        excluded = {actor_id}
        if article_id:
            record = _load_or_404(article_id, actor_id)
            excluded = workflow.excluded_reviewer_ids(record, actor_id)
        pool = [
            member for member in contacts_api.team_members(actor_id)
            if member["can_review"] and member["id"] not in excluded
        ]
    else:
        pool = workflow.reviewer_pool()
    return {"count": len(pool), "reviewers": pool}


@app.delete("/api/manuscripts/{article_id}", summary="删除本人草稿")
def delete_manuscript(article_id: str, role: workflow.Account) -> dict[str, Any]:
    if role is None:
        raise HTTPException(401, "请先登录")
    with store.lock:
        record = _load_or_404(article_id, role)
        if role != record.get("owner"):
            raise HTTPException(403, "只能删除本人的稿件")
        if record.get("status", "DRAFT") != "DRAFT":
            raise HTTPException(409, "这篇稿件已送审或已签发，不能删除")
        store.delete(article_id)
    return {"article_id": article_id, "deleted": True}


@app.post("/api/manuscripts/{article_id}/issues/{issue_id}/disposition", summary="标记单条核验问题的处置状态")
def mark_issue_disposition(
    article_id: str,
    issue_id: str,
    request: DispositionRequest,
    role: workflow.Account,
) -> dict[str, Any]:
    if role is None:
        raise HTTPException(401, "请先登录")
    state = request.state.strip().upper()
    if state not in ("CONFIRMED", "IGNORED", "VERIFY", "FIXED", "OPEN"):
        raise HTTPException(422, "问题处置状态只能是 CONFIRMED / IGNORED / VERIFY / FIXED / OPEN")
    with store.lock:
        record = _load_or_404(article_id, role)
        view = _manuscript_view(record, role)
        version = view["latest_version"]
        preserved = store.load_check(article_id, version)
        target_issue = next(
            (item for item in (preserved or {}).get("issues", []) if item.get("issue_id") == issue_id),
            None,
        )
        if target_issue is None:
            raise HTTPException(404, f"找不到对应的问题记录：{issue_id}")
        dispositions = record.setdefault("dispositions", {})
        stamp = now_iso()
        note = request.note.strip()
        if state == "OPEN":
            dispositions.pop(issue_id, None)
        else:
            dispositions[issue_id] = {
                "state": state,
                "actor": workflow.account_name(role),
                "role": role,
                "at": stamp,
                "note": note,
            }
        record.setdefault("activity", []).append({
            "action": "ISSUE_MARK",
            "role": role,
            "actor": workflow.account_name(role),
            "at": stamp,
            "version": version,
            "note": f"{issue_id}:{state}" + (f" {note}" if note else ""),
            "paragraph_id": target_issue.get("paragraph_id"),
            "quote": target_issue.get("quote"),
        })
        record["updated_at"] = stamp
        store.save_record(record)
        lex_store = _lexicon_store()
        promoted: dict[str, Any] | None = None
        if state in ("CONFIRMED", "FIXED", "IGNORED"):
            fb = lex_store.record_feedback(
                quote=target_issue.get("quote"),
                suggestion=target_issue.get("replacement") or target_issue.get("suggestion") or "",
                category=target_issue.get("category"),
                feedback_type="IGNORED" if state == "IGNORED" else "ADOPTED",
                actor_role=_feedback_actor_role(role),
                reason=note or target_issue.get("reason") or "",
                at=stamp,
                article_id=article_id,
                action=state,
                replacement="",
            )
            if state == "IGNORED" and not request.add_to_whitelist:
                promoted = lex_store.maybe_promote_from_feedback(
                    fb,
                    actor=workflow.account_name(role) or "用户",
                    role=role,
                    raw_quote=target_issue.get("quote"),
                )
        if request.add_to_whitelist:
            wl_word = (target_issue.get("quote") or "").strip()
            if wl_word:
                res = lex_store.ensure_whitelist(
                    word=wl_word,
                    note=note or f"忽略批注加入单位白名单（{target_issue.get('title') or issue_id}）",
                    actor=workflow.account_name(role) or "用户",
                    role=role,
                )
                promoted = {
                    "category": "WHITELIST",
                    "word": wl_word,
                    "replacement": None,
                    "entry": res["entry"],
                }
        return {**get_manuscript(article_id, role), "lexicon_promoted": promoted}


@app.post("/api/manuscripts/{article_id}/adoptions", summary="登记 AI 建议的复制／采纳／撤销（可选自动替换正文）")
def record_adoption(
    article_id: str, request: workflow.AdoptionRequest, role: workflow.Account,
) -> dict[str, Any]:
    if role is None:
        raise HTTPException(401, "请先登录")
    with store.lock:
        record = _load_or_404(article_id, role)
        mode = (request.action or "ADOPT").strip().upper()
        stamp = now_iso()

        if not request.apply:
            entry = workflow.record_adoption(record, role, request, stamp)
            store.save_record(record)
            promoted: dict[str, Any] | None = None
            if mode == "ADOPT":
                preserved = store.load_check(article_id, store.latest_version(record))
                matched_issue = next(
                    (item for item in (preserved or {}).get("issues", []) if item.get("issue_id") == request.issue_id),
                    None,
                )
                raw_q = request.quote or (matched_issue or {}).get("quote")
                lex_store = _lexicon_store()
                fb = lex_store.record_feedback(
                    quote=raw_q,
                    suggestion=request.replacement or request.suggestion or (matched_issue or {}).get("suggestion") or "",
                    category=(matched_issue or {}).get("category") or "OTHER",
                    feedback_type="ADOPTED",
                    actor_role=_feedback_actor_role(role),
                    reason=(matched_issue or {}).get("reason") or "已采纳建议",
                    at=stamp,
                    article_id=article_id,
                    action="ADOPT",
                    replacement=request.replacement,
                )
                promoted = lex_store.maybe_promote_from_feedback(
                    fb,
                    actor=workflow.account_name(role) or "用户",
                    role=role,
                    raw_quote=raw_q,
                    raw_replacement=request.replacement,
                )
            return {
                "adoption": entry,
                "adoptions": record.get("adoptions", []),
                "article": get_manuscript(article_id, role),
                "lexicon_promoted": promoted,
            }

        # apply=True：需要编辑权限，并同步修改正文内容
        if not workflow.can_edit(record, role):
            raise HTTPException(403, "当前不能修改正文")

        latest_v = store.latest_version(record)
        paragraphs_map = read_docx_paragraphs(store.manuscript_path(article_id, latest_v))
        para_items = list(paragraphs_map.items())

        if mode == "ADOPT":
            if request.replacement is None:
                raise HTTPException(422, "自动替换缺少 replacement 字段")
            quote = request.quote or ""
            if not quote:
                raise HTTPException(422, "自动替换缺少待替换的原句")

            matched_idx: int | None = None
            matched_pid: str | None = None
            if request.paragraph_id:
                for idx, (pid, text) in enumerate(para_items):
                    if pid == request.paragraph_id and quote in text:
                        matched_idx = idx
                        matched_pid = pid
                        break
            if matched_idx is None:
                for idx, (pid, text) in enumerate(para_items):
                    if quote in text:
                        matched_idx = idx
                        matched_pid = pid
                        break
            if matched_idx is None:
                raise HTTPException(409, "原句已变化，无法自动替换")

            old_pid, old_text = para_items[matched_idx]
            new_text = old_text.replace(quote, request.replacement, 1)
            new_paras = [
                (new_text if i == matched_idx else text).strip()
                for i, (_, text) in enumerate(para_items)
            ]
            clean_paras = _clean_paragraphs(new_paras)
            applied_version = _apply_content_edit(
                record,
                role,
                clean_paras,
                note=f"采纳替换：{quote[:20]}",
            )
            record = store.load(article_id)
            effective_req = request.model_copy(update={"paragraph_id": matched_pid or old_pid, "version": applied_version})
            entry = workflow.record_adoption(record, role, effective_req, stamp)
            entry["replacement"] = request.replacement
            entry["applied"] = True
            entry["applied_version"] = applied_version
            if request.issue_id:
                record.setdefault("dispositions", {})[request.issue_id] = {
                    "state": "FIXED",
                    "actor": workflow.account_name(role),
                    "role": role,
                    "at": stamp,
                    "note": "已自动替换",
                }
            record["updated_at"] = stamp
            store.save_record(record)
            preserved = store.load_check(article_id, applied_version)
            matched_issue = next(
                (item for item in (preserved or {}).get("issues", []) if item.get("issue_id") == request.issue_id),
                None,
            )
            raw_q = request.quote or (matched_issue or {}).get("quote")
            lex_store = _lexicon_store()
            fb = lex_store.record_feedback(
                quote=raw_q,
                suggestion=request.replacement or request.suggestion or (matched_issue or {}).get("suggestion") or "",
                category=(matched_issue or {}).get("category") or "OTHER",
                feedback_type="ADOPTED",
                actor_role=_feedback_actor_role(role),
                reason=(matched_issue or {}).get("reason") or "一键替换采纳",
                at=stamp,
                article_id=article_id,
                action="ADOPT",
                replacement=request.replacement,
            )
            promoted = lex_store.maybe_promote_from_feedback(
                fb,
                actor=workflow.account_name(role) or "用户",
                role=role,
                raw_quote=raw_q,
                raw_replacement=request.replacement,
            )
            return {
                "adoption": entry,
                "adoptions": record.get("adoptions", []),
                "article": get_manuscript(article_id, role),
                "lexicon_promoted": promoted,
            }

        if mode == "UNDO":
            target = next(
                (
                    item for item in reversed(record.get("adoptions", []))
                    if item.get("issue_id") == request.issue_id
                    and item.get("mode") == "ADOPT"
                    and item.get("applied")
                    and not item.get("undone_at")
                ),
                None,
            )
            if target is None:
                raise HTTPException(404, "没有找到可撤销的采用记录")
            rep = target.get("replacement")
            if rep == "" or rep is None:
                raise HTTPException(409, "删除类替换无法自动恢复")
            orig_quote = target.get("quote") or ""
            matched_idx = None
            if target.get("paragraph_id"):
                for idx, (pid, text) in enumerate(para_items):
                    if pid == target["paragraph_id"] and rep in text:
                        matched_idx = idx
                        break
            if matched_idx is None:
                for idx, (_, text) in enumerate(para_items):
                    if rep in text:
                        matched_idx = idx
                        break
            if matched_idx is None:
                raise HTTPException(409, "替换后的内容已变化，无法自动恢复")

            _, cur_text = para_items[matched_idx]
            restored_text = cur_text.replace(rep, orig_quote, 1)
            new_paras = [
                (restored_text if i == matched_idx else text).strip()
                for i, (_, text) in enumerate(para_items)
            ]
            clean_paras = _clean_paragraphs(new_paras)
            _apply_content_edit(record, role, clean_paras, note="撤销采纳替换")
            record = store.load(article_id)
            target_reloaded = next(
                (
                    item for item in reversed(record.get("adoptions", []))
                    if item.get("issue_id") == request.issue_id
                    and item.get("mode") == "ADOPT"
                    and item.get("applied")
                    and not item.get("undone_at")
                ),
                None,
            )
            if target_reloaded is not None:
                target_reloaded["undone_at"] = stamp
                target_reloaded["undone_by"] = workflow.account_name(role)
            dispositions = record.get("dispositions") or {}
            if request.issue_id in dispositions and dispositions[request.issue_id].get("state") == "FIXED":
                dispositions.pop(request.issue_id, None)
            record["updated_at"] = stamp
            store.save_record(record)
            return {
                "adoption": target_reloaded,
                "adoptions": record.get("adoptions", []),
                "article": get_manuscript(article_id, role),
            }

        raise HTTPException(422, "自动应用只支持 ADOPT 或 UNDO")


# ------------------------------------------------------------------ 检查（同步 + 异步任务）


@app.post("/api/manuscripts/{article_id}/check-jobs", status_code=202, summary="发起异步规则+AI核验任务")
def start_check_job(article_id: str, role: workflow.Account) -> dict[str, Any]:
    with store.lock:
        record = _load_or_404(article_id, role)
        view = _manuscript_view(record, role)
        version = view["latest_version"]
        if record.get("status") == "SIGNED":
            raise HTTPException(409, "已签发版本已锁定")

    with _jobs_lock:
        for existing in _jobs.values():
            if (
                existing.get("_root") == store.root
                and existing["article_id"] == article_id
                and existing["version"] == version
                and existing["status"] in ("PENDING", "RUNNING")
            ):
                return _public_job(existing)

        job_id = f"job-{secrets.token_hex(6)}"
        job: dict[str, Any] = {
            "_root": store.root,
            "job_id": job_id,
            "article_id": article_id,
            "version": version,
            "status": "RUNNING",
            "stage": "PARSE",
            "stage_label": "读取正文",
            "progress": 0.08,
            "found": 0,
            "rule_count": 0,
            "ai_count": 0,
            "degraded": False,
            "ai_error": None,
            "error": None,
            "started_at": now_iso(),
            "finished_at": None,
            "result": None,
        }
        _jobs[job_id] = job
        snapshot = _public_job(job)

    worker = threading.Thread(
        target=_execute_check_job,
        args=(
            job_id,
            store,
            _lexicon_store(),
            build_client,
            review_docx_files,
            article_id,
            version,
            role,
        ),
        daemon=True,
    )
    worker.start()
    return snapshot


@app.get("/api/check-jobs/{job_id}", summary="查询异步核验任务状态与结果")
def get_check_job(job_id: str, role: workflow.Account) -> dict[str, Any]:
    with _jobs_lock:
        job = _jobs.get(job_id)
        if job is None:
            raise HTTPException(404, f"找不到检查任务：{job_id}")
        snapshot = _public_job(job)
    _load_or_404(snapshot["article_id"], role)
    return snapshot


@app.post(
    "/api/manuscripts/{article_id}/versions/{version}/check",
    summary="一键 AI 检查（指定版本）",
)
def check_version(article_id: str, version: int, role: workflow.Account) -> dict[str, Any]:
    return _run_check(article_id, version, role)


@app.post("/api/manuscripts/{article_id}/check", summary="一键 AI 检查（最新版）")
def check_latest(article_id: str, role: workflow.Account) -> dict[str, Any]:
    record = _load_or_404(article_id, role)
    version = _manuscript_view(record, role)["latest_version"]
    return _run_check(article_id, version, role)


@app.get(
    "/api/manuscripts/{article_id}/versions/{version}/check",
    summary="取回该版本上次的 AI 批注",
)
def get_check(article_id: str, version: int, role: workflow.Account) -> dict[str, Any]:
    record = _load_or_404(article_id, role)
    _version_or_404(record, version, role)
    payload = store.load_check(article_id, version)
    if payload is None:
        raise HTTPException(status_code=404, detail=f"第 {version} 版还没有跑过 AI 检查。")
    return payload


@app.get("/api/manuscripts/{article_id}/versions/{version}/paragraphs", summary="查询历史版本原文")
def get_version_paragraphs(article_id: str, version: int, role: workflow.Account) -> dict[str, str]:
    record = _load_or_404(article_id, role)
    _version_or_404(record, version, role)
    return read_docx_paragraphs(store.manuscript_path(article_id, version))


@app.get(
    "/api/manuscripts/{article_id}/versions/{version}/manuscript",
    summary="下载该版本稿件原件",
)
def download_manuscript(article_id: str, version: int, role: workflow.Account) -> FileResponse:
    record = _load_or_404(article_id, role)
    entry = _version_or_404(record, version, role)
    path = store.manuscript_path(article_id, version)
    return FileResponse(path, filename=entry["manuscript"]["name"])


@app.get(
    "/api/manuscripts/{article_id}/versions/{version}/materials/{index}",
    summary="下载该版本的第 index 份参考材料（从 0 开始）",
)
def download_material(article_id: str, version: int, index: int, role: workflow.Account) -> FileResponse:
    record = _load_or_404(article_id, role)
    entry = _version_or_404(record, version, role)
    materials = entry["materials"]
    if index < 0 or index >= len(materials):
        raise HTTPException(status_code=404, detail=f"第 {version} 版没有第 {index} 份参考材料。")
    path = store.material_paths(article_id, version)[index]
    return FileResponse(path, filename=materials[index]["name"])


# ------------------------------------------------------------------ 词库 CRUD


def _require_lexicon_editor(role: str | None) -> tuple[str, str]:
    if role is None and config.demo_password():
        raise HTTPException(401, "请先登录")
    if role == "WRITER":
        raise HTTPException(403, "词库由审稿人维护")
    effective_role = role or "REVIEW_L1"
    return effective_role, workflow.account_name(effective_role) or "系统"


@app.get("/api/lexicon", summary="获取词库列表与分类统计")
def get_lexicon(role: workflow.Account) -> dict[str, Any]:
    can_edit = (role != "WRITER") and (role is not None or not config.demo_password())
    return _lexicon_store().list_payload(can_edit=can_edit)


@app.post("/api/lexicon", status_code=201, summary="新增词库条目")
def create_lexicon_entry(request: LexiconCreateRequest, role: workflow.Account) -> dict[str, Any]:
    eff_role, actor = _require_lexicon_editor(role)
    return _lexicon_store().create(
        word=request.word,
        suggestion=request.suggestion,
        replacement=request.replacement,
        note=request.note,
        category=request.category,
        level=request.level,
        enabled=request.enabled,
        actor=actor,
        role=eff_role,
    )


@app.put("/api/lexicon/{entry_id}", summary="编辑词库条目")
def update_lexicon_entry(entry_id: str, request: LexiconUpdateRequest, role: workflow.Account) -> dict[str, Any]:
    eff_role, actor = _require_lexicon_editor(role)
    replacement_set = "replacement" in request.model_fields_set
    return _lexicon_store().update(
        entry_id,
        word=request.word,
        suggestion=request.suggestion,
        replacement=request.replacement,
        replacement_set=replacement_set,
        note=request.note,
        category=request.category,
        level=request.level,
        enabled=request.enabled,
        actor=actor,
        role=eff_role,
    )


@app.delete("/api/lexicon/{entry_id}", summary="删除词库条目")
def delete_lexicon_entry(entry_id: str, role: workflow.Account) -> dict[str, Any]:
    eff_role, actor = _require_lexicon_editor(role)
    return _lexicon_store().delete(entry_id, actor=actor, role=eff_role)


@app.get("/api/lexicon/log", summary="查询词库维护日志")
def get_lexicon_log(role: workflow.Account) -> dict[str, Any]:
    return {"log": _lexicon_store().get_log()}


# ------------------------------------------------------------------ 演示重置


@app.post("/api/demo/reset", summary="归档旧稿件并重置 6 篇演示数据与默认词库")
def reset_demo(role: workflow.Account) -> dict[str, int]:
    if not config.demo_reset_enabled():
        raise HTTPException(404, "演示重置未启用")
    if role is None:
        raise HTTPException(401, "请先登录")
    if role != "FINAL":
        raise HTTPException(403, "只有负责人能重置演示数据")
    with store.lock:
        seeded = seed.seed_demo_data(store, _lexicon_store(), archive_existing=True)
        with _jobs_lock:
            for jid in [k for k, v in _jobs.items() if v.get("_root") == store.root]:
                _jobs.pop(jid, None)
        _auto_seeded_roots.add(store.root)
    return {"seeded": seeded}
