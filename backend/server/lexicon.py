"""词库持久化与维护日志（data/lexicon.json 与 data/lexicon_log.json）。"""

from __future__ import annotations

import json
import secrets
from pathlib import Path
from threading import RLock
from typing import Any

from fastapi import HTTPException

from ai import rules
from .store import now_iso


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
            return {
                "entries": entries,
                "categories": categories,
                "updated_at": data.get("updated_at"),
                "can_edit": can_edit,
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
            if any(item.get("word") == clean_word and item.get("category") == clean_cat for item in entries):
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

    def get_log(self) -> list[dict[str, Any]]:
        with self.lock:
            return self._load_log()

    def reset(self) -> None:
        """恢复默认词库并清空维护日志（演示重置用）。"""
        with self.lock:
            payload = {"updated_at": now_iso(), "entries": rules.default_lexicon_entries()}
            self._atomic_write(self.lexicon_path, payload)
            self._atomic_write(self.log_path, [])
