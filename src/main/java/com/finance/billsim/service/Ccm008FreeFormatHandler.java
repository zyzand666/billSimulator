package com.finance.billsim.service;

import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.protocol.ParsedXmlMessage;
import org.springframework.stereotype.Component;

/**
 * CCM.008.002 自由格式信息报文入站处理器。
 *
 * <p><b>职责契约：</b>业务边界：本类只识别 CCM008，把已通过协议校验的自由格式报文交给
 * 自由格式处理服务完成地址、正文、附件、扩展属性校验以及确认和转发，不自行拼接 XML 或
 * 创建 Outbox。
 * <p><b>结构说明：</b>唯一协作者为 {@link Ccm008FreeFormatService}；入口为 {@code supports}
 * 和 {@code handle}。
 * <p><b>关键不变量：</b>一个报文编号只能绑定一个处理器；处理器不得绕过统一入站事务，
 * 业务校验失败也必须由服务层生成失败确认并保留原报文。
 */
@Component
public class Ccm008FreeFormatHandler implements MessageHandler {
    private static final String CODE = "CCM.008.002";

    private final Ccm008FreeFormatService processingService;

    /**
     * 构造自由格式处理器并保存处理服务。
     *
     * <p>实现要点：只保存服务引用，构造过程不访问数据库。
     *
     * @param processingService 自由格式信息处理服务。
     */
    public Ccm008FreeFormatHandler(Ccm008FreeFormatService processingService) {
        this.processingService = processingService;
    }

    /**
     * 判断是否负责 CCM008。
     *
     * <p>实现要点：仅精确匹配 CCM.008.002，不接受 CCM008 简写或其他公共控制报文。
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
     * 处理自由格式信息上行报文。
     *
     * <p>实现要点：直接委托处理服务完成业务校验、CIM001 确认和点对点转发；
     * 业务失败由服务层返回拒绝说明，协议或事务失败由统一入站流程回滚。
     *
     * @param source 已留痕的自由格式上行报文。
     * @param request 已解析的自由格式字段。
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
        return processingService.handle(source, request);
    }
}
