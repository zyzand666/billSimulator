ALTER TABLE sim_discount ADD COLUMN clearing_order_no VARCHAR(24);
ALTER TABLE sim_discount ADD COLUMN settlement_status VARCHAR(16);
ALTER TABLE sim_discount ADD COLUMN settlement_result_code VARCHAR(8);
ALTER TABLE sim_discount ADD COLUMN settlement_failure_code VARCHAR(8);
ALTER TABLE sim_discount ADD COLUMN settlement_notice_message_instance_id BIGINT;
ALTER TABLE sim_discount ADD COLUMN settlement_completed_at TIMESTAMP(6);

ALTER TABLE sim_discount
    ADD CONSTRAINT uk_sim_discount_clearing_order
    UNIQUE (clearing_order_no);
