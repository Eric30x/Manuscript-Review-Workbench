"""核验状态契约：把「模型给出的证据关系」确定性地归一到六种核验状态。

全项目只在这一处定义状态口径，后端返回、前端展示都读这里。

状态分两类：

    机器判定（后端自动算出来）          人工判定（审核人在工作台操作）
    ─────────────────────────────     ─────────────────────────────
    SUPPORTED         已有证据支持       HUMAN_CONFIRMED   人工已确认
    CONFLICT          存在证据冲突       HUMAN_IGNORED     人工已忽略
    MISSING_EVIDENCE  缺乏证据
    NEEDS_HUMAN       待人工核实

为什么状态由程序算，而不是让模型自己报一个「把握 87%」？
1. 模型给的 confidence 没有经过数据校准，不是真实概率，不能当结论用；
2. 规则写在代码里，可读、可测、可复现——同一条批注每次算出来的状态都一样；
3. 模型职责收窄成「找到证据 + 判断每条证据是支持还是冲突」，这正是它擅长的，
   而且每条引用还能逐字回材料里校验（见 ai_review.check_manuscript）。
即使模型把关系判错，也仍然必须人工复核，不会自动放行。
"""

from __future__ import annotations

# 六种核验状态：键是机器可读的状态码，值是给审核人看的中文标签。
STATUS_LABELS: dict[str, str] = {
    "SUPPORTED": "已有证据支持",
    "CONFLICT": "存在证据冲突",
    "MISSING_EVIDENCE": "缺乏证据",
    "NEEDS_HUMAN": "待人工核实",
    "HUMAN_CONFIRMED": "人工已确认",
    "HUMAN_IGNORED": "人工已忽略",
}

# 机器能自己定的四种；带 HUMAN_ 前缀的两种只能由人工写入，AI 不得返回。
AI_STATUSES: tuple[str, ...] = ("SUPPORTED", "CONFLICT", "MISSING_EVIDENCE", "NEEDS_HUMAN")

# 核验类型：对应产品要求里列的六类核验，外加一个兜底 OTHER。
CATEGORY_LABELS: dict[str, str] = {
    "COUNT": "人数统计口径",
    "TIME": "时间核验",
    "LOCATION": "地点核验",
    "PERSON": "人物职务核验",
    "QUOTE": "引语核验",
    "SUPPORT": "事实支撑",
    "OTHER": "其它",
    # 规则引擎与 AI 通读扩展类别（v2）
    "TYPO": "错别字与语病",
    "SENSITIVE": "错敏与禁用表述",
    "WORDING": "规范表述",
    "ANONYMIZE": "匿名化提示",
    "PUNCT": "标点与格式",
    "STRUCTURE": "结构与导向",
    # main（Eric30x · 5f95220）那套「四类事实核验」的旧口径，作为别名一并收下：
    # 老客户端 / 历史核验结果走同一条链路，照样落到下面的 L2 / L3 与配色，
    # 不会因为分类叫法不同就报错或者掉进「其它」。标签沿用旧口径的提法。
    "TIME_PLACE": "时间地点待核实",
    "ENTITY": "姓名职务或单位待核实",
    "UNSUPPORTED": "缺少材料依据",
}
DEFAULT_CATEGORY = "OTHER"

# main 那套四类口径的分类名。它们的标签本身就是完整提法（「缺少材料依据」
# 不该再补成「缺少材料依据待核实」），生成默认标题时不能再追加后缀。
LEGACY_ALIASES: tuple[str, ...] = ("TIME_PLACE", "ENTITY", "UNSUPPORTED")

# 核验类型 -> Android 端既有的级别 / 种类，沿用原有 UI 配色，不新增枚举。
# 事实类核验落在 L2 一致性，缺少材料支撑的结论落在 L3 判断层。
CATEGORY_KIND: dict[str, tuple[str, str]] = {
    "COUNT": ("CONSISTENCY", "L2"),
    "TIME": ("CONSISTENCY", "L2"),
    "LOCATION": ("CONSISTENCY", "L2"),
    "PERSON": ("CONSISTENCY", "L2"),
    "QUOTE": ("CONSISTENCY", "L2"),
    "SUPPORT": ("FACT_SUPPORT", "L3"),
    "OTHER": ("CONSISTENCY", "L2"),
    # 规则引擎与 AI 通读扩展类别（v2）
    "TYPO": ("TEXT_RULE", "L1"),
    "SENSITIVE": ("SENSITIVE", "L3"),
    "WORDING": ("WORDING", "L1"),
    "ANONYMIZE": ("ANONYMIZE", "L3"),
    "PUNCT": ("PUNCT", "L1"),
    "STRUCTURE": ("STRUCTURE", "L3"),
    # 四类旧口径的别名：时间地点 / 姓名单位属于一致性核对，缺少材料依据属于事实支撑。
    "TIME_PLACE": ("CONSISTENCY", "L2"),
    "ENTITY": ("CONSISTENCY", "L2"),
    "UNSUPPORTED": ("FACT_SUPPORT", "L3"),
}

# 风险等级由状态推出来，不让模型随口给：事实冲突是要改稿的硬伤，风险最高。
SEVERITY_BY_STATUS: dict[str, str] = {
    "SUPPORTED": "INFO",
    "CONFLICT": "HIGH",
    "MISSING_EVIDENCE": "MEDIUM",
    "NEEDS_HUMAN": "MEDIUM",
    "HUMAN_CONFIRMED": "HIGH",
    "HUMAN_IGNORED": "INFO",
}

# 风险等级 -> 严重程度。规则引擎的发现没有"证据关系"可言，直接按风险给严重度，
# 不再借道 status（否则 HIGH 会被硬编码成 CONFLICT，错别字也变成"存在证据冲突"）。
SEVERITY_BY_RISK: dict[str, str] = {
    "HIGH": "HIGH",
    "MEDIUM": "MEDIUM",
    "LOW": "INFO",
}

RELATION_SUPPORTS = "supports"
RELATION_CONFLICTS = "conflicts"
RELATION_UNKNOWN = "unknown"


def normalize_category(raw: object) -> str:
    """把模型给的核验类型收进白名单，认不出的一律归 OTHER，不抛异常。"""
    if isinstance(raw, str):
        key = raw.strip().upper()
        if key in CATEGORY_LABELS:
            return key
    return DEFAULT_CATEGORY


def normalize_relation(raw: object) -> str:
    """证据与稿件陈述的关系。缺省 / 认不出 = unknown，也就是「说不清，交给人」。"""
    if isinstance(raw, str):
        key = raw.strip().lower()
        if key in (RELATION_SUPPORTS, RELATION_CONFLICTS):
            return key
    return RELATION_UNKNOWN


def derive_status(evidence: list[dict]) -> str:
    """只看证据关系就能定的状态，全在这里定死。

    - 一条证据都没有          -> 缺乏证据
    - 只要有任意一条冲突      -> 存在证据冲突
    - 全部证据都支持          -> 已有证据支持
    - 其余（有材料但说不清）  -> 待人工核实
    """
    if not evidence:
        return "MISSING_EVIDENCE"
    relations = [item.get("relation") for item in evidence if isinstance(item, dict)]
    if RELATION_CONFLICTS in relations:
        return "CONFLICT"
    if relations and all(rel == RELATION_SUPPORTS for rel in relations):
        return "SUPPORTED"
    return "NEEDS_HUMAN"


def derive_risk(status: str) -> str:
    """按核验状态映射为统一的三档风险等级：HIGH / MEDIUM / LOW。"""
    if status == "CONFLICT":
        return "HIGH"
    if status == "SUPPORTED":
        return "LOW"
    return "MEDIUM"


def default_title(category: str) -> str:
    """模型没给问题标题时的兜底文案，例如 COUNT -> 「人数统计口径待核实」。

    四类旧口径的别名标签本身就是完整提法，不能重复追加「待核实」。
    """
    label = CATEGORY_LABELS.get(category, CATEGORY_LABELS[DEFAULT_CATEGORY])
    if category in LEGACY_ALIASES or label.endswith("待核实"):
        return label
    return f"{label}待核实"


def normalize_issue(issue: dict, *, index: int, paragraph_text: str) -> dict:
    """把一条原始批注补全成前端要的结构化审校条目。

    只做「补字段 + 算状态 + 定位字符下标」，不改动模型给的原话和理由。
    quote 一定能在这段正文里找到（check_manuscript 已经校验过），
    所以这里算出的 char_start / char_end 就是它在正文里的真实位置。
    """
    category = normalize_category(issue.get("category"))
    kind, level = CATEGORY_KIND[category]
    evidence = [
        {
            "source": item.get("source"),
            "quote": item.get("quote"),
            "relation": normalize_relation(item.get("relation")),
        }
        for item in (issue.get("evidence") or [])
        if isinstance(item, dict)
    ]
    status = derive_status(evidence)
    quote = issue.get("quote") or ""
    char_start = paragraph_text.find(quote) if quote else -1
    char_end = char_start + len(quote) if char_start >= 0 else -1
    title = (issue.get("title") or "").strip() or default_title(category)
    source = (issue.get("source") or "AI").strip().upper()
    raw_replacement = issue.get("replacement")
    if isinstance(raw_replacement, str) and (raw_replacement != "" or source == "RULE"):
        replacement: str | None = raw_replacement
    else:
        replacement = None
    raw_risk = issue.get("risk")
    risk = (
        raw_risk.strip().upper()
        if isinstance(raw_risk, str) and raw_risk.strip().upper() in ("HIGH", "MEDIUM", "LOW")
        else derive_risk(status)
    )
    return {
        "issue_id": f"I{index:02d}",
        "paragraph_id": issue.get("paragraph_id"),
        "quote": quote,
        "char_start": char_start,
        "char_end": char_end,
        "category": category,
        "category_label": CATEGORY_LABELS[category],
        "kind": kind,
        "level": level,
        "title": title,
        "reason": issue.get("reason"),
        "evidence": evidence,
        "status": status,
        "status_label": STATUS_LABELS[status],
        "severity": SEVERITY_BY_STATUS[status],
        "risk": risk,
        "source": source,
        "replacement": replacement,
        "suggestion": issue.get("suggestion"),
        "needs_human": status != "SUPPORTED",
    }


def normalize_issues(raw_issues: object, paragraphs: dict[str, str]) -> list[dict]:
    """批量归一，跳过不是字典的脏数据。段落编号查不到时按空正文处理。"""
    normalized: list[dict] = []
    if not isinstance(raw_issues, list):
        return normalized
    for index, issue in enumerate(raw_issues, start=1):
        if not isinstance(issue, dict):
            continue
        paragraph_id = issue.get("paragraph_id") or ""
        normalized.append(
            normalize_issue(issue, index=index, paragraph_text=paragraphs.get(paragraph_id, ""))
        )
    return normalized
