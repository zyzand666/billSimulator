package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BusinessCaseRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.PaymentRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.PaymentMapper;
import java.time.Clock;
import java.time.LocalDate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 提示付款申请日终未应答自动拒付。
 *
 * <p><b>职责契约：</b>对申请日日终仍未应答的提示付款执行拒付、恢复票据、更新业务案例，
 * 并向解付行（本项目映射为承兑人渠道）和持票人发送 CIM.018.001/NT05 自动拒付通知。
 * <p><b>结构说明：</b>依赖付款、票据、报文和通知服务；不直接拼接报文 XML。
 * <p><b>实现要点：</b>按付款主键锁定付款记录、业务案例和票据，调用统一提示付款拒付逻辑恢复票据，
 * 更新案例状态，并以 NES.011.001 申请报文或自动提示付款的 NT01 通知为源生成 NT05 通知。
 * 通知必须携带 DishonorCode `CP07`（自动拒付），`NtInf/Dt` 使用日终业务日期。
 * <p><b>关键不变量：</b>只处理 `PROMPT_PAYMENT` 且付款状态为 `APPLIED` 的记录；重复执行不得重复拒付。
 */
@Service
public class PromptPaymentAutoRejectService {
    /** CPES DishonorCode：自动拒付。 */
    private static final String AUTO_REJECT_DISHONOR_CODE = "CP07";

    private final PaymentMapper paymentMapper;
    private final BusinessMapper businessMapper;
    private final MessageMapper messageMapper;
    private final com.finance.billsim.persistence.mapper.SimulationMapper simulationMapper;
    private final PaymentService paymentService;
    private final ApprovalOrchestrationService orchestrationService;
    private final CommonNotificationService notificationService;
    private final SimulatorProperties properties;
    private final Clock clock;

    /**
     * 构造自动拒付服务并保存运行期协作者。
     *
     * <p>实现要点：按依赖倒置原则接收并保存付款、票据、报文、审批任务、通知和编排组件，构造器不执行数据库或网络副作用。
     *
     * @param paymentMapper 付款记录持久化接口。
     * @param businessMapper 票据和业务案例持久化接口。
     * @param messageMapper 报文持久化接口。
     * @param simulationMapper 审批待办持久化接口。
     * @param paymentService 提示付款业务服务。
     * @param orchestrationService 审批编排服务。
     * @param notificationService 统一通知服务。
     * @param properties 模拟器配置。
     * @param clock 统一业务时钟。
     */
    public PromptPaymentAutoRejectService(
        PaymentMapper paymentMapper,
        BusinessMapper businessMapper,
        MessageMapper messageMapper,
        com.finance.billsim.persistence.mapper.SimulationMapper simulationMapper,
        PaymentService paymentService,
        ApprovalOrchestrationService orchestrationService,
        CommonNotificationService notificationService,
        SimulatorProperties properties,
        Clock clock
    ) {
        this.paymentMapper = paymentMapper;
        this.businessMapper = businessMapper;
        this.messageMapper = messageMapper;
        this.simulationMapper = simulationMapper;
        this.paymentService = paymentService;
        this.orchestrationService = orchestrationService;
        this.notificationService = notificationService;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * 对指定提示付款执行日终未应答自动拒付。
     *
     * <p>实现要点：锁定付款记录和票据，确认仍处于待应答状态后调用统一提示付款拒付逻辑，
     * 恢复票据、更新案例，并按日终业务日期向解付行和持票人发送带 `CP07` 的 NT05 通知。
     * 只有真实存在的 NES.011.001 申请报文才会被标记为 REJECTED；自动提示付款的 NT01 通知
     * 仅作为 NT05 的原报文来源，不改变其处理状态。
     *
     * @param paymentId 付款记录主键。
     * @param businessDate 日终业务日期，写入通知 `NtInf/Dt`。
     *
     * @return 返回处理结果；不符合条件时返回 skipped。
     */
    @Transactional
    public String reject(Long paymentId, LocalDate businessDate) {
        PaymentRecord snapshot = paymentMapper.findPaymentById(paymentId);
        if (snapshot == null) {
            return "skipped: payment not found";
        }
        if (!"APPLIED".equals(snapshot.getPaymentStatus())) {
            return "skipped: payment already handled";
        }
        // 统一按 sim_business_case -> sim_bill -> sim_payment 顺序加锁，消除与 CIM.004/NES.016 的三表环路死锁。
        BusinessCaseRecord businessCase = snapshot.getBusinessCaseId() == null
            ? null
            : businessMapper.findBusinessCaseByIdForUpdate(snapshot.getBusinessCaseId());
        if (businessCase == null || !"PROMPT_PAYMENT".equals(businessCase.getBusinessType())) {
            return "skipped: not prompt payment";
        }
        if (!"ACCEPTANCE_PENDING".equals(businessCase.getBusinessStatus())
            && !"APPLICATION_ACCEPTED".equals(businessCase.getBusinessStatus())) {
            return "skipped: business already handled";
        }
        BillRecord bill = snapshot.getBillId() != null
            ? businessMapper.findBillForUpdateById(snapshot.getBillId())
            : businessMapper.findBillForUpdate(snapshot.getPackageNo());
        if (bill == null) {
            return "skipped: bill not found";
        }
        PaymentRecord payment = paymentMapper.findPaymentByIdForUpdate(paymentId);
        if (payment == null) {
            return "skipped: payment not found";
        }
        if (!"APPLIED".equals(payment.getPaymentStatus())) {
            return "skipped: payment already handled";
        }
        if (payment.getSettlementDate() != null
            && payment.getSettlementDate().isAfter(businessDate)) {
            // 申请/结算业务日期晚于日终业务日期时，不属于“申请日日终未应答”。
            return "skipped: application after business date";
        }
        MessageRecord application = applicationMessage(payment);
        MessageRecord source = application != null
            ? application
            : rootNotice(businessCase);
        paymentService.applyPromptResponse(
            null,
            null,
            businessCase,
            bill,
            false,
            false,
            false,
            businessDate
        );
        paymentMapper.updatePaymentStatus(
            payment.getId(),
            "REJECTED",
            null,
            AUTO_REJECT_DISHONOR_CODE,
            "承兑人申请日日终未应答，系统自动拒付"
        );
        orchestrationService.updateBusinessCase(
            businessCase,
            "REJECTED",
            "PROMPT_PAYMENT_AUTO_REJECTED"
        );
        com.finance.billsim.domain.ApprovalTaskRecord pendingTask =
            simulationMapper.findApprovalTaskByBusinessCase(businessCase.getId());
        if (pendingTask != null) {
            simulationMapper.completeApprovalTask(
                pendingTask.getId(),
                "REJECTED",
                "承兑人申请日日终未应答，系统自动拒付"
            );
        }
        if (application != null) {
            messageMapper.markProcessed(
                application.getId(),
                "REJECTED",
                "PROMPT_PAYMENT_AUTO_REJECTED",
                properties.getRejectCode(),
                businessCase.getId()
            );
        }
        if (source == null) {
            throw new BusinessValidationException(
                "PROMPT_PAYMENT_AUTO_REJECT_SOURCE_MISSING",
                "自动拒付缺少原提示付款或自动发起通知，无法生成 NT05"
            );
        }
        notificationService.notifyBusiness(
            source,
            bill,
            "NT05",
            null,
            "SU01",
            null,
            AUTO_REJECT_DISHONOR_CODE,
            null,
            "承兑人截至申请日日终未应答，系统自动拒付",
            businessDate,
            "prompt-auto-reject:" + payment.getId(),
            bill.getCurrentHolderChannelCode(),
            bill.getAcceptorChannelCode()
        );
        return "PROMPT_PAYMENT_AUTO_REJECTED";
    }

    /**
     * 读取提示付款申请对应的 NES.011.001 报文。
     *
     * <p>实现要点：自动到期提示付款没有申请报文，付款记录外键为空，本方法返回 null。
     *
     * @param payment 付款记录，提供申请报文实例主键和业务案例关联。
     *
     * @return 返回申请报文；自动发起场景返回 null。
     */
    private MessageRecord applicationMessage(PaymentRecord payment) {
        Long messageId = payment.getApplicationMessageInstanceId();
        return messageId == null ? null : messageMapper.findById(messageId);
    }

    /**
     * 读取自动提示付款的 CIM.018 NT01 通知，作为 NT05 的原报文来源。
     *
     * <p>实现要点：自动到期提示付款没有 NES.011.001，业务案例根报文由自动发起链路登记为 NT01；
     * 找不到时返回 null，由调用方中止并回滚，避免静默丢通知。
     *
     * @param businessCase 提示付款业务案例。
     *
     * @return 返回 NT01 通知；未登记时返回 null。
     */
    private MessageRecord rootNotice(BusinessCaseRecord businessCase) {
        Long rootMessageId = businessCase.getRootMessageInstanceId();
        return rootMessageId == null ? null : messageMapper.findById(rootMessageId);
    }
}
