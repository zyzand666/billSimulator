package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.ApprovalTaskRecord;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BusinessCaseRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.ScenarioRuleRecord;
import com.finance.billsim.domain.TradeBillDetail;
import com.finance.billsim.domain.TradeBillRecord;
import com.finance.billsim.domain.TradeClickQuoteRecord;
import com.finance.billsim.domain.TradeDealRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.SimulationMapper;
import com.finance.billsim.persistence.mapper.TradeFamilyMapper;
import com.finance.billsim.protocol.ParsedXmlMessage;
import com.finance.billsim.protocol.TradeFamilyXmlWriter;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.protocol.TransportHeaderCodec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 点击成交应答、部分成交和清算失败。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `messageMapper`、`businessMapper`、`tradeFamilyMapper`、`simulationMapper`、`inboundMessageService`、`tradeIdService`、`messageRecorder`、`messageIdService`；主要入口包括 `TradeClickResponseService`、`supports`、`respondAutomatically`、`manualResponse`、`handle`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class TradeClickResponseService implements MessageHandler {
    private final MessageMapper messageMapper;
    private final BusinessMapper businessMapper;
    private final TradeFamilyMapper tradeFamilyMapper;
    private final SimulationMapper simulationMapper;
    private final InboundMessageService inboundMessageService;
    private final TradeIdService tradeIdService;
    private final MessageRecorder messageRecorder;
    private final MessageIdService messageIdService;
    private final TransportHeaderFactory headerFactory;
    private final TransportHeaderCodec headerCodec;
    private final TradeFamilyXmlWriter xmlWriter;
    private final OutboxService outboxService;
    private final ApprovalOrchestrationService orchestrationService;
    private final TradeSupportService supportService;
    private final TradeSettlementSupportService settlementSupportService;
    private final SimulatorProperties properties;
    private final Clock clock;

    public TradeClickResponseService(
        MessageMapper messageMapper,
        BusinessMapper businessMapper,
        TradeFamilyMapper tradeFamilyMapper,
        SimulationMapper simulationMapper,
        @Lazy InboundMessageService inboundMessageService,
        TradeIdService tradeIdService,
        MessageRecorder messageRecorder,
        MessageIdService messageIdService,
        TransportHeaderFactory headerFactory,
        TransportHeaderCodec headerCodec,
        TradeFamilyXmlWriter xmlWriter,
        OutboxService outboxService,
        ApprovalOrchestrationService orchestrationService,
        TradeSupportService supportService,
        TradeSettlementSupportService settlementSupportService,
        SimulatorProperties properties,
        Clock clock
    ) {
        this.messageMapper = messageMapper;
        this.businessMapper = businessMapper;
        this.tradeFamilyMapper = tradeFamilyMapper;
        this.simulationMapper = simulationMapper;
        this.inboundMessageService = inboundMessageService;
        this.tradeIdService = tradeIdService;
        this.messageRecorder = messageRecorder;
        this.messageIdService = messageIdService;
        this.headerFactory = headerFactory;
        this.headerCodec = headerCodec;
        this.xmlWriter = xmlWriter;
        this.outboxService = outboxService;
        this.orchestrationService = orchestrationService;
        this.supportService = supportService;
        this.settlementSupportService = settlementSupportService;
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
        return "CES.030.002".equals(messageCode);
    }

    /**
     * 构造`Automatically`应答，按原报文关系生成确认或结果通知。
     *
     * <p>实现要点：返回前先生成符合样例业务场景的报文，再把原始字节交给统一入站流程完成协议和业务处理。
     *
     * @param application 申请对象，类型为 `MessageRecord`，作为“respondAutomatically”处理的输入。
     * @param businessCase 业务案例对象，类型为 `BusinessCaseRecord`，作为“respondAutomatically”处理的输入。
     * @param quote 报价对象，类型为 `TradeClickQuoteRecord`，作为“respondAutomatically”处理的输入。
     * @param clearingFailure 是否强制触发清算失败。
     * @param fillPackageNo 补齐packageno号码。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    @Transactional
    public InboundResult respondAutomatically(
        MessageRecord application,
        BusinessCaseRecord businessCase,
        TradeClickQuoteRecord quote,
        boolean clearingFailure,
        String fillPackageNo
    ) {
        boolean sameParticipant = businessCase.getSameParticipantFlag() != null
            && businessCase.getSameParticipantFlag() == 1;
        String responderBranch = sameParticipant
            ? businessCase.getInitiatorParticipantCode()
            : properties.getParticipantB().getParticipantCode();
        String responderUser = supportService.resolveActiveTrader(responderBranch);
        String responderChannel = sameParticipant
            ? supportService.channelForParticipant(businessCase.getInitiatorParticipantCode())
            : properties.getParticipantB().getChannelCode();
        List<TradeBillRecord> selected = selectBills(
            quote,
            responderBranch,
            fillPackageNo
        );
        BigDecimal sum = sumFace(selected);
        BigDecimal payInterest = sumInterest(selected);
        BigDecimal settlement = sumSettlement(selected);
        String messageId = properties.getParticipantA().getChannelCode().equals(responderChannel)
            ? messageIdService.nextParticipantAMessageId()
            : (properties.getParticipantB().getChannelCode().equals(responderChannel)
                ? messageIdService.nextVirtualBMessageId()
                : messageIdService.nextChannelMessageId(responderChannel, responderBranch));
        String body = xmlWriter.clickResponse(
            messageId,
            LocalDateTime.now(clock),
            quote,
            responderBranch,
            responderUser,
            null,
            selected,
            sum,
            payInterest,
            settlement,
            weightedTenor(selected),
            quote.getYieldRate() == null ? quote.getTradeRate() : quote.getYieldRate(),
            clearingFailure
        );
        TransportHeader header = headerFactory.outgoing(
            "CES.030.002",
            messageId,
            responderChannel,
            properties.getExchangeChannelCode(),
            responderChannel,
            responderChannel,
            "U"
        );
        return inboundMessageService.handle(
            headerCodec.assemble(header, body.getBytes(StandardCharsets.UTF_8))
        );
    }

    /**
     * 按人工选择生成点击成交应答，并继续执行成交、清算或失败补偿。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param application 申请对象，类型为 `MessageRecord`，作为“manualResponse”处理的输入。
     * @param businessCase 业务案例对象，类型为 `BusinessCaseRecord`，作为“manualResponse”处理的输入。
     * @param accepted 业务对手方是否接受当前申请。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    @Transactional
    public InboundResult manualResponse(
        MessageRecord application,
        BusinessCaseRecord businessCase,
        boolean accepted
    ) {
        TradeClickQuoteRecord quote = tradeFamilyMapper
            .findClickQuoteByApplicationMessageId(application.getId());
        if (quote == null) {
            throw new BusinessValidationException(
                "CLICK_QUOTE_NOT_FOUND",
                "点击成交报价不存在"
            );
        }
        if (accepted) {
            return respondAutomatically(application, businessCase, quote, false, null);
        }
        ApprovalTaskRecord task =
            simulationMapper.findApprovalTaskByBusinessCase(businessCase.getId());
        if (task != null) {
            simulationMapper.completeApprovalTask(task.getId(), "REJECTED", null);
        }
        return new InboundResult(
            application.getId(),
            application.getCorrelationId(),
            application.getMessageCode(),
            "APPLICATION_ACCEPTED",
            "trade click counterparty declined to submit"
        );
    }

    /**
     * 处理点击成交应答报文：完成处理器特有的业务校验、状态/关系持久化，并协调确认、转发、详情或最终应答；公共协议边界已由入站入口完成。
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
        try {
            return processResponse(source, request);
        } catch (BusinessValidationException exception) {
            supportService.failTo(
                source,
                request,
                request.getQuoteId(),
                "BT01",
                exception.getCode(),
                exception.getMessage(),
                supportService.senderChannelFor(source)
            );
            return "rejected: " + exception.getMessage();
        }
    }

    /**
     * 执行应答的完整业务步骤，协调业务记录、票据状态和应答；任一步失败都会终止当前处理。
     *
     * <p>实现要点：先校验输入、业务主体、票据状态或权限，失败时停止处理；读取处理所需的票据、报文、业务案例或交易关系；按 0.01 元标准金额和包含端点的子票区间规则处理金融数值；把新建记录写入数据库并保留业务关联；保存报文实例、父子关系或业务案例关联，形成可追踪证据。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     *
     * @return 返回处理结果说明。
     */
    private String processResponse(MessageRecord source, ParsedXmlMessage request) {
        TradeClickQuoteRecord initialQuote =
            tradeFamilyMapper.findClickQuoteByQuoteId(request.getQuoteId());
        if (initialQuote == null) {
            throw new BusinessValidationException(
                "CLICK_QUOTE_NOT_FOUND",
                "点击成交报价不存在"
            );
        }
        // 先锁业务案例再重读报价，串行化对同一点击成交报价的并发部分成交与撤销，避免超额成交。
        BusinessCaseRecord businessCase =
            businessMapper.findBusinessCaseByIdForUpdate(initialQuote.getBusinessCaseId());
        TradeClickQuoteRecord quote =
            tradeFamilyMapper.findClickQuoteByQuoteId(request.getQuoteId());
        if (quote == null) {
            throw new BusinessValidationException(
                "CLICK_QUOTE_NOT_FOUND",
                "点击成交报价不存在"
            );
        }
        MessageRecord application =
            messageMapper.findById(quote.getApplicationMessageInstanceId());
        source.setBusinessCaseId(quote.getBusinessCaseId());
        associate(source, application, quote);
        validateResponse(request, quote, businessCase);

        List<BillRecord> bills = resolveResponseBills(request, quote, businessCase);
        BigDecimal submittedAmount = sumRequestBills(request);
        validateAmount(request, quote, submittedAmount, bills.size());
        boolean clearingFailure = isClearingFailure(
            source,
            request,
            quote,
            submittedAmount
        );
        String dealId = tradeIdService.nextDealId();
        TradeDealRecord deal = createDeal(
            source,
            quote,
            request,
            businessCase,
            dealId,
            submittedAmount
        );
        tradeFamilyMapper.insertDeal(deal);

        if (clearingFailure) {
            return failClearing(
                source,
                request,
                quote,
                businessCase,
                deal,
                dealId
            );
        }
        completeDeal(
            source,
            request,
            quote,
            businessCase,
            deal,
            dealId,
            bills,
            submittedAmount
        );
        return quote.getRemainingAmount().signum() == 0
            ? "trade click deal completed"
            : "trade click deal partially filled";
    }

    /**
     * 校验应答涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。
     *
     * <p>实现要点：检查关键分支；约束不满足时直接抛出带错误码的异常。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param quote 报价对象，类型为 `TradeClickQuoteRecord`，作为“validateResponse”处理的输入。
     * @param businessCase 业务案例对象，类型为 `BusinessCaseRecord`，作为“validateResponse”处理的输入。
     */
    private void validateResponse(
        ParsedXmlMessage request,
        TradeClickQuoteRecord quote,
        BusinessCaseRecord businessCase
    ) {
        if (!"SENT".equals(quote.getQuoteStatus())
            && !"PARTIALLY_FILLED".equals(quote.getQuoteStatus())) {
            throw new BusinessValidationException(
                "CLICK_RESPONSE_STATE_INVALID",
                "点击成交报价不处于可应答状态"
            );
        }
        if (!quote.getQuoteRelId().equals(request.getQuoteRelationId())) {
            throw new BusinessValidationException(
                "CLICK_RESPONSE_RELATION_INVALID",
                "报价修改关联号已失效"
            );
        }
        if (request.getResponseBranch() == null || request.getResponseBranch().trim().isEmpty()) {
            throw new BusinessValidationException(
                "CLICK_RESPONSE_PARTY_INVALID",
                "缺少点击成交应答机构"
            );
        }
        if ("TS03".equals(quote.getTradeScope())
            && quote.getInitiatorBranch().equals(request.getResponseBranch())) {
            throw new BusinessValidationException(
                "CLICK_RESPONSE_PARTY_INVALID",
                "外部交易范围（TS03）不允许原报价机构自行应答成交"
            );
        }
        if ("TS02".equals(quote.getTradeScope())) {
            String initChannel = supportService.channelForParticipant(quote.getInitiatorBranch());
            String respChannel = supportService.channelForParticipant(request.getResponseBranch());
            if (initChannel != null && respChannel != null && !initChannel.equals(respChannel)) {
                throw new BusinessValidationException(
                    "CLICK_INTERNAL_SCOPE_VIOLATION",
                    "内部交易范围（TS02）仅允许同渠道/内部机构应答成交"
                );
            }
        }
        if (!"BT01".equals(request.getTradeBusinessType())
            || !quote.getTradeDirection().equals(request.getTradeDirection())) {
            throw new BusinessValidationException(
                "CLICK_RESPONSE_FAMILY_INVALID",
                "应答业务类型或交易方向与原报价不一致"
            );
        }
        if (request.getTradeBills().isEmpty()) {
            throw new BusinessValidationException(
                "CLICK_RESPONSE_BILLS_MISSING",
                "点击成交应答必须提交票据清单"
            );
        }
    }

    private List<BillRecord> resolveResponseBills(
        ParsedXmlMessage request,
        TradeClickQuoteRecord quote,
        BusinessCaseRecord businessCase
    ) {
        boolean sellQuote = "TDD02".equals(quote.getTradeDirection());
        List<BillRecord> bills = new ArrayList<BillRecord>();
        Map<String, TradeBillRecord> quotedByKey = new HashMap<String, TradeBillRecord>();
        Map<String, TradeBillRecord> quotedByPkg = new HashMap<String, TradeBillRecord>();
        for (TradeBillRecord item : tradeFamilyMapper.findTradeBills(
            "CLICK_QUOTE",
            quote.getId()
        )) {
            quotedByKey.put(billKey(item.getPackageNo(), item.getSubrange()), item);
            quotedByPkg.put(item.getPackageNo(), item);
        }
        String responder = request.getResponseBranch();
        List<TradeBillDetail> ordered = new ArrayList<TradeBillDetail>(request.getTradeBills());
        ordered.sort((left, right) -> billKey(left.getPackageNo(), left.getSubrange())
            .compareTo(billKey(right.getPackageNo(), right.getSubrange())));
        java.util.Set<String> seen = new java.util.HashSet<String>();
        for (TradeBillDetail detail : ordered) {
            String key = billKey(detail.getPackageNo(), detail.getSubrange());
            if (!seen.add(key)) {
                throw new BusinessValidationException(
                    "CLICK_BILL_DUPLICATE",
                    "应答票据清单中存在重复票据：" + detail.getPackageNo()
                );
            }
            if (sellQuote) {
                TradeBillRecord selected = quotedByKey.get(key);
                if (selected == null
                    && (detail.getSubrange() == null || detail.getSubrange().trim().isEmpty()
                        || "0".equals(detail.getSubrange().trim()))) {
                    selected = quotedByPkg.get(detail.getPackageNo());
                }
                if (selected == null || !"ACTIVE".equals(selected.getInstrumentStatus())) {
                    throw new BusinessValidationException(
                        "CLICK_SELECTED_BILL_INVALID",
                        "应答票据不在原卖出报价可成交清单中：" + detail.getPackageNo()
                    );
                }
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
            if (sellQuote) {
                if (!"处理中".equals(bill.getCirculationFlag())) {
                    throw new BusinessValidationException(
                        "BILL_STATE_INVALID",
                        "点击成交复核失败，卖出标的票据已非处理中状态：" + bill.getPackageNo()
                    );
                }
                supportService.validateTradableBill(
                    bill,
                    quote.getBillType(),
                    quote.getSettlementDate(),
                    true,
                    detail.getSubrange(),
                    detail.getFaceAmount()
                );
            } else {
                // 买入报价（TDD01）：应答方作为卖出方提交自有可流通票据
                if (!responder.equals(bill.getCurrentHolderParticipantCode())) {
                    throw new BusinessValidationException(
                        "CLICK_SUBMITTED_BILL_OWNER_INVALID",
                        "买入报价应答提交的票据必须归应答方持有：" + bill.getPackageNo()
                    );
                }
                supportService.validateTradableBill(
                    bill,
                    quote.getBillType(),
                    quote.getSettlementDate(),
                    false,
                    detail.getSubrange(),
                    detail.getFaceAmount()
                );
                if (quote.getDueDateBegin() != null && bill.getDueDate() != null
                    && bill.getDueDate().isBefore(quote.getDueDateBegin())) {
                    throw new BusinessValidationException(
                        "CLICK_BILL_DUE_DATE_INVALID",
                        "票据到期日早于买入报价起始到期日：" + bill.getPackageNo()
                    );
                }
                if (quote.getDueDateEnd() != null && bill.getDueDate() != null
                    && bill.getDueDate().isAfter(quote.getDueDateEnd())) {
                    throw new BusinessValidationException(
                        "CLICK_BILL_DUE_DATE_INVALID",
                        "票据到期日晚于买入报价截止到期日：" + bill.getPackageNo()
                    );
                }
                if (quote.getSettlementDate() != null && bill.getDueDate() != null) {
                    long remDays = java.time.temporal.ChronoUnit.DAYS.between(
                        quote.getSettlementDate(), bill.getDueDate()
                    );
                    if (quote.getTenorDaysBegin() != null && remDays < quote.getTenorDaysBegin()) {
                        throw new BusinessValidationException(
                            "CLICK_BILL_TENOR_INVALID",
                            "票据剩余期限低于买入报价最短期限：" + bill.getPackageNo()
                        );
                    }
                    if (quote.getTenorDaysEnd() != null && remDays > quote.getTenorDaysEnd()) {
                        throw new BusinessValidationException(
                            "CLICK_BILL_TENOR_INVALID",
                            "票据剩余期限超过买入报价最长期限：" + bill.getPackageNo()
                        );
                    }
                }
            }
            bills.add(bill);
        }
        return bills;
    }

    private String billKey(String packageNo, String subrange) {
        return (packageNo == null ? "" : packageNo) + "|" + (subrange == null ? "" : subrange);
    }

    private void validateAmount(
        ParsedXmlMessage request,
        TradeClickQuoteRecord quote,
        BigDecimal submittedAmount,
        int billCount
    ) {
        boolean buyQuote = "TDD01".equals(quote.getTradeDirection());
        BigDecimal remaining = quote.getRemainingAmount();
        if (submittedAmount.signum() <= 0) {
            throw new BusinessValidationException(
                "CLICK_RESPONSE_AMOUNT_INVALID",
                "应答金额必须大于零"
            );
        }
        if ("0".equals(quote.getPartialDeal())) {
            if (buyQuote) {
                // 票交所口径：买入点击报价不允许部分成交时支持 ±5% 金额容差。
                BigDecimal minAllowed = remaining.multiply(new BigDecimal("0.95"))
                    .setScale(2, BigDecimal.ROUND_HALF_UP);
                BigDecimal maxAllowed = remaining.multiply(new BigDecimal("1.05"))
                    .setScale(2, BigDecimal.ROUND_HALF_UP);
                if (submittedAmount.compareTo(minAllowed) < 0
                    || submittedAmount.compareTo(maxAllowed) > 0) {
                    throw new BusinessValidationException(
                        "CLICK_FULL_FILL_REQUIRED",
                        "买入点击报价不允许部分成交，应答金额须在报价金额 ±5% 范围内"
                    );
                }
            } else if (submittedAmount.compareTo(remaining) != 0) {
                throw new BusinessValidationException(
                    "CLICK_FULL_FILL_REQUIRED",
                    "卖出点击报价不允许部分成交，须全额成交"
                );
            }
        } else if (submittedAmount.compareTo(remaining) > 0) {
            throw new BusinessValidationException(
                "CLICK_RESPONSE_AMOUNT_INVALID",
                "应答金额不得超过报价剩余金额"
            );
        }
        if (quote.getMinimumBillAmount() != null) {
            for (TradeBillDetail detail : request.getTradeBills()) {
                if (detail.getFaceAmount() != null
                    && detail.getFaceAmount().compareTo(quote.getMinimumBillAmount()) < 0) {
                    throw new BusinessValidationException(
                        "CLICK_MINIMUM_AMOUNT_INVALID",
                        "单张票据金额低于最小单张票面金额：" + detail.getPackageNo()
                    );
                }
            }
        }
        if (request.getDraftNumber() != null && request.getDraftNumber() != billCount) {
            throw new BusinessValidationException(
                "CLICK_DRAFT_NUMBER_MISMATCH",
                "报价张数与票据清单数量不一致"
            );
        }
        if (request.getTradeSumAmount() != null
            && request.getTradeSumAmount().compareTo(submittedAmount) != 0) {
            throw new BusinessValidationException(
                "CLICK_SUM_AMOUNT_MISMATCH",
                "应答汇总金额（SumAmt=" + request.getTradeSumAmount()
                    + "）与票据明细金额合计（" + submittedAmount + "）不一致"
            );
        }
        if (request.getPayInterest() != null && request.getTradeSetAmount() != null) {
            BigDecimal expectedSet = submittedAmount.subtract(request.getPayInterest());
            if (request.getTradeSetAmount().subtract(expectedSet).abs()
                .compareTo(new BigDecimal("0.01")) > 0) {
                throw new BusinessValidationException(
                    "CLICK_SETTLEMENT_FORMULA_MISMATCH",
                    "点击成交应答结算金额必须等于 SumAmt - PayInt"
                );
            }
        }
    }

    /**
     * 判断`isClearingFailure`条件并返回布尔结论，不修改任何业务状态。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param quote 报价对象，类型为 `TradeClickQuoteRecord`，作为“isClearingFailure”处理的输入。
     * @param amount 需要按金融精度处理的金额。
     *
     * @return 条件成立或目标命中时返回 `true`，否则返回 `false`。
     */
    private boolean isClearingFailure(
        MessageRecord source,
        ParsedXmlMessage request,
        TradeClickQuoteRecord quote,
        BigDecimal amount
    ) {
        if ("FAILED".equals(request.getExtensions().get("SimulatorClearingResult"))) {
            return true;
        }
        ScenarioRuleRecord rule = simulationMapper.findMatchingScenarioRule(
            source.getMessageCode(),
            "TRADE_CLICK",
            source.getSenderParticipantCode(),
            amount
        );
        return rule != null && "CLEARING_FAIL".equals(rule.getAction());
    }

    /**
     * 生成成交所需的业务对象、XML 片段或执行结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param quote 报价对象，类型为 `TradeClickQuoteRecord`，作为“createDeal”处理的输入。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param businessCase 业务案例对象，类型为 `BusinessCaseRecord`，作为“createDeal”处理的输入。
     * @param dealId 成交业务标识。
     * @param amount 需要按金融精度处理的金额。
     *
     * @return 返回读取、创建或更新后的 `TradeDealRecord` 记录。
     */
    private TradeDealRecord createDeal(
        MessageRecord source,
        TradeClickQuoteRecord quote,
        ParsedXmlMessage request,
        BusinessCaseRecord businessCase,
        String dealId,
        BigDecimal amount
    ) {
        boolean sellQuote = "TDD02".equals(quote.getTradeDirection());
        TradeDealRecord deal = new TradeDealRecord();
        deal.setBusinessCaseId(businessCase.getId());
        deal.setTradeObjectType("CLICK_QUOTE");
        deal.setTradeObjectId(quote.getId());
        deal.setDealId(dealId);
        deal.setTradeType("TT03");
        deal.setBusinessType("BT01");
        deal.setSellerBranch(sellQuote
            ? quote.getInitiatorBranch() : request.getResponseBranch());
        deal.setBuyerBranch(sellQuote
            ? request.getResponseBranch() : quote.getInitiatorBranch());
        deal.setSellerUser(sellQuote
            ? quote.getInitiatorUser() : request.getResponseUser());
        deal.setBuyerUser(sellQuote
            ? request.getResponseUser() : quote.getInitiatorUser());
        deal.setDealAmount(amount);
        deal.setSettlementAmount(request.getTradeSetAmount() == null
            ? amount : request.getTradeSetAmount());
        deal.setFirstSettlementDate(quote.getSettlementDate());
        deal.setTradeRate(quote.getTradeRate());
        deal.setSettlementMode(quote.getSettlementMode());
        deal.setClearType(quote.getClearType());
        deal.setClearingStatus("CLEARING");
        deal.setDealStatus("CLEARING");
        deal.setResponseMessageInstanceId(source.getId());
        return deal;
    }

    private void completeDeal(
        MessageRecord source,
        ParsedXmlMessage request,
        TradeClickQuoteRecord quote,
        BusinessCaseRecord businessCase,
        TradeDealRecord deal,
        String dealId,
        List<BillRecord> bills,
        BigDecimal submittedAmount
    ) {
        boolean sellQuote = "TDD02".equals(quote.getTradeDirection());
        String seller = sellQuote ? quote.getInitiatorBranch() : request.getResponseBranch();
        String buyer = sellQuote ? request.getResponseBranch() : quote.getInitiatorBranch();
        String buyerChannel = supportService.channelForParticipant(buyer);
        if (buyerChannel == null || buyerChannel.trim().isEmpty()) {
            buyerChannel = buyer;
        }
        String buyerIdentifier = buyer;
        List<BillRecord> updatedBills = new ArrayList<BillRecord>();
        for (BillRecord bill : bills) {
            orchestrationService.transitionBill(
                source,
                bill,
                businessCase,
                "已收票",
                "可流通",
                bill.getTransferabilityMark(),
                buyer,
                buyerIdentifier,
                buyerChannel,
                "TRADE_CLICK_ACCEPTED",
                "trade-counterparty"
            );
            updatedBills.add(businessMapper.findBillById(bill.getId()));
            if (sellQuote) {
                tradeFamilyMapper.updateTradeBillStatusByPackage(
                    "CLICK_QUOTE",
                    quote.getId(),
                    bill.getPackageNo(),
                    supportService.defaultRange(bill),
                    "FILLED"
                );
            } else {
                TradeBillDetail matchedDetail = new TradeBillDetail();
                for (TradeBillDetail candidate : request.getTradeBills()) {
                    if (bill.getPackageNo().equals(candidate.getPackageNo())) {
                        matchedDetail = candidate;
                        break;
                    }
                }
                tradeFamilyMapper.insertTradeBill(
                    supportService.instrument(
                        "CLICK_QUOTE",
                        quote.getId(),
                        bill,
                        matchedDetail,
                        "FILLED"
                    )
                );
            }
        }
        BigDecimal filled = quote.getFilledAmount().add(submittedAmount);
        BigDecimal remaining = quote.getSumAmount().subtract(filled);
        if (remaining.signum() < 0) {
            remaining = BigDecimal.ZERO;
        }
        quote.setResponderBranch(request.getResponseBranch());
        quote.setResponderUser(request.getResponseUser());
        quote.setFilledAmount(filled);
        quote.setRemainingAmount(remaining);
        quote.setDealId(dealId);
        quote.setClearingStatus("COMPLETED");
        if (sellQuote) {
            if (remaining.signum() > 0) {
                recalculateRemainingSellQuoteAggregates(quote);
            } else {
                quote.setDraftNumber(0);
                quote.setPayInterest(BigDecimal.ZERO.setScale(2, BigDecimal.ROUND_HALF_UP));
                quote.setSettlementAmount(BigDecimal.ZERO.setScale(2, BigDecimal.ROUND_HALF_UP));
            }
        }
        quote.setQuoteStatus(remaining.signum() == 0 ? "FILLED" : "PARTIALLY_FILLED");
        quote.setResponseMessageInstanceId(source.getId());
        tradeFamilyMapper.updateClickQuote(quote);
        tradeFamilyMapper.updateDealClearing(
            deal.getId(),
            "COMPLETED",
            "COMPLETED",
            null,
            source.getId()
        );
        messageMapper.markProcessed(
            source.getId(),
            "COMPLETED",
            remaining.signum() == 0
                ? "TRADE_CLICK_FILLED" : "TRADE_CLICK_PARTIALLY_FILLED",
            properties.getSuccessCode(),
            businessCase.getId()
        );
        supportService.confirmTo(
            source,
            request,
            quote.getQuoteId(),
            "BT01",
            remaining.signum() == 0 ? "点击成交已完成" : "点击成交部分成交",
            supportService.senderChannelFor(source)
        );
        generateDealNotices(source, request, quote, businessCase, dealId, bills, submittedAmount);
        String deliveryOrderNo = settlementSupportService.emitTradeCas001(
            source,
            source.getCorrelationId(),
            businessCase.getId(),
            dealId,
            "RE1011",
            quote.getSettlementMode(),
            quote.getClearType(),
            request.getTradeSetAmount() != null ? request.getTradeSetAmount() : submittedAmount,
            request.getPayInterest(),
            updatedBills,
            seller,
            buyer,
            true,
            null
        );
        settlementSupportService.emitCim025ForBills(
            source,
            null,
            null,
            deliveryOrderNo,
            source.getCorrelationId(),
            businessCase.getId(),
            buyer,
            updatedBills
        );
        if (remaining.signum() == 0) {
            generateStatus(source, quote, "OS04");
            orchestrationService.updateBusinessCase(
                businessCase,
                "COMPLETED",
                "TRADE_CLICK_FILLED"
            );
        } else {
            generateUpdatedForward(source, quote, businessCase);
            orchestrationService.updateBusinessCase(
                businessCase,
                "PARTIALLY_FILLED",
                "WAIT_TRADE_CLICK_REMAINING"
            );
        }
        completeTask(businessCase, "COMPLETED");
    }

    /**
     * 卖方点击成交发生部分成交后，按剩余 ACTIVE 票据重新汇总张数、利息、结算金额、加权平均期限与收益率，
     * 防止二次转发的 CES.029.002 误携带已成交批次的统计值。
     */
    private void recalculateRemainingSellQuoteAggregates(TradeClickQuoteRecord quote) {
        List<TradeBillRecord> allBills = tradeFamilyMapper.findTradeBills("CLICK_QUOTE", quote.getId());
        int activeCount = 0;
        BigDecimal totalFace = BigDecimal.ZERO;
        BigDecimal totalPayInt = BigDecimal.ZERO;
        BigDecimal totalSetAmt = BigDecimal.ZERO;
        BigDecimal weightedDays = BigDecimal.ZERO;
        BigDecimal rate = quote.getTradeRate() == null ? BigDecimal.ZERO : quote.getTradeRate();
        for (TradeBillRecord item : allBills) {
            if (!"ACTIVE".equals(item.getInstrumentStatus())) {
                continue;
            }
            activeCount++;
            BigDecimal face = item.getFaceAmount() == null ? BigDecimal.ZERO : item.getFaceAmount();
            int days = item.getTenorDays() != null && item.getTenorDays() > 0 ? item.getTenorDays() : 1;
            BigDecimal payInt = item.getPayInterest() != null
                ? item.getPayInterest()
                : face.multiply(rate).multiply(BigDecimal.valueOf(days))
                    .divide(BigDecimal.valueOf(360), 2, BigDecimal.ROUND_HALF_UP);
            BigDecimal setAmt = item.getSettlementAmount() != null
                ? item.getSettlementAmount()
                : face.subtract(payInt);
            totalFace = totalFace.add(face);
            totalPayInt = totalPayInt.add(payInt);
            totalSetAmt = totalSetAmt.add(setAmt);
            weightedDays = weightedDays.add(face.multiply(BigDecimal.valueOf(days)));
        }
        quote.setDraftNumber(activeCount);
        quote.setPayInterest(totalPayInt);
        quote.setSettlementAmount(totalSetAmt);
        int avgDays = totalFace.signum() > 0
            ? Math.max(1, weightedDays.divide(totalFace, 0, BigDecimal.ROUND_HALF_UP).intValue())
            : 1;
        quote.setTenorAverageDays(avgDays);
        quote.setYieldRate(supportService.computeYieldRate(totalFace, totalSetAmt, avgDays, rate));
    }

    private String failClearing(
        MessageRecord source,
        ParsedXmlMessage request,
        TradeClickQuoteRecord quote,
        BusinessCaseRecord businessCase,
        TradeDealRecord deal,
        String dealId
    ) {
        boolean hasPriorFills = quote.getFilledAmount() != null
            && quote.getFilledAmount().signum() > 0;
        if (!hasPriorFills) {
            releaseBills(source, quote, businessCase);
            quote.setQuoteStatus("TERMINATED");
        } else {
            quote.setQuoteStatus("PARTIALLY_FILLED");
        }
        quote.setClearingStatus("CLEARING_FAILED");
        quote.setDealId(dealId);
        quote.setResponseMessageInstanceId(source.getId());
        tradeFamilyMapper.updateClickQuote(quote);
        tradeFamilyMapper.updateDealClearing(
            deal.getId(),
            "CLEARING_FAILED",
            "FAILED",
            "付款方资金不足或清算时点已过",
            source.getId()
        );
        supportService.failTo(
            source,
            request,
            quote.getQuoteId(),
            "BT01",
            "TRADE_CLEARING_FAILED",
            "付款方资金不足或清算时点已过",
            supportService.senderChannelFor(source)
        );
        if (!hasPriorFills) {
            generateStatus(source, quote, "OS02");
            orchestrationService.updateBusinessCase(
                businessCase,
                "REJECTED",
                "TRADE_CLEARING_FAILED"
            );
        }
        completeTask(businessCase, "REJECTED");
        return "rejected: simulated clearing failure";
    }

    private void releaseBills(
        MessageRecord source,
        TradeClickQuoteRecord quote,
        BusinessCaseRecord businessCase
    ) {
        for (TradeBillRecord selected : tradeFamilyMapper.findTradeBills(
            "CLICK_QUOTE",
            quote.getId()
        )) {
            if (!"ACTIVE".equals(selected.getInstrumentStatus())) {
                continue;
            }
            BillRecord bill = supportService.lockBill(
                businessMapper,
                selected.getPackageNo(),
                selected.getSubrange()
            );
            if (bill != null && "处理中".equals(bill.getCirculationFlag())) {
                orchestrationService.transitionBill(
                    source,
                    bill,
                    businessCase,
                    bill.getBillStatus(),
                    "可流通",
                    bill.getTransferabilityMark(),
                    bill.getCurrentHolderParticipantCode(),
                    bill.getCurrentHolderParticipantIdentifier(),
                    bill.getCurrentHolderChannelCode(),
                    "TRADE_CLICK_CLEARING_FAILED",
                    "trade-counterparty"
                );
            }
            tradeFamilyMapper.updateTradeBillStatus(selected.getId(), "RELEASED");
        }
    }

    private void generateStatus(
        MessageRecord source,
        TradeClickQuoteRecord quote,
        String quoteStatus
    ) {
        String targetChannel = quoteInitiatorChannel(quote);
        boolean internal = properties.isInternalSimulatedTarget(targetChannel);
        String messageId = messageIdService.nextExchangeMessageId();
        MessageRecord notice = messageRecorder.recordGenerated(
            "CES.032.002",
            xmlWriter.clickStatus(
                messageId,
                LocalDateTime.now(clock),
                quote,
                quoteStatus
            ),
            headerFactory.outgoing(
                "CES.032.002",
                messageId,
                properties.getExchangeChannelCode(),
                targetChannel,
                targetChannel,
                supportService.senderChannelFor(source),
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

    private void generateUpdatedForward(
        MessageRecord source,
        TradeClickQuoteRecord quote,
        BusinessCaseRecord businessCase
    ) {
        quote.setForwardNumber(quote.getForwardNumber() + 1);
        tradeFamilyMapper.updateClickQuote(quote);
        List<TradeBillRecord> activeBills = new ArrayList<TradeBillRecord>();
        for (TradeBillRecord bill : tradeFamilyMapper.findTradeBills("CLICK_QUOTE", quote.getId())) {
            if ("ACTIVE".equals(bill.getInstrumentStatus())) {
                activeBills.add(bill);
            }
        }
        String targetChannel = quoteInitiatorChannel(quote);
        boolean internal = properties.isInternalSimulatedTarget(targetChannel);
        String messageId = messageIdService.nextExchangeMessageId();
        MessageRecord forward = messageRecorder.recordGenerated(
            "CES.029.002",
            xmlWriter.clickForward(
                messageId,
                LocalDateTime.now(clock),
                quote,
                activeBills
            ),
            headerFactory.outgoing(
                "CES.029.002",
                messageId,
                properties.getExchangeChannelCode(),
                targetChannel,
                targetChannel,
                supportService.senderChannelFor(source),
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
            outboxService.enqueueToA(forward, 5);
        }
    }

    private void generateDealNotices(
        MessageRecord source,
        ParsedXmlMessage request,
        TradeClickQuoteRecord quote,
        BusinessCaseRecord businessCase,
        String dealId,
        List<BillRecord> bills,
        BigDecimal dealAmount
    ) {
        boolean sellQuote = "TDD02".equals(quote.getTradeDirection());
        String sellerBranch = sellQuote ? quote.getInitiatorBranch() : request.getResponseBranch();
        String sellerUser = sellQuote ? quote.getInitiatorUser() : request.getResponseUser();
        String buyerBranch = sellQuote ? request.getResponseBranch() : quote.getInitiatorBranch();
        String buyerUser = sellQuote ? request.getResponseUser() : quote.getInitiatorUser();
        List<TradeBillRecord> tradeBills = new ArrayList<TradeBillRecord>();
        for (BillRecord bill : bills) {
            TradeBillDetail matched = findRequestDetail(request, bill);
            tradeBills.add(supportService.instrument(
                "CLICK_QUOTE",
                quote.getId(),
                bill,
                matched,
                "FILLED"
            ));
        }
        BigDecimal payInterest = request.getPayInterest() != null
            ? request.getPayInterest() : sumInterest(tradeBills);
        BigDecimal setAmt = request.getTradeSetAmount() != null
            ? request.getTradeSetAmount() : dealAmount.subtract(payInterest);
        Integer tenorDays = request.getTenorAverageDays() != null
            ? request.getTenorAverageDays() : weightedTenor(tradeBills);
        BigDecimal yieldRate = request.getYieldRate() != null
            ? request.getYieldRate()
            : supportService.computeYieldRate(dealAmount, setAmt, tenorDays, quote.getTradeRate());
        sendClickDealNotice(
            source, quote, businessCase, dealId, tradeBills,
            sellerBranch, sellerUser, buyerBranch, buyerUser,
            dealAmount, payInterest, setAmt, tenorDays, yieldRate, false
        );
        if (!sellerBranch.equals(buyerBranch)) {
            sendClickDealNotice(
                source, quote, businessCase, dealId, tradeBills,
                sellerBranch, sellerUser, buyerBranch, buyerUser,
                dealAmount, payInterest, setAmt, tenorDays, yieldRate, true
            );
        }
    }

    private void sendClickDealNotice(
        MessageRecord source,
        TradeClickQuoteRecord quote,
        BusinessCaseRecord businessCase,
        String dealId,
        List<TradeBillRecord> tradeBills,
        String sellerBranch,
        String sellerUser,
        String buyerBranch,
        String buyerUser,
        BigDecimal dealAmount,
        BigDecimal payInterest,
        BigDecimal setAmt,
        Integer tenorDays,
        BigDecimal yieldRate,
        boolean receiverIsBuyer
    ) {
        String targetBranch = receiverIsBuyer ? buyerBranch : sellerBranch;
        String targetChannel = supportService.channelForParticipant(targetBranch);
        if (targetChannel == null || targetChannel.isEmpty()) {
            targetChannel = quoteInitiatorChannel(quote);
        }
        boolean internal = properties.isInternalSimulatedTarget(targetChannel);
        String messageId = messageIdService.nextExchangeMessageId();
        MessageRecord notice = messageRecorder.recordGenerated(
            "CES.003.002",
            xmlWriter.clickDealNotice(
                messageId,
                LocalDateTime.now(clock),
                quote,
                tradeBills,
                dealId,
                sellerBranch,
                sellerUser,
                buyerBranch,
                buyerUser,
                dealAmount,
                payInterest,
                setAmt,
                tenorDays,
                yieldRate,
                receiverIsBuyer
            ),
            headerFactory.outgoing(
                "CES.003.002",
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
            businessCase.getId(),
            "EXCHANGE",
            supportService.logicalDirectionTo(targetChannel),
            internal ? "COMPLETED" : "GENERATED"
        );
        if (!internal) {
            outboxService.enqueueToA(notice, 4);
        }
    }

    private TradeBillDetail findRequestDetail(ParsedXmlMessage request, BillRecord bill) {
        String expectedRange = supportService.defaultRange(bill);
        for (TradeBillDetail detail : request.getTradeBills()) {
            if (bill.getPackageNo().equals(detail.getPackageNo())
                && (detail.getSubrange() == null || expectedRange.equals(detail.getSubrange()))) {
                return detail;
            }
        }
        return new TradeBillDetail();
    }

    /**
     * 解析点击成交报价发起方的业务办理渠道。
     *
     * <p>实现要点：把报价发起分支机构按静态配置或已报备参与者映射为渠道；
     * 无法解析时回退配置渠道，保证通知至少可投递。
     *
     * @param quote 点击成交报价。
     *
     * @return 报价发起方渠道代码。
     */
    private String quoteInitiatorChannel(TradeClickQuoteRecord quote) {
        String channel = supportService.channelForParticipant(
            quote.getInitiatorBranch()
        );
        if (channel == null || channel.trim().isEmpty()) {
            return properties.getParticipantA().getChannelCode();
        }
        return channel;
    }

    /**
     * 读取票据集合，供当前业务判断或响应组装使用。
     *
     * <p>实现要点：使用行锁或锁定查询取得当前业务记录，为并发状态变更建立一致性基础。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param quote 报价对象，类型为 `TradeClickQuoteRecord`，作为“selectBills”处理的输入。
     * @param responderBranch responder分支机构字符串值，具体格式由对应协议字段约束。
     * @param fillPackageNo 补齐packageno号码。
     *
     * @return 返回交易票据记录结果列表；空集合表示查询成功但无匹配记录。
     */
    private List<TradeBillRecord> selectBills(
        TradeClickQuoteRecord quote,
        String responderBranch,
        String fillPackageNo
    ) {
        List<TradeBillRecord> selected = new ArrayList<TradeBillRecord>();
        if ("TDD02".equals(quote.getTradeDirection())) {
            for (TradeBillRecord bill : tradeFamilyMapper.findTradeBills(
                "CLICK_QUOTE",
                quote.getId()
            )) {
                if (!"ACTIVE".equals(bill.getInstrumentStatus())) {
                    continue;
                }
                if (fillPackageNo == null || fillPackageNo.equals(bill.getPackageNo())) {
                    selected.add(bill);
                }
            }
        } else {
            String packageNo = fillPackageNo == null
                ? firstHolderBill(responderBranch) : fillPackageNo;
            BillRecord bill = businessMapper.findBillForUpdate(packageNo);
            if (bill == null) {
                throw new BusinessValidationException(
                    "BILL_NOT_FOUND",
                    "应答方无可提交票据：" + packageNo
                );
            }
            TradeBillDetail detail = new TradeBillDetail();
            java.time.LocalDate setDate = quote.getSettlementDate() == null
                ? java.time.LocalDate.now(clock) : quote.getSettlementDate();
            java.time.LocalDate matDate = bill.getDueDate() == null
                ? setDate.plusDays(100) : bill.getDueDate();
            int tenorDays = Math.max(
                1,
                (int) java.time.temporal.ChronoUnit.DAYS.between(setDate, matDate)
            );
            BigDecimal rate = quote.getTradeRate() == null
                ? new BigDecimal("0.02") : quote.getTradeRate();
            BigDecimal payInt = bill.getFaceAmount().multiply(rate)
                .multiply(BigDecimal.valueOf(tenorDays))
                .divide(BigDecimal.valueOf(360), 2, BigDecimal.ROUND_HALF_UP);
            if (payInt.compareTo(bill.getFaceAmount()) >= 0) {
                payInt = new BigDecimal("0.01");
            }
            detail.setPackageNo(bill.getPackageNo());
            detail.setSubrange(supportService.defaultRange(bill));
            detail.setFaceAmount(bill.getFaceAmount());
            detail.setStandardAmount(bill.getStandardAmount());
            detail.setDueDate(bill.getDueDate());
            detail.setMaturityDate(matDate);
            detail.setTenorDays(tenorDays);
            detail.setPayInterest(payInt);
            detail.setSettlementAmount(bill.getFaceAmount().subtract(payInt));
            selected.add(supportService.instrument(
                "CLICK_RESPONSE",
                quote.getId(),
                bill,
                detail,
                "ACTIVE"
            ));
        }
        if (selected.isEmpty()) {
            throw new BusinessValidationException(
                "CLICK_RESPONSE_BILLS_EMPTY",
                "没有可用于点击成交的票据"
            );
        }
        return selected;
    }

    /**
     * 确定持票人票据的规范值，处理空值、优先级或匹配关系。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param participantCode 参与者代码字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String firstHolderBill(String participantCode) {
        BillRecord bill = businessMapper.findFirstTransferableBill(participantCode);
        if (bill == null) {
            throw new BusinessValidationException(
                "BILL_NOT_FOUND",
                "应答方无可提交票据"
            );
        }
        return bill.getPackageNo();
    }

    /**
     * 计算或汇总请求票据集合，使用项目约定的金额、比例和计息精度。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     *
     * @return 返回按金融精度计算的金额。
     */
    private BigDecimal sumRequestBills(ParsedXmlMessage request) {
        BigDecimal sum = BigDecimal.ZERO;
        for (TradeBillDetail bill : request.getTradeBills()) {
            if (bill.getFaceAmount() == null) {
                throw new BusinessValidationException(
                    "CLICK_RESPONSE_BILL_AMOUNT_MISSING",
                    "应答票据必须填写金额"
                );
            }
            sum = sum.add(bill.getFaceAmount());
        }
        return sum;
    }

    /**
     * 计算或汇总`Face`，使用项目约定的金额、比例和计息精度。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * @param bills 待处理的b集合。
     *
     * @return 返回按金融精度计算的金额。
     */
    private BigDecimal sumFace(List<TradeBillRecord> bills) {
        BigDecimal result = BigDecimal.ZERO;
        for (TradeBillRecord bill : bills) {
            result = result.add(bill.getFaceAmount());
        }
        return result;
    }

    /**
     * 计算或汇总利息，使用项目约定的金额、比例和计息精度。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * @param bills 待处理的b集合。
     *
     * @return 返回按金融精度计算的金额。
     */
    private BigDecimal sumInterest(List<TradeBillRecord> bills) {
        BigDecimal result = BigDecimal.ZERO;
        for (TradeBillRecord bill : bills) {
            result = result.add(bill.getPayInterest() == null
                ? BigDecimal.ZERO : bill.getPayInterest());
        }
        return result;
    }

    /**
     * 计算或汇总结算，使用项目约定的金额、比例和计息精度。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * @param bills 待处理的b集合。
     *
     * @return 返回按金融精度计算的金额。
     */
    private BigDecimal sumSettlement(List<TradeBillRecord> bills) {
        BigDecimal result = BigDecimal.ZERO;
        for (TradeBillRecord bill : bills) {
            result = result.add(bill.getSettlementAmount() == null
                ? bill.getFaceAmount() : bill.getSettlementAmount());
        }
        return result;
    }

    /**
     * 计算或汇总`Tenor`，使用项目约定的金额、比例和计息精度。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * @param bills 待处理的b集合。
     *
     * @return 返回计算得到的数量、序号或汇总值。
     */
    private int weightedTenor(List<TradeBillRecord> bills) {
        if (bills.isEmpty()) {
            return 0;
        }
        BigDecimal weighted = BigDecimal.ZERO;
        BigDecimal total = BigDecimal.ZERO;
        for (TradeBillRecord bill : bills) {
            int tenor = bill.getTenorDays() == null ? 0 : bill.getTenorDays();
            weighted = weighted.add(bill.getFaceAmount().multiply(BigDecimal.valueOf(tenor)));
            total = total.add(bill.getFaceAmount());
        }
        return total.signum() == 0
            ? 0
            : weighted.divide(total, 0, BigDecimal.ROUND_HALF_UP).intValue();
    }

    /**
     * 处理`associate`涉及的主数据、权属或并发状态变更。
     *
     * <p>实现要点：按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突；保存报文实例、父子关系或业务案例关联，形成可追踪证据。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param application 申请对象，类型为 `MessageRecord`，作为“associate”处理的输入。
     * @param quote 报价对象，类型为 `TradeClickQuoteRecord`，作为“associate”处理的输入。
     */
    private void associate(
        MessageRecord source,
        MessageRecord application,
        TradeClickQuoteRecord quote
    ) {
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

    /**
     * 更新任务相关的业务状态、关系或处理结果。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * @param businessCase 业务案例对象，类型为 `BusinessCaseRecord`，作为“completeTask”处理的输入。
     * @param status 需要写入或查询的业务状态。
     */
    private void completeTask(BusinessCaseRecord businessCase, String status) {
        ApprovalTaskRecord task =
            simulationMapper.findApprovalTaskByBusinessCase(businessCase.getId());
        if (task != null) {
            simulationMapper.completeApprovalTask(task.getId(), status, null);
        }
    }
}
