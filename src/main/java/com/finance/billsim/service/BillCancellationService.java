package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BusinessCaseRecord;
import com.finance.billsim.domain.CancellationRecord;
import com.finance.billsim.domain.EndorsementRecord;
import com.finance.billsim.domain.GuaranteeRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.ApprovalMapper;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.CancellationMapper;
import com.finance.billsim.protocol.ParsedXmlMessage;
import com.finance.billsim.protocol.ParticipantReference;
import com.finance.billsim.protocol.ParticipantRole;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 撤票申请和不得转让标记撤销处理器。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `WITHDRAW`、`TRANSFERABILITY_REVOKE`、`WITHDRAWABLE_STATUSES`、`TERMINAL_STATUSES`、`businessMapper`、`cancellationMapper`、`orchestrationService`、`notificationService`；主要入口包括 `BillCancellationService`、`supports`、`handle`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class BillCancellationService implements MessageHandler {
    private static final String WITHDRAW = "BILL_WITHDRAW";
    private static final String TRANSFERABILITY_REVOKE = "TRANSFERABILITY_REVOKE";
    private static final Set<String> WITHDRAWABLE_STATUSES =
        new HashSet<String>(Arrays.asList("已出票", "已承兑"));
    private static final Set<String> TERMINAL_STATUSES =
        new HashSet<String>(Arrays.asList("已结清", "已结束", "已终止", "已取消", "已作废"));

    private final BusinessMapper businessMapper;
    private final CancellationMapper cancellationMapper;
    private final ApprovalMapper approvalMapper;
    private final ApprovalOrchestrationService orchestrationService;
    private final ApprovalPolicyService approvalPolicyService;
    private final CommonNotificationService notificationService;
    private final PackageNumberValidator packageNumberValidator;
    private final SimulatorProperties properties;
    private final BusinessDateProvider businessDateProvider;
    private final Clock clock;

    /**
     * 构造 `BillCancellationService` 并保存运行期协作者。注入内容包括：业务持久化接口，用于读取或写入相关表、cancellation持久化接口，用于读取或写入相关表、orchestration业务组件，用于完成对应的校验、编排或持久化、notification业务组件，用于完成对应的校验、编排或持久化、协议字段校验组件、properties对象，类型为 `SimulatorProperties`，作为“BillCancellationService”处理的输入、统一业务时钟，测试可注入固定时间
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param businessMapper 业务持久化接口，用于读取或写入相关表。
     * @param cancellationMapper cancellation持久化接口，用于读取或写入相关表。
     * @param approvalMapper 保证记录持久化接口，用于查询撤票时需要通知的保证人。
     * @param orchestrationService orchestration业务组件，用于完成对应的校验、编排或持久化。
     * @param approvalPolicyService 审批策略组件，用于区分虚拟主体自动应答和外部真实等待。
     * @param notificationService notification业务组件，用于完成对应的校验、编排或持久化。
     * @param packageNumberValidator 协议字段校验组件。
     * @param properties properties对象，类型为 `SimulatorProperties`，作为“BillCancellationService”处理的输入。
     * @param businessDateProvider 票交所业务日期提供者。
     * @param clock 统一业务时钟，测试可注入固定时间。
     */
    public BillCancellationService(
        BusinessMapper businessMapper,
        CancellationMapper cancellationMapper,
        ApprovalMapper approvalMapper,
        ApprovalOrchestrationService orchestrationService,
        ApprovalPolicyService approvalPolicyService,
        CommonNotificationService notificationService,
        PackageNumberValidator packageNumberValidator,
        SimulatorProperties properties,
        BusinessDateProvider businessDateProvider,
        Clock clock
    ) {
        this.businessMapper = businessMapper;
        this.cancellationMapper = cancellationMapper;
        this.approvalMapper = approvalMapper;
        this.orchestrationService = orchestrationService;
        this.approvalPolicyService = approvalPolicyService;
        this.notificationService = notificationService;
        this.packageNumberValidator = packageNumberValidator;
        this.properties = properties;
        this.businessDateProvider = businessDateProvider;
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
        return "NES.014.001".equals(messageCode)
            || "NES.015.001".equals(messageCode);
    }

    /**
     * 处理票据cancellationservice报文：完成处理器特有的业务校验、状态/关系持久化，并协调确认、转发、详情或最终应答；公共协议边界已由入站入口完成。
     *
     * <p>实现要点：先校验输入、业务主体、票据状态或权限，失败时停止处理；使用行锁或锁定查询取得当前业务记录，为并发状态变更建立一致性基础。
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
        BillRecord bill = null;
        String cancelType = cancelType(originalMessageCode);
        try {
            packageNumberValidator.validate(request.getPackageNo(), null);
            bill = orchestrationService.lockBillByPackageAndSubrange(
                request.getPackageNo(),
                request.getSubrange()
            );
            if (bill == null) {
                throw new BusinessValidationException(
                    "CANCEL_BILL_NOT_FOUND",
                    "撤销票据不存在"
                );
            }
            if ("NES.014.001".equals(originalMessageCode)) {
                validateWithdrawal(request, bill);
            } else {
                validateTransferabilityRevoke(request, bill);
            }

            String counterpartyChannel = "NES.014.001".equals(originalMessageCode)
                ? bill.getDrawerChannelCode()
                : resolveRevokeReceiver(bill)[0];
            BusinessCaseRecord businessCase = orchestrationService.openCase(
                source,
                cancelType,
                cancelType + ":" + bill.getPackageNo() + ":" + source.getMessageId(),
                counterpartyChannel
            );
            if ("NES.015.001".equals(originalMessageCode)) {
                return executeTransferabilityRevoke(
                    source,
                    request,
                    bill,
                    businessCase,
                    counterpartyChannel
                );
            }
            String oldStatus = bill.getBillStatus();
            if ("NES.014.001".equals(originalMessageCode)) {
                boolean acceptanceSigned = "已承兑".equals(bill.getBillStatus());
                orchestrationService.transitionBill(
                    source,
                    bill,
                    businessCase,
                    "已终止",
                    "已结束",
                    bill.getTransferabilityMark(),
                    bill.getCurrentHolderParticipantCode(),
                    bill.getCurrentHolderParticipantIdentifier(),
                    bill.getCurrentHolderChannelCode(),
                    "BILL_WITHDRAWN",
                    "bill-withdraw"
                );
                String[] targets = withdrawNotificationTargets(bill, acceptanceSigned);
                if (targets.length > 0) {
                    notificationService.notifyBillChange(
                        source,
                        bill,
                        businessCase.getId(),
                        "AR02",
                        bill.getDrawerChannelCode(),
                        bill.getDrawerParticipantIdentifier(),
                        null,
                        request.getNotes(),
                        null,
                        "withdraw:" + source.getId(),
                        targets
                    );
                }
            } else {
                orchestrationService.transitionBill(
                    source,
                    bill,
                    businessCase,
                    bill.getBillStatus(),
                    "可流通",
                    "EM00",
                    bill.getCurrentHolderParticipantCode(),
                    bill.getCurrentHolderParticipantIdentifier(),
                    bill.getCurrentHolderChannelCode(),
                    "TRANSFERABILITY_REVOKED",
                    "transferability-revoke"
                );
            }
            insertRecord(
                source,
                request,
                cancelType,
                businessCase,
                bill,
                oldStatus,
                bill.getBillStatus(),
                "SUCCEEDED",
                "CANCEL_SUCCEEDED",
                "撤销成功"
            );
            orchestrationService.generateReceiptConfirmation(
                source,
                request,
                counterpartyChannel,
                "NES.014.001".equals(originalMessageCode)
                    ? "撤票成功"
                    : "不得转让标记撤销成功"
            );
            orchestrationService.updateBusinessCase(
                businessCase,
                "COMPLETED",
                "CANCELED"
            );
            orchestrationService.markProcessed(
                source,
                "COMPLETED",
                cancelType + "_SUCCEEDED",
                properties.getSuccessCode()
            );
            return cancelType + "_SUCCEEDED";
        } catch (BusinessValidationException exception) {
            insertRecord(
                source,
                request,
                cancelType,
                null,
                bill,
                bill == null ? null : bill.getBillStatus(),
                bill == null ? null : bill.getBillStatus(),
                "REJECTED",
                exception.getCode(),
                exception.getMessage()
            );
            orchestrationService.generateFailureConfirmation(
                source,
                request,
                orchestrationService.applicantChannel(
                    source,
                    request.getApplicantChannelCode()
                ),
                exception.getCode() + ": " + exception.getMessage()
            );
            return "rejected: " + exception.getMessage();
        }
    }

    /**
     * 校验撤销申请日期等于当前票交所业务日期。
     *
     * @param request 撤销申请。
     */
    private void requireCurrentBusinessDate(ParsedXmlMessage request) {
        if (request.getBusinessDate() == null) {
            throw new BusinessValidationException("BUSINESS_DATE_MISSING", "缺少业务申请日期");
        }
        if (!businessDateProvider.currentDate().equals(request.getBusinessDate())) {
            throw new BusinessValidationException(
                "BUSINESS_DATE_NOT_CURRENT",
                "撤销申请日期必须为当前票交所业务日期 "
                    + businessDateProvider.currentDate()
            );
        }
    }

    /**
     * 校验`drawal`涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。
     *
     * <p>实现要点：先校验输入、业务主体、票据状态或权限，失败时停止处理。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param bill 票据对象，类型为 `BillRecord`，作为“validateWithdrawal”处理的输入。
     */
    private void validateWithdrawal(ParsedXmlMessage request, BillRecord bill) {
        requireCurrentBusinessDate(request);
        if (!"BC19".equals(request.getBusinessCategory())) {
            throw new BusinessValidationException(
                "WITHDRAW_CATEGORY_INVALID",
                "撤票业务种类必须为 BC19"
            );
        }
        if (!WITHDRAWABLE_STATUSES.contains(bill.getBillStatus())) {
            throw new BusinessValidationException(
                "WITHDRAW_STATUS_INVALID",
                "只有已出票或已承兑票据可以撤票"
            );
        }
        if (!"待收票".equals(bill.getCirculationFlag())) {
            throw new BusinessValidationException(
                "WITHDRAW_CIRCULATION_INVALID",
                "票据必须处于待收票状态"
            );
        }
        validateApplicant(
            request,
            bill.getDrawerChannelCode(),
            bill.getDrawerParticipantIdentifier(),
            "撤票申请人必须为出票人"
        );
        validateCommonBillConditions(request, bill, false);
    }

    /**
     * 校验`TransferabilityRevoke`涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。
     *
     * <p>实现要点：先校验输入、业务主体、票据状态或权限，失败时停止处理。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param bill 票据对象，类型为 `BillRecord`，作为“validateTransferabilityRevoke”处理的输入。
     */
    private void validateTransferabilityRevoke(
        ParsedXmlMessage request,
        BillRecord bill
    ) {
        requireCurrentBusinessDate(request);
        if (!"BC18".equals(request.getBusinessCategory())) {
            throw new BusinessValidationException(
                "TRANSFERABILITY_REVOKE_CATEGORY_INVALID",
                "不得转让撤销业务种类必须为 BC18"
            );
        }
        if (!"EM01".equals(bill.getTransferabilityMark())) {
            throw new BusinessValidationException(
                "TRANSFERABILITY_MARK_NOT_RESTRICTED",
                "票据当前没有不得转让标记"
            );
        }
        if (!"已收票".equals(bill.getBillStatus())
            || !"不可转让".equals(bill.getCirculationFlag())) {
            throw new BusinessValidationException(
                "TRANSFERABILITY_REVOKE_STATUS_INVALID",
                "不得转让标记撤销要求票据处于已收票且不可转让状态"
            );
        }
        validateApplicant(
            request,
            bill.getCurrentHolderChannelCode(),
            bill.getCurrentHolderParticipantIdentifier(),
            "不得转让撤销申请人必须为当前持票人"
        );
        if (request.getBusinessDate() == null
            || bill.getDueDate() == null
            || !request.getBusinessDate().isBefore(bill.getDueDate())) {
            throw new BusinessValidationException(
                "TRANSFERABILITY_REVOKE_DATE_INVALID",
                "不得转让撤销申请日必须早于票据到期日"
            );
        }
        validateCommonBillConditions(request, bill, true);
    }

    /**
     * 校验`CommonBillConditions`涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。
     *
     * <p>实现要点：先校验输入、业务主体、票据状态或权限，失败时停止处理；按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param bill 票据对象，类型为 `BillRecord`，作为“validateCommonBillConditions”处理的输入。
     * @param requireSubrange 是否requiresubrange的开关。
     */
    private void validateCommonBillConditions(
        ParsedXmlMessage request,
        BillRecord bill,
        boolean requireSubrange
    ) {
        if (bill.getFrozenFlag() != null && bill.getFrozenFlag() != 0) {
            throw new BusinessValidationException(
                "CANCEL_BILL_FROZEN",
                "冻结票据不能办理撤销"
            );
        }
        if (bill.getStopPaymentFlag() != null && bill.getStopPaymentFlag() != 0) {
            throw new BusinessValidationException(
                "CANCEL_BILL_STOPPED",
                "止付票据不能办理撤销"
            );
        }
        if (bill.getRiskStatus() != null && !"RS00".equals(bill.getRiskStatus())) {
            throw new BusinessValidationException(
                "CANCEL_BILL_RISK_RESTRICTED",
                "风险票据不能办理撤销：" + bill.getRiskStatus()
            );
        }
        if (request.getPackageAmount() == null
            || bill.getFaceAmount() == null
            || request.getPackageAmount().compareTo(bill.getFaceAmount()) != 0) {
            throw new BusinessValidationException(
                "CANCEL_AMOUNT_MISMATCH",
                "撤销报文金额必须等于票据当前金额"
            );
        }
        BillAmountRules.validateStandardAmount(request.getStandardAmount());
        if (requireSubrange
            && (request.getSubrange() == null || request.getSubrange().trim().isEmpty())) {
            throw new BusinessValidationException(
                "CANCEL_SUBRANGE_REQUIRED",
                "不得转让撤销必须提供子票区间"
            );
        }
        if (!rangeMatches(request.getSubrange(), bill)) {
            throw new BusinessValidationException(
                "CANCEL_SUBRANGE_MISMATCH",
                "撤销子票区间与当前票据主档不一致"
            );
        }
    }

    /**
     * 校验`Applicant`涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。
     *
     * <p>实现要点：检查关键分支；约束不满足时直接抛出带错误码的异常。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param channelCode CPES 参与机构渠道代码。
     * @param identifier 企业或参与主体的唯一识别代码。
     * @param message 待处理或解析的报文对象。
     */
    private void validateApplicant(
        ParsedXmlMessage request,
        String channelCode,
        String identifier,
        String message
    ) {
        ParticipantReference applicant = request.getParticipant(ParticipantRole.APPLICANT);
        String actualChannel = applicant == null
            ? request.getApplicantChannelCode()
            : applicant.getChannelCode();
        String actualIdentifier = applicant == null
            ? request.getApplicantParticipantIdentifier()
            : applicant.getIdentifier();
        if (actualChannel == null
            || actualIdentifier == null
            || !actualChannel.equals(channelCode)
            || !actualIdentifier.equals(identifier)) {
            throw new BusinessValidationException(
                "CANCEL_APPLICANT_INVALID",
                message
            );
        }
    }

    /**
     * 计算或汇总`Matches`，使用项目约定的金额、比例和计息精度。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * @param subrange 12 位起止序号组成的包含端点子票区间。
     * @param bill 票据对象，类型为 `BillRecord`，作为“rangeMatches”处理的输入。
     *
     * @return 条件成立或目标命中时返回 `true`，否则返回 `false`。
     */
    private boolean rangeMatches(String subrange, BillRecord bill) {
        boolean noRange = subrange == null
            || subrange.trim().isEmpty()
            || "0".equals(subrange.trim());
        if (bill.getRangeStartNo() == null || bill.getRangeEndNo() == null) {
            return noRange;
        }
        return !noRange && String.format(
            "%012d,%012d",
            bill.getRangeStartNo(),
            bill.getRangeEndNo()
        ).equals(subrange.trim());
    }

    /**
     * 计算撤票成功后需要接收 CIM.019 通知的机构。
     *
     * <p>实现要点：出票已登记撤票不通知承兑人，只通知所有生效保证人；提示承兑已签收后
     * 撤票通知承兑人（若有），并继续通知所有生效保证人。申请人（出票人）不接收通知。
     *
     * @param bill 撤票后的票据快照。
     * @param acceptanceSigned 撤票前是否已完成提示承兑签收。
     *
     * @return 返回去重后的接收渠道数组；没有接收方时返回空数组。
     */
    private String[] withdrawNotificationTargets(
        BillRecord bill,
        boolean acceptanceSigned
    ) {
        List<String> targets = new ArrayList<String>();
        if (acceptanceSigned && bill.getAcceptorChannelCode() != null) {
            targets.add(bill.getAcceptorChannelCode());
        }
        for (GuaranteeRecord guarantee : approvalMapper.findActiveGuaranteesByPackage(
            bill.getPackageNo()
        )) {
            String channel = guarantee.getGuarantorChannelCode();
            if (channel != null && !targets.contains(channel)) {
                targets.add(channel);
            }
        }
        return targets.toArray(new String[targets.size()]);
    }

    /**
     * 执行不得转让撤销的转发、背书人应答和标记恢复。
     *
     * <p>实现要点：先把票据标记恢复为 EM00 并记录撤销成功，再生成受理确认、转发、
     * 票据详情、背书人 CIM.004 应答、应答确认和最终结果，形成完整审批链。
     *
     * @param source 已持久化的撤销申请报文。
     * @param request 已解析的撤销申请。
     * @param bill 当前票据，提供状态、流通标志、持票人和不得转让标记。
     * @param businessCase 撤销业务案例。
     * @param receiverChannel 背书人渠道。
     *
     * @return 返回撤销成功结果说明。
     */
    private String executeTransferabilityRevoke(
        MessageRecord source,
        ParsedXmlMessage request,
        BillRecord bill,
        BusinessCaseRecord businessCase,
        String receiverChannel
    ) {
        String[] receiver = resolveRevokeReceiver(bill);
        String oldStatus = bill.getBillStatus();
        boolean sameParticipant = orchestrationService.applicantChannel(
            source,
            bill.getCurrentHolderChannelCode()
        ).equals(receiverChannel);
        insertRecord(
            source,
            request,
            TRANSFERABILITY_REVOKE,
            businessCase,
            bill,
            oldStatus,
            oldStatus,
            "APPLIED",
            "TRANSFERABILITY_REVOKE_PENDING",
            "待背书人应答"
        );
        CancellationRecord cancellation =
            cancellationMapper.findByBusinessCaseId(businessCase.getId());
        // 附录6第14行：不得转让标记撤销申请受理后，票据流通标志转为处理中（TF0302）。
        orchestrationService.transitionBill(
            source,
            bill,
            businessCase,
            oldStatus,
            "处理中",
            bill.getTransferabilityMark(),
            bill.getCurrentHolderParticipantCode(),
            bill.getCurrentHolderParticipantIdentifier(),
            bill.getCurrentHolderChannelCode(),
            "TRANSFERABILITY_REVOKE_APPLIED",
            "exchange-simulator"
        );
        orchestrationService.generateReceiptConfirmation(
            source,
            request,
            bill.getCurrentHolderChannelCode(),
            "不得转让标记撤销申请已受理"
        );
        orchestrationService.generateForwardAndDetail(
            source,
            request,
            bill,
            businessCase,
            receiverChannel,
            sameParticipant
        );
        ApprovalDecision decision = approvalPolicyService.plan(
            source,
            request,
            TRANSFERABILITY_REVOKE,
            businessCase,
            receiverChannel,
            sameParticipant
        );
        if (!decision.isImmediate()) {
            orchestrationService.updateBusinessCase(
                businessCase,
                "ACCEPTANCE_PENDING",
                "WAIT_EXTERNAL_OR_MANUAL_SIGNATURE"
            );
            orchestrationService.markProcessed(
                source,
                "APPLICATION_ACCEPTED",
                "TRANSFERABILITY_REVOKE_PENDING",
                properties.getSuccessCode()
            );
            return "approval waiting: " + decision.getReason();
        }
        boolean accepted = decision.isAccepted();
        if (accepted) {
            orchestrationService.transitionBill(
                source,
                bill,
                businessCase,
                oldStatus,
                "可流通",
                "EM00",
                bill.getCurrentHolderParticipantCode(),
                bill.getCurrentHolderParticipantIdentifier(),
                bill.getCurrentHolderChannelCode(),
                "TRANSFERABILITY_REVOKED",
                "transferability-revoke"
            );
            cancellationMapper.updateResult(
                cancellation.getId(),
                "SUCCEEDED",
                "CANCEL_SUCCEEDED",
                "不得转让标记撤销成功",
                bill.getBillStatus()
            );
        } else {
            orchestrationService.transitionBill(
                source,
                bill,
                businessCase,
                oldStatus,
                "不可转让",
                "EM01",
                bill.getCurrentHolderParticipantCode(),
                bill.getCurrentHolderParticipantIdentifier(),
                bill.getCurrentHolderChannelCode(),
                "TRANSFERABILITY_REVOKE_REJECTED",
                "transferability-revoke"
            );
            cancellationMapper.updateResult(
                cancellation.getId(),
                "REJECTED",
                "TRANSFERABILITY_REVOKE_REJECTED",
                "背书人拒绝撤销不得转让标记",
                oldStatus
            );
        }
        orchestrationService.generateVirtualApproval(
            source,
            request,
            businessCase,
            receiverChannel,
            receiver[1],
            "TRANSFERABILITY_REVOKE_ACCEPT",
            "TRANSFERABILITY_REVOKE:" + source.getMessageId(),
            accepted,
            "背书人同意撤销不得转让标记",
            "背书人拒绝撤销不得转让标记"
        );
        orchestrationService.updateBusinessCase(
            businessCase,
            accepted ? "COMPLETED" : "REJECTED",
            accepted
                ? "TRANSFERABILITY_REVOKED"
                : "TRANSFERABILITY_REVOKE_REJECTED"
        );
        orchestrationService.markProcessed(
            source,
            accepted ? "COMPLETED" : "REJECTED",
            accepted
                ? "TRANSFERABILITY_REVOKE_SUCCEEDED"
                : "TRANSFERABILITY_REVOKE_REJECTED",
            accepted ? properties.getSuccessCode() : properties.getFailureCode()
        );
        return accepted
            ? "TRANSFERABILITY_REVOKE_SUCCEEDED"
            : "rejected: 背书人拒绝撤销不得转让标记";
    }

    /**
     * 解析不得转让撤销的应答背书人。
     *
     * <p>实现要点：取最近一笔 EM01 背书，要求其受让人为当前持票人；没有背书标记时
     * 回退到出票人（出票登记时标记不得转让）。
     *
     * @param bill 当前票据，提供包号、持票人、出票人和不得转让标记。
     *
     * @return 返回渠道和主体识别代码组成的数组。
     */
    private String[] resolveRevokeReceiver(BillRecord bill) {
        EndorsementRecord marked = businessMapper.findLatestMarkedEndorsement(
            bill.getPackageNo(),
            "EM01"
        );
        if (marked != null) {
            if (!bill.getCurrentHolderParticipantIdentifier()
                .equals(marked.getEndorseeParticipantIdentifier())) {
                throw new BusinessValidationException(
                    "TRANSFERABILITY_MARK_SOURCE_INVALID",
                    "不得转让标记不是当前持票人的直接前手背书人设置"
                );
            }
            String channel = orchestrationService.channelCode(
                marked.getEndorserParticipantCode()
            );
            if (channel == null || marked.getEndorserParticipantIdentifier() == null) {
                throw new BusinessValidationException(
                    "TRANSFERABILITY_MARK_SOURCE_INVALID",
                    "无法解析不得转让标记的背书人渠道"
                );
            }
            return new String[] {channel, marked.getEndorserParticipantIdentifier()};
        }
        if (bill.getDrawerChannelCode() == null
            || bill.getDrawerParticipantIdentifier() == null) {
            throw new BusinessValidationException(
                "TRANSFERABILITY_MARK_SOURCE_INVALID",
                "票据未记录不得转让标记的设立方"
            );
        }
        return new String[] {
            bill.getDrawerChannelCode(),
            bill.getDrawerParticipantIdentifier()
        };
    }

    /**
     * 新增记录记录，并补齐主键、时间或状态等持久化字段。
     *
     * <p>实现要点：计算并写入新的业务状态、流通标志、持票人或限制字段；把新建记录写入数据库并保留业务关联。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param cancelType 撤销类型代码。
     * @param businessCase 业务案例对象，类型为 `BusinessCaseRecord`，作为“insertRecord”处理的输入。
     * @param bill 票据对象，类型为 `BillRecord`，作为“insertRecord”处理的输入。
     * @param oldStatus 票据更新前的业务状态。
     * @param newStatus 票据更新后的业务状态。
     * @param status 需要写入或查询的业务状态。
     * @param reasonCode reason代码字符串值，具体格式由对应协议字段约束。
     * @param reasonText reason文本字符串值，具体格式由对应协议字段约束。
     */
    private void insertRecord(
        MessageRecord source,
        ParsedXmlMessage request,
        String cancelType,
        BusinessCaseRecord businessCase,
        BillRecord bill,
        String oldStatus,
        String newStatus,
        String status,
        String reasonCode,
        String reasonText
    ) {
        CancellationRecord record = new CancellationRecord();
        record.setCancelType(cancelType);
        record.setBusinessCaseId(businessCase == null ? null : businessCase.getId());
        record.setCancelMessageInstanceId(source.getId());
        record.setBillId(bill == null ? null : bill.getId());
        record.setPackageNo(request.getPackageNo());
        record.setBusinessDate(request.getBusinessDate() == null
            ? businessDateProvider.currentDate()
            : request.getBusinessDate());
        record.setStatus(status);
        record.setReasonCode(reasonCode);
        record.setReasonText(reasonText);
        record.setOldBillStatus(oldStatus);
        record.setNewBillStatus(newStatus);
        record.setCompletedAt(
            "APPLIED".equals(status) ? null : LocalDateTime.now(clock)
        );
        cancellationMapper.insert(record);
    }

    /**
     * 判断类型条件并返回布尔结论，不修改任何业务状态。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param messageCode CPES 报文编号。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String cancelType(String messageCode) {
        if ("NES.014.001".equals(messageCode)) {
            return WITHDRAW;
        }
        if ("NES.015.001".equals(messageCode)) {
            return TRANSFERABILITY_REVOKE;
        }
        throw new IllegalArgumentException("不支持的撤销报文：" + messageCode);
    }
}
