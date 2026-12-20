package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BusinessCaseRecord;
import com.finance.billsim.domain.DiscountRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.DiscountMapper;
import com.finance.billsim.protocol.ParsedXmlMessage;
import java.math.BigDecimal;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 买断式和回购式贴现申请处理。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `businessMapper`、`discountMapper`、`validationService`、`orchestrationService`、`approvalPolicyService`、`settlementService`、`properties`、`validate`；主要入口包括 `DiscountService`、`supports`、`handle`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class DiscountService implements MessageHandler {
    private final BusinessMapper businessMapper;
    private final DiscountMapper discountMapper;
    private final ApprovalValidationService validationService;
    private final BusinessEntityEligibilityService eligibilityService;
    private final ApprovalOrchestrationService orchestrationService;
    private final ApprovalPolicyService approvalPolicyService;
    private final BillSplitService billSplitService;
    private final DiscountSettlementService settlementService;
    private final SimulatorProperties properties;
    private final BusinessDateProvider businessDateProvider;

    /**
     * 构造 `DiscountService` 并保存运行期协作者。注入内容包括：业务持久化接口，用于读取或写入相关表、贴现持久化接口，用于读取或写入相关表、validation业务组件，用于完成对应的校验、编排或持久化、orchestration业务组件，用于完成对应的校验、编排或持久化、审批policy业务组件，用于完成对应的校验、编排或持久化、结算业务组件，用于完成对应的校验、编排或持久化、properties对象，类型为 `SimulatorProperties`，作为“DiscountService”处理的输入
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param businessMapper 业务持久化接口，用于读取或写入相关表。
     * @param discountMapper 贴现持久化接口，用于读取或写入相关表。
     * @param validationService validation业务组件，用于完成对应的校验、编排或持久化。
     * @param orchestrationService orchestration业务组件，用于完成对应的校验、编排或持久化。
     * @param approvalPolicyService 审批policy业务组件，用于完成对应的校验、编排或持久化。
     * @param billSplitService 票据拆包服务，用于部分贴现拆出低序号业务包。
     * @param settlementService 结算业务组件，用于完成对应的校验、编排或持久化。
     * @param properties properties对象，类型为 `SimulatorProperties`，作为“DiscountService”处理的输入。
     * @param businessDateProvider 票交所业务日期提供者。
     */
    public DiscountService(
        BusinessMapper businessMapper,
        DiscountMapper discountMapper,
        ApprovalValidationService validationService,
        BusinessEntityEligibilityService eligibilityService,
        ApprovalOrchestrationService orchestrationService,
        ApprovalPolicyService approvalPolicyService,
        BillSplitService billSplitService,
        DiscountSettlementService settlementService,
        SimulatorProperties properties,
        BusinessDateProvider businessDateProvider
    ) {
        this.businessMapper = businessMapper;
        this.discountMapper = discountMapper;
        this.validationService = validationService;
        this.eligibilityService = eligibilityService;
        this.orchestrationService = orchestrationService;
        this.approvalPolicyService = approvalPolicyService;
        this.billSplitService = billSplitService;
        this.settlementService = settlementService;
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
        return "NES.007.001".equals(messageCode);
    }

    /**
     * 处理贴现申请报文：完成处理器特有的业务校验、状态/关系持久化，并协调确认、转发、详情或最终应答；公共协议边界已由入站入口完成。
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
        String investorChannel = request.getDiscountInvestorChannelCode();
        try {
            BillRecord bill = businessMapper.findBillForUpdateByHolder(
                request.getPackageNo(),
                request.getDiscountApplicantChannelCode(),
                request.getDiscountApplicantParticipantIdentifier(),
                rangeStart(request.getSubrange())
            );
            validate(request, bill);
            String applicantChannel = orchestrationService.applicantChannel(
                source,
                request.getDiscountApplicantChannelCode()
            );
            boolean sameParticipant = applicantChannel.equals(investorChannel);
            BusinessCaseRecord businessCase = orchestrationService.openCase(
                source,
                "DISCOUNT",
                "DISCOUNT:" + request.getPackageNo() + ":" + request.getMessageId(),
                investorChannel
            );
            orchestrationService.generateReceiptConfirmation(
                source,
                request,
                investorChannel,
                "贴现申请已受理"
            );
            BillRecord businessBill = billSplitService.splitForBusiness(
                bill,
                request.getSubrange(),
                request.getPackageAmount(),
                businessCase.getId()
            );
            DiscountRecord discount = createRecord(
                source,
                request,
                businessBill,
                businessCase
            );

            String originalBillStatus = businessBill.getBillStatus();
            String originalCirculationFlag = businessBill.getCirculationFlag();
            String originalHolderCode = businessBill.getCurrentHolderParticipantCode();
            String originalHolderId =
                businessBill.getCurrentHolderParticipantIdentifier();
            String originalHolderChannel = businessBill.getCurrentHolderChannelCode();
            orchestrationService.transitionBill(
                source,
                businessBill,
                businessCase,
                originalBillStatus,
                "处理中",
                businessBill.getTransferabilityMark(),
                originalHolderCode,
                originalHolderId,
                originalHolderChannel,
                "DISCOUNT_APPLIED",
                "exchange-simulator"
            );
            orchestrationService.generateForwardAndDetail(
                source,
                request,
                businessBill,
                businessCase,
                investorChannel,
                sameParticipant
            );

            ApprovalDecision decision = approvalPolicyService.plan(
                source,
                request,
                "DISCOUNT",
                businessCase,
                investorChannel,
                sameParticipant
            );
            if (!decision.isImmediate()) {
                orchestrationService.updateBusinessCase(
                    businessCase,
                    "ACCEPTANCE_PENDING",
                    "WAIT_DISCOUNT_ACCEPTANCE"
                );
                orchestrationService.markProcessed(
                    source,
                    "APPLICATION_ACCEPTED",
                    "DISCOUNT_APPLIED",
                    properties.getSuccessCode()
                );
                return "discount waiting: " + decision.getReason();
            }

            ApprovalOrchestrationService.VirtualApprovalResult response =
                orchestrationService.generateVirtualApproval(
                    source,
                    request,
                    businessCase,
                    investorChannel,
                    request.getDiscountInvestorParticipantIdentifier(),
                    "DISCOUNT_ACCEPT",
                    "DISCOUNT:" + request.getMessageId(),
                    decision.isAccepted(),
                    "贴现签收成功",
                    "模拟贴入人拒绝贴现"
                );
            if (decision.isAccepted()) {
                String finalFlag = "BC09".equals(request.getBusinessCategory())
                    ? "待赎回"
                    : ("EM01".equals(request.getTransferabilityMark())
                        ? "不可转让"
                        : "可流通");
                orchestrationService.transitionBill(
                    source,
                    businessBill,
                    businessCase,
                    "已收票",
                    finalFlag,
                    request.getTransferabilityMark(),
                    orchestrationService.participantCode(investorChannel),
                    request.getDiscountInvestorParticipantIdentifier(),
                    investorChannel,
                    "DISCOUNT_ACCEPTED",
                    "virtual-discount-investor"
                );
                discountMapper.updateDiscountStatus(
                    discount.getId(),
                    "ACTIVE",
                    response.getVirtualResponse().getId()
                );
                settlementService.generateSuccessfulSettlement(
                    source,
                    response.getFinalResponse(),
                    businessCase,
                    discount,
                    5
                );
                orchestrationService.updateBusinessCase(
                    businessCase,
                    "COMPLETED",
                    "DISCOUNT_SETTLED"
                );
                orchestrationService.markProcessed(
                    source,
                    "COMPLETED",
                    "DISCOUNT_SETTLED",
                    properties.getSuccessCode()
                );
                return "accepted and settled by discount investor";
            }

            // 按 CPES 规范：已分包票据拒签后保持已分包区间，恢复原状态与原流通标志，不做反合并。
            orchestrationService.transitionBill(
                source,
                businessBill,
                businessCase,
                originalBillStatus,
                originalCirculationFlag,
                businessBill.getTransferabilityMark(),
                originalHolderCode,
                originalHolderId,
                originalHolderChannel,
                "DISCOUNT_REJECTED",
                "virtual-discount-investor"
            );
            discountMapper.updateDiscountStatus(
                discount.getId(),
                "REJECTED",
                response.getVirtualResponse().getId()
            );
            orchestrationService.updateBusinessCase(
                businessCase,
                "REJECTED",
                "DISCOUNT_REJECTED"
            );
            orchestrationService.markProcessed(
                source,
                "COMPLETED",
                "DISCOUNT_REJECTED",
                properties.getRejectCode()
            );
            return "rejected by discount investor";
        } catch (BusinessValidationException exception) {
            orchestrationService.generateFailureConfirmation(
                source,
                request,
                orchestrationService.applicantChannel(
                    source,
                    request.getDiscountApplicantChannelCode()
                ),
                exception.getCode() + ": " + exception.getMessage()
            );
            return "rejected: " + exception.getMessage();
        }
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
        if (!"BC08".equals(request.getBusinessCategory())
            && !"BC09".equals(request.getBusinessCategory())) {
            throw new BusinessValidationException(
                "BUSINESS_CATEGORY_INVALID",
                "贴现业务种类必须为 BC08 或 BC09"
            );
        }
        // 《上海票据交易所业务指南》贴现业务规则：申请日期、结算日期必须为业务当前日期。
        if (!businessDateProvider.currentDate().equals(request.getBusinessDate())) {
            throw new BusinessValidationException(
                "BUSINESS_DATE_INVALID",
                "贴现申请日期必须为当前票交所业务日期 "
                    + businessDateProvider.currentDate()
            );
        }
        if (!businessDateProvider.currentDate().equals(request.getSettlementDate())) {
            throw new BusinessValidationException(
                "SETTLEMENT_DATE_INVALID",
                "贴现结算日期必须为当前票交所业务日期 "
                    + businessDateProvider.currentDate()
            );
        }
        if ("EM01".equals(bill.getTransferabilityMark())) {
            throw new BusinessValidationException(
                "BILL_NOT_TRANSFERABLE",
                "不得转让票据不得贴现"
            );
        }
        if (!"已收票".equals(bill.getBillStatus())
            || !"可流通".equals(bill.getCirculationFlag())) {
            throw new BusinessValidationException(
                "DISCOUNT_STATE_INVALID",
                "贴现申请前票据必须为已收票/可流通"
            );
        }
        if (!bill.getCurrentHolderChannelCode()
            .equals(request.getDiscountApplicantChannelCode())
            || !bill.getCurrentHolderParticipantIdentifier()
            .equals(request.getDiscountApplicantParticipantIdentifier())) {
            throw new BusinessValidationException(
                "DISCOUNT_APPLICANT_INVALID",
                "贴现申请人必须为票据当前持票人"
            );
        }
        if (request.getDiscountInvestorChannelCode() == null
            || request.getDiscountInvestorParticipantIdentifier() == null) {
            throw new BusinessValidationException("DISCOUNT_INVESTOR_MISSING", "贴入人信息必须完整");
        }
        if (!eligibilityService.isBankOrFinanceInstitution(
            request.getDiscountInvestorChannelCode(),
            request.getDiscountInvestorParticipantIdentifier()
        )) {
            throw new BusinessValidationException(
                "DISCOUNT_INVESTOR_TYPE_INVALID",
                "贴入人必须为银行类金融机构或财务公司"
            );
        }
        if (request.getDiscountApplicantParticipantIdentifier()
            .equals(request.getDiscountInvestorParticipantIdentifier())) {
            throw new BusinessValidationException(
                "DISCOUNT_PARTIES_INVALID",
                "贴现申请人与贴入人不能为同一主体"
            );
        }
        if ("BC09".equals(request.getBusinessCategory())
            && !"EM00".equals(request.getTransferabilityMark())) {
            throw new BusinessValidationException(
                "REPO_TRANSFERABILITY_INVALID",
                "回购式贴现不得设置不得转让"
            );
        }
        if (isTrue(bill.getFrozenFlag())
            || isTrue(bill.getStopPaymentFlag())
            || (bill.getRiskStatus() != null && !"RS00".equals(bill.getRiskStatus()))) {
            throw new BusinessValidationException("BILL_RESTRICTED", "冻结、止付或风险票据不得贴现");
        }
        validatePricing(
            request.getDiscountRate(),
            request.getDiscountInterest(),
            request.getSettlementAmount(),
            request.getPackageAmount(),
            "贴现"
        );
        if ("BC09".equals(request.getBusinessCategory())) {
            if (request.getRedemptionOpenDate() == null
                || request.getRedemptionDueDate() == null
                || !request.getRedemptionOpenDate().isAfter(request.getBusinessDate())
                || request.getRedemptionOpenDate().isAfter(request.getRedemptionDueDate())
                || !request.getRedemptionDueDate().isBefore(bill.getDueDate())) {
                throw new BusinessValidationException(
                    "REPO_DATE_INVALID",
                    "贴现申请日 < 赎回开放日 <= 赎回截止日 < 票据到期日"
                );
            }
        }
        validationService.validateAmountAndSubrange(request, bill);
        validationService.validateSubrangeStartsAtHolding(request, bill);
        validatePostDiscountParty(
            request,
            "DiscountGuarantorChannelCode",
            "DiscountGuarantorIdentifier",
            "贴现保证人"
        );
        validatePostDiscountParty(
            request,
            "GuaranteeEnhancerChannelCode",
            "GuaranteeEnhancerIdentifier",
            "保证增信行"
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
     * @param faceAmount face金额，必须保持金融精度。
     * @param label label字符串值，具体格式由对应协议字段约束。
     */
    private void validatePricing(
        BigDecimal rate,
        BigDecimal interest,
        BigDecimal settlementAmount,
        BigDecimal faceAmount,
        String label
    ) {
        if (rate == null || rate.signum() < 0 || rate.compareTo(BigDecimal.ONE) >= 0) {
            throw new BusinessValidationException("RATE_INVALID", label + "利率必须满足 0 <= 利率 < 1");
        }
        if (interest == null || interest.signum() < 0 || interest.compareTo(faceAmount) > 0) {
            throw new BusinessValidationException("INTEREST_INVALID", label + "利息超出票据金额");
        }
        if (settlementAmount == null
            || settlementAmount.signum() <= 0
            || settlementAmount.compareTo(faceAmount) > 0) {
            throw new BusinessValidationException(
                "SETTLEMENT_AMOUNT_INVALID",
                label + "实付金额必须在票据金额范围内且大于零"
            );
        }
        // 票交所只校验利率、利息、实付金额各自的取值范围，不校验三者之间的
        // 计算等式；供应链扣费、不同计息基准和四舍五入都可能使等式不成立。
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
     * @return 返回读取、创建或更新后的 `DiscountRecord` 记录。
     */
    private DiscountRecord createRecord(
        MessageRecord source,
        ParsedXmlMessage request,
        BillRecord bill,
        BusinessCaseRecord businessCase
    ) {
        DiscountRecord record = new DiscountRecord();
        record.setBusinessCaseId(businessCase.getId());
        record.setApplicationMessageInstanceId(source.getId());
        record.setBillId(bill.getId());
        record.setPackageNo(bill.getPackageNo());
        record.setSubrange(request.getSubrange());
        record.setDiscountAmount(request.getPackageAmount());
        record.setStandardAmount(request.getStandardAmount());
        record.setBusinessCategory(request.getBusinessCategory());
        record.setDiscountRate(request.getDiscountRate());
        record.setDiscountInterest(request.getDiscountInterest());
        record.setSettlementMode(request.getSettlementMode());
        record.setClearingType(request.getClearingType());
        record.setSettlementDate(request.getSettlementDate());
        record.setSettlementAmount(request.getSettlementAmount());
        record.setRedemptionOpenDate(request.getRedemptionOpenDate());
        record.setRedemptionDueDate(request.getRedemptionDueDate());
        record.setTransferabilityMark(request.getTransferabilityMark());
        record.setApplicantChannelCode(request.getDiscountApplicantChannelCode());
        record.setApplicantParticipantCode(
            orchestrationService.participantCode(request.getDiscountApplicantChannelCode())
        );
        record.setApplicantParticipantIdentifier(
            request.getDiscountApplicantParticipantIdentifier()
        );
        record.setInvestorChannelCode(request.getDiscountInvestorChannelCode());
        record.setInvestorParticipantCode(
            orchestrationService.participantCode(request.getDiscountInvestorChannelCode())
        );
        record.setInvestorParticipantIdentifier(
            request.getDiscountInvestorParticipantIdentifier()
        );
        applyPostDiscountParty(
            record,
            request,
            "GuaranteeEnhancerChannelCode",
            "GuaranteeEnhancerIdentifier",
            true
        );
        applyPostDiscountParty(
            record,
            request,
            "DiscountGuarantorChannelCode",
            "DiscountGuarantorIdentifier",
            false
        );
        record.setOriginalBillStatus(bill.getBillStatus());
        record.setOriginalCirculationFlag(bill.getCirculationFlag());
        record.setOriginalHolderParticipantCode(bill.getCurrentHolderParticipantCode());
        record.setOriginalHolderParticipantIdentifier(
            bill.getCurrentHolderParticipantIdentifier()
        );
        record.setOriginalHolderChannelCode(bill.getCurrentHolderChannelCode());
        record.setBusinessStatus("APPLIED");
        discountMapper.insertDiscount(record);
        return record;
    }

    /**
     * 校验`PostDiscountParty`涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param channelExtension 渠道extension字符串值，具体格式由对应协议字段约束。
     * @param identifierExtension 标识extension字符串值，具体格式由对应协议字段约束。
     * @param label label字符串值，具体格式由对应协议字段约束。
     */
    private void validatePostDiscountParty(
        ParsedXmlMessage request,
        String channelExtension,
        String identifierExtension,
        String label
    ) {
        String channel = trimToNull(request.getExtensions().get(channelExtension));
        String identifier = trimToNull(request.getExtensions().get(identifierExtension));
        if (channel == null && identifier == null) {
            return;
        }
        if (channel == null || identifier == null) {
            throw new BusinessValidationException(
                "POST_DISCOUNT_PARTY_INCOMPLETE",
                label + "渠道代码和主体识别代码必须同时填写"
            );
        }
        if (properties.findByChannelCode(channel) == null) {
            throw new BusinessValidationException(
                "POST_DISCOUNT_PARTY_CHANNEL_INVALID",
                label + "渠道未在模拟器中登记：" + channel
            );
        }
    }

    /**
     * 更新`PostDiscountParty`相关的业务状态、关系或处理结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param record 待持久化的业务记录或状态记录。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param channelExtension 渠道extension字符串值，具体格式由对应协议字段约束。
     * @param identifierExtension 标识extension字符串值，具体格式由对应协议字段约束。
     * @param guaranteeEnhancer 是否保证enhancer的开关。
     */
    private void applyPostDiscountParty(
        DiscountRecord record,
        ParsedXmlMessage request,
        String channelExtension,
        String identifierExtension,
        boolean guaranteeEnhancer
    ) {
        String channel = trimToNull(request.getExtensions().get(channelExtension));
        String identifier = trimToNull(request.getExtensions().get(identifierExtension));
        if (channel == null || identifier == null) {
            return;
        }
        SimulatorProperties.Participant participant =
            properties.findByChannelCode(channel);
        if (guaranteeEnhancer) {
            record.setGuaranteeEnhancerChannelCode(channel);
            record.setGuaranteeEnhancerParticipantCode(participant.getParticipantCode());
            record.setGuaranteeEnhancerParticipantIdentifier(identifier);
        } else {
            record.setDiscountGuarantorChannelCode(channel);
            record.setDiscountGuarantorParticipantCode(participant.getParticipantCode());
            record.setDiscountGuarantorParticipantIdentifier(identifier);
        }
    }

    /**
     * 处理`Null`，保证定长协议字段的补齐、截断和空白字符符合要求。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param value 待规范化、拼接或编码的输入值。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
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
    /**
     * 解析子票区间起始序号。
     *
     * @param subrange 子票区间。
     * @return 起始序号；无效时返回 null。
     */
    private Long rangeStart(String subrange) {
        if (subrange == null) {
            return null;
        }
        String[] values = subrange.split(",");
        if (values.length != 2) {
            return null;
        }
        try {
            return Long.parseLong(values[0]);
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private boolean isTrue(Integer value) {
        return value != null && value == 1;
    }
}
