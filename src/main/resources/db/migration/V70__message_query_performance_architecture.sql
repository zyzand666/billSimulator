-- V70: 报文查询百万级性能架构（Phase 1 + Phase 2，PostgreSQL / GaussDB / DM8 / H2 通用）。
-- 1. sim_message 物化检索与展示快照列：
--    - event_time：统一时间列，替代 COALESCE(received_at, created_at) 激活时间索引；
--    - sender_channel_code / receiver_channel_code：直接落库 6 位业务渠道号，消除渠道筛选双 EXISTS 与跨表名称子查询；
--    - original_message_code / bill_type：写时冗余原报文号与票据种类，消除自关联与回表 sim_bill；
--    - subrange_start_no / subrange_end_no：数值化子票起止区间，消除 SUBSTRING/POSITION/CAST；
--    - business_result_status / business_subtype：写时提取 XML 业务结果与子类型，彻底禁止列表查询回表 sim_message_payload.raw_xml；
--    - is_broadcast：固化全市场广播标记；
--    - delivery_status / delivery_mode / delivery_endpoint_url / delivery_route_match_type / delivery_route_match_label / delivery_target_count：
--      写时及 Outbox 状态流转时同步投递摘要，彻底消灭 messageSelect 中 10+ 个 sim_outbox 关联子查询；
--    - package_no_rev / message_id_rev / original_message_id_rev：反转尾号列，支持三库通用 B-Tree 尾号秒查。
-- 2. sim_message_stats：16 槽分桶汇总计数表，消除 /api/dashboard 与 /api/system/sidebar-summary 全表 COUNT(*)。
-- 3. 补齐高频筛选与 Keyset 游标分页所需的复合 B-Tree 索引。

ALTER TABLE sim_message ADD COLUMN event_time TIMESTAMP(6);
ALTER TABLE sim_message ADD COLUMN sender_channel_code VARCHAR(6);
ALTER TABLE sim_message ADD COLUMN receiver_channel_code VARCHAR(6);
ALTER TABLE sim_message ADD COLUMN original_message_code VARCHAR(20);
ALTER TABLE sim_message ADD COLUMN bill_type VARCHAR(8);
ALTER TABLE sim_message ADD COLUMN subrange_start_no BIGINT;
ALTER TABLE sim_message ADD COLUMN subrange_end_no BIGINT;
ALTER TABLE sim_message ADD COLUMN business_result_status VARCHAR(16);
ALTER TABLE sim_message ADD COLUMN business_subtype VARCHAR(16);
ALTER TABLE sim_message ADD COLUMN is_broadcast SMALLINT NOT NULL DEFAULT 0;
ALTER TABLE sim_message ADD COLUMN delivery_status VARCHAR(16);
ALTER TABLE sim_message ADD COLUMN delivery_mode VARCHAR(20);
ALTER TABLE sim_message ADD COLUMN delivery_endpoint_url VARCHAR(500);
ALTER TABLE sim_message ADD COLUMN delivery_route_match_type VARCHAR(32);
ALTER TABLE sim_message ADD COLUMN delivery_route_match_label VARCHAR(200);
ALTER TABLE sim_message ADD COLUMN delivery_target_count INTEGER NOT NULL DEFAULT 0;
ALTER TABLE sim_message ADD COLUMN package_no_rev VARCHAR(30);
ALTER TABLE sim_message ADD COLUMN message_id_rev VARCHAR(35);
ALTER TABLE sim_message ADD COLUMN original_message_id_rev VARCHAR(35);

UPDATE sim_message
SET event_time = COALESCE(received_at, created_at)
WHERE event_time IS NULL;

UPDATE sim_message
SET is_broadcast = 1
WHERE direction = 'D'
  AND (
      receiver_participant_code IN ('999999', '999999999')
      OR logical_direction = 'EX_TO_ALL'
  );

UPDATE sim_message
SET subrange_start_no = CAST(SUBSTRING(business_subrange, 1, POSITION(',' IN business_subrange) - 1) AS BIGINT),
    subrange_end_no = CAST(SUBSTRING(business_subrange, POSITION(',' IN business_subrange) + 1) AS BIGINT)
WHERE business_subrange LIKE '%,%'
  AND subrange_start_no IS NULL;

CREATE TABLE sim_message_stats (
    stat_key VARCHAR(32) NOT NULL,
    bucket_id INTEGER NOT NULL,
    stat_count BIGINT NOT NULL DEFAULT 0,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (stat_key, bucket_id)
);

CREATE INDEX idx_sim_msg_event_time_id
    ON sim_message (event_time, id);

CREATE INDEX idx_sim_msg_code_time_id
    ON sim_message (message_code, event_time, id);

CREATE INDEX idx_sim_msg_orig_code_id
    ON sim_message (original_message_code, id);

CREATE INDEX idx_sim_msg_pkg_range_id
    ON sim_message (business_package_no, subrange_start_no, subrange_end_no, id);

CREATE INDEX idx_sim_msg_sender_ch_id
    ON sim_message (sender_channel_code, id);

CREATE INDEX idx_sim_msg_receiver_ch_id
    ON sim_message (receiver_channel_code, id);

CREATE INDEX idx_sim_msg_proc_st_id
    ON sim_message (processing_status, id);

CREATE INDEX idx_sim_msg_deliv_st_id
    ON sim_message (delivery_status, id);

CREATE INDEX idx_sim_msg_route_type_id
    ON sim_message (delivery_route_match_type, id);

CREATE INDEX idx_sim_msg_dir_bc_id
    ON sim_message (direction, is_broadcast, id);

CREATE INDEX idx_sim_msg_bill_type_id
    ON sim_message (bill_type, id);

CREATE INDEX idx_sim_msg_orig_id_id
    ON sim_message (original_message_id, id);

CREATE INDEX idx_sim_msg_pkg_rev_id
    ON sim_message (package_no_rev, id);

CREATE INDEX idx_sim_msg_msgid_rev_id
    ON sim_message (message_id_rev, id);

CREATE INDEX idx_sim_msg_origid_rev_id
    ON sim_message (original_message_id_rev, id);

CREATE INDEX idx_sim_msg_corr_code_dir
    ON sim_message (correlation_id, message_code, direction, id);

CREATE INDEX idx_sim_bill_pkg_type
    ON sim_bill (package_no, bill_type);
