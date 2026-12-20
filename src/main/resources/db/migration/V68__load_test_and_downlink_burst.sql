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
    run_name VARCHAR(120) NOT NULL,
    mode VARCHAR(32) NOT NULL,
    template_code VARCHAR(64) NOT NULL,
    fire_mode VARCHAR(32) NOT NULL,
    run_status VARCHAR(32) NOT NULL,
    target_channel_code VARCHAR(16),
    target_participant_code VARCHAR(32),
    target_url VARCHAR(500),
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
    request_json TEXT,
    metrics_json TEXT,
    error_message VARCHAR(500),
    prepare_started_at TIMESTAMP,
    prepare_finished_at TIMESTAMP,
    fire_started_at TIMESTAMP,
    fire_finished_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_sim_load_test_run_status
    ON sim_load_test_run (run_status, created_at);

CREATE INDEX idx_sim_load_test_run_mode
    ON sim_load_test_run (mode, created_at);

CREATE TABLE sim_load_test_item (
    id BIGINT NOT NULL PRIMARY KEY,
    run_id BIGINT NOT NULL,
    seq_no INTEGER NOT NULL,
    item_kind VARCHAR(24) NOT NULL,
    message_code VARCHAR(32) NOT NULL,
    message_id VARCHAR(64),
    package_no VARCHAR(40),
    bill_id BIGINT,
    message_instance_id BIGINT,
    outbox_id BIGINT,
    target_channel_code VARCHAR(16),
    endpoint_url VARCHAR(500),
    item_status VARCHAR(24) NOT NULL,
    http_status INTEGER,
    latency_ms BIGINT,
    error_code VARCHAR(64),
    error_message VARCHAR(500),
    response_summary VARCHAR(500),
    sent_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_sim_load_test_item_run
    ON sim_load_test_item (run_id, seq_no);

CREATE INDEX idx_sim_load_test_item_status
    ON sim_load_test_item (run_id, item_status, seq_no);

CREATE INDEX idx_sim_load_test_item_outbox
    ON sim_load_test_item (outbox_id);
