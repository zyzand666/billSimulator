package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.ChannelCertificateRecord;
import com.finance.billsim.domain.MessagePayloadRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.PublicControlExtensionInfo;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.protocol.PublicControlXmlWriter;
import com.finance.billsim.protocol.SecureXmlMessageParser;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.protocol.TransportHeaderCodec;
import com.finance.billsim.web.PublicControlCertificateRequest;
import com.finance.billsim.web.PublicControlExtensionRequest;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/**
 * 公共控制页“渠道 → 票交所”CCM.013.002 的管理端上送编排。
 *
 * <p><b>职责契约：</b>业务边界：本类代表一个业务办理渠道生成带新数字证书签名的上行 CCM013，
 * 交给统一入站流程完成验签、证书绑定/撤销和 CIM001 确认，再把上行与确认结果汇总给页面；
 * 不直接修改证书注册表，也不执行 HTTP 下行。
 * <p><b>结构说明：</b>核心协作者包括证书服务、证书注册表、参与者校验器、XML 组装器、传输头
 * 工厂和编解码器、统一入站服务、报文查询和运行配置；入口为 {@code overview} 与
 * {@code announce}。CC00 会先生成渠道新证书，CC02 使用本机已有证书签字。
 * <p><b>关键不变量：</b>生成的上行报文必须由所选渠道自己发送；签名只使用该渠道本机证书；
 * 证书是否真正绑定以入站处理后的注册表为准；页面返回的确认必须能在同一关联链上找到
 * CIM.001.002，不能把“已生成上行报文”说成“票交所已确认绑定”。
 */
@Service
public class Ccm013CertificateAdminService {
    private static final String CCM013 = "CCM.013.002";
    private static final String CIM001 = "CIM.001.002";
    private static final String CC00 = "CC00";
    private static final String CC02 = "CC02";
    private static final int MAX_ROWS = 100;
    private static final int MAX_EXTENSION_NAME_LENGTH = 150;
    private static final int MAX_EXTENSION_VALUE_LENGTH = 2000;
    private static final Pattern PROCESS_MESSAGE = Pattern.compile(
        "(?s)<PrcMsg>(.*?)</PrcMsg>"
    );

    private final Ccm013CertificateService certificateService;
    private final ChannelCertificateService channelCertificateService;
    private final PublicControlParticipantResolver participantResolver;
    private final PublicControlMessageService messageService;
    private final PublicControlXmlWriter xmlWriter;
    private final TransportHeaderFactory headerFactory;
    private final TransportHeaderCodec headerCodec;
    private final InboundMessageService inboundMessageService;
    private final MessageMapper messageMapper;
    private final SecureXmlMessageParser xmlParser;
    private final MessageIdService messageIdService;
    private final SimulatorProperties properties;
    private final Clock clock;

    /**
     * 构造渠道证书上送编排服务并保存运行期协作者。
     *
     * <p>实现要点：只保存依赖引用，构造过程不生成证书、不访问数据库。
     *
     * @param certificateService 数字证书签名服务。
     * @param channelCertificateService 渠道证书注册表服务。
     * @param participantResolver 渠道参与者校验器。
     * @param messageService 公共控制目标渠道和名称来源。
     * @param xmlWriter 公共控制 XML 组装器。
     * @param headerFactory 191 字节报文头工厂。
     * @param headerCodec 报文头编解码器。
     * @param inboundMessageService 统一入站处理服务。
     * @param messageMapper 报文和原始载荷查询接口。
     * @param xmlParser 安全 XML 解析组件，用于读取 CIM001 处理说明。
     * @param messageIdService 报文标识号生成组件。
     * @param properties 仿真器运行配置。
     * @param clock 统一业务时钟。
     */
    public Ccm013CertificateAdminService(
        Ccm013CertificateService certificateService,
        ChannelCertificateService channelCertificateService,
        PublicControlParticipantResolver participantResolver,
        PublicControlMessageService messageService,
        PublicControlXmlWriter xmlWriter,
        TransportHeaderFactory headerFactory,
        TransportHeaderCodec headerCodec,
        InboundMessageService inboundMessageService,
        MessageMapper messageMapper,
        SecureXmlMessageParser xmlParser,
        MessageIdService messageIdService,
        SimulatorProperties properties,
        Clock clock
    ) {
        this.certificateService = certificateService;
        this.channelCertificateService = channelCertificateService;
        this.participantResolver = participantResolver;
        this.messageService = messageService;
        this.xmlWriter = xmlWriter;
        this.headerFactory = headerFactory;
        this.headerCodec = headerCodec;
        this.inboundMessageService = inboundMessageService;
        this.messageMapper = messageMapper;
        this.xmlParser = xmlParser;
        this.messageIdService = messageIdService;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * 返回票交所证书和全部渠道证书绑定历史。
     *
     * <p>实现要点：票交所证书从本机证书文件读取，渠道绑定从注册表读取，再用公共控制目标列表
     * 补齐渠道名称和内部模拟标记；没有绑定记录的渠道不出现在结果中。
     *
     * @return 返回证书总览。
     */
    public Ccm013CertificateOverview overview() {
        Map<String, PublicControlTarget> targets =
            new HashMap<String, PublicControlTarget>();
        for (PublicControlTarget target : messageService.targets()) {
            targets.put(target.getChannelCode(), target);
        }
        List<Ccm013CertificateBindingView> bindings =
            new ArrayList<Ccm013CertificateBindingView>();
        for (ChannelCertificateRecord record : channelCertificateService.findAll()) {
            PublicControlTarget target = targets.get(record.getChannelCode());
            bindings.add(new Ccm013CertificateBindingView(
                record.getChannelCode(),
                target == null ? record.getChannelCode() : target.getChannelName(),
                properties.isInternalSimulatedTarget(record.getChannelCode()),
                record.getCertificateStatus(),
                record.getChangeType(),
                record.getCertificateSerial(),
                record.getCertificateSubject(),
                record.getCertificateIssuer(),
                record.getCertificateFingerprint(),
                record.getPublicKey(),
                record.getSignatureAlgorithm(),
                record.getValidFrom(),
                record.getValidTo(),
                record.getBoundAt(),
                record.getBoundMessageInstanceId(),
                record.getBoundMessageId(),
                record.getRevokedAt(),
                record.getRevokedMessageInstanceId(),
                record.getRevokedMessageId(),
                record.getUpdatedAt()
            ));
        }
        return new Ccm013CertificateOverview(
            certificateService.exchangeCertificate(),
            bindings
        );
    }

    /**
     * 代表渠道上送一条 CCM.013.002 并返回票交所确认。
     *
     * <p>实现要点：CC00 先生成渠道新证书并加签，CC02 使用渠道当前证书加签；报文头发送方为渠道、
     * 接收方为票交所；交给统一入站流程后，从同一关联链读取 CIM.001.002，并回读注册表得到
     * 实际绑定/撤销状态。扩展属性可选，最多 100 条。
     *
     * <p>失败语义：渠道非法、变更类型非法、扩展属性为空或超长时抛出
     * BusinessValidationException；入站验签或绑定失败时仍返回上行和确认信息，
     * 但 {@code processingStatus} 和证书状态如实反映拒绝，例如对没有生效证书的渠道上送 CC02
     * 会收到 CIM001 失败确认。
     *
     * @param request 渠道代码、证书变更类型和可选扩展属性。
     *
     * @return 返回上行处理结果、证书信息和 CIM001 确认。
     */
    public Ccm013AnnouncementResult announce(PublicControlCertificateRequest request) {
        if (request == null) {
            throw new BusinessValidationException(
                "CERTIFICATE_REQUEST_REQUIRED",
                "数字证书绑定请求不能为空"
            );
        }
        String changeType = requireChangeType(request.getChangeType());
        PublicControlParticipant participant = participantResolver.requireChannel(
            request.getChannelCode(),
            "数字证书绑定渠道"
        );
        List<PublicControlExtensionInfo> extensions =
            buildExtensions(request.getExtensions());
        Ccm013CertificateService.CertificateBackup channelBackup =
            certificateService.backupChannelCertificate(participant.getChannelCode());
        Ccm013CertificateInfo certificate;
        String signature;
        InboundResult inboundResult;
        try {
            if (CC00.equals(changeType)) {
                certificate = certificateService.rotateChannelCertificate(
                    participant.getChannelCode()
                );
            } else {
                // 渠道没有本机证书时也生成一张再上送，由票交所按“没有生效证书”返回失败确认，
                // 页面能够看到完整的 CCM013 -> CIM001 拒绝链路，而不是在本地提前拦截。
                certificate = certificateService.ensureChannelCertificate(
                    participant.getChannelCode()
                );
            }
            String messageId = messageIdService.nextChannelMessageId(
                participant.getChannelCode(),
                "000000000"
            );
            String xml = xmlWriter.ccm013Up(
                messageId,
                LocalDateTime.now(clock),
                changeType,
                extensions,
                "SIMULATED"
            );
            String mainBody = certificateService.extractMainBody(xml);
            signature = certificateService.signAsChannel(
                participant.getChannelCode(),
                mainBody
            );
            xml = certificateService.applySignature(xml, "PtcptSgntr", signature);
            TransportHeader header = headerFactory.outgoing(
                CCM013,
                messageId,
                participant.getChannelCode(),
                properties.getExchangeChannelCode(),
                participant.getChannelCode(),
                properties.getExchangeChannelCode(),
                "U"
            );
            inboundResult = inboundMessageService.handle(
                headerCodec.assemble(header, xml.getBytes(StandardCharsets.UTF_8))
            );
        } catch (RuntimeException exception) {
            certificateService.restoreCertificate(channelBackup);
            throw exception;
        }
        MessageRecord source = messageMapper.findById(
            inboundResult.getMessageInstanceId()
        );
        MessageRecord confirmation = findConfirmation(source);
        MessageRecord autoDownlink = findAutoDownlink(source);
        ChannelCertificateRecord binding = findBinding(
            participant.getChannelCode(),
            changeType,
            certificate,
            source.getId()
        );
        // 只有本次上送确实写入注册表时才保留新磁盘密钥；被拒绝（FA00/ST02/指纹不匹配等）时回滚磁盘证书，避免与 DB 失配。
        boolean accepted = binding != null;
        if (!accepted) {
            certificateService.restoreCertificate(channelBackup);
        }
        return new Ccm013AnnouncementResult(
            CCM013,
            source.getId(),
            source.getMessageId(),
            inboundResult.getStatus(),
            inboundResult.getResultMessage(),
            participant.getChannelCode(),
            changeType,
            accepted ? binding.getCertificateStatus() : "REJECTED",
            accepted ? binding.getCertificateSerial() : null,
            accepted ? binding.getCertificateSubject() : null,
            accepted ? binding.getCertificateFingerprint() : null,
            accepted ? binding.getValidFrom() : null,
            accepted ? binding.getValidTo() : null,
            signature.length(),
            confirmation == null ? null : confirmation.getId(),
            confirmation == null ? null : confirmation.getMessageId(),
            confirmation == null ? null : confirmation.getProcessingStatus(),
            confirmation == null ? null : confirmation.getProcessingResultCode(),
            confirmation == null ? null : confirmationMessage(confirmation),
            autoDownlink == null ? null : autoDownlink.getId(),
            autoDownlink == null ? null : autoDownlink.getMessageId()
        );
    }

    /**
     * 从同一关联链读取平台渠道绑定成功后自动触发的下行 CCM.013.002 证书通知报文。
     */
    private MessageRecord findAutoDownlink(MessageRecord source) {
        if (source == null || source.getCorrelationId() == null) {
            return null;
        }
        MessageRecord downlink = null;
        for (MessageRecord message : messageMapper.findByCorrelationId(
            source.getCorrelationId()
        )) {
            if (CCM013.equals(message.getMessageCode())
                && "D".equals(message.getDirection())) {
                downlink = message;
            }
        }
        return downlink;
    }

    /**
     * 从同一关联链读取 CIM.001.002 确认报文。
     *
     * <p>实现要点：确认报文与上行报文共享 correlationId；按报文主键顺序取最后一条 CIM001，
     * 避免历史同链报文干扰。
     *
     * @param source 上行 CCM013 报文实例。
     *
     * @return 返回确认报文；没有确认时返回 `null`。
     */
    private MessageRecord findConfirmation(MessageRecord source) {
        if (source == null || source.getCorrelationId() == null) {
            return null;
        }
        MessageRecord confirmation = null;
        for (MessageRecord message : messageMapper.findByCorrelationId(
            source.getCorrelationId()
        )) {
            if (CIM001.equals(message.getMessageCode())) {
                confirmation = message;
            }
        }
        return confirmation;
    }

    /**
     * 按变更类型回读注册表，得到本次上送实际写入的证书状态。
     *
     * <p>实现要点：CC00 读取当前生效证书，只有指纹与本次签名证书一致才算绑定成功；
     * CC02 必须定位到“本次撤销报文”刚刚更新的历史行，不能把渠道更早的 REVOKED 记录
     * 当作本次结果，否则被拒绝的重复撤销会错误回显“已撤销”。未找到时返回 `null`，
     * 由调用方标记拒绝并清空证书字段。
     *
     * @param channelCode 6 位渠道代码。
     * @param changeType 已校验的变更类型。
     * @param certificate 本次签名证书信息。
     * @param sourceMessageInstanceId 本次 CCM013 上行报文主键。
     *
     * @return 注册表记录；本次上送未写入时返回 `null`。
     */
    private ChannelCertificateRecord findBinding(
        String channelCode,
        String changeType,
        Ccm013CertificateInfo certificate,
        Long sourceMessageInstanceId
    ) {
        if (CC00.equals(changeType)) {
            ChannelCertificateRecord active =
                channelCertificateService.findActive(channelCode);
            return active != null
                && certificate.getFingerprint().equals(
                    active.getCertificateFingerprint()
                )
                ? active
                : null;
        }
        List<ChannelCertificateRecord> records =
            channelCertificateService.findByChannel(channelCode);
        if (records.isEmpty()) {
            return null;
        }
        ChannelCertificateRecord latest = records.get(0);
        boolean revokedByThisMessage = sourceMessageInstanceId != null
            && sourceMessageInstanceId.equals(latest.getRevokedMessageInstanceId());
        boolean sameCertificate = certificate.getFingerprint() != null
            && certificate.getFingerprint().equals(
                latest.getCertificateFingerprint()
            );
        return revokedByThisMessage
            && sameCertificate
            && "REVOKED".equals(latest.getCertificateStatus())
            ? latest
            : null;
    }

    /**
     * 读取 CIM001 原始 XML 中的处理说明。
     *
     * <p>实现要点：优先用安全 XML 解析器读取 `PrcMsg`；解析失败时回退正则，保证页面仍有可读说明。
     *
     * @param confirmation CIM001 报文实例。
     *
     * @return 返回处理说明；缺失时返回空。
     */
    private String confirmationMessage(MessageRecord confirmation) {
        MessagePayloadRecord payload = messageMapper.findPayload(
            confirmation.getId()
        );
        if (payload == null || payload.getRawXml() == null) {
            return null;
        }
        try {
            String message = xmlParser.parse(
                payload.getRawXml().getBytes(StandardCharsets.UTF_8)
            ).getProcessMessage();
            if (message != null) {
                return message;
            }
        } catch (RuntimeException exception) {
            // 解析失败时继续用正则兜底，避免确认详情影响主流程返回。
        }
        Matcher matcher = PROCESS_MESSAGE.matcher(payload.getRawXml());
        return matcher.find() ? matcher.group(1) : null;
    }

    /**
     * 校验并规范化证书变更类型。
     *
     * <p>实现要点：只允许 `CC00` 新增/更换和 `CC02` 撤销；`CC01` 变更不适用于 CCM013，
     * 空白或其它值返回稳定错误码。
     *
     * @param value 页面提交的变更类型。
     *
     * @return 返回 `CC00` 或 `CC02`。
     */
    private String requireChangeType(String value) {
        String changeType = value == null ? "" : value.trim();
        if (CC00.equals(changeType) || CC02.equals(changeType)) {
            return changeType;
        }
        throw new BusinessValidationException(
            "CERTIFICATE_CHANGE_TYPE_INVALID",
            "证书变更类型必须为 CC00 新增或 CC02 撤销"
        );
    }

    /**
     * 校验并转换可选的扩展信息。
     *
     * <p>实现要点：最多 100 行；每行属性名 1—150 字符、属性值 1—500 字符；空行直接拒绝，
     * 避免生成只有空壳的 `ExtInf`。
     *
     * @param rows 页面提交的扩展属性。
     *
     * @return 返回可用于 XML 组装的扩展属性列表；没有填写时返回空列表。
     */
    private List<PublicControlExtensionInfo> buildExtensions(
        List<PublicControlExtensionRequest> rows
    ) {
        List<PublicControlExtensionInfo> result =
            new ArrayList<PublicControlExtensionInfo>();
        if (rows == null || rows.isEmpty()) {
            return result;
        }
        if (rows.size() > MAX_ROWS) {
            throw new BusinessValidationException(
                "CERTIFICATE_EXTENSION_TOO_MANY",
                "单次最多上送 " + MAX_ROWS + " 条扩展属性"
            );
        }
        for (PublicControlExtensionRequest row : rows) {
            if (row == null) {
                throw new BusinessValidationException(
                    "CERTIFICATE_EXTENSION_INVALID",
                    "扩展属性不能为空行"
                );
            }
            String name = row.getName() == null ? "" : row.getName().trim();
            String extensionValue = row.getValue() == null
                ? ""
                : row.getValue().trim();
            if (name.isEmpty()
                || name.length() > MAX_EXTENSION_NAME_LENGTH
                || extensionValue.isEmpty()
                || extensionValue.length() > MAX_EXTENSION_VALUE_LENGTH) {
                throw new BusinessValidationException(
                    "CERTIFICATE_EXTENSION_INVALID",
                    "扩展属性名必须为 1—150 字，属性值必须为 1—2000 字"
                );
            }
            PublicControlExtensionInfo extension = new PublicControlExtensionInfo();
            extension.setName(name);
            extension.setValue(extensionValue);
            result.add(extension);
        }
        return result;
    }
}
