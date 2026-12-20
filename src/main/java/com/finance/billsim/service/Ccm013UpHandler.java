package com.finance.billsim.service;

import com.finance.billsim.config.InboundValidationPolicy;
import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BusinessChannelRecord;
import com.finance.billsim.domain.ChannelCertificateRecord;
import com.finance.billsim.domain.MessagePayloadRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.protocol.ParsedXmlMessage;
import com.finance.billsim.protocol.ProtocolException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * CCM.013.002 数字证书绑定通知的上行处理器（渠道 → 票交所）。
 *
 * <p><b>职责契约：</b>业务边界：本类校验证书变更类型，解析渠道上送的 PKCS#7 签名及内嵌证书，
 * 验签通过后登记或撤销渠道证书，并返回 CIM.001.002 通用业务确认；不负责生成下行 CCM013，
 * 也不处理登录门禁（CCM013 已由门禁豁免）。
 * <p><b>结构说明：</b>核心协作者为证书签名服务、渠道证书注册表、CIM001 应答服务、报文持久化接口
 * 和运行配置；入口为 {@code supports} 与 {@code handle}。报文原文从 `sim_message_payload`
 * 读取，保证验签覆盖的是实际接收字节中的 `<MainBody>`。
 * <p><b>关键不变量：</b>验签失败不得登记证书；CC00 上送同一张证书必须幂等；CC02 必须撤销当前
 * 生效证书；证书登记、CIM001 确认和原报文状态必须同事务提交；失败也必须生成失败确认并留痕，
 * 不能静默忽略。
 */
@Service
public class Ccm013UpHandler implements MessageHandler {
    private static final String CCM013 = "CCM.013.002";
    private static final String CC00 = "CC00";
    private static final String CC02 = "CC02";

    private final Ccm013CertificateService certificateService;
    private final ChannelCertificateService channelCertificateService;
    private final PkmResponseService responseService;
    private final Ccm013DownlinkService downlinkService;
    private final MessageMapper messageMapper;
    private final BusinessSubjectMapper subjectMapper;
    private final SimulatorProperties properties;
    private final InboundValidationPolicy validationPolicy;

    /**
     * 构造 CCM013 上行处理器并保存运行期协作者（测试兼容重载）。
     */
    public Ccm013UpHandler(
        Ccm013CertificateService certificateService,
        ChannelCertificateService channelCertificateService,
        PkmResponseService responseService,
        Ccm013DownlinkService downlinkService,
        MessageMapper messageMapper,
        SimulatorProperties properties
    ) {
        this(
            certificateService,
            channelCertificateService,
            responseService,
            downlinkService,
            messageMapper,
            null,
            properties,
            null
        );
    }

    /**
     * 构造 CCM013 上行处理器并保存运行期协作者（测试兼容重载）。
     */
    public Ccm013UpHandler(
        Ccm013CertificateService certificateService,
        ChannelCertificateService channelCertificateService,
        PkmResponseService responseService,
        Ccm013DownlinkService downlinkService,
        MessageMapper messageMapper,
        BusinessSubjectMapper subjectMapper,
        SimulatorProperties properties
    ) {
        this(
            certificateService,
            channelCertificateService,
            responseService,
            downlinkService,
            messageMapper,
            subjectMapper,
            properties,
            null
        );
    }

    /**
     * 构造 CCM013 上行处理器并保存运行期协作者。
     *
     * <p>实现要点：只保存证书验签、证书注册、确认报文、渠道主数据、入站校验策略和报文查询依赖，构造过程不访问数据库或文件。
     *
     * @param certificateService 数字证书签名和验签服务。
     * @param channelCertificateService 渠道证书注册表服务。
     * @param responseService CIM001 通用业务确认生成服务。
     * @param downlinkService CCM013 证书通知下行服务。
     * @param messageMapper 报文和原始载荷查询接口。
     * @param subjectMapper 业务主体主数据接口。
     * @param properties 仿真配置，提供成功码和失败码。
     * @param validationPolicy 入站运行参数校验策略（控制是否执行密码学验签）。
     */
    @Autowired
    public Ccm013UpHandler(
        Ccm013CertificateService certificateService,
        ChannelCertificateService channelCertificateService,
        PkmResponseService responseService,
        Ccm013DownlinkService downlinkService,
        MessageMapper messageMapper,
        BusinessSubjectMapper subjectMapper,
        SimulatorProperties properties,
        InboundValidationPolicy validationPolicy
    ) {
        this.certificateService = certificateService;
        this.channelCertificateService = channelCertificateService;
        this.responseService = responseService;
        this.downlinkService = downlinkService;
        this.messageMapper = messageMapper;
        this.subjectMapper = subjectMapper;
        this.properties = properties;
        this.validationPolicy = validationPolicy;
    }

    /**
     * 判断当前处理器是否负责 CCM.013.002。
     *
     * <p>实现要点：只匹配公共控制分册的数字证书绑定通知，不匹配 PKM 加密公钥报文。
     *
     * @param messageCode CPES 报文编号。
     *
     * @return 匹配时返回 true。
     */
    @Override
    public boolean supports(String messageCode) {
        return CCM013.equals(messageCode);
    }

    /**
     * 处理渠道上送的 CCM.013.002。
     *
     * <p>实现要点：先校验 `ChngTp` 只取 CC00/CC02；从原始载荷提取 `<MainBody>` 并用
     * `PtcptSgntr` 验签；验签通过后按变更类型登记或撤销证书，生成成功 CIM001；
     * 任一校验失败都生成失败 CIM001 并把原报文标记 `REJECTED`。
     *
     * <p>失败语义：变更类型非法、原始载荷缺失、验签失败、渠道未绑定证书或撤销证书不一致时
     * 不写证书状态；失败确认和原报文状态仍在同一事务内提交。
     *
     * @param source 已持久化的 CCM013 上行报文实例。
     * @param request 已解析的报文业务字段。
     * @param originalMessageCode 原报文编号。
     *
     * @return 处理结果说明，供报文处理状态和页面展示。
     */
    @Override
    @Transactional
    public String handle(
        MessageRecord source,
        ParsedXmlMessage request,
        String originalMessageCode
    ) {
        // CCM013 只有渠道上送一种业务语义；D 方向报文即使通过 down XSD，也不得进入证书绑定/撤销逻辑。
        if (!"U".equals(source.getDirection())) {
            throw new ProtocolException(
                "MESSAGE_DIRECTION_INVALID",
                "CCM.013.002 仅支持渠道上行，不接受下行方向报文"
            );
        }
        String changeType = request.getCertificateChangeType();
        if (!CC00.equals(changeType) && !CC02.equals(changeType)) {
            return reject(
                source,
                request,
                "变更类型必须为 CC00 新增或 CC02 撤销"
            );
        }
        String channelCode = source.getSenderChannelCode();
        if (channelCode == null || !channelCode.matches("[0-9]{6}")) {
            return reject(source, request, "上报渠道代码必须为 6 位数字");
        }
        if (channelCode.equals(properties.getExchangeChannelCode())) {
            return reject(source, request, "票交所不能作为上行数字证书绑定渠道");
        }
        BusinessChannelRecord channelRecord = subjectMapper == null
            ? null
            : subjectMapper.findChannel(channelCode);
        if (subjectMapper != null
            && channelRecord == null
            && properties.findByChannelCode(channelCode) == null) {
            return reject(source, request, "上报渠道 " + channelCode + " 未登记，禁止绑定或撤销数字证书");
        }
        if (channelRecord != null) {
            String status = channelRecord.getChannelStatus();
            if ("INACTIVE".equalsIgnoreCase(status) || "ST02".equalsIgnoreCase(status)) {
                return reject(source, request, "上报渠道 " + channelCode + " 已停用，禁止绑定或撤销数字证书");
            }
        }
        MessagePayloadRecord payload = messageMapper.findPayload(source.getId());
        if (payload == null || payload.getRawXml() == null) {
            return reject(source, request, "原始报文缺失，无法验证数字证书签名");
        }
        String signature = request.getParticipantSignature();
        Ccm013CertificateInfo certificateInfo;
        if (shouldVerifySignature()) {
            String mainBody;
            try {
                mainBody = certificateService.extractMainBody(payload.getRawXml());
            } catch (BusinessValidationException exception) {
                return reject(source, request, exception.getMessage());
            }
            Ccm013Verification verification = certificateService.verify(
                signature,
                mainBody
            );
            if (!verification.isValid()) {
                messageMapper.updatePayloadSignatureResult(
                    source.getId(),
                    "VERIFY_FAILED:" + verification.getFailureReason()
                );
                return reject(
                    source,
                    request,
                    "数字证书签名验证失败：" + verification.getFailureReason()
                );
            }
            messageMapper.updatePayloadSignatureResult(source.getId(), "VERIFIED_PKCS7");
            certificateInfo = verification.getCertificate();
        } else {
            messageMapper.updatePayloadSignatureResult(
                source.getId(),
                "SKIPPED_BY_CONFIGURATION"
            );
            certificateInfo = resolveCertificateWithoutVerification(
                channelCode,
                changeType,
                signature
            );
            if (certificateInfo == null) {
                return reject(source, request, "渠道没有生效中的数字证书，不能撤销");
            }
        }
        ChannelCertificateRecord record;
        try {
            record = CC00.equals(changeType)
                ? channelCertificateService.bind(
                    channelCode,
                    certificateInfo,
                    source
                )
                : channelCertificateService.revoke(
                    channelCode,
                    certificateInfo,
                    source
                );
        } catch (BusinessValidationException exception) {
            return reject(source, request, exception.getMessage());
        }
        String resultMessage = CC00.equals(changeType)
            ? "渠道数字证书绑定成功"
            : "渠道数字证书撤销成功";
        // 按公共控制分册 5.13：仅供应链平台（MT05）或 B2B 平台（MT06）在证书绑定成功后单独下发票交所证书；
        // 银行/非银/资管/存托类渠道在首次登录成功后由 ChannelSessionService 下发，避免双重下发。
        if (CC00.equals(changeType) && isPlatformChannel(channelRecord)) {
            downlinkService.sendToChannel(
                channelCode,
                CC00,
                java.util.Collections.emptyList(),
                source
            );
        }
        responseService.respondCim001ToChannel(
            source,
            request,
            channelCode,
            true,
            resultMessage
        );
        messageMapper.markProcessed(
            source.getId(),
            "COMPLETED",
            properties.getSuccessCode(),
            properties.getSuccessCode(),
            null
        );
        return resultMessage
            + "：" + record.getCertificateStatus()
            + "，指纹 " + record.getCertificateFingerprint();
    }

    /**
     * 生成失败 CIM001 并把原报文标记为拒绝。
     *
     * <p>实现要点：失败确认的接收方取传输头发送渠道，不使用 CCM013 报文中不存在的 `MbrId`；
     * 处理结果码使用统一失败码，处理说明保留具体原因，便于页面和报文查询定位。
     *
     * @param source 已持久化的 CCM013 上行报文实例。
     * @param request 已解析的报文业务字段。
     * @param reason 验签或业务校验失败的具体原因。
     *
     * @return 统一格式的拒绝说明。
     */
    private String reject(
        MessageRecord source,
        ParsedXmlMessage request,
        String reason
    ) {
        responseService.respondCim001ToChannel(
            source,
            request,
            source.getSenderChannelCode(),
            false,
            truncate(reason)
        );
        messageMapper.markProcessed(
            source.getId(),
            "REJECTED",
            "CERTIFICATE_REJECTED",
            properties.getFailureCode(),
            null
        );
        return "rejected: " + reason;
    }

    /**
     * 判断当前是否需要对上行 CCM.013.002 执行 PKCS#7 密码学验签。
     *
     * @return 开启验签返回 true。
     */
    private boolean shouldVerifySignature() {
        return validationPolicy == null || validationPolicy.isVerifyInboundSignature();
    }

    /**
     * 在关闭入站验签开关时解析待绑定或撤销的证书公开元数据。
     *
     * <p>实现要点：优先从上送 `PtcptSgntr` 中按 PKCS#7 或 X.509 无验签提取真实证书元数据；
     * 若外围系统无加密机仅上送占位签名（如 `SIMULATED`），则 `CC00` 回退使用该渠道本机模拟证书
     * 登记生效记录，`CC02` 回退定位渠道当前生效证书以完成撤销（无生效证书时返回 null 由调用方拒绝）。
     *
     * @param channelCode 6 位业务办理渠道代码。
     * @param changeType `CC00` 或 `CC02`。
     * @param signature 报文 `PtcptSgntr` 内容。
     *
     * @return 证书公开信息；`CC02` 且渠道无生效证书时返回 null。
     */
    private Ccm013CertificateInfo resolveCertificateWithoutVerification(
        String channelCode,
        String changeType,
        String signature
    ) {
        Ccm013CertificateInfo extracted =
            certificateService.extractCertificateWithoutVerification(signature);
        if (extracted != null) {
            return extracted;
        }
        if (CC00.equals(changeType)) {
            return certificateService.ensureChannelCertificate(channelCode);
        }
        ChannelCertificateRecord active = channelCertificateService.findActive(channelCode);
        if (active == null) {
            return null;
        }
        return new Ccm013CertificateInfo(
            channelCode,
            active.getCertificateSubject(),
            active.getCertificateIssuer(),
            active.getCertificateSerial(),
            active.getCertificateFingerprint(),
            active.getPublicKey(),
            active.getSignatureAlgorithm(),
            active.getValidFrom(),
            active.getValidTo()
        );
    }

    /**
     * 判断渠道是否属于供应链平台（MT05）或 B2B 平台（MT06）。
     *
     * @param channelRecord 渠道主数据记录，可为空。
     * @return 属于平台类渠道返回 true。
     */
    private boolean isPlatformChannel(BusinessChannelRecord channelRecord) {
        if (channelRecord == null || channelRecord.getChannelType() == null) {
            return false;
        }
        String type = channelRecord.getChannelType().trim();
        return "MT05".equalsIgnoreCase(type)
            || "SUPPLY_CHAIN".equalsIgnoreCase(type)
            || "MT06".equalsIgnoreCase(type)
            || "B2B".equalsIgnoreCase(type);
    }

    /**
     * 把失败说明截断到 CIM001 `PrcMsg` 的最大长度。
     *
     * <p>实现要点：CIM001 的处理说明最长 256 字符，超长会触发 XSD 校验失败；
     * 这里保留前 240 字符并追加省略号，保证失败确认本身可以落库。
     *
     * @param value 原始失败说明。
     *
     * @return 不超过 256 字符的说明。
     */
    private String truncate(String value) {
        String text = value == null ? "数字证书绑定失败" : value;
        if (text.length() <= 240) {
            return text;
        }
        return text.substring(0, 240) + "...";
    }
}
