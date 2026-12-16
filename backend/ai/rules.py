"""确定性规则扫描引擎：词库匹配、标点格式、重字、日期星期与人数口径校验。

所有输出均带有 source="RULE" 与明确风险级别（HIGH / MEDIUM / LOW），
不依赖大模型，可在离线或 AI 降级场景下稳定给出可定位、可一键替换的审校条目。
"""

from __future__ import annotations

import re
import unicodedata
from datetime import date, datetime
from typing import Any

from ai import verification

LEXICON_CATEGORIES: tuple[tuple[str, str], ...] = (
    ("TYPO", "错别字"),
    ("SENSITIVE", "错敏与禁用词"),
    ("WORDING", "规范用语"),
    ("ANONYMIZE", "匿名化提示"),
    ("WHITELIST", "单位白名单"),
)
LEXICON_CATEGORY_KEYS: set[str] = {key for key, _ in LEXICON_CATEGORIES}
VALID_LEVELS: set[str] = {"HIGH", "MEDIUM", "LOW"}


def _entry(
    entry_id: str,
    word: str,
    suggestion: str,
    replacement: str | None,
    note: str,
    category: str,
    level: str,
    enabled: bool = True,
) -> dict[str, Any]:
    return {
        "id": entry_id,
        "word": word,
        "suggestion": suggestion,
        "replacement": replacement,
        "note": note,
        "category": category,
        "level": level,
        "enabled": enabled,
    }


def default_lexicon_entries() -> list[dict[str, Any]]:
    """内置默认词库：继承原 Android WordLists.kt，并补充校园/政务新闻高频词条。"""
    entries: list[dict[str, Any]] = [
        # ---- 原 WordLists.kt：错别字（10 条）----
        _entry("lex-typo-01", "再接再励", "再接再厉", "再接再厉", "常见错别字", "TYPO", "HIGH"),
        _entry("lex-typo-02", "迫不急待", "迫不及待", "迫不及待", "常见错别字", "TYPO", "HIGH"),
        _entry("lex-typo-03", "相形见拙", "相形见绌", "相形见绌", "常见错别字", "TYPO", "HIGH"),
        _entry("lex-typo-04", "提纲契领", "提纲挈领", "提纲挈领", "常见错别字", "TYPO", "HIGH"),
        _entry("lex-typo-05", "再所不惜", "在所不惜", "在所不惜", "常见错别字", "TYPO", "HIGH"),
        _entry("lex-typo-06", "精采", "精彩", "精彩", "常见错别字", "TYPO", "HIGH"),
        _entry("lex-typo-07", "反应热烈", "反响热烈", "反响热烈", "“反应”多指生理或化学变化，稿件中宜用“反响”", "TYPO", "HIGH"),
        _entry("lex-typo-08", "规化", "规划", "规划", "常见错别字", "TYPO", "HIGH"),
        _entry("lex-typo-09", "深收师生欢迎", "深受师生欢迎", "深受师生欢迎", "常见错别字", "TYPO", "HIGH"),
        _entry("lex-typo-10", "渡过难关", "度过难关", "度过难关", "此处用“度过”更规范（时间意义）", "TYPO", "MEDIUM"),
        # ---- 新增常见错别字（10 条）----
        _entry("lex-typo-11", "做为", "作为", "作为", "介词/动词用法应写作“作为”", "TYPO", "HIGH"),
        _entry("lex-typo-12", "既使", "即使", "即使", "让步连词应写作“即使”", "TYPO", "HIGH"),
        _entry("lex-typo-13", "部份", "部分", "部分", "规范简体字应写作“部分”", "TYPO", "HIGH"),
        _entry("lex-typo-14", "必竟", "毕竟", "毕竟", "常见错别字", "TYPO", "HIGH"),
        _entry("lex-typo-15", "一愁莫展", "一筹莫展", "一筹莫展", "成语应写作“一筹莫展”", "TYPO", "HIGH"),
        _entry("lex-typo-16", "按装", "安装", "安装", "设备/软件布置应写作“安装”", "TYPO", "HIGH"),
        _entry("lex-typo-17", "截止", "截至（到某时间点时用“截至”，仅提示不自动替换）", None, "“截止”不能直接带时间宾语，如“截至目前”宜用“截至”", "TYPO", "MEDIUM"),
        _entry("lex-typo-18", "震憾", "震撼", "震撼", "常见错别字", "TYPO", "HIGH"),
        _entry("lex-typo-19", "默守成规", "墨守成规", "墨守成规", "成语应写作“墨守成规”", "TYPO", "HIGH"),
        _entry("lex-typo-20", "人才倍出", "人才辈出", "人才辈出", "成语应写作“人才辈出”", "TYPO", "HIGH"),
        # ---- 原 WordLists.kt：敏感/禁用词（12 条）----
        _entry("lex-sens-01", "内部资料", "删去或改为可公开表述", None, "涉密风险，需人工确认是否可对外发布", "SENSITIVE", "HIGH"),
        _entry("lex-sens-02", "内部通知", "改为可公开表述", None, "涉密风险，需人工确认", "SENSITIVE", "HIGH"),
        _entry("lex-sens-03", "会议纪要", "改为活动概况", None, "内部材料表述，公开稿件需改写", "SENSITIVE", "MEDIUM"),
        _entry("lex-sens-04", "批示", "改为要求 / 部署", None, "内部流程用语，公开稿件需改写", "SENSITIVE", "MEDIUM"),
        _entry("lex-sens-05", "涉密", "删去", None, "不宜出现在公开稿件中", "SENSITIVE", "HIGH"),
        _entry("lex-sens-06", "机密", "删去", None, "不宜出现在公开稿件中", "SENSITIVE", "HIGH"),
        _entry("lex-sens-07", "史上最", "改为具体表述", None, "宣传绝对化用语，新闻稿不宜使用", "SENSITIVE", "HIGH"),
        _entry("lex-sens-08", "世界领先", "改为可核查的表述并注明依据", None, "绝对化表述，需有依据", "SENSITIVE", "HIGH"),
        _entry("lex-sens-09", "最佳", "改为具体评价", None, "绝对化表述，需有依据（正常奖项名如“最佳组织奖”除外，默认关闭，按需开启）", "SENSITIVE", "MEDIUM", enabled=False),
        _entry("lex-sens-10", "独一无二", "改为具体表述", None, "绝对化表述，需有依据", "SENSITIVE", "MEDIUM"),
        _entry("lex-sens-11", "国家级", "注明具体批复或依据", None, "常规荣誉/项目层级称谓易误报，默认关闭，按需开启", "SENSITIVE", "MEDIUM", enabled=False),
        _entry("lex-sens-12", "绝对", "改为具体表述", None, "易命中“绝对值”等正常词，默认关闭，按需开启", "SENSITIVE", "MEDIUM", enabled=False),
        # ---- 新增错敏/新华社规范禁用词（8 条）----
        _entry("lex-sens-13", "台湾总统", "台湾地区领导人", "台湾地区领导人", "新华社涉台报道禁用表述", "SENSITIVE", "HIGH"),
        _entry("lex-sens-14", "北韩", "朝鲜", "朝鲜", "新华社规范称谓，正式稿件应使用“朝鲜”", "SENSITIVE", "HIGH"),
        _entry("lex-sens-15", "残废人", "残疾人", "残疾人", "新华社禁用词，应使用尊重规范称谓“残疾人”", "SENSITIVE", "HIGH"),
        _entry("lex-sens-16", "瞎子", "盲人", "盲人", "新华社禁用词，应使用“盲人”或“视障人士”", "SENSITIVE", "HIGH"),
        _entry("lex-sens-17", "聋子", "聋人", "聋人", "新华社禁用词，应使用“聋人”或“听障人士”", "SENSITIVE", "HIGH"),
        _entry("lex-sens-18", "嫌犯", "犯罪嫌疑人", "犯罪嫌疑人", "法治报道宜使用规范全称“犯罪嫌疑人”", "SENSITIVE", "MEDIUM"),
        _entry("lex-sens-19", "中华民国", "改为台湾地区规范表述", None, "涉台政治规范用语，需严格核对", "SENSITIVE", "HIGH"),
        _entry("lex-sens-20", "满洲国", "伪满洲国", "伪满洲国", "历史报道禁用表述，应加“伪”字", "SENSITIVE", "HIGH"),
        # ---- 原 WordLists.kt：规范用语（8 条）----
        _entry("lex-word-01", "亲自", "删去", "", "“领导亲自出席”等表述宜精简为“出席”", "WORDING", "LOW"),
        _entry("lex-word-02", "莅临", "出席 / 到访", "出席", "平级或校内活动通常用“出席”", "WORDING", "MEDIUM"),
        _entry("lex-word-03", "圆满成功", "顺利举行", "顺利举行", "活动类稿件宜用中性表述", "WORDING", "LOW"),
        _entry("lex-word-04", "喜讯", "消息", "消息", "正式稿件宜用中性词（默认关闭，按需开启）", "WORDING", "LOW", enabled=False),
        _entry("lex-word-05", "同学们", "学生 / 与会学生", "学生", "校园讲话与报道中属常见称呼，默认关闭，按需开启", "WORDING", "LOW", enabled=False),
        _entry("lex-word-06", "搞", "开展", "开展", "单字子串易误伤正常词，默认关闭，按需开启", "WORDING", "LOW", enabled=False),
        _entry("lex-word-07", "抓", "推进", "推进", "单字子串易误伤“抓好/抓住/抓手”等正式词，默认关闭，按需开启", "WORDING", "LOW", enabled=False),
        _entry("lex-word-08", "贵校", "本校", "本校", "校内稿件不宜自称“贵校”", "WORDING", "MEDIUM"),
        # ---- 新增规范用语（7 条）----
        _entry("lex-word-09", "圆满落幕", "顺利闭幕", "顺利闭幕", "活动收尾宜用客观中性表述", "WORDING", "LOW"),
        _entry("lex-word-10", "高大上", "改为书面表述", None, "网络口语，正式新闻稿不宜使用", "WORDING", "LOW"),
        _entry("lex-word-11", "打卡", "参观体验 / 到场参与", None, "口语词，正式新闻稿宜改写为书面表述", "WORDING", "LOW"),
        _entry("lex-word-12", "爆棚", "反响热烈 / 座无虚席", None, "网络口语，正式稿件宜改为客观描述", "WORDING", "LOW"),
        _entry("lex-word-13", "干货满满", "内容充实 / 针对性强", None, "网络口语，正式稿件宜改写", "WORDING", "LOW"),
        _entry("lex-word-14", "点赞", "肯定 / 好评", None, "口语化表述，正式报道宜改为客观评价", "WORDING", "LOW"),
        _entry("lex-word-15", "出圈", "广泛关注 / 受到好评", None, "网络流行语，正式新闻稿慎用", "WORDING", "LOW"),
        # ---- 原 WordLists.kt：匿名化提示（4 条，默认关闭，仅盲审/脱敏专项开启，避免常规新闻刷屏误报）----
        _entry("lex-anon-01", "学院", "改为“本校”或经确认可公开的单位全称", None, "点名具体院系存在匿名化风险，盲审场景可按需开启", "ANONYMIZE", "MEDIUM", enabled=False),
        _entry("lex-anon-02", "实验室", "改为“校内教学科研场所”等通用表述", None, "实验室名称易指向具体单位，盲审场景可按需开启", "ANONYMIZE", "MEDIUM", enabled=False),
        _entry("lex-anon-03", "实验中心", "改为通用表述", None, "实验中心名称易指向具体单位，盲审场景可按需开启", "ANONYMIZE", "MEDIUM", enabled=False),
        _entry("lex-anon-04", "创客中心", "改为通用表述", None, "创客中心名称易指向具体单位，盲审场景可按需开启", "ANONYMIZE", "MEDIUM", enabled=False),
    ]
    return entries


# ------------------------------------------------------------------ 规则正则

_ASCII_PUNCT_MAP: dict[str, str] = {
    ",": "，",
    ";": "；",
    ":": "：",
    "?": "？",
    "!": "！",
}
_ASCII_PUNCT_RE = re.compile(r"(?<=[\u4e00-\u9fff])([,;:\?!])(?=[\u4e00-\u9fff])")
_FULLWIDTH_DIGIT_RE = re.compile(r"[\uFF10-\uFF19]+")
_DOUBLE_CN_PUNCT_RE = re.compile(r"(，，|。。|；；|：：|？？|！！)")
_ORG_FULL_UNI_RE = re.compile(
    r"([\u4e00-\u9fff]{2,6}(?:理工|科技|师范|农业|农林|医科|工业|财经|政法|交通|航空航天|海洋|邮电|石油|矿业|建筑|外国语|中医药|民族|传媒))大学"
)
_ORG_SAFE_FOLLOW: tuple[str, ...] = (
    "大学", "学院", "附属", "附中", "附小", "医院", "新闻", "校报", "出版",
    "学子", "校园", "师生", "学生", "教师", "精神", "文化", "杯", "网", "人",
)
_DUP_FUNC_WORD_RE = re.compile(r"(的的|了了|是是|在在|和和)")
_DATE_WEEKDAY_RE = re.compile(
    r"(?:(\d{4})\s*年\s*)?(\d{1,2})\s*月\s*(\d{1,2})\s*[日号]\s*([（(])\s*(星期|周|礼拜)([一二三四五六日天])\s*([）)])"
)
_YEAR_RE = re.compile(r"(\d{4})\s*年")
_WEEKDAY_INDEX = {"一": 0, "二": 1, "三": 2, "四": 3, "五": 4, "六": 5, "日": 6, "天": 6}
_WEEKDAY_CHARS = "一二三四五六日"

_TOTAL_PARTS_RE = re.compile(r"共(?:有)?(\d+)(?:余|多)?(名|人|位)([^。！？\n]*?)其中([^。！？\n]+)")
_PART_NUM_RE = re.compile(r"(\d+)(?:余|多)?(名|人|位)")
_SCOPE_WORDS: tuple[str, ...] = ("报名", "签到", "到场", "参加", "出席")


def _make_rule_issue(
    *,
    index: int,
    paragraph_id: str,
    quote: str,
    char_start: int,
    category: str,
    title: str,
    reason: str,
    suggestion: str,
    risk: str,
    replacement: str | None = None,
) -> dict[str, Any]:
    cat = verification.normalize_category(category)
    kind, level = verification.CATEGORY_KIND[cat]
    # 规则发现没有"证据关系"可言，统一待人工核实；严重程度直接由风险等级决定，
    # 不再把 HIGH 硬编码成 CONFLICT（否则错别字也会显示成"存在证据冲突"）。
    status = "NEEDS_HUMAN"
    return {
        "issue_id": f"R0-{index:02d}",
        "paragraph_id": paragraph_id,
        "quote": quote,
        "char_start": char_start,
        "char_end": char_start + len(quote) if char_start >= 0 else -1,
        "category": cat,
        "category_label": verification.CATEGORY_LABELS[cat],
        "kind": kind,
        "level": level,
        "title": title,
        "reason": reason,
        "evidence": [],
        "status": status,
        "status_label": verification.STATUS_LABELS[status],
        "severity": verification.SEVERITY_BY_RISK.get(risk, "MEDIUM"),
        "risk": risk,
        "source": "RULE",
        "replacement": replacement,
        "suggestion": suggestion,
        "needs_human": True,
    }


def _scan_lexicon(
    paragraphs: dict[str, str], entries: list[dict[str, Any]], issues: list[dict[str, Any]],
) -> None:
    """词库最长优先非重叠扫描。"""
    active = [
        item for item in entries
        if item.get("enabled", True)
        and (item.get("category") or "").strip().upper() != "WHITELIST"
        and isinstance(item.get("word"), str)
        and item["word"]
    ]
    if not active:
        return
    active.sort(key=lambda item: len(item["word"]), reverse=True)
    # 按首字符分桶加速扫描
    by_first: dict[str, list[dict[str, Any]]] = {}
    for item in active:
        by_first.setdefault(item["word"][0], []).append(item)

    for pid, text in paragraphs.items():
        pos = 0
        length = len(text)
        while pos < length:
            candidates = by_first.get(text[pos])
            matched = None
            if candidates:
                for item in candidates:
                    if text.startswith(item["word"], pos):
                        matched = item
                        break
            if matched is None:
                pos += 1
                continue
            word = matched["word"]
            category = matched.get("category") or "WORDING"
            risk = (matched.get("level") or "MEDIUM").upper()
            if risk not in VALID_LEVELS:
                risk = "MEDIUM"
            suggestion = matched.get("suggestion") or ""
            note = matched.get("note") or ""
            cat_label = verification.CATEGORY_LABELS.get(category, "规范提示")
            title = f"{cat_label}：{word}"[:20]
            reason = note or f"命中词库条目“{word}”，建议处理为：{suggestion}"
            issues.append(
                _make_rule_issue(
                    index=len(issues) + 1,
                    paragraph_id=pid,
                    quote=word,
                    char_start=pos,
                    category=category,
                    title=title,
                    reason=reason,
                    suggestion=f"建议改为：{suggestion}" if suggestion else "请人工核实并改写",
                    risk=risk,
                    replacement=matched.get("replacement"),
                )
            )
            pos += len(word)


def _scan_punctuation(paragraphs: dict[str, str], issues: list[dict[str, Any]]) -> None:
    """扫描中文语境下的半角标点、重复中文标点与不成对引号/括号。"""
    for pid, text in paragraphs.items():
        for match in _ASCII_PUNCT_RE.finditer(text):
            punct = match.group(1)
            full = _ASCII_PUNCT_MAP[punct]
            start = max(0, match.start(1) - 1)
            end = min(len(text), match.end(1) + 1)
            quote = text[start:end]
            rel = match.start(1) - start
            replacement = quote[:rel] + full + quote[rel + 1:]
            issues.append(
                _make_rule_issue(
                    index=len(issues) + 1,
                    paragraph_id=pid,
                    quote=quote,
                    char_start=start,
                    category="PUNCT",
                    title="中文语境误用半角标点",
                    reason=f"中文字符之间使用了英文半角标点“{punct}”，规范新闻稿应使用全角“{full}”。",
                    suggestion=f"改为全角标点“{replacement}”。",
                    risk="MEDIUM",
                    replacement=replacement,
                )
            )

        for match in _DOUBLE_CN_PUNCT_RE.finditer(text):
            doubled = match.group(1)
            single = doubled[0]
            issues.append(
                _make_rule_issue(
                    index=len(issues) + 1,
                    paragraph_id=pid,
                    quote=doubled,
                    char_start=match.start(1),
                    category="PUNCT",
                    title="重复中文标点",
                    reason=f"出现了连续重复的中文标点“{doubled}”。",
                    suggestion=f"删去多余标点，保留单个“{single}”。",
                    risk="MEDIUM",
                    replacement=single,
                )
            )

        for open_ch, close_ch, label in (("“", "”", "中文双引号"), ("（", "）", "中文括号")):
            open_cnt = text.count(open_ch)
            close_cnt = text.count(close_ch)
            if open_cnt != close_cnt:
                target_ch = open_ch if open_cnt > close_cnt else close_ch
                idx = text.find(target_ch)
                start = max(0, idx - 3)
                end = min(len(text), idx + 8)
                snippet = text[start:end]
                issues.append(
                    _make_rule_issue(
                        index=len(issues) + 1,
                        paragraph_id=pid,
                        quote=snippet,
                        char_start=start,
                        category="PUNCT",
                        title=f"{label}不成对",
                        reason=f"本段中“{open_ch}”出现 {open_cnt} 次、“{close_ch}”出现 {close_cnt} 次，未能成对闭合。",
                        suggestion=f"请核对并补全或删去多余的{label}。",
                        risk="MEDIUM",
                        replacement=None,
                    )
                )


def _scan_duplicated_words(paragraphs: dict[str, str], issues: list[dict[str, Any]]) -> None:
    """扫描常见虚词重字（的的/了了/是是/在在/和和）。"""
    for pid, text in paragraphs.items():
        for match in _DUP_FUNC_WORD_RE.finditer(text):
            dup = match.group(1)
            single = dup[0]
            issues.append(
                _make_rule_issue(
                    index=len(issues) + 1,
                    paragraph_id=pid,
                    quote=dup,
                    char_start=match.start(1),
                    category="TYPO",
                    title=f"疑似重字：{dup}",
                    reason=f"出现了连续重复虚词“{dup}”，疑似编辑遗留。",
                    suggestion=f"建议精简为单个“{single}”。",
                    risk="HIGH",
                    replacement=single,
                )
            )


def _infer_article_year(paragraphs: dict[str, str]) -> int:
    for text in paragraphs.values():
        m = _YEAR_RE.search(text)
        if m:
            return int(m.group(1))
    return datetime.now().year


def _scan_dates(paragraphs: dict[str, str], issues: list[dict[str, Any]]) -> None:
    """校验日期与星期几是否匹配。"""
    inferred_year = _infer_article_year(paragraphs)
    for pid, text in paragraphs.items():
        for match in _DATE_WEEKDAY_RE.finditer(text):
            year_str, month_str, day_str, open_p, prefix, wd_char, close_p = match.groups()
            year = int(year_str) if year_str else inferred_year
            month = int(month_str)
            day = int(day_str)
            quote = match.group(0)
            risk = "HIGH" if year_str else "MEDIUM"
            try:
                actual_wd = date(year, month, day).weekday()
            except ValueError:
                issues.append(
                    _make_rule_issue(
                        index=len(issues) + 1,
                        paragraph_id=pid,
                        quote=quote,
                        char_start=match.start(),
                        category="TIME",
                        title="日期不合法",
                        reason=f"{year}年{month}月{day}日不是有效公历日期。",
                        suggestion="请核对活动真实日期。",
                        risk="HIGH",
                        replacement=None,
                    )
                )
                continue

            stated_wd = _WEEKDAY_INDEX[wd_char]
            if actual_wd != stated_wd:
                actual_char = _WEEKDAY_CHARS[actual_wd]
                # 保留原句日期格式与括号，仅精确修正星期几子串
                corrected_wd = f"{prefix}{actual_char}"
                replacement = (
                    quote[: match.start(5) - match.start()]
                    + corrected_wd
                    + quote[match.end(6) - match.start():]
                )
                year_note = "" if year_str else f"（按全文推断年份 {year} 年计算）"
                issues.append(
                    _make_rule_issue(
                        index=len(issues) + 1,
                        paragraph_id=pid,
                        quote=quote,
                        char_start=match.start(),
                        category="TIME",
                        title="日期与星期不符",
                        reason=f"{year}年{month}月{day}日实际为{corrected_wd}，与文中的“{prefix}{wd_char}”不一致{year_note}。",
                        suggestion=f"建议核实日期或改为“{replacement}”。",
                        risk=risk,
                        replacement=replacement,
                    )
                )


def _scan_counts(paragraphs: dict[str, str], issues: list[dict[str, Any]]) -> None:
    """校验同段分项人数之和超总数，以及全文同一口径人数前后冲突。"""
    # 1. 同段分项合计 > 总数
    for pid, text in paragraphs.items():
        for match in _TOTAL_PARTS_RE.finditer(text):
            total = int(match.group(1))
            unit = match.group(2)
            parts_clause = match.group(4)
            parts = [int(m.group(1)) for m in _PART_NUM_RE.finditer(parts_clause)]
            if len(parts) >= 2 and sum(parts) > total:
                quote = match.group(0)
                issues.append(
                    _make_rule_issue(
                        index=len(issues) + 1,
                        paragraph_id=pid,
                        quote=quote,
                        char_start=match.start(),
                        category="COUNT",
                        title="分项人数之和超过总数",
                        reason=f"分项人数之和为 {' + '.join(str(p) for p in parts)} = {sum(parts)}{unit}，超过前文总数 {total}{unit}。",
                        suggestion="请核对总人数与分项统计口径，修正数字。",
                        risk="HIGH",
                        replacement=None,
                    )
                )

    # 2. 全文同口径词对应人数冲突
    for scope in _SCOPE_WORDS:
        forward_re = re.compile(rf"{scope}[^，。！？；\n]{{0,8}}?(\d+)\s*(?:余|多)?(?:名|人|位)")
        backward_re = re.compile(rf"(\d+)\s*(?:余|多)?(?:名|人|位)[^，。！？；\n]{{0,6}}?{scope}")
        mentions: list[tuple[str, int, str, int]] = []
        for pid, text in paragraphs.items():
            seen_spans: set[tuple[int, int]] = set()
            for pattern in (forward_re, backward_re):
                for match in pattern.finditer(text):
                    span = (match.start(), match.end())
                    if any(not (span[1] <= s[0] or span[0] >= s[1]) for s in seen_spans):
                        continue
                    seen_spans.add(span)
                    mentions.append((pid, match.start(), match.group(0), int(match.group(1))))
        distinct_nums = sorted({num for _, _, _, num in mentions})
        if len(distinct_nums) < 2:
            continue
        nums_str = "、".join(str(n) for n in distinct_nums)
        # 在后续出现冲突表述的段落上给出提示（保留首次出现作为参照，避免刷屏）
        first_num = mentions[0][3]
        flagged = False
        for pid, start, quote, num in mentions[1:]:
            if num == first_num and flagged:
                continue
            if num != first_num:
                flagged = True
                issues.append(
                    _make_rule_issue(
                        index=len(issues) + 1,
                        paragraph_id=pid,
                        quote=quote,
                        char_start=start,
                        category="COUNT",
                        title=f"“{scope}”人数前后不一致",
                        reason=f"全文多处提及“{scope}”人数不一致（出现 {nums_str} 人），请核对统计口径。",
                        suggestion=f"统一全文“{scope}”人数口径，或明确区分不同统计范围。",
                        risk="MEDIUM",
                        replacement=None,
                    )
                )


def _scan_fullwidth_digits(paragraphs: dict[str, str], issues: list[dict[str, Any]]) -> None:
    """扫描中文正文中误用的全角阿拉伯数字（０-９），统一规范为半角数字。"""
    for pid, text in paragraphs.items():
        for match in _FULLWIDTH_DIGIT_RE.finditer(text):
            quote = match.group(0)
            replacement = unicodedata.normalize("NFKC", quote)
            issues.append(
                _make_rule_issue(
                    index=len(issues) + 1,
                    paragraph_id=pid,
                    quote=quote,
                    char_start=match.start(),
                    category="PUNCT",
                    title="全角数字应改为半角",
                    reason=f"正文中误用了全角数字“{quote}”，中文出版与新闻稿件应统一使用半角阿拉伯数字“{replacement}”。",
                    suggestion=f"改为半角数字“{replacement}”。",
                    risk="MEDIUM",
                    replacement=replacement,
                )
            )


def _scan_org_name_consistency(paragraphs: dict[str, str], issues: list[dict[str, Any]]) -> None:
    """扫描同一稿件中高校/机构全称与截断简称混用问题（如全文多处用完整校名，个别处截去“大学”）。"""
    full_counts: dict[str, int] = {}
    for text in paragraphs.values():
        for match in _ORG_FULL_UNI_RE.finditer(text):
            full_name = match.group(0)
            full_counts[full_name] = full_counts.get(full_name, 0) + 1

    for full_name, count in full_counts.items():
        if count < 1:
            continue
        stem = full_name[:-2]
        # 若稿件已显式声明“简称”，则允许后续使用该简称
        if any(("简称" in txt and stem in txt) for txt in paragraphs.values()):
            continue
        for pid, text in paragraphs.items():
            pos = 0
            while True:
                idx = text.find(stem, pos)
                if idx < 0:
                    break
                after = text[idx + len(stem):]
                if not any(after.startswith(sf) for sf in _ORG_SAFE_FOLLOW):
                    issues.append(
                        _make_rule_issue(
                            index=len(issues) + 1,
                            paragraph_id=pid,
                            quote=stem,
                            char_start=idx,
                            category="WORDING",
                            title="单位全简称前后不统一",
                            reason=f"全文已多处使用完整全称“{full_name}”且未声明简称，此处单独使用简称“{stem}”导致称谓不统一。",
                            suggestion=f"建议统一为全称“{full_name}”。",
                            risk="MEDIUM",
                            replacement=full_name,
                        )
                    )
                pos = idx + len(stem)


def extract_whitelist_words(entries: list[dict[str, Any]] | None) -> list[str]:
    """提取已启用的单位白名单词条（去重保序）。"""
    if not entries:
        return []
    words: list[str] = []
    seen: set[str] = set()
    for item in entries:
        if not isinstance(item, dict) or not item.get("enabled", True):
            continue
        if (item.get("category") or "").strip().upper() != "WHITELIST":
            continue
        raw_word = item.get("word")
        word = raw_word.strip() if isinstance(raw_word, str) else ""
        if word and word not in seen:
            seen.add(word)
            words.append(word)
    return words


def is_whitelisted_quote(quote: str | None, whitelist_words: list[str]) -> bool:
    """判定批注原句是否命中单位白名单（单字仅精确匹配，2 字及以上支持精确或子串命中）。"""
    if not whitelist_words or not isinstance(quote, str):
        return False
    clean_quote = quote.strip()
    if not clean_quote:
        return False
    for word in whitelist_words:
        if clean_quote == word:
            return True
        if len(word) >= 2 and word in clean_quote:
            return True
    return False


def filter_whitelisted_issues(
    issues: list[dict[str, Any]],
    entries: list[dict[str, Any]] | None,
) -> list[dict[str, Any]]:
    """过滤 quote 命中已启用单位白名单的批注。"""
    whitelist_words = extract_whitelist_words(entries)
    if not whitelist_words:
        return list(issues)
    return [
        item for item in issues
        if not (isinstance(item, dict) and is_whitelisted_quote(item.get("quote"), whitelist_words))
    ]


def scan_manuscript(
    paragraphs: dict[str, str], entries: list[dict[str, Any]] | None = None,
) -> list[dict[str, Any]]:
    """对稿件段落执行全套确定性规则扫描，返回结构化审校条目列表。"""
    lexicon = entries if entries is not None else default_lexicon_entries()
    issues: list[dict[str, Any]] = []
    _scan_lexicon(paragraphs, lexicon, issues)
    _scan_punctuation(paragraphs, issues)
    _scan_fullwidth_digits(paragraphs, issues)
    _scan_org_name_consistency(paragraphs, issues)
    _scan_duplicated_words(paragraphs, issues)
    _scan_dates(paragraphs, issues)
    _scan_counts(paragraphs, issues)
    return filter_whitelisted_issues(issues, lexicon)
