#!/usr/bin/env python3
"""Enrich every Java class, interface and enum with a concrete responsibility contract."""

from __future__ import annotations

import argparse
import re
from pathlib import Path


TYPE_RE = re.compile(
    r"^(?P<indent>\s*)(?:(?:public|protected|private|static|final|abstract|sealed|non-sealed)\s+)*"
    r"(?P<kind>class|interface|enum|record)\s+(?P<name>[A-Za-z_$][\w$]*)"
)


LAYER_NOTES = {
    "domain": (
        "数据载体边界：本类只保存数据库、Jackson 或内部调用传递的字段，"
        "通过 Lombok 提供访问器；跨字段金额、子票区间、状态和权属判断由业务服务统一完成。"
    ),
    "protocol": (
        "协议边界：字段解析和生成必须服从 191 字节传输头、方向 XSD、XML 安全限制和字段基数；"
        "本类不得绕过统一入站校验直接调用业务处理器。"
    ),
    "service": (
        "业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；"
        "事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。"
    ),
    "persistence": (
        "持久化边界：本类只声明 SQL 查询和写入契约，不自行组合跨表业务决策；"
        "条件更新的受影响行数由调用方用于存在性、幂等或并发冲突判断。"
    ),
    "web": (
        "HTTP 边界：本类只负责请求绑定、管理查询或服务调用，不直接访问数据库，"
        "也不替代服务层执行金额、状态和权属校验。"
    ),
    "config": (
        "配置边界：本类只描述进程级参数或装配基础组件，不承载票据业务状态；"
        "配置值缺失时应使用明确缺省值或在启动阶段快速失败。"
    ),
    "catalog": (
        "报文目录边界：本类维护报文编号、方向和 XSD 元数据，不参与具体业务状态判断；"
        "处理器仍必须按自身报文语义独立校验。"
    ),
}


INVARIANTS = {
    "domain": "金额和区间字段由服务层按 0.01 元单位校验，状态和权属不得由 DTO 自动推导。",
    "protocol": "长度、摘要、XSD、命名空间和外部实体限制必须先于业务字段使用。",
    "service": "状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。",
    "persistence": "SQL 的条件、排序和受影响行数是业务语义的一部分，Mapper 不得隐式改写调用方条件。",
    "web": "HTTP 层不得吞掉业务错误码；请求参数和服务返回值必须保持可追踪。",
    "config": "敏感凭据不得写入日志；运行参数应可通过外部配置覆盖。",
    "catalog": "同一报文编号和方向只能解析到明确的 XSD 定义。",
}


def package_layer(lines: list[str]) -> str | None:
    for line in lines:
        match = re.match(r"^\s*package\s+com\.finance\.billsim\.([a-z]+)", line)
        if match:
            return match.group(1)
    return None


def readable(name: str) -> str:
    return re.sub(r"(?<=[a-z0-9])([A-Z])", r" \1", name)


def type_label(name: str, kind: str) -> str:
    suffix_roles = (
        ("Controller", "HTTP 控制器"),
        ("Service", "业务服务"),
        ("Mapper", "持久化 Mapper"),
        ("XmlWriter", "XML 报文生成器"),
        ("XmlParser", "XML 报文解析器"),
        ("Record", "明细记录"),
        ("Request", "请求对象"),
        ("Result", "处理结果"),
        ("Response", "响应对象"),
        ("Properties", "配置对象"),
        ("Candidate", "候选对象"),
        ("Reference", "引用对象"),
    )
    for suffix, role in suffix_roles:
        if name.endswith(suffix):
            return role
    if kind == "enum":
        return "枚举取值"
    if kind == "interface":
        return "接口契约"
    return "类型"


def class_fields(lines: list[str], declaration_index: int) -> list[str]:
    fields: list[str] = []
    depth = 0
    started = False
    for line in lines[declaration_index:]:
        if not started:
            if "{" not in line:
                continue
            started = True
        depth += line.count("{") - line.count("}")
        match = re.match(
            r"^\s{4,}(?:private|protected)\s+(?:static\s+)?"
            r"[A-Za-z_$][\w$<>?, .\[\]]*\s+([A-Za-z_$][\w$]*)\s*(?:=|;|\()",
            line,
        )
        if match:
            fields.append(match.group(1))
        if started and depth <= 0:
            break
    return fields


def public_methods(lines: list[str], declaration_index: int, kind: str) -> list[str]:
    methods: list[str] = []
    depth = 0
    started = False
    for line in lines[declaration_index:]:
        if not started:
            if "{" not in line:
                continue
            started = True
        depth += line.count("{") - line.count("}")
        if kind == "interface":
            match = re.match(
                r"^\s{4}(?!static\b|default\b|class\b|interface\b|enum\b|record\b)"
                r"(?:[\w<>?,.\[\] ]+\s+)?([A-Za-z_$][\w$]*)\s*\(",
                line,
            )
        else:
            match = re.match(
                r"^\s{4}(?:public\s+)(?:static\s+)?(?:[\w<>?,.\[\] ]+\s+)?"
                r"([A-Za-z_$][\w$]*)\s*\(",
                line,
            )
        if match and match.group(1) not in {"if", "for", "while", "switch"}:
            methods.append(match.group(1))
        if started and depth <= 0:
            break
    return methods


def structure_sentence(
    lines: list[str], declaration_index: int, class_name: str, kind: str, layer: str
) -> str:
    fields = class_fields(lines, declaration_index)
    methods = public_methods(lines, declaration_index, kind)
    if layer == "domain":
        if fields:
            shown = "、".join(f"`{field}`" for field in fields[:10])
            extra = f"等 {len(fields)} 个字段" if len(fields) > 10 else ""
            return (
                f"持久化/传输字段包括 {shown}{extra}；"
                "字段默认值和必输性由 SQL 表结构、报文 XSD 或构造调用方共同保证。"
            )
        return "该数据载体当前没有持久化字段，重点是其语义类型和构造方式。"
    if layer == "persistence":
        if methods:
            shown = "、".join(f"`{method}`" for method in methods[:8])
            return f"对外 SQL 契约包括 {shown}；查询是否为空、更新是否命中由调用方按受影响行数处理。"
    if layer == "service":
        shown_fields = "、".join(f"`{field}`" for field in fields[:8]) or "无持久字段"
        shown_methods = "、".join(f"`{method}`" for method in methods[:8]) or "内部辅助方法"
        return f"核心协作者/状态字段包括 {shown_fields}；主要入口包括 {shown_methods}。"
    if layer == "web":
        shown = "、".join(f"`{method}`" for method in methods[:8]) or "构造器"
        return f"对外 HTTP 动作包括 {shown}；返回对象直接决定管理端可观察的数据结构。"
    if layer == "protocol":
        shown = "、".join(f"`{method}`" for method in methods[:8]) or "协议字段"
        return f"协议处理入口/辅助操作包括 {shown}；格式错误必须转换为统一协议异常。"
    if layer == "config":
        shown = "、".join(f"`{field}`" for field in fields[:10]) or "配置属性"
        return f"可配置字段包括 {shown}；缺省值应适合本地仿真，同时允许生产部署覆盖。"
    if kind == "enum":
        return f"枚举值 `{class_name}` 限制调用方可使用的协议或业务状态集合，禁止用任意字符串替代。"
    return f"本类型通过 `{class_name}` 暴露其声明职责，调用方应依赖稳定契约而不是内部实现细节。"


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


def insertion_index(lines: list[str], declaration_index: int) -> int:
    """Place a new Javadoc before annotations such as @Data or @Mapper."""
    insert_at = declaration_index
    cursor = declaration_index - 1
    while cursor >= 0 and (
        lines[cursor].strip().startswith("@") or not lines[cursor].strip()
    ):
        if lines[cursor].strip().startswith("@"):
            insert_at = cursor
        cursor -= 1
    return insert_at


def existing_description(lines: list[str], start: int, end: int) -> str:
    content = []
    for line in lines[start + 1 : end]:
        cleaned = re.sub(r"^\s*\*\s?", "", line).strip()
        if not cleaned or cleaned.startswith(("<p>", "@")):
            if content:
                break
            continue
        content.append(cleaned)
    return " ".join(content).strip()


def build_doc(
    indent: str,
    class_name: str,
    outer_name: str | None,
    kind: str,
    layer: str,
    structure: str,
    description: str,
) -> list[str]:
    if not description:
        if outer_name:
            description = (
                f"`{outer_name}` 的内嵌 `{class_name}` {type_label(class_name, kind)}，"
                "用于把相关配置、请求或结果字段组织在所属类型的作用域内。"
            )
        else:
            description = f"{readable(class_name)} 的 {type_label(class_name, kind)}。"
    layer_note = LAYER_NOTES.get(
        layer,
        "本类型必须保持单一职责，调用方通过公开契约协作，不得依赖未声明的副作用。",
    )
    invariant = INVARIANTS.get(
        layer, "公开契约、状态变化和失败语义必须与实现保持一致。"
    )
    return [
        f"{indent}/**",
        f"{indent} * {description}",
        f"{indent} *",
        f"{indent} * <p><b>职责契约：</b>{layer_note}",
        f"{indent} * <p><b>结构说明：</b>{structure}",
        f"{indent} * <p><b>关键不变量：</b>{invariant}",
        f"{indent} */",
    ]


def enrich_file(path: Path) -> int:
    lines = path.read_text(encoding="utf-8").splitlines()
    layer = package_layer(lines) or ""
    replacements: list[tuple[int, int, list[str]]] = []
    outer_stack: list[tuple[int, str]] = []
    changed = 0
    for index, line in enumerate(lines):
        match = TYPE_RE.match(line)
        if not match:
            continue
        leading = len(line) - len(line.lstrip())
        while outer_stack and outer_stack[-1][0] >= leading:
            outer_stack.pop()
        class_name = match.group("name")
        target_column = len(match.group(1))
        outer_name = outer_stack[-1][1] if outer_stack else None
        bounds = doc_bounds(lines, index)
        description = existing_description(lines, bounds[0], bounds[1]) if bounds else ""
        structure = structure_sentence(
            lines, index, class_name, match.group("kind"), layer
        )
        doc = build_doc(
            match.group("indent"),
            class_name,
            outer_name,
            match.group("kind"),
            layer,
            structure,
            description,
        )
        if bounds:
            replacements.append((bounds[0], bounds[1] + 1, doc))
        else:
            insert_at = insertion_index(lines, index)
            replacements.append((insert_at, insert_at, doc))
        changed += 1
        outer_stack.append((leading, class_name))

    for start, end, doc in sorted(replacements, key=lambda item: item[0], reverse=True):
        lines[start:end] = doc
    if changed:
        path.write_text("\n".join(lines) + "\n", encoding="utf-8")
    return changed


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("root", type=Path, nargs="?", default=Path("src/main/java"))
    args = parser.parse_args()
    changed = sum(enrich_file(path) for path in sorted(args.root.rglob("*.java")))
    print(f"enriched type comments: {changed}")


if __name__ == "__main__":
    main()
