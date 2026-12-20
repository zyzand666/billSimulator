package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.protocol.ParsedXmlMessage;
import com.finance.billsim.protocol.SimulatorXmlWriter;
import com.finance.billsim.protocol.TransportHeader;
import java.time.Clock;
import java.time.LocalDateTime;
import org.springframework.stereotype.Service;

/**
 * PKM.001/PKM.003 的应答生成和下行登记。
 *
 * <p><b>职责契约：</b>业务边界：统一生成 PKM.002.001 和 CIM.001.002，写入报文实例并登记
 * Outbox；`PKM.002` 的 `CdesSgntr` 统一使用与 `CCM.013` 同源的票交所证书私钥生成真实 SM2 裸签。
 * <p><b>结构说明：</b>核心协作者包括报文记录器、报文号服务、传输头工厂、XML 生成器、
 * Outbox 服务、证书签名服务和仿真配置。
 * <p><b>关键不变量：</b>应答必须使用新的 MsgId；接收方取原请求的 MbrId；PKM.002 失败时
 * 不生成 `AnsInf`；内部虚拟渠道响应直接标记为 `COMPLETED`，不滞留 `GENERATED`。
 */
@Service
public class PkmResponseService {
    private final MessageRecorder messageRecorder;
    private final MessageMapper messageMapper;
    private final MessageIdService messageIdService;
    private final TransportHeaderFactory headerFactory;
    private final SimulatorXmlWriter xmlWriter;
    private final OutboxService outboxService;
    private final SimulatorProperties properties;
    private final Sm2KeyService sm2KeyService;
    private final Ccm013CertificateService certificateService;
    private final Clock clock;

    /**
     * 构造 PKM 应答服务并保存运行期协作者。
     *
     * <p>实现要点：只接收报文生成、签名和 Outbox 依赖，构造器不执行数据库或网络副作用。
     *
     * @param messageRecorder 报文记录器。
     * @param messageMapper 报文持久化接口，用于回写签名审计结果。
     * @param messageIdService 下行报文号服务。
     * @param headerFactory 191 字节传输头工厂。
     * @param xmlWriter PKM.002/CIM.001 XML 生成器。
     * @param outboxService 下行 Outbox 服务。
     * @param properties 仿真配置，提供报文号、公钥和签名占位值。
     * @param sm2KeyService 国密 SM2 密钥服务。
     * @param certificateService 票交所证书服务，用于生成与 CCM.013 同源的 `CdesSgntr`。
     * @param clock 统一业务时钟。
     */
    public PkmResponseService(
        MessageRecorder messageRecorder,
        MessageMapper messageMapper,
        MessageIdService messageIdService,
        TransportHeaderFactory headerFactory,
        SimulatorXmlWriter xmlWriter,
        OutboxService outboxService,
        SimulatorProperties properties,
        Sm2KeyService sm2KeyService,
        Ccm013CertificateService certificateService,
        Clock clock
    ) {
        this.messageRecorder = messageRecorder;
        this.messageMapper = messageMapper;
        this.messageIdService = messageIdService;
        this.headerFactory = headerFactory;
        this.xmlWriter = xmlWriter;
        this.outboxService = outboxService;
        this.properties = properties;
        this.sm2KeyService = sm2KeyService;
        this.certificateService = certificateService;
        this.clock = clock;
    }

    /**
     * 生成并登记 PKM.002.001 应答。
     *
     * <p>实现要点：成功时携带标准 DER HEX 系统加密公钥；失败时不携带 `AnsInf`；
     * `PrcMsg` 自动补缺并截断至 256 字符；`CdesSgntr` 使用与 CCM.013 同源的票交所证书私钥签名。
     *
     * @param source 原 PKM.001 报文实例。
     * @param request 已解析的原请求。
     * @param success true 表示成功，false 表示失败；失败时不携带成功公钥或使用失败码。
     * @param message 处理结果说明。
     *
     * @return 已持久化的 PKM.002 报文实例。
     */
    public MessageRecord respondPkm002(
        MessageRecord source,
        ParsedXmlMessage request,
        boolean success,
        String message
    ) {
        return respondPkm002(
            source,
            request,
            success,
            message,
            success ? sm2KeyService.systemEncryptionPublicKey() : null
        );
    }

    /**
     * 生成并登记 PKM.002.001 应答报文，使用调用方预先捕获的系统加密公钥快照，
     * 防止并发 PKM.004 密钥轮换导致报文下发公钥与台账登记版本不一致。
     */
    public MessageRecord respondPkm002(
        MessageRecord source,
        ParsedXmlMessage request,
        boolean success,
        String message,
        String systemPublicKeySnapshot
    ) {
        String responseId = messageIdService.nextExchangeMessageId();
        String safeMessage = normalizeResultMessage(message, success ? "票据业务系统加密公钥申请成功" : "处理失败");
        String xml = xmlWriter.pkm002(
            responseId,
            LocalDateTime.now(clock),
            request.getMessageId(),
            request.getMessageCreatedAt(),
            success
                ? properties.getSecurity().getPkmSuccessCode()
                : properties.getSecurity().getPkmFailureCode(),
            safeMessage,
            success ? systemPublicKeySnapshot : null,
            properties.getSecurity().getSignaturePlaceholder()
        );
        xml = certificateService.signCdes(xml);
        String receiver = receiverChannel(source, request);
        boolean internal = isInternalChannel(receiver);
        TransportHeader header = headerFactory.outgoing(
            "PKM.002.001",
            responseId,
            properties.getExchangeChannelCode(),
            receiver,
            properties.getExchangeChannelCode(),
            receiver,
            "D"
        );
        // 《概述分册》§2.2：由票交所系统发出的下行报文，OrigSenderTp 与 OrigReceiveTp 均填写空格。
        header.setOriginalSenderType(" ");
        header.setOriginalReceiverType(" ");
        MessageRecord response = messageRecorder.recordGenerated(
            "PKM.002.001",
            xml,
            header,
            source.getCorrelationId(),
            source.getId(),
            source.getId(),
            null,
            "EXCHANGE",
            logicalDirectionTo(receiver),
            internal ? "COMPLETED" : "GENERATED"
        );
        messageMapper.updatePayloadSignatureResult(response.getId(), "SIGNED_SM2");
        if (!internal) {
            outboxService.enqueueToA(response, 1);
        }
        return response;
    }

    /**
     * 生成并登记 CIM.001.002 通用业务确认。
     *
     * <p>实现要点：成功和失败都使用现有通用业务确认结构；接收方取原请求的 MbrId。
     *
     * @param source 原 PKM.003 报文实例。
     * @param request 已解析的原请求。
     * @param success true 表示成功，false 表示失败；失败时不携带成功公钥或使用失败码。
     * @param message 处理结果说明。
     *
     * @return 已持久化的 CIM.001 报文实例。
     */
    public MessageRecord respondCim001(
        MessageRecord source,
        ParsedXmlMessage request,
        boolean success,
        String message
    ) {
        return respondCim001ToChannel(
            source,
            request,
            receiverChannel(source, request),
            success,
            message
        );
    }

    /**
     * 生成并登记指定接收渠道的 CIM.001.002 通用业务确认。
     *
     * <p>实现要点：CCM.013.002 的 MainBody 没有 `MbrId`，接收渠道必须取传输头的发送渠道；
     * 本方法只改变接收方，确认报文结构、原报文关联和 Outbox 登记与其他通用确认一致。
     *
     * @param source 原上行报文实例。
     * @param request 已解析的原请求。
     * @param receiverChannelCode 确认报文接收渠道；为空时回退原请求 `MbrId`。
     * @param success true 表示成功，false 表示失败。
     * @param message 处理结果说明。
     *
     * @return 已持久化的 CIM.001 报文实例。
     */
    public MessageRecord respondCim001ToChannel(
        MessageRecord source,
        ParsedXmlMessage request,
        String receiverChannelCode,
        boolean success,
        String message
    ) {
        String receiver = receiverChannelCode;
        if (receiver == null || receiver.trim().isEmpty()) {
            receiver = request.getMbrId();
        }
        String responseId = messageIdService.nextExchangeMessageId();
        String xml = xmlWriter.cim001(
            responseId,
            LocalDateTime.now(clock),
            request.getMessageId(),
            request.getMessageCreatedAt(),
            success
                ? properties.getSuccessCode()
                : properties.getFailureCode(),
            message,
            null
        );
        boolean internal = isInternalChannel(receiver);
        TransportHeader header = headerFactory.outgoing(
            "CIM.001.002",
            responseId,
            properties.getExchangeChannelCode(),
            receiver,
            receiver,
            properties.getExchangeChannelCode(),
            "D"
        );
        // 《概述分册》§2.2：由票交所系统发出的下行报文，OrigSenderTp 与 OrigReceiveTp 均填写空格。
        header.setOriginalSenderType(" ");
        header.setOriginalReceiverType(" ");
        MessageRecord response = messageRecorder.recordGenerated(
            "CIM.001.002",
            xml,
            header,
            source.getCorrelationId(),
            source.getId(),
            source.getId(),
            null,
            "EXCHANGE",
            logicalDirectionTo(receiver),
            internal ? "COMPLETED" : "GENERATED"
        );
        if (!internal) {
            outboxService.enqueueToA(response, 1);
        }
        return response;
    }

    /**
     * 判断接收渠道是否为内部虚拟渠道（无需 HTTP Outbox 投递）。
     *
     * @param receiverChannel 接收渠道代码。
     *
     * @return 为内部虚拟渠道时返回 true。
     */
    private boolean isInternalChannel(String receiverChannel) {
        if (receiverChannel == null || receiverChannel.trim().isEmpty()) {
            return true;
        }
        return !properties.isParticipantAChannel(receiverChannel)
            && !properties.isExternalCallbackChannel(receiverChannel);
    }

    /**
     * 规范化 PKM.002 的 `PrcMsg`，保证满足 XSD `1..256` 字符约束。
     *
     * @param message 原始说明。
     * @param fallback 为空时的兜底文案。
     *
     * @return 规范化后的说明文本。
     */
    private String normalizeResultMessage(String message, String fallback) {
        String value = message == null || message.trim().isEmpty()
            ? fallback
            : message.trim();
        return value.length() > 256 ? value.substring(0, 256) : value;
    }

    /**
     * 按接收渠道计算页面使用的逻辑方向。
     *
     * <p>实现要点：机构 A 为 `EX_TO_A`，其他外部渠道为 `EX_TO_EXT`，内部渠道为 `EX_TO_B`。
     *
     * @param receiverChannel 接收渠道代码。
     *
     * @return 逻辑方向代码。
     */
    private String logicalDirectionTo(String receiverChannel) {
        if (properties.getParticipantA().getChannelCode().equals(receiverChannel)) {
            return "EX_TO_A";
        }
        return properties.isExternalCallbackChannel(receiverChannel)
            ? "EX_TO_EXT"
            : "EX_TO_B";
    }

    /**
     * 取 PKM 应答的接收渠道。
     *
     * <p>实现要点：优先使用报文头发送渠道；身份校验失败时也能把失败确认发回实际发送方，
     * 避免把响应发给报文体声明的其他渠道。
     *
     * @param source 原上行报文。
     * @param request 已解析的请求字段。
     *
     * @return 返回接收渠道。
     */
    private String receiverChannel(MessageRecord source, ParsedXmlMessage request) {
        String sender = source == null ? null : source.getSenderChannelCode();
        if (sender != null && !sender.trim().isEmpty()) {
            return sender.trim();
        }
        return request.getMbrId();
    }
}
