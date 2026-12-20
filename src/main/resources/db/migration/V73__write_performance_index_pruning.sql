-- V73: 写入性能优化——裁剪高频写表（sim_bill / sim_message / sim_outbox）的冗余前缀索引与超低区分度标志列索引。
-- 仅删除已被更宽复合索引左前缀完全覆盖、或区分度极低（2~3 值）且未命中关键查询路径的索引；
-- 全量保留 Keyset 游标分页、尾号反转检索、渠道双路 UNION、稀有快捷芯片（冻结/止付/回头票）、参与方与日终批处理索引。
-- PostgreSQL / GaussDB / H2 均原生支持 DROP INDEX IF EXISTS；存量达梦 DM8 实例由 GlobalPerformanceIndexInitializer 启动期幂等清理。

-- 1. sim_bill：35 -> 21 个二级索引（减少 40% B-Tree 写入/状态流转更新维护成本）
DROP INDEX IF EXISTS idx_sim_bill_package;
DROP INDEX IF EXISTS idx_sim_bill_pkg_type;
DROP INDEX IF EXISTS idx_sim_bill_holder;
DROP INDEX IF EXISTS idx_sim_bill_holder_code;
DROP INDEX IF EXISTS idx_sim_bill_acceptor;
DROP INDEX IF EXISTS idx_sim_bill_status_circ;
DROP INDEX IF EXISTS idx_sim_bill_due_acceptor;
DROP INDEX IF EXISTS idx_sim_bill_type_cr;
DROP INDEX IF EXISTS idx_sim_bill_circ_cr;
DROP INDEX IF EXISTS idx_sim_bill_overdue_cr;
DROP INDEX IF EXISTS idx_sim_bill_settled_cr;
DROP INDEX IF EXISTS idx_sim_bill_transf_cr;
DROP INDEX IF EXISTS idx_sim_bill_split_cr;
DROP INDEX IF EXISTS idx_sim_bill_risk_cr;

-- 2. sim_message：32 -> 21 个二级索引（减少 34% B-Tree 写入与状态更新维护成本）
DROP INDEX IF EXISTS idx_sim_message_correlation;
DROP INDEX IF EXISTS idx_sim_message_package;
DROP INDEX IF EXISTS idx_sim_message_original_id;
DROP INDEX IF EXISTS idx_sim_message_processing_status;
DROP INDEX IF EXISTS idx_sim_message_code;
DROP INDEX IF EXISTS idx_sim_message_created_at;
DROP INDEX IF EXISTS idx_sim_message_received_at;
DROP INDEX IF EXISTS idx_sim_message_dir_status;
DROP INDEX IF EXISTS idx_sim_message_receiver_id;
DROP INDEX IF EXISTS idx_sim_msg_bill_type_id;
DROP INDEX IF EXISTS idx_sim_msg_route_type_id;

-- 3. sim_outbox：10 -> 7 个二级索引（减少 30% 下行队列写入与状态流转维护成本）
DROP INDEX IF EXISTS idx_sim_outbox_status_scheduled;
DROP INDEX IF EXISTS idx_sim_outbox_due;
DROP INDEX IF EXISTS idx_sim_outbox_type_id;
