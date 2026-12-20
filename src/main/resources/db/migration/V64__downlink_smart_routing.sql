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
    dev_name VARCHAR(64) NOT NULL,
    workstation_ip VARCHAR(64),
    channel_code VARCHAR(16) NOT NULL,
    callback_url VARCHAR(500) NOT NULL,
    lineage_enabled INTEGER NOT NULL DEFAULT 1,
    enabled INTEGER NOT NULL DEFAULT 1,
    remark VARCHAR(200),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_sim_dev_workstation_ip
    ON sim_dev_workstation (workstation_ip);

CREATE TABLE sim_downlink_route_rule (
    id BIGINT NOT NULL PRIMARY KEY,
    rule_type VARCHAR(24) NOT NULL,
    rule_name VARCHAR(100) NOT NULL,
    channel_code VARCHAR(16) NOT NULL,
    package_no VARCHAR(40),
    message_code_pattern VARCHAR(120),
    business_type VARCHAR(64),
    workstation_id BIGINT,
    override_endpoint_url VARCHAR(500),
    priority INTEGER NOT NULL DEFAULT 100,
    enabled INTEGER NOT NULL DEFAULT 1,
    remark VARCHAR(200),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_sim_dl_route_type_prio
    ON sim_downlink_route_rule (rule_type, enabled, priority);

CREATE INDEX idx_sim_dl_route_package
    ON sim_downlink_route_rule (package_no);

CREATE TABLE sim_downlink_lineage (
    id BIGINT NOT NULL PRIMARY KEY,
    business_case_id BIGINT,
    root_message_instance_id BIGINT,
    workstation_id BIGINT NOT NULL,
    source_ip VARCHAR(64) NOT NULL,
    source_channel_code VARCHAR(16),
    source_message_code VARCHAR(32),
    business_package_no VARCHAR(40),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_sim_dl_lineage_case
    ON sim_downlink_lineage (business_case_id);

CREATE INDEX idx_sim_dl_lineage_root
    ON sim_downlink_lineage (root_message_instance_id);

ALTER TABLE sim_outbox ADD COLUMN route_match_type VARCHAR(32);
ALTER TABLE sim_outbox ADD COLUMN route_match_label VARCHAR(200);
ALTER TABLE sim_outbox ADD COLUMN route_override_url VARCHAR(500);
