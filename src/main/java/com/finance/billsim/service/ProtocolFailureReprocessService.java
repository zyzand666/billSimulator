package com.finance.billsim.service;

import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.ProtocolFailureRecord;
import com.finance.billsim.domain.ProtocolReprocessAttemptRecord;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.SimulationMapper;
import com.finance.billsim.protocol.ProtocolException;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * 将协议异常保存的完整传输报文字节重新送入统一入站流程。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `simulationMapper`、`messageMapper`、`inboundMessageService`、`attemptRecorder`、`result`；主要入口包括 `ProtocolFailureReprocessService`、`reprocess`、`attempts`、`recentAttempts`。
 * <p><b>关键不变量：</b>补收前先判断同一消息 ID 是否已经成功入站：已经处理过的异常现场直接标记“已处理”，
 * 不再重放，也不把重复报文伪装成新的失败；只有真正未入站的原始报文才进入统一入站流程。
 */
@Service
public class ProtocolFailureReprocessService {
    private final SimulationMapper simulationMapper;
    private final MessageMapper messageMapper;
    private final InboundMessageService inboundMessageService;
    private final ProtocolReprocessAttemptRecorder attemptRecorder;

    /**
     * 构造 `ProtocolFailureReprocessService` 并保存运行期协作者。注入内容包括：simulation持久化接口，用于读取或写入相关表、inbound报文业务组件，用于完成对应的校验、编排或持久化、留痕组件，用于保存报文、状态或协议失败现场
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param simulationMapper simulation持久化接口，用于读取或写入相关表。
     * @param messageMapper 报文持久化接口，用于判断消息 ID 是否已经成功入站。
     * @param inboundMessageService inbound报文业务组件，用于完成对应的校验、编排或持久化。
     * @param attemptRecorder 留痕组件，用于保存报文、状态或协议失败现场。
     */
    public ProtocolFailureReprocessService(
        SimulationMapper simulationMapper,
        MessageMapper messageMapper,
        InboundMessageService inboundMessageService,
        ProtocolReprocessAttemptRecorder attemptRecorder
    ) {
        this.simulationMapper = simulationMapper;
        this.messageMapper = messageMapper;
        this.inboundMessageService = inboundMessageService;
        this.attemptRecorder = attemptRecorder;
    }

    /**
     * 按业务不变量处理`reprocess`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：返回前先生成符合样例业务场景的报文，再把原始字节交给统一入站流程完成协议和业务处理。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param protocolFailureId protocol失败业务标识。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    public ProtocolReprocessResult reprocess(Long protocolFailureId) {
        ProtocolFailureRecord failure =
            simulationMapper.findProtocolFailureById(protocolFailureId);
        if (failure == null) {
            throw new BusinessValidationException(
                "PROTOCOL_FAILURE_NOT_FOUND",
                "协议异常记录不存在：" + protocolFailureId
            );
        }
        // 同一消息 ID 已经成功入站时，这条异常现场只是重复投递留下的历史记录：
        // 直接标记为已处理，避免把“消息 ID 重复”当成补收失败反复出现。
        MessageRecord processed = processedMessage(failure.getMessageId());
        if (processed != null) {
            String message =
                "该报文已成功入站（消息 ID " + failure.getMessageId() + "），无需补收";
            ProtocolReprocessAttemptRecord attempt = attemptRecorder.record(
                protocolFailureId,
                "ALREADY_PROCESSED",
                "DUPLICATE_MESSAGE_ID",
                message,
                processed.getId(),
                processed.getCorrelationId()
            );
            return result(
                protocolFailureId,
                "ALREADY_PROCESSED",
                processed.getId(),
                processed.getCorrelationId(),
                message,
                attempt
            );
        }
        byte[] payload = failure.getRawTransportBytes();
        if (payload == null || payload.length == 0) {
            ProtocolReprocessAttemptRecord attempt = attemptRecorder.record(
                protocolFailureId,
                "STILL_FAILED",
                "RAW_PAYLOAD_MISSING",
                "原始传输报文为空，无法补收",
                null,
                null
            );
            return result(
                protocolFailureId,
                "STILL_FAILED",
                null,
                null,
                "原始传输报文为空，无法补收",
                attempt
            );
        }
        try {
            InboundResult inbound =
                inboundMessageService.handleForReprocessing(payload);
            ProtocolReprocessAttemptRecord attempt = attemptRecorder.record(
                protocolFailureId,
                "REPROCESSED",
                inbound.getStatus(),
                inbound.getResultMessage(),
                inbound.getMessageInstanceId(),
                inbound.getTraceId()
            );
            return result(
                protocolFailureId,
                "REPROCESSED",
                inbound.getMessageInstanceId(),
                inbound.getTraceId(),
                inbound.getResultMessage(),
                attempt
            );
        } catch (ProtocolException exception) {
            ProtocolReprocessAttemptRecord attempt = attemptRecorder.record(
                protocolFailureId,
                "STILL_FAILED",
                exception.getCode(),
                exception.getMessage(),
                null,
                null
            );
            return result(
                protocolFailureId,
                "STILL_FAILED",
                null,
                null,
                exception.getMessage(),
                attempt
            );
        } catch (RuntimeException exception) {
            ProtocolReprocessAttemptRecord attempt = attemptRecorder.record(
                protocolFailureId,
                "FAILED",
                "REPROCESS_INTERNAL_ERROR",
                exception.getMessage(),
                null,
                null
            );
            return result(
                protocolFailureId,
                "FAILED",
                null,
                null,
                exception.getMessage(),
                attempt
            );
        }
    }

    /**
     * 按消息 ID 查询已经入站的报文实例。
     *
     * <p>实现要点：消息 ID 为空或查询异常时返回 null；调用方据此决定是否短路补收。
     *
     * @param messageId 原始报文中的消息 ID。
     *
     * @return 返回已入站的报文记录；未入站或消息 ID 为空时返回 null。
     */
    private MessageRecord processedMessage(String messageId) {
        if (messageId == null || messageId.trim().isEmpty()) {
            return null;
        }
        return messageMapper.findByMessageId(messageId.trim());
    }

    /**
     * 按业务不变量处理`attempts`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param protocolFailureId protocol失败业务标识。
     *
     * @return 返回protocolreprocessattempt记录结果列表；空集合表示查询成功但无匹配记录。
     */
    public List<ProtocolReprocessAttemptRecord> attempts(Long protocolFailureId) {
        if (simulationMapper.findProtocolFailureById(protocolFailureId) == null) {
            throw new BusinessValidationException(
                "PROTOCOL_FAILURE_NOT_FOUND",
                "协议异常记录不存在：" + protocolFailureId
            );
        }
        return simulationMapper.findProtocolReprocessAttempts(protocolFailureId);
    }

    /**
     * 按业务不变量处理`recentAttempts`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * @param limit 查询结果最大返回条数。
     *
     * @return 返回protocolreprocessattempt记录结果列表；空集合表示查询成功但无匹配记录。
     */
    public List<ProtocolReprocessAttemptRecord> recentAttempts(int limit) {
        int safeLimit = Math.min(Math.max(limit, 1), 200);
        return simulationMapper.findRecentProtocolReprocessAttempts(safeLimit);
    }

    /**
     * 按业务不变量处理`result`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param protocolFailureId protocol失败业务标识。
     * @param status 需要写入或查询的业务状态。
     * @param messageInstanceId 报文instance业务标识。
     * @param traceId trace业务标识。
     * @param resultMessage 结果报文字符串值，具体格式由对应协议字段约束。
     * @param attempt attempt对象，类型为 `ProtocolReprocessAttemptRecord`，作为“result”处理的输入。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    private ProtocolReprocessResult result(
        Long protocolFailureId,
        String status,
        Long messageInstanceId,
        String traceId,
        String resultMessage,
        ProtocolReprocessAttemptRecord attempt
    ) {
        return new ProtocolReprocessResult(
            protocolFailureId,
            status,
            messageInstanceId,
            traceId,
            resultMessage,
            attempt
        );
    }
}
