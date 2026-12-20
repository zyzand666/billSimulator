package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.config.TradeBackgroundPolicy;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.EndorsementRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.TradeAttachmentRecord;
import com.finance.billsim.domain.TradeContractRecord;
import com.finance.billsim.domain.TradeInfoExtensionRecord;
import com.finance.billsim.domain.TradeInfoRecord;
import com.finance.billsim.domain.TradeInvoiceRecord;
import com.finance.billsim.domain.TradeOtherVoucherRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.TradeInfoMapper;
import com.finance.billsim.protocol.ParsedXmlMessage;
import com.finance.billsim.protocol.ParticipantReference;
import com.finance.billsim.protocol.TradeInfoXmlWriter;
import com.finance.billsim.protocol.TransportHeader;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 贸易信息查询（CIM.032.001）与应答（CIM.033.001）。
 *
 * <p><b>职责契约：</b>按票据行为四元键定位贸易信息、按校验模式决定是否校验查询方权限、
 * 生成 CIM.033.001 并通过 Outbox 发送；不修改贸易信息登记数据。
 * <p><b>关键不变量：</b>查询失败也必须生成 CIM.033 失败应答并标记原查询报文；
 * 严格模式之外不因权限不足拒绝查询。
 */
@Service
public class TradeInfoQueryService implements MessageHandler {
    private static final String BB01 = "BB01";
    private static final String BB02 = "BB02";
    private static final String ACTIVE = "ACTIVE";
    private static final String ROOT_SUBRANGE = "0";
    private static final String ROOT_SEQUENCE = "0";

    private final BusinessMapper businessMapper;
    private final TradeInfoMapper tradeInfoMapper;
    private final MessageMapper messageMapper;
    private final MessageRecorder messageRecorder;
    private final MessageIdService messageIdService;
    private final TransportHeaderFactory headerFactory;
    private final TradeInfoXmlWriter xmlWriter;
    private final OutboxService outboxService;
    private final BusinessEntityEligibilityService eligibilityService;
    private final TradeBackgroundPolicy tradeBackgroundPolicy;
    private final SimulatorProperties properties;
    private final Clock clock;

    /**
     * 构造贸易信息查询处理器。
     *
     * @param businessMapper 票据和背书查询。
     * @param tradeInfoMapper 贸易信息与明细查询。
     * @param messageMapper 报文实例查询。
     * @param messageRecorder 应答报文留痕。
     * @param messageIdService 票交所报文编号生成。
     * @param headerFactory 下行传输头构造。
     * @param xmlWriter CIM.033.001 生成器。
     * @param outboxService 下行任务登记。
     * @param eligibilityService 同一法人主体判断。
     * @param tradeBackgroundPolicy 贸易背景校验强度参数。
     * @param properties 仿真配置。
     * @param clock 统一业务时钟。
     */
    public TradeInfoQueryService(
        BusinessMapper businessMapper,
        TradeInfoMapper tradeInfoMapper,
        MessageMapper messageMapper,
        MessageRecorder messageRecorder,
        MessageIdService messageIdService,
        TransportHeaderFactory headerFactory,
        TradeInfoXmlWriter xmlWriter,
        OutboxService outboxService,
        BusinessEntityEligibilityService eligibilityService,
        TradeBackgroundPolicy tradeBackgroundPolicy,
        SimulatorProperties properties,
        Clock clock
    ) {
        this.businessMapper = businessMapper;
        this.tradeInfoMapper = tradeInfoMapper;
        this.messageMapper = messageMapper;
        this.messageRecorder = messageRecorder;
        this.messageIdService = messageIdService;
        this.headerFactory = headerFactory;
        this.xmlWriter = xmlWriter;
        this.outboxService = outboxService;
        this.eligibilityService = eligibilityService;
        this.tradeBackgroundPolicy = tradeBackgroundPolicy;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * 判断是否支持 CIM.032.001。
     *
     * @param messageCode 报文编号。
     * @return 支持时返回 true。
     */
    @Override
    public boolean supports(String messageCode) {
        return "CIM.032.001".equals(messageCode);
    }

    /**
     * 处理贸易信息查询申请。
     *
     * @param source 已留痕查询报文。
     * @param request 已解析查询字段。
     * @param originalMessageCode 原报文编号。
     * @return 返回处理结果说明。
     */
    @Override
    @Transactional
    public String handle(
        MessageRecord source,
        ParsedXmlMessage request,
        String originalMessageCode
    ) {
        String queryChannel = queryChannel(source, request);
        try {
            validateQuery(source, request);
            BillRecord bill = locateBill(request);
            if (bill == null) {
                throw validation("TRADE_INFO_BILL_NOT_FOUND", "贸易信息关联票据不存在");
            }
            TradeInfoRecord info = locateTradeInfo(request, bill);
            if (info == null) {
                throw validation(
                    "TRADE_INFO_NOT_FOUND",
                    "该票据行为尚未登记有效贸易信息"
                );
            }
            if (tradeBackgroundPolicy.isStrict()) {
                validatePermission(request, bill, info);
            }
            List<TradeContractRecord> contracts =
                tradeInfoMapper.findContracts(info.getId());
            List<TradeInvoiceRecord> invoices =
                tradeInfoMapper.findInvoices(info.getId());
            List<TradeOtherVoucherRecord> vouchers =
                tradeInfoMapper.findOtherVouchers(info.getId());
            List<TradeAttachmentRecord> attachments =
                tradeInfoMapper.findAttachments(info.getId());
            List<TradeInfoExtensionRecord> extensions =
                tradeInfoMapper.findExtensions(info.getId());
            Map<Long, Integer> usageCounts = invoiceUsage(invoices);
            String messageId = messageIdService.nextExchangeMessageId();
            LocalDateTime now = LocalDateTime.now(clock);
            String xml = xmlWriter.cim033(
                messageId,
                now,
                request.getMessageId(),
                request.getMessageCreatedAt(),
                properties.getSuccessCode(),
                "贸易信息查询成功",
                request,
                info,
                contracts,
                invoices,
                vouchers,
                attachments,
                extensions,
                usageCounts
            );
            recordResponse(source, request, queryChannel, messageId, xml);
            messageMapper.markProcessed(
                source.getId(),
                "COMPLETED",
                "TRADE_INFO_QUERIED",
                properties.getSuccessCode(),
                null
            );
            return "trade info queried: " + info.getId();
        } catch (BusinessValidationException exception) {
            String messageId = messageIdService.nextExchangeMessageId();
            String xml = xmlWriter.cim033Failure(
                messageId,
                LocalDateTime.now(clock),
                request.getMessageId(),
                request.getMessageCreatedAt(),
                properties.getFailureCode(),
                exception.getCode() + ": " + exception.getMessage()
            );
            recordResponse(source, request, queryChannel, messageId, xml);
            messageMapper.markProcessed(
                source.getId(),
                "REJECTED",
                exception.getCode(),
                properties.getFailureCode(),
                null
            );
            return "rejected: " + exception.getCode()
                + ": " + exception.getMessage();
        }
    }

    /**
     * 按查询报文的四元键定位贸易信息；仅当报文未填票据行为流水号时，才退回该票据行为的首条登记。
     *
     * <p>实现要点：明确填写了流水号就必须精确命中，避免查询到其它票据行为的登记；
     * 背书查询按规范允许不填流水号，此时才使用首条有效登记作为兼容回退。
     */
    private TradeInfoRecord locateTradeInfo(
        ParsedXmlMessage request,
        BillRecord bill
    ) {
        String subrange = normalizeSubrange(request.getSubrange());
        String sequence = trim(request.getTradeBillBehaviorSeq());
        String behavior = trim(request.getTradeBillBehavior());
        TradeInfoRecord info = tradeInfoMapper.findActiveByBehaviorKey(
            bill.getPackageNo(),
            subrange,
            behavior,
            sequence == null ? ROOT_SEQUENCE : sequence
        );
        if (info == null && sequence == null) {
            info = tradeInfoMapper.findFirstActiveByPackageAndBehavior(
                bill.getPackageNo(),
                behavior
            );
        }
        return info;
    }

    /**
     * 校验查询报文的必填字段。
     */
    private void validateQuery(MessageRecord source, ParsedXmlMessage request) {
        ParticipantReference queryParty = request.getTradeQueryParty();
        if (queryParty != null
            && queryParty.getChannelCode() != null
            && !queryParty.getChannelCode().trim().isEmpty()
            && source.getSenderChannelCode() != null
            && !source.getSenderChannelCode().trim().isEmpty()
            && !queryParty.getChannelCode().trim().equals(source.getSenderChannelCode().trim())) {
            throw validation(
                "TRADE_INFO_QUERY_FORBIDDEN",
                "查询人所属渠道与报文发送渠道不一致"
            );
        }
        if (request.getPackageNo() == null
            || request.getPackageNo().trim().isEmpty()) {
            throw validation("TRADE_INFO_BILL_NOT_FOUND", "查询的票据包号不能为空");
        }
        String behavior = trim(request.getTradeBillBehavior());
        if (!BB01.equals(behavior) && !BB02.equals(behavior)) {
            throw validation(
                "TRADE_INFO_BEHAVIOR_INVALID",
                "票据行为必须为 BB01 出票或 BB02 背书"
            );
        }
        if (request.getSubrange() == null
            || request.getSubrange().trim().isEmpty()) {
            throw validation(
                "TRADE_INFO_SUBRANGE_MISMATCH",
                "查询的子票区间不能为空"
            );
        }
    }

    /**
     * 严格模式查询权限：登记人、贸易双方、出票行为的承兑人、该笔背书的双方，
     * 以及已贴现票据的贴现行（即最近一笔背书的被背书人）。
     */
    private void validatePermission(
        ParsedXmlMessage request,
        BillRecord bill,
        TradeInfoRecord info
    ) {
        ParticipantReference query = request.getTradeQueryParty();
        if (query == null) {
            throw validation(
                "TRADE_INFO_QUERY_FORBIDDEN",
                "查询方信息不能为空"
            );
        }
        if (matches(query, info.getRegistrantChannelCode(),
            info.getRegistrantIdentifier(), info.getRegistrantSocCode())
            || matches(query, info.getBuyerChannelCode(),
                info.getBuyerIdentifier(), info.getBuyerSocCode())
            || matches(query, info.getSellerChannelCode(),
                info.getSellerIdentifier(), info.getSellerSocCode())) {
            return;
        }
        if (BB01.equals(info.getBillBehavior())
            && matches(query, bill.getAcceptorChannelCode(),
                bill.getAcceptorParticipantIdentifier(), null)) {
            return;
        }
        if (BB02.equals(info.getBillBehavior())) {
            EndorsementRecord endorsement = findEndorsement(bill, info);
            if (endorsement != null
                && (matches(query, endorserChannel(endorsement),
                        endorsement.getEndorserParticipantIdentifier(), null)
                    || matches(query, endorsement.getEndorseeChannelCode(),
                        endorsement.getEndorseeParticipantIdentifier(), null))) {
                return;
            }
            int latest = businessMapper.countAcceptedEndorsements(
                bill.getPackageNo()
            );
            if (String.valueOf(latest).equals(info.getBillBehaviorSeq())
                && matches(query, bill.getCurrentHolderChannelCode(),
                    bill.getCurrentHolderParticipantIdentifier(), null)) {
                return;
            }
        }
        throw validation(
            "TRADE_INFO_QUERY_FORBIDDEN",
            "查询方不是登记人、贸易双方或该笔票据行为的当事人"
        );
    }

    private boolean matches(
        ParticipantReference query,
        String channelCode,
        String identifier,
        String socialCode
    ) {
        if (channelCode == null) {
            return false;
        }
        String queryIdentifier = query.getSocialCode() == null
            ? query.getIdentifier()
            : query.getSocialCode();
        if (eligibilityService.sameLegalEntity(
            query.getChannelCode(),
            queryIdentifier,
            channelCode,
            identifier
        )) {
            return true;
        }
        return socialCode != null
            && socialCode.equals(query.getSocialCode());
    }

    /**
     * 查询登记对应的已签收背书；历史背书没有流水号时按受理顺序回退。
     */
    private EndorsementRecord findEndorsement(
        BillRecord bill,
        TradeInfoRecord info
    ) {
        String sequence = info.getBillBehaviorSeq();
        if (bill == null || sequence == null) {
            return null;
        }
        EndorsementRecord matched =
            businessMapper.findAcceptedEndorsementBySequence(
                bill.getPackageNo(),
                sequence
            );
        if (matched != null) {
            return matched;
        }
        int index;
        try {
            index = Integer.parseInt(sequence) - 1;
        } catch (NumberFormatException exception) {
            return null;
        }
        List<EndorsementRecord> endorsements =
            businessMapper.findAcceptedEndorsements(bill.getPackageNo());
        if (index < 0 || index >= endorsements.size()) {
            return null;
        }
        return endorsements.get(index);
    }

    private String endorserChannel(EndorsementRecord endorsement) {
        if (endorsement == null
            || endorsement.getApplicationMessageInstanceId() == null) {
            return null;
        }
        MessageRecord application = messageMapper.findById(
            endorsement.getApplicationMessageInstanceId()
        );
        return application == null ? null : application.getSenderChannelCode();
    }

    private Map<Long, Integer> invoiceUsage(List<TradeInvoiceRecord> invoices) {
        Map<Long, Integer> usage = new LinkedHashMap<Long, Integer>();
        for (TradeInvoiceRecord invoice : invoices) {
            usage.put(
                invoice.getId(),
                tradeInfoMapper.countInvoiceUsage(
                    invoice.getInvoiceCode(),
                    invoice.getInvoiceNo()
                )
            );
        }
        return usage;
    }

    private BillRecord locateBill(ParsedXmlMessage request) {
        Long[] range = parseRange(trim(request.getSubrange()));
        BillRecord bill = null;
        if (range != null) {
            bill = businessMapper.findBillByPackageNoAndRange(
                request.getPackageNo(),
                range[0],
                range[1]
            );
        }
        if (bill == null) {
            bill = businessMapper.findBillByPackageNo(request.getPackageNo());
        }
        return bill;
    }

    private void recordResponse(
        MessageRecord source,
        ParsedXmlMessage request,
        String queryChannel,
        String messageId,
        String xml
    ) {
        TransportHeader header = headerFactory.outgoing(
            "CIM.033.001",
            messageId,
            properties.getExchangeChannelCode(),
            queryChannel,
            queryChannel,
            properties.getExchangeChannelCode(),
            "D"
        );
        MessageRecord response = messageRecorder.recordGenerated(
            "CIM.033.001",
            xml,
            header,
            source.getCorrelationId(),
            source.getId(),
            source.getId(),
            null,
            "EXCHANGE",
            logicalDirection(queryChannel),
            "GENERATED"
        );
        outboxService.enqueueToA(response, 2);
    }

    private String queryChannel(
        MessageRecord source,
        ParsedXmlMessage request
    ) {
        ParticipantReference query = request.getTradeQueryParty();
        if (query != null && query.getChannelCode() != null) {
            return query.getChannelCode();
        }
        return source.getSenderChannelCode() == null
            ? properties.getParticipantA().getChannelCode()
            : source.getSenderChannelCode();
    }

    private String logicalDirection(String channel) {
        if (properties.getParticipantA().getChannelCode().equals(channel)) {
            return "EX_TO_A";
        }
        return properties.isExternalCallbackChannel(channel)
            ? "EX_TO_EXT"
            : "EX_TO_B";
    }

    private static String normalizeSubrange(String value) {
        String trimmed = trim(value);
        if (trimmed == null || ROOT_SUBRANGE.equals(trimmed)) {
            return ROOT_SUBRANGE;
        }
        Long[] range = parseRange(trimmed);
        if (range == null) {
            return trimmed;
        }
        return String.format("%012d,%012d", range[0], range[1]);
    }

    private static Long[] parseRange(String subrange) {
        if (subrange == null || subrange.isEmpty() || "0".equals(subrange)) {
            return null;
        }
        String[] parts = subrange.split(",");
        if (parts.length != 2) {
            return null;
        }
        try {
            return new Long[] {
                Long.valueOf(parts[0].trim()),
                Long.valueOf(parts[1].trim())
            };
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private static String trim(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static BusinessValidationException validation(
        String code,
        String message
    ) {
        return new BusinessValidationException(code, message);
    }
}
