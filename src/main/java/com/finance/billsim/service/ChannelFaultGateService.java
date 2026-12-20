package com.finance.billsim.service;

import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.protocol.ParsedXmlMessage;
import org.springframework.stereotype.Component;

/**
 * CCM.014.002 故障通知对应的入站故障门禁。
 *
 * <p><b>职责契约：</b>业务边界：本类只判断报文发送渠道是否已被 CCM014 标记为 `FA00` 故障，
 * 并在故障时通过通用业务确认返回失败；不解析业务字段、不生成 CCM006，也不替代登录门禁。
 * <p><b>结构说明：</b>门禁始终开启，状态来源为 {@link ChannelOperatingStatusService}；
 * CCM014 是票交所单方面下发，没有渠道应答报文，恢复渠道只能由新的 `FA01` 通知解除。
 * <p><b>关键不变量：</b>故障门禁必须先于企业报备和具体业务处理器；拒绝只产生 CIM001 和报文留痕，
 * 不产生票据、业务案例或状态事件；未登记状态的渠道按正常放行。
 */
@Component
public class ChannelFaultGateService {
    private static final String CHANNEL_FAULT = "CHANNEL_FAULT";

    private final ChannelOperatingStatusService operatingStatusService;
    private final InboundConfirmationService confirmationService;

    /**
     * 构造故障门禁服务并保存状态查询和确认服务。
     *
     * <p>实现要点：只保存依赖引用，构造过程不读取数据库。
     *
     * @param operatingStatusService 渠道运行状态服务。
     * @param confirmationService 通用业务确认服务。
     */
    public ChannelFaultGateService(
        ChannelOperatingStatusService operatingStatusService,
        InboundConfirmationService confirmationService
    ) {
        this.operatingStatusService = operatingStatusService;
        this.confirmationService = confirmationService;
    }

    /**
     * 判断入站报文是否来自故障渠道。
     *
     * <p>实现要点：以报文头发送渠道为准；空渠道或无状态记录时放行，只有明确 `FA00`
     * 才拒绝，避免把未登记的动态外部渠道误判为故障。
     *
     * @param source 已留痕的入站报文。
     *
     * @return 发送渠道处于故障状态时返回 true。
     */
    public boolean isFaulted(MessageRecord source) {
        return source != null
            && operatingStatusService.isFaulted(source.getSenderChannelCode());
    }

    /**
     * 把故障渠道的业务报文标记为拒绝并返回失败通用业务确认。
     *
     * <p>实现要点：失败确认由共享确认服务生成，原报文标记 `REJECTED/CHANNEL_FAULT`；
     * 说明中保留渠道代码，便于页面和日志定位。
     *
     * @param source 已留痕的入站报文。
     * @param request 已解析的报文业务字段。
     *
     * @return 返回状态为 REJECTED 的统一入站结果。
     */
    public InboundResult reject(MessageRecord source, ParsedXmlMessage request) {
        String channelCode = source.getSenderChannelCode() == null
            ? "-"
            : source.getSenderChannelCode();
        return confirmationService.reject(
            source,
            request,
            CHANNEL_FAULT,
            "渠道故障：渠道 " + channelCode + " 处于 FA00 故障状态，票交所暂不受理其报文"
        );
    }
}
