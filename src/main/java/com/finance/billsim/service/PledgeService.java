package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BusinessCaseRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.PledgeRecord;
import com.finance.billsim.persistence.mapper.ApprovalMapper;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.protocol.ParsedXmlMessage;
import java.math.BigDecimal;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 质押申请、质权人签收和质押关系建立。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `businessMapper`、`approvalMapper`、`validationService`、`orchestrationService`、`approvalPolicyService`、`properties`、`validate`、`createRecord`；主要入口包括 `PledgeService`、`supports`、`handle`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class PledgeService implements MessageHandler {
    private final BusinessMapper businessMapper;
    private final ApprovalMapper approvalMapper;
    private final ApprovalValidationService validationService;
    private final BusinessEntityEligibilityService eligibilityService;
    private final ApprovalOrchestrationService orchestrationService;
    private final ApprovalPolicyService approvalPolicyService;
    private final BillSplitService billSplitService;
    private final SimulatorProperties properties;

    /**
     * 构造 `PledgeService` 并保存运行期协作者。注入内容包括：业务持久化接口，用于读取或写入相关表、审批持久化接口，用于读取或写入相关表、validation业务组件，用于完成对应的校验、编排或持久化、orchestration业务组件，用于完成对应的校验、编排或持久化、审批policy业务组件，用于完成对应的校验、编排或持久化、properties对象，类型为 `SimulatorProperties`，作为“PledgeService”处理的输入
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param businessMapper 业务持久化接口，用于读取或写入相关表。
     * @param approvalMapper 审批持久化接口，用于读取或写入相关表。
     * @param validationService validation业务组件，用于完成对应的校验、编排或持久化。
     * @param orchestrationService orchestration业务组件，用于完成对应的校验、编排或持久化。
     * @param approvalPolicyService 审批policy业务组件，用于完成对应的校验、编排或持久化。
     * @param billSplitService 票据拆包服务，用于部分质押拆出低序号业务包。
     * @param properties properties对象，类型为 `SimulatorProperties`，作为“PledgeService”处理的输入。
     */
    public PledgeService(
        BusinessMapper businessMapper,
        ApprovalMapper approvalMapper,
        ApprovalValidationService validationService,
        BusinessEntityEligibilityService eligibilityService,
        ApprovalOrchestrationService orchestrationService,
        ApprovalPolicyService approvalPolicyService,
        BillSplitService billSplitService,
        SimulatorProperties properties
    ) {
        this.businessMapper = businessMapper;
        this.approvalMapper = approvalMapper;
        this.validationService = validationService;
        this.eligibilityService = eligibilityService;
        this.orchestrationService = orchestrationService;
        this.approvalPolicyService = approvalPolicyService;
        this.billSplitService = billSplitService;
        this.properties = properties;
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
        return "NES.009.001".equals(messageCode);
    }

    /**
     * 处理质押报文：完成处理器特有的业务校验、状态/关系持久化，并协调确认、转发、详情或最终应答；公共协议边界已由入站入口完成。
     *
     * <p>实现要点：先校验输入、业务主体、票据状态或权限，失败时停止处理；使用行锁或锁定查询取得当前业务记录，为并发状态变更建立一致性基础；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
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
        String originalReceiver = request.getPledgeeChannelCode() == null
            ? properties.getParticipantA().getChannelCode()
            : request.getPledgeeChannelCode();
        BillRecord bill;
        try {
            bill = businessMapper.findBillForUpdateByHolder(
                request.getPackageNo(),
                request.getPledgorChannelCode(),
                request.getPledgorParticipantIdentifier(),
                rangeStart(request.getSubrange())
            );
            validate(request, bill);
        } catch (BusinessValidationException exception) {
            orchestrationService.generateFailureConfirmation(
                source,
                request,
                originalReceiver,
                exception.getCode() + ": " + exception.getMessage()
            );
            return "rejected: " + exception.getMessage();
        }
        originalReceiver = request.getPledgeeChannelCode();
        String applicantChannel = orchestrationService.applicantChannel(
            source,
            request.getPledgorChannelCode()
        );
        boolean sameParticipant = applicantChannel.equals(originalReceiver);
        BusinessCaseRecord businessCase = orchestrationService.openCase(
            source,
            "PLEDGE",
            "PLEDGE:" + request.getPackageNo() + ":" + request.getMessageId(),
            originalReceiver
        );
        BillRecord businessBill = billSplitService.splitForBusiness(
            bill,
            request.getSubrange(),
            request.getPackageAmount(),
            businessCase.getId()
        );
        orchestrationService.generateReceiptConfirmation(
            source,
            request,
            originalReceiver,
            "质押申请已受理"
        );
            PledgeRecord pledge = createRecord(source, request, businessBill, businessCase);
            String originalBillStatus = businessBill.getBillStatus();
            String originalCirculationFlag = businessBill.getCirculationFlag();
            businessBill.setPreviousCirculationFlag(originalCirculationFlag);

            orchestrationService.transitionBill(
                source,
                businessBill,
                businessCase,
                originalBillStatus,
                "处理中",
                businessBill.getTransferabilityMark(),
                businessBill.getCurrentHolderParticipantCode(),
                businessBill.getCurrentHolderParticipantIdentifier(),
                businessBill.getCurrentHolderChannelCode(),
                "PLEDGE_APPLIED",
                "exchange-simulator"
            );
            orchestrationService.generateForwardAndDetail(
                source,
                request,
                businessBill,
                businessCase,
                originalReceiver,
                sameParticipant
            );

            ApprovalDecision decision = approvalPolicyService.plan(
                source,
                request,
                "PLEDGE",
                businessCase,
                originalReceiver,
                sameParticipant
            );
            if (!decision.isImmediate()) {
                orchestrationService.updateBusinessCase(
                    businessCase,
                    "ACCEPTANCE_PENDING",
                    "WAIT_SAME_PARTICIPANT_SIGNATURE"
                );
                orchestrationService.markProcessed(
                    source,
                    "APPLICATION_ACCEPTED",
                    "PLEDGE_APPLIED",
                    properties.getSuccessCode()
                );
                return sameParticipant
                    ? "same participant: pledge waiting for manual signature"
                    : "approval waiting: " + decision.getReason();
            }

            boolean accepted = decision.isAccepted();
            ApprovalOrchestrationService.VirtualApprovalResult response =
                orchestrationService.generateVirtualApproval(
                    source,
                    request,
                    businessCase,
                    request.getPledgeeChannelCode(),
                    request.getPledgeeParticipantIdentifier(),
                    "PLEDGE_ACCEPT",
                    "PLEDGE:" + request.getMessageId(),
                    accepted,
                    "质押申请签收成功",
                    "模拟质权人拒绝质押"
                );
            if (accepted) {
                orchestrationService.transitionBill(
                    source,
                    businessBill,
                    businessCase,
                    "已收票",
                    "已质押",
                    businessBill.getTransferabilityMark(),
                    businessBill.getCurrentHolderParticipantCode(),
                    businessBill.getCurrentHolderParticipantIdentifier(),
                    businessBill.getCurrentHolderChannelCode(),
                    "PLEDGE_ACCEPTED",
                    "virtual-participant-b"
                );
                approvalMapper.updatePledgeStatus(
                    pledge.getId(),
                    "ACTIVE",
                    response.getVirtualResponse().getId()
                );
                orchestrationService.updateBusinessCase(
                    businessCase,
                    "COMPLETED",
                    "PLEDGE_ACCEPTED"
                );
                orchestrationService.markProcessed(
                    source,
                    "COMPLETED",
                    "PLEDGE_ACCEPTED",
                    properties.getSuccessCode()
                );
                return "accepted by virtual pledgee";
            }

            // 按 CPES 规范：已分包票据拒签后保持已分包区间，不做反合并。
            restoreAfterRejection(
                source,
                businessBill,
                businessCase,
                originalBillStatus,
                originalCirculationFlag
            );
            approvalMapper.updatePledgeStatus(
                pledge.getId(),
                "REJECTED",
                response.getVirtualResponse().getId()
            );
            orchestrationService.updateBusinessCase(
                businessCase,
                "REJECTED",
                "PLEDGE_REJECTED"
            );
            orchestrationService.markProcessed(
                source,
                "COMPLETED",
                "PLEDGE_REJECTED",
                properties.getRejectCode()
            );
            return "rejected by virtual pledgee";
    }

    /**
     * 校验`validate`涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。
     *
     * <p>实现要点：先校验输入、业务主体、票据状态或权限，失败时停止处理；按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param bill 票据对象，类型为 `BillRecord`，作为“validate”处理的输入。
     */
    private void validate(ParsedXmlMessage request, BillRecord bill) {
        validationService.validateBillBase(request, bill);
        validationService.validateCurrentBusinessDate(request);
        if (!"BC11".equals(request.getBusinessCategory())) {
            throw new BusinessValidationException(
                "BUSINESS_CATEGORY_INVALID",
                "业务种类不是质押申请"
            );
        }
        if ("EM01".equals(bill.getTransferabilityMark())) {
            throw new BusinessValidationException(
                "BILL_NOT_TRANSFERABLE",
                "不得转让票据不得质押"
            );
        }
        if (!"已收票".equals(bill.getBillStatus())
            || !"可流通".equals(bill.getCirculationFlag())) {
            throw new BusinessValidationException(
                "PLEDGE_STATE_INVALID",
                "质押申请前票据必须为已收票/可流通"
            );
        }
        if (!"RS00".equals(bill.getRiskStatus())) {
            throw new BusinessValidationException("BILL_RISK_STATUS_INVALID", "风险票据不得办理质押");
        }
        if (request.getPledgorChannelCode() == null
            || request.getPledgorParticipantIdentifier() == null
            || request.getPledgeeChannelCode() == null
            || request.getPledgeeParticipantIdentifier() == null) {
            throw new BusinessValidationException("PLEDGE_PARTY_MISSING", "出质人和质权人信息必须完整");
        }
        if (!bill.getCurrentHolderChannelCode().equals(request.getPledgorChannelCode())
            || !bill.getCurrentHolderParticipantIdentifier()
            .equals(request.getPledgorParticipantIdentifier())) {
            throw new BusinessValidationException(
                "PLEDGOR_INVALID",
                "出质人必须为票据当前持票人"
            );
        }
        if (request.getPledgorParticipantIdentifier()
            .equals(request.getPledgeeParticipantIdentifier())
            || (eligibilityService.looksLikeSocialCode(
                    request.getPledgorParticipantIdentifier()
                )
                && eligibilityService.looksLikeSocialCode(
                    request.getPledgeeParticipantIdentifier()
                )
                && eligibilityService.sameLegalEntity(
                    request.getPledgorChannelCode(),
                    request.getPledgorParticipantIdentifier(),
                    request.getPledgeeChannelCode(),
                    request.getPledgeeParticipantIdentifier()
                ))) {
            throw new BusinessValidationException("PLEDGE_SAME_PARTY", "出质人与质权人不能为同一主体");
        }
        if (bill.getCurrentHolderChannelCode().equals(request.getPledgeeChannelCode())
            && bill.getCurrentHolderParticipantIdentifier()
                .equals(request.getPledgeeParticipantIdentifier())) {
            throw new BusinessValidationException(
                "PLEDGEE_IS_HOLDER_INSTITUTION",
                "质权机构参与者不能为票据权属机构"
            );
        }
        if (isTrue(bill.getFrozenFlag()) || isTrue(bill.getStopPaymentFlag())) {
            throw new BusinessValidationException("BILL_RESTRICTED", "冻结或止付票据不得办理质押");
        }
        validationService.validateAmountAndSubrange(request, bill);
        validationService.validateSubrangeStartsAtHolding(request, bill);
        if (request.getPackageAmount().compareTo(bill.getFaceAmount()) < 0) {
            long[] parts = rangeParts(request.getSubrange());
            if (parts == null || bill.getRangeEndNo() == null || parts[1] >= bill.getRangeEndNo()) {
                // 全额区间按整包处理，兼容历史样例。
                return;
            }
            if (bill.getSplitFlag() == null || bill.getSplitFlag() != 1) {
                throw new BusinessValidationException("BILL_SPLIT_NOT_ALLOWED", "票据已标记不可分包");
            }
            BigDecimal standard = request.getStandardAmount() == null
                ? bill.getStandardAmount()
                : request.getStandardAmount();
            BigDecimal expected = standard.multiply(
                BigDecimal.valueOf(parts[1] - parts[0] + 1)
            );
            if (request.getPackageAmount().compareTo(expected) != 0) {
                throw new BusinessValidationException(
                    "SUBRANGE_AMOUNT_MISMATCH",
                    "质押金额必须等于子票区间对应金额"
                );
            }
        }
    }

    /**
     * 解析子票区间起始序号。
     *
     * @param subrange 子票区间。
     * @return 起始序号；无效时返回 null。
     */
    private Long rangeStart(String subrange) {
        long[] parts = rangeParts(subrange);
        return parts == null ? null : parts[0];
    }

    /**
     * 解析子票区间起止序号。
     *
     * @param subrange 子票区间。
     * @return 起止序号；无效时返回 null。
     */
    private long[] rangeParts(String subrange) {
        if (subrange == null) {
            return null;
        }
        String[] values = subrange.split(",");
        if (values.length != 2) {
            return null;
        }
        try {
            return new long[] {
                Long.parseLong(values[0]),
                Long.parseLong(values[1])
            };
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    /**
     * 生成记录所需的业务对象、XML 片段或执行结果。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值；把新建记录写入数据库并保留业务关联。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param bill 票据对象，类型为 `BillRecord`，作为“createRecord”处理的输入。
     * @param businessCase 业务案例对象，类型为 `BusinessCaseRecord`，作为“createRecord”处理的输入。
     *
     * @return 返回读取、创建或更新后的 `PledgeRecord` 记录。
     */
    private PledgeRecord createRecord(
        MessageRecord source,
        ParsedXmlMessage request,
        BillRecord bill,
        BusinessCaseRecord businessCase
    ) {
        PledgeRecord record = new PledgeRecord();
        record.setBusinessCaseId(businessCase.getId());
        record.setApplicationMessageInstanceId(source.getId());
        record.setBillId(bill.getId());
        record.setPackageNo(bill.getPackageNo());
        record.setSubrange(request.getSubrange());
        record.setPledgeAmount(request.getPackageAmount());
        record.setStandardAmount(request.getStandardAmount());
        record.setReleasedAmount(BigDecimal.ZERO);
        record.setPledgorChannelCode(request.getPledgorChannelCode());
        record.setPledgorParticipantCode(
            orchestrationService.participantCode(request.getPledgorChannelCode())
        );
        record.setPledgorParticipantIdentifier(request.getPledgorParticipantIdentifier());
        record.setPledgeeChannelCode(request.getPledgeeChannelCode());
        record.setPledgeeParticipantCode(
            orchestrationService.participantCode(request.getPledgeeChannelCode())
        );
        record.setPledgeeParticipantIdentifier(request.getPledgeeParticipantIdentifier());
        record.setOriginalBillStatus(bill.getBillStatus());
        record.setOriginalCirculationFlag(bill.getCirculationFlag());
        record.setApplicationStatus("APPLIED");
        approvalMapper.insertPledge(record);
        return record;
    }

    /**
     * 处理`AfterRejection`的拒绝、撤销、回滚或状态恢复分支。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param bill 票据对象，类型为 `BillRecord`，作为“restoreAfterRejection”处理的输入。
     * @param businessCase 业务案例对象，类型为 `BusinessCaseRecord`，作为“restoreAfterRejection”处理的输入。
     * @param originalBillStatus original票据状态码。
     * @param originalCirculationFlag originalcirculation状态标志。
     */
    private void restoreAfterRejection(
        MessageRecord source,
        BillRecord bill,
        BusinessCaseRecord businessCase,
        String originalBillStatus,
        String originalCirculationFlag
    ) {
        orchestrationService.transitionBill(
            source,
            bill,
            businessCase,
            originalBillStatus,
            originalCirculationFlag,
            bill.getTransferabilityMark(),
            bill.getCurrentHolderParticipantCode(),
            bill.getCurrentHolderParticipantIdentifier(),
            bill.getCurrentHolderChannelCode(),
            "PLEDGE_REJECTED",
            "virtual-participant-b"
        );
    }

    /**
     * 判断`isTrue`条件并返回布尔结论，不修改任何业务状态。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param value 待规范化、拼接或编码的输入值。
     *
     * @return 条件成立或目标命中时返回 `true`，否则返回 `false`。
     */
    private boolean isTrue(Integer value) {
        return value != null && value == 1;
    }
}
