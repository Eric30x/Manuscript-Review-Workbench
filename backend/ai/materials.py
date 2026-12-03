"""多源材料的结构化解析：把 Word / Excel 读成「可核验、可回溯」的数据。

要解决的痛点
------------
旧版只解析 .docx 的纯文本：段落拼成一段，表格行用 " | " 拼成一行。对新闻稿正文够用，
但遇到「签到表 / 报名统计 / 活动议程」这类表格材料就会丢掉三样关键信息：

  1. 行列结构 —— 哪一格是姓名、哪一格是到场人数；
  2. 表头语义 —— 单独一个 "126" 到底是「报名人数」还是「签到人数」；
  3. 来源坐标 —— 这条依据来自哪个工作表、第几行。

丢了三样之后，模型只能靠猜，人也无法回到原始材料核对。这个模块把每份材料解析成
若干 MaterialChunk，每条都带：

    source   材料文件名（对应哪份上传材料）
    locator  人类可读的位置（工作表 + 行号 + 表头，或第几段）
    text     连续原文（用于检索，也是「逐字引用校验」的比对底本）

为什么每条 chunk 必须保留「连续原文」
------------------------------------
ai_review.check_manuscript 会拿模型引用的 quote 去材料文本里逐字匹配：匹配不到就判定为
编造引用，整条批注作废。所以渲染出来的材料文本既要能看出行列与表头，又要保证「某一行」
本身就是一段可被逐字摘录的连续文字。Material.locate() 就是把这层反向关系固定下来：
给一段 quote，能说出它来自哪份材料、哪一行。
"""

from __future__ import annotations

from dataclasses import dataclass
from pathlib import Path


# ------------------------------------------------------------------ 数据结构


@dataclass(frozen=True)
class MaterialChunk:
    """材料里的一段可核验内容。

    kind 取值：
        paragraph     正文段落 / 纯文本行
        table-header  表格表头行
        table-row     表格数据行
    """

    source: str
    locator: str
    text: str
    kind: str = "paragraph"
    sheet: str | None = None
    row: int | None = None


@dataclass(frozen=True)
class Material:
    """一份上传材料的解析结果。"""

    source: str
    kind: str
    chunks: tuple[MaterialChunk, ...]
    text: str

    def locate(self, quote: str) -> MaterialChunk | None:
        """给一段引用，返回它落在哪一条 chunk 里（找不到返回 None）。"""
        return locate_quote(quote, self.chunks)


# ------------------------------------------------------------------ 渲染与回溯


def material_text(chunks: list[MaterialChunk]) -> str:
    """把 chunks 拼成给模型 / 检索用的连续文本。

    每份材料（或每个工作表）先出一行「材料名 · 工作表名」的标签，再逐行给内容。
    这样模型既能说出依据来自哪里，引用的又能是材料里真实存在的连续片段。
    """
    lines: list[str] = []
    current: tuple[str, str | None] | None = None
    for chunk in chunks:
        key = (chunk.source, chunk.sheet)
        if key != current:
            label = chunk.source if chunk.sheet is None else f"{chunk.source} · {chunk.sheet}"
            lines.append(f"【{label}】")
            current = key
        lines.append(chunk.text)
    return "\n".join(lines)


def locate_quote(quote: str, chunks) -> MaterialChunk | None:
    """在一组 chunk 里找出包含该引用的那一条，用于把证据指回具体行。"""
    needle = quote.strip()
    if not needle:
        return None
    for chunk in chunks:
        if needle in chunk.text:
            return chunk
    return None


# ------------------------------------------------------------------ 单元格处理


def _cell_text(value: object) -> str:
    """单元格取值转成干净文本：整数不带 .0，None 变空串。"""
    if value is None:
        return ""
    if isinstance(value, float) and value.is_integer():
        return str(int(value))
    return str(value).strip()


def _row_text(cells: list[str]) -> str:
    """去掉行尾空格后，用 " | " 连接，保留列的顺序。"""
    trimmed = list(cells)
    while trimmed and not trimmed[-1]:
        trimmed.pop()
    return " | ".join(trimmed)


# ------------------------------------------------------------------ Word


def parse_docx(path: Path) -> list[MaterialChunk]:
    """解析 .docx：正文按段落、表格按「表头 + 数据行」拆开，保留行号。"""
    from docx import Document

    source = path.name
    document = Document(str(path))
    chunks: list[MaterialChunk] = []

    for index, paragraph in enumerate(document.paragraphs, start=1):
        text = paragraph.text.strip()
        if text:
            chunks.append(MaterialChunk(source, f"第 {index} 段", text, "paragraph"))

    for table_index, table in enumerate(document.tables, start=1):
        rows: list[list[str]] = []
        for row in table.rows:
            cells = [_cell_text(cell.text) for cell in row.cells]
            if any(cells):
                rows.append(cells)
        if not rows:
            continue
        headers = rows[0]
        if any(headers):
            chunks.append(
                MaterialChunk(source, f"表 {table_index} 表头", _row_text(headers), "table-header")
            )
        for offset, cells in enumerate(rows[1:], start=2):
            chunks.append(
                MaterialChunk(
                    source,
                    f"表 {table_index} 第 {offset} 行",
                    _row_text(cells),
                    "table-row",
                    row=offset,
                )
            )

    if not chunks:
        raise ValueError(f"参考材料没有可读取的内容：{path.name}")
    return chunks


# ------------------------------------------------------------------ Excel


def parse_xlsx(path: Path) -> list[MaterialChunk]:
    """解析 .xlsx：按工作表拆开，取首行非空行为表头，其余为数据行。

    data_only=True 读公式的计算结果；read_only=True 让大表也能流式读。
    """
    from openpyxl import load_workbook

    source = path.name
    chunks: list[MaterialChunk] = []

    try:
        workbook = load_workbook(filename=str(path), data_only=True, read_only=True)
    except Exception as error:  # noqa: BLE001 - 解析失败要变成可读错误，不能崩到接口层
        raise ValueError(f"无法解析 Excel 文件：{path.name}（{error}）") from error

    try:
        for sheet in workbook.worksheets:
            numbered = [
                (row_number, [_cell_text(c) for c in row])
                for row_number, row in enumerate(sheet.iter_rows(values_only=True), start=1)
            ]
            rows = [(n, cells) for n, cells in numbered if any(cells)]
            if not rows:
                continue
            _header_number, header_cells = rows[0]
            headers = _row_text(header_cells)
            if headers:
                chunks.append(
                    MaterialChunk(
                        source,
                        f"{sheet.title} 表头",
                        headers,
                        "table-header",
                        sheet=sheet.title,
                    )
                )
            for row_number, cells in rows[1:]:
                chunks.append(
                    MaterialChunk(
                        source,
                        f"{sheet.title} 第 {row_number} 行",
                        _row_text(cells),
                        "table-row",
                        sheet=sheet.title,
                        row=row_number,
                    )
                )
    finally:
        workbook.close()

    if not chunks:
        raise ValueError(f"Excel 文件里没有可读取的内容：{path.name}")
    return chunks


# ------------------------------------------------------------------ 纯文本


def parse_text(path: Path) -> list[MaterialChunk]:
    """解析纯文本类材料（.txt / .md / .csv），一行一条。"""
    source = path.name
    raw = path.read_text(encoding="utf-8", errors="replace")
    chunks = [
        MaterialChunk(source, f"第 {index} 行", line.strip(), "paragraph")
        for index, line in enumerate(raw.splitlines(), start=1)
        if line.strip()
    ]
    if not chunks:
        raise ValueError(f"材料没有可读取的内容：{path.name}")
    return chunks


# ------------------------------------------------------------------ 统一入口

_DOCX_SUFFIXES = {".docx"}
_XLSX_SUFFIXES = {".xlsx", ".xlsm"}


def load_material(path: Path | str) -> Material:
    """按扩展名分派到对应解析器，返回 Material。"""
    file_path = Path(path)
    suffix = file_path.suffix.lower()

    if suffix in _DOCX_SUFFIXES:
        kind, chunks = "docx", parse_docx(file_path)
    elif suffix in _XLSX_SUFFIXES:
        kind, chunks = "xlsx", parse_xlsx(file_path)
    elif suffix == ".xls":
        raise ValueError("暂不支持旧版 .xls，请在 Excel / WPS 里另存为 .xlsx 后重新上传。")
    elif suffix in {".txt", ".md", ".csv"}:
        kind, chunks = "text", parse_text(file_path)
    else:
        raise ValueError(f"暂不支持的材料格式：{file_path.name}")

    return Material(
        source=file_path.name,
        kind=kind,
        chunks=tuple(chunks),
        text=material_text(chunks),
    )
