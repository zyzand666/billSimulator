package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.ApprovalTaskRecord;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BusinessCaseRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.RediscountApplyRecord;
import com.finance.billsim.domain.RediscountCreditRecord;
import com.finance.billsim.domain.RediscountRelationRecord;
import com.finance.billsim.domain.TradeBillDetail;
import com.finance.billsim.domain.TradeBillRecord;
import com.finance.billsim.domain.TradeDealRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.RediscountMapper;
import com.finance.billsim.persistence.mapper.SimulationMapper;
import com.finance.billsim.persistence.mapper.TradeFamilyMapper;
import com.finance.billsim.protocol.ParsedXmlMessage;
import com.finance.billsim.protocol.RediscountXmlWriter;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.protocol.TransportHeaderCodec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 再贴现全流程业务处理器与人行模拟审批/通知服务（覆盖 CES.020 ～ CES.027）。
 *
 * <p><b>职责契约：</b>业务边界：统一处理再贴现质押式回购（CES.020/021）、再贴现买断（CES.022/023）、
 * 人行审批拒绝退回（CES.024）、再贴现作废（CES.025）、人行再贴现授信通知（CES.026）与受理关系通知（CES.027），
 * 保证票据锁定、权属变更、成交单、审批任务与 Outbox 在同一事务内一致提交。
 * <p><b>结构说明：</b>支持按默认应答策略自动完成人行审批同意/退回，也支持人工通过再贴现管理接口逐笔审批与主动推送通知。
 * <p><b>关键不变量：</b>修改重发（ActType=1）与作废（CES.025）必须校验申请单处于 `RETURNED` 且 `ApplyRelId` 严格匹配。
 */
@Service
public class RediscountService implements MessageHandler {
    private static final String OBJECT_TYPE = "REDISCOUNT_APPLY";

    private final RediscountMapper rediscountMapper;
    private final BusinessMapper businessMapper;
    private final TradeFamilyMapper tradeFamilyMapper;
    private final MessageMapper messageMapper;
    private final SimulationMapper simulationMapper;
    private final SequenceSource sequenceSource;
    private final TradeIdService tradeIdService;
    private final TradeSupportService supportService;
    private final TradeSettlementSupportService settlementSupportService;
    private final RediscountXmlWriter xmlWriter;
    private final MessageRecorder messageRecorder;
    private final MessageIdService messageIdService;
    private final TransportHeaderFactory headerFactory;
    private final TransportHeaderCodec headerCodec;
    private final OutboxService outboxService;
    private final ApprovalOrchestrationService orchestrationService;
    private final ApprovalPolicyService approvalPolicyService;
    private final BusinessDateProvider businessDateProvider;
    private final InboundMessageService inboundMessageService;
    private final SimulatorProperties properties;
    private final Clock clock;

    /**
     * 构造再贴现业务处理器与管理服务。
     */
    public RediscountService(
        RediscountMapper rediscountMapper,
        BusinessMapper businessMapper,
        TradeFamilyMapper tradeFamilyMapper,
        MessageMapper messageMapper,
        SimulationMapper simulationMapper,
        SequenceSource sequenceSource,
        TradeIdService tradeIdService,
        TradeSupportService supportService,
        TradeSettlementSupportService settlementSupportService,
        RediscountXmlWriter xmlWriter,
        MessageRecorder messageRecorder,
        MessageIdService messageIdService,
        TransportHeaderFactory headerFactory,
        TransportHeaderCodec headerCodec,
        OutboxService outboxService,
        ApprovalOrchestrationService orchestrationService,
        ApprovalPolicyService approvalPolicyService,
        BusinessDateProvider businessDateProvider,
        @Lazy InboundMessageService inboundMessageService,
        SimulatorProperties properties,
        Clock clock
    ) {
        this.rediscountMapper = rediscountMapper;
        this.businessMapper = businessMapper;
        this.tradeFamilyMapper = tradeFamilyMapper;
        this.messageMapper = messageMapper;
        this.simulationMapper = simulationMapper;
        this.sequenceSource = sequenceSource;
        this.tradeIdService = tradeIdService;
        this.supportService = supportService;
        this.settlementSupportService = settlementSupportService;
        this.xmlWriter = xmlWriter;
        this.messageRecorder = messageRecorder;
        this.messageIdService = messageIdService;
        this.headerFactory = headerFactory;
        this.headerCodec = headerCodec;
        this.outboxService = outboxService;
        this.orchestrationService = orchestrationService;
        this.approvalPolicyService = approvalPolicyService;
        this.businessDateProvider = businessDateProvider;
        this.inboundMessageService = inboundMessageService;
        this.properties = properties;
        this.clock = clock;
    }

    @Override
    public boolean supports(String messageCode) {
        return "CES.020.002".equals(messageCode)
            || "CES.022.002".equals(messageCode)
            || "CES.025.002".equals(messageCode);
    }

    @Override
    @Transactional
    public String handle(
        MessageRecord source,
        ParsedXmlMessage request,
        String originalMessageCode
    ) {
        if ("CES.025.002".equals(source.getMessageCode())) {
            return handleVoid(source, request);
        }
        String expectedBusiType = "CES.020.002".equals(source.getMessageCode())
            ? "RBT02" : "RBT01";
        try {
            if (!expectedBusiType.equals(request.getTradeBusinessType())) {
                throw new BusinessValidationException(
                    "REDISCOUNT_BUSI_TYPE_INVALID",
                    "再贴现报文业务类型不匹配，期望 " + expectedBusiType
                );
            }
            if ("1".equals(request.getActType())) {
                return handleModify(source, request, expectedBusiType);
            }
            if (!"0".equals(request.getActType())) {
                throw new BusinessValidationException(
                    "REDISCOUNT_ACT_TYPE_INVALID",
                    "申请单操作标识必须为 0（发送）或 1（修改发送）"
                );
            }
            return handleCreate(source, request, expectedBusiType);
        } catch (BusinessValidationException exception) {
            supportService.fail(
                source,
                request,
                request.getApplyId(),
                expectedBusiType,
                exception.getCode(),
                exception.getMessage()
            );
            return "rejected: " + exception.getMessage();
        }
    }

    /**
     * 模拟人行审批同意，生成成交单并下发 CES.021.002（质押式）或 CES.023.002（买断）。
     *
     * @param applyId 17 位再贴现申请单编号。
     * @param acptUsrId 受理审核人 ID。
     * @param acptUsrName 受理审核人姓名。
     * @param completeUsrId 复核人 ID。
     * @param completeUsrName 复核人姓名。
     * @param approvalUsrId 审批人 ID。
     * @param approvalUsrName 审批人姓名。
     * @return 处理结果摘要（含成交单号与下发报文编号）。
     */
    /**
     * 供人工审批台办结再贴现待办任务时调用，统一转发至人行审批同意或退回流程。
     */
    @Transactional
    public InboundResult decideApprovalTask(
        ApprovalTaskRecord task,
        MessageRecord application,
        BusinessCaseRecord businessCase,
        boolean accepted,
        String note
    ) {
        RediscountApplyRecord apply =
            rediscountMapper.findApplyByBusinessCaseId(businessCase.getId());
        if (apply == null) {
            throw new BusinessValidationException("REDISCOUNT_NOT_FOUND", "再贴现申请单不存在");
        }
        if (accepted) {
            Map<String, Object> approved = approveByPboc(
                apply.getApplyId(), null, null, null, null, null, null
            );
            return new InboundResult(
                application.getId(),
                application.getCorrelationId(),
                application.getMessageCode(),
                "COMPLETED",
                "再贴现审批成交：" + approved.get("dealId")
            );
        }
        String safeNote = note == null || note.trim().isEmpty() ? "人工审批退回修改" : note.trim();
        Map<String, Object> rejected = rejectByPboc(
            apply.getApplyId(), null, null, safeNote, null, null, null, null, null, null
        );
        return new InboundResult(
            application.getId(),
            application.getCorrelationId(),
            application.getMessageCode(),
            "APPLICATION_ACCEPTED",
            "再贴现审批退回：" + rejected.get("applyRelId")
        );
    }

    @Transactional
    public Map<String, Object> approveByPboc(
        String applyId,
        String acptUsrId,
        String acptUsrName,
        String completeUsrId,
        String completeUsrName,
        String approvalUsrId,
        String approvalUsrName
    ) {
        RediscountApplyRecord initial = rediscountMapper.findApplyByApplyId(applyId);
        if (initial == null) {
            throw new BusinessValidationException("REDISCOUNT_NOT_FOUND", "再贴现申请单不存在：" + applyId);
        }
        BusinessCaseRecord businessCase =
            businessMapper.findBusinessCaseByIdForUpdate(initial.getBusinessCaseId());
        RediscountApplyRecord apply = rediscountMapper.findApplyByApplyId(applyId);
        if (apply == null || !"PENDING_ACCEPT".equals(apply.getApplyStatus())) {
            throw new BusinessValidationException(
                "REDISCOUNT_STATE_INVALID",
                "再贴现申请单不处于待受理状态，当前状态："
                    + (apply == null ? "不存在" : apply.getApplyStatus())
            );
        }
        MessageRecord source = messageMapper.findById(
            apply.getLastMessageInstanceId() == null
                ? apply.getApplicationMessageInstanceId()
                : apply.getLastMessageInstanceId()
        );
        List<TradeBillRecord> tradeBills =
            tradeFamilyMapper.findTradeBills(OBJECT_TYPE, apply.getId());
        if (tradeBills.isEmpty()) {
            throw new BusinessValidationException("REDISCOUNT_BILLS_MISSING", "再贴现申请单缺少标的票据");
        }
        boolean isPledge = "RBT02".equals(apply.getBusinessType());
        // 跨日审批重算：若人行审批当日对应的结算日已晚于原首期结算日，顺延结算日（兼容 CS00/CS01）并重算计息天数与结算金额。
        LocalDate today = businessDateProvider.currentDate();
        LocalDate targetFirstDate = "CS01".equals(apply.getSettlementSpeed())
            ? settlementSupportService.rollToBusinessDay(today.plusDays(1))
            : today;
        if (apply.getFirstSettlementDate() != null && targetFirstDate.isAfter(apply.getFirstSettlementDate())) {
            apply.setFirstSettlementDate(targetFirstDate);
            if (isPledge) {
                int days = apply.getTenorDays() == null || apply.getTenorDays() <= 0
                    ? 1 : apply.getTenorDays();
                LocalDate newSecondDate = settlementSupportService.rollToBusinessDay(
                    targetFirstDate.plusDays(days)
                );
                int actualDays = Math.max(1, (int) ChronoUnit.DAYS.between(targetFirstDate, newSecondDate));
                apply.setTenorDays(actualDays);
                apply.setSecondSettlementDate(newSecondDate);
                BigDecimal buyAmt = apply.getBuyAmount() == null
                    ? apply.getSumAmount() : apply.getBuyAmount();
                BigDecimal payInt = buyAmt.multiply(apply.getTradeRate())
                    .multiply(BigDecimal.valueOf(actualDays))
                    .divide(new BigDecimal("360"), 2, BigDecimal.ROUND_HALF_UP);
                apply.setPayInterest(payInt);
                apply.setFirstSettlementAmount(buyAmt.subtract(payInt));
                apply.setSecondSettlementAmount(buyAmt);
            } else {
                BigDecimal totalPayInt = BigDecimal.ZERO;
                BigDecimal weightedDays = BigDecimal.ZERO;
                for (TradeBillRecord tb : tradeBills) {
                    LocalDate mat = tb.getMaturityDate() == null ? tb.getDueDate() : tb.getMaturityDate();
                    long diff = ChronoUnit.DAYS.between(targetFirstDate, mat);
                    if (diff <= 0) {
                        throw new BusinessValidationException(
                            "BILL_MATURITY_INVALID",
                            "跨日审批失败，标的票据已到期：" + tb.getPackageNo()
                        );
                    }
                    int remDays = (int) diff;
                    tb.setTenorDays(remDays);
                    BigDecimal billInt = tb.getFaceAmount().multiply(apply.getTradeRate())
                        .multiply(BigDecimal.valueOf(remDays))
                        .divide(new BigDecimal("360"), 2, BigDecimal.ROUND_HALF_UP);
                    totalPayInt = totalPayInt.add(billInt);
                    weightedDays = weightedDays.add(tb.getFaceAmount().multiply(BigDecimal.valueOf(remDays)));
                }
                int avgDays = apply.getSumAmount().signum() > 0
                    ? weightedDays.divide(apply.getSumAmount(), 0, BigDecimal.ROUND_HALF_UP).intValue()
                    : 1;
                apply.setTenorDays(Math.max(1, avgDays));
                apply.setPayInterest(totalPayInt);
                apply.setFirstSettlementAmount(apply.getSumAmount().subtract(totalPayInt));
            }
        }
        // 审批成交前全量锁定并复检标的票据状态、持票人、风险与到期日，确保多票原子性。
        LocalDate minMaturityAfter = isPledge
            ? apply.getSecondSettlementDate()
            : apply.getFirstSettlementDate();
        List<BillRecord> lockedBills = new ArrayList<BillRecord>();
        for (TradeBillRecord tradeBill : tradeBills) {
            BillRecord bill = supportService.lockBill(
                businessMapper,
                tradeBill.getPackageNo(),
                tradeBill.getSubrange()
            );
            if (bill == null) {
                throw new BusinessValidationException("BILL_NOT_FOUND", "标的票据不存在：" + tradeBill.getPackageNo());
            }
            if (!apply.getRqBranch().equals(bill.getCurrentHolderParticipantCode())) {
                throw new BusinessValidationException("REDISCOUNT_BILL_OWNER_INVALID", "标的票据持票机构已变更：" + bill.getPackageNo());
            }
            if (!"处理中".equals(bill.getCirculationFlag())) {
                throw new BusinessValidationException("BILL_STATE_INVALID", "标的票据已非处理中状态：" + bill.getPackageNo());
            }
            supportService.validateTradableBill(
                bill,
                apply.getBillType(),
                minMaturityAfter,
                true,
                tradeBill.getSubrange(),
                tradeBill.getFaceAmount()
            );
            lockedBills.add(bill);
        }
        String dealId = tradeIdService.nextDealId();
        LocalDateTime now = LocalDateTime.now(clock);
        String eventCode = isPledge ? "REDISCOUNT_PLEDGE_DEAL" : "REDISCOUNT_BUYOUT_DEAL";
        List<BillRecord> settledBills = new ArrayList<BillRecord>();
        for (int i = 0; i < tradeBills.size(); i++) {
            TradeBillRecord tradeBill = tradeBills.get(i);
            BillRecord bill = lockedBills.get(i);
            if (isPledge) {
                // 附录6：再贴现质押式回购成交后票据状态为已收票/已质押，持票人仍为申请机构。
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
                    "pboc-simulator"
                );
            } else {
                String cpChannel = supportService.channelForParticipant(apply.getCpBranch());
                orchestrationService.transitionBill(
                    source,
                    bill,
                    businessCase,
                    "已收票",
                    "可流通",
                    bill.getTransferabilityMark(),
                    apply.getCpBranch(),
                    apply.getCpBranch(),
                    cpChannel == null ? apply.getCpBranch() : cpChannel,
                    eventCode,
                    "pboc-simulator"
                );
            }
            settledBills.add(businessMapper.findBillById(bill.getId()));
            tradeFamilyMapper.updateTradeBillStatus(tradeBill.getId(), "FILLED");
        }
        apply.setDealId(dealId);
        apply.setDealTime(now);
        apply.setApprResult("SU00");
        apply.setAcptUsrId(defaultText(acptUsrId, "PBOC01"));
        apply.setAcptUsrName(defaultText(acptUsrName, "人行受理审核员"));
        apply.setCompleteUsrId(defaultText(completeUsrId, "PBOC02"));
        apply.setCompleteUsrName(defaultText(completeUsrName, "人行复核员"));
        apply.setApprovalUsrId(defaultText(approvalUsrId, "PBOC03"));
        apply.setApprovalUsrName(defaultText(approvalUsrName, "人行审批员"));
        apply.setApplyStatus("DEAL_DONE");

        String noticeCode = isPledge ? "CES.021.002" : "CES.023.002";
        String noticeMsgId = messageIdService.nextExchangeMessageId();
        String noticeXml = isPledge
            ? xmlWriter.ces021(noticeMsgId, now, apply, tradeBills)
            : xmlWriter.ces023(noticeMsgId, now, apply, tradeBills);
        String targetChannel = supportService.ticketSystemChannel(
            source,
            supportService.channelForParticipant(apply.getRqBranch())
        );
        Long rootMessageId = source.getRootMessageId() == null ? source.getId() : source.getRootMessageId();
        MessageRecord notice = messageRecorder.recordGenerated(
            noticeCode,
            noticeXml,
            headerFactory.outgoing(
                noticeCode,
                noticeMsgId,
                properties.getExchangeChannelCode(),
                targetChannel,
                properties.getExchangeChannelCode(),
                targetChannel,
                "D"
            ),
            source.getCorrelationId(),
            rootMessageId,
            source.getId(),
            businessCase.getId(),
            "EXCHANGE",
            supportService.logicalDirectionTo(targetChannel),
            properties.isExternalCallbackChannel(targetChannel) ? "GENERATED" : "COMPLETED"
        );
        if (properties.isExternalCallbackChannel(targetChannel)) {
            outboxService.enqueueToA(notice, 3);
        }
        apply.setResponseMessageInstanceId(notice.getId());
        if (rediscountMapper.updateApply(apply) != 1) {
            throw new BusinessValidationException("REDISCOUNT_CONFLICT", "再贴现申请单发生并发更新");
        }
        TradeDealRecord deal = new TradeDealRecord();
        deal.setBusinessCaseId(businessCase.getId());
        deal.setTradeObjectType(OBJECT_TYPE);
        deal.setTradeObjectId(apply.getId());
        deal.setDealId(dealId);
        deal.setTradeType("TT01");
        deal.setBusinessType(apply.getBusinessType());
        deal.setSellerBranch(apply.getRqBranch());
        deal.setBuyerBranch(apply.getCpBranch());
        deal.setSellerUser(apply.getRqUser());
        deal.setBuyerUser(apply.getApprovalUsrId());
        deal.setDealAmount(isPledge && apply.getBuyAmount() != null
            ? apply.getBuyAmount() : apply.getSumAmount());
        deal.setSettlementAmount(apply.getFirstSettlementAmount());
        deal.setSecondSettlementAmount(apply.getSecondSettlementAmount());
        deal.setFirstSettlementDate(apply.getFirstSettlementDate());
        deal.setSecondSettlementDate(apply.getSecondSettlementDate());
        deal.setTradeRate(apply.getTradeRate());
        deal.setSettlementMode(apply.getSettlementMode());
        deal.setClearType(apply.getClearType());
        deal.setClearingStatus("COMPLETED");
        deal.setDealStatus("COMPLETED");
        deal.setResponseMessageInstanceId(notice.getId());
        tradeFamilyMapper.insertDeal(deal);

        String deliveryOrderNo = settlementSupportService.emitTradeCas001(
            notice,
            source.getCorrelationId(),
            businessCase.getId(),
            dealId,
            isPledge ? "RE3021" : "RE3011",
            apply.getSettlementMode(),
            apply.getClearType(),
            apply.getFirstSettlementAmount(),
            apply.getPayInterest(),
            settledBills,
            apply.getRqBranch(),
            apply.getCpBranch(),
            true,
            null
        );
        if (!isPledge) {
            settlementSupportService.emitCim025ForBills(
                notice,
                null,
                null,
                deliveryOrderNo,
                source.getCorrelationId(),
                businessCase.getId(),
                apply.getCpBranch(),
                settledBills
            );
        }

        orchestrationService.updateBusinessCase(businessCase, "COMPLETED", eventCode);
        messageMapper.markProcessed(
            source.getId(),
            "COMPLETED",
            eventCode,
            properties.getSuccessCode(),
            businessCase.getId()
        );
        completeApprovalTaskIfExists(businessCase.getId(), "COMPLETED", null);

        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("applyId", apply.getApplyId());
        result.put("dealId", dealId);
        result.put("applyStatus", apply.getApplyStatus());
        result.put("messageCode", noticeCode);
        result.put("messageInstanceId", notice.getId());
        return result;
    }

    /**
     * 模拟人行审批拒绝退回机构，生成新的 ApplyRelId 并下发 CES.024.002。
     *
     * @param applyId 17 位再贴现申请单编号。
     * @param acptUsrId 受理审核人 ID。
     * @param acptUsrName 受理审核人姓名。
     * @param acptUsrNote 受理审核人退回意见。
     * @param completeUsrId 复核人 ID（可选）。
     * @param completeUsrName 复核人姓名（可选）。
     * @param completeUsrNote 复核人意见（可选）。
     * @param approvalUsrId 审批人 ID（可选）。
     * @param approvalUsrName 审批人姓名（可选）。
     * @param approvalUsrNote 审批人意见（可选）。
     * @return 处理结果摘要（含新 ApplyRelId 与下发报文编号）。
     */
    @Transactional
    public Map<String, Object> rejectByPboc(
        String applyId,
        String acptUsrId,
        String acptUsrName,
        String acptUsrNote,
        String completeUsrId,
        String completeUsrName,
        String completeUsrNote,
        String approvalUsrId,
        String approvalUsrName,
        String approvalUsrNote
    ) {
        RediscountApplyRecord initial = rediscountMapper.findApplyByApplyId(applyId);
        if (initial == null) {
            throw new BusinessValidationException("REDISCOUNT_NOT_FOUND", "再贴现申请单不存在：" + applyId);
        }
        BusinessCaseRecord businessCase =
            businessMapper.findBusinessCaseByIdForUpdate(initial.getBusinessCaseId());
        RediscountApplyRecord apply = rediscountMapper.findApplyByApplyId(applyId);
        if (apply == null || !"PENDING_ACCEPT".equals(apply.getApplyStatus())) {
            throw new BusinessValidationException(
                "REDISCOUNT_STATE_INVALID",
                "再贴现申请单不处于待受理状态，当前状态："
                    + (apply == null ? "不存在" : apply.getApplyStatus())
            );
        }
        MessageRecord source = messageMapper.findById(
            apply.getLastMessageInstanceId() == null
                ? apply.getApplicationMessageInstanceId()
                : apply.getLastMessageInstanceId()
        );
        List<TradeBillRecord> tradeBills =
            tradeFamilyMapper.findTradeBills(OBJECT_TYPE, apply.getId());
        String nextRelId = tradeIdService.nextRediscountRelId();
        apply.setApplyRelId(nextRelId);
        apply.setApprResult("SU01");
        apply.setAcptUsrId(defaultText(acptUsrId, "PBOC01"));
        apply.setAcptUsrName(defaultText(acptUsrName, "人行受理审核员"));
        apply.setAcptUsrNote(defaultText(acptUsrNote, "请核对再贴现标的票据与影像资料后重新提交"));
        apply.setCompleteUsrId(blankToNull(completeUsrId));
        apply.setCompleteUsrName(blankToNull(completeUsrName));
        apply.setCompleteUsrNote(blankToNull(completeUsrNote));
        apply.setApprovalUsrId(blankToNull(approvalUsrId));
        apply.setApprovalUsrName(blankToNull(approvalUsrName));
        apply.setApprovalUsrNote(blankToNull(approvalUsrNote));
        apply.setApplyStatus("RETURNED");

        LocalDateTime now = LocalDateTime.now(clock);
        String noticeMsgId = messageIdService.nextExchangeMessageId();
        String noticeXml = xmlWriter.ces024(noticeMsgId, now, apply, tradeBills);
        String targetChannel = supportService.ticketSystemChannel(
            source,
            supportService.channelForParticipant(apply.getRqBranch())
        );
        MessageRecord notice = messageRecorder.recordGenerated(
            "CES.024.002",
            noticeXml,
            headerFactory.outgoing(
                "CES.024.002",
                noticeMsgId,
                properties.getExchangeChannelCode(),
                targetChannel,
                properties.getExchangeChannelCode(),
                targetChannel,
                "D"
            ),
            source.getCorrelationId(),
            source.getId(),
            source.getId(),
            businessCase.getId(),
            "EXCHANGE",
            supportService.logicalDirectionTo(targetChannel),
            properties.isExternalCallbackChannel(targetChannel) ? "GENERATED" : "COMPLETED"
        );
        if (properties.isExternalCallbackChannel(targetChannel)) {
            outboxService.enqueueToA(notice, 3);
        }
        apply.setResponseMessageInstanceId(notice.getId());
        if (rediscountMapper.updateApply(apply) != 1) {
            throw new BusinessValidationException("REDISCOUNT_CONFLICT", "再贴现申请单发生并发更新");
        }
        orchestrationService.updateBusinessCase(
            businessCase,
            "ACCEPTANCE_PENDING",
            "REDISCOUNT_RETURNED"
        );
        messageMapper.markProcessed(
            source.getId(),
            "APPLICATION_ACCEPTED",
            "REDISCOUNT_RETURNED",
            properties.getRejectCode(),
            businessCase.getId()
        );
        completeApprovalTaskIfExists(businessCase.getId(), "REJECTED", null);

        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("applyId", apply.getApplyId());
        result.put("applyRelId", nextRelId);
        result.put("applyStatus", apply.getApplyStatus());
        result.put("messageCode", "CES.024.002");
        result.put("messageInstanceId", notice.getId());
        return result;
    }

    /**
     * 人行主动下发再贴现授信通知（CES.026.002），并落库更新再贴现授信台账。
     *
     * @param branchCode 机构参与者代码（9 位）。
     * @param targetChannelCode 目标接收渠道代码（6 位，可空时按机构解析）。
     * @param credits 授信明细列表（1 至 2 条：authType=2 或 3）。
     * @return 发送结果摘要。
     */
    @Transactional
    public Map<String, Object> sendCreditNotice(
        String branchCode,
        String targetChannelCode,
        List<RediscountCreditRecord> credits
    ) {
        if (branchCode == null || !branchCode.matches("\\d{9}")) {
            throw new BusinessValidationException("REDISCOUNT_BRANCH_INVALID", "机构参与者代码必须为 9 位数字");
        }
        if (credits == null || credits.isEmpty() || credits.size() > 2) {
            throw new BusinessValidationException("REDISCOUNT_CREDIT_EMPTY", "授信项数量必须为 1 至 2 条");
        }
        Set<String> seenTypes = new HashSet<String>();
        for (RediscountCreditRecord item : credits) {
            if (!"2".equals(item.getAuthType()) && !"3".equals(item.getAuthType())) {
                throw new BusinessValidationException(
                    "REDISCOUNT_AUTH_TYPE_INVALID",
                    "再贴现授信类型仅支持 2（授信余额）或 3（当月累计发生额）"
                );
            }
            if (!seenTypes.add(item.getAuthType())) {
                throw new BusinessValidationException(
                    "REDISCOUNT_AUTH_TYPE_DUPLICATE",
                    "授信通知中不得包含重复的授信类型：" + item.getAuthType()
                );
            }
            if (item.getAuthAmount() == null || item.getAuthAmount().signum() < 0) {
                throw new BusinessValidationException("REDISCOUNT_AUTH_AMT_INVALID", "授信额度不能小于 0");
            }
            if (!"0".equals(item.getIsValid()) && !"1".equals(item.getIsValid())) {
                throw new BusinessValidationException(
                    "REDISCOUNT_CREDIT_VALID_INVALID",
                    "授信生效标志必须为 0（失效）或 1（有效）"
                );
            }
        }
        String resolvedChannel = blankToNull(targetChannelCode);
        if (resolvedChannel == null) {
            resolvedChannel = supportService.channelForParticipant(branchCode);
        }
        if (resolvedChannel == null || resolvedChannel.length() != 6) {
            throw new BusinessValidationException(
                "REDISCOUNT_CHANNEL_NOT_FOUND",
                "未找到机构 " + branchCode + " 对应的有效 6 位业务办理渠道，请显式指定目标渠道"
            );
        }
        LocalDateTime now = LocalDateTime.now(clock);
        String messageId = messageIdService.nextExchangeMessageId();
        String xml = xmlWriter.ces026(messageId, now, branchCode, credits);
        boolean external = properties.isExternalCallbackChannel(resolvedChannel);
        MessageRecord notice = messageRecorder.recordGenerated(
            "CES.026.002",
            xml,
            headerFactory.outgoing(
                "CES.026.002",
                messageId,
                properties.getExchangeChannelCode(),
                resolvedChannel,
                properties.getExchangeChannelCode(),
                resolvedChannel,
                "D"
            ),
            messageId,
            null,
            null,
            null,
            "EXCHANGE",
            supportService.logicalDirectionTo(resolvedChannel),
            external ? "GENERATED" : "COMPLETED"
        );
        if (external) {
            outboxService.enqueueToA(notice, 1);
        }
        for (RediscountCreditRecord item : credits) {
            RediscountCreditRecord existing =
                rediscountMapper.findCreditByKey(branchCode, item.getAuthType());
            if (existing == null) {
                RediscountCreditRecord created = new RediscountCreditRecord();
                created.setId(sequenceSource.next("REDISCOUNT_CREDIT_ID"));
                created.setBranchCode(branchCode);
                created.setAuthType(item.getAuthType());
                created.setAuthAmount(item.getAuthAmount());
                created.setIsValid(item.getIsValid());
                created.setLastMessageInstanceId(notice.getId());
                rediscountMapper.insertCredit(created);
            } else {
                existing.setAuthAmount(item.getAuthAmount());
                existing.setIsValid(item.getIsValid());
                existing.setLastMessageInstanceId(notice.getId());
                rediscountMapper.updateCredit(existing);
            }
        }
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("messageCode", "CES.026.002");
        result.put("messageId", messageId);
        result.put("messageInstanceId", notice.getId());
        result.put("branchCode", branchCode);
        result.put("targetChannelCode", resolvedChannel);
        result.put("count", credits.size());
        return result;
    }

    /**
     * 人行主动下发再贴现受理关系通知（CES.027.002），并落库维护受理关系台账。
     *
     * @param tpMk 操作类型（0=新增，1=删除）。
     * @param cpBranchCode 人行机构参与者代码（9 位）。
     * @param branchCode 机构参与者代码（9 位）。
     * @param targetChannelCode 目标接收渠道代码（6 位，可空时按机构解析）。
     * @return 发送结果摘要。
     */
    @Transactional
    public Map<String, Object> sendRelationNotice(
        String tpMk,
        String cpBranchCode,
        String branchCode,
        String targetChannelCode
    ) {
        if (!"0".equals(tpMk) && !"1".equals(tpMk)) {
            throw new BusinessValidationException("REDISCOUNT_TPMK_INVALID", "操作类型仅支持 0（新增）或 1（删除）");
        }
        String resolvedCpBranch = blankToNull(cpBranchCode) == null
            ? properties.getPbocParticipantCode()
            : cpBranchCode.trim();
        if (!resolvedCpBranch.matches("\\d{9}")
            || branchCode == null || !branchCode.matches("\\d{9}")) {
            throw new BusinessValidationException("REDISCOUNT_BRANCH_INVALID", "人行与机构参与者代码均须为 9 位数字");
        }
        cpBranchCode = resolvedCpBranch;
        String resolvedChannel = blankToNull(targetChannelCode);
        if (resolvedChannel == null) {
            resolvedChannel = supportService.channelForParticipant(branchCode);
        }
        if (resolvedChannel == null || resolvedChannel.length() != 6) {
            throw new BusinessValidationException(
                "REDISCOUNT_CHANNEL_NOT_FOUND",
                "未找到机构 " + branchCode + " 对应的有效 6 位业务办理渠道，请显式指定目标渠道"
            );
        }
        LocalDateTime now = LocalDateTime.now(clock);
        String messageId = messageIdService.nextExchangeMessageId();
        String xml = xmlWriter.ces027(messageId, now, tpMk, cpBranchCode, branchCode);
        boolean external = properties.isExternalCallbackChannel(resolvedChannel);
        MessageRecord notice = messageRecorder.recordGenerated(
            "CES.027.002",
            xml,
            headerFactory.outgoing(
                "CES.027.002",
                messageId,
                properties.getExchangeChannelCode(),
                resolvedChannel,
                properties.getExchangeChannelCode(),
                resolvedChannel,
                "D"
            ),
            messageId,
            null,
            null,
            null,
            "EXCHANGE",
            supportService.logicalDirectionTo(resolvedChannel),
            external ? "GENERATED" : "COMPLETED"
        );
        if (external) {
            outboxService.enqueueToA(notice, 1);
        }
        String status = "0".equals(tpMk) ? "ACTIVE" : "DELETED";
        RediscountRelationRecord existing =
            rediscountMapper.findRelationByKey(cpBranchCode, branchCode);
        if (existing == null) {
            RediscountRelationRecord created = new RediscountRelationRecord();
            created.setId(sequenceSource.next("REDISCOUNT_RELATION_ID"));
            created.setCpBranchCode(cpBranchCode);
            created.setBranchCode(branchCode);
            created.setRelationStatus(status);
            created.setLastMessageInstanceId(notice.getId());
            rediscountMapper.insertRelation(created);
        } else {
            existing.setRelationStatus(status);
            existing.setLastMessageInstanceId(notice.getId());
            rediscountMapper.updateRelation(existing);
        }
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("messageCode", "CES.027.002");
        result.put("messageId", messageId);
        result.put("messageInstanceId", notice.getId());
        result.put("cpBranchCode", cpBranchCode);
        result.put("branchCode", branchCode);
        result.put("relationStatus", status);
        return result;
    }

    /**
     * 前端/联调入口发起再贴现申请或修改（生成规范 CES.020/CES.022 上行报文并走统一入站流水线）。
     */
    public InboundResult submitApplyFromUi(
        String businessType,
        String actType,
        String applyId,
        String applyRelId,
        String packageNo,
        String cpBranch,
        BigDecimal buyAmount,
        Integer tenorDays,
        BigDecimal tradeRate,
        String settlementMode
    ) {
        return submitApplyFromUi(
            businessType,
            actType,
            applyId,
            applyRelId,
            null,
            packageNo,
            cpBranch,
            buyAmount,
            tenorDays,
            tradeRate,
            settlementMode
        );
    }

    /**
     * 前端/联调入口发起再贴现申请或修改，优先按 billId 精确识别拆包票并自动解析活跃用户及准确剩余期限。
     *
     * <p>实现要点：默认沿用系统审批策略（{@code autoRespond=true}），委托完整重载方法组装并投递标准上行报文。
     *
     * @param businessType 业务类型（RBT02 质押式回购 / RBT01 买断）。
     * @param actType 操作标识（0 新增发送 / 1 退回修改重发）。
     * @param applyId 原再贴现申请单编号（修改重发时必传）。
     * @param applyRelId 人行退回关联号（修改重发时必传）。
     * @param billId 精确票据主键，可为空。
     * @param packageNo 30 位票据包号。
     * @param cpBranch 9 位受理人行机构参与者代码。
     * @param buyAmount 质押式再贴现回购金额。
     * @param tenorDays 回购期限天数（RBT01 自动按到期日重算）。
     * @param tradeRate 再贴现年化利率（小数口径）。
     * @param settlementMode 结算方式（RBT01 强制锁定 ST02）。
     * @return 统一入站处理结果。
     */
    public InboundResult submitApplyFromUi(
        String businessType,
        String actType,
        String applyId,
        String applyRelId,
        Long billId,
        String packageNo,
        String cpBranch,
        BigDecimal buyAmount,
        Integer tenorDays,
        BigDecimal tradeRate,
        String settlementMode
    ) {
        return submitApplyFromUi(
            businessType,
            actType,
            applyId,
            applyRelId,
            billId,
            packageNo,
            cpBranch,
            buyAmount,
            tenorDays,
            tradeRate,
            settlementMode,
            true
        );
    }

    /**
     * 前端/联调入口发起再贴现申请或修改（支持双屏人工审批模式 {@code autoRespond=false}）。
     *
     * <p>实现要点：修改重发（{@code actType=1}）时若未显式传入 {@code billId}，优先回查原申请单关联的
     * {@code sim_trade_bill} 精确匹配拆包区间并保留原经办/复核人，避免触犯不可变字段校验；
     * {@code autoRespond=false} 时通过 XSD 允许的 {@code <ExtInfs>} 透传 {@code SimulatorAutoRespond=0}，
     * 使申请单稳定停留在人行待审队列。
     *
     * @param businessType 业务类型（RBT02 质押式回购 / RBT01 买断）。
     * @param actType 操作标识（0 新增发送 / 1 退回修改重发）。
     * @param applyId 原再贴现申请单编号（修改重发时必传）。
     * @param applyRelId 人行退回关联号（修改重发时必传）。
     * @param billId 精确票据主键，可为空。
     * @param packageNo 30 位票据包号。
     * @param cpBranch 9 位受理人行机构参与者代码。
     * @param buyAmount 质押式再贴现回购金额。
     * @param tenorDays 回购期限天数（RBT01 自动按到期日重算）。
     * @param tradeRate 再贴现年化利率（小数口径）。
     * @param settlementMode 结算方式（RBT01 强制锁定 ST02）。
     * @param autoRespond 是否允许遵循默认自动应答策略；为 {@code false} 时交由人行审批席人工操作。
     * @return 统一入站处理结果。
     */
    public InboundResult submitApplyFromUi(
        String businessType,
        String actType,
        String applyId,
        String applyRelId,
        Long billId,
        String packageNo,
        String cpBranch,
        BigDecimal buyAmount,
        Integer tenorDays,
        BigDecimal tradeRate,
        String settlementMode,
        boolean autoRespond
    ) {
        RediscountApplyRecord existingModify = "1".equals(actType) && blankToNull(applyId) != null
            ? rediscountMapper.findApplyByApplyId(applyId.trim())
            : null;
        BillRecord bill = resolveUiTargetBill(billId, packageNo, existingModify);
        if (bill == null) {
            throw new BusinessValidationException(
                "BILL_NOT_FOUND",
                "票据包不存在：" + (billId != null ? ("id=" + billId) : packageNo)
            );
        }
        String rqBranch = bill.getCurrentHolderParticipantCode();
        if (rqBranch == null || !rqBranch.matches("\\d{9}")) {
            rqBranch = properties.getParticipantA().getParticipantCode();
        }
        String rqChannel = supportService.channelForParticipant(rqBranch);
        if (rqChannel == null || rqChannel.length() != 6) {
            rqChannel = properties.getParticipantA().getChannelCode();
        }
        String resolvedCpBranch = defaultText(
            cpBranch,
            existingModify != null && existingModify.getCpBranch() != null
                ? existingModify.getCpBranch()
                : properties.getPbocParticipantCode()
        );
        boolean isPledge = "RBT02".equals(businessType);
        LocalDate today = businessDateProvider.currentDate();
        LocalDate matDate = settlementSupportService.rollToBusinessDay(bill.getDueDate());
        int remainingDays = matDate != null
            ? (int) Math.max(1L, ChronoUnit.DAYS.between(today, matDate))
            : 30;
        int days;
        if (isPledge) {
            int maxRepoDays = Math.max(1, remainingDays - 1);
            int requested = tenorDays == null || tenorDays <= 0 ? Math.min(30, maxRepoDays) : tenorDays;
            days = Math.min(requested, maxRepoDays);
        } else {
            // 再贴现买断（RBT01）计息期限恒等于 计息到期日 - 首期结算日。
            days = remainingDays;
        }
        BigDecimal rate = tradeRate == null ? new BigDecimal("0.022500") : tradeRate;
        BigDecimal sumAmt = bill.getFaceAmount();
        BigDecimal resolvedBuyAmt = isPledge
            ? (buyAmount == null || buyAmount.signum() <= 0 ? sumAmt : buyAmount)
            : null;
        BigDecimal baseAmt = isPledge ? resolvedBuyAmt : sumAmt;
        BigDecimal payInt = baseAmt.multiply(rate)
            .multiply(BigDecimal.valueOf(days))
            .divide(new BigDecimal("360"), 2, BigDecimal.ROUND_HALF_UP);
        BigDecimal firstSetAmt = baseAmt.subtract(payInt);
        // RBT01（CES.022）按官方 XSD 仅允许 ST02 见票付款。
        String effectiveSetMode = isPledge ? defaultText(settlementMode, "ST02") : "ST02";
        String activeUser = existingModify != null && blankToNull(existingModify.getRqUser()) != null
            ? existingModify.getRqUser()
            : supportService.resolveActiveTrader(rqBranch);
        String confirmUser = existingModify != null && blankToNull(existingModify.getConfirmUser()) != null
            ? existingModify.getConfirmUser()
            : "CONFIRM1";

        RediscountApplyRecord apply = new RediscountApplyRecord();
        apply.setApplyId(blankToNull(applyId));
        apply.setActType(defaultText(actType, "0"));
        apply.setApplyRelId(blankToNull(applyRelId));
        apply.setBusinessType(isPledge ? "RBT02" : "RBT01");
        apply.setRqBranch(rqBranch);
        apply.setRqUser(activeUser);
        apply.setConfirmUser(confirmUser);
        apply.setCpBranch(resolvedCpBranch);
        apply.setBillType(bill.getBillType());
        apply.setMediaCode("ME02");
        apply.setDraftNumber(1);
        apply.setSumAmount(sumAmt);
        apply.setBuyAmount(resolvedBuyAmt);
        apply.setTenorDays(days);
        apply.setSettlementSpeed("CS00");
        apply.setClearType("CT01");
        apply.setSettlementMode(effectiveSetMode);
        apply.setFirstSettlementAmount(firstSetAmt);
        apply.setSecondSettlementAmount(isPledge ? resolvedBuyAmt : null);
        apply.setFirstSettlementDate(today);
        apply.setSecondSettlementDate(isPledge ? today.plusDays(days) : null);
        apply.setTradeRate(rate);
        apply.setPayInterest(payInt);

        TradeBillRecord billItem = new TradeBillRecord();
        billItem.setPackageNo(bill.getPackageNo());
        billItem.setSubrange(formatBillSubrange(bill));
        billItem.setFaceAmount(bill.getFaceAmount());
        billItem.setStandardAmount(bill.getStandardAmount());
        billItem.setDueDate(bill.getDueDate());
        billItem.setMaturityDate(matDate == null ? bill.getDueDate() : matDate);
        billItem.setTenorDays(remainingDays);
        billItem.setIsDiscount("0");
        billItem.setIsAllopatric("0");
        billItem.setIsMeetPolicy("1");
        List<TradeBillRecord> billList = new ArrayList<TradeBillRecord>();
        billList.add(billItem);

        String messageCode = isPledge ? "CES.020.002" : "CES.022.002";
        String msgId = nextParticipantMessageId(rqChannel, rqBranch);
        LocalDateTime now = LocalDateTime.now(clock);
        String body = isPledge
            ? xmlWriter.ces020(msgId, now, apply, billList)
            : xmlWriter.ces022(msgId, now, apply, billList);
        if (!autoRespond) {
            body = body.replace(
                "</MainBody>",
                "<ExtInfs><ExtInf><Name>SimulatorAutoRespond</Name><Value>0</Value></ExtInf></ExtInfs></MainBody>"
            );
        }
        TransportHeader header = headerFactory.outgoing(
            messageCode,
            msgId,
            rqChannel,
            properties.getExchangeChannelCode(),
            rqChannel,
            properties.getExchangeChannelCode(),
            "U"
        );
        return inboundMessageService.handle(
            headerCodec.assemble(header, body.getBytes(StandardCharsets.UTF_8))
        );
    }

    /**
     * 解析前端再贴现发起/修改的目标票据主档，兼容拆包票据在退回态下的精确匹配。
     *
     * <p>实现要点：优先按 {@code billId} 查询；退回修改且未传 {@code billId} 时回查原申请单
     * {@code sim_trade_bill} 的包号和子票区间以精确定位；最后回退按包号查询。
     *
     * @param billId 显式票据主键。
     * @param packageNo 票据包号。
     * @param existingModify 退回修改时的原申请单记录，新增时为 {@code null}。
     * @return 匹配到的票据主档，未命中时返回 {@code null}。
     */
    private BillRecord resolveUiTargetBill(
        Long billId,
        String packageNo,
        RediscountApplyRecord existingModify
    ) {
        if (billId != null) {
            return businessMapper.findBillById(billId);
        }
        if (existingModify != null) {
            List<TradeBillRecord> existingBills =
                tradeFamilyMapper.findTradeBills(OBJECT_TYPE, existingModify.getId());
            if (existingBills != null && !existingBills.isEmpty()) {
                TradeBillRecord first = existingBills.get(0);
                List<BillRecord> pkgBills = businessMapper.findBillsByPackageNo(first.getPackageNo());
                if (pkgBills != null) {
                    for (BillRecord candidate : pkgBills) {
                        if (first.getSubrange() != null
                            && first.getSubrange().equals(formatBillSubrange(candidate))) {
                            return candidate;
                        }
                    }
                    if (!pkgBills.isEmpty()) {
                        return pkgBills.get(0);
                    }
                }
            }
        }
        return blankToNull(packageNo) == null ? null : businessMapper.findBillByPackageNo(packageNo.trim());
    }

    /**
     * 前端/联调入口发起再贴现作废申请（生成规范 CES.025.002 上行报文并走统一入站流水线）。
     */
    public InboundResult submitVoidFromUi(String applyId, String note) {
        RediscountApplyRecord apply = rediscountMapper.findApplyByApplyId(applyId);
        if (apply == null) {
            throw new BusinessValidationException("REDISCOUNT_NOT_FOUND", "再贴现申请单不存在：" + applyId);
        }
        String rqChannel = supportService.channelForParticipant(apply.getRqBranch());
        if (rqChannel == null || rqChannel.length() != 6) {
            rqChannel = properties.getParticipantA().getChannelCode();
        }
        String msgId = nextParticipantMessageId(rqChannel, apply.getRqBranch());
        LocalDateTime now = LocalDateTime.now(clock);
        String body = xmlWriter.ces025(
            msgId,
            now,
            apply.getApplyId(),
            defaultText(apply.getApplyRelId(), "00000001"),
            apply.getBusinessType(),
            apply.getRqBranch(),
            apply.getRqUser(),
            defaultText(note, "申请机构作废退回申请单")
        );
        TransportHeader header = headerFactory.outgoing(
            "CES.025.002",
            msgId,
            rqChannel,
            properties.getExchangeChannelCode(),
            rqChannel,
            properties.getExchangeChannelCode(),
            "U"
        );
        return inboundMessageService.handle(
            headerCodec.assemble(header, body.getBytes(StandardCharsets.UTF_8))
        );
    }

    private String handleCreate(
        MessageRecord source,
        ParsedXmlMessage request,
        String busiType
    ) {
        if (request.getApplyId() != null && !request.getApplyId().isEmpty()) {
            throw new BusinessValidationException("REDISCOUNT_APPLY_ID_NOT_EMPTY", "首次发送时申请单编号必须为空");
        }
        if (request.getApplyRelId() != null && !request.getApplyRelId().isEmpty()) {
            throw new BusinessValidationException("REDISCOUNT_REL_ID_NOT_EMPTY", "首次发送时申请单修改关联号必须为空");
        }
        validateRediscountPrerequisites(request, busiType, null);
        List<BillRecord> bills = lockAndValidateBills(request, busiType, null);
        String applyId = tradeIdService.nextRediscountApplyId();
        String policyCode = "RBT02".equals(busiType) ? "REDISCOUNT_PLEDGE" : "REDISCOUNT_BUYOUT";
        String cpChannel = defaultText(
            supportService.channelForParticipant(request.getCounterpartyBranch()),
            properties.getPbocChannelCode()
        );
        BusinessCaseRecord businessCase = orchestrationService.openCase(
            source,
            policyCode,
            policyCode + ":" + applyId,
            cpChannel
        );
        source.setBusinessCaseId(businessCase.getId());

        RediscountApplyRecord apply = new RediscountApplyRecord();
        apply.setId(sequenceSource.next("REDISCOUNT_APPLY_ID"));
        apply.setBusinessCaseId(businessCase.getId());
        apply.setApplicationMessageInstanceId(source.getId());
        apply.setLastMessageInstanceId(source.getId());
        apply.setApplyId(applyId);
        apply.setActType("0");
        apply.setBusinessType(busiType);
        apply.setRqBranch(request.getSelfBranch());
        apply.setRqUser(defaultText(request.getSelfUser(), "TRADER1"));
        apply.setConfirmUser(defaultText(request.getConfirmUserId(), "CONFIRM1"));
        apply.setCpBranch(request.getCounterpartyBranch());
        apply.setBillType(request.getTradeCdType());
        apply.setMediaCode(request.getTradeCdMedia());
        apply.setDraftNumber(request.getDraftNumber() == null ? bills.size() : request.getDraftNumber());
        apply.setSumAmount(request.getTradeSumAmount());
        apply.setBuyAmount(request.getBuyAmount());
        apply.setTenorDays(request.getTradeTenorDays() == null ? 30 : request.getTradeTenorDays());
        apply.setSettlementSpeed(defaultText(request.getSettlementSpeed(), "CS00"));
        apply.setClearType(defaultText(request.getTradeClearType(), "CT01"));
        apply.setSettlementMode(defaultText(request.getTradeSetMode(), "ST02"));
        apply.setFirstSettlementAmount(request.getTradeSetAmount());
        apply.setSecondSettlementAmount(request.getSecondSettlementAmount());
        apply.setFirstSettlementDate(
            request.getTradeSetDate() == null
                ? businessDateProvider.currentDate() : request.getTradeSetDate()
        );
        apply.setSecondSettlementDate(request.getSecondSettlementDate());
        apply.setTradeRate(request.getTradeRate());
        apply.setPayInterest(request.getPayInterest());
        apply.setApplyStatus("PENDING_ACCEPT");
        apply.setVersionNo(0);
        rediscountMapper.insertApply(apply);

        supportService.saveBills(OBJECT_TYPE, apply.getId(), request, bills, "ACTIVE");
        lockBills(source, bills, businessCase);
        supportService.confirm(
            source,
            request,
            applyId,
            busiType,
            "RBT02".equals(busiType) ? "再贴现质押式回购申请已受理" : "再贴现买断申请已受理"
        );
        return applyApprovalPolicy(source, request, apply, businessCase, policyCode, cpChannel);
    }

    private String handleModify(
        MessageRecord source,
        ParsedXmlMessage request,
        String busiType
    ) {
        if (request.getApplyId() == null || request.getApplyId().isEmpty()) {
            throw new BusinessValidationException("REDISCOUNT_APPLY_ID_MISSING", "修改发送必须填写申请单编号");
        }
        RediscountApplyRecord initial = rediscountMapper.findApplyByApplyId(request.getApplyId());
        if (initial == null) {
            throw new BusinessValidationException("REDISCOUNT_NOT_FOUND", "再贴现申请单不存在");
        }
        BusinessCaseRecord businessCase =
            businessMapper.findBusinessCaseByIdForUpdate(initial.getBusinessCaseId());
        RediscountApplyRecord existing = rediscountMapper.findApplyByApplyId(request.getApplyId());
        if (existing == null || !"RETURNED".equals(existing.getApplyStatus())) {
            throw new BusinessValidationException("REDISCOUNT_MODIFY_STATE_INVALID", "仅退回机构状态的申请单允许修改重发");
        }
        if (!existing.getRqBranch().equals(request.getSelfBranch())) {
            throw new BusinessValidationException("REDISCOUNT_OWNER_INVALID", "仅原申请机构可修改再贴现申请单");
        }
        if (!existing.getBusinessType().equals(busiType)) {
            throw new BusinessValidationException("REDISCOUNT_BUSI_TYPE_INVALID", "修改发送报文业务类型与原申请单不一致");
        }
        if ((existing.getBillType() != null && request.getTradeCdType() != null
                && !existing.getBillType().equals(request.getTradeCdType()))
            || (existing.getMediaCode() != null && request.getTradeCdMedia() != null
                && !existing.getMediaCode().equals(request.getTradeCdMedia()))
            || (existing.getSettlementSpeed() != null && request.getSettlementSpeed() != null
                && !existing.getSettlementSpeed().equals(request.getSettlementSpeed()))
            || (existing.getCpBranch() != null && request.getCounterpartyBranch() != null
                && !existing.getCpBranch().equals(request.getCounterpartyBranch()))
            || (existing.getRqUser() != null && request.getSelfUser() != null
                && !existing.getRqUser().equals(request.getSelfUser()))
            || (existing.getConfirmUser() != null && request.getConfirmUserId() != null
                && !existing.getConfirmUser().equals(request.getConfirmUserId()))) {
            throw new BusinessValidationException(
                "REDISCOUNT_IMMUTABLE_FIELD_CHANGED",
                "再贴现修改重发不得变更票据种类、介质、清算速度、人行机构或经办/复核人员"
            );
        }
        if (existing.getApplyRelId() != null
            && !existing.getApplyRelId().equals(request.getApplyRelId())) {
            throw new BusinessValidationException("REDISCOUNT_REL_ID_MISMATCH", "申请单修改关联号与人行退回通知不一致");
        }
        validateRediscountPrerequisites(request, busiType, existing.getApplyId());
        // 保留既有票据影像信息（CPES 规定修改时仅需增量补充影像）。
        Map<String, String> existingImgByKey = new LinkedHashMap<String, String>();
        for (TradeBillRecord old : tradeFamilyMapper.findTradeBills(OBJECT_TYPE, existing.getId())) {
            if (old.getImgInfoJson() != null && !old.getImgInfoJson().isEmpty()) {
                existingImgByKey.put(
                    old.getPackageNo() + "|" + (old.getSubrange() == null ? "" : old.getSubrange()),
                    old.getImgInfoJson()
                );
            }
        }
        List<BillRecord> bills = lockAndValidateBills(request, busiType, existing);
        releaseRemovedBills(source, existing, bills, businessCase);
        for (TradeBillDetail detail : request.getTradeBills()) {
            if (detail.getImgInfoJson() == null || detail.getImgInfoJson().isEmpty()) {
                String preserved = existingImgByKey.get(
                    detail.getPackageNo() + "|" + (detail.getSubrange() == null ? "" : detail.getSubrange())
                );
                if (preserved != null) {
                    detail.setImgInfoJson(preserved);
                }
            }
        }

        MessageRecord originalApp = messageMapper.findById(existing.getApplicationMessageInstanceId());
        Long rootId = originalApp == null || originalApp.getRootMessageId() == null
            ? existing.getApplicationMessageInstanceId() : originalApp.getRootMessageId();
        String corrId = originalApp == null ? source.getCorrelationId() : originalApp.getCorrelationId();
        messageMapper.associateConversation(source.getId(), corrId, rootId, businessCase.getId());
        source.setCorrelationId(corrId);
        source.setRootMessageId(rootId);
        source.setBusinessCaseId(businessCase.getId());

        existing.setLastMessageInstanceId(source.getId());
        existing.setActType("1");
        existing.setDraftNumber(request.getDraftNumber() == null ? bills.size() : request.getDraftNumber());
        existing.setSumAmount(request.getTradeSumAmount());
        existing.setBuyAmount(request.getBuyAmount());
        existing.setTenorDays(request.getTradeTenorDays() == null ? existing.getTenorDays() : request.getTradeTenorDays());
        existing.setSettlementMode(defaultText(request.getTradeSetMode(), existing.getSettlementMode()));
        existing.setFirstSettlementAmount(request.getTradeSetAmount());
        existing.setSecondSettlementAmount(request.getSecondSettlementAmount());
        existing.setFirstSettlementDate(
            request.getTradeSetDate() == null
                ? businessDateProvider.currentDate() : request.getTradeSetDate()
        );
        existing.setSecondSettlementDate(request.getSecondSettlementDate());
        existing.setTradeRate(request.getTradeRate());
        existing.setPayInterest(request.getPayInterest());
        existing.setApplyStatus("PENDING_ACCEPT");
        if (rediscountMapper.updateApply(existing) != 1) {
            throw new BusinessValidationException("REDISCOUNT_CONFLICT", "再贴现申请单发生并发更新");
        }
        tradeFamilyMapper.deleteTradeBills(OBJECT_TYPE, existing.getId());
        supportService.saveBills(OBJECT_TYPE, existing.getId(), request, bills, "ACTIVE");
        lockBills(source, bills, businessCase);
        supportService.confirm(
            source,
            request,
            existing.getApplyId(),
            busiType,
            "再贴现申请修改已受理"
        );
        String policyCode = "RBT02".equals(busiType) ? "REDISCOUNT_PLEDGE" : "REDISCOUNT_BUYOUT";
        String cpChannel = defaultText(
            supportService.channelForParticipant(existing.getCpBranch()),
            properties.getParticipantB().getChannelCode()
        );
        return applyApprovalPolicy(source, request, existing, businessCase, policyCode, cpChannel);
    }

    private String handleVoid(MessageRecord source, ParsedXmlMessage request) {
        String busiType = defaultText(request.getTradeBusinessType(), "RBT02");
        try {
            RediscountApplyRecord initial = rediscountMapper.findApplyByApplyId(request.getApplyId());
            if (initial == null) {
                throw new BusinessValidationException("REDISCOUNT_NOT_FOUND", "再贴现申请单不存在");
            }
            BusinessCaseRecord businessCase =
                businessMapper.findBusinessCaseByIdForUpdate(initial.getBusinessCaseId());
            RediscountApplyRecord existing = rediscountMapper.findApplyByApplyId(request.getApplyId());
            if (existing == null || !"RETURNED".equals(existing.getApplyStatus())) {
                throw new BusinessValidationException("REDISCOUNT_VOID_STATE_INVALID", "仅退回机构状态的申请单允许作废");
            }
            if (!existing.getRqBranch().equals(request.getSelfBranch())) {
                throw new BusinessValidationException("REDISCOUNT_OWNER_INVALID", "仅原申请机构可作废再贴现申请单");
            }
            if (!existing.getBusinessType().equals(request.getTradeBusinessType())) {
                throw new BusinessValidationException("REDISCOUNT_BUSI_TYPE_INVALID", "作废报文业务类型与原申请单不一致");
            }
            if (existing.getApplyRelId() != null
                && !existing.getApplyRelId().equals(request.getApplyRelId())) {
                throw new BusinessValidationException("REDISCOUNT_REL_ID_MISMATCH", "作废关联号与人行退回通知不一致");
            }
            MessageRecord originalApp = messageMapper.findById(existing.getApplicationMessageInstanceId());
            Long rootId = originalApp == null || originalApp.getRootMessageId() == null
                ? existing.getApplicationMessageInstanceId() : originalApp.getRootMessageId();
            String corrId = originalApp == null ? source.getCorrelationId() : originalApp.getCorrelationId();
            messageMapper.associateConversation(source.getId(), corrId, rootId, businessCase.getId());
            source.setCorrelationId(corrId);
            source.setRootMessageId(rootId);
            source.setBusinessCaseId(businessCase.getId());

            for (TradeBillRecord tradeBill : tradeFamilyMapper.findTradeBills(OBJECT_TYPE, existing.getId())) {
                BillRecord bill = supportService.lockBill(
                    businessMapper,
                    tradeBill.getPackageNo(),
                    tradeBill.getSubrange()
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
                        "REDISCOUNT_VOIDED",
                        "exchange-simulator"
                    );
                }
                tradeFamilyMapper.updateTradeBillStatus(tradeBill.getId(), "RELEASED");
            }
            MessageRecord confirm = supportService.confirm(
                source, request, existing.getApplyId(), existing.getBusinessType(), "再贴现申请单已作废"
            );
            existing.setLastMessageInstanceId(source.getId());
            existing.setResponseMessageInstanceId(confirm.getId());
            existing.setVoidNote(request.getVoidNote());
            existing.setApplyStatus("VOIDED");
            if (rediscountMapper.updateApply(existing) != 1) {
                throw new BusinessValidationException("REDISCOUNT_CONFLICT", "再贴现申请单发生并发更新");
            }
            orchestrationService.updateBusinessCase(businessCase, "CANCELED", "REDISCOUNT_VOIDED");
            messageMapper.markProcessed(
                source.getId(),
                "COMPLETED",
                "REDISCOUNT_VOIDED",
                properties.getSuccessCode(),
                businessCase.getId()
            );
            return "rediscount voided: " + existing.getApplyId();
        } catch (BusinessValidationException exception) {
            supportService.fail(
                source,
                request,
                request.getApplyId(),
                busiType,
                exception.getCode(),
                exception.getMessage()
            );
            return "rejected: " + exception.getMessage();
        }
    }

    private String applyApprovalPolicy(
        MessageRecord source,
        ParsedXmlMessage request,
        RediscountApplyRecord apply,
        BusinessCaseRecord businessCase,
        String policyCode,
        String cpChannel
    ) {
        // 双屏审批台显式指定人工审批时跳过自动放款/自动退回，直接停留在待人行审批队列。
        if ("0".equals(request.getExtensions().get("SimulatorAutoRespond"))) {
            orchestrationService.updateBusinessCase(
                businessCase,
                "ACCEPTANCE_PENDING",
                "WAIT_PBOC_APPROVAL"
            );
            orchestrationService.markProcessed(
                source,
                "APPLICATION_ACCEPTED",
                "REDISCOUNT_PENDING_ACCEPT",
                properties.getSuccessCode()
            );
            return "rediscount waiting pboc approval: " + apply.getApplyId();
        }
        ApprovalDecision decision = approvalPolicyService.plan(
            source,
            request,
            policyCode,
            businessCase,
            cpChannel,
            false
        );
        if (!decision.isImmediate()) {
            orchestrationService.updateBusinessCase(
                businessCase,
                "ACCEPTANCE_PENDING",
                "WAIT_PBOC_APPROVAL"
            );
            orchestrationService.markProcessed(
                source,
                "APPLICATION_ACCEPTED",
                "REDISCOUNT_PENDING_ACCEPT",
                properties.getSuccessCode()
            );
            return "rediscount waiting pboc approval: " + apply.getApplyId();
        }
        if (decision.isAccepted()) {
            approveByPboc(apply.getApplyId(), null, null, null, null, null, null);
            return "rediscount deal completed: " + apply.getApplyId();
        }
        rejectByPboc(
            apply.getApplyId(),
            null,
            null,
            "按默认应答策略退回机构修改",
            null,
            null,
            null,
            null,
            null,
            null
        );
        return "rediscount returned: " + apply.getApplyId();
    }

    private void validateRediscountPrerequisites(
        ParsedXmlMessage request,
        String busiType,
        String excludeApplyId
    ) {
        if (!"ME02".equals(request.getTradeCdMedia())) {
            throw new BusinessValidationException("MEDIA_NOT_CPES", "仅支持 CPES 电票（ME02）");
        }
        if (request.getTradeClearType() != null && !"CT01".equals(request.getTradeClearType())) {
            throw new BusinessValidationException("REDISCOUNT_CLEAR_TYPE_INVALID", "再贴现仅支持全额清算（CT01）");
        }
        if ("RBT01".equals(busiType)
            && request.getTradeSetMode() != null
            && !"ST02".equals(request.getTradeSetMode())) {
            throw new BusinessValidationException("REDISCOUNT_SET_MODE_INVALID", "再贴现买断（RBT01）仅支持见票付款（ST02）");
        }
        if (request.getTradeSumAmount() == null || request.getTradeSumAmount().signum() <= 0) {
            throw new BusinessValidationException("REDISCOUNT_AMOUNT_INVALID", "票据（包）总额必须大于零");
        }
        if ("RBT02".equals(busiType)) {
            if (request.getBuyAmount() == null
                || request.getBuyAmount().signum() <= 0
                || request.getBuyAmount().compareTo(request.getTradeSumAmount()) > 0) {
                throw new BusinessValidationException("REDISCOUNT_BUY_AMT_INVALID", "回购金额必须大于零且不超过票据总额");
            }
            if (request.getSecondSettlementDate() == null
                || request.getTradeSetDate() == null
                || !request.getSecondSettlementDate().isAfter(request.getTradeSetDate())) {
                throw new BusinessValidationException("REDISCOUNT_DATE_INVALID", "再贴现质押回购到期结算日必须晚于首期结算日");
            }
        }
        if (request.getTradeRate() == null
            || request.getTradeRate().signum() < 0
            || request.getTradeRate().compareTo(BigDecimal.ONE) >= 0) {
            throw new BusinessValidationException("REDISCOUNT_RATE_INVALID", "再贴现利率必须满足 0<=利率<1");
        }
        // 若已通过 CES.027 维护该机构的受理关系，则必须存在有效的 (CpBrId, RqBrId) 关系。
        List<RediscountRelationRecord> relations =
            rediscountMapper.findRelationsByBranch(request.getSelfBranch());
        if (!relations.isEmpty()) {
            boolean matchedActive = false;
            for (RediscountRelationRecord relation : relations) {
                if (relation.getCpBranchCode().equals(request.getCounterpartyBranch())
                    && "ACTIVE".equals(relation.getRelationStatus())) {
                    matchedActive = true;
                    break;
                }
            }
            if (!matchedActive) {
                throw new BusinessValidationException(
                    "REDISCOUNT_RELATION_INVALID",
                    "申请机构与指定人行不存在有效的再贴现受理关系"
                );
            }
        }
        // 若已通过 CES.026 维护生效授信额度，按票交所口径使用票据（包）总额（SumAmt）累计校验。
        BigDecimal currentExposure = request.getTradeSumAmount();
        LocalDate businessDate = businessDateProvider.currentDate();
        LocalDate monthStart = businessDate.withDayOfMonth(1);
        LocalDate monthEnd = businessDate.withDayOfMonth(businessDate.lengthOfMonth());
        List<RediscountCreditRecord> credits =
            rediscountMapper.findValidCreditsByBranch(request.getSelfBranch());
        for (RediscountCreditRecord credit : credits) {
            BigDecimal existingUsage = "3".equals(credit.getAuthType())
                ? rediscountMapper.sumMonthlyRediscountVolume(
                    request.getSelfBranch(), monthStart, monthEnd, excludeApplyId
                )
                : rediscountMapper.sumActiveRediscountBalance(
                    request.getSelfBranch(), excludeApplyId
                );
            BigDecimal projected = (existingUsage == null ? BigDecimal.ZERO : existingUsage)
                .add(currentExposure);
            if (projected.compareTo(credit.getAuthAmount()) > 0) {
                throw new BusinessValidationException(
                    "REDISCOUNT_CREDIT_EXCEEDED",
                    "累计再贴现金额（" + projected.toPlainString()
                        + "）超出机构可用再贴现授信额度（类型=" + credit.getAuthType()
                        + "，额度=" + credit.getAuthAmount().toPlainString() + "）"
                );
            }
        }
    }

    private List<BillRecord> lockAndValidateBills(
        ParsedXmlMessage request,
        String busiType,
        RediscountApplyRecord existing
    ) {
        if (request.getTradeBills().isEmpty()) {
            throw new BusinessValidationException("REDISCOUNT_BILLS_MISSING", "再贴现申请必须包含标的票据清单");
        }
        if (request.getTradeBills().size() > 200) {
            throw new BusinessValidationException(
                "REDISCOUNT_DRAFT_LIMIT_EXCEEDED",
                "单笔再贴现申请票据张数不得超过 200 张"
            );
        }
        if (request.getDraftNumber() != null
            && request.getDraftNumber().intValue() != request.getTradeBills().size()) {
            throw new BusinessValidationException(
                "REDISCOUNT_DRAFT_NUMBER_MISMATCH",
                "票据张数（DrftNm）与票据清单数量不一致"
            );
        }
        Set<String> existingKeys = new HashSet<String>();
        if (existing != null) {
            for (TradeBillRecord tb : tradeFamilyMapper.findTradeBills(OBJECT_TYPE, existing.getId())) {
                existingKeys.add((tb.getPackageNo() == null ? "" : tb.getPackageNo())
                    + "|" + (tb.getSubrange() == null ? "" : tb.getSubrange()));
            }
        }
        List<TradeBillDetail> ordered = new ArrayList<TradeBillDetail>(request.getTradeBills());
        ordered.sort((left, right) -> {
            String l = (left.getPackageNo() == null ? "" : left.getPackageNo())
                + "|" + (left.getSubrange() == null ? "" : left.getSubrange());
            String r = (right.getPackageNo() == null ? "" : right.getPackageNo())
                + "|" + (right.getSubrange() == null ? "" : right.getSubrange());
            return l.compareTo(r);
        });
        Set<String> seen = new HashSet<String>();
        List<BillRecord> bills = new ArrayList<BillRecord>();
        BigDecimal totalFace = BigDecimal.ZERO;
        LocalDate minMaturityAfter = "RBT02".equals(busiType)
            ? request.getSecondSettlementDate()
            : (request.getTradeSetDate() == null
                ? businessDateProvider.currentDate() : request.getTradeSetDate());
        for (TradeBillDetail detail : ordered) {
            String key = (detail.getPackageNo() == null ? "" : detail.getPackageNo())
                + "|" + (detail.getSubrange() == null ? "" : detail.getSubrange());
            if (!seen.add(key)) {
                throw new BusinessValidationException(
                    "REDISCOUNT_BILL_DUPLICATE",
                    "再贴现票据清单存在重复票据：" + detail.getPackageNo()
                );
            }
            BillRecord bill = supportService.lockBill(
                businessMapper,
                detail.getPackageNo(),
                detail.getSubrange()
            );
            if (bill == null) {
                throw new BusinessValidationException("BILL_NOT_FOUND", "票据包不存在：" + detail.getPackageNo());
            }
            if (!request.getSelfBranch().equals(bill.getCurrentHolderParticipantCode())) {
                throw new BusinessValidationException("REDISCOUNT_BILL_OWNER_INVALID", "标的票据不在申请机构参与者辖下");
            }
            boolean allowProcessing = existing != null
                && (existingKeys.contains(key)
                    || existingKeys.contains(detail.getPackageNo() + "|" + supportService.defaultRange(bill)));
            supportService.validateTradableBill(
                bill,
                request.getTradeCdType(),
                minMaturityAfter,
                allowProcessing,
                detail.getSubrange(),
                detail.getFaceAmount()
            );
            totalFace = totalFace.add(bill.getFaceAmount());
            bills.add(bill);
        }
        if (request.getTradeSumAmount().compareTo(totalFace) != 0) {
            throw new BusinessValidationException(
                "REDISCOUNT_AMOUNT_MISMATCH",
                "再贴现票据总额（SumAmt=" + request.getTradeSumAmount()
                    + "）必须等于票据清单票面金额合计（" + totalFace + "）"
            );
        }
        validateRediscountFormulas(request, busiType, bills);
        return bills;
    }

    private void validateRediscountFormulas(
        ParsedXmlMessage request,
        String busiType,
        List<BillRecord> bills
    ) {
        BigDecimal yearDays = new BigDecimal("360");
        if ("RBT02".equals(busiType)) {
            long repoDays = ChronoUnit.DAYS.between(
                request.getTradeSetDate(), request.getSecondSettlementDate()
            );
            if (repoDays <= 0 || repoDays > 200) {
                throw new BusinessValidationException(
                    "REDISCOUNT_TENOR_INVALID",
                    "再贴现质押式回购期限必须为 1–200 天，当前：" + repoDays
                );
            }
            if (request.getTradeTenorDays() != null
                && request.getTradeTenorDays().intValue() != (int) repoDays) {
                throw new BusinessValidationException(
                    "REDISCOUNT_TENOR_INVALID",
                    "再贴现质押式回购期限（TenorDays=" + request.getTradeTenorDays()
                        + "）与结算日间隔（" + repoDays + "天）不一致"
                );
            }
            BigDecimal buyAmt = request.getBuyAmount();
            if (request.getSecondSettlementAmount() != null
                && request.getSecondSettlementAmount().compareTo(buyAmt) != 0) {
                throw new BusinessValidationException(
                    "REDISCOUNT_SETTLEMENT_INVALID",
                    "再贴现质押式回购到期结算金额（SetAmt2）必须等于回购金额（BuyAmt）"
                );
            }
            if (request.getPayInterest() != null && request.getTradeSetAmount() != null) {
                BigDecimal expectedPayInt = buyAmt.multiply(request.getTradeRate())
                    .multiply(BigDecimal.valueOf(repoDays))
                    .divide(yearDays, 2, BigDecimal.ROUND_HALF_UP);
                if (request.getPayInterest().subtract(expectedPayInt).abs()
                    .compareTo(new BigDecimal("0.02")) > 0) {
                    throw new BusinessValidationException(
                        "REDISCOUNT_INTEREST_FORMULA_MISMATCH",
                        "再贴现质押式回购应付利息（" + request.getPayInterest()
                            + "）与公式核算值（" + expectedPayInt + "）不符"
                    );
                }
                BigDecimal expectedSetAmt = buyAmt.subtract(request.getPayInterest());
                if (request.getTradeSetAmount().subtract(expectedSetAmt).abs()
                    .compareTo(new BigDecimal("0.01")) > 0) {
                    throw new BusinessValidationException(
                        "REDISCOUNT_SETTLEMENT_FORMULA_MISMATCH",
                        "再贴现质押式回购首期结算金额必须等于 BuyAmt - PayInt"
                    );
                }
            }
        } else {
            if (request.getPayInterest() != null && request.getTradeSetAmount() != null) {
                BigDecimal expectedSetAmt = request.getTradeSumAmount()
                    .subtract(request.getPayInterest());
                if (request.getTradeSetAmount().subtract(expectedSetAmt).abs()
                    .compareTo(new BigDecimal("0.01")) > 0) {
                    throw new BusinessValidationException(
                        "REDISCOUNT_SETTLEMENT_FORMULA_MISMATCH",
                        "再贴现买断结算金额必须等于 SumAmt - PayInt"
                    );
                }
            }
        }
    }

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
                "REDISCOUNT_APPLIED",
                "exchange-simulator"
            );
        }
    }

    private void releaseRemovedBills(
        MessageRecord source,
        RediscountApplyRecord existing,
        List<BillRecord> retainedBills,
        BusinessCaseRecord businessCase
    ) {
        Set<String> retained = new HashSet<String>();
        for (BillRecord bill : retainedBills) {
            retained.add(bill.getPackageNo() + "|" + supportService.defaultRange(bill));
        }
        for (TradeBillRecord old : tradeFamilyMapper.findTradeBills(OBJECT_TYPE, existing.getId())) {
            String oldRange = old.getSubrange() == null ? "" : old.getSubrange();
            if (retained.contains(old.getPackageNo() + "|" + oldRange)) {
                continue;
            }
            BillRecord bill = supportService.lockBill(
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
                    "REDISCOUNT_BILL_REMOVED",
                    "exchange-simulator"
                );
            }
        }
    }

    private void completeApprovalTaskIfExists(
        Long businessCaseId,
        String status,
        String note
    ) {
        ApprovalTaskRecord task = simulationMapper.findApprovalTaskByBusinessCase(businessCaseId);
        if (task != null) {
            simulationMapper.completeApprovalTask(task.getId(), status, note);
        }
    }

    private String nextParticipantMessageId(String channelCode, String participantCode) {
        if (properties.getParticipantA().getChannelCode().equals(channelCode)) {
            return messageIdService.nextParticipantAMessageId();
        }
        if (properties.getParticipantB().getChannelCode().equals(channelCode)) {
            return messageIdService.nextVirtualBMessageId();
        }
        return messageIdService.nextChannelMessageId(channelCode, participantCode);
    }

    private String defaultText(String value, String fallback) {
        return value == null || value.trim().isEmpty() ? fallback : value.trim();
    }

    private String blankToNull(String value) {
        return value == null || value.trim().isEmpty() ? null : value.trim();
    }

    private String formatBillSubrange(BillRecord bill) {
        if (bill.getRangeStartNo() == null || bill.getRangeEndNo() == null) {
            return "0";
        }
        return String.format("%012d,%012d", bill.getRangeStartNo(), bill.getRangeEndNo());
    }
}
