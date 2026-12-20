package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.MessagePayloadRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.protocol.ParsedXmlMessage;
import com.finance.billsim.protocol.ProtocolException;
import com.finance.billsim.protocol.SecureXmlMessageParser;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.protocol.TransportHeaderCodec;
import com.finance.billsim.protocol.TransportMessage;
import com.finance.billsim.protocol.XmlDeclarations;
import com.finance.billsim.protocol.XsdValidationService;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDateTime;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 报文实例、原始载荷、对话关系和下行发送快照持久化。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `messageMapper`、`headerCodec`、`xmlParser`、`properties`、`clock`、`xsdValidationService`、`baseRecord`、`savePayload`；主要入口包括 `MessageRecorder`、`recordInbound`、`recordGenerated`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Component
public class MessageRecorder {
    private final MessageMapper messageMapper;
    private final TransportHeaderCodec headerCodec;
    private final SecureXmlMessageParser xmlParser;
    private final SimulatorProperties properties;
    private final Clock clock;
    private final XsdValidationService xsdValidationService;
    private CommandCenterEventBus commandCenterEventBus;

    /**
     * 注入可选的指挥大屏实时脉冲总线，用于在生成报文落库提交后广播下行粒子事件。
     *
     * @param commandCenterEventBus 指挥大屏事件总线。
     */
    @Autowired(required = false)
    public void setCommandCenterEventBus(CommandCenterEventBus commandCenterEventBus) {
        this.commandCenterEventBus = commandCenterEventBus;
    }

    /**
     * 构造 `MessageRecorder` 并保存运行期协作者。注入内容包括：报文持久化接口，用于读取或写入相关表、报文传输格式编解码器，负责定长协议与摘要边界、协议解析组件，负责把报文安全转换为统一字段模型、properties对象，类型为 `SimulatorProperties`，作为“MessageRecorder”处理的输入、统一业务时钟，测试可注入固定时间、xsdvalidation业务组件，用于完成对应的校验、编排或持久化
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param messageMapper 报文持久化接口，用于读取或写入相关表。
     * @param headerCodec 报文传输格式编解码器，负责定长协议与摘要边界。
     * @param xmlParser 协议解析组件，负责把报文安全转换为统一字段模型。
     * @param properties properties对象，类型为 `SimulatorProperties`，作为“MessageRecorder”处理的输入。
     * @param clock 统一业务时钟，测试可注入固定时间。
     * @param xsdValidationService xsdvalidation业务组件，用于完成对应的校验、编排或持久化。
     */
    public MessageRecorder(
        MessageMapper messageMapper,
        TransportHeaderCodec headerCodec,
        SecureXmlMessageParser xmlParser,
        SimulatorProperties properties,
        Clock clock,
        XsdValidationService xsdValidationService
    ) {
        this.messageMapper = messageMapper;
        this.headerCodec = headerCodec;
        this.xmlParser = xmlParser;
        this.properties = properties;
        this.clock = clock;
        this.xsdValidationService = xsdValidationService;
    }

    /**
     * 保存`Inbound`的报文实例、原始载荷和关联关系，形成可追踪处理证据。
     *
     * <p>实现要点：把新建记录写入数据库并保留业务关联。
     *
     * @param correlationId correlation业务标识。
     * @param transport transport对象，类型为 `TransportMessage`，作为“recordInbound”处理的输入。
     * @param xml xml对象，类型为 `ParsedXmlMessage`，作为“recordInbound”处理的输入。
     *
     * @return 返回读取、创建或更新后的 `MessageRecord` 记录。
     */
    public MessageRecord recordInbound(
        String correlationId,
        TransportMessage transport,
        ParsedXmlMessage xml
    ) {
        LocalDateTime now = LocalDateTime.now(clock);
        MessageRecord message = baseRecord(
            transport.getHeader(),
            xml,
            correlationId,
            null,
            null,
            "RECEIVED",
            properties.getExchangeChannelCode()
                .equals(transport.getHeader().getSenderId())
                ? "EXCHANGE"
                : (properties.isInternalSimulatedChannel(
                    transport.getHeader().getSenderId()
                ) ? "INTERNAL" : "EXTERNAL")
        );
        message.setReceivedAt(now);
        message.setSenderChannelCode(transport.getHeader().getSenderId());
        message.setReceiverChannelCode(transport.getHeader().getReceiverId());
        message.setSenderParticipantCode(participantCode(transport.getHeader().getSenderId()));
        message.setReceiverParticipantCode(participantCode(transport.getHeader().getReceiverId()));
        message.setBusinessInitiatorCode(
            participantCode(transport.getHeader().getOriginalSender())
        );
        message.setCounterpartyCode(
            participantCode(transport.getHeader().getOriginalReceiver())
        );
        applyCcmQueryParticipants(message, xml);
        // 应答类上行报文（如 CIM.002 撤销、CIM.004 签收）自身通常不带票据包号，
        // 必须从原申请报文继承，否则报文查询和对话链无法按票据检索。
        inheritBusinessReference(message);
        String rawXml = new String(transport.getBody(), StandardCharsets.UTF_8);
        materializeXmlFields(message, rawXml);
        messageMapper.insert(message);
        savePayload(message, transport, rawXml);
        return message;
    }

    /**
     * 保存生成的报文实例、原始载荷和关联关系，形成可追踪处理证据。
     *
     * <p>实现要点：先校验输入、业务主体、票据状态或权限，失败时停止处理；把新建记录写入数据库并保留业务关联。
     *
     * @param messageCode CPES 报文编号。
     * @param bodyXml 报文体xml字符串值，具体格式由对应协议字段约束。
     * @param header 待解析、校验或编码的传输报文头。
     * @param correlationId correlation业务标识。
     * @param rootMessageId 根报文业务标识。
     * @param parentMessageId parent报文业务标识。
     * @param businessCaseId 业务案例主键。
     * @param origin origin字符串值，具体格式由对应协议字段约束。
     * @param logicalDirection logicaldirection字符串值，具体格式由对应协议字段约束。
     * @param processingStatus 处理中状态码。
     *
     * @return 返回读取、创建或更新后的 `MessageRecord` 记录。
     */
    public MessageRecord recordGenerated(
        String messageCode,
        String bodyXml,
        TransportHeader header,
        String correlationId,
        Long rootMessageId,
        Long parentMessageId,
        Long businessCaseId,
        String origin,
        String logicalDirection,
        String processingStatus
    ) {
        String normalizedBodyXml = XmlDeclarations.ensureDeclaration(bodyXml);
        byte[] body = normalizedBodyXml.getBytes(StandardCharsets.UTF_8);
        XmlDeclarations.validateProlog(body);
        xsdValidationService.validate(messageCode, header.getDirection(), body);
        byte[] payload = headerCodec.assemble(header, body);
        TransportMessage transport = headerCodec.parse(payload);
        ParsedXmlMessage xml = xmlParser.parse(body);

        MessageRecord message = baseRecord(
            transport.getHeader(),
            xml,
            correlationId,
            rootMessageId,
            parentMessageId,
            processingStatus,
            origin
        );
        message.setMessageCode(messageCode);
        message.setBusinessCaseId(businessCaseId);
        message.setLogicalDirection(logicalDirection);
        // 生成报文也必须保存传输头中的实际收发渠道，不能只保存参与者代码；
        // 否则内部虚拟渠道的通知在报文查询和断言中会丢失接收渠道。
        message.setSenderChannelCode(header.getSenderId());
        message.setReceiverChannelCode(header.getReceiverId());
        message.setSenderParticipantCode(participantCode(header.getSenderId()));
        message.setReceiverParticipantCode(participantCode(header.getReceiverId()));
        String originalSender = participantCode(header.getOriginalSender());
        message.setBusinessInitiatorCode(
            originalSender == null
                ? properties.getParticipantA().getParticipantCode()
                : originalSender
        );
        message.setCounterpartyCode(participantCode(header.getReceiverId()));
        applyCcmQueryParticipants(message, xml);
        message.setProcessedAt(LocalDateTime.now(clock));
        message.setCompletedAt("COMPLETED".equals(processingStatus)
            ? LocalDateTime.now(clock)
            : null);
        inheritBusinessReference(message);
        materializeXmlFields(message, normalizedBodyXml);
        messageMapper.insert(message);
        savePayload(message, transport, normalizedBodyXml);
        if (parentMessageId != null) {
            messageMapper.insertRelation(parentMessageId, message.getId(), relationType(messageCode));
        }
        if (commandCenterEventBus != null) {
            commandCenterEventBus.publishPulseAfterCommit(
                message.getDirection(),
                message.getMessageCode(),
                message.getMessageId(),
                message.getId(),
                message.getSenderChannelCode(),
                message.getReceiverChannelCode(),
                message.getBusinessPackageNo(),
                message.getBusinessSubrange(),
                CommandCenterQueryService.classifyOutcome(
                    message.getMessageCode(),
                    message.getProcessingStatus()
                ),
                message.getProcessingResultCode(),
                xml.getSettlementAmount() != null
                    ? xml.getSettlementAmount()
                    : (xml.getPackageAmount() != null ? xml.getPackageAmount() : xml.getTradeSumAmount()),
                message.getProcessingStatus()
            );
        }
        return message;
    }

    /**
     * 为生成的确认、应答和通知补齐票据包号与子票区间。
     *
     * <p>实现要点：优先使用报文自身 XML 已解析出的业务索引；缺失时依次读取父报文、
     * 根报文和原报文，只补齐空字段，不覆盖已有值，保证同一票据生命周期内的报文都能
     * 被票据查询和对话链检索到。
     *
     * @param message 待持久化的生成报文。
     */
    private void inheritBusinessReference(MessageRecord message) {
        if (hasCompleteBusinessReference(message)) {
            return;
        }
        if (message.getParentMessageId() != null) {
            applyBusinessReference(
                message,
                messageMapper.findById(message.getParentMessageId())
            );
        }
        if (hasCompleteBusinessReference(message)) {
            return;
        }
        if (message.getRootMessageId() != null
            && !message.getRootMessageId().equals(message.getParentMessageId())) {
            applyBusinessReference(
                message,
                messageMapper.findById(message.getRootMessageId())
            );
        }
        if (hasCompleteBusinessReference(message)) {
            return;
        }
        if (message.getOriginalMessageId() != null) {
            applyBusinessReference(
                message,
                messageMapper.findByMessageId(message.getOriginalMessageId())
            );
        }
    }

    /**
     * 判断报文是否已同时具备票据包号和子票区间。
     *
     * <p>实现要点：只做空值判断，不访问数据库，也不修改报文。
     *
     * @param message 待检查的报文。
     *
     * @return 两个业务索引都已存在时返回 `true`。
     */
    private boolean hasCompleteBusinessReference(MessageRecord message) {
        return message.getBusinessPackageNo() != null
            && message.getBusinessSubrange() != null;
    }

    /**
     * 从参考报文补齐当前报文缺失的票据包号和子票区间。
     *
     * <p>实现要点：逐字段使用 `COALESCE` 语义，仅填充空值，不覆盖报文自身或前序参考
     * 已解析出的业务索引。
     *
     * @param target 待补齐的生成报文。
     * @param source 父报文、根报文或原报文参考。
     */
    private void applyBusinessReference(MessageRecord target, MessageRecord source) {
        if (source == null) {
            return;
        }
        if (target.getBusinessPackageNo() == null) {
            target.setBusinessPackageNo(source.getBusinessPackageNo());
        }
        if (target.getBusinessSubrange() == null) {
            target.setBusinessSubrange(source.getBusinessSubrange());
        }
    }

    /**
     * 保存`baseRecord`的报文实例、原始载荷和关联关系，形成可追踪处理证据。
     *
     * <p>实现要点：计算并写入新的业务状态、流通标志、持票人或限制字段；按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * <p>失败语义：长度、摘要、XSD 或 XML 安全错误会抛出 ProtocolException。
     *
     * @param header 待解析、校验或编码的传输报文头。
     * @param xml xml对象，类型为 `ParsedXmlMessage`，作为“baseRecord”处理的输入。
     * @param correlationId correlation业务标识。
     * @param rootMessageId 根报文业务标识。
     * @param parentMessageId parent报文业务标识。
     * @param status 需要写入或查询的业务状态。
     * @param origin origin字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回读取、创建或更新后的 `MessageRecord` 记录。
     */
    private MessageRecord baseRecord(
        TransportHeader header,
        ParsedXmlMessage xml,
        String correlationId,
        Long rootMessageId,
        Long parentMessageId,
        String status,
        String origin
    ) {
        LocalDateTime now = LocalDateTime.now(clock);
        MessageRecord message = new MessageRecord();
        message.setMessageCode(header.getMessageType());
        message.setMessageVersion(version(header.getMessageType()));
        message.setDirection(header.getDirection());
        message.setTransportMessageId(header.getTransportMessageId());
        message.setTransportReferenceId(header.getTransportReferenceId());
        message.setMessageId(xml.getMessageId());
        if (message.getMessageId() == null || message.getMessageId().isEmpty()) {
            throw new ProtocolException("MESSAGE_ID_MISSING", "XML 缺少 MsgId/Id");
        }
        message.setMessageCreatedAt(xml.getMessageCreatedAt());
        message.setOriginalMessageId(xml.getOriginalMessageId());
        message.setOriginalCreatedAt(xml.getOriginalMessageCreatedAt());
        message.setCorrelationId(correlationId);
        message.setRootMessageId(rootMessageId);
        message.setParentMessageId(parentMessageId);
        message.setBusinessPackageNo(xml.getPackageNo());
        message.setBusinessSubrange(xml.getSubrange());
        message.setProcessingResultCode(xml.getProcessingResultCode());
        message.setMessageOrigin(origin);
        message.setProcessingStatus(status);
        message.setVersionNo(0L);
        message.setCreatedAt(now);
        message.setUpdatedAt(now);
        return message;
    }

    /**
     * 保存`savePayload`记录，并在写入前补齐业务案例、报文实例和状态关联。
     *
     * <p>实现要点：把新建记录写入数据库并保留业务关联。
     *
     * @param message 待处理或解析的报文对象。
     * @param transport transport对象，类型为 `TransportMessage`，作为“savePayload”处理的输入。
     */
    private void materializeXmlFields(MessageRecord message, String rawXml) {
        if (message == null || rawXml == null || rawXml.isEmpty()) {
            return;
        }
        if (message.getBusinessResultStatus() == null) {
            message.setBusinessResultStatus(
                MessageMaterializer.extractBusinessResultStatus(
                    message.getMessageCode(),
                    message.getProcessingResultCode(),
                    rawXml
                )
            );
        }
        if (message.getBusinessSubtype() == null) {
            message.setBusinessSubtype(
                MessageMaterializer.extractBusinessSubtype(
                    message.getMessageCode(),
                    rawXml
                )
            );
        }
    }

    private void savePayload(MessageRecord message, TransportMessage transport, String rawXml) {
        MessagePayloadRecord payload = new MessagePayloadRecord();
        payload.setMessageInstanceId(message.getId());
        payload.setRawTransportBytes(transport.getRawPayload());
        payload.setRawHeader(new String(
            transport.getRawPayload(),
            0,
            TransportHeaderCodec.HEADER_LENGTH,
            StandardCharsets.US_ASCII
        ));
        payload.setRawXml(rawXml != null ? rawXml : new String(transport.getBody(), StandardCharsets.UTF_8));
        payload.setNormalizedXml(payload.getRawXml());
        payload.setBodyLength(transport.getHeader().getBodyLength());
        payload.setBodySha256(transport.getHeader().getBodyChecksum());
        payload.setSignatureResult("SKIPPED_BY_CONFIGURATION");
        payload.setEncryptionResult("SKIPPED_BY_CONFIGURATION");
        MessageQuerySyncService.markPreMaterializedFromXml(message.getId());
        try {
            messageMapper.insertPayload(payload);
        } finally {
            MessageQuerySyncService.clearPreMaterializedFromXml();
        }
    }

    /**
     * 根据当前机构、渠道或业务类别解析并返回参与者代码。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param channelCode CPES 参与机构渠道代码。
     *
     * @return 返回规范化后的字符串结果。
     */
    /**
     * 为 CCM.009/CCM.010 业务查询查复报文补齐 XML 中精确的 9 位机构参与者代码（Qryr/BrId、Rspnr/BrId），
     * 避免动态登记渠道（未在静态配置文件中登记）或一渠道多机构场景回退为 6 位渠道号或默认机构号。
     */
    private void applyCcmQueryParticipants(MessageRecord message, ParsedXmlMessage xml) {
        if (message == null || xml == null) {
            return;
        }
        String code = message.getMessageCode();
        if (!"CCM.009.002".equals(code) && !"CCM.010.002".equals(code)) {
            return;
        }
        String queryParticipant = normalizeNineDigitParticipant(
            xml.getQueryInitiatorParticipantCode()
        );
        String responderParticipant = normalizeNineDigitParticipant(
            xml.getQueryResponderParticipantCode()
        );
        boolean isQuery = "CCM.009.002".equals(code);
        boolean isDownlink = "D".equals(message.getDirection());
        if (isQuery) {
            if (!isDownlink) {
                if (queryParticipant != null) {
                    message.setSenderParticipantCode(queryParticipant);
                    message.setBusinessInitiatorCode(queryParticipant);
                }
                if (responderParticipant != null) {
                    message.setCounterpartyCode(responderParticipant);
                }
            } else {
                if (responderParticipant != null) {
                    message.setReceiverParticipantCode(responderParticipant);
                    message.setCounterpartyCode(responderParticipant);
                }
                if (queryParticipant != null) {
                    message.setBusinessInitiatorCode(queryParticipant);
                }
            }
        } else {
            if (!isDownlink) {
                if (responderParticipant != null) {
                    message.setSenderParticipantCode(responderParticipant);
                    message.setBusinessInitiatorCode(responderParticipant);
                }
                if (queryParticipant != null) {
                    message.setCounterpartyCode(queryParticipant);
                }
            } else {
                if (queryParticipant != null) {
                    message.setReceiverParticipantCode(queryParticipant);
                    message.setCounterpartyCode(queryParticipant);
                }
                if (responderParticipant != null) {
                    message.setBusinessInitiatorCode(responderParticipant);
                }
            }
        }
    }

    private String normalizeNineDigitParticipant(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.length() == 9
            && trimmed.matches("[0-9]{9}")
            && !"000000000".equals(trimmed)) {
            return trimmed;
        }
        return null;
    }

    private String participantCode(String channelCode) {
        if (properties.getExchangeChannelCode().equals(channelCode)) {
            return properties.getExchangeParticipantCode();
        }
        SimulatorProperties.Participant participant =
            properties.findByChannelCode(channelCode);
        if (participant != null) {
            return participant.getParticipantCode();
        }
        return channelCode;
    }

    /**
     * 从报文版本字段读取协议版本，缺省时使用当前兼容版本。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param messageCode CPES 报文编号。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String version(String messageCode) {
        String[] parts = messageCode.split("\\.");
        return parts.length >= 3 ? parts[2] : "";
    }

    /**
     * 根据父子报文类型确定消息关系类型，供对话链路查询。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param messageCode CPES 报文编号。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String relationType(String messageCode) {
        if ("CIM.003.002".equals(messageCode)
            || "CES.002.002".equals(messageCode)
            || "CES.005.002".equals(messageCode)
            || "CES.008.002".equals(messageCode)
            || "CES.014.002".equals(messageCode)
            || "CES.016.002".equals(messageCode)
            || "CES.018.002".equals(messageCode)
            || "CES.029.002".equals(messageCode)) {
            return "FORWARD";
        }
        if ("CIM.004.002".equals(messageCode)
            || "CES.011.002".equals(messageCode)
            || "CES.030.002".equals(messageCode)
            || "CES.035.002".equals(messageCode)) {
            return "RESPONSE";
        }
        if ("CES.003.002".equals(messageCode)
            || "CES.006.002".equals(messageCode)
            || "CES.009.002".equals(messageCode)
            || "CES.021.002".equals(messageCode)
            || "CES.023.002".equals(messageCode)
            || "CES.034.002".equals(messageCode)) {
            return "DEAL";
        }
        if ("CIM.025.001".equals(messageCode)) {
            return "DETAIL";
        }
        if ("CIM.018.001".equals(messageCode)
            || "PKM.004.001".equals(messageCode)
            || "CES.012.002".equals(messageCode)
            || "CES.019.002".equals(messageCode)
            || "CES.024.002".equals(messageCode)
            || "CES.026.002".equals(messageCode)
            || "CES.027.002".equals(messageCode)
            || "CES.032.002".equals(messageCode)
            || "CES.037.002".equals(messageCode)) {
            return "NOTICE";
        }
        if ("CIM.019.001".equals(messageCode)) {
            return "BILL_CHANGE_NOTICE";
        }
        if ("CAS.001.002".equals(messageCode)
            || "CAS.002.002".equals(messageCode)
            || "CAS.016.001".equals(messageCode)) {
            return "SETTLEMENT";
        }
        return "CONFIRM";
    }
}
