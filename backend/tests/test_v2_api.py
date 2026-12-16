"""v2 后端全量契约测试：覆盖账号/配置、在线编辑、审核链增强、规则引擎、异步检查、词库 CRUD、Diff、消息箱与演示种子。"""

from __future__ import annotations

import io
import json
import sys
import threading
import time
from base64 import b64decode
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from types import SimpleNamespace

import pytest
from docx import Document
from fastapi.testclient import TestClient

BACKEND_ROOT = Path(__file__).resolve().parents[1]
if str(BACKEND_ROOT) not in sys.path:
    sys.path.insert(0, str(BACKEND_ROOT))

from ai import ai_review, rules, verification  # noqa: E402
from server import config, main as server_main  # noqa: E402
from server.store import ArticleStore  # noqa: E402

PASSWORD = "v2-test-demo-password"


def _stub_openai(content: str):
    class _Msg:
        def __init__(self, text: str):
            self.content = text

    class _Choice:
        def __init__(self, text: str):
            self.message = _Msg(text)
            self.finish_reason = "stop"

    class _Resp:
        def __init__(self, text: str):
            self.choices = [_Choice(text)]

    class _Completions:
        def create(self, **kwargs):
            return _Resp(content)

    class _Chat:
        completions = _Completions()

    class _Client:
        chat = _Chat()

    return _Client()


@pytest.fixture()
def env(tmp_path, monkeypatch):
    monkeypatch.setenv("WORKBENCH_DEMO_PASSWORD", PASSWORD)
    monkeypatch.delenv("WORKBENCH_DEMO_FINAL_PASSWORD", raising=False)
    monkeypatch.setenv("WORKBENCH_REQUIRE_CHECK", "1")
    monkeypatch.setenv("WORKBENCH_AUTO_SEED", "0")
    data_root = tmp_path / "data"
    monkeypatch.setattr(server_main, "store", ArticleStore(data_root))
    monkeypatch.setattr(server_main, "build_client", lambda: object())
    monkeypatch.setattr(server_main, "review_docx_files", lambda *args, **kwargs: {"issues": []})
    client = TestClient(server_main.app)
    tokens = {}
    for role in ("WRITER", "REVIEW_L1", "REVIEW_L2", "FINAL"):
        resp = client.post("/api/session", json={"role": role, "password": PASSWORD})
        assert resp.status_code == 200, resp.text
        tokens[role] = {"Authorization": "Bearer " + resp.json()["token"]}
    return client, tokens, data_root


def _wait_job(client: TestClient, job_id: str, headers: dict[str, str], timeout: float = 5.0) -> dict:
    deadline = time.time() + timeout
    last = None
    while time.time() < deadline:
        resp = client.get(f"/api/check-jobs/{job_id}", headers=headers)
        assert resp.status_code == 200, resp.text
        last = resp.json()
        if last["status"] in ("DONE", "FAILED"):
            return last
        time.sleep(0.05)
    raise AssertionError(f"job {job_id} did not finish in time: {last}")


# ------------------------------------------------------------------ 1. Config / Accounts / Health


def test_config_flags_and_accounts_and_health(env, monkeypatch):
    client, _, _ = env
    accs = client.get("/api/accounts")
    assert accs.status_code == 200
    items = accs.json()["accounts"]
    assert [i["role"] for i in items] == ["WRITER", "REVIEW_L1", "REVIEW_L2", "FINAL"]
    assert items[0] == {
        "role": "WRITER",
        "name": "林小舟",
        "title": "写稿人",
        "duty": "起草稿件、AI 自检、送审与退回修改",
        "initial": "林",
    }

    health = client.get("/health").json()
    assert health["status"] == "ok"
    assert health["api_version"] == "2.0"
    assert health["require_check"] is True

    monkeypatch.setenv("WORKBENCH_REQUIRE_CHECK", "false")
    assert config.require_check() is False
    assert client.get("/health").json()["require_check"] is False

    monkeypatch.setenv("WORKBENCH_AUTO_SEED", "off")
    assert config.auto_seed() is False
    monkeypatch.delenv("WORKBENCH_AUTO_SEED", raising=False)
    assert config.auto_seed() is True


# ------------------------------------------------------------------ 2. Text Create & Online Edit & Version Model


def test_create_text_and_online_edit_in_place_and_reviewer_versioning(env):
    client, tokens, _ = env
    # 非写稿人不能新建；空正文 422
    assert client.post("/api/manuscripts/text", headers=tokens["REVIEW_L1"], json={"title": "t", "paragraphs": ["a"]}).status_code == 403
    assert client.post("/api/manuscripts/text", headers=tokens["WRITER"], json={"title": "t", "paragraphs": ["  ", ""]}).status_code == 422

    created = client.post(
        "/api/manuscripts/text",
        headers=tokens["WRITER"],
        json={"title": "秋季运动会新闻稿", "paragraphs": ["第一段：开幕式在田径场举行。", "   ", "第二段：学生代表发言。"]},
    )
    assert created.status_code == 201, created.text
    article_id = created.json()["article_id"]

    detail = client.get(f"/api/manuscripts/{article_id}", headers=tokens["WRITER"]).json()
    assert detail["can_edit"] is True
    assert detail["edit_mode"] == "OWNER"
    assert detail["owner_name"] == "林小舟"
    assert detail["paragraph_count"] == 2
    assert detail["word_count"] > 10
    assert detail["versions"][0]["label"] == "草稿"
    assert detail["versions"][0]["sealed"] is False

    # 同作者未封存 -> 就地覆写（仍为 v1）
    edited = client.put(
        f"/api/manuscripts/{article_id}/content",
        headers=tokens["WRITER"],
        json={"title": "秋季田径运动会报道", "paragraphs": ["第一段：开幕式在南区田径场举行。", "第二段：再接再励拼搏进取。"], "base_version": 1},
    )
    assert edited.status_code == 200, edited.text
    d1 = edited.json()
    assert d1["latest_version"] == 1
    assert len(d1["versions"]) == 1
    assert d1["title"] == "秋季田径运动会报道"
    assert "南区田径场" in d1["paragraphs"]["P1"]

    # 版本号不匹配 -> 409
    assert client.put(
        f"/api/manuscripts/{article_id}/content",
        headers=tokens["WRITER"],
        json={"paragraphs": ["冲突测试"], "base_version": 99},
    ).status_code == 409

    # 必须先完成检查才能送审
    assert client.post(
        f"/api/manuscripts/{article_id}/actions",
        headers=tokens["WRITER"],
        json={"action": "SUBMIT", "version": 1},
    ).status_code == 409

    # 跑一次异步检查再送审给沈佳
    job = client.post(f"/api/manuscripts/{article_id}/check-jobs", headers=tokens["WRITER"]).json()
    done = _wait_job(client, job["job_id"], tokens["WRITER"])
    assert done["status"] == "DONE" and done["rule_count"] >= 1

    submitted = client.post(
        f"/api/manuscripts/{article_id}/actions",
        headers=tokens["WRITER"],
        json={"action": "SUBMIT", "version": 1, "next_reviewer": "沈佳"},
    )
    assert submitted.status_code == 200, submitted.text
    sub_detail = submitted.json()
    assert sub_detail["versions"][0]["sealed"] is True
    assert sub_detail["versions"][0]["label"] == "第 1 版"
    assert sub_detail["timeline"][-1]["to_role"] == "REVIEW_L1"
    assert sub_detail["timeline"][-1]["to_name"] == "沈佳"
    assert sub_detail["can_edit"] is False
    # 非当前处理人不能编辑
    assert client.put(
        f"/api/manuscripts/{article_id}/content",
        headers=tokens["WRITER"],
        json={"paragraphs": ["越权修改"], "base_version": 1},
    ).status_code == 403
    assert client.put(
        f"/api/manuscripts/{article_id}/content",
        headers=tokens["REVIEW_L2"],
        json={"paragraphs": ["越权修改"], "base_version": 1},
    ).status_code == 403

    # 当前处理人沈佳审稿编辑 -> 生成 v2（沈佳修订），结转 check.json，记录 REVIEW_EDIT
    rev_edit = client.put(
        f"/api/manuscripts/{article_id}/content",
        headers=tokens["REVIEW_L1"],
        json={"paragraphs": ["第一段：开幕式在南区田径场举行。", "第二段：再接再厉拼搏进取。"], "base_version": 1, "note": "修正错别字"},
    )
    assert rev_edit.status_code == 200, rev_edit.text
    d2 = rev_edit.json()
    assert d2["latest_version"] == 2
    assert d2["versions"][-1]["label"] == "沈佳修订"
    assert d2["versions"][-1]["author_role"] == "REVIEW_L1"
    assert d2["versions"][-1]["sealed"] is False
    assert d2["check_ready"] is True
    assert d2["check_summary"]["stale"] is True
    assert any(a["action"] == "REVIEW_EDIT" for a in d2["activity"])
    assert not any(ev["action"] == "REVIEW_EDIT" for ev in d2["timeline"])
    # 审稿人修改后，写稿人不能再撤回
    w_view = client.get(f"/api/manuscripts/{article_id}", headers=tokens["WRITER"]).json()
    assert "WITHDRAW" not in w_view["allowed_actions"]

    # 沈佳再次编辑未封存 v2 -> 就地覆写，不新增 v3
    rev_edit2 = client.put(
        f"/api/manuscripts/{article_id}/content",
        headers=tokens["REVIEW_L1"],
        json={"paragraphs": ["第一段：开幕式在南区田径场顺利举行。", "第二段：再接再厉拼搏进取。"], "base_version": 2},
    )
    assert rev_edit2.status_code == 200
    assert rev_edit2.json()["latest_version"] == 2

    # 顾言（非作者）也能看见沈佳修订的 v2
    l2_view = client.get(f"/api/manuscripts/{article_id}", headers=tokens["REVIEW_L2"]).json()
    assert [v["version"] for v in l2_view["versions"]] == [1, 2]


# ------------------------------------------------------------------ 3. Workflow: WITHDRAW, Optional RETURN, Dynamic RESUBMIT


def test_withdraw_and_dynamic_submit_return_resubmit(env):
    client, tokens, _ = env
    created = client.post(
        "/api/manuscripts/text",
        headers=tokens["WRITER"],
        json={"title": "动态审核链测试稿", "paragraphs": ["第一段内容。", "第二段内容。"]},
    ).json()
    article_id = created["article_id"]
    job = client.post(f"/api/manuscripts/{article_id}/check-jobs", headers=tokens["WRITER"]).json()
    _wait_job(client, job["job_id"], tokens["WRITER"])

    # 直接选定顾言作为首位审稿人送审
    sub = client.post(
        f"/api/manuscripts/{article_id}/actions",
        headers=tokens["WRITER"],
        json={"action": "SUBMIT", "version": 1, "next_reviewer": "顾言"},
    ).json()
    assert sub["handler"]["role"] == "REVIEW_L2"
    assert sub["handler"]["level_label"] == "初审"
    assert "WITHDRAW" in sub["allowed_actions"]

    # 撤回送审 -> 回到 DRAFT，链清空，版本解封且不再占“第 1 版”，写 activity 不写 timeline
    wd = client.post(
        f"/api/manuscripts/{article_id}/actions",
        headers=tokens["WRITER"],
        json={"action": "WITHDRAW", "version": 1, "note": "补充数据后再送"},
    )
    assert wd.status_code == 200, wd.text
    d_wd = wd.json()
    assert d_wd["status"] == "DRAFT"
    assert d_wd["handler"] is None
    assert [m["role"] for m in d_wd["chain"]] == ["WRITER"]
    assert d_wd["versions"][0]["sealed"] is False
    assert d_wd["versions"][0]["label"] == "草稿"
    assert d_wd["versions"][0]["submitted_no"] is None
    assert any(a["action"] == "WITHDRAW" for a in d_wd["activity"])
    assert not any(ev["action"] == "WITHDRAW" for ev in d_wd["timeline"])

    # 重新送审给郑毅（按 role 传入） -> 郑毅无定位 RETURN（paragraph_id/quote 可选）
    sub2 = client.post(
        f"/api/manuscripts/{article_id}/actions",
        headers=tokens["WRITER"],
        json={"action": "SUBMIT", "version": 1, "next_reviewer": "FINAL"},
    ).json()
    assert sub2["handler"]["role"] == "FINAL"
    assert sub2["versions"][0]["submitted_no"] == 1

    ret = client.post(
        f"/api/manuscripts/{article_id}/actions",
        headers=tokens["FINAL"],
        json={"action": "RETURN", "version": 1, "note": "整体结构需调整，请补充背景"},
    )
    assert ret.status_code == 200, ret.text
    assert ret.json()["status"] == "RETURNED"
    assert ret.json()["returned_by"] == "FINAL"

    # 退回后编辑自动新建 v2（因为 v1 已封存）并结转检查数据
    ed = client.put(
        f"/api/manuscripts/{article_id}/content",
        headers=tokens["WRITER"],
        json={"paragraphs": ["第一段补充背景内容。", "第二段内容。"], "base_version": 1},
    ).json()
    assert ed["latest_version"] == 2
    checked = client.post(f"/api/manuscripts/{article_id}/check", headers=tokens["WRITER"])
    assert checked.status_code == 200, checked.text

    # RESUBMIT 自动回到退回人郑毅（FINAL）
    resub = client.post(
        f"/api/manuscripts/{article_id}/actions",
        headers=tokens["WRITER"],
        json={"action": "RESUBMIT", "version": 2},
    ).json()
    assert resub["status"] == "IN_REVIEW"
    assert resub["handler"]["role"] == "FINAL"
    assert "WITHDRAW" in resub["allowed_actions"]

    # 撤回 RESUBMIT -> 回到 RETURNED（而非 DRAFT）
    wd2 = client.post(
        f"/api/manuscripts/{article_id}/actions",
        headers=tokens["WRITER"],
        json={"action": "WITHDRAW", "version": 2},
    ).json()
    assert wd2["status"] == "RETURNED"


# ------------------------------------------------------------------ 4. Re-anchoring, Dispositions & Adoption Apply


def test_reanchor_dispositions_and_adoption_apply_undo(env):
    client, tokens, _ = env
    created = client.post(
        "/api/manuscripts/text",
        headers=tokens["WRITER"],
        json={
            "title": "替换与处置测试",
            "paragraphs": [
                "校领导亲自出席并勉励大家再接再励。",
                "活动取得圆满成功。",
            ],
        },
    ).json()
    article_id = created["article_id"]
    job = client.post(f"/api/manuscripts/{article_id}/check-jobs", headers=tokens["WRITER"]).json()
    _wait_job(client, job["job_id"], tokens["WRITER"])

    detail = client.get(f"/api/manuscripts/{article_id}", headers=tokens["WRITER"]).json()
    issues_by_quote = {i["quote"]: i for i in detail["issues"]}
    assert "再接再励" in issues_by_quote
    assert "亲自" in issues_by_quote
    assert "圆满成功" in issues_by_quote
    assert detail["check_summary"]["stale"] is False
    open_before = detail["check_summary"]["open"]

    # 1. 人工标记 IGNORED -> open 减少；OPEN 清除标记
    i_word = issues_by_quote["圆满成功"]
    assert client.post(
        f"/api/manuscripts/{article_id}/issues/UNKNOWN/disposition",
        headers=tokens["WRITER"],
        json={"state": "IGNORED"},
    ).status_code == 404
    assert client.post(
        f"/api/manuscripts/{article_id}/issues/{i_word['issue_id']}/disposition",
        headers=tokens["WRITER"],
        json={"state": "BAD_STATE"},
    ).status_code == 422

    marked = client.post(
        f"/api/manuscripts/{article_id}/issues/{i_word['issue_id']}/disposition",
        headers=tokens["WRITER"],
        json={"state": "IGNORED", "note": "保留原表述"},
    ).json()
    assert marked["check_summary"]["open"] == open_before - 1
    assert any(a["action"] == "ISSUE_MARK" for a in marked["activity"])

    cleared = client.post(
        f"/api/manuscripts/{article_id}/issues/{i_word['issue_id']}/disposition",
        headers=tokens["WRITER"],
        json={"state": "OPEN"},
    ).json()
    assert cleared["check_summary"]["open"] == open_before

    # 2. ADOPT + apply=True 自动替换“再接再励” -> “再接再厉”
    i_typo = issues_by_quote["再接再励"]
    adopted = client.post(
        f"/api/manuscripts/{article_id}/adoptions",
        headers=tokens["WRITER"],
        json={
            "version": 1,
            "action": "ADOPT",
            "issue_id": i_typo["issue_id"],
            "paragraph_id": i_typo["paragraph_id"],
            "quote": "再接再励",
            "suggestion": "再接再厉",
            "apply": True,
            "replacement": "再接再厉",
        },
    )
    assert adopted.status_code == 200, adopted.text
    body = adopted.json()
    assert body["adoption"]["applied"] is True
    assert "再接再厉" in body["article"]["paragraphs"]["P1"]
    assert "再接再励" not in body["article"]["paragraphs"]["P1"]
    # 原句已被替换，anchor_state 变为 LOST 且 disposition 为 FIXED
    typo_after = next(i for i in body["article"]["issues"] if i["issue_id"] == i_typo["issue_id"])
    assert typo_after["anchor_state"] == "LOST"
    assert typo_after["disposition"]["state"] == "FIXED"

    # 再次对不存在的原句 apply -> 409
    assert client.post(
        f"/api/manuscripts/{article_id}/adoptions",
        headers=tokens["WRITER"],
        json={"version": 1, "action": "ADOPT", "issue_id": i_typo["issue_id"], "quote": "再接再励", "apply": True, "replacement": "再接再厉"},
    ).status_code == 409

    # 3. UNDO + apply=True 恢复原句并清除 FIXED
    undone = client.post(
        f"/api/manuscripts/{article_id}/adoptions",
        headers=tokens["WRITER"],
        json={"version": 1, "action": "UNDO", "issue_id": i_typo["issue_id"], "apply": True},
    )
    assert undone.status_code == 200, undone.text
    assert "再接再励" in undone.json()["article"]["paragraphs"]["P1"]
    typo_restored = next(i for i in undone.json()["article"]["issues"] if i["issue_id"] == i_typo["issue_id"])
    assert typo_restored["anchor_state"] == "OK"
    assert typo_restored["disposition"] is None

    # 4. 删除类替换（replacement=""）不允许自动 UNDO -> 409
    i_del = issues_by_quote["亲自"]
    deleted = client.post(
        f"/api/manuscripts/{article_id}/adoptions",
        headers=tokens["WRITER"],
        json={
            "version": 1,
            "action": "ADOPT",
            "issue_id": i_del["issue_id"],
            "paragraph_id": i_del["paragraph_id"],
            "quote": "亲自",
            "apply": True,
            "replacement": "",
        },
    )
    assert deleted.status_code == 200
    assert "亲自" not in deleted.json()["article"]["paragraphs"]["P1"]
    assert client.post(
        f"/api/manuscripts/{article_id}/adoptions",
        headers=tokens["WRITER"],
        json={"version": 1, "action": "UNDO", "issue_id": i_del["issue_id"], "apply": True},
    ).status_code == 409

    # 5. 移动段落验证 MOVED 锚点
    moved = client.put(
        f"/api/manuscripts/{article_id}/content",
        headers=tokens["WRITER"],
        json={
            "paragraphs": [
                "新增首段：活动概况。",
                "校领导出席并勉励大家再接再励。",
                "活动取得圆满成功。",
            ],
            "base_version": 1,
        },
    ).json()
    moved_issue = next(i for i in moved["issues"] if i["issue_id"] == i_typo["issue_id"])
    assert moved_issue["paragraph_id"] == "P2"
    assert moved_issue["anchor_state"] == "MOVED"


# ------------------------------------------------------------------ 5. Deterministic Rule Engine


def test_deterministic_rule_engine_all_checkers():
    paras = {
        "P1": "2026年12月5日（星期三）09:00，本校共3200名新生参会，其中本科1800名、研究生1600名。",
        "P2": "活动于12月6日（周三）继续，现场气氛热烈,师生反响良好。。",
        "P3": "同学们是的的热情很高，未闭合的“引号和（括号需要注意。",
        "P4": "本次报名人数达200人，现场秩序井然。",
        "P5": "据统计报名共计180人，全部按时参加。",
        "P6": "报道中误写了北韩、再接再励与截止目前。",
    }
    issues = rules.scan_manuscript(paras)
    cats = {(i["category"], i["quote"]): i for i in issues}

    # TIME：完整年份 HIGH + 精确替换；缺省年份 MEDIUM
    assert ("TIME", "2026年12月5日（星期三）") in cats
    t1 = cats[("TIME", "2026年12月5日（星期三）")]
    assert t1["risk"] == "HIGH" and t1["replacement"] == "2026年12月5日（星期六）"

    assert ("TIME", "12月6日（周三）") in cats
    t2 = cats[("TIME", "12月6日（周三）")]
    assert t2["risk"] == "MEDIUM" and t2["replacement"] == "12月6日（周日）"

    # COUNT：同段分项和 > 总数（HIGH）+ 全文同口径冲突（MEDIUM）
    assert any(i["category"] == "COUNT" and i["risk"] == "HIGH" and "3200" in i["quote"] for i in issues)
    assert any(i["category"] == "COUNT" and i["risk"] == "MEDIUM" and "报名" in i["title"] for i in issues)

    # PUNCT：半角逗号（不误报 09:00）、重复句号、不成对引号/括号
    assert any(i["category"] == "PUNCT" and "," in i["quote"] and "，" in (i["replacement"] or "") for i in issues)
    assert not any("09:00" in i["quote"] or "9:0" in i["quote"] for i in issues)
    assert ("PUNCT", "。。") in cats and cats[("PUNCT", "。。")]["replacement"] == "。"
    assert any(i["category"] == "PUNCT" and "引号" in i["title"] for i in issues)
    assert any(i["category"] == "PUNCT" and "括号" in i["title"] for i in issues)

    # TYPO：重字 + 词库错别字 + 仅提示不替换（截止）
    assert ("TYPO", "的的") in cats and cats[("TYPO", "的的")]["replacement"] == "的"
    assert ("TYPO", "再接再励") in cats and cats[("TYPO", "再接再励")]["replacement"] == "再接再厉"
    assert ("TYPO", "截止") in cats and cats[("TYPO", "截止")]["replacement"] is None

    # SENSITIVE：新华社规范词
    assert ("SENSITIVE", "北韩") in cats and cats[("SENSITIVE", "北韩")]["replacement"] == "朝鲜"


# ------------------------------------------------------------------ 6. AI Non-strict Mode & Replacement


def test_ai_review_non_strict_drops_bad_and_keeps_valid():
    paragraphs = {"P1": "本校举办活动，现场做为示范点反响很好。"}
    materials = {"通知.docx": "时间：12月5日"}
    payload = {
        "issues": [
            # 坏条目：原句定位不到 -> strict=False 丢弃
            {"paragraph_id": "P1", "quote": "根本不存在的句子", "category": "TYPO", "reason": "r", "suggestion": "s", "evidence": []},
            # 坏条目：非法类别 -> 丢弃
            {"paragraph_id": "P1", "quote": "做为", "category": "UNKNOWN_CAT", "reason": "r", "suggestion": "s", "evidence": []},
            # 好条目：TYPO 允许空 evidence + replacement
            {"paragraph_id": "P1", "quote": "做为", "category": "TYPO", "reason": "错别字", "suggestion": "改为作为", "replacement": "作为", "evidence": []},
            # 好条目：WORDING 允许空 evidence，空串 replacement 归一为 None
            {"paragraph_id": "P1", "quote": "反响很好", "category": "WORDING", "reason": "偏口语", "suggestion": "改书面语", "replacement": "", "evidence": []},
        ]
    }
    res = ai_review.check_manuscript(_stub_openai(json.dumps(payload, ensure_ascii=False)), paragraphs, materials, strict=False)
    assert res["dropped"] == 2
    assert len(res["issues"]) == 2
    norm = verification.normalize_issues(res["issues"], paragraphs)
    assert norm[0]["replacement"] == "作为" and norm[0]["source"] == "AI" and norm[0]["risk"] == "MEDIUM"
    assert norm[1]["replacement"] is None


# ------------------------------------------------------------------ 7. Async Check Jobs (Degradation, Append, Dedup)


def test_async_check_jobs_degrade_dedup_and_append(env, monkeypatch):
    client, tokens, _ = env
    created = client.post(
        "/api/manuscripts/text",
        headers=tokens["WRITER"],
        json={"title": "异步检查降级测试", "paragraphs": ["大家要再接再励，活动圆满成功。"]},
    ).json()
    article_id = created["article_id"]

    # 场景 1：AI 不可用时任务仍 DONE，degraded=True，规则结果保留
    monkeypatch.setattr(server_main, "build_client", lambda: (_ for _ in ()).throw(RuntimeError("no key")))
    r1 = client.post(f"/api/manuscripts/{article_id}/check-jobs", headers=tokens["WRITER"])
    assert r1.status_code == 202
    done1 = _wait_job(client, r1.json()["job_id"], tokens["WRITER"])
    assert done1["status"] == "DONE"
    assert done1["degraded"] is True
    assert "AI 通读暂不可用" in done1["ai_error"]
    assert done1["rule_count"] >= 2
    assert all(i["issue_id"].startswith("R1-") for i in done1["result"]["issues"])

    # 场景 2：第二轮 AI 恢复，只增不减追加 A2-01
    gate = threading.Event()

    def slow_ai(*args, **kwargs):
        gate.wait(timeout=1.0)
        return {
            "issues": [
                {
                    "paragraph_id": "P1",
                    "quote": "大家要再接再励",
                    "category": "STRUCTURE",
                    "reason": "缺少主语背景",
                    "suggestion": "补充活动主体",
                    "evidence": [],
                }
            ]
        }

    monkeypatch.setattr(server_main, "build_client", lambda: object())
    monkeypatch.setattr(server_main, "review_docx_files", slow_ai)

    r2a = client.post(f"/api/manuscripts/{article_id}/check-jobs", headers=tokens["WRITER"])
    r2b = client.post(f"/api/manuscripts/{article_id}/check-jobs", headers=tokens["WRITER"])
    assert r2a.json()["job_id"] == r2b.json()["job_id"]
    gate.set()
    done2 = _wait_job(client, r2a.json()["job_id"], tokens["WRITER"])
    assert done2["status"] == "DONE" and done2["degraded"] is False
    ids = [i["issue_id"] for i in done2["result"]["issues"]]
    assert any(i.startswith("R1-") for i in ids)
    assert any(i.startswith("A2-") for i in ids)
    assert done2["result"]["check_round"] == 2


# ------------------------------------------------------------------ 8. Lexicon CRUD & Log


def test_lexicon_crud_permissions_and_log(env):
    client, tokens, _ = env
    w_lex = client.get("/api/lexicon", headers=tokens["WRITER"]).json()
    assert w_lex["can_edit"] is False
    assert len(w_lex["entries"]) >= 55
    assert len(w_lex["categories"]) == 5
    assert any(cat["key"] == "WHITELIST" for cat in w_lex["categories"])

    # 写稿人无权维护词库 -> 403
    assert client.post(
        "/api/lexicon",
        headers=tokens["WRITER"],
        json={"word": "测试词", "suggestion": "规范词", "category": "WORDING"},
    ).status_code == 403

    # 审稿人新增 -> 201；重复 -> 409；编辑 -> 200；删除 -> 200
    r_lex = client.get("/api/lexicon", headers=tokens["REVIEW_L1"]).json()
    assert r_lex["can_edit"] is True

    created = client.post(
        "/api/lexicon",
        headers=tokens["REVIEW_L1"],
        json={"word": "超赞", "suggestion": "受到好评", "replacement": "受到好评", "note": "口语", "category": "WORDING", "level": "LOW"},
    )
    assert created.status_code == 201, created.text
    eid = created.json()["entry"]["id"]

    assert client.post(
        "/api/lexicon",
        headers=tokens["REVIEW_L1"],
        json={"word": "超赞", "suggestion": "重复", "category": "WORDING"},
    ).status_code == 409

    updated = client.put(
        f"/api/lexicon/{eid}",
        headers=tokens["REVIEW_L2"],
        json={"level": "MEDIUM", "enabled": False},
    )
    assert updated.status_code == 200
    assert updated.json()["entry"]["level"] == "MEDIUM"
    assert updated.json()["entry"]["enabled"] is False

    deleted = client.delete(f"/api/lexicon/{eid}", headers=tokens["FINAL"])
    assert deleted.status_code == 200 and deleted.json()["deleted"] is True

    log = client.get("/api/lexicon/log", headers=tokens["REVIEW_L1"]).json()["log"]
    assert [item["action"] for item in log[:3]] == ["DELETE", "UPDATE", "CREATE"]


# ------------------------------------------------------------------ 9. Diff, Inbox & List Enrichment


def test_diff_inbox_and_list_enrichment(env):
    client, tokens, _ = env
    art = client.post(
        "/api/manuscripts/text",
        headers=tokens["WRITER"],
        json={"title": "Diff与通知测试", "paragraphs": ["第一段不变。", "第二段原文有错字再接再励。", "第三段将被删。"]},
    ).json()
    aid = art["article_id"]
    job = client.post(f"/api/manuscripts/{aid}/check-jobs", headers=tokens["WRITER"]).json()
    _wait_job(client, job["job_id"], tokens["WRITER"])

    # 列表增强字段
    listing = client.get("/api/manuscripts", headers=tokens["WRITER"]).json()["articles"][0]
    assert listing["owner_name"] == "林小舟"
    assert listing["checked"] is True
    assert listing["issue_open"] >= 1
    assert listing["issue_high"] >= 1
    assert listing["word_count"] > 0
    assert listing["excerpt"]
    assert listing["allowed_actions"] == ["SUBMIT", "DELETE"]

    # 送审 -> 沈佳编辑 v2 -> 对比 v1 vs v2
    client.post(f"/api/manuscripts/{aid}/actions", headers=tokens["WRITER"], json={"action": "SUBMIT", "version": 1, "next_reviewer": "沈佳"})
    client.put(
        f"/api/manuscripts/{aid}/content",
        headers=tokens["REVIEW_L1"],
        json={"paragraphs": ["第一段不变。", "第二段原文已改再接再厉。", "新增第四段。"], "base_version": 1},
    )
    diff = client.get(f"/api/manuscripts/{aid}/diff?from_version=1&to_version=2", headers=tokens["WRITER"])
    assert diff.status_code == 200, diff.text
    d = diff.json()
    assert d["from_label"] == "第 1 版" and d["to_label"] == "沈佳修订"
    assert d["stats"]["changed"] >= 1
    assert any(p["type"] == "same" for p in d["paragraphs"])
    assert any(p["type"] == "changed" and any(op["op"] == "insert" for op in p["ops"]) for p in d["paragraphs"])

    # 消息箱：沈佳看到 ASSIGNED（林小舟提交），不含自己；林小舟看到 REVIEW_EDIT（沈佳修改）
    l1_inbox = client.get("/api/inbox", headers=tokens["REVIEW_L1"]).json()["items"]
    assert any(i["kind"] == "ASSIGNED" and i["article_id"] == aid for i in l1_inbox)
    assert all(i["actor"] != "沈佳" for i in l1_inbox)

    w_inbox = client.get("/api/inbox", headers=tokens["WRITER"]).json()["items"]
    assert any(i["kind"] == "REVIEW_EDIT" and i["article_id"] == aid for i in w_inbox)
    assert all(i["actor"] != "林小舟" for i in w_inbox)


# ------------------------------------------------------------------ 10. Demo Seed & Auto-Seed


def test_demo_reset_and_auto_seed(tmp_path, monkeypatch):
    monkeypatch.setenv("WORKBENCH_DEMO_PASSWORD", PASSWORD)
    monkeypatch.delenv("WORKBENCH_DEMO_FINAL_PASSWORD", raising=False)
    monkeypatch.delenv("WORKBENCH_ENABLE_DEMO_RESET", raising=False)
    monkeypatch.setenv("WORKBENCH_REQUIRE_CHECK", "1")
    monkeypatch.setenv("WORKBENCH_AUTO_SEED", "1")
    root = tmp_path / "seed_data"
    monkeypatch.setattr(server_main, "store", ArticleStore(root))
    server_main._auto_seeded_roots.discard(root)

    client = TestClient(server_main.app)
    token_w = {"Authorization": "Bearer " + client.post("/api/session", json={"role": "WRITER", "password": PASSWORD}).json()["token"]}

    # 首次列表触发自动灌入 6 篇演示稿件
    listing = client.get("/api/manuscripts", headers=token_w).json()
    assert listing["count"] == 6
    statuses = [a["status"] for a in listing["articles"]]
    assert statuses.count("DRAFT") == 2
    assert statuses.count("IN_REVIEW") == 2
    assert statuses.count("RETURNED") == 1
    assert statuses.count("SIGNED") == 1

    # 检查未核验的那篇草稿带有 real_testdata 参考材料
    unchecked_draft = next(a for a in listing["articles"] if a["status"] == "DRAFT" and not a["checked"])
    d_unchecked = client.get(f"/api/manuscripts/{unchecked_draft['article_id']}", headers=token_w).json()
    assert len(d_unchecked["versions"][0]["materials"]) == 5

    # 检查已签发稿件可下载真实签发版 docx 且含三审署名行
    signed_art = next(a for a in listing["articles"] if a["status"] == "SIGNED")
    dl = client.get(f"/api/manuscripts/{signed_art['article_id']}/signed", headers=token_w)
    assert dl.status_code == 200
    paras = [p.text for p in Document(io.BytesIO(dl.content)).paragraphs]
    assert paras[-1] == "初审：沈佳　复审：顾言　终审：郑毅"

    # 重置默认关闭。单独的负责人口令启用后，只有负责人可以重置。
    reset_url = "/api/demo/reset"
    assert client.post(reset_url, headers=token_w).status_code == 404
    monkeypatch.setenv("WORKBENCH_ENABLE_DEMO_RESET", "1")
    monkeypatch.setenv("WORKBENCH_DEMO_FINAL_PASSWORD", PASSWORD)
    assert client.post(reset_url, headers=token_w).status_code == 404
    final_password = "v2-test-final-password"
    monkeypatch.setenv("WORKBENCH_DEMO_FINAL_PASSWORD", final_password)
    assert client.post(reset_url).status_code == 401
    assert client.post(reset_url, headers=token_w).status_code == 403
    assert client.post("/api/session", json={"role": "FINAL", "password": PASSWORD}).status_code == 401
    final = client.post("/api/session", json={"role": "FINAL", "password": final_password})
    assert final.status_code == 200
    token_final = {"Authorization": "Bearer " + final.json()["token"]}
    reset_resp = client.post(reset_url, headers=token_final)
    assert reset_resp.status_code == 200
    assert reset_resp.json() == {"seeded": 6}
    trash_dirs = list((root / "_trash").iterdir())
    assert len(trash_dirs) == 1
    assert len(list(trash_dirs[0].iterdir())) == 6


def test_archive_preserves_mysql_records_and_restores_files_if_delete_fails(tmp_path):
    store = ArticleStore(tmp_path)
    record = store.create("report.docx", server_main.seed.build_docx_bytes(["测试稿。"]), [])
    article_id = record["article_id"]
    record["status"] = "RETURNED"
    record["timeline"] = [{"action": "RETURN", "version": 1, "note": "需要修改"}]
    (store.article_dir(article_id) / "article.json").unlink()
    removed = []

    def fail_delete(article_ids):
        assert article_ids == [article_id]
        assert not store.articles_dir.exists()
        raise OSError("database unavailable")

    store.records = SimpleNamespace(list_all=lambda: [record], delete_many=fail_delete)
    with pytest.raises(OSError, match="database unavailable"):
        store.archive_all_articles()
    assert store.manuscript_path(article_id, 1).is_file()

    store.records.delete_many = removed.extend
    archived = store.archive_all_articles()
    assert removed == [article_id]
    metadata = archived / article_id / "article.json"
    assert json.loads(metadata.read_text(encoding="utf-8")) == record
    assert (archived / article_id / "versions/1/manuscript/report.docx").is_file()


def test_online_word_edits_and_adoption_preserve_document(env):
    client, tokens, _ = env
    writer = tokens["WRITER"]
    original = Document()
    original.sections[0].header.paragraphs[0].text = "校园新闻"
    original.add_heading("活动报道", level=1)
    paragraph = original.add_paragraph("活动在")
    paragraph.add_run("五月").bold = True
    pixel = b64decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+aGZkAAAAASUVORK5CYII=")
    paragraph.runs[-1].add_picture(io.BytesIO(pixel))
    paragraph.add_run("举办。")
    original.add_table(rows=1, cols=1).cell(0, 0).text = "签到 126 人"
    original.add_paragraph("保留段落。")
    buffer = io.BytesIO()
    original.save(buffer)
    uploaded = client.post("/api/manuscripts", files={"manuscript": ("report.docx", buffer.getvalue())}, headers=writer)
    assert uploaded.status_code == 201, uploaded.text
    article_id = uploaded.json()["article_id"]
    url = f"/api/manuscripts/{article_id}"
    edited = client.put(f"{url}/content", headers=writer, json={
        "base_version": 1, "paragraphs": ["活动报道", "活动在六月举办。", "新增段落。", "保留段落。"],
    })
    assert list(edited.json()["paragraphs"].values()) == ["活动报道", "活动在六月举办。", "新增段落。", "保留段落。"]
    adoption = client.post(f"{url}/adoptions", headers=writer, json={
        "version": 1, "action": "ADOPT", "issue_id": "date", "paragraph_id": "P2",
        "quote": "六月", "replacement": "七月", "apply": True,
    })
    assert adoption.status_code == 200, adoption.text
    path = server_main.store.manuscript_path(article_id, 1)
    revised = Document(path)
    assert revised.sections[0].header.paragraphs[0].text == "校园新闻"
    assert revised.paragraphs[0].style.name == "Heading 1"
    assert revised.paragraphs[1].text == "活动在七月举办。"
    assert [run.text for run in revised.paragraphs[1].runs if run.bold] == ["七月"]
    assert len(revised.inline_shapes) == 1
    assert revised.tables[0].cell(0, 0).text == "签到 126 人"

    undo = client.post(f"{url}/adoptions", headers=writer, json={
        "version": 1, "action": "UNDO", "issue_id": "date", "apply": True,
    })
    assert undo.status_code == 200, undo.text
    assert Document(path).paragraphs[1].text == "活动在六月举办。"
    assert len(Document(path).inline_shapes) == 1
    assert (server_main.store.version_dir(article_id, 1) / "original.docx").read_bytes() == buffer.getvalue()


def test_edited_draft_requires_fresh_check_for_submit_and_resubmit(env):
    client, tokens, _ = env
    writer = tokens["WRITER"]
    created = client.post("/api/manuscripts/text", headers=writer, json={"paragraphs": ["首稿。"]})
    url = f"/api/manuscripts/{created.json()['article_id']}"
    assert client.post(f"{url}/check", headers=writer).status_code == 200
    edited = client.put(f"{url}/content", headers=writer, json={"base_version": 1, "paragraphs": ["首稿已修改。"]})
    assert edited.json()["check_summary"]["stale"] is True
    assert edited.json()["check_fresh"] is False
    action_url = f"{url}/actions"
    submit = {"action": "SUBMIT", "version": 1}
    assert client.post(action_url, headers=writer, json=submit).status_code == 409
    assert client.post(f"{url}/check", headers=writer).status_code == 200
    assert client.get(url, headers=writer).json()["check_fresh"] is True
    assert client.post(action_url, headers=writer, json=submit).status_code == 200
    returned = client.post(action_url, headers=tokens["REVIEW_L1"], json={
        "action": "RETURN", "version": 1, "note": "请改写正文",
    })
    assert returned.status_code == 200, returned.text
    unchanged_resubmit = client.post(action_url, headers=writer, json={"action": "RESUBMIT", "version": 1})
    assert unchanged_resubmit.status_code == 409
    assert "修改正文" in unchanged_resubmit.json()["detail"]
    edited = client.put(f"{url}/content", headers=writer, json={"base_version": 1, "paragraphs": ["重提稿。"]})
    assert edited.json()["latest_version"] == 2
    assert edited.json()["is_current_draft"] is True
    assert edited.json()["check_fresh"] is False
    resubmit = {"action": "RESUBMIT", "version": 2}
    assert client.post(action_url, headers=writer, json=resubmit).status_code == 409
    assert client.post(f"{url}/check", headers=writer).status_code == 200
    assert client.get(url, headers=writer).json()["check_fresh"] is True
    assert client.post(action_url, headers=writer, json=resubmit).status_code == 200


def test_custom_reviewer_can_read_and_process_assigned_article(env, monkeypatch):
    client, tokens, root = env
    monkeypatch.setenv("WORKBENCH_DATA_DIR", str(root))
    root.mkdir()
    (root / "reviewers.json").write_text(json.dumps([
        {"role": "REVIEW_EXTRA", "name": "新增审稿人"},
        {"role": "REVIEW_OTHER", "name": "其他审稿人"},
    ]), encoding="utf-8")

    headers = {}
    for role in ("REVIEW_EXTRA", "REVIEW_OTHER"):
        login = client.post("/api/session", json={"role": role, "password": PASSWORD})
        assert login.status_code == 200, login.text
        headers[role] = {"Authorization": "Bearer " + login.json()["token"]}

    writer = tokens["WRITER"]
    custom = headers["REVIEW_EXTRA"]
    created = client.post("/api/manuscripts/text", headers=writer, json={"paragraphs": ["测试稿。"]})
    url = f"/api/manuscripts/{created.json()['article_id']}"
    assert client.post(f"{url}/check", headers=writer).status_code == 200
    assert client.post(f"{url}/actions", headers=writer, json={
        "action": "SUBMIT", "version": 1, "next_reviewer": "REVIEW_EXTRA",
    }).status_code == 200
    assert client.get("/api/manuscripts", headers=custom, params={"pending": True}).json()["count"] == 1
    assert client.get(url, headers=custom).status_code == 200
    assert client.get(url, headers=headers["REVIEW_OTHER"]).status_code == 403
    signed = client.post(f"{url}/actions", headers=custom, json={"action": "SIGN", "version": 1})
    assert signed.status_code == 200, signed.text
    assert signed.json()["timeline"][-1]["actor"] == "新增审稿人"
    assert client.get(f"{url}/signed", headers=custom).status_code == 200


def test_concurrent_sync_checks_keep_both_rounds(env, monkeypatch):
    client, tokens, _ = env
    writer = tokens["WRITER"]
    created = client.post("/api/manuscripts/text", headers=writer, json={"paragraphs": ["并发核验。"]})
    article_id = created.json()["article_id"]
    barrier = threading.Barrier(2, timeout=5)

    def review(*args, **kwargs):
        barrier.wait()
        return {"issues": []}

    def check():
        response = client.post(f"/api/manuscripts/{article_id}/check", headers=writer)
        assert response.status_code == 200, response.text
        return response.json()["check_round"]

    store = server_main.store
    load_prior = server_main._load_prior_issues

    def read_prior(*args):
        assert store.lock._is_owned()
        return load_prior(*args)

    monkeypatch.setattr(server_main, "review_docx_files", review)
    monkeypatch.setattr(server_main, "_load_prior_issues", read_prior)
    with ThreadPoolExecutor(max_workers=2) as executor:
        pending = [executor.submit(check) for _ in range(2)]
        assert sorted(result.result(timeout=10) for result in pending) == [1, 2]
    assert [check["check_round"] for check in store.load_check_history(article_id, 1)] == [1, 2]


def test_check_job_cannot_publish_against_edited_draft(env, monkeypatch):
    client, tokens, _ = env
    writer = tokens["WRITER"]
    created = client.post("/api/manuscripts/text", headers=writer, json={"paragraphs": ["旧正文。"]})
    article_id = created.json()["article_id"]
    url = f"/api/manuscripts/{article_id}"
    started = threading.Event()
    resume = threading.Event()

    def review(*args, paragraphs, **kwargs):
        assert paragraphs == {"P1": "旧正文。"}
        started.set()
        assert resume.wait(5)
        return {"issues": []}

    monkeypatch.setattr(server_main, "review_docx_files", review)
    job = client.post(f"{url}/check-jobs", headers=writer).json()
    try:
        assert started.wait(5)
        edited = client.put(f"{url}/content", headers=writer, json={
            "base_version": 1, "paragraphs": ["已改正文。"],
        })
        assert edited.status_code == 200, edited.text
    finally:
        resume.set()
    assert _wait_job(client, job["job_id"], writer)["status"] == "FAILED"
    assert server_main.store.load_check(article_id, 1) is None


def test_legacy_self_pass_is_rejected_with_422(env):
    client, tokens, _ = env
    writer = tokens["WRITER"]
    created = client.post("/api/manuscripts/text", headers=writer, json={"paragraphs": ["自转拦截测试。"]})
    article_id = created.json()["article_id"]
    url = f"/api/manuscripts/{article_id}"
    assert client.post(f"{url}/check", headers=writer).status_code == 200
    submitted = client.post(f"{url}/actions", headers=writer, json={
        "action": "SUBMIT", "version": 1, "next_reviewer": "沈佳",
    })
    assert submitted.status_code == 200, submitted.text
    self_pass = client.post(f"{url}/actions", headers=tokens["REVIEW_L1"], json={
        "action": "PASS", "version": 1, "next_reviewer": "沈佳",
    })
    assert self_pass.status_code == 422
    assert "不能将稿件转交给自己" in self_pass.json()["detail"]


def test_returned_manuscript_adoption_apply_allows_recheck_and_resubmit(env):
    client, tokens, _ = env
    writer = tokens["WRITER"]
    created = client.post(
        "/api/manuscripts/text",
        headers=writer,
        json={"paragraphs": ["本校举办了最顶级的开放日活动，热烈欢迎大家。"]},
    )
    article_id = created.json()["article_id"]
    url = f"/api/manuscripts/{article_id}"
    assert client.post(f"{url}/check", headers=writer).status_code == 200
    assert client.post(f"{url}/actions", headers=writer, json={"action": "SUBMIT", "version": 1}).status_code == 200
    assert client.post(
        f"{url}/actions",
        headers=tokens["REVIEW_L1"],
        json={"action": "RETURN", "version": 1, "note": "去掉绝对化表述"},
    ).status_code == 200

    # 通过一键采纳直接改入正文，自动生成新版本 v2，无需上传 Word 文件
    adopted = client.post(
        f"{url}/adoptions",
        headers=writer,
        json={
            "version": 1,
            "action": "ADOPT",
            "issue_id": "R1-01",
            "paragraph_id": "P1",
            "quote": "最顶级",
            "suggestion": "高水平",
            "apply": True,
            "replacement": "高水平",
        },
    )
    assert adopted.status_code == 200, adopted.text
    article = adopted.json()["article"]
    assert article["latest_version"] == 2
    assert article["is_current_draft"] is True
    assert article["check_fresh"] is False

    # 复检最新正文后即可直接重新送审
    assert client.post(f"{url}/check", headers=writer).status_code == 200
    resubmitted = client.post(f"{url}/actions", headers=writer, json={"action": "RESUBMIT", "version": 2})
    assert resubmitted.status_code == 200, resubmitted.text
    assert resubmitted.json()["status"] == "IN_REVIEW"


# ------------------------------------------------------------------ 12. 单位白名单 + 带护栏 Few-Shot 反馈进化


def test_whitelist_filters_rule_and_ai_issues_and_is_idempotent(env, monkeypatch):
    """白名单必须同时过滤规则引擎与 AI 批注误报，且重复加入白名单幂等不报错。"""
    client, tokens, _ = env
    writer = tokens["WRITER"]
    reviewer = tokens["REVIEW_L1"]

    # 1. 规则引擎单测：白名单词条自身不触发规则，且能过滤规则命中的“圆满成功”
    paras = {"P1": "本次大会取得圆满成功，各位同学积极打卡体验。"}
    base_issues = rules.scan_manuscript(paras)
    base_quotes = {item["quote"] for item in base_issues}
    assert "圆满成功" in base_quotes
    assert "打卡" in base_quotes

    entries_with_wl = list(rules.default_lexicon_entries()) + [
        {
            "id": "wl-1",
            "word": "圆满成功",
            "suggestion": "",
            "replacement": None,
            "note": "本单位允许表述",
            "category": "WHITELIST",
            "level": "LOW",
            "enabled": True,
        }
    ]
    filtered_issues = rules.scan_manuscript(paras, entries_with_wl)
    filtered_quotes = {item["quote"] for item in filtered_issues}
    assert "圆满成功" not in filtered_quotes
    assert "打卡" in filtered_quotes

    # 2. 端到端接口：忽略 AI 批注并传 add_to_whitelist=True，同步写入 WHITELIST 且幂等
    created = client.post(
        "/api/manuscripts/text",
        headers=writer,
        json={"title": "白名单测试稿", "paragraphs": ["我校岳麓山校区举办校园活动，取得圆满成功。"]},
    )
    article_id = created.json()["article_id"]

    def fake_ai(*args, **kwargs):
        return {
            "issues": [
                {
                    "paragraph_id": "P1",
                    "quote": "岳麓山校区",
                    "category": "LOCATION",
                    "title": "校区称谓待核实",
                    "reason": "模拟 AI 误报本单位常用校区简称",
                    "evidence": [],
                    "suggestion": "核对校区全称",
                    "replacement": None,
                }
            ]
        }

    monkeypatch.setattr(server_main, "review_docx_files", fake_ai)
    first_check = client.post(f"/api/manuscripts/{article_id}/check", headers=writer)
    assert first_check.status_code == 200, first_check.text
    first_issues = first_check.json()["issues"]
    ai_issue = next(item for item in first_issues if item["quote"] == "岳麓山校区")

    # 首次忽略 + add_to_whitelist=True
    disp1 = client.post(
        f"/api/manuscripts/{article_id}/issues/{ai_issue['issue_id']}/disposition",
        headers=writer,
        json={"state": "IGNORED", "note": "常用校区名", "add_to_whitelist": True},
    )
    assert disp1.status_code == 200, disp1.text

    # 重复加白名单（通过 disposition 和直接 POST /api/lexicon）均幂等不报错
    disp2 = client.post(
        f"/api/manuscripts/{article_id}/issues/{ai_issue['issue_id']}/disposition",
        headers=writer,
        json={"state": "IGNORED", "add_to_whitelist": True},
    )
    assert disp2.status_code == 200, disp2.text
    dup_lex = client.post(
        "/api/lexicon",
        headers=reviewer,
        json={"word": "岳麓山校区", "suggestion": "", "category": "WHITELIST", "level": "LOW"},
    )
    assert dup_lex.status_code == 201, dup_lex.text

    lex = client.get("/api/lexicon", headers=reviewer).json()
    wl_entries = [e for e in lex["entries"] if e["category"] == "WHITELIST" and e["word"] == "岳麓山校区"]
    assert len(wl_entries) == 1
    assert lex["feedback_count"] >= 2

    # 再次同步核验与异步核验：AI 误报的“岳麓山校区”被 100% 过滤
    second_check = client.post(f"/api/manuscripts/{article_id}/check", headers=writer)
    assert second_check.status_code == 200, second_check.text
    assert all(item["quote"] != "岳麓山校区" for item in second_check.json()["issues"])
    assert any(item["quote"] == "圆满成功" for item in second_check.json()["issues"])

    job = client.post(f"/api/manuscripts/{article_id}/check-jobs", headers=writer).json()
    done = _wait_job(client, job["job_id"], writer)
    assert done["status"] == "DONE"
    assert all(item["quote"] != "岳麓山校区" for item in done["result"]["issues"])


def test_few_shot_feedback_guardrail_and_prompt_injection(env, monkeypatch):
    """防污染护栏：写稿人单次操作不进模型上下文；审稿人确认或重复确认>=2次可进入（最多5条），且默认 unit_feedback=None 100% 兼容。"""
    client, tokens, _ = env
    lex_store = server_main._lexicon_store()

    # 1. 写稿人单次反馈 -> 被护栏拦下
    lex_store.record_feedback(
        quote="仅写稿人点过一次",
        suggestion="忽略",
        category="WORDING",
        feedback_type="IGNORED",
        actor_role="WRITER",
        reason="个人习惯 13800138000",
    )
    assert lex_store.select_few_shot_feedback(limit=5) == []
    # 验证脱敏（手机号被掩码）
    raw_saved = lex_store.list_feedback()[0]
    assert "13800138000" not in raw_saved["reason"]
    assert "***" in raw_saved["reason"]

    # 2. 写稿人重复确认 >= 2 次 -> 通过护栏
    lex_store.record_feedback(
        quote="仅写稿人点过一次",
        suggestion="忽略",
        category="WORDING",
        feedback_type="IGNORED",
        actor_role="WRITER",
        reason="二次确认",
    )
    selected_repeat = lex_store.select_few_shot_feedback(limit=5)
    assert len(selected_repeat) == 1
    assert selected_repeat[0]["quote"] == "仅写稿人点过一次"

    # 3. 审稿人角色确认 6 条不同反馈 -> 严格截断为最多 5 条
    for idx in range(6):
        lex_store.record_feedback(
            quote=f"审稿人确认词条{idx}",
            suggestion=f"规范写法{idx}",
            category="TYPO",
            feedback_type="ADOPTED",
            actor_role="REVIEW_L1",
            reason="高频错字",
        )
    selected = lex_store.select_few_shot_feedback(limit=5)
    assert len(selected) == 5
    assert all(item["quote"].startswith("审稿人确认词条") for item in selected)

    # 4. 验证 ai_review.check_manuscript 默认 unit_feedback=None 不改动输入，传入时安全注入 unit_review_preferences
    captured_calls: list[dict] = []

    class SpyClient:
        class _Chat:
            class _Completions:
                @staticmethod
                def create(**kwargs):
                    captured_calls.append(kwargs)
                    return _stub_openai('{"issues": []}').chat.completions.create()

            completions = _Completions()

        chat = _Chat()

    paragraphs = {"P1": "测试正文段落。"}
    ai_review.check_manuscript(SpyClient(), paragraphs, {}, strict=False)
    assert "unit_review_preferences" not in json.loads(captured_calls[0]["messages"][1]["content"])
    assert "unit_review_preferences" not in captured_calls[0]["messages"][0]["content"]

    ai_review.check_manuscript(SpyClient(), paragraphs, {}, unit_feedback=selected, strict=False)
    user_payload = json.loads(captured_calls[1]["messages"][1]["content"])
    assert "unit_review_preferences" in user_payload
    assert 1 <= len(user_payload["unit_review_preferences"]) <= 5
    assert "unit_review_preferences" in captured_calls[1]["messages"][0]["content"]

    # 5. 验证线上审稿接口自动将护栏筛选后的 unit_feedback 传给 review_docx_files
    received_feedback: list[list[dict] | None] = []

    def spy_review(client_arg, ms_path, mat_paths, *, paragraphs=None, review_note=None, unit_feedback=None, strict=True):
        received_feedback.append(unit_feedback)
        return {"issues": []}

    monkeypatch.setattr(server_main, "review_docx_files", spy_review)
    created = client.post(
        "/api/manuscripts/text",
        headers=tokens["WRITER"],
        json={"title": "护栏注入联调稿", "paragraphs": ["测试护栏注入。"]},
    )
    aid = created.json()["article_id"]
    assert client.post(f"/api/manuscripts/{aid}/check", headers=tokens["WRITER"]).status_code == 200
    assert received_feedback and received_feedback[0] is not None
    assert len(received_feedback[0]) == 5


def test_feedback_cap_100_and_demo_reset(env):
    """反馈持久化最多保留最近 100 条，且演示重置时一并清空。"""
    client, tokens, _ = env
    lex_store = server_main._lexicon_store()
    for i in range(115):
        lex_store.record_feedback(
            quote=f"反馈词条{i:03d}",
            suggestion="建议",
            category="WORDING",
            feedback_type="ADOPTED",
            actor_role="REVIEW_L2",
            reason="测试",
        )
    saved = lex_store.list_feedback()
    assert len(saved) == 100
    assert saved[0]["quote"] == "反馈词条114"

    lex_store.reset()
    assert lex_store.list_feedback() == []
    assert client.get("/api/lexicon", headers=tokens["WRITER"]).json()["feedback_count"] == 0


def test_adoption_feedback_and_sync_to_lexicon_dedup_and_log(env, monkeypatch):
    """审稿人一键采纳后静默写入脱敏反馈，并支持同步到 TYPO/WORDING 词库、自动去重与留痕查询。"""
    client, tokens, _ = env
    writer = tokens["WRITER"]
    reviewer = tokens["REVIEW_L1"]

    created = client.post(
        "/api/manuscripts/text",
        headers=writer,
        json={"title": "采纳同步词库测试稿", "paragraphs": ["我校师生在科研攻关中表现出卓越的创新能耐。"]},
    )
    article_id = created.json()["article_id"]

    def fake_ai(*args, **kwargs):
        return {
            "issues": [
                {
                    "paragraph_id": "P1",
                    "quote": "创新能耐",
                    "category": "WORDING",
                    "title": "口语化表述宜规范",
                    "reason": "建议改为书面语 `创新能力` <script> 13912345678",
                    "evidence": [],
                    "suggestion": "创新能力",
                    "replacement": "创新能力",
                }
            ]
        }

    monkeypatch.setattr(server_main, "review_docx_files", fake_ai)
    chk = client.post(f"/api/manuscripts/{article_id}/check", headers=writer)
    assert chk.status_code == 200, chk.text
    issue = next(item for item in chk.json()["issues"] if item["quote"] == "创新能耐")

    # 送审给审稿人沈佳，由审稿人执行一键采纳并替换正文
    assert client.post(
        f"/api/manuscripts/{article_id}/actions",
        headers=writer,
        json={"action": "SUBMIT", "version": 1, "next_reviewer": "沈佳"},
    ).status_code == 200

    adopted = client.post(
        f"/api/manuscripts/{article_id}/adoptions",
        headers=reviewer,
        json={
            "version": 1,
            "action": "ADOPT",
            "issue_id": issue["issue_id"],
            "paragraph_id": "P1",
            "quote": "创新能耐",
            "suggestion": "创新能力",
            "apply": True,
            "replacement": "创新能力",
        },
    )
    assert adopted.status_code == 200, adopted.text
    assert "创新能力" in adopted.json()["article"]["paragraphs"]["P1"]

    # 核验静默写入 unit_feedback.json：已清洗反引号/尖括号/手机号，且审稿人反馈直接通过护栏
    lex_store = server_main._lexicon_store()
    fb_list = lex_store.list_feedback()
    assert fb_list and fb_list[0]["quote"] == "创新能耐"
    assert fb_list[0]["feedback_type"] == "ADOPTED"
    assert fb_list[0]["actor_role"] == "REVIEW_L1"
    assert "`" not in fb_list[0]["reason"]
    assert "<" not in fb_list[0]["reason"]
    assert "13912345678" not in fb_list[0]["reason"]
    few_shot = lex_store.select_few_shot_feedback(limit=5)
    assert any(item["quote"] == "创新能耐" for item in few_shot)

    # 模拟点击「同步到词库」：首次写入 WORDING -> 201；重复写入 -> 409 去重保护
    sync1 = client.post(
        "/api/lexicon",
        headers=reviewer,
        json={
            "word": "创新能耐",
            "suggestion": "创新能力",
            "replacement": "创新能力",
            "note": "审稿采纳同步词库",
            "category": "WORDING",
            "level": "LOW",
        },
    )
    assert sync1.status_code == 201, sync1.text
    sync_dup = client.post(
        "/api/lexicon",
        headers=reviewer,
        json={
            "word": "创新能耐",
            "suggestion": "创新能力",
            "replacement": "创新能力",
            "note": "重复同步",
            "category": "WORDING",
            "level": "LOW",
        },
    )
    assert sync_dup.status_code == 409

    # 验证词库分类统计、筛选与维护日志
    lex = client.get("/api/lexicon", headers=reviewer).json()
    assert lex["feedback_count"] >= 1
    wording_entries = [e for e in lex["entries"] if e["category"] == "WORDING" and e["word"] == "创新能耐"]
    assert len(wording_entries) == 1
    wording_cat = next(c for c in lex["categories"] if c["key"] == "WORDING")
    assert wording_cat["count"] == sum(1 for e in lex["entries"] if e["category"] == "WORDING")

    log = client.get("/api/lexicon/log", headers=reviewer).json()["log"]
    assert log[0]["action"] == "CREATE"
    assert log[0]["word"] == "创新能耐"
    assert "新增词条" in log[0]["detail"]


def test_cross_article_consensus_auto_promotion_guardrails(env, monkeypatch):
    """跨不同稿件共识（>= 2 篇不同 article_id）自动沉淀词库与白名单，严格覆盖 4 个边界场景。"""
    client, tokens, _ = env
    writer = tokens["WRITER"]
    reviewer = tokens["REVIEW_L1"]

    def _create_and_submit(title: str, body: str, ai_issues: list[dict]) -> tuple[str, list[dict]]:
        monkeypatch.setattr(server_main, "review_docx_files", lambda *a, **kw: {"issues": ai_issues})
        created = client.post("/api/manuscripts/text", headers=writer, json={"title": title, "paragraphs": [body]})
        aid = created.json()["article_id"]
        chk = client.post(f"/api/manuscripts/{aid}/check", headers=writer)
        assert chk.status_code == 200, chk.text
        issues = chk.json()["issues"]
        assert client.post(
            f"/api/manuscripts/{aid}/actions",
            headers=writer,
            json={"action": "SUBMIT", "version": 1, "next_reviewer": "沈佳"},
        ).status_code == 200
        return aid, issues

    def _lex_entries() -> list[dict]:
        return client.get("/api/lexicon", headers=reviewer).json()["entries"]

    # ---- 场景 1 & 2：单篇稿件忽略/采纳 + 同篇反复撤销重做多次 -> 均绝不入全局词库 ----
    a1_issues_raw = [
        {
            "paragraph_id": "P1",
            "quote": "岳麓书院讲坛",
            "category": "LOCATION",
            "title": "专名待核实",
            "reason": "本单位常用品牌栏目名",
            "evidence": [],
            "suggestion": "核对名称",
            "replacement": None,
        },
        {
            "paragraph_id": "P1",
            "quote": "实干巧劲",
            "category": "WORDING",
            "title": "口语化词组",
            "reason": "建议用书面表达",
            "evidence": [],
            "suggestion": "务实举措",
            "replacement": "务实举措",
        },
        {
            "paragraph_id": "P1",
            "quote": "笔误错辞",
            "category": "TYPO",
            "title": "疑似错别字",
            "reason": "应写作笔误错词",
            "evidence": [],
            "suggestion": "笔误错词",
            "replacement": "笔误错词",
        },
        {
            "paragraph_id": "P1",
            "quote": "450名师生",
            "category": "COUNT",
            "title": "人数待核实",
            "reason": "核对签到人数",
            "evidence": [],
            "suggestion": "460名师生",
            "replacement": "460名师生",
        },
        {
            "paragraph_id": "P1",
            "quote": "这是一段超过十二个字的长句改写测试表述",
            "category": "WORDING",
            "title": "长句偏口语",
            "reason": "建议精简",
            "evidence": [],
            "suggestion": "这是一段精简后的规范书面语表达测试",
            "replacement": "这是一段精简后的规范书面语表达测试",
        },
    ]
    body_text = (
        "岳麓书院讲坛围绕实干巧劲展开，避免笔误错辞，共有450名师生参加，"
        "这是一段超过十二个字的长句改写测试表述。"
    )
    a1_id, a1_issues = _create_and_submit("稿件A", body_text, a1_issues_raw)
    iss_wl_1 = next(i for i in a1_issues if i["quote"] == "岳麓书院讲坛")
    iss_wd_1 = next(i for i in a1_issues if i["quote"] == "实干巧劲")
    iss_tp_1 = next(i for i in a1_issues if i["quote"] == "笔误错辞")
    iss_cnt_1 = next(i for i in a1_issues if i["quote"] == "450名师生")
    iss_long_1 = next(i for i in a1_issues if i["quote"] == "这是一段超过十二个字的长句改写测试表述")

    # 同篇反复忽略 -> 取消 -> 再忽略多次：按 article_id 去重，绝不入白名单
    for _ in range(3):
        r_ign = client.post(
            f"/api/manuscripts/{a1_id}/issues/{iss_wl_1['issue_id']}/disposition",
            headers=reviewer,
            json={"state": "IGNORED"},
        )
        assert r_ign.status_code == 200 and r_ign.json()["lexicon_promoted"] is None
        assert client.post(
            f"/api/manuscripts/{a1_id}/issues/{iss_wl_1['issue_id']}/disposition",
            headers=reviewer,
            json={"state": "OPEN"},
        ).status_code == 200
    assert not any(e["word"] == "岳麓书院讲坛" for e in _lex_entries())

    # 同篇反复采纳 -> 撤销 -> 再采纳：按 article_id 去重，绝不入 TYPO / WORDING
    for _ in range(2):
        r_ad = client.post(
            f"/api/manuscripts/{a1_id}/adoptions",
            headers=reviewer,
            json={
                "version": 1,
                "action": "ADOPT",
                "issue_id": iss_wd_1["issue_id"],
                "paragraph_id": "P1",
                "quote": "实干巧劲",
                "suggestion": "务实举措",
                "apply": True,
                "replacement": "务实举措",
            },
        )
        assert r_ad.status_code == 200 and r_ad.json()["lexicon_promoted"] is None
        assert client.post(
            f"/api/manuscripts/{a1_id}/adoptions",
            headers=reviewer,
            json={"version": 1, "action": "UNDO", "issue_id": iss_wd_1["issue_id"], "apply": True},
        ).status_code == 200
    assert not any(e["word"] == "实干巧劲" for e in _lex_entries())

    # 单篇采纳 TYPO、COUNT、长句 -> 都不入词库
    for iss_obj, rep in (
        (iss_tp_1, "笔误错词"),
        (iss_cnt_1, "460名师生"),
        (iss_long_1, "这是一段精简后的规范书面语表达测试"),
    ):
        resp = client.post(
            f"/api/manuscripts/{a1_id}/adoptions",
            headers=reviewer,
            json={
                "version": 1,
                "action": "ADOPT",
                "issue_id": iss_obj["issue_id"],
                "paragraph_id": "P1",
                "quote": iss_obj["quote"],
                "suggestion": rep,
                "apply": True,
                "replacement": rep,
            },
        )
        assert resp.status_code == 200 and resp.json()["lexicon_promoted"] is None
    assert not any(e["word"] in ("笔误错辞", "450名师生", "这是一段超过十二个字的长句改写测试表述") for e in _lex_entries())

    # ---- 场景 3 & 4：第 2 篇不同稿件一致操作 ----
    a2_id, a2_issues = _create_and_submit("稿件B", body_text, a1_issues_raw)
    iss_wl_2 = next(i for i in a2_issues if i["quote"] == "岳麓书院讲坛")
    iss_wd_2 = next(i for i in a2_issues if i["quote"] == "实干巧劲")
    iss_tp_2 = next(i for i in a2_issues if i["quote"] == "笔误错辞")
    iss_cnt_2 = next(i for i in a2_issues if i["quote"] == "450名师生")
    iss_long_2 = next(i for i in a2_issues if i["quote"] == "这是一段超过十二个字的长句改写测试表述")

    # 跨 2 篇一致忽略短词 -> 自动写入 WHITELIST
    r_wl2 = client.post(
        f"/api/manuscripts/{a2_id}/issues/{iss_wl_2['issue_id']}/disposition",
        headers=reviewer,
        json={"state": "IGNORED"},
    )
    assert r_wl2.status_code == 200
    assert r_wl2.json()["lexicon_promoted"]["category"] == "WHITELIST"
    assert r_wl2.json()["lexicon_promoted"]["word"] == "岳麓书院讲坛"

    # 跨 2 篇审稿人一致采纳 WORDING / TYPO 短词 -> 自动写入 WORDING / TYPO
    r_wd2 = client.post(
        f"/api/manuscripts/{a2_id}/adoptions",
        headers=reviewer,
        json={
            "version": 1,
            "action": "ADOPT",
            "issue_id": iss_wd_2["issue_id"],
            "paragraph_id": "P1",
            "quote": "实干巧劲",
            "suggestion": "务实举措",
            "apply": True,
            "replacement": "务实举措",
        },
    )
    assert r_wd2.status_code == 200
    assert r_wd2.json()["lexicon_promoted"]["category"] == "WORDING"

    r_tp2 = client.post(
        f"/api/manuscripts/{a2_id}/adoptions",
        headers=reviewer,
        json={
            "version": 1,
            "action": "ADOPT",
            "issue_id": iss_tp_2["issue_id"],
            "paragraph_id": "P1",
            "quote": "笔误错辞",
            "suggestion": "笔误错词",
            "apply": True,
            "replacement": "笔误错词",
        },
    )
    assert r_tp2.status_code == 200
    assert r_tp2.json()["lexicon_promoted"]["category"] == "TYPO"

    # 场景 4：跨 2 篇但属于事实/数字（COUNT）或长句（>12 字） -> 严格拦截不入词库
    for iss_obj, rep in (
        (iss_cnt_2, "460名师生"),
        (iss_long_2, "这是一段精简后的规范书面语表达测试"),
    ):
        r_blocked = client.post(
            f"/api/manuscripts/{a2_id}/adoptions",
            headers=reviewer,
            json={
                "version": 1,
                "action": "ADOPT",
                "issue_id": iss_obj["issue_id"],
                "paragraph_id": "P1",
                "quote": iss_obj["quote"],
                "suggestion": rep,
                "apply": True,
                "replacement": rep,
            },
        )
        assert r_blocked.status_code == 200
        assert r_blocked.json()["lexicon_promoted"] is None

    # 校验词库内容与留痕日志
    entries = _lex_entries()
    wl_e = next(e for e in entries if e["category"] == "WHITELIST" and e["word"] == "岳麓书院讲坛")
    wd_e = next(e for e in entries if e["category"] == "WORDING" and e["word"] == "实干巧劲")
    tp_e = next(e for e in entries if e["category"] == "TYPO" and e["word"] == "笔误错辞")
    assert wl_e["note"] == "跨多篇稿件一致忽略自动沉淀"
    assert wd_e["note"] == "跨多篇稿件一致采纳自动沉淀" and wd_e["replacement"] == "务实举措"
    assert tp_e["note"] == "跨多篇稿件一致采纳自动沉淀" and tp_e["replacement"] == "笔误错词"
    assert not any(e["word"] in ("450名师生", "这是一段超过十二个字的长句改写测试表述") for e in entries)

    logs = client.get("/api/lexicon/log", headers=reviewer).json()["log"]
    details = [item["detail"] for item in logs[:3]]
    assert any("跨多篇稿件一致采纳自动沉淀" in d and "笔误错辞" in d for d in details)
    assert any("跨多篇稿件一致采纳自动沉淀" in d and "实干巧劲" in d for d in details)
    assert any("跨多篇稿件一致忽略自动沉淀" in d and "岳麓书院讲坛" in d for d in details)
