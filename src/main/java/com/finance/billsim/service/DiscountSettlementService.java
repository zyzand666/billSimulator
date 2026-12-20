package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BusinessCaseRecord;
import com.finance.billsim.domain.BranchParticipantRecord;
import com.finance.billsim.domain.DiscountRecord;
import com.finance.billsim.domain.EnterpriseCustomerRecord;
import com.finance.billsim.domain.EnterpriseSettlementAccountRecord;
import com.finance.billsim.domain.EnterpriseTicketAccountRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.SettlementPartyRecord;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import com.finance.billsim.persistence.mapper.DiscountMapper;
import com.finance.billsim.protocol.PaymentXmlWriter;
import com.finance.billsim.protocol.TransportHeader;
import java.time.Clock;
import java.time.LocalDateTime;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 贴现签收后的清算成功结果生成。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `SUCCESS_RESULT`、`discountMapper`、`subjectMapper`、`xmlWriter`、`paymentIdService`、`messageIdService`、`messageRecorder`、`headerFactory`；主要入口包括 `DiscountSettlementService`、`generateSuccessfulSettlement`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class DiscountSettlementService {
    private static final String SUCCESS_RESULT = "R20";

    private final DiscountMapper discountMapper;
    private final BusinessSubjectMapper subjectMapper;
    private final PaymentXmlWriter xmlWriter;
    private final PaymentIdService paymentIdService;
    private final MessageIdService messageIdService;
    private final MessageRecorder messageRecorder;
    private final TransportHeaderFactory headerFactory;
    private final OutboxService outboxService;
    private final SimulatorProperties properties;
    private final Clock clock;

    /**
     * 构造 `DiscountSettlementService` 并保存运行期协作者。注入内容包括：贴现持久化接口，用于读取或写入相关表、主体持久化接口，用于读取或写入相关表、XML 报文体生成组件，按 XSD 顺序构造字段、付款id业务组件，用于完成对应的校验、编排或持久化、报文id业务组件，用于完成对应的校验、编排或持久化、留痕组件，用于保存报文、状态或协议失败现场、传输报文头工厂，用于生成方向、参与机构和关联报文信息、待发送箱业务组件，用于完成对应的校验、编排或持久化、properties对象，类型为 `SimulatorProperties`，作为“DiscountSettlementService”处理的输入、统一业务时钟，测试可注入固定时间
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param discountMapper 贴现持久化接口，用于读取或写入相关表。
     * @param subjectMapper 主体持久化接口，用于读取或写入相关表。
     * @param xmlWriter XML 报文体生成组件，按 XSD 顺序构造字段。
     * @param paymentIdService 付款id业务组件，用于完成对应的校验、编排或持久化。
     * @param messageIdService 报文id业务组件，用于完成对应的校验、编排或持久化。
     * @param messageRecorder 留痕组件，用于保存报文、状态或协议失败现场。
     * @param headerFactory 传输报文头工厂，用于生成方向、参与机构和关联报文信息。
     * @param outboxService 待发送箱业务组件，用于完成对应的校验、编排或持久化。
     * @param properties properties对象，类型为 `SimulatorProperties`，作为“DiscountSettlementService”处理的输入。
     * @param clock 统一业务时钟，测试可注入固定时间。
     */
    public DiscountSettlementService(
        DiscountMapper discountMapper,
        BusinessSubjectMapper subjectMapper,
        PaymentXmlWriter xmlWriter,
        PaymentIdService paymentIdService,
        MessageIdService messageIdService,
        MessageRecorder messageRecorder,
        TransportHeaderFactory headerFactory,
        OutboxService outboxService,
        SimulatorProperties properties,
        Clock clock
    ) {
        this.discountMapper = discountMapper;
        this.subjectMapper = subjectMapper;
        this.xmlWriter = xmlWriter;
        this.paymentIdService = paymentIdService;
        this.messageIdService = messageIdService;
        this.messageRecorder = messageRecorder;
        this.headerFactory = headerFactory;
        this.outboxService = outboxService;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * 生成`SuccessfulSettlement`所需的业务对象、XML 片段或执行结果，并登记下行任务。
     *
     * <p>实现要点：按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突；登记下行 Outbox 任务并记录目标渠道、幂等键和报文字节。
     *
     * @param application 申请对象，类型为 `MessageRecord`，作为“generateSuccessfulSettlement”处理的输入。
     * @param acceptanceResponse 承兑应答对象，类型为 `MessageRecord`，作为“generateSuccessfulSettlement”处理的输入。
     * @param businessCase 业务案例对象，类型为 `BusinessCaseRecord`，作为“generateSuccessfulSettlement”处理的输入。
     * @param discount 贴现对象，类型为 `DiscountRecord`，作为“generateSuccessfulSettlement”处理的输入。
     * @param outboxSequence 待发送箱sequence数值，用于方法中的计数、序号或状态判断。
     *
     * @return 返回读取、创建或更新后的 `MessageRecord` 记录。
     */
    @Transactional
    public MessageRecord generateSuccessfulSettlement(
        MessageRecord application,
        MessageRecord acceptanceResponse,
        BusinessCaseRecord businessCase,
        DiscountRecord discount,
        int outboxSequence
    ) {
        String deliveryOrderNo = paymentIdService.nextClearingOrderNo();
        SettlementPartyRecord receiver = settlementParty(
            discount.getApplicantChannelCode(),
            discount.getApplicantParticipantCode(),
            discount.getApplicantParticipantIdentifier()
        );
        SettlementPartyRecord payer = settlementParty(
            discount.getInvestorChannelCode(),
            discount.getInvestorParticipantCode(),
            discount.getInvestorParticipantIdentifier()
        );
        LocalDateTime now = LocalDateTime.now(clock);

        String applicantChannel = discount.getApplicantChannelCode();
        MessageRecord noticeToApplicant = generateNotice(
            application,
            acceptanceResponse,
            businessCase,
            discount,
            deliveryOrderNo,
            receiver,
            payer,
            applicantChannel,
            properties.isParticipantAChannel(applicantChannel) ? "EX_TO_A"
                : (properties.isExternalCallbackChannel(applicantChannel)
                    ? "EX_TO_EXT" : "EX_TO_B"),
            "GENERATED"
        );
        outboxService.enqueueToA(noticeToApplicant, outboxSequence);

        boolean sameParticipant = businessCase.getSameParticipantFlag() != null
            && businessCase.getSameParticipantFlag() == 1;
        if (!sameParticipant) {
            MessageRecord noticeToInvestor = generateNotice(
                application,
                acceptanceResponse,
                businessCase,
                discount,
                deliveryOrderNo,
                receiver,
                payer,
                discount.getInvestorChannelCode(),
                properties.isParticipantAChannel(discount.getInvestorChannelCode())
                    ? "EX_TO_A"
                    : (properties.isExternalCallbackChannel(
                        discount.getInvestorChannelCode())
                        ? "EX_TO_EXT" : "EX_TO_B"),
                properties.isExternalCallbackChannel(discount.getInvestorChannelCode())
                    ? "GENERATED" : "COMPLETED"
            );
            outboxService.enqueueToA(noticeToInvestor, outboxSequence + 1);
        }

        discountMapper.updateDiscountSettlement(
            discount.getId(),
            deliveryOrderNo,
            "SUCCEEDED",
            SUCCESS_RESULT,
            null,
            noticeToApplicant.getId(),
            now
        );
        discount.setClearingOrderNo(deliveryOrderNo);
        discount.setSettlementStatus("SUCCEEDED");
        discount.setSettlementResultCode(SUCCESS_RESULT);
        discount.setSettlementFailureCode(null);
        discount.setSettlementNoticeMessageInstanceId(noticeToApplicant.getId());
        discount.setSettlementCompletedAt(now);
        return noticeToApplicant;
    }

    /**
     * 生成回购式贴现赎回签收后的 CAS.001.002（RE4022）清算结果通知并按渠道入队 Outbox。
     *
     * @param application 赎回申请报文。
     * @param acceptanceResponse 赎回签收应答报文。
     * @param businessCase 赎回业务案例。
     * @param discount 原回购式贴现记录。
     * @param redemption 赎回记录。
     * @param outboxSequence 下行序号。
     * @return 发往原贴入人（收款方）的 CAS.001.002 报文。
     */
    @Transactional
    public MessageRecord generateSuccessfulRedemptionSettlement(
        MessageRecord application,
        MessageRecord acceptanceResponse,
        BusinessCaseRecord businessCase,
        DiscountRecord discount,
        com.finance.billsim.domain.DiscountRedemptionRecord redemption,
        int outboxSequence
    ) {
        String deliveryOrderNo = paymentIdService.nextClearingOrderNo();
        SettlementPartyRecord receiver = settlementParty(
            discount.getInvestorChannelCode(),
            discount.getInvestorParticipantCode(),
            discount.getInvestorParticipantIdentifier()
        );
        SettlementPartyRecord payer = settlementParty(
            discount.getApplicantChannelCode(),
            discount.getApplicantParticipantCode(),
            discount.getApplicantParticipantIdentifier()
        );
        MessageRecord noticeToInvestor = generateRedemptionNotice(
            application,
            acceptanceResponse,
            businessCase,
            discount,
            redemption,
            deliveryOrderNo,
            receiver,
            payer,
            discount.getInvestorChannelCode()
        );
        outboxService.enqueueToA(noticeToInvestor, outboxSequence);
        boolean sameParticipant = businessCase.getSameParticipantFlag() != null
            && businessCase.getSameParticipantFlag() == 1;
        if (!sameParticipant) {
            MessageRecord noticeToApplicant = generateRedemptionNotice(
                application,
                acceptanceResponse,
                businessCase,
                discount,
                redemption,
                deliveryOrderNo,
                receiver,
                payer,
                discount.getApplicantChannelCode()
            );
            outboxService.enqueueToA(noticeToApplicant, outboxSequence + 1);
        }
        return noticeToInvestor;
    }

    private MessageRecord generateRedemptionNotice(
        MessageRecord application,
        MessageRecord acceptanceResponse,
        BusinessCaseRecord businessCase,
        DiscountRecord discount,
        com.finance.billsim.domain.DiscountRedemptionRecord redemption,
        String deliveryOrderNo,
        SettlementPartyRecord receiver,
        SettlementPartyRecord payer,
        String targetChannelCode
    ) {
        String messageId = messageIdService.nextExchangeMessageId();
        LocalDateTime now = LocalDateTime.now(clock);
        String xml = xmlWriter.discountRedemptionCas001(
            messageId,
            now,
            deliveryOrderNo,
            redemption,
            receiver,
            payer,
            SUCCESS_RESULT
        );
        TransportHeader header = headerFactory.outgoing(
            "CAS.001.002",
            messageId,
            properties.getExchangeChannelCode(),
            targetChannelCode,
            discount.getInvestorChannelCode(),
            discount.getApplicantChannelCode(),
            "D"
        );
        String logicalDirection = properties.isParticipantAChannel(targetChannelCode)
            ? "EX_TO_A"
            : (properties.isExternalCallbackChannel(targetChannelCode)
                ? "EX_TO_EXT" : "EX_TO_B");
        String status = properties.isExternalCallbackChannel(targetChannelCode)
            ? "GENERATED" : "COMPLETED";
        Long rootMessageId = application.getRootMessageId() == null
            ? application.getId()
            : application.getRootMessageId();
        return messageRecorder.recordGenerated(
            "CAS.001.002",
            xml,
            header,
            application.getCorrelationId(),
            rootMessageId,
            acceptanceResponse == null ? application.getId() : acceptanceResponse.getId(),
            businessCase.getId(),
            "EXCHANGE",
            logicalDirection,
            status
        );
    }

    /**
     * 生成通知所需的业务对象、XML 片段或执行结果，并保存报文实例。
     *
     * <p>实现要点：保存报文实例、父子关系或业务案例关联，形成可追踪证据。
     *
     * @param application 申请对象，类型为 `MessageRecord`，作为“generateNotice”处理的输入。
     * @param acceptanceResponse 承兑应答对象，类型为 `MessageRecord`，作为“generateNotice”处理的输入。
     * @param businessCase 业务案例对象，类型为 `BusinessCaseRecord`，作为“generateNotice”处理的输入。
     * @param discount 贴现对象，类型为 `DiscountRecord`，作为“generateNotice”处理的输入。
     * @param deliveryOrderNo deliveryorderno号码。
     * @param receiver receiver对象，类型为 `SettlementPartyRecord`，作为“generateNotice”处理的输入。
     * @param payer payer对象，类型为 `SettlementPartyRecord`，作为“generateNotice”处理的输入。
     * @param targetChannelCode target相关 CPES 渠道代码。
     * @param logicalDirection logicaldirection字符串值，具体格式由对应协议字段约束。
     * @param processingStatus 处理中状态码。
     *
     * @return 返回读取、创建或更新后的 `MessageRecord` 记录。
     */
    private MessageRecord generateNotice(
        MessageRecord application,
        MessageRecord acceptanceResponse,
        BusinessCaseRecord businessCase,
        DiscountRecord discount,
        String deliveryOrderNo,
        SettlementPartyRecord receiver,
        SettlementPartyRecord payer,
        String targetChannelCode,
        String logicalDirection,
        String processingStatus
    ) {
        String messageId = messageIdService.nextExchangeMessageId();
        LocalDateTime now = LocalDateTime.now(clock);
        String xml = xmlWriter.discountCas001(
            messageId,
            now,
            deliveryOrderNo,
            discount,
            receiver,
            payer,
            SUCCESS_RESULT
        );
        TransportHeader header = headerFactory.outgoing(
            "CAS.001.002",
            messageId,
            properties.getExchangeChannelCode(),
            targetChannelCode,
            discount.getApplicantChannelCode(),
            discount.getInvestorChannelCode(),
            "D"
        );
        Long rootMessageId = application.getRootMessageId() == null
            ? application.getId()
            : application.getRootMessageId();
        return messageRecorder.recordGenerated(
            "CAS.001.002",
            xml,
            header,
            application.getCorrelationId(),
            rootMessageId,
            acceptanceResponse == null ? application.getId() : acceptanceResponse.getId(),
            businessCase.getId(),
            "EXCHANGE",
            logicalDirection,
            processingStatus
        );
    }

    /**
     * 构造结算参与方字段，分别补齐机构、主体和账户信息。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * @param channelCode CPES 参与机构渠道代码。
     * @param participantCode 参与者代码字符串值，具体格式由对应协议字段约束。
     * @param identifier 企业或参与主体的唯一识别代码。
     *
     * @return 返回读取、创建或更新后的 `SettlementPartyRecord` 记录。
     */
    private SettlementPartyRecord settlementParty(
        String channelCode,
        String participantCode,
        String identifier
    ) {
        SettlementPartyRecord party = new SettlementPartyRecord();
        party.setParticipantCode(settlementParticipantCode(channelCode, participantCode));
        EnterpriseCustomerRecord enterprise =
            subjectMapper.findEnterpriseByIdentifier(channelCode, identifier);
        if (enterprise != null) {
            party.setEnterprise(true);
            party.setParticipantName(enterprise.getCustomerName());
            party.setSocialCode(enterprise.getSocCode());
            EnterpriseSettlementAccountRecord settlement =
                subjectMapper.findActiveSettlementAccountByEnterprise(
                    enterprise.getId(),
                    channelCode
                );
            if (settlement != null) {
                party.setOpenBankId(settlement.getOpenBankId());
                party.setBankAccountNo(settlement.getAccountNo());
                party.setAccountName(settlement.getAccountName());
            }
            EnterpriseTicketAccountRecord ticketAccount =
                subjectMapper.findTicketAccount(channelCode, identifier);
            if (ticketAccount != null) {
                party.setTicketAccountNo(ticketAccount.getAccountNo());
            }
            return party;
        }

        SimulatorProperties.Participant participant =
            properties.findByChannelCode(channelCode);
        party.setEnterprise(false);
        party.setParticipantName(
            participant == null ? participantCode : participant.getName()
        );
        party.setTicketAccountNo(identifier);
        return party;
    }

    /**
     * 把企业渠道的 6 位渠道代码规范为 9 位机构参与者代码。
     *
     * <p>CAS.001.002 的 OpenBrId 只接受 9 位数字；企业账户主档中的参与者代码
     * 可能是渠道代码，先按渠道查找有效机构参与者，避免清算报文 XSD 校验失败。
     *
     * @param channelCode 渠道代码。
     * @param participantCode 原参与者代码。
     *
     * @return 返回 9 位参与者代码。
     */
    private String settlementParticipantCode(
        String channelCode,
        String participantCode
    ) {
        if (participantCode != null && participantCode.matches("[0-9]{9}")) {
            return participantCode;
        }
        for (BranchParticipantRecord branch : subjectMapper.findBranches()) {
            if (channelCode != null
                && channelCode.equals(branch.getBusinessChannelCode())
                && ("ACTIVE".equals(branch.getBranchStatus())
                    || "ST01".equals(branch.getBranchStatus()))) {
                return branch.getParticipantCode();
            }
        }
        return participantCode;
    }
}
