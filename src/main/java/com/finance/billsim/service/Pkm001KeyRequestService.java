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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * PKM.001.001 票据业务系统加密公钥申请处理。
 *
 * <p><b>职责契约：</b>业务边界：校验报文体 `MbrId` 与报文头发送渠道一致且为有效已登记的
 * 业务办理渠道，并使用渠道当前 CCM013 证书验证 `PtcptSgntr` 裸签；通过后记录系统公钥交付
 * 并返回 `PKM.002.001`。系统加密公钥和 `PKM.002` 的 `CdesSgntr` 使用真实 SM2 密钥生成/签名，
 * 不做报文加解密。
 * <p><b>结构说明：</b>核心协作者为密钥登记服务、PKM 应答服务、证书验签服务、证书解析服务、
 * 业务主体主数据接口和报文持久化接口。
 * <p><b>关键不变量：</b>`MbrId` 必须等于报文头发送渠道且为在用业务办理渠道；验签失败不得写
 * `SYSTEM_DELIVERY`；成功响应必须携带系统公钥；失败响应不得携带 `AnsInf`。
 */
@Service
public class Pkm001KeyRequestService implements MessageHandler {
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
     * 构造 PKM.001 处理器并保存运行期协作者（测试兼容重载）。
     */
    public Pkm001KeyRequestService(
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
     * 构造 PKM.001 处理器并保存运行期协作者。
     *
     * <p>实现要点：依赖密钥登记、应答生成、证书验签、渠道主数据校验、入站校验策略和报文状态更新，不引入加解密组件。
     *
     * @param securityKeyService 密钥登记服务。
     * @param responseService PKM 应答服务。
     * @param messageMapper 报文持久化接口。
     * @param subjectMapper 业务主体主数据接口，用于校验渠道有效性。
     * @param properties 仿真配置，提供系统公钥、成功码和签名策略。
     * @param sm2KeyService 国密 SM2 密钥服务，提供真实系统加密公钥。
     * @param certificateService 数字证书解析服务，用于提取 `<MainBody>`。
     * @param signatureService 渠道 `PtcptSgntr` 裸签验签服务。
     * @param validationPolicy 入站运行参数校验策略（控制是否执行密码学验签）。
     */
    @Autowired
    public Pkm001KeyRequestService(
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
     * 判断当前处理器是否负责 PKM.001.001。
     *
     * <p>实现要点：只匹配安全控制分册的系统公钥申请报文。
     *
     * @param messageCode CPES 报文编号。
     *
     * @return 匹配时返回 true。
     */
    @Override
    public boolean supports(String messageCode) {
        return "PKM.001.001".equals(messageCode);
    }

    /**
     * 处理 PKM.001.001：校验渠道身份和签名，记录系统公钥交付并生成 PKM.002.001。
     *
     * <p>实现要点：先校验 `MbrId` 与报文头发送渠道一致，再从原始载荷提取 `<MainBody>`
     * 并验证渠道裸签；通过后写入 `SYSTEM_DELIVERY` 记录、生成成功应答；任一失败返回失败
     * `PKM.002` 且不写交付记录。
     *
     * @param source 已持久化的 PKM.001 报文实例。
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
                    "PKM.001 数字签名验证失败：" + verification.getFailureReason()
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
        String currentSystemPublicKey = sm2KeyService.systemEncryptionPublicKey();
        MessageRecord response = responseService.respondPkm002(
            source,
            request,
            true,
            "票据业务系统加密公钥申请成功",
            currentSystemPublicKey
        );
        securityKeyService.recordSystemDelivery(
            normalizedMemberId,
            currentSystemPublicKey,
            request.getMessageId(),
            response.getMessageId()
        );
        messageMapper.markProcessed(
            source.getId(),
            "COMPLETED",
            properties.getSecurity().getPkmSuccessCode(),
            properties.getSecurity().getPkmSuccessCode(),
            null
        );
        return "PKM.002 generated";
    }

    /**
     * 验证渠道对 PKM.001 的裸签。
     *
     * <p>实现要点：从原始载荷提取 `<MainBody>`，用渠道当前生效 CCM013 证书验签；
     * 原始载荷或报文结构缺失时返回失败结果。
     *
     * @param source 已持久化的 PKM.001 报文实例。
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
     * 返回失败 PKM.002 并把原报文标记为拒绝。
     *
     * <p>实现要点：失败响应不携带 `AnsInf`；原报文处理结果码使用安全控制失败码。
     *
     * @param source 已持久化的 PKM.001 报文实例。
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
        responseService.respondPkm002(source, request, false, reason);
        messageMapper.markProcessed(
            source.getId(),
            "REJECTED",
            properties.getSecurity().getPkmFailureCode(),
            properties.getSecurity().getPkmFailureCode(),
            null
        );
        return "rejected: " + reason;
    }
}
