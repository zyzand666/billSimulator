package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BranchParticipantRecord;
import com.finance.billsim.domain.Cim025Detail;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.SettlementPartyRecord;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import com.finance.billsim.protocol.PaymentXmlWriter;
import com.finance.billsim.protocol.SimulatorXmlWriter;
import com.finance.billsim.protocol.TransportHeader;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * 交易与再贴现成交/到期清算联动服务：统一生成 CAS.001.002 清算结果通知与 CIM.025.001 票据详情下发，
 * 并提供到期顺延工作日计算能力。
 *
 * <p><b>职责契约：</b>业务边界：本类只负责交易/再贴现成交与回购到期时的下游通知与日期顺延，
 * 不直接修改报价或票据状态，由各交易业务服务在完成状态变更后调用。
 */
@Service
public class TradeSettlementSupportService {
    private final SimulatorProperties properties;
    private final BusinessSubjectMapper subjectMapper;
    private final BusinessCalendarService calendarService;
    private final PaymentXmlWriter paymentXmlWriter;
    private final PaymentIdService paymentIdService;
    private final SimulatorXmlWriter simulatorXmlWriter;
    private final Cim025Assembler cim025Assembler;
    private final TradeSupportService tradeSupportService;
    private final MessageIdService messageIdService;
    private final TransportHeaderFactory headerFactory;
    private final MessageRecorder messageRecorder;
    private final OutboxService outboxService;
    private final Clock clock;

    public TradeSettlementSupportService(
        SimulatorProperties properties,
        BusinessSubjectMapper subjectMapper,
        BusinessCalendarService calendarService,
        PaymentXmlWriter paymentXmlWriter,
        PaymentIdService paymentIdService,
        SimulatorXmlWriter simulatorXmlWriter,
        Cim025Assembler cim025Assembler,
        TradeSupportService tradeSupportService,
        MessageIdService messageIdService,
        TransportHeaderFactory headerFactory,
        MessageRecorder messageRecorder,
        OutboxService outboxService,
        Clock clock
    ) {
        this.properties = properties;
        this.subjectMapper = subjectMapper;
        this.calendarService = calendarService;
        this.paymentXmlWriter = paymentXmlWriter;
        this.paymentIdService = paymentIdService;
        this.simulatorXmlWriter = simulatorXmlWriter;
        this.cim025Assembler = cim025Assembler;
        this.tradeSupportService = tradeSupportService;
        this.messageIdService = messageIdService;
        this.headerFactory = headerFactory;
        this.messageRecorder = messageRecorder;
        this.outboxService = outboxService;
        this.clock = clock;
    }

    /**
     * 按票交所节假日日历将票据到期日顺延至下一营业日（用于 MatDt 计息到期日计算）。
     *
     * @param date 原始票面到期日。
     * @return 顺延后的营业日；输入为空时返回 null。
     */
    public LocalDate rollToBusinessDay(LocalDate date) {
        if (date == null) {
            return null;
        }
        LocalDate current = date;
        for (int guard = 0; guard < 30; guard++) {
            if (!calendarService.isHoliday(current)) {
                return current;
            }
            current = current.plusDays(1);
        }
        return current;
    }

    /**
     * 交易或再贴现成交/到期时向收付款双方下发 CAS.001.002 清算结果通知。
     *
     * @param parentMessage 父报文（可为空，如日终到期任务触发）。
     * @param correlationId 业务关联标识。
     * @param businessCaseId 业务案例主键（可为空）。
     * @param settlementType 结算业务类型（RE1011/RE1021/RE1022/RE1031/RE1032/RE3011/RE3021/RE3022）。
     * @param settlementMode 结算方式（ST01/ST02）。
     * @param clearType 清算类型（CT01）。
     * @param settlementAmount 结算金额。
     * @param payInterest 应付利息。
     * @param bills 标的票据列表（用于提取张数与代表票据号）。
     * @param receiverBranch 收款方机构代码（通常为卖方/正回购方，到期腿为逆回购方）。
     * @param payerBranch 付款方机构代码（通常为买方/逆回购方，到期腿为正回购方）。
     * @param succeeded 清算是否成功（true=R20，false=R21）。
     * @param failureCode 失败代码（成功时传 null）。
     * @return 生成的交割单号。
     */
    public String emitTradeCas001(
        MessageRecord parentMessage,
        String correlationId,
        Long businessCaseId,
        String settlementType,
        String settlementMode,
        String clearType,
        BigDecimal settlementAmount,
        BigDecimal payInterest,
        List<BillRecord> bills,
        String receiverBranch,
        String payerBranch,
        boolean succeeded,
        String failureCode
    ) {
        return emitTradeCas001(
            parentMessage,
            correlationId,
            businessCaseId,
            null,
            settlementType,
            settlementMode,
            clearType,
            settlementAmount,
            payInterest,
            bills,
            receiverBranch,
            payerBranch,
            succeeded,
            failureCode
        );
    }

    /**
     * 交易或再贴现成交/到期后，按清算结算分册下发带成交单号的 CAS.001.002 结算结果通知。
     */
    public String emitTradeCas001(
        MessageRecord parentMessage,
        String correlationId,
        Long businessCaseId,
        String dealId,
        String settlementType,
        String settlementMode,
        String clearType,
        BigDecimal settlementAmount,
        BigDecimal payInterest,
        List<BillRecord> bills,
        String receiverBranch,
        String payerBranch,
        boolean succeeded,
        String failureCode
    ) {
        if (bills == null || bills.isEmpty()) {
            return null;
        }
        BillRecord representative = bills.get(0);
        String deliveryOrderNo = paymentIdService.nextClearingOrderNo();
        SettlementPartyRecord receiver = buildParty(receiverBranch);
        SettlementPartyRecord payer = buildParty(payerBranch);
        String resultCode = succeeded ? "R20" : "R21";
        Set<String> targetChannels = new LinkedHashSet<String>();
        String receiverChannel = tradeSupportService.channelForParticipant(receiverBranch);
        String payerChannel = tradeSupportService.channelForParticipant(payerBranch);
        if (receiverChannel != null && !receiverChannel.isEmpty()) {
            targetChannels.add(receiverChannel);
        }
        if (payerChannel != null && !payerChannel.isEmpty()) {
            targetChannels.add(payerChannel);
        }
        Long rootId = parentMessage == null
            ? null
            : (parentMessage.getRootMessageId() == null
                ? parentMessage.getId()
                : parentMessage.getRootMessageId());
        Long parentId = parentMessage == null ? null : parentMessage.getId();
        String subrange = tradeSupportService.defaultRange(representative);
        for (String channel : targetChannels) {
            String messageId = messageIdService.nextExchangeMessageId();
            String xml = paymentXmlWriter.tradeCas001(
                messageId,
                LocalDateTime.now(clock),
                deliveryOrderNo,
                dealId,
                settlementType,
                settlementMode,
                clearType,
                settlementAmount,
                payInterest,
                bills.size(),
                representative.getPackageNo(),
                subrange,
                receiver,
                payer,
                resultCode,
                failureCode
            );
            TransportHeader header = headerFactory.outgoing(
                "CAS.001.002",
                messageId,
                properties.getExchangeChannelCode(),
                channel,
                properties.getExchangeChannelCode(),
                channel,
                "D"
            );
            boolean internal = properties.isInternalSimulatedTarget(channel);
            MessageRecord notice = messageRecorder.recordGenerated(
                "CAS.001.002",
                xml,
                header,
                correlationId,
                rootId,
                parentId,
                businessCaseId,
                "EXCHANGE",
                tradeSupportService.logicalDirectionTo(channel),
                internal ? "COMPLETED" : "GENERATED"
            );
            if (!internal) {
                outboxService.enqueueToA(notice, 2);
            }
        }
        return deliveryOrderNo;
    }

    /**
     * 交易或再贴现所有权转移后向新持票机构下发 CIM.025.001 票据详细信息。
     */
    public void emitCim025ForBills(
        MessageRecord parentMessage,
        String originalMessageId,
        LocalDateTime originalCreatedAt,
        String correlationId,
        Long businessCaseId,
        String targetBranch,
        List<BillRecord> bills
    ) {
        emitCim025ForBills(
            parentMessage,
            originalMessageId,
            originalCreatedAt,
            null,
            correlationId,
            businessCaseId,
            targetBranch,
            bills
        );
    }

    /**
     * 交易或再贴现清算后向新持票机构下发 CIM.025.001 票据详细信息（带交割单号时按规范省略 OrgnlMsgId）。
     */
    public void emitCim025ForBills(
        MessageRecord parentMessage,
        String originalMessageId,
        LocalDateTime originalCreatedAt,
        String deliveryOrderNo,
        String correlationId,
        Long businessCaseId,
        String targetBranch,
        List<BillRecord> bills
    ) {
        if (bills == null || bills.isEmpty() || targetBranch == null || targetBranch.isEmpty()) {
            return;
        }
        String targetChannel = tradeSupportService.channelForParticipant(targetBranch);
        if (targetChannel == null || targetChannel.isEmpty()) {
            return;
        }
        Long rootId = parentMessage == null
            ? null
            : (parentMessage.getRootMessageId() == null
                ? parentMessage.getId()
                : parentMessage.getRootMessageId());
        Long parentId = parentMessage == null ? null : parentMessage.getId();
        boolean internal = properties.isInternalSimulatedTarget(targetChannel);
        boolean settlementTriggered = deliveryOrderNo != null && !deliveryOrderNo.trim().isEmpty();
        for (BillRecord bill : bills) {
            String detailId = messageIdService.nextExchangeMessageId();
            Cim025Detail detailContent = cim025Assembler.assemble(bill);
            if (settlementTriggered) {
                detailContent.setDeliveryOrderNo(deliveryOrderNo.trim());
            }
            String detailXml = simulatorXmlWriter.cim025(
                detailId,
                LocalDateTime.now(clock),
                settlementTriggered ? null : originalMessageId,
                settlementTriggered ? null : originalCreatedAt,
                bill.getPackageNo(),
                tradeSupportService.defaultRange(bill),
                bill.getFaceAmount(),
                bill.getStandardAmount(),
                bill.getBillType(),
                bill.getBillSource(),
                bill.getIssueDate(),
                bill.getDueDate(),
                bill.getBillStatus(),
                bill.getCirculationFlag(),
                bill.getRiskStatus(),
                bill.getCurrentHolderChannelCode(),
                bill.getCurrentHolderParticipantIdentifier(),
                bill.getTransferabilityMark(),
                detailContent
            );
            TransportHeader detailHeader = headerFactory.outgoing(
                "CIM.025.001",
                detailId,
                properties.getExchangeChannelCode(),
                targetChannel,
                properties.getExchangeChannelCode(),
                targetChannel,
                "D"
            );
            MessageRecord detail = messageRecorder.recordGenerated(
                "CIM.025.001",
                detailXml,
                detailHeader,
                correlationId,
                rootId,
                parentId,
                businessCaseId,
                "EXCHANGE",
                tradeSupportService.logicalDirectionTo(targetChannel),
                internal ? "COMPLETED" : "GENERATED"
            );
            if (!internal) {
                outboxService.enqueueToA(detail, 3);
            }
        }
    }

    private SettlementPartyRecord buildParty(String branchCode) {
        SettlementPartyRecord party = new SettlementPartyRecord();
        BranchParticipantRecord branch = branchCode == null
            ? null
            : subjectMapper.findBranchByParticipantCode(branchCode);
        String name = branch != null && branch.getFullNameZh() != null
            ? branch.getFullNameZh() : branchCode;
        party.setEnterprise(false);
        party.setParticipantCode(branchCode);
        party.setParticipantName(name);
        party.setOpenBankId(branch != null && branch.getSystemBankCode() != null
            ? branch.getSystemBankCode() : branchCode);
        party.setBankAccountNo(branchCode);
        party.setAccountName(name);
        return party;
    }
}
