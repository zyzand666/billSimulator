package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.ApprovalTaskRecord;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BusinessCaseRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.TradeQuoteRecord;
import com.finance.billsim.domain.TradeBillRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.SimulationMapper;
import com.finance.billsim.persistence.mapper.TradeMapper;
import com.finance.billsim.persistence.mapper.TradeFamilyMapper;
import com.finance.billsim.protocol.ParsedXmlMessage;
import com.finance.billsim.protocol.SimulatorXmlWriter;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 转贴现对话报价成交、终止及权属处理。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `messageMapper`、`businessMapper`、`tradeMapper`、`tradeFamilyMapper`、`simulationMapper`、`tradeIdService`、`messageRecorder`、`messageIdService`；主要入口包括 `TradeQuoteResponseService`、`supports`、`handle`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class TradeQuoteResponseService implements MessageHandler {
    private final MessageMapper messageMapper;
    private final BusinessMapper businessMapper;
    private final TradeMapper tradeMapper;
    private final TradeFamilyMapper tradeFamilyMapper;
    private final SimulationMapper simulationMapper;
    private final TradeIdService tradeIdService;
    private final MessageRecorder messageRecorder;
    private final MessageIdService messageIdService;
    private final TransportHeaderFactory headerFactory;
    private final SimulatorXmlWriter xmlWriter;
    private final OutboxService outboxService;
    private final ApprovalOrchestrationService orchestrationService;
    private final TradeSupportService tradeSupportService;
    private final TradeSettlementSupportService tradeSettlementSupportService;
    private final SimulatorProperties properties;
    private final Clock clock;

    public TradeQuoteResponseService(
        MessageMapper messageMapper,
        BusinessMapper businessMapper,
        TradeMapper tradeMapper,
        TradeFamilyMapper tradeFamilyMapper,
        SimulationMapper simulationMapper,
        TradeIdService tradeIdService,
        MessageRecorder messageRecorder,
        MessageIdService messageIdService,
        TransportHeaderFactory headerFactory,
        SimulatorXmlWriter xmlWriter,
        OutboxService outboxService,
        ApprovalOrchestrationService orchestrationService,
        TradeSupportService tradeSupportService,
        TradeSettlementSupportService tradeSettlementSupportService,
        SimulatorProperties properties,
        Clock clock
    ) {
        this.messageMapper = messageMapper;
        this.businessMapper = businessMapper;
        this.tradeMapper = tradeMapper;
        this.tradeFamilyMapper = tradeFamilyMapper;
        this.simulationMapper = simulationMapper;
        this.tradeIdService = tradeIdService;
        this.messageRecorder = messageRecorder;
        this.messageIdService = messageIdService;
        this.headerFactory = headerFactory;
        this.xmlWriter = xmlWriter;
        this.outboxService = outboxService;
        this.orchestrationService = orchestrationService;
        this.tradeSupportService = tradeSupportService;
        this.tradeSettlementSupportService = tradeSettlementSupportService;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * 判断当前处理器是否负责指定的 CPES 报文编号。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param messageCode CPES 报文编号。
     *
     * @return 条件成立或目标命中时返回 `true`，否则返回 `false`。
     */
    @Override
    public boolean supports(String messageCode) {
        return "CES.011.002".equals(messageCode);
    }

    /**
     * 处理交易报价应答报文：完成处理器特有的业务校验、状态/关系持久化，并协调确认、转发、详情或最终应答；公共协议边界已由入站入口完成。
     *
     * <p>实现要点：检查关键分支；约束不满足时直接抛出带错误码的异常；使用行锁或锁定查询取得当前业务记录，为并发状态变更建立一致性基础；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突；保存报文实例、父子关系或业务案例关联，形成可追踪证据。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param originalMessageCode 当前处理的原报文编号。
     *
     * @return 返回处理结果说明。
     */
    @Override
    @Transactional
    public String handle(
        MessageRecord source,
        ParsedXmlMessage request,
        String originalMessageCode
    ) {
        try {
            return processResponse(source, request);
        } catch (BusinessValidationException exception) {
            tradeSupportService.fail(
                source,
                request,
                request.getQuoteId(),
                request.getTradeBusinessType(),
                exception.getCode(),
                exception.getMessage()
            );
            return "rejected: " + exception.getMessage();
        }
    }

    private String processResponse(MessageRecord source, ParsedXmlMessage request) {
        TradeQuoteRecord initialQuote = resolveQuote(request);
        if (initialQuote == null) {
            throw new BusinessValidationException(
                "TRADE_QUOTE_NOT_FOUND",
                "原对话报价不存在"
            );
        }
        // 先锁业务案例再复核报价状态，防止并发同意/拒绝/修改造成状态覆盖。
        BusinessCaseRecord businessCase =
            businessMapper.findBusinessCaseByIdForUpdate(initialQuote.getBusinessCaseId());
        TradeQuoteRecord quote = tradeMapper.findQuoteByQuoteId(initialQuote.getQuoteId());
        MessageRecord application = quote == null
            ? null
            : messageMapper.findById(quote.getApplicationMessageInstanceId());
        if (businessCase == null || quote == null || application == null
            || (!"APPLICATION_ACCEPTED".equals(businessCase.getBusinessStatus())
                && !"QUOTE_SENT".equals(businessCase.getBusinessStatus())
                && !"ACCEPTANCE_PENDING".equals(businessCase.getBusinessStatus()))
            || (!"SENT".equals(quote.getQuoteStatus())
                && !"RECEIVED".equals(quote.getQuoteStatus()))) {
            throw new BusinessValidationException(
                "TRADE_QUOTE_STATE_INVALID",
                "对话报价不处于可应答状态"
            );
        }
        if (request.getQuoteId() != null && !request.getQuoteId().isEmpty()
            && !quote.getQuoteId().equals(request.getQuoteId())) {
            throw new BusinessValidationException(
                "TRADE_QUOTE_ID_MISMATCH",
                "应答报文报价单编号与原报价不一致"
            );
        }
        if (request.getTradeBusinessType() != null && !request.getTradeBusinessType().isEmpty()
            && !quote.getBusinessType().equals(request.getTradeBusinessType())) {
            throw new BusinessValidationException(
                "TRADE_BUSINESS_TYPE_MISMATCH",
                "应答报文业务类型与原报价不一致"
            );
        }
        if (!"0".equals(request.getResponseCommand())
            && !"1".equals(request.getResponseCommand())) {
            throw new BusinessValidationException(
                "TRADE_RESPONSE_COMMAND_INVALID",
                "对话报价应答标识必须为 0（成交）或 1（终止）"
            );
        }
        String lastSender = quote.getLastSenderBranch() != null
            ? quote.getLastSenderBranch()
            : quote.getSellerBranch();
        String expectedResponder = quote.getSellerBranch().equals(lastSender)
            ? quote.getBuyerBranch()
            : quote.getSellerBranch();
        if (request.getResponseBranch() != null
            && !expectedResponder.equals(request.getResponseBranch())) {
            throw new BusinessValidationException(
                "TRADE_RESPONDER_UNAUTHORIZED",
                "应答机构必须为当前待应答对手方：" + expectedResponder
            );
        }
        List<TradeBillRecord> tradeBills = new java.util.ArrayList<TradeBillRecord>(
            tradeFamilyMapper.findTradeBills("DIALOGUE_QUOTE", quote.getId())
        );
        tradeBills.sort((left, right) -> {
            String leftNo = (left.getPackageNo() == null ? "" : left.getPackageNo())
                + "|" + (left.getSubrange() == null ? "" : left.getSubrange());
            String rightNo = (right.getPackageNo() == null ? "" : right.getPackageNo())
                + "|" + (right.getSubrange() == null ? "" : right.getSubrange());
            return leftNo.compareTo(rightNo);
        });
        if (tradeBills.isEmpty()) {
            throw new BusinessValidationException(
                "TRADE_BILLS_MISSING",
                "对话报价缺少票据清单"
            );
        }
        Long rootMessageId = application.getRootMessageId() == null
            ? application.getId()
            : application.getRootMessageId();
        messageMapper.associateConversation(
            source.getId(),
            application.getCorrelationId(),
            rootMessageId,
            businessCase.getId()
        );
        source.setCorrelationId(application.getCorrelationId());
        source.setRootMessageId(rootMessageId);
        source.setBusinessCaseId(businessCase.getId());

        // 票交所 RecCode 码表：0=成交，1=终止。
        boolean accepted = "0".equals(request.getResponseCommand());
        String businessType = quote.getBusinessType() == null ? "BT01" : quote.getBusinessType();
        String dealId = null;
        String resultCode;
        java.util.List<BillRecord> settledBills = new java.util.ArrayList<BillRecord>();
        if (accepted) {
            dealId = tradeIdService.nextDealId();
            boolean isPledgeRepo = "BT02".equals(businessType);
            boolean isBuyoutRepo = "BT03".equals(businessType);
            String eventCode = isPledgeRepo
                ? "TRADE_REPO_PLEDGE_ACCEPTED"
                : (isBuyoutRepo ? "TRADE_REPO_BUYOUT_ACCEPTED" : "TRADE_QUOTE_ACCEPTED");
            // 先全量锁定并复检标的票据状态与风险标志，避免多票场景发生部分过户提交。
            java.util.List<BillRecord> lockedBills = new java.util.ArrayList<BillRecord>();
            java.time.LocalDate minMaturityAfter = (isPledgeRepo || isBuyoutRepo)
                ? quote.getSecondSettlementDate()
                : quote.getSettlementDate();
            for (TradeBillRecord tradeBill : tradeBills) {
                BillRecord bill = tradeSupportService.lockBill(
                    businessMapper,
                    tradeBill.getPackageNo(),
                    tradeBill.getSubrange()
                );
                if (bill == null) {
                    throw new BusinessValidationException(
                        "BILL_NOT_FOUND",
                        "票据包不存在：" + tradeBill.getPackageNo()
                    );
                }
                if (!"处理中".equals(bill.getCirculationFlag())) {
                    throw new BusinessValidationException(
                        "BILL_STATE_INVALID",
                        "对话报价成交复核失败，票据已非处理中状态：" + bill.getPackageNo()
                    );
                }
                tradeSupportService.validateTradableBill(
                    bill,
                    quote.getBillType(),
                    minMaturityAfter,
                    true,
                    tradeBill.getSubrange(),
                    tradeBill.getFaceAmount()
                );
                lockedBills.add(bill);
            }
            for (int i = 0; i < tradeBills.size(); i++) {
                TradeBillRecord tradeBill = tradeBills.get(i);
                BillRecord bill = lockedBills.get(i);
                if (isPledgeRepo) {
                    // 附录6：质押式回购成交后票据状态为已收票/已质押，持票人仍为正回购方。
                    orchestrationService.transitionBill(
                        source,
                        bill,
                        businessCase,
                        "已收票",
                        "已质押",
                        bill.getTransferabilityMark(),
                        bill.getCurrentHolderParticipantCode(),
                        bill.getCurrentHolderParticipantIdentifier(),
                        bill.getCurrentHolderChannelCode(),
                        eventCode,
                        "trade-counterparty"
                    );
                } else {
                    // 附录6：买断式回购首期成交后流转标志为待赎回，转贴现为可流通。
                    String nextCirculation = isBuyoutRepo ? "待赎回" : "可流通";
                    orchestrationService.transitionBill(
                        source,
                        bill,
                        businessCase,
                        "已收票",
                        nextCirculation,
                        bill.getTransferabilityMark(),
                        quote.getBuyerBranch(),
                        quote.getBuyerBranch(),
                        branchChannel(quote.getBuyerBranch()),
                        eventCode,
                        "trade-counterparty"
                    );
                }
                settledBills.add(businessMapper.findBillById(bill.getId()));
                tradeFamilyMapper.updateTradeBillStatus(tradeBill.getId(), "FILLED");
            }
            tradeMapper.updateQuoteAccepted(quote.getId(), source.getId(), dealId);
            com.finance.billsim.domain.TradeDealRecord deal =
                new com.finance.billsim.domain.TradeDealRecord();
            deal.setBusinessCaseId(businessCase.getId());
            deal.setTradeObjectType("DIALOGUE_QUOTE");
            deal.setTradeObjectId(quote.getId());
            deal.setDealId(dealId);
            deal.setTradeType("TT01");
            deal.setBusinessType(businessType);
            deal.setSellerBranch(quote.getSellerBranch());
            deal.setBuyerBranch(quote.getBuyerBranch());
            deal.setSellerUser(quote.getSellerUser());
            deal.setBuyerUser(quote.getBuyerUser());
            deal.setDealAmount(isPledgeRepo && quote.getBuyAmount() != null
                ? quote.getBuyAmount() : quote.getSumAmount());
            deal.setSettlementAmount(quote.getSettlementAmount());
            deal.setSecondSettlementAmount(quote.getSecondSettlementAmount());
            deal.setFirstSettlementDate(quote.getSettlementDate());
            deal.setSecondSettlementDate(quote.getSecondSettlementDate());
            deal.setTradeRate(quote.getTradeRate());
            deal.setSecondTradeRate(quote.getSecondTradeRate());
            deal.setSettlementMode(quote.getSettlementMode());
            deal.setClearType(quote.getClearType());
            deal.setSecondPayInterest(quote.getSecondPayInterest());
            deal.setClearingStatus("COMPLETED");
            deal.setDealStatus("COMPLETED");
            deal.setResponseMessageInstanceId(source.getId());
            tradeFamilyMapper.insertDeal(deal);
            businessCase.setBusinessStatus("COMPLETED");
            resultCode = eventCode;
            orchestrationService.updateBusinessCase(
                businessCase,
                "COMPLETED",
                eventCode
            );
        } else {
            for (TradeBillRecord tradeBill : tradeBills) {
                BillRecord bill = tradeSupportService.lockBill(
                    businessMapper,
                    tradeBill.getPackageNo(),
                    tradeBill.getSubrange()
                );
                if (bill != null) {
                    orchestrationService.transitionBill(
                        source,
                        bill,
                        businessCase,
                        "已收票",
                        "可流通",
                        bill.getTransferabilityMark(),
                        bill.getCurrentHolderParticipantCode(),
                        bill.getCurrentHolderParticipantIdentifier(),
                        bill.getCurrentHolderChannelCode(),
                        "TRADE_QUOTE_TERMINATED",
                        "trade-counterparty"
                    );
                }
                tradeFamilyMapper.updateTradeBillStatus(tradeBill.getId(), "RELEASED");
            }
            tradeMapper.updateQuoteTerminated(quote.getId(), "TERMINATED", source.getId());
            resultCode = "TRADE_QUOTE_TERMINATED";
            orchestrationService.updateBusinessCase(
                businessCase,
                "REJECTED",
                "TRADE_QUOTE_TERMINATED"
            );
        }

        messageMapper.markProcessed(
            application.getId(),
            accepted ? "COMPLETED" : "REJECTED",
            resultCode,
            accepted ? properties.getSuccessCode() : properties.getRejectCode(),
            businessCase.getId()
        );
        messageMapper.markProcessed(
            source.getId(),
            accepted ? "COMPLETED" : "REJECTED",
            resultCode,
            accepted ? properties.getSuccessCode() : properties.getRejectCode(),
            businessCase.getId()
        );
        ApprovalTaskRecord task =
            simulationMapper.findApprovalTaskByBusinessCase(businessCase.getId());
        if (task != null) {
            simulationMapper.completeApprovalTask(
                task.getId(),
                accepted ? "COMPLETED" : "REJECTED",
                null
            );
        }
        generateCounterpartyConfirmation(source, application, quote, expectedResponder);
        if (accepted) {
            generateDealNotices(application, quote, dealId, tradeBills);
            String stlType = "BT02".equals(businessType)
                ? "RE1021" : ("BT03".equals(businessType) ? "RE1031" : "RE1011");
            String deliveryOrderNo = tradeSettlementSupportService.emitTradeCas001(
                source,
                application.getCorrelationId(),
                businessCase.getId(),
                dealId,
                stlType,
                quote.getSettlementMode(),
                quote.getClearType(),
                quote.getSettlementAmount(),
                quote.getPayInterest(),
                settledBills,
                quote.getSellerBranch(),
                quote.getBuyerBranch(),
                true,
                null
            );
            if (!"BT02".equals(businessType)) {
                tradeSettlementSupportService.emitCim025ForBills(
                    source,
                    null,
                    null,
                    deliveryOrderNo,
                    application.getCorrelationId(),
                    businessCase.getId(),
                    quote.getBuyerBranch(),
                    settledBills
                );
            }
        } else {
            generateTerminationNotices(application, quote);
        }
        return accepted ? "transfer discount deal completed" : "transfer discount quote terminated";
    }

    private TradeQuoteRecord resolveQuote(ParsedXmlMessage request) {
        String origMsgId = request.getOriginalMessageId();
        if (origMsgId != null && !origMsgId.isEmpty()) {
            TradeQuoteRecord byForward = tradeMapper.findQuoteByForwardMessageId(origMsgId);
            if (byForward != null) {
                return byForward;
            }
            MessageRecord originalMsg = messageMapper.findByMessageId(origMsgId);
            if (originalMsg != null) {
                TradeQuoteRecord byApp =
                    tradeMapper.findQuoteByApplicationMessageId(originalMsg.getId());
                if (byApp != null) {
                    return byApp;
                }
            }
            if (request.getQuoteId() != null && !request.getQuoteId().isEmpty()) {
                TradeQuoteRecord byQuoteId = tradeMapper.findQuoteByQuoteId(request.getQuoteId());
                if (byQuoteId != null
                    && (origMsgId.equals(byQuoteId.getForwardMessageId())
                        || origMsgId.equals(byQuoteId.getQuoteMessageId()))) {
                    return byQuoteId;
                }
            }
            return null;
        }
        if (request.getQuoteId() != null && !request.getQuoteId().isEmpty()) {
            return tradeMapper.findQuoteByQuoteId(request.getQuoteId());
        }
        return null;
    }

    private void generateCounterpartyConfirmation(
        MessageRecord response,
        MessageRecord application,
        TradeQuoteRecord quote,
        String responderBranch
    ) {
        String messageId = messageIdService.nextExchangeMessageId();
        String targetChannel = branchChannel(responderBranch);
        boolean callback = properties.isExternalCallbackChannel(targetChannel);
        MessageRecord confirmation = messageRecorder.recordGenerated(
            "CES.010.002",
            xmlWriter.ces010(
                messageId,
                LocalDateTime.now(clock),
                response.getMessageId(),
                response.getMessageCreatedAt(),
                properties.getSuccessCode(),
                "对话报价应答已接收",
                quote.getQuoteId(),
                quote.getBusinessType() == null ? "BT01" : quote.getBusinessType()
            ),
            headerFactory.outgoing(
                "CES.010.002",
                messageId,
                properties.getExchangeChannelCode(),
                targetChannel,
                targetChannel,
                properties.getExchangeChannelCode(),
                "D"
            ),
            application.getCorrelationId(),
            application.getId(),
            response.getId(),
            resolveCaseId(application, quote),
            "EXCHANGE",
            tradeSupportService.logicalDirectionTo(targetChannel),
            callback ? "GENERATED" : "COMPLETED"
        );
        if (callback) {
            outboxService.enqueueToA(confirmation, 4);
        }
    }

    private void generateDealNotices(
        MessageRecord application,
        TradeQuoteRecord quote,
        String dealId,
        List<TradeBillRecord> tradeBills
    ) {
        sendDealNoticeToParty(application, quote, dealId, tradeBills, false);
        if (!quote.getSellerBranch().equals(quote.getBuyerBranch())) {
            sendDealNoticeToParty(application, quote, dealId, tradeBills, true);
        }
    }

    private void sendDealNoticeToParty(
        MessageRecord application,
        TradeQuoteRecord quote,
        String dealId,
        List<TradeBillRecord> tradeBills,
        boolean receiverIsBuyer
    ) {
        String messageId = messageIdService.nextExchangeMessageId();
        String businessType = quote.getBusinessType() == null ? "BT01" : quote.getBusinessType();
        String noticeCode;
        String noticeXml;
        if ("BT02".equals(businessType)) {
            noticeCode = "CES.006.002";
            noticeXml = xmlWriter.ces006(
                messageId,
                LocalDateTime.now(clock),
                quote,
                dealId,
                tradeBills,
                receiverIsBuyer,
                "TT01"
            );
        } else if ("BT03".equals(businessType)) {
            noticeCode = "CES.009.002";
            noticeXml = xmlWriter.ces009(
                messageId,
                LocalDateTime.now(clock),
                quote,
                dealId,
                tradeBills,
                receiverIsBuyer
            );
        } else {
            noticeCode = "CES.003.002";
            noticeXml = xmlWriter.ces003(
                messageId,
                LocalDateTime.now(clock),
                quote,
                dealId,
                tradeBills,
                receiverIsBuyer
            );
        }
        String targetBranch = receiverIsBuyer ? quote.getBuyerBranch() : quote.getSellerBranch();
        String targetChannel = branchChannel(targetBranch);
        boolean internal = properties.isInternalSimulatedTarget(targetChannel);
        MessageRecord notice = messageRecorder.recordGenerated(
            noticeCode,
            noticeXml,
            headerFactory.outgoing(
                noticeCode,
                messageId,
                properties.getExchangeChannelCode(),
                targetChannel,
                properties.getExchangeChannelCode(),
                targetChannel,
                "D"
            ),
            application.getCorrelationId(),
            application.getId(),
            application.getId(),
            resolveCaseId(application, quote),
            "EXCHANGE",
            tradeSupportService.logicalDirectionTo(targetChannel),
            internal ? "COMPLETED" : "GENERATED"
        );
        if (!internal) {
            outboxService.enqueueToA(notice, 5);
        }
    }

    private void generateTerminationNotices(
        MessageRecord application,
        TradeQuoteRecord quote
    ) {
        sendTerminationNoticeToParty(application, quote, quote.getSellerBranch());
        if (!quote.getSellerBranch().equals(quote.getBuyerBranch())) {
            sendTerminationNoticeToParty(application, quote, quote.getBuyerBranch());
        }
    }

    private void sendTerminationNoticeToParty(
        MessageRecord application,
        TradeQuoteRecord quote,
        String targetBranch
    ) {
        String messageId = messageIdService.nextExchangeMessageId();
        String targetChannel = branchChannel(targetBranch);
        boolean internal = properties.isInternalSimulatedTarget(targetChannel);
        MessageRecord notice = messageRecorder.recordGenerated(
            "CES.012.002",
            xmlWriter.ces012(messageId, LocalDateTime.now(clock), quote, "0"),
            headerFactory.outgoing(
                "CES.012.002",
                messageId,
                properties.getExchangeChannelCode(),
                targetChannel,
                properties.getExchangeChannelCode(),
                targetChannel,
                "D"
            ),
            application.getCorrelationId(),
            application.getId(),
            application.getId(),
            resolveCaseId(application, quote),
            "EXCHANGE",
            tradeSupportService.logicalDirectionTo(targetChannel),
            internal ? "COMPLETED" : "GENERATED"
        );
        if (!internal) {
            outboxService.enqueueToA(notice, 5);
        }
    }

    private Long resolveCaseId(MessageRecord application, TradeQuoteRecord quote) {
        if (quote != null && quote.getBusinessCaseId() != null) {
            return quote.getBusinessCaseId();
        }
        return application == null ? null : application.getBusinessCaseId();
    }

    private String branchChannel(String branchCode) {
        String channel = tradeSupportService.channelForParticipant(branchCode);
        return channel == null || channel.isEmpty() ? branchCode : channel;
    }
}
