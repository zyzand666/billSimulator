package com.finance.billsim.service;

import com.finance.billsim.config.InboundValidationPolicy;
import com.finance.billsim.domain.ChannelCertificateRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.protocol.ParsedXmlMessage;
import java.time.Clock;
import java.time.LocalDateTime;
import org.springframework.stereotype.Component;

/**
 * CCM.013.002 数字证书绑定完成前的入站报文门禁。
 *
 * <p><b>职责契约：</b>业务边界：本类按票交所口径检查发送渠道是否已绑定有效且未过期的
 * CCM.013.002 数字证书，并在开关开启且证书缺失或失效时返回标准失败确认；不解析 PKCS#7、
 * 不验签报文正文、不修改证书或业务状态。
 * <p><b>结构说明：</b>门禁默认开启，由 {@link InboundValidationPolicy#isRequireCertificateBinding()}
 * 控制；仅豁免 {@code CCM.013.002} 自身和票交所 {@code 000000} 发起的 {@code MEM.001}–{@code MEM.005}
 * 主数据通知，{@code CCM.005.002} 登录、{@code PKM.001/003} 及全部业务报文均须先完成证书绑定。
 * <p><b>关键不变量：</b>执行顺序必须位于渠道故障门禁之后、渠道登录门禁与 PKM 公钥登记门禁之前，
 * 确保三道门禁按「CCM.013 证书 → CCM.005 登录 → PKM.001/003 公钥」严格衔接且不发生死锁；
 * 关闭门禁时不得改变既有入站行为。
 */
@Component
public class ChannelCertificateGateService {
    private static final String CCM013 = "CCM.013.002";
    private static final String ERROR_NOT_BOUND = "CERTIFICATE_NOT_BOUND";
    private static final String ERROR_NOT_YET_VALID = "CERTIFICATE_NOT_YET_VALID";
    private static final String ERROR_EXPIRED = "CERTIFICATE_EXPIRED";

    private final InboundValidationPolicy validationPolicy;
    private final ChannelCertificateService certificateService;
    private final InboundConfirmationService confirmationService;
    private final Clock clock;

    /**
     * 构造数字证书绑定门禁并保存运行策略、证书注册表、确认服务与统一时钟。
     *
     * <p>实现要点：只保存依赖引用，构造过程不访问数据库。
     *
     * @param validationPolicy 入站运行参数策略。
     * @param certificateService 渠道数字证书注册表服务。
     * @param confirmationService 通用业务确认与失败回执服务。
     * @param clock 统一业务时钟，用于校验证书有效期。
     */
    public ChannelCertificateGateService(
        InboundValidationPolicy validationPolicy,
        ChannelCertificateService certificateService,
        InboundConfirmationService confirmationService,
        Clock clock
    ) {
        this.validationPolicy = validationPolicy;
        this.certificateService = certificateService;
        this.confirmationService = confirmationService;
        this.clock = clock;
    }

    /**
     * 校验发送渠道是否满足数字证书绑定门禁要求。
     *
     * <p>实现要点：门禁关闭或命中豁免报文时返回 {@code null} 放行；否则要求渠道存在
     * {@code ACTIVE} 且处于有效期内的数字证书，不满足时直接生成失败回执并返回拒绝结果。
     *
     * @param source 已留痕的入站报文。
     * @param request 已解析的报文业务字段。
     *
     * @return 校验通过返回 {@code null}；被拦截时返回状态为 {@code REJECTED} 的统一入站结果。
     */
    public InboundResult validate(MessageRecord source, ParsedXmlMessage request) {
        if (!validationPolicy.isRequireCertificateBinding()) {
            return null;
        }
        if (source == null || isExempt(source)) {
            return null;
        }
        String channelCode = source.getSenderChannelCode();
        String displayChannel = channelCode == null ? "-" : channelCode.trim();
        ChannelCertificateRecord active = channelCode == null
            ? null
            : certificateService.findActive(channelCode.trim());
        if (active == null) {
            return confirmationService.reject(
                source,
                request,
                ERROR_NOT_BOUND,
                "未绑定数字证书：渠道 " + displayChannel + " 尚未通过 CCM.013.002 绑定生效中的数字证书"
            );
        }
        LocalDateTime now = LocalDateTime.now(clock);
        if (active.getValidFrom() != null && now.isBefore(active.getValidFrom())) {
            return confirmationService.reject(
                source,
                request,
                ERROR_NOT_YET_VALID,
                "数字证书尚未生效：渠道 " + displayChannel + " 当前绑定证书未到生效时间"
            );
        }
        if (active.getValidTo() != null && now.isAfter(active.getValidTo())) {
            return confirmationService.reject(
                source,
                request,
                ERROR_EXPIRED,
                "数字证书已过期：渠道 " + displayChannel + " 当前绑定证书已过期，请通过 CCM.013.002 更换新证书"
            );
        }
        return null;
    }

    /**
     * 判断报文是否豁免数字证书绑定门禁。
     *
     * <p>实现要点：仅豁免用于绑定/更换/撤销证书的 {@code CCM.013.002} 自身，以及票交所
     * {@code 000000} 发起的 {@code MEM.001}–{@code MEM.005} 主数据通知。
     *
     * @param source 已留痕的入站报文。
     *
     * @return 豁免返回 true。
     */
    private boolean isExempt(MessageRecord source) {
        String code = source.getMessageCode();
        if (CCM013.equals(code)) {
            return true;
        }
        return "000000".equals(source.getSenderChannelCode())
            && ("MEM.001.002".equals(code)
                || "MEM.002.002".equals(code)
                || "MEM.003.002".equals(code)
                || "MEM.004.002".equals(code)
                || "MEM.005.002".equals(code));
    }
}
