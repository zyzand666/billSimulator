package com.finance.billsim.web;

import java.util.List;
import lombok.Data;

/**
 * 渠道登录/退出页面请求。
 *
 * <p><b>职责契约：</b>HTTP 边界：本类只承载页面选择的 6 位渠道代码与可选扩展属性，不承载报文标识、
 * 报文头或动作类型；动作由登录、退出两个独立接口决定。
 * <p><b>结构说明：</b>核心字段为 `channelCode` 与可选 `extensions`，由服务层完成格式、票交所排除和扩展属性校验。
 * <p><b>关键不变量：</b>前端不得传入 CCM005 XML 或 MsgId；报文头和报文标识必须由后端生成。
 */
@Data
public class ChannelSessionActionRequest {
    private String channelCode;
    private List<PublicControlExtensionRequest> extensions;
}
