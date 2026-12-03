"""用真实高校新闻网稿件的结构，造一套可核验的测试数据。

数据来源：公开的高校新闻网"校园开放日"报道（结构、措辞、信息密度都取自真实稿件）。
已按项目匿名要求处理：院校名统一写成"本校"，人名全部虚构，不出现任何真实院校/院系/班级。

故意留出的、可被材料查出来的错误（见文件末尾 TEST_CASES 注释）：
  1. 到场人数  -> 稿件"近400名" vs 签到表实际 286 人
  2. 活动日期  -> 稿件 6月28日 vs 活动通知 6月27日
  3. 主持人    -> 稿件"副校长秦远舟主持" vs 议程"主持人：招生就业处处长 陆明"
  4. 引语      -> 稿件删掉了家长原话里的限定条件
  5. 结论句    -> "历年最成功"没有任何材料支撑

运行：python backend/examples/make_real_testdata.py
产物：backend/examples/real_testdata/*.docx
"""

import sys
from pathlib import Path

from docx import Document

OUT_DIR = Path(__file__).with_name("real_testdata")

# 稿件正文：段落顺序即 P1..Pn
MANUSCRIPT = [
    "我校2026年“校园开放日”活动圆满举行",
    "6月28日上午，我校2026年“校园开放日”活动在南苑体育馆举行，吸引了省内外的近400名考生及家长走进校园。",
    "校党委副书记、校长周静出席活动并致辞，党委委员、副校长秦远舟主持开幕式。",
    "上午，求实楼音乐厅内座无虚席。周静重点介绍了学校近年来的办学亮点：拥有国家级一流专业2个、国家级一流课程8门，并与企业共建特色班。",
    "随后，招生就业处副处长陆明详细解读了2026年学校招生政策。",
    "在志愿者带领下，考生及家长探访了AI实训室、虚拟演播厅等前沿教学平台，并参观了宿舍、食堂等生活配套。",
    "“实地走一圈，心里的大石头落地了！”一位来自省内的家长点赞道。",
    "据悉，本次开放日是我校历年最成功的一次招生宣传活动。",
]


def _table(doc: Document, header: list[str], rows: list[list[str]]) -> None:
    table = doc.add_table(rows=1, cols=len(header))
    for cell, text in zip(table.rows[0].cells, header):
        cell.text = text
    for row in rows:
        cells = table.add_row().cells
        for cell, text in zip(cells, row):
            cell.text = text


def _write(name: str, paragraphs: list[str], table: tuple | None = None) -> None:
    doc = Document()
    for text in paragraphs:
        doc.add_paragraph(text)
    if table:
        _table(doc, table[0], table[1])
    doc.save(OUT_DIR / name)


def main() -> None:
    OUT_DIR.mkdir(exist_ok=True)

    # 新闻稿本身
    _write("稿件_校园开放日.docx", MANUSCRIPT)

    # 参考材料 1：活动通知（时间/地点/主持人与稿件存在出入）
    _write(
        "活动通知.docx",
        [
            "2026年校园开放日 活动通知",
            "活动时间：6月27日 9:00-16:00",
            "活动地点：南苑体育馆",
            "主办单位：招生就业处",
            "主持人：招生就业处处长 陆明",
            "参加人员：考生及家长",
        ],
    )

    # 参考材料 2：报名统计（表格，保留表头）
    _write(
        "报名统计.docx",
        ["报名渠道统计（截至活动前一天）"],
        table=(
            ["报名渠道", "报名人数"],
            [["线上报名", "246"], ["现场报名", "58"], ["合计", "304"]],
        ),
    )

    # 参考材料 3：签到表（实际到场，表格）
    _write(
        "签到汇总.docx",
        ["签到统计（按实际到场计）"],
        table=(
            ["类别", "签到人数"],
            [["考生", "142"], ["家长", "144"], ["合计", "286"]],
        ),
    )

    # 参考材料 4：采访转写（原话带限定条件，稿件把限定条件删了）
    _write(
        "采访转写.docx",
        [
            "采访对象：现场家长（省内）",
            "原话：如果指引能再清楚一点、天气再凉快些，走一圈下来心里的大石头就落地了。",
        ],
    )

    # 参考材料 5：活动议程（主持人字段与稿件冲突）
    _write(
        "活动议程.docx",
        [
            "2026年校园开放日议程",
            "1. 开幕式   主持人：招生就业处处长 陆明",
            "2. 领导致辞 致辞人：校长 周静",
            "3. 招生政策解读 主讲：招生就业处处长 陆明",
            "4. 专题讲座 主讲：外聘专家",
            "5. 校园参观 带队：志愿者",
        ],
    )

    print(f"已生成测试数据：{OUT_DIR}")
    for path in sorted(OUT_DIR.glob("*.docx")):
        print(f"  {path.name}  ({path.stat().st_size} bytes)")


if __name__ == "__main__":
    sys.exit(main())
