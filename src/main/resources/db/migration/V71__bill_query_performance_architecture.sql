-- V71: 票据查询百万级性能架构（PostgreSQL / GaussDB / DM8 / H2 通用）。
-- 1. sim_bill 物化检索与回头票展示快照列：
--    - package_no_rev：反转票据包号列，支持三库通用 B-Tree 尾号秒查；
--    - back_endorsed_flag / currently_back_endorsed_flag / back_endorse_type / back_endorse_label
--      / back_endorse_count / back_endorse_loop_summary / back_endorse_legal_notice：
--      写时物化回头票全血缘诊断结果，彻底消灭 summarizeBills 双嵌套 EXISTS 与列表查询 N+1；
-- 2. sim_bill_stats：16 槽分桶汇总计数表，毫秒级提供票据总数、快捷状态/限制芯片计数及全量状态分布；
-- 3. 补齐全部筛选条件 + 主排序键 (created_at, id) 协同复合 B-Tree 索引，支撑 Keyset 游标分页与秒级检索。

ALTER TABLE sim_bill ADD COLUMN package_no_rev VARCHAR(30);
ALTER TABLE sim_bill ADD COLUMN back_endorsed_flag SMALLINT NOT NULL DEFAULT 0;
ALTER TABLE sim_bill ADD COLUMN currently_back_endorsed_flag SMALLINT NOT NULL DEFAULT 0;
ALTER TABLE sim_bill ADD COLUMN back_endorse_type VARCHAR(32);
ALTER TABLE sim_bill ADD COLUMN back_endorse_label VARCHAR(120);
ALTER TABLE sim_bill ADD COLUMN back_endorse_count INTEGER NOT NULL DEFAULT 0;
ALTER TABLE sim_bill ADD COLUMN back_endorse_loop_summary VARCHAR(400);
ALTER TABLE sim_bill ADD COLUMN back_endorse_legal_notice VARCHAR(500);

CREATE TABLE sim_bill_stats (
    stat_key VARCHAR(64) NOT NULL,
    bucket_id INTEGER NOT NULL,
    stat_count BIGINT NOT NULL DEFAULT 0,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (stat_key, bucket_id)
);

CREATE INDEX idx_sim_bill_pkg_cr
    ON sim_bill (package_no, created_at, id);

CREATE INDEX idx_sim_bill_pkg_rev_cr
    ON sim_bill (package_no_rev, created_at, id);

CREATE INDEX idx_sim_bill_type_cr
    ON sim_bill (bill_type, created_at, id);

CREATE INDEX idx_sim_bill_status_cr
    ON sim_bill (bill_status, created_at, id);

CREATE INDEX idx_sim_bill_circ_cr
    ON sim_bill (circulation_flag, created_at, id);

CREATE INDEX idx_sim_bill_due_cr
    ON sim_bill (due_date, created_at, id);

CREATE INDEX idx_sim_bill_frozen_cr
    ON sim_bill (frozen_flag, created_at, id);

CREATE INDEX idx_sim_bill_stop_cr
    ON sim_bill (stop_payment_flag, created_at, id);

CREATE INDEX idx_sim_bill_overdue_cr
    ON sim_bill (overdue_flag, created_at, id);

CREATE INDEX idx_sim_bill_settled_cr
    ON sim_bill (settled_flag, created_at, id);

CREATE INDEX idx_sim_bill_back_end_cr
    ON sim_bill (back_endorsed_flag, created_at, id);

CREATE INDEX idx_sim_bill_transf_cr
    ON sim_bill (transferability_mark, created_at, id);

CREATE INDEX idx_sim_bill_split_cr
    ON sim_bill (split_flag, created_at, id);

CREATE INDEX idx_sim_bill_risk_cr
    ON sim_bill (risk_status, created_at, id);

CREATE INDEX idx_sim_bill_drawer_cr
    ON sim_bill (drawer_channel_code, drawer_participant_identifier, created_at, id);

CREATE INDEX idx_sim_bill_acceptor_cr
    ON sim_bill (acceptor_channel_code, acceptor_participant_identifier, created_at, id);

CREATE INDEX idx_sim_bill_holder_cr
    ON sim_bill (current_holder_channel_code, current_holder_participant_identifier, created_at, id);

CREATE INDEX idx_sim_bill_holder_code_cr
    ON sim_bill (current_holder_channel_code, current_holder_participant_code, created_at, id);
