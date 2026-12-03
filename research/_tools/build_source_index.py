# -*- coding: utf-8 -*-
"""Build research/source_index.xlsx from a hand-curated, verified source list.

The .xlsx is regenerated from this script so the index stays auditable: we never
hand-edit the binary workbook. Fields follow the task spec:
  资料名称 / 发布机构 / 发布时间 / 原始链接 / 资料类型 / 与APK关联 / 核验状态
"""
from openpyxl import Workbook
from openpyxl.styles import Font, Alignment, PatternFill, Border, Side
from openpyxl.utils import get_column_letter

HEADERS = ["编号", "资料名称", "发布机构", "发布时间", "原始链接", "资料类型",
           "与APK关联", "核验状态", "本地留存文件"]

ROWS = [
    ["CSU-00", "关于进一步落实学校网络平台宣传报道发布“三审”制的通知", "中南大学党委宣传部", "2023-03-07",
     "https://oa.csu.edu.cn/con/PDFPage?YWMC=ZNDX_ZHBG_GGTZ&JLNM=ECECF194E0154959A6A34154E0E6367A", "制度/政策",
     "★校级“三审”制直接依据（已取得 OA 原件 PDF 全文）：初审—复审—终审须由不同审核人员把关；三审人员姓名须明确标注在每篇文末；审核范围含“稿件内容所含信息是否客观、真实”“语言文字、图片、视频是否准确”“发布依据、版权归属、发布价值”“政治导向、是否涉密”；并援引《中南大学网络公众平台内容管理办法》（中大党宣字〔2021〕11号）",
     "已核验（OA 原件 PDF 全文 + 文本）", "original_sources/csu_OA_三审制通知_原件.pdf"],
    ["CSU-01", "中南大学人工智能学院网络公众平台信息发布审核制度", "中南大学人工智能学院（党委）", "2026-07-09",
     "https://ai.csu.edu.cn/info/1073/1344.htm", "制度/政策",
     "三审职责：一审须对内容真实性、准确性负责，核对数据、人名、地名；转载须核来源并注明出处——直接支撑本产品“证据核验”定位",
     "已核验（网页正文全文）", "approval_requirements/csu/csu_人工智能学院_网络公众平台信息发布审核制度.txt"],
    ["CSU-02", "《中南大学网络公众平台内容管理办法》", "中南大学党委宣传部", "2021 / 2024（两处文号）",
     "（未检索到公开全文）", "制度/政策",
     "校级层面“三审”制的正式上位依据。文号出现两处：OA 三审通知（2023-03-07）援引“中大党宣字〔2021〕11号”；人工智能学院制度（2026-07-09）援引“中大党宣字〔2024〕3号”——疑为 2024 年修订版。两份全文均未公开，只能间接引用，不得编造条款",
     "部分核验（文件存在已核验；全文未获取）", "（无全文）"],
    ["CSU-03", "中南大学土木工程学院网站建设及信息发布管理规定", "中南大学土木工程学院", "2022-11-29",
     "https://civil.csu.edu.cn/info/1096/6952.htm", "制度/政策",
     "确立“投稿人-新闻中心-党委”三审制度；文后明确附审批表，对应产品“分级送审+留痕”",
     "已核验（网页正文；3个附件未下载）", "approval_requirements/csu/csu_土木工程学院_网站建设及信息发布管理规定.txt"],
    ["CSU-04", "中南大学湘雅三医院新闻网发稿条例", "中南大学湘雅三医院（党委宣传部）", "（页面未标日期）",
     "https://www.xy3yy.com/fgtl/", "制度/政策",
     "★最贴合本产品：明确“所引数据、人名、地名等必须真实可靠”“引用数据须注明出处”“国内首例须权威认证”",
     "已核验（网页正文全文）", "approval_requirements/csu/csu_湘雅三医院_发稿条例.txt"],
    ["CSU-05", "中南大学新闻网发稿条例", "中南大学新闻网（党委宣传部）", "（未确认）",
     "https://news.csu.edu.cn/info/1003/78316.htm", "制度/政策",
     "新闻网级发稿规则。已用真实浏览器（agent-browser/Chrome）实测：正文页为 JS 单页，且站点「在线投稿」入口会 302 跳转至校内统一身份认证（ca.csu.edu.cn/authserver/login）——正文需校内账号，公开渠道确认无法获取",
     "未获取（正文需校内统一身份认证）", "approval_requirements/csu/csu_新闻网发稿条例_GSSR.html"],
    ["CSU-06", "中南大学后勤保障部新闻稿发布审批表", "中南大学后勤保障部", "（未标日期）",
     "（校内表单，经公开渠道获得）", "表单/流程",
     "★审查要素明确列“内容的真实性、准确性”，且区分信息来源“本单位制定/转载”——佐证“信息需可核验、可溯源”",
     "已核验（.doc 转 txt）", "approval_requirements/csu/csu_信息发布审批表.doc.txt"],
    ["CSU-07", "校外新闻媒体采访审批表", "中南大学党委宣传部（新闻中心）", "（未标日期）",
     "https://xcb.csu.edu.cn/info/1239/1328.htm", "表单/流程",
     "字段含申请单位/采访事由/采访媒体/记者姓名/证件号/发布渠道/采访内容/受访部门——体现对外发布须逐项留痕",
     "已核验（.doc 转 txt）", "approval_requirements/csu/attachment_校外新闻媒体采访审批表-党委宣传部（新闻中心）_14968104.doc.txt"],
    ["CSU-08", "校园室外宣传品展示申报表", "中南大学党委宣传部（新闻中心）", "（未标日期）",
     "https://xcb.csu.edu.cn/", "表单/流程",
     "宣传品（条幅、展板）发布须申报——对应“新闻图片/宣传成果”类审核要求",
     "已核验（.doc 转 txt）", "approval_requirements/csu/attachment_校园室外宣传品展示申报表-党委宣传部（新闻中心）_4809004.doc.txt"],
    ["CSU-09", "全校各类哲学社会科学类报告会、讲座、研讨会、论坛审批表", "中南大学党委", "（未标日期）",
     "https://xcb.csu.edu.cn/", "表单/流程",
     "学术活动类信息的事前审批——说明不同内容类型走不同审批口径",
     "已核验（.docx）", "approval_requirements/csu/attachment_全校各类哲学社会科学类报告会、讲座、研讨会、论坛审批表-党委_16600218.docx"],
    ["CSU-10", "二级单位宣传工作人员变更报告表", "中南大学党委宣传部（新闻中心）", "（未标日期）",
     "https://xcb.csu.edu.cn/", "表单/流程",
     "宣传员/审核人身份须备案——对应产品“审核人身份与权限”设计",
     "已核验（.docx）", "approval_requirements/csu/attachment_二级单位宣传工作人员变更报告表-党委宣传部（新闻中心）_14943573.docx"],
    ["CSU-11", "中南大学党委宣传部（新闻中心）首页/资料下载", "中南大学党委宣传部（新闻中心）", "（持续更新）",
     "https://xcb.csu.edu.cn/", "门户",
     "集中列出 6 类审批表下载入口，是“学校有正式审批流程”的公开证据",
     "已核验（网页）", "approval_requirements/csu/csu_党委宣传部首页.txt"],
    ["CSU-12", "中南大学信息公开目录（信息公开网）", "中南大学", "（持续更新）",
     "https://xxgk.csu.edu.cn/", "门户",
     "校级信息公开渠道，含本科教学基本信息等统计口径来源",
     "已核验（网页）", "approval_requirements/csu/csu_信息公开目录.txt"],

    # ---- 其他高校公开制度（横比用，不能当作本校制度） ----
    ["OU-01", "鞍山师范学院新闻稿件发布“三审三校”制度（试行）", "鞍山师范学院党委宣传部", "（未标日期）",
     "（PDF 原件）", "制度/政策",
     "★初审明确要求“确需定性或定量的表述或数据是否对应、是否准确”“图片与人物、内容、事件进程是否对应”；含《媒体信息发布审核表》",
     "已核验（PDF 全文）", "approval_requirements/other_universities/asnc_鞍山师范学院_三审三校制度.pdf"],
    ["OU-02", "大连理工大学新闻报道管理办法", "大连理工大学", "（未标日期）",
     "（PDF 原件）", "制度/政策", "新闻报道管理流程与责任划分的横比样本", "已核验（PDF 全文）",
     "approval_requirements/other_universities/dlut_大连理工_新闻报道管理办法.pdf"],
    ["OU-03", "福州大学媒体信息发布“三审三校”制度（试行）", "福州大学", "2025-07-08",
     "https://iamc.fzu.edu.cn/info/1125/5464.htm", "制度/政策",
     "★“不得发布未经核实的信息，不得直接使用未经核实的网络信息/自由来稿”；初审须审“真实性、准确性、原创性”；三审任何两环节不得同一人",
     "已核验（网页正文）", "approval_requirements/other_universities/fzu_媒体信息发布三审三校制度.html.txt"],
    ["OU-04", "武汉大学国家网络安全学院宣传工作管理办法", "武汉大学国家网络安全学院", "（未标日期）",
     "https://cse.whu.edu.cn/info/2611/38821.htm", "制度/政策",
     "分级分类审核（通知类/一般新闻稿/重要新闻稿），内容要求“及时准确、客观真实”",
     "已核验（网页正文）", "approval_requirements/other_universities/whu_国家网络安全学院_宣传工作管理办法.html.txt"],
    ["OU-05", "武汉大学新闻网投稿须知", "武汉大学新闻网", "（未标日期）",
     "https://news.whu.edu.cn/info/1010/30672.htm", "制度/政策", "投稿与发布口径的横比样本", "已核验（网页正文）",
     "approval_requirements/other_universities/whu_新闻网_投稿须知.html.txt"],
    ["OU-06", "华中科技大学关于规范新闻报道管理的通知", "华中科技大学党委宣传部", "（未标日期）",
     "https://xcb.hust.edu.cn/info/1020/2812.htm", "制度/政策",
     "校外媒体记者来校采访须持介绍信至党委宣传部——对应“采访/对外发布须留痕”",
     "已核验（网页正文）", "approval_requirements/other_universities/hust_华中科大_新闻报道规范管理通知.txt"],
    ["OU-07", "信息发布“三审三校”管理办法", "湖南信息职业技术学院党委宣传部", "（未标日期）",
     "https://www.hciit.edu.cn/dwxcb/info/1004/2387.htm", "制度/政策",
     "较完整的三审三校流程与违禁信息清单样本", "已核验（网页正文）",
     "approval_requirements/other_universities/hciit_信息发布三审三校管理办法.html.txt"],
    ["OU-08", "关于落实新闻稿件“三审三校”的通知", "湖南师范大学地理科学学院", "（未标日期）",
     "https://dlkx.hunnu.edu.cn/info/1023/6147.htm", "制度/政策",
     "要求稿件标注发布人/供稿人/一审人/责任编辑/审核人全名——对应“三审署名”功能",
     "已核验（网页正文）", "approval_requirements/other_universities/hunnu_地理科学学院_三审三校通知.html.txt"],
    ["OU-09", "新闻宣传“三审三校”实施办法", "山东财经大学", "（未标日期）",
     "（网页）", "制度/政策", "横比样本", "已核验（网页正文）",
     "approval_requirements/other_universities/sdufe_山东财大_三审三校办法.txt"],
    ["OU-10", "宣传思想工作相关制度", "四川外国语大学", "（未标日期）",
     "（网页）", "制度/政策", "横比样本", "已核验（网页正文）",
     "approval_requirements/other_universities/sisu_川外_宣传制度.txt"],
    ["OU-11", "新闻宣传“三审三校”工作办法", "长江大学", "（未标日期）",
     "（网页）", "制度/政策", "横比样本", "已核验（网页正文）",
     "approval_requirements/other_universities/yangtzeu_长江大学_三审三校办法.txt"],

    # ---- 真实新闻稿件（中南大学土木工程学院，静态可访问） ----
    ["NEWS-01", "祝贺！土木工程学院余志武教授当选中国工程院院士！", "中南大学土木工程学院", "2025-11-21",
     "https://civil.csu.edu.cn/info/1002/11676.htm", "新闻稿",
     "真实稿件样本：含“71位院士”等可核验数字与人名/职务，用于演示人物与数字核验",
     "已核验（网页正文）", "news_articles/csu_civil_1002_11676.html.txt"],
    ["NEWS-02", "国家科学技术奖+1：何旭辉教授团队获国家科技进步二等奖", "中南大学土木工程学院", "2026-07-08",
     "https://civil.csu.edu.cn/info/1002/12684.htm", "新闻稿",
     "真实稿件样本：含“258个项目、11名专家”等奖项数字，用于数字核验",
     "已核验（网页正文）", "news_articles/csu_civil_1002_12684.html.txt"],
    ["NEWS-03", "土木工程学院召开“十五五”发展规划专家论证研讨会", "中南大学土木工程学院", "2026-06-10",
     "https://civil.csu.edu.cn/info/1002/12868.htm", "新闻稿",
     "★含“90余名代表参会”等人数表述——正是本产品要核验的“到场人数”类事实",
     "已核验（网页正文）", "news_articles/csu_civil_1002_12868.html.txt"],
    ["NEWS-04", "长沙市成果转化专班到访土木工程学院", "中南大学土木工程学院", "2026-11-27",
     "https://civil.csu.edu.cn/info/1002/12950.htm", "新闻稿",
     "★含大量人名+职务（李丽刚/何锋/魏凌浩/雷明锋等）——适合演示“人物职务核验”",
     "已核验（网页正文）", "news_articles/csu_civil_1002_12950.html.txt"],
    ["NEWS-05", "土木工程学院荣获“和谐杯”师生羽毛球团体赛亚军", "中南大学土木工程学院", "2026-11-30",
     "https://civil.csu.edu.cn/info/1002/12951.htm", "新闻稿",
     "★含“32支参赛队伍”等数字——适合演示“数字/名次核验”",
     "已核验（网页正文）", "news_articles/csu_civil_1002_12951.html.txt"],
    ["NEWS-06", "民族学生午餐会", "中南大学土木工程学院", "2026-11-30",
     "https://civil.csu.edu.cn/info/1002/12952.htm", "新闻稿",
     "含人物发言与人名，适合演示引语/人物核验", "已核验（网页正文）",
     "news_articles/csu_civil_1002_12952.html.txt"],
    ["NEWS-07", "招聘公告", "中南大学土木工程学院", "（未确认）",
     "https://civil.csu.edu.cn/info/1004/12487.htm", "公告",
     "公告类材料，说明“不同内容类型走不同审核口径”", "已核验（网页正文）",
     "news_articles/csu_civil_1004_12487.html.txt"],
    ["NEWS-08", "学术讲座通知", "中南大学土木工程学院", "（未确认）",
     "https://civil.csu.edu.cn/info/1005/12672.htm", "通知",
     "通知类材料，可作为“活动通知”参考材料的样本", "已核验（网页正文）",
     "news_articles/csu_civil_1005_12672.html.txt"],

    # ---- 统计数据 / 报告 ----
    ["STAT-01", "数据中南（全日制在校学生情况）", "中南大学", "数据来自《2025学年教育事业综合统计调查表》",
     "https://www.csu.edu.cn/zjzn/sjzn.htm", "统计数据",
     "★权威口径：全日制在校生合计 65280 人（本科 36360 / 硕士 16957 / 博士 9798 / 国际 2016 / 预科 149），在职教职工 5933 人",
     "已核验（官网页面）", "statistical_reports/csu_数据中南.txt"],
    ["STAT-02", "2023年本科生人数", "中南大学信息公开网", "2023",
     "https://xxgk.csu.edu.cn/info/1102/4981.htm", "统计数据",
     "全日制在校本科生 35385 人（不含 2023 级预科 147 人）——说明数据需以官方统计为准",
     "已核验（官网页面）", "statistical_reports/csu_2023年本科生人数.txt"],
    ["STAT-03", "中南大学全日制在校学生情况（招生在线）", "中南大学本科生招生在线", "（未标日期）",
     "（官网页面）", "统计数据", "招生口径在校生数据，交叉核对用", "已核验（官网页面）",
     "statistical_reports/csu_全日制在校学生情况.txt"],
    ["STAT-04", "2024年全国教育事业发展统计公报", "中华人民共和国教育部", "2025-06-11",
     "https://www.moe.gov.cn/jyb_sjzl/sjzl_fztjgb/202506/t20250611_1193760.html", "统计数据",
     "国家级口径：全国高等教育在学总规模 4846.00 万人、毛入学率 60.80%、普通本科在校生 2085.91 万人——宏观背景，不代表本校",
     "已核验（教育部官网）", "statistical_reports/moe_2024年全国教育事业发展统计公报.html.txt"],
]


def main():
    wb = Workbook()
    ws = wb.active
    ws.title = "source_index"

    head_fill = PatternFill("solid", fgColor="1F3864")
    head_font = Font(color="FFFFFF", bold=True, size=11)
    thin = Side(style="thin", color="BFBFBF")
    border = Border(left=thin, right=thin, top=thin, bottom=thin)

    ws.append(HEADERS)
    for c in range(1, len(HEADERS) + 1):
        cell = ws.cell(row=1, column=c)
        cell.fill = head_fill
        cell.font = head_font
        cell.alignment = Alignment(horizontal="center", vertical="center", wrap_text=True)
        cell.border = border

    for row in ROWS:
        ws.append(row)

    widths = [9, 42, 26, 20, 52, 11, 60, 26, 52]
    for i, w in enumerate(widths, start=1):
        ws.column_dimensions[get_column_letter(i)].width = w

    for r in range(2, ws.max_row + 1):
        for c in range(1, len(HEADERS) + 1):
            ws.cell(row=r, column=c).alignment = Alignment(vertical="top", wrap_text=True)
            ws.cell(row=r, column=c).border = border

    ws.freeze_panes = "A2"
    ws.auto_filter.ref = f"A1:{get_column_letter(len(HEADERS))}{ws.max_row}"

    out = r"D:\dev\projects\csu_softcom\Manuscript-Review-Workbench\research\source_index.xlsx"
    wb.save(out)
    print("WROTE " + out)
    print("rows(data)=" + str(ws.max_row - 1))


if __name__ == "__main__":
    main()
