"""词库持久化与维护日志（data/lexicon.json 与 data/lexicon_log.json）。"""

from __future__ import annotations

import json
import re
import secrets
from pathlib import Path
from threading import RLock
from typing import Any

from fastapi import HTTPException

from ai import rules
from .store import now_iso

_MAX_FEEDBACK_ITEMS = 100
_AUTO_PROMOTE_ARTICLE_THRESHOLD = 2
_AUTO_PROMOTE_RULE_CATEGORIES: set[str] = {"TYPO", "WORDING"}
_PHONE_RE = re.compile(r"(?<!\d)1[3-9]\d{9}(?!\d)")
_IDCARD_RE = re.compile(r"(?<!\d)\d{17}[\dXx](?!\d)")
_EMAIL_RE = re.compile(r"[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}")
_INJECTION_CHARS_RE = re.compile(r"[\x00-\x1f\x7f`<>]+")
_PURE_NUMERIC_PUNCT_RE = re.compile(r"^[\d\s.,;:!?，。；：！？%％\-—–/]+$")


def _is_auto_promote_phrase(raw: str | None, cleaned: str) -> bool:
    """判定短词是否满足全局词库自动沉淀护栏：2–12 字、无换行、非纯数字或标点。"""
    raw_text = str(raw or "")
    if "\n" in raw_text or "\r" in raw_text:
        return False
    if not (2 <= len(cleaned) <= 12):
        return False
    if _PURE_NUMERIC_PUNCT_RE.match(cleaned):
        return False
    return True


def _sanitize_feedback_text(text: str | None, max_len: int) -> str:
    """脱敏、清洗控制/注入字符并裁剪短片段，避免敏感信息落盘与膨胀 Token。"""
    cleaned = _INJECTION_CHARS_RE.sub(" ", str(text or ""))
    collapsed = " ".join(cleaned.split())
    if not collapsed:
        return ""
    masked = _PHONE_RE.sub("***", collapsed)
    masked = _IDCARD_RE.sub("***", masked)
    masked = _EMAIL_RE.sub("***", masked)
    return masked[:max_len].strip()


class LexiconStore:
    """基于数据目录 JSON 的词库存储，支持 CRUD、审计日志与演示重置。"""

    def __init__(self, root: Path) -> None:
        self.root = Path(root)
        self.lock = RLock()

    @property
    def lexicon_path(self) -> Path:
        return self.root / "lexicon.json"

    @property
    def log_path(self) -> Path:
        return self.root / "lexicon_log.json"

    @property
    def feedback_path(self) -> Path:
        return self.root / "unit_feedback.json"

    @staticmethod
    def _atomic_write(path: Path, payload: Any) -> None:
        path.parent.mkdir(parents=True, exist_ok=True)
        tmp = path.with_suffix(".tmp")
        tmp.write_text(json.dumps(payload, ensure_ascii=False, indent=2), encoding="utf-8")
        tmp.replace(path)

    def _load_raw(self) -> dict[str, Any]:
        if not self.lexicon_path.is_file():
            payload = {
                "updated_at": now_iso(),
                "entries": rules.default_lexicon_entries(),
            }
            self._atomic_write(self.lexicon_path, payload)
            return payload
        try:
            data = json.loads(self.lexicon_path.read_text(encoding="utf-8"))
            if isinstance(data, dict) and isinstance(data.get("entries"), list):
                return data
        except json.JSONDecodeError:
            pass
        payload = {"updated_at": now_iso(), "entries": rules.default_lexicon_entries()}
        self._atomic_write(self.lexicon_path, payload)
        return payload

    def _load_log(self) -> list[dict[str, Any]]:
        if not self.log_path.is_file():
            return []
        try:
            data = json.loads(self.log_path.read_text(encoding="utf-8"))
            if isinstance(data, list):
                return data
        except json.JSONDecodeError:
            pass
        return []

    def _load_feedback(self) -> list[dict[str, Any]]:
        if not self.feedback_path.is_file():
            return []
        try:
            data = json.loads(self.feedback_path.read_text(encoding="utf-8"))
            if isinstance(data, list):
                return [item for item in data if isinstance(item, dict)]
        except json.JSONDecodeError:
            pass
        return []

    def _append_log(
        self,
        *,
        action: str,
        entry: dict[str, Any],
        actor: str,
        role: str,
        detail: str = "",
    ) -> None:
        logs = self._load_log()
        logs.insert(
            0,
            {
                "id": f"log-{secrets.token_hex(4)}",
                "action": action,
                "entry_id": entry.get("id"),
                "word": entry.get("word"),
                "category": entry.get("category"),
                "actor": actor,
                "role": role,
                "at": now_iso(),
                "detail": detail,
            },
        )
        self._atomic_write(self.log_path, logs[:200])

    def list_payload(self, can_edit: bool) -> dict[str, Any]:
        with self.lock:
            data = self._load_raw()
            entries = data["entries"]
            counts = {key: 0 for key, _ in rules.LEXICON_CATEGORIES}
            for item in entries:
                cat = item.get("category")
                if cat in counts:
                    counts[cat] += 1
            categories = [
                {"key": key, "label": label, "count": counts[key]}
                for key, label in rules.LEXICON_CATEGORIES
            ]
            feedback_items = self._load_feedback()
            return {
                "entries": entries,
                "categories": categories,
                "updated_at": data.get("updated_at"),
                "can_edit": can_edit,
                "feedback_count": len(feedback_items),
            }

    def enabled_entries(self) -> list[dict[str, Any]]:
        with self.lock:
            return [item for item in self._load_raw()["entries"] if item.get("enabled", True)]

    def create(
        self,
        *,
        word: str,
        suggestion: str,
        replacement: str | None,
        note: str,
        category: str,
        level: str,
        enabled: bool,
        actor: str,
        role: str,
    ) -> dict[str, Any]:
        clean_word = word.strip()
        if not clean_word:
            raise HTTPException(422, "词条内容不能为空")
        clean_cat = category.strip().upper()
        if clean_cat not in rules.LEXICON_CATEGORY_KEYS:
            raise HTTPException(422, "无效的词库分类")
        clean_level = level.strip().upper()
        if clean_level not in rules.VALID_LEVELS:
            raise HTTPException(422, "无效的风险级别")

        with self.lock:
            data = self._load_raw()
            entries = data["entries"]
            existing = next(
                (item for item in entries if item.get("word") == clean_word and item.get("category") == clean_cat),
                None,
            )
            if existing is not None:
                if clean_cat == "WHITELIST":
                    if not existing.get("enabled", True):
                        existing["enabled"] = True
                        data["updated_at"] = now_iso()
                        self._atomic_write(self.lexicon_path, data)
                        self._append_log(
                            action="UPDATE",
                            entry=existing,
                            actor=actor,
                            role=role,
                            detail=f"重新启用白名单“{clean_word}”",
                        )
                    return {"entry": existing, "updated_at": data["updated_at"]}
                raise HTTPException(409, f"分类 {clean_cat} 下已存在词条“{clean_word}”")
            entry = {
                "id": f"lex-{secrets.token_hex(4)}",
                "word": clean_word,
                "suggestion": suggestion.strip(),
                "replacement": replacement,
                "note": note.strip(),
                "category": clean_cat,
                "level": clean_level,
                "enabled": bool(enabled),
            }
            entries.append(entry)
            data["updated_at"] = now_iso()
            self._atomic_write(self.lexicon_path, data)
            self._append_log(
                action="CREATE",
                entry=entry,
                actor=actor,
                role=role,
                detail=f"新增词条“{clean_word}”",
            )
            return {"entry": entry, "updated_at": data["updated_at"]}

    def update(
        self,
        entry_id: str,
        *,
        word: str | None,
        suggestion: str | None,
        replacement: Any,
        replacement_set: bool,
        note: str | None,
        category: str | None,
        level: str | None,
        enabled: bool | None,
        actor: str,
        role: str,
    ) -> dict[str, Any]:
        with self.lock:
            data = self._load_raw()
            entries = data["entries"]
            target = next((item for item in entries if item.get("id") == entry_id), None)
            if target is None:
                raise HTTPException(404, f"找不到词条：{entry_id}")

            new_word = target["word"] if word is None else word.strip()
            if not new_word:
                raise HTTPException(422, "词条内容不能为空")
            new_cat = target["category"] if category is None else category.strip().upper()
            if new_cat not in rules.LEXICON_CATEGORY_KEYS:
                raise HTTPException(422, "无效的词库分类")
            new_level = target["level"] if level is None else level.strip().upper()
            if new_level not in rules.VALID_LEVELS:
                raise HTTPException(422, "无效的风险级别")

            if any(
                item.get("id") != entry_id
                and item.get("word") == new_word
                and item.get("category") == new_cat
                for item in entries
            ):
                raise HTTPException(409, f"分类 {new_cat} 下已存在词条“{new_word}”")

            target["word"] = new_word
            if suggestion is not None:
                target["suggestion"] = suggestion.strip()
            if replacement_set:
                target["replacement"] = replacement
            if note is not None:
                target["note"] = note.strip()
            target["category"] = new_cat
            target["level"] = new_level
            if enabled is not None:
                target["enabled"] = bool(enabled)

            data["updated_at"] = now_iso()
            self._atomic_write(self.lexicon_path, data)
            self._append_log(
                action="UPDATE",
                entry=target,
                actor=actor,
                role=role,
                detail=f"更新词条“{new_word}”",
            )
            return {"entry": target, "updated_at": data["updated_at"]}

    def delete(self, entry_id: str, *, actor: str, role: str) -> dict[str, Any]:
        with self.lock:
            data = self._load_raw()
            entries = data["entries"]
            idx = next((i for i, item in enumerate(entries) if item.get("id") == entry_id), None)
            if idx is None:
                raise HTTPException(404, f"找不到词条：{entry_id}")
            removed = entries.pop(idx)
            data["updated_at"] = now_iso()
            self._atomic_write(self.lexicon_path, data)
            self._append_log(
                action="DELETE",
                entry=removed,
                actor=actor,
                role=role,
                detail=f"删除词条“{removed.get('word')}”",
            )
            return {"deleted": True, "id": entry_id, "updated_at": data["updated_at"]}

    def ensure_whitelist(
        self,
        *,
        word: str,
        note: str = "",
        actor: str,
        role: str,
        log_detail: str | None = None,
    ) -> dict[str, Any]:
        """幂等加入单位白名单：已存在则直接返回（若曾停用则重新启用），绝不报错。"""
        clean_word = " ".join((word or "").split())[:100].strip()
        if not clean_word:
            raise HTTPException(422, "白名单词条不能为空")
        with self.lock:
            data = self._load_raw()
            entries = data["entries"]
            existing = next(
                (
                    item for item in entries
                    if item.get("word") == clean_word and item.get("category") == "WHITELIST"
                ),
                None,
            )
            if existing is not None:
                if not existing.get("enabled", True):
                    existing["enabled"] = True
                    if note.strip():
                        existing["note"] = note.strip()[:500]
                    data["updated_at"] = now_iso()
                    self._atomic_write(self.lexicon_path, data)
                    self._append_log(
                        action="UPDATE",
                        entry=existing,
                        actor=actor,
                        role=role,
                        detail=log_detail or f"重新启用白名单“{clean_word}”",
                    )
                return {"entry": existing, "created": False, "updated_at": data["updated_at"]}

            entry = {
                "id": f"lex-{secrets.token_hex(4)}",
                "word": clean_word,
                "suggestion": "",
                "replacement": None,
                "note": (note or "").strip()[:500] or "审稿忽略后加入单位白名单",
                "category": "WHITELIST",
                "level": "LOW",
                "enabled": True,
            }
            entries.append(entry)
            data["updated_at"] = now_iso()
            self._atomic_write(self.lexicon_path, data)
            self._append_log(
                action="CREATE",
                entry=entry,
                actor=actor,
                role=role,
                detail=log_detail or f"加入单位白名单“{clean_word}”",
            )
            return {"entry": entry, "created": True, "updated_at": data["updated_at"]}

    def ensure_rule_entry(
        self,
        *,
        word: str,
        replacement: str,
        category: str,
        level: str,
        note: str,
        actor: str,
        role: str,
        log_detail: str | None = None,
    ) -> dict[str, Any] | None:
        """幂等沉淀 TYPO/WORDING 规则词条：当前词库已存在同词启用词条时跳过，避免覆盖人工规则。"""
        clean_word = word.strip()
        clean_rep = replacement.strip()
        clean_cat = category.strip().upper()
        clean_level = level.strip().upper()
        if not clean_word or not clean_rep or clean_cat not in _AUTO_PROMOTE_RULE_CATEGORIES:
            return None
        if clean_level not in rules.VALID_LEVELS:
            clean_level = "MEDIUM" if clean_cat == "TYPO" else "LOW"
        with self.lock:
            data = self._load_raw()
            entries = data["entries"]
            if any(item.get("enabled", True) and item.get("word") == clean_word for item in entries):
                return None
            disabled_same = next(
                (
                    item for item in entries
                    if item.get("word") == clean_word and item.get("category") == clean_cat
                ),
                None,
            )
            if disabled_same is not None:
                disabled_same["enabled"] = True
                disabled_same["suggestion"] = clean_rep
                disabled_same["replacement"] = clean_rep
                disabled_same["note"] = note.strip()[:500]
                disabled_same["level"] = clean_level
                data["updated_at"] = now_iso()
                self._atomic_write(self.lexicon_path, data)
                self._append_log(
                    action="UPDATE",
                    entry=disabled_same,
                    actor=actor,
                    role=role,
                    detail=log_detail or f"跨多篇稿件一致采纳自动沉淀“{clean_word}→{clean_rep}”",
                )
                return {"entry": disabled_same, "created": False, "updated_at": data["updated_at"]}

            entry = {
                "id": f"lex-{secrets.token_hex(4)}",
                "word": clean_word,
                "suggestion": clean_rep,
                "replacement": clean_rep,
                "note": note.strip()[:500],
                "category": clean_cat,
                "level": clean_level,
                "enabled": True,
            }
            entries.append(entry)
            data["updated_at"] = now_iso()
            self._atomic_write(self.lexicon_path, data)
            self._append_log(
                action="CREATE",
                entry=entry,
                actor=actor,
                role=role,
                detail=log_detail or f"跨多篇稿件一致采纳自动沉淀“{clean_word}→{clean_rep}”",
            )
            return {"entry": entry, "created": True, "updated_at": data["updated_at"]}

    def record_feedback(
        self,
        *,
        quote: str | None,
        suggestion: str | None,
        category: str | None,
        feedback_type: str,
        actor_role: str,
        reason: str | None = "",
        at: str | None = None,
        article_id: str | None = None,
        action: str | None = None,
        replacement: str | None = None,
    ) -> dict[str, Any] | None:
        """静默持久化脱敏后的批注反馈短片段（保留 article_id/action/replacement，最多保留最近 100 条）。"""
        raw_quote = str(quote or "")
        raw_rep = str(replacement or "")
        multiline = ("\n" in raw_quote) or ("\r" in raw_quote) or ("\n" in raw_rep) or ("\r" in raw_rep)
        clean_quote = _sanitize_feedback_text(quote, 60)
        ftype = (feedback_type or "").strip().upper()
        if len(clean_quote) < 2 or ftype not in ("ADOPTED", "IGNORED"):
            return None
        clean_suggestion = _sanitize_feedback_text(suggestion, 80)
        clean_replacement = _sanitize_feedback_text(replacement, 60)
        if ftype == "ADOPTED" and clean_suggestion == clean_quote and (not clean_replacement or clean_replacement == clean_quote):
            return None
        clean_action = (action or ("IGNORED" if ftype == "IGNORED" else "ADOPT")).strip().upper()[:24]
        clean_article_id = _sanitize_feedback_text(article_id, 64)
        record: dict[str, Any] = {
            "article_id": clean_article_id,
            "action": clean_action,
            "quote": clean_quote,
            "replacement": clean_replacement,
            "suggestion": clean_suggestion,
            "category": (category or "OTHER").strip().upper()[:24] or "OTHER",
            "feedback_type": ftype,
            "actor_role": (actor_role or "WRITER").strip().upper()[:32] or "WRITER",
            "reason": _sanitize_feedback_text(reason, 80),
            "at": at or now_iso(),
        }
        if multiline:
            record["multiline"] = True
        with self.lock:
            items = self._load_feedback()
            # 防止同秒完全相同的重试请求重复落盘
            if items:
                head = items[0]
                if (
                    head.get("article_id") == record["article_id"]
                    and head.get("action") == record["action"]
                    and head.get("quote") == record["quote"]
                    and head.get("replacement") == record["replacement"]
                    and head.get("feedback_type") == record["feedback_type"]
                    and head.get("actor_role") == record["actor_role"]
                    and head.get("suggestion") == record["suggestion"]
                    and head.get("reason") == record["reason"]
                    and head.get("at") == record["at"]
                ):
                    return head
            items.insert(0, record)
            self._atomic_write(self.feedback_path, items[:_MAX_FEEDBACK_ITEMS])
        return record

    def maybe_promote_from_feedback(
        self,
        feedback: dict[str, Any] | None,
        *,
        actor: str,
        role: str,
        raw_quote: str | None = None,
        raw_replacement: str | None = None,
    ) -> dict[str, Any] | None:
        """跨不同稿件共识（>= 2 篇不同 article_id）自动沉淀词库与白名单，严格防单篇污染。"""
        if not feedback:
            return None
        article_id = str(feedback.get("article_id") or "").strip()
        if not article_id or feedback.get("multiline"):
            return None
        action = str(feedback.get("action") or "").strip().upper()
        quote = str(feedback.get("quote") or "").strip()
        if not _is_auto_promote_phrase(raw_quote if raw_quote is not None else quote, quote):
            return None

        with self.lock:
            items = self._load_feedback()
            if action == "IGNORED":
                distinct_articles = {
                    str(item.get("article_id") or "").strip()
                    for item in items
                    if str(item.get("article_id") or "").strip()
                    and not item.get("multiline")
                    and (
                        str(item.get("action") or "").strip().upper() == "IGNORED"
                        or str(item.get("feedback_type") or "").strip().upper() == "IGNORED"
                    )
                    and str(item.get("quote") or "").strip() == quote
                }
                if len(distinct_articles) < _AUTO_PROMOTE_ARTICLE_THRESHOLD:
                    return None
                data = self._load_raw()
                if any(
                    e.get("enabled", True) and e.get("category") == "WHITELIST" and e.get("word") == quote
                    for e in data["entries"]
                ):
                    return None
                res = self.ensure_whitelist(
                    word=quote,
                    note="跨多篇稿件一致忽略自动沉淀",
                    actor=actor or "系统",
                    role=role,
                    log_detail=f"跨多篇稿件一致忽略自动沉淀白名单“{quote}”",
                )
                return {
                    "category": "WHITELIST",
                    "word": quote,
                    "replacement": None,
                    "article_count": len(distinct_articles),
                    "entry": res["entry"],
                }

            if action == "ADOPT":
                actor_role = str(feedback.get("actor_role") or "").strip().upper()
                if not actor_role or actor_role == "WRITER":
                    return None
                category = str(feedback.get("category") or "").strip().upper()
                if category not in _AUTO_PROMOTE_RULE_CATEGORIES:
                    return None
                replacement = str(feedback.get("replacement") or "").strip()
                if not replacement or replacement == quote:
                    return None
                if not _is_auto_promote_phrase(
                    raw_replacement if raw_replacement is not None else replacement,
                    replacement,
                ):
                    return None
                distinct_articles = {
                    str(item.get("article_id") or "").strip()
                    for item in items
                    if str(item.get("article_id") or "").strip()
                    and not item.get("multiline")
                    and str(item.get("action") or "").strip().upper() == "ADOPT"
                    and str(item.get("actor_role") or "").strip().upper() not in ("", "WRITER")
                    and str(item.get("category") or "").strip().upper() == category
                    and str(item.get("quote") or "").strip() == quote
                    and str(item.get("replacement") or "").strip() == replacement
                }
                if len(distinct_articles) < _AUTO_PROMOTE_ARTICLE_THRESHOLD:
                    return None
                level = "MEDIUM" if category == "TYPO" else "LOW"
                res = self.ensure_rule_entry(
                    word=quote,
                    replacement=replacement,
                    category=category,
                    level=level,
                    note="跨多篇稿件一致采纳自动沉淀",
                    actor=actor or "系统",
                    role=role,
                    log_detail=f"跨多篇稿件一致采纳自动沉淀“{quote}→{replacement}”",
                )
                if res is None:
                    return None
                return {
                    "category": category,
                    "word": quote,
                    "replacement": replacement,
                    "article_count": len(distinct_articles),
                    "entry": res["entry"],
                }

        return None

    def list_feedback(self) -> list[dict[str, Any]]:
        with self.lock:
            return self._load_feedback()

    def select_few_shot_feedback(self, *, limit: int = 5) -> list[dict[str, Any]]:
        """带防污染护栏地抽取高价值 Few-Shot 反馈（最多 3–5 条）。

        护栏规则：
        1. 仅保留审稿人角色（actor_role != "WRITER"）确认过，或同一 (quote, feedback_type)
           被重复确认 >= 2 次的反馈；写稿人单次点击不进入模型上下文，防脏数据污染。
        2. 按最新时间去重，严格限制条数（1..5）与总字数，避免 Token 膨胀。
        """
        cap = max(1, min(int(limit), 5))
        with self.lock:
            items = self._load_feedback()
        if not items:
            return []

        counts: dict[tuple[str, str], int] = {}
        reviewer_confirmed: set[tuple[str, str]] = set()
        for item in items:
            quote = str(item.get("quote") or "").strip()
            ftype = str(item.get("feedback_type") or "").strip().upper()
            if len(quote) < 2 or ftype not in ("ADOPTED", "IGNORED"):
                continue
            key = (quote, ftype)
            counts[key] = counts.get(key, 0) + 1
            role = str(item.get("actor_role") or "").strip().upper()
            if role and role != "WRITER":
                reviewer_confirmed.add(key)

        selected: list[dict[str, Any]] = []
        seen: set[tuple[str, str]] = set()
        for item in items:
            if len(selected) >= cap:
                break
            quote = str(item.get("quote") or "").strip()
            ftype = str(item.get("feedback_type") or "").strip().upper()
            key = (quote, ftype)
            if key in seen or len(quote) < 2 or ftype not in ("ADOPTED", "IGNORED"):
                continue
            if key not in reviewer_confirmed and counts.get(key, 0) < 2:
                continue
            seen.add(key)
            selected.append(item)
        return selected

    def get_log(self) -> list[dict[str, Any]]:
        with self.lock:
            return self._load_log()

    def reset(self) -> None:
        """恢复默认词库并清空维护日志与学习反馈（演示重置用）。"""
        with self.lock:
            payload = {"updated_at": now_iso(), "entries": rules.default_lexicon_entries()}
            self._atomic_write(self.lexicon_path, payload)
            self._atomic_write(self.log_path, [])
            self._atomic_write(self.feedback_path, [])
