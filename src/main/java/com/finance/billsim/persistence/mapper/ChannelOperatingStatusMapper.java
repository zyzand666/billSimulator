package com.finance.billsim.persistence.mapper;

import com.finance.billsim.domain.ChannelOperatingStatusRecord;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 渠道运行状态（CCM.014.002）的持久化契约。
 *
 * <p><b>职责契约：</b>持久化边界：本类只声明渠道运行状态行的查询和写入 SQL，
 * 不判断故障门禁、不生成 CCM014，也不决定内部/外部路由。
 * <p><b>结构说明：</b>查询包括按渠道读取、加锁读取和全量列表；写入包括新增和带版本号更新。
 * <p><b>关键不变量：</b>同一渠道只能有一行状态；`lockByChannel` 必须使用 `FOR UPDATE`；
 * 更新必须带 `version_no`，受影响行数不等于 1 时由调用方按并发冲突处理。
 */
@Mapper
public interface ChannelOperatingStatusMapper {
    /**
     * 按渠道代码读取当前运行状态。
     *
     * <p>实现要点：使用唯一索引 `uk_sim_channel_operating_status_channel` 精确匹配 6 位渠道代码。
     *
     * @param channelCode 6 位业务办理渠道代码。
     *
     * @return 返回匹配的状态；从未收到过 CCM014 的渠道返回 `null`。
     */
    ChannelOperatingStatusRecord findByChannel(@Param("channelCode") String channelCode);

    /**
     * 按渠道代码加行锁读取当前运行状态，供并发 CCM014 串行化更新。
     *
     * <p>实现要点：使用 `SELECT ... FOR UPDATE` 锁定该渠道状态行；状态不存在时返回 `null`，
     * 由调用方插入并由唯一索引兜底并发首次写入。
     *
     * @param channelCode 6 位业务办理渠道代码。
     *
     * @return 返回加锁后的状态；从未收到过 CCM014 的渠道返回 `null`。
     */
    ChannelOperatingStatusRecord lockByChannel(@Param("channelCode") String channelCode);

    /**
     * 查询全部渠道运行状态，供页面展示当前故障/正常标记。
     *
     * <p>实现要点：按渠道代码排序；只读取状态表，渠道名称由公共控制服务合并目标列表。
     *
     * @return 返回全部状态行；没有记录时返回空集合。
     */
    List<ChannelOperatingStatusRecord> findAll();

    /**
     * 新增一条渠道运行状态。
     *
     * <p>实现要点：主键由调用方通过 `SequenceSource` 分配；首次收到 CCM014 时写入。
     *
     * @param record 待持久化的状态记录。
     */
    void insert(ChannelOperatingStatusRecord record);

    /**
     * 按主键和版本号更新渠道运行状态，返回受影响行数供并发冲突判断。
     *
     * <p>实现要点：更新状态、最近一次状态通知、变更时间和 `updated_at`，同时把 `version_no` 加一；
     * `WHERE` 条件必须同时匹配 `id` 和旧版本号。
     *
     * @param record 已带最新字段和旧版本号的状态记录。
     *
     * @return 返回受影响行数；0 表示版本冲突或记录不存在。
     */
    int update(ChannelOperatingStatusRecord record);
}
