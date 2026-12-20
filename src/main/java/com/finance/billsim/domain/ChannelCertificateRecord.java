package com.finance.billsim.domain;

import java.time.LocalDateTime;
import lombok.Data;

/**
 * CCM.013.002 数字证书绑定通知登记的渠道数字证书。
 *
 * <p><b>职责契约：</b>数据载体边界：本类只保存一张渠道数字证书的验签结果、绑定证据和当前状态，
 * 不保存证书私钥，也不参与报文组装、签名或登录门禁判断。
 * <p><b>结构说明：</b>{@code certificateStatus} 取 `ACTIVE` 当前生效、`REPLACED` 已被新证书替换、
 * `REVOKED` 已撤销；{@code changeType} 记录最近一次变更动作（`CC00` 新增/更换、`CC02` 撤销）；
 * {@code boundMessageInstanceId}、{@code boundMessageId} 和 {@code boundAt} 关联授予生效的
 * 上行 CCM013 报文，{@code revokedMessageInstanceId}、{@code revokedMessageId} 和
 * {@code revokedAt} 关联撤销报文；{@code activeChannelCode} 只在 `ACTIVE` 行填写渠道代码，
 * 由数据库唯一索引保证一个渠道最多一条生效证书。
 * <p><b>关键不变量：</b>同一渠道可以有多条历史行，但最多一条 `ACTIVE`；证书指纹是渠道代码内唯一键；
 * 证书私钥只存在于本机密钥目录，绝不写入数据库或接口响应。
 */
@Data
public class ChannelCertificateRecord {
    private Long id;
    private String channelCode;
    private String certificateStatus;
    private String changeType;
    private String certificateSerial;
    private String certificateSubject;
    private String certificateIssuer;
    private String certificateFingerprint;
    private String publicKey;
    private String signatureAlgorithm;
    private LocalDateTime validFrom;
    private LocalDateTime validTo;
    private Long boundMessageInstanceId;
    private String boundMessageId;
    private LocalDateTime boundAt;
    private Long revokedMessageInstanceId;
    private String revokedMessageId;
    private LocalDateTime revokedAt;
    private String activeChannelCode;
    private Long versionNo;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
