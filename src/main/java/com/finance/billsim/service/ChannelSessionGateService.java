package com.finance.billsim.service;

import com.finance.billsim.config.InboundValidationPolicy;
import com.finance.billsim.domain.BusinessChannelRecord;
import com.finance.billsim.domain.ChannelSessionRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import com.finance.billsim.persistence.mapper.ChannelSessionMapper;
import com.finance.billsim.protocol.ParsedXmlMessage;
import org.springframework.stereotype.Component;

/**
 * 除 CCM.013 外的业务报文登录门禁。
 *
 * <p><b>职责契约：</b>业务边界：本类只判断报文发送渠道是否处于 LOGGED_IN，并在开关开启且未登录时
 * 通过通用业务确认返回失败；不解析业务字段、不生成 CCM006 或业务数据。
 * <p><b>结构说明：</b>门禁默认开启，由 {@link InboundValidationPolicy#isRequireLogin()} 控制；
 * CCM.005.002 自身和 CCM.013.002 豁免，其他报文均按渠道会话判断。
 * <p><b>关键不变量：</b>关闭门禁时不得改变现有入站行为；拒绝只产生 CIM001 和报文留痕，
 * 不产生票据、业务案例或状态事件；门禁不是身份认证。
 */
@Component
public class ChannelSessionGateService {
    private static final String CCM005 = "CCM.005.002";
    private static final String CCM013 = "CCM.013.002";
    private static final String LOGGED_IN = "LOGGED_IN";
    private static final String ERROR_CODE = "NOT_LOGGED_IN";

    private final InboundValidationPolicy validationPolicy;
    private final ChannelSessionMapper sessionMapper;
    private final BusinessSubjectMapper subjectMapper;
    private final InboundConfirmationService confirmationService;

    /**
     * 构造登录门禁服务并保存运行策略、会话查询和确认服务。
     *
     * <p>实现要点：只保存依赖引用，构造过程不读取数据库。
     *
     * @param validationPolicy 入站运行参数策略。
     * @param sessionMapper 渠道会话查询接口。
     * @param subjectMapper 业务主体持久化接口，用于识别不适用 CCM.005 的供应链平台渠道（MT05）。
     * @param confirmationService 通用业务确认服务。
     */
    public ChannelSessionGateService(
        InboundValidationPolicy validationPolicy,
        ChannelSessionMapper sessionMapper,
        BusinessSubjectMapper subjectMapper,
        InboundConfirmationService confirmationService
    ) {
        this.validationPolicy = validationPolicy;
        this.sessionMapper = sessionMapper;
        this.subjectMapper = subjectMapper;
        this.confirmationService = confirmationService;
    }

    /**
     * 判断当前报文是否可以进入业务处理器。
     *
     * <p>实现要点：门禁关闭时直接放行；CCM005/CCM013、票交所下发 MEM 以及供应链平台渠道（MT05）豁免；
     * 其他报文要求发送渠道存在 `LOGGED_IN` 会话。
     *
     * @param source 已留痕的入站报文。
     *
     * @return 允许进入业务处理器返回 true。
     */
    public boolean isAllowed(MessageRecord source) {
        if (!validationPolicy.isRequireLogin()) {
            return true;
        }
        if (source == null || isExempt(source)) {
            return true;
        }
        String channelCode = source.getSenderChannelCode();
        if (channelCode == null) {
            return false;
        }
        if (isSupplyChainChannel(channelCode)) {
            return true;
        }
        ChannelSessionRecord session = sessionMapper.findByChannel(channelCode);
        return session != null && LOGGED_IN.equals(session.getSessionStatus());
    }

    private boolean isSupplyChainChannel(String channelCode) {
        if (subjectMapper == null) {
            return false;
        }
        BusinessChannelRecord channel = subjectMapper.findChannel(channelCode);
        if (channel == null || channel.getChannelType() == null) {
            return false;
        }
        String type = channel.getChannelType().trim().toUpperCase();
        return "MT05".equals(type) || "SUPPLY_CHAIN".equals(type);
    }

    /**
     * 把未登录的业务报文标记为拒绝并返回失败通用业务确认。
     *
     * <p>实现要点：失败确认由共享确认服务生成，说明中保留渠道代码；原报文标记
     * `REJECTED/NOT_LOGGED_IN`，不生成 CCM006 或业务数据。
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
            ERROR_CODE,
            "未登录：渠道 " + channelCode + " 尚未通过 CCM.005.002 登录"
        );
    }

    /**
     * 判断报文是否豁免登录门禁。
     *
     * <p>实现要点：只豁免登录/退出申请本身和数字证书绑定通知；其他报文不得绕过门禁。
     *
     * @param messageCode CPES 报文编号。
     *
     * @return 豁免返回 true。
     */
    private boolean isExempt(MessageRecord source) {
        String messageCode = source.getMessageCode();
        if (CCM005.equals(messageCode) || CCM013.equals(messageCode)) {
            return true;
        }
        return "000000".equals(source.getSenderChannelCode())
            && ("MEM.001.002".equals(messageCode)
                || "MEM.002.002".equals(messageCode)
                || "MEM.003.002".equals(messageCode)
                || "MEM.004.002".equals(messageCode)
                || "MEM.005.002".equals(messageCode));
    }
}
