-- V57: 并发安全约束、高频查询索引与贸易背景主键序列初始化。
-- 1. 清理历史重复 rule_name 的响应策略行（保留最新一条），并增加唯一索引防止并发首次开关插入重复规则。
-- 2. 为报文/下行/票据/协议异常/业务案例及各业务子表补齐高频轮询与关联查询索引。
-- 3. 为贸易背景 6 张表在 sim_sequence 中按当前 MAX(id) 初始化独立发号序列，消除 MAX(id)+1 并发主键冲突。

DELETE FROM sim_scenario_rule
WHERE EXISTS (
    SELECT 1
    FROM sim_scenario_rule newer
    WHERE newer.rule_name = sim_scenario_rule.rule_name
      AND newer.id > sim_scenario_rule.id
);

CREATE UNIQUE INDEX uk_sim_scenario_rule_name
    ON sim_scenario_rule (rule_name);

CREATE INDEX idx_sim_outbox_message_instance
    ON sim_outbox (message_instance_id, id);

CREATE INDEX idx_sim_delivery_attempt_outbox
    ON sim_delivery_attempt (outbox_id, id);

CREATE INDEX idx_sim_bill_created
    ON sim_bill (created_at, id);

CREATE INDEX idx_sim_bill_parent
    ON sim_bill (parent_bill_id);

CREATE INDEX idx_sim_bill_holder
    ON sim_bill (current_holder_channel_code, current_holder_participant_identifier);

CREATE INDEX idx_sim_message_original_id
    ON sim_message (original_message_id);

CREATE INDEX idx_sim_message_processing_status
    ON sim_message (processing_status);

CREATE INDEX idx_sim_protocol_failure_stage
    ON sim_protocol_failure (failure_stage);

CREATE INDEX idx_sim_business_case_status
    ON sim_business_case (business_status, id);

CREATE INDEX idx_sim_endorsement_case
    ON sim_endorsement (business_case_id);

CREATE INDEX idx_sim_collection_case
    ON sim_collection (business_case_id);

CREATE INDEX idx_sim_guarantee_case
    ON sim_guarantee (business_case_id);

CREATE INDEX idx_sim_pledge_case
    ON sim_pledge (business_case_id);

CREATE INDEX idx_sim_pledge_package_status
    ON sim_pledge (package_no, application_status);

CREATE INDEX idx_sim_pledge_release_case
    ON sim_pledge_release (business_case_id);

CREATE INDEX idx_sim_discount_case
    ON sim_discount (business_case_id);

CREATE INDEX idx_sim_discount_redemption_case
    ON sim_discount_redemption (business_case_id);

CREATE INDEX idx_sim_recourse_case
    ON sim_recourse (business_case_id);

INSERT INTO sim_sequence (sequence_name, sequence_value)
SELECT 'TRADE_INFO_ID', (SELECT COALESCE(MAX(id), 0) FROM sim_trade_info)
WHERE NOT EXISTS (
    SELECT 1 FROM sim_sequence WHERE sequence_name = 'TRADE_INFO_ID'
);

INSERT INTO sim_sequence (sequence_name, sequence_value)
SELECT 'TRADE_INFO_CONTRACT_ID', (SELECT COALESCE(MAX(id), 0) FROM sim_trade_info_contract)
WHERE NOT EXISTS (
    SELECT 1 FROM sim_sequence WHERE sequence_name = 'TRADE_INFO_CONTRACT_ID'
);

INSERT INTO sim_sequence (sequence_name, sequence_value)
SELECT 'TRADE_INFO_INVOICE_ID', (SELECT COALESCE(MAX(id), 0) FROM sim_trade_info_invoice)
WHERE NOT EXISTS (
    SELECT 1 FROM sim_sequence WHERE sequence_name = 'TRADE_INFO_INVOICE_ID'
);

INSERT INTO sim_sequence (sequence_name, sequence_value)
SELECT 'TRADE_INFO_OTHER_VOUCHER_ID', (SELECT COALESCE(MAX(id), 0) FROM sim_trade_info_other_voucher)
WHERE NOT EXISTS (
    SELECT 1 FROM sim_sequence WHERE sequence_name = 'TRADE_INFO_OTHER_VOUCHER_ID'
);

INSERT INTO sim_sequence (sequence_name, sequence_value)
SELECT 'TRADE_INFO_ATTACHMENT_ID', (SELECT COALESCE(MAX(id), 0) FROM sim_trade_info_attachment)
WHERE NOT EXISTS (
    SELECT 1 FROM sim_sequence WHERE sequence_name = 'TRADE_INFO_ATTACHMENT_ID'
);

INSERT INTO sim_sequence (sequence_name, sequence_value)
SELECT 'TRADE_INFO_EXTENSION_ID', (SELECT COALESCE(MAX(id), 0) FROM sim_trade_info_extension)
WHERE NOT EXISTS (
    SELECT 1 FROM sim_sequence WHERE sequence_name = 'TRADE_INFO_EXTENSION_ID'
);
