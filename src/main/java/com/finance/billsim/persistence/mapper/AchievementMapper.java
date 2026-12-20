package com.finance.billsim.persistence.mapper;

import com.finance.billsim.domain.AchievementBadgeRecord;
import com.finance.billsim.domain.AchievementProfileRecord;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 工位成就档案和徽章明细的持久化契约。
 *
 * <p><b>职责契约：</b>持久化边界：本类只声明成就档案、徽章查询与写入 SQL，不自行判断徽章是否应该解锁；
 * 条件判断、时间合并和事务由 `AchievementService` 完成。
 * <p><b>结构说明：</b>主要入口包括 `ensureProfile`、`findProfileByIp`、`touchProfile`、`findBadges`、
 * `insertBadgeIfAbsent`、`updateBadgeIfEarlier` 和 `deleteBadges`；写入使用条件 SQL 保持幂等。
 * <p><b>关键不变量：</b>档案按 `client_ip` 唯一，徽章按 `(profile_id, badge_id)` 唯一；
 * 更新徽章时间只允许前移到更早值，调用方不得用较晚时间覆盖已有记录。
 */
@Mapper
public interface AchievementMapper {
    /**
     * 在档案不存在时创建当前 IP 的成就档案。
     *
     * <p>实现要点：使用 `INSERT ... SELECT ... WHERE NOT EXISTS`，避免并发重复创建；
     * 主键由应用编号序列预分配，已存在时不修改首次和最近访问时间。
     *
     * @param id 由应用编号序列分配的档案主键。
     * @param clientIp 服务端归一化后的工位 IP。
     * @param seenAt 本次访问时间。
     */
    void ensureProfile(
        @Param("id") Long id,
        @Param("clientIp") String clientIp,
        @Param("seenAt") LocalDateTime seenAt
    );

    /**
     * 按工位 IP 查询成就档案。
     *
     * <p>实现要点：`client_ip` 有唯一约束，最多返回一行；未找到时返回 null。
     *
     * @param clientIp 服务端归一化后的工位 IP。
     * @return 成就档案；不存在时返回 null。
     */
    AchievementProfileRecord findProfileByIp(@Param("clientIp") String clientIp);

    /**
     * 刷新档案的最近访问时间。
     *
     * <p>实现要点：只更新 `last_seen_at` 和 `updated_at`，不改变首次访问时间和档案主键。
     *
     * @param id 成就档案主键。
     * @param seenAt 本次访问时间。
     */
    void touchProfile(
        @Param("id") Long id,
        @Param("seenAt") LocalDateTime seenAt
    );

    /**
     * 更新档案的未解锁进度 JSON 与最近访问时间。
     *
     * @param id 成就档案主键。
     * @param progressJson 归一化后的进度 JSON（清空时为 null）。
     * @param seenAt 本次访问时间。
     */
    void updateProfileProgress(
        @Param("id") Long id,
        @Param("progressJson") String progressJson,
        @Param("seenAt") LocalDateTime seenAt
    );

    /**
     * 读取指定档案下的全部徽章。
     *
     * <p>实现要点：按解锁时间和徽章标识排序，便于前端稳定展示；没有记录时返回空列表。
     *
     * @param profileId 成就档案主键。
     * @return 徽章记录列表。
     */
    List<AchievementBadgeRecord> findBadges(@Param("profileId") Long profileId);

    /**
     * 在徽章不存在时写入一条解锁记录（含可选解锁上下文）。
     *
     * <p>实现要点：使用 `INSERT ... SELECT ... WHERE NOT EXISTS`，同一档案和徽章已存在时不产生重复行；
     * 已存在记录的解锁时间由 `updateBadgeIfEarlier` 单独前移。
     *
     * @param id 由应用编号序列分配的徽章主键。
     * @param profileId 成就档案主键。
     * @param badgeId 徽章业务标识。
     * @param unlockedAt 本地或服务端认定的解锁时间。
     * @param unlockContext 解锁时的轻上下文说明，可为空。
     */
    void insertBadgeIfAbsent(
        @Param("id") Long id,
        @Param("profileId") Long profileId,
        @Param("badgeId") String badgeId,
        @Param("unlockedAt") LocalDateTime unlockedAt,
        @Param("unlockContext") String unlockContext
    );

    /**
     * 在已有徽章的解锁时间晚于传入时间时前移解锁时间。
     *
     * <p>实现要点：SQL 带 `unlocked_at > #{unlockedAt}` 条件，只有更早的时间才能覆盖；
     * 相等或更晚的重复同步不会产生更新。
     *
     * @param profileId 成就档案主键。
     * @param badgeId 徽章业务标识。
     * @param unlockedAt 本次同步提供的解锁时间。
     * @param unlockContext 可选解锁上下文；非空时随更早时间一并更新。
     */
    void updateBadgeIfEarlier(
        @Param("profileId") Long profileId,
        @Param("badgeId") String badgeId,
        @Param("unlockedAt") LocalDateTime unlockedAt,
        @Param("unlockContext") String unlockContext
    );

    /**
     * 为已有但尚未记录上下文的徽章补填解锁上下文，不覆盖既有上下文。
     *
     * @param profileId 成就档案主键。
     * @param badgeId 徽章业务标识。
     * @param unlockContext 解锁上下文说明。
     */
    void fillBadgeContextIfMissing(
        @Param("profileId") Long profileId,
        @Param("badgeId") String badgeId,
        @Param("unlockContext") String unlockContext
    );

    /**
     * 删除指定档案下的全部徽章。
     *
     * <p>实现要点：只删除徽章明细，保留档案本体和首次访问时间，供同一工位重新收集。
     *
     * @param profileId 成就档案主键。
     */
    void deleteBadges(@Param("profileId") Long profileId);

    /**
     * 按点亮徽章数量降序、最近解锁时间升序查询全部已上榜工位，用于计算 Top 5 排行榜与当前工位排名。
     *
     * @return 每行包含 `client_ip`、`unlocked_count`、`last_unlocked_at` 的映射列表。
     */
    List<Map<String, Object>> findLeaderboardEntries();
}
