package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BusinessCaseRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.TradeBillDetail;
import com.finance.billsim.domain.TradeBillRecord;
import com.finance.billsim.domain.TradeQuoteRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.TradeMapper;
import com.finance.billsim.persistence.mapper.TradeFamilyMapper;
import com.finance.billsim.protocol.ParsedXmlMessage;
import com.finance.billsim.protocol.SimulatorXmlWriter;
import com.finance.billsim.protocol.TransportHeader;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 转贴现对话报价创建、修改、转发和票据锁定。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `businessMapper`、`messageMapper`、`tradeMapper`、`tradeFamilyMapper`、`tradeSupportService`、`tradeIdService`、`messageRecorder`、`messageIdService`；主要入口包括 `TradeQuoteService`、`supports`、`handle`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class TradeQuoteService implements MessageHandler {
    private final BusinessMapper businessMapper;
    private final MessageMapper messageMapper;
    private final TradeMapper tradeMapper;
    private final TradeFamilyMapper tradeFamilyMapper;
    private final TradeSupportService tradeSupportService;
    private final TradeIdService tradeIdService;
    private final MessageRecorder messageRecorder;
    private final MessageIdService messageIdService;
    private final TransportHeaderFactory headerFactory;
    private final SimulatorXmlWriter xmlWriter;
    private final OutboxService outboxService;
    private final ApprovalOrchestrationService orchestrationService;
    private final ApprovalPolicyService approvalPolicyService;
    private final TradeCounterpartyService counterpartyService;
    private final SimulatorProperties properties;
    private final Clock clock;

    /**
     * 构造 `TradeQuoteService` 并保存运行期协作者。注入内容包括：业务持久化接口，用于读取或写入相关表、报文持久化接口，用于读取或写入相关表、交易持久化接口，用于读取或写入相关表、交易family持久化接口，用于读取或写入相关表、交易support业务组件，用于完成对应的校验、编排或持久化、交易id业务组件，用于完成对应的校验、编排或持久化、留痕组件，用于保存报文、状态或协议失败现场、报文id业务组件，用于完成对应的校验、编排或持久化、传输报文头工厂，用于生成方向、参与机构和关联报文信息、XML 报文体生成组件，按 XSD 顺序构造字段、待发送箱业务组件，用于完成对应的校验、编排或持久化、orchestration业务组件，用于完成对应的校验、编排或持久化、审批policy业务组件，用于完成对应的校验、编排或持久化、counterparty业务组件，用于完成对应的校验、编排或持久化、properties对象，类型为 `SimulatorProperties`，作为“TradeQuoteService”处理的输入、统一业务时钟，测试可注入固定时间
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param businessMapper 业务持久化接口，用于读取或写入相关表。
     * @param messageMapper 报文持久化接口，用于读取或写入相关表。
     * @param tradeMapper 交易持久化接口，用于读取或写入相关表。
     * @param tradeFamilyMapper 交易family持久化接口，用于读取或写入相关表。
     * @param tradeSupportService 交易support业务组件，用于完成对应的校验、编排或持久化。
     * @param tradeIdService 交易id业务组件，用于完成对应的校验、编排或持久化。
     * @param messageRecorder 留痕组件，用于保存报文、状态或协议失败现场。
     * @param messageIdService 报文id业务组件，用于完成对应的校验、编排或持久化。
     * @param headerFactory 传输报文头工厂，用于生成方向、参与机构和关联报文信息。
     * @param xmlWriter XML 报文体生成组件，按 XSD 顺序构造字段。
     * @param outboxService 待发送箱业务组件，用于完成对应的校验、编排或持久化。
     * @param orchestrationService orchestration业务组件，用于完成对应的校验、编排或持久化。
     * @param approvalPolicyService 审批policy业务组件，用于完成对应的校验、编排或持久化。
     * @param counterpartyService counterparty业务组件，用于完成对应的校验、编排或持久化。
     * @param properties properties对象，类型为 `SimulatorProperties`，作为“TradeQuoteService”处理的输入。
     * @param clock 统一业务时钟，测试可注入固定时间。
     */
    public TradeQuoteService(
        BusinessMapper businessMapper,
        MessageMapper messageMapper,
        TradeMapper tradeMapper,
        TradeFamilyMapper tradeFamilyMapper,
        TradeSupportService tradeSupportService,
        TradeIdService tradeIdService,
        MessageRecorder messageRecorder,
        MessageIdService messageIdService,
        TransportHeaderFactory headerFactory,
        SimulatorXmlWriter xmlWriter,
        OutboxService outboxService,
        ApprovalOrchestrationService orchestrationService,
        ApprovalPolicyService approvalPolicyService,
        TradeCounterpartyService counterpartyService,
        SimulatorProperties properties,
        Clock clock
    ) {
        this.businessMapper = businessMapper;
        this.messageMapper = messageMapper;
        this.tradeMapper = tradeMapper;
        this.tradeFamilyMapper = tradeFamilyMapper;
        this.tradeSupportService = tradeSupportService;
        this.tradeIdService = tradeIdService;
        this.messageRecorder = messageRecorder;
        this.messageIdService = messageIdService;
        this.headerFactory = headerFactory;
        this.xmlWriter = xmlWriter;
        this.outboxService = outboxService;
        this.orchestrationService = orchestrationService;
        this.approvalPolicyService = approvalPolicyService;
        this.counterpartyService = counterpartyService;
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
        return "CES.001.002".equals(messageCode)
            || "CES.004.002".equals(messageCode)
            || "CES.007.002".equals(messageCode);
    }

    /**
     * 处理交易报价报文：完成处理器特有的业务校验、状态/关系持久化，并协调确认、转发、详情或最终应答；公共协议边界已由入站入口完成。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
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
            if ("1".equals(request.getQuoteOperation())) {
                return modifyQuote(source, request);
            }
            if (!"0".equals(request.getQuoteOperation())) {
                throw new BusinessValidationException(
                    "QUOTE_OPERATION_UNSUPPORTED",
                    "不支持的报价操作标识"
                );
            }
            if ((request.getQuoteId() != null && !request.getQuoteId().trim().isEmpty())
                || (request.getOriginalMessageId() != null && !request.getOriginalMessageId().trim().isEmpty())) {
                throw new BusinessValidationException(
                    "QUOTE_INITIAL_FIELD_FORBIDDEN",
                    "对话报价首次发送（QuoteOp=0）时报价单编号与原报文标识必须为空"
                );
            }
            List<BillRecord> bills = lockAndValidateBills(request, null);
            BillRecord bill = bills.get(0);

            String quoteId = tradeIdService.nextQuoteId();
            String buyerChannel = buyerChannel(request.getCounterpartyBranch());
            boolean sameParticipant = request.getSelfBranch()
                .equals(request.getCounterpartyBranch());
            String policyCode = policyBusinessType(request.getTradeBusinessType());
            BusinessCaseRecord businessCase = orchestrationService.openCase(
                source,
                policyCode,
                policyCode + ":" + quoteId,
                buyerChannel
            );
            TradeQuoteRecord quote = createQuote(
                source,
                request,
                bill,
                businessCase,
                quoteId
            );
            tradeSupportService.saveBills(
                "DIALOGUE_QUOTE",
                quote.getId(),
                request,
                bills,
                "ACTIVE"
            );
            lockBills(source, bills, businessCase);
            generateReceiptConfirmation(source, request, quoteId);
            String forwardMessageId = generateForward(
                source, request, quote, buyerChannel, true
            );
            tradeMapper.updateQuoteForwardContext(
                quote.getId(),
                forwardMessageId,
                request.getSelfBranch()
            );

            if ("0".equals(request.getExtensions().get("SimulatorAutoRespond"))) {
                orchestrationService.updateBusinessCase(
                    businessCase,
                    "ACCEPTANCE_PENDING",
                    "WAIT_TRADE_QUOTE_RESPONSE"
                );
                orchestrationService.markProcessed(
                    source,
                    "APPLICATION_ACCEPTED",
                    "TRADE_QUOTE_SENT",
                    properties.getSuccessCode()
                );
                return "trade quote waiting: manual arena mode";
            }

            ApprovalDecision decision = approvalPolicyService.plan(
                source,
                request,
                policyCode,
                businessCase,
                buyerChannel,
                sameParticipant
            );
            if (!decision.isImmediate()) {
                orchestrationService.updateBusinessCase(
                    businessCase,
                    "ACCEPTANCE_PENDING",
                    "WAIT_TRADE_QUOTE_RESPONSE"
                );
                orchestrationService.markProcessed(
                    source,
                    "APPLICATION_ACCEPTED",
                    "TRADE_QUOTE_SENT",
                    properties.getSuccessCode()
                );
                return "trade quote waiting: " + decision.getReason();
            }

            counterpartyService.respond(
                source,
                businessCase,
                decision.isAccepted()
            );
            return decision.isAccepted()
                ? "transfer discount deal completed"
                : "transfer discount quote terminated";
        } catch (BusinessValidationException exception) {
            generateFailure(
                source,
                request,
                exception.getCode(),
                exception.getCode() + ": " + exception.getMessage()
            );
            return "rejected: " + exception.getMessage();
        }
    }

    /**
     * 修改`modifyQuote`并刷新票据关联，保留原报文关系供审计。
     *
     * <p>实现要点：检查关键分支；约束不满足时直接抛出带错误码的异常；读取处理所需的票据、报文、业务案例或交易关系；按 0.01 元标准金额和包含端点的子票区间规则处理金融数值；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String modifyQuote(MessageRecord source, ParsedXmlMessage request) {
        if (request.getQuoteId() == null || request.getOriginalMessageId() == null) {
            throw new BusinessValidationException(
                "QUOTE_MODIFY_CONTEXT_MISSING",
                "修改发送必须填写报价单编号和原报文标识"
            );
        }
        TradeQuoteRecord initial = tradeMapper.findQuoteByQuoteId(request.getQuoteId());
        if (initial == null) {
            throw new BusinessValidationException(
                "QUOTE_MODIFY_STATE_INVALID",
                "报价单不存在或不处于可修改状态"
            );
        }
        // 先锁 sim_business_case 再复核报价与锁定票据，避免与并发应答产生状态覆盖或 AB-BA 死锁。
        BusinessCaseRecord businessCase =
            businessMapper.findBusinessCaseByIdForUpdate(initial.getBusinessCaseId());
        TradeQuoteRecord existing = tradeMapper.findQuoteByQuoteId(request.getQuoteId());
        if (existing == null
            || (!"SENT".equals(existing.getQuoteStatus())
                && !"RECEIVED".equals(existing.getQuoteStatus()))) {
            throw new BusinessValidationException(
                "QUOTE_MODIFY_STATE_INVALID",
                "报价单不存在或不处于可修改状态"
            );
        }
        if (businessCase == null
            || (!"APPLICATION_ACCEPTED".equals(businessCase.getBusinessStatus())
                && !"QUOTE_SENT".equals(businessCase.getBusinessStatus())
                && !"ACCEPTANCE_PENDING".equals(businessCase.getBusinessStatus()))) {
            throw new BusinessValidationException(
                "QUOTE_BUSINESS_STATE_INVALID",
                "报价业务不处于可修改状态"
            );
        }
        if (!existing.getBusinessType().equals(request.getTradeBusinessType())
            || !existing.getBillType().equals(request.getTradeCdType())
            || !existing.getMediaCode().equals(request.getTradeCdMedia())) {
            throw new BusinessValidationException(
                "QUOTE_IMMUTABLE_FIELD_CHANGED",
                "修改报价不得变更业务类型、票据种类或票据介质"
            );
        }
        if ("BT02".equals(existing.getBusinessType())
            && existing.getSelectType() != null
            && request.getSelectType() != null
            && !existing.getSelectType().equals(request.getSelectType())) {
            throw new BusinessValidationException(
                "QUOTE_IMMUTABLE_FIELD_CHANGED",
                "修改质押式回购报价不得变更挑票类型"
            );
        }
        boolean senderIsSeller = existing.getSellerBranch().equals(request.getSelfBranch());
        boolean senderIsBuyer = existing.getBuyerBranch().equals(request.getSelfBranch());
        boolean sameParticipant = existing.getSellerBranch().equals(existing.getBuyerBranch());
        if (!senderIsSeller && !senderIsBuyer) {
            throw new BusinessValidationException(
                "QUOTE_MODIFY_UNAUTHORIZED",
                "修改报价发送方必须为原报价买卖双方之一"
            );
        }
        if (!sameParticipant && existing.getLastSenderBranch() != null
            && existing.getLastSenderBranch().equals(request.getSelfBranch())) {
            throw new BusinessValidationException(
                "QUOTE_MODIFY_TURN_INVALID",
                "仅当前已收到报价的一方可发起修改（不得连续单方修改）"
            );
        }
        if (!sameParticipant) {
            String expectedDir = "BT01".equals(existing.getBusinessType())
                ? (senderIsSeller ? "TDD02" : "TDD01")
                : (senderIsSeller ? "CRD02" : "CRD01");
            String expectedCp = senderIsSeller ? existing.getBuyerBranch() : existing.getSellerBranch();
            if (!expectedDir.equals(request.getTradeDirection())
                || !expectedCp.equals(request.getCounterpartyBranch())) {
                throw new BusinessValidationException(
                    "QUOTE_MODIFY_ROLE_MISMATCH",
                    "修改报价交易方向或对手机构与本方买卖角色不一致"
                );
            }
        }
        if (!senderIsSeller) {
            if (existing.getPartialDeal() != null && request.getPartialDeal() != null
                && !existing.getPartialDeal().equals(request.getPartialDeal())) {
                throw new BusinessValidationException(
                    "QUOTE_IMMUTABLE_FIELD_CHANGED",
                    "买方修改报价不得变更部分成交标志（SubDeal）"
                );
            }
            String oldPack = existing.getPackSeq() == null ? "" : existing.getPackSeq();
            String newPack = request.getPackSeq() == null ? "" : request.getPackSeq();
            if (!oldPack.equals(newPack)) {
                throw new BusinessValidationException(
                    "QUOTE_IMMUTABLE_FIELD_CHANGED",
                    "买方修改报价不得变更票据包编号（PackSeq）"
                );
            }
        }
        boolean originalMatches = request.getOriginalMessageId().equals(existing.getQuoteMessageId())
            || (existing.getForwardMessageId() != null
                && request.getOriginalMessageId().equals(existing.getForwardMessageId()));
        if (!originalMatches) {
            throw new BusinessValidationException(
                "QUOTE_ORIGINAL_MSG_MISMATCH",
                "修改报价的原报文标识与当前报价最新报文不一致"
            );
        }
        List<TradeBillRecord> existingBills =
            tradeFamilyMapper.findTradeBills("DIALOGUE_QUOTE", existing.getId());
        Set<String> existingBillKeys = new HashSet<String>();
        for (TradeBillRecord old : existingBills) {
            existingBillKeys.add(billKey(old.getPackageNo(), old.getSubrange()));
        }
        if (!senderIsSeller) {
            for (TradeBillDetail detail : request.getTradeBills()) {
                BillRecord candidate = tradeSupportService.lockBill(
                    businessMapper, detail.getPackageNo(), detail.getSubrange()
                );
                String normalizedKey = billKey(
                    detail.getPackageNo(),
                    candidate == null ? detail.getSubrange() : tradeSupportService.defaultRange(candidate)
                );
                if (!existingBillKeys.contains(billKey(detail.getPackageNo(), detail.getSubrange()))
                    && !existingBillKeys.contains(normalizedKey)) {
                    throw new BusinessValidationException(
                        "QUOTE_BUYER_BILL_FORBIDDEN",
                        "买方修改报价不得新增或替换原报价以外的票据：" + detail.getPackageNo()
                    );
                }
            }
            if ("0".equals(existing.getPartialDeal())
                && request.getTradeBills().size() != existingBills.size()) {
                throw new BusinessValidationException(
                    "QUOTE_PARTIAL_DEAL_NOT_ALLOWED",
                    "原报价不允许部分成交（SubDeal=0），买方修改不得删减票据"
                );
            }
        }
        List<BillRecord> bills = lockAndValidateBills(request, existing);
        Set<String> newBillKeys = new HashSet<String>();
        for (BillRecord b : bills) {
            newBillKeys.add(billKey(b.getPackageNo(), tradeSupportService.defaultRange(b)));
        }
        if (isNoOpQuoteModification(existing, request, existingBillKeys, newBillKeys)) {
            throw new BusinessValidationException(
                "QUOTE_MODIFY_NO_CHANGE",
                "修改报价未变更任何报价要素或票据清单"
            );
        }
        BillRecord primaryBill = bills.get(0);
        TradeBillDetail primaryDetail = request.getTradeBills().get(0);
        MessageRecord initialMsg = messageMapper.findById(existing.getApplicationMessageInstanceId());
        if (initialMsg != null) {
            Long rootId = initialMsg.getRootMessageId() == null
                ? initialMsg.getId() : initialMsg.getRootMessageId();
            messageMapper.associateConversation(
                source.getId(), initialMsg.getCorrelationId(), rootId, businessCase.getId()
            );
            source.setCorrelationId(initialMsg.getCorrelationId());
            source.setRootMessageId(rootId);
        }
        source.setBusinessCaseId(businessCase.getId());
        releaseRemovedBills(source, existing, bills, businessCase);
        tradeMapper.updateQuoteForModification(
            existing.getId(),
            source.getId(),
            source.getMessageId(),
            primaryDetail.getPackageNo(),
            primaryDetail.getSubrange(),
            request.getDraftNumber() != null ? request.getDraftNumber() : bills.size(),
            primaryDetail.getStandardAmount() != null
                ? primaryDetail.getStandardAmount() : primaryBill.getStandardAmount(),
            primaryDetail.getDueDate() != null
                ? primaryDetail.getDueDate() : primaryBill.getDueDate(),
            primaryDetail.getMaturityDate() != null
                ? primaryDetail.getMaturityDate() : primaryBill.getDueDate(),
            request.getTradeSumAmount(),
            request.getTradeTenorDays(),
            request.getPartialDeal(),
            request.getQuoteTime(),
            request.getSettlementSpeed(),
            request.getTradeClearType(),
            request.getLatestSetTime(),
            request.getTradeSetMode(),
            request.getTradeSetAmount(),
            request.getTradeSetDate(),
            request.getTradeRate(),
            request.getPayInterest(),
            request.getYieldRate(),
            request.getSelfBranch()
        );
        tradeMapper.updateRepoQuoteFields(
            existing.getId(),
            request.getBuyAmount(),
            request.getSecondSettlementAmount(),
            request.getSecondSettlementDate(),
            request.getSecondTradeRate(),
            request.getSecondPayInterest(),
            request.getSelectType(),
            request.getPackSeq()
        );
        tradeFamilyMapper.deleteTradeBills("DIALOGUE_QUOTE", existing.getId());
        tradeSupportService.saveBills(
            "DIALOGUE_QUOTE",
            existing.getId(),
            request,
            bills,
            "ACTIVE"
        );
        lockBills(source, bills, businessCase);
        TradeQuoteRecord quote = tradeMapper.findQuoteByQuoteId(existing.getQuoteId());
        boolean forwardToBuyer = senderIsSeller;
        String targetBranch = forwardToBuyer ? quote.getBuyerBranch() : quote.getSellerBranch();
        String targetChannel = buyerChannel(targetBranch);
        generateReceiptConfirmation(source, request, quote.getQuoteId());
        String forwardMessageId = generateForward(
            source, request, quote, targetChannel, forwardToBuyer
        );
        tradeMapper.updateQuoteForwardContext(
            quote.getId(),
            forwardMessageId,
            request.getSelfBranch()
        );
        if ("0".equals(request.getExtensions().get("SimulatorAutoRespond"))) {
            orchestrationService.updateBusinessCase(
                businessCase,
                "ACCEPTANCE_PENDING",
                "WAIT_TRADE_QUOTE_RESPONSE"
            );
            orchestrationService.markProcessed(
                source,
                "APPLICATION_ACCEPTED",
                "TRADE_QUOTE_MODIFIED",
                properties.getSuccessCode()
            );
            return "trade quote modification waiting: manual arena mode";
        }
        ApprovalDecision decision = approvalPolicyService.plan(
            source,
            request,
            policyBusinessType(quote.getBusinessType()),
            businessCase,
            targetChannel,
            sameParticipant
        );
        if (!decision.isImmediate()) {
            orchestrationService.updateBusinessCase(
                businessCase,
                "ACCEPTANCE_PENDING",
                "WAIT_TRADE_QUOTE_RESPONSE"
            );
            orchestrationService.markProcessed(
                source,
                "APPLICATION_ACCEPTED",
                "TRADE_QUOTE_MODIFIED",
                properties.getSuccessCode()
            );
            return "trade quote modification waiting: " + decision.getReason();
        }
        counterpartyService.respond(source, businessCase, decision.isAccepted());
        return decision.isAccepted()
            ? "transfer discount deal completed after quote modification"
            : "transfer discount quote terminated after modification";
    }

    private List<BillRecord> lockAndValidateBills(
        ParsedXmlMessage request,
        TradeQuoteRecord existing
    ) {
        if (request.getTradeBills().isEmpty()) {
            throw new BusinessValidationException(
                "TRADE_BILLS_MISSING",
                "转贴现/回购对话报价必须包含票据清单"
            );
        }
        if (request.getTradeBills().size() > 300) {
            throw new BusinessValidationException(
                "TRADE_DRAFT_LIMIT_EXCEEDED",
                "单笔对话报价票据张数不得超过 300 张"
            );
        }
        if (request.getDraftNumber() != null
            && request.getDraftNumber().intValue() != request.getTradeBills().size()) {
            throw new BusinessValidationException(
                "TRADE_DRAFT_NUMBER_MISMATCH",
                "票据张数（DrftNm=" + request.getDraftNumber()
                    + "）与票据清单实际张数（" + request.getTradeBills().size() + "）不一致"
            );
        }
        Set<String> existingKeys = new HashSet<String>();
        if (existing != null) {
            for (TradeBillRecord old : tradeFamilyMapper.findTradeBills(
                "DIALOGUE_QUOTE",
                existing.getId()
            )) {
                existingKeys.add(billKey(old.getPackageNo(), old.getSubrange()));
            }
        }
        List<TradeBillDetail> ordered = new ArrayList<TradeBillDetail>(request.getTradeBills());
        ordered.sort((left, right) -> {
            String leftKey = billKey(left.getPackageNo(), left.getSubrange());
            String rightKey = billKey(right.getPackageNo(), right.getSubrange());
            return leftKey.compareTo(rightKey);
        });
        Set<String> seenKeys = new HashSet<String>();
        List<BillRecord> bills = new ArrayList<BillRecord>();
        BigDecimal totalFace = BigDecimal.ZERO;
        String expectedSeller = existing != null
            ? existing.getSellerBranch()
            : request.getSelfBranch();
        for (TradeBillDetail detail : ordered) {
            String key = billKey(detail.getPackageNo(), detail.getSubrange());
            if (!seenKeys.add(key)) {
                throw new BusinessValidationException(
                    "TRADE_BILL_DUPLICATE",
                    "票据清单中存在重复票据：" + detail.getPackageNo()
                );
            }
            BillRecord bill = tradeSupportService.lockBill(
                businessMapper,
                detail.getPackageNo(),
                detail.getSubrange()
            );
            boolean allowProcessing = existing != null
                && (existingKeys.contains(key)
                    || existingKeys.contains(billKey(detail.getPackageNo(),
                        bill == null ? null : tradeSupportService.defaultRange(bill))));
            validate(request, detail, bill, expectedSeller, allowProcessing);
            BigDecimal billAmt = detail.getFaceAmount() != null
                ? detail.getFaceAmount() : bill.getFaceAmount();
            if (billAmt.signum() <= 0 || billAmt.compareTo(bill.getFaceAmount()) > 0) {
                throw new BusinessValidationException(
                    "TRADE_AMOUNT_INVALID",
                    "票据报价金额（" + billAmt + "）必须大于 0 且不超过票面余额（" + bill.getFaceAmount() + "）"
                );
            }
            totalFace = totalFace.add(billAmt);
            bills.add(bill);
        }
        if (request.getTradeSumAmount() == null
            || request.getTradeSumAmount().compareTo(totalFace) != 0) {
            throw new BusinessValidationException(
                "TRADE_AMOUNT_INVALID",
                "票据（包）总额（SumAmt=" + request.getTradeSumAmount()
                    + "）必须等于票据清单票面金额合计（" + totalFace + "）"
            );
        }
        validateQuoteFormulas(request, ordered, bills);
        return bills;
    }

    private void validateQuoteFormulas(
        ParsedXmlMessage request,
        List<TradeBillDetail> details,
        List<BillRecord> bills
    ) {
        String businessType = request.getTradeBusinessType();
        BigDecimal tolerance = new BigDecimal("0.02")
            .multiply(BigDecimal.valueOf(Math.max(1, bills.size())));
        BigDecimal yearDays = new BigDecimal("360");
        if (request.getTradeTenorDays() != null && request.getTradeTenorDays().intValue() <= 0) {
            throw new BusinessValidationException(
                "TRADE_TENOR_INVALID",
                "交易/回购期限天数必须大于 0"
            );
        }
        for (int i = 0; i < details.size() && i < bills.size(); i++) {
            TradeBillDetail detail = details.get(i);
            BillRecord bill = bills.get(i);
            if (detail.getDueDate() != null && bill.getDueDate() != null
                && !detail.getDueDate().equals(bill.getDueDate())) {
                throw new BusinessValidationException(
                    "BILL_DUE_DATE_MISMATCH",
                    "票据到期日与主档不一致：" + bill.getPackageNo()
                );
            }
        }
        if ("BT02".equals(businessType)) {
            long repoDays = java.time.temporal.ChronoUnit.DAYS.between(
                request.getTradeSetDate(), request.getSecondSettlementDate()
            );
            if (repoDays <= 0 || repoDays > 365) {
                throw new BusinessValidationException(
                    "TRADE_TENOR_INVALID",
                    "质押式回购期限必须为 1–365 天，当前：" + repoDays
                );
            }
            if (request.getTradeTenorDays() != null
                && request.getTradeTenorDays().intValue() != (int) repoDays) {
                throw new BusinessValidationException(
                    "TRADE_TENOR_INVALID",
                    "质押式回购期限（TenorDays=" + request.getTradeTenorDays()
                        + "）与首期/到期结算日间隔（" + repoDays + "天）不一致"
                );
            }
            BigDecimal buyAmt = request.getBuyAmount();
            if (request.getTradeSetAmount().compareTo(buyAmt) > 0) {
                throw new BusinessValidationException(
                    "TRADE_SETTLEMENT_INVALID",
                    "质押式回购首期结算金额不得超过回购金额"
                );
            }
            if (request.getSecondSettlementAmount() != null
                && request.getSecondSettlementAmount().compareTo(buyAmt) != 0) {
                throw new BusinessValidationException(
                    "TRADE_SETTLEMENT_INVALID",
                    "质押式回购到期结算金额（SetAmt2）必须等于回购金额（BuyAmt）"
                );
            }
            BigDecimal expectedPayInt = buyAmt.multiply(request.getTradeRate())
                .multiply(BigDecimal.valueOf(repoDays))
                .divide(yearDays, 2, java.math.RoundingMode.HALF_UP);
            if (request.getPayInterest() != null) {
                if (request.getPayInterest().subtract(expectedPayInt).abs().compareTo(tolerance) > 0) {
                    throw new BusinessValidationException(
                        "TRADE_INTEREST_FORMULA_MISMATCH",
                        "质押式回购应付利息（PayInt=" + request.getPayInterest()
                            + "）与公式核算值（" + expectedPayInt + "）不符"
                    );
                }
                BigDecimal expectedSetAmt = buyAmt.subtract(request.getPayInterest());
                if (request.getTradeSetAmount().subtract(expectedSetAmt).abs()
                    .compareTo(new BigDecimal("0.01")) > 0) {
                    throw new BusinessValidationException(
                        "TRADE_SETTLEMENT_FORMULA_MISMATCH",
                        "质押式回购首期结算金额必须等于 BuyAmt - PayInt"
                    );
                }
            }
            validateYieldRateFormula(
                request.getYieldRate(), buyAmt, request.getTradeSetAmount(), (int) repoDays
            );
        } else if ("BT03".equals(businessType)) {
            long repoDays = java.time.temporal.ChronoUnit.DAYS.between(
                request.getTradeSetDate(), request.getSecondSettlementDate()
            );
            if (repoDays <= 0 || repoDays > 365) {
                throw new BusinessValidationException(
                    "TRADE_TENOR_INVALID",
                    "买断式回购期限必须为 1–365 天，当前：" + repoDays
                );
            }
            if (request.getTradeTenorDays() != null
                && request.getTradeTenorDays().intValue() != (int) repoDays) {
                throw new BusinessValidationException(
                    "TRADE_TENOR_INVALID",
                    "买断式回购期限（TenorDays=" + request.getTradeTenorDays()
                        + "）与首期/到期结算日间隔（" + repoDays + "天）不一致"
                );
            }
            if (request.getPayInterest() != null) {
                BigDecimal expectedSet1 = request.getTradeSumAmount().subtract(request.getPayInterest());
                if (request.getTradeSetAmount().subtract(expectedSet1).abs()
                    .compareTo(new BigDecimal("0.01")) > 0) {
                    throw new BusinessValidationException(
                        "TRADE_SETTLEMENT_FORMULA_MISMATCH",
                        "买断式回购首期结算金额必须等于 SumAmt - PayInt"
                    );
                }
            }
            if (request.getSecondPayInterest() != null && request.getSecondSettlementAmount() != null) {
                BigDecimal expectedSet2 = request.getTradeSumAmount()
                    .subtract(request.getSecondPayInterest());
                if (request.getSecondSettlementAmount().subtract(expectedSet2).abs()
                    .compareTo(new BigDecimal("0.01")) > 0) {
                    throw new BusinessValidationException(
                        "TRADE_SETTLEMENT_FORMULA_MISMATCH",
                        "买断式回购到期结算金额必须等于 SumAmt - PayInt2"
                    );
                }
            }
            if (request.getSecondSettlementAmount() != null) {
                validateYieldRateFormula(
                    request.getYieldRate(),
                    request.getSecondSettlementAmount(),
                    request.getTradeSetAmount(),
                    (int) repoDays
                );
            }
        } else {
            if (request.getPayInterest() != null) {
                BigDecimal expectedSet = request.getTradeSumAmount().subtract(request.getPayInterest());
                if (request.getTradeSetAmount().subtract(expectedSet).abs()
                    .compareTo(new BigDecimal("0.01")) > 0) {
                    throw new BusinessValidationException(
                        "TRADE_SETTLEMENT_FORMULA_MISMATCH",
                        "转贴现结算金额必须等于 SumAmt - PayInt"
                    );
                }
            }
            if (request.getTradeTenorDays() != null && request.getTradeTenorDays().intValue() > 0) {
                validateYieldRateFormula(
                    request.getYieldRate(),
                    request.getTradeSumAmount(),
                    request.getTradeSetAmount(),
                    request.getTradeTenorDays().intValue()
                );
            }
        }
    }

    private void validateYieldRateFormula(
        BigDecimal declaredYield,
        BigDecimal numerator,
        BigDecimal denominator,
        int days
    ) {
        if (declaredYield == null || numerator == null || denominator == null
            || denominator.signum() <= 0 || days <= 0) {
            return;
        }
        BigDecimal expected = tradeSupportService.computeYieldRate(
            numerator, denominator, days, BigDecimal.ZERO
        );
        if (declaredYield.subtract(expected).abs().compareTo(new BigDecimal("0.010000")) > 0) {
            throw new BusinessValidationException(
                "TRADE_YIELD_RATE_MISMATCH",
                "收益率（YieldRate=" + declaredYield + "）与票交所公式核算值（" + expected + "）偏差过大"
            );
        }
    }

    private boolean isNoOpQuoteModification(
        TradeQuoteRecord existing,
        ParsedXmlMessage request,
        Set<String> oldBillKeys,
        Set<String> newBillKeys
    ) {
        if (!oldBillKeys.equals(newBillKeys)) {
            return false;
        }
        return sameDecimal(existing.getTradeRate(), request.getTradeRate())
            && sameDecimal(existing.getSecondTradeRate(), request.getSecondTradeRate())
            && sameDecimal(existing.getBuyAmount(), request.getBuyAmount())
            && sameDecimal(existing.getSettlementAmount(), request.getTradeSetAmount())
            && sameDecimal(existing.getSecondSettlementAmount(), request.getSecondSettlementAmount())
            && sameText(existing.getSettlementMode(), request.getTradeSetMode())
            && sameText(existing.getSettlementSpeed(), request.getSettlementSpeed())
            && sameText(existing.getPartialDeal(), request.getPartialDeal())
            && sameText(existing.getQuoteTime(), request.getQuoteTime())
            && sameText(existing.getLatestSettlementTime(), request.getLatestSetTime())
            && java.util.Objects.equals(existing.getTenorDays(), request.getTradeTenorDays())
            && java.util.Objects.equals(existing.getSettlementDate(), request.getTradeSetDate())
            && java.util.Objects.equals(existing.getSecondSettlementDate(), request.getSecondSettlementDate());
    }

    private boolean sameDecimal(BigDecimal left, BigDecimal right) {
        if (left == null && right == null) {
            return true;
        }
        if (left == null || right == null) {
            return false;
        }
        return left.compareTo(right) == 0;
    }

    private boolean sameText(String left, String right) {
        String a = left == null ? "" : left.trim();
        String b = right == null ? "" : right.trim();
        return a.equals(b);
    }

    private String billKey(String packageNo, String subrange) {
        return (packageNo == null ? "" : packageNo) + "|" + (subrange == null ? "" : subrange);
    }

    private void validate(
        ParsedXmlMessage request,
        TradeBillDetail detail,
        BillRecord bill,
        String expectedSeller,
        boolean allowProcessing
    ) {
        if (bill == null) {
            throw new BusinessValidationException("BILL_NOT_FOUND", "票据包不存在");
        }
        if (request.getTradeClearType() != null && !"CT01".equals(request.getTradeClearType())) {
            throw new BusinessValidationException(
                "TRADE_CLEAR_TYPE_INVALID",
                "仅支持全额清算（CT01），当前：" + request.getTradeClearType()
            );
        }
        String businessType = request.getTradeBusinessType();
        if ("BT01".equals(businessType)) {
            if (!"TDD02".equals(request.getTradeDirection())
                && !"TDD01".equals(request.getTradeDirection())) {
                throw new BusinessValidationException(
                    "TRADE_FAMILY_INVALID",
                    "转贴现对话报价交易方向必须为 TDD01（买入）或 TDD02（卖出）"
                );
            }
            if ("0".equals(request.getQuoteOperation())
                && !"TDD02".equals(request.getTradeDirection())) {
                throw new BusinessValidationException(
                    "TRADE_FAMILY_INVALID",
                    "转贴现对话报价首次发起仅支持卖出方向（TDD02）"
                );
            }
        } else if ("BT02".equals(businessType)) {
            if (!"CRD02".equals(request.getTradeDirection())
                && !"CRD01".equals(request.getTradeDirection())) {
                throw new BusinessValidationException(
                    "TRADE_FAMILY_INVALID",
                    "质押式回购对话报价交易方向必须为 CRD01 或 CRD02"
                );
            }
            if ("0".equals(request.getQuoteOperation())
                && !"CRD02".equals(request.getTradeDirection())) {
                throw new BusinessValidationException(
                    "TRADE_FAMILY_INVALID",
                    "质押式回购对话报价首次发送仅限正回购方（CRD02）发起"
                );
            }
            if (request.getBuyAmount() == null
                || request.getBuyAmount().signum() <= 0
                || request.getBuyAmount().compareTo(request.getTradeSumAmount()) > 0) {
                throw new BusinessValidationException(
                    "TRADE_BUY_AMOUNT_INVALID",
                    "质押式回购金额必须大于零且不超过票据（包）总额"
                );
            }
            if ("CSM01".equals(request.getSelectType())
                && request.getPackSeq() != null
                && !request.getPackSeq().isEmpty()) {
                throw new BusinessValidationException(
                    "TRADE_PACK_SEQ_INVALID",
                    "挑票类型为单票（CSM01）时票据包编号必须为空"
                );
            }
            if ("CSM02".equals(request.getSelectType())
                && (request.getPackSeq() == null || request.getPackSeq().isEmpty())) {
                throw new BusinessValidationException(
                    "TRADE_PACK_SEQ_MISSING",
                    "挑票类型为票据包（CSM02）时票据包编号不能为空"
                );
            }
            if (request.getSecondSettlementDate() == null
                || request.getTradeSetDate() == null
                || !request.getSecondSettlementDate().isAfter(request.getTradeSetDate())) {
                throw new BusinessValidationException(
                    "TRADE_SETTLEMENT_DATE_INVALID",
                    "到期结算日必须晚于首期结算日"
                );
            }
        } else if ("BT03".equals(businessType)) {
            if (!"CRD02".equals(request.getTradeDirection())
                && !"CRD01".equals(request.getTradeDirection())) {
                throw new BusinessValidationException(
                    "TRADE_FAMILY_INVALID",
                    "买断式回购对话报价交易方向必须为 CRD01 或 CRD02"
                );
            }
            if ("0".equals(request.getQuoteOperation())
                && !"CRD02".equals(request.getTradeDirection())) {
                throw new BusinessValidationException(
                    "TRADE_FAMILY_INVALID",
                    "买断式回购对话报价首次发送仅限正回购方（CRD02）发起"
                );
            }
            if (request.getSecondTradeRate() != null
                && (request.getSecondTradeRate().signum() < 0
                    || request.getSecondTradeRate().compareTo(BigDecimal.ONE) >= 0)) {
                throw new BusinessValidationException(
                    "TRADE_RATE_INVALID",
                    "买断式回购到期利率必须满足 0<=利率<1"
                );
            }
            if (request.getSecondSettlementDate() == null
                || request.getTradeSetDate() == null
                || !request.getSecondSettlementDate().isAfter(request.getTradeSetDate())) {
                throw new BusinessValidationException(
                    "TRADE_SETTLEMENT_DATE_INVALID",
                    "到期结算日必须晚于首期结算日"
                );
            }
        } else {
            throw new BusinessValidationException(
                "TRADE_FAMILY_INVALID",
                "不支持的对话报价业务类型：" + businessType
            );
        }
        if (!bill.getCurrentHolderParticipantCode().equals(expectedSeller)) {
            throw new BusinessValidationException(
                "TRADE_SELLER_INVALID",
                "报价卖出/正回购方必须为票据当前持票人：" + bill.getPackageNo()
            );
        }
        if (request.getCounterpartyBranch() == null) {
            throw new BusinessValidationException("TRADE_BUYER_MISSING", "缺少交易对手机构");
        }
        if (!"ME02".equals(request.getTradeCdMedia())) {
            throw new BusinessValidationException(
                "TRADE_BILL_IDENTITY_INVALID",
                "票据介质仅支持电票（ME02）"
            );
        }
        LocalDate minMaturityAfter = ("BT02".equals(businessType) || "BT03".equals(businessType))
            ? request.getSecondSettlementDate()
            : request.getTradeSetDate();
        tradeSupportService.validateTradableBill(
            bill,
            request.getTradeCdType(),
            minMaturityAfter,
            allowProcessing,
            detail.getSubrange(),
            detail.getFaceAmount()
        );
        if (request.getTradeRate() == null
            || request.getTradeRate().signum() < 0
            || request.getTradeRate().compareTo(BigDecimal.ONE) >= 0) {
            throw new BusinessValidationException("TRADE_RATE_INVALID", "交易利率必须满足 0<=利率<1");
        }
        if (request.getTradeSetAmount() == null
            || request.getTradeSetAmount().signum() <= 0
            || request.getTradeSetAmount().compareTo(request.getTradeSumAmount()) > 0) {
            throw new BusinessValidationException(
                "TRADE_SETTLEMENT_INVALID",
                "结算金额必须大于零且不超过票据总额"
            );
        }
    }

    /**
     * 锁定本次报价涉及的票据，并保留后续成交或撤销时可恢复的占用关系。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param bills 待处理的b集合。
     * @param businessCase 业务案例对象，类型为 `BusinessCaseRecord`，作为“lockBills”处理的输入。
     */
    private void lockBills(
        MessageRecord source,
        List<BillRecord> bills,
        BusinessCaseRecord businessCase
    ) {
        for (BillRecord bill : bills) {
            if ("处理中".equals(bill.getCirculationFlag())) {
                continue;
            }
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
                "TRADE_QUOTE_APPLIED",
                "exchange-simulator"
            );
        }
    }

    /**
     * 处理`RemovedBills`涉及的主数据、权属或并发状态变更。
     *
     * <p>实现要点：使用行锁或锁定查询取得当前业务记录，为并发状态变更建立一致性基础；按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param existing 现有对象，类型为 `TradeQuoteRecord`，作为“releaseRemovedBills”处理的输入。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param businessCase 业务案例对象，类型为 `BusinessCaseRecord`，作为“releaseRemovedBills”处理的输入。
     */
    private void releaseRemovedBills(
        MessageRecord source,
        TradeQuoteRecord existing,
        List<BillRecord> retainedBills,
        BusinessCaseRecord businessCase
    ) {
        Set<String> retained = new HashSet<String>();
        for (BillRecord bill : retainedBills) {
            retained.add(billKey(bill.getPackageNo(), tradeSupportService.defaultRange(bill)));
        }
        for (TradeBillRecord old : tradeFamilyMapper.findTradeBills(
            "DIALOGUE_QUOTE",
            existing.getId()
        )) {
            if (retained.contains(billKey(old.getPackageNo(), old.getSubrange()))) {
                continue;
            }
            BillRecord bill = tradeSupportService.lockBill(
                businessMapper,
                old.getPackageNo(),
                old.getSubrange()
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
                    "TRADE_QUOTE_BILL_REMOVED",
                    "exchange-simulator"
                );
            }
        }
    }

    private String buyerChannel(String buyerBranch) {
        String resolved = tradeSupportService.channelForParticipant(buyerBranch);
        return resolved == null || resolved.isEmpty() ? buyerBranch : resolved;
    }

    /**
     * 生成报价所需的业务对象、XML 片段或执行结果。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值；把新建记录写入数据库并保留业务关联。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param bill 票据对象，类型为 `BillRecord`，作为“createQuote”处理的输入。
     * @param businessCase 业务案例对象，类型为 `BusinessCaseRecord`，作为“createQuote”处理的输入。
     * @param quoteId 交易报价业务标识。
     *
     * @return 返回读取、创建或更新后的 `TradeQuoteRecord` 记录。
     */
    private TradeQuoteRecord createQuote(
        MessageRecord source,
        ParsedXmlMessage request,
        BillRecord bill,
        BusinessCaseRecord businessCase,
        String quoteId
    ) {
        TradeQuoteRecord quote = new TradeQuoteRecord();
        quote.setBusinessCaseId(businessCase.getId());
        quote.setApplicationMessageInstanceId(source.getId());
        quote.setQuoteId(quoteId);
        quote.setQuoteMessageId(source.getMessageId());
        quote.setBusinessType(request.getTradeBusinessType());
        quote.setTradeDirection(request.getTradeDirection());
        quote.setSellerBranch(request.getSelfBranch());
        quote.setSellerUser(request.getSelfUser());
        quote.setBuyerBranch(request.getCounterpartyBranch());
        quote.setBuyerUser(request.getCounterpartyUser());
        quote.setPackageNo(request.getPackageNo());
        quote.setSubrange(request.getSubrange());
        quote.setBillType(request.getTradeCdType());
        quote.setMediaCode(request.getTradeCdMedia());
        quote.setDraftNumber(request.getDraftNumber());
        quote.setSumAmount(request.getTradeSumAmount());
        quote.setStandardAmount(request.getStandardAmount());
        quote.setTenorDays(request.getTradeTenorDays());
        quote.setPartialDeal(request.getPartialDeal());
        quote.setQuoteTime(request.getQuoteTime());
        quote.setSettlementSpeed(request.getSettlementSpeed());
        quote.setClearType(request.getTradeClearType());
        quote.setLatestSettlementTime(request.getLatestSetTime());
        quote.setSettlementMode(request.getTradeSetMode());
        quote.setSettlementAmount(request.getTradeSetAmount());
        quote.setSettlementDate(request.getTradeSetDate());
        quote.setTradeRate(request.getTradeRate());
        quote.setPayInterest(request.getPayInterest());
        quote.setYieldRate(request.getYieldRate());
        quote.setDueDate(request.getTradeDueDate());
        quote.setMaturityDate(request.getMaturityDate());
        quote.setOriginalBillStatus(bill.getBillStatus());
        quote.setOriginalCirculationFlag(bill.getCirculationFlag());
        quote.setOriginalHolderParticipantCode(bill.getCurrentHolderParticipantCode());
        quote.setOriginalHolderParticipantIdentifier(
            bill.getCurrentHolderParticipantIdentifier()
        );
        quote.setOriginalHolderChannelCode(bill.getCurrentHolderChannelCode());
        quote.setOriginalSumAmount(request.getTradeSumAmount());
        quote.setFilledAmount(BigDecimal.ZERO);
        quote.setRemainingAmount(request.getTradeSumAmount());
        quote.setClearingStatus("PENDING");
        quote.setBuyAmount(request.getBuyAmount());
        quote.setSecondSettlementAmount(request.getSecondSettlementAmount());
        quote.setSecondSettlementDate(request.getSecondSettlementDate());
        quote.setSecondTradeRate(request.getSecondTradeRate());
        quote.setSecondPayInterest(request.getSecondPayInterest());
        quote.setSelectType(request.getSelectType());
        quote.setPackSeq(request.getPackSeq());
        quote.setLastSenderBranch(request.getSelfBranch());
        quote.setSellerProductId(request.getProductId());
        quote.setBuyerProductId(request.getCounterpartyProductId());
        quote.setQuoteStatus("SENT");
        tradeMapper.insertQuote(quote);
        return quote;
    }

    /**
     * 按对话报价业务类型映射默认应答策略编码。
     *
     * @param businessType 交易业务类型（BT01/BT02/BT03）。
     * @return 默认应答策略编码。
     */
    private String policyBusinessType(String businessType) {
        if ("BT02".equals(businessType)) {
            return "TRADE_REPO_PLEDGE";
        }
        if ("BT03".equals(businessType)) {
            return "TRADE_REPO_BUYOUT";
        }
        return "TRADE_QUOTE";
    }

    /**
     * 生成受理确认所需的业务对象、XML 片段或执行结果，并保存报文实例、登记下行任务。
     *
     * <p>实现要点：保存报文实例、父子关系或业务案例关联，形成可追踪证据；登记下行 Outbox 任务并记录目标渠道、幂等键和报文字节。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param quoteId 交易报价业务标识。
     */
    private void generateReceiptConfirmation(
        MessageRecord source,
        ParsedXmlMessage request,
        String quoteId
    ) {
        String messageId = messageIdService.nextExchangeMessageId();
        String businessType = request.getTradeBusinessType() == null
            ? "BT01" : request.getTradeBusinessType();
        String receiptMessage = "BT02".equals(businessType)
            ? "质押式回购对话报价已受理"
            : ("BT03".equals(businessType) ? "买断式回购对话报价已受理" : "转贴现对话报价已受理");
        String applicantChannel = orchestrationService.applicantChannel(source, request.getSelfBranch());
        boolean internal = properties.isInternalSimulatedTarget(applicantChannel);
        MessageRecord confirmation = messageRecorder.recordGenerated(
            "CES.010.002",
            xmlWriter.ces010(
                messageId,
                LocalDateTime.now(clock),
                request.getMessageId(),
                request.getMessageCreatedAt(),
                properties.getSuccessCode(),
                receiptMessage,
                quoteId,
                businessType
            ),
            headerFactory.outgoing(
                "CES.010.002",
                messageId,
                properties.getExchangeChannelCode(),
                applicantChannel,
                applicantChannel,
                properties.getExchangeChannelCode(),
                "D"
            ),
            source.getCorrelationId(),
            source.getId(),
            source.getId(),
            source.getBusinessCaseId(),
            "EXCHANGE",
            orchestrationService.logicalDirectionTo(applicantChannel),
            internal ? "COMPLETED" : "GENERATED"
        );
        if (!internal) {
            outboxService.enqueueToA(confirmation, 1);
        }
    }

    private String generateForward(
        MessageRecord source,
        ParsedXmlMessage request,
        TradeQuoteRecord quote,
        String targetChannel,
        boolean receiverIsBuyer
    ) {
        String messageId = messageIdService.nextExchangeMessageId();
        boolean callback = properties.isExternalCallbackChannel(targetChannel);
        String businessType = quote.getBusinessType() == null ? "BT01" : quote.getBusinessType();
        String forwardCode;
        String forwardXml;
        java.util.List<TradeBillRecord> tradeBills =
            tradeFamilyMapper.findTradeBills("DIALOGUE_QUOTE", quote.getId());
        if ("BT02".equals(businessType)) {
            forwardCode = "CES.005.002";
            forwardXml = xmlWriter.ces005(
                messageId,
                LocalDateTime.now(clock),
                request.getMessageId(),
                request.getMessageCreatedAt(),
                quote,
                request.getQuoteOperation(),
                tradeBills,
                receiverIsBuyer
            );
        } else if ("BT03".equals(businessType)) {
            forwardCode = "CES.008.002";
            forwardXml = xmlWriter.ces008(
                messageId,
                LocalDateTime.now(clock),
                request.getMessageId(),
                request.getMessageCreatedAt(),
                quote,
                request.getQuoteOperation(),
                tradeBills,
                receiverIsBuyer
            );
        } else {
            forwardCode = "CES.002.002";
            forwardXml = xmlWriter.ces002(
                messageId,
                LocalDateTime.now(clock),
                request.getMessageId(),
                request.getMessageCreatedAt(),
                quote,
                request.getQuoteOperation(),
                tradeBills,
                receiverIsBuyer
            );
        }
        MessageRecord forward = messageRecorder.recordGenerated(
            forwardCode,
            forwardXml,
            headerFactory.outgoing(
                forwardCode,
                messageId,
                properties.getExchangeChannelCode(),
                targetChannel,
                orchestrationService.applicantChannel(source, request.getSelfBranch()),
                targetChannel,
                "D"
            ),
            source.getCorrelationId(),
            source.getId(),
            source.getId(),
            source.getBusinessCaseId(),
            "EXCHANGE",
            tradeSupportService.logicalDirectionTo(targetChannel),
            callback ? "GENERATED" : "COMPLETED"
        );
        if (callback) {
            outboxService.enqueueToA(forward, 2);
        }
        return messageId;
    }

    private void generateFailure(
        MessageRecord source,
        ParsedXmlMessage request,
        String resultCode,
        String reason
    ) {
        String messageId = messageIdService.nextExchangeMessageId();
        String businessType = request.getTradeBusinessType() == null
            ? "BT01" : request.getTradeBusinessType();
        String applicantChannel = orchestrationService.applicantChannel(source, request.getSelfBranch());
        boolean internal = properties.isInternalSimulatedTarget(applicantChannel);
        String safeCode = resultCode == null || resultCode.trim().isEmpty()
            ? "TRADE_VALIDATION_FAILED"
            : (resultCode.length() > 128 ? resultCode.substring(0, 128) : resultCode);
        String safeReason = reason == null ? safeCode
            : (reason.length() > 256 ? reason.substring(0, 256) : reason);
        MessageRecord confirmation = messageRecorder.recordGenerated(
            "CES.010.002",
            xmlWriter.ces010(
                messageId,
                LocalDateTime.now(clock),
                request.getMessageId(),
                request.getMessageCreatedAt(),
                properties.getFailureCode(),
                safeReason,
                request.getQuoteId(),
                businessType
            ),
            headerFactory.outgoing(
                "CES.010.002",
                messageId,
                properties.getExchangeChannelCode(),
                applicantChannel,
                applicantChannel,
                properties.getExchangeChannelCode(),
                "D"
            ),
            source.getCorrelationId(),
            source.getId(),
            source.getId(),
            source.getBusinessCaseId(),
            "EXCHANGE",
            orchestrationService.logicalDirectionTo(applicantChannel),
            internal ? "COMPLETED" : "GENERATED"
        );
        if (!internal) {
            outboxService.enqueueToA(confirmation, 1);
        }
        messageMapper.markProcessed(
            source.getId(),
            "REJECTED",
            safeCode,
            properties.getFailureCode(),
            source.getBusinessCaseId()
        );
    }
}
