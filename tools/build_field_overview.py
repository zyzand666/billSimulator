from __future__ import annotations

import argparse
import collections
import re
from pathlib import Path
from xml.etree import ElementTree as ET

from build_business_markdown import NS, clean_text, documentation, markdown_table, restriction_summary


def resolve_type(element: ET.Element) -> str:
    type_name = element.get("type")
    if type_name:
        return type_name
    local_simple = element.find("xs:simpleType", NS)
    local_complex = element.find("xs:complexType", NS)
    if local_simple is not None:
        return "匿名 simpleType"
    if local_complex is not None:
        return "匿名 complexType"
    return ""


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--source-root", required=True)
    parser.add_argument("--output-root", required=True)
    args = parser.parse_args()

    source_root = Path(args.source_root).resolve()
    output_root = Path(args.output_root).resolve()
    xsd_paths = sorted(source_root.rglob("*.xsd"))

    element_counts: collections.Counter[str] = collections.Counter()
    element_types: dict[str, set[str]] = collections.defaultdict(set)
    element_occurs: dict[str, set[str]] = collections.defaultdict(set)
    element_schemas: dict[str, set[str]] = collections.defaultdict(set)
    simple_types: dict[str, set[str]] = collections.defaultdict(set)
    simple_sources: dict[str, set[str]] = collections.defaultdict(set)
    message_roots: dict[str, list[str]] = {}

    for path in xsd_paths:
        root = ET.parse(path).getroot()
        relative = path.relative_to(source_root).as_posix()
        global_elements = {
            element.get("name"): element
            for element in root.findall("xs:element", NS)
            if element.get("name")
        }

        for element in root.findall("xs:element", NS):
            name = element.get("name")
            if not name:
                continue
            element_counts[name] += 1
            element_types[name].add(resolve_type(element))
            element_occurs[name].add(
                f"{element.get('minOccurs', '1')}..{element.get('maxOccurs', '1')}"
            )
            element_schemas[name].add(relative)

        for simple_type in root.findall("xs:simpleType", NS):
            name = simple_type.get("name")
            if not name:
                continue
            summary = restriction_summary(simple_type)
            simple_types[name].add(summary)
            simple_sources[name].add(relative)

        document = global_elements.get("Document")
        first_level: list[str] = []
        if document is not None:
            complex_type = document.find("xs:complexType", NS)
            sequence = complex_type.find("xs:sequence", NS) if complex_type is not None else None
            if sequence is not None:
                first_level = [
                    child.get("ref") or child.get("name")
                    for child in sequence.findall("xs:element", NS)
                    if child.get("ref") or child.get("name")
                ]
        message_roots[path.stem] = first_level

    high_frequency_rows: list[list[object]] = [
        ["字段名", "出现次数", "所属Schema数", "数据类型", "出现次数范围"]
    ]
    for name, count in element_counts.most_common(80):
        high_frequency_rows.append(
            [
                name,
                count,
                len(element_schemas[name]),
                " / ".join(sorted(element_types[name])),
                " / ".join(sorted(element_occurs[name])),
            ]
        )

    simple_type_rows: list[list[object]] = [
        ["类型名", "使用Schema数", "约束"]
    ]
    for name in sorted(simple_types):
        summaries = [value for value in simple_types[name] if value]
        simple_type_rows.append(
            [
                name,
                len(simple_sources[name]),
                "<br>".join(sorted(summaries)) or "无额外限制",
            ]
        )

    root_rows: list[list[object]] = [
        ["报文编号", "Document 一级成员"]
    ]
    for message_code, fields in sorted(message_roots.items()):
        root_rows.append(
            [
                message_code,
                ", ".join(fields) if fields else "未识别",
            ]
        )

    output = output_root / "报文校验文件（Schema）" / "Schema业务字段总览.md"
    content = "\n\n".join(
        [
            "# Schema 业务字段与约束总览",
            markdown_table(
                [
                    ["统计项", "结果"],
                    ["XSD 数量", len(xsd_paths)],
                    ["不同字段名", len(element_counts)],
                    ["不同简单类型名", len(simple_types)],
                    ["说明", "本总览从全部 XSD 聚合生成；字段出现次数不等于业务重要性。"],
                ]
            ),
            "## 高频字段",
            "以下字段按在 269 份 XSD 中出现的次数排序，适合优先抽象公共组件和数据库字段。",
            markdown_table(high_frequency_rows),
            "## 全局简单类型与约束",
            "同名类型在不同报文中的约束可能略有差异，因此同一类型名可能展示多组约束。"
            "实现时应以具体报文 XSD 的约束为准。",
            markdown_table(simple_type_rows),
            "## Document 一级成员",
            markdown_table(root_rows),
        ]
    )
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_text(content.strip() + "\n", encoding="utf-8")
    print(f"Wrote {output}")


if __name__ == "__main__":
    main()
