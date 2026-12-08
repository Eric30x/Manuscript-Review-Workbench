"""演示数据初始化与一键重置（6 篇覆盖全流转态的脱敏校园新闻稿）。"""

from __future__ import annotations

import hashlib
import io
from datetime import datetime, timedelta
from pathlib import Path
from typing import Any, Sequence

from docx import Document

from ai import ai_review, rules, verification
from . import workflow
from .lexicon import LexiconStore
from .store import ArticleStore

BACKEND_ROOT = Path(__file__).resolve().parents[1]
REAL_TESTDATA_DIR = BACKEND_ROOT / "examples" / "real_testdata"
DISCLAIMER = (
    "AI 预检只是贯穿各级的辅助证据层：它不签字、不改变稿件状态。"
    "上传了参考材料时会给出可定位的出处，没上传时只标注疑点；"
    "每条批注都需由审核人逐条核对后再决定采纳与否。"
)


def content_sha(paragraphs: dict[str, str]) -> str:
    """正文段落内容指纹，用于判定上次核验结果是否已过期（stale）。"""
    joined = "\n".join(paragraphs.values())
    return hashlib.sha256(joined.encode("utf-8")).hexdigest()


def build_docx_bytes(paragraphs: Sequence[str]) -> bytes:
    """按段落列表生成标准 .docx 二进制内容。"""
    doc = Document()
    for text in paragraphs:
        doc.add_paragraph(text)
    buf = io.BytesIO()
    doc.save(buf)
    return buf.getvalue()


def _ts(*, days_ago: float = 0.0, hours_ago: float = 0.0) -> str:
    dt = datetime.now().astimezone() - timedelta(days=days_ago, hours=hours_ago)
    return dt.isoformat(timespec="seconds")


def _save_seed_check(
    store: ArticleStore,
    article_id: str,
    version: int,
    lexicon_entries: list[dict[str, Any]],
    canned_ai_raw: list[dict[str, Any]],
    checked_at: str,
) -> None:
    record = store.load(article_id)
    entry = store.version_record(record, version)
    paragraphs = ai_review.read_docx_paragraphs(store.manuscript_path(article_id, version))
    rule_issues = rules.scan_manuscript(paragraphs, lexicon_entries)
    ai_issues = verification.normalize_issues(canned_ai_raw, paragraphs)

    merged: list[dict[str, Any]] = []
    seen: set[tuple[Any, ...]] = set()
    r_idx = 0
    for item in rule_issues:
        key = (item.get("paragraph_id"), item.get("quote"), item.get("category"))
        if key in seen:
            continue
        seen.add(key)
        r_idx += 1
        merged.append({**item, "issue_id": f"R1-{r_idx:02d}", "round": 1})

    a_idx = 0
    for item in ai_issues:
        key = (item.get("paragraph_id"), item.get("quote"), item.get("category"))
        if key in seen:
            continue
        seen.add(key)
        a_idx += 1
        merged.append({**item, "issue_id": f"A1-{a_idx:02d}", "round": 1})

    payload: dict[str, Any] = {
        "article_id": article_id,
        "version": version,
        "checked_at": checked_at,
        "model": "deepseek-flash",
        "elapsed_ms": 1480,
        "manuscript": {
            "name": entry["manuscript"]["name"],
            "paragraph_count": len(paragraphs),
        },
        "materials": [{"name": item["name"]} for item in entry["materials"]],
        "paragraphs": paragraphs,
        "issue_count": len(merged),
        "issues": merged,
        "check_round": 1,
        "new_issue_count": len(merged),
        "disclaimer": DISCLAIMER,
        "reviewed_return": None,
        "content_sha": content_sha(paragraphs),
        "degraded": False,
        "ai_error": None,
        "rule_count": r_idx,
        "ai_count": a_idx,
    }
    store.append_check(article_id, version, payload, 1)


def _write_signed_docx(store: ArticleStore, record: dict[str, Any], version: int) -> None:
    line = workflow.sign_line(record)
    doc = Document(store.manuscript_path(record["article_id"], version))
    if line:
        doc.add_paragraph(line)
    signed = store.signed_path(record["article_id"], version)
    tmp = signed.with_suffix(".tmp")
    doc.save(tmp)
    tmp.replace(signed)
    record["signers"] = {item["level_label"]: item["name"] for item in workflow.review_chain(record)}
    record["sign_line"] = line


def seed_demo_data(store: ArticleStore, lexicon_store: LexiconStore, *, archive_existing: bool = False) -> int:
    """灌入 6 篇脱敏演示稿件；archive_existing=True 时先归档旧稿并重置词库。"""
    with store.lock:
        if archive_existing:
            store.archive_all_articles()
            lexicon_store.reset()
        lexicon_entries = lexicon_store.enabled_entries()

        # ---------------------------------------------------------- 1. DRAFT（已检查，含丰富规则与 AI 命中）
        t1_create = _ts(hours_ago=2)
        t1_check = _ts(hours_ago=1.5)
        art1_paras = [
            "2026年12月5日（星期三）上午，本校2026年秋季学期开学典礼在主体育馆举行，共3200名新生及家长参加，其中本科新生1800名、研究生新生1600名。",
            "校领导莅临现场并致辞，勉励广大新生在新的起点上再接再励，锚定学术志向，夯实专业根基。",
            "典礼现场气氛热烈,师生反响良好。新生代表陈思远在发言中表示，将以饱满热情投入大学学习生活。",
            "本次开学典礼暨新生入学教育取得圆满成功，为新学期育人工作奠定了坚实基础。",
        ]
        rec1 = store.create(
            "开学典礼新闻稿.docx",
            build_docx_bytes(art1_paras),
            [],
            title="本校2026年秋季学期开学典礼暨新生入学教育举行",
            owner="WRITER",
            author_role="WRITER",
            author="林小舟",
            created_at=t1_create,
        )
        _save_seed_check(
            store,
            rec1["article_id"],
            1,
            lexicon_entries,
            [
                {
                    "paragraph_id": "P3",
                    "quote": "新生代表陈思远在发言中表示",
                    "category": "PERSON",
                    "title": "发言代表姓名与身份待核实",
                    "reason": "未附活动议程或发言名单，建议核对新生代表陈思远的姓名写法与身份信息。",
                    "evidence": [],
                    "suggestion": "核对活动议程确认代表姓名与专业年级。",
                    "replacement": None,
                },
                {
                    "paragraph_id": "P4",
                    "quote": "为新学期育人工作奠定了坚实基础",
                    "category": "SUPPORT",
                    "title": "结论性评价偏泛化",
                    "reason": "结尾评价缺少具体数据或后续安排支撑，可补充新生入学教育后续日程。",
                    "evidence": [],
                    "suggestion": "改为具体说明后续入学教育课程与时间安排。",
                    "replacement": None,
                },
            ],
            t1_check,
        )

        # ---------------------------------------------------------- 2. DRAFT（未检查，含真实参考材料）
        t2_create = _ts(days_ago=0.8)
        sample_ms = REAL_TESTDATA_DIR / "稿件_校园开放日.docx"
        sample_material_names = (
            "报名统计.docx",
            "签到汇总.docx",
            "活动通知.docx",
            "活动议程.docx",
            "采访转写.docx",
        )
        if sample_ms.is_file():
            ms_bytes = sample_ms.read_bytes()
            ms_name = sample_ms.name
            mat_pairs = [
                (name, (REAL_TESTDATA_DIR / name).read_bytes())
                for name in sample_material_names
                if (REAL_TESTDATA_DIR / name).is_file()
            ]
        else:
            ms_name = "稿件_校园开放日.docx"
            ms_bytes = build_docx_bytes([
                "6月28日上午，本校2026年“校园开放日”活动在南苑体育馆举行，共吸引约400名考生及家长走进校园。",
                "活动现场设置了政策咨询、教学平台探访与校园导览等环节，反响良好。",
            ])
            mat_pairs = []
        store.create(
            ms_name,
            ms_bytes,
            mat_pairs,
            title="本校2026年“校园开放日”活动报道",
            owner="WRITER",
            author_role="WRITER",
            author="林小舟",
            created_at=t2_create,
        )

        # ---------------------------------------------------------- 3. IN_REVIEW（沈佳 · 初审中，已检查）
        t3_create = _ts(days_ago=1.6)
        t3_check = _ts(days_ago=1.5)
        t3_submit = _ts(days_ago=1.4)
        art3_paras = [
            "12月6日下午，本校在知行楼报告厅举办“人工智能赋能教学创新”专题研讨会，来自各教学单位的85名骨干教师参会。",
            "教务处负责人周文博在主旨报告中指出，要围绕课程重构、智能助教与过程性评价三个维度推进课堂教学改革。",
            "交流环节中，三位一线教师结合典型课程案例，分享了生成式工具辅助教学设计的实践经验与风险防范措施。",
            "与会教师表示，本次研讨会主题鲜明、案例详实，为下一阶段智慧课程建设提供了清晰路径。",
        ]
        rec3 = store.create(
            "AI教学创新研讨会.docx",
            build_docx_bytes(art3_paras),
            [],
            title="本校举办人工智能赋能教学创新专题研讨会",
            owner="WRITER",
            author_role="WRITER",
            author="林小舟",
            created_at=t3_create,
        )
        _save_seed_check(
            store,
            rec3["article_id"],
            1,
            lexicon_entries,
            [
                {
                    "paragraph_id": "P1",
                    "quote": "来自各教学单位的85名骨干教师参会",
                    "category": "COUNT",
                    "title": "参会教师人数缺少签到材料",
                    "reason": "未附会议签到表，85 名参会人数需由审稿人结合会务统计核实。",
                    "evidence": [],
                    "suggestion": "核对教务处签到表确认参会总人数。",
                    "replacement": None,
                },
            ],
            t3_check,
        )
        rec3 = store.load(rec3["article_id"])
        workflow.transition(
            rec3,
            "WRITER",
            workflow.ActionRequest(action="SUBMIT", version=1, next_reviewer="沈佳", note="已完成自检，请初审把关"),
            t3_submit,
        )
        store.save_record(rec3)

        # ---------------------------------------------------------- 4. IN_REVIEW（顾言 · 复审中，含沈佳批注）
        t4_create = _ts(days_ago=2.8)
        t4_check = _ts(days_ago=2.7)
        t4_submit = _ts(days_ago=2.6)
        t4_comment = _ts(days_ago=2.3)
        t4_pass = _ts(days_ago=2.2)
        art4_paras = [
            "近日，在年度高校志愿服务评选活动中，本校青年志愿服务队凭借扎实的项目成效获评“年度优秀志愿服务团队”。",
            "过去一年，服务队累计组织社区助老、科普支教与大型赛会保障等志愿活动42场，服务时长突破6800小时。",
            "服务队负责人许嘉禾介绍，团队建立了规范的岗前培训与安全保障机制，确保每项志愿活动有序开展。",
            "下一步，本校将继续完善志愿服务长效激励机制，引导更多青年学生在社会实践中增长才干。",
        ]
        rec4 = store.create(
            "青年志愿服务队获评优秀团队.docx",
            build_docx_bytes(art4_paras),
            [],
            title="本校青年志愿服务队获评年度优秀志愿服务团队",
            owner="WRITER",
            author_role="WRITER",
            author="林小舟",
            created_at=t4_create,
        )
        _save_seed_check(
            store,
            rec4["article_id"],
            1,
            lexicon_entries,
            [
                {
                    "paragraph_id": "P2",
                    "quote": "服务时长突破6800小时",
                    "category": "COUNT",
                    "title": "累计服务时长需核对统计表",
                    "reason": "“6800小时”为关键统计数据，建议与团委年度志愿服务系统导出数据核对。",
                    "evidence": [],
                    "suggestion": "核对志愿服务平台年度汇总表确认精确时长。",
                    "replacement": None,
                },
            ],
            t4_check,
        )
        rec4 = store.load(rec4["article_id"])
        workflow.transition(
            rec4,
            "WRITER",
            workflow.ActionRequest(action="SUBMIT", version=1, next_reviewer="沈佳", note="请审核志愿服务新闻稿"),
            t4_submit,
        )
        workflow.transition(
            rec4,
            "REVIEW_L1",
            workflow.ActionRequest(
                action="COMMENT",
                version=1,
                paragraph_id="P2",
                quote="累计组织社区助老、科普支教与大型赛会保障等志愿活动42场",
                note="文字流畅，建议复审重点核对 42 场活动与 6800 小时数据口径。",
            ),
            t4_comment,
        )
        workflow.transition(
            rec4,
            "REVIEW_L1",
            workflow.ActionRequest(action="PASS", version=1, next_reviewer="顾言", note="初审通过，转指导老师复核口径"),
            t4_pass,
        )
        store.save_record(rec4)

        # ---------------------------------------------------------- 5. RETURNED（顾言退回，带定位退改意见）
        t5_create = _ts(days_ago=3.9)
        t5_check = _ts(days_ago=3.8)
        t5_submit = _ts(days_ago=3.7)
        t5_pass = _ts(days_ago=3.5)
        t5_return = _ts(days_ago=3.2)
        art5_paras = [
            "为切实做好冬季校园安全防范工作，维护师生生命财产安全，本校定于12月中旬开展冬季校园安全专项检查。",
            "本次检查重点涵盖学生宿舍用电安全、食堂燃气与食品卫生、消防通道畅通情况以及冬季防寒防冻设施排查。",
            "各单位须于12月15日前完成自查自纠并提交隐患台账，保卫处将联合后勤保障部门开展全覆盖抽查。",
            "对检查中发现的突出隐患，将实行销号管理并限期整改，确保校园运行安全平稳。",
        ]
        rec5 = store.create(
            "冬季校园安全专项检查通知.docx",
            build_docx_bytes(art5_paras),
            [],
            title="关于开展冬季校园安全专项检查工作的通知",
            owner="WRITER",
            author_role="WRITER",
            author="林小舟",
            created_at=t5_create,
        )
        _save_seed_check(
            store,
            rec5["article_id"],
            1,
            lexicon_entries,
            [
                {
                    "paragraph_id": "P3",
                    "quote": "各单位须于12月15日前完成自查自纠并提交隐患台账",
                    "category": "TIME",
                    "title": "请明确台账报送具体截止时段与接收渠道",
                    "reason": "通知类稿件建议写明具体报送时间点及联系部门。",
                    "evidence": [],
                    "suggestion": "补充具体报送时间（如 17:00 前）与报送邮箱或联系人。",
                    "replacement": None,
                },
            ],
            t5_check,
        )
        rec5 = store.load(rec5["article_id"])
        workflow.transition(
            rec5,
            "WRITER",
            workflow.ActionRequest(action="SUBMIT", version=1, next_reviewer="沈佳", note="冬季安全通知初稿送审"),
            t5_submit,
        )
        workflow.transition(
            rec5,
            "REVIEW_L1",
            workflow.ActionRequest(action="PASS", version=1, next_reviewer="顾言", note="格式规范，转复审确认排查范围"),
            t5_pass,
        )
        workflow.transition(
            rec5,
            "REVIEW_L2",
            workflow.ActionRequest(
                action="RETURN",
                version=1,
                paragraph_id="P3",
                quote="各单位须于12月15日前完成自查自纠并提交隐患台账",
                note="请补充隐患台账的统一报送入口与保卫处联系电话，同时明确重点防火场所责任人，修改后再重提。",
            ),
            t5_return,
        )
        store.save_record(rec5)

        # ---------------------------------------------------------- 6. SIGNED（沈佳 -> 顾言 -> 郑毅 终审签发）
        t6_create = _ts(days_ago=5.0)
        t6_check = _ts(days_ago=4.9)
        t6_submit = _ts(days_ago=4.8)
        t6_pass1 = _ts(days_ago=4.5)
        t6_pass2 = _ts(days_ago=4.3)
        t6_sign = _ts(days_ago=4.1)
        art6_paras = [
            "近日，全国大学生数学建模竞赛获奖名单正式公布，本校代表队发挥出色，共斩获全国一等奖2项、二等奖5项。",
            "备赛期间，指导教师团队围绕数学建模方法、编程实现与论文写作组织多轮专题集训，助力参赛学生稳步提升综合能力。",
            "一等奖获奖团队成员孙泽宇、吴语桐、郑浩然表示，连续72小时的协作攻关锻炼了团队分析与解决复杂工程问题的能力。",
            "近年来，本校持续深化以赛促学、以赛促教机制，为培养高素质创新型人才搭建了广阔实践平台。",
        ]
        rec6 = store.create(
            "数学建模竞赛喜获佳绩.docx",
            build_docx_bytes(art6_paras),
            [],
            title="本校学子在全国大学生数学建模竞赛中喜获佳绩",
            owner="WRITER",
            author_role="WRITER",
            author="林小舟",
            created_at=t6_create,
        )
        _save_seed_check(
            store,
            rec6["article_id"],
            1,
            lexicon_entries,
            [],
            t6_check,
        )
        rec6 = store.load(rec6["article_id"])
        workflow.transition(
            rec6,
            "WRITER",
            workflow.ActionRequest(action="SUBMIT", version=1, next_reviewer="沈佳", note="获奖信息已对照公示名单核对"),
            t6_submit,
        )
        workflow.transition(
            rec6,
            "REVIEW_L1",
            workflow.ActionRequest(action="PASS", version=1, next_reviewer="顾言", note="文字准确，转复审"),
            t6_pass1,
        )
        workflow.transition(
            rec6,
            "REVIEW_L2",
            workflow.ActionRequest(action="PASS", version=1, next_reviewer="郑毅", note="获奖等级与学生姓名已核对无误，呈负责人终审签发"),
            t6_pass2,
        )
        workflow.transition(
            rec6,
            "FINAL",
            workflow.ActionRequest(action="SIGN", version=1, note="同意签发"),
            t6_sign,
        )
        _write_signed_docx(store, rec6, 1)
        store.save_record(rec6)

    return 6
