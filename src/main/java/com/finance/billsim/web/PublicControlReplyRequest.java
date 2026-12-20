package com.finance.billsim.web;

import java.util.List;
import lombok.Data;

/**
 * 管理端发起 CCM010 业务查复的请求。
 *
 * <p><b>职责契约：</b>HTTP 边界：本类只承载原查询实例、查复方和查复书字段，
 * 服务层负责读取原查询 XML、校验查询方/查复方/书号一致性和报文组装。
 * <p><b>结构说明：</b>{@code originalQueryInstanceId} 为原 CCM009 下行报文的数据库主键；
 * 查复书号由查复方渠道按当日唯一规则编制，内容最长 1000 字符。
 * <p><b>关键不变量：</b>查复方必须与原查询的 Rspnr 一致，不能借查复篡改查询方或原书号。
 */
@Data
public class PublicControlReplyRequest {
    private Long originalQueryInstanceId;
    private String replyChannelCode;
    private String replyParticipantCode;
    private String replyDate;
    private String replyId;
    private String content;
    private List<PublicControlExtensionRequest> extensions;
}
