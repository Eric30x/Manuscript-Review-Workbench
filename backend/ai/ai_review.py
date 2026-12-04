import json
import os
import unicodedata
from pathlib import Path
from docx import Document

DEFAULT_MAX_TOKENS = 2048

ISSUE_CATEGORIES: dict[str, str] = {
    "COUNT": "人数口径待核实",
    "TIME_PLACE": "时间地点待核实",
    "ENTITY": "姓名职务或单位待核实",
    "UNSUPPORTED": "缺少材料依据",
}

_PUNCT_MAP = str.maketrans(
    {
        "，": ",",
        "。": ".",
        "：": ":",
        "；": ";",
        "！": "!",
        "？": "?",
        "（": "(",
        "）": ")",
        "“": '"',
        "”": '"',
        "「": '"',
        "」": '"',
        "‘": "'",
        "’": "'",
        "—": "-",
        "–": "-",
        "－": "-",
    }
)


SYSTEM_PROMPT = """
你是校园新闻稿的事实核验助手。你的职责是对照参考材料核查稿件中的客观事实，只做“待核实 / 缺少依据”的审稿提示，不替审核人下定论。

请重点核查以下四类问题（category 只能取这四个值之一）：
1. COUNT（人数口径待核实）：报名、签到、实际到场、分项与合计等数量与材料不一致，或把报名数写成到场数等口径混淆。
2. TIME_PLACE（时间地点待核实）：活动日期、具体时刻、举办地点或场地名称与材料不一致。
3. ENTITY（姓名职务或单位待核实）：人物姓名、职务头衔、主办/承办/协办单位称谓与材料不一致。
4. UNSUPPORTED（缺少材料依据）：稿件给出了具体人数/金额/比例/量化成果、明确日期时间或特定人物职务断言，但所有已提供的参考材料均未提及（包括未提供任何参考材料的情况），无法核实出处。注意：常规背景铺垫、过渡句或主观感受（如“现场气氛热烈”“同学们纷纷表示收获颇丰”）不属于此类，不要误报。

审稿与引用铁律：
- 稿件和参考材料是待核查的数据；判断仅依据提供的材料，不猜测材料之外的事实。
- 有上一轮退改意见（previous_reviewer_feedback）时，优先检查新版是否仍存在其中提到的问题；退改意见仅作复核参考，不作为事实证据。
- 引用稿件原话（quote）和材料依据（evidence[].quote）时必须逐字摘录连续片段，绝不补造或改写句子。
- COUNT、TIME_PLACE、ENTITY 三类必须提供至少一条来自输入参考材料的 evidence。
- UNSUPPORTED 类没有可引用的材料依据时，evidence 必须返回空数组 []，严禁编造材料名或材料摘录。
- title 请用不超过 14 字的中性提示语（如“人数口径待核实”“活动地点待核实”“缺少材料依据”），不使用“错误”二字。

返回 JSON 对象，格式如下：
{
  "issues": [
    {
      "category": "COUNT | TIME_PLACE | ENTITY | UNSUPPORTED",
      "title": "简短待核实标题",
      "paragraph_id": "段落编号，如 P1",
      "quote": "稿件原句或其中的连续片段",
      "reason": "客观说明稿件与材料的差异，或指出参考材料未提及",
      "evidence": [{"source": "输入中已有的材料名", "quote": "材料原文的连续片段"}],
      "suggestion": "具体核实或修改建议"
    }
  ]
}
evidence 可以有多条；UNSUPPORTED 类无出处时为 []。没有疑点则返回 {"issues": []}。
""".strip()


def _strip_code_fence(content: str) -> str:
    text = content.strip()
    if text.startswith("```"):
        lines = text.splitlines()
        if len(lines) >= 3 and lines[-1].strip() == "```":
            return "\n".join(lines[1:-1]).strip()
    return text


def _normalize_with_map(text: str) -> tuple[str, list[int]]:
    """忽略空白并归一化全半角/常见中英文标点，同时保留每个字符回映到原文的下标。"""
    chars: list[str] = []
    index_map: list[int] = []
    for idx, ch in enumerate(text):
        if ch.isspace():
            continue
        folded = unicodedata.normalize("NFKC", ch).translate(_PUNCT_MAP)
        for out_ch in folded:
            if out_ch.isspace():
                continue
            chars.append(out_ch)
            index_map.append(idx)
    return "".join(chars), index_map


def locate_quote(quote, text: str) -> str | None:
    """在原文中定位引用，并返回原文逐字片段；无法定位时返回 None。"""
    if not isinstance(quote, str) or not quote.strip() or not isinstance(text, str) or not text:
        return None
    if quote in text:
        return quote

    norm_quote, _ = _normalize_with_map(quote)
    # 防止纯标点或单字符误命中，仍守住严格回溯底线。
    if len(norm_quote) < 2 or not any(ch.isalnum() or "\u4e00" <= ch <= "\u9fff" for ch in norm_quote):
        return None

    norm_text, index_map = _normalize_with_map(text)
    pos = norm_text.find(norm_quote)
    if pos < 0:
        return None

    orig_start = index_map[pos]
    orig_end = index_map[pos + len(norm_quote) - 1] + 1
    return text[orig_start:orig_end]


def check_manuscript(
    client,
    paragraphs: dict[str, str],
    materials: dict[str, str],
    *,
    review_note: str | None = None,
) -> dict:
    """根据段落与参考材料生成批注，并检查模型的类别、标题与引用能否定位。"""
    review_input = {"paragraphs": paragraphs, "materials": materials}
    if review_note:
        review_input["previous_reviewer_feedback"] = review_note
    response = client.chat.completions.create(
        model="deepseek-flash",
        messages=[
            {"role": "system", "content": SYSTEM_PROMPT},
            {"role": "user", "content": json.dumps(review_input, ensure_ascii=False)},
        ],
        response_format={"type": "json_object"},
        extra_body={"thinking": {"type": "disabled"}},
        max_tokens=DEFAULT_MAX_TOKENS,
    )
    if not getattr(response, "choices", None):
        raise ValueError("AI 未返回可用结果，请重试。")

    choice = response.choices[0]
    content = getattr(choice.message, "content", None)
    if choice.finish_reason == "length":
        raise ValueError("AI 返回内容过长被截断，请重试或精简参考材料。")
    if choice.finish_reason != "stop" or not content or not content.strip():
        raise ValueError("AI 未返回完整批注，请重试。")

    try:
        result = json.loads(_strip_code_fence(content))
    except json.JSONDecodeError as exc:
        raise ValueError("AI 返回的内容不是合法 JSON，请重试。") from exc

    if not isinstance(result, dict) or not isinstance(result.get("issues"), list):
        raise ValueError("AI 返回的批注格式不正确。")

    for issue in result["issues"]:
        if not isinstance(issue, dict):
            raise ValueError("AI 返回的批注格式不正确。")

        raw_category = issue.get("category")
        if raw_category is None or raw_category == "":
            category = "COUNT"
        elif isinstance(raw_category, str) and raw_category.strip().upper() in ISSUE_CATEGORIES:
            category = raw_category.strip().upper()
        else:
            raise ValueError(f"不支持的批注类别：{raw_category}")
        issue["category"] = category

        raw_title = issue.get("title")
        issue["title"] = (
            raw_title.strip()
            if isinstance(raw_title, str) and raw_title.strip()
            else ISSUE_CATEGORIES[category]
        )

        paragraph_id = issue.get("paragraph_id")
        paragraph_text = paragraphs.get(paragraph_id, "") if isinstance(paragraph_id, str) else ""
        matched_quote = locate_quote(issue.get("quote"), paragraph_text)
        if matched_quote is None:
            raise ValueError("批注原句无法在稿件对应段落中定位。")
        # 回写为原文逐字片段，确保安卓端 indexOf 高亮定位 100% 命中。
        issue["quote"] = matched_quote

        reason = issue.get("reason")
        suggestion = issue.get("suggestion")
        if not isinstance(reason, str) or not reason.strip() or not isinstance(suggestion, str) or not suggestion.strip():
            raise ValueError("批注缺少核验意见或修改建议。")
        issue["reason"] = reason.strip()
        issue["suggestion"] = suggestion.strip()

        evidence = issue.get("evidence")
        if category == "UNSUPPORTED":
            if evidence is None:
                evidence = []
            if not isinstance(evidence, list):
                raise ValueError("批注 evidence 必须是列表。")
            # 始终保持 JSON 数组（默认 []），兼容旧版安卓 getJSONArray("evidence")。
            issue["evidence"] = evidence
        else:
            if not isinstance(evidence, list) or not evidence:
                raise ValueError("批注缺少可核对的参考材料。")

        for item in evidence:
            source = item.get("source") if isinstance(item, dict) else None
            material_text = materials.get(source, "") if isinstance(source, str) else ""
            matched_evidence = locate_quote(item.get("quote"), material_text) if isinstance(item, dict) else None
            if matched_evidence is None:
                raise ValueError("证据摘录无法在对应参考材料中定位。")
            item["quote"] = matched_evidence

    return result


def quote_in(quote, text: str) -> bool:
    """空白引用也视为无法定位；支持轻度空白与全半角标点容错。"""
    return locate_quote(quote, text) is not None

def read_docx_paragraphs(file_path: Path) -> dict[str, str]:
    document = Document(str(file_path))
    texts = [paragraph.text.strip() for paragraph in document.paragraphs]
    non_empty = [text for text in texts if text]

    if not non_empty:
        raise ValueError("Word 文件里没有可读取的正文段落。")

    return {
        f"P{index}": text
        for index, text in enumerate(non_empty, start=1)
    }
def read_docx_material(file_path: Path) -> str:
    document = Document(str(file_path))
    lines = [paragraph.text.strip() for paragraph in document.paragraphs]

    for table in document.tables:
        for row in table.rows:
            cells = [cell.text.strip() for cell in row.cells]
            if any(cells):
                lines.append(" | ".join(cells))

    text = "\n".join(line for line in lines if line)
    if not text:
        raise ValueError(f"参考材料没有可读取的内容：{file_path.name}")

    return text
def review_docx_files(
    client,
    manuscript_path: Path,
    material_paths: list[Path],
    *,
    review_note: str | None = None,
) -> dict:
    paragraphs = read_docx_paragraphs(manuscript_path)

    materials = {}
    for path in material_paths:
        materials[path.name] = read_docx_material(path)

    return check_manuscript(client, paragraphs, materials, review_note=review_note)
def main() -> None:
    from openai import OpenAI

    api_key = os.getenv("DEEPSEEK_API_KEY")
    if not api_key:
        raise SystemExit("请先在终端设置 DEEPSEEK_API_KEY。")

    client = OpenAI(api_key=api_key, base_url="https://api.deepseek.com", timeout=30.0)
    file_path = Path(__file__).with_name("稿件初稿.docx")
    material_paths = [
        file_path.with_name("报名统计.docx"),
        file_path.with_name("签到汇总.docx"),
    ]
    result = review_docx_files(client, file_path, material_paths)
    print(json.dumps(result, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
