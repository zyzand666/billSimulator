package com.finance.billsim.domain;

import java.time.LocalDateTime;
import lombok.Data;

/**
 * 工位成就档案下的一枚已解锁徽章。
 *
 * <p><b>职责契约：</b>数据载体边界：本类只保存徽章标识和本机/服务端认定的最早解锁时间，
 * 不负责判断徽章条件；条件判定仍由前端业务成功回调和服务端合并逻辑完成。
 * <p><b>结构说明：</b>持久化字段包括 `id`、`profileId`、`badgeId`、`unlockedAt`、`createdAt` 和 `updatedAt`；
 * 同一档案下同一 `badgeId` 只允许一行，重复同步按最早时间合并。
 * <p><b>关键不变量：</b>`profileId` 必须指向存在且唯一的 IP 档案；`badgeId` 长度不超过 64；
 * `unlockedAt` 只能在更早时间到达时被前移，不允许被更晚时间覆盖。
 */
@Data
public class AchievementBadgeRecord {
    private Long id;
    private Long profileId;
    private String badgeId;
    private LocalDateTime unlockedAt;
    private String unlockContext;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
