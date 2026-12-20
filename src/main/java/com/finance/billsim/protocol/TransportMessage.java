package com.finance.billsim.protocol;

import lombok.Value;

/**
 * 报文头、XML 正文和原始传输字节的不可变快照。
 *
 * <p><b>职责契约：</b>协议边界：字段解析和生成必须服从 191 字节传输头、方向 XSD、XML 安全限制和字段基数；本类不得绕过统一入站校验直接调用业务处理器。
 * <p><b>结构说明：</b>协议处理入口/辅助操作包括 协议字段；格式错误必须转换为统一协议异常。
 * <p><b>关键不变量：</b>长度、摘要、XSD、命名空间和外部实体限制必须先于业务字段使用。
 */
@Value
public class TransportMessage {
    TransportHeader header;
    byte[] body;
    byte[] rawPayload;
}
