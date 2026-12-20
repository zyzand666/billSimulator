package com.finance.billsim.catalog;

import lombok.Value;

/**
 * 单个报文编号的目录定义。
 *
 * <p><b>职责契约：</b>报文目录边界：本类维护报文编号、方向和 XSD 元数据，不参与具体业务状态判断；处理器仍必须按自身报文语义独立校验。
 * <p><b>结构说明：</b>本类型通过 `MessageDefinition` 暴露其声明职责，调用方应依赖稳定契约而不是内部实现细节。
 * <p><b>关键不变量：</b>同一报文编号和方向只能解析到明确的 XSD 定义。
 */
@Value
public class MessageDefinition {
    String messageCode;
    String messageName;
    String businessFamily;
    boolean confirmationRequired;
    boolean forwardingRequired;
}
