package com.finance.billsim.service;

import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.protocol.ParsedXmlMessage;
import com.finance.billsim.protocol.ParticipantReference;
import org.springframework.stereotype.Service;

/**
 * 票据业务进入处理器前的参与主体门禁与拒绝回执。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `eligibilityService`、`messageMapper`、`messageRecorder`、`messageIdService`、`headerFactory`、`xmlWriter`、`outboxService`、`properties`；主要入口包括 `BusinessEntityEntryService`、`assertEligible`、`reject`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class BusinessEntityEntryService {
    private final BusinessEntityEligibilityService eligibilityService;
    private final InboundConfirmationService confirmationService;

    public BusinessEntityEntryService(
        BusinessEntityEligibilityService eligibilityService,
        InboundConfirmationService confirmationService
    ) {
        this.eligibilityService = eligibilityService;
        this.confirmationService = confirmationService;
    }

    /**
     * 校验`Eligible`涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。
     *
     * <p>实现要点：先校验输入、业务主体、票据状态或权限，失败时停止处理。
     *
     * @param messageCode CPES 报文编号。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     */
    public void assertEligible(String messageCode, ParsedXmlMessage request) {
        if (messageCode.startsWith("MEM.")
            || messageCode.startsWith("PAM.")
            || messageCode.startsWith("CIM.")) {
            return;
        }
        if (messageCode.startsWith("NES.")) {
            validateSignature(request);
            for (ParticipantReference participant : request.getParticipants().values()) {
                validateParticipant(participant);
            }
        }
        if (messageCode.startsWith("CES.")) {
            boolean rediscountNonTrader = "CES.020.002".equals(messageCode)
                || "CES.022.002".equals(messageCode)
                || "CES.025.002".equals(messageCode);
            if (rediscountNonTrader) {
                if (request.getSelfBranch() != null) {
                    eligibilityService.validateActiveTradeBranch(request.getSelfBranch());
                }
                if (request.getCounterpartyBranch() != null) {
                    eligibilityService.validateActiveTradeBranch(request.getCounterpartyBranch());
                }
                return;
            }
            if (request.getSelfBranch() != null && request.getSelfUser() != null) {
                eligibilityService.validateTradeParty(
                    request.getSelfBranch(),
                    request.getSelfUser()
                );
            }
            if (request.getCounterpartyBranch() != null
                && request.getCounterpartyUser() != null) {
                eligibilityService.validateTradeParty(
                    request.getCounterpartyBranch(),
                    request.getCounterpartyUser()
                );
            }
            if (request.getResponseBranch() != null
                && request.getResponseUser() != null) {
                eligibilityService.validateTradeParty(
                    request.getResponseBranch(),
                    request.getResponseUser()
                );
            }
        }
    }

    /**
     * 处理`reject`的拒绝、撤销、回滚或状态恢复分支。
     *
     * <p>实现要点：按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突；保存报文实例、父子关系或业务案例关联，形成可追踪证据；登记下行 Outbox 任务并记录目标渠道、幂等键和报文字节。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param exception 待转换为 HTTP 错误响应的异常。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    public InboundResult reject(
        MessageRecord source,
        ParsedXmlMessage request,
        BusinessValidationException exception
    ) {
        return confirmationService.reject(
            source,
            request,
            exception.getCode(),
            exception.getMessage()
        );
    }

    /**
     * 校验企业签章标记与电子签名值的一致性。
     *
     * <p>PS00 为开户机构代理签章，此时企业电子签名不填；PS01 为票据当事人自行签章，
     * 此时企业电子签名必填。真实验签由安全控制分册单独实现，本校验只拦截字段矛盾。
     *
     * @param request 已解析的报文。
     */
    private void validateSignature(ParsedXmlMessage request) {
        String proxySignature = request.getProxySignatureCode();
        if (proxySignature == null) {
            return;
        }
        boolean enterpriseSignaturePresent = request.getEnterpriseSignature() != null
            && !request.getEnterpriseSignature().trim().isEmpty();
        if ("PS01".equals(proxySignature) && !enterpriseSignaturePresent) {
            throw new BusinessValidationException(
                "ENTERPRISE_SIGNATURE_MISSING",
                "自行签章时企业电子签名不能为空"
            );
        }
        if ("PS00".equals(proxySignature) && enterpriseSignaturePresent) {
            throw new BusinessValidationException(
                "ENTERPRISE_SIGNATURE_UNEXPECTED",
                "代理签章时企业电子签名不应填写"
            );
        }
    }

    /**
     * 校验参与者涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。
     *
     * <p>实现要点：先校验输入、业务主体、票据状态或权限，失败时停止处理。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param participant 参与者对象，类型为 `ParticipantReference`，作为“validateParticipant”处理的输入。
     */
    private void validateParticipant(ParticipantReference participant) {
        if (participant.getIdentifier() == null || participant.getIdentifier().isEmpty()) {
            throw new BusinessValidationException(
                "PARTICIPANT_IDENTIFIER_MISSING",
                "参与者未填写直接主体识别代码，也未按 DistTp 提供票据账户或银行结算账户"
            );
        }
        if (participant.hasDirectSubjectIdentifier()) {
            eligibilityService.validateDirectParticipant(
                participant.getChannelCode(),
                participant.getIdentifier()
            );
        } else {
            eligibilityService.validateIndirectParticipant(
                participant.getChannelCode(),
                participant.getIdentifier(),
                participant.getIdentificationType(),
                participant.getBankOpenBranchId()
            );
        }
    }
}
