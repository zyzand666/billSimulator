package com.finance.billsim.web;

import lombok.Data;

/**
 * 安全控制页发起 PKM.004.001（票据业务系统密钥更新广播/点对点补发）的请求体。
 *
 * <p><b>职责契约：</b>HTTP 请求载体：只承载下发范围（全市场广播 `BROADCAST` 或单渠道点对点补发
 * `SINGLE`）、可选目标渠道代码与是否轮换系统加密密钥标志，不携带私钥或 XML 原文。
 * <p><b>结构说明：</b>`deliveryScope` 为空时默认 `BROADCAST`；`rotateKey` 为空时广播默认 `true`、
 * 点对点补发默认 `false`。
 * <p><b>关键不变量：</b>广播模式不得指定单一目标渠道；点对点模式必须指定有效的 6 位已登记渠道。
 */
@Data
public class Pkm004KeyUpdateRequest {
    /** 下发范围：`BROADCAST`（全市场广播 999999，默认）或 `SINGLE`（点对点补发单个渠道）。 */
    private String deliveryScope;

    /** 点对点补发的目标 6 位业务办理渠道代码；广播模式必须为空。 */
    private String targetChannelCode;

    /** 是否轮换生成全新系统加密密钥对并归档旧密钥；为空时广播默认 true，点对点默认 false。 */
    private Boolean rotateKey;
}
