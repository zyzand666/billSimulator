package com.finance.billsim.domain;

import java.time.LocalDateTime;
import lombok.Data;

/**
 * 安全控制分册的加密公钥登记记录。
 *
 * <p><b>职责契约：</b>数据载体边界：保存渠道或票据业务系统的公钥、版本和状态；
 * 不保存私钥，也不参与真实加解密。
 * <p><b>结构说明：</b>字段包括成员号、密钥类型、版本、公钥文本、状态、来源报文和时间。
 * <p><b>关键不变量：</b>同一成员同一密钥类型下，同一版本只能有一条记录；同一时刻最多一条
 * `ACTIVE` 记录。
 */
@Data
public class SecurityKeyRecord {
    private Long id;
    private String memberId;
    private String keyType;
    private Integer keyVersion;
    private String keyValue;
    private String keyStatus;
    private String sourceMessageId;
    private String requestMessageId;
    private String responseMessageId;
    private Long requestMessageInstanceId;
    private Long responseMessageInstanceId;
    private String pkm002MessageId;
    private Long pkm002MessageInstanceId;
    private String linkedMessageId;
    private String linkedMessageCode;
    private Long linkedMessageInstanceId;
    private Long sourceMessageInstanceId;
    private String channelName;
    private LocalDateTime registeredAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
