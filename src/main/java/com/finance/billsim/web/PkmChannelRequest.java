package com.finance.billsim.web;

import lombok.Data;

/**
 * 安全控制页替渠道发起 PKM.001.001 / PKM.003.001 上行报文的请求体。
 *
 * <p><b>职责契约：</b>接口边界：承载页面提交的目标渠道代码和可选渠道加密公钥；
 * 报文标识、签名和 XML 结构全部由服务端组装，页面不传入原始报文或私钥。
 * <p><b>结构说明：</b>{@code channelCode} 为 6 位业务办理渠道代码；{@code memberPublicKey}
 * 仅在 PKM.003 或一键连续办理时使用，留空时服务端自动生成一对 SM2 加密密钥并取标准 DER HEX 公钥。
 * <p><b>关键不变量：</b>字段只做数据传输，合法性校验由 {@code PkmChannelAdminService} 与统一入站链路完成。
 */
@Data
public class PkmChannelRequest {
    private String channelCode;
    private String memberPublicKey;
}
