package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.MessagePayloadRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.SecurityKeyRecord;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.SecurityKeyMapper;
import com.finance.billsim.protocol.ParsedXmlMessage;
import com.finance.billsim.protocol.SecureXmlMessageParser;
import com.finance.billsim.protocol.SimulatorXmlWriter;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.protocol.TransportHeaderCodec;
import com.finance.billsim.web.PkmChannelRequest;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/**
 * 安全控制页“替渠道发起 PKM.001 / PKM.003”的管理端上送编排服务。
 *
 * <p><b>职责契约：</b>业务边界：本类代表指定业务办理渠道按 up XSD 组装 PKM.001.001 或 PKM.003.001，
 * 使用渠道本机 SM2 证书私钥生成 {@code PtcptSgntr} 裸签后交由统一入站流程处理，再汇总上行报文、
 * 票交所应答（PKM.002.001 / CIM.001.002）与数据库实际密钥状态返回页面；不绕过任何入站门禁，
 * 也不直接写入 {@code sim_security_key}。
 * <p><b>结构说明：</b>核心协作者包括参与者校验器、证书服务、SM2 密钥服务、XML 组装器、传输头工厂与编解码器、
 * 统一入站服务、报文与密钥持久化接口及运行配置；对外入口为 {@code submitPkm001}、{@code submitPkm003}
 * 与 {@code registerOneStep}。
 * <p><b>关键不变量：</b>生成的上行报文发送方与报文体 {@code MbrId} 必须为所选 6 位渠道代码；
 * 报文标识号参与者段固定为 {@code 000000000}；密钥是否登记成功以入站执行后的数据库状态为准；
 * 仅在 {@code simulator.security.expose-private-keys=true} 且本次自动生成临时密钥时返回私钥 Base64。
 */
@Service
public class PkmChannelAdminService {
    private static final String PKM001 = "PKM.001.001";
    private static final String PKM002 = "PKM.002.001";
    private static final String PKM003 = "PKM.003.001";
    private static final String CIM001 = "CIM.001.002";
    private static final String COMPLETED = "COMPLETED";
    private static final String CHANNEL_PARTICIPANT_ZERO = "000000000";
    private static final String INTEGRATED_PLATFORM_CHANNEL = "888888";
    private static final Pattern XSD_PUBLIC_KEY_PATTERN = Pattern.compile(
        "^[a-zA-Z0-9\\-]{1,512}$"
    );
    private static final Pattern PROCESS_CODE = Pattern.compile(
        "(?s)<PrcCd>(.*?)</PrcCd>"
    );
    private static final Pattern PROCESS_MESSAGE = Pattern.compile(
        "(?s)<PrcMsg>(.*?)</PrcMsg>"
    );

    private final PublicControlParticipantResolver participantResolver;
    private final Ccm013CertificateService certificateService;
    private final Sm2KeyService sm2KeyService;
    private final SimulatorXmlWriter xmlWriter;
    private final TransportHeaderFactory headerFactory;
    private final TransportHeaderCodec headerCodec;
    private final InboundMessageService inboundMessageService;
    private final MessageMapper messageMapper;
    private final SecurityKeyMapper securityKeyMapper;
    private final SecureXmlMessageParser xmlParser;
    private final MessageIdService messageIdService;
    private final SimulatorProperties properties;
    private final Clock clock;

    /**
     * 构造 PKM 渠道代发编排服务并保存运行期协作者。
     *
     * <p>实现要点：只保存依赖引用，构造过程不访问数据库、不生成密钥。
     *
     * @param participantResolver 渠道校验器。
     * @param certificateService 渠道证书与裸签签名服务。
     * @param sm2KeyService SM2 加密密钥服务。
     * @param xmlWriter 公共/安全报文 XML 组装器。
     * @param headerFactory 191 字节传输头工厂。
     * @param headerCodec 传输头编解码器。
     * @param inboundMessageService 统一入站处理服务。
     * @param messageMapper 报文和原始载荷查询接口。
     * @param securityKeyMapper 密钥登记持久化接口。
     * @param xmlParser 安全 XML 解析器，用于读取应答处理码与处理说明。
     * @param messageIdService 报文标识号生成服务。
     * @param properties 仿真器运行配置。
     * @param clock 统一业务时钟。
     */
    public PkmChannelAdminService(
        PublicControlParticipantResolver participantResolver,
        Ccm013CertificateService certificateService,
        Sm2KeyService sm2KeyService,
        SimulatorXmlWriter xmlWriter,
        TransportHeaderFactory headerFactory,
        TransportHeaderCodec headerCodec,
        InboundMessageService inboundMessageService,
        MessageMapper messageMapper,
        SecurityKeyMapper securityKeyMapper,
        SecureXmlMessageParser xmlParser,
        MessageIdService messageIdService,
        SimulatorProperties properties,
        Clock clock
    ) {
        this.participantResolver = participantResolver;
        this.certificateService = certificateService;
        this.sm2KeyService = sm2KeyService;
        this.xmlWriter = xmlWriter;
        this.headerFactory = headerFactory;
        this.headerCodec = headerCodec;
        this.inboundMessageService = inboundMessageService;
        this.messageMapper = messageMapper;
        this.securityKeyMapper = securityKeyMapper;
        this.xmlParser = xmlParser;
        this.messageIdService = messageIdService;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * 代表渠道上送一条 PKM.001.001 申请系统加密公钥，并返回 PKM.002.001 应答与交付结果。
     *
     * <p>实现要点：组装 up XSD 报文并用渠道本机证书私钥对 {@code <MainBody>} 生成裸签，
     * 交给统一入站流程执行故障/证书/登录门禁及验签；无论通过或拒绝都回读应答报文与交付记录。
     *
     * @param request 包含目标 6 位渠道代码的请求体。
     *
     * @return 上行报文、验签状态、系统加密公钥交付状态与 PKM.002.001 应答摘要。
     */
    public PkmSubmissionResult submitPkm001(PkmChannelRequest request) {
        PublicControlParticipant participant = requireChannel(request);
        String channelCode = participant.getChannelCode();
        String messageId = messageIdService.nextChannelMessageId(
            channelCode,
            CHANNEL_PARTICIPANT_ZERO
        );
        String xml = xmlWriter.pkm001Up(
            messageId,
            LocalDateTime.now(clock),
            channelCode,
            "SIMULATED"
        );
        String mainBody = certificateService.extractMainBody(xml);
        String signature = certificateService.signNakedAsChannelOrEphemeral(channelCode, mainBody);
        xml = certificateService.applySignature(xml, "PtcptSgntr", signature);

        TransportHeader header = headerFactory.outgoing(
            PKM001,
            messageId,
            channelCode,
            properties.getExchangeChannelCode(),
            channelCode,
            properties.getExchangeChannelCode(),
            "U"
        );
        // 《概述分册》§2.2：渠道级上行报文申请人类型填 1（金融机构/渠道），应答人（票交所）填空格。
        header.setOriginalSenderType("1");
        header.setOriginalReceiverType(" ");
        InboundResult inboundResult = inboundMessageService.handle(
            headerCodec.assemble(header, xml.getBytes(StandardCharsets.UTF_8))
        );
        MessageRecord source = messageMapper.findById(inboundResult.getMessageInstanceId());
        MessagePayloadRecord sourcePayload = source == null
            ? null
            : messageMapper.findPayload(source.getId());
        MessageRecord response = findResponse(source, PKM002, CIM001);
        boolean completed = COMPLETED.equals(inboundResult.getStatus());
        SecurityKeyRecord activeDelivery = completed
            ? securityKeyMapper.findActive(channelCode, SecurityKeyService.TYPE_SYSTEM_DELIVERY)
            : null;
        return new PkmSubmissionResult(
            PKM001,
            source == null ? inboundResult.getMessageInstanceId() : source.getId(),
            source == null ? messageId : source.getMessageId(),
            inboundResult.getStatus(),
            inboundResult.getResultMessage(),
            channelCode,
            SecurityKeyService.TYPE_SYSTEM_DELIVERY,
            activeDelivery == null ? null : activeDelivery.getKeyVersion(),
            activeDelivery == null ? "REJECTED" : activeDelivery.getKeyStatus(),
            activeDelivery == null ? null : activeDelivery.getKeyValue(),
            false,
            null,
            signature.length(),
            sourcePayload == null ? null : sourcePayload.getSignatureResult(),
            response == null ? null : response.getMessageCode(),
            response == null ? null : response.getId(),
            response == null ? null : response.getMessageId(),
            response == null ? null : response.getProcessingStatus(),
            response == null ? null : responseResultCode(response),
            response == null ? null : responseResultMessage(response)
        );
    }

    /**
     * 代表渠道上送一条 PKM.003.001 登记渠道加密公钥，并返回 CIM.001.002 确认与登记结果。
     *
     * <p>实现要点：当请求未提供 {@code memberPublicKey} 时，自动生成一对真实 SM2 密钥对并取标准
     * X.509 DER HEX 公钥上送；手动提供时先校验字符集与长度满足 up XSD 约束，再交由统一入站流程
     * 验证门禁、渠道裸签、PKM.001 交付前置条件和 SM2 公钥合法性。
     *
     * @param request 包含目标 6 位渠道代码及可选渠道公钥 HEX 的请求体。
     *
     * @return 上行报文、验签状态、渠道公钥登记版本与 CIM.001.002 确认摘要。
     */
    public PkmSubmissionResult submitPkm003(PkmChannelRequest request) {
        PublicControlParticipant participant = requireChannel(request);
        String channelCode = participant.getChannelCode();
        String submittedKey = request.getMemberPublicKey() == null
            ? ""
            : request.getMemberPublicKey().trim();
        boolean autoGenerated = submittedKey.isEmpty();
        String generatedPrivateKeyBase64 = null;
        if (autoGenerated) {
            KeyPair ephemeral = sm2KeyService.generateEphemeralKeyPair();
            submittedKey = sm2KeyService.publicKeyDerHex(ephemeral);
            if (properties.getSecurity().isExposePrivateKeys()) {
                generatedPrivateKeyBase64 = Base64.getEncoder().encodeToString(
                    ephemeral.getPrivate().getEncoded()
                );
            }
        } else if (!XSD_PUBLIC_KEY_PATTERN.matcher(submittedKey).matches()) {
            throw new BusinessValidationException(
                "PKM_PUBLIC_KEY_FORMAT_INVALID",
                "渠道加密公钥不符合 XSD（Max512AlphaNumericSymbolText）字符或长度约束（1—512 位，且不得含空格、换行或特殊符号）；标准 SM2 公钥须为偶数位十六进制 DER HEX"
            );
        }

        String messageId = messageIdService.nextChannelMessageId(
            channelCode,
            CHANNEL_PARTICIPANT_ZERO
        );
        String xml = xmlWriter.pkm003Up(
            messageId,
            LocalDateTime.now(clock),
            channelCode,
            submittedKey,
            "SIMULATED"
        );
        String mainBody = certificateService.extractMainBody(xml);
        String signature = certificateService.signNakedAsChannelOrEphemeral(channelCode, mainBody);
        xml = certificateService.applySignature(xml, "PtcptSgntr", signature);

        TransportHeader header = headerFactory.outgoing(
            PKM003,
            messageId,
            channelCode,
            properties.getExchangeChannelCode(),
            channelCode,
            properties.getExchangeChannelCode(),
            "U"
        );
        // 《概述分册》§2.2：渠道级上行报文申请人类型填 1（金融机构/渠道），应答人（票交所）填空格。
        header.setOriginalSenderType("1");
        header.setOriginalReceiverType(" ");
        InboundResult inboundResult = inboundMessageService.handle(
            headerCodec.assemble(header, xml.getBytes(StandardCharsets.UTF_8))
        );
        MessageRecord source = messageMapper.findById(inboundResult.getMessageInstanceId());
        MessagePayloadRecord sourcePayload = source == null
            ? null
            : messageMapper.findPayload(source.getId());
        MessageRecord response = findResponse(source, CIM001, null);
        boolean completed = COMPLETED.equals(inboundResult.getStatus());
        SecurityKeyRecord activeChannelKey = completed
            ? securityKeyMapper.findActive(channelCode, SecurityKeyService.TYPE_CHANNEL)
            : null;
        return new PkmSubmissionResult(
            PKM003,
            source == null ? inboundResult.getMessageInstanceId() : source.getId(),
            source == null ? messageId : source.getMessageId(),
            inboundResult.getStatus(),
            inboundResult.getResultMessage(),
            channelCode,
            SecurityKeyService.TYPE_CHANNEL,
            activeChannelKey == null ? null : activeChannelKey.getKeyVersion(),
            activeChannelKey == null ? "REJECTED" : activeChannelKey.getKeyStatus(),
            completed && activeChannelKey != null ? activeChannelKey.getKeyValue() : submittedKey,
            autoGenerated,
            generatedPrivateKeyBase64,
            signature.length(),
            sourcePayload == null ? null : sourcePayload.getSignatureResult(),
            response == null ? null : response.getMessageCode(),
            response == null ? null : response.getId(),
            response == null ? null : response.getMessageId(),
            response == null ? null : response.getProcessingStatus(),
            response == null ? null : responseResultCode(response),
            response == null ? null : responseResultMessage(response)
        );
    }

    /**
     * 代表渠道依次执行 PKM.001.001（系统加密公钥申请）与 PKM.003.001（渠道加密公钥登记）。
     *
     * <p>实现要点：先调用 {@link #submitPkm001}，若第一步被拒绝（例如未绑证书或未登录）则立即停止并返回
     * 拒绝明细；第一步完成后再调用 {@link #submitPkm003} 完成渠道公钥登记。
     *
     * @param request 包含目标 6 位渠道代码及可选渠道公钥 HEX 的请求体。
     *
     * @return 两步完整执行结果汇总。
     */
    public PkmOnboardingResult registerOneStep(PkmChannelRequest request) {
        requireChannel(request);
        String submittedKey = request.getMemberPublicKey() == null
            ? ""
            : request.getMemberPublicKey().trim();
        if (!submittedKey.isEmpty() && !XSD_PUBLIC_KEY_PATTERN.matcher(submittedKey).matches()) {
            throw new BusinessValidationException(
                "PKM_PUBLIC_KEY_FORMAT_INVALID",
                "渠道加密公钥不符合 XSD（Max512AlphaNumericSymbolText）字符或长度约束（1—512 位，且不得含空格、换行或特殊符号）；标准 SM2 公钥须为偶数位十六进制 DER HEX"
            );
        }
        PkmSubmissionResult pkm001 = submitPkm001(request);
        if (!COMPLETED.equals(pkm001.getProcessingStatus())) {
            String reason = firstNonBlank(
                pkm001.getResponseResultMessage(),
                pkm001.getResultMessage(),
                "PKM.001 未通过处理"
            );
            return new PkmOnboardingResult(
                pkm001.getChannelCode(),
                false,
                "第 1 步 PKM.001 系统加密公钥申请被拒绝：" + reason,
                pkm001,
                null
            );
        }
        PkmSubmissionResult pkm003 = submitPkm003(request);
        boolean completed = COMPLETED.equals(pkm003.getProcessingStatus());
        String summary = completed
            ? "渠道 " + pkm001.getChannelCode()
                + " 已依次完成 PKM.001 系统公钥申请与 PKM.003 渠道公钥登记（v"
                + (pkm003.getKeyVersion() == null ? 1 : pkm003.getKeyVersion()) + "）"
            : "第 1 步 PKM.001 已完成，但第 2 步 PKM.003 渠道公钥登记被拒绝："
                + firstNonBlank(
                    pkm003.getResponseResultMessage(),
                    pkm003.getResultMessage(),
                    "PKM.003 未通过处理"
                );
        return new PkmOnboardingResult(
            pkm001.getChannelCode(),
            completed,
            summary,
            pkm001,
            pkm003
        );
    }

    /**
     * 校验请求体并解析有效的 6 位业务办理渠道。
     *
     * @param request 页面提交的 PKM 请求体。
     *
     * @return 已校验的渠道参与者信息。
     */
    private PublicControlParticipant requireChannel(PkmChannelRequest request) {
        if (request == null) {
            throw new BusinessValidationException(
                "PKM_REQUEST_REQUIRED",
                "PKM 报文上送请求不能为空"
            );
        }
        String rawChannel = request.getChannelCode() == null
            ? ""
            : request.getChannelCode().trim();
        if (INTEGRATED_PLATFORM_CHANNEL.equals(rawChannel)) {
            throw new BusinessValidationException(
                "QUERY_PARTICIPANT_INVALID",
                "票交所综服平台（888888）不适用 PKM 安全控制报文"
            );
        }
        return participantResolver.requireChannel(
            request.getChannelCode(),
            "PKM 安全控制渠道"
        );
    }

    /**
     * 从同一关联链查找应答报文，优先匹配主应答编号并支持兜底编号。
     *
     * @param source 上行 PKM 报文实例。
     * @param primaryCode 首选应答报文编号（例如 PKM.002.001 或 CIM.001.002）。
     * @param fallbackCode 兜底应答报文编号，可为 null。
     *
     * @return 匹配的最后一条应答报文；未找到时返回 null。
     */
    private MessageRecord findResponse(
        MessageRecord source,
        String primaryCode,
        String fallbackCode
    ) {
        if (source == null || source.getCorrelationId() == null) {
            return null;
        }
        MessageRecord primary = null;
        MessageRecord fallback = null;
        for (MessageRecord message : messageMapper.findByCorrelationId(
            source.getCorrelationId()
        )) {
            if (primaryCode.equals(message.getMessageCode())) {
                primary = message;
            } else if (fallbackCode != null && fallbackCode.equals(message.getMessageCode())) {
                fallback = message;
            }
        }
        return primary != null ? primary : fallback;
    }

    /**
     * 读取应答报文中的处理结果码，优先使用已落库结果码，缺失时回退解析原始 XML 的 `PrcCd`。
     *
     * @param response 应答报文实例。
     *
     * @return 处理结果码；无法解析时返回 null。
     */
    private String responseResultCode(MessageRecord response) {
        if (response.getProcessingResultCode() != null
            && !response.getProcessingResultCode().trim().isEmpty()) {
            return response.getProcessingResultCode();
        }
        MessagePayloadRecord payload = messageMapper.findPayload(response.getId());
        if (payload == null || payload.getRawXml() == null) {
            return null;
        }
        try {
            ParsedXmlMessage parsed = xmlParser.parse(
                payload.getRawXml().getBytes(StandardCharsets.UTF_8)
            );
            if (parsed.getProcessingResultCode() != null
                && !parsed.getProcessingResultCode().trim().isEmpty()) {
                return parsed.getProcessingResultCode();
            }
        } catch (RuntimeException exception) {
            // 解析失败时使用正则兜底提取 PrcCd。
        }
        Matcher matcher = PROCESS_CODE.matcher(payload.getRawXml());
        return matcher.find() ? matcher.group(1) : null;
    }

    /**
     * 读取应答报文中的处理结果说明（`PrcMsg`）。
     *
     * @param response 应答报文实例。
     *
     * @return 处理说明文本；缺失时返回 null。
     */
    private String responseResultMessage(MessageRecord response) {
        MessagePayloadRecord payload = messageMapper.findPayload(response.getId());
        if (payload == null || payload.getRawXml() == null) {
            return null;
        }
        try {
            ParsedXmlMessage parsed = xmlParser.parse(
                payload.getRawXml().getBytes(StandardCharsets.UTF_8)
            );
            if (parsed.getProcessMessage() != null && !parsed.getProcessMessage().trim().isEmpty()) {
                return parsed.getProcessMessage();
            }
        } catch (RuntimeException exception) {
            // 解析失败时使用正则兜底提取 PrcMsg。
        }
        Matcher matcher = PROCESS_MESSAGE.matcher(payload.getRawXml());
        return matcher.find() ? matcher.group(1) : null;
    }

    /**
     * 返回首个非空非空白字符串。
     *
     * @param candidates 候选文本。
     *
     * @return 首个有效文本；均为空时返回空串。
     */
    private String firstNonBlank(String... candidates) {
        for (String candidate : candidates) {
            if (candidate != null && !candidate.trim().isEmpty()) {
                return candidate.trim();
            }
        }
        return "";
    }
}
