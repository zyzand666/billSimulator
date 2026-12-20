package com.finance.billsim.service;

import lombok.Value;

/**
 * CCM.013.002 数字证书签名的验签结果。
 *
 * <p><b>职责契约：</b>业务边界：本类只表达一次 PKCS#7 签名是否通过验签、失败原因以及签名者证书，
 * 不负责把结果写入证书注册表，也不生成 CIM.001.002 确认。
 * <p><b>结构说明：</b>{@code valid=true} 时 {@code certificate} 必须非空且已通过
 * “签名覆盖报文体、证书自签名、证书在有效期内”三项检查；失败时 {@code failureReason} 给出可读原因，
 * 供 CIM001 失败确认和处理结果说明使用。
 * <p><b>关键不变量：</b>验签失败不得返回可绑定的证书信息；失败结果不能被调用方当作成功继续登记。
 */
@Value
public class Ccm013Verification {
    boolean valid;
    String failureReason;
    Ccm013CertificateInfo certificate;
}
