package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BusinessCaseRecord;
import com.finance.billsim.domain.GuaranteeRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.ApprovalMapper;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.protocol.ParsedXmlMessage;
import java.util.Arrays;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 票据保证申请、审批和保证关系更新。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `businessMapper`、`approvalMapper`、`validationService`、`orchestrationService`、`approvalPolicyService`、`properties`、`validate`、`createRecord`；主要入口包括 `GuaranteeService`、`supports`、`handle`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class GuaranteeService implements MessageHandler {
    private final BusinessMapper businessMapper;
    private final ApprovalMapper approvalMapper;
    private final ApprovalValidationService validationService;
    private final BusinessEntityEligibilityService eligibilityService;
    private final ApprovalOrchestrationService orchestrationService;
    private final ApprovalPolicyService approvalPolicyService;
    private final BillSplitService billSplitService;
    private final GuaranteeAcceptanceNotifier acceptanceNotifier;
    private final SimulatorProperties properties;

    /**
     * 构造 `GuaranteeService` 并保存运行期协作者。注入内容包括：业务持久化接口，用于读取或写入相关表、审批持久化接口，用于读取或写入相关表、validation业务组件，用于完成对应的校验、编排或持久化、orchestration业务组件，用于完成对应的校验、编排或持久化、审批policy业务组件，用于完成对应的校验、编排或持久化、承兑保证通知组件、properties对象，类型为 `SimulatorProperties`，作为“GuaranteeService”处理的输入
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param businessMapper 业务持久化接口，用于读取或写入相关表。
     * @param approvalMapper 审批持久化接口，用于读取或写入相关表。
     * @param validationService validation业务组件，用于完成对应的校验、编排或持久化。
     * @param orchestrationService orchestration业务组件，用于完成对应的校验、编排或持久化。
     * @param approvalPolicyService 审批policy业务组件，用于完成对应的校验、编排或持久化。
     * @param billSplitService 票据拆包服务，用于部分保证拆出低序号业务包。
     * @param acceptanceNotifier 承兑保证成功后的出票人通知组件。
     * @param properties properties对象，类型为 `SimulatorProperties`，作为“GuaranteeService”处理的输入。
     */
    public GuaranteeService(
        BusinessMapper businessMapper,
        ApprovalMapper approvalMapper,
        ApprovalValidationService validationService,
        BusinessEntityEligibilityService eligibilityService,
        ApprovalOrchestrationService orchestrationService,
        ApprovalPolicyService approvalPolicyService,
        BillSplitService billSplitService,
        GuaranteeAcceptanceNotifier acceptanceNotifier,
        SimulatorProperties properties
    ) {
        this.businessMapper = businessMapper;
        this.approvalMapper = approvalMapper;
        this.validationService = validationService;
        this.eligibilityService = eligibilityService;
        this.orchestrationService = orchestrationService;
        this.approvalPolicyService = approvalPolicyService;
        this.billSplitService = billSplitService;
        this.acceptanceNotifier = acceptanceNotifier;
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
        return "NES.004.001".equals(messageCode);
    }

    /**
     * 处理保证报文：完成处理器特有的业务校验、状态/关系持久化，并协调确认、转发、详情或最终应答；公共协议边界已由入站入口完成。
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
        String originalReceiver = request.getGuarantorChannelCode() == null
            ? properties.getParticipantA().getChannelCode()
            : request.getGuarantorChannelCode();
        BillRecord bill;
        try {
            bill = businessMapper.findBillForUpdateByHolder(
                request.getPackageNo(),
                request.getGuaranteedPartyChannelCode(),
                request.getGuaranteedPartyParticipantIdentifier(),
                rangeStart(request.getSubrange())
            );
            if (bill == null) {
                bill = businessMapper.findBillForUpdate(request.getPackageNo());
            }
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
        originalReceiver = request.getGuarantorChannelCode();
        String applicantChannel = orchestrationService.applicantChannel(
            source,
            request.getGuaranteedPartyChannelCode()
        );
        boolean sameParticipant = applicantChannel.equals(originalReceiver);
        BusinessCaseRecord businessCase = orchestrationService.openCase(
            source,
            "GUARANTEE",
            "GUARANTEE:" + request.getPackageNo() + ":" + request.getMessageId(),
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
            "保证申请已受理"
        );
            GuaranteeRecord guarantee = createRecord(
                source,
                request,
                businessBill,
                businessCase
            );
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
                "GUARANTEE_APPLIED",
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
                "GUARANTEE",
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
                    "GUARANTEE_APPLIED",
                    properties.getSuccessCode()
                );
                return sameParticipant
                    ? "same participant: guarantee waiting for manual signature"
                    : "approval waiting: " + decision.getReason();
            }

            boolean accepted = decision.isAccepted();
            ApprovalOrchestrationService.VirtualApprovalResult response =
                orchestrationService.generateVirtualApproval(
                    source,
                    request,
                    businessCase,
                    request.getGuarantorChannelCode(),
                    request.getGuarantorParticipantIdentifier(),
                    "GUARANTEE_ACCEPT",
                    "GUARANTEE:" + request.getMessageId(),
                    accepted,
                    "保证申请签收成功",
                    "模拟保证人拒绝保证"
                );
            if (accepted) {
                orchestrationService.transitionBill(
                    source,
                    businessBill,
                    businessCase,
                    originalBillStatus,
                    originalCirculationFlag,
                    businessBill.getTransferabilityMark(),
                    businessBill.getCurrentHolderParticipantCode(),
                    businessBill.getCurrentHolderParticipantIdentifier(),
                    businessBill.getCurrentHolderChannelCode(),
                    "GUARANTEE_ACCEPTED",
                    "virtual-participant-b"
                );
                approvalMapper.updateGuaranteeStatus(
                    guarantee.getId(),
                    "ACTIVE",
                    response.getVirtualResponse().getId()
                );
                orchestrationService.updateBusinessCase(
                    businessCase,
                    "COMPLETED",
                    "GUARANTEE_ACCEPTED"
                );
                orchestrationService.markProcessed(
                    source,
                    "COMPLETED",
                    "GUARANTEE_ACCEPTED",
                    properties.getSuccessCode()
                );
                acceptanceNotifier.notifyAccepted(
                    source,
                    businessMapper.findBillById(bill.getId()),
                    guarantee,
                    businessCase.getId(),
                    request.getNotes()
                );
                return "accepted by virtual guarantor";
            }

            // 按 CPES 规范：已分包票据拒签后保持已分包区间，不做反合并。
            restoreAfterRejection(
                source,
                businessBill,
                businessCase,
                originalBillStatus,
                originalCirculationFlag
            );
            approvalMapper.updateGuaranteeStatus(
                guarantee.getId(),
                "REJECTED",
                response.getVirtualResponse().getId()
            );
            orchestrationService.updateBusinessCase(
                businessCase,
                "REJECTED",
                "GUARANTEE_REJECTED"
            );
            orchestrationService.markProcessed(
                source,
                "COMPLETED",
                "GUARANTEE_REJECTED",
                properties.getRejectCode()
            );
            return "rejected by virtual guarantor";
    }

    /**
     * 校验`validate`涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。
     *
     * <p>实现要点：先校验输入、业务主体、票据状态或权限，失败时停止处理；读取处理所需的票据、报文、业务案例或交易关系；按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param bill 票据对象，类型为 `BillRecord`，作为“validate”处理的输入。
     */
    private void validate(ParsedXmlMessage request, BillRecord bill) {
        validationService.validateBillBase(request, bill);
        validationService.validateCurrentBusinessDate(request);
        if (!"BC04".equals(request.getBusinessCategory())) {
            throw new BusinessValidationException(
                "BUSINESS_CATEGORY_INVALID",
                "业务种类不是保证申请"
            );
        }
        if ("EM01".equals(bill.getTransferabilityMark())) {
            throw new BusinessValidationException(
                "BILL_NOT_TRANSFERABLE",
                "不得转让票据不得保证"
            );
        }
        if (!Arrays.asList("已出票", "已承兑", "已收票").contains(bill.getBillStatus())) {
            throw new BusinessValidationException(
                "BILL_STATUS_INVALID",
                "当前票据状态不允许保证：" + bill.getBillStatus()
            );
        }
        if (!Arrays.asList("待收票", "可流通").contains(bill.getCirculationFlag())) {
            throw new BusinessValidationException(
                "CIRCULATION_FLAG_INVALID",
                "当前流通标志不允许保证：" + bill.getCirculationFlag()
            );
        }
        if (request.getGuaranteedPartyChannelCode() == null
            || request.getGuaranteedPartyParticipantIdentifier() == null
            || request.getGuarantorChannelCode() == null
            || request.getGuarantorParticipantIdentifier() == null) {
            throw new BusinessValidationException("GUARANTEE_PARTY_MISSING", "保证双方信息必须完整");
        }
        if (request.getGuaranteedPartyParticipantIdentifier()
            .equals(request.getGuarantorParticipantIdentifier())
            || (eligibilityService.looksLikeSocialCode(
                    request.getGuaranteedPartyParticipantIdentifier()
                )
                && eligibilityService.looksLikeSocialCode(
                    request.getGuarantorParticipantIdentifier()
                )
                && eligibilityService.sameLegalEntity(
                    request.getGuaranteedPartyChannelCode(),
                    request.getGuaranteedPartyParticipantIdentifier(),
                    request.getGuarantorChannelCode(),
                    request.getGuarantorParticipantIdentifier()
                ))) {
            throw new BusinessValidationException("GUARANTEE_SAME_PARTY", "保证人和被保证人不能为同一主体");
        }
        if (matchesGuarantor(
            request,
            bill.getDrawerChannelCode(),
            bill.getDrawerParticipantIdentifier()
        ) || matchesGuarantor(
            request,
            bill.getAcceptorChannelCode(),
            bill.getAcceptorParticipantIdentifier()
        ) || matchesGuarantor(
            request,
            bill.getPayeeChannelCode(),
            bill.getPayeeParticipantIdentifier()
        )) {
            throw new BusinessValidationException(
                "GUARANTOR_ROLE_INVALID",
                "保证人不得为出票人、承兑人或收款人"
            );
        }
        for (GuaranteeRecord existing : approvalMapper.findActiveGuaranteesByPackage(
            bill.getPackageNo()
        )) {
            if (eligibilityService.sameLegalEntity(
                request.getGuarantorChannelCode(),
                request.getGuarantorParticipantIdentifier(),
                existing.getGuarantorChannelCode(),
                existing.getGuarantorParticipantIdentifier()
            )) {
                throw new BusinessValidationException(
                    "GUARANTEE_DUPLICATED",
                    "同一保证人不得对同一票据包重复保证"
                );
            }
        }
        boolean guaranteedIsHolder = matchesParty(
            request,
            bill.getCurrentHolderChannelCode(),
            bill.getCurrentHolderParticipantIdentifier()
        );
        boolean guaranteedIsAcceptor = matchesParty(
            request,
            bill.getAcceptorChannelCode(),
            bill.getAcceptorParticipantIdentifier()
        );
        boolean guaranteedIsDrawer = matchesParty(
            request,
            bill.getDrawerChannelCode(),
            bill.getDrawerParticipantIdentifier()
        );
        if (!guaranteedIsHolder && !guaranteedIsAcceptor && !guaranteedIsDrawer) {
            throw new BusinessValidationException(
                "GUARANTEED_PARTY_INVALID",
                "被保证人必须为当前持票人、承兑人或出票人"
            );
        }
        // 承兑保证发生在提示承兑后、提示收票前，被保证人为承兑人。
        if (!guaranteedIsHolder
            && guaranteedIsAcceptor
            && (!"已承兑".equals(bill.getBillStatus())
                || !"待收票".equals(bill.getCirculationFlag()))) {
            throw new BusinessValidationException(
                "ACCEPTANCE_GUARANTEE_STATE_INVALID",
                "承兑保证必须在提示承兑后、提示收票前办理"
            );
        }
        // 出票保证发生在出票后、提示承兑前，被保证人为出票人。
        if (!guaranteedIsHolder
            && !guaranteedIsAcceptor
            && guaranteedIsDrawer
            && (!"已出票".equals(bill.getBillStatus())
                || !"待收票".equals(bill.getCirculationFlag()))) {
            throw new BusinessValidationException(
                "ISSUE_GUARANTEE_STATE_INVALID",
                "出票保证必须在出票后、提示承兑前办理"
            );
        }
        if (isTrue(bill.getFrozenFlag())
            || isTrue(bill.getStopPaymentFlag())
            || (bill.getRiskStatus() != null && !"RS00".equals(bill.getRiskStatus()))) {
            throw new BusinessValidationException("BILL_RESTRICTED", "冻结、止付或风险票据不得办理保证");
        }
        validationService.validateAmountAndSubrange(request, bill);
        validationService.validateSubrangeStartsAtHolding(request, bill);
        GuaranteeRecord duplicate = approvalMapper.findActiveGuarantee(
            request.getPackageNo(),
            request.getSubrange(),
            orchestrationService.participantCode(request.getGuarantorChannelCode())
        );
        if (duplicate != null) {
            throw new BusinessValidationException(
                "GUARANTEE_DUPLICATED",
                "同一保证人不得对同一票据包区间重复保证"
            );
        }
    }

    /**
     * 解析子票区间起始序号，用于拆包后按持有人和区间定位票据。
     *
     * @param subrange 子票区间。
     * @return 起始序号；格式无效时返回 null。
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

    /**
     * 判断报文中的被保证人是否匹配指定票据当事人。
     *
     * <p>实现要点：渠道和主体识别代码必须同时匹配，空值不视为匹配。
     *
     * @param request 已解析的保证申请。
     * @param channelCode 票据当事人渠道代码。
     * @param identifier 票据当事人主体识别代码。
     *
     * @return 两者均匹配时返回 `true`。
     */
    private boolean matchesParty(
        ParsedXmlMessage request,
        String channelCode,
        String identifier
    ) {
        return channelCode != null
            && channelCode.equals(request.getGuaranteedPartyChannelCode())
            && identifier != null
            && identifier.equals(request.getGuaranteedPartyParticipantIdentifier());
    }

    /**
     * 判断报文保证人是否匹配指定票据当事人。
     *
     * @param request 保证申请。
     * @param channelCode 当事人渠道。
     * @param identifier 当事人主体识别代码。
     * @return 匹配时返回 true。
     */
    private boolean matchesGuarantor(
        ParsedXmlMessage request,
        String channelCode,
        String identifier
    ) {
        return channelCode != null
            && channelCode.equals(request.getGuarantorChannelCode())
            && identifier != null
            && identifier.equals(request.getGuarantorParticipantIdentifier());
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
     * @return 返回读取、创建或更新后的 `GuaranteeRecord` 记录。
     */
    private GuaranteeRecord createRecord(
        MessageRecord source,
        ParsedXmlMessage request,
        BillRecord bill,
        BusinessCaseRecord businessCase
    ) {
        GuaranteeRecord record = new GuaranteeRecord();
        record.setBusinessCaseId(businessCase.getId());
        record.setApplicationMessageInstanceId(source.getId());
        record.setBillId(bill.getId());
        record.setPackageNo(bill.getPackageNo());
        record.setSubrange(request.getSubrange());
        record.setGuaranteeAmount(request.getPackageAmount());
        record.setStandardAmount(request.getStandardAmount());
        record.setGuaranteedPartyChannelCode(request.getGuaranteedPartyChannelCode());
        record.setGuaranteedPartyParticipantCode(
            orchestrationService.participantCode(request.getGuaranteedPartyChannelCode())
        );
        record.setGuaranteedPartyParticipantIdentifier(
            request.getGuaranteedPartyParticipantIdentifier()
        );
        record.setGuarantorChannelCode(request.getGuarantorChannelCode());
        record.setGuarantorParticipantCode(
            orchestrationService.participantCode(request.getGuarantorChannelCode())
        );
        record.setGuarantorParticipantIdentifier(request.getGuarantorParticipantIdentifier());
        record.setOriginalBillStatus(bill.getBillStatus());
        record.setOriginalCirculationFlag(bill.getCirculationFlag());
        record.setApplicationStatus("APPLIED");
        approvalMapper.insertGuarantee(record);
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
            "GUARANTEE_REJECTED",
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
