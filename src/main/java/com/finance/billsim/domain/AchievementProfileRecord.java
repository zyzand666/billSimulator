package com.finance.billsim.domain;

import java.time.LocalDateTime;
import lombok.Data;

/**
 * 按工位固定 IP 保存的成就档案。
 *
 * <p><b>职责契约：</b>数据载体边界：本类只保存成就档案的持久化字段，通过 Lombok 提供访问器；
 * 档案的创建、时间戳合并和权限判断由成就服务统一完成。
 * <p><b>结构说明：</b>持久化字段包括 `id`、`clientIp`、`firstSeenAt`、`lastSeenAt`、`createdAt` 和 `updatedAt`；
 * 一个客户端 IP 对应一行档案，徽章明细通过 `sim_achievement_badge.profile_id` 关联。
 * <p><b>关键不变量：</b>`clientIp` 由服务端从请求来源解析并归一化，不能由客户端请求体指定；
 * 同一 IP 只允许一份档案，重复同步不得重复创建。
 */
@Data
public class AchievementProfileRecord {
    private Long id;
    private String clientIp;
    private String progressJson;
    private LocalDateTime firstSeenAt;
    private LocalDateTime lastSeenAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
