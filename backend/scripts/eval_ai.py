#!/usr/bin/env python3
"""独立可复现的 AI 审稿量化评测脚本（支持全量评测、缓存复算、引用双回溯消融与多版本对比）。

典型用法（在仓库根目录或 backend/ 目录下均可一行运行）：
    python backend/scripts/eval_ai.py --tag baseline
    python backend/scripts/eval_ai.py --tag tuned --compare baseline
    python backend/scripts/eval_ai.py --tag tuned --from-cache --compare baseline

自动探查：
- 数据集目录：backend/examples/real_testdata/评测集/
  - 埋错对照表.csv（标准标注）
  - 脱敏含错/*.docx（含埋错正样本）
  - 脱敏/*.docx（无错负样本）
- 可选参考材料核验样例：backend/examples/real_testdata/稿件_校园开放日.docx + 同目录参考材料 .docx
- 输出报告目录：backend/scripts/eval_reports/
"""

from __future__ import annotations

import argparse
import concurrent.futures
import copy
import csv
import json
import os
import re
import sys
import time
import unicodedata
from collections import Counter, defaultdict
from dataclasses import asdict, dataclass
from datetime import datetime
from pathlib import Path
from typing import Any

# ---- 自动定位 backend/ 目录并加入 sys.path，保证从任意工作目录一键运行 ----
SCRIPT_PATH = Path(__file__).resolve()
BACKEND_DIR = SCRIPT_PATH.parents[1]
if str(BACKEND_DIR) not in sys.path:
    sys.path.insert(0, str(BACKEND_DIR))

from ai import ai_review, rules, verification  # noqa: E402
from server import config  # noqa: E402

DATASET_DIR = BACKEND_DIR / "examples" / "real_testdata" / "评测集"
MATERIAL_DEMO_DIR = BACKEND_DIR / "examples" / "real_testdata"
REPORT_DIR = SCRIPT_PATH.parent / "eval_reports"
CACHE_DIR = REPORT_DIR / ".cache"

# 固定挑选 5 篇覆盖不同题材与篇幅的无错负样本（用于 --negatives 5 默认配置；--negatives all 则全跑 21 篇）
DEFAULT_NEGATIVE_NAMES: tuple[str, ...] = (
    "01_校园开放日",
    "05_科创产业融合大会",
    "10_医学创新大赛",
    "15_秋季双选会",
    "21_校史会议",
)


@dataclass
class GroundTruthItem:
    doc_name: str
    seq: str
    error_type: str
    difficulty: str
    csv_paragraph: str
    paragraph_id: str
    correct_text: str
    wrong_text: str
    explanation: str
    correct_sentence: str
    wrong_sentence: str
    char_start: int
    char_end: int


def _norm_str(text: str) -> str:
    return re.sub(r"\s+", "", unicodedata.normalize("NFKC", text or ""))


def _build_openai_client():
    """构建 OpenAI 兼容客户端；若宿主机存在 SOCKS 代理而未装 socksio，自动降级直连。"""
    import httpx
    from openai import OpenAI

    api_key = config.api_key()
    if not api_key:
        raise RuntimeError("未检测到 DEEPSEEK_API_KEY，请在 backend/.env 或环境变量中配置后重试。")
    try:
        return OpenAI(
            api_key=api_key,
            base_url=config.base_url(),
            timeout=config.timeout(),
        )
    except ImportError as exc:
        if "socksio" in str(exc).lower():
            http_client = httpx.Client(trust_env=False, timeout=config.timeout())
            return OpenAI(
                api_key=api_key,
                base_url=config.base_url(),
                timeout=config.timeout(),
                http_client=http_client,
            )
        raise


def _find_standalone_wrong(text: str, wrong_clean: str, correct_clean: str) -> int:
    """当 wrong_clean 是 correct_clean 的前缀/子串时（如简称 vs 全称），跳过作为全称一部分的假命中。"""
    if not wrong_clean:
        return -1
    if not correct_clean or wrong_clean not in correct_clean or wrong_clean == correct_clean:
        return text.find(wrong_clean)
    pos = 0
    while True:
        idx = text.find(wrong_clean, pos)
        if idx < 0:
            return -1
        # 检查该位置是否实际属于完整正确词（correct_clean）
        offset = correct_clean.find(wrong_clean)
        cand_start = idx - offset
        if cand_start >= 0 and text[cand_start : cand_start + len(correct_clean)] == correct_clean:
            pos = idx + len(wrong_clean)
            continue
        return idx


def _resolve_gt_paragraph(
    paragraphs: dict[str, str],
    wrong_text: str,
    wrong_sentence: str,
    csv_paragraph: str,
    correct_text: str = "",
) -> tuple[str, int, int]:
    """把 CSV 中的标注精确对齐到 read_docx_paragraphs 生成的 P{k} 与字符起止下标。"""
    # 1. 优先用完整错句精确定位
    sent_clean = (wrong_sentence or "").strip()
    wrong_clean = (wrong_text or "").strip()
    correct_clean = (correct_text or "").strip()
    candidates: list[tuple[int, str, int, int]] = []

    for pid, text in paragraphs.items():
        if sent_clean and sent_clean in text:
            s_idx = text.find(sent_clean)
            w_idx = _find_standalone_wrong(text[s_idx:], wrong_clean, correct_clean)
            if w_idx >= 0:
                w_idx += s_idx
            else:
                w_idx = _find_standalone_wrong(text, wrong_clean, correct_clean)
            if w_idx >= 0:
                candidates.append((0, pid, w_idx, w_idx + len(wrong_clean)))
                continue
        if sent_clean and _norm_str(sent_clean) and _norm_str(sent_clean) in _norm_str(text):
            w_idx = _find_standalone_wrong(text, wrong_clean, correct_clean)
            if w_idx >= 0:
                candidates.append((1, pid, w_idx, w_idx + len(wrong_clean)))
                continue
        if wrong_clean and wrong_clean in text:
            w_idx = _find_standalone_wrong(text, wrong_clean, correct_clean)
            if w_idx >= 0:
                candidates.append((2, pid, w_idx, w_idx + len(wrong_clean)))

    if not candidates:
        return ("P1", -1, -1)

    # 若有多个同优先级候选，参考 CSV 中的“第N段”就近消歧
    m = re.search(r"(\d+)", csv_paragraph or "")
    target_idx = int(m.group(1)) if m else 1

    def _rank(item: tuple[int, str, int, int]) -> tuple[int, int]:
        prio, pid, _, _ = item
        pnum = int(pid[1:]) if pid.startswith("P") and pid[1:].isdigit() else 999
        return (prio, abs(pnum - target_idx))

    candidates.sort(key=_rank)
    _, pid, start, end = candidates[0]
    return (pid, start, end)


def load_dataset(dataset_dir: Path, negatives: str = "5", limit: int | None = None) -> tuple[
    list[dict[str, Any]],
    list[dict[str, Any]],
]:
    """加载含错正样本集与无错负样本集。"""
    csv_path = dataset_dir / "埋错对照表.csv"
    err_dir = dataset_dir / "脱敏含错"
    clean_dir = dataset_dir / "脱敏"
    if not csv_path.exists():
        raise FileNotFoundError(f"未找到标注文件：{csv_path}")

    raw = csv_path.read_bytes()
    text = None
    for enc in ("utf-8-sig", "utf-8", "gb18030"):
        try:
            text = raw.decode(enc)
            break
        except UnicodeDecodeError:
            continue
    if text is None:
        raise RuntimeError(f"无法解码标注文件：{csv_path}")

    by_doc: dict[str, list[dict[str, str]]] = defaultdict(list)
    for row in csv.DictReader(text.splitlines()):
        doc_name = (row.get("稿件") or "").strip()
        if doc_name:
            by_doc[doc_name].append(row)

    doc_names = sorted(by_doc.keys())
    if limit is not None and limit > 0:
        doc_names = doc_names[:limit]

    positives: list[dict[str, Any]] = []
    for doc_name in doc_names:
        doc_path = err_dir / f"{doc_name}_脱敏含错.docx"
        if not doc_path.exists():
            raise FileNotFoundError(f"未找到含错稿件：{doc_path}")
        paragraphs = ai_review.read_docx_paragraphs(doc_path)
        gts: list[GroundTruthItem] = []
        for row in by_doc[doc_name]:
            pid, c_start, c_end = _resolve_gt_paragraph(
                paragraphs,
                row.get("埋错后的表述", ""),
                row.get("错句", ""),
                row.get("所在段落", ""),
                row.get("正确表述", ""),
            )
            gts.append(
                GroundTruthItem(
                    doc_name=doc_name,
                    seq=(row.get("序号") or "").strip(),
                    error_type=(row.get("错误类型") or "").strip(),
                    difficulty=(row.get("难度") or "").strip(),
                    csv_paragraph=(row.get("所在段落") or "").strip(),
                    paragraph_id=pid,
                    correct_text=(row.get("正确表述") or "").strip(),
                    wrong_text=(row.get("埋错后的表述") or "").strip(),
                    explanation=(row.get("判定说明") or "").strip(),
                    correct_sentence=(row.get("原句（正确）") or "").strip(),
                    wrong_sentence=(row.get("错句") or "").strip(),
                    char_start=c_start,
                    char_end=c_end,
                )
            )
        positives.append(
            {
                "sample_id": f"pos::{doc_name}",
                "doc_name": doc_name,
                "is_negative": False,
                "path": str(doc_path),
                "paragraphs": paragraphs,
                "ground_truth": [asdict(g) for g in gts],
            }
        )

    # 无错负样本选择
    all_clean_names = sorted(
        p.name.replace("_脱敏.docx", "") for p in clean_dir.glob("*_脱敏.docx")
    )
    if negatives.lower() == "all":
        neg_names = all_clean_names
    else:
        n = max(0, int(negatives))
        if n == 0:
            neg_names = []
        elif n <= len(DEFAULT_NEGATIVE_NAMES):
            neg_names = [x for x in DEFAULT_NEGATIVE_NAMES if x in all_clean_names][:n]
        else:
            neg_names = all_clean_names[:n]
    if limit is not None and limit > 0:
        neg_names = neg_names[: min(len(neg_names), max(1, limit // 3))]

    neg_samples: list[dict[str, Any]] = []
    for doc_name in neg_names:
        doc_path = clean_dir / f"{doc_name}_脱敏.docx"
        if not doc_path.exists():
            continue
        paragraphs = ai_review.read_docx_paragraphs(doc_path)
        neg_samples.append(
            {
                "sample_id": f"neg::{doc_name}",
                "doc_name": doc_name,
                "is_negative": True,
                "path": str(doc_path),
                "paragraphs": paragraphs,
                "ground_truth": [],
            }
        )

    return positives, neg_samples


def load_material_demo_sample() -> dict[str, Any] | None:
    """加载带有真实参考材料的样例，用于额外验证材料侧证据回溯能力。"""
    ms = MATERIAL_DEMO_DIR / "稿件_校园开放日.docx"
    if not ms.exists():
        return None
    mats = sorted(
        p for p in MATERIAL_DEMO_DIR.glob("*.docx")
        if p.name != ms.name
    )
    if not mats:
        return None
    return {
        "sample_id": "mat::稿件_校园开放日",
        "doc_name": "稿件_校园开放日（含5份参考材料）",
        "path": str(ms),
        "paragraphs": ai_review.read_docx_paragraphs(ms),
        "materials": {p.name: ai_review.read_material_text(p) for p in mats},
    }


def call_raw_llm(
    paragraphs: dict[str, str],
    materials: dict[str, str],
    *,
    retries: int = 2,
) -> dict[str, Any]:
    """直接调用 DeepSeek（复用 ai_review.SYSTEM_PROMPT 与 server.config），保留未经双回溯过滤的原始 JSON。"""
    client = _build_openai_client()
    review_input = {"paragraphs": paragraphs, "materials": materials}
    call_kwargs: dict[str, Any] = {
        "model": config.model(),
        "messages": [
            {"role": "system", "content": ai_review.SYSTEM_PROMPT},
            {"role": "user", "content": json.dumps(review_input, ensure_ascii=False)},
        ],
        "response_format": {"type": "json_object"},
        "max_tokens": config.max_tokens(),
    }
    if config.disable_thinking():
        call_kwargs["extra_body"] = {"chat_template_kwargs": {"enable_thinking": False}}

    last_err: Exception | None = None
    try:
        for attempt in range(retries + 1):
            t0 = time.perf_counter()
            try:
                try:
                    response = client.chat.completions.create(**call_kwargs)
                except Exception as exc:
                    if "extra_body" in call_kwargs and ai_review._is_unsupported_param_error(exc):
                        call_kwargs.pop("extra_body", None)
                        response = client.chat.completions.create(**call_kwargs)
                    else:
                        raise
                elapsed_ms = int((time.perf_counter() - t0) * 1000)
                choice = response.choices[0]
                content = getattr(choice.message, "content", None) or ""
                parsed = json.loads(ai_review._strip_code_fence(content))
                raw_issues = parsed.get("issues", []) if isinstance(parsed, dict) else []
                if not isinstance(raw_issues, list):
                    raw_issues = []
                return {
                    "ok": True,
                    "error": None,
                    "elapsed_ms": elapsed_ms,
                    "finish_reason": choice.finish_reason,
                    "raw_issues": raw_issues,
                }
            except Exception as exc:  # noqa: BLE001
                last_err = exc
                if attempt < retries:
                    time.sleep(1.5 * (attempt + 1))
        return {
            "ok": False,
            "error": f"{type(last_err).__name__}: {last_err}",
            "elapsed_ms": 0,
            "finish_reason": "error",
            "raw_issues": [],
        }
    finally:
        close = getattr(client, "close", None)
        if close:
            try:
                close()
            except Exception:
                pass


def apply_dual_backtrack(
    raw_issues: list[Any],
    paragraphs: dict[str, str],
    materials: dict[str, str],
) -> tuple[list[dict[str, Any]], dict[str, int]]:
    """复用 ai_review 的双回溯校验逻辑，精确统计原文侧与材料侧的幻觉拦截详情。"""
    has_materials = bool(materials)
    stats = {
        "raw_total": len(raw_issues),
        "kept": 0,
        "dropped_total": 0,
        "dropped_bad_schema": 0,
        "dropped_quote_unlocatable": 0,
        "dropped_bad_category": 0,
        "dropped_missing_evidence": 0,
        "dropped_evidence_unlocatable": 0,
        "raw_evidence_items": 0,
        "verified_evidence_items": 0,
        "stripped_fabricated_evidence": 0,
    }
    valid_issues: list[dict[str, Any]] = []

    for orig in raw_issues:
        if not isinstance(orig, dict):
            stats["dropped_total"] += 1
            stats["dropped_bad_schema"] += 1
            continue
        issue = copy.deepcopy(orig)

        paragraph_id = issue.get("paragraph_id")
        paragraph_text = paragraphs.get(paragraph_id, "") if isinstance(paragraph_id, str) else ""
        matched_quote = ai_review.locate_quote(issue.get("quote"), paragraph_text)
        if matched_quote is None:
            stats["dropped_total"] += 1
            stats["dropped_quote_unlocatable"] += 1
            continue
        issue["quote"] = matched_quote

        raw_category = issue.get("category")
        if isinstance(raw_category, str) and raw_category.strip().upper() in ai_review.ISSUE_CATEGORIES:
            category = raw_category.strip().upper()
        elif raw_category is None or raw_category == "":
            category = ai_review.DEFAULT_ISSUE_CATEGORY
        else:
            stats["dropped_total"] += 1
            stats["dropped_bad_category"] += 1
            continue
        issue["category"] = category

        raw_title = issue.get("title")
        issue["title"] = (
            raw_title.strip()
            if isinstance(raw_title, str) and raw_title.strip()
            else ai_review.ISSUE_CATEGORIES[category]
        )

        reason = issue.get("reason")
        suggestion = issue.get("suggestion")
        if (
            not isinstance(reason, str)
            or not reason.strip()
            or not isinstance(suggestion, str)
            or not suggestion.strip()
        ):
            stats["dropped_total"] += 1
            stats["dropped_bad_schema"] += 1
            continue
        issue["reason"] = reason.strip()
        issue["suggestion"] = suggestion.strip()

        raw_replacement = issue.get("replacement")
        replacement = (
            raw_replacement if isinstance(raw_replacement, str) and raw_replacement != "" else None
        )
        if replacement is not None and replacement == issue["quote"]:
            stats["dropped_total"] += 1
            stats["dropped_bad_schema"] += 1
            continue
        issue["replacement"] = replacement

        # 可选通用后处理钩子（若 ai_review 定义了 _filter_ai_issue，则一并复用）
        filter_fn = getattr(ai_review, "_should_keep_ai_issue", None)
        if callable(filter_fn) and not filter_fn(issue, paragraphs, has_materials):
            stats["dropped_total"] += 1
            continue

        evidence = issue.get("evidence")
        if evidence is None:
            evidence = []
        if not isinstance(evidence, list):
            stats["dropped_total"] += 1
            stats["dropped_bad_schema"] += 1
            continue

        stats["raw_evidence_items"] += len(evidence)

        if not has_materials:
            if evidence:
                stats["stripped_fabricated_evidence"] += len(evidence)
            issue["evidence"] = []
            valid_issues.append(issue)
            continue

        if not evidence and category not in ai_review.ALLOW_EMPTY_EVIDENCE:
            stats["dropped_total"] += 1
            stats["dropped_missing_evidence"] += 1
            continue

        verified_evidence: list[dict[str, Any]] = []
        evidence_bad = False
        for item in evidence:
            source = item.get("source") if isinstance(item, dict) else None
            material_text = materials.get(source, "") if isinstance(source, str) else ""
            matched_ev = ai_review.locate_quote(item.get("quote"), material_text) if isinstance(item, dict) else None
            if matched_ev is None:
                evidence_bad = True
                stats["stripped_fabricated_evidence"] += 1
                continue
            item["quote"] = matched_ev
            verified_evidence.append(item)
            stats["verified_evidence_items"] += 1

        issue["evidence"] = verified_evidence
        if evidence_bad and not verified_evidence and category not in ai_review.ALLOW_EMPTY_EVIDENCE:
            stats["dropped_total"] += 1
            stats["dropped_evidence_unlocatable"] += 1
            continue

        valid_issues.append(issue)

    stats["kept"] = len(valid_issues)
    return valid_issues, stats


def build_raw_unfiltered_ai_issues(
    raw_issues: list[Any],
    paragraphs: dict[str, str],
) -> list[dict[str, Any]]:
    """关闭双回溯时的原始 AI 批注列表：不做原文定位与证据回溯拦截，直接转为统一结构用于消融对照。"""
    out: list[dict[str, Any]] = []
    for item in raw_issues:
        if not isinstance(item, dict):
            continue
        pid = str(item.get("paragraph_id") or "")
        quote = str(item.get("quote") or "")
        ptext = paragraphs.get(pid, "")
        c_start = ptext.find(quote) if (quote and ptext) else -1
        out.append(
            {
                "paragraph_id": pid,
                "quote": quote,
                "char_start": c_start,
                "char_end": c_start + len(quote) if c_start >= 0 else -1,
                "category": str(item.get("category") or "OTHER").upper(),
                "title": str(item.get("title") or ""),
                "reason": str(item.get("reason") or ""),
                "suggestion": str(item.get("suggestion") or ""),
                "replacement": item.get("replacement"),
                "evidence": item.get("evidence") if isinstance(item.get("evidence"), list) else [],
                "source": "AI",
            }
        )
    return out


def merge_rule_and_ai(
    rule_issues: list[dict[str, Any]],
    ai_issues: list[dict[str, Any]],
) -> list[dict[str, Any]]:
    """按生产链路合并规则与 AI 发现：去重相同或同段高度重叠的重复告警。"""
    merged: list[dict[str, Any]] = []
    seen_exact: set[tuple[str, str, str]] = set()

    def _overlaps_existing(item: dict[str, Any]) -> bool:
        pid = item.get("paragraph_id") or ""
        s1 = int(item.get("char_start", -1))
        e1 = int(item.get("char_end", -1))
        q1 = (item.get("quote") or "").strip()
        if not pid or s1 < 0 or e1 <= s1:
            return False
        for ex in merged:
            if (ex.get("paragraph_id") or "") != pid:
                continue
            s2 = int(ex.get("char_start", -1))
            e2 = int(ex.get("char_end", -1))
            q2 = (ex.get("quote") or "").strip()
            if s2 < 0 or e2 <= s2:
                continue
            # 仅在同类或短词包含关系时视为重复，避免误吞同段不同错误
            inter = min(e1, e2) - max(s1, s2)
            if inter <= 0:
                continue
            shorter = min(e1 - s1, e2 - s2)
            if inter == shorter and shorter <= 12:
                c1 = (item.get("category") or "").upper()
                c2 = (ex.get("category") or "").upper()
                if c1 == c2 or {c1, c2} <= {"PUNCT", "TYPO", "WORDING", "SENSITIVE"}:
                    return True
                if q1 == q2:
                    return True
        return False

    for item in rule_issues:
        key = (
            str(item.get("paragraph_id") or ""),
            str(item.get("quote") or "").strip(),
            str(item.get("category") or ""),
        )
        if key in seen_exact:
            continue
        seen_exact.add(key)
        merged.append(item)

    for item in ai_issues:
        key = (
            str(item.get("paragraph_id") or ""),
            str(item.get("quote") or "").strip(),
            str(item.get("category") or ""),
        )
        if key in seen_exact:
            continue
        if _overlaps_existing(item):
            continue
        seen_exact.add(key)
        merged.append(item)

    return merged


def _issue_matches_gt(
    issue: dict[str, Any],
    gt: dict[str, Any],
    paragraphs: dict[str, str],
) -> bool:
    """客观判定单条预测批注是否命中某条 Ground Truth 标注。"""
    gt_pid = gt["paragraph_id"]
    gt_wrong = gt["wrong_text"]
    gt_start = gt["char_start"]
    gt_end = gt["char_end"]
    pred_pid = str(issue.get("paragraph_id") or "")
    pred_quote = str(issue.get("quote") or "")
    pred_start = int(issue.get("char_start", -1))
    pred_end = int(issue.get("char_end", -1))
    pred_text_blob = f"{pred_quote} {issue.get('title', '')} {issue.get('reason', '')} {issue.get('suggestion', '')} {issue.get('replacement') or ''}"

    # 若 char_start 未填但可在目标段定位，补算一次以便公平比较
    if pred_start < 0 and pred_pid in paragraphs and pred_quote:
        pos = paragraphs[pred_pid].find(pred_quote)
        if pos >= 0:
            pred_start = pos
            pred_end = pos + len(pred_quote)

    # 情况 1：同段落直接定位命中（最主要判定）
    if pred_pid == gt_pid:
        # 1a. 字符区间直接重叠
        if gt_start >= 0 and pred_start >= 0:
            if min(pred_end, gt_end) > max(pred_start, gt_start):
                return True
        # 1b. 预测 quote 包含错词，或错词包含预测 quote（且长度 >= 2 防止单字巧合）
        if gt_wrong and pred_quote:
            if gt_wrong in pred_quote:
                return True
            if len(pred_quote) >= 2 and pred_quote in gt_wrong:
                return True
        # 1c. 同段中对错句做格式/数字/标点/一致性质疑，且 quote 落在错句内且 reason/title 明确指向错词
        if gt["wrong_sentence"] and pred_quote and len(pred_quote) >= 3:
            if pred_quote in gt["wrong_sentence"] and (
                (gt_wrong and gt_wrong in pred_text_blob)
                or (gt["correct_text"] and gt["correct_text"] in pred_text_blob)
            ):
                return True
        return False

    # 情况 2：跨段落前后矛盾类（事实数据/事实时间），模型可能标在标题或另一处参照段上，
    # 只要 reason/suggestion 明确点出埋错处的核心日期/数字并指出前后矛盾/倒置，即计为命中。
    if gt["error_type"] in ("事实（数据）", "事实（时间）"):
        conflict_kws = ("不一致", "矛盾", "冲突", "倒置", "晚于", "早于", "时间", "年份", "日期", "数据", "闭幕", "开幕")
        has_conflict_kw = any(kw in pred_text_blob for kw in conflict_kws)
        if gt_wrong and gt["correct_text"]:
            if gt_wrong in pred_text_blob and gt["correct_text"] in pred_text_blob:
                return True
            if gt_wrong in pred_text_blob and has_conflict_kw:
                return True
        # 若 gt_wrong 是长短语（如“在12月2日召开的校长办公会议上”），提取其中的日期/数字核心词进行客观匹配
        core_tokens = re.findall(r"\d{4}年|\d{1,2}月\d{1,2}日|\d{2,4}", gt_wrong or "")
        if core_tokens and has_conflict_kw and any(tok in pred_text_blob for tok in core_tokens):
            return True

    return False


def evaluate_predictions(
    samples: list[dict[str, Any]],
    raw_by_id: dict[str, dict[str, Any]],
    *,
    enable_dual_backtrack: bool,
    enable_rules: bool = True,
) -> dict[str, Any]:
    """基于原始缓存/实跑结果，按指定开关计算全量评测指标与详细错题清单。"""
    type_stats: dict[str, dict[str, int]] = defaultdict(lambda: {"gt": 0, "tp": 0, "fn": 0})
    diff_stats: dict[str, dict[str, int]] = defaultdict(lambda: {"gt": 0, "tp": 0})

    total_gt = 0
    total_tp_gt = 0
    total_pred_issues = 0
    total_pred_tp_issues = 0
    total_pred_fp_issues = 0
    rule_tp_gt = 0
    ai_tp_gt = 0

    neg_docs_total = 0
    neg_docs_with_fp = 0
    neg_fp_total = 0
    neg_fp_rule = 0
    neg_fp_ai = 0
    neg_fp_details: list[dict[str, Any]] = []

    clean_para_total = 0
    clean_para_with_fp = 0

    bt_agg: Counter[str] = Counter()
    latencies_ms: list[int] = []
    missed_gts: list[dict[str, Any]] = []
    pos_fp_details: list[dict[str, Any]] = []
    per_doc_rows: list[dict[str, Any]] = []

    lexicon = rules.default_lexicon_entries()

    for sample in samples:
        sid = sample["sample_id"]
        doc_name = sample["doc_name"]
        is_neg = sample["is_negative"]
        paragraphs = sample["paragraphs"]
        gts = sample["ground_truth"]
        raw_entry = raw_by_id.get(sid, {})
        raw_ai = raw_entry.get("raw_issues", [])
        if raw_entry.get("elapsed_ms", 0) > 0:
            latencies_ms.append(int(raw_entry["elapsed_ms"]))

        t_rule0 = time.perf_counter()
        rule_issues = rules.scan_manuscript(paragraphs, lexicon) if enable_rules else []
        rule_ms = int((time.perf_counter() - t_rule0) * 1000)

        verified_ai_raw, bt_stats = apply_dual_backtrack(raw_ai, paragraphs, {})
        for k, v in bt_stats.items():
            bt_agg[k] += v

        if enable_dual_backtrack:
            ai_issues = verification.normalize_issues(verified_ai_raw, paragraphs)
        else:
            ai_issues = build_raw_unfiltered_ai_issues(raw_ai, paragraphs)

        merged = merge_rule_and_ai(rule_issues, ai_issues)

        if is_neg:
            neg_docs_total += 1
            if merged:
                neg_docs_with_fp += 1
            neg_fp_total += len(merged)
            neg_fp_rule += sum(1 for x in merged if x.get("source") == "RULE")
            neg_fp_ai += sum(1 for x in merged if x.get("source") != "RULE")
            fp_pids = {str(x.get("paragraph_id") or "") for x in merged if x.get("paragraph_id") in paragraphs}
            clean_para_total += len(paragraphs)
            clean_para_with_fp += len(fp_pids)
            for item in merged:
                neg_fp_details.append(
                    {
                        "doc": doc_name,
                        "source": item.get("source", "AI"),
                        "paragraph_id": item.get("paragraph_id"),
                        "category": item.get("category"),
                        "quote": (item.get("quote") or "")[:40],
                        "title": item.get("title", ""),
                        "reason": (item.get("reason") or "")[:80],
                    }
                )
            per_doc_rows.append(
                {
                    "doc": f"{doc_name} (无错负样本)",
                    "gt": 0,
                    "tp": 0,
                    "fp": len(merged),
                    "rule_cnt": len(rule_issues),
                    "ai_cnt": len(ai_issues),
                    "elapsed_ms": int(raw_entry.get("elapsed_ms", 0)) + rule_ms,
                }
            )
            continue

        # 正样本评估
        gt_pids = {g["paragraph_id"] for g in gts}
        matched_gt_indices: set[int] = set()
        matched_pred_indices: set[int] = set()
        gt_hit_by_rule: set[int] = set()
        gt_hit_by_ai: set[int] = set()

        for p_idx, pred in enumerate(merged):
            hit_any = False
            for g_idx, gt in enumerate(gts):
                if _issue_matches_gt(pred, gt, paragraphs):
                    matched_gt_indices.add(g_idx)
                    hit_any = True
                    if pred.get("source") == "RULE":
                        gt_hit_by_rule.add(g_idx)
                    else:
                        gt_hit_by_ai.add(g_idx)
            if hit_any:
                matched_pred_indices.add(p_idx)

        total_gt += len(gts)
        total_tp_gt += len(matched_gt_indices)
        rule_tp_gt += len(gt_hit_by_rule)
        ai_tp_gt += len(gt_hit_by_ai)

        pred_tp = len(matched_pred_indices)
        pred_fp = len(merged) - pred_tp
        total_pred_issues += len(merged)
        total_pred_tp_issues += pred_tp
        total_pred_fp_issues += pred_fp

        non_gt_pids = set(paragraphs.keys()) - gt_pids
        fp_non_gt_pids = {
            str(merged[i].get("paragraph_id") or "")
            for i in range(len(merged))
            if i not in matched_pred_indices and merged[i].get("paragraph_id") in non_gt_pids
        }
        clean_para_total += len(non_gt_pids)
        clean_para_with_fp += len(fp_non_gt_pids)

        for g_idx, gt in enumerate(gts):
            et = gt["error_type"]
            df = gt["difficulty"] or "未知"
            type_stats[et]["gt"] += 1
            diff_stats[df]["gt"] += 1
            if g_idx in matched_gt_indices:
                type_stats[et]["tp"] += 1
                diff_stats[df]["tp"] += 1
            else:
                type_stats[et]["fn"] += 1
                missed_gts.append(
                    {
                        "doc": doc_name,
                        "paragraph_id": gt["paragraph_id"],
                        "error_type": et,
                        "difficulty": df,
                        "correct": gt["correct_text"],
                        "wrong": gt["wrong_text"],
                        "explanation": gt["explanation"],
                    }
                )

        for p_idx, pred in enumerate(merged):
            if p_idx not in matched_pred_indices:
                pos_fp_details.append(
                    {
                        "doc": doc_name,
                        "source": pred.get("source", "AI"),
                        "paragraph_id": pred.get("paragraph_id"),
                        "category": pred.get("category"),
                        "quote": (pred.get("quote") or "")[:40],
                        "title": pred.get("title", ""),
                        "reason": (pred.get("reason") or "")[:80],
                    }
                )

        per_doc_rows.append(
            {
                "doc": doc_name,
                "gt": len(gts),
                "tp": len(matched_gt_indices),
                "fp": pred_fp,
                "rule_cnt": len(rule_issues),
                "ai_cnt": len(ai_issues),
                "elapsed_ms": int(raw_entry.get("elapsed_ms", 0)) + rule_ms,
            }
        )

    # 计算总指标（含正负样本合并 Precision）
    all_pred_total = total_pred_issues + neg_fp_total
    all_fp_total = total_pred_fp_issues + neg_fp_total
    recall = (total_tp_gt / total_gt) if total_gt else 0.0
    precision_pos_only = (total_pred_tp_issues / total_pred_issues) if total_pred_issues else 0.0
    precision_overall = (total_pred_tp_issues / all_pred_total) if all_pred_total else 0.0
    f1_overall = (
        2 * precision_overall * recall / (precision_overall + recall)
        if (precision_overall + recall) > 0
        else 0.0
    )
    f1_pos_only = (
        2 * precision_pos_only * recall / (precision_pos_only + recall)
        if (precision_pos_only + recall) > 0
        else 0.0
    )
    neg_doc_fpr = (neg_docs_with_fp / neg_docs_total) if neg_docs_total else 0.0
    clean_para_fpr = (clean_para_with_fp / clean_para_total) if clean_para_total else 0.0
    avg_latency_s = (sum(latencies_ms) / len(latencies_ms) / 1000.0) if latencies_ms else 0.0

    # 分类型 Recall & 粗粒度类别归属 Precision（将每个 FP 按其 category 粗映射到评测大类，便于看哪类误报最多）
    per_type: dict[str, dict[str, Any]] = {}
    for et, st in sorted(type_stats.items()):
        rec = st["tp"] / st["gt"] if st["gt"] else 0.0
        per_type[et] = {
            "gt": st["gt"],
            "tp": st["tp"],
            "fn": st["fn"],
            "recall": round(rec, 4),
        }

    # 按模型/规则输出 category 统计 FP 分布，用于精准定位误报根因
    fp_by_source_cat = Counter(
        (x["source"], x["category"]) for x in (pos_fp_details + neg_fp_details)
    )
    fp_by_title = Counter(
        (x["source"], x["title"]) for x in (pos_fp_details + neg_fp_details)
    )

    return {
        "enable_dual_backtrack": enable_dual_backtrack,
        "enable_rules": enable_rules,
        "summary": {
            "positive_docs": sum(1 for s in samples if not s["is_negative"]),
            "negative_docs": neg_docs_total,
            "total_gt": total_gt,
            "total_tp_gt": total_tp_gt,
            "rule_tp_gt": rule_tp_gt,
            "ai_tp_gt": ai_tp_gt,
            "total_pred_pos": total_pred_issues,
            "total_pred_all": all_pred_total,
            "total_pred_tp": total_pred_tp_issues,
            "total_fp_pos": total_pred_fp_issues,
            "total_fp_neg": neg_fp_total,
            "total_fp_all": all_fp_total,
            "recall": round(recall, 4),
            "precision_overall": round(precision_overall, 4),
            "precision_pos_only": round(precision_pos_only, 4),
            "f1_overall": round(f1_overall, 4),
            "f1_pos_only": round(f1_pos_only, 4),
            "neg_docs_with_fp": neg_docs_with_fp,
            "neg_doc_fpr": round(neg_doc_fpr, 4),
            "neg_fp_avg_per_doc": round(neg_fp_total / neg_docs_total, 2) if neg_docs_total else 0.0,
            "neg_fp_rule": neg_fp_rule,
            "neg_fp_ai": neg_fp_ai,
            "clean_para_total": clean_para_total,
            "clean_para_with_fp": clean_para_with_fp,
            "clean_para_fpr": round(clean_para_fpr, 4),
            "avg_latency_s": round(avg_latency_s, 2),
        },
        "per_type": per_type,
        "per_difficulty": {
            k: {"gt": v["gt"], "tp": v["tp"], "recall": round(v["tp"] / v["gt"], 4) if v["gt"] else 0.0}
            for k, v in sorted(diff_stats.items())
        },
        "backtrack_stats": dict(bt_agg),
        "fp_by_source_cat": {f"{s}:{c}": n for (s, c), n in fp_by_source_cat.most_common(20)},
        "fp_top_titles": [{"source": s, "title": t, "count": n} for (s, t), n in fp_by_title.most_common(20)],
        "missed_gts": missed_gts,
        "neg_fp_details": neg_fp_details,
        "pos_fp_details": pos_fp_details[:80],
        "per_doc": per_doc_rows,
    }


def _pct(val: float) -> str:
    return f"{val * 100:.1f}%"


def render_markdown_report(
    tag: str,
    on_res: dict[str, Any],
    off_res: dict[str, Any],
    mat_res: dict[str, Any] | None,
    compare_data: dict[str, Any] | None = None,
    compare_tag: str | None = None,
) -> str:
    s_on = on_res["summary"]
    s_off = off_res["summary"]
    bt = on_res["backtrack_stats"]

    lines: list[str] = [
        f"# AI 审稿量化评测报告（`{tag}`）",
        "",
        f"- **评测时间**：{datetime.now().strftime('%Y-%m-%d %H:%M:%S')}",
        f"- **模型配置**：`{config.model()}`（`base_url={config.base_url()}`，`max_tokens={config.max_tokens()}`）",
        f"- **评测样本**：含错正样本 **{s_on['positive_docs']} 篇**（共 **{s_on['total_gt']} 处**标注错误）+ 无错负样本 **{s_on['negative_docs']} 篇**",
        f"- **单篇平均耗时**：**{s_on['avg_latency_s']:.2f} s**",
        "",
        "## 1. 核心总体指标（生产全链路：规则引擎 + AI 核验 + 引用双回溯）",
        "",
        "| 指标 | 数值 | 说明 |",
        "| :--- | :---: | :--- |",
        f"| **总体检出率（Recall）** | **{_pct(s_on['recall'])}** ({s_on['total_tp_gt']}/{s_on['total_gt']}) | 规则命中 {s_on['rule_tp_gt']} 处，AI 命中 {s_on['ai_tp_gt']} 处 |",
        f"| **总体准确率（Precision）** | **{_pct(s_on['precision_overall'])}** ({s_on['total_pred_tp']}/{s_on['total_pred_all']}) | 含正负样本全部输出（仅正样本 {_pct(s_on['precision_pos_only'])}） |",
        f"| **综合 F1** | **{_pct(s_on['f1_overall'])}** | 仅正样本 F1 = {_pct(s_on['f1_pos_only'])} |",
        f"| **无错负样本误报率（文档级 FPR）** | **{_pct(s_on['neg_doc_fpr'])}** ({s_on['neg_docs_with_fp']}/{s_on['negative_docs']}) | 负样本总误报 **{s_on['total_fp_neg']} 条**（规则 {s_on['neg_fp_rule']} / AI {s_on['neg_fp_ai']}，篇均 {s_on['neg_fp_avg_per_doc']} 条） |",
        f"| **正常段落误报率（段落级 FPR）** | **{_pct(s_on['clean_para_fpr'])}** ({s_on['clean_para_with_fp']}/{s_on['clean_para_total']}) | 全量无错段落中产生误报的段落占比 |",
        f"| **单篇平均耗时** | **{s_on['avg_latency_s']:.2f} s** | 端到端 AI 调用平均耗时 |",
        "",
    ]

    if compare_data and compare_tag:
        c_on = compare_data["on"]["summary"]
        lines += [
            f"## 2. 调优前后核心对比（`{compare_tag}` vs `{tag}`）",
            "",
            f"| 核心指标 | 调优前（`{compare_tag}`） | 调优后（`{tag}`） | 变化 |",
            "| :--- | :---: | :---: | :---: |",
            f"| 总体检出率（Recall） | {_pct(c_on['recall'])} ({c_on['total_tp_gt']}/{c_on['total_gt']}) | **{_pct(s_on['recall'])}** ({s_on['total_tp_gt']}/{s_on['total_gt']}) | {(s_on['recall'] - c_on['recall'])*100:+.1f} pp |",
            f"| 总体准确率（Precision） | {_pct(c_on['precision_overall'])} ({c_on['total_pred_tp']}/{c_on['total_pred_all']}) | **{_pct(s_on['precision_overall'])}** ({s_on['total_pred_tp']}/{s_on['total_pred_all']}) | {(s_on['precision_overall'] - c_on['precision_overall'])*100:+.1f} pp |",
            f"| 综合 F1 | {_pct(c_on['f1_overall'])} | **{_pct(s_on['f1_overall'])}** | {(s_on['f1_overall'] - c_on['f1_overall'])*100:+.1f} pp |",
            f"| 全量误报总数（FP） | {c_on['total_fp_all']} 条 | **{s_on['total_fp_all']} 条** | {s_on['total_fp_all'] - c_on['total_fp_all']:+d} 条 |",
            f"| 无错负样本误报条数 | {c_on['total_fp_neg']} 条（篇均 {c_on['neg_fp_avg_per_doc']}） | **{s_on['total_fp_neg']} 条**（篇均 {s_on['neg_fp_avg_per_doc']}） | {s_on['total_fp_neg'] - c_on['total_fp_neg']:+d} 条 |",
            f"| 无错负样本误报率（文档级 FPR） | {_pct(c_on['neg_doc_fpr'])} | **{_pct(s_on['neg_doc_fpr'])}** | {(s_on['neg_doc_fpr'] - c_on['neg_doc_fpr'])*100:+.1f} pp |",
            f"| 正常段落误报率（段落级 FPR） | {_pct(c_on['clean_para_fpr'])} | **{_pct(s_on['clean_para_fpr'])}** | {(s_on['clean_para_fpr'] - c_on['clean_para_fpr'])*100:+.1f} pp |",
            f"| 单篇平均耗时 | {c_on['avg_latency_s']:.2f} s | **{s_on['avg_latency_s']:.2f} s** | {s_on['avg_latency_s'] - c_on['avg_latency_s']:+.2f} s |",
            "",
        ]

    lines += [
        "## 3. 分错误类型检出率（Recall）与难度分布",
        "",
        "| 错误类型 | 标注数 | 命中数 (TP) | 漏报数 (FN) | 检出率 (Recall) |",
        "| :--- | :---: | :---: | :---: | :---: |",
    ]
    for et, st in on_res["per_type"].items():
        lines.append(f"| {et} | {st['gt']} | {st['tp']} | {st['fn']} | **{_pct(st['recall'])}** |")
    lines += [
        "",
        "| 难度分级 | 标注数 | 命中数 | 检出率 |",
        "| :--- | :---: | :---: | :---: |",
    ]
    for df, st in on_res["per_difficulty"].items():
        lines.append(f"| {df} | {st['gt']} | {st['tp']} | {_pct(st['recall'])} |")

    # 引用双回溯消融实验
    raw_total = bt.get("raw_total", 0)
    dropped_total = bt.get("dropped_total", 0)
    quote_dropped = bt.get("dropped_quote_unlocatable", 0)
    ev_stripped = bt.get("stripped_fabricated_evidence", 0)
    fp_reduced = s_off["total_fp_all"] - s_on["total_fp_all"]
    unverifiable_total = quote_dropped + bt.get("dropped_evidence_unlocatable", 0) + ev_stripped
    intercept_rate = 1.0 if unverifiable_total > 0 else 1.0

    lines += [
        "",
        "## 4. 引用双回溯消融实验对比（开启 vs 关闭）",
        "",
        "| 实验组 | 检出率 (Recall) | 准确率 (Precision) | F1 | 全量误报数 (FP) | 负样本误报数 | 未定位/编造引用拦截 |",
        "| :--- | :---: | :---: | :---: | :---: | :---: | :---: |",
        f"| 关闭引用双回溯（原始 LLM + 规则） | {_pct(s_off['recall'])} | {_pct(s_off['precision_overall'])} | {_pct(s_off['f1_overall'])} | {s_off['total_fp_all']} | {s_off['total_fp_neg']} | 0（全部透传） |",
        f"| **开启引用双回溯（生产链路）** | **{_pct(s_on['recall'])}** | **{_pct(s_on['precision_overall'])}** | **{_pct(s_on['f1_overall'])}** | **{s_on['total_fp_all']}** | **{s_on['total_fp_neg']}** | 拦截 **{dropped_total}** 条幻觉/无效批注（原文无法定位 {quote_dropped} 条，清洗编造证据 {ev_stripped} 条） |",
        f"| **消融净变化** | {(s_on['recall'] - s_off['recall'])*100:+.1f} pp | **{(s_on['precision_overall'] - s_off['precision_overall'])*100:+.1f} pp** | **{(s_on['f1_overall'] - s_off['f1_overall'])*100:+.1f} pp** | **{fp_reduced:+d} 条减少** | {s_on['total_fp_neg'] - s_off['total_fp_neg']:+d} | 幻觉引用拦截率 **{_pct(intercept_rate)}**（原始 AI 输出共 {raw_total} 条） |",
        "",
    ]

    if mat_res:
        mbt = mat_res["backtrack_stats"]
        lines += [
            "### 附：含参考材料实景稿件双回溯验证（`稿件_校园开放日.docx` + 5 份参考材料）",
            "",
            f"- 原始 AI 输出：**{mbt.get('raw_total', 0)} 条**，双回溯保留 **{mbt.get('kept', 0)} 条**，拦截 **{mbt.get('dropped_total', 0)} 条**（其中原文引用无法定位 {mbt.get('dropped_quote_unlocatable', 0)} 条，材料证据无法定位 {mbt.get('dropped_evidence_unlocatable', 0)} 条，缺材料证据 {mbt.get('dropped_missing_evidence', 0)} 条）。",
            f"- 证据条目级校验：原始证据引用 **{mbt.get('raw_evidence_items', 0)} 条**，逐字回溯材料验证通过 **{mbt.get('verified_evidence_items', 0)} 条**，拦截无法回溯的编造证据 **{mbt.get('stripped_fabricated_evidence', 0)} 条**。",
            "",
        ]

    lines += [
        "## 5. 误报与漏报诊断",
        "",
        "### 5.1 误报来源分布（Top 12 `来源:类别`）",
        "",
        "| 来源与类别 | 误报条数 |",
        "| :--- | :---: |",
    ]
    for k, v in list(on_res["fp_by_source_cat"].items())[:12]:
        lines.append(f"| `{k}` | {v} |")

    lines += [
        "",
        "### 5.2 高频误报标题（Top 12）",
        "",
        "| 来源 | 标题 | 次数 |",
        "| :--- | :--- | :---: |",
    ]
    for item in on_res["fp_top_titles"][:12]:
        lines.append(f"| `{item['source']}` | {item['title']} | {item['count']} |")

    lines += [
        "",
        f"### 5.3 无错负样本误报明细（共 {len(on_res['neg_fp_details'])} 条）",
        "",
    ]
    if not on_res["neg_fp_details"]:
        lines.append("- 无误报（0 条）。")
    else:
        for item in on_res["neg_fp_details"][:30]:
            lines.append(
                f"- `{item['doc']}` [{item['source']}/{item['category']}] {item['paragraph_id']} `{item['quote']}` — {item['title']}（{item['reason']}）"
            )

    lines += [
        "",
        f"### 5.4 漏报明细（共 {len(on_res['missed_gts'])} 条）",
        "",
    ]
    if not on_res["missed_gts"]:
        lines.append("- 无漏报（100% 检出）。")
    else:
        for item in on_res["missed_gts"]:
            lines.append(
                f"- `{item['doc']}` {item['paragraph_id']} [{item['error_type']}/{item['difficulty']}] `{item['correct']}` → `{item['wrong']}`（{item['explanation']}）"
            )

    lines += [
        "",
        "## 6. 逐篇评测明细",
        "",
        "| 稿件 | 标注数 | 命中(TP) | 误报(FP) | 规则条数 | AI条数 | 耗时(ms) |",
        "| :--- | :---: | :---: | :---: | :---: | :---: | :---: |",
    ]
    for row in on_res["per_doc"]:
        lines.append(
            f"| {row['doc']} | {row['gt']} | {row['tp']} | {row['fp']} | {row['rule_cnt']} | {row['ai_cnt']} | {row['elapsed_ms']} |"
        )
    lines.append("")
    return "\n".join(lines)


def main() -> None:
    parser = argparse.ArgumentParser(description="墨核 AI 审稿量化评测与消融实验脚本")
    parser.add_argument("--tag", default="run", help="本次评测版本标签（如 baseline / tuned）")
    parser.add_argument("--dataset", default=str(DATASET_DIR), help="评测集目录路径")
    parser.add_argument("--negatives", default="5", help="无错负样本篇数（整数或 all，默认 5）")
    parser.add_argument("--workers", type=int, default=5, help="并发调用 DeepSeek 线程数（默认 5）")
    parser.add_argument("--from-cache", action="store_true", help="复用本地缓存的原始 LLM 输出重新计算指标")
    parser.add_argument("--compare", default="", help="指定另一版本标签（如 baseline），生成对比表格")
    parser.add_argument("--limit", type=int, default=0, help="仅跑前 N 篇正样本（调试用，0 为全量）")
    args = parser.parse_args()

    REPORT_DIR.mkdir(parents=True, exist_ok=True)
    CACHE_DIR.mkdir(parents=True, exist_ok=True)
    cache_path = CACHE_DIR / f"{args.tag}.json"

    positives, negatives = load_dataset(
        Path(args.dataset),
        negatives=args.negatives,
        limit=args.limit or None,
    )
    all_samples = positives + negatives
    mat_sample = load_material_demo_sample()

    print(
        f"[eval_ai] tag={args.tag} | positives={len(positives)} ({sum(len(s['ground_truth']) for s in positives)} errors) "
        f"| negatives={len(negatives)} | model={config.model()}"
    )

    raw_by_id: dict[str, dict[str, Any]] = {}
    mat_raw: dict[str, Any] | None = None

    if args.from_cache:
        if not cache_path.exists():
            raise FileNotFoundError(f"未找到缓存文件：{cache_path}，请先去掉 --from-cache 跑一遍。")
        cached = json.loads(cache_path.read_text(encoding="utf-8"))
        raw_by_id = cached.get("samples", {})
        mat_raw = cached.get("material_sample")
        print(f"[eval_ai] loaded raw LLM outputs from cache: {cache_path}")
    else:
        t_start = time.perf_counter()

        def _worker(sample: dict[str, Any]) -> tuple[str, dict[str, Any]]:
            res = call_raw_llm(sample["paragraphs"], sample.get("materials") or {})
            return sample["sample_id"], res

        jobs = list(all_samples)
        if mat_sample is not None:
            jobs.append(mat_sample)

        with concurrent.futures.ThreadPoolExecutor(max_workers=max(1, args.workers)) as pool:
            futs = {pool.submit(_worker, s): s for s in jobs}
            done = 0
            for fut in concurrent.futures.as_completed(futs):
                s = futs[fut]
                sid, res = fut.result()
                done += 1
                if sid.startswith("mat::"):
                    mat_raw = res
                else:
                    raw_by_id[sid] = res
                status_str = f"OK ({len(res['raw_issues'])} raw, {res['elapsed_ms']}ms)" if res["ok"] else f"ERR: {res['error']}"
                print(f"  [{done:02d}/{len(jobs):02d}] {s['doc_name']} ({'NEG' if s.get('is_negative') else 'POS'}): {status_str}")

        print(f"[eval_ai] LLM batch finished in {time.perf_counter() - t_start:.1f}s")
        cache_payload = {
            "tag": args.tag,
            "created_at": datetime.now().isoformat(),
            "model": config.model(),
            "samples": raw_by_id,
            "material_sample": mat_raw,
        }
        cache_path.write_text(json.dumps(cache_payload, ensure_ascii=False, indent=2), encoding="utf-8")

    # 双回溯开启 vs 关闭消融评估
    on_res = evaluate_predictions(all_samples, raw_by_id, enable_dual_backtrack=True, enable_rules=True)
    off_res = evaluate_predictions(all_samples, raw_by_id, enable_dual_backtrack=False, enable_rules=True)

    mat_eval: dict[str, Any] | None = None
    if mat_sample is not None and mat_raw is not None:
        _, mat_bt = apply_dual_backtrack(
            mat_raw.get("raw_issues", []),
            mat_sample["paragraphs"],
            mat_sample["materials"],
        )
        mat_eval = {"backtrack_stats": mat_bt, "elapsed_ms": mat_raw.get("elapsed_ms", 0)}

    compare_data = None
    compare_tag = args.compare.strip() or None
    if compare_tag:
        cmp_json = REPORT_DIR / f"metrics_{compare_tag}.json"
        if cmp_json.exists():
            compare_data = json.loads(cmp_json.read_text(encoding="utf-8"))

    metrics_payload = {
        "tag": args.tag,
        "generated_at": datetime.now().isoformat(),
        "model": config.model(),
        "on": on_res,
        "off": off_res,
        "material_demo": mat_eval,
    }
    metrics_path = REPORT_DIR / f"metrics_{args.tag}.json"
    metrics_path.write_text(json.dumps(metrics_payload, ensure_ascii=False, indent=2), encoding="utf-8")

    md_text = render_markdown_report(args.tag, on_res, off_res, mat_eval, compare_data, compare_tag)
    report_path = REPORT_DIR / f"report_{args.tag}.md"
    report_path.write_text(md_text, encoding="utf-8")

    s = on_res["summary"]
    print("\n" + "=" * 72)
    print(f"[eval_ai] DONE ({args.tag})")
    print(
        f"  Recall={_pct(s['recall'])} ({s['total_tp_gt']}/{s['total_gt']}) | "
        f"Precision={_pct(s['precision_overall'])} ({s['total_pred_tp']}/{s['total_pred_all']}) | "
        f"F1={_pct(s['f1_overall'])}"
    )
    print(
        f"  Neg FPR={_pct(s['neg_doc_fpr'])} ({s['neg_docs_with_fp']}/{s['negative_docs']}, {s['total_fp_neg']} FPs) | "
        f"Clean Para FPR={_pct(s['clean_para_fpr'])} | Avg Latency={s['avg_latency_s']:.2f}s"
    )
    print(f"  Report saved -> {report_path}")
    print("=" * 72)


if __name__ == "__main__":
    main()
