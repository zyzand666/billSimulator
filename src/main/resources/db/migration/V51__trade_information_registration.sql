-- V51: trade information registration (CIM.031.001).
CREATE TABLE sim_trade_info (
    id BIGINT NOT NULL,
    package_no VARCHAR(30) NOT NULL,
    subrange VARCHAR(25),
    bill_behavior VARCHAR(8) NOT NULL,
    bill_behavior_seq VARCHAR(5),
    registration_date DATE NOT NULL,
    registration_type VARCHAR(8) NOT NULL,
    trade_amount DECIMAL(18, 2) NOT NULL,
    buyer_channel_code VARCHAR(6),
    buyer_identifier VARCHAR(32),
    seller_channel_code VARCHAR(6),
    seller_identifier VARCHAR(32),
    record_status VARCHAR(16) NOT NULL,
    created_at TIMESTAMP NOT NULL,
    CONSTRAINT pk_sim_trade_info PRIMARY KEY (id)
);

CREATE INDEX idx_sim_trade_info_package
    ON sim_trade_info (package_no, bill_behavior);
