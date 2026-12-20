-- V55: trade information extension attributes and full participant account
-- components. Extension attributes keep their original order; participant
-- accounts are stored per party so CIM.033 can replay the original components.

CREATE TABLE sim_trade_info_extension (
    id BIGINT NOT NULL,
    trade_info_id BIGINT NOT NULL,
    ext_name VARCHAR(150) NOT NULL,
    ext_value VARCHAR(2000),
    sort_no INT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    CONSTRAINT pk_sim_trade_info_extension PRIMARY KEY (id)
);

CREATE INDEX idx_sim_trade_info_extension_info
    ON sim_trade_info_extension (trade_info_id);

ALTER TABLE sim_trade_info ADD COLUMN buyer_party_kind VARCHAR(1);
ALTER TABLE sim_trade_info ADD COLUMN buyer_ticket_account VARCHAR(32);
ALTER TABLE sim_trade_info ADD COLUMN buyer_bank_account_name VARCHAR(150);
ALTER TABLE sim_trade_info ADD COLUMN buyer_bank_account_no VARCHAR(32);
ALTER TABLE sim_trade_info ADD COLUMN buyer_open_branch_id VARCHAR(9);

ALTER TABLE sim_trade_info ADD COLUMN seller_party_kind VARCHAR(1);
ALTER TABLE sim_trade_info ADD COLUMN seller_ticket_account VARCHAR(32);
ALTER TABLE sim_trade_info ADD COLUMN seller_bank_account_name VARCHAR(150);
ALTER TABLE sim_trade_info ADD COLUMN seller_bank_account_no VARCHAR(32);
ALTER TABLE sim_trade_info ADD COLUMN seller_open_branch_id VARCHAR(9);

ALTER TABLE sim_trade_info ADD COLUMN registrant_party_kind VARCHAR(1);
ALTER TABLE sim_trade_info ADD COLUMN registrant_ticket_account VARCHAR(32);
ALTER TABLE sim_trade_info ADD COLUMN registrant_bank_account_name VARCHAR(150);
ALTER TABLE sim_trade_info ADD COLUMN registrant_bank_account_no VARCHAR(32);
ALTER TABLE sim_trade_info ADD COLUMN registrant_open_branch_id VARCHAR(9);
