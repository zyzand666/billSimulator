package com.finance.billsim.service;

import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.protocol.ParsedXmlMessage;
import org.springframework.stereotype.Component;

/**
 * CCM.010.002 业务查复入站处理器。
 *
 * <p><b>职责契约：</b>业务边界：本类只识别 CCM010，把已通过协议校验的查复报文交给
 * 查询查复处理服务完成原查询关联、转发和确认，不自行拼接 XML 或创建 Outbox。
 * <p><b>结构说明：</b>唯一协作者为 {@link CcmQueryProcessingService}；入口为 {@code supports}
 * 和 {@code handle}。
 * <p><b>关键不变量：</b>一个报文编号只能绑定一个处理器；查复不得篡改原查询归属。
 */
@Component
public class Ccm010ReplyHandler implements MessageHandler {
    private static final String CODE = "CCM.010.002";

    private final CcmQueryProcessingService processingService;

    /**
     * 构造查复处理器并保存处理服务。
     *
     * <p>实现要点：只保存服务引用，构造过程不访问数据库。
     *
     * @param processingService 查询查复处理服务。
     */
    public Ccm010ReplyHandler(CcmQueryProcessingService processingService) {
        this.processingService = processingService;
    }

    /**
     * 判断是否负责 CCM010。
     *
     * <p>实现要点：仅精确匹配 CCM.010.002，不接受 CCM010 简写或其他公共控制报文。
     *
     * @param messageCode CPES 报文编号。
     *
     * @return 匹配返回 true。
     */
    @Override
    public boolean supports(String messageCode) {
        return CODE.equals(messageCode);
    }

    /**
     * 处理业务查复上行报文。
     *
     * <p>实现要点：直接委托处理服务完成原查询一致性、书号、内容和转发校验；
     * 异常由入站事务统一回滚。
     *
     * @param source 已留痕的查复上行报文。
     * @param request 已解析的查复字段。
     * @param originalMessageCode 当前处理的原报文编号。
     *
     * @return 返回处理结果说明。
     */
    @Override
    public String handle(
        MessageRecord source,
        ParsedXmlMessage request,
        String originalMessageCode
    ) {
        if (!"U".equals(source.getDirection())) {
            throw new com.finance.billsim.protocol.ProtocolException(
                "MESSAGE_DIRECTION_INVALID",
                CODE + " 仅支持渠道上行，不接受下行方向报文"
            );
        }
        return processingService.handleReply(source, request);
    }
}
