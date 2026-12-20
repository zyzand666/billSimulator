-- V58: P1 高频查询、日终批处理与对账文件索引补齐（PostgreSQL / GaussDB / DM8 通用 B-Tree）。
-- 1. sim_message：补齐报文创建时间、接收时间、方向+处理状态、发送方/接收方参与者及包号+报文号索引。
-- 2. sim_bill：补齐承兑人、到期日+承兑渠道、票据状态+流通标记及结清状态+更新时间索引。
-- 3. sim_outbox：补齐调度时间与计划+发送状态索引。
-- 4. sim_endorsement / sim_pledge / sim_payment / sim_recourse_settlement / sim_clearing_request / sim_trade_info：
--    补齐日终文件生成、活跃质押、结算清算与贸易背景分页排序所需索引。

CREATE INDEX idx_sim_message_created_at
    ON sim_message (message_created_at, id);

CREATE INDEX idx_sim_message_received_at
    ON sim_message (received_at, id);

CREATE INDEX idx_sim_message_dir_status
    ON sim_message (direction, processing_status, id);

CREATE INDEX idx_sim_message_sender_id
    ON sim_message (sender_participant_code, id);

CREATE INDEX idx_sim_message_receiver_id
    ON sim_message (receiver_participant_code, id);

CREATE INDEX idx_sim_message_pkg_code
    ON sim_message (business_package_no, message_code, id);

CREATE INDEX idx_sim_bill_acceptor
    ON sim_bill (acceptor_channel_code, acceptor_participant_identifier);

CREATE INDEX idx_sim_bill_due_acceptor
    ON sim_bill (due_date, acceptor_channel_code);

CREATE INDEX idx_sim_bill_status_circ
    ON sim_bill (bill_status, circulation_flag, id);

CREATE INDEX idx_sim_bill_settled_updated
    ON sim_bill (settled_flag, updated_at);

CREATE INDEX idx_sim_outbox_scheduled
    ON sim_outbox (scheduled_at, id);

CREATE INDEX idx_sim_outbox_plan_status
    ON sim_outbox (plan_id, send_status);

CREATE INDEX idx_sim_endorsement_bill_status
    ON sim_endorsement (bill_id, application_status);

CREATE INDEX idx_sim_pledge_pledgee_status
    ON sim_pledge (pledgee_channel_code, application_status);

CREATE INDEX idx_sim_payment_settle_status
    ON sim_payment (settlement_date, payment_status, id);

CREATE INDEX idx_sim_recourse_settle_date
    ON sim_recourse_settlement (business_date, settlement_status);

CREATE INDEX idx_sim_clearing_status_queued
    ON sim_clearing_request (clearing_status, queued_at, id);

CREATE INDEX idx_sim_clearing_created_status
    ON sim_clearing_request (created_at, clearing_status);

CREATE INDEX idx_sim_trade_info_updated
    ON sim_trade_info (updated_at, id);

CREATE INDEX idx_sim_trade_info_status_upd
    ON sim_trade_info (record_status, updated_at, id);

CREATE INDEX idx_sim_trade_info_reg_date
    ON sim_trade_info (registration_date, id);
