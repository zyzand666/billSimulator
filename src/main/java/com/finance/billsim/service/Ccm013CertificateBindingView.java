package com.finance.billsim.service;

import java.time.LocalDateTime;
import lombok.Value;

/**
 * 公共控制页展示的渠道数字证书绑定视图。
 *
 * <p><b>职责契约：</b>接口边界：本类把证书注册表行和渠道名称合并为页面可读结构，
 * 不参与验签、绑定或撤销判断。
 * <p><b>结构说明：</b>{@code status} 取 `ACTIVE`、`REPLACED` 或 `REVOKED`；
 * {@code fingerprint} 是 64 位 SHA-256 大写十六进制；{@code boundMessageId} 和
 * {@code revokedMessageId} 关联触发证书变更的上行 CCM013 报文。
 * <p><b>关键不变量：</b>一个渠道最多一条 `ACTIVE`；视图不得包含证书私钥或本机文件路径。
 */
@Value
public class Ccm013CertificateBindingView {
    String channelCode;
    String channelName;
    boolean internal;
    String status;
    String changeType;
    String certificateSerial;
    String certificateSubject;
    String certificateIssuer;
    String certificateFingerprint;
    String publicKey;
    String signatureAlgorithm;
    LocalDateTime validFrom;
    LocalDateTime validTo;
    LocalDateTime boundAt;
    Long boundMessageInstanceId;
    String boundMessageId;
    LocalDateTime revokedAt;
    Long revokedMessageInstanceId;
    String revokedMessageId;
    LocalDateTime updatedAt;
}
