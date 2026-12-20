package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BusinessCaseRecord;
import com.finance.billsim.domain.CollectionRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.ApprovalMapper;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.protocol.ParsedXmlMessage;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 提示收票申请、虚拟收款人签收和持票人切换。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `businessMapper`、`approvalMapper`、`validationService`、`orchestrationService`、`approvalPolicyService`、`properties`、`validate`、`createRecord`；主要入口包括 `CollectionService`、`supports`、`handle`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class CollectionService implements MessageHandler {
    private final BusinessMapper businessMapper;
    private final ApprovalMapper approvalMapper;
    private final ApprovalValidationService validationService;
    private final ApprovalOrchestrationService orchestrationService;
    private final ApprovalPolicyService approvalPolicyService;
    private final SimulatorProperties properties;

    /**
     * 构造 `CollectionService` 并保存运行期协作者。注入内容包括：业务持久化接口，用于读取或写入相关表、审批持久化接口，用于读取或写入相关表、validation业务组件，用于完成对应的校验、编排或持久化、orchestration业务组件，用于完成对应的校验、编排或持久化、审批policy业务组件，用于完成对应的校验、编排或持久化、properties对象，类型为 `SimulatorProperties`，作为“CollectionService”处理的输入
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param businessMapper 业务持久化接口，用于读取或写入相关表。
     * @param approvalMapper 审批持久化接口，用于读取或写入相关表。
     * @param validationService validation业务组件，用于完成对应的校验、编排或持久化。
     * @param orchestrationService orchestration业务组件，用于完成对应的校验、编排或持久化。
     * @param approvalPolicyService 审批policy业务组件，用于完成对应的校验、编排或持久化。
     * @param properties properties对象，类型为 `SimulatorProperties`，作为“CollectionService”处理的输入。
     */
    public CollectionService(
        BusinessMapper businessMapper,
        ApprovalMapper approvalMapper,
        ApprovalValidationService validationService,
        ApprovalOrchestrationService orchestrationService,
        ApprovalPolicyService approvalPolicyService,
        SimulatorProperties properties
    ) {
        this.businessMapper = businessMapper;
        this.approvalMapper = approvalMapper;
        this.validationService = validationService;
        this.orchestrationService = orchestrationService;
        this.approvalPolicyService = approvalPolicyService;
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
        return "NES.003.001".equals(messageCode);
    }

    /**
     * 处理提示付款报文：完成处理器特有的业务校验、状态/关系持久化，并协调确认、转发、详情或最终应答；公共协议边界已由入站入口完成。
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
        String applicantChannel = orchestrationService.applicantChannel(
            source,
            request.getDrawerChannelCode()
        );
        String originalReceiver = firstNonBlank(
            source == null ? null : source.getCounterpartyCode(),
            applicantChannel
        );
        try {
            BillRecord bill = businessMapper.findBillForUpdate(request.getPackageNo());
            if (bill != null && bill.getPayeeChannelCode() != null
                && !bill.getPayeeChannelCode().trim().isEmpty()) {
                originalReceiver = bill.getPayeeChannelCode();
            }
            validate(request, bill);
            if (bill.getPayeeChannelCode() != null) {
                originalReceiver = bill.getPayeeChannelCode();
            }

            boolean sameParticipant = applicantChannel.equals(originalReceiver);
            BusinessCaseRecord businessCase = orchestrationService.openCase(
                source,
                "COLLECTION",
                "COLLECTION:" + request.getPackageNo() + ":" + request.getMessageId(),
                originalReceiver
            );
            CollectionRecord collection = createRecord(source, request, bill, businessCase);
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
                "COLLECTION_APPLIED",
                "exchange-simulator"
            );
            orchestrationService.generateReceiptConfirmation(
                source,
                request,
                originalReceiver,
                "提示收票申请已受理"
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
                "COLLECTION",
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
                    "COLLECTION_APPLIED",
                    properties.getSuccessCode()
                );
                return sameParticipant
                    ? "same participant: collection waiting for manual signature"
                    : "approval waiting: " + decision.getReason();
            }

            boolean accepted = decision.isAccepted();
            ApprovalOrchestrationService.VirtualApprovalResult response =
                orchestrationService.generateVirtualApproval(
                    source,
                    request,
                    businessCase,
                    bill.getPayeeChannelCode(),
                    bill.getPayeeParticipantIdentifier(),
                    "COLLECTION_ACCEPT",
                    "COLLECTION:" + request.getMessageId(),
                    accepted,
                    "提示收票签收成功",
                    "模拟收款人拒绝收票"
                );
            if (accepted) {
                String finalFlag = "EM01".equals(bill.getTransferabilityMark())
                    ? "不可转让"
                    : "可流通";
                orchestrationService.transitionBill(
                    source,
                    bill,
                    businessCase,
                    "已收票",
                    finalFlag,
                    bill.getTransferabilityMark(),
                    orchestrationService.participantCode(bill.getPayeeChannelCode()),
                    bill.getPayeeParticipantIdentifier(),
                    bill.getPayeeChannelCode(),
                    "COLLECTION_ACCEPTED",
                    "virtual-participant-b"
                );
                approvalMapper.updateCollectionStatus(
                    collection.getId(),
                    "ACCEPTED",
                    response.getVirtualResponse().getId()
                );
                orchestrationService.updateBusinessCase(
                    businessCase,
                    "COMPLETED",
                    "COLLECTION_ACCEPTED"
                );
                orchestrationService.markProcessed(
                    source,
                    "COMPLETED",
                    "COLLECTION_ACCEPTED",
                    properties.getSuccessCode()
                );
                return "accepted by virtual payee";
            }

            restoreAfterRejection(
                source,
                bill,
                businessCase,
                originalBillStatus,
                originalCirculationFlag
            );
            approvalMapper.updateCollectionStatus(
                collection.getId(),
                "REJECTED",
                response.getVirtualResponse().getId()
            );
            orchestrationService.updateBusinessCase(
                businessCase,
                "REJECTED",
                "COLLECTION_REJECTED"
            );
            orchestrationService.markProcessed(
                source,
                "COMPLETED",
                "COLLECTION_REJECTED",
                properties.getRejectCode()
            );
            return "rejected by virtual payee";
        } catch (BusinessValidationException exception) {
            orchestrationService.generateFailureConfirmation(
                source,
                request,
                originalReceiver,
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
        validationService.validateCurrentBusinessDate(request);
        validationService.validateOrderInformation(request);
        if (!"BC03".equals(request.getBusinessCategory())) {
            throw new BusinessValidationException(
                "BUSINESS_CATEGORY_INVALID",
                "业务种类不是提示收票申请"
            );
        }
        if (!"已承兑".equals(bill.getBillStatus())) {
            throw new BusinessValidationException(
                "BILL_STATUS_INVALID",
                "当前票据状态不允许提示收票：" + bill.getBillStatus()
            );
        }
        if (!"待收票".equals(bill.getCirculationFlag())) {
            throw new BusinessValidationException(
                "CIRCULATION_FLAG_INVALID",
                "当前流通标志不允许提示收票：" + bill.getCirculationFlag()
            );
        }
        if (Integer.valueOf(1).equals(bill.getFrozenFlag())
            || Integer.valueOf(1).equals(bill.getStopPaymentFlag())
            || (bill.getRiskStatus() != null && !"RS00".equals(bill.getRiskStatus()))) {
            throw new BusinessValidationException(
                "BILL_RESTRICTED",
                "冻结、止付或风险票据不能办理提示收票"
            );
        }
        if (!bill.getCurrentHolderChannelCode().equals(request.getDrawerChannelCode())
            || !bill.getCurrentHolderParticipantIdentifier()
                .equals(request.getDrawerParticipantIdentifier())) {
            throw new BusinessValidationException(
                "DRAWER_NOT_HOLDER",
                "提示收票申请人不是票据当前持票人"
            );
        }
        if (!bill.getDrawerChannelCode().equals(request.getDrawerChannelCode())
            || !bill.getDrawerParticipantIdentifier().equals(request.getDrawerParticipantIdentifier())) {
            throw new BusinessValidationException(
                "DRAWER_MISMATCH",
                "提示收票出票人与出票登记信息不一致"
            );
        }
        if (bill.getPayeeChannelCode() == null || bill.getPayeeParticipantIdentifier() == null) {
            throw new BusinessValidationException("PAYEE_MISSING", "票据主档缺少收款人信息");
        }
        validationService.validateAmountAndSubrange(request, bill);
        if (request.getPackageAmount().compareTo(bill.getFaceAmount()) != 0) {
            throw new BusinessValidationException(
                "COLLECTION_AMOUNT_MISMATCH",
                "提示收票必须按票据包全额办理，不允许部分提示收票"
            );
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
     * @return 返回读取、创建或更新后的 `CollectionRecord` 记录。
     */
    private CollectionRecord createRecord(
        MessageRecord source,
        ParsedXmlMessage request,
        BillRecord bill,
        BusinessCaseRecord businessCase
    ) {
        CollectionRecord record = new CollectionRecord();
        record.setBusinessCaseId(businessCase.getId());
        record.setApplicationMessageInstanceId(source.getId());
        record.setBillId(bill.getId());
        record.setPackageNo(bill.getPackageNo());
        record.setSubrange(request.getSubrange());
        record.setCollectionAmount(request.getPackageAmount());
        record.setStandardAmount(request.getStandardAmount());
        record.setDrawerChannelCode(request.getDrawerChannelCode());
        record.setDrawerParticipantIdentifier(request.getDrawerParticipantIdentifier());
        record.setPayeeParticipantCode(bill.getPayeeParticipantCode());
        record.setPayeeParticipantIdentifier(bill.getPayeeParticipantIdentifier());
        record.setPayeeChannelCode(bill.getPayeeChannelCode());
        record.setCollectionStatus("APPLIED");
        approvalMapper.insertCollection(record);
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
            "COLLECTION_REJECTED",
            "virtual-participant-b"
        );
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
