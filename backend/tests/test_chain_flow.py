"""《前端重构文档》新规则的回归测试。

覆盖：审核链（入链定级、选定下一位）、签发权下放（任一审稿人可签发、链短也不缺键）、
草稿删除边界、重新核验只增不减、AI 建议采纳留痕与撤销。
"""

from __future__ import annotations

import io
import sys
from pathlib import Path

import pytest
from docx import Document
from fastapi.testclient import TestClient

BACKEND_ROOT = Path(__file__).resolve().parents[1]
if str(BACKEND_ROOT) not in sys.path:
    sys.path.insert(0, str(BACKEND_ROOT))

from server import main as server_main  # noqa: E402
from server.store import ArticleStore  # noqa: E402

PASSWORD = "chain-flow-test-password"
PARAGRAPHS = [
    "校园开放日活动侧记",
    "11月20日，校园开放日在中心广场举行，共吸引约200人到场参与。",
]


def docx_bytes(paragraphs) -> bytes:
    document = Document()
    for text in paragraphs:
        document.add_paragraph(text)
    buffer = io.BytesIO()
    document.save(buffer)
    return buffer.getvalue()


@pytest.fixture()
def client(tmp_path, monkeypatch):
    monkeypatch.setenv("WORKBENCH_DEMO_PASSWORD", PASSWORD)
    monkeypatch.delenv("WORKBENCH_DEMO_FINAL_PASSWORD", raising=False)
    monkeypatch.setenv("WORKBENCH_REQUIRE_CHECK", "0")
    monkeypatch.setenv("WORKBENCH_AUTO_SEED", "0")
    monkeypatch.setattr(server_main, "store", ArticleStore(tmp_path / "data"))
    monkeypatch.setattr(server_main, "build_client", lambda: object())
    monkeypatch.setattr(server_main, "review_docx_files", lambda *args, **kwargs: {"issues": []})
    return TestClient(server_main.app)


def login(client: TestClient, role: str) -> dict[str, str]:
    response = client.post("/api/session", json={"role": role, "password": PASSWORD})
    assert response.status_code == 200, response.text
    return {"Authorization": "Bearer " + response.json()["token"]}


@pytest.fixture()
def accounts(client) -> dict[str, dict[str, str]]:
    return {role: login(client, role) for role in ("WRITER", "REVIEW_L1", "REVIEW_L2", "FINAL")}


def submit(client: TestClient, accounts) -> str:
    created = client.post(
        "/api/manuscripts",
        headers=accounts["WRITER"],
        files=[("manuscript", ("稿件.docx", docx_bytes(PARAGRAPHS)))],
    )
    assert created.status_code == 201, created.text
    article_id = created.json()["article_id"]
    submitted = client.post(
        f"/api/manuscripts/{article_id}/actions",
        headers=accounts["WRITER"],
        json={"action": "SUBMIT", "version": 1},
    )
    assert submitted.status_code == 200, submitted.text
    return article_id


def act(client: TestClient, accounts, article_id: str, role: str, action: str, version: int = 1, **extra):
    return client.post(
        f"/api/manuscripts/{article_id}/actions",
        headers=accounts[role],
        json={"action": action, "version": version, **extra},
    )


def test_submit_opens_chain_with_first_reviewer(client, accounts):
    article_id = submit(client, accounts)
    detail = client.get(f"/api/manuscripts/{article_id}", headers=accounts["WRITER"]).json()
    # 链成员按入链顺序列出写稿人与第 1 审，级次由入链后生成（而非登录时预设）
    assert [(item["level_label"], item["name"]) for item in detail["chain"]] == [
        ("写稿人", "林小舟"),
        ("初审", "沈佳"),
    ]
    assert detail["handler"]["name"] == "沈佳"
    assert detail["handler"]["level_label"] == "初审"
    # 送审后审稿人尚未处理前，写稿人仅持有撤回动作（v2 WITHDRAW 规则）
    assert detail["allowed_actions"] == ["WITHDRAW"]
    handler_view = client.get(
        f"/api/manuscripts/{article_id}", headers=accounts["REVIEW_L1"]
    ).json()
    assert handler_view["allowed_actions"] == ["COMMENT", "RETURN", "PASS", "SIGN"]


def test_pick_next_reviewer_extends_chain_and_any_reviewer_can_sign(client, accounts):
    article_id = submit(client, accounts)
    advanced = act(client, accounts, article_id, "REVIEW_L1", "PASS", next_reviewer="顾言")
    assert advanced.status_code == 200, advanced.text
    detail = advanced.json()
    assert [item["name"] for item in detail["chain"]] == ["林小舟", "沈佳", "顾言"]
    assert detail["handler"]["name"] == "顾言"
    assert detail["handler"]["level_label"] == "复审"

    # 签发权下放：第 2 审（不是"终审负责人"）直接签发，链到此结束
    signed = act(client, accounts, article_id, "REVIEW_L2", "SIGN")
    assert signed.status_code == 200, signed.text
    final = signed.json()
    assert final["status"] == "SIGNED"
    assert final["handler"] is None
    assert final["sign_line"] == "初审：沈佳　复审：顾言"

    download = client.get(f"/api/manuscripts/{article_id}/signed", headers=accounts["WRITER"])
    assert download.status_code == 200
    body = [item.text for item in Document(io.BytesIO(download.content)).paragraphs]
    assert body[-1] == "初审：沈佳　复审：顾言"


def test_single_reviewer_chain_signs_without_missing_key(client, accounts):
    """链上只有一个人时，旧实现会在 signers['SECOND'] 上抛 KeyError。"""
    article_id = submit(client, accounts)
    signed = act(client, accounts, article_id, "REVIEW_L1", "SIGN")
    assert signed.status_code == 200, signed.text
    assert signed.json()["sign_line"] == "初审：沈佳"


def test_only_current_handler_can_act(client, accounts):
    article_id = submit(client, accounts)
    assert act(client, accounts, article_id, "REVIEW_L2", "PASS").status_code == 403
    assert act(client, accounts, article_id, "FINAL", "SIGN").status_code == 403
    assert act(client, accounts, article_id, "WRITER", "PASS").status_code == 403
    # 只有当前处理人能往下走
    assert act(client, accounts, article_id, "REVIEW_L1", "PASS").status_code == 200
    assert act(client, accounts, article_id, "REVIEW_L1", "PASS").status_code == 403
    assert act(client, accounts, article_id, "REVIEW_L2", "PASS").status_code == 200


def test_pending_list_follows_current_handler(client, accounts):
    article_id = submit(client, accounts)
    pending_l1 = client.get("/api/manuscripts?pending=true", headers=accounts["REVIEW_L1"]).json()
    pending_l2 = client.get("/api/manuscripts?pending=true", headers=accounts["REVIEW_L2"]).json()
    assert pending_l1["count"] == 1 and pending_l2["count"] == 0
    entry = pending_l1["articles"][0]
    assert entry["handler"]["name"] == "沈佳"
    assert entry["chain_summary"] == "林小舟 → 沈佳"
    assert act(client, accounts, article_id, "REVIEW_L1", "PASS", next_reviewer="顾言").status_code == 200
    assert client.get("/api/manuscripts?pending=true", headers=accounts["REVIEW_L2"]).json()["count"] == 1
    assert client.get("/api/manuscripts?pending=true", headers=accounts["REVIEW_L1"]).json()["count"] == 0


def test_reviewer_pool_endpoint(client):
    body = client.get("/api/reviewers").json()
    assert body["count"] == 3
    assert {item["name"] for item in body["reviewers"]} == {"沈佳", "顾言", "郑毅"}


def test_unknown_next_reviewer_is_rejected(client, accounts):
    article_id = submit(client, accounts)
    refused = act(client, accounts, article_id, "REVIEW_L1", "PASS", next_reviewer="查无此人")
    assert refused.status_code == 422
    assert "审稿人" in refused.json()["detail"]


def test_delete_draft_rules(client, accounts):
    created = client.post(
        "/api/manuscripts",
        headers=accounts["WRITER"],
        files=[("manuscript", ("草稿.docx", docx_bytes(PARAGRAPHS)))],
    )
    article_id = created.json()["article_id"]
    assert client.delete(f"/api/manuscripts/{article_id}", headers=accounts["REVIEW_L1"]).status_code == 403
    deleted = client.delete(f"/api/manuscripts/{article_id}", headers=accounts["WRITER"])
    assert deleted.status_code == 200 and deleted.json()["deleted"] is True
    assert client.get(f"/api/manuscripts/{article_id}", headers=accounts["WRITER"]).status_code == 404

    # 已送审的稿件不给删，并说明原因
    other = submit(client, accounts)
    refused = client.delete(f"/api/manuscripts/{other}", headers=accounts["WRITER"])
    assert refused.status_code == 409
    assert "不能删除" in refused.json()["detail"]


def test_recheck_only_appends_new_issues(client, accounts, monkeypatch):
    calls = {"count": 0}
    first_issue = {
        "paragraph_id": "P2",
        "quote": "共吸引约200人到场参与",
        "category": "COUNT",
        "reason": "人数缺少出处",
        "evidence": [],
        "suggestion": "补充签到材料",
    }
    second_issue = {
        "paragraph_id": "P2",
        "quote": "校园开放日在中心广场举行",
        "category": "LOCATION",
        "reason": "地点缺少出处",
        "evidence": [],
        "suggestion": "补充场地确认",
    }

    def review(*args, **kwargs):
        calls["count"] += 1
        return {"issues": [first_issue] if calls["count"] == 1 else [first_issue, second_issue]}

    monkeypatch.setattr(server_main, "review_docx_files", review)
    created = client.post(
        "/api/manuscripts",
        headers=accounts["WRITER"],
        files=[("manuscript", ("稿件.docx", docx_bytes(PARAGRAPHS)))],
    )
    article_id = created.json()["article_id"]
    url = f"/api/manuscripts/{article_id}/versions/1/check"

    first = client.post(url, headers=accounts["WRITER"]).json()
    assert first["check_round"] == 1 and first["issue_count"] == 1
    assert all(item["round"] == 1 for item in first["issues"])

    second = client.post(url, headers=accounts["WRITER"]).json()
    assert second["check_round"] == 2
    assert second["new_issue_count"] == 1
    # 旧问题一条不减、一字不改，排在最前；新问题追加在后并标注本轮来源
    assert [item["quote"] for item in second["issues"]] == [
        "共吸引约200人到场参与",
        "校园开放日在中心广场举行",
    ]
    assert second["issues"][0]["status"] == first["issues"][0]["status"]
    assert second["issues"][1]["round"] == 2
    # 历史轮次仍然拿得到
    history = sorted((server_main.store.check_history_dir(article_id, 1)).glob("round-*.json"))
    assert [item.name for item in history] == ["round-01.json", "round-02.json"]


def test_adoption_is_recorded_and_undoable(client, accounts):
    article_id = submit(client, accounts)
    recorded = client.post(
        f"/api/manuscripts/{article_id}/adoptions",
        headers=accounts["REVIEW_L1"],
        json={
            "version": 1,
            "action": "ADOPT",
            "issue_id": "i-1",
            "paragraph_id": "P2",
            "quote": "共吸引约200人到场参与",
            "suggestion": "改为现场签到 126 人",
        },
    )
    assert recorded.status_code == 200, recorded.text
    entry = recorded.json()["adoption"]
    assert entry["actor"] == "沈佳" and entry["mode"] == "ADOPT"

    # 采纳也要写进流转记录，链内成员可见
    detail = client.get(f"/api/manuscripts/{article_id}", headers=accounts["REVIEW_L1"]).json()
    assert any(event["action"] == "ADOPT" for event in detail["timeline"])
    assert detail["adoptions"][0]["issue_id"] == "i-1"

    undone = client.post(
        f"/api/manuscripts/{article_id}/adoptions",
        headers=accounts["REVIEW_L1"],
        json={"version": 1, "action": "UNDO", "issue_id": "i-1"},
    )
    assert undone.status_code == 200
    assert undone.json()["adoption"]["undone_by"] == "沈佳"
