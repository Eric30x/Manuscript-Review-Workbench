"""Edit the visible body text of a DOCX while keeping its document structure."""

from bisect import bisect_right
from difflib import SequenceMatcher
from io import BytesIO
from pathlib import Path

from docx import Document
from docx.oxml import OxmlElement
from docx.text.paragraph import Paragraph
from docx.text.run import Run


def _edit_paragraph(paragraph: Paragraph, replacement: str) -> None:
    original = paragraph.text
    if replacement and original.strip() == replacement:
        return
    if replacement:
        start = len(original) - len(original.lstrip())
        end = len(original.rstrip())
        replacement = original[:start] + replacement + original[end:]

    # Collect only the XML elements that contribute to paragraph.text. Other
    # elements, including drawings and page breaks in the same run, stay put.
    elements = []
    values = []
    starts = []
    ends = []
    offset = 0
    for run in paragraph._p.xpath("./w:r | ./w:hyperlink/w:r"):
        for element in run.xpath("w:br | w:cr | w:noBreakHyphen | w:ptab | w:t | w:tab"):
            value = str(element)
            if value:
                elements.append(element)
                values.append(value)
                starts.append(offset)
                offset += len(value)
                ends.append(offset)
    if not elements:
        paragraph.add_run(replacement)
        return

    # Process edits from right to left so the original offsets stay usable.
    edits = SequenceMatcher(None, original, replacement).get_opcodes()
    for tag, start, end, new_start, new_end in reversed(edits):
        if tag == "equal":
            continue
        first = min(bisect_right(ends, start), len(elements) - 1)
        last = max(first, bisect_right(ends, end - 1))
        for index in range(first, last + 1):
            left = max(0, start - starts[index])
            right = max(0, end - starts[index])
            inserted = replacement[new_start:new_end] if index == first else ""
            values[index] = values[index][:left] + inserted + values[index][right:]

    for element, value in zip(elements, values):
        if value != str(element):
            fragment = OxmlElement("w:r")
            Run(fragment, paragraph).text = value
            for child in list(fragment):
                element.addprevious(child)
            element.getparent().remove(element)


def edit_docx(path: Path, new_paragraphs: list[str]) -> bytes:
    raw = path.read_bytes()
    document = Document(BytesIO(raw))
    visible = [paragraph for paragraph in document.paragraphs if paragraph.text.strip()]
    before = [paragraph.text.strip() for paragraph in visible]
    after = [text.replace("\r\n", "\n").replace("\r", "\n") for text in new_paragraphs]
    if before == after:
        return raw

    for tag, start, end, new_start, new_end in SequenceMatcher(None, before, after, autojunk=False).get_opcodes():
        if tag == "equal":
            continue
        paired = min(end - start, new_end - new_start)
        for index in range(paired):
            _edit_paragraph(visible[start + index], after[new_start + index])
        for paragraph in visible[start + paired:end]:
            # The paragraph may also contain an image, bookmark or section break.
            _edit_paragraph(paragraph, "")
        for text in after[new_start + paired:new_end]:
            if end < len(visible):
                visible[end].insert_paragraph_before(text)
            else:
                document.add_paragraph(text)

    buffer = BytesIO()
    document.save(buffer)
    return buffer.getvalue()
