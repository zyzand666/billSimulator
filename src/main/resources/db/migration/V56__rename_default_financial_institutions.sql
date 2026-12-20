-- V56：规范默认内部渠道与直连金融机构的银行命名。
-- 背景：历史种子数据中的机构名称（如“机构A股份有限公司”“虚拟机构B股份有限公司”
-- “虚拟开户机构100596-1”等）缺少银行特征，在承兑人/贴入人/渠道下拉中易与普通企业混淆。
-- 本迁移统一将默认银行业机构参与者及对应渠道更新为清晰的商业银行名称，不改动任何渠道号、
-- 参与者代码、机构类别及业务状态。

-- 1. 业务办理渠道名称
UPDATE sim_business_channel
SET channel_name = '华东商业银行业务渠道（机构A）',
    updated_at = CURRENT_TIMESTAMP
WHERE channel_code = '100000';

UPDATE sim_business_channel
SET channel_name = '江南商业银行业务渠道（机构B）',
    updated_at = CURRENT_TIMESTAMP
WHERE channel_code = '200000';

UPDATE sim_business_channel
SET channel_name = '浦江商业银行业务渠道（100596）',
    updated_at = CURRENT_TIMESTAMP
WHERE channel_code = '100596';

UPDATE sim_business_channel
SET channel_name = '申城商业银行业务渠道（100597）',
    updated_at = CURRENT_TIMESTAMP
WHERE channel_code = '100597';

UPDATE sim_business_channel
SET channel_name = '汇通测试商业银行业务渠道（100598）',
    updated_at = CURRENT_TIMESTAMP
WHERE channel_code = '100598';

-- 2. 机构参与者（银行）名称：100000 / 200000
UPDATE sim_branch_participant
SET full_name_zh = '华东商业银行股份有限公司（机构A）',
    full_name_en = 'Huadong Commercial Bank Co., Ltd. (Inst A)',
    short_name_zh = '华东商行A',
    short_name_en = 'Huadong Bank A',
    updated_at = CURRENT_TIMESTAMP
WHERE business_channel_code = '100000'
  AND participant_code = '100000001';

UPDATE sim_branch_participant
SET full_name_zh = '江南商业银行股份有限公司（机构B）',
    full_name_en = 'Jiangnan Commercial Bank Co., Ltd. (Inst B)',
    short_name_zh = '江南商行B',
    short_name_en = 'Jiangnan Bank B',
    updated_at = CURRENT_TIMESTAMP
WHERE business_channel_code = '200000'
  AND participant_code = '200000001';

-- 3. 机构参与者（银行）名称：100596（浦江商业银行）
UPDATE sim_branch_participant
SET full_name_zh = '浦江商业银行股份有限公司总行营业部',
    full_name_en = 'Pujiang Commercial Bank Head Office',
    short_name_zh = '浦江银行总行',
    short_name_en = 'Pujiang Bank HQ',
    note = '默认内部模拟银行总行（100596）',
    updated_at = CURRENT_TIMESTAMP
WHERE business_channel_code = '100596'
  AND participant_code = '000023129';

UPDATE sim_branch_participant
SET full_name_zh = '浦江商业银行股份有限公司浦东分行',
    full_name_en = 'Pujiang Commercial Bank Pudong Branch',
    short_name_zh = '浦江银行浦东分行',
    short_name_en = 'Pujiang Bank Pudong',
    note = '默认内部模拟银行浦东分行（100596）',
    updated_at = CURRENT_TIMESTAMP
WHERE business_channel_code = '100596'
  AND participant_code = '000023130';

UPDATE sim_branch_participant
SET full_name_zh = '浦江商业银行股份有限公司陆家嘴支行',
    full_name_en = 'Pujiang Commercial Bank Lujiazui Sub-branch',
    short_name_zh = '浦江银行陆家嘴支行',
    short_name_en = 'Pujiang Bank Lujiazui',
    note = '默认内部模拟银行陆家嘴支行（100596）',
    updated_at = CURRENT_TIMESTAMP
WHERE business_channel_code = '100596'
  AND participant_code = '000023131';

UPDATE sim_branch_participant
SET full_name_zh = '浦江商业银行股份有限公司张江支行',
    full_name_en = 'Pujiang Commercial Bank Zhangjiang Sub-branch',
    short_name_zh = '浦江银行张江支行',
    short_name_en = 'Pujiang Bank Zhangjiang',
    note = '默认内部模拟银行张江支行（100596）',
    updated_at = CURRENT_TIMESTAMP
WHERE business_channel_code = '100596'
  AND participant_code = '000023132';

UPDATE sim_branch_participant
SET full_name_zh = '浦江商业银行股份有限公司外滩支行',
    full_name_en = 'Pujiang Commercial Bank Bund Sub-branch',
    short_name_zh = '浦江银行外滩支行',
    short_name_en = 'Pujiang Bank Bund',
    note = '默认内部模拟银行外滩支行（100596）',
    updated_at = CURRENT_TIMESTAMP
WHERE business_channel_code = '100596'
  AND participant_code = '000023133';

-- 4. 机构参与者（银行）名称：100597（申城商业银行）
UPDATE sim_branch_participant
SET full_name_zh = '申城商业银行股份有限公司总行营业部',
    full_name_en = 'Shencheng Commercial Bank Head Office',
    short_name_zh = '申城银行总行',
    short_name_en = 'Shencheng Bank HQ',
    note = '默认跨渠道模拟银行总行（100597）',
    updated_at = CURRENT_TIMESTAMP
WHERE business_channel_code = '100597'
  AND participant_code = '000023229';

UPDATE sim_branch_participant
SET full_name_zh = '申城商业银行股份有限公司徐汇分行',
    full_name_en = 'Shencheng Commercial Bank Xuhui Branch',
    short_name_zh = '申城银行徐汇分行',
    short_name_en = 'Shencheng Bank Xuhui',
    note = '默认跨渠道模拟银行徐汇分行（100597）',
    updated_at = CURRENT_TIMESTAMP
WHERE business_channel_code = '100597'
  AND participant_code = '000023230';

UPDATE sim_branch_participant
SET full_name_zh = '申城商业银行股份有限公司静安支行',
    full_name_en = 'Shencheng Commercial Bank Jingan Sub-branch',
    short_name_zh = '申城银行静安支行',
    short_name_en = 'Shencheng Bank Jingan',
    note = '默认跨渠道模拟银行静安支行（100597）',
    updated_at = CURRENT_TIMESTAMP
WHERE business_channel_code = '100597'
  AND participant_code = '000023231';

UPDATE sim_branch_participant
SET full_name_zh = '申城商业银行股份有限公司虹桥支行',
    full_name_en = 'Shencheng Commercial Bank Hongqiao Sub-branch',
    short_name_zh = '申城银行虹桥支行',
    short_name_en = 'Shencheng Bank Hongqiao',
    note = '默认跨渠道模拟银行虹桥支行（100597）',
    updated_at = CURRENT_TIMESTAMP
WHERE business_channel_code = '100597'
  AND participant_code = '000023232';

UPDATE sim_branch_participant
SET full_name_zh = '申城商业银行股份有限公司黄浦支行',
    full_name_en = 'Shencheng Commercial Bank Huangpu Sub-branch',
    short_name_zh = '申城银行黄浦支行',
    short_name_en = 'Shencheng Bank Huangpu',
    note = '默认跨渠道模拟银行黄浦支行（100597）',
    updated_at = CURRENT_TIMESTAMP
WHERE business_channel_code = '100597'
  AND participant_code = '000023233';

-- 5. 机构参与者（银行）名称：100598（汇通测试商业银行）
UPDATE sim_branch_participant
SET full_name_zh = '汇通测试商业银行股份有限公司',
    full_name_en = 'Huitong Test Commercial Bank Co., Ltd.',
    short_name_zh = '汇通测试银行',
    short_name_en = 'Huitong Test Bank',
    note = '票据系统初始接入测试专用商业银行（100598）',
    updated_at = CURRENT_TIMESTAMP
WHERE business_channel_code = '100598'
  AND participant_code = '000023329';

UPDATE sim_enterprise_customer
SET customer_name = '汇通测试商业银行股份有限公司',
    updated_at = CURRENT_TIMESTAMP
WHERE business_channel_code = '100598'
  AND subject_identifier = 'VIRTUAL-BANK-100598';

UPDATE sim_enterprise_settlement_account
SET account_name = '汇通测试商业银行股份有限公司',
    updated_at = CURRENT_TIMESTAMP
WHERE business_channel_code = '100598'
  AND account_no = '1005980000000001'
  AND open_bank_id = '000000023329';

-- 6. 同步对应交易员显示名称
UPDATE sim_branch_trader
SET user_name = CASE user_id
        WHEN 'TRADER1' THEN '华东商行A交易员'
        WHEN 'TRADER2' THEN '华东商行A交易用户'
        ELSE user_name
    END,
    updated_at = CURRENT_TIMESTAMP
WHERE business_channel_code = '100000'
  AND participant_code = '100000001';

UPDATE sim_branch_trader
SET user_name = CASE user_id
        WHEN 'TRADER2' THEN '江南商行B交易员'
        WHEN 'TRADER1' THEN '江南商行B交易用户'
        ELSE user_name
    END,
    updated_at = CURRENT_TIMESTAMP
WHERE business_channel_code = '200000'
  AND participant_code = '200000001';

UPDATE sim_branch_trader
SET user_name = CASE participant_code
        WHEN '000023129' THEN '浦江银行总行交易员'
        WHEN '000023130' THEN '浦江银行浦东分行交易员'
        WHEN '000023131' THEN '浦江银行陆家嘴支行交易员'
        WHEN '000023132' THEN '浦江银行张江支行交易员'
        WHEN '000023133' THEN '浦江银行外滩支行交易员'
        ELSE user_name
    END,
    updated_at = CURRENT_TIMESTAMP
WHERE business_channel_code = '100596'
  AND user_id = 'TRADER1';

UPDATE sim_branch_trader
SET user_name = CASE participant_code
        WHEN '000023229' THEN '申城银行总行交易员'
        WHEN '000023230' THEN '申城银行徐汇分行交易员'
        WHEN '000023231' THEN '申城银行静安支行交易员'
        WHEN '000023232' THEN '申城银行虹桥支行交易员'
        WHEN '000023233' THEN '申城银行黄浦支行交易员'
        ELSE user_name
    END,
    updated_at = CURRENT_TIMESTAMP
WHERE business_channel_code = '100597'
  AND user_id = 'TRADER1';

UPDATE sim_branch_trader
SET user_name = '汇通测试银行交易员',
    updated_at = CURRENT_TIMESTAMP
WHERE business_channel_code = '100598'
  AND participant_code = '000023329'
  AND user_id = 'TRADER1';
