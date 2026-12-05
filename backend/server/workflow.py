"""演示账号与审核链状态规则。

口径以《前端重构文档》为准，旧的固定三级设定作废：
  * 审核链：写稿人送审时选定第一位审稿人，之后每位审稿人自行选定下一位，
    级次由入链顺序生成，不预先固定谁是一审二审。
  * 签发权下放：链上每一位审稿人都能签发；签发即流程终点，之后不再有发布环节。
  * 署名行按实际入链成员与级次动态生成，不再写死"初审/复审/终审"三个人。
旧字段（current_step / passed_steps / signers）继续保留，保证旧客户端与旧数据能读。
"""

import hashlib
import hmac
import json
import time
from typing import Annotated, Any

from fastapi import Depends, Header, HTTPException
from pydantic import BaseModel, Field

from . import config

ACCOUNTS = {
    "WRITER": "林小舟",
    "REVIEW_L1": "沈佳",
    "REVIEW_L2": "顾言",
    "FINAL": "郑毅",
}
STEPS = ("FIRST", "SECOND", "FINAL")
REVIEWERS = dict(zip(STEPS, ("REVIEW_L1", "REVIEW_L2", "FINAL")))
SUBMISSION_ACTIONS = ("SUBMIT", "RESUBMIT")
SESSION_SECONDS = 8 * 60 * 60

# 级次文案：前三审沿用"初审/复审/终审"，再往后按"第 N 审"继续编号。
LEVEL_LABELS = {1: "初审", 2: "复审", 3: "终审"}


class LoginRequest(BaseModel):
    role: str
    password: str = Field(max_length=256)


class AdoptionRequest(BaseModel):
    """AI 建议的处置记录。复制与一键采用都要留痕，采用后允许撤销。"""

    version: int = Field(ge=1)
    action: str = Field(default="ADOPT", max_length=16)
    issue_id: str = Field(default="", max_length=64)
    paragraph_id: str | None = None
    quote: str | None = Field(default=None, max_length=4000)
    suggestion: str = Field(default="", max_length=4000)


class ActionRequest(BaseModel):
    action: str
    version: int = Field(ge=1)
    note: str = Field(default="", max_length=2000)
    paragraph_id: str | None = None
    quote: str | None = Field(default=None, max_length=4000)
    channel: str = "SCHOOL_SITE"
    # 送下一审时选定的下一位审稿人实名；不传则走旧的固定顺序兜底。
    next_reviewer: str | None = Field(default=None, max_length=64)


def _signature(message: str, password: str) -> str:
    return hmac.new(password.encode(), message.encode(), hashlib.sha256).hexdigest()


def login(request: LoginRequest) -> dict[str, str]:
    password = config.demo_password()
    if not password:
        raise HTTPException(503, "后端尚未配置 WORKBENCH_DEMO_PASSWORD")
    if request.role not in ACCOUNTS or not hmac.compare_digest(request.password.encode(), password.encode()):
        raise HTTPException(401, "演示角色或口令有误")
    message = f"{request.role}.{int(time.time()) + SESSION_SECONDS}"
    return {"token": f"{message}.{_signature(message, password)}", "name": ACCOUNTS[request.role]}


def account(authorization: Annotated[str | None, Header()] = None) -> str | None:
    if authorization is None:
        return None
    scheme, _, token = authorization.partition(" ")
    role, _, signed = token.partition(".")
    expiration, _, signature = signed.partition(".")
    password = config.demo_password()
    if (
        scheme.lower() != "bearer"
        or not password
        or role not in ACCOUNTS
        or not expiration.isascii()
        or not expiration.isdecimal()
        or len(expiration) > 12
        or int(expiration) <= time.time()
        or not hmac.compare_digest(signature.encode(), _signature(f"{role}.{expiration}", password).encode())
    ):
        raise HTTPException(401, "会话无效，请重新进入角色")
    return role


Account = Annotated[str | None, Depends(account)]


# ------------------------------------------------------------------ 审核链


def level_label(level: int) -> str:
    return LEVEL_LABELS.get(level, f"第{level}审")


def _actor_name(role: str | None) -> str:
    return ACCOUNTS.get(role or "", "未知")


def reviewer_pool() -> list[dict[str, str]]:
    """送审可选的下一位审稿人实名名单。

    backend/data/reviewers.json 存在时以它为准（便于演示时增减人员），
    缺省回落到内置的三个演示审稿人账号。
    """
    path = config.data_dir() / "reviewers.json"
    if path.is_file():
        try:
            items = json.loads(path.read_text(encoding="utf-8"))
            pool = [
                {"role": str(item["role"]), "name": str(item["name"])}
                for item in items
                if isinstance(item, dict) and item.get("role") and item.get("name")
            ]
            if pool:
                return pool
        except (json.JSONDecodeError, KeyError, TypeError):
            pass
    return [{"role": role, "name": ACCOUNTS[role]} for role in REVIEWERS.values()]


def reviewer_role(name: str) -> str | None:
    """按实名找回账号角色；前端只传实名，不让它关心内部账号名。"""
    cleaned = (name or "").strip()
    if not cleaned:
        return None
    return next((item["role"] for item in reviewer_pool() if item["name"] == cleaned), None)


def review_chain(record: dict[str, Any]) -> list[dict[str, Any]]:
    """审核链上的审稿人节点，按入链顺序带级次。

    优先读 record["chain"]（新记录建链时写入）；旧记录没有该字段时，
    从流转记录里按 PASS / SIGN 的先后还原，保证历史稿件也能读出链。
    """
    stored = record.get("chain")
    if isinstance(stored, list) and stored:
        return [
            {
                "level": index,
                "level_label": level_label(index),
                "role": item.get("role"),
                "name": item.get("name") or _actor_name(item.get("role")),
                "joined_at": item.get("joined_at"),
                "status": item.get("status", "PENDING"),
            }
            for index, item in enumerate(stored, start=1)
        ]
    restored: list[dict[str, Any]] = []
    for event in record.get("timeline", []):
        if event.get("action") not in ("PASS", "SIGN"):
            continue
        if any(item["role"] == event.get("role") for item in restored):
            continue
        restored.append({"role": event.get("role"), "name": event.get("actor"), "joined_at": event.get("at")})
    return [
        {**item, "level": index, "level_label": level_label(index), "status": "DONE"}
        for index, item in enumerate(restored, start=1)
    ]


def chain_members(record: dict[str, Any]) -> list[dict[str, Any]]:
    """流转记录里的"审核链成员"：写稿人 + 各审稿人，按入链顺序。"""
    owner = record.get("owner")
    members: list[dict[str, Any]] = []
    if owner:
        members.append({
            "level": 0,
            "level_label": "写稿人",
            "role": owner,
            "name": _actor_name(owner),
            "joined_at": record.get("created_at"),
            "status": "OWNER",
        })
    return members + review_chain(record)


def handler_of(record: dict[str, Any]) -> dict[str, Any] | None:
    """当前处理人。旧记录没有 handler 字段时，按 current_step 反推。"""
    handler = record.get("handler")
    if isinstance(handler, dict) and handler.get("role"):
        level = handler.get("level")
        return {
            "level": level,
            "level_label": level_label(int(level)) if level else "",
            "role": handler["role"],
            "name": handler.get("name") or _actor_name(handler["role"]),
        }
    if record.get("status") != "IN_REVIEW":
        return None
    role = REVIEWERS.get(record.get("current_step") or "")
    if not role:
        return None
    level = len(review_chain(record)) + 1
    return {"level": level, "level_label": level_label(level), "role": role, "name": _actor_name(role)}


def chain_summary(record: dict[str, Any]) -> str:
    return " → ".join(item["name"] for item in chain_members(record))


def sign_line(record: dict[str, Any]) -> str:
    """署名行：按实际参与链的审稿人与级次动态生成，不再写死三审。"""
    return "　".join(f"{item['level_label']}：{item['name']}" for item in review_chain(record))


def _node_for(record: dict[str, Any], role: str, timestamp: str) -> tuple[dict[str, Any], int]:
    """取该角色的链节点（已在链上就复用，保证级次稳定），返回节点与级次。"""
    chain = record.setdefault("chain", [])
    node = next((item for item in chain if item.get("role") == role), None)
    if node is None:
        node = {"role": role, "name": _actor_name(role), "joined_at": timestamp, "status": "PENDING"}
        chain.append(node)
    node["status"] = "PENDING"
    return node, chain.index(node) + 1


def _set_handler(record: dict[str, Any], step: str | None, timestamp: str) -> None:
    role = REVIEWERS.get(step or "")
    if not role:
        record["handler"] = None
        return
    node, level = _node_for(record, role, timestamp)
    record["handler"] = {"level": level, "role": role, "name": node["name"]}


def _mark_node(record: dict[str, Any], status: str) -> None:
    handler = record.get("handler") or {}
    for item in record.get("chain", []):
        if item.get("role") == handler.get("role"):
            item["status"] = status
            return


def _advance(record: dict[str, Any], next_reviewer: str | None, version: int, timestamp: str) -> None:
    """通过并转交：优先用显式选定的下一位审稿人；没传就走旧的固定顺序兜底。"""
    step = record.get("current_step")
    role: str | None = None
    if next_reviewer:
        role = reviewer_role(next_reviewer) or REVIEWERS.get(next_reviewer.strip().upper())
        if not role:
            raise HTTPException(422, "选定的审稿人不在审稿人名单里")
    if role is None:
        index = STEPS.index(step) + 1 if step in STEPS else len(STEPS)
        role = REVIEWERS[STEPS[index]] if index < len(STEPS) else None
    if role is None:
        # 后面没有人可转交了：按"签发权下放"，这一次通过即等同定稿。
        record.update(status="SIGNED", current_step=None, signed_version=version, handler=None)
        return
    node, level = _node_for(record, role, timestamp)
    step_name = next((name for name, candidate in REVIEWERS.items() if candidate == role), None) or f"CHAIN-{level}"
    record.update(current_step=step_name, handler={"level": level, "role": role, "name": node["name"]})


def can_read(record: dict[str, Any], role: str | None) -> bool:
    owner = record.get("owner")
    if not owner:
        return role is None and not config.demo_password()
    return role == owner or (role in REVIEWERS.values() and record["status"] != "DRAFT")


def ensure_read(record: dict[str, Any], role: str | None) -> None:
    if not can_read(record, role):
        raise HTTPException(401 if role is None else 403, "当前角色不能访问这篇稿件")


def ensure_author(record: dict[str, Any], role: str | None) -> None:
    ensure_read(record, role)
    if role != record.get("owner"):
        raise HTTPException(403, "只有作者能上传新版")
    if record.get("status", "DRAFT") not in ("DRAFT", "RETURNED"):
        raise HTTPException(409, "只有草稿或已退回稿件可以上传新版")


def allowed_actions(record: dict[str, Any], role: str | None) -> list[str]:
    if role is None:
        return []
    status = record.get("status")
    if role == record.get("owner") and status == "DRAFT":
        return ["SUBMIT", "DELETE"]
    if role == record.get("owner") and status == "RETURNED":
        return ["RESUBMIT"]
    if status == "IN_REVIEW":
        handler = handler_of(record)
        if handler and handler["role"] == role:
            # 签发权下放：链上每一位审稿人都能签发，不再只属于终审。
            return ["COMMENT", "RETURN", "PASS", "SIGN"]
    return []


def latest_return(record: dict[str, Any]) -> dict[str, Any] | None:
    return next((event for event in reversed(record.get("timeline", [])) if event["action"] == "RETURN"), None)


def submitted_version_numbers(record: dict[str, Any]) -> dict[int, int]:
    """按成功送审的顺序分配版号；旧稿件也可以直接沿用其流转记录。"""
    numbers: dict[int, int] = {}
    for event in record.get("timeline", []):
        if event["action"] in SUBMISSION_ACTIONS:
            numbers.setdefault(event["version"], len(numbers) + 1)
    return numbers


def transition(
    record: dict[str, Any], role: str, request: ActionRequest, timestamp: str,
) -> dict[str, Any]:
    """变更当前稿件，并把动作、位置和版本保存在同一条记录中。"""
    action = request.action
    if action not in allowed_actions(record, role):
        raise HTTPException(403, "当前角色或审核环节不能执行此操作")
    version = request.version
    step = record["current_step"]
    note = request.note.strip()
    if action in ("RETURN", "COMMENT") and not note:
        raise HTTPException(422, "请填写审核意见")

    event = {
        "action": action, "role": role, "actor": ACCOUNTS[role], "at": timestamp,
        "version": version, "step": step, "note": note,
        "paragraph_id": request.paragraph_id, "quote": request.quote,
    }
    if action in SUBMISSION_ACTIONS:
        if request.channel not in ("COLLEGE_WECHAT", "SCHOOL_SITE", "INNER_NOTICE"):
            raise HTTPException(422, "发布渠道无效")
        returned = latest_return(record)
        if action == "RESUBMIT" and (returned is None or version <= returned["version"]):
            raise HTTPException(409, "请先上传退回后的新版稿件")
        step = "FIRST" if action == "SUBMIT" else returned["step"]
        record.update(status="IN_REVIEW", current_step=step, channel=request.channel, return_note=None)
        event["step"] = step
        _set_handler(record, step, timestamp)
    elif action == "RETURN":
        _mark_node(record, "RETURNED")
        record.update(status="RETURNED", return_note=note, handler=None)
    elif action == "PASS":
        record["passed_steps"].append(step)
        _mark_node(record, "DONE")
        _advance(record, request.next_reviewer, version, timestamp)
    elif action == "SIGN":
        record["passed_steps"].append(step)
        _mark_node(record, "SIGNED")
        record.update(status="SIGNED", current_step=None, signed_version=version, handler=None)
    if action in ("RETURN", "COMMENT"):
        record["comments"].append({**event, "id": str(len(record["timeline"]) + 1)})
    record["timeline"].append(event)
    record["updated_at"] = timestamp
    return event


def record_adoption(
    record: dict[str, Any], role: str, request: "AdoptionRequest", timestamp: str,
) -> dict[str, Any]:
    """登记 AI 建议的处置（复制 / 一键采用 / 撤销采用）。

    §3.3.5 要求无论用哪种方式都留下记录：问题标识、原句、建议内容、处置方式、处置人与时间。
    采用后原文的替换由客户端写入新版正文，这里只负责把账记清楚、可追溯、可撤销。
    """
    mode = (request.action or "ADOPT").strip().upper()
    if mode not in ("COPY", "ADOPT", "UNDO"):
        raise HTTPException(422, "处置方式只能是 COPY / ADOPT / UNDO")
    actor = _actor_name(role)
    if mode == "UNDO":
        target = next(
            (
                item for item in reversed(record.get("adoptions", []))
                if item.get("issue_id") == request.issue_id and item.get("mode") == "ADOPT"
                and not item.get("undone_at")
            ),
            None,
        )
        if target is None:
            raise HTTPException(404, "没有找到可撤销的采用记录")
        target["undone_at"] = timestamp
        target["undone_by"] = actor
        return target
    entry = {
        "issue_id": request.issue_id,
        "version": request.version,
        "paragraph_id": request.paragraph_id,
        "quote": request.quote,
        "suggestion": request.suggestion,
        "mode": mode,
        "role": role,
        "actor": actor,
        "at": timestamp,
    }
    record.setdefault("adoptions", []).append(entry)
    # 采纳是"链成员可见"的动作，按 §4.4 一并写进流转记录。
    record.setdefault("timeline", []).append({
        "action": "ADOPT" if mode == "ADOPT" else "COPY_SUGGESTION",
        "role": role,
        "actor": actor,
        "at": timestamp,
        "version": request.version,
        "step": record.get("current_step"),
        "note": (request.quote or "")[:200],
        "paragraph_id": request.paragraph_id,
        "quote": request.quote,
    })
    return entry
