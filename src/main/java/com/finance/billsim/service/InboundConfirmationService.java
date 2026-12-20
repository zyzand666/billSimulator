package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.CreditQuerySubject;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.protocol.BusinessSubjectXmlWriter;
import com.finance.billsim.protocol.ParsedXmlMessage;
import com.finance.billsim.protocol.ProtocolException;
import com.finance.billsim.protocol.PublicControlXmlWriter;
import com.finance.billsim.protocol.SimulatorXmlWriter;
import com.finance.billsim.protocol.TransportHeader;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 入站报文统一通用业务确认生成与拒绝留痕。
 *
 * <p><b>职责契约：</b>业务边界：本类只按 `CIM.001.002` 结构生成成功、失败或重复确认，
 * 写入报文实例和下行 Outbox，并在拒绝时更新原报文处理状态；不解析业务字段、不判断登录、
 * 故障、PKM 登记或企业报备等具体门禁。
 * <p><b>结构说明：</b>核心协作者包括报文留痕、报文号、191 字节头工厂、通用确认组装器、
 * Outbox、运行配置和统一时钟；入口为 {@code confirm}、{@code reject} 和 {@code duplicate}。
 * <p><b>关键不变量：</b>确认报文必须使用新的 33 位报文标识并关联原报文；失败和重复确认
 * 必须可追溯到原上行报文；内部目标不创建 HTTP Outbox；拒绝不得产生票据、业务案例或状态事件。
 */
@Service
public class InboundConfirmationService {
    private static final String CIM001 = "CIM.001.002";
    private static final String CES010 = "CES.010.002";
    private static final String PKM001 = "PKM.001.001";
    private static final String CCM005 = "CCM.005.002";
    private static final String CCM006 = "CCM.006.002";
    private static final String MEM008 = "MEM.008.001";
    private static final String MEM009 = "MEM.009.001";
    private static final String MEM011 = "MEM.011.001";
    private static final String MEM012 = "MEM.012.001";
    private static final int MAX_CONFIRM_MESSAGE_LENGTH = 240;

    private final MessageRecorder messageRecorder;
    private final MessageIdService messageIdService;
    private final TransportHeaderFactory headerFactory;
    private final SimulatorXmlWriter xmlWriter;
    private final PublicControlXmlWriter publicControlXmlWriter;
    private final BusinessSubjectXmlWriter businessSubjectXmlWriter;
    private final PkmResponseService pkmResponseService;
    private final BusinessDateService businessDateService;
    private final OutboxService outboxService;
    private final MessageMapper messageMapper;
    private final SimulatorProperties properties;
    private final Clock clock;

    public InboundConfirmationService(
        MessageRecorder messageRecorder,
        MessageIdService messageIdService,
        TransportHeaderFactory headerFactory,
        SimulatorXmlWriter xmlWriter,
        PublicControlXmlWriter publicControlXmlWriter,
        BusinessSubjectXmlWriter businessSubjectXmlWriter,
        PkmResponseService pkmResponseService,
        BusinessDateService businessDateService,
        OutboxService outboxService,
        MessageMapper messageMapper,
        SimulatorProperties properties,
        Clock clock
    ) {
        this.messageRecorder = messageRecorder;
        this.messageIdService = messageIdService;
        this.headerFactory = headerFactory;
        this.xmlWriter = xmlWriter;
        this.publicControlXmlWriter = publicControlXmlWriter;
        this.businessSubjectXmlWriter = businessSubjectXmlWriter;
        this.pkmResponseService = pkmResponseService;
        this.businessDateService = businessDateService;
        this.outboxService = outboxService;
        this.messageMapper = messageMapper;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * 生成一条关联原报文的通用业务确认。
     *
     * <p>实现要点：按原报文的关联链生成 CIM001；成功和失败只由结果码区分；内部目标标记
     * `COMPLETED` 且不写 Outbox，外部目标标记 `GENERATED` 并登记下行任务。
     *
     * @param source 触发确认的原上行报文。
     * @param request 已解析的原上行字段。
     * @param receiverChannel 确认接收渠道。
     * @param success true 表示成功确认，false 表示失败确认。
     * @param resultCode 处理结果码。
     * @param resultMessage 处理结果说明。
     *
     * @return 返回已持久化的 CIM001 报文实例。
     */
    @Transactional
    public MessageRecord confirm(
        MessageRecord source,
        ParsedXmlMessage request,
        String receiverChannel,
        boolean success,
        String resultCode,
        String resultMessage
    ) {
        Long rootMessageId = source.getRootMessageId() == null
            ? source.getId()
            : source.getRootMessageId();
        return record(
            source,
            request,
            receiverChannel,
            success,
            resultCode,
            resultMessage,
            source.getCorrelationId(),
            rootMessageId,
            source.getId(),
            source.getBusinessCaseId()
        );
    }

    /**
     * 生成失败通用业务确认并把原报文标记为拒绝。
     *
     * <p>实现要点：失败确认使用统一失败码，说明中保留门禁错误码；原报文状态、确认报文和
     * Outbox 必须在调用方事务内一起提交。
     *
     * @param source 已留痕的原上行报文。
     * @param request 已解析的原上行字段。
     * @param errorCode 门禁或校验错误码。
     * @param errorMessage 可读错误说明。
     *
     * @return 返回状态为 REJECTED 的统一入站结果。
     */
    @Transactional
    public InboundResult reject(
        MessageRecord source,
        ParsedXmlMessage request,
        String errorCode,
        String errorMessage
    ) {
        String receiver = receiverChannel(source);
        String fullMessage = errorCode + ": " + errorMessage;
        String code = source == null ? null : source.getMessageCode();
        if (PKM001.equals(code)) {
            pkmResponseService.respondPkm002(
                source,
                request,
                false,
                truncate(fullMessage)
            );
        } else if (CCM005.equals(code)) {
            recordDedicatedRejection(
                source,
                receiver,
                CCM006,
                publicControlXmlWriter.ccm006Down(
                    messageIdService.nextExchangeMessageId(),
                    LocalDateTime.now(clock),
                    request.getMessageId(),
                    request.getMessageCreatedAt(),
                    properties.getFailureCode(),
                    truncate(fullMessage),
                    resolveActionType(request),
                    businessDateService.currentDate(),
                    businessDateService.currentStatus()
                )
            );
        } else if (MEM008.equals(code)) {
            recordDedicatedRejection(
                source,
                receiver,
                MEM009,
                businessSubjectXmlWriter.mem009Failure(
                    messageIdService.nextExchangeMessageId(),
                    LocalDateTime.now(clock),
                    request.getMessageId(),
                    request.getMessageCreatedAt(),
                    properties.getFailureCode(),
                    truncate(fullMessage)
                )
            );
        } else if (MEM011.equals(code)) {
            recordDedicatedRejection(
                source,
                receiver,
                MEM012,
                businessSubjectXmlWriter.mem012(
                    messageIdService.nextExchangeMessageId(),
                    LocalDateTime.now(clock),
                    request.getMessageId(),
                    request.getMessageCreatedAt(),
                    properties.getFailureCode(),
                    truncate(fullMessage),
                    Collections.<CreditQuerySubject>emptyList(),
                    Collections.<String, Map<String, Object>>emptyMap()
                )
            );
        } else if (code != null && code.startsWith("CES.")) {
            recordDedicatedRejection(
                source,
                receiver,
                CES010,
                xmlWriter.ces010(
                    messageIdService.nextExchangeMessageId(),
                    LocalDateTime.now(clock),
                    request.getMessageId(),
                    request.getMessageCreatedAt(),
                    properties.getFailureCode(),
                    truncate(fullMessage),
                    firstNonBlank(
                        request.getQuoteId(),
                        request.getApplyId(),
                        request.getRequestId(),
                        request.getDealId()
                    ),
                    request.getTradeBusinessType()
                )
            );
        } else {
            confirm(
                source,
                request,
                receiver,
                false,
                properties.getFailureCode(),
                fullMessage
            );
        }
        String resultCode = PKM001.equals(code)
            ? properties.getSecurity().getPkmFailureCode()
            : properties.getFailureCode();
        messageMapper.markProcessed(
            source.getId(),
            "REJECTED",
            errorCode,
            resultCode,
            null
        );
        return new InboundResult(
            source.getId(),
            source.getCorrelationId(),
            source.getMessageCode(),
            "REJECTED",
            "rejected: " + fullMessage
        );
    }

    /**
     * 持久化专用协议应答（CCM006/MEM009/MEM012/CES010），并在外部渠道时登记 Outbox。
     *
     * @param source 原上行报文。
     * @param receiverChannel 接收渠道。
     * @param responseCode 应答报文编号。
     * @param xml 已组装的应答 XML。
     *
     * @return 已持久化的应答报文实例。
     */
    private MessageRecord recordDedicatedRejection(
        MessageRecord source,
        String receiverChannel,
        String responseCode,
        String xml
    ) {
        String messageId = extractMsgId(xml);
        TransportHeader header = headerFactory.outgoing(
            responseCode,
            messageId,
            properties.getExchangeChannelCode(),
            receiverChannel,
            properties.getExchangeChannelCode(),
            receiverChannel,
            "D"
        );
        header.setOriginalSenderType(" ");
        header.setOriginalReceiverType(" ");
        Long rootMessageId = source.getRootMessageId() == null
            ? source.getId()
            : source.getRootMessageId();
        boolean internal = properties.isInternalSimulatedTarget(receiverChannel);
        MessageRecord response = messageRecorder.recordGenerated(
            responseCode,
            xml,
            header,
            source.getCorrelationId(),
            rootMessageId,
            source.getId(),
            source.getBusinessCaseId(),
            "EXCHANGE",
            logicalDirection(receiverChannel),
            internal ? "COMPLETED" : "GENERATED"
        );
        if (!internal) {
            outboxService.enqueueToA(response, 1);
        }
        return response;
    }

    private String resolveActionType(ParsedXmlMessage request) {
        String actionType = request == null ? null : request.getActionType();
        return "TM01".equals(actionType) ? "TM01" : "TM00";
    }

    private String extractMsgId(String xml) {
        int start = xml.indexOf("<MsgId><Id>");
        if (start >= 0) {
            int from = start + "<MsgId><Id>".length();
            int end = xml.indexOf("</Id>", from);
            if (end > from) {
                return xml.substring(from, end);
            }
        }
        return messageIdService.nextExchangeMessageId();
    }

    /**
     * 对重复报文返回“原申请已收到”的成功确认，不重复产生业务副作用。
     *
     * <p>实现要点：重复报文不写入 `sim_message`，确认报文以原报文为父报文并继承原关联链；
     * 发送渠道必须与原报文一致，否则按报文标识冲突拒绝。
     *
     * @param original 首次处理的报文实例。
     * @param request 重复上行报文的已解析字段。
     * @param senderChannel 重复上行报文的发送渠道。
     *
     * @return 返回状态为 DUPLICATE 的统一入站结果。
     */
    @Transactional
    public InboundResult duplicate(
        MessageRecord original,
        ParsedXmlMessage request,
        String senderChannel
    ) {
        if (original == null || !equals(original.getSenderChannelCode(), senderChannel)) {
            throw new ProtocolException(
                "MESSAGE_ID_CONFLICT",
                "报文标识号已被其他渠道使用：" + (request == null ? null : request.getMessageId())
            );
        }
        Long rootMessageId = original.getRootMessageId() == null
            ? original.getId()
            : original.getRootMessageId();
        boolean originalRejected = "REJECTED".equals(original.getProcessingStatus());
        String resultCode = originalRejected
            ? properties.getFailureCode()
            : properties.getSuccessCode();
        String resultMessage = originalRejected
            ? "原申请已被拒绝（重复报文）"
            : "原申请已收到（重复报文）";
        String code = original.getMessageCode();
        MessageRecord confirmation;
        String summary;
        if (CCM005.equals(code)) {
            confirmation = recordDedicatedRejection(
                original,
                senderChannel,
                CCM006,
                publicControlXmlWriter.ccm006Down(
                    messageIdService.nextExchangeMessageId(),
                    LocalDateTime.now(clock),
                    request.getMessageId(),
                    request.getMessageCreatedAt(),
                    resultCode,
                    resultMessage,
                    resolveActionType(request),
                    businessDateService.currentDate(),
                    businessDateService.currentStatus()
                )
            );
            summary = "重复报文，已返回 CCM.006.002 登录/退出应答";
        } else if (PKM001.equals(code)) {
            confirmation = pkmResponseService.respondPkm002(
                original,
                request,
                !originalRejected,
                resultMessage
            );
            summary = "重复报文，已返回 PKM.002.001 应答";
        } else if (MEM008.equals(code)) {
            confirmation = recordDedicatedRejection(
                original,
                senderChannel,
                MEM009,
                businessSubjectXmlWriter.mem009Failure(
                    messageIdService.nextExchangeMessageId(),
                    LocalDateTime.now(clock),
                    request.getMessageId(),
                    request.getMessageCreatedAt(),
                    resultCode,
                    resultMessage
                )
            );
            summary = "重复报文，已返回 MEM.009.001 查询应答";
        } else if (MEM011.equals(code)) {
            confirmation = recordDedicatedRejection(
                original,
                senderChannel,
                MEM012,
                businessSubjectXmlWriter.mem012(
                    messageIdService.nextExchangeMessageId(),
                    LocalDateTime.now(clock),
                    request.getMessageId(),
                    request.getMessageCreatedAt(),
                    resultCode,
                    resultMessage,
                    Collections.<CreditQuerySubject>emptyList(),
                    Collections.<String, Map<String, Object>>emptyMap()
                )
            );
            summary = "重复报文，已返回 MEM.012.001 信用查询应答";
        } else if (code != null && code.startsWith("CES.")) {
            confirmation = recordCesDuplicate(
                original,
                request,
                senderChannel,
                rootMessageId,
                resultCode,
                resultMessage
            );
            summary = "重复报文，已返回 CES.010.002 交易业务确认";
        } else {
            confirmation = record(
                original,
                request,
                senderChannel,
                !originalRejected,
                resultCode,
                resultMessage,
                original.getCorrelationId(),
                rootMessageId,
                original.getId(),
                original.getBusinessCaseId()
            );
            summary = "重复报文，已返回通用业务确认";
        }
        return new InboundResult(
            confirmation.getId(),
            original.getCorrelationId(),
            original.getMessageCode(),
            InboundResult.STATUS_DUPLICATE,
            summary
        );
    }

    private MessageRecord recordCesDuplicate(
        MessageRecord original,
        ParsedXmlMessage request,
        String senderChannel,
        Long rootMessageId,
        String resultCode,
        String resultMessage
    ) {
        String messageId = messageIdService.nextExchangeMessageId();
        String xml = xmlWriter.ces010(
            messageId,
            LocalDateTime.now(clock),
            request.getMessageId(),
            request.getMessageCreatedAt(),
            resultCode,
            resultMessage,
            firstNonBlank(request.getQuoteId(), request.getApplyId(), request.getRequestId()),
            request.getTradeBusinessType()
        );
        TransportHeader header = headerFactory.outgoing(
            CES010,
            messageId,
            properties.getExchangeChannelCode(),
            senderChannel,
            senderChannel,
            properties.getExchangeChannelCode(),
            "D"
        );
        boolean internal = properties.isInternalSimulatedTarget(senderChannel);
        MessageRecord confirmation = messageRecorder.recordGenerated(
            CES010,
            xml,
            header,
            original.getCorrelationId(),
            rootMessageId,
            original.getId(),
            original.getBusinessCaseId(),
            "EXCHANGE",
            logicalDirection(senderChannel),
            internal ? "COMPLETED" : "GENERATED"
        );
        if (!internal) {
            outboxService.enqueueToA(confirmation, 1);
        }
        return confirmation;
    }

    private String firstNonBlank(String... values) {
        if (values == null) {
            return null;
        }
        for (String value : values) {
            if (value != null && !value.trim().isEmpty()) {
                return value.trim();
            }
        }
        return null;
    }

    /**
     * 生成并留痕一条 CIM001，按目标渠道决定内部记录或真实 Outbox。
     *
     * <p>实现要点：报文头固定为票交所发给确认接收渠道；关联标识由调用方传入，重复确认可以
     * 指向原报文的根和父；说明超过 256 字符时截断，避免确认报文自身 XSD 校验失败。
     *
     * @param source 触发确认的原报文；重复确认时传原报文。
     * @param request 已解析的上行字段，必须包含原报文标识和时间。
     * @param receiverChannel 确认接收渠道。
     * @param success true 表示成功确认。
     * @param resultCode 处理结果码。
     * @param resultMessage 处理结果说明。
     * @param correlationId 关联标识。
     * @param rootMessageId 根报文实例主键。
     * @param parentMessageId 父报文实例主键。
     * @param businessCaseId 业务案例主键，可为空。
     *
     * @return 返回已持久化的 CIM001 报文实例。
     */
    private MessageRecord record(
        MessageRecord source,
        ParsedXmlMessage request,
        String receiverChannel,
        boolean success,
        String resultCode,
        String resultMessage,
        String correlationId,
        Long rootMessageId,
        Long parentMessageId,
        Long businessCaseId
    ) {
        String messageId = messageIdService.nextExchangeMessageId();
        String xml = xmlWriter.cim001(
            messageId,
            LocalDateTime.now(clock),
            request.getMessageId(),
            request.getMessageCreatedAt(),
            resultCode,
            truncate(resultMessage),
            null
        );
        TransportHeader header = headerFactory.outgoing(
            CIM001,
            messageId,
            properties.getExchangeChannelCode(),
            receiverChannel,
            receiverChannel,
            properties.getExchangeChannelCode(),
            "D"
        );
        header.setOriginalSenderType(" ");
        header.setOriginalReceiverType(" ");
        boolean internal = properties.isInternalSimulatedTarget(receiverChannel);
        MessageRecord confirmation = messageRecorder.recordGenerated(
            CIM001,
            xml,
            header,
            correlationId,
            rootMessageId,
            parentMessageId,
            businessCaseId,
            "EXCHANGE",
            logicalDirection(receiverChannel),
            internal ? "COMPLETED" : "GENERATED"
        );
        outboxService.enqueueToA(confirmation, 1);
        return confirmation;
    }

    /**
     * 取原报文的确认接收渠道，缺失时回退机构 A。
     *
     * <p>实现要点：只读取报文头发送渠道；空值才回退，避免把空渠道写成票交所。
     *
     * @param source 原上行报文。
     *
     * @return 返回确认接收渠道。
     */
    private String receiverChannel(MessageRecord source) {
        String channel = source.getSenderChannelCode();
        if (channel == null || channel.trim().isEmpty()) {
            return properties.getParticipantA().getChannelCode();
        }
        return channel.trim();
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

    /**
     * 把确认说明截断到 CIM001 `PrcMsg` 允许的长度。
     *
     * <p>实现要点：保留前 240 字符并追加省略号，保证失败确认本身可以通过 XSD 校验。
     *
     * @param value 原始说明。
     *
     * @return 不超过 256 字符的说明。
     */
    private String truncate(String value) {
        String text = value == null ? "通用业务确认" : value;
        if (text.length() <= MAX_CONFIRM_MESSAGE_LENGTH) {
            return text;
        }
        return text.substring(0, MAX_CONFIRM_MESSAGE_LENGTH) + "...";
    }

    /**
     * 比较两个可空字符串是否相等。
     *
     * <p>实现要点：空值参与比较，避免发送渠道为空时把重复报文误判为同渠道。
     *
     * @param left 左值。
     * @param right 右值。
     *
     * @return 相等返回 true。
     */
    private boolean equals(String left, String right) {
        return left == null ? right == null : left.equals(right);
    }
}
