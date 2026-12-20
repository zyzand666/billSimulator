package com.finance.billsim.service;

import com.finance.billsim.config.InboundValidationPolicy;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.protocol.ParsedXmlMessage;
import com.finance.billsim.protocol.TransportMessage;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 入站报文的业务事务边界：报文留痕、主体门禁、处理器分发和结果回读。
 *
 * <p><b>职责契约：</b>业务边界：本类只负责已经通过协议校验的报文在单个数据库事务内完成业务写入；
 * 协议解析、XSD 校验、重复检查和失败留痕由 {@link InboundMessageService} 在事务外编排。
 * <p><b>结构说明：</b>核心协作者包括 `messageRecorder`、`messageMapper`、`handlerRegistry`、
 * `businessEntityEntryService`、`channelFaultGateService`、`channelSessionGateService` 和
 * `validationPolicy`；主要入口为 `process`。
 * <p><b>关键不变量：</b>报文实例、载荷、业务案例、票据状态和 Outbox 必须同事务提交；
 * 渠道故障门禁和登录门禁必须先于企业报备和具体业务处理器；`sim_message.message_id`
 * 唯一索引冲突必须转换为稳定的 `DUPLICATE_MESSAGE_ID` 协议错误，不得把并发重复请求
 * 当作成功幂等结果。
 */
@Service
public class InboundTransactionService {
    private final MessageRecorder messageRecorder;
    private final MessageMapper messageMapper;
    private final MessageHandlerRegistry handlerRegistry;
    private final BusinessEntityEntryService businessEntityEntryService;
    private final ChannelFaultGateService channelFaultGateService;
    private final ChannelCertificateGateService channelCertificateGateService;
    private final ChannelSessionGateService channelSessionGateService;
    private final PkmRegistrationGateService pkmRegistrationGateService;
    private final InboundMessageIdGateService messageIdGateService;
    private final InboundValidationPolicy validationPolicy;
    private final BusinessWindowService businessWindowService;
    private final BusinessDateService businessDateService;
    private CommandCenterEventBus commandCenterEventBus;

    /**
     * 注入可选的指挥大屏实时脉冲总线，用于在入站事务提交后广播最终业务结果。
     *
     * @param commandCenterEventBus 指挥大屏事件总线。
     */
    @Autowired(required = false)
    public void setCommandCenterEventBus(CommandCenterEventBus commandCenterEventBus) {
        this.commandCenterEventBus = commandCenterEventBus;
    }

    /**
     * 构造入站业务事务服务并保存运行期协作者。
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param messageRecorder 留痕组件，用于保存报文、状态或协议失败现场。
     * @param messageMapper 报文持久化接口，用于读取或写入相关表。
     * @param handlerRegistry 报文处理器注册表，按报文编号选择唯一业务处理器。
     * @param businessEntityEntryService 业务主体门禁和拒绝回执组件。
     * @param channelFaultGateService 渠道运行状态故障门禁组件。
     * @param channelCertificateGateService 数字证书绑定门禁组件。
     * @param channelSessionGateService 渠道登录门禁组件。
     * @param pkmRegistrationGateService PKM 公钥登记门禁组件。
     * @param messageIdGateService 报文标识号门禁组件。
     * @param validationPolicy 入站报文可选校验策略。
     * @param businessWindowService 营业阶段与日间窗口校验服务。
     * @param businessDateService 营业日服务，用于为入站事务固定一致性营业日快照。
     */
    public InboundTransactionService(
        MessageRecorder messageRecorder,
        MessageMapper messageMapper,
        MessageHandlerRegistry handlerRegistry,
        BusinessEntityEntryService businessEntityEntryService,
        ChannelFaultGateService channelFaultGateService,
        ChannelCertificateGateService channelCertificateGateService,
        ChannelSessionGateService channelSessionGateService,
        PkmRegistrationGateService pkmRegistrationGateService,
        InboundMessageIdGateService messageIdGateService,
        InboundValidationPolicy validationPolicy,
        BusinessWindowService businessWindowService,
        BusinessDateService businessDateService
    ) {
        this.messageRecorder = messageRecorder;
        this.messageMapper = messageMapper;
        this.handlerRegistry = handlerRegistry;
        this.businessEntityEntryService = businessEntityEntryService;
        this.channelFaultGateService = channelFaultGateService;
        this.channelCertificateGateService = channelCertificateGateService;
        this.channelSessionGateService = channelSessionGateService;
        this.pkmRegistrationGateService = pkmRegistrationGateService;
        this.messageIdGateService = messageIdGateService;
        this.validationPolicy = validationPolicy;
        this.businessWindowService = businessWindowService;
        this.businessDateService = businessDateService;
    }

    /**
     * 在单个数据库事务内保存入站报文并执行对应业务处理器。
     *
     * <p>实现要点：先写入不可变报文实例和原始载荷；业务主体门禁失败时生成拒绝回执并返回
     * `REJECTED`；成功时按报文编号分发唯一处理器并回读处理后的状态。
     *
     * <p>失败语义：`sim_message.message_id` 唯一索引冲突转换为 `DUPLICATE_MESSAGE_ID`
     * 协议错误并回滚本事务；其他业务或运行时异常原样抛出，由外层统一留痕。
     *
     * @param transport 已完成报文头、XSD 和 XML 校验的传输报文。
     * @param request 已解析的报文业务字段。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    @Transactional
    public InboundResult process(TransportMessage transport, ParsedXmlMessage request) {
        // 事务入口固定营业日快照，防止并发切日导致单笔入站业务混用新旧营业日。
        boolean snapshotOwned = businessDateService != null
            && businessDateService.beginTransactionSnapshot();
        try {
            return processWithSnapshot(transport, request);
        } finally {
            if (businessDateService != null) {
                businessDateService.clearTransactionSnapshot(snapshotOwned);
            }
        }
    }

    /**
     * 在已固定营业日快照的事务内执行报文留痕、门禁校验和业务处理器。
     *
     * @param transport 传输报文。
     * @param request 已解析请求。
     *
     * @return 处理结果。
     */
    private InboundResult processWithSnapshot(
        TransportMessage transport,
        ParsedXmlMessage request
    ) {
        String correlationId = UUID.randomUUID().toString();
        MessageRecord source;
        try {
            source = messageRecorder.recordInbound(correlationId, transport, request);
        } catch (DuplicateKeyException exception) {
            // 唯一索引冲突必须在事务回滚后由外层生成重复确认，不能在本事务继续查询。
            throw new DuplicateMessageException(request.getMessageId(), exception);
        }
        DevLaneContext.InboundScope previousInbound = DevLaneContext.pushInbound(
            source.getId(),
            transport.getHeader().getSenderId(),
            source.getMessageCode()
        );
        try {
            return processRecordedInbound(source, transport, request);
        } finally {
            DevLaneContext.restoreInbound(previousInbound);
        }
    }

    private InboundResult processRecordedInbound(
        MessageRecord source,
        TransportMessage transport,
        ParsedXmlMessage request
    ) {
        InboundResult messageIdRejection = messageIdGateService.validate(
            source,
            request,
            transport.getHeader()
        );
        if (messageIdRejection != null) {
            publishInboundPulse(source, transport, request, messageIdRejection);
            return messageIdRejection;
        }
        boolean bypassGates = ScenarioExecutionContext.isBypassOnboardingGates();
        if (!bypassGates && channelFaultGateService.isFaulted(source)) {
            // CCM014 标记的故障渠道与登录无关，必须在证书、登录和业务处理器之前拒绝。
            InboundResult rejected = channelFaultGateService.reject(source, request);
            publishInboundPulse(source, transport, request, rejected);
            return rejected;
        }
        if (!bypassGates) {
            InboundResult certificateRejection = channelCertificateGateService.validate(
                source,
                request
            );
            if (certificateRejection != null) {
                // 按票交所口径，数字证书（CCM.013）是登录与 PKM 验签的前提，必须先于登录与 PKM 门禁执行。
                publishInboundPulse(source, transport, request, certificateRejection);
                return certificateRejection;
            }
            if (!channelSessionGateService.isAllowed(source)) {
                // 登录门禁必须先于 PKM 门禁、企业报备和具体业务处理器，未登录时不产生任何业务副作用。
                InboundResult rejected = channelSessionGateService.reject(source, request);
                publishInboundPulse(source, transport, request, rejected);
                return rejected;
            }
            if (!pkmRegistrationGateService.isAllowed(source)) {
                // PKM.003 登记门禁先于企业报备和具体业务处理器，未登记时不产生业务副作用。
                InboundResult rejected = pkmRegistrationGateService.reject(source, request);
                publishInboundPulse(source, transport, request, rejected);
                return rejected;
            }
        }
        if (validationPolicy.isValidateReportedEnterprise()) {
            try {
                // 业务主体门禁必须先于金额、状态和权属校验，避免未报备主体取得业务结果。
                businessEntityEntryService.assertEligible(
                    transport.getHeader().getMessageType(),
                    request
                );
            } catch (BusinessValidationException exception) {
                InboundResult rejected = businessEntityEntryService.reject(source, request, exception);
                publishInboundPulse(source, transport, request, rejected);
                return rejected;
            }
        }
        MessageHandler handler = handlerRegistry.require(
            transport.getHeader().getMessageType()
        );
        if (!bypassGates) {
            try {
                businessWindowService.validate(
                    transport.getHeader().getMessageType(),
                    request
                );
            } catch (BusinessValidationException exception) {
                InboundResult rejected = businessEntityEntryService.reject(source, request, exception);
                publishInboundPulse(source, transport, request, rejected);
                return rejected;
            }
        }
        // 处理器只负责具体业务；公共报文头、XSD、幂等和留痕已在入口完成。
        String processingMessage = handler.handle(
            source,
            request,
            transport.getHeader().getMessageType()
        );

        MessageRecord updated = messageMapper.findById(source.getId());
        InboundResult finalResult = new InboundResult(
            source.getId(),
            updated.getCorrelationId(),
            source.getMessageCode(),
            updated.getProcessingStatus(),
            processingMessage
        );
        publishInboundPulse(updated, transport, request, finalResult);
        return finalResult;
    }

    private void publishInboundPulse(
        MessageRecord record,
        TransportMessage transport,
        ParsedXmlMessage request,
        InboundResult result
    ) {
        if (commandCenterEventBus == null || record == null || result == null) {
            return;
        }
        String senderChannel = transport != null && transport.getHeader() != null
            ? transport.getHeader().getSenderId()
            : record.getSenderChannelCode();
        String receiverChannel = transport != null && transport.getHeader() != null
            ? transport.getHeader().getReceiverId()
            : record.getReceiverChannelCode();
        commandCenterEventBus.publishPulseAfterCommit(
            record.getDirection(),
            record.getMessageCode(),
            record.getMessageId(),
            record.getId(),
            senderChannel,
            receiverChannel,
            record.getBusinessPackageNo(),
            record.getBusinessSubrange(),
            CommandCenterQueryService.classifyOutcome(record.getMessageCode(), result.getStatus()),
            record.getProcessingResultCode(),
            request == null
                ? null
                : (request.getSettlementAmount() != null
                    ? request.getSettlementAmount()
                    : (request.getPackageAmount() != null
                        ? request.getPackageAmount()
                        : request.getTradeSumAmount())),
            result.getResultMessage()
        );
    }
}
