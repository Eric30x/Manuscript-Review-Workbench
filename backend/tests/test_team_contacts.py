"""Team directory and member-ID routing through the public API."""

import sqlite3
import sys
from pathlib import Path

import pytest
from fastapi.testclient import TestClient

BACKEND_ROOT = Path(__file__).resolve().parents[1]
if str(BACKEND_ROOT) not in sys.path:
    sys.path.insert(0, str(BACKEND_ROOT))

from server import main  # noqa: E402
from server.store import ArticleStore  # noqa: E402


DEMO_PASSWORD = "contacts-test-demo-password"
MEMBER_PASSWORD = "contacts-test-member-password"


@pytest.fixture()
def client(tmp_path, monkeypatch):
    monkeypatch.setenv("WORKBENCH_DATA_DIR", str(tmp_path))
    monkeypatch.setenv("WORKBENCH_DEMO_PASSWORD", DEMO_PASSWORD)
    monkeypatch.setenv("WORKBENCH_REQUIRE_CHECK", "0")
    monkeypatch.setenv("WORKBENCH_AUTO_SEED", "0")
    monkeypatch.delenv("WORKBENCH_DEMO_FINAL_PASSWORD", raising=False)
    monkeypatch.setattr(main, "store", ArticleStore(tmp_path))
    return TestClient(main.app)


def login(client, **payload):
    response = client.post("/api/session", json=payload)
    assert response.status_code == 200, response.text
    return {"Authorization": f"Bearer {response.json()['token']}"}


def create_member(client, owner, account, name="王老师"):
    response = client.post("/api/contacts", headers=owner, json={
        "account": account, "name": name, "initial_password": MEMBER_PASSWORD,
        "department": "融媒体中心", "title": "指导老师",
    })
    assert response.status_code == 201, response.text
    return response.json()["member"]


def test_contacts_are_private_persistent_and_idempotent(client, tmp_path):
    writer = login(client, role="WRITER", password=DEMO_PASSWORD)
    editor = login(client, role="REVIEW_L1", password=DEMO_PASSWORD)
    assert client.get("/api/contacts").status_code == 401
    assert client.get("/api/reviewers?team=true").status_code == 401
    assert client.get("/api/reviewers").status_code == 200
    result = client.get("/api/contacts/search", headers=writer, params={"keyword": "林小舟"}).json()["users"]
    assert result[0]["is_self"] is True
    assert client.post("/api/contacts", headers=writer, json={"member_id": "WRITER"}).status_code == 409

    body = {"member_id": "REVIEW_L1"}
    assert client.post("/api/contacts", headers=writer, json=body).status_code == 201
    again = client.post("/api/contacts", headers=writer, json=body)
    assert again.status_code == 200 and again.json()["added"] is False
    assert client.get("/api/contacts", headers=editor).json() == {"count": 0, "members": []}
    assert client.delete("/api/contacts/REVIEW_L1", headers=editor).json() == {"removed": False}

    reviewer = create_member(client, writer, "wang.laoshi")
    assert set(reviewer) == {"id", "account", "name", "department", "title", "role", "can_review"}
    assert reviewer["department"] == "融媒体中心"
    listed = client.get("/api/contacts", headers=writer).json()["members"]
    assert [member["id"] for member in listed] == [reviewer["id"], "REVIEW_L1"]
    with sqlite3.connect(tmp_path / "team_contacts.sqlite3") as db:
        stored = db.execute("SELECT password_hash FROM members WHERE id = ?", (reviewer["id"],)).fetchone()[0]
        assert MEMBER_PASSWORD not in stored
    found = client.get("/api/contacts/search", headers=editor, params={"keyword": "WANG.LAOSHI"}).json()["users"]
    assert found[0]["id"] == reviewer["id"] and found[0]["is_added"] is False
    result = client.get("/api/contacts/search", headers=writer, params={"keyword": "王老师"}).json()["users"]
    assert result[0]["is_added"] is True
    assert client.post("/api/session", json={"account": reviewer["account"], "password": DEMO_PASSWORD}).status_code == 401
    assert client.post("/api/session", json={"role": reviewer["id"], "password": DEMO_PASSWORD}).status_code == 401
    member_session = login(client, account="WANG.LAOSHI", password=MEMBER_PASSWORD)
    assert client.get("/api/contacts", headers=member_session).json()["count"] == 0
    assert client.delete(f"/api/contacts/{reviewer['id']}", headers=writer).json() == {"removed": True}
    assert login(client, account="wang.laoshi", password=MEMBER_PASSWORD)


def test_contact_input_errors_do_not_disclose_passwords(client):
    writer = login(client, role="WRITER", password=DEMO_PASSWORD)
    create_member(client, writer, "chen")
    duplicate = client.post("/api/contacts", headers=writer, json={
        "account": "CHEN", "name": "陈老师", "initial_password": MEMBER_PASSWORD,
    })
    assert duplicate.status_code == 409
    invalid = client.post("/api/contacts", headers=writer, json={
        "account": "contains spaces", "initial_password": MEMBER_PASSWORD,
    })
    assert invalid.status_code == 422
    assert MEMBER_PASSWORD not in invalid.text
    assert client.get("/api/contacts", headers=writer).json()["count"] == 1


def test_member_assignment_to_pending_transfer_and_signature(client):
    writer = login(client, role="WRITER", password=DEMO_PASSWORD)
    editor = login(client, role="REVIEW_L1", password=DEMO_PASSWORD)
    first = create_member(client, writer, "reviewer.first")
    first_session = login(client, account=first["account"], password=MEMBER_PASSWORD)
    second = create_member(client, first_session, "reviewer.second")
    second_session = login(client, account=second["account"], password=MEMBER_PASSWORD)
    created = client.post("/api/manuscripts/text", headers=writer, json={"paragraphs": ["团队审稿测试。"]})
    url = f"/api/manuscripts/{created.json()['article_id']}"

    def action(headers, name, member_id=None):
        payload = {"action": name, "version": 1}
        if member_id is not None:
            payload["next_reviewer_id"] = member_id
        return client.post(f"{url}/actions", headers=headers, json=payload)

    assert action(writer, "SUBMIT", second["id"]).status_code == 403
    assert action(writer, "SUBMIT", "WRITER").status_code == 409
    selected = action(writer, "SUBMIT", first["id"])
    assert selected.status_code == 200, selected.text
    assert selected.json()["handler"]["member_id"] == first["id"]
    assert client.get("/api/manuscripts?pending=true", headers=first_session).json()["count"] == 1
    assert client.get(url, headers=second_session).status_code == 403
    assert client.get(url, headers=editor).status_code == 403

    picker = client.get("/api/reviewers", headers=first_session, params={"team": True, "article_id": created.json()["article_id"]})
    assert [member["id"] for member in picker.json()["reviewers"]] == [second["id"]]
    assert client.delete(f"/api/contacts/{first['id']}", headers=writer).json() == {"removed": True}
    assert client.get(url, headers=first_session).status_code == 200
    assert action(first_session, "PASS", first["id"]).status_code == 409
    assert action(first_session, "PASS").status_code == 422
    forwarded = action(first_session, "PASS", second["id"])
    assert forwarded.status_code == 200, forwarded.text
    assert forwarded.json()["handler"]["member_id"] == second["id"]
    assert [member["member_id"] for member in forwarded.json()["chain"]] == ["WRITER", first["id"], second["id"]]
    assert client.get("/api/manuscripts?pending=true", headers=first_session).json()["count"] == 0
    assert client.get("/api/manuscripts?pending=true", headers=second_session).json()["count"] == 1
    assert action(second_session, "PASS", first["id"]).status_code == 409
    signed = action(second_session, "SIGN")
    assert signed.status_code == 200, signed.text
    assert signed.json()["timeline"][-1]["role"] == second["id"]
    assert signed.json()["timeline"][-1]["actor"] == second["name"]
