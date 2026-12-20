package com.finance.billsim.service;

import com.finance.billsim.domain.DayEndCandidate;
import com.finance.billsim.domain.DayEndItemRecord;
import com.finance.billsim.domain.DayEndItemResult;
import com.finance.billsim.domain.DayEndRunRecord;
import com.finance.billsim.persistence.mapper.DayEndMapper;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 日终运行和明细检查点的短事务持久化服务。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `dayEndMapper`、`clock`、`truncate`；主要入口包括 `DayEndRunStore`、`createRun`、`start`、`registerItems`、`claimItem`、`completeItem`、`failItem`、`finish`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class DayEndRunStore {
    private final DayEndMapper dayEndMapper;
    private final Clock clock;

    /**
     * 构造 `DayEndRunStore` 并保存运行期协作者。注入内容包括：dayend持久化接口，用于读取或写入相关表、统一业务时钟，测试可注入固定时间
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param dayEndMapper dayend持久化接口，用于读取或写入相关表。
     * @param clock 统一业务时钟，测试可注入固定时间。
     */
    public DayEndRunStore(DayEndMapper dayEndMapper, Clock clock) {
        this.dayEndMapper = dayEndMapper;
        this.clock = clock;
    }

    /**
     * 生成`Run`所需的业务对象、XML 片段或执行结果。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系；把新建记录写入数据库并保留业务关联。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param jobCode job代码字符串值，具体格式由对应协议字段约束。
     * @param businessDate 业务日期业务日期。
     * @param runMode runmode字符串值，具体格式由对应协议字段约束。
     * @param reason 拒绝、失败或状态恢复原因。
     * @param sourceRunId sourcerun业务标识。
     *
     * @return 返回读取、创建或更新后的 `DayEndRunRecord` 记录。
     */
    public synchronized DayEndRunRecord createRun(
        String jobCode,
        LocalDate businessDate,
        String runMode,
        String reason,
        Long sourceRunId
    ) {
        String autoKey = "AUTO".equals(runMode)
            ? jobCode + ":" + businessDate
            : null;
        if (autoKey != null) {
            DayEndRunRecord existing = dayEndMapper.findRunByAutoKey(autoKey);
            if (existing != null) {
                return existing;
            }
        }
        DayEndRunRecord record = new DayEndRunRecord();
        record.setJobCode(jobCode);
        record.setBusinessDate(businessDate);
        record.setRunNo(dayEndMapper.findNextRunNo(jobCode, businessDate));
        record.setRunMode(runMode);
        record.setRunStatus("CREATED");
        record.setSourceRunId(sourceRunId);
        record.setAutoKey(autoKey);
        record.setTriggerReason(truncate(reason, 500));
        try {
            dayEndMapper.insertRun(record);
            return record;
        } catch (DuplicateKeyException exception) {
            if (autoKey != null) {
                DayEndRunRecord existing = dayEndMapper.findRunByAutoKey(autoKey);
                if (existing != null) {
                    return existing;
                }
            }
            throw new BusinessValidationException(
                "DAY_END_RUN_CONFLICT",
                "日终运行序号冲突，请稍后重试"
            );
        }
    }

    /**
     * 推进开始的清算状态，登记处理结果并按需要结清或恢复票据。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param run run对象，类型为 `DayEndRunRecord`，作为“start”处理的输入。
     *
     * @return 条件成立或目标命中时返回 `true`，否则返回 `false`。
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean start(DayEndRunRecord run) {
        return dayEndMapper.startRun(run.getId(), LocalDateTime.now(clock)) == 1;
    }

    /**
     * 按业务不变量处理`registerItems`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系；把新建记录写入数据库并保留业务关联；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * @param runId run业务标识。
     * @param jobCode job代码字符串值，具体格式由对应协议字段约束。
     * @param candidates 待处理的candid集合。
     *
     * @return 返回dayend明细记录结果列表；空集合表示查询成功但无匹配记录。
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public List<DayEndItemRecord> registerItems(
        Long runId,
        String jobCode,
        List<DayEndCandidate> candidates
    ) {
        for (DayEndCandidate candidate : candidates) {
            DayEndItemRecord item = new DayEndItemRecord();
            item.setRunId(runId);
            item.setBusinessType(candidate.getBusinessType());
            item.setBusinessKey(candidate.getBusinessKey());
            item.setBillId(candidate.getBillId());
            item.setBusinessCaseId(candidate.getBusinessCaseId());
            item.setItemStatus("PENDING");
            item.setAttemptCount(0);
            dayEndMapper.insertItem(item);
        }
        dayEndMapper.updateRunTotal(runId, candidates.size());
        return dayEndMapper.findItems(runId);
    }

    /**
     * 处理明细涉及的主数据、权属或并发状态变更。
     *
     * <p>实现要点：按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * @param itemId 明细业务标识。
     *
     * @return 条件成立或目标命中时返回 `true`，否则返回 `false`。
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean claimItem(Long itemId) {
        return dayEndMapper.claimItem(itemId, LocalDateTime.now(clock)) == 1;
    }

    /**
     * 更新明细相关的业务状态、关系或处理结果。
     *
     * <p>实现要点：按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param itemId 明细业务标识。
     * @param result 结果对象，类型为 `DayEndItemResult`，作为“completeItem”处理的输入。
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void completeItem(Long itemId, DayEndItemResult result) {
        int updated = dayEndMapper.completeItem(
            itemId,
            result.getStatus(),
            result.getResultCode(),
            truncate(result.getResultMessage(), 1000),
            result.getMessageInstanceId(),
            LocalDateTime.now(clock)
        );
        if (updated != 1) {
            throw new BusinessValidationException(
                "DAY_END_ITEM_STATE_INVALID",
                "日终明细完成状态发生并发冲突"
            );
        }
    }

    /**
     * 处理明细的拒绝、撤销、回滚或状态恢复分支。
     *
     * <p>实现要点：按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param itemId 明细业务标识。
     * @param exception 待转换为 HTTP 错误响应的异常。
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void failItem(Long itemId, Exception exception) {
        String message = exception.getMessage() == null
            ? exception.getClass().getSimpleName()
            : exception.getMessage();
        int updated = dayEndMapper.completeItem(
            itemId,
            "FAILED",
            "DAY_END_ITEM_FAILED",
            truncate(message, 1000),
            null,
            LocalDateTime.now(clock)
        );
        if (updated != 1) {
            throw new BusinessValidationException(
                "DAY_END_ITEM_STATE_INVALID",
                "日终明细失败状态发生并发冲突"
            );
        }
    }

    /**
     * 推进`finish`的清算状态，登记处理结果并按需要结清或恢复票据。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param runId run业务标识。
     * @param status 需要写入或查询的业务状态。
     * @param lastError lasterror字符串值，具体格式由对应协议字段约束。
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void finish(Long runId, String status, String lastError) {
        dayEndMapper.refreshRunCounts(runId);
        dayEndMapper.finishRun(
            runId,
            status,
            truncate(lastError, 2000),
            LocalDateTime.now(clock)
        );
    }

    /**
     * 按业务不变量处理`requestCancel`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param runId run业务标识。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    public int requestCancel(Long runId) {
        return dayEndMapper.requestCancel(runId);
    }

    /**
     * 判断`isCancelRequested`条件并返回布尔结论，不修改任何业务状态。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * @param runId run业务标识。
     *
     * @return 条件成立或目标命中时返回 `true`，否则返回 `false`。
     */
    public boolean isCancelRequested(Long runId) {
        return dayEndMapper.findCancelRequested(runId) == 1;
    }

    /**
     * 读取`Run`，供当前业务判断或响应组装使用。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * @param runId run业务标识。
     *
     * @return 返回匹配的 `DayEndRunRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    public DayEndRunRecord findRun(Long runId) {
        return dayEndMapper.findRunById(runId);
    }

    /**
     * 按业务不变量处理`refreshRun`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * @param runId run业务标识。
     *
     * @return 返回读取、创建或更新后的 `DayEndRunRecord` 记录。
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public DayEndRunRecord refreshRun(Long runId) {
        dayEndMapper.refreshRunCounts(runId);
        return dayEndMapper.findRunById(runId);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void finishWithoutRefresh(Long runId, String status, String lastError) {
        dayEndMapper.finishRun(
            runId,
            status,
            truncate(lastError, 2000),
            LocalDateTime.now(clock)
        );
    }

    /**
     * 读取`RunAfterFinish`，供当前业务判断或响应组装使用。
     *
     * <p>实现要点：调用前已完成一次 `refreshRun`，此处直接落终态不再重复执行三次 COUNT 子查询。
     *
     * @param run run对象，类型为 `DayEndRunRecord`，作为“findRunAfterFinish”处理的输入。
     * @param status 需要写入或查询的业务状态。
     * @param lastError lasterror字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回匹配的 `DayEndRunRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    public DayEndRunRecord findRunAfterFinish(
        DayEndRunRecord run,
        String status,
        String lastError
    ) {
        finishWithoutRefresh(run.getId(), status, lastError);
        return dayEndMapper.findRunById(run.getId());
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
