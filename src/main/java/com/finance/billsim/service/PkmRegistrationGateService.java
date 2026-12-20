package com.finance.billsim.service;

import com.finance.billsim.config.InboundValidationPolicy;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.protocol.ParsedXmlMessage;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * PKM.003 公钥登记完成前的业务报文门禁。
 *
 * <p><b>职责契约：</b>业务边界：本类只判断发送渠道是否已完成渠道加密公钥登记，并在开启门禁
 * 且未登记时通过通用业务确认返回失败；不解析业务字段、不生成 PKM 报文。
 * <p><b>结构说明：</b>门禁默认开启，由 {@link InboundValidationPolicy#isRequirePkmRegistration()}
 * 控制；CCM.005、CCM.013、PKM.001、PKM.003 豁免，其他报文按渠道公钥登记状态判断。
 * <p><b>关键不变量：</b>关闭门禁时不得改变现有入站行为；拒绝只产生 CIM001 和报文留痕，
 * 不产生票据、业务案例或状态事件。
 */
@Component
public class PkmRegistrationGateService {
    private static final String CCM005 = "CCM.005.002";
    private static final String CCM013 = "CCM.013.002";
    private static final String PKM001 = "PKM.001.001";
    private static final String PKM003 = "PKM.003.001";
    private static final String ERROR_CODE = "PKM_NOT_REGISTERED";
    private static final Set<String> EXEMPT_CODES;

    static {
        Set<String> codes = new HashSet<String>(Arrays.asList(
            CCM005,
            CCM013,
            PKM001,
            PKM003
        ));
        EXEMPT_CODES = Collections.unmodifiableSet(codes);
    }

    private final InboundValidationPolicy validationPolicy;
    private final SecurityKeyService securityKeyService;
    private final InboundConfirmationService confirmationService;

    /**
     * 构造 PKM 登记门禁并保存运行策略、密钥登记和确认服务。
     *
     * <p>实现要点：只保存依赖引用，构造过程不读取数据库。
     *
     * @param validationPolicy 入站运行参数策略。
     * @param securityKeyService 密钥登记状态服务。
     * @param confirmationService 通用业务确认服务。
     */
    public PkmRegistrationGateService(
        InboundValidationPolicy validationPolicy,
        SecurityKeyService securityKeyService,
        InboundConfirmationService confirmationService
    ) {
        this.validationPolicy = validationPolicy;
        this.securityKeyService = securityKeyService;
        this.confirmationService = confirmationService;
    }

    /**
     * 判断当前报文是否可以进入业务处理器。
     *
     * <p>实现要点：门禁关闭时直接放行；CCM005/CCM013/PKM001/PKM003 豁免；其他报文要求
     * 发送渠道存在 `CHANNEL/ACTIVE` 公钥登记。
     *
     * @param source 已留痕的入站报文。
     *
     * @return 允许进入业务处理器返回 true。
     */
    public boolean isAllowed(MessageRecord source) {
        if (!validationPolicy.isRequirePkmRegistration()) {
            return true;
        }
        if (source == null || EXEMPT_CODES.contains(source.getMessageCode())
            || isExchangeMasterNotification(source)) {
            return true;
        }
        String memberId = source.getSenderChannelCode();
        return memberId != null
            && !memberId.trim().isEmpty()
            && securityKeyService.hasChannelKey(memberId.trim());
    }

    /**
     * 把未完成 PKM 公钥登记的报文标记为拒绝并返回失败通用业务确认。
     *
     * <p>实现要点：失败确认由共享确认服务生成；原报文标记 `REJECTED/PKM_NOT_REGISTERED`，
     * 不进入具体业务处理器。
     *
     * @param source 已留痕的入站报文。
     * @param request 已解析的报文业务字段。
     *
     * @return 返回状态为 REJECTED 的统一入站结果。
     */
    public InboundResult reject(MessageRecord source, ParsedXmlMessage request) {
        String memberId = source.getSenderChannelCode() == null
            ? "-"
            : source.getSenderChannelCode();
        return confirmationService.reject(
            source,
            request,
            ERROR_CODE,
            "渠道 " + memberId + " 尚未完成 PKM.003 加密公钥登记"
        );
    }

    private boolean isExchangeMasterNotification(MessageRecord source) {
        String code = source.getMessageCode();
        return "000000".equals(source.getSenderChannelCode())
            && ("MEM.001.002".equals(code)
                || "MEM.002.002".equals(code)
                || "MEM.003.002".equals(code)
                || "MEM.004.002".equals(code)
                || "MEM.005.002".equals(code));
    }
}
