#!/usr/bin/env python3
"""Audit Java comments for both structural presence and useful content."""

from __future__ import annotations

import argparse
import re
from pathlib import Path


TYPE_RE = re.compile(
    r"^\s*(?:(?:public|protected|private|static|final|abstract|sealed|non-sealed)\s+)*"
    r"(?P<kind>class|interface|enum|record)\s+(?P<name>[A-Za-z_$][\w$]*)"
)
METHOD_RE = re.compile(
    r"^(?P<indent>\s{4,})(?:(?:public|protected|private|static|final|synchronized|abstract|default|native)\s+)*"
    r"(?:(?:[A-Za-z_$][\w$]*(?:\s*<[^;{}()]*>)?(?:\[\])?)\s+)?"
    r"(?P<name>[A-Za-z_$][\w$]*)\s*\("
)
CONTROL_NAMES = {"if", "for", "while", "switch", "catch", "new", "return", "throw"}
BANNED_METHOD_TEXT = (
    "方法输入",
    "方法处理结果",
    "执行 `",
    "实现 `",
    "根据调用方参数完成",
    "从当前业务上下文读取或派生",
    "相关处理",
    "完成输入转换、业务协作和结果返回",
)
CORE_MIN_LINE_COMMENTS = {
    "BillAmountRules.java": 2,
    "InboundMessageService.java": 4,
    "TransportHeaderCodec.java": 8,
    "SecureXmlMessageParser.java": 5,
    "XsdValidationService.java": 5,
    "OutboxDispatcher.java": 3,
    "ApprovalOrchestrationService.java": 5,
    "Cim004ResponseService.java": 7,
    "RecourseService.java": 10,
    "RecourseResponsibilityService.java": 6,
    "PaymentService.java": 8,
}


def doc_bounds(lines: list[str], declaration_index: int) -> tuple[int, int] | None:
    cursor = declaration_index - 1
    while cursor >= 0 and (
        lines[cursor].strip().startswith("@") or not lines[cursor].strip()
    ):
        cursor -= 1
    if cursor < 0 or lines[cursor].strip() != "*/":
        return None
    end = cursor
    cursor -= 1
    while cursor >= 0 and lines[cursor].strip() not in {"/*", "/**"}:
        cursor -= 1
    if cursor < 0:
        return None
    return cursor, end


def doc_text(lines: list[str], bounds: tuple[int, int]) -> str:
    return "\n".join(lines[bounds[0] : bounds[1] + 1])


def method_declaration(lines: list[str], index: int) -> tuple[str, int] | None:
    declaration_lines = [lines[index]]
    end = index
    while not re.search(r"\)\s*(?:throws [^{]+)?(?:\{|;)\s*$", " ".join(declaration_lines)):
        end += 1
        if end >= len(lines) or end > index + 30:
            return None
        declaration_lines.append(lines[end].strip())
    return " ".join(declaration_lines), end


def parameter_names(declaration: str) -> list[str]:
    open_index = declaration.find("(")
    close_index = declaration.rfind(")")
    if open_index < 0 or close_index <= open_index:
        return []
    names: list[str] = []
    current = ""
    depth = 0
    for char in declaration[open_index + 1 : close_index] + ",":
        if char == "<":
            depth += 1
        elif char == ">":
            depth -= 1
        if char == "," and depth == 0:
            match = re.search(r"([A-Za-z_$][\w$]*)\s*$", current.strip())
            if match:
                names.append(match.group(1))
            current = ""
        else:
            current += char
    return names


def return_type(declaration: str, method_name: str, class_name: str) -> str:
    if method_name == class_name:
        return ""
    if re.search(rf"\b{re.escape(method_name)}\s*\(", declaration) and not re.search(
        rf"\b[a-zA-Z_$][\w$<>?,.\[\]]*\s+{re.escape(method_name)}\s*\(", declaration
    ):
        return ""
    before = declaration[: declaration.find("(")]
    before = re.sub(
        r"^\s*(?:(?:public|protected|private|static|final|synchronized|abstract|default|native)\s+)+",
        "",
        before,
    ).strip()
    result = re.sub(r"\s+" + re.escape(method_name) + r"\s*$", "", before).strip()
    return "" if result == method_name else result


def audit(path: Path) -> list[str]:
    lines = path.read_text(encoding="utf-8").splitlines()
    problems: list[str] = []
    is_interface = any(
        re.match(r"^\s*(?:public\s+)?interface\s+", line) for line in lines
    )

    for index, line in enumerate(lines):
        type_match = TYPE_RE.match(line)
        if not type_match:
            continue
        bounds = doc_bounds(lines, index)
        if not bounds:
            problems.append(
                f"{path}:{index + 1}: type {type_match.group('name')} missing Javadoc"
            )
            continue
        text = doc_text(lines, bounds)
        if len(re.sub(r"[^\w\u4e00-\u9fff]", "", text)) < 80:
            problems.append(
                f"{path}:{index + 1}: type {type_match.group('name')} Javadoc is too short"
            )
        for marker in ("职责契约", "结构说明", "关键不变量"):
            if marker not in text:
                problems.append(
                    f"{path}:{index + 1}: type {type_match.group('name')} "
                    f"Javadoc missing {marker}"
                )

    index = 0
    while index < len(lines):
        match = METHOD_RE.match(lines[index])
        has_access_modifier = bool(
            re.match(r"^\s{4,}(?:public|protected|private)\s+", lines[index])
        )
        is_interface_method = (
            is_interface
            and len(lines[index]) - len(lines[index].lstrip()) == 4
            and not lines[index].strip().startswith(
                ("static ", "default ", "class ", "interface ", "enum ", "record ")
            )
        )
        if not has_access_modifier and not is_interface_method:
            index += 1
            continue
        if not match or match.group("name") in CONTROL_NAMES:
            index += 1
            continue
        parsed = method_declaration(lines, index)
        if not parsed:
            index += 1
            continue
        declaration, declaration_end = parsed
        method_name = match.group("name")
        if "=" in declaration[: declaration.find("(")]:
            index = declaration_end + 1
            continue
        bounds = doc_bounds(lines, index)
        if not bounds:
            problems.append(f"{path}:{index + 1}: method {method_name} missing Javadoc")
            index = declaration_end + 1
            continue
        text = doc_text(lines, bounds)
        for banned in BANNED_METHOD_TEXT:
            if banned in text:
                problems.append(
                    f"{path}:{index + 1}: method {method_name} contains generic text "
                    f"'{banned}'"
                )
        if "实现要点" not in text:
            problems.append(
                f"{path}:{index + 1}: method {method_name} missing implementation details"
            )
        for parameter in parameter_names(declaration):
            pattern = rf"@param\s+{re.escape(parameter)}\s+(\S.{{5,}})"
            if not re.search(pattern, text):
                problems.append(
                    f"{path}:{index + 1}: method {method_name} has missing or trivial "
                    f"@param {parameter}"
                )
        result = return_type(declaration, method_name, path.stem)
        if result and result != "void" and "@return" not in text:
            problems.append(
                f"{path}:{index + 1}: method {method_name} missing @return for {result}"
            )
        index = declaration_end + 1
    minimum_line_comments = CORE_MIN_LINE_COMMENTS.get(path.name)
    if minimum_line_comments is not None:
        actual = sum(1 for line in lines if re.match(r"^\s*//", line))
        if actual < minimum_line_comments:
            problems.append(
                f"{path}: core file has {actual} line comments; "
                f"at least {minimum_line_comments} key-line comments are required"
            )
    return problems


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("root", type=Path, nargs="?", default=Path("src/main/java"))
    args = parser.parse_args()
    problems = [problem for path in args.root.rglob("*.java") for problem in audit(path)]
    if problems:
        print("\n".join(problems))
        raise SystemExit(1)
    print("Java comment audit passed")


if __name__ == "__main__":
    main()
