package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BillStateEventRecord;
import com.finance.billsim.domain.BusinessCaseRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.RecourseRecord;
import com.finance.billsim.domain.RecourseCandidate;
import com.finance.billsim.domain.RecourseResponsibilityRecord;
import com.finance.billsim.domain.RecourseSettlementRecord;
import com.finance.billsim.domain.SettlementPartyRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.RecourseMapper;
import com.finance.billsim.protocol.ParsedXmlMessage;
import com.finance.billsim.protocol.ParticipantReference;
import com.finance.billsim.protocol.ParticipantRole;
import com.finance.billsim.protocol.PaymentXmlWriter;
import com.finance.billsim.protocol.SecureXmlMessageParser;
import com.finance.billsim.protocol.XmlDeclarations;
import com.finance.billsim.protocol.SimulatorXmlWriter;
import com.finance.billsim.protocol.TransportHeader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 追索通知、同意清偿、DVP 结算和再追索关系处理。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `DATE`、`DATE_TIME`、`businessMapper`、`messageMapper`、`recourseMapper`、`responsibilityService`、`orchestrationService`、`approvalPolicyService`；主要入口包括 `RecourseService`、`startAutomaticRefusalRecourse`、`supports`、`handle`、`applySettlementDecision`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class RecourseService implements MessageHandler {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final DateTimeFormatter DATE_TIME =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS");

    private final BusinessMapper businessMapper;
    private final MessageMapper messageMapper;
    private final RecourseMapper recourseMapper;
    private final RecourseResponsibilityService responsibilityService;
    private final ApprovalOrchestrationService orchestrationService;
    private final ApprovalPolicyService approvalPolicyService;
    private final MessageRecorder messageRecorder;
    private final MessageIdService messageIdService;
    private final TransportHeaderFactory headerFactory;
    private final SimulatorXmlWriter xmlWriter;
    private final PaymentXmlWriter paymentXmlWriter;
    private final OutboxService outboxService;
    private final CommonNotificationService commonNotificationService;
    private final SecureXmlMessageParser xmlParser;
    private final DvpClearingPolicy dvpClearingPolicy;
    private final SimulatorProperties properties;
    private final BusinessDateProvider businessDateProvider;
    private final Clock clock;

    /**
     * 构造 `RecourseService` 并保存运行期协作者。注入内容包括：业务持久化接口，用于读取或写入相关表、报文持久化接口，用于读取或写入相关表、追索持久化接口，用于读取或写入相关表、责任业务组件，用于完成对应的校验、编排或持久化、orchestration业务组件，用于完成对应的校验、编排或持久化、审批policy业务组件，用于完成对应的校验、编排或持久化、留痕组件，用于保存报文、状态或协议失败现场、报文id业务组件，用于完成对应的校验、编排或持久化、传输报文头工厂，用于生成方向、参与机构和关联报文信息、XML 报文体生成组件，按 XSD 顺序构造字段、XML 报文体生成组件，按 XSD 顺序构造字段、待发送箱业务组件，用于完成对应的校验、编排或持久化、commonnotification业务组件，用于完成对应的校验、编排或持久化、协议解析组件，负责把报文安全转换为统一字段模型、properties对象，类型为 `SimulatorProperties`，作为“RecourseService”处理的输入、统一业务时钟，测试可注入固定时间
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param businessMapper 业务持久化接口，用于读取或写入相关表。
     * @param messageMapper 报文持久化接口，用于读取或写入相关表。
     * @param recourseMapper 追索持久化接口，用于读取或写入相关表。
     * @param responsibilityService 责任业务组件，用于完成对应的校验、编排或持久化。
     * @param orchestrationService orchestration业务组件，用于完成对应的校验、编排或持久化。
     * @param approvalPolicyService 审批policy业务组件，用于完成对应的校验、编排或持久化。
     * @param messageRecorder 留痕组件，用于保存报文、状态或协议失败现场。
     * @param messageIdService 报文id业务组件，用于完成对应的校验、编排或持久化。
     * @param headerFactory 传输报文头工厂，用于生成方向、参与机构和关联报文信息。
     * @param xmlWriter XML 报文体生成组件，按 XSD 顺序构造字段。
     * @param paymentXmlWriter XML 报文体生成组件，按 XSD 顺序构造字段。
     * @param outboxService 待发送箱业务组件，用于完成对应的校验、编排或持久化。
     * @param commonNotificationService commonnotification业务组件，用于完成对应的校验、编排或持久化。
     * @param xmlParser 协议解析组件，负责把报文安全转换为统一字段模型。
     * @param properties properties对象，类型为 `SimulatorProperties`，作为“RecourseService”处理的输入。
     * @param businessDateProvider 票交所业务日期提供者。
     * @param clock 统一业务时钟，测试可注入固定时间。
     */
    public RecourseService(
        BusinessMapper businessMapper,
        MessageMapper messageMapper,
        RecourseMapper recourseMapper,
        RecourseResponsibilityService responsibilityService,
        ApprovalOrchestrationService orchestrationService,
        ApprovalPolicyService approvalPolicyService,
        MessageRecorder messageRecorder,
        MessageIdService messageIdService,
        TransportHeaderFactory headerFactory,
        SimulatorXmlWriter xmlWriter,
        PaymentXmlWriter paymentXmlWriter,
        OutboxService outboxService,
        CommonNotificationService commonNotificationService,
        SecureXmlMessageParser xmlParser,
        DvpClearingPolicy dvpClearingPolicy,
        SimulatorProperties properties,
        BusinessDateProvider businessDateProvider,
        Clock clock
    ) {
        this.businessMapper = businessMapper;
        this.messageMapper = messageMapper;
        this.recourseMapper = recourseMapper;
        this.responsibilityService = responsibilityService;
        this.orchestrationService = orchestrationService;
        this.approvalPolicyService = approvalPolicyService;
        this.messageRecorder = messageRecorder;
        this.messageIdService = messageIdService;
        this.headerFactory = headerFactory;
        this.xmlWriter = xmlWriter;
        this.paymentXmlWriter = paymentXmlWriter;
        this.outboxService = outboxService;
        this.commonNotificationService = commonNotificationService;
        this.xmlParser = xmlParser;
        this.dvpClearingPolicy = dvpClearingPolicy;
        this.properties = properties;
        this.businessDateProvider = businessDateProvider;
        this.clock = clock;
    }

    /**
     * 按业务不变量处理`startAutomaticRefusalRecourse`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：按目标 XSD 的节点顺序拼接业务主体、参与者、票据和签名占位字段。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param bill 票据对象，类型为 `BillRecord`，作为“startAutomaticRefusalRecourse”处理的输入。
     *
     * @return 返回规范化后的字符串结果。
     */
    @Transactional
    public String startAutomaticRefusalRecourse(
        MessageRecord source,
        BillRecord bill
    ) {
        List<RecourseRecord> existing = recourseMapper.findRecoursesForApplicant(
            bill.getId(),
            bill.getCurrentHolderParticipantCode()
        );
        for (RecourseRecord recourse : existing) {
            if ("BC14".equals(recourse.getRecourseType())
                && ("NOTIFIED".equals(recourse.getRecourseStatus())
                    || "SETTLEMENT_PENDING".equals(recourse.getRecourseStatus()))) {
                return "REFUSAL_RECOURSE_ALREADY_ACTIVE";
            }
        }
        BusinessCaseRecord refusalCase = businessMapper.findBusinessCaseById(
            source.getBusinessCaseId()
        );
        orchestrationService.transitionBill(
            source,
            bill,
            refusalCase,
            "已到期",
            "托收在途",
            bill.getTransferabilityMark(),
            bill.getCurrentHolderParticipantCode(),
            bill.getCurrentHolderParticipantIdentifier(),
            bill.getCurrentHolderChannelCode(),
            "PROMPT_PAYMENT_REFUSED",
            "payment-refusal"
        );

        String messageId = properties.getParticipantA().getChannelCode().equals(
            bill.getCurrentHolderChannelCode()
        )
            ? messageIdService.nextParticipantAMessageId()
            : messageIdService.nextVirtualBMessageId();
        LocalDateTime now = LocalDateTime.now(clock);
        String body = XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + "<MsgId><Id>" + messageId + "</Id><CreDtTm>"
            + DATE_TIME.format(now) + "</CreDtTm></MsgId>"
            + "<RecerInf>"
            + SampleParticipantXml.enterprise(
                bill.getCurrentHolderChannelCode(),
                bill.getCurrentHolderParticipantIdentifier()
            )
            + "</RecerInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + "<DraftBasicInf><CdNo>" + bill.getPackageNo() + "</CdNo>"
            + "<CdRange>" + String.format(
                "%012d,%012d",
                bill.getRangeStartNo(),
                bill.getRangeEndNo()
            )
            + "</CdRange><CdAmt Ccy=\"CNY\">"
            + bill.getFaceAmount().setScale(2, BigDecimal.ROUND_HALF_UP)
            + "</CdAmt><StdAmt Ccy=\"CNY\">0.01</StdAmt></DraftBasicInf>"
            + "<BusiInf><Dt>" + businessDateProvider.currentDate()
            + "</Dt><BusiCategory>BC14</BusiCategory>"
            + "<Note>提示付款拒付后自动发起</Note></BusiInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        TransportHeader header = headerFactory.outgoing(
            "NES.012.001",
            messageId,
            bill.getCurrentHolderChannelCode(),
            properties.getExchangeChannelCode(),
            bill.getCurrentHolderChannelCode(),
            properties.getExchangeChannelCode(),
            "U"
        );
        MessageRecord automatic = messageRecorder.recordGenerated(
            "NES.012.001",
            body,
            header,
            source.getCorrelationId(),
            source.getRootMessageId() == null ? source.getId() : source.getRootMessageId(),
            source.getId(),
            null,
            "AUTOMATION",
            "A_TO_EXCHANGE",
            "RECEIVED"
        );
        return handle(
            automatic,
            xmlParser.parse(body.getBytes(StandardCharsets.UTF_8)),
            "NES.012.001"
        );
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
        return "NES.012.001".equals(messageCode)
            || "NES.013.001".equals(messageCode);
    }

    /**
     * 分发 NES012 追索通知和 NES013 同意清偿。业务校验失败时生成 CIM001 拒绝确认，并保留可用于定位责任链或清偿区间的业务错误码。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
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
        try {
            if ("NES.012.001".equals(originalMessageCode)) {
                return notifyRecourse(source, request);
            }
            if ("NES.013.001".equals(originalMessageCode)) {
                return applySettlement(source, request);
            }
            throw new BusinessValidationException(
                "RECOURSE_MESSAGE_UNSUPPORTED",
                "不支持的追索报文：" + originalMessageCode
            );
        } catch (BusinessValidationException exception) {
            orchestrationService.generateFailureConfirmation(
                source,
                request,
                orchestrationService.channelCode(source.getSenderParticipantCode()),
                exception.getCode() + ": " + exception.getMessage()
            );
            return "rejected: " + exception.getCode() + ": " + exception.getMessage();
        }
    }

    /**
     * 创建追索业务案例、责任链和确认/转发/详情报文。方法锁定票据后把流通标志置为处理中，并保存票据原状态供拒绝或撤销时恢复。
     *
     * <p>实现要点：先校验输入、业务主体、票据状态或权限，失败时停止处理；使用行锁或锁定查询取得当前业务记录，为并发状态变更建立一致性基础；按 0.01 元标准金额和包含端点的子票区间规则处理金融数值；把新建记录写入数据库并保留业务关联。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String notifyRecourse(MessageRecord source, ParsedXmlMessage request) {
        // 锁住票据主档，确保责任解析和“处理中”状态切换基于同一票据快照。
        BillRecord bill = orchestrationService.lockBillByPackageAndSubrange(
            request.getPackageNo(),
            request.getSubrange()
        );
        validateRecourseNotice(request, bill);
        ParticipantReference recourser = requireParticipant(
            request,
            ParticipantRole.RECOURSER,
            "RECOURSER_MISSING"
        );
        String recourserParticipantCode = participantCode(recourser.getChannelCode());
        boolean holderCodeMatch = bill.getCurrentHolderParticipantCode() != null
            && (bill.getCurrentHolderParticipantCode().equals(recourserParticipantCode)
                || (bill.getCurrentHolderParticipantCode().equals(recourser.getChannelCode())
                    && recourser.getChannelCode().equals(bill.getCurrentHolderChannelCode())));
        boolean holderIdMatch = bill.getCurrentHolderParticipantIdentifier() == null
            || recourser.getIdentifier() == null
            || bill.getCurrentHolderParticipantIdentifier().equals(recourser.getIdentifier());
        if (!holderCodeMatch || !holderIdMatch) {
            throw new BusinessValidationException(
                "RECOURSER_NOT_HOLDER",
                "追索人必须是当前持票人"
            );
        }
        RecourseResponsibilityService.Resolution responsibility =
            responsibilityService.resolve(
                bill,
                recourserParticipantCode,
                recourser.getIdentifier(),
                request.getParticipant(ParticipantRole.RECOURSEE)
            );
        RecourseCandidate recoursee = responsibility.getSelected();
        String recourseeParticipantCode = recoursee.getParticipantCode();

        RecourseRecord previous = recourseMapper.findLatestSettledRecourseForApplicant(
            bill.getId(),
            recourserParticipantCode
        );
        if (previous != null && !previous.getRecourseType().equals(request.getBusinessCategory())) {
            throw new BusinessValidationException(
                "RECOURSE_TYPE_MISMATCH",
                "再追索类型必须与首次追索一致"
            );
        }

        // 每次追索通知对应一个独立业务案例，后续同意清偿复用该案例推进审批。
        BusinessCaseRecord businessCase = orchestrationService.openCase(
            source,
            "RECOURSE",
            "RECOURSE:" + bill.getPackageNo() + ":" + request.getMessageId(),
            recoursee.getChannelCode()
        );
        RecourseRecord record = new RecourseRecord();
        record.setBusinessCaseId(businessCase.getId());
        record.setApplicationMessageInstanceId(source.getId());
        record.setBillId(bill.getId());
        record.setPackageNo(bill.getPackageNo());
        record.setSubrange(request.getSubrange());
        record.setRecourseAmount(request.getPackageAmount());
        record.setStandardAmount(BillAmountRules.STANDARD_AMOUNT);
        record.setRecourseType(request.getBusinessCategory());
        record.setRecourserChannelCode(recourser.getChannelCode());
        record.setRecourserParticipantCode(recourserParticipantCode);
        record.setRecourserIdentifier(recourser.getIdentifier());
        record.setRecourseeChannelCode(recoursee.getChannelCode());
        record.setRecourseeParticipantCode(recourseeParticipantCode);
        record.setRecourseeIdentifier(recoursee.getIdentifier());
        record.setPreviousRecourseId(previous == null ? null : previous.getId());
        record.setOriginalBillStatus(bill.getBillStatus());
        record.setOriginalCirculationFlag(bill.getCirculationFlag());
        record.setRecourseStatus("NOTIFIED");
        recourseMapper.insertRecourse(record);
        insertResponsibility(
            record,
            0,
            "RECOURSER",
            recourser.getChannelCode(),
            recourserParticipantCode,
            recourser.getIdentifier(),
            "CURRENT"
        );
        // 本次对象标记 NOTIFIED，其余合法候选保留 ELIGIBLE，供后续依次追索。
        int chainLevel = 1;
        for (RecourseCandidate candidate : responsibility.getCandidates()) {
            insertResponsibility(
                record,
                chainLevel++,
                candidate.getPartyRole(),
                candidate.getChannelCode(),
                candidate.getParticipantCode(),
                candidate.getIdentifier(),
                recoursee.getParticipantCode().equals(candidate.getParticipantCode())
                    && recoursee.getIdentifier().equals(candidate.getIdentifier())
                    ? "NOTIFIED"
                    : "ELIGIBLE"
            );
        }

        // 附录6第65/73行：追索通知受理后票据流通标志转为追索中（TF0402）。
        orchestrationService.transitionBill(
            source,
            bill,
            businessCase,
            bill.getBillStatus(),
            "追索中",
            bill.getTransferabilityMark(),
            bill.getCurrentHolderParticipantCode(),
            bill.getCurrentHolderParticipantIdentifier(),
            bill.getCurrentHolderChannelCode(),
            "RECOURSE_NOTIFIED",
            "exchange-simulator"
        );
        orchestrationService.generateReceiptConfirmation(
            source,
            request,
            recoursee.getChannelCode(),
            previous == null ? "追索通知已受理" : "再追索通知已受理"
        );
        orchestrationService.generateForwardAndDetail(
            source,
            request,
            bill,
            businessCase,
            recoursee.getChannelCode(),
            false
        );
        orchestrationService.updateBusinessCase(
            businessCase,
            "RECOURSE_NOTIFIED",
            "WAIT_RECOURSE_SETTLEMENT"
        );
        orchestrationService.markProcessed(
            source,
            "APPLICATION_ACCEPTED",
            previous == null ? "RECOURSE_NOTIFIED" : "RE_RECOURSE_NOTIFIED",
            properties.getSuccessCode()
        );
        return previous == null ? "recourse notified" : "re-recourse notified";
    }

    /**
     * 根据 OrgnlMsgId 关联原追索，校验同意清偿申请人和本次区间，记录清偿关系，并把对话路由切换到追索人 A 等待人工应答。
     *
     * <p>实现要点：先校验输入、业务主体、票据状态或权限，失败时停止处理；使用行锁或锁定查询取得当前业务记录，为并发状态变更建立一致性基础；按 0.01 元标准金额和包含端点的子票区间规则处理金融数值；把新建记录写入数据库并保留业务关联；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突；保存报文实例、父子关系或业务案例关联，形成可追踪证据。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String applySettlement(MessageRecord source, ParsedXmlMessage request) {
        // 同意清偿必须通过 OrgnlMsgId 关联到原始追索通知，避免跨票据清偿。
        if (request.getOriginalMessageId() == null) {
            throw new BusinessValidationException(
                "ORIGINAL_RECOURSE_MISSING",
                "同意清偿申请必须关联原追索通知"
            );
        }
        MessageRecord application = messageMapper.findByMessageId(
            request.getOriginalMessageId()
        );
        if (application == null || !"NES.012.001".equals(application.getMessageCode())) {
            throw new BusinessValidationException(
                "ORIGINAL_RECOURSE_NOT_FOUND",
                "原追索通知不存在"
            );
        }
        RecourseRecord initialRecourse =
            recourseMapper.findRecourseByApplicationMessageInstanceId(application.getId());
        if (initialRecourse == null) {
            throw new BusinessValidationException(
                "RECOURSE_CASE_NOT_FOUND",
                "追索业务关系不存在"
            );
        }
        // 与 CIM.002/CIM.004 保持一致，先锁 sim_business_case 再复核追索状态并锁 sim_bill，
        // 避免与并发撤回产生状态覆盖或 AB-BA 死锁。
        BusinessCaseRecord businessCase =
            businessMapper.findBusinessCaseByIdForUpdate(initialRecourse.getBusinessCaseId());
        if (businessCase == null
            || "CANCELED".equals(businessCase.getBusinessStatus())
            || "COMPLETED".equals(businessCase.getBusinessStatus())) {
            throw new BusinessValidationException(
                "RECOURSE_STATUS_INVALID",
                "当前追索状态不允许发起同意清偿"
            );
        }
        RecourseRecord recourse =
            recourseMapper.findRecourseByApplicationMessageInstanceId(application.getId());
        if (recourse == null
            || (!"NOTIFIED".equals(recourse.getRecourseStatus())
                && !"SETTLEMENT_PENDING".equals(recourse.getRecourseStatus()))) {
            throw new BusinessValidationException(
                "RECOURSE_STATUS_INVALID",
                "当前追索状态不允许发起同意清偿"
            );
        }

        Long rootMessageId = application.getRootMessageId() == null
            ? application.getId()
            : application.getRootMessageId();
        // 同意清偿加入原追索对话链，页面可一次复盘完整追索过程。
        messageMapper.associateConversation(
            source.getId(),
            application.getCorrelationId(),
            rootMessageId,
            recourse.getBusinessCaseId()
        );
        source.setCorrelationId(application.getCorrelationId());
        source.setRootMessageId(rootMessageId);
        source.setBusinessCaseId(recourse.getBusinessCaseId());

        ParticipantReference applicant = requireParticipant(
            request,
            ParticipantRole.RECOURSEE,
            "SETTLEMENT_APPLICANT_MISSING"
        );
        boolean applicantCodeMatch = recourse.getRecourseeParticipantCode().equals(
            participantCode(applicant.getChannelCode())
        );
        boolean applicantIdMatch = recourse.getRecourseeIdentifier() == null
            || applicant.getIdentifier() == null
            || recourse.getRecourseeIdentifier().equals(applicant.getIdentifier());
        if (!applicantCodeMatch || !applicantIdMatch) {
            throw new BusinessValidationException(
                "SETTLEMENT_APPLICANT_MISMATCH",
                "同意清偿申请人必须与原被追索人一致"
            );
        }

        BillRecord bill = orchestrationService.lockBillByIdOrPackage(
            recourse.getBillId(),
            recourse.getPackageNo()
        );
        if (bill == null) {
            throw new BusinessValidationException("BILL_NOT_FOUND", "追索票据不存在");
        }
        if (isTrue(bill.getFrozenFlag()) || isTrue(bill.getStopPaymentFlag())) {
            throw new BusinessValidationException(
                "BILL_FROZEN_OR_STOPPED",
                "冻结或止付票据不能办理追索同意清偿"
            );
        }
        validateSettlement(request, recourse);

        RecourseSettlementRecord latest =
            recourseMapper.findSettlementByBusinessCaseId(recourse.getBusinessCaseId());
        if (latest != null && "APPLIED".equals(latest.getSettlementStatus())) {
            throw new BusinessValidationException(
                "SETTLEMENT_ALREADY_PENDING",
                "已有待应答的追索同意清偿申请"
            );
        }

        RecourseSettlementRecord settlement = new RecourseSettlementRecord();
        settlement.setBusinessCaseId(recourse.getBusinessCaseId());
        settlement.setApplicationMessageInstanceId(source.getId());
        settlement.setRecourseId(recourse.getId());
        settlement.setBillId(bill.getId());
        settlement.setPackageNo(bill.getPackageNo());
        settlement.setSubrange(request.getSubrange());
        settlement.setSettlementAmount(
            request.getSettlementAmount() == null
                ? request.getPackageAmount()
                : request.getSettlementAmount()
        );
        settlement.setStandardAmount(BillAmountRules.STANDARD_AMOUNT);
        settlement.setSettlementMode(request.getSettlementMode());
        settlement.setClearingType(request.getClearingType());
        settlement.setBusinessDate(request.getBusinessDate());
        settlement.setSettlementDate(request.getSettlementDate());
        settlement.setApplicantChannelCode(applicant.getChannelCode());
        settlement.setApplicantParticipantCode(participantCode(applicant.getChannelCode()));
        settlement.setApplicantIdentifier(applicant.getIdentifier());
        settlement.setAccountName(request.getPaymentAccountName());
        settlement.setAccountNo(request.getPaymentAccountNo());
        settlement.setAccountBranchId(request.getPaymentOpenBranchId());
        settlement.setSettlementStatus("APPLIED");
        String clearingOutcome = request.getExtensions().get("ClearingOutcome");
        if (clearingOutcome == null || clearingOutcome.trim().isEmpty()) {
            clearingOutcome = dvpClearingPolicy.consumeOutcomeForRecourse();
        }
        if (!PaymentClearingService.SUCCEEDED.equals(clearingOutcome)
            && !PaymentClearingService.FAILED.equals(clearingOutcome)) {
            throw new BusinessValidationException(
                "RECOURSE_CLEARING_OUTCOME_INVALID",
                "追索 DVP 模拟结果必须为 SUCCEEDED 或 FAILED"
            );
        }
        settlement.setSimulatedClearingOutcome(clearingOutcome);
        recourseMapper.insertSettlement(settlement);
        recourseMapper.updateRecourseStatus(
            recourse.getId(),
            "SETTLEMENT_PENDING",
            null
        );
        recourse.setRecourseStatus("SETTLEMENT_PENDING");

        // 同意清偿后应答方切换为原追索人；同机构标志按申请人与追索人的实际渠道比较。
        boolean sameParticipant = applicant.getChannelCode().equals(
            recourse.getRecourserChannelCode()
        );
        businessMapper.updateBusinessCaseResponseRouting(
            businessCase.getId(),
            recourse.getRecourserParticipantCode(),
            sameParticipant ? 1 : 0
        );
        businessCase.setCounterpartyParticipantCode(
            recourse.getRecourserParticipantCode()
        );
        businessCase.setSameParticipantFlag(sameParticipant ? 1 : 0);
        generateReceiptTo(
            source,
            request,
            applicant.getChannelCode(),
            "追索同意清偿申请已受理",
            recourse.getBusinessCaseId()
        );
        orchestrationService.generateForwardAndDetail(
            source,
            request,
            bill,
            businessCase,
            recourse.getRecourserChannelCode(),
            sameParticipant
        );
        orchestrationService.updateBusinessCase(
            businessCase,
            "ACCEPTANCE_PENDING",
            "WAIT_RECOURSER_RESPONSE"
        );
        ApprovalDecision decision = approvalPolicyService.plan(
            source,
            request,
            "RECOURSE_SETTLEMENT",
            businessCase,
            recourse.getRecourserChannelCode(),
            sameParticipant
        );
        if (!decision.isImmediate()) {
            orchestrationService.markProcessed(
                source,
                "APPLICATION_ACCEPTED",
                "RECOURSE_SETTLEMENT_APPLIED",
                properties.getSuccessCode()
            );
            return "recourse settlement waiting for recourser response";
        }
        boolean accepted = decision.isAccepted();
        ApprovalOrchestrationService.VirtualApprovalResult response =
            orchestrationService.generateVirtualApproval(
                source,
                request,
                businessCase,
                recourse.getRecourserChannelCode(),
                recourse.getRecourserIdentifier(),
                "RECOURSE_SETTLEMENT_ACCEPT",
                "RECOURSE_SETTLEMENT:" + request.getMessageId(),
                accepted,
                "追索人同意清偿签收成功",
                "模拟追索人拒绝清偿"
            );
        String resultCode = applySettlementDecision(
            source,
            settlement,
            bill,
            businessCase,
            accepted,
            false,
            response.getFinalResponse().getId(),
            settlement.getSimulatedClearingOutcome()
        );
        boolean clearingFailed = "RECOURSE_CLEARING_FAILED".equals(resultCode);
        orchestrationService.updateBusinessCase(
            businessCase,
            accepted && !clearingFailed ? "COMPLETED" : "REJECTED",
            resultCode
        );
        orchestrationService.markProcessed(
            source,
            accepted && !clearingFailed ? "COMPLETED" : "REJECTED",
            resultCode,
            accepted && !clearingFailed
                ? properties.getSuccessCode()
                : properties.getRejectCode()
        );
        return accepted && !clearingFailed
            ? "recourse settlement accepted"
            : "recourse settlement rejected: " + resultCode;
    }

    /**
     * 撤回尚未完成清偿的追索通知（NES.012.001），恢复票据原状态与原流通标志。
     *
     * @param source 撤销报文实例。
     * @param recourse 追索记录。
     * @param bill 关联票据主档。
     * @param businessCase 关联业务案例。
     * @return 结果码。
     */
    @Transactional
    public String cancelRecourseNotice(
        MessageRecord source,
        RecourseRecord recourse,
        BillRecord bill,
        BusinessCaseRecord businessCase
    ) {
        String restoreStatus = recourse.getOriginalBillStatus() == null
            ? bill.getBillStatus()
            : recourse.getOriginalBillStatus();
        String restoreFlag = recourse.getOriginalCirculationFlag() == null
            ? ("已到期".equals(restoreStatus) ? "托收在途" : "可流通")
            : recourse.getOriginalCirculationFlag();
        orchestrationService.transitionBill(
            source,
            bill,
            businessCase,
            restoreStatus,
            restoreFlag,
            bill.getTransferabilityMark(),
            bill.getCurrentHolderParticipantCode(),
            bill.getCurrentHolderParticipantIdentifier(),
            bill.getCurrentHolderChannelCode(),
            "RECOURSE_CANCELED",
            "recourse-cancel"
        );
        recourseMapper.updateRecourseStatus(
            recourse.getId(),
            "CANCELED",
            source == null ? null : source.getId()
        );
        return "RECOURSE_CANCELED";
    }

    /**
     * 应用追索人对同意清偿的最终应答。全额 DVP 成功后结清票据；部分清偿只更新本次区间关系；拒绝或撤销恢复原票据状态，并保持未清偿部分可以继续追索。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系；按 0.01 元标准金额和包含端点的子票区间规则处理金融数值；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param settlement 结算对象，类型为 `RecourseSettlementRecord`，作为“applySettlementDecision”处理的输入。
     * @param bill 票据对象，类型为 `BillRecord`，作为“applySettlementDecision”处理的输入。
     * @param businessCase 业务案例对象，类型为 `BusinessCaseRecord`，作为“applySettlementDecision”处理的输入。
     * @param accepted 业务对手方是否接受当前申请。
     * @param canceled 是否canceled的开关。
     * @param responseMessageInstanceId 应答相关报文实例数据库主键。
     * @param clearingOutcome 清算结果，用于模拟成功或失败分支。
     *
     * @return 返回规范化后的字符串结果。
     */
    @Transactional
    public String applySettlementDecision(
        MessageRecord source,
        RecourseSettlementRecord settlement,
        BillRecord bill,
        BusinessCaseRecord businessCase,
        boolean accepted,
        boolean canceled,
        Long responseMessageInstanceId,
        String clearingOutcome
    ) {
        RecourseRecord recourse = recourseMapper.findRecourseById(settlement.getRecourseId());
        if (accepted
            && "ST01".equals(settlement.getSettlementMode())
            && PaymentClearingService.FAILED.equals(clearingOutcome)) {
            return failSettlement(
                source,
                settlement,
                recourse,
                bill,
                businessCase,
                responseMessageInstanceId
            );
        }
        if (accepted) {
            // 区间等于原追索区间才是全额清偿；较短区间只结清本次部分。
            boolean fullSettlement = settlement.getSubrange().equals(recourse.getSubrange());
            boolean closesBill = isClosingDebtor(recourse, settlement);
            if (fullSettlement && closesBill) {
                orchestrationService.transitionBill(
                    source,
                    bill,
                    businessCase,
                    "已结清",
                    "已结束",
                    bill.getTransferabilityMark(),
                    settlement.getApplicantParticipantCode(),
                    settlement.getApplicantIdentifier(),
                    settlement.getApplicantChannelCode(),
                    "RECOURSE_SETTLED",
                    "recourse-settlement"
                );
                businessMapper.markBillSettled(bill.getId());
                bill.setSettledFlag(1);
            } else if (fullSettlement) {
                // 非出票人、承兑人清偿后票据不结束，权属转给清偿人以便继续再追索。
                String nextBillStatus = "BC14".equals(recourse.getRecourseType())
                    ? "已到期"
                    : normalizeRecourseBillStatus(recourse.getOriginalBillStatus());
                orchestrationService.transitionBill(
                    source,
                    bill,
                    businessCase,
                    nextBillStatus,
                    "追索中",
                    bill.getTransferabilityMark(),
                    settlement.getApplicantParticipantCode(),
                    settlement.getApplicantIdentifier(),
                    settlement.getApplicantChannelCode(),
                    "RECOURSE_SETTLED_TO_NEXT_RECOURSER",
                    "recourse-settlement"
                );
            } else {
                orchestrationService.transitionBill(
                    source,
                    bill,
                    businessCase,
                    normalizeRecourseBillStatus(bill.getBillStatus()),
                    "追索中",
                    bill.getTransferabilityMark(),
                    bill.getCurrentHolderParticipantCode(),
                    bill.getCurrentHolderParticipantIdentifier(),
                    bill.getCurrentHolderChannelCode(),
                    "RECOURSE_PARTIALLY_SETTLED",
                    "recourse-settlement"
                );
            }
            recourseMapper.updateRecourseStatus(
                recourse.getId(),
                fullSettlement ? "SETTLED" : "PARTIALLY_SETTLED",
                responseMessageInstanceId
            );
            recourseMapper.updateResponsibilitySettlement(
                recourse.getId(),
                settlement.getApplicantParticipantCode(),
                fullSettlement ? "PAID" : "PARTIALLY_PAID",
                settlement.getSettlementAmount()
            );
            recourseMapper.updateSettlementDecision(
                settlement.getId(),
                fullSettlement ? "COMPLETED" : "PARTIALLY_SETTLED",
                responseMessageInstanceId,
                null,
                null
            );
            if (!fullSettlement) {
                splitPartiallySettledRange(
                    source,
                    businessCase,
                    recourse,
                    bill,
                    settlement,
                    closesBill
                );
            }
            // 追索业务只支持 DVP，应答通过后必须生成结算结果通知。
            generateClearingResult(
                source,
                settlement,
                recourse,
                fullSettlement,
                "R20",
                null
            );
            commonNotificationService.notifyBillChange(
                source,
                bill,
                businessCase == null ? null : businessCase.getId(),
                "AR04",
                settlement.getApplicantChannelCode(),
                settlement.getApplicantIdentifier(),
                null,
                "追索同意清偿及DVP清算成功",
                "清偿人同意清偿",
                "recourse-settlement:" + settlement.getId(),
                recourseChangeTargets(recourse, settlement, bill)
            );
            return fullSettlement
                ? "RECOURSE_SETTLED"
                : "RECOURSE_PARTIALLY_SETTLED";
        }

        recourseMapper.updateSettlementDecision(
            settlement.getId(),
            canceled ? "CANCELED" : "REJECTED",
            responseMessageInstanceId,
            canceled ? "CANCELED" : properties.getRejectCode(),
            canceled ? "追索同意清偿申请已撤销" : "追索人拒绝同意清偿申请"
        );
        recourseMapper.updateRecourseStatus(
            recourse.getId(),
            "NOTIFIED",
            responseMessageInstanceId
        );
        // 附录6第69/71/72/77/79/81行：同意清偿被拒绝或撤销不结束追索，流通标志保持追索中。
        String targetBillStatus = "BC14".equals(recourse.getRecourseType())
            ? "已到期"
            : normalizeRecourseBillStatus(recourse.getOriginalBillStatus());
        orchestrationService.transitionBill(
            source,
            bill,
            businessCase,
            targetBillStatus,
            "追索中",
            bill.getTransferabilityMark(),
            bill.getCurrentHolderParticipantCode(),
            bill.getCurrentHolderParticipantIdentifier(),
            bill.getCurrentHolderChannelCode(),
            canceled ? "RECOURSE_SETTLEMENT_CANCELED" : "RECOURSE_SETTLEMENT_REJECTED",
            "recourse-response"
        );
        return canceled
            ? "RECOURSE_SETTLEMENT_CANCELED"
            : "RECOURSE_SETTLEMENT_REJECTED";
    }

    /**
     * 处理结算的拒绝、撤销、回滚或状态恢复分支。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param settlement 结算对象，类型为 `RecourseSettlementRecord`，作为“failSettlement”处理的输入。
     * @param recourse 追索对象，类型为 `RecourseRecord`，作为“failSettlement”处理的输入。
     * @param bill 票据对象，类型为 `BillRecord`，作为“failSettlement”处理的输入。
     * @param businessCase 业务案例对象，类型为 `BusinessCaseRecord`，作为“failSettlement”处理的输入。
     * @param responseMessageInstanceId 应答相关报文实例数据库主键。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String failSettlement(
        MessageRecord source,
        RecourseSettlementRecord settlement,
        RecourseRecord recourse,
        BillRecord bill,
        BusinessCaseRecord businessCase,
        Long responseMessageInstanceId
    ) {
        String failureCode = "SF02";
        String failureReason = "追索 DVP 资金账户余额不足，清算失败";
        recourseMapper.updateSettlementDecision(
            settlement.getId(),
            "CLEARING_FAILED",
            responseMessageInstanceId,
            failureCode,
            failureReason
        );
        recourseMapper.updateRecourseStatus(
            recourse.getId(),
            "CLEARING_FAILED",
            responseMessageInstanceId
        );
        recourseMapper.updateResponsibilitySettlement(
            recourse.getId(),
            settlement.getApplicantParticipantCode(),
            "CLEARING_FAILED",
            BigDecimal.ZERO
        );
        // 附录6第69/77行：同意清偿清算失败不退出追索流程，流通标志保持追索中。
        String targetBillStatus = "BC14".equals(recourse.getRecourseType())
            ? "已到期"
            : normalizeRecourseBillStatus(recourse.getOriginalBillStatus());
        orchestrationService.transitionBill(
            source,
            bill,
            businessCase,
            targetBillStatus,
            "追索中",
            bill.getTransferabilityMark(),
            recourse.getRecourserParticipantCode(),
            recourse.getRecourserIdentifier(),
            recourse.getRecourserChannelCode(),
            "RECOURSE_CLEARING_FAILED",
            "recourse-clearing"
        );
        generateClearingResult(
            source,
            settlement,
            recourse,
            false,
            "R21",
            failureCode
        );
        return "RECOURSE_CLEARING_FAILED";
    }

    /**
     * 计算追索清偿成功后 CIM.019/AR04 的通知对象。
     *
     * <p>实现要点：规范要求向追索通知中的其他被追索人发送清偿结果；若承兑人既不是追索人
     * 也不是本次清偿人，还要向承兑人发送。本次清偿人自己和追索人不接收该通知。
     *
     * @param recourse 追索记录。
     * @param settlement 本次同意清偿记录。
     * @param bill 票据快照，提供承兑人渠道。
     *
     * @return 返回去重后的通知渠道数组；没有符合条件的接收方时返回空数组。
     */
    private String[] recourseChangeTargets(
        RecourseRecord recourse,
        RecourseSettlementRecord settlement,
        BillRecord bill
    ) {
        List<String> targets = new java.util.ArrayList<String>();
        for (RecourseResponsibilityRecord responsibility :
            recourseMapper.findResponsibilities(recourse.getId())) {
            if (!"NOTIFIED".equals(responsibility.getLiabilityStatus())) {
                continue;
            }
            if (sameParty(
                responsibility.getParticipantCode(),
                responsibility.getSubjectIdentifier(),
                settlement.getApplicantParticipantCode(),
                settlement.getApplicantIdentifier()
            )) {
                continue;
            }
            addTarget(targets, responsibility.getChannelCode());
        }
        if (!sameParty(
            bill.getAcceptorParticipantCode(),
            bill.getAcceptorParticipantIdentifier(),
            recourse.getRecourserParticipantCode(),
            recourse.getRecourserIdentifier()
        ) && !sameParty(
            bill.getAcceptorParticipantCode(),
            bill.getAcceptorParticipantIdentifier(),
            settlement.getApplicantParticipantCode(),
            settlement.getApplicantIdentifier()
        )) {
            addTarget(targets, bill.getAcceptorChannelCode());
        }
        return targets.toArray(new String[targets.size()]);
    }

    /**
     * 比较两个业务主体是否为同一参与者下的同一主体。
     *
     * @param leftParticipant 左侧参与者代码。
     * @param leftIdentifier 左侧主体识别代码。
     * @param rightParticipant 右侧参与者代码。
     * @param rightIdentifier 右侧主体识别代码。
     *
     * @return 参与者代码和主体识别代码都相同时返回 `true`。
     */
    private boolean sameParty(
        String leftParticipant,
        String leftIdentifier,
        String rightParticipant,
        String rightIdentifier
    ) {
        return leftParticipant != null
            && leftParticipant.equals(rightParticipant)
            && leftIdentifier != null
            && leftIdentifier.equals(rightIdentifier);
    }

    /**
     * 向通知目标列表追加非空且未重复的渠道。
     *
     * @param targets 通知目标列表。
     * @param channel 待追加渠道。
     */
    private void addTarget(List<String> targets, String channel) {
        if (channel == null || channel.trim().isEmpty()) {
            return;
        }
        String normalized = channel.trim();
        if (!targets.contains(normalized)) {
            targets.add(normalized);
        }
    }

    /**
     * 判断`isClosingDebtor`条件并返回布尔结论，不修改任何业务状态。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param recourse 追索对象，类型为 `RecourseRecord`，作为“isClosingDebtor”处理的输入。
     * @param settlement 结算对象，类型为 `RecourseSettlementRecord`，作为“isClosingDebtor”处理的输入。
     *
     * @return 条件成立或目标命中时返回 `true`，否则返回 `false`。
     */
    private boolean isClosingDebtor(
        RecourseRecord recourse,
        RecourseSettlementRecord settlement
    ) {
        for (RecourseResponsibilityRecord responsibility :
            recourseMapper.findResponsibilities(recourse.getId())) {
            if (responsibility.getParticipantCode().equals(
                    settlement.getApplicantParticipantCode()
                )
                && responsibility.getSubjectIdentifier().equals(
                    settlement.getApplicantIdentifier()
                )
                && ("ACCEPTOR".equals(responsibility.getPartyRole())
                    || "DRAWER".equals(responsibility.getPartyRole()))) {
                return true;
            }
        }
        return false;
    }

    /**
     * 按业务不变量处理`splitPartiallySettledRange`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：计算并写入新的业务状态、流通标志、持票人或限制字段；按 0.01 元标准金额和包含端点的子票区间规则处理金融数值；把新建记录写入数据库并保留业务关联。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param businessCase 业务案例对象，类型为 `BusinessCaseRecord`，作为“splitPartiallySettledRange”处理的输入。
     * @param bill 票据对象，类型为 `BillRecord`，作为“splitPartiallySettledRange”处理的输入。
     * @param settlement 结算对象，类型为 `RecourseSettlementRecord`，作为“splitPartiallySettledRange”处理的输入。
     */
    private void splitPartiallySettledRange(
        MessageRecord source,
        BusinessCaseRecord businessCase,
        RecourseRecord recourse,
        BillRecord bill,
        RecourseSettlementRecord settlement,
        boolean closesBill
    ) {
        String[] billRange = String.format(
            "%012d,%012d",
            bill.getRangeStartNo(),
            bill.getRangeEndNo()
        ).split(",");
        String[] settledRange = settlement.getSubrange().split(",");
        long billStart = Long.parseLong(billRange[0]);
        long billEnd = Long.parseLong(billRange[1]);
        long settledStart = Long.parseLong(settledRange[0]);
        long settledEnd = Long.parseLong(settledRange[1]);
        if (billStart != settledStart || settledEnd >= billEnd) {
            throw new IllegalStateException("部分清偿拆票区间不连续");
        }
        BigDecimal remainingAmount =
            bill.getFaceAmount().subtract(settlement.getSettlementAmount());
        if (remainingAmount.signum() <= 0) {
            throw new IllegalStateException("部分清偿后的剩余票据金额必须大于零");
        }

        BillRecord settledBill = copyBill(bill);
        settledBill.setParentBillId(bill.getId());
        // 记录拆出该清偿子票的业务案例，供票据对话链定位拆票步骤和来源区间。
        settledBill.setSplitBusinessCaseId(businessCase.getId());
        settledBill.setRangeStartNo(settledStart);
        settledBill.setRangeEndNo(settledEnd);
        settledBill.setFaceAmount(settlement.getSettlementAmount());
        settledBill.setCurrentHolderParticipantCode(settlement.getApplicantParticipantCode());
        settledBill.setCurrentHolderParticipantIdentifier(settlement.getApplicantIdentifier());
        settledBill.setCurrentHolderChannelCode(settlement.getApplicantChannelCode());
        if (closesBill) {
            settledBill.setBillStatus("已结清");
            settledBill.setCirculationFlag("已结束");
            settledBill.setSettledFlag(1);
        } else {
            // 非承兑人/出票人部分清偿：子票权属转交清偿人并保持“追索中”，允许继续向其前手再追索。
            String nextStatus = "BC14".equals(recourse.getRecourseType())
                ? "已到期"
                : normalizeRecourseBillStatus(recourse.getOriginalBillStatus());
            settledBill.setBillStatus(nextStatus);
            settledBill.setCirculationFlag("追索中");
            settledBill.setSettledFlag(0);
        }
        settledBill.setVersionNo(0L);
        businessMapper.insertBill(settledBill);

        Long oldEnd = bill.getRangeEndNo();
        bill.setRangeStartNo(settledEnd + 1);
        bill.setRangeEndNo(oldEnd);
        bill.setFaceAmount(remainingAmount);
        if (businessMapper.updateBillRangeAndAmount(bill) != 1) {
            throw new IllegalStateException("部分清偿拆票并发更新失败");
        }
        bill.setVersionNo(bill.getVersionNo() + 1);

        BillStateEventRecord event = new BillStateEventRecord();
        event.setBillId(bill.getId());
        event.setBusinessCaseId(businessCase.getId());
        event.setTriggerMessageInstanceId(source.getId());
        event.setEventType("RECOURSE_PARTIAL_SPLIT");
        event.setOldBillStatus(bill.getBillStatus());
        event.setNewBillStatus(bill.getBillStatus());
        event.setOldCirculationFlag(bill.getCirculationFlag());
        event.setNewCirculationFlag(bill.getCirculationFlag());
        event.setOldHolderParticipantCode(bill.getCurrentHolderParticipantCode());
        event.setNewHolderParticipantCode(bill.getCurrentHolderParticipantCode());
        event.setEventTime(LocalDateTime.now(clock));
        event.setOperatorType("SYSTEM");
        event.setOperatorId("recourse-settlement");
        businessMapper.insertBillStateEvent(event);
    }

    /**
     * 按业务不变量处理`copyBill`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：计算并写入新的业务状态、流通标志、持票人或限制字段。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     *
     * @return 返回读取、创建或更新后的 `BillRecord` 记录。
     */
    private BillRecord copyBill(BillRecord source) {
        BillRecord copy = new BillRecord();
        copy.setPackageNo(source.getPackageNo());
        copy.setOriginalPackageNo(source.getOriginalPackageNo());
        copy.setParentBillId(source.getParentBillId());
        copy.setMediaCode(source.getMediaCode());
        copy.setBillType(source.getBillType());
        copy.setBillSource(source.getBillSource());
        copy.setStandardAmount(source.getStandardAmount());
        copy.setIssueDate(source.getIssueDate());
        copy.setDueDate(source.getDueDate());
        copy.setRiskStatus(source.getRiskStatus());
        copy.setTransferabilityMark(source.getTransferabilityMark());
        copy.setCurrentHolderParticipantCode(source.getCurrentHolderParticipantCode());
        copy.setCurrentHolderParticipantIdentifier(
            source.getCurrentHolderParticipantIdentifier()
        );
        copy.setCurrentHolderChannelCode(source.getCurrentHolderChannelCode());
        copy.setDrawerParticipantCode(source.getDrawerParticipantCode());
        copy.setDrawerParticipantIdentifier(source.getDrawerParticipantIdentifier());
        copy.setDrawerChannelCode(source.getDrawerChannelCode());
        copy.setAcceptorParticipantCode(source.getAcceptorParticipantCode());
        copy.setAcceptorParticipantIdentifier(source.getAcceptorParticipantIdentifier());
        copy.setAcceptorChannelCode(source.getAcceptorChannelCode());
        copy.setPayeeParticipantCode(source.getPayeeParticipantCode());
        copy.setPayeeParticipantIdentifier(source.getPayeeParticipantIdentifier());
        copy.setPayeeChannelCode(source.getPayeeChannelCode());
        copy.setSplitFlag(source.getSplitFlag());
        copy.setFrozenFlag(source.getFrozenFlag());
        copy.setStopPaymentFlag(source.getStopPaymentFlag());
        copy.setSettledFlag(0);
        copy.setVersionNo(0L);
        return copy;
    }

    /**
     * 生成清算结果所需的业务对象、XML 片段或执行结果，并保存报文实例、登记下行任务。
     *
     * <p>实现要点：按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突；保存报文实例、父子关系或业务案例关联，形成可追踪证据；登记下行 Outbox 任务并记录目标渠道、幂等键和报文字节。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param settlement 结算对象，类型为 `RecourseSettlementRecord`，作为“generateClearingResult”处理的输入。
     * @param recourse 追索对象，类型为 `RecourseRecord`，作为“generateClearingResult”处理的输入。
     * @param fullSettlement 是否完整结算的开关。
     * @param resultCode 结果代码字符串值，具体格式由对应协议字段约束。
     * @param failureCode 失败代码字符串值，具体格式由对应协议字段约束。
     */
    private void generateClearingResult(
        MessageRecord source,
        RecourseSettlementRecord settlement,
        RecourseRecord recourse,
        boolean fullSettlement,
        String resultCode,
        String failureCode
    ) {
        String messageId = messageIdService.nextExchangeMessageId();
        SettlementPartyRecord receiver = party(
            recourse.getRecourserParticipantCode(),
            recourse.getRecourserIdentifier()
        );
        SettlementPartyRecord payer = party(
            settlement.getApplicantParticipantCode(),
            settlement.getApplicantIdentifier()
        );
        String xml = paymentXmlWriter.recourseCas001(
            messageId,
            LocalDateTime.now(clock),
            settlement,
            receiver,
            payer,
            resultCode,
            failureCode
        );
        String recourserChannel = recourse.getRecourserChannelCode();
        TransportHeader header = headerFactory.outgoing(
            "CAS.001.002",
            messageId,
            properties.getExchangeChannelCode(),
            recourserChannel,
            recourserChannel,
            recourse.getRecourseeChannelCode(),
            "D"
        );
        MessageRecord notice = messageRecorder.recordGenerated(
            "CAS.001.002",
            xml,
            header,
            source.getCorrelationId(),
            source.getRootMessageId(),
            source.getId(),
            source.getBusinessCaseId(),
            "EXCHANGE",
            properties.isParticipantAChannel(recourserChannel) ? "EX_TO_A"
                : (properties.isExternalCallbackChannel(recourserChannel)
                    ? "EX_TO_EXT" : "EX_TO_B"),
            "GENERATED"
        );
        outboxService.enqueueToA(notice, 7);
        recourseMapper.updateSettlementClearing(
            settlement.getId(),
            failureCode == null
                ? (fullSettlement ? "COMPLETED" : "PARTIALLY_SETTLED")
                : "CLEARING_FAILED",
            notice.getId()
        );
    }

    /**
     * 校验追索通知的金额、完整持有区间、追索类型、日期、冻结状态和再追索类型一致性。
     *
     * <p>实现要点：先校验输入、业务主体、票据状态或权限，失败时停止处理；按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param bill 票据对象，类型为 `BillRecord`，作为“validateRecourseNotice”处理的输入。
     */
    private void validateRecourseNotice(ParsedXmlMessage request, BillRecord bill) {
        if (bill == null) {
            throw new BusinessValidationException("BILL_NOT_FOUND", "追索票据不存在");
        }
        if (!"ME02".equals(bill.getMediaCode())) {
            throw new BusinessValidationException("MEDIA_NOT_CPES", "仅支持 CPES 电票");
        }
        if (!"BC14".equals(request.getBusinessCategory())
            && !"BC15".equals(request.getBusinessCategory())) {
            throw new BusinessValidationException(
                "RECOURSE_TYPE_INVALID",
                "追索业务种类必须为 BC14 拒付追索或 BC15 非拒付追索"
            );
        }
        if (request.getBusinessDate() == null
            || !businessDateProvider.currentDate().equals(request.getBusinessDate())) {
            throw new BusinessValidationException(
                "BUSINESS_DATE_INVALID",
                "追索业务日期必须为当前系统工作日期"
            );
        }
        if (isTrue(bill.getSettledFlag())
            || "已结清".equals(bill.getBillStatus())
            || "已终止".equals(bill.getBillStatus())) {
            throw new BusinessValidationException(
                "BILL_ALREADY_SETTLED",
                "已结清或已终止票据不能发起追索"
            );
        }
        if (isTrue(bill.getFrozenFlag())
            || isTrue(bill.getStopPaymentFlag())
            || (bill.getRiskStatus() != null && !"RS00".equals(bill.getRiskStatus()))) {
            throw new BusinessValidationException(
                "BILL_FROZEN_OR_STOPPED",
                "冻结、止付或风险票据不能发起追索"
            );
        }
        if ("BC14".equals(request.getBusinessCategory())) {
            boolean dishonoredStandard = "已到期".equals(bill.getBillStatus())
                && ("托收在途".equals(bill.getCirculationFlag())
                    || "追索中".equals(bill.getCirculationFlag()));
            boolean dishonoredLegacy = "已拒付".equals(bill.getBillStatus());
            if (!dishonoredStandard && !dishonoredLegacy) {
                throw new BusinessValidationException(
                    "BILL_NOT_DISHONORED",
                    "拒付追索要求票据处于已到期且托收在途或追索中状态"
                );
            }
        }
        if ("BC15".equals(request.getBusinessCategory())) {
            if (!request.getBusinessDate().isBefore(bill.getDueDate())) {
                throw new BusinessValidationException(
                    "NON_DISHONOR_RECOURSE_AFTER_DUE",
                    "非拒付追索必须在票面到期日前发起"
                );
            }
            boolean validStatus = "已收票".equals(bill.getBillStatus());
            boolean validFlag = "可流通".equals(bill.getCirculationFlag())
                || "不可转让".equals(bill.getCirculationFlag())
                || "已质押".equals(bill.getCirculationFlag())
                || "追索中".equals(bill.getCirculationFlag());
            if (!validStatus || !validFlag) {
                throw new BusinessValidationException(
                    "BILL_STATUS_INVALID",
                    "非拒付追索要求票据处于已收票且可流通/不可转让/已质押/追索中状态"
                );
            }
        }
        if (bill.getRangeStartNo() == null || bill.getRangeEndNo() == null) {
            throw new BusinessValidationException(
                "RECOURSE_SPLIT_BILL_REQUIRED",
                "追索通知必须使用可识别子票区间的 CPES 电票"
            );
        }
        String currentRange = String.format(
            "%012d,%012d",
            bill.getRangeStartNo(),
            bill.getRangeEndNo()
        );
        if (!currentRange.equals(request.getSubrange())) {
            throw new BusinessValidationException(
                "RECOURSE_SUBRANGE_MISMATCH",
                "追索通知必须提交当前持有的完整子票区间"
            );
        }
        if (request.getPackageAmount() == null
            || request.getPackageAmount().compareTo(bill.getFaceAmount()) != 0) {
            throw new BusinessValidationException(
                "RECOURSE_AMOUNT_MISMATCH",
                "追索金额必须等于当前持有票据金额"
            );
        }
        BillAmountRules.validateStandardAmount(request.getStandardAmount());
        if (BillAmountRules.amountForRange(request.getSubrange())
            .compareTo(request.getPackageAmount()) != 0) {
            throw new BusinessValidationException(
                "SUBRANGE_AMOUNT_MISMATCH",
                "追索子票区间与金额不匹配"
            );
        }
    }

    /**
     * 校验同意清偿只能使用 DVP、区间从原追索起点开始、金额等于本次包含端点的区间合计，并确认 SetAmt 只承担本次部分或全部清偿金额。
     *
     * <p>实现要点：先校验输入、业务主体、票据状态或权限，失败时停止处理；按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param recourse 追索对象，类型为 `RecourseRecord`，作为“validateSettlement”处理的输入。
     */
    private void validateSettlement(
        ParsedXmlMessage request,
        RecourseRecord recourse
    ) {
        if (request.getBusinessDate() == null
            || !businessDateProvider.currentDate().equals(request.getBusinessDate())) {
            throw new BusinessValidationException(
                "SETTLEMENT_DATE_INVALID",
                "同意清偿业务日期必须为当前系统工作日期"
            );
        }
        if (request.getSettlementDate() == null
            || request.getSettlementDate().isBefore(businessDateProvider.currentDate())) {
            throw new BusinessValidationException(
                "SETTLEMENT_DATE_INVALID",
                "结算日期不得早于当前工作日期"
            );
        }
        if (!"ST01".equals(request.getSettlementMode())
            && !"ST02".equals(request.getSettlementMode())) {
            throw new BusinessValidationException(
                "SETTLEMENT_MODE_INVALID",
                "追索同意清偿结算方式必须为 ST01 DVP 或 ST02 FOP"
            );
        }
        if (!"CT01".equals(request.getClearingType())) {
            throw new BusinessValidationException(
                "CLEARING_TYPE_INVALID",
                "追索同意清偿仅支持 CT01 全额清算"
            );
        }
        if (request.getSubrange() == null) {
            throw new BusinessValidationException(
                "SETTLEMENT_SUBRANGE_MISSING",
                "同意清偿必须填写子票区间"
            );
        }
        // 同意清偿必须从原追索区间起点开始，只能缩短截止序号形成部分清偿。
        String[] recourseRange = recourse.getSubrange().split(",");
        String[] settlementRange = request.getSubrange().split(",");
        if (settlementRange.length != 2
            || !recourseRange[0].equals(settlementRange[0])
            || Long.parseLong(settlementRange[1]) > Long.parseLong(recourseRange[1])) {
            throw new BusinessValidationException(
                "SETTLEMENT_SUBRANGE_INVALID",
                "同意清偿区间必须以追索区间起点开始且不得超过追索区间"
            );
        }
        BigDecimal expected = BillAmountRules.amountForRange(request.getSubrange());
        if (request.getPackageAmount() == null
            || request.getPackageAmount().compareTo(expected) != 0) {
            throw new BusinessValidationException(
                "SETTLEMENT_AMOUNT_MISMATCH",
                "同意清偿金额必须等于子票区间一分钱单位合计"
            );
        }
        BillAmountRules.validateStandardAmount(request.getStandardAmount());
        // DVP 实付金额校验的是本次部分清偿金额，而不是原追索通知的整包金额。
        // FOP 为线下清算，票交所不控制结算金额与票据金额相等，允许不填或按实际填写。
        if ("ST01".equals(request.getSettlementMode())
            && (request.getSettlementAmount() == null
                || request.getSettlementAmount().compareTo(expected) != 0)) {
            throw new BusinessValidationException(
                "DVP_SETTLEMENT_AMOUNT_INVALID",
                "DVP 结算金额必须等于票据金额"
            );
        }
        if ("ST02".equals(request.getSettlementMode())
            && request.getSettlementAmount() != null
            && request.getSettlementAmount().signum() < 0) {
            throw new BusinessValidationException(
                "FOP_SETTLEMENT_AMOUNT_INVALID",
                "FOP 结算金额不得为负数"
            );
        }
    }

    /**
     * 校验参与者涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。
     *
     * <p>实现要点：检查关键分支；约束不满足时直接抛出带错误码的异常。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param role 报文参与者业务角色。
     * @param errorCode error代码字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回 `ParticipantReference` 类型的处理结果。
     */
    private ParticipantReference requireParticipant(
        ParsedXmlMessage request,
        ParticipantRole role,
        String errorCode
    ) {
        ParticipantReference participant = request.getParticipant(role);
        if (participant == null
            || participant.getChannelCode() == null
            || participant.getIdentifier() == null) {
            throw new BusinessValidationException(
                errorCode,
                "缺少" + role + "参与者信息"
            );
        }
        return participant;
    }

    /**
     * 新增责任记录，并补齐主键、时间或状态等持久化字段。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值；把新建记录写入数据库并保留业务关联。
     *
     * @param recourse 追索对象，类型为 `RecourseRecord`，作为“insertResponsibility”处理的输入。
     * @param chainLevel chainlevel数值，用于方法中的计数、序号或状态判断。
     * @param partyRole 参与方role字符串值，具体格式由对应协议字段约束。
     * @param channelCode CPES 参与机构渠道代码。
     * @param participantCode 参与者代码字符串值，具体格式由对应协议字段约束。
     * @param identifier 企业或参与主体的唯一识别代码。
     * @param status 需要写入或查询的业务状态。
     */
    private void insertResponsibility(
        RecourseRecord recourse,
        int chainLevel,
        String partyRole,
        String channelCode,
        String participantCode,
        String identifier,
        String status
    ) {
        RecourseResponsibilityRecord responsibility = new RecourseResponsibilityRecord();
        responsibility.setRecourseId(recourse.getId());
        responsibility.setBillId(recourse.getBillId());
        responsibility.setChainLevel(chainLevel);
        responsibility.setPartyRole(partyRole);
        responsibility.setChannelCode(channelCode);
        responsibility.setParticipantCode(participantCode);
        responsibility.setSubjectIdentifier(identifier);
        responsibility.setLiabilityStatus(status);
        responsibility.setSettledAmount(BigDecimal.ZERO);
        recourseMapper.insertResponsibility(responsibility);
    }

    /**
     * 生成受理至所需的业务对象、XML 片段或执行结果，并保存报文实例、登记下行任务。
     *
     * <p>实现要点：保存报文实例、父子关系或业务案例关联，形成可追踪证据；登记下行 Outbox 任务并记录目标渠道、幂等键和报文字节。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param receiverChannel 接收报文的参与机构渠道代码。
     * @param note 业务处理说明或审批意见。
     * @param businessCaseId 业务案例主键。
     */
    private void generateReceiptTo(
        MessageRecord source,
        ParsedXmlMessage request,
        String receiverChannel,
        String note,
        Long businessCaseId
    ) {
        String messageId = messageIdService.nextExchangeMessageId();
        String xml = xmlWriter.cim001(
            messageId,
            LocalDateTime.now(clock),
            request.getMessageId(),
            request.getMessageCreatedAt(),
            properties.getSuccessCode(),
            note,
            null
        );
        TransportHeader header = headerFactory.outgoing(
            "CIM.001.002",
            messageId,
            properties.getExchangeChannelCode(),
            receiverChannel,
            receiverChannel,
            properties.getExchangeChannelCode(),
            "D"
        );
        MessageRecord confirmation = messageRecorder.recordGenerated(
            "CIM.001.002",
            xml,
            header,
            source.getCorrelationId(),
            source.getRootMessageId(),
            source.getId(),
            businessCaseId,
            "EXCHANGE",
            properties.getParticipantA().getChannelCode().equals(receiverChannel)
                ? "EX_TO_A"
                : (properties.isExternalCallbackChannel(receiverChannel)
                    ? "EX_TO_EXT" : "EX_TO_B"),
            "GENERATED"
        );
        if (properties.isExternalCallbackChannel(receiverChannel)) {
            outboxService.enqueueToA(confirmation, 1);
        }
    }

    /**
     * 组装追索报文中发起方或接收方的机构与主体字段。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param participantCode 参与者代码字符串值，具体格式由对应协议字段约束。
     * @param identifier 企业或参与主体的唯一识别代码。
     *
     * @return 返回读取、创建或更新后的 `SettlementPartyRecord` 记录。
     */
    private SettlementPartyRecord party(String participantCode, String identifier) {
        SettlementPartyRecord party = new SettlementPartyRecord();
        party.setEnterprise(false);
        party.setParticipantCode(participantCode);
        party.setParticipantName(identifier);
        party.setTicketAccountNo(identifier);
        return party;
    }

    /**
     * 根据当前机构、渠道或业务类别解析并返回参与者代码。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param channelCode CPES 参与机构渠道代码。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String participantCode(String channelCode) {
        return orchestrationService.participantCode(channelCode);
    }

    /**
     * 将追索过程涉及的票据状态规范化为附录6标准状态。
     *
     * <p>实现要点：历史遗留的“已拒付”统一归并到“已到期”（CS04），空值回退为“已收票”（CS03），
     * 避免非标准状态继续写入票据主档。
     *
     * @param status 原始票据状态名称。
     *
     * @return 规范化后的标准票据状态名称。
     */
    private String normalizeRecourseBillStatus(String status) {
        if (status == null || status.trim().isEmpty()) {
            return "已收票";
        }
        if ("已拒付".equals(status)) {
            return "已到期";
        }
        return status;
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
        return value != null && value != 0;
    }
}
