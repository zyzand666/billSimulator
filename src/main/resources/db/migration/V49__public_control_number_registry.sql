-- 公共控制 CCM.009/010 查询书号、查复书号当日唯一登记。
-- 主键由应用通过 sim_sequence 分配；唯一索引按渠道+类型+业务日期+书号防重。
-- 查询书号和查复书号各自独立唯一，number_type 取 QRY/RSPN。

CREATE TABLE sim_public_control_number (
    id BIGINT PRIMARY KEY,
    channel_code VARCHAR(6) NOT NULL,
    number_type VARCHAR(8) NOT NULL,
    business_date DATE NOT NULL,
    number_value VARCHAR(8) NOT NULL,
    message_instance_id BIGINT NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE UNIQUE INDEX uk_sim_public_control_number
    ON sim_public_control_number
    (channel_code, number_type, business_date, number_value);

CREATE INDEX idx_sim_public_control_number_message
    ON sim_public_control_number (message_instance_id);
