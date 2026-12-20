-- Bill Simulator Dameng DM8 baseline
-- Target: DM8 8.1.x, Oracle compatible mode (COMPATIBLE_MODE=2), UTF-8
-- Generated from Flyway migrations V1-V73 by tools/build_dameng_baseline.ps1.
-- Do not edit manually. DM8 DDL is auto-committed; run only against an empty schema.
-- Run in the target schema: connect as the schema owner, or execute SET SCHEMA <schema> first.
-- ============================================================
-- Source: V1__baseline.sql
-- ============================================================
CREATE TABLE sim_sequence (
    sequence_name VARCHAR(64 CHAR) PRIMARY KEY,
    sequence_value BIGINT NOT NULL
) STORAGE(USING LONG ROW);

INSERT INTO sim_sequence (sequence_name, sequence_value)
VALUES ('EXCHANGE_MESSAGE', 0);

INSERT INTO sim_sequence (sequence_name, sequence_value)
VALUES ('VIRTUAL_B_MESSAGE', 0);

INSERT INTO sim_sequence (sequence_name, sequence_value)
VALUES ('PARTICIPANT_A_MESSAGE', 0);

INSERT INTO sim_sequence (sequence_name, sequence_value)
VALUES ('BILL_PACKAGE', 0);

CREATE TABLE sim_message (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    message_code VARCHAR(20 CHAR) NOT NULL,
    message_version VARCHAR(8 CHAR) NOT NULL,
    direction VARCHAR(8 CHAR) NOT NULL,
    logical_direction VARCHAR(32 CHAR),
    transport_message_id VARCHAR(20 CHAR),
    transport_reference_id VARCHAR(20 CHAR),
    message_id VARCHAR(35 CHAR),
    message_created_at TIMESTAMP(6),
    original_message_id VARCHAR(35 CHAR),
    original_created_at TIMESTAMP(6),
    correlation_id VARCHAR(64 CHAR) NOT NULL,
    root_message_id BIGINT,
    parent_message_id BIGINT,
    business_case_id BIGINT,
    business_key VARCHAR(128 CHAR),
    business_package_no VARCHAR(30 CHAR),
    business_subrange VARCHAR(25 CHAR),
    sender_participant_code VARCHAR(9 CHAR),
    receiver_participant_code VARCHAR(9 CHAR),
    business_initiator_code VARCHAR(9 CHAR),
    counterparty_code VARCHAR(9 CHAR),
    message_origin VARCHAR(16 CHAR),
    processing_status VARCHAR(24 CHAR) NOT NULL,
    processing_result_code VARCHAR(32 CHAR),
    external_result_code VARCHAR(16 CHAR),
    scenario_id BIGINT,
    received_at TIMESTAMP(6),
    processed_at TIMESTAMP(6),
    completed_at TIMESTAMP(6),
    version_no BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_message_correlation ON sim_message (correlation_id);
CREATE INDEX idx_sim_message_case ON sim_message (business_case_id);
CREATE INDEX idx_sim_message_package ON sim_message (business_package_no);
CREATE INDEX idx_sim_message_code ON sim_message (message_code, id);

CREATE TABLE sim_message_payload (
    message_instance_id BIGINT PRIMARY KEY,
    raw_transport_bytes BLOB,
    raw_header VARCHAR(191 CHAR),
    raw_xml CLOB,
    normalized_xml CLOB,
    body_length INTEGER,
    body_sha256 VARCHAR(64 CHAR),
    signature_result CLOB,
    encryption_result CLOB,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP
) STORAGE(USING LONG ROW);

CREATE TABLE sim_message_validation (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    message_instance_id BIGINT NOT NULL,
    validation_stage VARCHAR(32 CHAR) NOT NULL,
    success_flag SMALLINT NOT NULL,
    error_code VARCHAR(64 CHAR),
    error_path VARCHAR(500 CHAR),
    error_message VARCHAR(1000 CHAR),
    details_json CLOB,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP
) STORAGE(USING LONG ROW);

CREATE TABLE sim_message_relation (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    parent_message_instance_id BIGINT NOT NULL,
    child_message_instance_id BIGINT NOT NULL,
    relation_type VARCHAR(32 CHAR) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_sim_message_relation
        UNIQUE (parent_message_instance_id, child_message_instance_id, relation_type)
) STORAGE(USING LONG ROW);

CREATE TABLE sim_business_case (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    business_type VARCHAR(32 CHAR) NOT NULL,
    business_status VARCHAR(32 CHAR) NOT NULL,
    root_message_instance_id BIGINT,
    business_key VARCHAR(128 CHAR),
    initiator_participant_code VARCHAR(9 CHAR),
    counterparty_participant_code VARCHAR(9 CHAR),
    same_participant_flag SMALLINT NOT NULL DEFAULT 0,
    current_step VARCHAR(64 CHAR),
    version_no BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_business_case_key ON sim_business_case (business_key);

CREATE TABLE sim_bill (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    package_no VARCHAR(30 CHAR) NOT NULL,
    range_start_no BIGINT,
    range_end_no BIGINT,
    original_package_no VARCHAR(30 CHAR),
    parent_bill_id BIGINT,
    media_code VARCHAR(4 CHAR) NOT NULL,
    bill_type VARCHAR(8 CHAR),
    bill_source VARCHAR(8 CHAR),
    face_amount NUMERIC(20,2) NOT NULL,
    standard_amount NUMERIC(20,2),
    issue_date DATE,
    due_date DATE,
    bill_status VARCHAR(16 CHAR) NOT NULL,
    circulation_flag VARCHAR(32 CHAR) NOT NULL,
    risk_status VARCHAR(8 CHAR),
    transferability_mark VARCHAR(8 CHAR),
    current_holder_participant_code VARCHAR(9 CHAR),
    current_holder_participant_identifier VARCHAR(32 CHAR),
    current_holder_channel_code VARCHAR(6 CHAR),
    drawer_participant_code VARCHAR(9 CHAR),
    drawer_participant_identifier VARCHAR(32 CHAR),
    drawer_channel_code VARCHAR(6 CHAR),
    acceptor_participant_code VARCHAR(9 CHAR),
    acceptor_participant_identifier VARCHAR(32 CHAR),
    acceptor_channel_code VARCHAR(6 CHAR),
    payee_participant_code VARCHAR(9 CHAR),
    payee_participant_identifier VARCHAR(32 CHAR),
    payee_channel_code VARCHAR(6 CHAR),
    split_flag SMALLINT NOT NULL DEFAULT 1,
    frozen_flag SMALLINT NOT NULL DEFAULT 0,
    stop_payment_flag SMALLINT NOT NULL DEFAULT 0,
    settled_flag SMALLINT NOT NULL DEFAULT 0,
    version_no BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_bill_package ON sim_bill (package_no);

CREATE TABLE sim_bill_party_role (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    bill_id BIGINT NOT NULL,
    party_role VARCHAR(32 CHAR) NOT NULL,
    participant_code VARCHAR(9 CHAR),
    business_channel_code VARCHAR(6 CHAR),
    subject_identifier VARCHAR(32 CHAR),
    effective_from TIMESTAMP(6) NOT NULL,
    effective_to TIMESTAMP(6),
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_bill_party_role_bill ON sim_bill_party_role (bill_id, party_role);

CREATE TABLE sim_endorsement (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    business_case_id BIGINT NOT NULL,
    application_message_instance_id BIGINT NOT NULL,
    bill_id BIGINT NOT NULL,
    package_no VARCHAR(30 CHAR) NOT NULL,
    subrange VARCHAR(25 CHAR),
    subrange_end_no VARCHAR(25 CHAR),
    endorsement_amount NUMERIC(20,2) NOT NULL,
    standard_amount NUMERIC(20,2),
    transferability_mark VARCHAR(8 CHAR),
    endorser_participant_code VARCHAR(9 CHAR) NOT NULL,
    endorser_participant_identifier VARCHAR(32 CHAR),
    endorsee_participant_code VARCHAR(9 CHAR) NOT NULL,
    endorsee_participant_identifier VARCHAR(32 CHAR),
    endorsee_channel_code VARCHAR(6 CHAR),
    application_status VARCHAR(24 CHAR) NOT NULL,
    acceptance_message_instance_id BIGINT,
    override_reason VARCHAR(256 CHAR),
    version_no BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_endorsement_application
    ON sim_endorsement (application_message_instance_id);

CREATE TABLE sim_bill_state_event (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    bill_id BIGINT NOT NULL,
    business_case_id BIGINT,
    trigger_message_instance_id BIGINT,
    event_type VARCHAR(64 CHAR) NOT NULL,
    old_bill_status VARCHAR(16 CHAR),
    new_bill_status VARCHAR(16 CHAR),
    old_circulation_flag VARCHAR(32 CHAR),
    new_circulation_flag VARCHAR(32 CHAR),
    old_holder_participant_code VARCHAR(9 CHAR),
    new_holder_participant_code VARCHAR(9 CHAR),
    event_time TIMESTAMP(6) NOT NULL,
    operator_type VARCHAR(16 CHAR) NOT NULL,
    operator_id VARCHAR(64 CHAR),
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_bill_state_event_bill ON sim_bill_state_event (bill_id, id);

CREATE TABLE sim_outbox (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    message_instance_id BIGINT NOT NULL,
    target_participant_code VARCHAR(9 CHAR),
    target_kind VARCHAR(16 CHAR) NOT NULL,
    endpoint_url VARCHAR(500 CHAR),
    sequence_no INTEGER NOT NULL,
    depends_on_outbox_id BIGINT,
    send_status VARCHAR(16 CHAR) NOT NULL,
    scheduled_at TIMESTAMP(6) NOT NULL,
    next_retry_at TIMESTAMP(6),
    retry_count INTEGER NOT NULL DEFAULT 0,
    max_retry_count INTEGER NOT NULL DEFAULT 5,
    lock_owner VARCHAR(64 CHAR),
    lock_until TIMESTAMP(6),
    last_error_code VARCHAR(64 CHAR),
    last_error_message VARCHAR(1000 CHAR),
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_outbox_due ON sim_outbox (send_status, scheduled_at, id);

CREATE TABLE sim_delivery_attempt (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    outbox_id BIGINT NOT NULL,
    attempt_no INTEGER NOT NULL,
    started_at TIMESTAMP(6) NOT NULL,
    finished_at TIMESTAMP(6),
    result_status VARCHAR(16 CHAR) NOT NULL,
    http_status INTEGER,
    response_summary VARCHAR(1000 CHAR),
    error_code VARCHAR(64 CHAR),
    error_message VARCHAR(1000 CHAR),
    duration_ms BIGINT,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP
) STORAGE(USING LONG ROW);

CREATE TABLE sim_virtual_action (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    business_case_id BIGINT NOT NULL,
    action_type VARCHAR(32 CHAR) NOT NULL,
    actor_participant_code VARCHAR(9 CHAR) NOT NULL,
    trigger_message_instance_id BIGINT NOT NULL,
    generated_message_instance_id BIGINT,
    action_mode VARCHAR(16 CHAR) NOT NULL,
    action_status VARCHAR(24 CHAR) NOT NULL,
    idempotency_key VARCHAR(128 CHAR) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    completed_at TIMESTAMP(6),
    CONSTRAINT uk_sim_virtual_action UNIQUE (idempotency_key)
) STORAGE(USING LONG ROW);

CREATE TABLE sim_participant (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    business_channel_code VARCHAR(6 CHAR) NOT NULL,
    participant_code VARCHAR(9 CHAR) NOT NULL,
    participant_name VARCHAR(200 CHAR) NOT NULL,
    participant_mode VARCHAR(16 CHAR) NOT NULL,
    endpoint_type VARCHAR(16 CHAR),
    endpoint_url VARCHAR(500 CHAR),
    enabled SMALLINT NOT NULL DEFAULT 1,
    timeout_ms INTEGER NOT NULL DEFAULT 5000,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_sim_participant UNIQUE (business_channel_code, participant_code)
) STORAGE(USING LONG ROW);

INSERT INTO sim_participant (
    business_channel_code, participant_code, participant_name,
    participant_mode, endpoint_type, endpoint_url
) VALUES
('100000', '100000001', '机构A', 'A', 'HTTP', 'http://localhost:8080/dev/ticket-system/downlink'),
('200000', '200000001', '虚拟机构B', 'VIRTUAL_B', 'INTERNAL', NULL),
('000000', '000000000', '票交所仿真', 'EXCHANGE', 'INTERNAL', NULL);

INSERT INTO sim_bill (
    package_no, range_start_no, range_end_no, original_package_no,
    media_code, bill_type, bill_source, face_amount, standard_amount,
    issue_date, due_date, bill_status, circulation_flag, risk_status,
    transferability_mark, current_holder_participant_code,
    current_holder_participant_identifier, current_holder_channel_code
) VALUES (
    '500000000000000000000000000001', 1, 100, '500000000000000000000000000001',
    'ME02', 'AC01', 'CS01', 100000.00, 100.00,
    DATE '2026-01-01', DATE '2027-12-31', '已收票', '可流通', 'RS00',
    'EM00', '100000001', 'A-CORP', '100000'
);

INSERT INTO sim_bill (
    package_no, range_start_no, range_end_no, original_package_no,
    media_code, bill_type, bill_source, face_amount, standard_amount,
    issue_date, due_date, bill_status, circulation_flag, risk_status,
    transferability_mark, current_holder_participant_code,
    current_holder_participant_identifier, current_holder_channel_code
) VALUES (
    '500000000000000000000000000002', 1, 100, '500000000000000000000000000002',
    'ME02', 'AC01', 'CS01', 100000.00, 100.00,
    DATE '2026-01-01', DATE '2027-12-31', '已收票', '可流通', 'RS00',
    'EM00', '100000001', 'A-CORP', '100000'
);

INSERT INTO sim_bill (
    package_no, range_start_no, range_end_no, original_package_no,
    media_code, bill_type, bill_source, face_amount, standard_amount,
    issue_date, due_date, bill_status, circulation_flag, risk_status,
    transferability_mark, current_holder_participant_code,
    current_holder_participant_identifier, current_holder_channel_code
) VALUES (
    '500000000000000000000000000003', 1, 100, '500000000000000000000000000003',
    'ME02', 'AC01', 'CS01', 100000.00, 100.00,
    DATE '2026-01-01', DATE '2027-12-31', '已收票', '可流通', 'RS00',
    'EM00', '100000001', 'A-CORP', '100000'
);

CREATE TABLE sim_audit_log (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    trace_id VARCHAR(64 CHAR),
    action_type VARCHAR(64 CHAR) NOT NULL,
    resource_type VARCHAR(32 CHAR) NOT NULL,
    resource_id VARCHAR(128 CHAR),
    operator_id VARCHAR(64 CHAR),
    operator_role VARCHAR(64 CHAR),
    before_summary CLOB,
    after_summary CLOB,
    reason VARCHAR(500 CHAR),
    client_ip VARCHAR(64 CHAR),
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP
) STORAGE(USING LONG ROW);

-- ============================================================
-- Source: V2__approval_business.sql
-- ============================================================
CREATE TABLE sim_collection (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    business_case_id BIGINT NOT NULL,
    application_message_instance_id BIGINT NOT NULL,
    bill_id BIGINT NOT NULL,
    package_no VARCHAR(30 CHAR) NOT NULL,
    subrange VARCHAR(25 CHAR),
    collection_amount NUMERIC(20,2) NOT NULL,
    standard_amount NUMERIC(20,2),
    drawer_channel_code VARCHAR(6 CHAR),
    drawer_participant_identifier VARCHAR(32 CHAR),
    payee_participant_code VARCHAR(9 CHAR),
    payee_participant_identifier VARCHAR(32 CHAR),
    payee_channel_code VARCHAR(6 CHAR),
    collection_status VARCHAR(24 CHAR) NOT NULL,
    response_message_instance_id BIGINT,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_collection_bill ON sim_collection (bill_id, id);

CREATE TABLE sim_guarantee (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    business_case_id BIGINT NOT NULL,
    application_message_instance_id BIGINT NOT NULL,
    bill_id BIGINT NOT NULL,
    package_no VARCHAR(30 CHAR) NOT NULL,
    subrange VARCHAR(25 CHAR),
    guarantee_amount NUMERIC(20,2) NOT NULL,
    standard_amount NUMERIC(20,2),
    guaranteed_party_channel_code VARCHAR(6 CHAR),
    guaranteed_party_participant_code VARCHAR(9 CHAR),
    guaranteed_party_participant_identifier VARCHAR(32 CHAR),
    guarantor_channel_code VARCHAR(6 CHAR),
    guarantor_participant_code VARCHAR(9 CHAR),
    guarantor_participant_identifier VARCHAR(32 CHAR),
    original_bill_status VARCHAR(16 CHAR) NOT NULL,
    original_circulation_flag VARCHAR(32 CHAR) NOT NULL,
    application_status VARCHAR(24 CHAR) NOT NULL,
    response_message_instance_id BIGINT,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_guarantee_bill ON sim_guarantee (bill_id, id);

CREATE TABLE sim_pledge (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    business_case_id BIGINT NOT NULL,
    application_message_instance_id BIGINT NOT NULL,
    bill_id BIGINT NOT NULL,
    package_no VARCHAR(30 CHAR) NOT NULL,
    subrange VARCHAR(25 CHAR),
    pledge_amount NUMERIC(20,2) NOT NULL,
    standard_amount NUMERIC(20,2),
    released_amount NUMERIC(20,2) NOT NULL DEFAULT 0,
    pledgor_channel_code VARCHAR(6 CHAR),
    pledgor_participant_code VARCHAR(9 CHAR),
    pledgor_participant_identifier VARCHAR(32 CHAR),
    pledgee_channel_code VARCHAR(6 CHAR),
    pledgee_participant_code VARCHAR(9 CHAR),
    pledgee_participant_identifier VARCHAR(32 CHAR),
    original_bill_status VARCHAR(16 CHAR) NOT NULL,
    original_circulation_flag VARCHAR(32 CHAR) NOT NULL,
    application_status VARCHAR(24 CHAR) NOT NULL,
    response_message_instance_id BIGINT,
    released_at TIMESTAMP(6),
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_pledge_bill ON sim_pledge (bill_id, id);

CREATE TABLE sim_pledge_release (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    business_case_id BIGINT NOT NULL,
    application_message_instance_id BIGINT NOT NULL,
    pledge_id BIGINT NOT NULL,
    package_no VARCHAR(30 CHAR) NOT NULL,
    subrange VARCHAR(25 CHAR),
    release_amount NUMERIC(20,2) NOT NULL,
    applicant_channel_code VARCHAR(6 CHAR),
    applicant_participant_code VARCHAR(9 CHAR),
    applicant_participant_identifier VARCHAR(32 CHAR),
    original_circulation_flag VARCHAR(32 CHAR),
    release_status VARCHAR(24 CHAR) NOT NULL,
    response_message_instance_id BIGINT,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_pledge_release_bill ON sim_pledge_release (package_no, id);

CREATE TABLE sim_credit_enhancement (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    business_case_id BIGINT NOT NULL,
    application_message_instance_id BIGINT NOT NULL,
    business_category VARCHAR(8 CHAR) NOT NULL,
    registration_type VARCHAR(8 CHAR) NOT NULL,
    enhancer_channel_code VARCHAR(6 CHAR),
    enhancer_participant_code VARCHAR(9 CHAR),
    enhancer_participant_identifier VARCHAR(32 CHAR),
    enhanced_party_channel_code VARCHAR(6 CHAR),
    enhanced_party_participant_code VARCHAR(9 CHAR),
    enhanced_party_participant_identifier VARCHAR(32 CHAR),
    credit_amount NUMERIC(20,2) NOT NULL,
    record_status VARCHAR(16 CHAR) NOT NULL,
    version_no BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_credit_enhancement_key
    ON sim_credit_enhancement (
        business_category, enhancer_participant_code,
        enhanced_party_participant_code, record_status
    );

-- ============================================================
-- Source: V3__simulation_control.sql
-- ============================================================
CREATE TABLE sim_scenario_rule (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    rule_name VARCHAR(200 CHAR) NOT NULL,
    priority INTEGER NOT NULL DEFAULT 100,
    message_code VARCHAR(20 CHAR),
    business_type VARCHAR(32 CHAR),
    counterparty_channel_code VARCHAR(6 CHAR),
    amount_min NUMERIC(20,2),
    amount_max NUMERIC(20,2),
    action VARCHAR(24 CHAR) NOT NULL,
    delay_seconds INTEGER NOT NULL DEFAULT 0,
    max_hits INTEGER,
    hit_count INTEGER NOT NULL DEFAULT 0,
    enabled SMALLINT NOT NULL DEFAULT 1,
    version_no BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_scenario_rule_match
    ON sim_scenario_rule (enabled, priority, id);

CREATE TABLE sim_scenario_hit (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    scenario_rule_id BIGINT NOT NULL,
    application_message_instance_id BIGINT NOT NULL,
    business_case_id BIGINT,
    matched_action VARCHAR(24 CHAR) NOT NULL,
    execute_at TIMESTAMP(6),
    outcome VARCHAR(32 CHAR) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_scenario_hit_application
    ON sim_scenario_hit (application_message_instance_id);

CREATE TABLE sim_approval_task (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    business_case_id BIGINT NOT NULL,
    application_message_instance_id BIGINT NOT NULL,
    scenario_rule_id BIGINT,
    action VARCHAR(24 CHAR) NOT NULL,
    action_mode VARCHAR(16 CHAR) NOT NULL,
    action_status VARCHAR(24 CHAR) NOT NULL,
    execute_at TIMESTAMP(6),
    last_error VARCHAR(1000 CHAR),
    completed_at TIMESTAMP(6),
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_sim_approval_task_case UNIQUE (business_case_id)
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_approval_task_due
    ON sim_approval_task (action_status, execute_at, id);

CREATE TABLE sim_protocol_failure (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    correlation_id VARCHAR(64 CHAR),
    message_code VARCHAR(20 CHAR),
    direction VARCHAR(8 CHAR),
    transport_message_id VARCHAR(20 CHAR),
    body_length INTEGER,
    body_sha256 VARCHAR(64 CHAR),
    raw_transport_bytes BLOB,
    raw_header VARCHAR(191 CHAR),
    raw_xml CLOB,
    failure_stage VARCHAR(32 CHAR) NOT NULL,
    error_code VARCHAR(64 CHAR) NOT NULL,
    error_message VARCHAR(2000 CHAR),
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_protocol_failure_created
    ON sim_protocol_failure (created_at, id);

-- ============================================================
-- Source: V4__discount_business.sql
-- ============================================================
CREATE TABLE sim_discount (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    business_case_id BIGINT NOT NULL,
    application_message_instance_id BIGINT NOT NULL,
    bill_id BIGINT NOT NULL,
    package_no VARCHAR(30 CHAR) NOT NULL,
    subrange VARCHAR(25 CHAR),
    discount_amount NUMERIC(20,2) NOT NULL,
    standard_amount NUMERIC(20,2),
    business_category VARCHAR(8 CHAR) NOT NULL,
    discount_rate NUMERIC(10,6) NOT NULL,
    discount_interest NUMERIC(20,2) NOT NULL,
    settlement_mode VARCHAR(8 CHAR),
    clearing_type VARCHAR(8 CHAR),
    settlement_date DATE,
    settlement_amount NUMERIC(20,2),
    redemption_open_date DATE,
    redemption_due_date DATE,
    transferability_mark VARCHAR(8 CHAR),
    applicant_channel_code VARCHAR(6 CHAR),
    applicant_participant_code VARCHAR(9 CHAR),
    applicant_participant_identifier VARCHAR(32 CHAR),
    investor_channel_code VARCHAR(6 CHAR),
    investor_participant_code VARCHAR(9 CHAR),
    investor_participant_identifier VARCHAR(32 CHAR),
    original_bill_status VARCHAR(16 CHAR) NOT NULL,
    original_circulation_flag VARCHAR(32 CHAR) NOT NULL,
    original_holder_participant_code VARCHAR(9 CHAR),
    original_holder_participant_identifier VARCHAR(32 CHAR),
    original_holder_channel_code VARCHAR(6 CHAR),
    business_status VARCHAR(24 CHAR) NOT NULL,
    response_message_instance_id BIGINT,
    redeemed_at TIMESTAMP(6),
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_discount_bill ON sim_discount (bill_id, id);
CREATE INDEX idx_sim_discount_repo
    ON sim_discount (package_no, business_category, business_status);

CREATE TABLE sim_discount_redemption (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    business_case_id BIGINT NOT NULL,
    application_message_instance_id BIGINT NOT NULL,
    discount_id BIGINT NOT NULL,
    package_no VARCHAR(30 CHAR) NOT NULL,
    subrange VARCHAR(25 CHAR),
    redemption_amount NUMERIC(20,2) NOT NULL,
    redemption_rate NUMERIC(10,6) NOT NULL,
    redemption_interest NUMERIC(20,2) NOT NULL,
    settlement_mode VARCHAR(8 CHAR),
    clearing_type VARCHAR(8 CHAR),
    settlement_date DATE,
    settlement_amount NUMERIC(20,2),
    applicant_channel_code VARCHAR(6 CHAR),
    applicant_participant_code VARCHAR(9 CHAR),
    applicant_participant_identifier VARCHAR(32 CHAR),
    redemption_status VARCHAR(24 CHAR) NOT NULL,
    response_message_instance_id BIGINT,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_discount_redemption_bill
    ON sim_discount_redemption (package_no, id);

-- ============================================================
-- Source: V5__transfer_discount_trade.sql
-- ============================================================
INSERT INTO sim_sequence (sequence_name, sequence_value)
VALUES ('TRADE_QUOTE', 0);

INSERT INTO sim_sequence (sequence_name, sequence_value)
VALUES ('TRADE_DEAL', 0);

CREATE TABLE sim_trade_quote (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    business_case_id BIGINT NOT NULL,
    application_message_instance_id BIGINT NOT NULL,
    quote_id VARCHAR(20 CHAR) NOT NULL,
    quote_message_id VARCHAR(35 CHAR),
    business_type VARCHAR(8 CHAR) NOT NULL,
    trade_direction VARCHAR(8 CHAR) NOT NULL,
    seller_branch VARCHAR(9 CHAR) NOT NULL,
    seller_user VARCHAR(10 CHAR),
    buyer_branch VARCHAR(9 CHAR) NOT NULL,
    buyer_user VARCHAR(10 CHAR),
    package_no VARCHAR(30 CHAR) NOT NULL,
    subrange VARCHAR(25 CHAR),
    bill_type VARCHAR(8 CHAR),
    media_code VARCHAR(4 CHAR),
    draft_number INTEGER,
    sum_amount NUMERIC(20,2) NOT NULL,
    standard_amount NUMERIC(20,2),
    tenor_days INTEGER,
    partial_deal VARCHAR(1 CHAR),
    quote_time VARCHAR(8 CHAR),
    settlement_speed VARCHAR(8 CHAR),
    clear_type VARCHAR(8 CHAR),
    latest_settlement_time VARCHAR(8 CHAR),
    settlement_mode VARCHAR(8 CHAR),
    settlement_amount NUMERIC(20,2),
    settlement_date DATE,
    trade_rate NUMERIC(10,6),
    pay_interest NUMERIC(20,2),
    yield_rate NUMERIC(20,12),
    due_date DATE,
    maturity_date DATE,
    original_bill_status VARCHAR(16 CHAR) NOT NULL,
    original_circulation_flag VARCHAR(32 CHAR) NOT NULL,
    original_holder_participant_code VARCHAR(9 CHAR),
    original_holder_participant_identifier VARCHAR(32 CHAR),
    original_holder_channel_code VARCHAR(6 CHAR),
    quote_status VARCHAR(24 CHAR) NOT NULL,
    response_message_instance_id BIGINT,
    deal_id VARCHAR(20 CHAR),
    deal_time TIMESTAMP(6),
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_sim_trade_quote_id UNIQUE (quote_id)
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_trade_quote_case ON sim_trade_quote (business_case_id);
CREATE INDEX idx_sim_trade_quote_package ON sim_trade_quote (package_no, quote_status);

-- ============================================================
-- Source: V6__complete_stage4_trade_family.sql
-- ============================================================
INSERT INTO sim_sequence (sequence_name, sequence_value)
VALUES ('TRADE_INQUIRY', 0);

INSERT INTO sim_sequence (sequence_name, sequence_value)
VALUES ('TRADE_CLICK_QUOTE', 0);

INSERT INTO sim_sequence (sequence_name, sequence_value)
VALUES ('TRADE_ANONYMOUS_QUOTE', 0);

ALTER TABLE sim_trade_quote
    ADD COLUMN original_sum_amount NUMERIC(20,2);

ALTER TABLE sim_trade_quote
    ADD COLUMN filled_amount NUMERIC(20,2) DEFAULT 0 NOT NULL;

ALTER TABLE sim_trade_quote
    ADD COLUMN remaining_amount NUMERIC(20,2);

ALTER TABLE sim_trade_quote
    ADD COLUMN clearing_status VARCHAR(24 CHAR) DEFAULT 'COMPLETED' NOT NULL;

UPDATE sim_trade_quote
SET original_sum_amount = sum_amount,
    remaining_amount = CASE
        WHEN quote_status = 'ACCEPTED' THEN 0
        ELSE sum_amount - filled_amount
    END;

CREATE TABLE sim_trade_bill (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    trade_object_type VARCHAR(32 CHAR) NOT NULL,
    trade_object_id BIGINT NOT NULL,
    package_no VARCHAR(30 CHAR) NOT NULL,
    subrange VARCHAR(25 CHAR),
    bill_type VARCHAR(8 CHAR),
    media_code VARCHAR(4 CHAR),
    face_amount NUMERIC(20,2) NOT NULL,
    standard_amount NUMERIC(20,2),
    issue_date DATE,
    due_date DATE,
    maturity_date DATE,
    discount_date DATE,
    tenor_days INTEGER,
    pay_interest NUMERIC(20,2),
    settlement_amount NUMERIC(20,2),
    instrument_status VARCHAR(24 CHAR) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_sim_trade_bill
        UNIQUE (trade_object_type, trade_object_id, package_no, subrange)
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_trade_bill_object
    ON sim_trade_bill (trade_object_type, trade_object_id, instrument_status);

INSERT INTO sim_trade_bill (
    trade_object_type, trade_object_id, package_no, subrange,
    bill_type, media_code, face_amount, standard_amount,
    due_date, maturity_date, tenor_days, pay_interest,
    settlement_amount, instrument_status
)
SELECT 'DIALOGUE_QUOTE', id, package_no, subrange,
       bill_type, media_code, sum_amount, standard_amount,
       due_date, maturity_date, tenor_days, pay_interest,
       settlement_amount,
       CASE WHEN quote_status = 'ACCEPTED' THEN 'FILLED' ELSE 'ACTIVE' END
FROM sim_trade_quote;

CREATE TABLE sim_trade_inquiry (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    business_case_id BIGINT NOT NULL,
    application_message_instance_id BIGINT NOT NULL,
    current_message_instance_id BIGINT,
    response_message_instance_id BIGINT,
    req_id VARCHAR(16 CHAR) NOT NULL,
    req_time DATE NOT NULL,
    quote_operation VARCHAR(1 CHAR) NOT NULL,
    modification_count INTEGER DEFAULT 0 NOT NULL,
    business_type VARCHAR(8 CHAR) NOT NULL,
    trade_direction VARCHAR(8 CHAR) NOT NULL,
    send_range VARCHAR(1 CHAR),
    send_users VARCHAR(1000 CHAR),
    initiator_branch VARCHAR(9 CHAR) NOT NULL,
    product_id VARCHAR(9 CHAR),
    initiator_user VARCHAR(10 CHAR) NOT NULL,
    forward_branch VARCHAR(9 CHAR),
    forward_user VARCHAR(10 CHAR),
    bill_type VARCHAR(8 CHAR),
    media_code VARCHAR(4 CHAR),
    sum_amount NUMERIC(20,2),
    min_tenor_code VARCHAR(8 CHAR),
    max_tenor_code VARCHAR(8 CHAR),
    trade_rate NUMERIC(10,6),
    trade_counterparty_type VARCHAR(1000 CHAR),
    accept_type VARCHAR(1000 CHAR),
    accepting_branch_type VARCHAR(1000 CHAR),
    notes VARCHAR(50 CHAR),
    inquiry_status VARCHAR(24 CHAR) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_sim_trade_inquiry_id UNIQUE (req_id)
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_trade_inquiry_case
    ON sim_trade_inquiry (business_case_id);

CREATE TABLE sim_trade_click_quote (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    business_case_id BIGINT NOT NULL,
    application_message_instance_id BIGINT NOT NULL,
    current_message_instance_id BIGINT,
    response_message_instance_id BIGINT,
    quote_id VARCHAR(16 CHAR) NOT NULL,
    quote_rel_id VARCHAR(35 CHAR) NOT NULL,
    forward_number INTEGER DEFAULT 0 NOT NULL,
    business_type VARCHAR(8 CHAR) NOT NULL,
    trade_direction VARCHAR(8 CHAR) NOT NULL,
    anonymous_flag VARCHAR(1 CHAR) NOT NULL,
    trade_scope VARCHAR(8 CHAR) NOT NULL,
    initiator_branch VARCHAR(9 CHAR) NOT NULL,
    initiator_user VARCHAR(10 CHAR) NOT NULL,
    product_id VARCHAR(9 CHAR),
    responder_branch VARCHAR(9 CHAR),
    responder_user VARCHAR(10 CHAR),
    bill_type VARCHAR(8 CHAR) NOT NULL,
    media_code VARCHAR(4 CHAR) NOT NULL,
    trade_rate NUMERIC(10,6) NOT NULL,
    partial_deal VARCHAR(1 CHAR) NOT NULL,
    quote_time VARCHAR(16 CHAR),
    latest_settlement_time VARCHAR(16 CHAR),
    settlement_speed VARCHAR(8 CHAR),
    settlement_date DATE,
    settlement_mode VARCHAR(8 CHAR),
    clear_type VARCHAR(8 CHAR),
    payment_confirmation VARCHAR(1 CHAR),
    tenor_days_begin INTEGER,
    tenor_days_end INTEGER,
    due_date_begin DATE,
    due_date_end DATE,
    sum_amount NUMERIC(20,2) NOT NULL,
    filled_amount NUMERIC(20,2) DEFAULT 0 NOT NULL,
    remaining_amount NUMERIC(20,2) NOT NULL,
    minimum_bill_amount NUMERIC(20,2),
    draft_number INTEGER,
    pay_interest NUMERIC(20,2),
    settlement_amount NUMERIC(20,2),
    tenor_average_days INTEGER,
    yield_rate NUMERIC(20,12),
    trade_counterparty_type VARCHAR(1000 CHAR),
    clear_mode VARCHAR(8 CHAR),
    accept_type VARCHAR(1000 CHAR),
    accept_code VARCHAR(1000 CHAR),
    accepting_branch_type VARCHAR(1000 CHAR),
    accepting_branch_code VARCHAR(1000 CHAR),
    credit_enhancer_type VARCHAR(1000 CHAR),
    credit_enhancer_code VARCHAR(1000 CHAR),
    quote_status VARCHAR(24 CHAR) NOT NULL,
    clearing_status VARCHAR(24 CHAR),
    deal_id VARCHAR(20 CHAR),
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_sim_trade_click_id UNIQUE (quote_id)
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_trade_click_status
    ON sim_trade_click_quote (quote_status, trade_direction);

CREATE TABLE sim_trade_anonymous_quote (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    business_case_id BIGINT NOT NULL,
    application_message_instance_id BIGINT NOT NULL,
    current_message_instance_id BIGINT,
    response_message_instance_id BIGINT,
    quote_id VARCHAR(16 CHAR) NOT NULL,
    business_type VARCHAR(8 CHAR) NOT NULL,
    trade_direction VARCHAR(8 CHAR) NOT NULL,
    initiator_branch VARCHAR(9 CHAR) NOT NULL,
    initiator_user VARCHAR(10 CHAR) NOT NULL,
    product_id VARCHAR(9 CHAR),
    matched_branch VARCHAR(9 CHAR),
    matched_user VARCHAR(10 CHAR),
    bill_type VARCHAR(8 CHAR) NOT NULL,
    media_code VARCHAR(4 CHAR) NOT NULL,
    trade_rate NUMERIC(10,6) NOT NULL,
    buy_amount NUMERIC(20,2) NOT NULL,
    tenor_days INTEGER NOT NULL,
    tenor_code VARCHAR(8 CHAR) NOT NULL,
    first_settlement_date DATE NOT NULL,
    second_settlement_date DATE NOT NULL,
    settlement_speed VARCHAR(8 CHAR) NOT NULL,
    settlement_mode VARCHAR(8 CHAR) NOT NULL,
    clear_type VARCHAR(8 CHAR) NOT NULL,
    accept_type VARCHAR(1000 CHAR),
    accepting_branch_type VARCHAR(1000 CHAR),
    quote_status VARCHAR(24 CHAR) NOT NULL,
    deal_status VARCHAR(8 CHAR),
    deal_id VARCHAR(20 CHAR),
    submitted_amount NUMERIC(20,2),
    submitted_number INTEGER,
    close_time VARCHAR(16 CHAR),
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_sim_trade_anon_id UNIQUE (quote_id)
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_trade_anon_status
    ON sim_trade_anonymous_quote (quote_status);

CREATE TABLE sim_trade_deal (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    business_case_id BIGINT NOT NULL,
    trade_object_type VARCHAR(32 CHAR) NOT NULL,
    trade_object_id BIGINT NOT NULL,
    deal_id VARCHAR(20 CHAR) NOT NULL,
    trade_type VARCHAR(8 CHAR) NOT NULL,
    business_type VARCHAR(8 CHAR) NOT NULL,
    seller_branch VARCHAR(9 CHAR),
    buyer_branch VARCHAR(9 CHAR),
    seller_user VARCHAR(10 CHAR),
    buyer_user VARCHAR(10 CHAR),
    deal_amount NUMERIC(20,2) NOT NULL,
    settlement_amount NUMERIC(20,2),
    trade_rate NUMERIC(10,6),
    clearing_status VARCHAR(24 CHAR) NOT NULL,
    deal_status VARCHAR(24 CHAR) NOT NULL,
    failure_reason VARCHAR(500 CHAR),
    response_message_instance_id BIGINT,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_sim_trade_deal_id UNIQUE (deal_id)
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_trade_deal_object
    ON sim_trade_deal (trade_object_type, trade_object_id, deal_status);

-- ============================================================
-- Source: V7__business_subject_master_data.sql
-- ============================================================
CREATE TABLE sim_business_channel (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    channel_code VARCHAR(6 CHAR) NOT NULL,
    channel_type VARCHAR(16 CHAR) NOT NULL,
    channel_name VARCHAR(150 CHAR) NOT NULL,
    channel_status VARCHAR(16 CHAR) NOT NULL,
    soc_code VARCHAR(18 CHAR),
    clearing_bank_code VARCHAR(12 CHAR),
    clearing_mode VARCHAR(8 CHAR),
    settlement_confirmation VARCHAR(8 CHAR),
    effective_from DATE,
    effective_to DATE,
    version_no BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_sim_business_channel UNIQUE (channel_code)
) STORAGE(USING LONG ROW);

CREATE TABLE sim_branch_participant (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    business_channel_code VARCHAR(6 CHAR) NOT NULL,
    participant_code VARCHAR(9 CHAR) NOT NULL,
    participant_business_code VARCHAR(21 CHAR),
    branch_type VARCHAR(8 CHAR) NOT NULL,
    branch_class VARCHAR(8 CHAR) NOT NULL,
    full_name_zh VARCHAR(60 CHAR) NOT NULL,
    full_name_en VARCHAR(200 CHAR),
    short_name_zh VARCHAR(60 CHAR),
    short_name_en VARCHAR(90 CHAR),
    soc_code VARCHAR(18 CHAR),
    province_code VARCHAR(8 CHAR),
    corporate_class VARCHAR(8 CHAR),
    product_begin_date DATE,
    product_end_date DATE,
    branch_status VARCHAR(16 CHAR) NOT NULL,
    transaction_account_status VARCHAR(16 CHAR),
    custody_account_status VARCHAR(16 CHAR),
    legal_representative VARCHAR(60 CHAR),
    registered_capital NUMERIC(20,2),
    address VARCHAR(150 CHAR),
    contact_name VARCHAR(20 CHAR),
    contact_phone VARCHAR(20 CHAR),
    fax VARCHAR(20 CHAR),
    post_code VARCHAR(6 CHAR),
    system_bank_code VARCHAR(12 CHAR),
    note VARCHAR(150 CHAR),
    version_no BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_sim_branch_participant
        UNIQUE (business_channel_code, participant_code)
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_branch_participant_code
    ON sim_branch_participant (participant_code, branch_status);

CREATE TABLE sim_branch_trader (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    business_channel_code VARCHAR(6 CHAR) NOT NULL,
    participant_code VARCHAR(9 CHAR) NOT NULL,
    user_id VARCHAR(10 CHAR) NOT NULL,
    user_type VARCHAR(8 CHAR),
    user_role VARCHAR(16 CHAR),
    user_name VARCHAR(50 CHAR) NOT NULL,
    user_status VARCHAR(16 CHAR) NOT NULL,
    product_id VARCHAR(9 CHAR),
    address VARCHAR(60 CHAR),
    telephone VARCHAR(20 CHAR),
    mobile_public_flag VARCHAR(1 CHAR),
    mobile VARCHAR(20 CHAR),
    email VARCHAR(75 CHAR),
    version_no BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_sim_branch_trader
        UNIQUE (business_channel_code, participant_code, user_id)
) STORAGE(USING LONG ROW);

CREATE TABLE sim_branch_relation (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    relation_type VARCHAR(8 CHAR) NOT NULL,
    original_participant_code VARCHAR(9 CHAR) NOT NULL,
    current_participant_code VARCHAR(9 CHAR) NOT NULL,
    effective_date DATE NOT NULL,
    version_no BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_sim_branch_relation
        UNIQUE (relation_type, original_participant_code, current_participant_code)
) STORAGE(USING LONG ROW);

CREATE TABLE sim_enterprise_customer (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    business_channel_code VARCHAR(6 CHAR) NOT NULL,
    soc_code VARCHAR(18 CHAR) NOT NULL,
    customer_name VARCHAR(60 CHAR) NOT NULL,
    subject_identifier VARCHAR(32 CHAR) NOT NULL,
    lcc_code VARCHAR(32 CHAR),
    lei_code VARCHAR(32 CHAR),
    email VARCHAR(75 CHAR),
    registered_address VARCHAR(150 CHAR),
    business_address VARCHAR(150 CHAR),
    customer_scale VARCHAR(8 CHAR),
    industry_code VARCHAR(8 CHAR),
    agriculture_flag VARCHAR(1 CHAR),
    green_flag VARCHAR(1 CHAR),
    customer_type VARCHAR(8 CHAR),
    technology_flag VARCHAR(1 CHAR),
    credit_rating VARCHAR(8 CHAR),
    rating_subject VARCHAR(60 CHAR),
    rating_due_date DATE,
    legal_representative_name VARCHAR(200 CHAR),
    legal_representative_doc_type VARCHAR(8 CHAR),
    legal_representative_doc_no VARCHAR(20 CHAR),
    customer_status VARCHAR(16 CHAR) NOT NULL,
    reported_date DATE NOT NULL,
    version_no BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_sim_enterprise_customer
        UNIQUE (business_channel_code, soc_code),
    CONSTRAINT uk_sim_enterprise_subject
        UNIQUE (business_channel_code, subject_identifier)
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_enterprise_status
    ON sim_enterprise_customer (business_channel_code, customer_status);

CREATE TABLE sim_enterprise_ticket_account (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    enterprise_id BIGINT NOT NULL,
    business_channel_code VARCHAR(6 CHAR) NOT NULL,
    account_no VARCHAR(32 CHAR) NOT NULL,
    account_status VARCHAR(16 CHAR) NOT NULL,
    effective_from TIMESTAMP(6),
    effective_to TIMESTAMP(6),
    version_no BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_sim_enterprise_ticket_account
        UNIQUE (business_channel_code, account_no)
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_enterprise_ticket_account_enterprise
    ON sim_enterprise_ticket_account (enterprise_id, account_status);

CREATE TABLE sim_enterprise_settlement_account (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    enterprise_id BIGINT NOT NULL,
    business_channel_code VARCHAR(6 CHAR) NOT NULL,
    account_name VARCHAR(150 CHAR) NOT NULL,
    account_no VARCHAR(32 CHAR) NOT NULL,
    open_bank_id VARCHAR(12 CHAR) NOT NULL,
    account_type VARCHAR(8 CHAR),
    effective_from DATE,
    effective_to DATE,
    registration_date DATE NOT NULL,
    agent_name VARCHAR(200 CHAR),
    agent_phone VARCHAR(20 CHAR),
    agent_doc_type VARCHAR(8 CHAR),
    agent_doc_no VARCHAR(20 CHAR),
    backup_clearing_flag VARCHAR(1 CHAR) NOT NULL DEFAULT '0',
    account_status VARCHAR(16 CHAR) NOT NULL,
    version_no BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_sim_enterprise_settlement_account
        UNIQUE (account_no, open_bank_id)
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_enterprise_settlement_enterprise
    ON sim_enterprise_settlement_account (enterprise_id, account_status);

CREATE TABLE sim_enterprise_supplement (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    enterprise_id BIGINT NOT NULL,
    business_channel_code VARCHAR(6 CHAR) NOT NULL,
    item_code VARCHAR(16 CHAR) NOT NULL,
    item_content VARCHAR(500 CHAR) NOT NULL,
    item_status VARCHAR(16 CHAR) NOT NULL,
    signed_channel_code VARCHAR(6 CHAR),
    sponsor_channel_code VARCHAR(6 CHAR),
    whitelist_flag VARCHAR(1 CHAR) NOT NULL DEFAULT '0',
    whitelist_effective_date DATE,
    effective_from DATE,
    effective_to DATE,
    version_no BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_enterprise_supplement_enterprise
    ON sim_enterprise_supplement (enterprise_id, item_code, item_status);

CREATE TABLE sim_credit_query_request (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    application_message_instance_id BIGINT NOT NULL,
    message_id VARCHAR(35 CHAR) NOT NULL,
    query_channel_code VARCHAR(6 CHAR) NOT NULL,
    query_subject_identifier VARCHAR(32 CHAR),
    credit_information_type VARCHAR(8 CHAR) NOT NULL,
    package_no VARCHAR(30 CHAR),
    subrange VARCHAR(25 CHAR),
    query_status VARCHAR(16 CHAR) NOT NULL,
    snapshot_date DATE NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_sim_credit_query_message UNIQUE (message_id)
) STORAGE(USING LONG ROW);

CREATE TABLE sim_credit_query_result (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    request_id BIGINT NOT NULL,
    queried_soc_code VARCHAR(18 CHAR) NOT NULL,
    queried_name VARCHAR(60 CHAR),
    accepted_amount_this_year NUMERIC(20,2) NOT NULL DEFAULT 0,
    accepted_amount_since_last_year NUMERIC(20,2) NOT NULL DEFAULT 0,
    accepted_amount_last_five_years NUMERIC(20,2) NOT NULL DEFAULT 0,
    acceptance_balance NUMERIC(20,2) NOT NULL DEFAULT 0,
    overdue_amount_this_year NUMERIC(20,2) NOT NULL DEFAULT 0,
    overdue_amount_since_last_year NUMERIC(20,2) NOT NULL DEFAULT 0,
    overdue_amount_last_five_years NUMERIC(20,2) NOT NULL DEFAULT 0,
    overdue_balance NUMERIC(20,2) NOT NULL DEFAULT 0,
    response_message_instance_id BIGINT,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP
) STORAGE(USING LONG ROW);

CREATE TABLE sim_active_management_account (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    enterprise_id BIGINT NOT NULL,
    business_channel_code VARCHAR(6 CHAR) NOT NULL,
    account_name VARCHAR(150 CHAR),
    account_no VARCHAR(32 CHAR) NOT NULL,
    open_bank_id VARCHAR(12 CHAR),
    distribution_type VARCHAR(8 CHAR) NOT NULL,
    management_account_type VARCHAR(1 CHAR) NOT NULL,
    account_status VARCHAR(8 CHAR) NOT NULL,
    grant_permissions VARCHAR(500 CHAR),
    reporting_date DATE NOT NULL,
    reporting_user VARCHAR(60 CHAR) NOT NULL,
    reporting_branch_id VARCHAR(9 CHAR) NOT NULL,
    version_no BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_sim_active_management_account
        UNIQUE (business_channel_code, distribution_type, account_no)
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_active_management_enterprise
    ON sim_active_management_account (enterprise_id, account_status);

CREATE TABLE sim_business_entity_event (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    message_instance_id BIGINT,
    message_id VARCHAR(35 CHAR),
    message_code VARCHAR(20 CHAR),
    entity_type VARCHAR(32 CHAR) NOT NULL,
    entity_key VARCHAR(128 CHAR) NOT NULL,
    event_type VARCHAR(32 CHAR) NOT NULL,
    before_snapshot CLOB,
    after_snapshot CLOB,
    result_code VARCHAR(16 CHAR),
    result_message VARCHAR(500 CHAR),
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_business_entity_event_entity
    ON sim_business_entity_event (entity_type, entity_key, id);

INSERT INTO sim_business_channel (
    channel_code, channel_type, channel_name, channel_status,
    soc_code, clearing_bank_code, clearing_mode, effective_from
) VALUES
('000000', 'EXCHANGE', '票交所仿真', 'ACTIVE', NULL, NULL, NULL, DATE '2020-01-01'),
('100000', 'BANK', '机构A业务办理渠道', 'ACTIVE', '91310000MA1K000001', '100000000001', 'CM01', DATE '2020-01-01'),
('200000', 'BANK', '虚拟机构B业务办理渠道', 'ACTIVE', '91310000MA1K000002', '200000000001', 'CM01', DATE '2020-01-01');

INSERT INTO sim_branch_participant (
    business_channel_code, participant_code, participant_business_code,
    branch_type, branch_class, full_name_zh, short_name_zh,
    soc_code, province_code, corporate_class, product_begin_date,
    product_end_date, branch_status, transaction_account_status,
    custody_account_status, legal_representative, address,
    contact_name, contact_phone, fax, post_code, system_bank_code
) VALUES
('000000', '000000000', '000000000000000000001', 'BT00', 'BC00', '票交所仿真', '票交所仿真',
 NULL, '310000', 'BC00', DATE '2020-01-01', DATE '2099-12-31', 'ACTIVE', 'ACTIVE',
 'ACTIVE', '系统', '上海', '系统', '021-00000000', '021-00000000', '200000', '000000000001'),
('100000', '100000001', '100000100000000000001', 'BT01', 'BC01', '机构A股份有限公司', '机构A',
 '91310000MA1K000001', '310000', 'BC01', DATE '2020-01-01', DATE '2099-12-31', 'ACTIVE', 'ACTIVE',
 'ACTIVE', '张三', '上海市浦东新区', '李明', '021-10000000', '021-10000000', '200120', '100000000001'),
('200000', '200000001', '200000200000000000001', 'BT01', 'BC01', '虚拟机构B股份有限公司', '机构B',
 '91310000MA1K000002', '310000', 'BC01', DATE '2020-01-01', DATE '2099-12-31', 'ACTIVE', 'ACTIVE',
 'ACTIVE', '王五', '上海市黄浦区', '赵六', '021-20000000', '021-20000000', '200002', '200000000001');

INSERT INTO sim_branch_trader (
    business_channel_code, participant_code, user_id, user_type,
    user_role, user_name, user_status, product_id,
    address, telephone, mobile_public_flag, mobile, email
) VALUES
('100000', '100000001', 'TRADER1', 'UT01', 'UR01', '机构A交易员', 'ACTIVE', 'TP0000001',
 '上海', '021-10000000', '1', '13800000001', 'trader1@example.test'),
('200000', '200000001', 'TRADER2', 'UT01', 'UR01', '机构B交易员', 'ACTIVE', 'TP0000002',
 '上海', '021-20000000', '1', '13800000002', 'trader2@example.test');

INSERT INTO sim_branch_trader (
    business_channel_code, participant_code, user_id, user_type,
    user_role, user_name, user_status, product_id,
    address, telephone, mobile_public_flag, mobile, email
) VALUES
('100000', '100000001', 'TRADER2', 'UT01', 'UR01', '机构A交易用户', 'ACTIVE', 'TP0000001',
 '上海', '021-10000000', '1', '13800000012', 'trader2a@example.test'),
('200000', '200000001', 'TRADER1', 'UT01', 'UR01', '机构B交易用户', 'ACTIVE', 'TP0000002',
 '上海', '021-20000000', '1', '13800000021', 'trader1b@example.test');

INSERT INTO sim_enterprise_customer (
    business_channel_code, soc_code, customer_name, subject_identifier,
    customer_scale, industry_code, agriculture_flag, green_flag,
    customer_type, technology_flag, legal_representative_name,
    customer_status, reported_date
) VALUES
('100000', '91310000MA1K3A001X', '机构A客户有限公司', 'A-CORP',
 'SC02', 'C0000', '0', '0', 'CT01', '0', '张三', 'ACTIVE', DATE '2026-01-01'),
('200000', '91310000MA1K3B001X', '机构B客户有限公司', 'B-CORP',
 'SC02', 'C0000', '0', '0', 'CT01', '0', '王五', 'ACTIVE', DATE '2026-01-01');

UPDATE sim_bill
SET drawer_participant_code = '100000001',
    drawer_participant_identifier = 'A-CORP',
    drawer_channel_code = '100000',
    acceptor_participant_code = '200000001',
    acceptor_participant_identifier = '200000001',
    acceptor_channel_code = '200000',
    payee_participant_code = '100000001',
    payee_participant_identifier = 'A-CORP',
    payee_channel_code = '100000'
WHERE drawer_participant_identifier IS NULL;

INSERT INTO sim_enterprise_ticket_account (
    enterprise_id, business_channel_code, account_no, account_status
)
SELECT id, business_channel_code, subject_identifier, 'ACTIVE'
FROM sim_enterprise_customer;

INSERT INTO sim_enterprise_ticket_account (
    enterprise_id, business_channel_code, account_no, account_status
)
SELECT id, business_channel_code, 'A-ENHANCER', 'ACTIVE'
FROM sim_enterprise_customer WHERE subject_identifier = 'A-CORP';

INSERT INTO sim_enterprise_ticket_account (
    enterprise_id, business_channel_code, account_no, account_status
)
SELECT id, business_channel_code, 'A-DISCOUNT-INVESTOR', 'ACTIVE'
FROM sim_enterprise_customer WHERE subject_identifier = 'A-CORP';

INSERT INTO sim_enterprise_ticket_account (
    enterprise_id, business_channel_code, account_no, account_status
)
SELECT id, business_channel_code, alias_name, 'ACTIVE'
FROM sim_enterprise_customer,
     (SELECT 'B-ENHANCED' AS alias_name
      UNION ALL SELECT 'B-DISCOUNT-INVESTOR'
      UNION ALL SELECT 'B-GUARANTOR'
      UNION ALL SELECT 'B-PLEDGEE') aliases
WHERE subject_identifier = 'B-CORP';

INSERT INTO sim_enterprise_ticket_account (
    enterprise_id, business_channel_code, account_no, account_status
)
SELECT id, business_channel_code, 'A-GUARANTOR', 'ACTIVE'
FROM sim_enterprise_customer WHERE subject_identifier = 'A-CORP';

INSERT INTO sim_enterprise_ticket_account (
    enterprise_id, business_channel_code, account_no, account_status
)
SELECT id, business_channel_code, 'A-PLEDGEE', 'ACTIVE'
FROM sim_enterprise_customer WHERE subject_identifier = 'A-CORP';

INSERT INTO sim_enterprise_settlement_account (
    enterprise_id, business_channel_code, account_name, account_no,
    open_bank_id, account_type, effective_from, registration_date,
    backup_clearing_flag, account_status
)
SELECT id, business_channel_code,
       CASE WHEN business_channel_code = '100000' THEN '机构A客户有限公司' ELSE '机构B客户有限公司' END,
       CASE WHEN business_channel_code = '100000'
            THEN '6222000000000000001' ELSE '6222000000000000002' END,
       CASE WHEN business_channel_code = '100000'
            THEN '100000000001' ELSE '200000000001' END,
       'AT01', DATE '2020-01-01', DATE '2026-01-01', '0', 'ACTIVE'
FROM sim_enterprise_customer;

-- ============================================================
-- Source: V8__prompt_payment_and_clearing.sql
-- ============================================================
INSERT INTO sim_sequence (sequence_name, sequence_value)
VALUES ('CLEARING_REQUEST', 0);

CREATE TABLE sim_payment (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    business_case_id BIGINT NOT NULL,
    application_message_instance_id BIGINT NOT NULL,
    response_message_instance_id BIGINT,
    payment_type VARCHAR(16 CHAR) NOT NULL,
    bill_id BIGINT NOT NULL,
    package_no VARCHAR(30 CHAR) NOT NULL,
    subrange VARCHAR(25 CHAR),
    payment_amount NUMERIC(20,2) NOT NULL,
    standard_amount NUMERIC(20,2),
    settlement_mode VARCHAR(8 CHAR) NOT NULL,
    clearing_type VARCHAR(8 CHAR) NOT NULL,
    settlement_date DATE NOT NULL,
    payer_channel_code VARCHAR(6 CHAR) NOT NULL,
    payer_participant_code VARCHAR(9 CHAR) NOT NULL,
    payer_subject_identifier VARCHAR(32 CHAR),
    payer_soc_code VARCHAR(18 CHAR),
    payer_account_name VARCHAR(150 CHAR),
    payer_account_no VARCHAR(32 CHAR),
    payer_open_branch_id VARCHAR(12 CHAR),
    receiver_channel_code VARCHAR(6 CHAR) NOT NULL,
    receiver_participant_code VARCHAR(9 CHAR) NOT NULL,
    receiver_subject_identifier VARCHAR(32 CHAR),
    receiver_soc_code VARCHAR(18 CHAR),
    receiver_account_name VARCHAR(150 CHAR),
    receiver_account_no VARCHAR(32 CHAR),
    receiver_open_branch_id VARCHAR(12 CHAR),
    original_bill_status VARCHAR(16 CHAR) NOT NULL,
    original_circulation_flag VARCHAR(32 CHAR) NOT NULL,
    payment_status VARCHAR(24 CHAR) NOT NULL,
    failure_code VARCHAR(16 CHAR),
    failure_reason VARCHAR(500 CHAR),
    version_no BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_sim_payment_application
        UNIQUE (application_message_instance_id)
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_payment_business_case
    ON sim_payment (business_case_id);

CREATE INDEX idx_sim_payment_bill
    ON sim_payment (bill_id, payment_status);

CREATE TABLE sim_clearing_request (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    payment_id BIGINT NOT NULL,
    delivery_order_no VARCHAR(24 CHAR) NOT NULL,
    request_no VARCHAR(24 CHAR) NOT NULL,
    settlement_type VARCHAR(8 CHAR) NOT NULL,
    settlement_mode VARCHAR(8 CHAR) NOT NULL,
    clearing_type VARCHAR(8 CHAR) NOT NULL,
    settlement_amount NUMERIC(20,2) NOT NULL,
    package_no VARCHAR(30 CHAR) NOT NULL,
    subrange VARCHAR(25 CHAR),
    debtor_participant_code VARCHAR(9 CHAR) NOT NULL,
    creditor_participant_code VARCHAR(9 CHAR) NOT NULL,
    clearing_status VARCHAR(24 CHAR) NOT NULL,
    result_code VARCHAR(8 CHAR),
    failure_code VARCHAR(8 CHAR),
    failure_reason VARCHAR(500 CHAR),
    queued_at TIMESTAMP(6),
    completed_at TIMESTAMP(6),
    version_no BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_sim_clearing_order UNIQUE (delivery_order_no)
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_clearing_payment
    ON sim_clearing_request (payment_id, clearing_status);

CREATE TABLE sim_clearing_notice (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    clearing_request_id BIGINT NOT NULL,
    message_instance_id BIGINT NOT NULL,
    message_code VARCHAR(20 CHAR) NOT NULL,
    result_code VARCHAR(8 CHAR),
    failure_code VARCHAR(8 CHAR),
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_clearing_notice_request
    ON sim_clearing_notice (clearing_request_id, id);

-- ============================================================
-- Source: V9__discount_settlement_notice.sql
-- ============================================================
ALTER TABLE sim_discount ADD COLUMN clearing_order_no VARCHAR(24 CHAR);
ALTER TABLE sim_discount ADD COLUMN settlement_status VARCHAR(16 CHAR);
ALTER TABLE sim_discount ADD COLUMN settlement_result_code VARCHAR(8 CHAR);
ALTER TABLE sim_discount ADD COLUMN settlement_failure_code VARCHAR(8 CHAR);
ALTER TABLE sim_discount ADD COLUMN settlement_notice_message_instance_id BIGINT;
ALTER TABLE sim_discount ADD COLUMN settlement_completed_at TIMESTAMP(6);

ALTER TABLE sim_discount
    ADD CONSTRAINT uk_sim_discount_clearing_order
    UNIQUE (clearing_order_no);

-- ============================================================
-- Source: V10__recourse_and_exception_workflow.sql
-- ============================================================
CREATE TABLE sim_recourse (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    business_case_id BIGINT NOT NULL,
    application_message_instance_id BIGINT NOT NULL,
    bill_id BIGINT NOT NULL,
    package_no VARCHAR(30 CHAR) NOT NULL,
    subrange VARCHAR(25 CHAR),
    recourse_amount NUMERIC(20,2) NOT NULL,
    standard_amount NUMERIC(20,2) NOT NULL,
    recourse_type VARCHAR(8 CHAR) NOT NULL,
    recourser_channel_code VARCHAR(6 CHAR) NOT NULL,
    recourser_participant_code VARCHAR(9 CHAR) NOT NULL,
    recourser_identifier VARCHAR(32 CHAR) NOT NULL,
    recoursee_channel_code VARCHAR(6 CHAR),
    recoursee_participant_code VARCHAR(9 CHAR),
    recoursee_identifier VARCHAR(32 CHAR),
    previous_recourse_id BIGINT,
    original_bill_status VARCHAR(16 CHAR) NOT NULL,
    original_circulation_flag VARCHAR(32 CHAR) NOT NULL,
    recourse_status VARCHAR(24 CHAR) NOT NULL,
    response_message_instance_id BIGINT,
    version_no BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_sim_recourse_application
        UNIQUE (application_message_instance_id)
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_recourse_bill
    ON sim_recourse (bill_id, recourse_status, id);

CREATE INDEX idx_sim_recourse_party
    ON sim_recourse (recourser_participant_code, recoursee_participant_code);

CREATE TABLE sim_recourse_responsibility (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    recourse_id BIGINT NOT NULL,
    bill_id BIGINT NOT NULL,
    chain_level INTEGER NOT NULL,
    party_role VARCHAR(24 CHAR) NOT NULL,
    channel_code VARCHAR(6 CHAR),
    participant_code VARCHAR(9 CHAR) NOT NULL,
    subject_identifier VARCHAR(32 CHAR),
    liability_status VARCHAR(24 CHAR) NOT NULL,
    settled_amount NUMERIC(20,2) NOT NULL DEFAULT 0,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_sim_recourse_responsibility
        UNIQUE (recourse_id, chain_level)
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_recourse_responsibility_bill
    ON sim_recourse_responsibility (bill_id, participant_code);

CREATE TABLE sim_recourse_settlement (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    business_case_id BIGINT NOT NULL,
    application_message_instance_id BIGINT NOT NULL,
    recourse_id BIGINT NOT NULL,
    bill_id BIGINT NOT NULL,
    package_no VARCHAR(30 CHAR) NOT NULL,
    subrange VARCHAR(25 CHAR) NOT NULL,
    settlement_amount NUMERIC(20,2) NOT NULL,
    standard_amount NUMERIC(20,2) NOT NULL,
    settlement_mode VARCHAR(8 CHAR) NOT NULL,
    clearing_type VARCHAR(8 CHAR) NOT NULL,
    business_date DATE NOT NULL,
    settlement_date DATE NOT NULL,
    applicant_channel_code VARCHAR(6 CHAR) NOT NULL,
    applicant_participant_code VARCHAR(9 CHAR) NOT NULL,
    applicant_identifier VARCHAR(32 CHAR) NOT NULL,
    account_name VARCHAR(150 CHAR),
    account_no VARCHAR(32 CHAR),
    account_branch_id VARCHAR(12 CHAR),
    settlement_status VARCHAR(24 CHAR) NOT NULL,
    response_message_instance_id BIGINT,
    clearing_message_instance_id BIGINT,
    failure_code VARCHAR(16 CHAR),
    failure_reason VARCHAR(500 CHAR),
    version_no BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_sim_recourse_settlement_application
        UNIQUE (application_message_instance_id)
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_recourse_settlement_case
    ON sim_recourse_settlement (business_case_id, settlement_status, id);

CREATE INDEX idx_sim_recourse_settlement_recourse
    ON sim_recourse_settlement (recourse_id, settlement_status, id);

CREATE TABLE sim_bill_freeze (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    bill_id BIGINT NOT NULL,
    package_no VARCHAR(30 CHAR) NOT NULL,
    subrange VARCHAR(25 CHAR),
    application_message_instance_id BIGINT NOT NULL,
    maintainer_channel_code VARCHAR(6 CHAR) NOT NULL,
    maintainer_participant_code VARCHAR(9 CHAR) NOT NULL,
    maintainer_identifier VARCHAR(32 CHAR) NOT NULL,
    registration_type VARCHAR(8 CHAR) NOT NULL,
    freeze_action VARCHAR(16 CHAR) NOT NULL,
    event_date DATE NOT NULL,
    record_status VARCHAR(16 CHAR) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_sim_bill_freeze_application
        UNIQUE (application_message_instance_id)
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_bill_freeze_bill
    ON sim_bill_freeze (bill_id, record_status, id);

-- ============================================================
-- Source: V11__recourse_stage7_completion.sql
-- ============================================================
ALTER TABLE sim_discount ADD COLUMN guarantee_enhancer_channel_code VARCHAR(6 CHAR);
ALTER TABLE sim_discount ADD COLUMN guarantee_enhancer_participant_code VARCHAR(9 CHAR);
ALTER TABLE sim_discount ADD COLUMN guarantee_enhancer_participant_identifier VARCHAR(32 CHAR);
ALTER TABLE sim_discount ADD COLUMN discount_guarantor_channel_code VARCHAR(6 CHAR);
ALTER TABLE sim_discount ADD COLUMN discount_guarantor_participant_code VARCHAR(9 CHAR);
ALTER TABLE sim_discount ADD COLUMN discount_guarantor_participant_identifier VARCHAR(32 CHAR);

ALTER TABLE sim_recourse_settlement
    ADD COLUMN simulated_clearing_outcome VARCHAR(16 CHAR);

CREATE INDEX idx_sim_discount_bill_status
    ON sim_discount (bill_id, business_status, id);

CREATE INDEX idx_sim_bill_package_range
    ON sim_bill (package_no, range_start_no, range_end_no);

-- ============================================================
-- Source: V12__protocol_failure_reprocess.sql
-- ============================================================
ALTER TABLE sim_protocol_failure
    ADD COLUMN resolution_status VARCHAR(24 CHAR) NOT NULL DEFAULT 'OPEN';
ALTER TABLE sim_protocol_failure
    ADD COLUMN reprocess_count INTEGER NOT NULL DEFAULT 0;
ALTER TABLE sim_protocol_failure
    ADD COLUMN last_reprocessed_at TIMESTAMP(6);

CREATE TABLE sim_protocol_reprocess_attempt (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    protocol_failure_id BIGINT NOT NULL,
    attempt_no INTEGER NOT NULL,
    result_status VARCHAR(32 CHAR) NOT NULL,
    result_code VARCHAR(64 CHAR),
    result_message VARCHAR(2000 CHAR),
    message_instance_id BIGINT,
    trace_id VARCHAR(64 CHAR),
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_protocol_reprocess_attempt
        UNIQUE (protocol_failure_id, attempt_no)
) STORAGE(USING LONG ROW);

CREATE INDEX idx_protocol_reprocess_failure
    ON sim_protocol_reprocess_attempt (protocol_failure_id, id);

CREATE INDEX idx_protocol_failure_resolution
    ON sim_protocol_failure (resolution_status, created_at, id);

-- ============================================================
-- Source: V13__protocol_failure_search_columns.sql
-- ============================================================
ALTER TABLE sim_protocol_failure
    ADD COLUMN message_id VARCHAR(35 CHAR);
ALTER TABLE sim_protocol_failure
    ADD COLUMN original_message_id VARCHAR(35 CHAR);
ALTER TABLE sim_protocol_failure
    ADD COLUMN original_message_code VARCHAR(20 CHAR);
ALTER TABLE sim_protocol_failure
    ADD COLUMN business_package_no VARCHAR(30 CHAR);

CREATE INDEX idx_protocol_failure_message_id
    ON sim_protocol_failure (message_id);
CREATE INDEX idx_protocol_failure_original_message_id
    ON sim_protocol_failure (original_message_id);
CREATE INDEX idx_protocol_failure_original_message_code
    ON sim_protocol_failure (original_message_code);
CREATE INDEX idx_protocol_failure_package
    ON sim_protocol_failure (business_package_no);

-- ============================================================
-- Source: V14__asynchronous_downlink_plan.sql
-- ============================================================
CREATE TABLE sim_downlink_plan (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    business_case_id BIGINT,
    root_message_instance_id BIGINT NOT NULL,
    target_participant_code VARCHAR(9 CHAR) NOT NULL,
    plan_type VARCHAR(32 CHAR) NOT NULL,
    plan_status VARCHAR(24 CHAR) NOT NULL,
    business_date DATE NOT NULL,
    planned_at TIMESTAMP(6) NOT NULL,
    completed_at TIMESTAMP(6),
    idempotency_key VARCHAR(128 CHAR) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP
) STORAGE(USING LONG ROW);

CREATE UNIQUE INDEX uk_sim_downlink_plan_idempotency
    ON sim_downlink_plan (idempotency_key);

CREATE INDEX idx_sim_downlink_plan_case
    ON sim_downlink_plan (business_case_id, id);

CREATE INDEX idx_sim_downlink_plan_date
    ON sim_downlink_plan (business_date, plan_status, id);

ALTER TABLE sim_outbox ADD COLUMN plan_id BIGINT;
ALTER TABLE sim_outbox ADD COLUMN task_type VARCHAR(32 CHAR);
ALTER TABLE sim_outbox ADD COLUMN priority INTEGER NOT NULL DEFAULT 100;
ALTER TABLE sim_outbox ADD COLUMN business_date DATE;
ALTER TABLE sim_outbox ADD COLUMN cancel_reason VARCHAR(500 CHAR);
ALTER TABLE sim_outbox ADD COLUMN canceled_at TIMESTAMP(6);
ALTER TABLE sim_outbox ADD COLUMN last_reschedule_reason VARCHAR(500 CHAR);
ALTER TABLE sim_outbox ADD COLUMN last_rescheduled_at TIMESTAMP(6);

CREATE INDEX idx_sim_outbox_plan_sequence
    ON sim_outbox (plan_id, sequence_no, id);

CREATE INDEX idx_sim_outbox_plan_due
    ON sim_outbox (send_status, scheduled_at, priority, id);

CREATE TABLE sim_downlink_action (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    outbox_id BIGINT NOT NULL,
    plan_id BIGINT,
    action_type VARCHAR(24 CHAR) NOT NULL,
    previous_status VARCHAR(24 CHAR),
    new_status VARCHAR(24 CHAR),
    previous_scheduled_at TIMESTAMP(6),
    new_scheduled_at TIMESTAMP(6),
    reason VARCHAR(500 CHAR) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_downlink_action_outbox
    ON sim_downlink_action (outbox_id, id);

CREATE INDEX idx_sim_downlink_action_plan
    ON sim_downlink_action (plan_id, id);

-- ============================================================
-- Source: V15__cancellation_business.sql
-- ============================================================
CREATE TABLE sim_cancellation (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    cancel_type VARCHAR(32 CHAR) NOT NULL,
    business_case_id BIGINT,
    target_message_instance_id BIGINT,
    cancel_message_instance_id BIGINT NOT NULL,
    bill_id BIGINT,
    package_no VARCHAR(30 CHAR),
    business_date DATE NOT NULL,
    status VARCHAR(24 CHAR) NOT NULL,
    reason_code VARCHAR(64 CHAR),
    reason_text VARCHAR(500 CHAR),
    old_bill_status VARCHAR(32 CHAR),
    new_bill_status VARCHAR(32 CHAR),
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    completed_at TIMESTAMP(6)
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_cancellation_date
    ON sim_cancellation (business_date, status, id);

CREATE INDEX idx_sim_cancellation_package
    ON sim_cancellation (package_no, id);

CREATE INDEX idx_sim_cancellation_case
    ON sim_cancellation (business_case_id, id);

CREATE INDEX idx_sim_cancellation_message
    ON sim_cancellation (cancel_message_instance_id);

-- ============================================================
-- Source: V16__day_end_batch.sql
-- ============================================================
ALTER TABLE sim_bill
    ADD COLUMN overdue_flag SMALLINT NOT NULL DEFAULT 0;

ALTER TABLE sim_bill
    ADD COLUMN overdue_date DATE;

CREATE INDEX idx_sim_bill_overdue
    ON sim_bill (overdue_flag, settled_flag, due_date, id);

CREATE TABLE sim_day_end_run (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    job_code VARCHAR(64 CHAR) NOT NULL,
    business_date DATE NOT NULL,
    run_no INTEGER NOT NULL,
    run_mode VARCHAR(16 CHAR) NOT NULL,
    run_status VARCHAR(24 CHAR) NOT NULL,
    source_run_id BIGINT,
    auto_key VARCHAR(96 CHAR),
    total_count INTEGER NOT NULL DEFAULT 0,
    success_count INTEGER NOT NULL DEFAULT 0,
    skipped_count INTEGER NOT NULL DEFAULT 0,
    failed_count INTEGER NOT NULL DEFAULT 0,
    cancel_requested SMALLINT NOT NULL DEFAULT 0,
    trigger_reason VARCHAR(500 CHAR),
    last_error VARCHAR(2000 CHAR),
    started_at TIMESTAMP(6),
    finished_at TIMESTAMP(6),
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_sim_day_end_run_no
        UNIQUE (job_code, business_date, run_no),
    CONSTRAINT uk_sim_day_end_auto
        UNIQUE (auto_key)
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_day_end_run_page
    ON sim_day_end_run (business_date, job_code, id);

CREATE INDEX idx_sim_day_end_run_status
    ON sim_day_end_run (run_status, created_at, id);

CREATE TABLE sim_day_end_item (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    run_id BIGINT NOT NULL,
    business_type VARCHAR(32 CHAR) NOT NULL,
    business_key VARCHAR(128 CHAR) NOT NULL,
    bill_id BIGINT,
    business_case_id BIGINT,
    item_status VARCHAR(24 CHAR) NOT NULL,
    result_code VARCHAR(64 CHAR),
    result_message VARCHAR(1000 CHAR),
    message_instance_id BIGINT,
    attempt_count INTEGER NOT NULL DEFAULT 0,
    started_at TIMESTAMP(6),
    completed_at TIMESTAMP(6),
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_sim_day_end_item_object
        UNIQUE (run_id, business_type, business_key)
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_day_end_item_run
    ON sim_day_end_item (run_id, item_status, id);

CREATE INDEX idx_sim_day_end_item_key
    ON sim_day_end_item (business_type, business_key);

-- ============================================================
-- Source: V17__reconciliation_and_file_framework.sql
-- ============================================================
CREATE TABLE sim_file_definition (
    file_type VARCHAR(64 CHAR) PRIMARY KEY,
    file_name_prefix VARCHAR(80 CHAR),
    file_extension VARCHAR(12 CHAR) NOT NULL,
    format_version VARCHAR(16 CHAR) NOT NULL,
    specification_ref VARCHAR(32 CHAR) NOT NULL,
    display_name VARCHAR(100 CHAR) NOT NULL,
    required_flag SMALLINT NOT NULL DEFAULT 1,
    sort_order INTEGER NOT NULL DEFAULT 100,
    enabled SMALLINT NOT NULL DEFAULT 1,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP
) STORAGE(USING LONG ROW);

INSERT INTO sim_file_definition (
    file_type, file_name_prefix, file_extension, format_version,
    specification_ref, display_name, required_flag, sort_order, enabled
) VALUES
    ('MESSAGE_RECONCILIATION', 'DRAFTLIST', '.dat', '1.0',
     '10-1', '报文对账文件', 1, 10, 1),
    ('CLEARING_SETTLEMENT_DETAIL', 'CDCS_STL_DETAIL_DATA', '.dat', '1.0',
     '10-2', '清算结算明细对账文件', 1, 20, 1),
    ('SETTLED_BILL', 'SETTLE_CD_DATA', '.tar', '1.0',
     '10-8', '结清票据文件', 1, 30, 1),
    ('PROMPT_PAYMENT_UNPAID', 'DUE_PREST_UNPAID', '.tar', '1.0',
     '10-13', '提示付款拒付文件', 1, 40, 1),
    ('BATCH_CLEARING_PREDICTION', 'CDCS_BAT_CLR_CAL_CHECK', '.dat', '1.0',
     '10-14', '批量清算预测文件', 1, 50, 1),
    ('COMPLETION_MARKER', NULL, '.chk', '1.0',
     '10', '日终分发结束标记', 0, 999, 1);

CREATE TABLE sim_file_job (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    file_type VARCHAR(64 CHAR) NOT NULL,
    business_date DATE NOT NULL,
    format_version VARCHAR(16 CHAR) NOT NULL,
    sequence_no INTEGER NOT NULL,
    run_mode VARCHAR(16 CHAR) NOT NULL,
    job_status VARCHAR(24 CHAR) NOT NULL,
    generation_reason VARCHAR(500 CHAR),
    artifact_id BIGINT,
    error_message VARCHAR(2000 CHAR),
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_sim_file_job_business
        UNIQUE (file_type, business_date, format_version, sequence_no)
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_file_job_page
    ON sim_file_job (business_date, file_type, id);

CREATE INDEX idx_sim_file_job_status
    ON sim_file_job (job_status, created_at, id);

CREATE TABLE sim_file_artifact (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    file_job_id BIGINT NOT NULL,
    file_type VARCHAR(64 CHAR) NOT NULL,
    format_version VARCHAR(16 CHAR) NOT NULL,
    business_date DATE NOT NULL,
    sequence_no INTEGER NOT NULL,
    file_name VARCHAR(200 CHAR) NOT NULL,
    storage_kind VARCHAR(16 CHAR) NOT NULL,
    content BLOB,
    content_sha256 CHAR(64) NOT NULL,
    byte_size BIGINT NOT NULL,
    record_count INTEGER NOT NULL DEFAULT 0,
    total_amount NUMERIC(20,2) NOT NULL DEFAULT 0,
    artifact_status VARCHAR(24 CHAR) NOT NULL,
    generated_at TIMESTAMP(6) NOT NULL,
    available_at TIMESTAMP(6),
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_sim_file_artifact_business
        UNIQUE (file_type, business_date, format_version, sequence_no)
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_file_artifact_date
    ON sim_file_artifact (business_date, file_type, artifact_status);

CREATE INDEX idx_sim_file_artifact_hash
    ON sim_file_artifact (content_sha256);

CREATE TABLE sim_file_transfer (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    artifact_id BIGINT NOT NULL,
    transfer_type VARCHAR(16 CHAR) NOT NULL,
    target_participant VARCHAR(32 CHAR),
    transfer_no VARCHAR(64 CHAR) NOT NULL,
    transfer_status VARCHAR(24 CHAR) NOT NULL,
    content_sha256 CHAR(64) NOT NULL,
    result_message VARCHAR(1000 CHAR),
    transferred_at TIMESTAMP(6) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_sim_file_transfer_no UNIQUE (transfer_no)
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_file_transfer_artifact
    ON sim_file_transfer (artifact_id, transferred_at, id);

CREATE TABLE sim_reconciliation_run (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    recon_type VARCHAR(48 CHAR) NOT NULL,
    business_date DATE NOT NULL,
    local_file_id BIGINT,
    external_file_id BIGINT,
    recon_status VARCHAR(24 CHAR) NOT NULL,
    local_record_count INTEGER NOT NULL DEFAULT 0,
    external_record_count INTEGER NOT NULL DEFAULT 0,
    difference_count INTEGER NOT NULL DEFAULT 0,
    started_at TIMESTAMP(6),
    finished_at TIMESTAMP(6),
    error_message VARCHAR(2000 CHAR),
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_reconciliation_run_page
    ON sim_reconciliation_run (business_date, recon_type, id);

CREATE INDEX idx_sim_reconciliation_run_status
    ON sim_reconciliation_run (recon_status, created_at, id);

CREATE TABLE sim_reconciliation_detail (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    reconciliation_run_id BIGINT NOT NULL,
    business_key VARCHAR(160 CHAR) NOT NULL,
    difference_type VARCHAR(32 CHAR) NOT NULL,
    difference_fields VARCHAR(1000 CHAR),
    local_summary VARCHAR(4000 CHAR),
    external_summary VARCHAR(4000 CHAR),
    handle_status VARCHAR(24 CHAR) NOT NULL,
    handle_reason VARCHAR(1000 CHAR),
    handled_at TIMESTAMP(6),
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_sim_reconciliation_detail
        UNIQUE (reconciliation_run_id, business_key, difference_type)
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_reconciliation_detail_run
    ON sim_reconciliation_detail (
        reconciliation_run_id, difference_type, handle_status, id
    );

CREATE INDEX idx_sim_reconciliation_detail_key
    ON sim_reconciliation_detail (business_key);

-- ============================================================
-- Source: V18__accepted_maturity_history_file.sql
-- ============================================================
INSERT INTO sim_file_definition (
    file_type, file_name_prefix, file_extension, format_version,
    specification_ref, display_name, required_flag, sort_order, enabled
) VALUES
    ('ACCEPTED_MATURITY_HISTORY', 'CDTRANSDTL_DATA', '.tar', '1.0',
     '10-7', '承兑到期票据历史行为文件', 1, 60, 1);

-- ============================================================
-- Source: V19__common_business_notifications.sql
-- ============================================================
CREATE TABLE sim_common_notification (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    idempotency_key VARCHAR(180 CHAR) NOT NULL,
    message_code VARCHAR(20 CHAR) NOT NULL,
    scenario_code VARCHAR(8 CHAR) NOT NULL,
    source_message_instance_id BIGINT,
    bill_id BIGINT,
    business_case_id BIGINT,
    target_channel_code VARCHAR(32 CHAR) NOT NULL,
    target_participant_code VARCHAR(32 CHAR),
    message_instance_id BIGINT,
    notification_status VARCHAR(24 CHAR) NOT NULL,
    result_message VARCHAR(1000 CHAR),
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_sim_common_notification_key
        UNIQUE (idempotency_key)
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_common_notification_source
    ON sim_common_notification (source_message_instance_id, message_code, id);

CREATE INDEX idx_sim_common_notification_bill
    ON sim_common_notification (bill_id, scenario_code, id);

-- ============================================================
-- Source: V20__message_processing_result_capacity.sql
-- ============================================================
ALTER TABLE sim_message MODIFY processing_result_code VARCHAR(128 CHAR);

-- ============================================================
-- Source: V21__default_virtual_business_subjects.sql
-- ============================================================
-- 默认虚拟主数据：供票据系统尚未完成企业信息报备时直接联调其他业务报文。
-- 所有记录均使用 NOT EXISTS 保护，可在已有部分数据的数据库中重复执行。

INSERT INTO sim_business_channel (
    channel_code, channel_type, channel_name, channel_status,
    soc_code, clearing_bank_code, clearing_mode, effective_from
)
SELECT
    '100596', 'MT01', '虚拟业务办理渠道100596', 'ACTIVE',
    '91310000MA1K00596X', '000000023129', 'CLE001', DATE '2020-01-01'
WHERE NOT EXISTS (
    SELECT 1 FROM sim_business_channel WHERE channel_code = '100596'
);

INSERT INTO sim_branch_participant (
    business_channel_code, participant_code, participant_business_code,
    branch_type, branch_class, full_name_zh, full_name_en,
    short_name_zh, short_name_en, soc_code, province_code, corporate_class,
    product_begin_date, product_end_date, branch_status,
    transaction_account_status, custody_account_status,
    legal_representative, address, contact_name, contact_phone,
    fax, post_code, system_bank_code, note
)
SELECT
    seed.business_channel_code, seed.participant_code,
    seed.participant_business_code, seed.branch_type, seed.branch_class,
    seed.full_name_zh, seed.full_name_en, seed.short_name_zh, seed.short_name_en,
    seed.soc_code, seed.province_code, seed.corporate_class,
    seed.product_begin_date, seed.product_end_date, seed.branch_status,
    seed.transaction_account_status, seed.custody_account_status,
    seed.legal_representative, seed.address, seed.contact_name,
    seed.contact_phone, seed.fax, seed.post_code, seed.system_bank_code, seed.note
FROM (
    SELECT '100596' AS business_channel_code, '000023129' AS participant_code,
           '100596000000000000001' AS participant_business_code,
           'BT01' AS branch_type, 'BC01' AS branch_class,
           '虚拟开户机构100596-1' AS full_name_zh,
           'Virtual Institution 100596-1' AS full_name_en,
           '虚拟机构1' AS short_name_zh, 'Virtual 1' AS short_name_en,
           '91310000MA1K00596X' AS soc_code, '310000' AS province_code,
           'BC01' AS corporate_class, DATE '2020-01-01' AS product_begin_date,
           DATE '2099-12-31' AS product_end_date, 'ACTIVE' AS branch_status,
           'ACTIVE' AS transaction_account_status,
           'ACTIVE' AS custody_account_status,
           '测试法人' AS legal_representative,
           '上海市浦东新区虚拟路1号' AS address, '主数据测试员1' AS contact_name,
           '021-10059601' AS contact_phone, '021-10059601' AS fax,
           '200120' AS post_code, '000000023129' AS system_bank_code,
           '默认虚拟测试机构1' AS note
    UNION ALL
    SELECT '100596', '000023130', '100596000000000000002',
           'BT01', 'BC01', '虚拟开户机构100596-2',
           'Virtual Institution 100596-2', '虚拟机构2', 'Virtual 2',
           '91310000MA1K00596X', '310000', 'BC01', DATE '2020-01-01',
           DATE '2099-12-31', 'ACTIVE', 'ACTIVE', 'ACTIVE', '测试法人',
           '上海市浦东新区虚拟路2号', '主数据测试员2', '021-10059602',
           '021-10059602', '200120', '000000023130', '默认虚拟测试机构2'
    UNION ALL
    SELECT '100596', '000023131', '100596000000000000003',
           'BT01', 'BC01', '虚拟开户机构100596-3',
           'Virtual Institution 100596-3', '虚拟机构3', 'Virtual 3',
           '91310000MA1K00596X', '310000', 'BC01', DATE '2020-01-01',
           DATE '2099-12-31', 'ACTIVE', 'ACTIVE', 'ACTIVE', '测试法人',
           '上海市浦东新区虚拟路3号', '主数据测试员3', '021-10059603',
           '021-10059603', '200120', '000000023131', '默认虚拟测试机构3'
    UNION ALL
    SELECT '100596', '000023132', '100596000000000000004',
           'BT01', 'BC01', '虚拟开户机构100596-4',
           'Virtual Institution 100596-4', '虚拟机构4', 'Virtual 4',
           '91310000MA1K00596X', '310000', 'BC01', DATE '2020-01-01',
           DATE '2099-12-31', 'ACTIVE', 'ACTIVE', 'ACTIVE', '测试法人',
           '上海市浦东新区虚拟路4号', '主数据测试员4', '021-10059604',
           '021-10059604', '200120', '000000023132', '默认虚拟测试机构4'
    UNION ALL
    SELECT '100596', '000023133', '100596000000000000005',
           'BT01', 'BC01', '虚拟开户机构100596-5',
           'Virtual Institution 100596-5', '虚拟机构5', 'Virtual 5',
           '91310000MA1K00596X', '310000', 'BC01', DATE '2020-01-01',
           DATE '2099-12-31', 'ACTIVE', 'ACTIVE', 'ACTIVE', '测试法人',
           '上海市浦东新区虚拟路5号', '主数据测试员5', '021-10059605',
           '021-10059605', '200120', '000000023133', '默认虚拟测试机构5'
) AS seed
WHERE NOT EXISTS (
    SELECT 1
    FROM sim_branch_participant branch
    WHERE branch.business_channel_code = seed.business_channel_code
      AND branch.participant_code = seed.participant_code
);

INSERT INTO sim_branch_trader (
    business_channel_code, participant_code, user_id, user_type,
    user_role, user_name, user_status, product_id, address,
    telephone, mobile_public_flag, mobile, email
)
SELECT
    seed.business_channel_code, seed.participant_code,
    seed.user_id, seed.user_type, seed.user_role, seed.user_name,
    seed.user_status, seed.product_id, seed.address, seed.telephone,
    seed.mobile_public_flag, seed.mobile, seed.email
FROM (
    SELECT '100596' AS business_channel_code, '000023129' AS participant_code,
           'TRADER1' AS user_id, 'UT01' AS user_type, 'UR01' AS user_role,
           '虚拟机构1交易员' AS user_name, 'ACTIVE' AS user_status,
           'TP1005961' AS product_id, '上海' AS address,
           '021-10059601' AS telephone, '1' AS mobile_public_flag,
           '13810059601' AS mobile, 'trader1@virtual-100596.test' AS email
    UNION ALL
    SELECT '100596', '000023130', 'TRADER1', 'UT01', 'UR01',
           '虚拟机构2交易员', 'ACTIVE', 'TP1005962', '上海',
           '021-10059602', '1', '13810059602', 'trader2@virtual-100596.test'
    UNION ALL
    SELECT '100596', '000023131', 'TRADER1', 'UT01', 'UR01',
           '虚拟机构3交易员', 'ACTIVE', 'TP1005963', '上海',
           '021-10059603', '1', '13810059603', 'trader3@virtual-100596.test'
    UNION ALL
    SELECT '100596', '000023132', 'TRADER1', 'UT01', 'UR01',
           '虚拟机构4交易员', 'ACTIVE', 'TP1005964', '上海',
           '021-10059604', '1', '13810059604', 'trader4@virtual-100596.test'
    UNION ALL
    SELECT '100596', '000023133', 'TRADER1', 'UT01', 'UR01',
           '虚拟机构5交易员', 'ACTIVE', 'TP1005965', '上海',
           '021-10059605', '1', '13810059605', 'trader5@virtual-100596.test'
) AS seed
WHERE NOT EXISTS (
    SELECT 1
    FROM sim_branch_trader trader
    WHERE trader.business_channel_code = seed.business_channel_code
      AND trader.participant_code = seed.participant_code
      AND trader.user_id = seed.user_id
);

INSERT INTO sim_enterprise_customer (
    business_channel_code, soc_code, customer_name, subject_identifier,
    customer_scale, industry_code, agriculture_flag, green_flag,
    customer_type, technology_flag, legal_representative_name,
    legal_representative_doc_type, legal_representative_doc_no,
    customer_status, reported_date
)
SELECT
    seed.business_channel_code, seed.soc_code, seed.customer_name,
    seed.subject_identifier, seed.customer_scale, seed.industry_code,
    seed.agriculture_flag, seed.green_flag, seed.customer_type,
    seed.technology_flag, seed.legal_representative_name,
    seed.legal_representative_doc_type, seed.legal_representative_doc_no,
    seed.customer_status, seed.reported_date
FROM (
    SELECT '100596' AS business_channel_code,
           'HH1000000111002000' AS soc_code, '对接账户1' AS customer_name,
           'ENTHH1000000111002000' AS subject_identifier, 'SC02' AS customer_scale,
           'C0000' AS industry_code, '0' AS agriculture_flag, '0' AS green_flag,
           'CT01' AS customer_type, '0' AS technology_flag,
           '测试法人1' AS legal_representative_name, 'DC01' AS legal_representative_doc_type,
           '310101199001010001' AS legal_representative_doc_no,
           'ACTIVE' AS customer_status, DATE '2020-01-01' AS reported_date
    UNION ALL
    SELECT '100596', 'HH1000000111002001', '对接账户2',
           'ENTHH1000000111002001', 'SC02', 'C0000', '0', '0',
           'CT01', '0', '测试法人2', 'DC01', '310101199001010002',
           'ACTIVE', DATE '2020-01-01'
    UNION ALL
    SELECT '100596', 'HH1000000111002002', '对接账户3',
           'ENTHH1000000111002002', 'SC02', 'C0000', '0', '0',
           'CT01', '0', '测试法人3', 'DC01', '310101199001010003',
           'ACTIVE', DATE '2020-01-01'
    UNION ALL
    SELECT '100596', 'HH1000000111002003', '对接账户4',
           'ENTHH1000000111002003', 'SC02', 'C0000', '0', '0',
           'CT01', '0', '测试法人4', 'DC01', '310101199001010004',
           'ACTIVE', DATE '2020-01-01'
    UNION ALL
    SELECT '100596', 'HH1000000111002004', '对接账户5',
           'ENTHH1000000111002004', 'SC02', 'C0000', '0', '0',
           'CT01', '0', '测试法人5', 'DC01', '310101199001010005',
           'ACTIVE', DATE '2020-01-01'
) AS seed
WHERE NOT EXISTS (
    SELECT 1
    FROM sim_enterprise_customer enterprise
    WHERE enterprise.business_channel_code = seed.business_channel_code
      AND enterprise.soc_code = seed.soc_code
);

INSERT INTO sim_enterprise_ticket_account (
    enterprise_id, business_channel_code, account_no,
    account_status, effective_from
)
SELECT
    enterprise.id, seed.business_channel_code, seed.account_no,
    'ACTIVE', TIMESTAMP '2020-01-01 00:00:00'
FROM (
    SELECT '100596' AS business_channel_code,
           'HH1000000111002000' AS soc_code,
           'ENTHH1000000111002000' AS account_no
    UNION ALL SELECT '100596', 'HH1000000111002001', 'ENTHH1000000111002001'
    UNION ALL SELECT '100596', 'HH1000000111002002', 'ENTHH1000000111002002'
    UNION ALL SELECT '100596', 'HH1000000111002003', 'ENTHH1000000111002003'
    UNION ALL SELECT '100596', 'HH1000000111002004', 'ENTHH1000000111002004'
) AS seed
JOIN sim_enterprise_customer enterprise
  ON enterprise.business_channel_code = seed.business_channel_code
 AND enterprise.soc_code = seed.soc_code
WHERE NOT EXISTS (
    SELECT 1
    FROM sim_enterprise_ticket_account account
    WHERE account.business_channel_code = seed.business_channel_code
      AND account.account_no = seed.account_no
);

INSERT INTO sim_enterprise_settlement_account (
    enterprise_id, business_channel_code, account_name, account_no,
    open_bank_id, account_type, effective_from, registration_date,
    backup_clearing_flag, account_status
)
SELECT
    enterprise.id, seed.business_channel_code, seed.account_name,
    seed.account_no, seed.open_bank_id, 'AT01', DATE '2020-01-01',
    DATE '2020-01-01', '0', 'ACTIVE'
FROM (
    SELECT '100596' AS business_channel_code,
           'HH1000000111002000' AS soc_code, '对接账户1' AS account_name,
           '10000100001' AS account_no, '000000023129' AS open_bank_id
    UNION ALL
    SELECT '100596', 'HH1000000111002001', '对接账户2',
           '10000100002', '000000023130'
    UNION ALL
    SELECT '100596', 'HH1000000111002002', '对接账户3',
           '10000100003', '000000023131'
    UNION ALL
    SELECT '100596', 'HH1000000111002003', '对接账户4',
           '10000100004', '000000023132'
    UNION ALL
    SELECT '100596', 'HH1000000111002004', '对接账户5',
           '10000100005', '000000023133'
) AS seed
JOIN sim_enterprise_customer enterprise
  ON enterprise.business_channel_code = seed.business_channel_code
 AND enterprise.soc_code = seed.soc_code
WHERE NOT EXISTS (
    SELECT 1
    FROM sim_enterprise_settlement_account account
    WHERE account.account_no = seed.account_no
      AND account.open_bank_id = seed.open_bank_id
);

-- ============================================================
-- Source: V22__second_default_virtual_business_channel.sql
-- ============================================================
-- 第二组默认虚拟主数据：渠道 100597，供跨渠道联调使用。
-- 所有记录均使用 NOT EXISTS 保护，不覆盖 V21 或人工维护的既有数据。

INSERT INTO sim_business_channel (
    channel_code, channel_type, channel_name, channel_status,
    soc_code, clearing_bank_code, clearing_mode, effective_from
)
SELECT
    '100597', 'MT01', '虚拟业务办理渠道100597', 'ACTIVE',
    '91310000MA1K00597X', '000000023229', 'CLE001', DATE '2020-01-01'
WHERE NOT EXISTS (
    SELECT 1 FROM sim_business_channel WHERE channel_code = '100597'
);

INSERT INTO sim_branch_participant (
    business_channel_code, participant_code, participant_business_code,
    branch_type, branch_class, full_name_zh, full_name_en,
    short_name_zh, short_name_en, soc_code, province_code, corporate_class,
    product_begin_date, product_end_date, branch_status,
    transaction_account_status, custody_account_status,
    legal_representative, address, contact_name, contact_phone,
    fax, post_code, system_bank_code, note
)
SELECT
    seed.business_channel_code, seed.participant_code,
    seed.participant_business_code, seed.branch_type, seed.branch_class,
    seed.full_name_zh, seed.full_name_en, seed.short_name_zh, seed.short_name_en,
    seed.soc_code, seed.province_code, seed.corporate_class,
    seed.product_begin_date, seed.product_end_date, seed.branch_status,
    seed.transaction_account_status, seed.custody_account_status,
    seed.legal_representative, seed.address, seed.contact_name,
    seed.contact_phone, seed.fax, seed.post_code, seed.system_bank_code, seed.note
FROM (
    SELECT '100597' AS business_channel_code, '000023229' AS participant_code,
           '100597000000000000001' AS participant_business_code,
           'BT01' AS branch_type, 'BC01' AS branch_class,
           '虚拟开户机构100597-1' AS full_name_zh,
           'Virtual Institution 100597-1' AS full_name_en,
           '跨渠道机构1' AS short_name_zh, 'Cross-channel 1' AS short_name_en,
           '91310000MA1K00597X' AS soc_code, '310000' AS province_code,
           'BC01' AS corporate_class, DATE '2020-01-01' AS product_begin_date,
           DATE '2099-12-31' AS product_end_date, 'ACTIVE' AS branch_status,
           'ACTIVE' AS transaction_account_status,
           'ACTIVE' AS custody_account_status,
           '测试法人' AS legal_representative,
           '上海市浦东新区跨渠道路1号' AS address, '跨渠道测试员1' AS contact_name,
           '021-10059701' AS contact_phone, '021-10059701' AS fax,
           '200120' AS post_code, '000000023229' AS system_bank_code,
           '默认跨渠道测试机构1' AS note
    UNION ALL
    SELECT '100597', '000023230', '100597000000000000002',
           'BT01', 'BC01', '虚拟开户机构100597-2',
           'Virtual Institution 100597-2', '跨渠道机构2', 'Cross-channel 2',
           '91310000MA1K00597X', '310000', 'BC01', DATE '2020-01-01',
           DATE '2099-12-31', 'ACTIVE', 'ACTIVE', 'ACTIVE', '测试法人',
           '上海市浦东新区跨渠道路2号', '跨渠道测试员2', '021-10059702',
           '021-10059702', '200120', '000000023230', '默认跨渠道测试机构2'
    UNION ALL
    SELECT '100597', '000023231', '100597000000000000003',
           'BT01', 'BC01', '虚拟开户机构100597-3',
           'Virtual Institution 100597-3', '跨渠道机构3', 'Cross-channel 3',
           '91310000MA1K00597X', '310000', 'BC01', DATE '2020-01-01',
           DATE '2099-12-31', 'ACTIVE', 'ACTIVE', 'ACTIVE', '测试法人',
           '上海市浦东新区跨渠道路3号', '跨渠道测试员3', '021-10059703',
           '021-10059703', '200120', '000000023231', '默认跨渠道测试机构3'
    UNION ALL
    SELECT '100597', '000023232', '100597000000000000004',
           'BT01', 'BC01', '虚拟开户机构100597-4',
           'Virtual Institution 100597-4', '跨渠道机构4', 'Cross-channel 4',
           '91310000MA1K00597X', '310000', 'BC01', DATE '2020-01-01',
           DATE '2099-12-31', 'ACTIVE', 'ACTIVE', 'ACTIVE', '测试法人',
           '上海市浦东新区跨渠道路4号', '跨渠道测试员4', '021-10059704',
           '021-10059704', '200120', '000000023232', '默认跨渠道测试机构4'
    UNION ALL
    SELECT '100597', '000023233', '100597000000000000005',
           'BT01', 'BC01', '虚拟开户机构100597-5',
           'Virtual Institution 100597-5', '跨渠道机构5', 'Cross-channel 5',
           '91310000MA1K00597X', '310000', 'BC01', DATE '2020-01-01',
           DATE '2099-12-31', 'ACTIVE', 'ACTIVE', 'ACTIVE', '测试法人',
           '上海市浦东新区跨渠道路5号', '跨渠道测试员5', '021-10059705',
           '021-10059705', '200120', '000000023233', '默认跨渠道测试机构5'
) AS seed
WHERE NOT EXISTS (
    SELECT 1
    FROM sim_branch_participant branch
    WHERE branch.business_channel_code = seed.business_channel_code
      AND branch.participant_code = seed.participant_code
);

INSERT INTO sim_branch_trader (
    business_channel_code, participant_code, user_id, user_type,
    user_role, user_name, user_status, product_id, address,
    telephone, mobile_public_flag, mobile, email
)
SELECT
    seed.business_channel_code, seed.participant_code,
    seed.user_id, seed.user_type, seed.user_role, seed.user_name,
    seed.user_status, seed.product_id, seed.address, seed.telephone,
    seed.mobile_public_flag, seed.mobile, seed.email
FROM (
    SELECT '100597' AS business_channel_code, '000023229' AS participant_code,
           'TRADER1' AS user_id, 'UT01' AS user_type, 'UR01' AS user_role,
           '跨渠道机构1交易员' AS user_name, 'ACTIVE' AS user_status,
           'TP1005971' AS product_id, '上海' AS address,
           '021-10059701' AS telephone, '1' AS mobile_public_flag,
           '13810059701' AS mobile, 'trader1@virtual-100597.test' AS email
    UNION ALL
    SELECT '100597', '000023230', 'TRADER1', 'UT01', 'UR01',
           '跨渠道机构2交易员', 'ACTIVE', 'TP1005972', '上海',
           '021-10059702', '1', '13810059702', 'trader2@virtual-100597.test'
    UNION ALL
    SELECT '100597', '000023231', 'TRADER1', 'UT01', 'UR01',
           '跨渠道机构3交易员', 'ACTIVE', 'TP1005973', '上海',
           '021-10059703', '1', '13810059703', 'trader3@virtual-100597.test'
    UNION ALL
    SELECT '100597', '000023232', 'TRADER1', 'UT01', 'UR01',
           '跨渠道机构4交易员', 'ACTIVE', 'TP1005974', '上海',
           '021-10059704', '1', '13810059704', 'trader4@virtual-100597.test'
    UNION ALL
    SELECT '100597', '000023233', 'TRADER1', 'UT01', 'UR01',
           '跨渠道机构5交易员', 'ACTIVE', 'TP1005975', '上海',
           '021-10059705', '1', '13810059705', 'trader5@virtual-100597.test'
) AS seed
WHERE NOT EXISTS (
    SELECT 1
    FROM sim_branch_trader trader
    WHERE trader.business_channel_code = seed.business_channel_code
      AND trader.participant_code = seed.participant_code
      AND trader.user_id = seed.user_id
);

INSERT INTO sim_enterprise_customer (
    business_channel_code, soc_code, customer_name, subject_identifier,
    customer_scale, industry_code, agriculture_flag, green_flag,
    customer_type, technology_flag, legal_representative_name,
    legal_representative_doc_type, legal_representative_doc_no,
    customer_status, reported_date
)
SELECT
    seed.business_channel_code, seed.soc_code, seed.customer_name,
    seed.subject_identifier, seed.customer_scale, seed.industry_code,
    seed.agriculture_flag, seed.green_flag, seed.customer_type,
    seed.technology_flag, seed.legal_representative_name,
    seed.legal_representative_doc_type, seed.legal_representative_doc_no,
    seed.customer_status, seed.reported_date
FROM (
    SELECT '100597' AS business_channel_code,
           'HH1000000111003000' AS soc_code, '跨渠道账户1' AS customer_name,
           'ENTHH1000000111003000' AS subject_identifier, 'SC02' AS customer_scale,
           'C0000' AS industry_code, '0' AS agriculture_flag, '0' AS green_flag,
           'CT01' AS customer_type, '0' AS technology_flag,
           '跨渠道法人1' AS legal_representative_name,
           'DC01' AS legal_representative_doc_type,
           '310101199001020001' AS legal_representative_doc_no,
           'ACTIVE' AS customer_status, DATE '2020-01-01' AS reported_date
    UNION ALL
    SELECT '100597', 'HH1000000111003001', '跨渠道账户2',
           'ENTHH1000000111003001', 'SC02', 'C0000', '0', '0',
           'CT01', '0', '跨渠道法人2', 'DC01', '310101199001020002',
           'ACTIVE', DATE '2020-01-01'
    UNION ALL
    SELECT '100597', 'HH1000000111003002', '跨渠道账户3',
           'ENTHH1000000111003002', 'SC02', 'C0000', '0', '0',
           'CT01', '0', '跨渠道法人3', 'DC01', '310101199001020003',
           'ACTIVE', DATE '2020-01-01'
    UNION ALL
    SELECT '100597', 'HH1000000111003003', '跨渠道账户4',
           'ENTHH1000000111003003', 'SC02', 'C0000', '0', '0',
           'CT01', '0', '跨渠道法人4', 'DC01', '310101199001020004',
           'ACTIVE', DATE '2020-01-01'
    UNION ALL
    SELECT '100597', 'HH1000000111003004', '跨渠道账户5',
           'ENTHH1000000111003004', 'SC02', 'C0000', '0', '0',
           'CT01', '0', '跨渠道法人5', 'DC01', '310101199001020005',
           'ACTIVE', DATE '2020-01-01'
) AS seed
WHERE NOT EXISTS (
    SELECT 1
    FROM sim_enterprise_customer enterprise
    WHERE enterprise.business_channel_code = seed.business_channel_code
      AND enterprise.soc_code = seed.soc_code
);

INSERT INTO sim_enterprise_ticket_account (
    enterprise_id, business_channel_code, account_no,
    account_status, effective_from
)
SELECT
    enterprise.id, seed.business_channel_code, seed.account_no,
    'ACTIVE', TIMESTAMP '2020-01-01 00:00:00'
FROM (
    SELECT '100597' AS business_channel_code,
           'HH1000000111003000' AS soc_code,
           'ENTHH1000000111003000' AS account_no
    UNION ALL SELECT '100597', 'HH1000000111003001', 'ENTHH1000000111003001'
    UNION ALL SELECT '100597', 'HH1000000111003002', 'ENTHH1000000111003002'
    UNION ALL SELECT '100597', 'HH1000000111003003', 'ENTHH1000000111003003'
    UNION ALL SELECT '100597', 'HH1000000111003004', 'ENTHH1000000111003004'
) AS seed
JOIN sim_enterprise_customer enterprise
  ON enterprise.business_channel_code = seed.business_channel_code
 AND enterprise.soc_code = seed.soc_code
WHERE NOT EXISTS (
    SELECT 1
    FROM sim_enterprise_ticket_account account
    WHERE account.business_channel_code = seed.business_channel_code
      AND account.account_no = seed.account_no
);

INSERT INTO sim_enterprise_settlement_account (
    enterprise_id, business_channel_code, account_name, account_no,
    open_bank_id, account_type, effective_from, registration_date,
    backup_clearing_flag, account_status
)
SELECT
    enterprise.id, seed.business_channel_code, seed.account_name,
    seed.account_no, seed.open_bank_id, 'AT01', DATE '2020-01-01',
    DATE '2020-01-01', '0', 'ACTIVE'
FROM (
    SELECT '100597' AS business_channel_code,
           'HH1000000111003000' AS soc_code, '跨渠道账户1' AS account_name,
           '20000100001' AS account_no, '000000023229' AS open_bank_id
    UNION ALL
    SELECT '100597', 'HH1000000111003001', '跨渠道账户2',
           '20000100002', '000000023230'
    UNION ALL
    SELECT '100597', 'HH1000000111003002', '跨渠道账户3',
           '20000100003', '000000023231'
    UNION ALL
    SELECT '100597', 'HH1000000111003003', '跨渠道账户4',
           '20000100004', '000000023232'
    UNION ALL
    SELECT '100597', 'HH1000000111003004', '跨渠道账户5',
           '20000100005', '000000023233'
) AS seed
JOIN sim_enterprise_customer enterprise
  ON enterprise.business_channel_code = seed.business_channel_code
 AND enterprise.soc_code = seed.soc_code
WHERE NOT EXISTS (
    SELECT 1
    FROM sim_enterprise_settlement_account account
    WHERE account.account_no = seed.account_no
      AND account.open_bank_id = seed.open_bank_id
);

-- ============================================================
-- Source: V23__default_virtual_test_bank.sql
-- ============================================================
-- 初始测试虚拟银行：渠道 100598，机构参与者 000023329。
-- 该银行及其票据、结算账户均为 ACTIVE，可供票据系统首次接入和跨渠道测试直接使用。
-- 所有记录均使用 NOT EXISTS 保护，可重复执行且不覆盖人工维护数据。

INSERT INTO sim_business_channel (
    channel_code, channel_type, channel_name, channel_status,
    soc_code, clearing_bank_code, clearing_mode, effective_from
)
SELECT
    '100598', 'MT01', '初始测试虚拟银行业务办理渠道', 'ACTIVE',
    '91310000MA1K00598X', '000000023329', 'CLE001', DATE '2026-01-01'
WHERE NOT EXISTS (
    SELECT 1 FROM sim_business_channel WHERE channel_code = '100598'
);

INSERT INTO sim_branch_participant (
    business_channel_code, participant_code, participant_business_code,
    branch_type, branch_class, full_name_zh, full_name_en,
    short_name_zh, short_name_en, soc_code, province_code, corporate_class,
    product_begin_date, product_end_date, branch_status,
    transaction_account_status, custody_account_status,
    legal_representative, address, contact_name, contact_phone,
    fax, post_code, system_bank_code, note
)
SELECT
    '100598', '000023329', '100598000000000000001',
    'BT01', 'BC01',
    '票据系统初始测试虚拟银行股份有限公司',
    'Initial Test Virtual Bank Co., Ltd.',
    '初始测试虚拟银行', 'Test Virtual Bank',
    '91310000MA1K00598X', '310000', 'BC01',
    DATE '2026-01-01', DATE '2099-12-31',
    'ACTIVE', 'ACTIVE', 'ACTIVE',
    '测试法人', '上海市浦东新区银票测试路100598号', '虚拟银行测试员',
    '021-10059801', '021-10059801', '200120', '000000023329',
    '票据系统初始接入测试专用虚拟银行'
WHERE NOT EXISTS (
    SELECT 1
    FROM sim_branch_participant
    WHERE business_channel_code = '100598'
      AND participant_code = '000023329'
);

INSERT INTO sim_branch_trader (
    business_channel_code, participant_code, user_id, user_type,
    user_role, user_name, user_status, product_id, address,
    telephone, mobile_public_flag, mobile, email
)
SELECT
    '100598', '000023329', 'TRADER1', 'UT01', 'UR01',
    '初始测试虚拟银行交易员', 'ACTIVE', 'TP1005981', '上海',
    '021-10059801', '1', '13810059801',
    'trader1@virtual-bank-100598.test'
WHERE NOT EXISTS (
    SELECT 1
    FROM sim_branch_trader
    WHERE business_channel_code = '100598'
      AND participant_code = '000023329'
      AND user_id = 'TRADER1'
);

INSERT INTO sim_enterprise_customer (
    business_channel_code, soc_code, customer_name, subject_identifier,
    email, registered_address, business_address,
    customer_scale, industry_code, agriculture_flag, green_flag,
    customer_type, technology_flag, legal_representative_name,
    legal_representative_doc_type, legal_representative_doc_no,
    customer_status, reported_date
)
SELECT
    '100598', '91310000MA1K00598X',
    '票据系统初始测试虚拟银行股份有限公司',
    'VIRTUAL-BANK-100598',
    'bank-test@virtual-100598.test',
    '上海市浦东新区银票测试路100598号',
    '上海市浦东新区银票测试路100598号',
    'SC02', 'C0000', '0', '0',
    'CT01', '0', '测试法人',
    'DC01', '310101199001030001',
    'ACTIVE', DATE '2026-01-01'
WHERE NOT EXISTS (
    SELECT 1
    FROM sim_enterprise_customer
    WHERE business_channel_code = '100598'
      AND soc_code = '91310000MA1K00598X'
);

INSERT INTO sim_enterprise_ticket_account (
    enterprise_id, business_channel_code, account_no,
    account_status, effective_from
)
SELECT
    enterprise.id, enterprise.business_channel_code,
    'ENT91310000MA1K00598X', 'ACTIVE', TIMESTAMP '2026-01-01 00:00:00'
FROM sim_enterprise_customer enterprise
WHERE enterprise.business_channel_code = '100598'
  AND enterprise.soc_code = '91310000MA1K00598X'
  AND NOT EXISTS (
      SELECT 1
      FROM sim_enterprise_ticket_account account
      WHERE account.business_channel_code = '100598'
        AND account.account_no = 'ENT91310000MA1K00598X'
  );

INSERT INTO sim_enterprise_settlement_account (
    enterprise_id, business_channel_code, account_name, account_no,
    open_bank_id, account_type, effective_from, registration_date,
    backup_clearing_flag, account_status
)
SELECT
    enterprise.id, enterprise.business_channel_code,
    '票据系统初始测试虚拟银行股份有限公司',
    '1005980000000001', '000000023329', 'AT01',
    DATE '2026-01-01', DATE '2026-01-01', '0', 'ACTIVE'
FROM sim_enterprise_customer enterprise
WHERE enterprise.business_channel_code = '100598'
  AND enterprise.soc_code = '91310000MA1K00598X'
  AND NOT EXISTS (
      SELECT 1
      FROM sim_enterprise_settlement_account account
      WHERE account.account_no = '1005980000000001'
        AND account.open_bank_id = '000000023329'
  );

-- ============================================================
-- Source: V24__repair_bank_bill_acceptor_type.sql
-- ============================================================
-- 修正历史银票/财票将企业客户当作承兑人的数据。
-- 仅当承兑人标识仍指向企业，且原承兑参与者代码能在同渠道机构主数据中命中时执行。

UPDATE sim_bill bill
SET acceptor_participant_identifier = bill.acceptor_participant_code
WHERE bill.bill_type = 'AC01'
  AND EXISTS (
      SELECT 1
      FROM sim_enterprise_customer enterprise
      WHERE enterprise.business_channel_code = bill.acceptor_channel_code
        AND enterprise.subject_identifier = bill.acceptor_participant_identifier
  )
  AND EXISTS (
      SELECT 1
      FROM sim_branch_participant branch
      WHERE branch.business_channel_code = bill.acceptor_channel_code
        AND branch.participant_code = bill.acceptor_participant_code
  );

-- ============================================================
-- Source: V25__backfill_message_business_reference.sql
-- ============================================================
-- 回填历史报文缺失的票据包号和子票区间。
-- 生成报文只有在 XML 自带业务索引时才会在插入时落库；早期确认、应答和通知
-- 未携带这两个字段，导致票据查询和对话链无法按票据包号聚合。这里按父报文、
-- 根报文、原报文的顺序补齐，已有值不覆盖。

UPDATE sim_message m
SET business_package_no = COALESCE(
        m.business_package_no,
        (SELECT p.business_package_no
         FROM sim_message p
         WHERE p.id = m.parent_message_id),
        (SELECT r.business_package_no
         FROM sim_message r
         WHERE r.id = m.root_message_id),
        (SELECT o.business_package_no
         FROM sim_message o
         WHERE o.message_id = m.original_message_id)
    ),
    business_subrange = COALESCE(
        m.business_subrange,
        (SELECT p.business_subrange
         FROM sim_message p
         WHERE p.id = m.parent_message_id),
        (SELECT r.business_subrange
         FROM sim_message r
         WHERE r.id = m.root_message_id),
        (SELECT o.business_subrange
         FROM sim_message o
         WHERE o.message_id = m.original_message_id)
    ),
    updated_at = CURRENT_TIMESTAMP,
    version_no = m.version_no + 1
WHERE m.business_package_no IS NULL
   OR m.business_subrange IS NULL;

-- ============================================================
-- Source: V26__maturity_prompt_without_application_message.sql
-- ============================================================
-- 到期自动提示付款没有 NES.011.001 申请报文，付款记录允许申请报文实例为空。
ALTER TABLE sim_payment MODIFY application_message_instance_id NULL;

-- ============================================================
-- Source: V27__split_business_case_reference.sql
-- ============================================================
-- 记录拆出业务包所属的业务案例，拒绝或撤销时只合并本业务拆出的子区间。
ALTER TABLE sim_bill ADD COLUMN split_business_case_id BIGINT;

-- 升级前已存在且仍待签收的拆包业务，按业务记录中的 bill_id 回填来源，保证撤销/拒绝仍可合并。
UPDATE sim_bill bill
SET split_business_case_id = (
    SELECT MAX(endorsement.business_case_id)
    FROM sim_endorsement endorsement
    WHERE endorsement.bill_id = bill.id
      AND endorsement.application_status = 'APPLIED'
)
WHERE bill.parent_bill_id IS NOT NULL
  AND bill.split_business_case_id IS NULL
  AND EXISTS (
      SELECT 1 FROM sim_endorsement endorsement
      WHERE endorsement.bill_id = bill.id
        AND endorsement.application_status = 'APPLIED'
  );

UPDATE sim_bill bill
SET split_business_case_id = (
    SELECT MAX(guarantee.business_case_id)
    FROM sim_guarantee guarantee
    WHERE guarantee.bill_id = bill.id
      AND guarantee.application_status = 'APPLIED'
)
WHERE bill.parent_bill_id IS NOT NULL
  AND bill.split_business_case_id IS NULL
  AND EXISTS (
      SELECT 1 FROM sim_guarantee guarantee
      WHERE guarantee.bill_id = bill.id
        AND guarantee.application_status = 'APPLIED'
  );

UPDATE sim_bill bill
SET split_business_case_id = (
    SELECT MAX(pledge.business_case_id)
    FROM sim_pledge pledge
    WHERE pledge.bill_id = bill.id
      AND pledge.application_status = 'APPLIED'
)
WHERE bill.parent_bill_id IS NOT NULL
  AND bill.split_business_case_id IS NULL
  AND EXISTS (
      SELECT 1 FROM sim_pledge pledge
      WHERE pledge.bill_id = bill.id
        AND pledge.application_status = 'APPLIED'
  );

UPDATE sim_bill bill
SET split_business_case_id = (
    SELECT MAX(discount.business_case_id)
    FROM sim_discount discount
    WHERE discount.bill_id = bill.id
      AND discount.business_status = 'APPLIED'
)
WHERE bill.parent_bill_id IS NOT NULL
  AND bill.split_business_case_id IS NULL
  AND EXISTS (
      SELECT 1 FROM sim_discount discount
      WHERE discount.bill_id = bill.id
        AND discount.business_status = 'APPLIED'
  );

-- ============================================================
-- Source: V28__protocol_failure_subrange.sql
-- ============================================================
-- 协议异常报文增加子票区间，支持异常查询按子票区间筛选。
ALTER TABLE sim_protocol_failure ADD COLUMN business_subrange VARCHAR(25 CHAR);

-- ============================================================
-- Source: V29__normalize_branch_participant_codes.sql
-- ============================================================
-- V29：机构参与者主数据代码规范化。
-- 依据《中国票据业务系统直连接口规范（概述分册）》代码集和附录2基础数据清单：
--   BranchType 为 1 位数字（1 中央银行、2 银行业机构、3 非银行金融机构、4 非法人产品、
--     5 虚拟资管参与者、6 非金融机构、7 存托类非法人产品、8 存托类虚拟系统参与者）；
--   BranchClass 为 3 位数字（101 中国人民银行、202 国有商业银行等）；
--   CorpClass 为 CC00 法人、CC01 分支机构、CC02 非法人产品；
--   BrStatus 为 ST01 活动、ST02 待活动/禁用、ST03 注销；
--   Province 为 2 位数字。
-- 历史种子数据使用 BT01/BC01/ACTIVE/310000 等仿真自定义值，这里统一替换为规范代码。
-- 票交所本体（渠道 000000）不是机构参与者报文的对象，保留原值。

UPDATE sim_branch_participant
SET branch_type = CASE
        WHEN LENGTH(branch_type) = 1 THEN branch_type
        ELSE '2'
    END,
    branch_class = CASE
        WHEN LENGTH(branch_class) = 3 THEN branch_class
        ELSE '202'
    END,
    corporate_class = CASE
        WHEN corporate_class IN ('CC00', 'CC01', 'CC02') THEN corporate_class
        ELSE 'CC00'
    END,
    province_code = CASE
        WHEN province_code IS NOT NULL AND LENGTH(province_code) > 2
            THEN SUBSTR(province_code, 1, 2)
        ELSE province_code
    END,
    branch_status = CASE
        WHEN branch_status = 'ACTIVE' THEN 'ST01'
        WHEN branch_status = 'INACTIVE' THEN 'ST02'
        WHEN branch_status = 'CANCELED' THEN 'ST03'
        ELSE branch_status
    END,
    transaction_account_status = CASE
        WHEN transaction_account_status = 'ACTIVE' THEN 'ST01'
        WHEN transaction_account_status = 'INACTIVE' THEN 'ST02'
        WHEN transaction_account_status = 'CANCELED' THEN 'ST03'
        ELSE transaction_account_status
    END,
    custody_account_status = CASE
        WHEN custody_account_status = 'ACTIVE' THEN 'ST01'
        WHEN custody_account_status = 'INACTIVE' THEN 'ST02'
        WHEN custody_account_status = 'CANCELED' THEN 'ST03'
        ELSE custody_account_status
    END,
    updated_at = CURRENT_TIMESTAMP
WHERE business_channel_code <> '000000';

-- 21 位机构参与者编码：1 位法人级别 + 1 位机构类别 + 6 位渠道 + 2 位省份 + 9 位参与者 + 2 位备用。
-- 规范未给出法人级别位的取值表，本模拟器按 CorpClass 顺序映射：CC00→1、CC01→2、CC02→3。
UPDATE sim_branch_participant
SET participant_business_code = (CASE corporate_class
            WHEN 'CC00' THEN '1'
            WHEN 'CC01' THEN '2'
            WHEN 'CC02' THEN '3'
            ELSE '1'
        END) || (branch_type) || (business_channel_code) || (province_code) || (participant_code) || ('00'),
    updated_at = CURRENT_TIMESTAMP
WHERE business_channel_code <> '000000';

-- ============================================================
-- Source: V30__repair_default_virtual_subjects.sql
-- ============================================================
-- V30：修复并统一 10 个默认虚拟业务主体。
-- 背景：V21 定义 100596 对接账户 1-5、100597 跨渠道账户 1-5 的机构参与者、企业、
-- 票据账户和交易员；其中 100596/000023129 的历史行曾被主数据通知样例覆盖，
-- 名称、联系人和代码与 V21 初始定义不一致。本迁移恢复该行，并把 10 个默认主体
-- 统一为 CPES 规范代码：BrTp=2、BrClss=202、BrCorpClss=CC00、PrCd=31、BrSts=ST01。

UPDATE sim_branch_participant
SET branch_type = '2',
    branch_class = '202',
    corporate_class = 'CC00',
    province_code = '31',
    branch_status = 'ST01',
    transaction_account_status = 'ST01',
    custody_account_status = 'ST01',
    updated_at = CURRENT_TIMESTAMP
WHERE (business_channel_code = '100596'
        AND participant_code IN ('000023129', '000023130', '000023131', '000023132', '000023133'))
    OR (business_channel_code = '100597'
        AND participant_code IN ('000023229', '000023230', '000023231', '000023232', '000023233'));

UPDATE sim_branch_participant
SET full_name_zh = '虚拟开户机构100596-1',
    full_name_en = 'Virtual Institution 100596-1',
    short_name_zh = '虚拟机构1',
    short_name_en = 'Virtual 1',
    contact_name = '主数据测试员1',
    contact_phone = '021-10059601',
    fax = '021-10059601',
    note = '默认虚拟测试机构1',
    updated_at = CURRENT_TIMESTAMP
WHERE business_channel_code = '100596'
  AND participant_code = '000023129';

UPDATE sim_branch_participant
SET participant_business_code = (CASE corporate_class
            WHEN 'CC00' THEN '1'
            WHEN 'CC01' THEN '2'
            WHEN 'CC02' THEN '3'
            ELSE '1'
        END) || (branch_type) || (business_channel_code) || (province_code) || (participant_code) || ('00'),
    updated_at = CURRENT_TIMESTAMP
WHERE (business_channel_code = '100596'
        AND participant_code IN ('000023129', '000023130', '000023131', '000023132', '000023133'))
    OR (business_channel_code = '100597'
        AND participant_code IN ('000023229', '000023230', '000023231', '000023232', '000023233'));

-- ============================================================
-- Source: V31__concurrency_safety_and_outbox_backlog.sql
-- ============================================================
-- 并发安全与下行积压修复。
-- 1. 历史数据中同一 MsgId 的重复报文保留最早一条，其余追加 #DUP + 报文主键后缀，
--    既保留审计记录，又为唯一索引让路。新库执行时该 UPDATE 不命中任何行。
-- 2. 上行 MsgId 在数据库层唯一，关闭“先查后插”的并发窗口。
-- 3. 为 Outbox 积压统计和到期扫描增加状态+计划时间索引。

UPDATE sim_message m
SET message_id = LEFT(m.message_id, 21) || '#DUP' || RIGHT(CAST(m.id AS VARCHAR), 10)
WHERE m.message_id IS NOT NULL
  AND EXISTS (
      SELECT 1
      FROM sim_message earlier
      WHERE earlier.message_id = m.message_id
        AND earlier.id < m.id
  );

CREATE UNIQUE INDEX uk_sim_message_message_id
    ON sim_message (message_id);

CREATE INDEX idx_sim_outbox_status_scheduled
    ON sim_outbox (send_status, scheduled_at);

-- ============================================================
-- Source: V32__security_key_registration.sql
-- ============================================================
-- 安全控制分册 PKM.001/PKM.002/PKM.003 的密钥登记。
-- 本表只保存公钥和状态，不保存私钥；本期不对报文做真实加解密和签名验签。

CREATE TABLE sim_security_key (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    member_id VARCHAR(6 CHAR) NOT NULL,
    key_type VARCHAR(24 CHAR) NOT NULL,
    key_version INTEGER NOT NULL,
    key_value VARCHAR(512 CHAR) NOT NULL,
    key_status VARCHAR(16 CHAR) NOT NULL,
    source_message_id VARCHAR(35 CHAR),
    registered_at TIMESTAMP(6),
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP
) STORAGE(USING LONG ROW);

CREATE UNIQUE INDEX uk_sim_security_key_version
    ON sim_security_key (member_id, key_type, key_version);

CREATE INDEX idx_sim_security_key_active
    ON sim_security_key (member_id, key_type, key_status);

-- ============================================================
-- Source: V33__security_key_message_links.sql
-- ============================================================
-- PKM 页面需要区分“触发请求”和“携带公钥的应答”，避免把系统公钥交付误关联到 PKM.001 请求。
-- 历史记录用 source_message_id 回填 request_message_id；response_message_id 由新代码在应答生成后回填。

ALTER TABLE sim_security_key ADD COLUMN request_message_id VARCHAR(35 CHAR);
ALTER TABLE sim_security_key ADD COLUMN response_message_id VARCHAR(35 CHAR);

UPDATE sim_security_key
SET request_message_id = source_message_id
WHERE request_message_id IS NULL;

-- ============================================================
-- Source: V34__business_date.sql
-- ============================================================
-- 票交所业务日期与切日。
-- 状态表固定一行（id=1）；迁移只写哨兵日期，应用首次读取时按注入时钟初始化，
-- 避免数据库时区与测试固定时钟不一致导致业务日期被错误初始化。
-- 切日历史表主键由应用在状态行锁内分配，不依赖数据库自增语法。

CREATE TABLE sim_business_date (
    id BIGINT PRIMARY KEY,
    business_date DATE NOT NULL,
    previous_business_date DATE,
    version_no BIGINT NOT NULL DEFAULT 0,
    last_switch_at TIMESTAMP(6),
    last_switch_by VARCHAR(64 CHAR),
    last_switch_reason VARCHAR(500 CHAR),
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP
) STORAGE(USING LONG ROW);

INSERT INTO sim_business_date (
    id,
    business_date,
    previous_business_date,
    version_no,
    created_at,
    updated_at
) VALUES (
    1,
    DATE '1900-01-01',
    NULL,
    0,
    CURRENT_TIMESTAMP,
    CURRENT_TIMESTAMP
);

CREATE TABLE sim_business_date_switch (
    id BIGINT PRIMARY KEY,
    from_date DATE NOT NULL,
    to_date DATE NOT NULL,
    switch_mode VARCHAR(16 CHAR) NOT NULL,
    operator_id VARCHAR(64 CHAR),
    switch_reason VARCHAR(500 CHAR),
    day_end_run_ids VARCHAR(500 CHAR),
    notification_count INTEGER NOT NULL DEFAULT 0,
    notification_status VARCHAR(24 CHAR),
    switched_at TIMESTAMP(6) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_business_date_switch_at
    ON sim_business_date_switch (switched_at, id);

-- ============================================================
-- Source: V35__business_date_status.sql
-- ============================================================
-- 票交所业务日期手动调整与系统状态。
-- system_status 取 CCM.004.002 的 SysSts：SS00 营业阶段、SS01 日终阶段。
-- 切日历史补充前后状态，便于追溯日切和手工调整。

ALTER TABLE sim_business_date
    ADD COLUMN system_status VARCHAR(8 CHAR) NOT NULL DEFAULT 'SS00';

ALTER TABLE sim_business_date_switch
    ADD COLUMN from_status VARCHAR(8 CHAR);

ALTER TABLE sim_business_date_switch
    ADD COLUMN to_status VARCHAR(8 CHAR);

-- ============================================================
-- Source: V36__channel_session.sql
-- ============================================================
-- 公共控制分册 CCM.005.002 / CCM.006.002 的渠道登录/退出会话。
-- 会话按 6 位业务办理渠道维护一行，不按机构参与者重复建行；
-- 主键由应用通过 sim_sequence 分配，避免依赖 DM8 不支持的标准 IDENTITY 语法。

CREATE TABLE sim_channel_session (
    id BIGINT PRIMARY KEY,
    channel_code VARCHAR(6 CHAR) NOT NULL,
    participant_code VARCHAR(9 CHAR),
    session_status VARCHAR(16 CHAR) NOT NULL,
    last_action VARCHAR(8 CHAR),
    last_request_message_id VARCHAR(35 CHAR),
    last_request_instance_id BIGINT,
    last_request_at TIMESTAMP(6),
    last_response_message_id VARCHAR(35 CHAR),
    last_response_instance_id BIGINT,
    last_response_code VARCHAR(16 CHAR),
    last_response_message VARCHAR(256 CHAR),
    login_at TIMESTAMP(6),
    logout_at TIMESTAMP(6),
    forced_out_at TIMESTAMP(6),
    system_date DATE,
    system_status VARCHAR(8 CHAR),
    version_no BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP
) STORAGE(USING LONG ROW);

CREATE UNIQUE INDEX uk_sim_channel_session_channel
    ON sim_channel_session (channel_code);

CREATE INDEX idx_sim_channel_session_status
    ON sim_channel_session (session_status, updated_at);

CREATE TABLE sim_channel_session_event (
    id BIGINT PRIMARY KEY,
    channel_code VARCHAR(6 CHAR) NOT NULL,
    event_type VARCHAR(24 CHAR) NOT NULL,
    action_type VARCHAR(4 CHAR),
    request_instance_id BIGINT,
    response_instance_id BIGINT,
    request_message_id VARCHAR(35 CHAR),
    response_message_id VARCHAR(35 CHAR),
    system_date DATE,
    system_status VARCHAR(8 CHAR),
    reason VARCHAR(256 CHAR),
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_channel_session_event_channel
    ON sim_channel_session_event (channel_code, created_at, id);

-- ============================================================
-- Source: V37__channel_operating_status.sql
-- ============================================================
-- 公共控制分册 CCM.014.002 的渠道运行状态注册表。
-- 状态取 MemSysStatus：FA00 故障、FA01 正常；一个渠道只保留一行当前状态，
-- 最近一次状态通知的报文实例和报文标识用于追溯。
-- 主键由应用通过 sim_sequence 分配，避免依赖 DM8 不支持的标准 IDENTITY 语法。

CREATE TABLE sim_channel_operating_status (
    id BIGINT PRIMARY KEY,
    channel_code VARCHAR(6 CHAR) NOT NULL,
    mem_sys_status VARCHAR(4 CHAR) NOT NULL,
    last_message_instance_id BIGINT,
    last_message_id VARCHAR(35 CHAR),
    status_changed_at TIMESTAMP(6) NOT NULL,
    version_no BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP
) STORAGE(USING LONG ROW);

CREATE UNIQUE INDEX uk_sim_channel_operating_status_channel
    ON sim_channel_operating_status (channel_code);

CREATE INDEX idx_sim_channel_operating_status_code
    ON sim_channel_operating_status (mem_sys_status, updated_at);

-- ============================================================
-- Source: V38__channel_certificate_binding.sql
-- ============================================================
-- 公共控制分册 CCM.013.002 数字证书绑定通知的渠道证书注册表。
-- 渠道上行 CC00 新增/更换证书时写入一行 ACTIVE，原 ACTIVE 行改为 REPLACED；
-- 渠道上行 CC02 撤销证书时把 ACTIVE 行改为 REVOKED，并保留绑定时的报文证据。
-- ACTIVE_CHANNEL_CODE 只对当前生效行写渠道代码，其它行为空；
-- 由唯一索引保证同一渠道最多一条当前生效证书，同时允许历史行有重复空值。
-- 主键由应用通过 sim_sequence 分配，避免依赖 DM8 不支持的标准 IDENTITY 语法。

CREATE TABLE sim_channel_certificate (
    id BIGINT PRIMARY KEY,
    channel_code VARCHAR(6 CHAR) NOT NULL,
    certificate_status VARCHAR(10 CHAR) NOT NULL,
    change_type VARCHAR(4 CHAR) NOT NULL,
    certificate_serial VARCHAR(64 CHAR) NOT NULL,
    certificate_subject VARCHAR(300 CHAR) NOT NULL,
    certificate_issuer VARCHAR(300 CHAR) NOT NULL,
    certificate_fingerprint VARCHAR(64 CHAR) NOT NULL,
    public_key VARCHAR(2000 CHAR) NOT NULL,
    signature_algorithm VARCHAR(40 CHAR) NOT NULL,
    valid_from TIMESTAMP(6) NOT NULL,
    valid_to TIMESTAMP(6) NOT NULL,
    bound_message_instance_id BIGINT,
    bound_message_id VARCHAR(35 CHAR),
    bound_at TIMESTAMP(6) NOT NULL,
    revoked_message_instance_id BIGINT,
    revoked_message_id VARCHAR(35 CHAR),
    revoked_at TIMESTAMP(6),
    active_channel_code VARCHAR(6 CHAR),
    version_no BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP
) STORAGE(USING LONG ROW);

CREATE UNIQUE INDEX uk_sim_channel_certificate_fingerprint
    ON sim_channel_certificate (channel_code, certificate_fingerprint);

CREATE UNIQUE INDEX uk_sim_channel_certificate_active
    ON sim_channel_certificate (active_channel_code);

CREATE INDEX idx_sim_channel_certificate_channel
    ON sim_channel_certificate (channel_code, certificate_status, updated_at);

-- ============================================================
-- Source: V39__default_subject_status_and_sessions.sql
-- ============================================================
-- V39：默认虚拟主体的可用状态和初始会话。
-- 背景：全新基线导入后，默认渠道 100000/200000/100596/100597/100598 应立即处于
-- “已登录”状态，避免首次登录门禁和业务主体页显示为未登录；同时保证默认渠道和
-- 默认企业主数据处于有效状态，便于首次联调。
-- 约束：只规范化已知默认主体的状态；已存在的会话不覆盖，避免抹掉现场登录/退出结果。

-- 1. 默认渠道状态统一为有效（与 V7/V21/V22/V23 种子值一致）。
UPDATE sim_business_channel
SET channel_status = 'ACTIVE',
    updated_at = CURRENT_TIMESTAMP
WHERE channel_code IN ('100000', '200000', '100596', '100597', '100598');

-- 2. 默认企业状态统一为有效；只更新默认种子企业，不触碰现场新增或停用的企业。
UPDATE sim_enterprise_customer
SET customer_status = 'ACTIVE',
    updated_at = CURRENT_TIMESTAMP
WHERE (business_channel_code = '100000'
        AND soc_code IN ('91310000MA1K3A001X'))
    OR (business_channel_code = '200000'
        AND soc_code IN ('91310000MA1K3B001X'))
    OR (business_channel_code = '100596'
        AND soc_code IN (
            'HH1000000111002000', 'HH1000000111002001',
            'HH1000000111002002', 'HH1000000111002003',
            'HH1000000111002004'
        ))
    OR (business_channel_code = '100597'
        AND soc_code IN (
            'HH1000000111003000', 'HH1000000111003001',
            'HH1000000111003002', 'HH1000000111003003',
            'HH1000000111003004'
        ))
    OR (business_channel_code = '100598'
        AND soc_code IN ('91310000MA1K00598X'));

-- 3. 准备会话序列。默认会话使用预留的 900000001—900000005 区段，
--    并把序列推进到区段之后，避免应用后续登录复用这些主键。
INSERT INTO sim_sequence (sequence_name, sequence_value)
SELECT 'CHANNEL_SESSION', 900000005
WHERE NOT EXISTS (
    SELECT 1 FROM sim_sequence WHERE sequence_name = 'CHANNEL_SESSION'
);

UPDATE sim_sequence
SET sequence_value = 900000005
WHERE sequence_name = 'CHANNEL_SESSION'
  AND sequence_value < 900000005;

-- 4. 为默认渠道补齐“已登录”会话；已有会话的渠道保持现场状态。
INSERT INTO sim_channel_session (
    id, channel_code, participant_code, session_status, last_action,
    login_at, system_date, system_status, version_no,
    created_at, updated_at
)
SELECT
    seed.id, seed.channel_code, seed.participant_code,
    'LOGGED_IN', 'TM00',
    CURRENT_TIMESTAMP, CURRENT_DATE, 'SS00', 0,
    CURRENT_TIMESTAMP, CURRENT_TIMESTAMP
FROM (
    SELECT 900000001 AS id, '100000' AS channel_code, '100000001' AS participant_code
    UNION ALL
    SELECT 900000002, '200000', '200000001'
    UNION ALL
    SELECT 900000003, '100596', '000023129'
    UNION ALL
    SELECT 900000004, '100597', '000023229'
    UNION ALL
    SELECT 900000005, '100598', '000023329'
) AS seed
WHERE NOT EXISTS (
    SELECT 1
    FROM sim_channel_session s
    WHERE s.channel_code = seed.channel_code
);

-- ============================================================
-- Source: V40__day_end_file_job_links.sql
-- ============================================================
CREATE TABLE sim_day_end_file_job (
    run_id BIGINT NOT NULL,
    file_job_id BIGINT NOT NULL,
    CONSTRAINT pk_sim_day_end_file_job PRIMARY KEY (run_id, file_job_id),
    CONSTRAINT fk_sim_day_end_file_run FOREIGN KEY (run_id) REFERENCES sim_day_end_run (id) ON DELETE CASCADE,
    CONSTRAINT fk_sim_day_end_file_job FOREIGN KEY (file_job_id) REFERENCES sim_file_job (id)
) STORAGE(USING LONG ROW);

-- ============================================================
-- Source: V41__achievement_profiles.sql
-- ============================================================
CREATE TABLE sim_achievement_profile (
    id BIGINT NOT NULL PRIMARY KEY,
    client_ip VARCHAR(45 CHAR) NOT NULL,
    first_seen_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_seen_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_sim_achievement_profile_ip UNIQUE (client_ip)
) STORAGE(USING LONG ROW);

CREATE TABLE sim_achievement_badge (
    id BIGINT NOT NULL PRIMARY KEY,
    profile_id BIGINT NOT NULL,
    badge_id VARCHAR(64 CHAR) NOT NULL,
    unlocked_at TIMESTAMP(6) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_sim_achievement_badge UNIQUE (profile_id, badge_id),
    CONSTRAINT fk_sim_achievement_badge_profile
        FOREIGN KEY (profile_id) REFERENCES sim_achievement_profile (id)
        ON DELETE CASCADE
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_achievement_badge_profile
    ON sim_achievement_badge (profile_id, badge_id);

-- ============================================================
-- Source: V42__issue_party_identity_subject.sql
-- ============================================================
-- 出票信息登记新增参与方同一人校验后，同机构样例需要“出票人 != 收款人”。
-- 渠道 A 下补充企业 C-CORP，使收款人仍为 A-CORP、拆包/同机构链路保持机构 A 持票。

INSERT INTO sim_enterprise_customer (
    business_channel_code, soc_code, customer_name, subject_identifier,
    customer_scale, industry_code, agriculture_flag, green_flag,
    customer_type, technology_flag, legal_representative_name,
    legal_representative_doc_type, legal_representative_doc_no,
    customer_status, reported_date
)
SELECT
    seed.business_channel_code, seed.soc_code, seed.customer_name,
    seed.subject_identifier, seed.customer_scale, seed.industry_code,
    seed.agriculture_flag, seed.green_flag, seed.customer_type,
    seed.technology_flag, seed.legal_representative_name,
    seed.legal_representative_doc_type, seed.legal_representative_doc_no,
    seed.customer_status, seed.reported_date
FROM (
    SELECT '100000' AS business_channel_code,
           '91310000MA1K3E001X' AS soc_code,
           '机构C客户有限公司' AS customer_name,
           'C-CORP' AS subject_identifier,
           'SC02' AS customer_scale, 'C0000' AS industry_code,
           '0' AS agriculture_flag, '0' AS green_flag,
           'CT01' AS customer_type, '0' AS technology_flag,
           '测试法人C' AS legal_representative_name,
           'DC01' AS legal_representative_doc_type,
           '310101199001010003' AS legal_representative_doc_no,
           'ACTIVE' AS customer_status, DATE '2026-01-01' AS reported_date
) AS seed
WHERE NOT EXISTS (
    SELECT 1
    FROM sim_enterprise_customer enterprise
    WHERE enterprise.business_channel_code = seed.business_channel_code
      AND enterprise.soc_code = seed.soc_code
);

INSERT INTO sim_enterprise_ticket_account (
    enterprise_id, business_channel_code, account_no,
    account_status, effective_from
)
SELECT
    enterprise.id, seed.business_channel_code, seed.account_no,
    'ACTIVE', TIMESTAMP '2020-01-01 00:00:00'
FROM (
    SELECT '100000' AS business_channel_code,
           '91310000MA1K3E001X' AS soc_code,
           'C-CORP' AS account_no
) AS seed
JOIN sim_enterprise_customer enterprise
  ON enterprise.business_channel_code = seed.business_channel_code
 AND enterprise.soc_code = seed.soc_code
WHERE NOT EXISTS (
    SELECT 1
    FROM sim_enterprise_ticket_account account
    WHERE account.business_channel_code = seed.business_channel_code
      AND account.account_no = seed.account_no
);

INSERT INTO sim_enterprise_settlement_account (
    enterprise_id, business_channel_code, account_name, account_no,
    open_bank_id, account_type, effective_from, registration_date,
    backup_clearing_flag, account_status
)
SELECT
    enterprise.id, seed.business_channel_code, seed.account_name,
    seed.account_no, seed.open_bank_id, 'AT01', DATE '2020-01-01',
    DATE '2026-01-01', '0', 'ACTIVE'
FROM (
    SELECT '100000' AS business_channel_code,
           '91310000MA1K3E001X' AS soc_code,
           '机构C客户有限公司' AS account_name,
           '6222000000000000003' AS account_no,
           '100000000001' AS open_bank_id
) AS seed
JOIN sim_enterprise_customer enterprise
  ON enterprise.business_channel_code = seed.business_channel_code
 AND enterprise.soc_code = seed.soc_code
WHERE NOT EXISTS (
    SELECT 1
    FROM sim_enterprise_settlement_account account
    WHERE account.account_no = seed.account_no
      AND account.open_bank_id = seed.open_bank_id
);

-- ============================================================
-- Source: V43__business_channel_internal_flag.sql
-- ============================================================
-- 业务办理渠道增加内部模拟标记。
-- 报文列表据此判断下行是否"无需投递"，替代 SQL 中写死的内部渠道清单；
-- 动态报备渠道新增时默认为 0（外部），需要内部模拟时显式置 1。
ALTER TABLE sim_business_channel ADD COLUMN internal_flag SMALLINT NOT NULL DEFAULT 0;

UPDATE sim_business_channel
SET internal_flag = 1,
    updated_at = CURRENT_TIMESTAMP
WHERE channel_code IN ('200000', '100596', '100597', '100598');

-- ============================================================
-- Source: V44__runtime_parameter.sql
-- ============================================================
-- 运行参数落库：参数配置页和自动任务开关不再写运行目录下的 properties 文件。
-- 参数键沿用原 properties 键名（如 inbound.validation.requireLogin），值为字符串。
-- 表保持键值结构，新增参数不需要再加列；旧文件由应用启动时一次性导入后再改名。
CREATE TABLE sim_runtime_parameter (
    param_key VARCHAR(100 CHAR) PRIMARY KEY,
    param_value VARCHAR(500 CHAR) NOT NULL,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP
) STORAGE(USING LONG ROW);

-- ============================================================
-- Source: V45__business_subject_relation_and_field_gaps.sql
-- ============================================================
-- 业务主体规范差距修复：承接关系状态、MEM.002/003/005 字段和 MEM.007 附件。
-- 本迁移只做增量加列/建表，不修改 V1-V44 已执行脚本。

ALTER TABLE sim_branch_relation
    ADD COLUMN relation_status VARCHAR(8 CHAR) NOT NULL DEFAULT 'ACTIVE';
ALTER TABLE sim_branch_relation
    ADD COLUMN revoked_date DATE;

CREATE INDEX idx_sim_branch_relation_original
    ON sim_branch_relation (original_participant_code, relation_status);

ALTER TABLE sim_branch_participant
    ADD COLUMN email VARCHAR(75 CHAR);
ALTER TABLE sim_branch_participant
    ADD COLUMN lei_code VARCHAR(32 CHAR);
ALTER TABLE sim_branch_participant
    ADD COLUMN ecds_acct_svcr VARCHAR(12 CHAR);
ALTER TABLE sim_branch_participant
    ADD COLUMN ecds_acct_id VARCHAR(32 CHAR);
ALTER TABLE sim_branch_participant
    ADD COLUMN br_acct_svcr VARCHAR(12 CHAR);
ALTER TABLE sim_branch_participant
    ADD COLUMN br_acct_nm VARCHAR(30 CHAR);
ALTER TABLE sim_branch_participant
    ADD COLUMN br_acct_id VARCHAR(32 CHAR);
ALTER TABLE sim_branch_participant
    ADD COLUMN tx_acct_id VARCHAR(32 CHAR);
ALTER TABLE sim_branch_participant
    ADD COLUMN reg_acct_id VARCHAR(32 CHAR);
ALTER TABLE sim_branch_participant
    ADD COLUMN f_acct_no VARCHAR(32 CHAR);
ALTER TABLE sim_branch_participant
    ADD COLUMN non_bk_acct_svcr VARCHAR(12 CHAR);
ALTER TABLE sim_branch_participant
    ADD COLUMN non_bk_wd_acct_nm VARCHAR(150 CHAR);
ALTER TABLE sim_branch_participant
    ADD COLUMN non_bk_wd_acct_id VARCHAR(32 CHAR);
ALTER TABLE sim_branch_participant
    ADD COLUMN br_lv VARCHAR(1 CHAR);
ALTER TABLE sim_branch_participant
    ADD COLUMN opr_tp VARCHAR(8 CHAR);
ALTER TABLE sim_branch_participant
    ADD COLUMN br_adm_id1 VARCHAR(10 CHAR);
ALTER TABLE sim_branch_participant
    ADD COLUMN br_adm_nm1 VARCHAR(50 CHAR);
ALTER TABLE sim_branch_participant
    ADD COLUMN br_adm_sts1 VARCHAR(8 CHAR);
ALTER TABLE sim_branch_participant
    ADD COLUMN br_adm_id2 VARCHAR(10 CHAR);
ALTER TABLE sim_branch_participant
    ADD COLUMN br_adm_nm2 VARCHAR(50 CHAR);
ALTER TABLE sim_branch_participant
    ADD COLUMN br_adm_sts2 VARCHAR(8 CHAR);

ALTER TABLE sim_branch_trader
    ADD COLUMN personalized VARCHAR(300 CHAR);
ALTER TABLE sim_branch_trader
    ADD COLUMN note1 VARCHAR(150 CHAR);
ALTER TABLE sim_branch_trader
    ADD COLUMN note2 VARCHAR(150 CHAR);

CREATE TABLE sim_enterprise_attachment (
    enterprise_id BIGINT NOT NULL,
    business_channel_code VARCHAR(6 CHAR) NOT NULL,
    att_type VARCHAR(8 CHAR) NOT NULL,
    att_batch_no VARCHAR(32 CHAR) NOT NULL,
    attachment_status VARCHAR(16 CHAR) NOT NULL DEFAULT 'ACTIVE',
    registration_date DATE NOT NULL,
    version_no BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_sim_enterprise_attachment
        PRIMARY KEY (enterprise_id, att_type, att_batch_no)
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_enterprise_attachment_channel
    ON sim_enterprise_attachment (business_channel_code, enterprise_id);

-- ============================================================
-- Source: V46__channel_limited_recourse_flag.sql
-- ============================================================
-- 有限追索服务参与渠道标记；默认已参与，避免存量渠道被误拒绝。
ALTER TABLE sim_business_channel
    ADD COLUMN limited_recourse_flag VARCHAR(1 CHAR) NOT NULL DEFAULT '1';

-- ============================================================
-- Source: V47__branch_notification_change_type.sql
-- ============================================================
-- 保存 MEM.002/MEM.005 的 AltrnTp，生成后续通知时不再固定为 AT02。
ALTER TABLE sim_branch_participant
    ADD COLUMN change_type VARCHAR(8 CHAR);

-- ============================================================
-- Source: V48__repair_branch_system_bank_code.sql
-- ============================================================
-- 修复历史 MEM.005 通知缺少 BrAcctSvcr 时把机构参与者支付系统行号清空的问题。
-- 仅回填空值，已有非空行号保持不变。
UPDATE sim_branch_participant
SET system_bank_code = (
    SELECT channel.clearing_bank_code
    FROM sim_business_channel channel
    WHERE channel.channel_code = sim_branch_participant.business_channel_code
)
WHERE system_bank_code IS NULL
  AND EXISTS (
      SELECT 1
      FROM sim_business_channel channel
      WHERE channel.channel_code = sim_branch_participant.business_channel_code
        AND channel.clearing_bank_code IS NOT NULL
  );

-- ============================================================
-- Source: V49__public_control_number_registry.sql
-- ============================================================
-- 公共控制 CCM.009/010 查询书号、查复书号当日唯一登记。
-- 主键由应用通过 sim_sequence 分配；唯一索引按渠道+类型+业务日期+书号防重。
-- 查询书号和查复书号各自独立唯一，number_type 取 QRY/RSPN。

CREATE TABLE sim_public_control_number (
    id BIGINT PRIMARY KEY,
    channel_code VARCHAR(6 CHAR) NOT NULL,
    number_type VARCHAR(8 CHAR) NOT NULL,
    business_date DATE NOT NULL,
    number_value VARCHAR(8 CHAR) NOT NULL,
    message_instance_id BIGINT NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP
) STORAGE(USING LONG ROW);

CREATE UNIQUE INDEX uk_sim_public_control_number
    ON sim_public_control_number
    (channel_code, number_type, business_date, number_value);

CREATE INDEX idx_sim_public_control_number_message
    ON sim_public_control_number (message_instance_id);

-- ============================================================
-- Source: V50__business_calendar_and_recourse_scope.sql
-- ============================================================
-- V50: business calendar and bill recourse scope.
-- Business calendar stores CCM.001 holiday marks for DVP/FOP time-window checks.
CREATE TABLE sim_business_calendar (
    calendar_date DATE NOT NULL,
    holiday_flag VARCHAR(1 CHAR) NOT NULL,
    updated_at TIMESTAMP NOT NULL,
    CONSTRAINT pk_sim_business_calendar PRIMARY KEY (calendar_date)
) STORAGE(USING LONG ROW);

-- RecRange: OP01 means the bill can only be recourse against the acceptor and
-- its guarantors; NULL/empty means the default full recourse scope.
ALTER TABLE sim_bill ADD COLUMN recourse_scope VARCHAR(8 CHAR);

-- ============================================================
-- Source: V51__trade_information_registration.sql
-- ============================================================
-- V51: trade information registration (CIM.031.001).
CREATE TABLE sim_trade_info (
    id BIGINT NOT NULL,
    package_no VARCHAR(30 CHAR) NOT NULL,
    subrange VARCHAR(25 CHAR),
    bill_behavior VARCHAR(8 CHAR) NOT NULL,
    bill_behavior_seq VARCHAR(5 CHAR),
    registration_date DATE NOT NULL,
    registration_type VARCHAR(8 CHAR) NOT NULL,
    trade_amount DECIMAL(18, 2) NOT NULL,
    buyer_channel_code VARCHAR(6 CHAR),
    buyer_identifier VARCHAR(32 CHAR),
    seller_channel_code VARCHAR(6 CHAR),
    seller_identifier VARCHAR(32 CHAR),
    record_status VARCHAR(16 CHAR) NOT NULL,
    created_at TIMESTAMP NOT NULL,
    CONSTRAINT pk_sim_trade_info PRIMARY KEY (id)
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_trade_info_package
    ON sim_trade_info (package_no, bill_behavior);

-- ============================================================
-- Source: V52__party_role_type.sql
-- ============================================================
-- V52: simulator party-role types for financial aliases and virtual bank customers.
CREATE TABLE sim_party_role_type (
    business_channel_code VARCHAR(6 CHAR) NOT NULL,
    party_identifier VARCHAR(32 CHAR) NOT NULL,
    party_type VARCHAR(16 CHAR) NOT NULL,
    created_at TIMESTAMP NOT NULL,
    CONSTRAINT pk_sim_party_role_type
        PRIMARY KEY (business_channel_code, party_identifier)
) STORAGE(USING LONG ROW);

INSERT INTO sim_party_role_type (
    business_channel_code, party_identifier, party_type, created_at
) VALUES
('100000', 'A-DISCOUNT-INVESTOR', 'BANK', CURRENT_TIMESTAMP),
('100000', 'A-ENHANCER', 'BANK', CURRENT_TIMESTAMP),
('200000', 'B-DISCOUNT-INVESTOR', 'BANK', CURRENT_TIMESTAMP),
('200000', 'B-ENHANCED', 'BANK', CURRENT_TIMESTAMP),
('100596', 'ENTHH1000000111002000', 'BANK', CURRENT_TIMESTAMP),
('100596', 'ENTHH1000000111002001', 'BANK', CURRENT_TIMESTAMP),
('100596', 'ENTHH1000000111002002', 'BANK', CURRENT_TIMESTAMP),
('100596', 'ENTHH1000000111002003', 'BANK', CURRENT_TIMESTAMP),
('100596', 'ENTHH1000000111002004', 'BANK', CURRENT_TIMESTAMP),
('100596', 'ENT91310000MA1K00596X', 'BANK', CURRENT_TIMESTAMP),
('100597', 'ENT91310000MA1K00597X', 'BANK', CURRENT_TIMESTAMP),
('100598', 'ENT91310000MA1K00598X', 'BANK', CURRENT_TIMESTAMP);

-- ============================================================
-- Source: V53__trade_info_details.sql
-- ============================================================
-- V53: complete trade information registration (CIM.031.001) details.
-- Existing sim_trade_info keeps the registration summary; the four new tables
-- carry contract, invoice, other-voucher and attachment details.

ALTER TABLE sim_trade_info ADD COLUMN bill_id BIGINT;
ALTER TABLE sim_trade_info ADD COLUMN range_start_no BIGINT;
ALTER TABLE sim_trade_info ADD COLUMN range_end_no BIGINT;
ALTER TABLE sim_trade_info ADD COLUMN trade_mode VARCHAR(8 CHAR);
ALTER TABLE sim_trade_info ADD COLUMN is_verified VARCHAR(1 CHAR);
ALTER TABLE sim_trade_info ADD COLUMN notes VARCHAR(150 CHAR);
ALTER TABLE sim_trade_info ADD COLUMN buyer_name VARCHAR(150 CHAR);
ALTER TABLE sim_trade_info ADD COLUMN buyer_soc_code VARCHAR(32 CHAR);
ALTER TABLE sim_trade_info ADD COLUMN buyer_dist_type VARCHAR(8 CHAR);
ALTER TABLE sim_trade_info ADD COLUMN seller_name VARCHAR(150 CHAR);
ALTER TABLE sim_trade_info ADD COLUMN seller_soc_code VARCHAR(32 CHAR);
ALTER TABLE sim_trade_info ADD COLUMN seller_dist_type VARCHAR(8 CHAR);
ALTER TABLE sim_trade_info ADD COLUMN registrant_channel_code VARCHAR(6 CHAR);
ALTER TABLE sim_trade_info ADD COLUMN registrant_identifier VARCHAR(32 CHAR);
ALTER TABLE sim_trade_info ADD COLUMN registrant_name VARCHAR(150 CHAR);
ALTER TABLE sim_trade_info ADD COLUMN registrant_soc_code VARCHAR(32 CHAR);
ALTER TABLE sim_trade_info ADD COLUMN registrant_dist_type VARCHAR(8 CHAR);
ALTER TABLE sim_trade_info ADD COLUMN last_message_instance_id BIGINT;
ALTER TABLE sim_trade_info ADD COLUMN updated_at TIMESTAMP;
ALTER TABLE sim_trade_info ADD COLUMN version_no INT DEFAULT 0 NOT NULL;

CREATE TABLE sim_trade_info_contract (
    id BIGINT NOT NULL,
    trade_info_id BIGINT NOT NULL,
    cont_type VARCHAR(8 CHAR) NOT NULL,
    cont_trade_mode VARCHAR(8 CHAR),
    cont_no VARCHAR(150 CHAR) NOT NULL,
    cont_date DATE,
    cont_amount DECIMAL(18, 2),
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP,
    CONSTRAINT pk_sim_trade_info_contract PRIMARY KEY (id)
) STORAGE(USING LONG ROW);

CREATE UNIQUE INDEX uk_sim_trade_info_contract_no
    ON sim_trade_info_contract (trade_info_id, cont_no);

CREATE INDEX idx_sim_trade_info_contract_info
    ON sim_trade_info_contract (trade_info_id);

CREATE TABLE sim_trade_info_invoice (
    id BIGINT NOT NULL,
    trade_info_id BIGINT NOT NULL,
    check_code VARCHAR(150 CHAR),
    invoice_no VARCHAR(20 CHAR) NOT NULL,
    invoice_code VARCHAR(12 CHAR) NOT NULL,
    invoice_amount DECIMAL(18, 2),
    amount_with_tax DECIMAL(18, 2),
    amount_without_tax DECIMAL(18, 2),
    invoice_date DATE,
    invoice_type VARCHAR(8 CHAR),
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP,
    CONSTRAINT pk_sim_trade_info_invoice PRIMARY KEY (id)
) STORAGE(USING LONG ROW);

CREATE UNIQUE INDEX uk_sim_trade_info_invoice_no
    ON sim_trade_info_invoice (trade_info_id, invoice_code, invoice_no);

CREATE INDEX idx_sim_trade_info_invoice_info
    ON sim_trade_info_invoice (trade_info_id);

CREATE INDEX idx_sim_trade_info_invoice_usage
    ON sim_trade_info_invoice (invoice_code, invoice_no);

CREATE TABLE sim_trade_info_other_voucher (
    id BIGINT NOT NULL,
    trade_info_id BIGINT NOT NULL,
    voucher_no VARCHAR(32 CHAR) NOT NULL,
    purpose VARCHAR(500 CHAR),
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP,
    CONSTRAINT pk_sim_trade_info_other_voucher PRIMARY KEY (id)
) STORAGE(USING LONG ROW);

CREATE UNIQUE INDEX uk_sim_trade_info_voucher_no
    ON sim_trade_info_other_voucher (trade_info_id, voucher_no);

CREATE INDEX idx_sim_trade_info_voucher_info
    ON sim_trade_info_other_voucher (trade_info_id);

CREATE TABLE sim_trade_info_attachment (
    id BIGINT NOT NULL,
    trade_info_id BIGINT NOT NULL,
    document_type VARCHAR(8 CHAR) NOT NULL,
    document_no VARCHAR(150 CHAR) NOT NULL,
    attachment_no VARCHAR(32 CHAR) NOT NULL,
    created_at TIMESTAMP NOT NULL,
    CONSTRAINT pk_sim_trade_info_attachment PRIMARY KEY (id)
) STORAGE(USING LONG ROW);

CREATE UNIQUE INDEX uk_sim_trade_info_attachment_no
    ON sim_trade_info_attachment (
        trade_info_id, document_type, document_no, attachment_no
    );

CREATE INDEX idx_sim_trade_info_attachment_info
    ON sim_trade_info_attachment (trade_info_id);

CREATE INDEX idx_sim_trade_info_attachment_doc
    ON sim_trade_info_attachment (trade_info_id, document_type, document_no);

-- ============================================================
-- Source: V54__trade_behavior_granularity.sql
-- ============================================================
-- V54: one trade-information record per bill behavior.
-- A bill behavior is identified by package number, subrange, behavior and
-- behavior sequence. Endorsement sequences are assigned when an endorsement is
-- accepted; historical rows fall back to their acceptance order in the service.

ALTER TABLE sim_endorsement ADD COLUMN behavior_seq VARCHAR(5 CHAR);

CREATE INDEX idx_sim_endorsement_behavior_seq
    ON sim_endorsement (package_no, behavior_seq);

UPDATE sim_trade_info SET subrange = '0' WHERE subrange IS NULL;
UPDATE sim_trade_info SET bill_behavior_seq = '0' WHERE bill_behavior_seq IS NULL;

CREATE UNIQUE INDEX uk_sim_trade_info_behavior
    ON sim_trade_info (
        package_no, subrange, bill_behavior, bill_behavior_seq
    );

-- ============================================================
-- Source: V55__trade_info_extension_and_accounts.sql
-- ============================================================
-- V55: trade information extension attributes and full participant account
-- components. Extension attributes keep their original order; participant
-- accounts are stored per party so CIM.033 can replay the original components.

CREATE TABLE sim_trade_info_extension (
    id BIGINT NOT NULL,
    trade_info_id BIGINT NOT NULL,
    ext_name VARCHAR(150 CHAR) NOT NULL,
    ext_value VARCHAR(2000 CHAR),
    sort_no INT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    CONSTRAINT pk_sim_trade_info_extension PRIMARY KEY (id)
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_trade_info_extension_info
    ON sim_trade_info_extension (trade_info_id);

ALTER TABLE sim_trade_info ADD COLUMN buyer_party_kind VARCHAR(1 CHAR);
ALTER TABLE sim_trade_info ADD COLUMN buyer_ticket_account VARCHAR(32 CHAR);
ALTER TABLE sim_trade_info ADD COLUMN buyer_bank_account_name VARCHAR(150 CHAR);
ALTER TABLE sim_trade_info ADD COLUMN buyer_bank_account_no VARCHAR(32 CHAR);
ALTER TABLE sim_trade_info ADD COLUMN buyer_open_branch_id VARCHAR(9 CHAR);

ALTER TABLE sim_trade_info ADD COLUMN seller_party_kind VARCHAR(1 CHAR);
ALTER TABLE sim_trade_info ADD COLUMN seller_ticket_account VARCHAR(32 CHAR);
ALTER TABLE sim_trade_info ADD COLUMN seller_bank_account_name VARCHAR(150 CHAR);
ALTER TABLE sim_trade_info ADD COLUMN seller_bank_account_no VARCHAR(32 CHAR);
ALTER TABLE sim_trade_info ADD COLUMN seller_open_branch_id VARCHAR(9 CHAR);

ALTER TABLE sim_trade_info ADD COLUMN registrant_party_kind VARCHAR(1 CHAR);
ALTER TABLE sim_trade_info ADD COLUMN registrant_ticket_account VARCHAR(32 CHAR);
ALTER TABLE sim_trade_info ADD COLUMN registrant_bank_account_name VARCHAR(150 CHAR);
ALTER TABLE sim_trade_info ADD COLUMN registrant_bank_account_no VARCHAR(32 CHAR);
ALTER TABLE sim_trade_info ADD COLUMN registrant_open_branch_id VARCHAR(9 CHAR);

-- ============================================================
-- Source: V56__rename_default_financial_institutions.sql
-- ============================================================
-- V56：规范默认内部渠道与直连金融机构的银行命名。
-- 背景：历史种子数据中的机构名称（如“机构A股份有限公司”“虚拟机构B股份有限公司”
-- “虚拟开户机构100596-1”等）缺少银行特征，在承兑人/贴入人/渠道下拉中易与普通企业混淆。
-- 本迁移统一将默认银行业机构参与者及对应渠道更新为清晰的商业银行名称，不改动任何渠道号、
-- 参与者代码、机构类别及业务状态。

-- 1. 业务办理渠道名称
UPDATE sim_business_channel
SET channel_name = '华东商业银行业务渠道（机构A）',
    updated_at = CURRENT_TIMESTAMP
WHERE channel_code = '100000';

UPDATE sim_business_channel
SET channel_name = '江南商业银行业务渠道（机构B）',
    updated_at = CURRENT_TIMESTAMP
WHERE channel_code = '200000';

UPDATE sim_business_channel
SET channel_name = '浦江商业银行业务渠道（100596）',
    updated_at = CURRENT_TIMESTAMP
WHERE channel_code = '100596';

UPDATE sim_business_channel
SET channel_name = '申城商业银行业务渠道（100597）',
    updated_at = CURRENT_TIMESTAMP
WHERE channel_code = '100597';

UPDATE sim_business_channel
SET channel_name = '汇通测试商业银行业务渠道（100598）',
    updated_at = CURRENT_TIMESTAMP
WHERE channel_code = '100598';

-- 2. 机构参与者（银行）名称：100000 / 200000
UPDATE sim_branch_participant
SET full_name_zh = '华东商业银行股份有限公司（机构A）',
    full_name_en = 'Huadong Commercial Bank Co., Ltd. (Inst A)',
    short_name_zh = '华东商行A',
    short_name_en = 'Huadong Bank A',
    updated_at = CURRENT_TIMESTAMP
WHERE business_channel_code = '100000'
  AND participant_code = '100000001';

UPDATE sim_branch_participant
SET full_name_zh = '江南商业银行股份有限公司（机构B）',
    full_name_en = 'Jiangnan Commercial Bank Co., Ltd. (Inst B)',
    short_name_zh = '江南商行B',
    short_name_en = 'Jiangnan Bank B',
    updated_at = CURRENT_TIMESTAMP
WHERE business_channel_code = '200000'
  AND participant_code = '200000001';

-- 3. 机构参与者（银行）名称：100596（浦江商业银行）
UPDATE sim_branch_participant
SET full_name_zh = '浦江商业银行股份有限公司总行营业部',
    full_name_en = 'Pujiang Commercial Bank Head Office',
    short_name_zh = '浦江银行总行',
    short_name_en = 'Pujiang Bank HQ',
    note = '默认内部模拟银行总行（100596）',
    updated_at = CURRENT_TIMESTAMP
WHERE business_channel_code = '100596'
  AND participant_code = '000023129';

UPDATE sim_branch_participant
SET full_name_zh = '浦江商业银行股份有限公司浦东分行',
    full_name_en = 'Pujiang Commercial Bank Pudong Branch',
    short_name_zh = '浦江银行浦东分行',
    short_name_en = 'Pujiang Bank Pudong',
    note = '默认内部模拟银行浦东分行（100596）',
    updated_at = CURRENT_TIMESTAMP
WHERE business_channel_code = '100596'
  AND participant_code = '000023130';

UPDATE sim_branch_participant
SET full_name_zh = '浦江商业银行股份有限公司陆家嘴支行',
    full_name_en = 'Pujiang Commercial Bank Lujiazui Sub-branch',
    short_name_zh = '浦江银行陆家嘴支行',
    short_name_en = 'Pujiang Bank Lujiazui',
    note = '默认内部模拟银行陆家嘴支行（100596）',
    updated_at = CURRENT_TIMESTAMP
WHERE business_channel_code = '100596'
  AND participant_code = '000023131';

UPDATE sim_branch_participant
SET full_name_zh = '浦江商业银行股份有限公司张江支行',
    full_name_en = 'Pujiang Commercial Bank Zhangjiang Sub-branch',
    short_name_zh = '浦江银行张江支行',
    short_name_en = 'Pujiang Bank Zhangjiang',
    note = '默认内部模拟银行张江支行（100596）',
    updated_at = CURRENT_TIMESTAMP
WHERE business_channel_code = '100596'
  AND participant_code = '000023132';

UPDATE sim_branch_participant
SET full_name_zh = '浦江商业银行股份有限公司外滩支行',
    full_name_en = 'Pujiang Commercial Bank Bund Sub-branch',
    short_name_zh = '浦江银行外滩支行',
    short_name_en = 'Pujiang Bank Bund',
    note = '默认内部模拟银行外滩支行（100596）',
    updated_at = CURRENT_TIMESTAMP
WHERE business_channel_code = '100596'
  AND participant_code = '000023133';

-- 4. 机构参与者（银行）名称：100597（申城商业银行）
UPDATE sim_branch_participant
SET full_name_zh = '申城商业银行股份有限公司总行营业部',
    full_name_en = 'Shencheng Commercial Bank Head Office',
    short_name_zh = '申城银行总行',
    short_name_en = 'Shencheng Bank HQ',
    note = '默认跨渠道模拟银行总行（100597）',
    updated_at = CURRENT_TIMESTAMP
WHERE business_channel_code = '100597'
  AND participant_code = '000023229';

UPDATE sim_branch_participant
SET full_name_zh = '申城商业银行股份有限公司徐汇分行',
    full_name_en = 'Shencheng Commercial Bank Xuhui Branch',
    short_name_zh = '申城银行徐汇分行',
    short_name_en = 'Shencheng Bank Xuhui',
    note = '默认跨渠道模拟银行徐汇分行（100597）',
    updated_at = CURRENT_TIMESTAMP
WHERE business_channel_code = '100597'
  AND participant_code = '000023230';

UPDATE sim_branch_participant
SET full_name_zh = '申城商业银行股份有限公司静安支行',
    full_name_en = 'Shencheng Commercial Bank Jingan Sub-branch',
    short_name_zh = '申城银行静安支行',
    short_name_en = 'Shencheng Bank Jingan',
    note = '默认跨渠道模拟银行静安支行（100597）',
    updated_at = CURRENT_TIMESTAMP
WHERE business_channel_code = '100597'
  AND participant_code = '000023231';

UPDATE sim_branch_participant
SET full_name_zh = '申城商业银行股份有限公司虹桥支行',
    full_name_en = 'Shencheng Commercial Bank Hongqiao Sub-branch',
    short_name_zh = '申城银行虹桥支行',
    short_name_en = 'Shencheng Bank Hongqiao',
    note = '默认跨渠道模拟银行虹桥支行（100597）',
    updated_at = CURRENT_TIMESTAMP
WHERE business_channel_code = '100597'
  AND participant_code = '000023232';

UPDATE sim_branch_participant
SET full_name_zh = '申城商业银行股份有限公司黄浦支行',
    full_name_en = 'Shencheng Commercial Bank Huangpu Sub-branch',
    short_name_zh = '申城银行黄浦支行',
    short_name_en = 'Shencheng Bank Huangpu',
    note = '默认跨渠道模拟银行黄浦支行（100597）',
    updated_at = CURRENT_TIMESTAMP
WHERE business_channel_code = '100597'
  AND participant_code = '000023233';

-- 5. 机构参与者（银行）名称：100598（汇通测试商业银行）
UPDATE sim_branch_participant
SET full_name_zh = '汇通测试商业银行股份有限公司',
    full_name_en = 'Huitong Test Commercial Bank Co., Ltd.',
    short_name_zh = '汇通测试银行',
    short_name_en = 'Huitong Test Bank',
    note = '票据系统初始接入测试专用商业银行（100598）',
    updated_at = CURRENT_TIMESTAMP
WHERE business_channel_code = '100598'
  AND participant_code = '000023329';

UPDATE sim_enterprise_customer
SET customer_name = '汇通测试商业银行股份有限公司',
    updated_at = CURRENT_TIMESTAMP
WHERE business_channel_code = '100598'
  AND subject_identifier = 'VIRTUAL-BANK-100598';

UPDATE sim_enterprise_settlement_account
SET account_name = '汇通测试商业银行股份有限公司',
    updated_at = CURRENT_TIMESTAMP
WHERE business_channel_code = '100598'
  AND account_no = '1005980000000001'
  AND open_bank_id = '000000023329';

-- 6. 同步对应交易员显示名称
UPDATE sim_branch_trader
SET user_name = CASE user_id
        WHEN 'TRADER1' THEN '华东商行A交易员'
        WHEN 'TRADER2' THEN '华东商行A交易用户'
        ELSE user_name
    END,
    updated_at = CURRENT_TIMESTAMP
WHERE business_channel_code = '100000'
  AND participant_code = '100000001';

UPDATE sim_branch_trader
SET user_name = CASE user_id
        WHEN 'TRADER2' THEN '江南商行B交易员'
        WHEN 'TRADER1' THEN '江南商行B交易用户'
        ELSE user_name
    END,
    updated_at = CURRENT_TIMESTAMP
WHERE business_channel_code = '200000'
  AND participant_code = '200000001';

UPDATE sim_branch_trader
SET user_name = CASE participant_code
        WHEN '000023129' THEN '浦江银行总行交易员'
        WHEN '000023130' THEN '浦江银行浦东分行交易员'
        WHEN '000023131' THEN '浦江银行陆家嘴支行交易员'
        WHEN '000023132' THEN '浦江银行张江支行交易员'
        WHEN '000023133' THEN '浦江银行外滩支行交易员'
        ELSE user_name
    END,
    updated_at = CURRENT_TIMESTAMP
WHERE business_channel_code = '100596'
  AND user_id = 'TRADER1';

UPDATE sim_branch_trader
SET user_name = CASE participant_code
        WHEN '000023229' THEN '申城银行总行交易员'
        WHEN '000023230' THEN '申城银行徐汇分行交易员'
        WHEN '000023231' THEN '申城银行静安支行交易员'
        WHEN '000023232' THEN '申城银行虹桥支行交易员'
        WHEN '000023233' THEN '申城银行黄浦支行交易员'
        ELSE user_name
    END,
    updated_at = CURRENT_TIMESTAMP
WHERE business_channel_code = '100597'
  AND user_id = 'TRADER1';

UPDATE sim_branch_trader
SET user_name = '汇通测试银行交易员',
    updated_at = CURRENT_TIMESTAMP
WHERE business_channel_code = '100598'
  AND participant_code = '000023329'
  AND user_id = 'TRADER1';

-- ============================================================
-- Source: V57__concurrency_indexes_and_constraints.sql
-- ============================================================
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

-- ============================================================
-- Source: V58__query_performance_indexes.sql
-- ============================================================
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

-- ============================================================
-- Source: V59__achievement_progress_and_context.sql
-- ============================================================
-- 成就系统增强：工位级未解锁进度持久化与徽章解锁上下文留痕。
-- 跨 PostgreSQL 16 / DM8 / GaussDB 可移植增量脚本。

ALTER TABLE sim_achievement_profile
    ADD COLUMN progress_json CLOB;

ALTER TABLE sim_achievement_badge
    ADD COLUMN unlock_context VARCHAR(500 CHAR);

-- ============================================================
-- Source: V60__trade_repo_and_rediscount.sql
-- ============================================================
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
ALTER TABLE sim_trade_quote ADD COLUMN select_type VARCHAR(8 CHAR);
ALTER TABLE sim_trade_quote ADD COLUMN pack_seq VARCHAR(35 CHAR);

ALTER TABLE sim_trade_bill ADD COLUMN second_tenor_days INTEGER;
ALTER TABLE sim_trade_bill ADD COLUMN second_pay_interest NUMERIC(20, 2);
ALTER TABLE sim_trade_bill ADD COLUMN second_settlement_amount NUMERIC(20, 2);
ALTER TABLE sim_trade_bill ADD COLUMN is_discount VARCHAR(1 CHAR);
ALTER TABLE sim_trade_bill ADD COLUMN is_allopatric VARCHAR(1 CHAR);
ALTER TABLE sim_trade_bill ADD COLUMN is_meet_policy VARCHAR(1 CHAR);
ALTER TABLE sim_trade_bill ADD COLUMN img_info_json VARCHAR(4000 CHAR);

ALTER TABLE sim_trade_inquiry ADD COLUMN buy_amount NUMERIC(20, 2);
ALTER TABLE sim_trade_inquiry ADD COLUMN select_type VARCHAR(8 CHAR);
ALTER TABLE sim_trade_inquiry ADD COLUMN pack_seq VARCHAR(35 CHAR);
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
    apply_id VARCHAR(17 CHAR) NOT NULL,
    apply_rel_id VARCHAR(10 CHAR),
    act_type VARCHAR(1 CHAR) NOT NULL,
    business_type VARCHAR(8 CHAR) NOT NULL,
    rq_branch VARCHAR(9 CHAR) NOT NULL,
    rq_user VARCHAR(10 CHAR) NOT NULL,
    confirm_user VARCHAR(10 CHAR) NOT NULL,
    cp_branch VARCHAR(9 CHAR) NOT NULL,
    bill_type VARCHAR(8 CHAR) NOT NULL,
    media_code VARCHAR(4 CHAR) NOT NULL,
    draft_number INTEGER NOT NULL,
    sum_amount NUMERIC(20, 2) NOT NULL,
    buy_amount NUMERIC(20, 2),
    tenor_days INTEGER NOT NULL,
    settlement_speed VARCHAR(8 CHAR) NOT NULL,
    clear_type VARCHAR(8 CHAR) NOT NULL,
    settlement_mode VARCHAR(8 CHAR) NOT NULL,
    first_settlement_amount NUMERIC(20, 2),
    second_settlement_amount NUMERIC(20, 2),
    first_settlement_date DATE NOT NULL,
    second_settlement_date DATE,
    trade_rate NUMERIC(10, 6) NOT NULL,
    pay_interest NUMERIC(20, 2),
    apply_status VARCHAR(24 CHAR) NOT NULL,
    deal_id VARCHAR(20 CHAR),
    deal_time TIMESTAMP,
    appr_result VARCHAR(8 CHAR),
    acpt_usr_id VARCHAR(10 CHAR),
    acpt_usr_name VARCHAR(50 CHAR),
    acpt_usr_note VARCHAR(300 CHAR),
    complete_usr_id VARCHAR(10 CHAR),
    complete_usr_name VARCHAR(50 CHAR),
    complete_usr_note VARCHAR(300 CHAR),
    approval_usr_id VARCHAR(10 CHAR),
    approval_usr_name VARCHAR(50 CHAR),
    approval_usr_note VARCHAR(300 CHAR),
    void_note VARCHAR(300 CHAR),
    version_no INTEGER DEFAULT 0 NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL,
    CONSTRAINT pk_sim_rediscount_apply PRIMARY KEY (id),
    CONSTRAINT uk_sim_rediscount_apply_id UNIQUE (apply_id)
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_rediscount_apply_case
    ON sim_rediscount_apply (business_case_id);

CREATE INDEX idx_sim_rediscount_apply_status
    ON sim_rediscount_apply (apply_status, business_type);

CREATE TABLE sim_rediscount_credit (
    id BIGINT NOT NULL,
    branch_code VARCHAR(9 CHAR) NOT NULL,
    auth_type VARCHAR(1 CHAR) NOT NULL,
    auth_amount NUMERIC(20, 2) NOT NULL,
    is_valid VARCHAR(1 CHAR) NOT NULL,
    last_message_instance_id BIGINT,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL,
    CONSTRAINT pk_sim_rediscount_credit PRIMARY KEY (id),
    CONSTRAINT uk_sim_rediscount_credit_key UNIQUE (branch_code, auth_type)
) STORAGE(USING LONG ROW);

CREATE TABLE sim_rediscount_relation (
    id BIGINT NOT NULL,
    cp_branch_code VARCHAR(9 CHAR) NOT NULL,
    branch_code VARCHAR(9 CHAR) NOT NULL,
    relation_status VARCHAR(16 CHAR) NOT NULL,
    last_message_instance_id BIGINT,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL,
    CONSTRAINT pk_sim_rediscount_relation PRIMARY KEY (id),
    CONSTRAINT uk_sim_rediscount_relation_key UNIQUE (cp_branch_code, branch_code)
) STORAGE(USING LONG ROW);

-- ============================================================
-- Source: V61__trade_compliance_hardening.sql
-- ============================================================
-- V61: 票据交易分册合规加固（对话报价双边轮次与转发报文关联、产品标识及高频查询索引）。
-- 跨 PostgreSQL 16 / DM8 / GaussDB / H2 可移植增量脚本。

ALTER TABLE sim_trade_quote ADD COLUMN last_sender_branch VARCHAR(9 CHAR);
ALTER TABLE sim_trade_quote ADD COLUMN forward_message_id VARCHAR(35 CHAR);
ALTER TABLE sim_trade_quote ADD COLUMN seller_product_id VARCHAR(9 CHAR);
ALTER TABLE sim_trade_quote ADD COLUMN buyer_product_id VARCHAR(9 CHAR);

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

-- ============================================================
-- Source: V62__trade_deal_settlement_metadata.sql
-- ============================================================
-- V62: 补充交易成交单结算方式、清算类型与买断回购到期利息，支持到期解押/返还按原成交方式出具 CAS.001。
-- 跨 PostgreSQL 16 / DM8 / GaussDB / H2 可移植增量脚本。

ALTER TABLE sim_trade_deal ADD COLUMN settlement_mode VARCHAR(8 CHAR);
ALTER TABLE sim_trade_deal ADD COLUMN clear_type VARCHAR(8 CHAR);
ALTER TABLE sim_trade_deal ADD COLUMN second_pay_interest NUMERIC(20, 2);

-- ============================================================
-- Source: V63__mem_compliance_hardening.sql
-- ============================================================
-- V63: 业务主体分册（MEM）合规加固
-- 1. 结算账户唯一键按业务办理渠道隔离，支持同账号跨渠道报备（如金融机构渠道 + 供应链平台渠道）
-- 2. 清理历史种子渠道中不符合 MEM.001 条件约束的遗留字段并规范渠道类型/清算模式代码
-- 3. 修正预置交易员用户类别为机构操作员 UT04（符合概述分册 3.1 代码表）

ALTER TABLE sim_enterprise_settlement_account
    DROP CONSTRAINT uk_sim_enterprise_settlement_account;

ALTER TABLE sim_enterprise_settlement_account
    ADD CONSTRAINT uk_sim_enterprise_settlement_account
        UNIQUE (business_channel_code, account_no, open_bank_id);

UPDATE sim_business_channel
SET channel_type = 'MT01'
WHERE channel_type = 'BANK';

UPDATE sim_business_channel
SET channel_type = 'MT02'
WHERE channel_type = 'NON_BANK';

UPDATE sim_business_channel
SET clearing_mode = 'CLE001'
WHERE clearing_mode = 'CM01';

UPDATE sim_business_channel
SET soc_code = NULL
WHERE channel_type IN ('MT01', 'MT02', 'MT03', 'MT04', 'EXCHANGE')
  AND soc_code IS NOT NULL;

UPDATE sim_business_channel
SET clearing_mode = NULL,
    clearing_bank_code = NULL,
    settlement_confirmation = NULL
WHERE channel_type IN ('MT05', 'MT06')
  AND (clearing_mode IS NOT NULL
       OR clearing_bank_code IS NOT NULL
       OR settlement_confirmation IS NOT NULL);

UPDATE sim_business_channel
SET settlement_confirmation = NULL
WHERE settlement_confirmation IS NOT NULL
  AND (clearing_mode IS NULL OR clearing_mode <> 'CLE002');

UPDATE sim_branch_trader
SET user_type = 'UT04'
WHERE user_type = 'UT01';

-- ============================================================
-- Source: V64__downlink_smart_routing.sql
-- ============================================================
-- V64: 同渠道多开发者下行染色与智能分流路由（工作站名片 + 血缘自动染色 + 报文/业务类型分流 + 票据包认领）
-- 跨 PostgreSQL 16 / DM8 / GaussDB / H2 可移植增量脚本。

INSERT INTO sim_sequence (sequence_name, sequence_value)
VALUES ('DEV_WORKSTATION_ID', 0);

INSERT INTO sim_sequence (sequence_name, sequence_value)
VALUES ('DOWNLINK_ROUTE_RULE_ID', 0);

INSERT INTO sim_sequence (sequence_name, sequence_value)
VALUES ('DOWNLINK_LINEAGE_ID', 0);

CREATE TABLE sim_dev_workstation (
    id BIGINT NOT NULL PRIMARY KEY,
    dev_name VARCHAR(64 CHAR) NOT NULL,
    workstation_ip VARCHAR(64 CHAR),
    channel_code VARCHAR(16 CHAR) NOT NULL,
    callback_url VARCHAR(500 CHAR) NOT NULL,
    lineage_enabled INTEGER NOT NULL DEFAULT 1,
    enabled INTEGER NOT NULL DEFAULT 1,
    remark VARCHAR(200 CHAR),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_dev_workstation_ip
    ON sim_dev_workstation (workstation_ip);

CREATE TABLE sim_downlink_route_rule (
    id BIGINT NOT NULL PRIMARY KEY,
    rule_type VARCHAR(24 CHAR) NOT NULL,
    rule_name VARCHAR(100 CHAR) NOT NULL,
    channel_code VARCHAR(16 CHAR) NOT NULL,
    package_no VARCHAR(40 CHAR),
    message_code_pattern VARCHAR(120 CHAR),
    business_type VARCHAR(64 CHAR),
    workstation_id BIGINT,
    override_endpoint_url VARCHAR(500 CHAR),
    priority INTEGER NOT NULL DEFAULT 100,
    enabled INTEGER NOT NULL DEFAULT 1,
    remark VARCHAR(200 CHAR),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_dl_route_type_prio
    ON sim_downlink_route_rule (rule_type, enabled, priority);

CREATE INDEX idx_sim_dl_route_package
    ON sim_downlink_route_rule (package_no);

CREATE TABLE sim_downlink_lineage (
    id BIGINT NOT NULL PRIMARY KEY,
    business_case_id BIGINT,
    root_message_instance_id BIGINT,
    workstation_id BIGINT NOT NULL,
    source_ip VARCHAR(64 CHAR) NOT NULL,
    source_channel_code VARCHAR(16 CHAR),
    source_message_code VARCHAR(32 CHAR),
    business_package_no VARCHAR(40 CHAR),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_dl_lineage_case
    ON sim_downlink_lineage (business_case_id);

CREATE INDEX idx_sim_dl_lineage_root
    ON sim_downlink_lineage (root_message_instance_id);

ALTER TABLE sim_outbox ADD COLUMN route_match_type VARCHAR(32 CHAR);
ALTER TABLE sim_outbox ADD COLUMN route_match_label VARCHAR(200 CHAR);
ALTER TABLE sim_outbox ADD COLUMN route_override_url VARCHAR(500 CHAR);

-- ============================================================
-- Source: V65__delivery_attempt_route_snapshot.sql
-- ============================================================
-- V65: 单次下行投递尝试记录当次实际目标地址与四级路由命中快照
-- 跨 PostgreSQL 16 / DM8 / GaussDB / H2 可移植增量脚本。

ALTER TABLE sim_delivery_attempt ADD COLUMN endpoint_url VARCHAR(500 CHAR);
ALTER TABLE sim_delivery_attempt ADD COLUMN route_match_type VARCHAR(32 CHAR);
ALTER TABLE sim_delivery_attempt ADD COLUMN route_match_label VARCHAR(200 CHAR);

-- ============================================================
-- Source: V66__scenario_chaos_ai_platform.sql
-- ============================================================
-- V66: 场景造票工厂 + 单票时空机 + 混沌工程故障注入台 + AI 工具调用审计
-- 跨 PostgreSQL 16 / DM8 / GaussDB / H2 可移植增量脚本。

INSERT INTO sim_sequence (sequence_name, sequence_value)
VALUES ('SCENARIO_RUN_ID', 0);

INSERT INTO sim_sequence (sequence_name, sequence_value)
VALUES ('SCENARIO_STEP_ID', 0);

INSERT INTO sim_sequence (sequence_name, sequence_value)
VALUES ('CHAOS_RULE_ID', 0);

INSERT INTO sim_sequence (sequence_name, sequence_value)
VALUES ('CHAOS_EVENT_ID', 0);

INSERT INTO sim_sequence (sequence_name, sequence_value)
VALUES ('AI_TOOL_AUDIT_ID', 0);

CREATE TABLE sim_scenario_run (
    id BIGINT NOT NULL PRIMARY KEY,
    preset_code VARCHAR(64 CHAR) NOT NULL,
    run_name VARCHAR(120 CHAR) NOT NULL,
    run_status VARCHAR(32 CHAR) NOT NULL,
    external_policy VARCHAR(32 CHAR) NOT NULL,
    external_sync_mode VARCHAR(32 CHAR) NOT NULL,
    target_channel_code VARCHAR(16 CHAR),
    claim_workstation_id BIGINT,
    package_no VARCHAR(40 CHAR),
    root_bill_id BIGINT,
    request_json CLOB,
    summary_json CLOB,
    error_message VARCHAR(500 CHAR),
    trigger_source VARCHAR(32 CHAR) NOT NULL DEFAULT 'WEB_UI',
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_scenario_run_status
    ON sim_scenario_run (run_status, created_at);

CREATE INDEX idx_sim_scenario_run_pkg
    ON sim_scenario_run (package_no);

CREATE TABLE sim_scenario_step (
    id BIGINT NOT NULL PRIMARY KEY,
    run_id BIGINT NOT NULL,
    step_order INTEGER NOT NULL,
    step_code VARCHAR(48 CHAR) NOT NULL,
    step_name VARCHAR(100 CHAR) NOT NULL,
    step_status VARCHAR(32 CHAR) NOT NULL,
    proxy_signed INTEGER NOT NULL DEFAULT 0,
    target_bill_id BIGINT,
    subrange_text VARCHAR(64 CHAR),
    message_instance_id BIGINT,
    business_case_id BIGINT,
    detail_message VARCHAR(500 CHAR),
    elapsed_ms BIGINT DEFAULT 0,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_scenario_step_run
    ON sim_scenario_step (run_id, step_order);

CREATE INDEX idx_sim_scenario_step_case
    ON sim_scenario_step (business_case_id);

CREATE TABLE sim_chaos_rule (
    id BIGINT NOT NULL PRIMARY KEY,
    rule_name VARCHAR(120 CHAR) NOT NULL,
    direction VARCHAR(16 CHAR) NOT NULL,
    fault_type VARCHAR(32 CHAR) NOT NULL,
    rule_status VARCHAR(24 CHAR) NOT NULL,
    target_channel_code VARCHAR(16 CHAR),
    target_workstation_id BIGINT,
    target_package_no VARCHAR(40 CHAR),
    message_code_pattern VARCHAR(120 CHAR),
    config_json CLOB,
    ttl_seconds INTEGER NOT NULL DEFAULT 300,
    max_hits INTEGER NOT NULL DEFAULT 20,
    hit_count INTEGER NOT NULL DEFAULT 0,
    expires_at TIMESTAMP NOT NULL,
    trigger_source VARCHAR(32 CHAR) NOT NULL DEFAULT 'WEB_UI',
    remark VARCHAR(300 CHAR),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_chaos_rule_active
    ON sim_chaos_rule (rule_status, direction, expires_at);

CREATE INDEX idx_sim_chaos_rule_channel
    ON sim_chaos_rule (target_channel_code, rule_status);

CREATE TABLE sim_chaos_event (
    id BIGINT NOT NULL PRIMARY KEY,
    rule_id BIGINT NOT NULL,
    rule_name VARCHAR(120 CHAR) NOT NULL,
    direction VARCHAR(16 CHAR) NOT NULL,
    fault_type VARCHAR(32 CHAR) NOT NULL,
    channel_code VARCHAR(16 CHAR),
    workstation_id BIGINT,
    package_no VARCHAR(40 CHAR),
    message_code VARCHAR(32 CHAR),
    message_instance_id BIGINT,
    outbox_task_id BIGINT,
    action_summary VARCHAR(500 CHAR),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_chaos_event_rule
    ON sim_chaos_event (rule_id, created_at);

CREATE INDEX idx_sim_chaos_event_msg
    ON sim_chaos_event (message_instance_id);

CREATE INDEX idx_sim_chaos_event_pkg
    ON sim_chaos_event (package_no);

CREATE TABLE sim_ai_tool_audit (
    id BIGINT NOT NULL PRIMARY KEY,
    channel_type VARCHAR(24 CHAR) NOT NULL,
    tool_name VARCHAR(64 CHAR) NOT NULL,
    client_ip VARCHAR(64 CHAR),
    arguments_json CLOB,
    result_status VARCHAR(24 CHAR) NOT NULL,
    result_summary VARCHAR(500 CHAR),
    elapsed_ms BIGINT DEFAULT 0,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_ai_audit_time
    ON sim_ai_tool_audit (created_at);

CREATE INDEX idx_sim_ai_audit_tool
    ON sim_ai_tool_audit (tool_name, result_status);

-- ============================================================
-- Source: V67__internal_pboc_rediscount_channel.sql
-- ============================================================
-- 新增再贴现业务专用内部模拟人民银行渠道（渠道 900001，机构参与者 900000001，机构类别 101=中国人民银行）。
-- 业务约束：该渠道 internal_flag = 1（不产生外部 HTTP 下行），且仅限办理再贴现相关业务（CES.020~027），
-- 不参与普通票据业务发起与转贴现/回购交易。所有记录均带 NOT EXISTS 保护，可安全重复执行。

INSERT INTO sim_business_channel (
    channel_code, channel_type, channel_name, channel_status,
    soc_code, clearing_bank_code, clearing_mode, effective_from, internal_flag
)
SELECT
    '900001', 'MT01', '中国人民银行再贴现专用内部渠道', 'ST01',
    '11100000000014311M', '001100000001', 'CLE001', DATE '2026-01-01', 1
WHERE NOT EXISTS (
    SELECT 1 FROM sim_business_channel WHERE channel_code = '900001'
);

UPDATE sim_business_channel
SET internal_flag = 1,
    updated_at = CURRENT_TIMESTAMP
WHERE channel_code = '900001'
  AND internal_flag <> 1;

INSERT INTO sim_branch_participant (
    business_channel_code, participant_code, participant_business_code,
    branch_type, branch_class, full_name_zh, full_name_en,
    short_name_zh, short_name_en, soc_code, province_code, corporate_class,
    product_begin_date, product_end_date, branch_status,
    transaction_account_status, custody_account_status,
    legal_representative, address, contact_name, contact_phone,
    fax, post_code, system_bank_code, note
)
SELECT
    '900001', '900000001', '900001000000000000001',
    '2', '101',
    '中国人民银行再贴现中心',
    'People''s Bank of China Rediscount Center',
    '中国人民银行', 'PBOC',
    '11100000000014311M', '11', 'CC00',
    DATE '2026-01-01', DATE '2099-12-31',
    'ST01', 'ST01', 'ST01',
    '人民银行', '北京市西城区成方街32号', '再贴现审核员',
    '010-66194114', '010-66194114', '100800', '001100000001',
    '再贴现业务专用内部模拟人民银行渠道（仅限办理再贴现业务）'
WHERE NOT EXISTS (
    SELECT 1
    FROM sim_branch_participant
    WHERE business_channel_code = '900001'
      AND participant_code = '900000001'
);

INSERT INTO sim_branch_trader (
    business_channel_code, participant_code, user_id, user_type,
    user_role, user_name, user_status, product_id, address,
    telephone, mobile_public_flag, mobile, email
)
SELECT
    '900001', '900000001', 'PBOC01', 'UT04', 'UR01',
    '人民银行再贴现审核员', 'US01', 'TP900001', '北京',
    '010-66194114', '0', '13800090001',
    'pboc01@pboc-rediscount.internal'
WHERE NOT EXISTS (
    SELECT 1
    FROM sim_branch_trader
    WHERE business_channel_code = '900001'
      AND participant_code = '900000001'
      AND user_id = 'PBOC01'
);

-- ============================================================
-- Source: V68__load_test_and_downlink_burst.sql
-- ============================================================
-- V68: 批量压测造票与下行洪峰发射器（批次台账与投递样本明细）
-- 跨 PostgreSQL 16 / DM8 / GaussDB / H2 可移植增量脚本。

INSERT INTO sim_sequence (sequence_name, sequence_value)
SELECT 'LOAD_TEST_RUN_ID', 0
WHERE NOT EXISTS (
    SELECT 1 FROM sim_sequence WHERE sequence_name = 'LOAD_TEST_RUN_ID'
);

INSERT INTO sim_sequence (sequence_name, sequence_value)
SELECT 'LOAD_TEST_ITEM_ID', 0
WHERE NOT EXISTS (
    SELECT 1 FROM sim_sequence WHERE sequence_name = 'LOAD_TEST_ITEM_ID'
);

CREATE TABLE sim_load_test_run (
    id BIGINT NOT NULL PRIMARY KEY,
    run_name VARCHAR(120 CHAR) NOT NULL,
    mode VARCHAR(32 CHAR) NOT NULL,
    template_code VARCHAR(64 CHAR) NOT NULL,
    fire_mode VARCHAR(32 CHAR) NOT NULL,
    run_status VARCHAR(32 CHAR) NOT NULL,
    target_channel_code VARCHAR(16 CHAR),
    target_participant_code VARCHAR(32 CHAR),
    target_url VARCHAR(500 CHAR),
    target_count INTEGER NOT NULL,
    target_tps INTEGER NOT NULL DEFAULT 100,
    concurrency INTEGER NOT NULL DEFAULT 16,
    prepared_bills INTEGER NOT NULL DEFAULT 0,
    prepared_messages INTEGER NOT NULL DEFAULT 0,
    sent_count INTEGER NOT NULL DEFAULT 0,
    success_count INTEGER NOT NULL DEFAULT 0,
    failed_count INTEGER NOT NULL DEFAULT 0,
    actual_tps DECIMAL(12, 2) DEFAULT 0,
    avg_latency_ms BIGINT DEFAULT 0,
    p95_latency_ms BIGINT DEFAULT 0,
    p99_latency_ms BIGINT DEFAULT 0,
    max_latency_ms BIGINT DEFAULT 0,
    request_json CLOB,
    metrics_json CLOB,
    error_message VARCHAR(500 CHAR),
    prepare_started_at TIMESTAMP,
    prepare_finished_at TIMESTAMP,
    fire_started_at TIMESTAMP,
    fire_finished_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_load_test_run_status
    ON sim_load_test_run (run_status, created_at);

CREATE INDEX idx_sim_load_test_run_mode
    ON sim_load_test_run (mode, created_at);

CREATE TABLE sim_load_test_item (
    id BIGINT NOT NULL PRIMARY KEY,
    run_id BIGINT NOT NULL,
    seq_no INTEGER NOT NULL,
    item_kind VARCHAR(24 CHAR) NOT NULL,
    message_code VARCHAR(32 CHAR) NOT NULL,
    message_id VARCHAR(64 CHAR),
    package_no VARCHAR(40 CHAR),
    bill_id BIGINT,
    message_instance_id BIGINT,
    outbox_id BIGINT,
    target_channel_code VARCHAR(16 CHAR),
    endpoint_url VARCHAR(500 CHAR),
    item_status VARCHAR(24 CHAR) NOT NULL,
    http_status INTEGER,
    latency_ms BIGINT,
    error_code VARCHAR(64 CHAR),
    error_message VARCHAR(500 CHAR),
    response_summary VARCHAR(500 CHAR),
    sent_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_load_test_item_run
    ON sim_load_test_item (run_id, seq_no);

CREATE INDEX idx_sim_load_test_item_status
    ON sim_load_test_item (run_id, item_status, seq_no);

CREATE INDEX idx_sim_load_test_item_outbox
    ON sim_load_test_item (outbox_id);

-- ============================================================
-- Source: V69__business_initiation_performance_indexes.sql
-- ============================================================
-- V69: 票据业务发起页面高频聚合、账户筛选与分页选票复合索引（PostgreSQL / GaussDB / DM8 / H2 通用 B-Tree）。
-- 1. sim_bill：补齐机构持票代码、企业持票+状态+流通+主键、机构承兑代码及业务发起聚合所需索引。
-- 2. sim_pledge：补齐以 application_status 为前导列的活跃质押索引，加速解质押聚合与分页。
-- 3. sim_recourse：补齐以 recourse_status 为前导列的在途追索索引，加速追索清偿聚合与分页。

CREATE INDEX idx_sim_bill_holder_code
    ON sim_bill (current_holder_channel_code, current_holder_participant_code, id);

CREATE INDEX idx_sim_bill_holder_id_st
    ON sim_bill (current_holder_channel_code, current_holder_participant_identifier, bill_status, circulation_flag, id);

CREATE INDEX idx_sim_bill_acceptor_code
    ON sim_bill (acceptor_channel_code, acceptor_participant_code, id);

CREATE INDEX idx_sim_bill_init_agg
    ON sim_bill (media_code, bill_status, circulation_flag, frozen_flag, stop_payment_flag);

CREATE INDEX idx_sim_pledge_status_pledgee
    ON sim_pledge (application_status, pledgee_channel_code, pledgee_participant_identifier, id);

CREATE INDEX idx_sim_recourse_status_id
    ON sim_recourse (recourse_status, id);

-- ============================================================
-- Source: V70__message_query_performance_architecture.sql
-- ============================================================
-- V70: 报文查询百万级性能架构（Phase 1 + Phase 2，PostgreSQL / GaussDB / DM8 / H2 通用）。
-- 1. sim_message 物化检索与展示快照列：
--    - event_time：统一时间列，替代 COALESCE(received_at, created_at) 激活时间索引；
--    - sender_channel_code / receiver_channel_code：直接落库 6 位业务渠道号，消除渠道筛选双 EXISTS 与跨表名称子查询；
--    - original_message_code / bill_type：写时冗余原报文号与票据种类，消除自关联与回表 sim_bill；
--    - subrange_start_no / subrange_end_no：数值化子票起止区间，消除 SUBSTRING/POSITION/CAST；
--    - business_result_status / business_subtype：写时提取 XML 业务结果与子类型，彻底禁止列表查询回表 sim_message_payload.raw_xml；
--    - is_broadcast：固化全市场广播标记；
--    - delivery_status / delivery_mode / delivery_endpoint_url / delivery_route_match_type / delivery_route_match_label / delivery_target_count：
--      写时及 Outbox 状态流转时同步投递摘要，彻底消灭 messageSelect 中 10+ 个 sim_outbox 关联子查询；
--    - package_no_rev / message_id_rev / original_message_id_rev：反转尾号列，支持三库通用 B-Tree 尾号秒查。
-- 2. sim_message_stats：16 槽分桶汇总计数表，消除 /api/dashboard 与 /api/system/sidebar-summary 全表 COUNT(*)。
-- 3. 补齐高频筛选与 Keyset 游标分页所需的复合 B-Tree 索引。

ALTER TABLE sim_message ADD COLUMN event_time TIMESTAMP(6);
ALTER TABLE sim_message ADD COLUMN sender_channel_code VARCHAR(6 CHAR);
ALTER TABLE sim_message ADD COLUMN receiver_channel_code VARCHAR(6 CHAR);
ALTER TABLE sim_message ADD COLUMN original_message_code VARCHAR(20 CHAR);
ALTER TABLE sim_message ADD COLUMN bill_type VARCHAR(8 CHAR);
ALTER TABLE sim_message ADD COLUMN subrange_start_no BIGINT;
ALTER TABLE sim_message ADD COLUMN subrange_end_no BIGINT;
ALTER TABLE sim_message ADD COLUMN business_result_status VARCHAR(16 CHAR);
ALTER TABLE sim_message ADD COLUMN business_subtype VARCHAR(16 CHAR);
ALTER TABLE sim_message ADD COLUMN is_broadcast SMALLINT NOT NULL DEFAULT 0;
ALTER TABLE sim_message ADD COLUMN delivery_status VARCHAR(16 CHAR);
ALTER TABLE sim_message ADD COLUMN delivery_mode VARCHAR(20 CHAR);
ALTER TABLE sim_message ADD COLUMN delivery_endpoint_url VARCHAR(500 CHAR);
ALTER TABLE sim_message ADD COLUMN delivery_route_match_type VARCHAR(32 CHAR);
ALTER TABLE sim_message ADD COLUMN delivery_route_match_label VARCHAR(200 CHAR);
ALTER TABLE sim_message ADD COLUMN delivery_target_count INTEGER NOT NULL DEFAULT 0;
ALTER TABLE sim_message ADD COLUMN package_no_rev VARCHAR(30 CHAR);
ALTER TABLE sim_message ADD COLUMN message_id_rev VARCHAR(35 CHAR);
ALTER TABLE sim_message ADD COLUMN original_message_id_rev VARCHAR(35 CHAR);

UPDATE sim_message
SET event_time = COALESCE(received_at, created_at)
WHERE event_time IS NULL;

UPDATE sim_message
SET is_broadcast = 1
WHERE direction = 'D'
  AND (
      receiver_participant_code IN ('999999', '999999999')
      OR logical_direction = 'EX_TO_ALL'
  );

UPDATE sim_message
SET subrange_start_no = CAST(SUBSTR(business_subrange, 1, POSITION(',' IN business_subrange) - 1) AS BIGINT),
    subrange_end_no = CAST(SUBSTR(business_subrange, POSITION(',' IN business_subrange) + 1) AS BIGINT)
WHERE business_subrange LIKE '%,%'
  AND subrange_start_no IS NULL;

CREATE TABLE sim_message_stats (
    stat_key VARCHAR(32 CHAR) NOT NULL,
    bucket_id INTEGER NOT NULL,
    stat_count BIGINT NOT NULL DEFAULT 0,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (stat_key, bucket_id)
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_msg_event_time_id
    ON sim_message (event_time, id);

CREATE INDEX idx_sim_msg_code_time_id
    ON sim_message (message_code, event_time, id);

CREATE INDEX idx_sim_msg_orig_code_id
    ON sim_message (original_message_code, id);

CREATE INDEX idx_sim_msg_pkg_range_id
    ON sim_message (business_package_no, subrange_start_no, subrange_end_no, id);

CREATE INDEX idx_sim_msg_sender_ch_id
    ON sim_message (sender_channel_code, id);

CREATE INDEX idx_sim_msg_receiver_ch_id
    ON sim_message (receiver_channel_code, id);

CREATE INDEX idx_sim_msg_proc_st_id
    ON sim_message (processing_status, id);

CREATE INDEX idx_sim_msg_deliv_st_id
    ON sim_message (delivery_status, id);

CREATE INDEX idx_sim_msg_route_type_id
    ON sim_message (delivery_route_match_type, id);

CREATE INDEX idx_sim_msg_dir_bc_id
    ON sim_message (direction, is_broadcast, id);

CREATE INDEX idx_sim_msg_bill_type_id
    ON sim_message (bill_type, id);

CREATE INDEX idx_sim_msg_orig_id_id
    ON sim_message (original_message_id, id);

CREATE INDEX idx_sim_msg_pkg_rev_id
    ON sim_message (package_no_rev, id);

CREATE INDEX idx_sim_msg_msgid_rev_id
    ON sim_message (message_id_rev, id);

CREATE INDEX idx_sim_msg_origid_rev_id
    ON sim_message (original_message_id_rev, id);

CREATE INDEX idx_sim_msg_corr_code_dir
    ON sim_message (correlation_id, message_code, direction, id);

CREATE INDEX idx_sim_bill_pkg_type
    ON sim_bill (package_no, bill_type);

-- ============================================================
-- Source: V71__bill_query_performance_architecture.sql
-- ============================================================
-- V71: 票据查询百万级性能架构（PostgreSQL / GaussDB / DM8 / H2 通用）。
-- 1. sim_bill 物化检索与回头票展示快照列：
--    - package_no_rev：反转票据包号列，支持三库通用 B-Tree 尾号秒查；
--    - back_endorsed_flag / currently_back_endorsed_flag / back_endorse_type / back_endorse_label
--      / back_endorse_count / back_endorse_loop_summary / back_endorse_legal_notice：
--      写时物化回头票全血缘诊断结果，彻底消灭 summarizeBills 双嵌套 EXISTS 与列表查询 N+1；
-- 2. sim_bill_stats：16 槽分桶汇总计数表，毫秒级提供票据总数、快捷状态/限制芯片计数及全量状态分布；
-- 3. 补齐全部筛选条件 + 主排序键 (created_at, id) 协同复合 B-Tree 索引，支撑 Keyset 游标分页与秒级检索。

ALTER TABLE sim_bill ADD COLUMN package_no_rev VARCHAR(30 CHAR);
ALTER TABLE sim_bill ADD COLUMN back_endorsed_flag SMALLINT NOT NULL DEFAULT 0;
ALTER TABLE sim_bill ADD COLUMN currently_back_endorsed_flag SMALLINT NOT NULL DEFAULT 0;
ALTER TABLE sim_bill ADD COLUMN back_endorse_type VARCHAR(32 CHAR);
ALTER TABLE sim_bill ADD COLUMN back_endorse_label VARCHAR(120 CHAR);
ALTER TABLE sim_bill ADD COLUMN back_endorse_count INTEGER NOT NULL DEFAULT 0;
ALTER TABLE sim_bill ADD COLUMN back_endorse_loop_summary VARCHAR(400 CHAR);
ALTER TABLE sim_bill ADD COLUMN back_endorse_legal_notice VARCHAR(500 CHAR);

CREATE TABLE sim_bill_stats (
    stat_key VARCHAR(64 CHAR) NOT NULL,
    bucket_id INTEGER NOT NULL,
    stat_count BIGINT NOT NULL DEFAULT 0,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (stat_key, bucket_id)
) STORAGE(USING LONG ROW);

CREATE INDEX idx_sim_bill_pkg_cr
    ON sim_bill (package_no, created_at, id);

CREATE INDEX idx_sim_bill_pkg_rev_cr
    ON sim_bill (package_no_rev, created_at, id);

CREATE INDEX idx_sim_bill_type_cr
    ON sim_bill (bill_type, created_at, id);

CREATE INDEX idx_sim_bill_status_cr
    ON sim_bill (bill_status, created_at, id);

CREATE INDEX idx_sim_bill_circ_cr
    ON sim_bill (circulation_flag, created_at, id);

CREATE INDEX idx_sim_bill_due_cr
    ON sim_bill (due_date, created_at, id);

CREATE INDEX idx_sim_bill_frozen_cr
    ON sim_bill (frozen_flag, created_at, id);

CREATE INDEX idx_sim_bill_stop_cr
    ON sim_bill (stop_payment_flag, created_at, id);

CREATE INDEX idx_sim_bill_overdue_cr
    ON sim_bill (overdue_flag, created_at, id);

CREATE INDEX idx_sim_bill_settled_cr
    ON sim_bill (settled_flag, created_at, id);

CREATE INDEX idx_sim_bill_back_end_cr
    ON sim_bill (back_endorsed_flag, created_at, id);

CREATE INDEX idx_sim_bill_transf_cr
    ON sim_bill (transferability_mark, created_at, id);

CREATE INDEX idx_sim_bill_split_cr
    ON sim_bill (split_flag, created_at, id);

CREATE INDEX idx_sim_bill_risk_cr
    ON sim_bill (risk_status, created_at, id);

CREATE INDEX idx_sim_bill_drawer_cr
    ON sim_bill (drawer_channel_code, drawer_participant_identifier, created_at, id);

CREATE INDEX idx_sim_bill_acceptor_cr
    ON sim_bill (acceptor_channel_code, acceptor_participant_identifier, created_at, id);

CREATE INDEX idx_sim_bill_holder_cr
    ON sim_bill (current_holder_channel_code, current_holder_participant_identifier, created_at, id);

CREATE INDEX idx_sim_bill_holder_code_cr
    ON sim_bill (current_holder_channel_code, current_holder_participant_code, created_at, id);

-- ============================================================
-- Source: V72__global_performance_indexes.sql
-- ============================================================
-- V72: 全站百万级性能索引基座（Wave 1，PostgreSQL / GaussDB / DM8 / H2 通用 B-Tree，索引名均 <= 30 字符）。
-- 覆盖跨页共享链路追踪/流转图谱、全局侧栏统计、下行队列、异常失败、转贴现/再贴现、日终批处理、对账文件、混沌、压测、场景工厂与 AI 审计。

-- 1. 报文与泳道追踪 / 安全 PKM / 公共控制
CREATE INDEX idx_sim_msg_root_id
    ON sim_message (root_message_id, id);

CREATE INDEX idx_sim_msg_code_orig_id
    ON sim_message (message_code, original_message_id, id);

CREATE INDEX idx_sim_msg_code_dir_tm_id
    ON sim_message (message_code, direction, event_time, id);

-- 2. 协议失败与异常追踪
CREATE INDEX idx_sim_pf_corr_id
    ON sim_protocol_failure (correlation_id, id);

CREATE INDEX idx_sim_pf_stage_id
    ON sim_protocol_failure (failure_stage, id);

CREATE INDEX idx_sim_pf_res_id
    ON sim_protocol_failure (resolution_status, id);

-- 3. 下行队列与智能分流血缘
CREATE INDEX idx_sim_outbox_st_id
    ON sim_outbox (send_status, id);

CREATE INDEX idx_sim_outbox_tgt_id
    ON sim_outbox (target_participant_code, id);

CREATE INDEX idx_sim_outbox_type_id
    ON sim_outbox (task_type, id);

CREATE INDEX idx_sim_dl_lin_ws_id
    ON sim_downlink_lineage (workstation_id, id);

-- 4. 票据选票 / 日终到期 / 流转图谱 & 追索地图
CREATE INDEX idx_sim_bill_st_circ_cr
    ON sim_bill (bill_status, circulation_flag, created_at, id);

CREATE INDEX idx_sim_bill_set_due_st
    ON sim_bill (settled_flag, due_date, bill_status, circulation_flag);

CREATE INDEX idx_sim_guar_pkg_id
    ON sim_guarantee (package_no, id);

CREATE INDEX idx_sim_pay_pkg_id
    ON sim_payment (package_no, id);

CREATE INDEX idx_sim_pay_st_date_id
    ON sim_payment (payment_status, settlement_date, id);

CREATE INDEX idx_sim_clr_pkg_id
    ON sim_clearing_request (package_no, id);

CREATE INDEX idx_sim_clr_ntc_req_id
    ON sim_clearing_notice (clearing_request_id, id);

CREATE INDEX idx_sim_rec_pkg_id
    ON sim_recourse (package_no, id);

CREATE INDEX idx_sim_tbill_pkg_id
    ON sim_trade_bill (package_no, id);

-- 5. 转贴现 / 再贴现 / 贴现回购 / 撤回作废 / 业务案例
CREATE INDEX idx_sim_red_br_st_dt
    ON sim_rediscount_apply (rq_branch, apply_status, first_settlement_date);

CREATE INDEX idx_sim_red_cred_upd
    ON sim_rediscount_credit (updated_at, id);

CREATE INDEX idx_sim_red_rel_upd
    ON sim_rediscount_relation (updated_at, id);

CREATE INDEX idx_sim_disc_cat_st_due
    ON sim_discount (business_category, business_status, redemption_due_date, id);

CREATE INDEX idx_sim_tinq_st_id
    ON sim_trade_inquiry (inquiry_status, id);

CREATE INDEX idx_sim_tanon_deal_id
    ON sim_trade_anonymous_quote (deal_id, id);

CREATE INDEX idx_sim_cancel_st_id
    ON sim_cancellation (status, id);

CREATE INDEX idx_sim_cancel_tp_id
    ON sim_cancellation (cancel_type, id);

CREATE INDEX idx_sim_bcase_st_tp_id
    ON sim_business_case (business_status, business_type, id);

-- 6. 混沌 / 对账文件 / 压测 / 场景工厂 / 主体 / AI 审计
CREATE INDEX idx_sim_chaos_ev_ob_id
    ON sim_chaos_event (outbox_task_id, id);

CREATE INDEX idx_sim_chaos_ev_cr_id
    ON sim_chaos_event (created_at, id);

CREATE INDEX idx_sim_f_art_name_id
    ON sim_file_artifact (file_name, id);

CREATE INDEX idx_sim_recon_ext_id
    ON sim_reconciliation_run (external_file_id, id);

CREATE INDEX idx_sim_lt_run_cr_id
    ON sim_load_test_run (created_at, id);

CREATE INDEX idx_sim_sc_run_pre_id
    ON sim_scenario_run (preset_code, id);

CREATE INDEX idx_sim_ent_subj_id
    ON sim_enterprise_customer (subject_identifier);

CREATE INDEX idx_sim_cq_res_req_id
    ON sim_credit_query_result (request_id, id);

CREATE INDEX idx_sim_ai_aud_st_cr
    ON sim_ai_tool_audit (result_status, created_at, id);

-- ============================================================
-- Source: V73__write_performance_index_pruning.sql
-- ============================================================
-- V73: 写入性能优化——裁剪高频写表（sim_bill / sim_message / sim_outbox）的冗余前缀索引与超低区分度标志列索引。
-- 仅删除已被更宽复合索引左前缀完全覆盖、或区分度极低（2~3 值）且未命中关键查询路径的索引；
-- 全量保留 Keyset 游标分页、尾号反转检索、渠道双路 UNION、稀有快捷芯片（冻结/止付/回头票）、参与方与日终批处理索引。
-- PostgreSQL / GaussDB / H2 均原生支持 DROP INDEX IF EXISTS；存量达梦 DM8 实例由 GlobalPerformanceIndexInitializer 启动期幂等清理。

-- 1. sim_bill：35 -> 21 个二级索引（减少 40% B-Tree 写入/状态流转更新维护成本）
DROP INDEX idx_sim_bill_package;
DROP INDEX idx_sim_bill_pkg_type;
DROP INDEX idx_sim_bill_holder;
DROP INDEX idx_sim_bill_holder_code;
DROP INDEX idx_sim_bill_acceptor;
DROP INDEX idx_sim_bill_status_circ;
DROP INDEX idx_sim_bill_due_acceptor;
DROP INDEX idx_sim_bill_type_cr;
DROP INDEX idx_sim_bill_circ_cr;
DROP INDEX idx_sim_bill_overdue_cr;
DROP INDEX idx_sim_bill_settled_cr;
DROP INDEX idx_sim_bill_transf_cr;
DROP INDEX idx_sim_bill_split_cr;
DROP INDEX idx_sim_bill_risk_cr;

-- 2. sim_message：32 -> 21 个二级索引（减少 34% B-Tree 写入与状态更新维护成本）
DROP INDEX idx_sim_message_correlation;
DROP INDEX idx_sim_message_package;
DROP INDEX idx_sim_message_original_id;
DROP INDEX idx_sim_message_processing_status;
DROP INDEX idx_sim_message_code;
DROP INDEX idx_sim_message_created_at;
DROP INDEX idx_sim_message_received_at;
DROP INDEX idx_sim_message_dir_status;
DROP INDEX idx_sim_message_receiver_id;
DROP INDEX idx_sim_msg_bill_type_id;
DROP INDEX idx_sim_msg_route_type_id;

-- 3. sim_outbox：10 -> 7 个二级索引（减少 30% 下行队列写入与状态流转维护成本）
DROP INDEX idx_sim_outbox_status_scheduled;
DROP INDEX idx_sim_outbox_due;
DROP INDEX idx_sim_outbox_type_id;

