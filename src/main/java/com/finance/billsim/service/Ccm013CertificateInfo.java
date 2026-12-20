package com.finance.billsim.service;

import java.time.LocalDateTime;
import lombok.Value;

/**
 * CCM.013.002 数字证书的公开元数据。
 *
 * <p><b>职责契约：</b>接口边界：本类只承载从 X.509 证书解析出的主题、序列号、指纹、公钥和有效期，
 * 用于页面展示、报文签名前核对和绑定证据留痕，不承载私钥或证书二进制全文。
 * <p><b>结构说明：</b>{@code owner} 取 `EXCHANGE` 或 6 位渠道代码；{@code fingerprint} 是证书 DER
 * 的 SHA-256 大写十六进制；{@code publicKey} 是 SM2 未压缩点 `04||X||Y` 的大写 HEX；
 * {@code signatureAlgorithm} 来自证书签名算法，仿真环境为 `SM3withSM2`。
 * <p><b>关键不变量：</b>指纹和序列号必须来自真实证书编码；页面和测试不得把占位文本当作证书信息。
 */
@Value
public class Ccm013CertificateInfo {
    String owner;
    String subject;
    String issuer;
    String serialNumber;
    String fingerprint;
    String publicKey;
    String signatureAlgorithm;
    LocalDateTime validFrom;
    LocalDateTime validTo;
}
