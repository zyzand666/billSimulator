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
    last_switch_by VARCHAR(64),
    last_switch_reason VARCHAR(500),
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP
);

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
    switch_mode VARCHAR(16) NOT NULL,
    operator_id VARCHAR(64),
    switch_reason VARCHAR(500),
    day_end_run_ids VARCHAR(500),
    notification_count INTEGER NOT NULL DEFAULT 0,
    notification_status VARCHAR(24),
    switched_at TIMESTAMP(6) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_sim_business_date_switch_at
    ON sim_business_date_switch (switched_at, id);
