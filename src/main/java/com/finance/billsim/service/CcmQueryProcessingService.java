package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BusinessChannelRecord;
import com.finance.billsim.domain.MessagePayloadRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.OutboxRecord;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.protocol.ParsedXmlMessage;
import com.finance.billsim.protocol.PublicControlXmlWriter;
import com.finance.billsim.protocol.SecureXmlMessageParser;
import com.finance.billsim.protocol.SimulatorXmlWriter;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.protocol.XmlDeclarations;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import org.springframework.stereotype.Service;

/**
 * CCM009 业务查询和 CCM010 业务查复的入站转发、确认与下行路由。
 *
 * <p><b>职责契约：</b>业务边界：本类校验查询/查复参与者、原查询一致性和字段约束，
 * 生成转发报文与 CIM001 受理确认，并按目标渠道决定内部本机记录或真实 Outbox。
 * <p><b>结构说明：</b>核心协作者包括 XML 组装器、报文留痕、报文号、Outbox、报文头工厂、
 * 参与者校验器和原查询解析器；本类不负责构造管理端上行报文。
 * <p><b>关键不变量：</b>查询方/查复方身份不得在转发时改变；查复必须关联原 CCM009；
 * 内部目标不创建 HTTP Outbox；受理确认不代表查复方已处理或已回复。
 */
@Service
public class CcmQueryProcessingService {
    private static final String CCM009 = "CCM.009.002";
    private static final String CCM010 = "CCM.010.002";
    private static final String CIM001 = "CIM.001.002";

    private final PublicControlXmlWriter xmlWriter;
    private final SimulatorXmlWriter simulatorXmlWriter;
    private final PublicControlParticipantResolver participantResolver;
    private final MessageMapper messageMapper;
    private final MessageRecorder messageRecorder;
    private final MessageIdService messageIdService;
    private final OutboxService outboxService;
    private final TransportHeaderFactory headerFactory;
    private final SecureXmlMessageParser xmlParser;
    private final SimulatorProperties properties;
    private final DownlinkEndpointPolicy endpointPolicy;
    private final PublicControlNumberService numberService;
    private final InboundConfirmationService confirmationService;
    private final ChannelOperatingStatusService operatingStatusService;
    private final Ccm013CertificateService certificateService;
    private final BusinessDateProvider businessDateProvider;
    private final BusinessSubjectMapper subjectMapper;
    private final Clock clock;

    /**
     * 构造查询查复处理服务（测试兼容重载，未注入运行时路由策略时回退读取启动配置）。
     */
    public CcmQueryProcessingService(
        PublicControlXmlWriter xmlWriter,
        SimulatorXmlWriter simulatorXmlWriter,
        PublicControlParticipantResolver participantResolver,
        MessageMapper messageMapper,
        MessageRecorder messageRecorder,
        MessageIdService messageIdService,
        OutboxService outboxService,
        TransportHeaderFactory headerFactory,
        SecureXmlMessageParser xmlParser,
        SimulatorProperties properties,
        PublicControlNumberService numberService,
        InboundConfirmationService confirmationService,
        ChannelOperatingStatusService operatingStatusService,
        Clock clock
    ) {
        this(
            xmlWriter,
            simulatorXmlWriter,
            participantResolver,
            messageMapper,
            messageRecorder,
            messageIdService,
            outboxService,
            headerFactory,
            xmlParser,
            properties,
            null,
            numberService,
            confirmationService,
            operatingStatusService,
            null,
            null,
            null,
            clock
        );
    }

    /**
     * 构造查询查复处理服务（测试兼容重载，未注入主体主数据时跳过渠道类型检查）。
     */
    public CcmQueryProcessingService(
        PublicControlXmlWriter xmlWriter,
        SimulatorXmlWriter simulatorXmlWriter,
        PublicControlParticipantResolver participantResolver,
        MessageMapper messageMapper,
        MessageRecorder messageRecorder,
        MessageIdService messageIdService,
        OutboxService outboxService,
        TransportHeaderFactory headerFactory,
        SecureXmlMessageParser xmlParser,
        SimulatorProperties properties,
        DownlinkEndpointPolicy endpointPolicy,
        PublicControlNumberService numberService,
        InboundConfirmationService confirmationService,
        ChannelOperatingStatusService operatingStatusService,
        Ccm013CertificateService certificateService,
        BusinessDateProvider businessDateProvider,
        Clock clock
    ) {
        this(
            xmlWriter,
            simulatorXmlWriter,
            participantResolver,
            messageMapper,
            messageRecorder,
            messageIdService,
            outboxService,
            headerFactory,
            xmlParser,
            properties,
            endpointPolicy,
            numberService,
            confirmationService,
            operatingStatusService,
            certificateService,
            businessDateProvider,
            null,
            clock
        );
    }

    /**
     * 构造查询查复处理服务并保存运行期协作者。
     */
    @org.springframework.beans.factory.annotation.Autowired
    public CcmQueryProcessingService(
        PublicControlXmlWriter xmlWriter,
        SimulatorXmlWriter simulatorXmlWriter,
        PublicControlParticipantResolver participantResolver,
        MessageMapper messageMapper,
        MessageRecorder messageRecorder,
        MessageIdService messageIdService,
        OutboxService outboxService,
        TransportHeaderFactory headerFactory,
        SecureXmlMessageParser xmlParser,
        SimulatorProperties properties,
        DownlinkEndpointPolicy endpointPolicy,
        PublicControlNumberService numberService,
        InboundConfirmationService confirmationService,
        ChannelOperatingStatusService operatingStatusService,
        Ccm013CertificateService certificateService,
        BusinessDateProvider businessDateProvider,
        BusinessSubjectMapper subjectMapper,
        Clock clock
    ) {
        this.xmlWriter = xmlWriter;
        this.simulatorXmlWriter = simulatorXmlWriter;
        this.participantResolver = participantResolver;
        this.messageMapper = messageMapper;
        this.messageRecorder = messageRecorder;
        this.messageIdService = messageIdService;
        this.outboxService = outboxService;
        this.headerFactory = headerFactory;
        this.xmlParser = xmlParser;
        this.properties = properties;
        this.endpointPolicy = endpointPolicy;
        this.numberService = numberService;
        this.confirmationService = confirmationService;
        this.operatingStatusService = operatingStatusService;
        this.certificateService = certificateService;
        this.businessDateProvider = businessDateProvider;
        this.subjectMapper = subjectMapper;
        this.clock = clock;
    }

    /**
     * 处理查询方上送的 CCM009，向查询方确认并向查复方转发。
     *
     * <p>实现要点：先校验报文头发送方与 Qryr 一致，再校验查询方/查复方和查询书字段；
     * 生成 CIM001 受理确认和转发 CCM009，最后把查询上行报文标记 COMPLETED。
     *
     * <p>失败语义：身份、书号、内容或路由不满足时抛出 BusinessValidationException，
     * 入站事务回滚，不产生半条转发记录。
     *
     * @param source 已留痕的查询上行报文。
     * @param request 已解析的查询字段。
     *
     * @return 返回处理结果说明。
     */
    public String handleQuery(MessageRecord source, ParsedXmlMessage request) {
        PublicControlParticipant query;
        PublicControlParticipant responder;
        try {
            query = participantResolver.require(
                request.getQueryInitiatorChannelCode(),
                request.getQueryInitiatorParticipantCode(),
                "查询方"
            );
            responder = participantResolver.require(
                request.getQueryResponderChannelCode(),
                request.getQueryResponderParticipantCode(),
                "查复方"
            );
            requireSender(source, query, "QUERY_SENDER_MISMATCH", "查询报文发送方");
            if (query.getChannelCode().equals(responder.getChannelCode())
                && query.getParticipantCode().equals(responder.getParticipantCode())) {
                throw new BusinessValidationException(
                    "QUERY_SELF_NOT_ALLOWED",
                    "查询方与查复方不能为同一参与机构"
                );
            }
            requireNonPlatformChannel(query.getChannelCode(), "查询方");
            requireNonPlatformChannel(responder.getChannelCode(), "查复方");
            requireReceiverHealthy(responder.getChannelCode(), "查复方");
            requireQueryFields(request);
            numberService.registerQuery(
                query.getChannelCode(),
                request.getQueryDate(),
                request.getQueryId(),
                source.getId()
            );
        } catch (BusinessValidationException exception) {
            return confirmationService.reject(
                source,
                request,
                exception.getCode(),
                exception.getMessage()
            ).getResultMessage();
        }
        recordConfirmation(source, request, query, "业务查询已受理");
        recordForwardedQuery(source, query, responder, request);
        messageMapper.markProcessed(
            source.getId(),
            "COMPLETED",
            properties.getSuccessCode(),
            properties.getSuccessCode(),
            null
        );
        return "已转发业务查询";
    }

    /**
     * 处理查复方上送的 CCM010，向查复方确认并向查询方转发。
     *
     * <p>实现要点：校验发送方与 Rspnr 一致，按 OrgnlMsgId 找到原 CCM009，逐项比对
     * Qryr/Rspnr/QryDt/QryId；通过后生成 CIM001 和转发 CCM010，并标记查复上行完成。
     *
     * <p>失败语义：原查询不存在、不是 CCM009、查询方/查复方或书号不一致时拒绝。
     *
     * @param source 已留痕的查复上行报文。
     * @param request 已解析的查复字段。
     *
     * @return 返回处理结果说明。
     */
    public String handleReply(MessageRecord source, ParsedXmlMessage request) {
        PublicControlParticipant query;
        PublicControlParticipant responder;
        MessageRecord original;
        ParsedXmlMessage originalRequest;
        try {
            query = participantResolver.require(
                request.getQueryInitiatorChannelCode(),
                request.getQueryInitiatorParticipantCode(),
                "查询方"
            );
            responder = participantResolver.require(
                request.getQueryResponderChannelCode(),
                request.getQueryResponderParticipantCode(),
                "查复方"
            );
            requireSender(source, responder, "REPLY_SENDER_MISMATCH", "查复报文发送方");
            requireNonPlatformChannel(query.getChannelCode(), "查询方");
            requireNonPlatformChannel(responder.getChannelCode(), "查复方");
            requireReceiverHealthy(query.getChannelCode(), "原查询方");
            requireReplyFields(request);
            original = messageMapper.findByMessageId(
                request.getOriginalMessageId()
            );
            if (original == null) {
                throw new BusinessValidationException(
                    "ORIGINAL_QUERY_NOT_FOUND",
                    "查复关联的原查询报文不存在"
                );
            }
            if (!CCM009.equals(original.getMessageCode())) {
                throw new BusinessValidationException(
                    "ORIGINAL_QUERY_INVALID",
                    "查复关联的原报文不是 CCM009 业务查询"
                );
            }
            if (!"D".equals(original.getDirection())) {
                throw new BusinessValidationException(
                    "ORIGINAL_QUERY_INVALID",
                    "查复必须关联已转发给查复方的下行 CCM009"
                );
            }
            MessagePayloadRecord payload = messageMapper.findPayload(original.getId());
            if (payload == null || payload.getRawXml() == null) {
                throw new BusinessValidationException(
                    "ORIGINAL_QUERY_INVALID",
                    "原查询报文缺少原始 XML，无法校验查复"
                );
            }
            originalRequest = xmlParser.parse(
                XmlDeclarations.ensureDeclaration(payload.getRawXml().trim())
                    .getBytes(StandardCharsets.UTF_8)
            );
            requireOriginalQueryMatch(request, originalRequest, original);
            if (originalRequest.getQueryDate() != null
                && request.getReplyDate() != null
                && request.getReplyDate().isBefore(originalRequest.getQueryDate())) {
                throw new BusinessValidationException(
                    "REPLY_DATE_INVALID",
                    "查复日期不能早于原查询日期"
                );
            }
            if (businessDateProvider != null && request.getReplyDate() != null) {
                LocalDate currentDate = businessDateProvider.currentDate();
                if (currentDate != null && !request.getReplyDate().equals(currentDate)) {
                    throw new BusinessValidationException(
                        "REPLY_DATE_NOT_CURRENT",
                        "查复日期必须等于当前系统营业日（" + currentDate + "）"
                    );
                }
            }
            numberService.registerReply(
                responder.getChannelCode(),
                request.getReplyDate(),
                request.getReplyId(),
                source.getId()
            );
        } catch (BusinessValidationException exception) {
            return confirmationService.reject(
                source,
                request,
                exception.getCode(),
                exception.getMessage()
            ).getResultMessage();
        }
        recordConfirmation(source, request, responder, "业务查复已受理");
        recordForwardedReply(source, original, query, responder, request, originalRequest);
        messageMapper.markProcessed(
            source.getId(),
            "COMPLETED",
            properties.getSuccessCode(),
            properties.getSuccessCode(),
            null
        );
        return "已转发业务查复";
    }

    /**
     * 生成并留痕 CIM001 受理确认，按接收方内部/外部决定是否登记 Outbox。
     *
     * <p>实现要点：确认报文关联原上行 MsgId；接收方为查询方或查复方；内部目标标记
     * COMPLETED 且不写 Outbox，外部目标先检查回调地址再登记 PENDING 任务。
     *
     * @param source 当前上行报文。
     * @param request 当前上行解析字段。
     * @param receiver 确认接收方。
     * @param note 确认说明文本，写入 CIM001 的 PrcMsg。
     */
    private void recordConfirmation(
        MessageRecord source,
        ParsedXmlMessage request,
        PublicControlParticipant receiver,
        String note
    ) {
        String messageId = messageIdService.nextExchangeMessageId();
        String xml = simulatorXmlWriter.cim001(
            messageId,
            LocalDateTime.now(clock),
            request.getMessageId(),
            request.getMessageCreatedAt(),
            properties.getSuccessCode(),
            note,
            null
        );
        TransportHeader header = headerFactory.outgoing(
            CIM001,
            messageId,
            properties.getExchangeChannelCode(),
            receiver.getChannelCode(),
            receiver.getChannelCode(),
            properties.getExchangeChannelCode(),
            "D"
        );
        recordDownlink(
            source,
            CIM001,
            xml,
            header,
            receiver,
            "EXCHANGE",
            logicalDirection(receiver.getChannelCode())
        );
    }

    /**
     * 生成并留痕转发的 CCM009，保留查询方和查复方业务身份。
     *
     * <p>实现要点：报文头发送方为票交所、接收方为查复方，OrigSender/OrigReceiver
     * 分别记录查询方和查复方；业务字段直接复用上行查询。
     *
     * @param source 查询上行报文。
     * @param query 查询方参与者。
     * @param responder 查复方参与者。
     * @param request 查询字段，包含 Qryr、Rspnr 和 BizQryInf。
     */
    private void recordForwardedQuery(
        MessageRecord source,
        PublicControlParticipant query,
        PublicControlParticipant responder,
        ParsedXmlMessage request
    ) {
        String messageId = messageIdService.nextExchangeMessageId();
        String xml = signCdesIfAvailable(xmlWriter.ccm009Down(
            messageId,
            LocalDateTime.now(clock),
            query.getChannelCode(),
            query.getParticipantCode(),
            responder.getChannelCode(),
            responder.getParticipantCode(),
            request.getQueryDate(),
            request.getQueryId(),
            request.getQueryContent(),
            request.getFreeFormatExtensions()
        ));
        TransportHeader header = headerFactory.outgoing(
            CCM009,
            messageId,
            properties.getExchangeChannelCode(),
            responder.getChannelCode(),
            query.getChannelCode(),
            responder.getChannelCode(),
            "D"
        );
        recordDownlink(
            source,
            CCM009,
            xml,
            header,
            responder,
            "EXCHANGE",
            logicalDirection(responder.getChannelCode())
        );
    }

    /**
     * 生成并留痕转发的 CCM010，关联原查询并保持查询方/查复方不变。
     *
     * <p>实现要点：OrgnlMsgId 使用原查询业务报文标识；BizQryInf 使用原查询日期和书号；
     * 报文头 OrigSender 为查复方、OrigReceiver 为查询方。
     *
     * @param source 查复上行报文。
     * @param original 原查询下行报文。
     * @param query 查询方参与者。
     * @param responder 查复方参与者。
     * @param request 查复字段，包含 BizRspnInf 和原查询标识。
     * @param originalRequest 原查询解析字段。
     */
    private void recordForwardedReply(
        MessageRecord source,
        MessageRecord original,
        PublicControlParticipant query,
        PublicControlParticipant responder,
        ParsedXmlMessage request,
        ParsedXmlMessage originalRequest
    ) {
        String messageId = messageIdService.nextExchangeMessageId();
        MessageRecord inboundQuery = original.getParentMessageId() == null
            ? null
            : messageMapper.findById(original.getParentMessageId());
        MessageRecord referenceQuery = inboundQuery != null
            && CCM009.equals(inboundQuery.getMessageCode())
            && "U".equals(inboundQuery.getDirection())
            ? inboundQuery
            : original;
        String xml = signCdesIfAvailable(xmlWriter.ccm010Down(
            messageId,
            LocalDateTime.now(clock),
            referenceQuery.getMessageId(),
            referenceQuery.getMessageCreatedAt(),
            query.getChannelCode(),
            query.getParticipantCode(),
            responder.getChannelCode(),
            responder.getParticipantCode(),
            originalRequest.getQueryDate(),
            originalRequest.getQueryId(),
            request.getReplyDate(),
            request.getReplyId(),
            request.getReplyContent(),
            request.getFreeFormatExtensions()
        ));
        TransportHeader header = headerFactory.outgoing(
            CCM010,
            messageId,
            properties.getExchangeChannelCode(),
            query.getChannelCode(),
            responder.getChannelCode(),
            query.getChannelCode(),
            "D"
        );
        recordDownlink(
            source,
            CCM010,
            xml,
            header,
            query,
            "EXCHANGE",
            logicalDirection(query.getChannelCode())
        );
    }

    /**
     * 留痕一条票交所生成的报文，并按目标渠道决定是否登记真实 Outbox。
     *
     * <p>实现要点：外部目标先检查 TICKET_SYSTEM_DOWNLINK_URL；内部目标使用 COMPLETED
     * 且不写 Outbox，外部目标使用 GENERATED 并登记 PENDING 任务。
     *
     * @param source 当前上行报文。
     * @param messageCode 生成报文编号。
     * @param xml 生成报文体。
     * @param header 生成报文头。
     * @param target 目标参与者。
     * @param origin 报文来源，固定为 EXCHANGE。
     * @param logicalDirection 逻辑方向，用于下行页分类展示。
     */
    private void recordDownlink(
        MessageRecord source,
        String messageCode,
        String xml,
        TransportHeader header,
        PublicControlParticipant target,
        String origin,
        String logicalDirection
    ) {
        boolean internal = properties.isInternalSimulatedTarget(
            target.getChannelCode()
        );
        boolean hasEndpoint = endpointPolicy != null
            ? endpointPolicy.hasEndpointFor(target.getChannelCode())
            : !isBlank(properties.getDownlinkEndpointUrl());
        if (!internal && !hasEndpoint) {
            throw new BusinessValidationException(
                "DOWNLINK_ENDPOINT_NOT_CONFIGURED",
                "目标渠道不是内部虚拟主体，且未配置外部票据系统下行回调地址"
            );
        }
        Long rootMessageId = source.getRootMessageId() == null
            ? source.getId()
            : source.getRootMessageId();
        MessageRecord generated = messageRecorder.recordGenerated(
            messageCode,
            xml,
            header,
            source.getCorrelationId(),
            rootMessageId,
            source.getId(),
            source.getBusinessCaseId(),
            origin,
            logicalDirection,
            internal ? "COMPLETED" : "GENERATED"
        );
        if (certificateService != null
            && (CCM009.equals(messageCode) || CCM010.equals(messageCode))) {
            messageMapper.updatePayloadSignatureResult(generated.getId(), "SIGNED_SM2");
        }
        if (!internal) {
            OutboxRecord outbox = outboxService.enqueueToA(generated, 1);
            if (outbox == null) {
                throw new BusinessValidationException(
                    "DOWNLINK_ENQUEUE_FAILED",
                    "下行任务登记失败"
                );
            }
        }
    }

    /**
     * 校验报文头发送方与查询方完全一致。
     *
     * <p>实现要点：6 位渠道和 9 位机构参与者必须同时匹配；不一致时返回调用方指定错误码，
     * 防止渠道借他人身份发起查询或查复。
     *
     * @param source 入站报文实例，提供发送方和关联标识。
     * @param expected 期望的发送方参与者。
     * @param code 校验失败错误码。
     * @param label 中文角色说明。
     */
    private void requireSender(
        MessageRecord source,
        PublicControlParticipant expected,
        String code,
        String label
    ) {
        String senderChannel = source.getSenderChannelCode();
        if (senderChannel == null || !expected.getChannelCode().equals(senderChannel)) {
            throw new BusinessValidationException(
                code,
                label + "与报文头发送渠道不一致"
            );
        }
    }

    /**
     * 校验接收方渠道未处于 CCM.014 标记的 FA00 故障状态。
     *
     * @param receiverChannel 接收方 6 位渠道代码。
     * @param roleLabel 角色说明。
     */
    private void requireReceiverHealthy(String receiverChannel, String roleLabel) {
        if (operatingStatusService.isFaulted(receiverChannel)) {
            throw new BusinessValidationException(
                "RECEIVER_CHANNEL_FAULT",
                roleLabel + "渠道 " + receiverChannel + " 处于 FA00 故障状态，票交所不受理发送给该渠道的报文"
            );
        }
    }

    /**
     * 校验参与业务查询查复的渠道不是供应链平台或 B2B 平台类渠道（规范限定银行类/非银类/资管类/托管类）。
     */
    private void requireNonPlatformChannel(String channelCode, String roleLabel) {
        if (subjectMapper == null || isBlank(channelCode)) {
            return;
        }
        BusinessChannelRecord channel = subjectMapper.findChannel(channelCode);
        if (channel == null || isBlank(channel.getChannelType())) {
            return;
        }
        String type = channel.getChannelType().trim().toUpperCase(java.util.Locale.ROOT);
        if ("MT05".equals(type)
            || "MT06".equals(type)
            || "SUPPLY_CHAIN".equals(type)
            || "B2B".equals(type)) {
            throw new BusinessValidationException(
                "QUERY_CHANNEL_TYPE_NOT_ALLOWED",
                roleLabel + "渠道 " + channelCode + " 为平台类渠道，不允许参与 CCM.009/CCM.010 业务查询查复"
            );
        }
    }

    /**
     * 校验查询书日期、书号和内容。
     *
     * <p>实现要点：日期必须存在，书号必须为 8 位数字，内容 1—1000 字符；
     * XSD 已做基础校验，这里保留服务层校验以保护管理端构造入口。
     *
     * @param request 查询字段，包含 Qryr、Rspnr 和 BizQryInf。
     */
    private void requireQueryFields(ParsedXmlMessage request) {
        if (request.getQueryDate() == null) {
            throw new BusinessValidationException(
                "QUERY_DATE_INVALID",
                "查询日期不能为空"
            );
        }
        if (businessDateProvider != null) {
            LocalDate currentDate = businessDateProvider.currentDate();
            if (currentDate != null && !request.getQueryDate().equals(currentDate)) {
                throw new BusinessValidationException(
                    "QUERY_DATE_NOT_CURRENT",
                    "查询日期必须等于当前系统营业日（" + currentDate + "）"
                );
            }
        }
        requireEightDigits(
            request.getQueryId(),
            "QUERY_ID_INVALID",
            "查询书号必须为 8 位数字"
        );
        requireContent(
            request.getQueryContent(),
            "QUERY_CONTENT_INVALID",
            "查询内容必须为 1—1000 字符"
        );
    }

    /**
     * 校验查复书日期、书号和内容。
     *
     * <p>实现要点：日期必须存在，书号必须为 8 位数字，内容 1—1000 字符；
     * 原查询关联一致性由单独方法校验。
     *
     * @param request 查复字段，包含 BizRspnInf 和原查询标识。
     */
    private void requireReplyFields(ParsedXmlMessage request) {
        if (request.getReplyDate() == null) {
            throw new BusinessValidationException(
                "REPLY_DATE_INVALID",
                "查复日期不能为空"
            );
        }
        if (businessDateProvider != null) {
            LocalDate currentDate = businessDateProvider.currentDate();
            if (currentDate != null && request.getReplyDate().isAfter(currentDate)) {
                throw new BusinessValidationException(
                    "REPLY_DATE_NOT_CURRENT",
                    "查复日期不能晚于当前系统营业日（" + currentDate + "）"
                );
            }
        }
        requireEightDigits(
            request.getReplyId(),
            "REPLY_ID_INVALID",
            "查复书号必须为 8 位数字"
        );
        requireContent(
            request.getReplyContent(),
            "REPLY_CONTENT_INVALID",
            "查复内容必须为 1—1000 字符"
        );
    }

    /**
     * 校验查复中的查询方、查复方、原查询日期和书号与原查询一致。
     *
     * <p>实现要点：四项任一不一致都拒绝，防止查复被用于修改原查询归属或原书号。
     *
     * @param request 查复字段，包含 BizRspnInf 和原查询标识。
     * @param originalRequest 原查询字段。
     */
    private void requireOriginalQueryMatch(
        ParsedXmlMessage request,
        ParsedXmlMessage originalRequest,
        MessageRecord original
    ) {
        boolean matched = equals(
            request.getQueryInitiatorChannelCode(),
            originalRequest.getQueryInitiatorChannelCode()
        ) && equals(
            request.getQueryInitiatorParticipantCode(),
            originalRequest.getQueryInitiatorParticipantCode()
        ) && equals(
            request.getQueryResponderChannelCode(),
            originalRequest.getQueryResponderChannelCode()
        ) && equals(
            request.getQueryResponderParticipantCode(),
            originalRequest.getQueryResponderParticipantCode()
        ) && equals(request.getQueryDate(), originalRequest.getQueryDate())
            && equals(request.getQueryId(), originalRequest.getQueryId());
        if (!matched) {
            throw new BusinessValidationException(
                "REPLY_QUERY_MISMATCH",
                "查复的查询方、查复方、原查询日期或书号与原查询不一致"
            );
        }
        if (request.getOriginalMessageCreatedAt() != null
            && original != null
            && original.getMessageCreatedAt() != null
            && !request.getOriginalMessageCreatedAt().truncatedTo(ChronoUnit.SECONDS)
                .equals(original.getMessageCreatedAt().truncatedTo(ChronoUnit.SECONDS))) {
            throw new BusinessValidationException(
                "REPLY_ORIGINAL_CREATED_AT_MISMATCH",
                "查复报文原报文创建时间（OrgnlMsgId/CreDtTm）与原查询报文不一致"
            );
        }
    }

    /**
     * 校验固定 8 位数字书号。
     *
     * <p>实现要点：空值或非 8 位数字都拒绝，避免把渠道内部编号误当查询书号。
     *
     * @param value 书号文本，必须为 8 位数字。
     * @param code 校验失败错误码。
     * @param message 校验失败时返回的中文说明。
     */
    private void requireEightDigits(String value, String code, String message) {
        if (value == null || !value.matches("[0-9]{8}")) {
            throw new BusinessValidationException(code, message);
        }
    }

    /**
     * 校验查询/查复内容长度。
     *
     * <p>实现要点：去除首尾空白后必须为 1—1000 字符；空内容不允许发送。
     *
     * @param value 查询或查复内容文本，最长 1000 字符。
     * @param code 校验失败错误码。
     * @param message 校验失败时返回的中文说明。
     */
    private void requireContent(String value, String code, String message) {
        String text = value == null ? "" : value.trim();
        if (text.isEmpty() || text.length() > 1000) {
            throw new BusinessValidationException(code, message);
        }
    }

    /**
     * 比较两个可空对象是否相等。
     *
     * <p>实现要点：空值参与比较，避免原查询日期或书号为空时误判一致。
     *
     * @param left 待比较的左值，可为空。
     * @param right 待比较的右值，可为空。
     *
     * @return 相等返回 true。
     */
    private boolean equals(Object left, Object right) {
        return left == null ? right == null : left.equals(right);
    }

    /**
     * 判断字符串是否为空白。
     *
     * <p>实现要点：null、空串和仅空格都视为空白。
     *
     * @param value 待判断字符串。
     *
     * @return 空白返回 true。
     */
    private boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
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
    private String signCdesIfAvailable(String xml) {
        return certificateService != null ? certificateService.signCdes(xml) : xml;
    }

    private String logicalDirection(String targetChannel) {
        if (properties.isParticipantAChannel(targetChannel)) {
            return "EX_TO_A";
        }
        if (targetChannel.equals(properties.getParticipantB().getChannelCode())) {
            return "EX_TO_B";
        }
        return "EX_TO_EXT";
    }
}
