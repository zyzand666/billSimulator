package com.finance.billsim.service;

import com.finance.billsim.domain.ProtocolReprocessAttemptRecord;
import com.finance.billsim.persistence.mapper.SimulationMapper;
import java.time.Clock;
import java.time.LocalDateTime;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 独立事务保存协议异常补收尝试，确保业务重放回滚时审计结果仍然保留。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `simulationMapper`、`clock`；主要入口包括 `ProtocolReprocessAttemptRecorder`、`record`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class ProtocolReprocessAttemptRecorder {
    private final SimulationMapper simulationMapper;
    private final Clock clock;

    /**
     * 构造 `ProtocolReprocessAttemptRecorder` 并保存运行期协作者。注入内容包括：simulation持久化接口，用于读取或写入相关表、统一业务时钟，测试可注入固定时间
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param simulationMapper simulation持久化接口，用于读取或写入相关表。
     * @param clock 统一业务时钟，测试可注入固定时间。
     */
    public ProtocolReprocessAttemptRecorder(
        SimulationMapper simulationMapper,
        Clock clock
    ) {
        this.simulationMapper = simulationMapper;
        this.clock = clock;
    }

    /**
     * 保存记录的报文实例、原始载荷和关联关系，形成可追踪处理证据。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系；把新建记录写入数据库并保留业务关联；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * @param protocolFailureId protocol失败业务标识。
     * @param resultStatus 结果状态码。
     * @param resultCode 结果代码字符串值，具体格式由对应协议字段约束。
     * @param resultMessage 结果报文字符串值，具体格式由对应协议字段约束。
     * @param messageInstanceId 报文instance业务标识。
     * @param traceId trace业务标识。
     *
     * @return 返回读取、创建或更新后的 `ProtocolReprocessAttemptRecord` 记录。
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public ProtocolReprocessAttemptRecord record(
        Long protocolFailureId,
        String resultStatus,
        String resultCode,
        String resultMessage,
        Long messageInstanceId,
        String traceId
    ) {
        ProtocolReprocessAttemptRecord attempt =
            new ProtocolReprocessAttemptRecord();
        attempt.setProtocolFailureId(protocolFailureId);
        attempt.setAttemptNo(
            simulationMapper.countProtocolReprocessAttempts(protocolFailureId) + 1
        );
        attempt.setResultStatus(resultStatus);
        attempt.setResultCode(resultCode);
        attempt.setResultMessage(resultMessage);
        attempt.setMessageInstanceId(messageInstanceId);
        attempt.setTraceId(traceId);
        attempt.setCreatedAt(LocalDateTime.now(clock));
        simulationMapper.insertProtocolReprocessAttempt(attempt);
        simulationMapper.markProtocolFailureReprocessed(
            protocolFailureId,
            resultStatus
        );
        return attempt;
    }
}
