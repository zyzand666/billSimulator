package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.ApprovalTaskRecord;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BusinessCaseRecord;
import com.finance.billsim.domain.DayEndItemResult;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.RediscountApplyRecord;
import com.finance.billsim.domain.TradeAnonymousQuoteRecord;
import com.finance.billsim.domain.TradeBillRecord;
import com.finance.billsim.domain.TradeClickQuoteRecord;
import com.finance.billsim.domain.TradeDealRecord;
import com.finance.billsim.domain.TradeInquiryRecord;
import com.finance.billsim.domain.TradeQuoteRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.RediscountMapper;
import com.finance.billsim.persistence.mapper.SimulationMapper;
import com.finance.billsim.persistence.mapper.TradeFamilyMapper;
import com.finance.billsim.persistence.mapper.TradeMapper;
import com.finance.billsim.protocol.SimulatorXmlWriter;
import com.finance.billsim.protocol.TradeFamilyXmlWriter;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * 交易分册日终未成交报价/询价/匿名挂单/异常再贴现单自动清退与锁票释放服务。
 *
 * <p><b>职责契约：</b>在日终 `PENDING_BUSINESS_EXPIRY` 任务内清退当日未终结的对话报价、点击成交报价、
 * 匿名点击报价（含逾期未提票 DS03 成交单）、意向询价以及退回未处理的再贴现申请单，释放「处理中」票据并下发
 * CES.012（RefCmd=1 超时终止）、CES.032（OS02）与 CES.037（AQS04/DS05）状态通知。
 */
@Service
public class TradeDayEndExpiryService {
    private final TradeMapper tradeMapper;
    private final TradeFamilyMapper tradeFamilyMapper;
    private final RediscountMapper rediscountMapper;
    private final BusinessMapper businessMapper;
    private final MessageMapper messageMapper;
    private final SimulationMapper simulationMapper;
    private final TradeSupportService supportService;
    private final ApprovalOrchestrationService orchestrationService;
    private final SimulatorXmlWriter simulatorXmlWriter;
    private final TradeFamilyXmlWriter familyXmlWriter;
    private final MessageIdService messageIdService;
    private final TransportHeaderFactory headerFactory;
    private final MessageRecorder messageRecorder;
    private final OutboxService outboxService;
    private final SimulatorProperties properties;
    private final Clock clock;

    public TradeDayEndExpiryService(
        TradeMapper tradeMapper,
        TradeFamilyMapper tradeFamilyMapper,
        RediscountMapper rediscountMapper,
        BusinessMapper businessMapper,
        MessageMapper messageMapper,
        SimulationMapper simulationMapper,
        TradeSupportService supportService,
        ApprovalOrchestrationService orchestrationService,
        SimulatorXmlWriter simulatorXmlWriter,
        TradeFamilyXmlWriter familyXmlWriter,
        MessageIdService messageIdService,
        TransportHeaderFactory headerFactory,
        MessageRecorder messageRecorder,
        OutboxService outboxService,
        SimulatorProperties properties,
        Clock clock
    ) {
        this.tradeMapper = tradeMapper;
        this.tradeFamilyMapper = tradeFamilyMapper;
        this.rediscountMapper = rediscountMapper;
        this.businessMapper = businessMapper;
        this.messageMapper = messageMapper;
        this.simulationMapper = simulationMapper;
        this.supportService = supportService;
        this.orchestrationService = orchestrationService;
        this.simulatorXmlWriter = simulatorXmlWriter;
        this.familyXmlWriter = familyXmlWriter;
        this.messageIdService = messageIdService;
        this.headerFactory = headerFactory;
        this.messageRecorder = messageRecorder;
        this.outboxService = outboxService;
        this.properties = properties;
        this.clock = clock;
    }

    public DayEndItemResult expireDialogueQuote(String quoteId, LocalDate businessDate) {
        TradeQuoteRecord initial = tradeMapper.findQuoteByQuoteId(quoteId);
        if (initial == null
            || (!"SENT".equals(initial.getQuoteStatus())
                && !"RECEIVED".equals(initial.getQuoteStatus()))) {
            return DayEndItemResult.skipped(
                "TRADE_QUOTE_EXPIRY_SKIPPED",
                "对话报价 " + quoteId + " 已终结，无需清退"
            );
        }
        BusinessCaseRecord businessCase =
            businessMapper.findBusinessCaseByIdForUpdate(initial.getBusinessCaseId());
        TradeQuoteRecord quote = tradeMapper.findQuoteByQuoteId(quoteId);
        if (quote == null
            || (!"SENT".equals(quote.getQuoteStatus())
                && !"RECEIVED".equals(quote.getQuoteStatus()))) {
            return DayEndItemResult.skipped(
                "TRADE_QUOTE_EXPIRY_SKIPPED",
                "对话报价 " + quoteId + " 已终结，无需清退"
            );
        }
        releaseObjectBills("DIALOGUE_QUOTE", quote.getId(), businessCase, "TRADE_QUOTE_EXPIRED");
        tradeMapper.updateQuoteTerminated(quote.getId(), "EXPIRED", null);
        closeApprovalTask(businessCase);
        if (businessCase != null) {
            orchestrationService.updateBusinessCase(businessCase, "EXPIRED", "TRADE_QUOTE_EXPIRED");
        }
        MessageRecord app = messageMapper.findById(quote.getApplicationMessageInstanceId());
        emitCes012Timeout(app, quote);
        return DayEndItemResult.succeeded(
            "PENDING_BUSINESS_EXPIRED",
            "对话报价 " + quoteId + " 已日终超时清退（RefCmd=1）",
            null
        );
    }

    public DayEndItemResult expireClickQuote(String quoteId, LocalDate businessDate) {
        TradeClickQuoteRecord initial = tradeFamilyMapper.findClickQuoteByQuoteId(quoteId);
        if (initial == null
            || (!"SENT".equals(initial.getQuoteStatus())
                && !"RECEIVED".equals(initial.getQuoteStatus())
                && !"PARTIALLY_FILLED".equals(initial.getQuoteStatus()))) {
            return DayEndItemResult.skipped(
                "TRADE_CLICK_EXPIRY_SKIPPED",
                "点击成交报价 " + quoteId + " 已终结，无需清退"
            );
        }
        BusinessCaseRecord businessCase =
            businessMapper.findBusinessCaseByIdForUpdate(initial.getBusinessCaseId());
        TradeClickQuoteRecord quote = tradeFamilyMapper.findClickQuoteByQuoteId(quoteId);
        releaseObjectBills("CLICK_QUOTE", quote.getId(), businessCase, "TRADE_CLICK_EXPIRED");
        quote.setQuoteStatus("EXPIRED");
        tradeFamilyMapper.updateClickQuote(quote);
        closeApprovalTask(businessCase);
        if (businessCase != null) {
            orchestrationService.updateBusinessCase(businessCase, "EXPIRED", "TRADE_CLICK_EXPIRED");
        }
        MessageRecord app = messageMapper.findById(quote.getApplicationMessageInstanceId());
        emitCes032Expired(app, quote);
        return DayEndItemResult.succeeded(
            "PENDING_BUSINESS_EXPIRED",
            "点击成交报价 " + quoteId + " 已日终失效并释放未成交票据",
            null
        );
    }

    public DayEndItemResult expireAnonymousQuote(String quoteId, LocalDate businessDate) {
        TradeAnonymousQuoteRecord initial = tradeFamilyMapper.findAnonymousQuoteByQuoteId(quoteId);
        if (initial == null
            || (!"SENT".equals(initial.getQuoteStatus())
                && !"MATCHED".equals(initial.getQuoteStatus()))) {
            return DayEndItemResult.skipped(
                "TRADE_ANON_EXPIRY_SKIPPED",
                "匿名点击报价 " + quoteId + " 已终结，无需清退"
            );
        }
        BusinessCaseRecord businessCase =
            businessMapper.findBusinessCaseByIdForUpdate(initial.getBusinessCaseId());
        TradeAnonymousQuoteRecord quote = tradeFamilyMapper.findAnonymousQuoteByQuoteId(quoteId);
        boolean wasMatched = "MATCHED".equals(quote.getQuoteStatus());
        quote.setQuoteStatus("EXPIRED");
        if (wasMatched) {
            quote.setDealStatus("DS05");
            if (quote.getDealId() != null) {
                TradeDealRecord deal = tradeFamilyMapper.findDealByDealId(quote.getDealId());
                if (deal != null && "DS03".equals(deal.getDealStatus())) {
                    tradeFamilyMapper.updateDealClearing(
                        deal.getId(),
                        "EXPIRED",
                        "DS05",
                        "日终超时未提票",
                        deal.getResponseMessageInstanceId()
                    );
                }
            }
        }
        tradeFamilyMapper.updateAnonymousQuote(quote);
        if (wasMatched && quote.getDealId() != null) {
            for (TradeAnonymousQuoteRecord peer : tradeFamilyMapper.findAnonymousQuotesByDealId(quote.getDealId())) {
                if (!peer.getId().equals(quote.getId())
                    && ("SENT".equals(peer.getQuoteStatus()) || "MATCHED".equals(peer.getQuoteStatus()))) {
                    peer.setQuoteStatus("EXPIRED");
                    peer.setDealStatus("DS05");
                    tradeFamilyMapper.updateAnonymousQuote(peer);
                    if (peer.getBusinessCaseId() != null) {
                        BusinessCaseRecord peerCase = businessMapper.findBusinessCaseById(peer.getBusinessCaseId());
                        closeApprovalTask(peerCase);
                        if (peerCase != null) {
                            orchestrationService.updateBusinessCase(peerCase, "EXPIRED", "TRADE_ANON_EXPIRED");
                        }
                    }
                }
            }
        }
        closeApprovalTask(businessCase);
        if (businessCase != null) {
            orchestrationService.updateBusinessCase(businessCase, "EXPIRED", "TRADE_ANON_EXPIRED");
        }
        MessageRecord app = messageMapper.findById(quote.getApplicationMessageInstanceId());
        emitCes037Expired(app, quote, wasMatched ? null : "AQS04", wasMatched ? "DS05" : null);
        return DayEndItemResult.succeeded(
            "PENDING_BUSINESS_EXPIRED",
            "匿名点击报价 " + quoteId + (wasMatched ? "（待提票超时 DS05）" : "") + " 已日终清退",
            null
        );
    }

    public DayEndItemResult expireInquiry(String reqId, LocalDate businessDate) {
        TradeInquiryRecord inquiry = tradeFamilyMapper.findInquiryByReqId(reqId);
        if (inquiry == null
            || (!"SENT".equals(inquiry.getInquiryStatus())
                && !"MODIFIED".equals(inquiry.getInquiryStatus()))) {
            return DayEndItemResult.skipped(
                "TRADE_INQUIRY_EXPIRY_SKIPPED",
                "意向询价 " + reqId + " 已终结，无需清退"
            );
        }
        BusinessCaseRecord businessCase = inquiry.getBusinessCaseId() == null
            ? null : businessMapper.findBusinessCaseByIdForUpdate(inquiry.getBusinessCaseId());
        inquiry.setInquiryStatus("EXPIRED");
        tradeFamilyMapper.updateInquiry(inquiry);
        if (businessCase != null) {
            orchestrationService.updateBusinessCase(businessCase, "EXPIRED", "TRADE_INQUIRY_EXPIRED");
        }
        return DayEndItemResult.succeeded(
            "PENDING_BUSINESS_EXPIRED",
            "意向询价 " + reqId + " 已日终失效",
            null
        );
    }

    public DayEndItemResult expireRediscountApply(String applyId, LocalDate businessDate) {
        RediscountApplyRecord initial = rediscountMapper.findApplyByApplyId(applyId);
        if (initial == null
            || (!"ABNORMAL".equals(initial.getApplyStatus())
                && !"RETURNED".equals(initial.getApplyStatus()))) {
            return DayEndItemResult.skipped(
                "REDISCOUNT_EXPIRY_SKIPPED",
                "再贴现申请单 " + applyId + " 状态无需日终清退"
            );
        }
        BusinessCaseRecord businessCase =
            businessMapper.findBusinessCaseByIdForUpdate(initial.getBusinessCaseId());
        RediscountApplyRecord apply = rediscountMapper.findApplyByApplyId(applyId);
        releaseObjectBills("REDISCOUNT_APPLY", apply.getId(), businessCase, "REDISCOUNT_EXPIRED");
        apply.setApplyStatus("EXPIRED");
        rediscountMapper.updateApply(apply);
        closeApprovalTask(businessCase);
        if (businessCase != null) {
            orchestrationService.updateBusinessCase(businessCase, "EXPIRED", "REDISCOUNT_EXPIRED");
        }
        return DayEndItemResult.succeeded(
            "PENDING_BUSINESS_EXPIRED",
            "再贴现申请单 " + applyId + " 已日终清退并释放标的票据",
            null
        );
    }

    private void releaseObjectBills(
        String objectType,
        Long objectId,
        BusinessCaseRecord businessCase,
        String eventType
    ) {
        List<TradeBillRecord> tradeBills = tradeFamilyMapper.findTradeBills(objectType, objectId);
        for (TradeBillRecord tb : tradeBills) {
            if ("FILLED".equals(tb.getInstrumentStatus()) || "RELEASED".equals(tb.getInstrumentStatus())) {
                continue;
            }
            BillRecord bill = supportService.lockBill(
                businessMapper,
                tb.getPackageNo(),
                tb.getSubrange()
            );
            if (bill != null && "处理中".equals(bill.getCirculationFlag())) {
                orchestrationService.transitionBill(
                    null,
                    bill,
                    businessCase,
                    bill.getBillStatus(),
                    "可流通",
                    bill.getTransferabilityMark(),
                    bill.getCurrentHolderParticipantCode(),
                    bill.getCurrentHolderParticipantIdentifier(),
                    bill.getCurrentHolderChannelCode(),
                    eventType,
                    "day-end-expiry"
                );
            }
            tradeFamilyMapper.updateTradeBillStatus(tb.getId(), "RELEASED");
        }
    }

    private void closeApprovalTask(BusinessCaseRecord businessCase) {
        if (businessCase == null) {
            return;
        }
        ApprovalTaskRecord task = simulationMapper.findApprovalTaskByBusinessCase(businessCase.getId());
        if (task != null && ("PENDING".equals(task.getActionStatus())
            || "SCHEDULED".equals(task.getActionStatus())
            || "WAITING_RESPONSE".equals(task.getActionStatus()))) {
            simulationMapper.completeApprovalTask(task.getId(), "EXPIRED", "日终超时清退");
        }
    }

    private void emitCes012Timeout(MessageRecord app, TradeQuoteRecord quote) {
        Set<String> channels = new LinkedHashSet<String>();
        addChannel(channels, quote.getSellerBranch());
        addChannel(channels, quote.getBuyerBranch());
        String corrId = app == null ? quote.getQuoteId() : app.getCorrelationId();
        Long rootId = app == null ? null : (app.getRootMessageId() == null ? app.getId() : app.getRootMessageId());
        Long parentId = app == null ? null : app.getId();
        for (String channel : channels) {
            String messageId = messageIdService.nextExchangeMessageId();
            boolean internal = properties.isInternalSimulatedTarget(channel);
            MessageRecord notice = messageRecorder.recordGenerated(
                "CES.012.002",
                simulatorXmlWriter.ces012(messageId, LocalDateTime.now(clock), quote, "1"),
                headerFactory.outgoing(
                    "CES.012.002",
                    messageId,
                    properties.getExchangeChannelCode(),
                    channel,
                    properties.getExchangeChannelCode(),
                    channel,
                    "D"
                ),
                corrId,
                rootId,
                parentId,
                quote.getBusinessCaseId(),
                "EXCHANGE",
                supportService.logicalDirectionTo(channel),
                internal ? "COMPLETED" : "GENERATED"
            );
            if (!internal) {
                outboxService.enqueueToA(notice, 5);
            }
        }
    }

    private void emitCes032Expired(MessageRecord app, TradeClickQuoteRecord quote) {
        Set<String> channels = new LinkedHashSet<String>();
        addChannel(channels, quote.getInitiatorBranch());
        String corrId = app == null ? quote.getQuoteId() : app.getCorrelationId();
        Long rootId = app == null ? null : (app.getRootMessageId() == null ? app.getId() : app.getRootMessageId());
        Long parentId = app == null ? null : app.getId();
        for (String channel : channels) {
            String messageId = messageIdService.nextExchangeMessageId();
            boolean internal = properties.isInternalSimulatedTarget(channel);
            MessageRecord notice = messageRecorder.recordGenerated(
                "CES.032.002",
                familyXmlWriter.clickStatus(messageId, LocalDateTime.now(clock), quote, "OS02"),
                headerFactory.outgoing(
                    "CES.032.002",
                    messageId,
                    properties.getExchangeChannelCode(),
                    channel,
                    properties.getExchangeChannelCode(),
                    channel,
                    "D"
                ),
                corrId,
                rootId,
                parentId,
                quote.getBusinessCaseId(),
                "EXCHANGE",
                supportService.logicalDirectionTo(channel),
                internal ? "COMPLETED" : "GENERATED"
            );
            if (!internal) {
                outboxService.enqueueToA(notice, 5);
            }
        }
    }

    private void emitCes037Expired(
        MessageRecord app,
        TradeAnonymousQuoteRecord quote,
        String quoteStatus,
        String dealStatus
    ) {
        Set<String> channels = new LinkedHashSet<String>();
        addChannel(channels, quote.getInitiatorBranch());
        addChannel(channels, quote.getMatchedBranch());
        String corrId = app == null ? quote.getQuoteId() : app.getCorrelationId();
        Long rootId = app == null ? null : (app.getRootMessageId() == null ? app.getId() : app.getRootMessageId());
        Long parentId = app == null ? null : app.getId();
        for (String channel : channels) {
            String messageId = messageIdService.nextExchangeMessageId();
            boolean internal = properties.isInternalSimulatedTarget(channel);
            MessageRecord notice = messageRecorder.recordGenerated(
                "CES.037.002",
                familyXmlWriter.anonymousStatus(
                    messageId, LocalDateTime.now(clock), quote, quoteStatus, dealStatus
                ),
                headerFactory.outgoing(
                    "CES.037.002",
                    messageId,
                    properties.getExchangeChannelCode(),
                    channel,
                    properties.getExchangeChannelCode(),
                    channel,
                    "D"
                ),
                corrId,
                rootId,
                parentId,
                quote.getBusinessCaseId(),
                "EXCHANGE",
                supportService.logicalDirectionTo(channel),
                internal ? "COMPLETED" : "GENERATED"
            );
            if (!internal) {
                outboxService.enqueueToA(notice, 5);
            }
        }
    }

    private void addChannel(Set<String> channels, String branchCode) {
        if (branchCode == null || branchCode.trim().isEmpty()) {
            return;
        }
        String ch = supportService.channelForParticipant(branchCode);
        if (ch != null && !ch.trim().isEmpty()) {
            channels.add(ch.trim());
        }
    }
}
