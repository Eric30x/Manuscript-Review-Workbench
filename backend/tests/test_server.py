"""后端接口自测：上传 + AI 检查。默认用假 AI 结果，不花 token、不连网。

跑法（在 backend 目录下）::

    python -m pytest -q

想真连一次 DeepSeek，另开一档::

    set RUN_LIVE_AI=1
    python -m pytest -q -k live
"""

from __future__ import annotations

import io
import os
import secrets
import sys
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

import pytest
from docx import Document
from fastapi.testclient import TestClient

BACKEND_ROOT = Path(__file__).resolve().parents[1]
if str(BACKEND_ROOT) not in sys.path:
    sys.path.insert(0, str(BACKEND_ROOT))

from server import main as server_main  # noqa: E402
from server.store import ArticleStore  # noqa: E402
from ai import verification  # noqa: E402

ORIGINAL_BUILD_CLIENT = server_main.build_client

MANUSCRIPT_PARAGRAPHS = [
    "校园开放日活动侧记",
    "11月20日，校园开放日在中心广场举行，共吸引约200人到场参与。",
]
MATERIAL_ROWS = [["序号", "姓名"], ["1", "林小舟"], ["2", "沈佳"]]


def docx_bytes(paragraphs, table_rows=None) -> bytes:
    document = Document()
    for text in paragraphs:
        document.add_paragraph(text)
    if table_rows:
        table = document.add_table(rows=len(table_rows), cols=len(table_rows[0]))
        for row_index, row in enumerate(table_rows):
            for col_index, value in enumerate(row):
                table.cell(row_index, col_index).text = value
    buffer = io.BytesIO()
    document.save(buffer)
    return buffer.getvalue()


def fake_result() -> dict:
    return {
        "issues": [
            {
                "paragraph_id": "P2",
                "quote": "共吸引约200人到场参与",
                "reason": "材料显示报名 120 人、签到 86 人，都支持不了 200 人到场。",
                "evidence": [
                    {"source": "报名统计.docx", "quote": "线上报名合计：120人。"},
                    {"source": "签到汇总.docx", "quote": "现场实际签到人数：86人。"},
                ],
                "suggestion": "按签到汇总改成「现场签到86人」。",
            }
        ]
    }


@pytest.fixture()
def client(tmp_path, monkeypatch):
    monkeypatch.delenv("WORKBENCH_DEMO_PASSWORD", raising=False)
    monkeypatch.delenv("WORKBENCH_REQUIRE_AUTH", raising=False)
    monkeypatch.setenv("WORKBENCH_REQUIRE_CHECK", "0")
    monkeypatch.setenv("WORKBENCH_AUTO_SEED", "0")
    monkeypatch.setattr(server_main, "store", ArticleStore(tmp_path / "data"))
    monkeypatch.setattr(server_main, "build_client", lambda: object())
    monkeypatch.setattr(server_main, "review_docx_files", lambda *args, **kwargs: fake_result())
    return TestClient(server_main.app)


def upload(client, material_names=("报名统计.docx", "签到汇总.docx")) -> dict:
    files = [
        (
            "manuscript",
            (
                "稿件初稿.docx",
                docx_bytes(MANUSCRIPT_PARAGRAPHS),
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            ),
        )
    ]
    for name in material_names:
        files.append(("materials", (name, docx_bytes(["材料正文"], MATERIAL_ROWS), "application/octet-stream")))
    response = client.post("/api/manuscripts", files=files)
    assert response.status_code == 201, response.text
    return response.json()


def test_health_reports_ai_state(client):
    body = client.get("/health").json()
    assert body["status"] == "ok"
    assert body["base_url"].startswith("http")


def test_public_mode_requires_session_for_manuscripts_and_review(client, monkeypatch):
    monkeypatch.setenv("WORKBENCH_REQUIRE_AUTH", "1")
    assert client.get("/health").status_code == 200
    assert client.get("/api/accounts").status_code == 200
    assert client.get("/api/manuscripts").status_code == 401
    assert client.get("/api/lexicon").status_code == 401

    password = secrets.token_urlsafe()
    monkeypatch.setenv("WORKBENCH_DEMO_PASSWORD", password)
    login = client.post("/api/session", json={"role": "WRITER", "password": password})
    assert login.status_code == 200
    headers = {"Authorization": f"Bearer {login.json()['token']}"}
    created = client.post(
        "/api/manuscripts",
        files={"manuscript": ("稿件.docx", docx_bytes(MANUSCRIPT_PARAGRAPHS), "application/octet-stream")},
        headers=headers,
    )
    assert created.status_code == 201
    url = f"/api/manuscripts/{created.json()['article_id']}"
    assert client.get(url).status_code == 401
    assert client.post(f"{url}/check-jobs").status_code == 401
    assert client.post(f"{url}/check", headers=headers).status_code == 200
    assert client.get(f"{url}/versions/1/check", headers=headers).status_code == 200


def test_upload_creates_first_revision_and_keeps_material_names(client):
    body = upload(client)
    assert body["version"] == 1
    assert body["article_id"].startswith("ms-")
    assert body["manuscript"]["name"] == "稿件初稿.docx"
    # 关键：参考材料保留原文件名，前端才能显示「这条证据来自签到汇总.docx」
    assert [item["name"] for item in body["materials"]] == ["报名统计.docx", "签到汇总.docx"]


def test_upload_rejects_non_docx(client):
    response = client.post(
        "/api/manuscripts",
        files={"manuscript": ("坏文件.docx", b"this is definitely not a docx", "application/octet-stream")},
    )
    assert response.status_code == 400
    assert "docx" in response.json()["detail"]
    assert client.get("/api/manuscripts").json()["count"] == 0


def test_check_hands_original_file_names_to_ai(client, monkeypatch):
    seen = {}

    def spy(dummy_client, manuscript_path, material_paths):
        seen["manuscript"] = Path(manuscript_path).name
        seen["materials"] = sorted(Path(item).name for item in material_paths)
        return fake_result()

    monkeypatch.setattr(server_main, "review_docx_files", spy)
    body = upload(client)
    response = client.post(f"/api/manuscripts/{body['article_id']}/versions/1/check")
    assert response.status_code == 200, response.text

    assert seen["manuscript"] == "稿件初稿.docx"
    assert seen["materials"] == ["报名统计.docx", "签到汇总.docx"]

    payload = response.json()
    assert payload["issue_count"] == 1
    assert payload["issues"][0]["evidence"][0]["source"] == "报名统计.docx"
    assert payload["paragraphs"]["P2"].startswith("11月20日")
    # 结构化审校条目：核验状态与字符位置都由后端补全
    assert payload["issues"][0]["status"] in verification.AI_STATUSES
    assert payload["issues"][0]["char_start"] >= 0


def test_check_result_is_saved_and_replayable(client):
    body = upload(client)
    url = f"/api/manuscripts/{body['article_id']}/versions/1/check"
    assert client.post(url).status_code == 200
    again = client.get(url)
    assert again.status_code == 200
    issues = again.json()["issues"]
    assert len(issues) == 1
    # 模型给的原话原样保留，核验状态由程序算出（两条证据都没标关系 -> 待人工核实）
    assert issues[0]["quote"] == fake_result()["issues"][0]["quote"]
    assert issues[0]["status"] == "NEEDS_HUMAN"
    assert issues[0]["needs_human"] is True

    detail = client.get(f"/api/manuscripts/{body['article_id']}").json()
    assert detail["versions"][0]["checked"] is True
    assert detail["versions"][0]["issue_count"] == 1


def test_check_latest_and_unknown_article(client):
    body = upload(client)
    assert client.post(f"/api/manuscripts/{body['article_id']}/check").status_code == 200
    assert client.post("/api/manuscripts/ms-20260101-000000-abcd/check").status_code == 404
    assert client.get(f"/api/manuscripts/{body['article_id']}/versions/9/check").status_code == 404


def test_second_version_can_reuse_materials(client):
    body = upload(client)
    article_id = body["article_id"]
    response = client.post(
        f"/api/manuscripts/{article_id}/versions",
        files={
            "manuscript": (
                "稿件二稿.docx",
                docx_bytes(MANUSCRIPT_PARAGRAPHS + ["按签到口径改成了现场签到86人。"]),
                "application/octet-stream",
            )
        },
    )
    assert response.status_code == 201, response.text
    second = response.json()
    assert second["version"] == 2
    assert [item["name"] for item in second["materials"]] == ["报名统计.docx", "签到汇总.docx"]


def test_check_without_api_key_returns_503(client, monkeypatch):
    monkeypatch.setattr(server_main, "build_client", ORIGINAL_BUILD_CLIENT)
    monkeypatch.setattr(server_main.config, "api_key", lambda: "")
    body = upload(client)
    response = client.post(f"/api/manuscripts/{body['article_id']}/check")
    assert response.status_code == 503


@pytest.mark.skipif(
    os.getenv("RUN_LIVE_AI") != "1" or not os.getenv("DEEPSEEK_API_KEY"),
    reason="真连 DeepSeek 需要 RUN_LIVE_AI=1 且已配置 DEEPSEEK_API_KEY",
)
def test_live_deepseek_smoke(tmp_path):
    from openai import OpenAI

    from ai.ai_review import review_docx_files as real_review

    docs = tmp_path / "docs"
    docs.mkdir()
    (docs / "稿件初稿.docx").write_bytes(docx_bytes(MANUSCRIPT_PARAGRAPHS))
    (docs / "签到汇总.docx").write_bytes(docx_bytes(["现场实际签到人数：86人。"], MATERIAL_ROWS))

    real_client = OpenAI(
        api_key=os.environ["DEEPSEEK_API_KEY"],
        base_url=os.environ.get("DEEPSEEK_BASE_URL", "https://api.deepseek.com"),
        timeout=120,
    )
    result = real_review(real_client, docs / "稿件初稿.docx", [docs / "签到汇总.docx"])
    assert isinstance(result.get("issues"), list)


def test_demo_workflow_persists_signed_version_and_historical_notes(client, monkeypatch):
    monkeypatch.setenv("WORKBENCH_DEMO_PASSWORD", "temporary-test-password")
    accounts = {}

    def login(role):
        response = client.post("/api/session", json={"role": role, "password": "temporary-test-password"})
        assert response.status_code == 200, response.text
        return {"Authorization": "Bearer " + response.json()["token"]}

    for role in ("WRITER", "REVIEW_L1", "REVIEW_L2", "FINAL"):
        accounts[role] = login(role)
    assert client.post("/api/session", json={"role": "FINAL", "password": "wrong"}).status_code == 401

    def act(role, action, version=1, **kwargs):
        return client.post(path + "/actions", headers=accounts[role],
                           json={"action": action, "version": version, **kwargs})

    quote = "共吸引约200人到场参与"
    material = docx_bytes(["线上报名合计：200人。"])
    attendance = docx_bytes(["现场实际签到人数：126人。"])
    submitted = client.post("/api/manuscripts", headers=accounts["WRITER"], files=[
        ("manuscript", ("稿件初稿.docx", docx_bytes(MANUSCRIPT_PARAGRAPHS))),
        ("materials", ("报名统计.docx", material)),
        ("materials", ("签到汇总.docx", attendance)),
    ])
    assert submitted.status_code == 201, submitted.text
    path = "/api/manuscripts/" + submitted.json()["article_id"]
    assert client.get(path).status_code == 401
    assert client.get(path, headers=accounts["REVIEW_L1"]).status_code == 403
    writer = accounts["WRITER"]
    reviewer = accounts["REVIEW_L2"]

    def revise(text, title=None):
        return client.post(path + "/versions", headers=writer,
                           files={"manuscript": ("稿件新版.docx", docx_bytes(text))},
                           data={"title": title} if title else None)

    def assert_display_fields(payload, revision, submitted_no, *, draft):
        assert payload["latest_version"] == revision
        assert payload["latest_submitted_version_no"] == submitted_no
        assert payload["is_current_draft"] is draft

    assert_display_fields(client.get(path, headers=writer).json(), 1, None, draft=True)
    assert revise(MANUSCRIPT_PARAGRAPHS).json()["version"] == 2
    assert_display_fields(client.get("/api/manuscripts", headers=writer).json()["articles"][0],
                          2, None, draft=True)
    assert act("WRITER", "SUBMIT", 2, channel="INVALID").status_code == 422
    assert_display_fields(client.get(path, headers=writer).json(), 2, None, draft=True)
    assert client.post(path + "/versions/2/check", headers=writer).status_code == 200
    first = act("WRITER", "SUBMIT", 2).json()
    assert first["current_step"] == "FIRST"
    assert_display_fields(first, 2, 1, draft=False)
    assert [item["submitted_no"] for item in first["versions"]] == [None, 1]
    assert act("FINAL", "SIGN", 2).status_code == 403
    pending = client.get("/api/manuscripts?pending=true", headers=accounts["REVIEW_L1"]).json()
    assert pending["count"] == 1
    assert_display_fields(pending["articles"][0], 2, 1, draft=False)
    assert act("REVIEW_L1", "PASS", 2).json()["current_step"] == "SECOND"
    assert act("REVIEW_L2", "RETURN", 2, paragraph_id="P2", quote="无法定位", note="核对人数").status_code == 422
    sent_back = act("REVIEW_L2", "RETURN", 2, paragraph_id="P2", quote=quote, note="请区分报名和签到人数")
    assert sent_back.status_code == 200, sent_back.text
    assert sent_back.json()["comments"][-1]["quote"] == quote
    assert act("WRITER", "RESUBMIT", 2).status_code == 409

    corrupt = client.post(path + "/versions", headers=accounts["WRITER"],
                          files={"manuscript": ("坏稿.docx", b"invalid")})
    assert corrupt.status_code == 400
    assert_display_fields(client.get(path, headers=writer).json(), 2, 1, draft=False)
    corrected = "校园开放日共有200人报名，126人签到。"
    assert revise(["待修改的草稿"], title="待修改的标题").json()["version"] == 3
    revision = revise([corrected], title="修改后的标题")
    assert revision.status_code == 201 and revision.json()["version"] == 4
    draft = client.get(path, headers=writer).json()
    assert_display_fields(draft, 4, 1, draft=True)
    assert draft["paragraphs"]["P1"] == corrected
    assert_display_fields(client.get("/api/manuscripts", headers=writer).json()["articles"][0],
                          4, 1, draft=True)

    # 退回期间审核人继续查看上次送审的正文、标题和批注。
    review_detail = client.get(path, headers=reviewer).json()
    assert_display_fields(review_detail, 2, 1, draft=False)
    assert [item["version"] for item in review_detail["versions"]] == [2]
    assert review_detail["title"] == "稿件初稿"
    assert quote in review_detail["paragraphs"]["P2"]
    assert_display_fields(client.get("/api/manuscripts", headers=reviewer).json()["articles"][0],
                          2, 1, draft=False)
    for suffix in ("paragraphs", "manuscript", "materials/0", "check"):
        assert client.get(path + "/versions/4/" + suffix, headers=reviewer).status_code == 404
    assert client.post(path + "/versions/4/check", headers=reviewer).status_code == 404

    def recheck(_client, manuscript, materials, *, review_note):
        assert server_main.read_docx_paragraphs(manuscript) == {"P1": corrected}
        assert review_note == "请区分报名和签到人数"
        assert sorted(path.name for path in materials) == ["报名统计.docx", "签到汇总.docx"]
        return {"issues": []}

    monkeypatch.setattr(server_main, "review_docx_files", recheck)
    checked = client.post(path + "/check", headers=writer)
    assert checked.status_code == 200, checked.text
    assert checked.json()["version"] == 4
    assert checked.json()["issues"] == [] and checked.json()["reviewed_return"]["version"] == 2
    assert client.get(path + "/versions/2/check", headers=writer).json()["issue_count"] == 1
    assert act("WRITER", "RESUBMIT", 3).status_code == 409

    with ThreadPoolExecutor(max_workers=2) as pool:
        responses = [pool.submit(act, "WRITER", "RESUBMIT", 4) for _ in range(2)]
        results = sorted((result.result() for result in responses), key=lambda response: response.status_code)
    assert [response.status_code for response in results] == [200, 403]
    second = results[0].json()
    assert_display_fields(second, 4, 2, draft=False)
    assert second["current_step"] == "SECOND"
    assert [item["submitted_no"] for item in second["versions"]] == [None, 1, None, 2]
    assert second["versions"][-1]["checked"] is True
    assert act("REVIEW_L1", "PASS", 4).status_code == 403
    assert act("REVIEW_L2", "PASS", 4).json()["current_step"] == "FINAL"
    assert act("FINAL", "SIGN", 4).json()["signed_version"] == 4

    # 创建新的存储实例，模拟同一数据目录的服务重启。
    monkeypatch.setattr(server_main, "store", ArticleStore(server_main.store.root))
    detail = client.get(path, headers=accounts["WRITER"]).json()
    assert detail["status"] == "SIGNED" and detail["comments"][0]["version"] == 2
    assert_display_fields(detail, 4, 2, draft=False)
    assert detail["paragraphs"]["P1"] == corrected
    history = client.get(path + "/versions/2/paragraphs", headers=reviewer)
    assert quote in history.json()["P2"]
    downloaded = client.get(path + "/signed", headers=accounts["WRITER"])
    assert downloaded.status_code == 200
    body = [p.text for p in Document(io.BytesIO(downloaded.content)).paragraphs]
    assert body == [corrected, "初审：沈佳　复审：顾言　终审：郑毅"]
    assert client.post(path + "/versions/4/check", headers=writer).status_code == 409


def _stub_openai_client(content: str, *, finish_reason: str = "stop", capture: dict | None = None):
    class _Message:
        def __init__(self, text: str):
            self.content = text

    class _Choice:
        def __init__(self, text: str, reason: str):
            self.message = _Message(text)
            self.finish_reason = reason

    class _Response:
        def __init__(self, text: str, reason: str):
            self.choices = [_Choice(text, reason)]

    class _Completions:
        def create(self, **kwargs):
            if capture is not None:
                capture.update(kwargs)
            return _Response(content, finish_reason)

    class _Chat:
        def __init__(self):
            self.completions = _Completions()

    class _Client:
        def __init__(self):
            self.chat = _Chat()

    return _Client()


def test_ai_review_long_manuscript_max_tokens_and_quote_canonicalization(tmp_path, monkeypatch):
    import json

    from ai import ai_review

    # 输出额度必须来自配置（server.config.max_tokens），不能写死在业务代码里。
    monkeypatch.setenv("DEEPSEEK_MAX_TOKENS", "2048")

    filler = "本次校园开放日围绕学科展示、社团互动与校园文化体验展开，现场秩序井然、氛围热烈。" * 4
    long_paragraphs = ["校园开放日活动侧记"] + [f"第{i}段背景介绍：{filler}" for i in range(1, 12)]
    long_paragraphs.insert(6, "11月20日，校园开放日在中心广场举行，共吸引约200人到场参与，现场互动热烈。")
    assert sum(len(p) for p in long_paragraphs) > 1500

    manuscript_path = tmp_path / "长稿初稿.docx"
    manuscript_path.write_bytes(docx_bytes(long_paragraphs))
    signup_path = tmp_path / "报名统计.docx"
    signup_path.write_bytes(docx_bytes(["线上报名合计：200人。"], [["渠道", "人数"], ["推文", "126"], ["群接龙", "74"]]))
    checkin_path = tmp_path / "签到汇总.docx"
    checkin_path.write_bytes(docx_bytes(["现场实际签到人数：126人。"], MATERIAL_ROWS))

    # 故意在模型返回中混入多余空格与半角标点，验证归一化定位并回写为原文逐字片段。
    model_output = json.dumps(
        {
            "issues": [
                {
                    "paragraph_id": "P7",
                    "quote": "共吸引 约 200 人 到场参与,",
                    "reason": "材料中 200 人为线上报名数，实际签到为 126 人。",
                    "evidence": [
                        {"source": "报名统计.docx", "quote": "线上报名合计:200人."},
                        {"source": "签到汇总.docx", "quote": "现场实际签到人数: 126 人."},
                    ],
                    "suggestion": "建议改为“共有200人报名，126人签到”。",
                }
            ]
        },
        ensure_ascii=False,
    )
    captured: dict = {}
    stub = _stub_openai_client(model_output, capture=captured)
    result = ai_review.review_docx_files(stub, manuscript_path, [signup_path, checkin_path])

    assert captured["max_tokens"] == 2048
    assert captured["model"] == "deepseek-flash"
    assert len(result["issues"]) == 1
    issue = result["issues"][0]
    # 必须回写为稿件与材料的逐字原句，保证安卓端 indexOf 精确高亮。
    assert issue["quote"] == "共吸引约200人到场参与，"
    assert issue["quote"] in long_paragraphs[6]
    assert issue["evidence"][0]["quote"] == "线上报名合计：200人。"
    assert issue["evidence"][1]["quote"] == "现场实际签到人数：126人。"


def test_ai_review_rejects_fabricated_or_punctuation_quotes():
    import json

    from ai import ai_review

    paragraphs = {"P1": "11月20日，校园开放日在中心广场举行，共吸引约200人到场参与。"}
    materials = {"签到汇总.docx": "现场实际签到人数：126人。"}

    bad_payloads = [
        # 编造数字，不能通过归一化容错蒙混过关
        {
            "issues": [
                {
                    "paragraph_id": "P1",
                    "quote": "共吸引约300人到场",
                    "reason": "人数不符",
                    "evidence": [{"source": "签到汇总.docx", "quote": "现场实际签到人数：126人。"}],
                    "suggestion": "核实人数",
                }
            ]
        },
        # 纯标点不能误命中
        {
            "issues": [
                {
                    "paragraph_id": "P1",
                    "quote": "，。",
                    "reason": "标点",
                    "evidence": [{"source": "签到汇总.docx", "quote": "现场实际签到人数：126人。"}],
                    "suggestion": "核实",
                }
            ]
        },
        # 编造材料摘录
        {
            "issues": [
                {
                    "paragraph_id": "P1",
                    "quote": "约200人到场",
                    "reason": "人数不符",
                    "evidence": [{"source": "签到汇总.docx", "quote": "现场实际签到人数：99人。"}],
                    "suggestion": "核实",
                }
            ]
        },
    ]

    for payload in bad_payloads:
        stub = _stub_openai_client(json.dumps(payload, ensure_ascii=False))
        with pytest.raises(ValueError):
            ai_review.check_manuscript(stub, paragraphs, materials)


def test_check_without_materials_still_runs_and_marks_needs_human(client, monkeypatch):
    """没上传参考材料也要照跑：模型只凭稿件提疑点，批注不带证据，交人工核实。"""
    import json

    from ai import ai_review

    model_output = json.dumps(
        {
            "issues": [
                {
                    "paragraph_id": "P2",
                    "quote": "共吸引约200人到场参与",
                    "category": "COUNT",
                    "title": "到场人数缺少出处",
                    "reason": "稿件没有附签到或报名材料，200 人无从核对。",
                    "evidence": [],
                    "suggestion": "补充签到汇总，或改为注明口径的表述。",
                }
            ]
        },
        ensure_ascii=False,
    )
    monkeypatch.setattr(server_main, "build_client", lambda: _stub_openai_client(model_output))
    monkeypatch.setattr(server_main, "review_docx_files", ai_review.review_docx_files)

    body = upload(client, material_names=())
    assert body["materials"] == []
    response = client.post(f"/api/manuscripts/{body['article_id']}/versions/1/check")
    assert response.status_code == 200, response.text
    payload = response.json()
    assert payload["issue_count"] == 1
    issue = payload["issues"][0]
    # 没有材料 -> 不允许有任何证据；由程序判为「缺乏证据」，必须人工确认。
    assert issue["evidence"] == []
    assert issue["status"] == "MISSING_EVIDENCE"
    assert issue["status_label"] == "缺乏证据"
    assert issue["needs_human"] is True


def test_ai_review_without_materials_clears_any_fabricated_evidence():
    """没有材料时，模型就算硬塞一条 evidence 也必须被清空，杜绝编造出处。"""
    import json

    from ai import ai_review

    paragraphs = {"P1": "本次活动共吸引约200人到场参与。"}
    payload = {
        "issues": [
            {
                "paragraph_id": "P1",
                "quote": "共吸引约200人到场参与",
                "category": "COUNT",
                "reason": "人数存疑",
                "evidence": [
                    {"source": "签到汇总.docx", "quote": "现场实际签到人数：126人。", "relation": "conflicts"}
                ],
                "suggestion": "核实人数",
            }
        ]
    }
    stub = _stub_openai_client(json.dumps(payload, ensure_ascii=False))
    result = ai_review.check_manuscript(stub, paragraphs, {})
    assert result["issues"][0]["evidence"] == []


def test_check_with_empty_materials_supports_unsupported_category(client, monkeypatch):
    """没有参考材料时，「缺少材料依据」照常返回，evidence 固定为空数组。"""
    import json

    from ai import ai_review

    unsupported_output = json.dumps(
        {
            "issues": [
                {
                    "category": "UNSUPPORTED",
                    "paragraph_id": "P2",
                    "quote": "共吸引约200人到场参与",
                    "reason": "未上传任何参考材料，无法核实该人数表述。",
                    "evidence": None,
                    "suggestion": "请补充报名或签到统计材料后再核实。",
                }
            ]
        },
        ensure_ascii=False,
    )
    monkeypatch.setattr(server_main, "build_client", lambda: _stub_openai_client(unsupported_output))
    monkeypatch.setattr(server_main, "review_docx_files", ai_review.review_docx_files)

    body = upload(client, material_names=())
    response = client.post(f"/api/manuscripts/{body['article_id']}/versions/1/check")
    assert response.status_code == 200, response.text
    payload = response.json()
    assert payload["issue_count"] == 1
    issue = payload["issues"][0]
    assert issue["category"] == "UNSUPPORTED"
    assert issue["title"] == "缺少材料依据"
    # 保证返回 JSON 数组 []，避免旧版安卓 getJSONArray("evidence") 崩溃。
    assert issue["evidence"] == []
    # 没有材料 -> 程序判为「缺乏证据」，必须人工确认。
    assert issue["status"] == "MISSING_EVIDENCE"
    assert issue["needs_human"] is True

    # 同一个场景下模型硬塞了编造的出处：参考材料是可选输入，清空即可，
    # 不因为模型幻觉把整次核验打成失败。
    fabricated_evidence_output = json.dumps(
        {
            "issues": [
                {
                    "category": "UNSUPPORTED",
                    "paragraph_id": "P2",
                    "quote": "共吸引约200人到场参与",
                    "reason": "缺少材料依据",
                    "evidence": [{"source": "不存在的签到表.docx", "quote": "200人"}],
                    "suggestion": "请补充材料",
                }
            ]
        },
        ensure_ascii=False,
    )
    monkeypatch.setattr(
        server_main, "build_client", lambda: _stub_openai_client(fabricated_evidence_output)
    )
    stripped = client.post(f"/api/manuscripts/{body['article_id']}/versions/1/check")
    assert stripped.status_code == 200, stripped.text
    assert stripped.json()["issues"][0]["evidence"] == []


def test_check_with_materials_rejects_fabricated_evidence(client, monkeypatch):
    """有参考材料时，编造的材料名 / 摘录一律 502，不放进结果里。"""
    import json

    from ai import ai_review

    fabricated_evidence_output = json.dumps(
        {
            "issues": [
                {
                    "category": "UNSUPPORTED",
                    "paragraph_id": "P2",
                    "quote": "共吸引约200人到场参与",
                    "reason": "缺少材料依据",
                    "evidence": [{"source": "不存在的签到表.docx", "quote": "200人"}],
                    "suggestion": "请补充材料",
                }
            ]
        },
        ensure_ascii=False,
    )
    monkeypatch.setattr(
        server_main, "build_client", lambda: _stub_openai_client(fabricated_evidence_output)
    )
    monkeypatch.setattr(server_main, "review_docx_files", ai_review.review_docx_files)

    body = upload(client)
    response = client.post(f"/api/manuscripts/{body['article_id']}/versions/1/check")
    assert response.status_code == 502, response.text


def test_ai_review_four_categories_and_validation_rules():
    """main 的「四类事实核验」口径，在新六类链路上作为别名照常受理。"""
    import json

    from ai import ai_review

    paragraphs = {
        "P1": "11月21日，校园开放日在大礼堂举行，共吸引约200人到场参与。",
        "P2": "本次活动由校团委主办，学生会主席陈明致辞，现场发放纪念手册300册。",
    }
    materials = {
        "活动通知.docx": "活动时间：11月20日 09:00\n活动地点：中心广场\n主办单位：学生社团联合会\n致辞代表：社团联合会负责人林小舟",
        "签到汇总.docx": "现场实际签到人数：126人。",
    }

    valid_four = {
        "issues": [
            {
                # 缺省 category 和 title 时向后兼容回填 COUNT / 人数口径待核实
                "paragraph_id": "P1",
                "quote": "共吸引约200人到场参与",
                "reason": "签到汇总显示实际签到为126人。",
                "evidence": [{"source": "签到汇总.docx", "quote": "现场实际签到人数：126人。"}],
                "suggestion": "改为“现场实际签到126人”。",
            },
            {
                "category": "time_place",
                "title": "活动时间地点待核实",
                "paragraph_id": "P1",
                "quote": "11月21日，校园开放日在大礼堂举行",
                "reason": "通知写明为11月20日在中心广场举行。",
                "evidence": [
                    {"source": "活动通知.docx", "quote": "活动时间：11月20日 09:00"},
                    {"source": "活动通知.docx", "quote": "活动地点：中心广场"},
                ],
                "suggestion": "核对通知修改日期与地点。",
            },
            {
                "category": "ENTITY",
                "paragraph_id": "P2",
                "quote": "由校团委主办，学生会主席陈明致辞",
                "reason": "通知写明主办单位为学生社团联合会，致辞代表为林小舟。",
                "evidence": [
                    {"source": "活动通知.docx", "quote": "主办单位：学生社团联合会"},
                    {"source": "活动通知.docx", "quote": "致辞代表：社团联合会负责人林小舟"},
                ],
                "suggestion": "按活动通知核实主办单位与致辞人姓名职务。",
            },
            {
                "category": "UNSUPPORTED",
                "paragraph_id": "P2",
                "quote": "现场发放纪念手册300册",
                "reason": "已上传材料均未提及纪念手册发放数量。",
                "evidence": [],
                "suggestion": "补充统计依据或删去具体册数。",
            },
        ]
    }
    res = ai_review.check_manuscript(
        _stub_openai_client(json.dumps(valid_four, ensure_ascii=False)),
        paragraphs,
        materials,
    )
    assert [item["category"] for item in res["issues"]] == [
        "COUNT",
        "TIME_PLACE",
        "ENTITY",
        "UNSUPPORTED",
    ]
    assert res["issues"][0]["title"] == "人数口径待核实"
    assert res["issues"][1]["title"] == "活动时间地点待核实"
    assert res["issues"][2]["title"] == "姓名职务或单位待核实"
    assert res["issues"][3]["title"] == "缺少材料依据"
    assert res["issues"][3]["evidence"] == []

    # 非法类别必须拒绝
    invalid_category = {
        "issues": [
            {
                "category": "STYLE_OPINION",
                "paragraph_id": "P1",
                "quote": "约200人到场",
                "reason": "文风问题",
                "evidence": [{"source": "签到汇总.docx", "quote": "现场实际签到人数：126人。"}],
                "suggestion": "润色",
            }
        ]
    }
    with pytest.raises(ValueError, match="类别"):
        ai_review.check_manuscript(
            _stub_openai_client(json.dumps(invalid_category, ensure_ascii=False)),
            paragraphs,
            materials,
        )

    # 非 UNSUPPORTED 类别缺少 evidence 必须拒绝
    for cat in ("COUNT", "TIME_PLACE", "ENTITY"):
        missing_ev = {
            "issues": [
                {
                    "category": cat,
                    "paragraph_id": "P1",
                    "quote": "11月21日",
                    "reason": "日期不一致",
                    "evidence": [],
                    "suggestion": "核对日期",
                }
            ]
        }
        with pytest.raises(ValueError, match="参考材料"):
            ai_review.check_manuscript(
                _stub_openai_client(json.dumps(missing_ev, ensure_ascii=False)),
                paragraphs,
                materials,
            )


def test_check_timeout_and_truncated_response_return_502_and_keep_unchecked(client, monkeypatch):
    from ai import ai_review

    body = upload(client)
    article_id = body["article_id"]
    check_url = f"/api/manuscripts/{article_id}/versions/1/check"

    # 场景 1：网络/模型调用超时
    def raise_timeout(*args, **kwargs):
        raise TimeoutError("request timed out")

    monkeypatch.setattr(server_main, "review_docx_files", raise_timeout)
    resp_timeout = client.post(check_url)
    assert resp_timeout.status_code == 502
    assert "TimeoutError" in resp_timeout.json()["detail"]
    detail = client.get(f"/api/manuscripts/{article_id}").json()
    assert detail["versions"][0]["checked"] is False

    # 场景 2：模型输出因过长被截断（finish_reason=length）
    monkeypatch.setattr(server_main, "review_docx_files", ai_review.review_docx_files)
    monkeypatch.setattr(
        server_main,
        "build_client",
        lambda: _stub_openai_client('{"issues": [{"paragraph_id": "P2"', finish_reason="length"),
    )
    resp_truncated = client.post(check_url)
    assert resp_truncated.status_code == 502
    assert "截断" in resp_truncated.json()["detail"]
    detail_after = client.get(f"/api/manuscripts/{article_id}").json()
    assert detail_after["versions"][0]["checked"] is False

    # 场景 3：返回非合法 JSON
    monkeypatch.setattr(
        server_main,
        "build_client",
        lambda: _stub_openai_client("不是JSON内容", finish_reason="stop"),
    )
    resp_bad_json = client.post(check_url)
    assert resp_bad_json.status_code == 502
    assert "JSON" in resp_bad_json.json()["detail"]
    assert client.get(f"/api/manuscripts/{article_id}").json()["versions"][0]["checked"] is False
