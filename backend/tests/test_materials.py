"""ai.materials 的解析契约测试：结构保留 + 引用可回溯 + 数字不带小数点尾巴。

这些不依赖模型，纯确定性，跑得飞快，用来锁住「材料解析」这一层的行为。
"""

from __future__ import annotations

import sys
from pathlib import Path

import pytest
from docx import Document
from openpyxl import Workbook

BACKEND_ROOT = Path(__file__).resolve().parents[1]
if str(BACKEND_ROOT) not in sys.path:
    sys.path.insert(0, str(BACKEND_ROOT))

from ai.materials import load_material  # noqa: E402


def _make_xlsx(path: Path) -> None:
    book = Workbook()
    sheet = book.active
    sheet.title = "签到表"
    sheet.append(["序号", "姓名", "单位", "签到时间"])
    sheet.append([1, "张三", "文学院", "09:12"])
    sheet.append([2, "李四", "计算机学院", "09:20"])
    book.save(path)


def _make_docx(path: Path) -> None:
    doc = Document()
    doc.add_paragraph("本次开放日到场200人。")
    table = doc.add_table(rows=2, cols=2)
    table.rows[0].cells[0].text = "项目"
    table.rows[0].cells[1].text = "数值"
    table.rows[1].cells[0].text = "到场人数"
    table.rows[1].cells[1].text = "126"
    doc.save(path)


def test_xlsx_keeps_header_rows_and_numbers(tmp_path: Path) -> None:
    path = tmp_path / "签到表.xlsx"
    _make_xlsx(path)

    material = load_material(path)

    assert material.kind == "xlsx"
    assert "【签到表.xlsx · 签到表】" in material.text       # 材料名 · 工作表名
    assert "序号 | 姓名 | 单位 | 签到时间" in material.text    # 表头保留
    assert "1 | 张三 | 文学院 | 09:12" in material.text        # 行结构与列顺序保留

    # 每条数据行都能回溯到工作表 + 行号
    row_chunks = [c for c in material.chunks if c.kind == "table-row"]
    assert row_chunks[0].sheet == "签到表"
    assert row_chunks[0].row == 2

    # 给一段引文，能定位回具体行（这是「证据可回溯」的最小保证）
    hit = material.locate("2 | 李四 | 计算机学院 | 09:20")
    assert hit is not None and hit.row == 3


def test_docx_table_and_paragraph_both_kept(tmp_path: Path) -> None:
    path = tmp_path / "活动通知.docx"
    _make_docx(path)

    material = load_material(path)

    assert material.kind == "docx"
    assert "本次开放日到场200人。" in material.text
    assert "项目 | 数值" in material.text
    assert "到场人数 | 126" in material.text
    assert material.locate("到场人数 | 126") is not None


def test_integer_cells_have_no_decimal_suffix(tmp_path: Path) -> None:
    path = tmp_path / "报名统计.xlsx"
    book = Workbook()
    sheet = book.active
    sheet.append(["口径", "人数"])
    sheet.append(["报名", 200])
    sheet.append(["实际到场", 126.0])
    book.save(path)

    text = load_material(path).text

    assert "报名 | 200" in text
    assert "实际到场 | 126" in text


def test_unsupported_or_legacy_format_is_a_readable_error(tmp_path: Path) -> None:
    legacy = tmp_path / "签到表.xls"
    legacy.write_bytes(b"not a real xls")

    with pytest.raises(ValueError, match="另存为 .xlsx"):
        load_material(legacy)

    with pytest.raises(ValueError, match="暂不支持"):
        load_material(tmp_path / "材料.pdf")
