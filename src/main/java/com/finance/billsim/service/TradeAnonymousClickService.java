package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BusinessCaseRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.ScenarioRuleRecord;
import com.finance.billsim.domain.TradeAnonymousQuoteRecord;
import com.finance.billsim.domain.TradeBillDetail;
import com.finance.billsim.domain.TradeBillRecord;
import com.finance.billsim.domain.TradeDealRecord;
import com.finance.billsim.domain.TradeQuoteRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.SimulationMapper;
import com.finance.billsim.persistence.mapper.TradeFamilyMapper;
import com.finance.billsim.protocol.ParsedXmlMessage;
import com.finance.billsim.protocol.SimulatorXmlWriter;
import com.finance.billsim.protocol.TradeFamilyXmlWriter;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.protocol.TransportHeaderCodec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 质押式回购匿名点击报价、匹配和提票。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `businessMapper`、`messageMapper`、`tradeFamilyMapper`、`simulationMapper`、`inboundMessageService`、`tradeIdService`、`supportService`、`xmlWriter`；主要入口包括 `TradeAnonymousClickService`、`supports`、`handle`、`submitAutomatically`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class TradeAnonymousClickService implements MessageHandler {
    private final BusinessMapper businessMapper;
    private final MessageMapper messageMapper;
    private final TradeFamilyMapper tradeFamilyMapper;
    private final SimulationMapper simulationMapper;
    private final InboundMessageService inboundMessageService;
    private final TradeIdService tradeIdService;
    private final TradeSupportService supportService;
    private final TradeSettlementSupportService settlementSupportService;
    private final TradeFamilyXmlWriter xmlWriter;
    private final SimulatorXmlWriter simulatorXmlWriter;
    private final MessageRecorder messageRecorder;
    private final MessageIdService messageIdService;
    private final TransportHeaderFactory headerFactory;
    private final TransportHeaderCodec headerCodec;
    private final OutboxService outboxService;
    private final ApprovalOrchestrationService orchestrationService;
    private final SimulatorProperties properties;
    private final Clock clock;

    public TradeAnonymousClickService(
        BusinessMapper businessMapper,
        MessageMapper messageMapper,
        TradeFamilyMapper tradeFamilyMapper,
        SimulationMapper simulationMapper,
        @Lazy InboundMessageService inboundMessageService,
        TradeIdService tradeIdService,
        TradeSupportService supportService,
        TradeSettlementSupportService settlementSupportService,
        TradeFamilyXmlWriter xmlWriter,
        SimulatorXmlWriter simulatorXmlWriter,
        MessageRecorder messageRecorder,
        MessageIdService messageIdService,
        TransportHeaderFactory headerFactory,
        TransportHeaderCodec headerCodec,
        OutboxService outboxService,
        ApprovalOrchestrationService orchestrationService,
        SimulatorProperties properties,
        Clock clock
    ) {
        this.businessMapper = businessMapper;
        this.messageMapper = messageMapper;
        this.tradeFamilyMapper = tradeFamilyMapper;
        this.simulationMapper = simulationMapper;
        this.inboundMessageService = inboundMessageService;
        this.tradeIdService = tradeIdService;
        this.supportService = supportService;
        this.settlementSupportService = settlementSupportService;
        this.xmlWriter = xmlWriter;
        this.simulatorXmlWriter = simulatorXmlWriter;
        this.messageRecorder = messageRecorder;
        this.messageIdService = messageIdService;
        this.headerFactory = headerFactory;
        this.headerCodec = headerCodec;
        this.outboxService = outboxService;
        this.orchestrationService = orchestrationService;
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
        return "CES.033.002".equals(messageCode)
            || "CES.035.002".equals(messageCode)
            || "CES.036.002".equals(messageCode);
    }

    /**
     * 处理匿名点击询价报文：完成处理器特有的业务校验、状态/关系持久化，并协调确认、转发、详情或最终应答；公共协议边界已由入站入口完成。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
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
        if ("CES.035.002".equals(source.getMessageCode())) {
            return submitBills(source, request);
        }
        if ("CES.036.002".equals(source.getMessageCode())) {
            return cancel(source, request);
        }
        try {
            return create(source, request);
        } catch (BusinessValidationException exception) {
            supportService.fail(
                source,
                request,
                request.getQuoteId(),
                "BT02",
                exception.getCode(),
                exception.getMessage()
            );
            return "rejected: " + exception.getMessage();
        }
    }

    /**
     * 发送或登记`Automatically`，并保留投递状态、关联消息和失败信息。
     *
     * <p>实现要点：返回前先生成符合样例业务场景的报文，再把原始字节交给统一入站流程完成协议和业务处理。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param application 申请对象，类型为 `MessageRecord`，作为“submitAutomatically”处理的输入。
     * @param quote 报价对象，类型为 `TradeAnonymousQuoteRecord`，作为“submitAutomatically”处理的输入。
     * @param packageNos 参与本次业务的多个 CPES 票据包号。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    @Transactional
    public InboundResult submitAutomatically(
        MessageRecord application,
        TradeAnonymousQuoteRecord quote,
        List<String> packageNos
    ) {
        List<BillRecord> bills = new ArrayList<BillRecord>();
        for (String packageNo : packageNos) {
            BillRecord bill = businessMapper.findBillForUpdate(packageNo);
            if (bill == null) {
                throw new BusinessValidationException(
                    "BILL_NOT_FOUND",
                    "票据包不存在：" + packageNo
                );
            }
            bills.add(bill);
        }
        TradeDealRecord deal = quote.getDealId() == null
            ? null : tradeFamilyMapper.findDealByDealId(quote.getDealId());
        String sellerBranch = deal != null && deal.getSellerBranch() != null
            ? deal.getSellerBranch()
            : ("CRD02".equals(quote.getTradeDirection())
                ? quote.getInitiatorBranch() : quote.getMatchedBranch());
        String sellerUser = deal != null && deal.getSellerUser() != null
            ? deal.getSellerUser()
            : supportService.resolveActiveTrader(sellerBranch);
        String sellerChannel = supportService.channelForParticipant(sellerBranch);
        if (sellerChannel == null || sellerChannel.isEmpty()) {
            sellerChannel = properties.getParticipantA().getChannelCode();
        }
        String messageId = properties.getParticipantA().getChannelCode().equals(sellerChannel)
            ? messageIdService.nextParticipantAMessageId()
            : (properties.getParticipantB().getChannelCode().equals(sellerChannel)
                ? messageIdService.nextVirtualBMessageId()
                : messageIdService.nextChannelMessageId(sellerChannel, sellerBranch));
        String body = xmlWriter.anonymousBills(
            messageId,
            LocalDateTime.now(clock),
            null,
            null,
            quote,
            tradeBillsAsRecords(bills),
            sellerBranch,
            sellerUser
        );
        TransportHeader header = headerFactory.outgoing(
            "CES.035.002",
            messageId,
            sellerChannel,
            properties.getExchangeChannelCode(),
            sellerChannel,
            properties.getExchangeChannelCode(),
            "U"
        );
        return inboundMessageService.handle(
            headerCodec.assemble(header, body.getBytes(StandardCharsets.UTF_8))
        );
    }

    /**
     * 生成`create`所需的业务对象、XML 片段或执行结果。
     *
     * <p>实现要点：先校验输入、业务主体、票据状态或权限，失败时停止处理；读取处理所需的票据、报文、业务案例或交易关系；把新建记录写入数据库并保留业务关联；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     *
     * @return 返回生成的报文文本或业务标识。
     */
    private String create(MessageRecord source, ParsedXmlMessage request) {
        validateQuote(request);
        String quoteId = tradeIdService.nextAnonymousQuoteId();
        String counterparty = supportService.counterpartyFor(source, null);
        SimulatorProperties.Participant counterpartyConfig =
            supportService.requireCounterparty(counterparty);
        BusinessCaseRecord businessCase = orchestrationService.openCase(
            source,
            "TRADE_ANONYMOUS",
            "TRADE_ANONYMOUS:" + quoteId,
            counterpartyConfig.getChannelCode()
        );
        source.setBusinessCaseId(businessCase.getId());
        TradeAnonymousQuoteRecord quote = new TradeAnonymousQuoteRecord();
        quote.setBusinessCaseId(businessCase.getId());
        quote.setApplicationMessageInstanceId(source.getId());
        quote.setCurrentMessageInstanceId(source.getId());
        quote.setQuoteId(quoteId);
        quote.setBusinessType("BT02");
        quote.setTradeDirection(request.getTradeDirection());
        quote.setInitiatorBranch(request.getSelfBranch());
        quote.setInitiatorUser(request.getSelfUser());
        quote.setProductId(request.getProductId());
        quote.setBillType(request.getTradeCdType());
        quote.setMediaCode(request.getTradeCdMedia());
        quote.setTradeRate(request.getTradeRate());
        quote.setBuyAmount(request.getTradeSumAmount());
        quote.setTenorDays(request.getTradeTenorDays());
        quote.setTenorCode(request.getMinimumTenorCode());
        quote.setFirstSettlementDate(request.getSettlementDate());
        quote.setSecondSettlementDate(request.getSecondSettlementDate());
        quote.setSettlementSpeed(request.getSettlementSpeed());
        quote.setSettlementMode(request.getTradeSetMode());
        quote.setClearType(request.getTradeClearType());
        quote.setAcceptType(request.getAcceptType());
        quote.setAcceptingBranchType(request.getAcceptingBranchType());
        quote.setQuoteStatus("SENT");
        quote.setCloseTime(request.getLatestSetTime() == null
            ? "23:59:00" : request.getLatestSetTime());
        tradeFamilyMapper.insertAnonymousQuote(quote);
        supportService.confirm(
            source,
            request,
            quoteId,
            "BT02",
            "质押式回购匿名点击报价已受理"
        );
        messageMapper.markProcessed(
            source.getId(),
            "COMPLETED",
            "TRADE_ANONYMOUS_QUOTE_SENT",
            properties.getSuccessCode(),
            businessCase.getId()
        );
        orchestrationService.updateBusinessCase(
            businessCase,
            "QUOTE_SENT",
            "WAIT_ANONYMOUS_MATCH"
        );

        // 1. 优先尝试与挂单簿中同品种、同期限、同结算日的真实反向报价撮合。
        TradeAnonymousQuoteRecord realOpposite = findMatchingOppositeQuote(quote);
        if (realOpposite != null) {
            matchWithOrderBook(source, quote, businessCase, realOpposite);
            return "trade anonymous quote matched: " + quoteId;
        }
        ScenarioRuleRecord rule = simulationMapper.findMatchingScenarioRule(
            source.getMessageCode(),
            "TRADE_ANONYMOUS",
            counterpartyConfig.getChannelCode(),
            request.getTradeSumAmount()
        );
        if (rule != null && ("NO_RESPONSE".equals(rule.getAction())
            || "AUTO_REJECT".equals(rule.getAction()))) {
            return "trade anonymous quote sent; no match by scenario";
        }
        if ("0".equals(request.getExtensions().get("SimulatorAutoMatch"))) {
            return "trade anonymous quote sent; matching disabled";
        }
        match(source, request, quote, businessCase, counterparty);
        return "trade anonymous quote matched: " + quoteId;
    }

    private TradeAnonymousQuoteRecord findMatchingOppositeQuote(TradeAnonymousQuoteRecord quote) {
        String oppositeDir = "CRD02".equals(quote.getTradeDirection()) ? "CRD01" : "CRD02";
        List<TradeAnonymousQuoteRecord> candidates =
            tradeFamilyMapper.findOpenAnonymousQuotesForMatch(
                oppositeDir,
                quote.getBillType(),
                quote.getTenorCode(),
                quote.getFirstSettlementDate(),
                quote.getSecondSettlementDate(),
                quote.getInitiatorBranch(),
                quote.getAcceptType(),
                quote.getAcceptingBranchType()
            );
        if (candidates == null || candidates.isEmpty()) {
            return null;
        }
        for (TradeAnonymousQuoteRecord candidate : candidates) {
            if (candidate.getBuyAmount() == null
                || candidate.getBuyAmount().compareTo(quote.getBuyAmount()) != 0) {
                continue;
            }
            // 正回购利率 >= 逆回购利率方可成交
            boolean rateMatch = "CRD02".equals(quote.getTradeDirection())
                ? quote.getTradeRate().compareTo(candidate.getTradeRate()) >= 0
                : candidate.getTradeRate().compareTo(quote.getTradeRate()) >= 0;
            if (rateMatch) {
                return candidate;
            }
        }
        return null;
    }

    private String computeAnonymousCloseTime() {
        LocalTime now = LocalDateTime.now(clock).toLocalTime().withNano(0);
        LocalTime limit = LocalTime.of(23, 59, 0);
        LocalTime candidate = now.isAfter(LocalTime.of(23, 29, 0)) ? limit : now.plusMinutes(30);
        return candidate.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss"));
    }

    private void matchWithOrderBook(
        MessageRecord source,
        TradeAnonymousQuoteRecord incoming,
        BusinessCaseRecord businessCase,
        TradeAnonymousQuoteRecord resting
    ) {
        if (resting.getBusinessCaseId() != null) {
            businessMapper.findBusinessCaseByIdForUpdate(resting.getBusinessCaseId());
            TradeAnonymousQuoteRecord freshResting = tradeFamilyMapper.findAnonymousQuoteById(resting.getId());
            if (freshResting == null || !"SENT".equals(freshResting.getQuoteStatus())) {
                return;
            }
            resting = freshResting;
        }
        String dealId = tradeIdService.nextDealId();
        String closeTime = computeAnonymousCloseTime();
        // 按挂单方报价利率成交
        BigDecimal dealRate = resting.getTradeRate();
        incoming.setTradeRate(dealRate);
        incoming.setMatchedBranch(resting.getInitiatorBranch());
        incoming.setMatchedUser(resting.getInitiatorUser());
        incoming.setQuoteStatus("MATCHED");
        incoming.setDealStatus("DS03");
        incoming.setDealId(dealId);
        incoming.setCloseTime(closeTime);
        tradeFamilyMapper.updateAnonymousQuote(incoming);

        resting.setTradeRate(dealRate);
        resting.setMatchedBranch(incoming.getInitiatorBranch());
        resting.setMatchedUser(incoming.getInitiatorUser());
        resting.setQuoteStatus("MATCHED");
        resting.setDealStatus("DS03");
        resting.setDealId(dealId);
        resting.setCloseTime(closeTime);
        tradeFamilyMapper.updateAnonymousQuote(resting);

        TradeAnonymousQuoteRecord sellerQuote = "CRD02".equals(incoming.getTradeDirection())
            ? incoming : resting;
        TradeAnonymousQuoteRecord buyerQuote = "CRD02".equals(incoming.getTradeDirection())
            ? resting : incoming;
        BigDecimal payInt = computeRepoInterest(
            incoming.getBuyAmount(), dealRate, incoming.getTenorDays()
        );
        TradeDealRecord deal = new TradeDealRecord();
        deal.setBusinessCaseId(businessCase.getId());
        deal.setTradeObjectType("ANONYMOUS_QUOTE");
        deal.setTradeObjectId(sellerQuote.getId());
        deal.setDealId(dealId);
        deal.setTradeType("TT02");
        deal.setBusinessType("BT02");
        deal.setSellerBranch(sellerQuote.getInitiatorBranch());
        deal.setBuyerBranch(buyerQuote.getInitiatorBranch());
        deal.setSellerUser(sellerQuote.getInitiatorUser());
        deal.setBuyerUser(buyerQuote.getInitiatorUser());
        deal.setDealAmount(incoming.getBuyAmount());
        deal.setSettlementAmount(incoming.getBuyAmount().subtract(payInt));
        deal.setSecondSettlementAmount(incoming.getBuyAmount());
        deal.setFirstSettlementDate(incoming.getFirstSettlementDate());
        deal.setSecondSettlementDate(incoming.getSecondSettlementDate());
        deal.setTradeRate(dealRate);
        deal.setSettlementMode(incoming.getSettlementMode());
        deal.setClearType(incoming.getClearType());
        deal.setClearingStatus("PENDING_BILLS");
        deal.setDealStatus("DS03");
        deal.setResponseMessageInstanceId(source.getId());
        tradeFamilyMapper.insertDeal(deal);

        sendAnonymousDealNoticeToParty(source, incoming, dealId, true, incoming.getInitiatorBranch());
        sendAnonymousDealNoticeToParty(source, resting, dealId, true, resting.getInitiatorBranch());
    }

    private void match(
        MessageRecord source,
        ParsedXmlMessage request,
        TradeAnonymousQuoteRecord quote,
        BusinessCaseRecord businessCase,
        String counterparty
    ) {
        String dealId = tradeIdService.nextDealId();
        String closeTime = computeAnonymousCloseTime();
        String counterpartyUser = supportService.resolveActiveTrader(counterparty);
        quote.setMatchedBranch(counterparty);
        quote.setMatchedUser(counterpartyUser);
        quote.setQuoteStatus("MATCHED");
        quote.setDealStatus("DS03");
        quote.setDealId(dealId);
        quote.setCloseTime(closeTime);
        tradeFamilyMapper.updateAnonymousQuote(quote);
        BigDecimal payInt = computeRepoInterest(
            quote.getBuyAmount(), quote.getTradeRate(), quote.getTenorDays()
        );
        TradeDealRecord deal = new TradeDealRecord();
        deal.setBusinessCaseId(businessCase.getId());
        deal.setTradeObjectType("ANONYMOUS_QUOTE");
        deal.setTradeObjectId(quote.getId());
        deal.setDealId(dealId);
        deal.setTradeType("TT02");
        deal.setBusinessType("BT02");
        deal.setSellerBranch("CRD02".equals(quote.getTradeDirection())
            ? quote.getInitiatorBranch() : counterparty);
        deal.setBuyerBranch("CRD02".equals(quote.getTradeDirection())
            ? counterparty : quote.getInitiatorBranch());
        deal.setSellerUser("CRD02".equals(quote.getTradeDirection())
            ? quote.getInitiatorUser() : quote.getMatchedUser());
        deal.setBuyerUser("CRD02".equals(quote.getTradeDirection())
            ? quote.getMatchedUser() : quote.getInitiatorUser());
        deal.setDealAmount(quote.getBuyAmount());
        deal.setSettlementAmount(quote.getBuyAmount().subtract(payInt));
        deal.setSecondSettlementAmount(quote.getBuyAmount());
        deal.setFirstSettlementDate(quote.getFirstSettlementDate());
        deal.setSecondSettlementDate(quote.getSecondSettlementDate());
        deal.setTradeRate(quote.getTradeRate());
        deal.setSettlementMode(quote.getSettlementMode());
        deal.setClearType(quote.getClearType());
        deal.setClearingStatus("PENDING_BILLS");
        deal.setDealStatus("DS03");
        deal.setResponseMessageInstanceId(source.getId());
        tradeFamilyMapper.insertDeal(deal);
        sendAnonymousDealNoticeToParty(source, quote, dealId, true, quote.getInitiatorBranch());
        if (!quote.getInitiatorBranch().equals(counterparty)) {
            sendAnonymousDealNoticeToParty(source, quote, dealId, false, counterparty);
        }
    }

    private BigDecimal computeRepoInterest(BigDecimal buyAmount, BigDecimal rate, Integer tenorDays) {
        int days = tenorDays == null || tenorDays <= 0 ? 1 : tenorDays;
        return buyAmount.multiply(rate)
            .multiply(BigDecimal.valueOf(days))
            .divide(BigDecimal.valueOf(360), 2, BigDecimal.ROUND_HALF_UP);
    }

    private String submitBills(MessageRecord source, ParsedXmlMessage request) {
        try {
            TradeDealRecord initialDeal =
                tradeFamilyMapper.findDealByDealId(request.getDealId());
            if (initialDeal == null) {
                throw new BusinessValidationException(
                    "ANONYMOUS_DEAL_NOT_FOUND",
                    "匿名点击成交不存在"
                );
            }
            BusinessCaseRecord businessCase =
                businessMapper.findBusinessCaseByIdForUpdate(initialDeal.getBusinessCaseId());
            TradeDealRecord deal =
                tradeFamilyMapper.findDealByDealId(request.getDealId());
            TradeAnonymousQuoteRecord quote = tradeFamilyMapper
                .findAnonymousQuoteById(deal.getTradeObjectId());
            if (quote == null) {
                throw new BusinessValidationException(
                    "ANONYMOUS_QUOTE_NOT_FOUND",
                    "匿名点击报价不存在"
                );
            }
            if (!"MATCHED".equals(quote.getQuoteStatus())
                || !"DS03".equals(deal.getDealStatus())) {
                throw new BusinessValidationException(
                    "ANONYMOUS_SUBMIT_STATE_INVALID",
                    "成交单不处于待提票状态"
                );
            }
            // 按成交单的正回购方校验提票权限，兼容逆回购方发起并撮合后由正回购方提票。
            if (!deal.getSellerBranch().equals(request.getSelfBranch())) {
                throw new BusinessValidationException(
                    "ANONYMOUS_SUBMIT_OWNER_INVALID",
                    "仅本笔成交的正回购方可以提交票据：" + deal.getSellerBranch()
                );
            }
            if (quote.getCloseTime() != null && quote.getCloseTime().matches("\\d{2}:\\d{2}:\\d{2}")) {
                LocalTime closeTime = LocalTime.parse(quote.getCloseTime());
                if (LocalDateTime.now(clock).toLocalTime().isAfter(closeTime)) {
                    throw new BusinessValidationException(
                        "ANONYMOUS_SUBMIT_TIMEOUT",
                        "已超过匿名点击提票截止时间 " + quote.getCloseTime()
                    );
                }
            }
            List<BillRecord> bills = validateSubmittedBills(request, quote);
            BigDecimal amount = sumBills(request);
            if (amount.compareTo(quote.getBuyAmount()) < 0) {
                throw new BusinessValidationException(
                    "ANONYMOUS_BILL_AMOUNT_INSUFFICIENT",
                    "提交票面金额不得小于回购金额"
                );
            }
            source.setBusinessCaseId(quote.getBusinessCaseId());
            associate(source, quote);
            boolean clearingFailure = isClearingFailure(source, request, amount);
            List<BillRecord> updatedBills = new ArrayList<BillRecord>();
            for (BillRecord bill : bills) {
                // 附录6第149-151行：匿名点击提票先置为处理中，清算成功转为已质押，失败恢复可流通。
                orchestrationService.transitionBill(
                    source,
                    bill,
                    businessCase,
                    bill.getBillStatus(),
                    "处理中",
                    bill.getTransferabilityMark(),
                    bill.getCurrentHolderParticipantCode(),
                    bill.getCurrentHolderParticipantIdentifier(),
                    bill.getCurrentHolderChannelCode(),
                    "TRADE_ANONYMOUS_BILLS_SUBMITTED",
                    "trade-counterparty"
                );
                orchestrationService.transitionBill(
                    source,
                    bill,
                    businessCase,
                    bill.getBillStatus(),
                    clearingFailure ? "可流通" : "已质押",
                    bill.getTransferabilityMark(),
                    bill.getCurrentHolderParticipantCode(),
                    bill.getCurrentHolderParticipantIdentifier(),
                    bill.getCurrentHolderChannelCode(),
                    clearingFailure
                        ? "TRADE_ANONYMOUS_CLEARING_FAILED"
                        : "TRADE_ANONYMOUS_PLEDGED",
                    "trade-counterparty"
                );
                updatedBills.add(businessMapper.findBillById(bill.getId()));
            }
            supportService.saveBills(
                "ANONYMOUS_QUOTE",
                quote.getId(),
                request,
                bills,
                clearingFailure ? "RELEASED" : "SUBMITTED"
            );
            quote.setSubmittedAmount(amount);
            quote.setSubmittedNumber(bills.size());
            quote.setQuoteStatus(clearingFailure ? "VOIDED" : "COMPLETED");
            quote.setDealStatus(clearingFailure ? "DS02" : "DS01");
            quote.setCurrentMessageInstanceId(source.getId());
            quote.setResponseMessageInstanceId(source.getId());
            tradeFamilyMapper.updateAnonymousQuote(quote);
            // 同步更新同成交单号配对的买方/对手方订单簿报价，避免遗留 MATCHED/DS03 并在日终误报 DS05。
            List<TradeAnonymousQuoteRecord> pairedQuotes =
                tradeFamilyMapper.findAnonymousQuotesByDealId(deal.getDealId());
            TradeAnonymousQuoteRecord buyerQuote = null;
            for (TradeAnonymousQuoteRecord peer : pairedQuotes) {
                if (!peer.getId().equals(quote.getId())) {
                    buyerQuote = peer;
                    peer.setSubmittedAmount(amount);
                    peer.setSubmittedNumber(bills.size());
                    peer.setQuoteStatus(clearingFailure ? "VOIDED" : "COMPLETED");
                    peer.setDealStatus(clearingFailure ? "DS02" : "DS01");
                    peer.setCurrentMessageInstanceId(source.getId());
                    peer.setResponseMessageInstanceId(source.getId());
                    tradeFamilyMapper.updateAnonymousQuote(peer);
                    if (peer.getBusinessCaseId() != null
                        && !peer.getBusinessCaseId().equals(businessCase.getId())) {
                        BusinessCaseRecord peerCase =
                            businessMapper.findBusinessCaseById(peer.getBusinessCaseId());
                        if (peerCase != null) {
                            orchestrationService.updateBusinessCase(
                                peerCase,
                                clearingFailure ? "REJECTED" : "COMPLETED",
                                clearingFailure ? "TRADE_CLEARING_FAILED" : "ANONYMOUS_COMPLETED"
                            );
                        }
                    }
                }
            }
            tradeFamilyMapper.updateDealClearing(
                deal.getId(),
                clearingFailure ? "CLEARING_FAILED" : "COMPLETED",
                clearingFailure ? "FAILED" : "COMPLETED",
                clearingFailure ? "匿名点击清算失败" : null,
                source.getId()
            );
            messageMapper.markProcessed(
                source.getId(),
                clearingFailure ? "REJECTED" : "COMPLETED",
                clearingFailure ? "ANONYMOUS_CLEARING_FAILED" : "ANONYMOUS_BILLS_SUBMITTED",
                clearingFailure ? properties.getFailureCode() : properties.getSuccessCode(),
                quote.getBusinessCaseId()
            );
            BigDecimal dealRate = deal.getTradeRate() != null ? deal.getTradeRate() : quote.getTradeRate();
            BigDecimal payInt = computeRepoInterest(
                quote.getBuyAmount(), dealRate, quote.getTenorDays()
            );
            BigDecimal firstSetAmt = quote.getBuyAmount().subtract(payInt);
            if (clearingFailure) {
                supportService.fail(
                    source,
                    request,
                    quote.getQuoteId(),
                    "BT02",
                    "TRADE_CLEARING_FAILED",
                    "匿名点击清算失败"
                );
                settlementSupportService.emitTradeCas001(
                    source,
                    source.getCorrelationId(),
                    businessCase.getId(),
                    deal.getDealId(),
                    "RE1021",
                    quote.getSettlementMode(),
                    quote.getClearType(),
                    firstSetAmt,
                    payInt,
                    updatedBills,
                    deal.getSellerBranch(),
                    deal.getBuyerBranch(),
                    false,
                    "SF01"
                );
                generateStatus(source, quote, "AQS04", "DS02");
                if (buyerQuote != null) {
                    generateStatus(source, buyerQuote, "AQS04", "DS02");
                }
            } else {
                supportService.confirm(
                    source,
                    request,
                    quote.getQuoteId(),
                    "BT02",
                    "匿名点击票据提交成功"
                );
                emitAnonymousCes006Notices(
                    source, quote, buyerQuote, deal, amount, firstSetAmt, payInt, dealRate
                );
                settlementSupportService.emitTradeCas001(
                    source,
                    source.getCorrelationId(),
                    businessCase.getId(),
                    deal.getDealId(),
                    "RE1021",
                    quote.getSettlementMode(),
                    quote.getClearType(),
                    firstSetAmt,
                    payInt,
                    updatedBills,
                    deal.getSellerBranch(),
                    deal.getBuyerBranch(),
                    true,
                    null
                );
                generateStatus(source, quote, "AQS03", "DS01");
                if (buyerQuote != null) {
                    generateStatus(source, buyerQuote, "AQS03", "DS01");
                }
            }
            orchestrationService.updateBusinessCase(
                businessCase,
                clearingFailure ? "REJECTED" : "COMPLETED",
                clearingFailure ? "TRADE_CLEARING_FAILED" : "ANONYMOUS_COMPLETED"
            );
            return clearingFailure
                ? "rejected: simulated clearing failure"
                : "anonymous repo deal completed";
        } catch (BusinessValidationException exception) {
            supportService.fail(
                source,
                request,
                request.getDealId(),
                "BT02",
                exception.getCode(),
                exception.getMessage()
            );
            return "rejected: " + exception.getMessage();
        }
    }

    private String cancel(MessageRecord source, ParsedXmlMessage request) {
        String quoteId = request.getQuoteId() == null
            ? request.getRequestId() : request.getQuoteId();
        try {
            TradeAnonymousQuoteRecord initial =
                tradeFamilyMapper.findAnonymousQuoteByQuoteId(quoteId);
            if (initial == null) {
                throw new BusinessValidationException(
                    "ANONYMOUS_QUOTE_NOT_FOUND",
                    "匿名点击报价不存在"
                );
            }
            BusinessCaseRecord businessCase =
                businessMapper.findBusinessCaseByIdForUpdate(initial.getBusinessCaseId());
            TradeAnonymousQuoteRecord quote =
                tradeFamilyMapper.findAnonymousQuoteByQuoteId(quoteId);
            if (!quote.getInitiatorBranch().equals(request.getSelfBranch())) {
                throw new BusinessValidationException(
                    "ANONYMOUS_CANCEL_OWNER_INVALID",
                    "仅报价发起方可以撤销匿名点击报价"
                );
            }
            if (!"SENT".equals(quote.getQuoteStatus())) {
                throw new BusinessValidationException(
                    "ANONYMOUS_CANCEL_STATE_INVALID",
                    "仅未匹配的匿名点击报价可以撤销"
                );
            }
            if ((request.getTradeDirection() != null
                    && !quote.getTradeDirection().equals(request.getTradeDirection()))
                || (request.getTradeCdType() != null
                    && !quote.getBillType().equals(request.getTradeCdType()))) {
                throw new BusinessValidationException(
                    "ANONYMOUS_CANCEL_HEADER_MISMATCH",
                    "撤销报文方向或票据种类与原匿名报价不一致"
                );
            }
            quote.setQuoteStatus("CANCELED");
            quote.setCurrentMessageInstanceId(source.getId());
            quote.setResponseMessageInstanceId(source.getId());
            tradeFamilyMapper.updateAnonymousQuote(quote);
            source.setBusinessCaseId(quote.getBusinessCaseId());
            associate(source, quote);
            messageMapper.markProcessed(
                source.getId(),
                "COMPLETED",
                "ANONYMOUS_QUOTE_CANCELED",
                properties.getSuccessCode(),
                quote.getBusinessCaseId()
            );
            supportService.confirm(
                source,
                request,
                quote.getQuoteId(),
                "BT02",
                "匿名点击报价已撤销"
            );
            generateStatus(source, quote, "AQS04", null);
            orchestrationService.updateBusinessCase(
                businessCase,
                "CANCELED",
                "ANONYMOUS_QUOTE_CANCELED"
            );
            return "anonymous click quote canceled: " + quote.getQuoteId();
        } catch (BusinessValidationException exception) {
            supportService.fail(
                source,
                request,
                quoteId,
                "BT02",
                exception.getCode(),
                exception.getMessage()
            );
            return "rejected: " + exception.getMessage();
        }
    }

    /**
     * 校验报价涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。
     *
     * <p>实现要点：检查关键分支；约束不满足时直接抛出带错误码的异常。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     */
    private void validateQuote(ParsedXmlMessage request) {
        if (!"BT02".equals(request.getTradeBusinessType())
            || (!"CRD01".equals(request.getTradeDirection())
                && !"CRD02".equals(request.getTradeDirection()))) {
            throw new BusinessValidationException(
                "ANONYMOUS_FAMILY_INVALID",
                "匿名点击仅支持 BT02 质押式回购"
            );
        }
        if (!"ME02".equals(request.getTradeCdMedia())) {
            throw new BusinessValidationException("MEDIA_NOT_CPES", "仅支持 CPES 电票");
        }
        if (request.getTradeRate() == null
            || request.getTradeRate().signum() < 0
            || request.getTradeRate().compareTo(BigDecimal.ONE) >= 0) {
            throw new BusinessValidationException(
                "ANONYMOUS_RATE_INVALID",
                "回购利率必须满足 0<=利率<1"
            );
        }
        if (request.getTradeSumAmount() == null
            || request.getTradeSumAmount().signum() <= 0
            || request.getTradeTenorDays() == null
            || request.getTradeTenorDays() <= 0) {
            throw new BusinessValidationException(
                "ANONYMOUS_TERMS_INVALID",
                "回购金额和期限必须大于零"
            );
        }
        if (request.getSettlementDate() == null
            || request.getSecondSettlementDate() == null
            || !request.getSecondSettlementDate().isAfter(request.getSettlementDate())) {
            throw new BusinessValidationException(
                "ANONYMOUS_SETTLEMENT_DATE_INVALID",
                "首期结算日必须早于到期结算日"
            );
        }
        long actualDays = java.time.temporal.ChronoUnit.DAYS.between(
            request.getSettlementDate(), request.getSecondSettlementDate()
        );
        if (actualDays <= 0 || actualDays > 365
            || request.getTradeTenorDays().intValue() != (int) actualDays) {
            throw new BusinessValidationException(
                "ANONYMOUS_TERMS_INVALID",
                "匿名点击回购期限（TenorDays=" + request.getTradeTenorDays()
                    + "）必须等于首期与到期结算日间隔（" + actualDays + "天）且不超过 365 天"
            );
        }
        if (!"CS00".equals(request.getSettlementSpeed())
            || !"ST01".equals(request.getTradeSetMode())
            || !"CT01".equals(request.getTradeClearType())) {
            throw new BusinessValidationException(
                "ANONYMOUS_SETTLEMENT_INVALID",
                "匿名点击仅支持 CS00、DVP、全额清算"
            );
        }
    }

    /**
     * 校验`SubmittedBills`涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。
     *
     * <p>实现要点：检查关键分支；约束不满足时直接抛出带错误码的异常；使用行锁或锁定查询取得当前业务记录，为并发状态变更建立一致性基础。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     *
     * @return 返回票据记录结果列表；空集合表示查询成功但无匹配记录。
     */
    private List<BillRecord> validateSubmittedBills(
        ParsedXmlMessage request,
        TradeAnonymousQuoteRecord quote
    ) {
        if (request.getTradeBills().isEmpty()) {
            throw new BusinessValidationException(
                "ANONYMOUS_BILLS_MISSING",
                "匿名点击提票清单不能为空"
            );
        }
        Set<String> seen = new HashSet<String>();
        List<BillRecord> bills = new ArrayList<BillRecord>();
        for (TradeBillDetail detail : request.getTradeBills()) {
            String key = (detail.getPackageNo() == null ? "" : detail.getPackageNo())
                + "|" + (detail.getSubrange() == null ? "" : detail.getSubrange());
            if (!seen.add(key)) {
                throw new BusinessValidationException(
                    "ANONYMOUS_BILL_DUPLICATE",
                    "提票清单存在重复票据：" + detail.getPackageNo()
                );
            }
            BillRecord bill = supportService.lockBill(
                businessMapper,
                detail.getPackageNo(),
                detail.getSubrange()
            );
            if (bill == null) {
                throw new BusinessValidationException(
                    "BILL_NOT_FOUND",
                    "票据包不存在：" + detail.getPackageNo()
                );
            }
            if (!request.getSelfBranch()
                .equals(bill.getCurrentHolderParticipantCode())) {
                throw new BusinessValidationException(
                    "ANONYMOUS_BILL_OWNER_INVALID",
                    "匿名点击提交票据必须归本方持有：" + bill.getPackageNo()
                );
            }
            supportService.validateTradableBill(
                bill,
                quote.getBillType(),
                quote.getSecondSettlementDate(),
                false,
                detail.getSubrange(),
                detail.getFaceAmount()
            );
            bills.add(bill);
        }
        return bills;
    }

    private boolean isClearingFailure(
        MessageRecord source,
        ParsedXmlMessage request,
        BigDecimal amount
    ) {
        ScenarioRuleRecord rule = simulationMapper.findMatchingScenarioRule(
            source.getMessageCode(),
            "TRADE_ANONYMOUS",
            source.getSenderParticipantCode(),
            amount
        );
        return rule != null && "CLEARING_FAIL".equals(rule.getAction());
    }

    private void sendAnonymousDealNoticeToParty(
        MessageRecord source,
        TradeAnonymousQuoteRecord quote,
        String dealId,
        boolean receiverIsInitiator,
        String targetBranch
    ) {
        String targetChannel = supportService.channelForParticipant(targetBranch);
        if (targetChannel == null || targetChannel.isEmpty()) {
            targetChannel = orchestrationService.applicantChannel(
                source,
                properties.getParticipantA().getChannelCode()
            );
        }
        boolean internal = properties.isInternalSimulatedTarget(targetChannel);
        String messageId = messageIdService.nextExchangeMessageId();
        MessageRecord notice = messageRecorder.recordGenerated(
            "CES.034.002",
            xmlWriter.anonymousDeal(
                messageId,
                LocalDateTime.now(clock),
                quote,
                dealId,
                receiverIsInitiator
            ),
            headerFactory.outgoing(
                "CES.034.002",
                messageId,
                properties.getExchangeChannelCode(),
                targetChannel,
                properties.getExchangeChannelCode(),
                targetChannel,
                "D"
            ),
            source.getCorrelationId(),
            source.getId(),
            source.getId(),
            quote.getBusinessCaseId(),
            "EXCHANGE",
            supportService.logicalDirectionTo(targetChannel),
            internal ? "COMPLETED" : "GENERATED"
        );
        if (!internal) {
            outboxService.enqueueToA(notice, 3);
        }
    }

    private void emitAnonymousCes006Notices(
        MessageRecord source,
        TradeAnonymousQuoteRecord quote,
        TradeAnonymousQuoteRecord buyerQuote,
        TradeDealRecord deal,
        BigDecimal sumAmount,
        BigDecimal firstSetAmt,
        BigDecimal payInt,
        BigDecimal dealRate
    ) {
        List<TradeBillRecord> tradeBills =
            tradeFamilyMapper.findTradeBills("ANONYMOUS_QUOTE", quote.getId());
        TradeQuoteRecord sellerView = buildAnonymousCes006View(
            quote, quote.getQuoteId(), deal, tradeBills, sumAmount, firstSetAmt, payInt, dealRate
        );
        sendAnonymousCes006ToParty(source, quote, sellerView, deal.getDealId(), tradeBills, false);
        if (!deal.getSellerBranch().equals(deal.getBuyerBranch())) {
            String buyerQuoteId = buyerQuote != null && buyerQuote.getQuoteId() != null
                ? buyerQuote.getQuoteId() : quote.getQuoteId();
            TradeQuoteRecord buyerView = buildAnonymousCes006View(
                quote, buyerQuoteId, deal, tradeBills, sumAmount, firstSetAmt, payInt, dealRate
            );
            sendAnonymousCes006ToParty(
                source, buyerQuote != null ? buyerQuote : quote, buyerView, deal.getDealId(), tradeBills, true
            );
        }
    }

    private TradeQuoteRecord buildAnonymousCes006View(
        TradeAnonymousQuoteRecord quote,
        String quoteId,
        TradeDealRecord deal,
        List<TradeBillRecord> tradeBills,
        BigDecimal sumAmount,
        BigDecimal firstSetAmt,
        BigDecimal payInt,
        BigDecimal dealRate
    ) {
        TradeQuoteRecord view = new TradeQuoteRecord();
        view.setQuoteId(quoteId);
        view.setBusinessType("BT02");
        view.setTradeDirection("CRD02");
        view.setSellerBranch(deal.getSellerBranch());
        view.setSellerUser(deal.getSellerUser());
        view.setBuyerBranch(deal.getBuyerBranch());
        view.setBuyerUser(deal.getBuyerUser());
        view.setBillType(quote.getBillType());
        view.setMediaCode(quote.getMediaCode());
        view.setDraftNumber(tradeBills.size());
        view.setSumAmount(sumAmount);
        view.setBuyAmount(quote.getBuyAmount());
        view.setTenorDays(quote.getTenorDays());
        view.setSettlementSpeed(quote.getSettlementSpeed());
        view.setClearType(quote.getClearType());
        view.setLatestSettlementTime(quote.getCloseTime());
        view.setSettlementMode(quote.getSettlementMode());
        view.setSettlementAmount(firstSetAmt);
        view.setSecondSettlementAmount(quote.getBuyAmount());
        view.setSettlementDate(quote.getFirstSettlementDate());
        view.setSecondSettlementDate(quote.getSecondSettlementDate());
        view.setTradeRate(dealRate);
        view.setPayInterest(payInt);
        view.setYieldRate(supportService.computeYieldRate(
            quote.getBuyAmount(),
            firstSetAmt,
            quote.getTenorDays() == null ? 1 : quote.getTenorDays(),
            dealRate
        ));
        view.setSelectType("CSM01");
        return view;
    }

    private void sendAnonymousCes006ToParty(
        MessageRecord source,
        TradeAnonymousQuoteRecord quote,
        TradeQuoteRecord view,
        String dealId,
        List<TradeBillRecord> tradeBills,
        boolean receiverIsBuyer
    ) {
        String targetBranch = receiverIsBuyer ? view.getBuyerBranch() : view.getSellerBranch();
        String targetChannel = supportService.channelForParticipant(targetBranch);
        if (targetChannel == null || targetChannel.isEmpty()) {
            return;
        }
        boolean internal = properties.isInternalSimulatedTarget(targetChannel);
        String messageId = messageIdService.nextExchangeMessageId();
        MessageRecord notice = messageRecorder.recordGenerated(
            "CES.006.002",
            simulatorXmlWriter.ces006(
                messageId,
                LocalDateTime.now(clock),
                view,
                dealId,
                tradeBills,
                receiverIsBuyer,
                "TT02"
            ),
            headerFactory.outgoing(
                "CES.006.002",
                messageId,
                properties.getExchangeChannelCode(),
                targetChannel,
                properties.getExchangeChannelCode(),
                targetChannel,
                "D"
            ),
            source.getCorrelationId(),
            quote.getApplicationMessageInstanceId(),
            source.getId(),
            quote.getBusinessCaseId(),
            "EXCHANGE",
            supportService.logicalDirectionTo(targetChannel),
            internal ? "COMPLETED" : "GENERATED"
        );
        if (!internal) {
            outboxService.enqueueToA(notice, 4);
        }
    }

    private void generateStatus(
        MessageRecord source,
        TradeAnonymousQuoteRecord quote,
        String quoteStatus,
        String dealStatus
    ) {
        String targetChannel = supportService.channelForParticipant(quote.getInitiatorBranch());
        if (targetChannel == null || targetChannel.isEmpty()) {
            targetChannel = orchestrationService.applicantChannel(
                source,
                properties.getParticipantA().getChannelCode()
            );
        }
        boolean internal = properties.isInternalSimulatedTarget(targetChannel);
        String messageId = messageIdService.nextExchangeMessageId();
        MessageRecord notice = messageRecorder.recordGenerated(
            "CES.037.002",
            xmlWriter.anonymousStatus(
                messageId,
                LocalDateTime.now(clock),
                quote,
                quoteStatus,
                dealStatus
            ),
            headerFactory.outgoing(
                "CES.037.002",
                messageId,
                properties.getExchangeChannelCode(),
                targetChannel,
                properties.getExchangeChannelCode(),
                targetChannel,
                "D"
            ),
            source.getCorrelationId(),
            quote.getApplicationMessageInstanceId(),
            source.getId(),
            quote.getBusinessCaseId(),
            "EXCHANGE",
            supportService.logicalDirectionTo(targetChannel),
            internal ? "COMPLETED" : "GENERATED"
        );
        if (!internal) {
            outboxService.enqueueToA(notice, 5);
        }
    }

    /**
     * 把报文中的交易票据明细转换为持久化交易票据关系。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param bills 待处理的b集合。
     *
     * @return 返回交易票据记录结果列表；空集合表示查询成功但无匹配记录。
     */
    private List<TradeBillRecord> tradeBillsAsRecords(List<BillRecord> bills) {
        List<TradeBillRecord> result = new ArrayList<TradeBillRecord>();
        for (BillRecord bill : bills) {
            result.add(supportService.instrument(
                "ANONYMOUS_QUOTE",
                0L,
                bill,
                new TradeBillDetail(),
                "ACTIVE"
            ));
        }
        return result;
    }

    /**
     * 计算或汇总票据集合，使用项目约定的金额、比例和计息精度。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     *
     * @return 返回按金融精度计算的金额。
     */
    private BigDecimal sumBills(ParsedXmlMessage request) {
        BigDecimal result = BigDecimal.ZERO;
        for (TradeBillDetail bill : request.getTradeBills()) {
            if (bill.getFaceAmount() != null) {
                result = result.add(bill.getFaceAmount());
            }
        }
        return result;
    }

    /**
     * 处理`associate`涉及的主数据、权属或并发状态变更。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突；保存报文实例、父子关系或业务案例关联，形成可追踪证据。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param quote 报价对象，类型为 `TradeAnonymousQuoteRecord`，作为“associate”处理的输入。
     */
    private void associate(MessageRecord source, TradeAnonymousQuoteRecord quote) {
        MessageRecord application =
            messageMapper.findById(quote.getApplicationMessageInstanceId());
        Long rootId = application.getRootMessageId() == null
            ? application.getId() : application.getRootMessageId();
        messageMapper.associateConversation(
            source.getId(),
            application.getCorrelationId(),
            rootId,
            quote.getBusinessCaseId()
        );
        source.setCorrelationId(application.getCorrelationId());
        source.setRootMessageId(rootId);
    }
}
