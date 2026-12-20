package com.finance.billsim.persistence.mapper;

import com.finance.billsim.domain.ChannelSessionEventRecord;
import com.finance.billsim.domain.ChannelSessionRecord;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 渠道登录/退出会话和会话事件的持久化契约。
 *
 * <p><b>职责契约：</b>持久化边界：本类只声明会话行、事件行的查询和写入 SQL，
 * 不判断登录门禁、不生成 CCM006，也不决定内部/外部路由。
 * <p><b>结构说明：</b>查询包括按渠道读取、加锁读取、事件分页和事件计数；
 * 写入包括会话新增/更新和事件追加。乐观锁条件更新返回受影响行数。
 * <p><b>关键不变量：</b>同一渠道只能有一行会话；`lockByChannel` 必须使用 `FOR UPDATE`；
 * 更新必须带 `version_no`，受影响行数不等于 1 时由调用方按并发冲突处理。
 */
@Mapper
public interface ChannelSessionMapper {
    /**
     * 按渠道代码读取当前会话。
     *
     * <p>实现要点：使用唯一索引 `uk_sim_channel_session_channel` 精确匹配 6 位渠道代码。
     *
     * @param channelCode 6 位业务办理渠道代码。
     *
     * @return 返回匹配的会话；未登录过的渠道返回 `null`。
     */
    ChannelSessionRecord findByChannel(@Param("channelCode") String channelCode);

    /**
     * 查询指定渠道最近一次 CCM007 强制退出事件。
     *
     * <p>实现要点：限定强退事件，按创建时间和主键排序。
     *
     * @param channelCode 六位业务办理渠道代码。
     * @return 最近强制退出事件，无记录时返回空。
     */
    ChannelSessionEventRecord findLatestForcedLogout(@Param("channelCode") String channelCode);

    /**
     * 按渠道代码加行锁读取当前会话，供登录/退出状态机串行化并发请求。
     *
     * <p>实现要点：使用 `SELECT ... FOR UPDATE` 锁定该渠道会话行；会话不存在时返回 `null`，
     * 由调用方插入并由唯一索引兜底并发首次登录。
     *
     * @param channelCode 6 位业务办理渠道代码。
     *
     * @return 返回加锁后的会话；未登录过的渠道返回 `null`。
     */
    ChannelSessionRecord lockByChannel(@Param("channelCode") String channelCode);

    /**
     * 查询全部已建立的渠道会话，供管理端列表和内部筛选使用。
     *
     * <p>实现要点：只读取会话表，不联表业务渠道；页面需要的渠道名称由管理服务合并目标列表。
     *
     * @return 返回按渠道代码排序的会话列表；没有会话时返回空集合。
     */
    List<ChannelSessionRecord> findAll();

    /**
     * 新增一条渠道会话。
     *
     * <p>实现要点：主键由调用方通过 `SequenceSource` 分配；首次登录和首次退出都必须先插入。
     *
     * @param record 待持久化的会话记录。
     */
    void insert(ChannelSessionRecord record);

    /**
     * 按主键和版本号更新会话，返回受影响行数供并发冲突判断。
     *
     * <p>实现要点：更新状态、最近动作、请求/应答摘要、登录/退出时间和系统日期/状态，
     * 同时把 `version_no` 加一；`WHERE` 条件必须同时匹配 `id` 和旧版本号。
     *
     * @param record 已带最新字段和旧版本号的会话记录。
     *
     * @return 返回受影响行数；0 表示版本冲突或记录不存在。
     */
    int update(ChannelSessionRecord record);

    /**
     * 追加一条会话事件。
     *
     * <p>实现要点：事件只插入不更新；主键由调用方通过 `SequenceSource` 分配。
     *
     * @param record 待持久化的会话事件。
     */
    void insertEvent(ChannelSessionEventRecord record);

    /**
     * 按渠道分页查询会话事件，按事件时间和主键倒序。
     *
     * <p>实现要点：使用 `OFFSET ... FETCH NEXT ... ROWS ONLY` 保证 PostgreSQL、GaussDB 和 DM8 兼容。
     *
     * @param channelCode 6 位业务办理渠道代码。
     * @param offset 跳过的记录数，从 0 开始。
     * @param limit 本页最大记录数。
     *
     * @return 返回当前页事件；没有记录时返回空集合。
     */
    List<ChannelSessionEventRecord> findEvents(
        @Param("channelCode") String channelCode,
        @Param("offset") int offset,
        @Param("limit") int limit
    );

    /**
     * 统计指定渠道的会话事件总数。
     *
     * <p>实现要点：只做计数，不读取事件正文。
     *
     * @param channelCode 6 位业务办理渠道代码。
     *
     * @return 返回事件总数；没有记录时返回 0。
     */
    long countEvents(@Param("channelCode") String channelCode);

    /**
     * 统计指定渠道历史登录成功事件数。
     *
     * <p>实现要点：只统计 `LOGIN_SUCCESS`，供首次登录时判断是否需要补发票交所 CCM013 证书通知。
     *
     * @param channelCode 6 位业务办理渠道代码。
     *
     * @return 历史登录成功事件数。
     */
    long countLoginSuccessEvents(@Param("channelCode") String channelCode);
}
