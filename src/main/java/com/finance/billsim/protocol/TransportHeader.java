package com.finance.billsim.protocol;

import java.time.LocalDate;
import java.time.LocalTime;
import lombok.Data;

/**
 * 191 字节定长传输报文头的内存模型。
 *
 * <p><b>职责契约：</b>协议边界：字段解析和生成必须服从 191 字节传输头、方向 XSD、XML 安全限制和字段基数；本类不得绕过统一入站校验直接调用业务处理器。
 * <p><b>结构说明：</b>协议处理入口/辅助操作包括 协议字段；格式错误必须转换为统一协议异常。
 * <p><b>关键不变量：</b>长度、摘要、XSD、命名空间和外部实体限制必须先于业务字段使用。
 */
@Data
public class TransportHeader {
    private String beginFlag;
    private String versionId;
    private String senderId;
    private String receiverId;
    private String originalSender;
    private String originalReceiver;
    private LocalDate originalSendDate;
    private LocalTime originalSendTime;
    private String messageType;
    private String transportMessageId;
    private String transportReferenceId;
    private String direction;
    private String priority;
    private String encryptFlag;
    private int bodyLength;
    private String bodyChecksum;
    private String originalSenderType;
    private String originalReceiverType;
    private String reserve;
    private String endFlag;

}
