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
