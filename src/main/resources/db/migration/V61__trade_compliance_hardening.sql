-- V61: 票据交易分册合规加固（对话报价双边轮次与转发报文关联、产品标识及高频查询索引）。
-- 跨 PostgreSQL 16 / DM8 / GaussDB / H2 可移植增量脚本。

ALTER TABLE sim_trade_quote ADD COLUMN last_sender_branch VARCHAR(9);
ALTER TABLE sim_trade_quote ADD COLUMN forward_message_id VARCHAR(35);
ALTER TABLE sim_trade_quote ADD COLUMN seller_product_id VARCHAR(9);
ALTER TABLE sim_trade_quote ADD COLUMN buyer_product_id VARCHAR(9);

CREATE INDEX idx_sim_trade_quote_app_msg
    ON sim_trade_quote (application_message_instance_id);

CREATE INDEX idx_sim_trade_quote_fwd_msg
    ON sim_trade_quote (forward_message_id);

CREATE INDEX idx_sim_trade_quote_status
    ON sim_trade_quote (quote_status, business_type);

CREATE INDEX idx_sim_trade_quote_due_date
    ON sim_trade_quote (second_settlement_date);

CREATE INDEX idx_sim_trade_click_case
    ON sim_trade_click_quote (business_case_id);

CREATE INDEX idx_sim_trade_click_app_msg
    ON sim_trade_click_quote (application_message_instance_id);

CREATE INDEX idx_sim_trade_anon_case
    ON sim_trade_anonymous_quote (business_case_id);

CREATE INDEX idx_sim_trade_anon_app_msg
    ON sim_trade_anonymous_quote (application_message_instance_id);

CREATE INDEX idx_sim_trade_anon_match
    ON sim_trade_anonymous_quote (quote_status, trade_direction, bill_type, tenor_code);

CREATE INDEX idx_sim_trade_inq_app_msg
    ON sim_trade_inquiry (application_message_instance_id);

CREATE INDEX idx_sim_trade_deal_case
    ON sim_trade_deal (business_case_id);

CREATE INDEX idx_sim_trade_deal_due_date
    ON sim_trade_deal (deal_status, second_settlement_date);

CREATE INDEX idx_sim_rediscount_rel_branch
    ON sim_rediscount_relation (branch_code, relation_status);
