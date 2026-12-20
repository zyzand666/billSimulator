from __future__ import annotations

import argparse
import datetime as dt
import json
import math
import os
import re
import zipfile
from collections import Counter
from decimal import Decimal
from pathlib import Path
from typing import Iterable
from xml.etree import ElementTree as ET

from docx import Document
from docx.table import Table
from docx.text.paragraph import Paragraph
from docx.oxml.ns import qn
import openpyxl
import pdfplumber


XSD_NS = "http://www.w3.org/2001/XMLSchema"
NS = {"xs": XSD_NS}
HEADING_STYLE_RE = re.compile(r"(?i)(heading|标题)\s*(\d+)?")
CN_HEADING_RE = re.compile(
    r"^(第[一二三四五六七八九十百零〇]+[章节篇]|"
    r"[0-9]+(?:\.[0-9]+){0,5}[、.\s])"
)


def clean_text(value: object) -> str:
    if value is None:
        return ""
    text = str(value).replace("\u00a0", " ").replace("\r\n", "\n")
    text = text.replace("\r", "\n")
    text = re.sub(r"[ \t]+", " ", text)
    text = re.sub(r"\n{3,}", "\n\n", text)
    return text.strip()


def md_cell(value: object) -> str:
    text = clean_text(value)
    return (
        text.replace("\\", "\\\\")
        .replace("|", "\\|")
        .replace("\n", "<br>")
    )


def safe_name(name: str) -> str:
    value = re.sub(r'[<>:"/\\|?*\x00-\x1f]', "_", name).strip(" .")
    return value or "未命名"


def relative_link(from_file: Path, target_file: Path) -> str:
    return Path(os.path.relpath(target_file, from_file.parent)).as_posix()


def unique(values: Iterable[str]) -> list[str]:
    result: list[str] = []
    seen: set[str] = set()
    for value in values:
        if value not in seen:
            seen.add(value)
            result.append(value)
    return result


def markdown_table(rows: list[list[object]]) -> str:
    if not rows:
        return ""

    max_cols = max((len(row) for row in rows), default=0)
    if max_cols == 0:
        return ""

    normalized = [
        [md_cell(row[index]) if index < len(row) else "" for index in range(max_cols)]
        for row in rows
    ]
    headers = [value or f"列{index + 1}" for index, value in enumerate(normalized[0])]
    lines = [
        "| " + " | ".join(headers) + " |",
        "| " + " | ".join(["---"] * max_cols) + " |",
    ]
    for row in normalized[1:]:
        if any(cell for cell in row):
            lines.append("| " + " | ".join(row) + " |")
    return "\n".join(lines)


def width_limited_records(rows: list[list[object]], start_row: int) -> str:
    if not rows:
        return ""
    headers = [clean_text(value) or f"列{index + 1}" for index, value in enumerate(rows[0])]
    parts: list[str] = []
    for row_index, row in enumerate(rows[1:], start=start_row + 1):
        values = []
        for index, header in enumerate(headers):
            value = clean_text(row[index]) if index < len(row) else ""
            if value:
                values.append(f"- {header}：{value}")
        if values:
            parts.append(f"### 第 {row_index} 行\n\n" + "\n".join(values))
    return "\n\n".join(parts)


def docx_page_count(path: Path) -> int | None:
    try:
        with zipfile.ZipFile(path) as archive:
            app_xml = archive.read("docProps/app.xml")
        root = ET.fromstring(app_xml)
        for element in root.iter():
            if element.tag.endswith("}Pages") and element.text:
                return int(element.text)
    except Exception:
        return None
    return None


def extract_docx_images(path: Path, asset_root: Path) -> list[Path]:
    asset_root.mkdir(parents=True, exist_ok=True)
    extracted: list[Path] = []
    try:
        with zipfile.ZipFile(path) as archive:
            media_names = sorted(
                name
                for name in archive.namelist()
                if name.startswith("word/media/") and not name.endswith("/")
            )
            for index, name in enumerate(media_names, start=1):
                original_name = Path(name).name
                extension = Path(original_name).suffix or ".bin"
                target = asset_root / f"image-{index:03d}{extension}"
                target.write_bytes(archive.read(name))
                extracted.append(target)
    except zipfile.BadZipFile:
        return []
    return extracted


def paragraph_markdown(paragraph: Paragraph) -> str:
    text = clean_text(paragraph.text)
    if not text:
        return ""

    style_name = clean_text(paragraph.style.name if paragraph.style else "")
    heading_match = HEADING_STYLE_RE.search(style_name)
    if heading_match:
        try:
            level = int(heading_match.group(2) or "1")
        except ValueError:
            level = 1
        level = min(max(level + 1, 2), 6)
        return f"{'#' * level} {text}"

    p_pr = paragraph._p.pPr
    is_list = False
    if p_pr is not None and p_pr.numPr is not None:
        is_list = True
    if "list" in style_name.lower() or "列表" in style_name:
        is_list = True
    if is_list:
        return f"- {text}"

    return text


def nested_table_markdown(table: Table, parent: object) -> str:
    rows: list[list[object]] = []
    for row in table.rows:
        values: list[object] = []
        for cell in row.cells:
            text_parts: list[str] = []
            for block in iter_docx_blocks(cell, parent):
                if block:
                    text_parts.append(block)
            values.append("\n".join(text_parts))
        rows.append(values)

    while rows and not any(clean_text(value) for value in rows[-1]):
        rows.pop()
    if not rows:
        return ""

    max_cols = max(
        (
            max(
                (index + 1 for index, value in enumerate(row) if clean_text(value)),
                default=0,
            )
            for row in rows
        ),
        default=0,
    )
    if max_cols == 0:
        return ""
    trimmed = [
        [clean_text(value) if index < len(row) else "" for index, value in enumerate(row[:max_cols])]
        for row in rows
    ]
    first_nonempty = next(
        (index for index, row in enumerate(trimmed) if any(row)),
        0,
    )
    table_rows = trimmed[first_nonempty:]
    if max_cols > 20:
        return width_limited_records(table_rows, first_nonempty)
    return markdown_table(table_rows)


def iter_docx_blocks(parent: object, document: Document) -> Iterable[str]:
    if hasattr(parent, "element") and hasattr(parent.element, "body"):
        element = parent.element.body
    else:
        element = parent._tc

    for child in element.iterchildren():
        if child.tag == qn("w:p"):
            result = paragraph_markdown(Paragraph(child, document))
            if result:
                yield result
        elif child.tag == qn("w:tbl"):
            result = nested_table_markdown(Table(child, document), document)
            if result:
                yield result


def convert_docx(
    source: Path,
    output: Path,
    asset_root: Path,
    display_source: Path | None = None,
) -> dict[str, object]:
    document = Document(source)
    source_label = display_source or source
    pages = docx_page_count(source)
    images = extract_docx_images(source, asset_root)
    blocks = [block for block in iter_docx_blocks(document, document) if block]
    paragraph_count = len(document.paragraphs)
    table_count = len(document.tables)
    char_count = sum(len(clean_text(block)) for block in blocks)

    metadata_rows = [
        ["源文件", source_label.as_posix()],
        ["文档类型", "Word"],
        ["段落数", paragraph_count],
        ["表格数", table_count],
        ["页数", pages if pages is not None else "未能从文档属性读取"],
        ["图片数", len(images)],
        ["转换说明", "按文档正文顺序提取；复杂文本框、批注和部分浮动对象可能未完全保留，原始文档仍为准。"],
    ]

    parts = [
        f"# {source.stem}",
        markdown_table(metadata_rows),
        "\n\n".join(blocks),
    ]

    if images:
        image_lines = ["## 嵌入图片资源"]
        for image in images:
            link = relative_link(output, image)
            label = image.name
            if image.suffix.lower() in {".png", ".jpg", ".jpeg", ".gif", ".bmp", ".webp"}:
                image_lines.append(f"![{label}](<{link}>)")
            else:
                image_lines.append(f"- [{label}](<{link}>)")
        parts.append("\n\n".join(image_lines))

    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_text("\n\n".join(part for part in parts if part).strip() + "\n", encoding="utf-8")

    return {
        "source": source,
        "display_source": source_label,
        "intermediate_source": source,
        "output": output,
        "type": "word",
        "paragraphs": paragraph_count,
        "tables": table_count,
        "pages": pages,
        "images": len(images),
        "characters": char_count,
    }


def cell_value(cell: openpyxl.cell.cell.Cell) -> str:
    value = cell.value
    if value is None:
        return ""
    if isinstance(value, dt.datetime):
        return value.isoformat(sep=" ", timespec="seconds")
    if isinstance(value, dt.date):
        return value.isoformat()
    if isinstance(value, dt.time):
        return value.isoformat(timespec="seconds")
    if isinstance(value, Decimal):
        return format(value, "f")
    if isinstance(value, float) and math.isnan(value):
        return ""
    if isinstance(value, float) and value.is_integer():
        return str(int(value))
    return clean_text(value)


def convert_xlsx(
    source: Path,
    output: Path,
    display_source: Path | None = None,
) -> dict[str, object]:
    workbook = openpyxl.load_workbook(source, data_only=False, read_only=False)
    source_label = display_source or source
    sections: list[str] = []
    total_rows = 0
    total_nonempty = 0
    total_tables = 0

    for sheet in workbook.worksheets:
        sheet_rows: list[list[str]] = []
        original_row_numbers: list[int] = []
        used_cols = 0

        for row in sheet.iter_rows():
            values = [cell_value(cell) for cell in row]
            last_nonempty = max(
                (index + 1 for index, value in enumerate(values) if value),
                default=0,
            )
            if last_nonempty == 0:
                continue
            trimmed = values[:last_nonempty]
            used_cols = max(used_cols, last_nonempty)
            sheet_rows.append(trimmed)
            original_row_numbers.append(row[0].row)

        total_rows += sheet.max_row
        nonempty_count = sum(1 for row in sheet_rows for value in row if value)
        total_nonempty += nonempty_count

        state = "隐藏" if sheet.sheet_state != "visible" else "可见"
        sections.append(
            f"## 工作表：{sheet.title}\n\n"
            f"- 状态：{state}\n"
            f"- 使用范围：{sheet.max_row} 行 × {max(sheet.max_column, used_cols)} 列\n"
            f"- 有效数据行：{len(sheet_rows)}\n"
            f"- 非空单元格：{nonempty_count}"
        )

        if not sheet_rows:
            sections.append("_该工作表没有可提取的单元格内容。_")
            continue

        numbered_rows = [
            [f"第 {row_number} 行"] + row
            for row_number, row in zip(original_row_numbers, sheet_rows)
        ]
        max_cols = max(len(row) for row in numbered_rows)
        if max_cols <= 21:
            sections.append(markdown_table(numbered_rows))
        else:
            sections.append(width_limited_records(numbered_rows, 0))
        total_tables += 1

    metadata = markdown_table(
        [
            ["源文件", source_label.as_posix()],
            ["文档类型", "Excel"],
            ["工作表数", len(workbook.sheetnames)],
            ["有效数据行统计", total_rows],
            ["非空单元格", total_nonempty],
            ["转换说明", "按工作表逐行提取；合并单元格值保留在左上单元格，空白格式单元格不输出。"],
        ]
    )
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_text(
        "\n\n".join([f"# {source.stem}", metadata] + sections).strip() + "\n",
        encoding="utf-8",
    )

    return {
        "source": source,
        "display_source": source_label,
        "intermediate_source": source,
        "output": output,
        "type": "excel",
        "sheets": len(workbook.sheetnames),
        "rows": total_rows,
        "cells": total_nonempty,
        "tables": total_tables,
    }


def convert_pdf(source: Path, output: Path) -> dict[str, object]:
    pages: list[str] = []
    empty_pages: list[int] = []
    char_count = 0

    with pdfplumber.open(source) as pdf:
        page_count = len(pdf.pages)
        for page_number, page in enumerate(pdf.pages, start=1):
            text = clean_text(page.extract_text(x_tolerance=2, y_tolerance=3) or "")
            char_count += len(text)
            if not text:
                empty_pages.append(page_number)
                text = "_本页未提取到文字，可能为纯图片页；请以原 PDF 为准。_"
            pages.append(f"## 第 {page_number} 页\n\n{text}")

    metadata = markdown_table(
        [
            ["源文件", source.as_posix()],
            ["文档类型", "PDF"],
            ["页数", page_count],
            ["提取字符数", char_count],
            ["无文字页", ", ".join(map(str, empty_pages)) if empty_pages else "无"],
            ["转换说明", "按页提取文字层；图表、版式和复杂表格请以原 PDF 对照。"],
        ]
    )
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_text(
        "\n\n".join([f"# {source.stem}", metadata] + pages).strip() + "\n",
        encoding="utf-8",
    )

    return {
        "source": source,
        "output": output,
        "type": "pdf",
        "pages": page_count,
        "characters": char_count,
        "empty_pages": empty_pages,
    }


def convert_text(source: Path, output: Path) -> dict[str, object]:
    text = source.read_text(encoding="utf-8-sig", errors="replace")
    content = f"# {source.stem}\n\n源文件：`{source.as_posix()}`\n\n{text.strip()}\n"
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_text(content, encoding="utf-8")
    return {
        "source": source,
        "output": output,
        "type": "text",
        "characters": len(text),
    }


def restriction_summary(element: ET.Element) -> str:
    restriction = element.find(".//xs:restriction", NS)
    if restriction is None:
        return ""
    values: list[str] = []
    base = restriction.get("base")
    if base:
        values.append(f"base={base}")
    for child in restriction:
        local = child.tag.split("}")[-1]
        if local in {
            "length",
            "minLength",
            "maxLength",
            "minInclusive",
            "maxInclusive",
            "minExclusive",
            "maxExclusive",
            "totalDigits",
            "fractionDigits",
            "pattern",
            "whiteSpace",
        }:
            values.append(f"{local}={child.get('value', '')}")
    enumerations = [
        child.get("value", "")
        for child in restriction.findall("xs:enumeration", NS)
    ]
    if enumerations:
        values.append("枚举=" + " / ".join(enumerations))
    return "; ".join(values)


def documentation(element: ET.Element) -> str:
    doc = element.find(".//xs:annotation/xs:documentation", NS)
    return clean_text("".join(doc.itertext()) if doc is not None else "")


def element_signature(element: ET.Element) -> str:
    name = element.get("ref") or element.get("name") or "(匿名元素)"
    type_name = element.get("type")
    min_occurs = element.get("minOccurs", "1")
    max_occurs = element.get("maxOccurs", "1")
    values = [f"`{name}`", f"min={min_occurs}", f"max={max_occurs}"]
    if type_name:
        values.append(f"type=`{type_name}`")
    if element.get("ref"):
        values.append(f"ref=`{element.get('ref')}`")
    return " | ".join(values)


def convert_xsd(
    source: Path,
    output: Path,
    direction: str,
) -> dict[str, object]:
    root = ET.parse(source).getroot()
    global_elements = {
        element.get("name"): element
        for element in root.findall("xs:element", NS)
        if element.get("name")
    }
    global_simple_types = {
        simple_type.get("name"): simple_type
        for simple_type in root.findall("xs:simpleType", NS)
        if simple_type.get("name")
    }
    global_complex_types = {
        complex_type.get("name"): complex_type
        for complex_type in root.findall("xs:complexType", NS)
        if complex_type.get("name")
    }

    outline: list[str] = []
    visited_stack: set[str] = set()
    element_count = 0

    def append_element(element: ET.Element, level: int) -> None:
        nonlocal element_count
        element_count += 1
        indent = "  " * level
        signature = element_signature(element)
        note = documentation(element)
        line = f"{indent}- {signature}"
        if note:
            line += f"；说明：{note}"

        local_simple = element.find("xs:simpleType", NS)
        local_complex = element.find("xs:complexType", NS)
        type_name = element.get("type", "")
        restrictions = ""
        if local_simple is not None:
            restrictions = restriction_summary(local_simple)
        elif type_name.split(":")[-1] in global_simple_types:
            restrictions = restriction_summary(global_simple_types[type_name.split(":")[-1]])
        if restrictions:
            line += f"；约束：{restrictions}"
        outline.append(line)

        if local_complex is not None:
            visit_complex(local_complex, level + 1)
            return
        if type_name.split(":")[-1] in global_complex_types:
            type_key = f"type:{type_name.split(':')[-1]}"
            if type_key not in visited_stack:
                visited_stack.add(type_key)
                visit_complex(global_complex_types[type_name.split(":")[-1]], level + 1)
                visited_stack.remove(type_key)

        ref_name = element.get("ref")
        if ref_name and ref_name in global_elements and ref_name not in visited_stack:
            visited_stack.add(ref_name)
            append_element(global_elements[ref_name], level)
            visited_stack.remove(ref_name)

    def visit_complex(complex_type: ET.Element, level: int) -> None:
        def visit_container(container: ET.Element, child_level: int) -> None:
            for child in container:
                local_name = child.tag.split("}")[-1]
                if local_name == "element":
                    append_element(child, child_level)
                elif local_name in {
                    "sequence",
                    "choice",
                    "all",
                    "complexContent",
                    "simpleContent",
                    "extension",
                    "restriction",
                }:
                    visit_container(child, child_level)

        visit_container(complex_type, level)

    root_element = global_elements.get("Document")
    if root_element is not None:
        visited_stack.add("Document")
        append_element(root_element, 0)
        visited_stack.remove("Document")
    else:
        for name in sorted(global_elements):
            if name not in visited_stack:
                visited_stack.add(name)
                append_element(global_elements[name], 0)
                visited_stack.remove(name)

    type_rows: list[list[object]] = []
    for name in sorted(global_simple_types):
        summary = restriction_summary(global_simple_types[name])
        type_rows.append([name, "simpleType", summary])
    for name in sorted(global_complex_types):
        description = documentation(global_complex_types[name])
        type_rows.append([name, "complexType", description])

    message_code = source.stem
    parts = [
        f"# {message_code}",
        markdown_table(
            [
                ["源文件", source.as_posix()],
                ["方向", "上行" if direction == "up" else "下行"],
                ["全局元素数", len(global_elements)],
                ["全局简单类型数", len(global_simple_types)],
                ["全局复杂类型数", len(global_complex_types)],
                ["构造成员引用数", element_count],
            ]
        ),
        "## 根结构",
        "\n".join(outline) if outline else "_未识别到可展开的根结构。_",
    ]

    if type_rows:
        parts.extend(
            [
                "## 全局类型与约束",
                markdown_table([["类型名", "类型", "约束或说明"]] + type_rows),
            ]
        )

    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_text("\n\n".join(parts).strip() + "\n", encoding="utf-8")
    return {
        "source": source,
        "output": output,
        "type": "xsd",
        "direction": direction,
        "elements": len(global_elements),
        "simple_types": len(global_simple_types),
        "references": element_count,
    }


def conversion_rows(records: list[dict[str, object]]) -> list[list[object]]:
    rows: list[list[object]] = [
        ["类别", "源文件", "Markdown", "规模/说明"]
    ]
    for record in records:
        record_type = record["type"]
        source = Path(record.get("display_source", record["source"]))
        output = Path(record["output"])
        if record_type == "word":
            size = (
                f"段落 {record['paragraphs']}，表格 {record['tables']}，"
                f"图片 {record['images']}，页数 {record['pages'] or '未知'}"
            )
        elif record_type == "excel":
            size = f"工作表 {record['sheets']}，行 {record['rows']}，有效单元格 {record['cells']}"
        elif record_type == "pdf":
            size = f"页数 {record['pages']}，字符 {record['characters']}"
        elif record_type == "text":
            size = f"字符 {record['characters']}"
        elif record_type == "xsd":
            size = f"元素 {record['elements']}，引用 {record['references']}"
        else:
            size = ""
        rows.append(
            [
                record_type,
                source.as_posix(),
                f"[{output.stem}](<{output.name}>)",
                size,
            ]
        )
    return rows


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--source-root", required=True)
    parser.add_argument("--converted-root", required=True)
    parser.add_argument("--output-root", required=True)
    args = parser.parse_args()

    source_root = Path(args.source_root).resolve()
    converted_root = Path(args.converted_root).resolve()
    output_root = Path(args.output_root).resolve()
    output_root.mkdir(parents=True, exist_ok=True)

    records: list[dict[str, object]] = []
    errors: list[dict[str, str]] = []

    word_sources = sorted(source_root.rglob("*.docx"))
    if converted_root.exists():
        word_sources.extend(sorted(converted_root.rglob("*.docx")))
    for source in word_sources:
        base = converted_root if converted_root in source.parents else source_root
        relative = source.relative_to(base).with_suffix(".md")
        output = output_root / relative
        asset_root = output_root / "_assets" / source.stem
        display_source = (
            source_root / source.relative_to(converted_root).with_suffix(".doc")
            if converted_root in source.parents
            else source
        )
        try:
            records.append(convert_docx(source, output, asset_root, display_source))
            print(f"[WORD] {relative}")
        except Exception as exc:
            errors.append({"file": str(source), "type": "word", "error": str(exc)})
            print(f"[WORD-FAIL] {source}: {exc}")

    excel_sources = sorted(source_root.rglob("*.xlsx"))
    if converted_root.exists():
        excel_sources.extend(sorted(converted_root.rglob("*.xlsx")))
    for source in excel_sources:
        base = converted_root if converted_root in source.parents else source_root
        relative = source.relative_to(base).with_suffix(".md")
        output = output_root / relative
        display_source = (
            source_root / source.relative_to(converted_root).with_suffix(".xls")
            if converted_root in source.parents
            else source
        )
        try:
            records.append(convert_xlsx(source, output, display_source))
            print(f"[EXCEL] {relative}")
        except Exception as exc:
            errors.append({"file": str(source), "type": "excel", "error": str(exc)})
            print(f"[EXCEL-FAIL] {source}: {exc}")

    for source in sorted(source_root.rglob("*.pdf")):
        relative = source.relative_to(source_root).with_suffix(".md")
        output = output_root / relative
        try:
            records.append(convert_pdf(source, output))
            print(f"[PDF] {relative}")
        except Exception as exc:
            errors.append({"file": str(source), "type": "pdf", "error": str(exc)})
            print(f"[PDF-FAIL] {source}: {exc}")

    for source in sorted(source_root.rglob("*.txt")):
        relative = source.relative_to(source_root).with_suffix(".md")
        output = output_root / relative
        try:
            records.append(convert_text(source, output))
            print(f"[TEXT] {relative}")
        except Exception as exc:
            errors.append({"file": str(source), "type": "text", "error": str(exc)})
            print(f"[TEXT-FAIL] {source}: {exc}")

    xsd_records: list[dict[str, object]] = []
    for source in sorted(source_root.rglob("*.xsd")):
        relative_source = source.relative_to(source_root)
        direction = "up" if "\\up\\" in str(relative_source).lower() or "/up/" in relative_source.as_posix().lower() else "down"
        output = output_root / relative_source.with_suffix(".md")
        try:
            record = convert_xsd(source, output, direction)
            records.append(record)
            xsd_records.append(record)
        except Exception as exc:
            errors.append({"file": str(source), "type": "xsd", "error": str(exc)})
            print(f"[XSD-FAIL] {source}: {exc}")

    if xsd_records:
        catalog_output = output_root / "报文校验文件（Schema）" / "Schema字段约束总索引.md"
        catalog_rows: list[list[object]] = [
            ["方向", "报文编号", "元素数", "简单类型数", "字段引用数", "Markdown"]
        ]
        for record in xsd_records:
            output = Path(record["output"])
            link = relative_link(catalog_output, output)
            catalog_rows.append(
                [
                    record["direction"],
                    Path(record["source"]).stem,
                    record["elements"],
                    record["simple_types"],
                    record["references"],
                    f"[{Path(record['source']).stem}](<{link}>)",
                ]
            )
        catalog_output.parent.mkdir(parents=True, exist_ok=True)
        catalog_output.write_text(
            "# 报文校验文件 Schema 字段约束总索引\n\n"
            "本索引逐一解析当前资料包中的上行和下行 XSD，并按根元素展开字段路径、"
            "出现次数、数据类型和简单类型约束。XSD 仅描述结构与数据类型，业务时序、"
            "状态和码值含义仍需结合接口分册、状态流转表、时序释义和基础数据清单核对。\n\n"
            "[查看跨报文聚合的高频字段与简单类型约束](<Schema业务字段总览.md>)\n\n"
            + markdown_table(catalog_rows)
            + "\n",
            encoding="utf-8",
        )

    type_counts = Counter(record["type"] for record in records)
    index_rows: list[list[object]] = [
        ["资料类别", "转换数量", "说明"],
        ["Word", type_counts.get("word", 0), "正文、标题、表格及嵌入图片"],
        ["Excel", type_counts.get("excel", 0), "逐工作表转换，保留原行号"],
        ["PDF", type_counts.get("pdf", 0), "按页提取文字层"],
        ["文本", type_counts.get("text", 0), "直接转换"],
        ["XSD", type_counts.get("xsd", 0), "每份 XSD 单独生成字段结构文档"],
    ]

    def linked_group(title: str, record_type: str) -> str:
        group = [record for record in records if record["type"] == record_type]
        if not group:
            return ""
        lines = [f"## {title}"]
        for record in group:
            output = Path(record["output"])
            link = relative_link(output_root / "索引.md", output)
            relative_source = Path(record.get("display_source", record["source"]))
            lines.append(f"- [{relative_source.name}](<{link}>)")
        return "\n".join(lines)

    index_parts = [
        "# 项目业务与接口约束 Markdown 资料库",
        "本目录将项目资料中的 Word、Excel、PDF、文本和 XSD 转换为可检索 Markdown。"
        "原始文件仍保留在 `项目业务与接口约束`，转换文档用于快速阅读、字段定位和后续开发参考。",
        markdown_table(index_rows),
        linked_group("业务指南与业务方案", "pdf"),
        linked_group("接口规范与文件格式", "word"),
        linked_group("Excel 数据表", "excel"),
        linked_group("文本说明", "text"),
        "- [票据业务知识地图](<业务知识地图.md>)",
        "- [Schema 字段约束总索引](<报文校验文件（Schema）/Schema字段约束总索引.md>)",
        "- [Schema 业务字段总览](<报文校验文件（Schema）/Schema业务字段总览.md>)",
        "## 转换准确性说明\n\n"
        "Word 转换保留正文段落、标题样式、表格和嵌入图片资源。复杂文本框、批注、"
        "域代码、特殊公式或浮动图形可能无法在 Markdown 中原样表达；涉及关键约束时"
        "应对照原始 Word。PDF 转换依赖文字层，纯图片页会明确标注。Excel 转换保留"
        "有效单元格和工作表名称，但不等同于原工作簿的公式计算和视觉布局。",
    ]

    if errors:
        error_lines = ["## 未转换文件"]
        for error in errors:
            error_lines.append(
                f"- `{error['file']}`：{error['type']}，{error['error']}"
            )
        index_parts.append("\n".join(error_lines))
    else:
        index_parts.append("## 转换完整性\n\n所有已盘点文件均已完成转换，未记录失败项。")

    (output_root / "索引.md").write_text(
        "\n\n".join(part for part in index_parts if part).strip() + "\n",
        encoding="utf-8",
    )

    manifest = {
        "generated_at": dt.datetime.now().astimezone().isoformat(timespec="seconds"),
        "source_root": str(source_root),
        "converted_root": str(converted_root),
        "output_root": str(output_root),
        "counts": dict(type_counts),
        "errors": errors,
        "records": [
            {
                key: str(value) if isinstance(value, Path) else value
                for key, value in record.items()
                if key not in {"display_source", "intermediate_source"}
            }
            | {
                "display_source": str(record.get("display_source", record["source"])),
                "intermediate_source": (
                    str(record["intermediate_source"])
                    if "intermediate_source" in record
                    else None
                ),
            }
            for record in records
        ],
    }
    (output_root / "转换清单.json").write_text(
        json.dumps(manifest, ensure_ascii=False, indent=2),
        encoding="utf-8",
    )

    print(f"Converted records: {len(records)}")
    print(f"Errors: {len(errors)}")
    print(f"Output: {output_root}")
    if errors:
        raise SystemExit(1)


if __name__ == "__main__":
    main()
