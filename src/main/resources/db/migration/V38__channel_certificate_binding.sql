-- 公共控制分册 CCM.013.002 数字证书绑定通知的渠道证书注册表。
-- 渠道上行 CC00 新增/更换证书时写入一行 ACTIVE，原 ACTIVE 行改为 REPLACED；
-- 渠道上行 CC02 撤销证书时把 ACTIVE 行改为 REVOKED，并保留绑定时的报文证据。
-- ACTIVE_CHANNEL_CODE 只对当前生效行写渠道代码，其它行为空；
-- 由唯一索引保证同一渠道最多一条当前生效证书，同时允许历史行有重复空值。
-- 主键由应用通过 sim_sequence 分配，避免依赖 DM8 不支持的标准 IDENTITY 语法。

CREATE TABLE sim_channel_certificate (
    id BIGINT PRIMARY KEY,
    channel_code VARCHAR(6) NOT NULL,
    certificate_status VARCHAR(10) NOT NULL,
    change_type VARCHAR(4) NOT NULL,
    certificate_serial VARCHAR(64) NOT NULL,
    certificate_subject VARCHAR(300) NOT NULL,
    certificate_issuer VARCHAR(300) NOT NULL,
    certificate_fingerprint VARCHAR(64) NOT NULL,
    public_key VARCHAR(2000) NOT NULL,
    signature_algorithm VARCHAR(40) NOT NULL,
    valid_from TIMESTAMP(6) NOT NULL,
    valid_to TIMESTAMP(6) NOT NULL,
    bound_message_instance_id BIGINT,
    bound_message_id VARCHAR(35),
    bound_at TIMESTAMP(6) NOT NULL,
    revoked_message_instance_id BIGINT,
    revoked_message_id VARCHAR(35),
    revoked_at TIMESTAMP(6),
    active_channel_code VARCHAR(6),
    version_no BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE UNIQUE INDEX uk_sim_channel_certificate_fingerprint
    ON sim_channel_certificate (channel_code, certificate_fingerprint);

CREATE UNIQUE INDEX uk_sim_channel_certificate_active
    ON sim_channel_certificate (active_channel_code);

CREATE INDEX idx_sim_channel_certificate_channel
    ON sim_channel_certificate (channel_code, certificate_status, updated_at);
