-- 公共控制分册 CCM.005.002 / CCM.006.002 的渠道登录/退出会话。
-- 会话按 6 位业务办理渠道维护一行，不按机构参与者重复建行；
-- 主键由应用通过 sim_sequence 分配，避免依赖 DM8 不支持的标准 IDENTITY 语法。

CREATE TABLE sim_channel_session (
    id BIGINT PRIMARY KEY,
    channel_code VARCHAR(6) NOT NULL,
    participant_code VARCHAR(9),
    session_status VARCHAR(16) NOT NULL,
    last_action VARCHAR(8),
    last_request_message_id VARCHAR(35),
    last_request_instance_id BIGINT,
    last_request_at TIMESTAMP(6),
    last_response_message_id VARCHAR(35),
    last_response_instance_id BIGINT,
    last_response_code VARCHAR(16),
    last_response_message VARCHAR(256),
    login_at TIMESTAMP(6),
    logout_at TIMESTAMP(6),
    forced_out_at TIMESTAMP(6),
    system_date DATE,
    system_status VARCHAR(8),
    version_no BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE UNIQUE INDEX uk_sim_channel_session_channel
    ON sim_channel_session (channel_code);

CREATE INDEX idx_sim_channel_session_status
    ON sim_channel_session (session_status, updated_at);

CREATE TABLE sim_channel_session_event (
    id BIGINT PRIMARY KEY,
    channel_code VARCHAR(6) NOT NULL,
    event_type VARCHAR(24) NOT NULL,
    action_type VARCHAR(4),
    request_instance_id BIGINT,
    response_instance_id BIGINT,
    request_message_id VARCHAR(35),
    response_message_id VARCHAR(35),
    system_date DATE,
    system_status VARCHAR(8),
    reason VARCHAR(256),
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_sim_channel_session_event_channel
    ON sim_channel_session_event (channel_code, created_at, id);
