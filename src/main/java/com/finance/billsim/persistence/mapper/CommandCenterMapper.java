package com.finance.billsim.persistence.mapper;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 指挥大屏只读聚合与血缘查询持久化接口。
 *
 * <p><b>职责契约：</b>只执行只读统计查询与血缘事件拉取，不修改任何业务或配置表；
 * 所有 SQL 严格保持 PostgreSQL 16、达梦 DM8 与 GaussDB 三库可移植。
 */
@Mapper
public interface CommandCenterMapper {
    /**
     * 汇总今日报文总量与按方向/处理状态分布。
     *
     * @param dayStart 当日零点时间边界。
     *
     * @return 包含 total_count、inbound_count、outbound_count、success_count、pending_count、rejected_count 的映射。
     */
    Map<String, Object> summarizeMessagesSince(@Param("dayStart") LocalDateTime dayStart);

    /**
     * 汇总历史累计报文总量与业务拒绝数。
     *
     * @return 包含 total_count、rejected_count 的映射。
     */
    Map<String, Object> summarizeAllTimeMessages();

    /**
     * 汇总协议异常拦截数（今日、累计与未解决）。
     *
     * @param dayStart 当日零点时间边界。
     *
     * @return 包含 today_count、total_count、unresolved_count 的映射。
     */
    Map<String, Object> summarizeProtocolFailures(@Param("dayStart") LocalDateTime dayStart);

    /**
     * 按报文编码统计今日命中与失败/拒绝次数，用于协议全景周期表。
     *
     * @param dayStart 当日零点时间边界。
     *
     * @return 每项包含 message_code、total_count、rejected_count。
     */
    List<Map<String, Object>> countMessagesByCodeSince(@Param("dayStart") LocalDateTime dayStart);

    /**
     * 按报文编码统计历史累计命中与失败/拒绝次数，用于协议全景周期表。
     *
     * @return 每项包含 message_code、total_count、rejected_count。
     */
    List<Map<String, Object>> countMessagesByCodeAllTime();

    /**
     * 查询最近一段时间的轻量报文记录，供 Java 侧按分钟分桶生成吞吐趋势图。
     *
     * @param since 起始时间。
     * @param limit 最大扫描条数。
     *
     * @return 每项包含 direction、processing_status、created_at。
     */
    List<Map<String, Object>> findRecentMessagesForTrend(
        @Param("since") LocalDateTime since,
        @Param("limit") int limit
    );

    /**
     * 统计今日各收发渠道的交互流量，用于拓扑节点流量标签。
     *
     * @param dayStart 当日零点时间边界。
     *
     * @return 每项包含 sender_channel_code、receiver_channel_code、msg_count。
     */
    List<Map<String, Object>> countChannelTrafficSince(@Param("dayStart") LocalDateTime dayStart);

    /**
     * 汇总票据台账总体规模与各状态分布。
     *
     * @return 包含票据总张数、可流通/质押/结清/风险统计及金额汇总的映射。
     */
    Map<String, Object> summarizeBillPortfolio();

    /**
     * 汇总指定营业日的付款与交易结算规模。
     *
     * @param businessDate 当前营业日。
     *
     * @return 包含 payment_count、payment_amount 的映射。
     */
    Map<String, Object> summarizePaymentSettlements(@Param("businessDate") LocalDate businessDate);

    /**
     * 汇总指定营业日的票据交易成交规模。
     *
     * @param businessDate 当前营业日。
     *
     * @return 包含 deal_count、deal_amount、settlement_amount 的映射。
     */
    Map<String, Object> summarizeTradeDeals(@Param("businessDate") LocalDate businessDate);

    /**
     * 汇总异步下行 Outbox 队列健康指标。
     *
     * @param dayStart 当日零点时间边界。
     *
     * @return 包含 pending_count、retry_count、failed_count、sent_today_count 的映射。
     */
    Map<String, Object> summarizeOutboxHealth(@Param("dayStart") LocalDateTime dayStart);

    /**
     * 统计当前待人工审批任务总数。
     *
     * @return OPEN 状态任务数。
     */
    long countOpenApprovals();

    /**
     * 查询高频协议拦截错误码排行。
     *
     * @param limit 返回上限。
     *
     * @return 每项包含 error_code、failure_stage、hit_count。
     */
    List<Map<String, Object>> findTopProtocolFailureErrors(@Param("limit") int limit);

    /**
     * 查询高频业务拒绝码排行。
     *
     * @param limit 返回上限。
     *
     * @return 每项包含 error_code、hit_count。
     */
    List<Map<String, Object>> findTopRejectedMessageCodes(@Param("limit") int limit);

    /**
     * 查询最近产生的报文流，用于大屏首屏冷启动填充实时雷达流。
     *
     * @param limit 返回条数。
     *
     * @return 轻量报文摘要列表。
     */
    List<Map<String, Object>> findRecentMessageFeed(@Param("limit") int limit);

    /**
     * 优先查找近期存在拆包记录的代表性票据包号。
     *
     * @return 包含拆分关系或最多子票的 30 位票据包号，若无则返回 null。
     */
    String findFeaturedSplitPackageNo();

    /**
     * 当库中尚无拆包票据时，查找最近活跃的一笔票据包号用于血缘星图展示。
     *
     * @return 30 位票据包号或 null。
     */
    String findLatestActivePackageNo();

    /**
     * 查询指定票据包号下所有子票的全部状态流转事件，按发生时间正序返回。
     *
     * @param packageNo 30 位票据包号。
     *
     * @return 血缘演化时间轴事件列表。
     */
    List<Map<String, Object>> findGenealogyEventsByPackageNo(@Param("packageNo") String packageNo);
}
