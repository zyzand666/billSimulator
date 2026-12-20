package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.Cim018Notification;
import com.finance.billsim.domain.Cim019Notification;
import com.finance.billsim.domain.CommonNotificationRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.CommonNotificationMapper;
import com.finance.billsim.protocol.CommonNotificationXmlWriter;
import com.finance.billsim.protocol.TransportHeader;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * CIM.018/CIM.019 通用通知的场景映射、幂等编排和事务性下行登记服务。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `NT_TYPES`、`AR_REASONS`、`notificationMapper`、`xmlWriter`、`messageRecorder`、`headerFactory`、`outboxService`、`messageIdService`；主要入口包括 `CommonNotificationService`、`notifyBillChange`、`notifyBusiness`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class CommonNotificationService {
    public static final String CIM018 = "CIM.018.001";
    public static final String CIM019 = "CIM.019.001";

    private static final Set<String> NT_TYPES = new HashSet<String>(Arrays.asList(
        "NT01", "NT02", "NT03", "NT04", "NT05", "NT06",
        "NT07", "NT08", "NT09", "NT10", "NT11", "NT12"
    ));
    private static final Set<String> AR_REASONS = new HashSet<String>(Arrays.asList(
        "AR01", "AR02", "AR03", "AR04", "AR05", "AR06", "AR07", "AR08",
        "AR09", "AR10", "AR11", "AR12", "AR13", "AR14", "AR15"
    ));

    private final CommonNotificationMapper notificationMapper;
    private final CommonNotificationXmlWriter xmlWriter;
    private final MessageRecorder messageRecorder;
    private final TransportHeaderFactory headerFactory;
    private final OutboxService outboxService;
    private final MessageIdService messageIdService;
    private final SimulatorProperties properties;
    private final BusinessDateProvider businessDateProvider;
    private final Clock clock;

    /**
     * 构造 `CommonNotificationService` 并保存运行期协作者。注入内容包括：notification持久化接口，用于读取或写入相关表、XML 报文体生成组件，按 XSD 顺序构造字段、留痕组件，用于保存报文、状态或协议失败现场、传输报文头工厂，用于生成方向、参与机构和关联报文信息、待发送箱业务组件，用于完成对应的校验、编排或持久化、报文id业务组件，用于完成对应的校验、编排或持久化、properties对象，类型为 `SimulatorProperties`，作为“CommonNotificationService”处理的输入、统一业务时钟，测试可注入固定时间
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param notificationMapper notification持久化接口，用于读取或写入相关表。
     * @param xmlWriter XML 报文体生成组件，按 XSD 顺序构造字段。
     * @param messageRecorder 留痕组件，用于保存报文、状态或协议失败现场。
     * @param headerFactory 传输报文头工厂，用于生成方向、参与机构和关联报文信息。
     * @param outboxService 待发送箱业务组件，用于完成对应的校验、编排或持久化。
     * @param messageIdService 报文id业务组件，用于完成对应的校验、编排或持久化。
     * @param properties properties对象，类型为 `SimulatorProperties`，作为“CommonNotificationService”处理的输入。
     * @param businessDateProvider 票交所业务日期提供者。
     * @param clock 统一业务时钟，测试可注入固定时间。
     */
    public CommonNotificationService(
        CommonNotificationMapper notificationMapper,
        CommonNotificationXmlWriter xmlWriter,
        MessageRecorder messageRecorder,
        TransportHeaderFactory headerFactory,
        OutboxService outboxService,
        MessageIdService messageIdService,
        SimulatorProperties properties,
        BusinessDateProvider businessDateProvider,
        Clock clock
    ) {
        this.notificationMapper = notificationMapper;
        this.xmlWriter = xmlWriter;
        this.messageRecorder = messageRecorder;
        this.headerFactory = headerFactory;
        this.outboxService = outboxService;
        this.messageIdService = messageIdService;
        this.properties = properties;
        this.businessDateProvider = businessDateProvider;
        this.clock = clock;
    }

    /**
     * 按业务不变量处理`notifyBillChange`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param bill 票据对象，类型为 `BillRecord`，作为“notifyBillChange”处理的输入。
     * @param businessCaseId 业务案例主键。
     * @param reason 拒绝、失败或状态恢复原因。
     * @param actorChannelCode actor相关 CPES 渠道代码。
     * @param actorIdentifier actor相关主体识别代码。
     * @param changeType change类型代码。
     * @param note1 note1字符串值，具体格式由对应协议字段约束。
     * @param note2 note2字符串值，具体格式由对应协议字段约束。
     * @param idempotencyBase idempotencybase字符串值，具体格式由对应协议字段约束。
     * @param targetChannels targetchannels对象，类型为 `String...`，作为“notifyBillChange”处理的输入。
     *
     * @return 返回报文记录结果列表；空集合表示查询成功但无匹配记录。
     */
    @Transactional
    public List<MessageRecord> notifyBillChange(
        MessageRecord source,
        BillRecord bill,
        Long businessCaseId,
        String reason,
        String actorChannelCode,
        String actorIdentifier,
        String changeType,
        String note1,
        String note2,
        String idempotencyBase,
        String... targetChannels
    ) {
        return notifyBillChange(
            source,
            bill,
            businessCaseId,
            reason,
            actorChannelCode,
            actorIdentifier,
            changeType,
            note1,
            note2,
            businessDateProvider.currentDate(),
            idempotencyBase,
            targetChannels
        );
    }

    /**
     * 按指定业务日期生成票据信息变更通知。
     *
     * <p>实现要点：日终补跑必须使用日终业务日期写入 `DrftStsAltrnInf/Dt`，不能使用系统当前日期；
     * 其余字段、幂等和通知目标规则与默认重载一致。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param bill 票据对象，类型为 `BillRecord`，作为“notifyBillChange”处理的输入。
     * @param businessCaseId 业务案例主键。
     * @param reason 拒绝、失败或状态恢复原因。
     * @param actorChannelCode actor相关 CPES 渠道代码。
     * @param actorIdentifier actor相关主体识别代码。
     * @param changeType change类型代码。
     * @param note1 note1字符串值，具体格式由对应协议字段约束。
     * @param note2 note2字符串值，具体格式由对应协议字段约束。
     * @param businessDate 日终业务日期，写入变更通知的 `Dt`。
     * @param idempotencyBase idempotencybase字符串值，具体格式由对应协议字段约束。
     * @param targetChannels targetchannels对象，类型为 `String...`，作为“notifyBillChange”处理的输入。
     *
     * @return 返回报文记录结果列表；空集合表示查询成功但无匹配记录。
     */
    @Transactional
    public List<MessageRecord> notifyBillChange(
        MessageRecord source,
        BillRecord bill,
        Long businessCaseId,
        String reason,
        String actorChannelCode,
        String actorIdentifier,
        String changeType,
        String note1,
        String note2,
        LocalDate businessDate,
        String idempotencyBase,
        String... targetChannels
    ) {
        requireScenario(AR_REASONS, reason, "AR");
        if (bill == null) {
            throw new BusinessValidationException(
                "COMMON_NOTIFICATION_BILL_REQUIRED",
                "票据信息变更通知必须关联票据"
            );
        }
        List<MessageRecord> generated = new ArrayList<MessageRecord>();
        for (String targetChannel : uniqueChannels(targetChannels)) {
            String key = idempotencyKey(
                CIM019,
                reason,
                idempotencyBase,
                targetChannel
            );
            CommonNotificationRecord control = reserve(
                key,
                CIM019,
                reason,
                source,
                bill.getId(),
                businessCaseId,
                targetChannel
            );
            if (control == null) {
                continue;
            }
            Cim019Notification notification = cim019Fields(
                bill,
                reason,
                actorChannelCode,
                actorIdentifier,
                changeType,
                note1,
                note2,
                businessDate
            );
            String xml = xmlWriter.cim019(notification);
            MessageRecord message = record(
                CIM019,
                xml,
                source,
                businessCaseId,
                targetChannel
            );
            markGenerated(control, message);
            generated.add(message);
        }
        return generated;
    }

    /**
     * 按业务不变量处理`notifyBusiness`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param bill 票据对象，类型为 `BillRecord`，作为“notifyBusiness”处理的输入。
     * @param notificationType notification类型代码。
     * @param clearanceReason clearancereason字符串值，具体格式由对应协议字段约束。
     * @param signUpMark signup标记字符串值，具体格式由对应协议字段约束。
     * @param settlementResult 结算结果，表示业务处理结果。
     * @param resultCode 结果代码字符串值，具体格式由对应协议字段约束。
     * @param approvalOpinion 审批opinion字符串值，具体格式由对应协议字段约束。
     * @param note 业务处理说明或审批意见。
     * @param idempotencyBase idempotencybase字符串值，具体格式由对应协议字段约束。
     * @param targetChannels targetchannels对象，类型为 `String...`，作为“notifyBusiness”处理的输入。
     *
     * @return 返回报文记录结果列表；空集合表示查询成功但无匹配记录。
     */
    @Transactional
    public List<MessageRecord> notifyBusiness(
        MessageRecord source,
        BillRecord bill,
        String notificationType,
        String clearanceReason,
        String signUpMark,
        String settlementResult,
        String resultCode,
        String approvalOpinion,
        String note,
        String idempotencyBase,
        String... targetChannels
    ) {
        return notifyBusiness(
            source,
            bill,
            notificationType,
            clearanceReason,
            signUpMark,
            settlementResult,
            resultCode,
            approvalOpinion,
            note,
            businessDateProvider.currentDate(),
            idempotencyBase,
            targetChannels
        );
    }

    /**
     * 按指定业务日期生成通用业务通知。
     *
     * <p>实现要点：日终补跑必须使用日终业务日期写入 `NtInf/Dt`，不能使用系统当前日期；
     * 其余字段与幂等逻辑和默认重载一致。来源报文若是 CIM.018 通知，则取它引用的原报文
     * 标识和创建时间，保证 NT05 的 `OrgnlMsgId` 指向真正的提示付款申请。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param bill 票据对象，类型为 `BillRecord`，作为“notifyBusiness”处理的输入。
     * @param notificationType notification类型代码。
     * @param clearanceReason clearancereason字符串值，具体格式由对应协议字段约束。
     * @param signUpMark signup标记字符串值，具体格式由对应协议字段约束。
     * @param settlementResult 结算结果，表示业务处理结果。
     * @param resultCode 结果代码字符串值，具体格式由对应协议字段约束。
     * @param approvalOpinion 审批opinion字符串值，具体格式由对应协议字段约束。
     * @param note 业务处理说明或审批意见。
     * @param businessDate 日终业务日期，写入通知的 `Dt`。
     * @param idempotencyBase idempotencybase字符串值，具体格式由对应协议字段约束。
     * @param targetChannels targetchannels对象，类型为 `String...`，作为“notifyBusiness”处理的输入。
     *
     * @return 返回报文记录结果列表；空集合表示查询成功但无匹配记录。
     */
    @Transactional
    public List<MessageRecord> notifyBusiness(
        MessageRecord source,
        BillRecord bill,
        String notificationType,
        String clearanceReason,
        String signUpMark,
        String settlementResult,
        String resultCode,
        String approvalOpinion,
        String note,
        LocalDate businessDate,
        String idempotencyBase,
        String... targetChannels
    ) {
        requireScenario(NT_TYPES, notificationType, "NT");
        if (source == null) {
            throw new BusinessValidationException(
                "COMMON_NOTIFICATION_SOURCE_REQUIRED",
                "通用业务通知必须关联原业务报文"
            );
        }
        List<MessageRecord> generated = new ArrayList<MessageRecord>();
        for (String targetChannel : uniqueChannels(targetChannels)) {
            String key = idempotencyKey(
                CIM018,
                notificationType,
                idempotencyBase,
                targetChannel
            );
            CommonNotificationRecord control = reserve(
                key,
                CIM018,
                notificationType,
                source,
                bill == null ? null : bill.getId(),
                source.getBusinessCaseId(),
                targetChannel
            );
            if (control == null) {
                continue;
            }
            Cim018Notification notification = new Cim018Notification();
            notification.setMessageId(messageIdService.nextExchangeMessageId());
            notification.setCreatedAt(LocalDateTime.now(clock));
            boolean sourceIsNotification = CIM018.equals(source.getMessageCode());
            notification.setOriginalMessageId(
                sourceIsNotification && source.getOriginalMessageId() != null
                    ? source.getOriginalMessageId()
                    : source.getMessageId()
            );
            notification.setOriginalCreatedAt(
                sourceIsNotification && source.getOriginalCreatedAt() != null
                    ? source.getOriginalCreatedAt()
                    : source.getMessageCreatedAt()
            );
            notification.setNotificationType(notificationType);
            notification.setBusinessDate(
                businessDate == null ? businessDateProvider.currentDate() : businessDate
            );
            notification.setClearanceReason(clearanceReason);
            notification.setSignUpMark(signUpMark);
            notification.setSettlementResult(settlementResult);
            notification.setResultCode(resultCode);
            notification.setApprovalOpinion(approvalOpinion);
            notification.setNote(truncate(note, 150));
            normalizeNotificationFields(notification);
            applyBillSnapshot(notification, bill);
            String xml = xmlWriter.cim018(notification);
            MessageRecord message = record(
                CIM018,
                xml,
                source,
                source.getBusinessCaseId(),
                targetChannel
            );
            markGenerated(control, message);
            generated.add(message);
        }
        return generated;
    }

    /**
     * 按 CIM.018 报文说明收敛各通知类型的可选字段，避免调用方写错签收标识或结算结果。
     *
     * <p>实现要点：NT04/NT05/NT09/NT11/NT12 的应答结果标识固定为拒绝 `SU01`，NT10 固定为同意
     * `SU00`；NT04/NT05 必须填写结果代码，NT10/NT11/NT12 必须填写结算结果，NT06/NT07/NT08
     * 必须填写清退原因。非适用字段会被清空，不允许把上一场景的字段串到当前通知。
     *
     * <p>失败语义：必填字段缺失时抛出 BusinessValidationException，阻止生成不完整报文。
     *
     * @param notification 待生成的通用业务通知字段集合。
     */
    private void normalizeNotificationFields(Cim018Notification notification) {
        String type = notification.getNotificationType();
        if ("NT04".equals(type)
            || "NT05".equals(type)
            || "NT09".equals(type)
            || "NT11".equals(type)
            || "NT12".equals(type)) {
            notification.setSignUpMark("SU01");
        } else if ("NT10".equals(type)) {
            notification.setSignUpMark("SU00");
        } else {
            notification.setSignUpMark(null);
        }

        boolean needsResultCode = "NT04".equals(type) || "NT05".equals(type);
        boolean needsSettlementResult = "NT10".equals(type)
            || "NT11".equals(type)
            || "NT12".equals(type);
        boolean needsClearanceReason = "NT06".equals(type)
            || "NT07".equals(type)
            || "NT08".equals(type);

        if (!needsResultCode) {
            notification.setResultCode(null);
        } else if (isBlank(notification.getResultCode())) {
            throw new BusinessValidationException(
                "COMMON_NOTIFICATION_RESULT_CODE_REQUIRED",
                type + " 通知必须填写结果代码"
            );
        }
        if (!needsSettlementResult) {
            notification.setSettlementResult(null);
        } else if (isBlank(notification.getSettlementResult())) {
            throw new BusinessValidationException(
                "COMMON_NOTIFICATION_SETTLEMENT_RESULT_REQUIRED",
                type + " 通知必须填写结算结果"
            );
        }
        if (!needsClearanceReason) {
            notification.setClearanceReason(null);
        } else if (isBlank(notification.getClearanceReason())) {
            throw new BusinessValidationException(
                "COMMON_NOTIFICATION_CLEARANCE_REASON_REQUIRED",
                type + " 通知必须填写清退原因"
            );
        }
    }

    /**
     * 判断文本是否为空或仅包含空白字符。
     *
     * <p>实现要点：null 和全空白都视为缺失，用于通知必填字段的前置校验。
     *
     * @param value 待判断的文本。
     *
     * @return 空文本返回 `true`。
     */
    private boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    /**
     * 按业务不变量处理`cim019Fields`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：计算并写入新的业务状态、流通标志、持票人或限制字段；按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * @param bill 票据对象，类型为 `BillRecord`，作为“cim019Fields”处理的输入。
     * @param reason 拒绝、失败或状态恢复原因。
     * @param actorChannelCode actor相关 CPES 渠道代码。
     * @param actorIdentifier actor相关主体识别代码。
     * @param changeType change类型代码。
     * @param note1 note1字符串值，具体格式由对应协议字段约束。
     * @param note2 note2字符串值，具体格式由对应协议字段约束。
     * @param businessDate 通知变更日期。
     *
     * @return 返回 `Cim019Notification` 类型的处理结果。
     */
    private Cim019Notification cim019Fields(
        BillRecord bill,
        String reason,
        String actorChannelCode,
        String actorIdentifier,
        String changeType,
        String note1,
        String note2,
        LocalDate businessDate
    ) {
        Cim019Notification notification = new Cim019Notification();
        notification.setMessageId(messageIdService.nextExchangeMessageId());
        notification.setCreatedAt(LocalDateTime.now(clock));
        notification.setPackageNo(bill.getPackageNo());
        notification.setSubrange(fullRange(bill));
        notification.setAmount(bill.getFaceAmount());
        notification.setStandardAmount(bill.getStandardAmount());
        notification.setMediaCode(bill.getMediaCode());
        notification.setBillType(bill.getBillType());
        notification.setBillSource(bill.getBillSource());
        notification.setIssueDate(bill.getIssueDate());
        notification.setDueDate(bill.getDueDate());
        notification.setTransferabilityMark(bill.getTransferabilityMark());
        notification.setRiskStatus(bill.getRiskStatus());
        if (!"AR09".equals(reason) && !"AR11".equals(reason)) {
            notification.setBillStatus(bill.getBillStatus());
            notification.setCirculationFlag(bill.getCirculationFlag());
        }
        notification.setChangeDate(
            businessDate == null ? businessDateProvider.currentDate() : businessDate
        );
        notification.setChangeReason(reason);
        notification.setNote1(truncate(note1, 150));
        notification.setNote2(truncate(note2, 150));
        notification.setChangeType(changeType);
        notification.setActorChannelCode(actorChannelCode);
        notification.setActorIdentifier(actorIdentifier);
        return notification;
    }

    /**
     * 更新票据快照相关的业务状态、关系或处理结果。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * @param notification notification对象，类型为 `Cim018Notification`，作为“applyBillSnapshot”处理的输入。
     * @param bill 票据对象，类型为 `BillRecord`，作为“applyBillSnapshot”处理的输入。
     */
    private void applyBillSnapshot(
        Cim018Notification notification,
        BillRecord bill
    ) {
        if (bill == null) {
            return;
        }
        notification.setPackageNo(bill.getPackageNo());
        notification.setSubrange(fullRange(bill));
        notification.setAmount(bill.getFaceAmount());
        notification.setStandardAmount(bill.getStandardAmount());
    }

    /**
     * 按业务不变量处理`reserve`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：把新建记录写入数据库并保留业务关联。
     *
     * @param key key字符串值，具体格式由对应协议字段约束。
     * @param messageCode CPES 报文编号。
     * @param scenarioCode 场景代码字符串值，具体格式由对应协议字段约束。
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param billId 票据主档数据库主键。
     * @param businessCaseId 业务案例主键。
     * @param targetChannel target渠道字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回读取、创建或更新后的 `CommonNotificationRecord` 记录。
     */
    private CommonNotificationRecord reserve(
        String key,
        String messageCode,
        String scenarioCode,
        MessageRecord source,
        Long billId,
        Long businessCaseId,
        String targetChannel
    ) {
        if (notificationMapper.findByIdempotencyKey(key) != null) {
            return null;
        }
        CommonNotificationRecord record = new CommonNotificationRecord();
        record.setIdempotencyKey(key);
        record.setMessageCode(messageCode);
        record.setScenarioCode(scenarioCode);
        record.setSourceMessageInstanceId(source == null ? null : source.getId());
        record.setBillId(billId);
        record.setBusinessCaseId(businessCaseId);
        record.setTargetChannelCode(targetChannel);
        record.setTargetParticipantCode(participantCode(targetChannel));
        record.setNotificationStatus("PLANNED");
        notificationMapper.insert(record);
        return record;
    }

    /**
     * 保存记录的报文实例、原始载荷和关联关系，形成可追踪处理证据。
     *
     * <p>实现要点：保存报文实例、父子关系或业务案例关联，形成可追踪证据；登记下行 Outbox 任务并记录目标渠道、幂等键和报文字节。
     *
     * @param messageCode CPES 报文编号。
     * @param xml xml字符串值，具体格式由对应协议字段约束。
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param businessCaseId 业务案例主键。
     * @param targetChannel target渠道字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回读取、创建或更新后的 `MessageRecord` 记录。
     */
    private MessageRecord record(
        String messageCode,
        String xml,
        MessageRecord source,
        Long businessCaseId,
        String targetChannel
    ) {
        String messageId = extractMessageId(xml);
        TransportHeader header = headerFactory.outgoing(
            messageCode,
            messageId,
            properties.getExchangeChannelCode(),
            targetChannel,
            properties.getExchangeChannelCode(),
            targetChannel,
            "D"
        );
        Long rootMessageId = source == null
            ? null
            : (source.getRootMessageId() == null
                ? source.getId()
                : source.getRootMessageId());
        Long parentMessageId = source == null ? null : source.getId();
        String correlationId = source == null
            ? "NOTICE:" + messageId
            : source.getCorrelationId();
        MessageRecord message = messageRecorder.recordGenerated(
            messageCode,
            xml,
            header,
            correlationId,
            rootMessageId,
            parentMessageId,
            businessCaseId,
            "EXCHANGE",
            properties.getParticipantA().getChannelCode().equals(targetChannel)
                ? "EX_TO_A"
                : (properties.isExternalCallbackChannel(targetChannel)
                    ? "EX_TO_EXT" : "EX_TO_B"),
            "GENERATED"
        );
        if (properties.isExternalCallbackChannel(targetChannel)) {
            outboxService.enqueueToA(message, 20);
        }
        return message;
    }

    /**
     * 更新生成相关的业务状态、关系或处理结果。
     *
     * <p>实现要点：检查关键分支；约束不满足时直接抛出带错误码的异常；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param control control对象，类型为 `CommonNotificationRecord`，作为“markGenerated”处理的输入。
     * @param message 待处理或解析的报文对象。
     */
    private void markGenerated(
        CommonNotificationRecord control,
        MessageRecord message
    ) {
        if (notificationMapper.markGenerated(
            control.getId(),
            message.getId(),
            "通知报文生成并登记下行"
        ) != 1) {
            throw new BusinessValidationException(
                "COMMON_NOTIFICATION_STATE_CONFLICT",
                "通用通知幂等状态发生并发冲突"
            );
        }
    }

    /**
     * 按业务不变量处理`uniqueChannels`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param channels channels对象，类型为 `String...`，作为“uniqueChannels”处理的输入。
     *
     * @return 返回string结果列表；空集合表示查询成功但无匹配记录。
     */
    private Set<String> uniqueChannels(String... channels) {
        Set<String> unique = new LinkedHashSet<String>();
        if (channels == null) {
            return unique;
        }
        for (String channel : channels) {
            if (channel != null && !channel.trim().isEmpty()) {
                unique.add(channel.trim());
            }
        }
        return unique;
    }

    /**
     * 按业务不变量处理`idempotencyKey`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param messageCode CPES 报文编号。
     * @param scenario 场景字符串值，具体格式由对应协议字段约束。
     * @param base base字符串值，具体格式由对应协议字段约束。
     * @param targetChannel target渠道字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String idempotencyKey(
        String messageCode,
        String scenario,
        String base,
        String targetChannel
    ) {
        String key = messageCode + ":" + scenario + ":"
            + (base == null ? "NONE" : base) + ":" + targetChannel;
        return key.length() <= 180 ? key : key.substring(0, 180);
    }

    /**
     * 从输入内容中解析`MessageId`，并完成类型转换与缺失值处理。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param xml xml字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String extractMessageId(String xml) {
        int start = xml.indexOf("<MsgId><Id>");
        if (start < 0) {
            throw new BusinessValidationException(
                "COMMON_NOTIFICATION_MESSAGE_ID_MISSING",
                "通用通知缺少 MsgId/Id"
            );
        }
        start += "<MsgId><Id>".length();
        int end = xml.indexOf("</Id>", start);
        return xml.substring(start, end);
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
        SimulatorProperties.Participant participant =
            properties.findByChannelCode(channelCode);
        return participant == null ? channelCode : participant.getParticipantCode();
    }

    /**
     * 校验场景涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param allowed allowed对象，类型为 `Set<String>`，作为“requireScenario”处理的输入。
     * @param value 待规范化、拼接或编码的输入值。
     * @param family family字符串值，具体格式由对应协议字段约束。
     */
    private void requireScenario(
        Set<String> allowed,
        String value,
        String family
    ) {
        if (!allowed.contains(value)) {
            throw new BusinessValidationException(
                "COMMON_NOTIFICATION_SCENARIO_INVALID",
                "不支持的" + family + "通知场景：" + value
            );
        }
    }

    /**
     * 按票据金额包含的一分钱单位数生成从 1 开始、包含终点的完整子票区间。
     *
     * <p>实现要点：按 0.01 元单位精确解析或组装包含端点的子票区间，不进行舍入。
     *
     * @param bill 票据对象，类型为 `BillRecord`，作为“fullRange”处理的输入。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String fullRange(BillRecord bill) {
        if (bill.getRangeStartNo() == null || bill.getRangeEndNo() == null) {
            return null;
        }
        return String.format(
            "%012d,%012d",
            bill.getRangeStartNo(),
            bill.getRangeEndNo()
        );
    }

    /**
     * 按业务不变量处理`truncate`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param value 待规范化、拼接或编码的输入值。
     * @param maxLength maxlength数值，用于方法中的计数、序号或状态判断。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String truncate(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength);
    }
}
