package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BusinessCaseRecord;
import com.finance.billsim.domain.DiscountRecord;
import com.finance.billsim.domain.DiscountRedemptionRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.DiscountMapper;
import com.finance.billsim.protocol.ParsedXmlMessage;
import java.math.BigDecimal;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 回购式贴现赎回申请及签收处理。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `businessMapper`、`discountMapper`、`validationService`、`orchestrationService`、`approvalPolicyService`、`properties`、`validate`、`validatePricing`；主要入口包括 `DiscountRedemptionService`、`supports`、`handle`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class DiscountRedemptionService implements MessageHandler {
    private final BusinessMapper businessMapper;
    private final DiscountMapper discountMapper;
    private final ApprovalValidationService validationService;
    private final ApprovalOrchestrationService orchestrationService;
    private final ApprovalPolicyService approvalPolicyService;
    private final DiscountSettlementService discountSettlementService;
    private final SimulatorProperties properties;
    private final BusinessDateProvider businessDateProvider;

    /**
     * 构造 `DiscountRedemptionService` 并保存运行期协作者。
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param businessMapper 业务持久化接口，用于读取或写入相关表。
     * @param discountMapper 贴现持久化接口，用于读取或写入相关表。
     * @param validationService validation业务组件，用于完成对应的校验、编排或持久化。
     * @param orchestrationService orchestration业务组件，用于完成对应的校验、编排或持久化。
     * @param approvalPolicyService 审批policy业务组件，用于完成对应的校验、编排或持久化。
     * @param discountSettlementService 贴现与回购赎回清算结果生成服务。
     * @param properties properties对象，类型为 `SimulatorProperties`，作为“DiscountRedemptionService”处理的输入。
     * @param businessDateProvider 票交所业务日期提供者。
     */
    public DiscountRedemptionService(
        BusinessMapper businessMapper,
        DiscountMapper discountMapper,
        ApprovalValidationService validationService,
        ApprovalOrchestrationService orchestrationService,
        ApprovalPolicyService approvalPolicyService,
        DiscountSettlementService discountSettlementService,
        SimulatorProperties properties,
        BusinessDateProvider businessDateProvider
    ) {
        this.businessMapper = businessMapper;
        this.discountMapper = discountMapper;
        this.validationService = validationService;
        this.orchestrationService = orchestrationService;
        this.approvalPolicyService = approvalPolicyService;
        this.discountSettlementService = discountSettlementService;
        this.properties = properties;
        this.businessDateProvider = businessDateProvider;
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
        return "NES.008.001".equals(messageCode);
    }

    /**
     * 处理贴现赎回报文：完成处理器特有的业务校验、状态/关系持久化，并协调确认、转发、详情或最终应答；公共协议边界已由入站入口完成。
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
        String applicantChannel = request.getDiscountInvestorChannelCode();
        try {
            // 统一按 sim_bill -> sim_discount 顺序加锁，避免与签收/到期批处理产生 AB-BA 死锁。
            BillRecord bill = orchestrationService.lockBillByPackageAndSubrange(
                request.getPackageNo(),
                request.getSubrange()
            );
            DiscountRecord discount = resolveActiveRepoDiscountForUpdate(request);
            if (discount != null
                && discount.getBillId() != null
                && (bill == null || !discount.getBillId().equals(bill.getId()))) {
                bill = orchestrationService.lockBillByIdOrPackage(
                    discount.getBillId(),
                    request.getPackageNo()
                );
            }
            validationService.validateBillIdentity(request, bill);
            validate(request, bill, discount);
            String originalReceiver = discount.getApplicantChannelCode();
            boolean sameParticipant = applicantChannel.equals(originalReceiver);
            BusinessCaseRecord businessCase = orchestrationService.openCase(
                source,
                "DISCOUNT_REDEMPTION",
                "DISCOUNT_REDEMPTION:" + request.getPackageNo() + ":" + request.getMessageId(),
                originalReceiver
            );
            DiscountRedemptionRecord redemption =
                createRecord(source, request, discount, businessCase);

            String originalBillStatus = bill.getBillStatus();
            String originalCirculationFlag = bill.getCirculationFlag();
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
                "DISCOUNT_REDEMPTION_APPLIED",
                "exchange-simulator"
            );
            orchestrationService.generateReceiptConfirmation(
                source,
                request,
                originalReceiver,
                "回购式贴现赎回申请已受理"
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
                "DISCOUNT_REDEMPTION",
                businessCase,
                originalReceiver,
                sameParticipant
            );
            if (!decision.isImmediate()) {
                orchestrationService.updateBusinessCase(
                    businessCase,
                    "ACCEPTANCE_PENDING",
                    "WAIT_DISCOUNT_REDEMPTION_ACCEPTANCE"
                );
                orchestrationService.markProcessed(
                    source,
                    "APPLICATION_ACCEPTED",
                    "DISCOUNT_REDEMPTION_APPLIED",
                    properties.getSuccessCode()
                );
                return "discount redemption waiting: " + decision.getReason();
            }

            ApprovalOrchestrationService.VirtualApprovalResult response =
                orchestrationService.generateVirtualApproval(
                    source,
                    request,
                    businessCase,
                    originalReceiver,
                    discount.getApplicantParticipantIdentifier(),
                    "DISCOUNT_REDEMPTION_ACCEPT",
                    "DISCOUNT_REDEMPTION:" + request.getMessageId(),
                    decision.isAccepted(),
                    "回购式贴现赎回签收成功",
                    "模拟原贴现申请人拒绝回购赎回"
                );
            if (decision.isAccepted()) {
                orchestrationService.transitionBill(
                    source,
                    bill,
                    businessCase,
                    "已收票",
                    discount.getOriginalCirculationFlag(),
                    bill.getTransferabilityMark(),
                    discount.getOriginalHolderParticipantCode(),
                    discount.getOriginalHolderParticipantIdentifier(),
                    discount.getOriginalHolderChannelCode(),
                    "DISCOUNT_REDEMPTION_ACCEPTED",
                    "virtual-discount-applicant"
                );
                discountMapper.markDiscountRedeemed(
                    discount.getId(),
                    response.getVirtualResponse().getId()
                );
                discountMapper.updateRedemptionStatus(
                    redemption.getId(),
                    "ACCEPTED",
                    response.getVirtualResponse().getId()
                );
                discountSettlementService.generateSuccessfulRedemptionSettlement(
                    source,
                    response.getFinalResponse(),
                    businessCase,
                    discount,
                    redemption,
                    7
                );
                orchestrationService.updateBusinessCase(
                    businessCase,
                    "COMPLETED",
                    "DISCOUNT_REDEMPTION_ACCEPTED"
                );
                orchestrationService.markProcessed(
                    source,
                    "COMPLETED",
                    "DISCOUNT_REDEMPTION_ACCEPTED",
                    properties.getSuccessCode()
                );
                return "repo discount redeemed";
            }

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
                "DISCOUNT_REDEMPTION_REJECTED",
                "virtual-discount-applicant"
            );
            discountMapper.updateRedemptionStatus(
                redemption.getId(),
                "REJECTED",
                response.getVirtualResponse().getId()
            );
            orchestrationService.updateBusinessCase(
                businessCase,
                "REJECTED",
                "DISCOUNT_REDEMPTION_REJECTED"
            );
            orchestrationService.markProcessed(
                source,
                "COMPLETED",
                "DISCOUNT_REDEMPTION_REJECTED",
                properties.getRejectCode()
            );
            return "rejected by original discount applicant";
        } catch (BusinessValidationException exception) {
            orchestrationService.generateFailureConfirmation(
                source,
                request,
                applicantChannel == null
                    ? properties.getParticipantA().getChannelCode()
                    : applicantChannel,
                exception.getCode() + ": " + exception.getMessage()
            );
            return "rejected: " + exception.getMessage();
        }
    }

    /**
     * 校验`validate`涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。
     *
     * <p>实现要点：先校验输入、业务主体、票据状态或权限，失败时停止处理。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param bill 票据对象，类型为 `BillRecord`，作为“validate”处理的输入。
     * @param discount 贴现对象，类型为 `DiscountRecord`，作为“validate”处理的输入。
     */
    /**
     * 按票据包号与赎回子票区间精确锁定对应活跃回购贴现记录，支持拆包多笔回购。
     *
     * @param request 赎回申请。
     * @return 匹配的回购贴现记录；不存在时返回 null。
     */
    private DiscountRecord resolveActiveRepoDiscountForUpdate(ParsedXmlMessage request) {
        java.util.List<DiscountRecord> active =
            discountMapper.findActiveRepoDiscountsForUpdate(request.getPackageNo());
        if (active == null || active.isEmpty()) {
            return null;
        }
        String targetSubrange = request.getSubrange();
        for (DiscountRecord candidate : active) {
            if (targetSubrange != null && targetSubrange.equals(candidate.getSubrange())) {
                return candidate;
            }
        }
        return active.get(0);
    }

    private void validate(
        ParsedXmlMessage request,
        BillRecord bill,
        DiscountRecord discount
    ) {
        if (!"BC10".equals(request.getBusinessCategory())) {
            throw new BusinessValidationException(
                "BUSINESS_CATEGORY_INVALID",
                "业务种类必须为 BC10 回购式贴现赎回"
            );
        }
        if (discount == null) {
            throw new BusinessValidationException("REPO_DISCOUNT_NOT_FOUND", "未找到有效回购式贴现");
        }
        if (!"已收票".equals(bill.getBillStatus())
            || !"待赎回".equals(bill.getCirculationFlag())) {
            throw new BusinessValidationException(
                "DISCOUNT_REDEMPTION_STATE_INVALID",
                "当前票据不处于待赎回状态"
            );
        }
        if (Integer.valueOf(1).equals(bill.getFrozenFlag())
            || Integer.valueOf(1).equals(bill.getStopPaymentFlag())
            || (bill.getRiskStatus() != null && !"RS00".equals(bill.getRiskStatus()))) {
            throw new BusinessValidationException(
                "BILL_RESTRICTED",
                "冻结、止付或风险票据不允许办理回购式贴现赎回"
            );
        }
        if (request.getDiscountInvestorChannelCode() == null
            || !discount.getInvestorChannelCode().equals(request.getDiscountInvestorChannelCode())
            || !discount.getInvestorParticipantIdentifier()
            .equals(request.getDiscountInvestorParticipantIdentifier())) {
            throw new BusinessValidationException(
                "REDEMPTION_APPLICANT_INVALID",
                "回购赎回申请人必须为原贴入人"
            );
        }
        if (request.getBusinessDate() == null) {
            throw new BusinessValidationException("BUSINESS_DATE_MISSING", "缺少业务申请日期");
        }
        // 《上海票据交易所业务指南》回购式贴现赎回规则：申请日期、结算日期必须为业务当前日期。
        if (!businessDateProvider.currentDate().equals(request.getBusinessDate())) {
            throw new BusinessValidationException(
                "BUSINESS_DATE_INVALID",
                "回购赎回申请日期必须为当前票交所业务日期 "
                    + businessDateProvider.currentDate()
            );
        }
        if (!businessDateProvider.currentDate().equals(request.getSettlementDate())) {
            throw new BusinessValidationException(
                "SETTLEMENT_DATE_INVALID",
                "回购赎回结算日期必须为当前票交所业务日期 "
                    + businessDateProvider.currentDate()
            );
        }
        if (request.getBusinessDate().isBefore(discount.getRedemptionOpenDate())
            || request.getBusinessDate().isAfter(discount.getRedemptionDueDate())) {
            throw new BusinessValidationException(
                "REDEMPTION_WINDOW_INVALID",
                "当前业务日期不在回购赎回开放期内"
            );
        }
        if (!"EM00".equals(request.getTransferabilityMark())) {
            throw new BusinessValidationException(
                "REDEMPTION_TRANSFERABILITY_INVALID",
                "回购赎回不得转让标记必须为可再转让"
            );
        }
        if (request.getPackageAmount().compareTo(discount.getDiscountAmount()) != 0
            || !sameSubrange(request.getSubrange(), discount.getSubrange())) {
            throw new BusinessValidationException(
                "REDEMPTION_AMOUNT_MISMATCH",
                "赎回金额或子票区间与原回购式贴现不一致"
            );
        }
        validatePricing(
            request.getRedemptionRate(),
            request.getRedemptionInterest(),
            request.getSettlementAmount(),
            request.getPackageAmount()
        );
    }

    /**
     * 校验`Pricing`涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。
     *
     * <p>实现要点：检查关键分支；约束不满足时直接抛出带错误码的异常。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param rate rate金额或比例，必须使用金融精度。
     * @param interest 利息金额或比例，必须使用金融精度。
     * @param settlementAmount 结算金额，必须保持金融精度。
     * @param amount 需要按金融精度处理的金额。
     */
    private void validatePricing(
        BigDecimal rate,
        BigDecimal interest,
        BigDecimal settlementAmount,
        BigDecimal amount
    ) {
        if (rate == null || rate.signum() < 0 || rate.compareTo(BigDecimal.ONE) >= 0) {
            throw new BusinessValidationException("RATE_INVALID", "赎回利率必须满足 0 <= 利率 < 1");
        }
        if (interest == null || interest.signum() < 0 || interest.compareTo(amount) > 0) {
            throw new BusinessValidationException("INTEREST_INVALID", "赎回利息超出票据金额");
        }
        if (settlementAmount == null
            || settlementAmount.signum() <= 0
            || settlementAmount.compareTo(amount) > 0) {
            throw new BusinessValidationException(
                "SETTLEMENT_AMOUNT_INVALID",
                "赎回实付金额必须在票据金额范围内且大于零"
            );
        }
        // 与贴现一致：票交所不校验赎回利率、赎回利息、赎回实付金额之间的
        // 计算等式，只校验各字段的范围。
    }

    /**
     * 生成记录所需的业务对象、XML 片段或执行结果。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值；把新建记录写入数据库并保留业务关联。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param discount 贴现对象，类型为 `DiscountRecord`，作为“createRecord”处理的输入。
     * @param businessCase 业务案例对象，类型为 `BusinessCaseRecord`，作为“createRecord”处理的输入。
     *
     * @return 返回读取、创建或更新后的 `DiscountRedemptionRecord` 记录。
     */
    private DiscountRedemptionRecord createRecord(
        MessageRecord source,
        ParsedXmlMessage request,
        DiscountRecord discount,
        BusinessCaseRecord businessCase
    ) {
        DiscountRedemptionRecord record = new DiscountRedemptionRecord();
        record.setBusinessCaseId(businessCase.getId());
        record.setApplicationMessageInstanceId(source.getId());
        record.setDiscountId(discount.getId());
        record.setPackageNo(discount.getPackageNo());
        record.setSubrange(request.getSubrange());
        record.setRedemptionAmount(request.getPackageAmount());
        record.setRedemptionRate(request.getRedemptionRate());
        record.setRedemptionInterest(request.getRedemptionInterest());
        record.setSettlementMode(request.getSettlementMode());
        record.setClearingType(request.getClearingType());
        record.setSettlementDate(request.getSettlementDate());
        record.setSettlementAmount(request.getSettlementAmount());
        record.setApplicantChannelCode(request.getDiscountInvestorChannelCode());
        record.setApplicantParticipantCode(
            orchestrationService.participantCode(request.getDiscountInvestorChannelCode())
        );
        record.setApplicantParticipantIdentifier(
            request.getDiscountInvestorParticipantIdentifier()
        );
        record.setRedemptionStatus("APPLIED");
        discountMapper.insertRedemption(record);
        return record;
    }

    /**
     * 把输入转换或比较为`Subrange`所需的规范形式，不产生额外业务写入。
     *
     * <p>实现要点：对输入做纯转换、比较或空值保护，不访问数据库，也不改变业务状态。
     *
     * @param left left字符串值，具体格式由对应协议字段约束。
     * @param right right字符串值，具体格式由对应协议字段约束。
     *
     * @return 条件成立或目标命中时返回 `true`，否则返回 `false`。
     */
    private boolean sameSubrange(String left, String right) {
        return left == null ? right == null : left.equals(right);
    }
}
