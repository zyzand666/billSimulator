package com.finance.billsim.web;

import java.util.List;
import lombok.Data;

/**
 * 管理端发起 CCM009 业务查询的请求。
 *
 * <p><b>职责契约：</b>HTTP 边界：本类只承载查询方、查复方和查询书字段，
 * 服务层负责参与者存在性、格式、内容长度和报文组装校验。
 * <p><b>结构说明：</b>查询方和查复方均使用 6 位渠道代码 + 9 位机构参与者代码；
 * 查询书号由渠道按当日唯一规则自行编制，内容最长 1000 字符。
 * <p><b>关键不变量：</b>请求对象不决定内部/外部路由；路由只看目标渠道是否属于内部模拟清单。
 */
@Data
public class PublicControlQueryRequest {
    private String queryChannelCode;
    private String queryParticipantCode;
    private String responderChannelCode;
    private String responderParticipantCode;
    private String queryDate;
    private String queryId;
    private String content;
    private List<PublicControlExtensionRequest> extensions;
}
