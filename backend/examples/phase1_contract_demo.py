"""Phase 1 演示：核验契约 + 引用真实性校验（离线可跑，不联网、不需要 API Key）。

运行：python backend/examples/phase1_contract_demo.py

它用「假模型」演示两件事：
  情形 A：模型返回一条编造的证据（材料里根本没有这句话）-> 程序必须拦下它；
  情形 B：模型返回 5 条真实发现 -> 看它们被归一成 Android 端真正拿到的结构化条目。

这里的 paragraphs / materials 手写死，只是为了演示；真实流程里它们由
ai_review.read_docx_paragraphs / read_docx_material 从 Word 里读出来。
"""

import json
import sys
from pathlib import Path
from types import SimpleNamespace

BACKEND_ROOT = Path(__file__).resolve().parents[1]
if str(BACKEND_ROOT) not in sys.path:
    sys.path.insert(0, str(BACKEND_ROOT))

from ai import verification  # noqa: E402
from ai.ai_review import check_manuscript  # noqa: E402


class FakeClient:
    """顶替 OpenAI 客户端：把我们准备好的 JSON 当成模型的回复交回去。"""

    def __init__(self, content: str, finish_reason: str = "stop") -> None:
        self._content = content
        self._finish_reason = finish_reason
        self.chat = SimpleNamespace(completions=SimpleNamespace(create=self._create))

    def _create(self, **kwargs):
        message = SimpleNamespace(content=self._content)
        choice = SimpleNamespace(message=message, finish_reason=self._finish_reason)
        return SimpleNamespace(choices=[choice])


# ----------------------------------------------------------------- 输入数据

# 新闻稿正文，段落编号 P1..P6（对应 Android 里看到的段落）。
PARAGRAPHS = {
    "P1": "校园开放日圆满举行",
    "P2": "11月20日，本校校园开放日在中心广场举行。",
    "P3": "本次校园开放日共有200人到场。",
    "P4": "活动由学生工作部张伟老师主持。",
    "P5": "“让每一位来访的家长都能感受到学校的温度。”负责接待的李娜同学说。",
    "P6": "本次开放日是学校招生宣传工作中最成功的一次活动。",
}

# 上传的参考材料：键是文件名（证据里的 source 必须正好是这个键）。
MATERIALS = {
    "活动通知.docx": "活动时间：11月21日 9:00-16:00\n地点：中心广场\n主办：学生工作部\n联系人：张伟",
    "报名统计.docx": "项目 | 人数\n线上报名 | 186\n现场报名 | 25\n合计 | 211",
    "签到汇总.docx": "签到人数（实际到场）：126人\n其中家长 68 人，学生 58 人",
    "采访转写.docx": "李娜：如果天气好、路线指引清楚的话，家长应该能感受到学校的温度。",
}


# ----------------------------------------------------------------- 情形 A

FABRICATED = {
    "issues": [
        {
            "paragraph_id": "P3",
            "quote": "共有200人到场",
            "category": "COUNT",
            "title": "到场人数与签到表不符",
            "reason": "签到表显示实际到场 126 人。",
            # 这句「签到人数：200人」在签到汇总.docx 里根本不存在 —— 模型编的。
            "evidence": [
                {"source": "签到汇总.docx", "quote": "签到人数：200人", "relation": "conflicts"}
            ],
            "suggestion": "请核对签到表后修改人数。",
        }
    ]
}


# ----------------------------------------------------------------- 情形 B

FIVE_FINDINGS = {
    "issues": [
        {
            "paragraph_id": "P3",
            "quote": "共有200人到场",
            "category": "COUNT",
            "title": "到场人数与签到表不符",
            "reason": "稿件称 200 人到场，签到表记录实际到场 126 人，报名合计 211 人。",
            "evidence": [
                {"source": "签到汇总.docx", "quote": "签到人数（实际到场）：126人", "relation": "conflicts"},
                {"source": "报名统计.docx", "quote": "合计 | 211", "relation": "conflicts"},
            ],
            "suggestion": "按签到表改为 126 人，并说明口径为「实际到场」。",
        },
        {
            "paragraph_id": "P2",
            "quote": "11月20日",
            "category": "TIME",
            "title": "活动日期与通知不符",
            "reason": "稿件写 11 月 20 日，活动通知写的是 11 月 21 日。",
            "evidence": [
                {"source": "活动通知.docx", "quote": "活动时间：11月21日 9:00-16:00", "relation": "conflicts"}
            ],
            "suggestion": "与活动通知核对后统一日期。",
        },
        {
            "paragraph_id": "P4",
            "quote": "张伟老师主持",
            "category": "PERSON",
            "title": "主持人表述缺依据",
            "reason": "材料里张伟只出现在活动通知的「联系人」，没有材料说他是主持人。",
            "evidence": [
                {"source": "活动通知.docx", "quote": "联系人：张伟", "relation": "unknown"}
            ],
            "suggestion": "请补充主持环节的议程材料，否则改为「联系人」等有据可依的表述。",
        },
        {
            "paragraph_id": "P5",
            "quote": "让每一位来访的家长都能感受到学校的温度。",
            "category": "QUOTE",
            "title": "引语删掉了限定条件",
            "reason": "原话带「如果天气好、路线指引清楚的话」这个前提，稿件把前提删掉了。",
            "evidence": [
                {
                    "source": "采访转写.docx",
                    "quote": "如果天气好、路线指引清楚的话，家长应该能感受到学校的温度。",
                    "relation": "conflicts",
                }
            ],
            "suggestion": "恢复原话的限定条件，或改为间接引语并说明是期望。",
        },
        {
            "paragraph_id": "P6",
            "quote": "最成功的一次活动",
            "category": "SUPPORT",
            "title": "结论性表述无材料支撑",
            "reason": "没有任何上传材料支持「最成功」这一判断。",
            "evidence": [],  # 只有 SUPPORT 这一类允许空证据
            "suggestion": "删除主观评价，或补上可核对的依据（如满意度调查）。",
        },
    ]
}


def banner(text: str) -> None:
    print("\n" + "=" * 68)
    print(text)
    print("=" * 68)


def main() -> None:
    try:  # Windows 控制台默认不是 UTF-8，这里强行切一下，避免中文乱码
        sys.stdout.reconfigure(encoding="utf-8")
    except Exception:
        pass

    banner("情形 A：模型虚构证据 —— 程序应当拦下")
    try:
        check_manuscript(FakeClient(json.dumps(FABRICATED, ensure_ascii=False)), PARAGRAPHS, MATERIALS)
        print("!! 没拦住，这是 bug")
    except ValueError as exc:
        print("已拦截，接口会返回 502 并把原因带给前端：")
        print("   " + str(exc))

    banner("情形 B：5 条真实发现 —— 归一成 Android 拿到的结构化条目")
    raw = check_manuscript(
        FakeClient(json.dumps(FIVE_FINDINGS, ensure_ascii=False)), PARAGRAPHS, MATERIALS
    )
    issues = verification.normalize_issues(raw["issues"], PARAGRAPHS)

    print(f"issue_count = {len(issues)}\n")
    header = f"{'ID':<4}{'类型':<14}{'核验状态':<16}{'风险':<8}{'需人工':<8}定位"
    print(header)
    print("-" * len(header) + "-" * 12)
    for item in issues:
        where = f"{item['paragraph_id']} [{item['char_start']},{item['char_end']})"
        print(
            f"{item['issue_id']:<4}{item['category_label']:<14}{item['status_label']:<16}"
            f"{item['severity']:<8}{str(item['needs_human']):<8}{where}"
        )

    print("\n其中一条的完整结构（就是 Android 端收到的 JSON）：")
    print(json.dumps(issues[0], ensure_ascii=False, indent=2))

    banner("说明")
    print("status / severity / needs_human 全部由 verification.py 按证据关系算出，")
    print("模型只提供 quote + evidence + relation，无法自己决定结论或风险等级。")


if __name__ == "__main__":
    main()
