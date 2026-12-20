package com.finance.billsim.service;

import com.finance.billsim.domain.ChannelOperatingStatusRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.ChannelOperatingStatusMapper;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * CCM.014.002 故障通知的渠道运行状态注册表。
 *
 * <p><b>职责契约：</b>业务边界：本类按 CCM014 报文的 `StsInf/Tp` 和 `NdInf/MbrId` 维护
 * 每个被通知渠道的当前运行状态（`FA00` 故障、`FA01` 正常），并在同一事务内提供故障查询；
 * 不解析 XML、不生成报文，也不决定内部/外部路由。
 * <p><b>结构说明：</b>核心协作者为状态 Mapper、主键序列和统一时钟；入口为
 * {@code applyStatuses}、{@code isFaulted} 和 {@code findAll}。状态更新关联生成 CCM014 的
 * 报文实例，便于从页面和报文查询回溯。
 * <p><b>关键不变量：</b>同一渠道最多一行状态；状态只能由 CCM014 更新；报文、下行任务和状态
 * 必须同事务提交；状态行按 `version_no` 乐观锁更新，冲突时整个发送事务回滚。
 */
@Service
public class ChannelOperatingStatusService {
    private static final String FAULT = "FA00";
    private static final String NORMAL = "FA01";
    private static final String STATUS_SEQUENCE = "CHANNEL_OPERATING_STATUS";

    private final ChannelOperatingStatusMapper statusMapper;
    private final SequenceSource sequenceSource;
    private final Clock clock;

    /**
     * 构造渠道运行状态服务并保存运行期协作者。
     *
     * <p>实现要点：只保存依赖引用，构造过程不读取数据库、不生成报文。
     *
     * @param statusMapper 渠道运行状态持久化接口。
     * @param sequenceSource 状态主键序列来源。
     * @param clock 统一业务时钟。
     */
    public ChannelOperatingStatusService(
        ChannelOperatingStatusMapper statusMapper,
        SequenceSource sequenceSource,
        Clock clock
    ) {
        this.statusMapper = statusMapper;
        this.sequenceSource = sequenceSource;
        this.clock = clock;
    }

    /**
     * 判断指定渠道是否处于故障状态。
     *
     * <p>实现要点：未收到过 CCM014 的渠道按正常处理；只有明确写入 `FA00` 才视为故障，
     * 不把空值或未知码值解释为故障。
     *
     * @param channelCode 6 位业务办理渠道代码。
     *
     * @return 已登记且状态为 `FA00` 时返回 true。
     */
    public boolean isFaulted(String channelCode) {
        if (channelCode == null || channelCode.trim().isEmpty()) {
            return false;
        }
        ChannelOperatingStatusRecord status =
            statusMapper.findByChannel(channelCode.trim());
        return status != null && FAULT.equals(status.getMemSysStatus());
    }

    /**
     * 查询全部渠道运行状态。
     *
     * <p>实现要点：按渠道代码排序返回当前状态，供公共控制页面合并目标渠道标记；
     * 没有登记过的渠道不出现在结果中。
     *
     * @return 返回全部状态行；没有记录时返回空集合。
     */
    public List<ChannelOperatingStatusRecord> findAll() {
        return statusMapper.findAll();
    }

    /**
     * 按一条已留痕的 CCM014 更新一个或多个渠道的运行状态。
     *
     * <p>实现要点：逐个渠道加锁读取状态行，不存在时插入、存在时按版本号更新；
     * 每次写入都关联 CCM014 报文实例和报文标识，并刷新状态变更时间。重复通知同一状态仍然
     * 记为成功，便于页面重复发送和幂等重试。
     *
     * <p>失败语义：通知报文缺失、状态码非法或状态行版本冲突时抛出
     * BusinessValidationException，由外层事务回滚报文、Outbox 和状态写入。
     *
     * @param channelCodes 被通知的 6 位渠道代码列表。
     * @param memSysStatus 状态变更类型：`FA00` 或 `FA01`。
     * @param notice 已留痕的 CCM014 下行报文。
     */
    @Transactional
    public void applyStatuses(
        List<String> channelCodes,
        String memSysStatus,
        MessageRecord notice
    ) {
        if (notice == null) {
            throw new BusinessValidationException(
                "CHANNEL_STATUS_NOTICE_MISSING",
                "故障通知报文不存在，无法更新渠道运行状态"
            );
        }
        if (!FAULT.equals(memSysStatus) && !NORMAL.equals(memSysStatus)) {
            throw new BusinessValidationException(
                "CHANNEL_STATUS_INVALID",
                "状态变更类型必须为 FA00 或 FA01"
            );
        }
        if (channelCodes == null || channelCodes.isEmpty()) {
            throw new BusinessValidationException(
                "CHANNEL_STATUS_CHANNELS_REQUIRED",
                "故障通知至少需要一个被通知渠道"
            );
        }
        // 按渠道代码升序加锁，避免多笔 CCM.014 交叉渠道列表造成 AB-BA 死锁。
        Set<String> uniqueCodes = new java.util.TreeSet<String>(channelCodes);
        for (String channelCode : uniqueCodes) {
            applyStatus(channelCode, memSysStatus, notice);
        }
    }

    /**
     * 写入单个渠道的运行状态，存在时按乐观锁更新。
     *
     * <p>实现要点：先加行锁再读取，避免并发 CCM014 互相覆盖；首次写入由唯一索引兜底；
     * 更新受影响行数不是 1 时抛出并发冲突，不静默重试。
     *
     * @param channelCode 6 位业务办理渠道代码。
     * @param memSysStatus 状态变更类型：`FA00` 或 `FA01`。
     * @param notice 已留痕的 CCM014 下行报文。
     */
    private final java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.locks.ReentrantLock> channelLocks =
        new java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.locks.ReentrantLock>();

    /**
     * 在当前事务提交或回滚前按渠道串行化首次运行状态写入，防止并发首次插入撞唯一索引。
     *
     * @param channelCode 6 位渠道代码。
     */
    private void lockChannelForTransaction(String channelCode) {
        java.util.concurrent.locks.ReentrantLock lock = channelLocks.computeIfAbsent(
            channelCode,
            ignored -> new java.util.concurrent.locks.ReentrantLock()
        );
        lock.lock();
        if (org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) {
            org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                new org.springframework.transaction.support.TransactionSynchronization() {
                    @Override
                    public void afterCompletion(int status) {
                        lock.unlock();
                    }
                }
            );
        } else {
            lock.unlock();
        }
    }

    private void applyStatus(
        String channelCode,
        String memSysStatus,
        MessageRecord notice
    ) {
        lockChannelForTransaction(channelCode);
        ChannelOperatingStatusRecord status = statusMapper.lockByChannel(channelCode);
        LocalDateTime now = LocalDateTime.now(clock);
        if (status == null) {
            status = new ChannelOperatingStatusRecord();
            status.setId(sequenceSource.next(STATUS_SEQUENCE));
            status.setChannelCode(channelCode);
            status.setMemSysStatus(memSysStatus);
            status.setLastMessageInstanceId(notice.getId());
            status.setLastMessageId(notice.getMessageId());
            status.setStatusChangedAt(now);
            status.setVersionNo(0L);
            status.setCreatedAt(now);
            status.setUpdatedAt(now);
            try {
                statusMapper.insert(status);
            } catch (org.springframework.dao.DuplicateKeyException conflict) {
                throw new BusinessValidationException(
                    "CHANNEL_STATUS_CONCURRENT_UPDATE",
                    "渠道运行状态已被其他请求写入，请稍后重试"
                );
            }
            return;
        }
        status.setMemSysStatus(memSysStatus);
        status.setLastMessageInstanceId(notice.getId());
        status.setLastMessageId(notice.getMessageId());
        status.setStatusChangedAt(now);
        status.setUpdatedAt(now);
        if (statusMapper.update(status) != 1) {
            throw new BusinessValidationException(
                "CHANNEL_STATUS_CONCURRENT_UPDATE",
                "渠道运行状态已被其他请求修改，请稍后重试"
            );
        }
    }
}
