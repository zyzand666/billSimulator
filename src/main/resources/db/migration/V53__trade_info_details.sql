-- V53: complete trade information registration (CIM.031.001) details.
-- Existing sim_trade_info keeps the registration summary; the four new tables
-- carry contract, invoice, other-voucher and attachment details.

ALTER TABLE sim_trade_info ADD COLUMN bill_id BIGINT;
ALTER TABLE sim_trade_info ADD COLUMN range_start_no BIGINT;
ALTER TABLE sim_trade_info ADD COLUMN range_end_no BIGINT;
ALTER TABLE sim_trade_info ADD COLUMN trade_mode VARCHAR(8);
ALTER TABLE sim_trade_info ADD COLUMN is_verified VARCHAR(1);
ALTER TABLE sim_trade_info ADD COLUMN notes VARCHAR(150);
ALTER TABLE sim_trade_info ADD COLUMN buyer_name VARCHAR(150);
ALTER TABLE sim_trade_info ADD COLUMN buyer_soc_code VARCHAR(32);
ALTER TABLE sim_trade_info ADD COLUMN buyer_dist_type VARCHAR(8);
ALTER TABLE sim_trade_info ADD COLUMN seller_name VARCHAR(150);
ALTER TABLE sim_trade_info ADD COLUMN seller_soc_code VARCHAR(32);
ALTER TABLE sim_trade_info ADD COLUMN seller_dist_type VARCHAR(8);
ALTER TABLE sim_trade_info ADD COLUMN registrant_channel_code VARCHAR(6);
ALTER TABLE sim_trade_info ADD COLUMN registrant_identifier VARCHAR(32);
ALTER TABLE sim_trade_info ADD COLUMN registrant_name VARCHAR(150);
ALTER TABLE sim_trade_info ADD COLUMN registrant_soc_code VARCHAR(32);
ALTER TABLE sim_trade_info ADD COLUMN registrant_dist_type VARCHAR(8);
ALTER TABLE sim_trade_info ADD COLUMN last_message_instance_id BIGINT;
ALTER TABLE sim_trade_info ADD COLUMN updated_at TIMESTAMP;
ALTER TABLE sim_trade_info ADD COLUMN version_no INT DEFAULT 0 NOT NULL;

CREATE TABLE sim_trade_info_contract (
    id BIGINT NOT NULL,
    trade_info_id BIGINT NOT NULL,
    cont_type VARCHAR(8) NOT NULL,
    cont_trade_mode VARCHAR(8),
    cont_no VARCHAR(150) NOT NULL,
    cont_date DATE,
    cont_amount DECIMAL(18, 2),
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP,
    CONSTRAINT pk_sim_trade_info_contract PRIMARY KEY (id)
);

CREATE UNIQUE INDEX uk_sim_trade_info_contract_no
    ON sim_trade_info_contract (trade_info_id, cont_no);

CREATE INDEX idx_sim_trade_info_contract_info
    ON sim_trade_info_contract (trade_info_id);

CREATE TABLE sim_trade_info_invoice (
    id BIGINT NOT NULL,
    trade_info_id BIGINT NOT NULL,
    check_code VARCHAR(150),
    invoice_no VARCHAR(20) NOT NULL,
    invoice_code VARCHAR(12) NOT NULL,
    invoice_amount DECIMAL(18, 2),
    amount_with_tax DECIMAL(18, 2),
    amount_without_tax DECIMAL(18, 2),
    invoice_date DATE,
    invoice_type VARCHAR(8),
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP,
    CONSTRAINT pk_sim_trade_info_invoice PRIMARY KEY (id)
);

CREATE UNIQUE INDEX uk_sim_trade_info_invoice_no
    ON sim_trade_info_invoice (trade_info_id, invoice_code, invoice_no);

CREATE INDEX idx_sim_trade_info_invoice_info
    ON sim_trade_info_invoice (trade_info_id);

CREATE INDEX idx_sim_trade_info_invoice_usage
    ON sim_trade_info_invoice (invoice_code, invoice_no);

CREATE TABLE sim_trade_info_other_voucher (
    id BIGINT NOT NULL,
    trade_info_id BIGINT NOT NULL,
    voucher_no VARCHAR(32) NOT NULL,
    purpose VARCHAR(500),
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP,
    CONSTRAINT pk_sim_trade_info_other_voucher PRIMARY KEY (id)
);

CREATE UNIQUE INDEX uk_sim_trade_info_voucher_no
    ON sim_trade_info_other_voucher (trade_info_id, voucher_no);

CREATE INDEX idx_sim_trade_info_voucher_info
    ON sim_trade_info_other_voucher (trade_info_id);

CREATE TABLE sim_trade_info_attachment (
    id BIGINT NOT NULL,
    trade_info_id BIGINT NOT NULL,
    document_type VARCHAR(8) NOT NULL,
    document_no VARCHAR(150) NOT NULL,
    attachment_no VARCHAR(32) NOT NULL,
    created_at TIMESTAMP NOT NULL,
    CONSTRAINT pk_sim_trade_info_attachment PRIMARY KEY (id)
);

CREATE UNIQUE INDEX uk_sim_trade_info_attachment_no
    ON sim_trade_info_attachment (
        trade_info_id, document_type, document_no, attachment_no
    );

CREATE INDEX idx_sim_trade_info_attachment_info
    ON sim_trade_info_attachment (trade_info_id);

CREATE INDEX idx_sim_trade_info_attachment_doc
    ON sim_trade_info_attachment (trade_info_id, document_type, document_no);
