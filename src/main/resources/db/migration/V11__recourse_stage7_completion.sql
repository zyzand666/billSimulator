ALTER TABLE sim_discount ADD COLUMN guarantee_enhancer_channel_code VARCHAR(6);
ALTER TABLE sim_discount ADD COLUMN guarantee_enhancer_participant_code VARCHAR(9);
ALTER TABLE sim_discount ADD COLUMN guarantee_enhancer_participant_identifier VARCHAR(32);
ALTER TABLE sim_discount ADD COLUMN discount_guarantor_channel_code VARCHAR(6);
ALTER TABLE sim_discount ADD COLUMN discount_guarantor_participant_code VARCHAR(9);
ALTER TABLE sim_discount ADD COLUMN discount_guarantor_participant_identifier VARCHAR(32);

ALTER TABLE sim_recourse_settlement
    ADD COLUMN simulated_clearing_outcome VARCHAR(16);

CREATE INDEX idx_sim_discount_bill_status
    ON sim_discount (bill_id, business_status, id);

CREATE INDEX idx_sim_bill_package_range
    ON sim_bill (package_no, range_start_no, range_end_no);
