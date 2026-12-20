-- V60: 票据交易分册扩展（质押式/买断式回购对话报价 CES.004-009、回购意向询价 CES.015-018、再贴现全流程 CES.020-027）。
-- 跨 PostgreSQL 16 / DM8 / GaussDB 可移植增量脚本。

INSERT INTO sim_sequence (sequence_name, sequence_value)
VALUES ('REDISCOUNT_APPLY', 0);

INSERT INTO sim_sequence (sequence_name, sequence_value)
VALUES ('REDISCOUNT_APPLY_ID', 0);

INSERT INTO sim_sequence (sequence_name, sequence_value)
VALUES ('REDISCOUNT_CREDIT_ID', 0);

INSERT INTO sim_sequence (sequence_name, sequence_value)
VALUES ('REDISCOUNT_RELATION_ID', 0);

INSERT INTO sim_sequence (sequence_name, sequence_value)
VALUES ('REDISCOUNT_REL_SEQ', 0);

ALTER TABLE sim_trade_quote ADD COLUMN buy_amount NUMERIC(20, 2);
ALTER TABLE sim_trade_quote ADD COLUMN second_settlement_amount NUMERIC(20, 2);
ALTER TABLE sim_trade_quote ADD COLUMN second_settlement_date DATE;
ALTER TABLE sim_trade_quote ADD COLUMN second_trade_rate NUMERIC(10, 6);
ALTER TABLE sim_trade_quote ADD COLUMN second_pay_interest NUMERIC(20, 2);
ALTER TABLE sim_trade_quote ADD COLUMN select_type VARCHAR(8);
ALTER TABLE sim_trade_quote ADD COLUMN pack_seq VARCHAR(35);

ALTER TABLE sim_trade_bill ADD COLUMN second_tenor_days INTEGER;
ALTER TABLE sim_trade_bill ADD COLUMN second_pay_interest NUMERIC(20, 2);
ALTER TABLE sim_trade_bill ADD COLUMN second_settlement_amount NUMERIC(20, 2);
ALTER TABLE sim_trade_bill ADD COLUMN is_discount VARCHAR(1);
ALTER TABLE sim_trade_bill ADD COLUMN is_allopatric VARCHAR(1);
ALTER TABLE sim_trade_bill ADD COLUMN is_meet_policy VARCHAR(1);
ALTER TABLE sim_trade_bill ADD COLUMN img_info_json VARCHAR(4000);

ALTER TABLE sim_trade_inquiry ADD COLUMN buy_amount NUMERIC(20, 2);
ALTER TABLE sim_trade_inquiry ADD COLUMN select_type VARCHAR(8);
ALTER TABLE sim_trade_inquiry ADD COLUMN pack_seq VARCHAR(35);
ALTER TABLE sim_trade_inquiry ADD COLUMN second_trade_rate NUMERIC(10, 6);
ALTER TABLE sim_trade_inquiry ADD COLUMN yield_rate NUMERIC(20, 12);

ALTER TABLE sim_trade_deal ADD COLUMN second_settlement_amount NUMERIC(20, 2);
ALTER TABLE sim_trade_deal ADD COLUMN first_settlement_date DATE;
ALTER TABLE sim_trade_deal ADD COLUMN second_settlement_date DATE;
ALTER TABLE sim_trade_deal ADD COLUMN second_trade_rate NUMERIC(10, 6);

CREATE TABLE sim_rediscount_apply (
    id BIGINT NOT NULL,
    business_case_id BIGINT NOT NULL,
    application_message_instance_id BIGINT NOT NULL,
    last_message_instance_id BIGINT,
    response_message_instance_id BIGINT,
    apply_id VARCHAR(17) NOT NULL,
    apply_rel_id VARCHAR(10),
    act_type VARCHAR(1) NOT NULL,
    business_type VARCHAR(8) NOT NULL,
    rq_branch VARCHAR(9) NOT NULL,
    rq_user VARCHAR(10) NOT NULL,
    confirm_user VARCHAR(10) NOT NULL,
    cp_branch VARCHAR(9) NOT NULL,
    bill_type VARCHAR(8) NOT NULL,
    media_code VARCHAR(4) NOT NULL,
    draft_number INTEGER NOT NULL,
    sum_amount NUMERIC(20, 2) NOT NULL,
    buy_amount NUMERIC(20, 2),
    tenor_days INTEGER NOT NULL,
    settlement_speed VARCHAR(8) NOT NULL,
    clear_type VARCHAR(8) NOT NULL,
    settlement_mode VARCHAR(8) NOT NULL,
    first_settlement_amount NUMERIC(20, 2),
    second_settlement_amount NUMERIC(20, 2),
    first_settlement_date DATE NOT NULL,
    second_settlement_date DATE,
    trade_rate NUMERIC(10, 6) NOT NULL,
    pay_interest NUMERIC(20, 2),
    apply_status VARCHAR(24) NOT NULL,
    deal_id VARCHAR(20),
    deal_time TIMESTAMP,
    appr_result VARCHAR(8),
    acpt_usr_id VARCHAR(10),
    acpt_usr_name VARCHAR(50),
    acpt_usr_note VARCHAR(300),
    complete_usr_id VARCHAR(10),
    complete_usr_name VARCHAR(50),
    complete_usr_note VARCHAR(300),
    approval_usr_id VARCHAR(10),
    approval_usr_name VARCHAR(50),
    approval_usr_note VARCHAR(300),
    void_note VARCHAR(300),
    version_no INTEGER DEFAULT 0 NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL,
    CONSTRAINT pk_sim_rediscount_apply PRIMARY KEY (id),
    CONSTRAINT uk_sim_rediscount_apply_id UNIQUE (apply_id)
);

CREATE INDEX idx_sim_rediscount_apply_case
    ON sim_rediscount_apply (business_case_id);

CREATE INDEX idx_sim_rediscount_apply_status
    ON sim_rediscount_apply (apply_status, business_type);

CREATE TABLE sim_rediscount_credit (
    id BIGINT NOT NULL,
    branch_code VARCHAR(9) NOT NULL,
    auth_type VARCHAR(1) NOT NULL,
    auth_amount NUMERIC(20, 2) NOT NULL,
    is_valid VARCHAR(1) NOT NULL,
    last_message_instance_id BIGINT,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL,
    CONSTRAINT pk_sim_rediscount_credit PRIMARY KEY (id),
    CONSTRAINT uk_sim_rediscount_credit_key UNIQUE (branch_code, auth_type)
);

CREATE TABLE sim_rediscount_relation (
    id BIGINT NOT NULL,
    cp_branch_code VARCHAR(9) NOT NULL,
    branch_code VARCHAR(9) NOT NULL,
    relation_status VARCHAR(16) NOT NULL,
    last_message_instance_id BIGINT,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL,
    CONSTRAINT pk_sim_rediscount_relation PRIMARY KEY (id),
    CONSTRAINT uk_sim_rediscount_relation_key UNIQUE (cp_branch_code, branch_code)
);
