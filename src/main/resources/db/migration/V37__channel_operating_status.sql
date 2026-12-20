-- 公共控制分册 CCM.014.002 的渠道运行状态注册表。
-- 状态取 MemSysStatus：FA00 故障、FA01 正常；一个渠道只保留一行当前状态，
-- 最近一次状态通知的报文实例和报文标识用于追溯。
-- 主键由应用通过 sim_sequence 分配，避免依赖 DM8 不支持的标准 IDENTITY 语法。

CREATE TABLE sim_channel_operating_status (
    id BIGINT PRIMARY KEY,
    channel_code VARCHAR(6) NOT NULL,
    mem_sys_status VARCHAR(4) NOT NULL,
    last_message_instance_id BIGINT,
    last_message_id VARCHAR(35),
    status_changed_at TIMESTAMP(6) NOT NULL,
    version_no BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE UNIQUE INDEX uk_sim_channel_operating_status_channel
    ON sim_channel_operating_status (channel_code);

CREATE INDEX idx_sim_channel_operating_status_code
    ON sim_channel_operating_status (mem_sys_status, updated_at);
