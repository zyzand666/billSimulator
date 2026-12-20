ALTER TABLE sim_protocol_failure
    ADD COLUMN message_id VARCHAR(35);
ALTER TABLE sim_protocol_failure
    ADD COLUMN original_message_id VARCHAR(35);
ALTER TABLE sim_protocol_failure
    ADD COLUMN original_message_code VARCHAR(20);
ALTER TABLE sim_protocol_failure
    ADD COLUMN business_package_no VARCHAR(30);

CREATE INDEX idx_protocol_failure_message_id
    ON sim_protocol_failure (message_id);
CREATE INDEX idx_protocol_failure_original_message_id
    ON sim_protocol_failure (original_message_id);
CREATE INDEX idx_protocol_failure_original_message_code
    ON sim_protocol_failure (original_message_code);
CREATE INDEX idx_protocol_failure_package
    ON sim_protocol_failure (business_package_no);
