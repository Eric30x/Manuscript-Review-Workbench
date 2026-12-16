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
from .team_contacts import MEMBER_PREFIX, TeamContactStore, verify_password

ACCOUNT_PROFILES: list[dict[str, str]] = [
    {
        "role": "WRITER",
        "name": "林小舟",
        "title": "写稿人",
        "duty": "起草稿件、AI 自检、送审与退回修改",
        "initial": "林",
    },
    {
        "role": "REVIEW_L1",
        "name": "沈佳",
        "title": "编辑",
        "duty": "文字把关、动态转交下一审或直接签发",
        "initial": "沈",
    },
    {
        "role": "REVIEW_L2",
        "name": "顾言",
        "title": "指导老师",
        "duty": "核验导向与事实口径、退回修改或签发",
        "initial": "顾",
    },
    {
        "role": "FINAL",
        "name": "郑毅",
        "title": "负责人",
        "duty": "统筹复核风险稿件、终审签发定稿",
        "initial": "郑",
    },
]

ACCOUNTS = {item["role"]: item["name"] for item in ACCOUNT_PROFILES}
STEPS = ("FIRST", "SECOND", "FINAL")
REVIEWERS = dict(zip(STEPS, ("REVIEW_L1", "REVIEW_L2", "FINAL")))
SUBMISSION_ACTIONS = ("SUBMIT", "RESUBMIT")
SESSION_SECONDS = 8 * 60 * 60

# 级次文案：前三审沿用"初审/复审/终审"，再往后按"第 N 审"继续编号。
LEVEL_LABELS = {1: "初审", 2: "复审", 3: "终审"}


class LoginRequest(BaseModel):
    role: str | None = None
    account: str | None = Field(default=None, max_length=64)
    password: str = Field(max_length=256)


class AdoptionRequest(BaseModel):
    """AI 建议的处置记录。复制与一键采用都要留痕，采用后允许撤销。"""

    version: int = Field(ge=1)
    action: str = Field(default="ADOPT", max_length=16)
    issue_id: str = Field(default="", max_length=64)
    paragraph_id: str | None = None
    quote: str | None = Field(default=None, max_length=4000)
    suggestion: str = Field(default="", max_length=4000)
    apply: bool = False
    replacement: str | None = Field(default=None, max_length=4000)


class ActionRequest(BaseModel):
    action: str
    version: int = Field(ge=1)
    note: str = Field(default="", max_length=2000)
    paragraph_id: str | None = None
    quote: str | None = Field(default=None, max_length=4000)
    channel: str = "SCHOOL_SITE"
    # 送下一审时选定的下一位审稿人实名；不传则走旧的固定顺序兜底。
    next_reviewer: str | None = Field(default=None, max_length=64)
    next_reviewer_id: str | None = Field(default=None, min_length=1, max_length=64)


def team_contacts() -> TeamContactStore:
    return TeamContactStore(config.data_dir())


def _signature(message: str, password: str) -> str:
    return hmac.new(password.encode(), message.encode(), hashlib.sha256).hexdigest()


def _session_password(role: str) -> str:
    password = config.demo_password()
    if password and role == "FINAL":
        return config.demo_final_password() or password
    return password


def login(request: LoginRequest) -> dict[str, str]:
    if (request.account is None) == (request.role is None):
        raise HTTPException(422, "请选择成员账号或演示角色登录")
    if request.account is not None:
        credentials = team_contacts().credentials(account=request.account.strip().casefold())
        valid_password = verify_password(request.password, credentials[1] if credentials else None)
        if credentials is None or not valid_password:
            raise HTTPException(401, "账号或口令有误")
        member, secret = credentials
        member_id = str(member["id"])
        return {
            "token": _issue_token(member_id, secret),
            "member_id": member_id,
            "name": str(member["name"]),
            "account": str(member["account"]),
            "role": str(member["role"]),
        }
    role = request.role or ""
    password = _session_password(role)
    if not password:
        raise HTTPException(503, "后端尚未配置 WORKBENCH_DEMO_PASSWORD")
    accounts = _accounts_by_role()
    if (
        role.startswith(MEMBER_PREFIX)
        or role not in accounts
        or not hmac.compare_digest(request.password.encode(), password.encode())
    ):
        raise HTTPException(401, "演示角色或口令有误")
    return {"token": _issue_token(role, password), "name": accounts[role]}


def _issue_token(actor_id: str, secret: str) -> str:
    message = f"{actor_id}.{int(time.time()) + SESSION_SECONDS}"
    return f"{message}.{_signature(message, secret)}"


def account(authorization: Annotated[str | None, Header()] = None) -> str | None:
    if authorization is None:
        if config.require_auth():
            raise HTTPException(401, "请先登录")
        return None
    scheme, _, token = authorization.partition(" ")
    role, _, signed = token.partition(".")
    expiration, _, signature = signed.partition(".")
    if (
        scheme.lower() != "bearer"
        or not expiration.isascii()
        or not expiration.isdecimal()
        or len(expiration) > 12
        or int(expiration) <= time.time()
    ):
        raise HTTPException(401, "会话无效，请重新进入角色")
    if role.startswith(MEMBER_PREFIX):
        credentials = team_contacts().credentials(member_id=role)
        secret = credentials[1] if credentials else ""
    else:
        secret = _session_password(role) if role in _accounts_by_role() else ""
    if not secret or not hmac.compare_digest(signature.encode(), _signature(f"{role}.{expiration}", secret).encode()):
        raise HTTPException(401, "会话无效，请重新进入角色")
    return role


Account = Annotated[str | None, Depends(account)]


# ------------------------------------------------------------------ 审核链


def level_label(level: int) -> str:
    return LEVEL_LABELS.get(level, f"第{level}审")


def _actor_name(role: str | None) -> str:
    return account_name(role) or "未知"


def account_name(role: str | None) -> str:
    """按角色取中文实名；空角色返回空串。"""
    if role and role.startswith(MEMBER_PREFIX):
        member = team_contacts().member(role)
        return str(member["name"]) if member else ""
    return _accounts_by_role().get(role, "") if role else ""


def resolve_reviewer_role(raw: str | None) -> str | None:
    """支持按审稿人实名、角色码（REVIEW_L1 等）或旧环节名（FIRST 等）解析审稿人角色。"""
    cleaned = (raw or "").strip()
    if not cleaned:
        return None
    by_name = reviewer_role(cleaned)
    if by_name:
        return by_name
    upper = cleaned.upper()
    if upper in REVIEWERS.values():
        return upper
    if upper in REVIEWERS:
        return REVIEWERS[upper]
    return next((item["role"] for item in reviewer_pool() if item["role"].upper() == upper), None)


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


def _accounts_by_role() -> dict[str, str]:
    """全部可登录账号：内置四角色，加上 reviewers.json 里额外配置的审稿人。

    reviewers.json 里新增的角色此前登录不上（login/account 只认内置 ACCOUNTS），
    导致稿件派给新审稿人后没人能处理。这里把它们并进登录白名单。
    """
    merged = dict(ACCOUNTS)
    for item in reviewer_pool():
        role = item.get("role")
        if role and role not in merged:
            merged[role] = item.get("name") or role
    return merged


def demo_contact_profiles(*, enabled_only: bool = True) -> list[dict[str, str | bool]]:
    if enabled_only and not config.demo_password():
        return []
    titles = {item["role"]: item["title"] for item in ACCOUNT_PROFILES}
    return [
        {"id": role, "account": role.casefold(), "name": name, "department": "",
         "title": titles.get(role, "审稿人"), "role": "WRITER" if role == "WRITER" else "REVIEWER",
         "can_review": role != "WRITER"}
        for role, name in _accounts_by_role().items() if not role.startswith(MEMBER_PREFIX)
    ]


def contact_profile(member_id: str) -> dict[str, str | bool] | None:
    if member_id.startswith(MEMBER_PREFIX):
        return team_contacts().member(member_id)
    return next((item for item in demo_contact_profiles() if item["id"] == member_id), None)


def excluded_reviewer_ids(record: dict[str, Any], actor_id: str) -> set[str]:
    handler = handler_of(record) or {}
    ids = (actor_id, record.get("owner"), handler.get("role"), *(node["role"] for node in review_chain(record)))
    return {member_id for member_id in ids if member_id}


def _selected_reviewer(record: dict[str, Any], actor_id: str, request: ActionRequest) -> str | None:
    member_id = request.next_reviewer_id
    if member_id is None:
        if record.get("contact_routing") and (request.next_reviewer or request.action == "PASS"):
            raise HTTPException(422, "请选择通讯录成员并传入 next_reviewer_id")
        if not request.next_reviewer:
            return None
        legacy = resolve_reviewer_role(request.next_reviewer)
        if legacy is None or legacy.startswith(MEMBER_PREFIX):
            raise HTTPException(422, "选定的审稿人不在审稿人名单里")
        if request.action == "PASS" and legacy == actor_id:
            raise HTTPException(422, "不能将稿件转交给自己，请选择其他审稿人或直接签发")
        return legacy
    if member_id in excluded_reviewer_ids(record, actor_id):
        raise HTTPException(409, "不能选择自己、写稿人或已在审核链中的成员")
    member = contact_profile(member_id)
    if member is None or not member["can_review"]:
        raise HTTPException(422, "该成员不可接收审稿")
    if not team_contacts().contains(actor_id, member_id):
        raise HTTPException(403, "请先将该成员加入个人团队通讯录")
    return member_id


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
                "member_id": item.get("role"),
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
        {**item, "member_id": item["role"], "level": index, "level_label": level_label(index), "status": "DONE"}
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
            "member_id": owner,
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
            "member_id": handler["role"],
            "name": handler.get("name") or _actor_name(handler["role"]),
        }
    if record.get("status") != "IN_REVIEW":
        return None
    role = REVIEWERS.get(record.get("current_step") or "")
    if not role:
        return None
    level = len(review_chain(record)) + 1
    return {"level": level, "level_label": level_label(level), "role": role,
            "member_id": role, "name": _actor_name(role)}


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


def _advance(record: dict[str, Any], role: str | None, version: int, timestamp: str) -> None:
    """通过并转交：优先用显式选定的下一位审稿人；没传就走旧的固定顺序兜底。"""
    step = record.get("current_step")
    if role is None:
        if step in STEPS:
            # 内置三审走固定顺序兜底：FIRST -> SECOND -> FINAL -> 无人（签发权下放）。
            index = STEPS.index(step) + 1
            role = REVIEWERS[STEPS[index]] if index < len(STEPS) else None
        else:
            # 动态链（超出内置三审）：没有固定的下一位，必须由审稿人明确选择下一位，
            # 或改用 SIGN 签发；不能像内置三审那样静默转成签发。
            raise HTTPException(422, "请选择下一位审稿人，或使用「签发」结束流程")
    if role is None:
        # 后面没有人可转交了：按"签发权下放"，这一次通过即等同定稿。
        record.update(status="SIGNED", current_step=None, signed_version=version, handler=None)
        return
    node, level = _node_for(record, role, timestamp)
    step_name = next((name for name, candidate in REVIEWERS.items() if candidate == role), None) or f"CHAIN-{level}"
    record.update(current_step=step_name, handler={"level": level, "role": role, "name": node["name"]})


def _seal_version(record: dict[str, Any], version: int) -> None:
    for item in record.get("versions", []):
        if int(item.get("version") or 0) == int(version):
            item["sealed"] = True
            return
    if record.get("versions"):
        record["versions"][-1]["sealed"] = True


def is_sealed(record: dict[str, Any], entry: dict[str, Any]) -> bool:
    """判定某版本是否已封存（不可再就地覆写，再改须生成新版本）。"""
    if entry.get("sealed"):
        return True
    version = int(entry.get("version") or 0)
    if version in submitted_version_numbers(record):
        return True
    for event in record.get("timeline", []):
        if int(event.get("version") or 0) == version and event.get("action") in ("RETURN", "PASS", "SIGN"):
            return True
    return False


def is_version_visible(record: dict[str, Any], entry: dict[str, Any], role: str | None) -> bool:
    """版本可见性：作者可见全部；非作者仅见已送审版本及审稿人修订版本。"""
    owner = record.get("owner")
    if role == owner:
        return True
    version = int(entry.get("version") or 0)
    if version in submitted_version_numbers(record):
        return True
    author_role = entry.get("author_role") or owner
    return author_role != owner


def edit_mode(record: dict[str, Any], role: str | None) -> str | None:
    """返回当前角色的编辑身份：OWNER / REVIEWER / None。"""
    status = record.get("status", "DRAFT")
    owner = record.get("owner")
    if role == owner and status in ("DRAFT", "RETURNED"):
        if owner is not None or not config.demo_password():
            return "OWNER"
    if status == "IN_REVIEW" and role is not None:
        handler = handler_of(record)
        if handler and handler["role"] == role:
            return "REVIEWER"
    return None


def can_edit(record: dict[str, Any], role: str | None) -> bool:
    return edit_mode(record, role) is not None


def last_active_submission(record: dict[str, Any]) -> tuple[int, dict[str, Any]] | None:
    """取最近一次未被撤回的 SUBMIT / RESUBMIT 事件及其在 timeline 中的下标。"""
    withdrawn = set(record.get("withdrawn_submissions", []))
    timeline = record.get("timeline", [])
    for idx in range(len(timeline) - 1, -1, -1):
        if idx in withdrawn:
            continue
        if timeline[idx].get("action") in SUBMISSION_ACTIONS:
            return idx, timeline[idx]
    return None


def can_withdraw(record: dict[str, Any], role: str | None) -> bool:
    """送审后在任何审稿人尚未处理（PASS/COMMENT/RETURN/REVIEW_EDIT）前，允许作者撤回。"""
    if role is None or role != record.get("owner") or record.get("status") != "IN_REVIEW":
        return False
    sub = last_active_submission(record)
    if sub is None:
        return False
    sub_idx, sub_event = sub
    timeline = record.get("timeline", [])
    for event in timeline[sub_idx + 1:]:
        if event.get("action") in ("PASS", "COMMENT", "RETURN"):
            return False
    sub_version = int(sub_event.get("version") or 0)
    sub_at = sub_event.get("at") or ""
    for act in record.get("activity", []):
        if act.get("action") == "REVIEW_EDIT":
            if int(act.get("version") or 0) > sub_version or (act.get("at") or "") > sub_at:
                return False
    return True


def can_read(record: dict[str, Any], role: str | None) -> bool:
    owner = record.get("owner")
    if not owner:
        return role is None and not config.demo_password()
    if role == owner:
        return True
    if role is None or record.get("status") == "DRAFT":
        return False
    if role in REVIEWERS.values() and not record.get("contact_routing"):
        return True
    if role.startswith(MEMBER_PREFIX):
        if team_contacts().member(role) is None:
            return False
    elif role not in _accounts_by_role():
        return False
    return (handler_of(record) or {}).get("role") == role or any(
        member.get("role") == role for member in review_chain(record)
    )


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
        if can_withdraw(record, role):
            return ["WITHDRAW"]
        handler = handler_of(record)
        if handler and handler["role"] == role:
            # 签发权下放：链上每一位审稿人都能签发，不再只属于终审。
            return ["COMMENT", "RETURN", "PASS", "SIGN"]
    return []


def latest_return(record: dict[str, Any]) -> dict[str, Any] | None:
    return next((event for event in reversed(record.get("timeline", [])) if event["action"] == "RETURN"), None)


def submitted_version_numbers(record: dict[str, Any]) -> dict[int, int]:
    """按成功送审的顺序分配版号（已撤回的送审不计入）；旧稿件也可以直接沿用其流转记录。"""
    withdrawn = set(record.get("withdrawn_submissions", []))
    numbers: dict[int, int] = {}
    for idx, event in enumerate(record.get("timeline", [])):
        if idx in withdrawn:
            continue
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
    selected = _selected_reviewer(record, role, request) if action in (*SUBMISSION_ACTIONS, "PASS") else None

    if action == "WITHDRAW":
        sub = last_active_submission(record)
        if sub is None:
            raise HTTPException(409, "当前稿件无法撤回")
        sub_idx, sub_event = sub
        new_status = "DRAFT" if sub_event["action"] == "SUBMIT" else "RETURNED"
        returned = latest_return(record)
        record["status"] = new_status
        record["handler"] = None
        record["current_step"] = None if new_status == "DRAFT" else (returned.get("step") if returned else None)
        chain = record.get("chain") or []
        if chain and chain[-1].get("status") == "PENDING":
            last_role = chain[-1].get("role")
            had_prior_action = any(
                ev.get("role") == last_role and ev.get("action") in ("PASS", "RETURN", "SIGN")
                for ev in record.get("timeline", [])[:sub_idx]
            )
            if not had_prior_action and (chain[-1].get("joined_at") or "") >= (sub_event.get("at") or ""):
                chain.pop()
            elif new_status == "RETURNED" and returned and last_role == returned.get("role"):
                chain[-1]["status"] = "RETURNED"
        if new_status == "RETURNED" and returned:
            for item in chain:
                if item.get("role") == (record.get("returned_by") or returned.get("role")):
                    item["status"] = "RETURNED"
        record.setdefault("withdrawn_submissions", []).append(sub_idx)
        if record.get("versions"):
            record["versions"][-1]["sealed"] = False
        activity_event = {
            "action": "WITHDRAW",
            "role": role,
            "actor": _actor_name(role),
            "at": timestamp,
            "version": version,
            "note": note or "撤回送审",
            "paragraph_id": None,
            "quote": None,
        }
        record.setdefault("activity", []).append(activity_event)
        record["updated_at"] = timestamp
        return activity_event

    event = {
        "action": action, "role": role, "actor": _actor_name(role), "at": timestamp,
        "version": version, "step": step, "note": note,
        "paragraph_id": request.paragraph_id, "quote": request.quote,
    }
    if action in SUBMISSION_ACTIONS:
        if request.channel not in ("COLLEGE_WECHAT", "SCHOOL_SITE", "INNER_NOTICE"):
            raise HTTPException(422, "发布渠道无效")
        returned = latest_return(record)
        if action == "RESUBMIT" and (returned is None or version <= returned["version"]):
            raise HTTPException(409, "请先修改正文或上传新版稿件后再重新送审")
        if selected:
            target_role = selected
        elif action == "SUBMIT":
            target_role = REVIEWERS["FIRST"]
        else:
            target_role = (
                record.get("returned_by")
                or REVIEWERS.get((returned or {}).get("step") or "")
                or (returned or {}).get("role")
                or REVIEWERS["FIRST"]
            )
        node, level = _node_for(record, target_role, timestamp)
        step_name = next((name for name, candidate in REVIEWERS.items() if candidate == target_role), None) or f"CHAIN-{level}"
        record.update(
            status="IN_REVIEW",
            current_step=step_name,
            channel=request.channel,
            return_note=None,
            handler={"level": level, "role": target_role, "name": node["name"]},
        )
        event["step"] = step_name
        event["to_role"] = target_role
        event["to_name"] = node["name"]
        _seal_version(record, version)
    elif action == "RETURN":
        record["returned_by"] = role
        _mark_node(record, "RETURNED")
        record.update(status="RETURNED", return_note=note, handler=None)
        _seal_version(record, version)
    elif action == "PASS":
        if selected == role:
            raise HTTPException(422, "不能将稿件转交给自己，请选择其他审稿人或直接签发")
        record["passed_steps"].append(step)
        _mark_node(record, "DONE")
        _advance(record, selected, version, timestamp)
        if record.get("handler"):
            event["to_role"] = record["handler"]["role"]
            event["to_name"] = record["handler"]["name"]
        _seal_version(record, version)
    elif action == "SIGN":
        record["passed_steps"].append(step)
        _mark_node(record, "SIGNED")
        record.update(status="SIGNED", current_step=None, signed_version=version, handler=None)
        _seal_version(record, version)
    if action in ("RETURN", "COMMENT"):
        record["comments"].append({**event, "id": str(len(record["timeline"]) + 1)})
    if selected and request.next_reviewer_id is not None:
        record["contact_routing"] = True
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
