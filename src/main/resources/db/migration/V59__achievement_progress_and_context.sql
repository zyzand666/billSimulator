-- 成就系统增强：工位级未解锁进度持久化与徽章解锁上下文留痕。
-- 跨 PostgreSQL 16 / DM8 / GaussDB 可移植增量脚本。

ALTER TABLE sim_achievement_profile
    ADD COLUMN progress_json TEXT;

ALTER TABLE sim_achievement_badge
    ADD COLUMN unlock_context VARCHAR(500);
