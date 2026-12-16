"""稿件和参考资料文件存储，元数据支持目录 JSON 或 MySQL。

设计约束来自队长给的接口约定：
- 参考材料必须**按原文件名**保存。ai/ai_review.py 用 path.name 当 materials 字典的键，
  所以落盘文件名 = 前端展示的「这条证据来自 XXX.docx」。
- 一份稿件可以有多个版本，每个版本各自带一份稿件与一组参考材料。

落盘结构::

    <root>/articles/<article_id>/
        article.json                      稿件元数据（标题、各版本清单）
        versions/1/manuscript/<原文件名>    修订 1 的稿件
        versions/1/materials/<原文件名>     修订 1 的参考材料（可多份）
        versions/1/check.json             修订 1 最近一次的 AI 批注
"""

from __future__ import annotations

import hashlib
import io
import json
import re
import secrets
import shutil
import time
from datetime import datetime
from pathlib import Path
from threading import RLock
from typing import Any, Callable, Sequence

from .mysql_records import MySQLRecords

_ID_PATTERN = re.compile(r"^ms-\d{8}-\d{6}-[0-9a-f]{4}$")
# Windows / POSIX 都不允许出现在文件名里的字符：路径分隔符、通配符与控制字符。
_ILLEGAL_CHARS = re.compile(r'[\\/:*?"<>|\x00-\x1f]')


class NotFound(Exception):
    """稿件、版本或批注不存在。"""


def now_iso() -> str:
    """本地时区的 ISO 时间，秒级精度，够前端展示。"""
    return datetime.now().astimezone().isoformat(timespec="seconds")


def sha256_of(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        for chunk in iter(lambda: handle.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def safe_filename(name: str, fallback: str) -> str:
    """去掉路径成分与非法字符，保留中文原名 —— 展示用的来源名就是它。"""
    cleaned = _ILLEGAL_CHARS.sub("_", (name or "").strip())
    cleaned = cleaned.strip(" .")
    return cleaned or fallback


def _unique_name(name: str, taken: set[str]) -> str:
    """同一版本里材料重名时加 (2)(3) 后缀，避免互相覆盖。"""
    if name not in taken:
        return name
    head, dot, tail = name.rpartition(".")
    if not dot:
        head, tail = name, ""
    index = 2
    while f"{head} ({index}){dot}{tail}" in taken:
        index += 1
    return f"{head} ({index}){dot}{tail}"


def _file_info(path: Path) -> dict[str, Any]:
    return {"name": path.name, "size": path.stat().st_size, "sha256": sha256_of(path)}


def docx_metrics(path: Path) -> tuple[str, int]:
    """提取 Word 正文摘要（前 80 字）与非空白字数；无法解析时兜底返回空与 0。"""
    try:
        from docx import Document

        doc = Document(io.BytesIO(path.read_bytes()))
        non_empty = [p.text.strip() for p in doc.paragraphs if p.text.strip()]
    except Exception:  # noqa: BLE001
        return "", 0
    excerpt = " ".join(non_empty)[:80]
    word_count = sum(len(re.sub(r"\s+", "", text)) for text in non_empty)
    return excerpt, word_count


def _safe_replace_bytes(target: Path, data: bytes, temp_name: str) -> None:
    """Windows 兼容的安全覆盖写：先尝试同目录原子替换，遇短暂占用时退避重试并兜底覆盖。"""
    temporary = target.with_name(temp_name)
    temporary.write_bytes(data)
    for attempt in range(5):
        try:
            temporary.replace(target)
            return
        except PermissionError:
            if attempt == 4:
                break
            time.sleep(0.04 * (attempt + 1))
    target.write_bytes(data)
    try:
        temporary.unlink(missing_ok=True)
    except OSError:
        pass


class ArticleStore:
    def __init__(self, root: Path, mysql_url: str = "") -> None:
        self.root = Path(root)
        self.articles_dir = self.root / "articles"
        self.lock = RLock()
        self.records = MySQLRecords(mysql_url) if mysql_url else None

    # ---------------------------------------------------------------- 路径

    def _new_id(self) -> str:
        stamp = datetime.now().strftime("%Y%m%d-%H%M%S")
        return f"ms-{stamp}-{secrets.token_hex(2)}"

    def _check_id(self, article_id: str) -> str:
        if not _ID_PATTERN.match(article_id or ""):
            raise NotFound(f"稿件 ID 格式不正确：{article_id}")
        return article_id

    def article_dir(self, article_id: str) -> Path:
        return self.articles_dir / self._check_id(article_id)

    def version_dir(self, article_id: str, version: int) -> Path:
        return self.article_dir(article_id) / "versions" / str(int(version))

    def manuscript_path(self, article_id: str, version: int) -> Path:
        folder = self.version_dir(article_id, version) / "manuscript"
        files = sorted(item for item in folder.glob("*") if item.is_file()) if folder.exists() else []
        if not files:
            raise NotFound(f"稿件 {article_id} 的第 {version} 版没有稿件文件。")
        return files[0]

    def material_paths(self, article_id: str, version: int) -> list[Path]:
        folder = self.version_dir(article_id, version) / "materials"
        if not folder.exists():
            return []
        return sorted(item for item in folder.glob("*") if item.is_file())

    def check_path(self, article_id: str, version: int) -> Path:
        return self.version_dir(article_id, version) / "check.json"

    def check_history_dir(self, article_id: str, version: int) -> Path:
        return self.version_dir(article_id, version) / "check_history"

    # ---------------------------------------------------------------- 建稿

    def create(
        self,
        manuscript_name: str,
        manuscript_bytes: bytes,
        materials: Sequence[tuple[str, bytes]],
        title: str | None = None,
        owner: str | None = None,
        author_role: str | None = None,
        author: str | None = None,
        created_at: str | None = None,
        sealed: bool = False,
    ) -> dict[str, Any]:
        """新建稿件并保存第一份草稿修订，返回稿件元数据。"""
        article_id = self._new_id()
        self.article_dir(article_id).mkdir(parents=True, exist_ok=False)
        self._write_version_files(article_id, 1, manuscript_name, manuscript_bytes, materials)

        stamp = created_at or now_iso()
        resolved_title = (title or "").strip() or Path(manuscript_name).stem or "未命名稿件"
        resolved_author_role = author_role if author_role is not None else owner
        record: dict[str, Any] = {
            "article_id": article_id,
            "title": resolved_title,
            "created_at": stamp,
            "updated_at": stamp,
            "versions": [
                self._version_entry(
                    article_id,
                    1,
                    "初次上传",
                    resolved_title,
                    author_role=resolved_author_role,
                    author=author,
                    sealed=sealed,
                    created_at=stamp,
                )
            ],
            "owner": owner,
            "status": "DRAFT",
            "current_step": None,
            "passed_steps": [],
            "timeline": [],
            "comments": [],
            "activity": [],
            "dispositions": {},
            "withdrawn_submissions": [],
        }
        self._write_record(record)
        return record

    def add_version(
        self,
        article_id: str,
        manuscript_name: str,
        manuscript_bytes: bytes,
        materials: Sequence[tuple[str, bytes]] | None = None,
        note: str = "上传新版",
        validate: Callable[[str, int], None] | None = None,
        title: str | None = None,
        author_role: str | None = None,
        author: str | None = None,
        sealed: bool = False,
        created_at: str | None = None,
    ) -> dict[str, Any]:
        """保存新的草稿修订。materials 传 None 时沿用上一份修订的材料。"""
        with self.lock:
            record = self.load(article_id)
            version = self.latest_version(record) + 1
            pairs = list(materials) if materials is not None else self._inherit_materials(record)
            try:
                self._write_version_files(article_id, version, manuscript_name, manuscript_bytes, pairs)
                if validate:
                    validate(article_id, version)
                if title and title.strip():
                    record["title"] = title.strip()
                stamp = created_at or now_iso()
                resolved_author_role = author_role if author_role is not None else record.get("owner")
                record["versions"].append(
                    self._version_entry(
                        article_id,
                        version,
                        note,
                        record["title"],
                        author_role=resolved_author_role,
                        author=author,
                        sealed=sealed,
                        created_at=stamp,
                    )
                )
                record["updated_at"] = stamp
                self._write_record(record)
            except Exception:
                shutil.rmtree(self.version_dir(article_id, version), ignore_errors=True)
                raise
            return record

    def overwrite_version_manuscript(
        self,
        article_id: str,
        version: int,
        manuscript_bytes: bytes,
        *,
        title: str | None = None,
        author_role: str | None = None,
        author: str | None = None,
        edited_at: str | None = None,
    ) -> dict[str, Any]:
        """就地覆写未封存版本的稿件文件（保持原文件名），并刷新摘要、字数与校验和。"""
        with self.lock:
            record = self.load(article_id)
            entry = self.version_record(record, version)
            path = self.manuscript_path(article_id, version)
            previous_bytes = path.read_bytes()
            original = self.version_dir(article_id, version) / "original.docx"
            if previous_bytes != manuscript_bytes:
                if not original.exists():
                    _safe_replace_bytes(original, previous_bytes, "original.tmp")
                _safe_replace_bytes(path, manuscript_bytes, f".{path.name}.edit.tmp")
            stamp = edited_at or now_iso()
            excerpt, word_count = docx_metrics(path)
            if title and title.strip():
                record["title"] = title.strip()
                entry["title"] = record["title"]
            entry["manuscript"] = _file_info(path)
            entry["excerpt"] = excerpt
            entry["word_count"] = word_count
            entry["edited_at"] = stamp
            if author_role is not None:
                entry["author_role"] = author_role
            if author is not None:
                entry["author"] = author
            record["updated_at"] = stamp
            try:
                self._write_record(record)
            except Exception:
                if previous_bytes != manuscript_bytes:
                    _safe_replace_bytes(path, previous_bytes, f".{path.name}.rollback.tmp")
                raise
            return record

    def carry_check(self, article_id: str, from_version: int, to_version: int) -> None:
        """新建版本时结转上一版本的 AI 核验记录与历史轮次，确保批注不因改稿丢失。"""
        with self.lock:
            src_check = self.check_path(article_id, from_version)
            if not src_check.is_file():
                return
            src_hist = self.check_history_dir(article_id, from_version)
            dst_hist = self.check_history_dir(article_id, to_version)
            if src_hist.is_dir():
                dst_hist.mkdir(parents=True, exist_ok=True)
                for item in sorted(src_hist.glob("round-*.json")):
                    shutil.copy2(item, dst_hist / item.name)
            payload = json.loads(src_check.read_text(encoding="utf-8"))
            payload["version"] = to_version
            payload["carried_from"] = from_version
            self._atomic_json(self.check_path(article_id, to_version), payload)
            record = self.load(article_id)
            entry = self.version_record(record, to_version)
            entry["checked"] = True
            entry["last_checked_at"] = payload.get("checked_at")
            entry["issue_count"] = payload.get("issue_count", len(payload.get("issues", [])))
            if payload.get("check_round"):
                entry["check_rounds"] = payload["check_round"]
            self._write_record(record)

    def _inherit_materials(self, record: dict[str, Any]) -> list[tuple[str, bytes]]:
        version = self.latest_version(record)
        if version == 0:
            return []
        return [
            (path.name, path.read_bytes())
            for path in self.material_paths(record["article_id"], version)
        ]

    def _write_version_files(
        self,
        article_id: str,
        version: int,
        manuscript_name: str,
        manuscript_bytes: bytes,
        materials: Sequence[tuple[str, bytes]],
    ) -> None:
        base = self.version_dir(article_id, version)
        manuscript_dir = base / "manuscript"
        materials_dir = base / "materials"
        manuscript_dir.mkdir(parents=True, exist_ok=True)
        materials_dir.mkdir(parents=True, exist_ok=True)

        (manuscript_dir / safe_filename(manuscript_name, "稿件.docx")).write_bytes(manuscript_bytes)

        taken: set[str] = set()
        for name, blob in materials:
            unique = _unique_name(safe_filename(name, "材料.docx"), taken)
            taken.add(unique)
            (materials_dir / unique).write_bytes(blob)

    def _version_entry(
        self,
        article_id: str,
        version: int,
        note: str,
        title: str,
        *,
        author_role: str | None = None,
        author: str | None = None,
        sealed: bool = False,
        created_at: str | None = None,
    ) -> dict[str, Any]:
        # 文件已落盘，这里回读真实文件名与大小，保证元数据和磁盘一致。
        manuscript = self.manuscript_path(article_id, version)
        materials = self.material_paths(article_id, version)
        excerpt, word_count = docx_metrics(manuscript)
        stamp = created_at or now_iso()
        return {
            "version": version,
            "title": title,
            "note": note,
            "created_at": stamp,
            "edited_at": stamp,
            "author_role": author_role,
            "author": author,
            "sealed": bool(sealed),
            "excerpt": excerpt,
            "word_count": word_count,
            "manuscript": _file_info(manuscript),
            "materials": [_file_info(path) for path in materials],
            "checked": False,
            "last_checked_at": None,
            "issue_count": None,
        }

    def save_record(self, record: dict[str, Any]) -> None:
        self._write_record(record)

    @staticmethod
    def _atomic_json(path: Path, payload: dict[str, Any]) -> None:
        temporary = path.with_suffix(".tmp")
        temporary.write_text(json.dumps(payload, ensure_ascii=False, indent=2), encoding="utf-8")
        temporary.replace(path)

    def _write_record(self, record: dict[str, Any]) -> None:
        article_id = record["article_id"]
        if self.records:
            self.records.save(article_id, record)
            return
        path = self.article_dir(article_id) / "article.json"
        self._atomic_json(path, record)


    # ---------------------------------------------------------------- 读取

    def load(self, article_id: str) -> dict[str, Any]:
        folder = self.article_dir(article_id)
        if self.records:
            record = self.records.load(article_id)
            if record is None:
                raise NotFound(f"找不到稿件：{article_id}")
            return record
        path = folder / "article.json"
        if not path.exists():
            raise NotFound(f"找不到稿件：{article_id}")
        return json.loads(path.read_text(encoding="utf-8"))

    def list_all(self) -> list[dict[str, Any]]:
        if self.records:
            return sorted(self.records.list_all(), key=lambda item: item["created_at"], reverse=True)
        if not self.articles_dir.exists():
            return []
        records: list[dict[str, Any]] = []
        for folder in sorted(item for item in self.articles_dir.iterdir() if item.is_dir()):
            meta = folder / "article.json"
            if not meta.is_file():
                continue
            try:
                records.append(json.loads(meta.read_text(encoding="utf-8")))
            except json.JSONDecodeError:
                continue
        records.sort(key=lambda item: item.get("created_at") or "", reverse=True)
        return records

    @staticmethod
    def latest_version(record: dict[str, Any]) -> int:
        return max((int(item["version"]) for item in record.get("versions", [])), default=0)

    def version_record(self, record: dict[str, Any], version: int) -> dict[str, Any]:
        for item in record.get("versions", []):
            if int(item["version"]) == int(version):
                return item
        raise NotFound(f"稿件 {record.get('article_id')} 没有第 {version} 版。")

    # ---------------------------------------------------------------- 批注

    def save_check(self, article_id: str, version: int, payload: dict[str, Any]) -> None:
        with self.lock:
            record = self.load(article_id)
            entry = self.version_record(record, version)
            self._atomic_json(self.check_path(article_id, version), payload)
            entry["checked"] = True
            entry["last_checked_at"] = payload.get("checked_at")
            entry["issue_count"] = payload.get("issue_count", 0)
            record["updated_at"] = now_iso()
            self._write_record(record)

    def append_check(
        self, article_id: str, version: int, payload: dict[str, Any], round_no: int | None = None,
    ) -> int:
        """把本轮核验另存一份，并刷新 check.json；历史轮次一份都不丢。

        这里是"重新核验只增不减不改"的落点：每轮单独一个文件，
        check.json 只作为"当前合并结果"的快捷读取口。
        """
        with self.lock:
            folder = self.check_history_dir(article_id, version)
            folder.mkdir(parents=True, exist_ok=True)
            resolved = round_no or (len(list(folder.glob("round-*.json"))) + 1)
            self._atomic_json(folder / f"round-{resolved:02d}.json", payload)
            record = self.load(article_id)
            entry = self.version_record(record, version)
            self._atomic_json(self.check_path(article_id, version), payload)
            entry["checked"] = True
            entry["last_checked_at"] = payload.get("checked_at")
            entry["issue_count"] = payload.get("issue_count", 0)
            entry["check_rounds"] = resolved
            record["updated_at"] = now_iso()
            self._write_record(record)
            return resolved

    def load_check_history(self, article_id: str, version: int) -> list[dict[str, Any]]:
        """按轮次顺序返回该版本的全部核验结果；没有历史时返回空列表。"""
        folder = self.check_history_dir(article_id, version)
        if not folder.exists():
            return []
        payloads: list[dict[str, Any]] = []
        paths = [path for path in folder.glob("round-*.json") if path.stem[6:].isdigit()]
        for path in sorted(paths, key=lambda path: int(path.stem[6:])):
            try:
                payloads.append(json.loads(path.read_text(encoding="utf-8")))
            except json.JSONDecodeError:
                continue
        return payloads

    def signed_path(self, article_id: str, version: int) -> Path:
        return self.version_dir(article_id, version) / "签发版.docx"

    def load_check(self, article_id: str, version: int) -> dict[str, Any] | None:
        path = self.check_path(article_id, version)
        if not path.exists():
            return None
        return json.loads(path.read_text(encoding="utf-8"))

    # ---------------------------------------------------------------- 删除

    def delete(self, article_id: str) -> None:
        """只在上传校验失败时回滚用：删掉刚建的那个稿件目录。"""
        target = self.article_dir(article_id)
        if target.parent != self.articles_dir:
            raise ValueError(f"拒绝删除不安全的路径：{target}")
        if self.records:
            self.records.delete(article_id)
        shutil.rmtree(target, ignore_errors=True)

    def archive_all_articles(self) -> Path | None:
        """把当前所有稿件目录归档到 data/_trash/<timestamp>/（演示重置用）。"""
        with self.lock:
            records = self.records.list_all() if self.records else []
            for record in records:
                folder = self.article_dir(record["article_id"])
                folder.mkdir(parents=True, exist_ok=True)
                self._atomic_json(folder / "article.json", record)
            if not self.articles_dir.exists() or not any(self.articles_dir.iterdir()):
                return None
            stamp = datetime.now().strftime("%Y%m%d-%H%M%S") + "-" + secrets.token_hex(2)
            trash_dir = self.root / "_trash" / stamp
            trash_dir.parent.mkdir(parents=True, exist_ok=True)
            self.articles_dir.rename(trash_dir)
            if self.records and records:
                try:
                    self.records.delete_many([record["article_id"] for record in records])
                except Exception:
                    trash_dir.rename(self.articles_dir)
                    raise
            return trash_dir
