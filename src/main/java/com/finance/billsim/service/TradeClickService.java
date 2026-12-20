package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BusinessCaseRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.TradeBillDetail;
import com.finance.billsim.domain.TradeBillRecord;
import com.finance.billsim.domain.TradeClickQuoteRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.TradeFamilyMapper;
import com.finance.billsim.protocol.ParsedXmlMessage;
import com.finance.billsim.protocol.TradeFamilyXmlWriter;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 点击成交报价与票据范围锁定。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `businessMapper`、`messageMapper`、`tradeFamilyMapper`、`tradeIdService`、`supportService`、`xmlWriter`、`messageRecorder`、`messageIdService`；主要入口包括 `TradeClickService`、`supports`、`handle`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class TradeClickService implements MessageHandler {
    private final BusinessMapper businessMapper;
    private final MessageMapper messageMapper;
    private final TradeFamilyMapper tradeFamilyMapper;
    private final TradeIdService tradeIdService;
    private final TradeSupportService supportService;
    private final TradeFamilyXmlWriter xmlWriter;
    private final MessageRecorder messageRecorder;
    private final MessageIdService messageIdService;
    private final TransportHeaderFactory headerFactory;
    private final OutboxService outboxService;
    private final ApprovalOrchestrationService orchestrationService;
    private final ApprovalPolicyService approvalPolicyService;
    private final TradeClickResponseService responseService;
    private final SimulatorProperties properties;
    private final Clock clock;

    /**
     * 构造 `TradeClickService` 并保存运行期协作者。注入内容包括：业务持久化接口，用于读取或写入相关表、报文持久化接口，用于读取或写入相关表、交易family持久化接口，用于读取或写入相关表、交易id业务组件，用于完成对应的校验、编排或持久化、support业务组件，用于完成对应的校验、编排或持久化、XML 报文体生成组件，按 XSD 顺序构造字段、留痕组件，用于保存报文、状态或协议失败现场、报文id业务组件，用于完成对应的校验、编排或持久化、传输报文头工厂，用于生成方向、参与机构和关联报文信息、待发送箱业务组件，用于完成对应的校验、编排或持久化、orchestration业务组件，用于完成对应的校验、编排或持久化、审批policy业务组件，用于完成对应的校验、编排或持久化、应答业务组件，用于完成对应的校验、编排或持久化、properties对象，类型为 `SimulatorProperties`，作为“TradeClickService”处理的输入、统一业务时钟，测试可注入固定时间
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param businessMapper 业务持久化接口，用于读取或写入相关表。
     * @param messageMapper 报文持久化接口，用于读取或写入相关表。
     * @param tradeFamilyMapper 交易family持久化接口，用于读取或写入相关表。
     * @param tradeIdService 交易id业务组件，用于完成对应的校验、编排或持久化。
     * @param supportService support业务组件，用于完成对应的校验、编排或持久化。
     * @param xmlWriter XML 报文体生成组件，按 XSD 顺序构造字段。
     * @param messageRecorder 留痕组件，用于保存报文、状态或协议失败现场。
     * @param messageIdService 报文id业务组件，用于完成对应的校验、编排或持久化。
     * @param headerFactory 传输报文头工厂，用于生成方向、参与机构和关联报文信息。
     * @param outboxService 待发送箱业务组件，用于完成对应的校验、编排或持久化。
     * @param orchestrationService orchestration业务组件，用于完成对应的校验、编排或持久化。
     * @param approvalPolicyService 审批policy业务组件，用于完成对应的校验、编排或持久化。
     * @param responseService 应答业务组件，用于完成对应的校验、编排或持久化。
     * @param properties properties对象，类型为 `SimulatorProperties`，作为“TradeClickService”处理的输入。
     * @param clock 统一业务时钟，测试可注入固定时间。
     */
    public TradeClickService(
        BusinessMapper businessMapper,
        MessageMapper messageMapper,
        TradeFamilyMapper tradeFamilyMapper,
        TradeIdService tradeIdService,
        TradeSupportService supportService,
        TradeFamilyXmlWriter xmlWriter,
        MessageRecorder messageRecorder,
        MessageIdService messageIdService,
        TransportHeaderFactory headerFactory,
        OutboxService outboxService,
        ApprovalOrchestrationService orchestrationService,
        ApprovalPolicyService approvalPolicyService,
        @Lazy TradeClickResponseService responseService,
        SimulatorProperties properties,
        Clock clock
    ) {
        this.businessMapper = businessMapper;
        this.messageMapper = messageMapper;
        this.tradeFamilyMapper = tradeFamilyMapper;
        this.tradeIdService = tradeIdService;
        this.supportService = supportService;
        this.xmlWriter = xmlWriter;
        this.messageRecorder = messageRecorder;
        this.messageIdService = messageIdService;
        this.headerFactory = headerFactory;
        this.outboxService = outboxService;
        this.orchestrationService = orchestrationService;
        this.approvalPolicyService = approvalPolicyService;
        this.responseService = responseService;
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
        return "CES.028.002".equals(messageCode)
            || "CES.031.002".equals(messageCode);
    }

    /**
     * 处理点击成交询价报文：完成处理器特有的业务校验、状态/关系持久化，并协调确认、转发、详情或最终应答；公共协议边界已由入站入口完成。
     *
     * <p>实现要点：先校验输入、业务主体、票据状态或权限，失败时停止处理；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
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
        if ("CES.031.002".equals(source.getMessageCode())) {
            return cancel(source, request);
        }
        TradeClickQuoteRecord quote = null;
        try {
            validateQuote(request);
            // 票交所 TdDirection 码表：TDD02=卖出（须附票据清单并锁票），TDD01=买入（无票据清单）。
            List<BillRecord> sellerBills = "TDD02".equals(request.getTradeDirection())
                ? lockSellerBills(request) : new ArrayList<BillRecord>();
            String counterparty = supportService.counterpartyFor(source, null);
            SimulatorProperties.Participant counterpartyConfig =
                supportService.requireCounterparty(counterparty);
            boolean sameParticipant = request.getSelfBranch().equals(counterparty);
            String quoteId = tradeIdService.nextClickQuoteId();
            BusinessCaseRecord businessCase = orchestrationService.openCase(
                source,
                "TRADE_CLICK",
                "TRADE_CLICK:" + quoteId,
                counterpartyConfig.getChannelCode()
            );
            source.setBusinessCaseId(businessCase.getId());
            quote = createQuote(
                source,
                request,
                businessCase,
                quoteId,
                sellerBills
            );
            supportService.saveBills(
                "CLICK_QUOTE",
                quote.getId(),
                request,
                sellerBills,
                "ACTIVE"
            );
            supportService.confirm(
                source,
                request,
                quoteId,
                "BT01",
                "转贴现点击成交报价已受理"
            );
            generateForward(
                source,
                request,
                quote,
                counterpartyConfig,
                sameParticipant
            );
            messageMapper.markProcessed(
                source.getId(),
                "COMPLETED",
                "TRADE_CLICK_QUOTE_SENT",
                properties.getSuccessCode(),
                businessCase.getId()
            );
            orchestrationService.updateBusinessCase(
                businessCase,
                "QUOTE_SENT",
                "WAIT_TRADE_CLICK_RESPONSE"
            );
            if ("0".equals(request.getExtensions().get("SimulatorAutoRespond"))) {
                return "trade click quote sent: " + quoteId;
            }
            ApprovalDecision decision = approvalPolicyService.plan(
                source,
                request,
                "TRADE_CLICK",
                businessCase,
                counterpartyConfig.getChannelCode(),
                sameParticipant
            );
            if (!decision.isImmediate()) {
                orchestrationService.updateBusinessCase(
                    businessCase,
                    "ACCEPTANCE_PENDING",
                    "WAIT_TRADE_CLICK_RESPONSE"
                );
                return "trade click quote waiting: " + decision.getReason();
            }
            if ("AUTO_REJECT".equals(decision.getReason())) {
                return "trade click quote sent; counterparty declined to submit";
            }
            InboundResult result = responseService.respondAutomatically(
                source,
                businessCase,
                quote,
                "CLEARING_FAIL".equals(decision.getReason()),
                null
            );
            return result.getResultMessage();
        } catch (BusinessValidationException exception) {
            supportService.fail(
                source,
                request,
                quote == null ? request.getQuoteId() : quote.getQuoteId(),
                "BT01",
                exception.getCode(),
                exception.getMessage()
            );
            return "rejected: " + exception.getMessage();
        }
    }

    /**
     * 判断撤销条件并返回布尔结论，不修改任何业务状态。
     *
     * <p>实现要点：检查关键分支；约束不满足时直接抛出带错误码的异常；读取处理所需的票据、报文、业务案例或交易关系；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突；保存报文实例、父子关系或业务案例关联，形成可追踪证据。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String cancel(MessageRecord source, ParsedXmlMessage request) {
        try {
            TradeClickQuoteRecord initialQuote =
                tradeFamilyMapper.findClickQuoteByQuoteId(request.getQuoteId());
            if (initialQuote == null) {
                throw new BusinessValidationException(
                    "CLICK_QUOTE_NOT_FOUND",
                    "点击成交报价不存在"
                );
            }
            // 先锁业务案例再复核报价状态，与并发点击成交应答严格互斥。
            if (initialQuote.getBusinessCaseId() != null) {
                businessMapper.findBusinessCaseByIdForUpdate(initialQuote.getBusinessCaseId());
            }
            TradeClickQuoteRecord quote =
                tradeFamilyMapper.findClickQuoteByQuoteId(request.getQuoteId());
            if (quote == null) {
                throw new BusinessValidationException(
                    "CLICK_QUOTE_NOT_FOUND",
                    "点击成交报价不存在"
                );
            }
            if (!quote.getInitiatorBranch().equals(request.getSelfBranch())) {
                throw new BusinessValidationException(
                    "CLICK_CANCEL_OWNER_INVALID",
                    "仅报价发起方可以撤销点击成交报价"
                );
            }
            if (!"SENT".equals(quote.getQuoteStatus())
                && !"PARTIALLY_FILLED".equals(quote.getQuoteStatus())) {
                throw new BusinessValidationException(
                    "CLICK_CANCEL_STATE_INVALID",
                    "仅未执行或部分执行的点击成交报价可以撤销"
                );
            }
            if (!quote.getQuoteRelId().equals(request.getQuoteRelationId())) {
                throw new BusinessValidationException(
                    "CLICK_RELATION_STALE",
                    "报价修改关联号不是最新值"
                );
            }
            releaseBills(quote, source, "TRADE_CLICK_CANCELED");
            quote.setCurrentMessageInstanceId(source.getId());
            quote.setResponseMessageInstanceId(source.getId());
            quote.setQuoteStatus("VOIDED");
            tradeFamilyMapper.updateClickQuote(quote);
            source.setBusinessCaseId(quote.getBusinessCaseId());
            associate(source, quote);
            messageMapper.markProcessed(
                source.getId(),
                "COMPLETED",
                "TRADE_CLICK_CANCELED",
                properties.getSuccessCode(),
                quote.getBusinessCaseId()
            );
            supportService.confirm(
                source,
                request,
                quote.getQuoteId(),
                "BT01",
                "点击成交报价已撤销"
            );
            generateStatus(
                source,
                quote,
                "OS02",
                true
            );
            orchestrationService.updateBusinessCase(
                businessMapper.findBusinessCaseById(quote.getBusinessCaseId()),
                "CANCELED",
                "TRADE_CLICK_CANCELED"
            );
            return "trade click quote canceled: " + quote.getQuoteId();
        } catch (BusinessValidationException exception) {
            supportService.fail(
                source,
                request,
                request.getQuoteId(),
                "BT01",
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
        if (!"BT01".equals(request.getTradeBusinessType())
            || (!"TDD01".equals(request.getTradeDirection())
                && !"TDD02".equals(request.getTradeDirection()))) {
            throw new BusinessValidationException(
                "CLICK_FAMILY_INVALID",
                "点击成交仅支持 BT01 的 TDD01/TDD02 报价"
            );
        }
        if (!"ME02".equals(request.getTradeCdMedia())) {
            throw new BusinessValidationException("MEDIA_NOT_CPES", "仅支持 CPES 电票");
        }
        if (request.getTradeRate() == null
            || request.getTradeRate().signum() < 0
            || request.getTradeRate().compareTo(BigDecimal.ONE) >= 0) {
            throw new BusinessValidationException(
                "CLICK_RATE_INVALID",
                "报价利率必须满足 0<=利率<1"
            );
        }
        if (request.getTradeSumAmount() == null
            || request.getTradeSumAmount().signum() <= 0) {
            throw new BusinessValidationException(
                "CLICK_AMOUNT_INVALID",
                "报价金额必须大于零"
            );
        }
        if (request.getTradeClearType() != null && !"CT01".equals(request.getTradeClearType())) {
            throw new BusinessValidationException(
                "CLICK_CLEAR_TYPE_INVALID",
                "点击成交仅支持全额清算（CT01）"
            );
        }
        // 票交所 TrdScope 码表：TS01=不限、TS02=内部、TS03=外部；外部/不限仅支持 DVP（ST01）。
        String scope = request.getTradeScope();
        if (("TS03".equals(scope) || "TS01".equals(scope))
            && !"ST01".equals(request.getTradeSetMode())) {
            throw new BusinessValidationException(
                "CLICK_EXTERNAL_SETTLEMENT_INVALID",
                "外部或不限交易范围（TS01/TS03）仅支持 DVP 票款对付（ST01）"
            );
        }
        if ("TDD02".equals(request.getTradeDirection())
            && request.getTradeBills().isEmpty()) {
            throw new BusinessValidationException(
                "CLICK_SELLER_BILLS_MISSING",
                "卖出方向（TDD02）点击报价必须提交票据清单"
            );
        }
        if ("TDD01".equals(request.getTradeDirection())
            && !request.getTradeBills().isEmpty()) {
            throw new BusinessValidationException(
                "CLICK_BUYER_BILLS_FORBIDDEN",
                "买入方向（TDD01）点击报价不得提交票据清单"
            );
        }
    }

    private List<BillRecord> lockSellerBills(ParsedXmlMessage request) {
        if (request.getDraftNumber() != null
            && request.getDraftNumber().intValue() != request.getTradeBills().size()) {
            throw new BusinessValidationException(
                "CLICK_DRAFT_NUMBER_MISMATCH",
                "票据张数（DrftNm）与票据清单实际数量不一致"
            );
        }
        List<TradeBillDetail> ordered = new ArrayList<TradeBillDetail>(request.getTradeBills());
        ordered.sort((left, right) -> {
            String leftNo = (left.getPackageNo() == null ? "" : left.getPackageNo())
                + "|" + (left.getSubrange() == null ? "" : left.getSubrange());
            String rightNo = (right.getPackageNo() == null ? "" : right.getPackageNo())
                + "|" + (right.getSubrange() == null ? "" : right.getSubrange());
            return leftNo.compareTo(rightNo);
        });
        java.util.Set<String> seen = new java.util.HashSet<String>();
        List<BillRecord> bills = new ArrayList<BillRecord>();
        BigDecimal total = BigDecimal.ZERO;
        for (TradeBillDetail detail : ordered) {
            String key = (detail.getPackageNo() == null ? "" : detail.getPackageNo())
                + "|" + (detail.getSubrange() == null ? "" : detail.getSubrange());
            if (!seen.add(key)) {
                throw new BusinessValidationException(
                    "CLICK_BILL_DUPLICATE",
                    "票据清单中存在重复票据：" + detail.getPackageNo()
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
                    "CLICK_BILL_OWNER_INVALID",
                    "卖出报价票据必须归报价方持有：" + bill.getPackageNo()
                );
            }
            supportService.validateTradableBill(
                bill,
                request.getTradeCdType(),
                request.getTradeSetDate(),
                false,
                detail.getSubrange(),
                detail.getFaceAmount()
            );
            total = total.add(bill.getFaceAmount());
            bills.add(bill);
        }
        if (total.compareTo(request.getTradeSumAmount()) != 0) {
            throw new BusinessValidationException(
                "CLICK_BILL_AMOUNT_MISMATCH",
                "票据清单合计必须等于报价总额"
            );
        }
        return bills;
    }

    private TradeClickQuoteRecord createQuote(
        MessageRecord source,
        ParsedXmlMessage request,
        BusinessCaseRecord businessCase,
        String quoteId,
        List<BillRecord> sellerBills
    ) {
        TradeClickQuoteRecord quote = new TradeClickQuoteRecord();
        quote.setBusinessCaseId(businessCase.getId());
        quote.setApplicationMessageInstanceId(source.getId());
        quote.setCurrentMessageInstanceId(source.getId());
        quote.setQuoteId(quoteId);
        quote.setQuoteRelId("1");
        quote.setForwardNumber(0);
        quote.setBusinessType("BT01");
        quote.setTradeDirection(request.getTradeDirection());
        quote.setAnonymousFlag(defaultValue(request.getAnonymousFlag(), "0"));
        quote.setTradeScope(defaultValue(request.getTradeScope(), "TS03"));
        quote.setInitiatorBranch(request.getSelfBranch());
        quote.setInitiatorUser(request.getSelfUser());
        quote.setProductId(request.getProductId());
        quote.setBillType(request.getTradeCdType());
        quote.setMediaCode(request.getTradeCdMedia());
        quote.setTradeRate(request.getTradeRate());
        quote.setPartialDeal(defaultValue(request.getPartialDeal(), "0"));
        quote.setQuoteTime(request.getQuoteTime());
        quote.setLatestSettlementTime(request.getLatestSetTime());
        quote.setSettlementSpeed(request.getSettlementSpeed());
        quote.setSettlementDate(request.getTradeSetDate());
        quote.setSettlementMode(request.getTradeSetMode());
        quote.setClearType(request.getTradeClearType());
        quote.setPaymentConfirmation(request.getPaymentConfirmation());
        quote.setTenorDaysBegin(request.getTenorDaysBegin());
        quote.setTenorDaysEnd(request.getTenorDaysEnd());
        quote.setDueDateBegin(request.getDueDateBegin());
        quote.setDueDateEnd(request.getDueDateEnd());
        quote.setSumAmount(request.getTradeSumAmount());
        quote.setFilledAmount(BigDecimal.ZERO);
        quote.setRemainingAmount(request.getTradeSumAmount());
        quote.setMinimumBillAmount(request.getMinimumBillAmount());
        quote.setDraftNumber(request.getDraftNumber() == null
            ? request.getTradeBills().size() : request.getDraftNumber());
        quote.setPayInterest(request.getPayInterest());
        quote.setSettlementAmount(request.getTradeSetAmount());
        quote.setTenorAverageDays(request.getTenorAverageDays() != null
            ? request.getTenorAverageDays() : request.getTradeTenorDays());
        quote.setYieldRate(request.getYieldRate());
        quote.setTradeCounterpartyType(request.getTradeCounterpartyType());
        quote.setClearMode(request.getClearMode());
        quote.setAcceptType(request.getAcceptType());
        quote.setAcceptCode(request.getAcceptCode());
        quote.setAcceptingBranchType(request.getAcceptingBranchType());
        quote.setAcceptingBranchCode(request.getAcceptingBranchCode());
        quote.setCreditEnhancerType(request.getCreditEnhancerType());
        quote.setCreditEnhancerCode(request.getCreditEnhancerCode());
        quote.setQuoteStatus("SENT");
        tradeFamilyMapper.insertClickQuote(quote);
        if ("TDD02".equals(request.getTradeDirection())) {
            for (BillRecord bill : sellerBills) {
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
                    "TRADE_CLICK_QUOTE_LOCKED",
                    "exchange-simulator"
                );
            }
        }
        return quote;
    }

    /**
     * 生成`ward`所需的业务对象、XML 片段或执行结果，并保存报文实例、登记下行任务。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突；保存报文实例、父子关系或业务案例关联，形成可追踪证据；登记下行 Outbox 任务并记录目标渠道、幂等键和报文字节。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param quote 报价对象，类型为 `TradeClickQuoteRecord`，作为“generateForward”处理的输入。
     * @param counterparty counterparty对象，类型为 `SimulatorProperties.Participant`，作为“generateForward”处理的输入。
     * @param sameParticipant 交易双方是否映射为同一参与机构。
     */
    private void generateForward(
        MessageRecord source,
        ParsedXmlMessage request,
        TradeClickQuoteRecord quote,
        SimulatorProperties.Participant counterparty,
        boolean sameParticipant
    ) {
        quote.setCurrentMessageInstanceId(source.getId());
        quote.setForwardNumber((quote.getForwardNumber() == null ? 0 : quote.getForwardNumber()) + 1);
        tradeFamilyMapper.updateClickQuote(quote);
        String messageId = messageIdService.nextExchangeMessageId();
        boolean callback = properties.isExternalCallbackChannel(
            counterparty.getChannelCode()
        );
        MessageRecord forward = messageRecorder.recordGenerated(
            "CES.029.002",
            xmlWriter.clickForward(
                messageId,
                LocalDateTime.now(clock),
                quote,
                tradeFamilyMapper.findTradeBills("CLICK_QUOTE", quote.getId())
            ),
            headerFactory.outgoing(
                "CES.029.002",
                messageId,
                properties.getExchangeChannelCode(),
                counterparty.getChannelCode(),
                orchestrationService.applicantChannel(source, request.getSelfBranch()),
                counterparty.getChannelCode(),
                "D"
            ),
            source.getCorrelationId(),
            source.getId(),
            source.getId(),
            quote.getBusinessCaseId(),
            "EXCHANGE",
            supportService.logicalDirectionTo(counterparty.getChannelCode()),
            callback ? "GENERATED" : "COMPLETED"
        );
        if (callback) {
            outboxService.enqueueToA(forward, 2);
        }
    }

    /**
     * 处理票据集合涉及的主数据、权属或并发状态变更。
     *
     * <p>实现要点：使用行锁或锁定查询取得当前业务记录，为并发状态变更建立一致性基础；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * @param quote 报价对象，类型为 `TradeClickQuoteRecord`，作为“releaseBills”处理的输入。
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param eventType 票据状态事件类型。
     */
    private void releaseBills(
        TradeClickQuoteRecord quote,
        MessageRecord source,
        String eventType
    ) {
        List<TradeBillRecord> bills =
            tradeFamilyMapper.findTradeBills("CLICK_QUOTE", quote.getId());
        for (TradeBillRecord tradeBill : bills) {
            if ("RELEASED".equals(tradeBill.getInstrumentStatus())
                || "FILLED".equals(tradeBill.getInstrumentStatus())) {
                continue;
            }
            BillRecord bill = supportService.lockBill(
                businessMapper,
                tradeBill.getPackageNo(),
                tradeBill.getSubrange()
            );
            if (bill != null && "处理中".equals(bill.getCirculationFlag())) {
                orchestrationService.transitionBill(
                    source,
                    bill,
                    businessMapper.findBusinessCaseById(quote.getBusinessCaseId()),
                    bill.getBillStatus(),
                    "可流通",
                    bill.getTransferabilityMark(),
                    bill.getCurrentHolderParticipantCode(),
                    bill.getCurrentHolderParticipantIdentifier(),
                    bill.getCurrentHolderChannelCode(),
                    eventType,
                    "trade-counterparty"
                );
            }
            tradeFamilyMapper.updateTradeBillStatus(tradeBill.getId(), "RELEASED");
        }
    }

    private void generateStatus(
        MessageRecord source,
        TradeClickQuoteRecord quote,
        String quoteStatus,
        boolean includeInitiator
    ) {
        String initiatorChannel = supportService.channelForParticipant(quote.getInitiatorBranch());
        if (initiatorChannel == null || initiatorChannel.isEmpty()) {
            initiatorChannel = supportService.senderChannelFor(source);
        }
        java.util.Set<String> targets = new java.util.LinkedHashSet<String>();
        if (includeInitiator && initiatorChannel != null) {
            targets.add(initiatorChannel);
        }
        String counterpartyCode = quote.getResponderBranch() != null
            ? quote.getResponderBranch()
            : supportService.counterpartyFor(source, null);
        String counterpartyChannel = supportService.channelForParticipant(counterpartyCode);
        if (counterpartyChannel != null && !counterpartyChannel.isEmpty()) {
            targets.add(counterpartyChannel);
        }
        for (String targetChannel : targets) {
            String messageId = messageIdService.nextExchangeMessageId();
            boolean internal = properties.isInternalSimulatedTarget(targetChannel);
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
                outboxService.enqueueToA(notice, 5);
            }
        }
    }

    /**
     * 处理`associate`涉及的主数据、权属或并发状态变更。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突；保存报文实例、父子关系或业务案例关联，形成可追踪证据。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param quote 报价对象，类型为 `TradeClickQuoteRecord`，作为“associate”处理的输入。
     */
    private void associate(MessageRecord source, TradeClickQuoteRecord quote) {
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

    /**
     * 确定值的规范值，处理空值、优先级或匹配关系。
     *
     * <p>实现要点：对输入做纯转换、比较或空值保护，不访问数据库，也不改变业务状态。
     *
     * @param value 待规范化、拼接或编码的输入值。
     * @param fallback 输入为空时使用的协议缺省值。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String defaultValue(String value, String fallback) {
        return value == null || value.isEmpty() ? fallback : value;
    }
}
