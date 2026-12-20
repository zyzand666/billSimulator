package com.finance.billsim.service;

import com.finance.billsim.config.InboundValidationPolicy;
import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BranchParticipantRecord;
import com.finance.billsim.domain.BusinessChannelRecord;
import com.finance.billsim.domain.MessagePayloadRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.protocol.ParsedXmlMessage;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * PKM.003.001 业务办理渠道加密公钥登记处理。
 *
 * <p><b>职责契约：</b>业务边界：校验 `MbrId` 与报文头发送渠道一致且为有效已登记的业务办理渠道，
 * 使用渠道当前 CCM013 证书验证 `PtcptSgntr` 裸签；通过后校验系统公钥已交付、`MbrPk` 是合法的
 * 标准 DER SM2 公钥，登记渠道公钥并返回 `CIM.001.002`。本期不做真实报文加解密。
 * <p><b>结构说明：</b>核心协作者为密钥登记服务、PKM 应答服务、证书验签服务、证书解析服务、
 * 业务主体主数据接口和报文持久化接口。
 * <p><b>关键不变量：</b>`MbrId` 必须等于报文头发送渠道且为在用业务办理渠道；验签失败不得登记
 * 渠道公钥；未完成系统公钥交付时不得登记；相同公钥（忽略 HEX 大小写）重复登记必须幂等。
 */
@Service
public class Pkm003KeyRegistrationService implements MessageHandler {
    private static final String BROADCAST_CHANNEL = "999999";
    private static final String INTEGRATED_PLATFORM_CHANNEL = "888888";

    private final SecurityKeyService securityKeyService;
    private final PkmResponseService responseService;
    private final MessageMapper messageMapper;
    private final BusinessSubjectMapper subjectMapper;
    private final SimulatorProperties properties;
    private final Sm2KeyService sm2KeyService;
    private final Ccm013CertificateService certificateService;
    private final PtcptSignatureService signatureService;
    private final InboundValidationPolicy validationPolicy;

    /**
     * 构造 PKM.003 处理器并保存运行期协作者（测试兼容重载）。
     */
    public Pkm003KeyRegistrationService(
        SecurityKeyService securityKeyService,
        PkmResponseService responseService,
        MessageMapper messageMapper,
        BusinessSubjectMapper subjectMapper,
        SimulatorProperties properties,
        Sm2KeyService sm2KeyService,
        Ccm013CertificateService certificateService,
        PtcptSignatureService signatureService
    ) {
        this(
            securityKeyService,
            responseService,
            messageMapper,
            subjectMapper,
            properties,
            sm2KeyService,
            certificateService,
            signatureService,
            null
        );
    }

    /**
     * 构造 PKM.003 处理器并保存运行期协作者。
     *
     * <p>实现要点：依赖密钥登记、应答生成、证书验签、渠道主数据校验、入站校验策略和报文状态更新，不引入加解密组件。
     *
     * @param securityKeyService 密钥登记服务。
     * @param responseService PKM 应答服务。
     * @param messageMapper 报文持久化接口。
     * @param subjectMapper 业务主体主数据接口，用于校验渠道有效性。
     * @param properties 仿真配置，提供通用确认码、失败码和签名策略。
     * @param sm2KeyService 国密 SM2 密钥服务，用于校验渠道公钥。
     * @param certificateService 数字证书解析服务，用于提取 `<MainBody>`。
     * @param signatureService 渠道 `PtcptSgntr` 裸签验签服务。
     * @param validationPolicy 入站运行参数校验策略（控制是否执行密码学验签）。
     */
    @Autowired
    public Pkm003KeyRegistrationService(
        SecurityKeyService securityKeyService,
        PkmResponseService responseService,
        MessageMapper messageMapper,
        BusinessSubjectMapper subjectMapper,
        SimulatorProperties properties,
        Sm2KeyService sm2KeyService,
        Ccm013CertificateService certificateService,
        PtcptSignatureService signatureService,
        InboundValidationPolicy validationPolicy
    ) {
        this.securityKeyService = securityKeyService;
        this.responseService = responseService;
        this.messageMapper = messageMapper;
        this.subjectMapper = subjectMapper;
        this.properties = properties;
        this.sm2KeyService = sm2KeyService;
        this.certificateService = certificateService;
        this.signatureService = signatureService;
        this.validationPolicy = validationPolicy;
    }

    /**
     * 判断当前处理器是否负责 PKM.003.001。
     *
     * <p>实现要点：只匹配安全控制分册的渠道公钥登记报文。
     *
     * @param messageCode CPES 报文编号。
     *
     * @return 匹配时返回 true。
     */
    @Override
    public boolean supports(String messageCode) {
        return "PKM.003.001".equals(messageCode);
    }

    /**
     * 处理 PKM.003.001：校验渠道身份、签名和公钥，登记渠道公钥并生成 CIM.001.002。
     *
     * <p>实现要点：先校验 `MbrId` 与报文头发送渠道一致，再验证裸签；通过后校验系统和渠道
     * 公钥状态；成功登记返回成功确认，失败不写渠道公钥。
     *
     * @param source 已持久化的 PKM.003 报文实例。
     * @param request 已解析的请求字段。
     * @param originalMessageCode 原报文编号。
     *
     * @return 处理结果说明。
     */
    @Override
    @Transactional
    public String handle(
        MessageRecord source,
        ParsedXmlMessage request,
        String originalMessageCode
    ) {
        String memberId = request.getMbrId();
        String senderChannel = source.getSenderChannelCode();
        if (memberId == null
            || memberId.trim().isEmpty()
            || !memberId.trim().equals(senderChannel)) {
            return reject(
                source,
                request,
                "MbrId 必须与报文头发送渠道一致"
            );
        }
        String normalizedMemberId = memberId.trim();
        String channelError = validateActiveChannel(normalizedMemberId);
        if (channelError != null) {
            return reject(source, request, channelError);
        }
        if (shouldVerifySignature()) {
            PtcptSignatureVerification verification = verifySignature(source, request, normalizedMemberId);
            if (!verification.isValid() && !allowUnbound(verification)) {
                messageMapper.updatePayloadSignatureResult(
                    source.getId(),
                    "VERIFY_FAILED:" + verification.getFailureReason()
                );
                return reject(
                    source,
                    request,
                    "PKM.003 数字签名验证失败：" + verification.getFailureReason()
                );
            }
            messageMapper.updatePayloadSignatureResult(
                source.getId(),
                verification.isValid() ? "VERIFIED" : "SKIPPED_ALLOW_UNBOUND"
            );
        } else {
            messageMapper.updatePayloadSignatureResult(
                source.getId(),
                "SKIPPED_BY_CONFIGURATION"
            );
        }
        String memberPublicKey = request.getMbrPk();
        if (memberPublicKey == null || memberPublicKey.trim().isEmpty()) {
            return reject(
                source,
                request,
                "业务办理渠道加密公钥不能为空"
            );
        }
        String normalizedPublicKey = memberPublicKey.trim().toUpperCase(Locale.ROOT);
        if (!securityKeyService.hasSystemDelivery(normalizedMemberId)) {
            return reject(
                source,
                request,
                "渠道尚未完成票据业务系统加密公钥申请"
            );
        }
        if (!sm2KeyService.isValidEncryptionPublicKey(normalizedPublicKey)) {
            return reject(
                source,
                request,
                "渠道加密公钥不是合法的标准 DER 编码 SM2 公钥 HEX"
            );
        }
        MessageRecord response = responseService.respondCim001(
            source,
            request,
            true,
            "渠道加密公钥登记成功"
        );
        boolean created = securityKeyService.registerChannelKey(
            normalizedMemberId,
            normalizedPublicKey,
            request.getMessageId(),
            response.getMessageId()
        );
        messageMapper.markProcessed(
            source.getId(),
            "COMPLETED",
            properties.getSuccessCode(),
            properties.getSuccessCode(),
            null
        );
        return created
            ? "channel key registered"
            : "channel key already registered";
    }

    /**
     * 验证渠道对 PKM.003 的裸签。
     *
     * <p>实现要点：从原始载荷提取 `<MainBody>`，用渠道当前生效 CCM013 证书验签；
     * 原始载荷或报文结构缺失时返回失败结果。
     *
     * @param source 已持久化的 PKM.003 报文实例。
     * @param request 已解析的请求字段。
     * @param memberId 已校验的业务办理渠道代码。
     *
     * @return 返回验签结果。
     */
    private PtcptSignatureVerification verifySignature(
        MessageRecord source,
        ParsedXmlMessage request,
        String memberId
    ) {
        MessagePayloadRecord payload = messageMapper.findPayload(source.getId());
        if (payload == null || payload.getRawXml() == null) {
            return new PtcptSignatureVerification(
                false,
                "ORIGINAL_PAYLOAD_MISSING",
                null
            );
        }
        String mainBody;
        try {
            mainBody = certificateService.extractMainBody(payload.getRawXml());
        } catch (BusinessValidationException exception) {
            return new PtcptSignatureVerification(
                false,
                "MAIN_BODY_MISSING",
                null
            );
        }
        return signatureService.verify(
            memberId,
            mainBody,
            request.getParticipantSignature()
        );
    }

    /**
     * 校验 `MbrId` 为非保留号且在用的已登记业务办理渠道。
     *
     * @param channelCode 6 位业务办理渠道代码。
     *
     * @return 校验通过返回 null，失败返回可读错误说明。
     */
    private String validateActiveChannel(String channelCode) {
        if (properties.getExchangeChannelCode().equals(channelCode)
            || BROADCAST_CHANNEL.equals(channelCode)
            || INTEGRATED_PLATFORM_CHANNEL.equals(channelCode)) {
            return "业务办理渠道代码无效（不能为票交所、综服平台或广播代码）：" + channelCode;
        }
        BusinessChannelRecord channel = subjectMapper.findChannel(channelCode);
        if (channel != null) {
            if (isActiveStatus(channel.getChannelStatus())) {
                return null;
            }
            return "业务办理渠道已停用：" + channelCode;
        }
        if (properties.findByChannelCode(channelCode) != null
            || (properties.getInternalChannelCodes() != null
                && properties.getInternalChannelCodes().contains(channelCode))) {
            return null;
        }
        for (BranchParticipantRecord branch : subjectMapper.findBranches()) {
            if (branch != null
                && channelCode.equals(branch.getBusinessChannelCode())
                && isActiveStatus(branch.getBranchStatus())) {
                return null;
            }
        }
        return "业务办理渠道未登记或已停用：" + channelCode;
    }

    private boolean isActiveStatus(String status) {
        return "ACTIVE".equals(status) || "ST01".equals(status);
    }

    private boolean shouldVerifySignature() {
        return validationPolicy == null || validationPolicy.isVerifyInboundSignature();
    }

    /**
     * 判断未绑定证书是否允许跳过验签。
     *
     * <p>实现要点：只有配置 `ALLOW_UNBOUND` 且失败原因是 `CERTIFICATE_NOT_BOUND` 时跳过；
     * 签名错误、证书过期等情况仍拒绝。
     *
     * @param verification 验签结果。
     *
     * @return 允许跳过返回 true。
     */
    private boolean allowUnbound(PtcptSignatureVerification verification) {
        return "ALLOW_UNBOUND".equalsIgnoreCase(
            properties.getSecurity().getPkmSignaturePolicy()
        ) && "CERTIFICATE_NOT_BOUND".equals(verification.getFailureReason());
    }

    /**
     * 返回失败通用业务确认并把原报文标记为拒绝。
     *
     * <p>实现要点：失败确认不登记渠道公钥；原报文处理结果码使用统一失败码。
     *
     * @param source 已持久化的 PKM.003 报文实例。
     * @param request 已解析的请求字段。
     * @param reason 失败原因。
     *
     * @return 统一拒绝说明。
     */
    private String reject(
        MessageRecord source,
        ParsedXmlMessage request,
        String reason
    ) {
        responseService.respondCim001(source, request, false, reason);
        messageMapper.markProcessed(
            source.getId(),
            "REJECTED",
            properties.getFailureCode(),
            properties.getFailureCode(),
            null
        );
        return "rejected: " + reason;
    }
}
