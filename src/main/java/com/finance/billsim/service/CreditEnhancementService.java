package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BusinessCaseRecord;
import com.finance.billsim.domain.CreditEnhancementRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.ApprovalMapper;
import com.finance.billsim.protocol.ParsedXmlMessage;
import java.math.BigDecimal;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 机构级增信新增、修改和删除。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `MAX_AMOUNT`、`approvalMapper`、`orchestrationService`、`properties`、`validate`、`applyRegistration`、`operationName`；主要入口包括 `CreditEnhancementService`、`supports`、`handle`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class CreditEnhancementService implements MessageHandler {
    private static final BigDecimal MAX_AMOUNT = new BigDecimal("1000000000");

    private final ApprovalMapper approvalMapper;
    private final ApprovalOrchestrationService orchestrationService;
    private final SimulatorProperties properties;
    private final BusinessDateProvider businessDateProvider;
    private final BusinessEntityEligibilityService eligibilityService;

    /**
     * 构造 `CreditEnhancementService` 并保存运行期协作者。注入内容包括：审批持久化接口，用于读取或写入相关表、orchestration业务组件，用于完成对应的校验、编排或持久化、properties对象，类型为 `SimulatorProperties`，作为“CreditEnhancementService”处理的输入
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param approvalMapper 审批持久化接口，用于读取或写入相关表。
     * @param orchestrationService orchestration业务组件，用于完成对应的校验、编排或持久化。
     * @param properties properties对象，类型为 `SimulatorProperties`，作为“CreditEnhancementService”处理的输入。
     */
    public CreditEnhancementService(
        ApprovalMapper approvalMapper,
        ApprovalOrchestrationService orchestrationService,
        SimulatorProperties properties,
        BusinessDateProvider businessDateProvider,
        BusinessEntityEligibilityService eligibilityService
    ) {
        this.approvalMapper = approvalMapper;
        this.orchestrationService = orchestrationService;
        this.properties = properties;
        this.businessDateProvider = businessDateProvider;
        this.eligibilityService = eligibilityService;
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
        return "NES.005.001".equals(messageCode);
    }

    /**
     * 处理信用增进报文：完成处理器特有的业务校验、状态/关系持久化，并协调确认、转发、详情或最终应答；公共协议边界已由入站入口完成。
     *
     * <p>实现要点：先校验输入、业务主体、票据状态或权限，失败时停止处理。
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
        String originalReceiver = request.getEnhancedPartyChannelCode() == null
            ? properties.getParticipantA().getChannelCode()
            : request.getEnhancedPartyChannelCode();
        try {
            validate(request);
            originalReceiver = request.getEnhancedPartyChannelCode();
            BusinessCaseRecord businessCase = orchestrationService.openCase(
                source,
                "CREDIT_ENHANCEMENT",
                "CREDIT_ENHANCEMENT:"
                    + request.getBusinessCategory()
                    + ":"
                    + request.getCreditEnhancerParticipantIdentifier()
                    + ":"
                    + request.getEnhancedPartyParticipantIdentifier()
                    + ":"
                    + request.getMessageId(),
                originalReceiver
            );
            CreditEnhancementRecord record = applyRegistration(source, request, businessCase);
            String operation = operationName(request.getRegistrationType());
            orchestrationService.generateReceiptConfirmation(
                source,
                request,
                originalReceiver,
                "增信" + operation + "成功"
            );
            orchestrationService.updateBusinessCase(
                businessCase,
                "COMPLETED",
                "CREDIT_ENHANCEMENT_" + operation.toUpperCase()
            );
            orchestrationService.markProcessed(
                source,
                "COMPLETED",
                "CREDIT_ENHANCEMENT_" + operation.toUpperCase(),
                properties.getSuccessCode()
            );
            return "credit enhancement " + operation + " completed: " + record.getId();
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
     * <p>实现要点：检查关键分支；约束不满足时直接抛出带错误码的异常；按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     */
    private void validate(ParsedXmlMessage request) {
        if (!"BC05".equals(request.getBusinessCategory())
            && !"BC06".equals(request.getBusinessCategory())) {
            throw new BusinessValidationException(
                "BUSINESS_CATEGORY_INVALID",
                "业务种类必须为保贴增信 BC05 或保兑增信 BC06"
            );
        }
        if (!"OT01".equals(request.getRegistrationType())
            && !"OT02".equals(request.getRegistrationType())
            && !"OT03".equals(request.getRegistrationType())) {
            throw new BusinessValidationException(
                "REGISTRATION_TYPE_INVALID",
                "登记类型必须为新增 OT01、修改 OT02 或删除 OT03"
            );
        }
        if (request.getBusinessDate() == null) {
            throw new BusinessValidationException("BUSINESS_DATE_MISSING", "缺少业务申请日期");
        }
        if (!businessDateProvider.currentDate().equals(request.getBusinessDate())) {
            throw new BusinessValidationException(
                "BUSINESS_DATE_NOT_CURRENT",
                "增信申请日期必须为当前票交所业务日期 "
                    + businessDateProvider.currentDate()
            );
        }
        if (request.getCreditEnhancerChannelCode() == null
            || request.getCreditEnhancerParticipantIdentifier() == null
            || request.getEnhancedPartyChannelCode() == null
            || request.getEnhancedPartyParticipantIdentifier() == null) {
            throw new BusinessValidationException("CREDIT_PARTY_MISSING", "增信双方信息必须完整");
        }
        if (request.getCreditEnhancerParticipantIdentifier()
            .equals(request.getEnhancedPartyParticipantIdentifier())) {
            throw new BusinessValidationException(
                "CREDIT_SAME_PARTY",
                "增信人与被增信人不能为同一主体"
            );
        }
        if (!eligibilityService.isBankOrFinanceInstitution(
            request.getCreditEnhancerChannelCode(),
            request.getCreditEnhancerParticipantIdentifier()
        )) {
            throw new BusinessValidationException(
                "CREDIT_ENHANCER_TYPE_INVALID",
                "增信人必须为金融机构"
            );
        }
        BigDecimal amount = request.getCreditAmount();
        if (amount == null || amount.signum() <= 0 || amount.compareTo(MAX_AMOUNT) > 0) {
            throw new BusinessValidationException(
                "CREDIT_AMOUNT_INVALID",
                "增信金额必须大于零且不超过 10 亿元"
            );
        }
    }

    /**
     * 更新登记相关的业务状态、关系或处理结果。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系；把新建记录写入数据库并保留业务关联；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param businessCase 业务案例对象，类型为 `BusinessCaseRecord`，作为“applyRegistration”处理的输入。
     *
     * @return 返回读取、创建或更新后的 `CreditEnhancementRecord` 记录。
     */
    private CreditEnhancementRecord applyRegistration(
        MessageRecord source,
        ParsedXmlMessage request,
        BusinessCaseRecord businessCase
    ) {
        String enhancerCode = orchestrationService.participantCode(
            request.getCreditEnhancerChannelCode()
        );
        String enhancedPartyCode = orchestrationService.participantCode(
            request.getEnhancedPartyChannelCode()
        );
        String enhancerKey = request.getCreditEnhancerParticipantIdentifier() != null
            && !request.getCreditEnhancerParticipantIdentifier().trim().isEmpty()
            ? request.getCreditEnhancerParticipantIdentifier().trim()
            : enhancerCode;
        String enhancedPartyKey = request.getEnhancedPartyParticipantIdentifier() != null
            && !request.getEnhancedPartyParticipantIdentifier().trim().isEmpty()
            ? request.getEnhancedPartyParticipantIdentifier().trim()
            : enhancedPartyCode;
        CreditEnhancementRecord existing = approvalMapper.findActiveCreditEnhancement(
            request.getBusinessCategory(),
            enhancerKey,
            enhancedPartyKey
        );
        if ("OT01".equals(request.getRegistrationType())) {
            if (existing != null) {
                throw new BusinessValidationException(
                    "CREDIT_ENHANCEMENT_DUPLICATED",
                    "相同增信人和被增信人的有效增信信息已存在"
                );
            }
            CreditEnhancementRecord record = new CreditEnhancementRecord();
            record.setBusinessCaseId(businessCase.getId());
            record.setApplicationMessageInstanceId(source.getId());
            record.setBusinessCategory(request.getBusinessCategory());
            record.setRegistrationType(request.getRegistrationType());
            record.setEnhancerChannelCode(request.getCreditEnhancerChannelCode());
            record.setEnhancerParticipantCode(enhancerCode);
            record.setEnhancerParticipantIdentifier(
                request.getCreditEnhancerParticipantIdentifier()
            );
            record.setEnhancedPartyChannelCode(request.getEnhancedPartyChannelCode());
            record.setEnhancedPartyParticipantCode(enhancedPartyCode);
            record.setEnhancedPartyParticipantIdentifier(
                request.getEnhancedPartyParticipantIdentifier()
            );
            record.setCreditAmount(request.getCreditAmount());
            record.setRecordStatus("ACTIVE");
            approvalMapper.insertCreditEnhancement(record);
            return record;
        }
        if (existing == null) {
            throw new BusinessValidationException(
                "CREDIT_ENHANCEMENT_NOT_FOUND",
                "未找到待修改或待删除的有效增信信息"
            );
        }
        if ("OT02".equals(request.getRegistrationType())) {
            approvalMapper.updateCreditEnhancementAmount(
                existing.getId(),
                request.getCreditAmount(),
                businessCase.getId(),
                source.getId(),
                existing.getVersionNo()
            );
        } else {
            approvalMapper.deleteCreditEnhancement(
                existing.getId(),
                businessCase.getId(),
                source.getId(),
                existing.getVersionNo()
            );
        }
        return existing;
    }

    /**
     * 根据当前机构、渠道或业务类别解析并返回`operationName`。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param registrationType 登记类型代码。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String operationName(String registrationType) {
        if ("OT01".equals(registrationType)) {
            return "新增";
        }
        if ("OT02".equals(registrationType)) {
            return "修改";
        }
        return "删除";
    }
}
