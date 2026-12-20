package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.PublicControlExtensionInfo;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.protocol.PublicControlXmlWriter;
import com.finance.billsim.protocol.TransportHeader;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 票交所 → 渠道 CCM.013.002 数字证书绑定通知下行组装与投递。
 *
 * <p><b>职责契约：</b>业务边界：本类只生成用票交所当前证书签名的 CCM013 下行，写入报文
 * 实例并按目标渠道决定内部记录或真实 Outbox；不修改渠道证书注册表、不决定何时触发。
 * <p><b>结构说明：</b>核心协作者为公共控制 XML 组装器、证书签名服务、报文留痕、报文号、
 * 报文头工厂、Outbox 和运行配置；入口为 {@code sendToChannel}。
 * <p><b>关键不变量：</b>`CdesSgntr` 必须是覆盖 `<MainBody>` 的真实 PKCS#7；同一触发只能生成
 * 一条下行；内部渠道不创建 HTTP Outbox；来源报文存在时继承原关联链。
 */
@Service
public class Ccm013DownlinkService {
    private static final String CCM013 = "CCM.013.002";

    private final PublicControlXmlWriter xmlWriter;
    private final Ccm013CertificateService certificateService;
    private final MessageRecorder messageRecorder;
    private final MessageIdService messageIdService;
    private final TransportHeaderFactory headerFactory;
    private final OutboxService outboxService;
    private final SimulatorProperties properties;
    private final DownlinkEndpointPolicy endpointPolicy;
    private final MessageMapper messageMapper;
    private final Clock clock;

    /**
     * 构造 CCM013 下行服务（测试兼容重载）。
     */
    public Ccm013DownlinkService(
        PublicControlXmlWriter xmlWriter,
        Ccm013CertificateService certificateService,
        MessageRecorder messageRecorder,
        MessageIdService messageIdService,
        TransportHeaderFactory headerFactory,
        OutboxService outboxService,
        SimulatorProperties properties,
        Clock clock
    ) {
        this(
            xmlWriter,
            certificateService,
            messageRecorder,
            messageIdService,
            headerFactory,
            outboxService,
            properties,
            null,
            null,
            clock
        );
    }

    /**
     * 构造 CCM013 下行服务并保存运行期协作者。
     */
    @Autowired
    public Ccm013DownlinkService(
        PublicControlXmlWriter xmlWriter,
        Ccm013CertificateService certificateService,
        MessageRecorder messageRecorder,
        MessageIdService messageIdService,
        TransportHeaderFactory headerFactory,
        OutboxService outboxService,
        SimulatorProperties properties,
        DownlinkEndpointPolicy endpointPolicy,
        MessageMapper messageMapper,
        Clock clock
    ) {
        this.xmlWriter = xmlWriter;
        this.certificateService = certificateService;
        this.messageRecorder = messageRecorder;
        this.messageIdService = messageIdService;
        this.headerFactory = headerFactory;
        this.outboxService = outboxService;
        this.properties = properties;
        this.endpointPolicy = endpointPolicy;
        this.messageMapper = messageMapper;
        this.clock = clock;
    }

    /**
     * 向单个渠道生成并投递一条 CCM013 下行。
     *
     * <p>实现要点：报文使用票交所当前证书签名；接收方为指定渠道；来源报文存在时继承
     * correlation/root/parent，便于从 CCM005 登录或 CCM013 上行回溯到证书通知。
     *
     * @param channelCode 目标 6 位渠道代码。
     * @param changeType 变更类型，当前只使用 `CC00`。
     * @param extensions 可选扩展属性。
     * @param source 触发本次通知的来源报文，可为空。
     *
     * @return 返回已持久化的 CCM013 报文实例。
     */
    @Transactional
    public MessageRecord sendToChannel(
        String channelCode,
        String changeType,
        List<PublicControlExtensionInfo> extensions,
        MessageRecord source
    ) {
        String messageId = messageIdService.nextExchangeMessageId();
        String xml = xmlWriter.ccm013Down(
            messageId,
            LocalDateTime.now(clock),
            changeType,
            extensions,
            properties.getSecurity().getSignaturePlaceholder()
        );
        String mainBody = certificateService.extractMainBody(xml);
        xml = certificateService.applySignature(
            xml,
            "CdesSgntr",
            certificateService.signAsExchange(mainBody)
        );
        TransportHeader header = headerFactory.outgoing(
            CCM013,
            messageId,
            properties.getExchangeChannelCode(),
            channelCode,
            properties.getExchangeChannelCode(),
            channelCode,
            "D"
        );
        boolean internal = properties.isInternalSimulatedTarget(channelCode);
        boolean hasEndpoint = endpointPolicy != null
            ? endpointPolicy.hasEndpointFor(channelCode)
            : (properties.getDownlinkEndpointUrl() != null
                && !properties.getDownlinkEndpointUrl().trim().isEmpty());
        if (!internal && !hasEndpoint) {
            throw new BusinessValidationException(
                "DOWNLINK_ENDPOINT_NOT_CONFIGURED",
                "目标渠道不是内部虚拟主体，且未配置外部票据系统下行回调地址"
            );
        }
        String correlationId = source == null
            ? UUID.randomUUID().toString()
            : source.getCorrelationId();
        Long rootMessageId = source == null
            ? null
            : (source.getRootMessageId() == null
                ? source.getId()
                : source.getRootMessageId());
        Long parentMessageId = source == null ? null : source.getId();
        MessageRecord generated = messageRecorder.recordGenerated(
            CCM013,
            xml,
            header,
            correlationId,
            rootMessageId,
            parentMessageId,
            source == null ? null : source.getBusinessCaseId(),
            "EXCHANGE",
            logicalDirection(channelCode),
            internal ? "COMPLETED" : "GENERATED"
        );
        if (messageMapper != null) {
            messageMapper.updatePayloadSignatureResult(generated.getId(), "SIGNED_PKCS7");
        }
        if (!internal) {
            outboxService.enqueueToA(generated, 1);
        }
        return generated;
    }

    /**
     * 把目标渠道映射为前端展示的逻辑方向。
     *
     * <p>实现要点：机构 A 使用 EX_TO_A，机构 B 使用 EX_TO_B，其余使用 EX_TO_EXT。
     *
     * @param targetChannel 目标渠道代码。
     *
     * @return 返回逻辑方向代码。
     */
    private String logicalDirection(String targetChannel) {
        if (properties.isParticipantAChannel(targetChannel)) {
            return "EX_TO_A";
        }
        if (targetChannel != null
            && targetChannel.equals(properties.getParticipantB().getChannelCode())) {
            return "EX_TO_B";
        }
        return "EX_TO_EXT";
    }
}
