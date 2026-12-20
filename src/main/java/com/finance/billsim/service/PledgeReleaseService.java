package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BusinessCaseRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.PledgeRecord;
import com.finance.billsim.domain.PledgeReleaseRecord;
import com.finance.billsim.persistence.mapper.ApprovalMapper;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.protocol.ParsedXmlMessage;
import java.math.BigDecimal;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 质押解除申请、部分解除和流通状态恢复。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `businessMapper`、`approvalMapper`、`validationService`、`orchestrationService`、`approvalPolicyService`、`properties`、`validate`、`createRecord`；主要入口包括 `PledgeReleaseService`、`supports`、`handle`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class PledgeReleaseService implements MessageHandler {
    private final BusinessMapper businessMapper;
    private final ApprovalMapper approvalMapper;
    private final ApprovalValidationService validationService;
    private final ApprovalOrchestrationService orchestrationService;
    private final ApprovalPolicyService approvalPolicyService;
    private final BillSplitService billSplitService;
    private final SimulatorProperties properties;

    /**
     * 构造 `PledgeReleaseService` 并保存运行期协作者。注入内容包括：业务持久化接口，用于读取或写入相关表、审批持久化接口，用于读取或写入相关表、validation业务组件，用于完成对应的校验、编排或持久化、orchestration业务组件，用于完成对应的校验、编排或持久化、审批policy业务组件，用于完成对应的校验、编排或持久化、properties对象，类型为 `SimulatorProperties`，作为“PledgeReleaseService”处理的输入
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param businessMapper 业务持久化接口，用于读取或写入相关表。
     * @param approvalMapper 审批持久化接口，用于读取或写入相关表。
     * @param validationService validation业务组件，用于完成对应的校验、编排或持久化。
     * @param orchestrationService orchestration业务组件，用于完成对应的校验、编排或持久化。
     * @param approvalPolicyService 审批policy业务组件，用于完成对应的校验、编排或持久化。
     * @param billSplitService 票据拆包服务，用于部分解押拆出已释放区间。
     * @param properties properties对象，类型为 `SimulatorProperties`，作为“PledgeReleaseService”处理的输入。
     */
    public PledgeReleaseService(
        BusinessMapper businessMapper,
        ApprovalMapper approvalMapper,
        ApprovalValidationService validationService,
        ApprovalOrchestrationService orchestrationService,
        ApprovalPolicyService approvalPolicyService,
        BillSplitService billSplitService,
        SimulatorProperties properties
    ) {
        this.businessMapper = businessMapper;
        this.approvalMapper = approvalMapper;
        this.validationService = validationService;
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
        return "NES.010.001".equals(messageCode);
    }

    /**
     * 处理质押解除报文：完成处理器特有的业务校验、状态/关系持久化，并协调确认、转发、详情或最终应答；公共协议边界已由入站入口完成。
     *
     * <p>实现要点：先校验输入、业务主体、票据状态或权限，失败时停止处理；使用行锁或锁定查询取得当前业务记录，为并发状态变更建立一致性基础；按 0.01 元标准金额和包含端点的子票区间规则处理金融数值；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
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
        String applicantChannel = orchestrationService.applicantChannel(
            source,
            request.getPledgeeChannelCode() != null
                && !request.getPledgeeChannelCode().trim().isEmpty()
                ? request.getPledgeeChannelCode()
                : properties.getParticipantA().getChannelCode()
        );
        String originalReceiver = firstNonBlank(
            source == null ? null : source.getCounterpartyCode(),
            applicantChannel
        );
        PledgeRecord pledge;
        BillRecord bill;
        try {
            // 统一按 sim_bill -> sim_pledge 顺序加锁；拆包部分解押时申请区间可能是质押子票的真子集，
            // 先按包含关系精确定位子票主键再加锁，避免回退锁到未质押的剩余子票。
            bill = lockContainingOrMatchingBill(request);
            pledge = resolveActivePledgeForUpdate(request);
            if (pledge != null
                && pledge.getBillId() != null
                && (bill == null || !pledge.getBillId().equals(bill.getId()))) {
                bill = orchestrationService.lockBillByIdOrPackage(
                    pledge.getBillId(),
                    request.getPackageNo()
                );
            }
            originalReceiver = firstNonBlank(
                pledge == null ? null : pledge.getPledgorChannelCode(),
                bill == null ? null : bill.getCurrentHolderChannelCode(),
                originalReceiver
            );
            validationService.validateBillIdentity(request, bill);
            if (request.getBusinessDate() == null) {
                throw new BusinessValidationException("BUSINESS_DATE_MISSING", "缺少业务申请日期");
            }
            validate(request, bill, pledge);
        } catch (BusinessValidationException exception) {
            orchestrationService.generateFailureConfirmation(
                source,
                request,
                originalReceiver,
                exception.getCode() + ": " + exception.getMessage()
            );
            return "rejected: " + exception.getMessage();
        }
        originalReceiver = pledge.getPledgorChannelCode();
        boolean sameParticipant = applicantChannel.equals(originalReceiver);
        BusinessCaseRecord businessCase = orchestrationService.openCase(
            source,
            "PLEDGE_RELEASE",
            "PLEDGE_RELEASE:" + request.getPackageNo() + ":" + request.getMessageId(),
            originalReceiver
        );
        PledgeReleaseRecord release = createRecord(source, request, bill, pledge, businessCase);
        String originalBillStatus = bill.getBillStatus();
        String originalCirculationFlag = bill.getCirculationFlag();
        bill.setPreviousCirculationFlag(originalCirculationFlag);

        orchestrationService.transitionBill(
            source,
            bill,
            businessCase,
            originalBillStatus,
            "处理中",
            bill.getTransferabilityMark(),
            bill.getCurrentHolderParticipantCode(),
            bill.getCurrentHolderParticipantIdentifier(),
            bill.getCurrentHolderChannelCode(),
            "PLEDGE_RELEASE_APPLIED",
            "exchange-simulator"
        );
        orchestrationService.generateReceiptConfirmation(
            source,
            request,
            originalReceiver,
            "质押解除申请已受理"
        );
        orchestrationService.generateForwardAndDetail(
            source,
            request,
            bill,
            businessCase,
            originalReceiver,
            sameParticipant
        );

        ApprovalDecision decision = approvalPolicyService.plan(
            source,
            request,
            "PLEDGE_RELEASE",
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
                "PLEDGE_RELEASE_APPLIED",
                properties.getSuccessCode()
            );
            return sameParticipant
                ? "same participant: pledge release waiting for manual signature"
                : "approval waiting: " + decision.getReason();
        }

        boolean accepted = decision.isAccepted();
        ApprovalOrchestrationService.VirtualApprovalResult response =
            orchestrationService.generateVirtualApproval(
                source,
                request,
                businessCase,
                pledge.getPledgorChannelCode(),
                pledge.getPledgorParticipantIdentifier(),
                "PLEDGE_RELEASE_ACCEPT",
                "PLEDGE_RELEASE:" + request.getMessageId(),
                accepted,
                "质押解除申请签收成功",
                "模拟出质人拒绝质押解除"
            );
        if (accepted) {
            BigDecimal released = safeAmount(pledge.getReleasedAmount())
                .add(request.getPackageAmount());
            boolean fullyReleased = released.compareTo(pledge.getPledgeAmount()) == 0;
            BillRecord releasedBill = bill;
            boolean matured = "已到期".equals(originalBillStatus)
                || !request.getBusinessDate().isBefore(bill.getDueDate());
            String finalFlag;
            if (!fullyReleased) {
                releasedBill = billSplitService.splitForBusiness(
                    bill,
                    request.getSubrange(),
                    request.getPackageAmount(),
                    businessCase.getId()
                );
                finalFlag = matured
                    ? "托收在途"
                    : ("EM01".equals(bill.getTransferabilityMark()) ? "不可转让" : "可流通");
            } else if (!matured) {
                finalFlag = pledge.getOriginalCirculationFlag();
            } else {
                finalFlag = "托收在途";
            }
            orchestrationService.transitionBill(
                source,
                releasedBill,
                businessCase,
                originalBillStatus,
                finalFlag,
                releasedBill.getTransferabilityMark(),
                releasedBill.getCurrentHolderParticipantCode(),
                releasedBill.getCurrentHolderParticipantIdentifier(),
                releasedBill.getCurrentHolderChannelCode(),
                "PLEDGE_RELEASE_ACCEPTED",
                "virtual-participant-b"
            );
            if (!fullyReleased) {
                // 部分解除后原质押记录保留为高序号剩余区间，必须恢复为继续质押，
                // 不能停留在受理阶段的“处理中”。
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
                    "PLEDGE_RELEASE_REMAINDER",
                    "virtual-participant-b"
                );
            }
            approvalMapper.updatePledgeAfterRelease(
                pledge.getId(),
                released,
                fullyReleased ? "RELEASED" : "ACTIVE",
                response.getVirtualResponse().getId()
            );
            if (!fullyReleased && bill.getRangeStartNo() != null && bill.getRangeEndNo() != null) {
                approvalMapper.updatePledgeSubrange(
                    pledge.getId(),
                    String.format("%012d,%012d", bill.getRangeStartNo(), bill.getRangeEndNo())
                );
            }
            approvalMapper.updatePledgeReleaseStatus(
                release.getId(),
                "ACCEPTED",
                response.getVirtualResponse().getId()
            );
            orchestrationService.updateBusinessCase(
                businessCase,
                "COMPLETED",
                "PLEDGE_RELEASE_ACCEPTED"
            );
            orchestrationService.markProcessed(
                source,
                "COMPLETED",
                "PLEDGE_RELEASE_ACCEPTED",
                properties.getSuccessCode()
            );
            return fullyReleased
                ? "pledge released by virtual pledgor"
                : "partial pledge released by virtual pledgor";
        }

        restoreAfterRejection(
            source,
            bill,
            businessCase,
            originalBillStatus,
            originalCirculationFlag
        );
        approvalMapper.updatePledgeReleaseStatus(
            release.getId(),
            "REJECTED",
            response.getVirtualResponse().getId()
        );
        orchestrationService.updateBusinessCase(
            businessCase,
            "REJECTED",
            "PLEDGE_RELEASE_REJECTED"
        );
        orchestrationService.markProcessed(
            source,
            "COMPLETED",
            "PLEDGE_RELEASE_REJECTED",
            properties.getRejectCode()
        );
        return "rejected by virtual pledgor";
    }

    /**
     * 校验`validate`涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。
     *
     * <p>实现要点：检查关键分支；约束不满足时直接抛出带错误码的异常；按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param bill 票据对象，类型为 `BillRecord`，作为“validate”处理的输入。
     * @param pledge 质押对象，类型为 `PledgeRecord`，作为“validate”处理的输入。
     */
    /**
     * 按包号和本次申请区间/质权人从活跃质押列表中精确锁定对应质押记录，支持拆包多笔质押。
     *
     * @param request 质押解除请求。
     * @return 匹配的活跃质押记录；未命中时回退最近一条活跃质押以便校验返回明确错误码。
     */
    /**
     * 先按子票包含关系精确定位并锁定目标票据行，兼顾拆包部分解押与 `sim_bill -> sim_pledge` 统一锁序。
     *
     * @param request 质押解除请求。
     *
     * @return 锁定后的票据记录。
     */
    private BillRecord lockContainingOrMatchingBill(ParsedXmlMessage request) {
        java.util.List<BillRecord> candidates =
            businessMapper.findBillsByPackageNo(request.getPackageNo());
        if (candidates != null && !candidates.isEmpty()) {
            for (BillRecord candidate : candidates) {
                String candidateRange = candidate.getRangeStartNo() == null
                    || candidate.getRangeEndNo() == null
                    ? "0"
                    : candidate.getRangeStartNo() + "," + candidate.getRangeEndNo();
                if ("已质押".equals(candidate.getCirculationFlag())
                    && (("0".equals(request.getSubrange()) && "0".equals(candidateRange))
                        || contains(candidateRange, request.getSubrange()))) {
                    return orchestrationService.lockBillByIdOrPackage(
                        candidate.getId(),
                        request.getPackageNo()
                    );
                }
            }
        }
        return orchestrationService.lockBillByPackageAndSubrange(
            request.getPackageNo(),
            request.getSubrange()
        );
    }

    private PledgeRecord resolveActivePledgeForUpdate(ParsedXmlMessage request) {
        java.util.List<PledgeRecord> active =
            approvalMapper.findActivePledgesForUpdate(request.getPackageNo());
        if (active == null || active.isEmpty()) {
            return null;
        }
        for (PledgeRecord candidate : active) {
            boolean subrangeMatches = ("0".equals(request.getSubrange()) && "0".equals(candidate.getSubrange()))
                || contains(candidate.getSubrange(), request.getSubrange());
            boolean pledgeeMatches = request.getPledgeeChannelCode() == null
                || (request.getPledgeeChannelCode().equals(candidate.getPledgeeChannelCode())
                    && (request.getPledgeeParticipantIdentifier() == null
                        || request.getPledgeeParticipantIdentifier()
                            .equals(candidate.getPledgeeParticipantIdentifier())));
            if (subrangeMatches && pledgeeMatches) {
                return candidate;
            }
        }
        for (PledgeRecord candidate : active) {
            if (("0".equals(request.getSubrange()) && "0".equals(candidate.getSubrange()))
                || contains(candidate.getSubrange(), request.getSubrange())) {
                return candidate;
            }
        }
        return active.get(0);
    }

    private void validate(
        ParsedXmlMessage request,
        BillRecord bill,
        PledgeRecord pledge
    ) {
        validationService.validateCurrentBusinessDate(request);
        if (!"BC12".equals(request.getBusinessCategory())) {
            throw new BusinessValidationException(
                "BUSINESS_CATEGORY_INVALID",
                "业务种类不是质押解除申请"
            );
        }
        if ("已收票".equals(bill.getBillStatus())) {
            if (!"已质押".equals(bill.getCirculationFlag())) {
                throw new BusinessValidationException(
                    "CIRCULATION_FLAG_INVALID",
                    "当前票据未处于已质押状态"
                );
            }
        } else if ("已到期".equals(bill.getBillStatus())) {
            // 附录6第48行：已到期票据质押解除允许托收在途（已拒付）及未拒付前的已质押状态。
            if (!"已质押".equals(bill.getCirculationFlag())
                && !"托收在途".equals(bill.getCirculationFlag())) {
                throw new BusinessValidationException(
                    "CIRCULATION_FLAG_INVALID",
                    "已到期票据质押解除要求流通标志为托收在途或已质押"
                );
            }
        } else {
            throw new BusinessValidationException(
                "BILL_STATUS_INVALID",
                "当前票据状态不允许质押解除：" + bill.getBillStatus()
            );
        }
        if (pledge == null) {
            throw new BusinessValidationException("PLEDGE_NOT_FOUND", "未找到有效质押关系");
        }
        if (request.getPledgeeChannelCode() == null
            || request.getPledgeeParticipantIdentifier() == null) {
            throw new BusinessValidationException("PLEDGEE_MISSING", "缺少质押解除申请人信息");
        }
        if (!pledge.getPledgeeChannelCode().equals(request.getPledgeeChannelCode())
            || !pledge.getPledgeeParticipantIdentifier()
            .equals(request.getPledgeeParticipantIdentifier())) {
            throw new BusinessValidationException(
                "PLEDGEE_MISMATCH",
                "质押解除申请人必须为原质权人"
            );
        }
        if (request.getPackageAmount() == null || request.getPackageAmount().signum() <= 0) {
            throw new BusinessValidationException("AMOUNT_INVALID", "质押解除金额必须大于零");
        }
        BigDecimal remaining = pledge.getPledgeAmount()
            .subtract(safeAmount(pledge.getReleasedAmount()));
        if (request.getPackageAmount().compareTo(remaining) > 0) {
            throw new BusinessValidationException(
                "RELEASE_AMOUNT_EXCEEDED",
                "质押解除金额超过待解除金额"
            );
        }
        BigDecimal standard = request.getStandardAmount() == null
            ? pledge.getStandardAmount()
            : request.getStandardAmount();
        if (request.getStandardAmount() != null
            && bill.getStandardAmount() != null
            && request.getStandardAmount().compareTo(bill.getStandardAmount()) != 0) {
            throw new BusinessValidationException(
                "STANDARD_AMOUNT_MISMATCH",
                "质押解除标准金额必须与票据主档标准金额一致"
            );
        }
        if (standard != null
            && standard.signum() > 0
            && request.getPackageAmount().remainder(standard).signum() != 0) {
            throw new BusinessValidationException(
                "AMOUNT_NOT_STANDARD_MULTIPLE",
                "质押解除金额必须为标准金额整数倍"
            );
        }
        boolean partialRelease = request.getPackageAmount().compareTo(remaining) < 0;
        if (partialRelease
            && (bill.getSplitFlag() == null || bill.getSplitFlag() != 1
                || bill.getRangeStartNo() == null || bill.getRangeEndNo() == null)) {
            throw new BusinessValidationException(
                "BILL_NOT_SPLITTABLE",
                "不可分包票据不支持部分质押解除"
            );
        }
        boolean wholePackageRelease = "0".equals(request.getSubrange())
            && "0".equals(pledge.getSubrange());
        if (!wholePackageRelease) {
            if ("0".equals(request.getSubrange())) {
                throw new BusinessValidationException(
                    "SUBRANGE_INVALID",
                    "可分包票据质押解除不得使用整包标识 0"
                );
            }
            if (!contains(pledge.getSubrange(), request.getSubrange())) {
                throw new BusinessValidationException(
                    "SUBRANGE_OUT_OF_PLEDGE",
                    "质押解除子票区间超出原质押区间"
                );
            }
            validationService.validateSubrangeStartsAtHolding(request, bill);
            long[] parts = validationService.parseSubrange(request.getSubrange());
            long expectedCount = request.getPackageAmount().divide(standard).longValue();
            if (parts[1] - parts[0] + 1 != expectedCount) {
                throw new BusinessValidationException(
                    "SUBRANGE_AMOUNT_MISMATCH",
                    "质押解除子票张数与金额不匹配"
                );
            }
        }
    }

    /**
     * 生成记录所需的业务对象、XML 片段或执行结果。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值；把新建记录写入数据库并保留业务关联。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param bill 当前质押票据主档，用于保存解质押申请前的流通标志。
     * @param pledge 质押对象，类型为 `PledgeRecord`，作为“createRecord”处理的输入。
     * @param businessCase 业务案例对象，类型为 `BusinessCaseRecord`，作为“createRecord”处理的输入。
     *
     * @return 返回读取、创建或更新后的 `PledgeReleaseRecord` 记录。
     */
    private PledgeReleaseRecord createRecord(
        MessageRecord source,
        ParsedXmlMessage request,
        BillRecord bill,
        PledgeRecord pledge,
        BusinessCaseRecord businessCase
    ) {
        PledgeReleaseRecord record = new PledgeReleaseRecord();
        record.setBusinessCaseId(businessCase.getId());
        record.setApplicationMessageInstanceId(source.getId());
        record.setPledgeId(pledge.getId());
        record.setPackageNo(request.getPackageNo());
        record.setSubrange(request.getSubrange());
        record.setReleaseAmount(request.getPackageAmount());
        record.setApplicantChannelCode(request.getPledgeeChannelCode());
        record.setApplicantParticipantCode(
            orchestrationService.participantCode(request.getPledgeeChannelCode())
        );
        record.setApplicantParticipantIdentifier(request.getPledgeeParticipantIdentifier());
        record.setOriginalCirculationFlag(bill.getCirculationFlag());
        record.setReleaseStatus("APPLIED");
        approvalMapper.insertPledgeRelease(record);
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
            "PLEDGE_RELEASE_REJECTED",
            "virtual-participant-b"
        );
    }

    /**
     * 确定`Amount`的规范值，处理空值、优先级或匹配关系。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * @param amount 需要按金融精度处理的金额。
     *
     * @return 返回按金融精度计算的金额。
     */
    private BigDecimal safeAmount(BigDecimal amount) {
        return amount == null ? BigDecimal.ZERO : amount;
    }

    /**
     * 判断`contains`条件并返回布尔结论，不修改任何业务状态。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * @param outerSubrange outersubrange字符串值，具体格式由对应协议字段约束。
     * @param innerSubrange innersubrange字符串值，具体格式由对应协议字段约束。
     *
     * @return 条件成立或目标命中时返回 `true`，否则返回 `false`。
     */
    private boolean contains(String outerSubrange, String innerSubrange) {
        long[] outer = validationService.parseSubrange(outerSubrange);
        long[] inner = validationService.parseSubrange(innerSubrange);
        return inner[0] >= outer[0] && inner[1] <= outer[1];
    }

    /**
     * 按顺序返回第一个非空白渠道代码，避免前置校验失败时回退到硬编码的机构 A 渠道。
     *
     * <p>实现要点：逐个去除前后空白后返回首个非空字符串；全部为空时返回 null。
     *
     * @param candidates 候选渠道代码列表。
     *
     * @return 首个非空白渠道代码；无有效值时返回 null。
     */
    private String firstNonBlank(String... candidates) {
        if (candidates == null) {
            return null;
        }
        for (String candidate : candidates) {
            if (candidate != null && !candidate.trim().isEmpty()) {
                return candidate.trim();
            }
        }
        return null;
    }
}
