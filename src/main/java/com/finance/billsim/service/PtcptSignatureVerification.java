package com.finance.billsim.service;

import lombok.Value;

/**
 * 渠道参与者裸签验签结果。
 *
 * <p><b>职责契约：</b>内部值对象：只承载验签是否成功、失败原因和签名者证书指纹，
 * 不访问数据库、不生成报文。
 * <p><b>结构说明：</b>字段包括 `valid`、`failureReason`、`certificateFingerprint`。
 * <p><b>关键不变量：</b>失败结果必须带可读原因；成功结果不得同时携带失败原因。
 */
@Value
public class PtcptSignatureVerification {
    boolean valid;
    String failureReason;
    String certificateFingerprint;
}
