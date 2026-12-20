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
) seed
WHERE NOT EXISTS (
    SELECT 1
    FROM sim_channel_session s
    WHERE s.channel_code = seed.channel_code
);
