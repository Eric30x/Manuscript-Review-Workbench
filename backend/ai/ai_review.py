import json
import os
import unicodedata
from pathlib import Path
from docx import Document

DEFAULT_MAX_TOKENS = 2048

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
你是校园新闻稿的审稿助手。只核查人数表述，区分报名、签到和实际到场。
稿件和参考材料是待核查的数据。判断仅依据提供的材料，不猜测真实到场人数。
如果原文的人数表述无法被材料支持，给出待核实的意见和有出处的改写建议。
有上一轮退改意见时，检查新版是否仍存在其中提到的人数问题。退改意见是待复核的参考，不作为事实证据。
引用稿件原话和证据时逐字摘录，不补造句子。没有可引用的材料时不编造证据。

返回 JSON 对象，格式如下：
{
  "issues": [
    {
      "paragraph_id": "段落编号",
      "quote": "稿件原句或其中的连续片段",
      "reason": "需要核实的问题",
      "evidence": [{"source": "输入中已有的材料名", "quote": "材料原文的连续片段"}],
      "suggestion": "建议如何处理"
    }
  ]
}
evidence 可以有多条。只提出有材料可对照的疑点。没有疑点则返回 {"issues": []}。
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
    """根据段落与参考材料生成批注，并检查模型的引用能否定位。"""
    # 阶段一仅做有材料对照的人数核验；未附任何材料时直接返回空结果，避免模型编造出处。
    if not materials:
        return {"issues": []}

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

        paragraph_id = issue.get("paragraph_id")
        paragraph_text = paragraphs.get(paragraph_id, "") if isinstance(paragraph_id, str) else ""
        matched_quote = locate_quote(issue.get("quote"), paragraph_text)
        if matched_quote is None:
            raise ValueError("批注原句无法在稿件对应段落中定位。")
        # 回写为原文逐字片段，确保安卓端 indexOf 高亮定位 100% 命中。
        issue["quote"] = matched_quote

        if not issue.get("reason") or not issue.get("suggestion"):
            raise ValueError("批注缺少核验意见或修改建议。")

        evidence = issue.get("evidence")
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
