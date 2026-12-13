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
    assert len(w_lex["categories"]) == 4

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
