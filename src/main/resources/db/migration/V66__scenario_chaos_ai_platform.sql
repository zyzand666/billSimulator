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
    preset_code VARCHAR(64) NOT NULL,
    run_name VARCHAR(120) NOT NULL,
    run_status VARCHAR(32) NOT NULL,
    external_policy VARCHAR(32) NOT NULL,
    external_sync_mode VARCHAR(32) NOT NULL,
    target_channel_code VARCHAR(16),
    claim_workstation_id BIGINT,
    package_no VARCHAR(40),
    root_bill_id BIGINT,
    request_json TEXT,
    summary_json TEXT,
    error_message VARCHAR(500),
    trigger_source VARCHAR(32) NOT NULL DEFAULT 'WEB_UI',
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_sim_scenario_run_status
    ON sim_scenario_run (run_status, created_at);

CREATE INDEX idx_sim_scenario_run_pkg
    ON sim_scenario_run (package_no);

CREATE TABLE sim_scenario_step (
    id BIGINT NOT NULL PRIMARY KEY,
    run_id BIGINT NOT NULL,
    step_order INTEGER NOT NULL,
    step_code VARCHAR(48) NOT NULL,
    step_name VARCHAR(100) NOT NULL,
    step_status VARCHAR(32) NOT NULL,
    proxy_signed INTEGER NOT NULL DEFAULT 0,
    target_bill_id BIGINT,
    subrange_text VARCHAR(64),
    message_instance_id BIGINT,
    business_case_id BIGINT,
    detail_message VARCHAR(500),
    elapsed_ms BIGINT DEFAULT 0,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_sim_scenario_step_run
    ON sim_scenario_step (run_id, step_order);

CREATE INDEX idx_sim_scenario_step_case
    ON sim_scenario_step (business_case_id);

CREATE TABLE sim_chaos_rule (
    id BIGINT NOT NULL PRIMARY KEY,
    rule_name VARCHAR(120) NOT NULL,
    direction VARCHAR(16) NOT NULL,
    fault_type VARCHAR(32) NOT NULL,
    rule_status VARCHAR(24) NOT NULL,
    target_channel_code VARCHAR(16),
    target_workstation_id BIGINT,
    target_package_no VARCHAR(40),
    message_code_pattern VARCHAR(120),
    config_json TEXT,
    ttl_seconds INTEGER NOT NULL DEFAULT 300,
    max_hits INTEGER NOT NULL DEFAULT 20,
    hit_count INTEGER NOT NULL DEFAULT 0,
    expires_at TIMESTAMP NOT NULL,
    trigger_source VARCHAR(32) NOT NULL DEFAULT 'WEB_UI',
    remark VARCHAR(300),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_sim_chaos_rule_active
    ON sim_chaos_rule (rule_status, direction, expires_at);

CREATE INDEX idx_sim_chaos_rule_channel
    ON sim_chaos_rule (target_channel_code, rule_status);

CREATE TABLE sim_chaos_event (
    id BIGINT NOT NULL PRIMARY KEY,
    rule_id BIGINT NOT NULL,
    rule_name VARCHAR(120) NOT NULL,
    direction VARCHAR(16) NOT NULL,
    fault_type VARCHAR(32) NOT NULL,
    channel_code VARCHAR(16),
    workstation_id BIGINT,
    package_no VARCHAR(40),
    message_code VARCHAR(32),
    message_instance_id BIGINT,
    outbox_task_id BIGINT,
    action_summary VARCHAR(500),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_sim_chaos_event_rule
    ON sim_chaos_event (rule_id, created_at);

CREATE INDEX idx_sim_chaos_event_msg
    ON sim_chaos_event (message_instance_id);

CREATE INDEX idx_sim_chaos_event_pkg
    ON sim_chaos_event (package_no);

CREATE TABLE sim_ai_tool_audit (
    id BIGINT NOT NULL PRIMARY KEY,
    channel_type VARCHAR(24) NOT NULL,
    tool_name VARCHAR(64) NOT NULL,
    client_ip VARCHAR(64),
    arguments_json TEXT,
    result_status VARCHAR(24) NOT NULL,
    result_summary VARCHAR(500),
    elapsed_ms BIGINT DEFAULT 0,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_sim_ai_audit_time
    ON sim_ai_tool_audit (created_at);

CREATE INDEX idx_sim_ai_audit_tool
    ON sim_ai_tool_audit (tool_name, result_status);
