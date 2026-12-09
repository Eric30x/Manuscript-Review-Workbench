"""Persistent team accounts and a separate, one-way address book for each account."""

from __future__ import annotations

import hashlib
import hmac
import secrets
import sqlite3
from contextlib import contextmanager
from pathlib import Path
from typing import Iterator
from uuid import uuid4


MEMBER_PREFIX = "member-"
_PASSWORD_ROUNDS = 600_000
_SCHEMA = """
CREATE TABLE IF NOT EXISTS members (
    id TEXT PRIMARY KEY,
    account TEXT NOT NULL UNIQUE,
    name TEXT NOT NULL,
    department TEXT NOT NULL,
    title TEXT NOT NULL,
    password_hash TEXT NOT NULL
);
CREATE TABLE IF NOT EXISTS contacts (
    sequence INTEGER PRIMARY KEY AUTOINCREMENT,
    owner_id TEXT NOT NULL,
    member_id TEXT NOT NULL,
    UNIQUE (owner_id, member_id)
);
"""


class AccountTaken(Exception):
    pass


def _password_digest(password: str, salt: str) -> str:
    return hashlib.pbkdf2_hmac("sha256", password.encode(), bytes.fromhex(salt), _PASSWORD_ROUNDS).hex()


def verify_password(password: str, stored: str | None) -> bool:
    # Unknown accounts still incur the password verification cost.
    salt, digest = stored.split("$", 1) if stored else ("0" * 32, "0" * 64)
    matches = hmac.compare_digest(_password_digest(password, salt), digest)
    return stored is not None and matches


def _profile(row: sqlite3.Row) -> dict[str, str | bool]:
    return {
        "id": row["id"],
        "account": row["account"],
        "name": row["name"],
        "department": row["department"],
        "title": row["title"],
        "role": "REVIEWER",
        "can_review": True,
    }


class TeamContactStore:
    def __init__(self, root: Path) -> None:
        self.path = root / "team_contacts.sqlite3"

    @contextmanager
    def _connect(self) -> Iterator[sqlite3.Connection]:
        self.path.parent.mkdir(parents=True, exist_ok=True)
        connection = sqlite3.connect(self.path, timeout=10)
        connection.row_factory = sqlite3.Row
        try:
            connection.executescript(_SCHEMA)
            with connection:
                yield connection
        finally:
            connection.close()

    def member(self, member_id: str) -> dict[str, str | bool] | None:
        row = self._member_row(member_id, None)
        return _profile(row) if row is not None else None

    def credentials(
        self, *, member_id: str | None = None, account: str | None = None,
    ) -> tuple[dict[str, str | bool], str] | None:
        row = self._member_row(member_id, account)
        return (_profile(row), row["password_hash"]) if row is not None else None

    def _member_row(self, member_id: str | None, account: str | None) -> sqlite3.Row | None:
        if not self.path.is_file():
            return None
        with self._connect() as connection:
            return connection.execute(
                "SELECT * FROM members WHERE id = ? OR account = ?", (member_id, account),
            ).fetchone()

    def search(self, keyword: str) -> list[dict[str, str | bool]]:
        if not self.path.is_file():
            return []
        needle = keyword.casefold()
        # Escape LIKE wildcards so searching for an account is always literal.
        pattern = "%" + needle.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%"
        with self._connect() as connection:
            rows = connection.execute(
                """SELECT id, account, name, department, title FROM members
                   WHERE account LIKE ? ESCAPE '!' OR name LIKE ? ESCAPE '!'
                   ORDER BY (account = ?) DESC, name, account LIMIT 50""",
                (pattern, pattern, needle),
            ).fetchall()
            return [_profile(row) for row in rows]

    def contact_ids(self, owner_id: str) -> list[str]:
        if not self.path.is_file():
            return []
        with self._connect() as connection:
            rows = connection.execute(
                "SELECT member_id FROM contacts WHERE owner_id = ? ORDER BY sequence DESC", (owner_id,),
            ).fetchall()
            return [row["member_id"] for row in rows]

    def contains(self, owner_id: str, member_id: str) -> bool:
        if not self.path.is_file():
            return False
        with self._connect() as connection:
            return connection.execute(
                "SELECT 1 FROM contacts WHERE owner_id = ? AND member_id = ?", (owner_id, member_id),
            ).fetchone() is not None

    def add(self, owner_id: str, member_id: str) -> bool:
        with self._connect() as connection:
            cursor = connection.execute(
                "INSERT INTO contacts (owner_id, member_id) VALUES (?, ?) ON CONFLICT DO NOTHING",
                (owner_id, member_id),
            )
            return cursor.rowcount == 1

    def create_and_add(
        self, owner_id: str, *, account: str, name: str, initial_password: str, department: str, title: str,
    ) -> dict[str, str | bool]:
        member_id = MEMBER_PREFIX + uuid4().hex
        salt = secrets.token_hex(16)
        stored = f"{salt}${_password_digest(initial_password, salt)}"
        with self._connect() as connection:
            cursor = connection.execute(
                """INSERT INTO members (id, account, name, department, title, password_hash)
                   VALUES (?, ?, ?, ?, ?, ?) ON CONFLICT (account) DO NOTHING""",
                (member_id, account, name, department, title, stored),
            )
            if cursor.rowcount != 1:
                raise AccountTaken
            connection.execute("INSERT INTO contacts (owner_id, member_id) VALUES (?, ?)", (owner_id, member_id))
            row = connection.execute("SELECT * FROM members WHERE id = ?", (member_id,)).fetchone()
        return _profile(row)

    def remove(self, owner_id: str, member_id: str) -> bool:
        if not self.path.is_file():
            return False
        with self._connect() as connection:
            cursor = connection.execute("DELETE FROM contacts WHERE owner_id = ? AND member_id = ?", (owner_id, member_id))
            return cursor.rowcount == 1
