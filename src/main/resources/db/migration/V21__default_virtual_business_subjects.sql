-- 默认虚拟主数据：供票据系统尚未完成企业信息报备时直接联调其他业务报文。
-- 所有记录均使用 NOT EXISTS 保护，可在已有部分数据的数据库中重复执行。

INSERT INTO sim_business_channel (
    channel_code, channel_type, channel_name, channel_status,
    soc_code, clearing_bank_code, clearing_mode, effective_from
)
SELECT
    '100596', 'MT01', '虚拟业务办理渠道100596', 'ACTIVE',
    '91310000MA1K00596X', '000000023129', 'CLE001', DATE '2020-01-01'
WHERE NOT EXISTS (
    SELECT 1 FROM sim_business_channel WHERE channel_code = '100596'
);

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
    seed.business_channel_code, seed.participant_code,
    seed.participant_business_code, seed.branch_type, seed.branch_class,
    seed.full_name_zh, seed.full_name_en, seed.short_name_zh, seed.short_name_en,
    seed.soc_code, seed.province_code, seed.corporate_class,
    seed.product_begin_date, seed.product_end_date, seed.branch_status,
    seed.transaction_account_status, seed.custody_account_status,
    seed.legal_representative, seed.address, seed.contact_name,
    seed.contact_phone, seed.fax, seed.post_code, seed.system_bank_code, seed.note
FROM (
    SELECT '100596' AS business_channel_code, '000023129' AS participant_code,
           '100596000000000000001' AS participant_business_code,
           'BT01' AS branch_type, 'BC01' AS branch_class,
           '虚拟开户机构100596-1' AS full_name_zh,
           'Virtual Institution 100596-1' AS full_name_en,
           '虚拟机构1' AS short_name_zh, 'Virtual 1' AS short_name_en,
           '91310000MA1K00596X' AS soc_code, '310000' AS province_code,
           'BC01' AS corporate_class, DATE '2020-01-01' AS product_begin_date,
           DATE '2099-12-31' AS product_end_date, 'ACTIVE' AS branch_status,
           'ACTIVE' AS transaction_account_status,
           'ACTIVE' AS custody_account_status,
           '测试法人' AS legal_representative,
           '上海市浦东新区虚拟路1号' AS address, '主数据测试员1' AS contact_name,
           '021-10059601' AS contact_phone, '021-10059601' AS fax,
           '200120' AS post_code, '000000023129' AS system_bank_code,
           '默认虚拟测试机构1' AS note
    UNION ALL
    SELECT '100596', '000023130', '100596000000000000002',
           'BT01', 'BC01', '虚拟开户机构100596-2',
           'Virtual Institution 100596-2', '虚拟机构2', 'Virtual 2',
           '91310000MA1K00596X', '310000', 'BC01', DATE '2020-01-01',
           DATE '2099-12-31', 'ACTIVE', 'ACTIVE', 'ACTIVE', '测试法人',
           '上海市浦东新区虚拟路2号', '主数据测试员2', '021-10059602',
           '021-10059602', '200120', '000000023130', '默认虚拟测试机构2'
    UNION ALL
    SELECT '100596', '000023131', '100596000000000000003',
           'BT01', 'BC01', '虚拟开户机构100596-3',
           'Virtual Institution 100596-3', '虚拟机构3', 'Virtual 3',
           '91310000MA1K00596X', '310000', 'BC01', DATE '2020-01-01',
           DATE '2099-12-31', 'ACTIVE', 'ACTIVE', 'ACTIVE', '测试法人',
           '上海市浦东新区虚拟路3号', '主数据测试员3', '021-10059603',
           '021-10059603', '200120', '000000023131', '默认虚拟测试机构3'
    UNION ALL
    SELECT '100596', '000023132', '100596000000000000004',
           'BT01', 'BC01', '虚拟开户机构100596-4',
           'Virtual Institution 100596-4', '虚拟机构4', 'Virtual 4',
           '91310000MA1K00596X', '310000', 'BC01', DATE '2020-01-01',
           DATE '2099-12-31', 'ACTIVE', 'ACTIVE', 'ACTIVE', '测试法人',
           '上海市浦东新区虚拟路4号', '主数据测试员4', '021-10059604',
           '021-10059604', '200120', '000000023132', '默认虚拟测试机构4'
    UNION ALL
    SELECT '100596', '000023133', '100596000000000000005',
           'BT01', 'BC01', '虚拟开户机构100596-5',
           'Virtual Institution 100596-5', '虚拟机构5', 'Virtual 5',
           '91310000MA1K00596X', '310000', 'BC01', DATE '2020-01-01',
           DATE '2099-12-31', 'ACTIVE', 'ACTIVE', 'ACTIVE', '测试法人',
           '上海市浦东新区虚拟路5号', '主数据测试员5', '021-10059605',
           '021-10059605', '200120', '000000023133', '默认虚拟测试机构5'
) seed
WHERE NOT EXISTS (
    SELECT 1
    FROM sim_branch_participant branch
    WHERE branch.business_channel_code = seed.business_channel_code
      AND branch.participant_code = seed.participant_code
);

INSERT INTO sim_branch_trader (
    business_channel_code, participant_code, user_id, user_type,
    user_role, user_name, user_status, product_id, address,
    telephone, mobile_public_flag, mobile, email
)
SELECT
    seed.business_channel_code, seed.participant_code,
    seed.user_id, seed.user_type, seed.user_role, seed.user_name,
    seed.user_status, seed.product_id, seed.address, seed.telephone,
    seed.mobile_public_flag, seed.mobile, seed.email
FROM (
    SELECT '100596' AS business_channel_code, '000023129' AS participant_code,
           'TRADER1' AS user_id, 'UT01' AS user_type, 'UR01' AS user_role,
           '虚拟机构1交易员' AS user_name, 'ACTIVE' AS user_status,
           'TP1005961' AS product_id, '上海' AS address,
           '021-10059601' AS telephone, '1' AS mobile_public_flag,
           '13810059601' AS mobile, 'trader1@virtual-100596.test' AS email
    UNION ALL
    SELECT '100596', '000023130', 'TRADER1', 'UT01', 'UR01',
           '虚拟机构2交易员', 'ACTIVE', 'TP1005962', '上海',
           '021-10059602', '1', '13810059602', 'trader2@virtual-100596.test'
    UNION ALL
    SELECT '100596', '000023131', 'TRADER1', 'UT01', 'UR01',
           '虚拟机构3交易员', 'ACTIVE', 'TP1005963', '上海',
           '021-10059603', '1', '13810059603', 'trader3@virtual-100596.test'
    UNION ALL
    SELECT '100596', '000023132', 'TRADER1', 'UT01', 'UR01',
           '虚拟机构4交易员', 'ACTIVE', 'TP1005964', '上海',
           '021-10059604', '1', '13810059604', 'trader4@virtual-100596.test'
    UNION ALL
    SELECT '100596', '000023133', 'TRADER1', 'UT01', 'UR01',
           '虚拟机构5交易员', 'ACTIVE', 'TP1005965', '上海',
           '021-10059605', '1', '13810059605', 'trader5@virtual-100596.test'
) seed
WHERE NOT EXISTS (
    SELECT 1
    FROM sim_branch_trader trader
    WHERE trader.business_channel_code = seed.business_channel_code
      AND trader.participant_code = seed.participant_code
      AND trader.user_id = seed.user_id
);

INSERT INTO sim_enterprise_customer (
    business_channel_code, soc_code, customer_name, subject_identifier,
    customer_scale, industry_code, agriculture_flag, green_flag,
    customer_type, technology_flag, legal_representative_name,
    legal_representative_doc_type, legal_representative_doc_no,
    customer_status, reported_date
)
SELECT
    seed.business_channel_code, seed.soc_code, seed.customer_name,
    seed.subject_identifier, seed.customer_scale, seed.industry_code,
    seed.agriculture_flag, seed.green_flag, seed.customer_type,
    seed.technology_flag, seed.legal_representative_name,
    seed.legal_representative_doc_type, seed.legal_representative_doc_no,
    seed.customer_status, seed.reported_date
FROM (
    SELECT '100596' AS business_channel_code,
           'HH1000000111002000' AS soc_code, '对接账户1' AS customer_name,
           'ENTHH1000000111002000' AS subject_identifier, 'SC02' AS customer_scale,
           'C0000' AS industry_code, '0' AS agriculture_flag, '0' AS green_flag,
           'CT01' AS customer_type, '0' AS technology_flag,
           '测试法人1' AS legal_representative_name, 'DC01' AS legal_representative_doc_type,
           '310101199001010001' AS legal_representative_doc_no,
           'ACTIVE' AS customer_status, DATE '2020-01-01' AS reported_date
    UNION ALL
    SELECT '100596', 'HH1000000111002001', '对接账户2',
           'ENTHH1000000111002001', 'SC02', 'C0000', '0', '0',
           'CT01', '0', '测试法人2', 'DC01', '310101199001010002',
           'ACTIVE', DATE '2020-01-01'
    UNION ALL
    SELECT '100596', 'HH1000000111002002', '对接账户3',
           'ENTHH1000000111002002', 'SC02', 'C0000', '0', '0',
           'CT01', '0', '测试法人3', 'DC01', '310101199001010003',
           'ACTIVE', DATE '2020-01-01'
    UNION ALL
    SELECT '100596', 'HH1000000111002003', '对接账户4',
           'ENTHH1000000111002003', 'SC02', 'C0000', '0', '0',
           'CT01', '0', '测试法人4', 'DC01', '310101199001010004',
           'ACTIVE', DATE '2020-01-01'
    UNION ALL
    SELECT '100596', 'HH1000000111002004', '对接账户5',
           'ENTHH1000000111002004', 'SC02', 'C0000', '0', '0',
           'CT01', '0', '测试法人5', 'DC01', '310101199001010005',
           'ACTIVE', DATE '2020-01-01'
) seed
WHERE NOT EXISTS (
    SELECT 1
    FROM sim_enterprise_customer enterprise
    WHERE enterprise.business_channel_code = seed.business_channel_code
      AND enterprise.soc_code = seed.soc_code
);

INSERT INTO sim_enterprise_ticket_account (
    enterprise_id, business_channel_code, account_no,
    account_status, effective_from
)
SELECT
    enterprise.id, seed.business_channel_code, seed.account_no,
    'ACTIVE', TIMESTAMP '2020-01-01 00:00:00'
FROM (
    SELECT '100596' AS business_channel_code,
           'HH1000000111002000' AS soc_code,
           'ENTHH1000000111002000' AS account_no
    UNION ALL SELECT '100596', 'HH1000000111002001', 'ENTHH1000000111002001'
    UNION ALL SELECT '100596', 'HH1000000111002002', 'ENTHH1000000111002002'
    UNION ALL SELECT '100596', 'HH1000000111002003', 'ENTHH1000000111002003'
    UNION ALL SELECT '100596', 'HH1000000111002004', 'ENTHH1000000111002004'
) seed
JOIN sim_enterprise_customer enterprise
  ON enterprise.business_channel_code = seed.business_channel_code
 AND enterprise.soc_code = seed.soc_code
WHERE NOT EXISTS (
    SELECT 1
    FROM sim_enterprise_ticket_account account
    WHERE account.business_channel_code = seed.business_channel_code
      AND account.account_no = seed.account_no
);

INSERT INTO sim_enterprise_settlement_account (
    enterprise_id, business_channel_code, account_name, account_no,
    open_bank_id, account_type, effective_from, registration_date,
    backup_clearing_flag, account_status
)
SELECT
    enterprise.id, seed.business_channel_code, seed.account_name,
    seed.account_no, seed.open_bank_id, 'AT01', DATE '2020-01-01',
    DATE '2020-01-01', '0', 'ACTIVE'
FROM (
    SELECT '100596' AS business_channel_code,
           'HH1000000111002000' AS soc_code, '对接账户1' AS account_name,
           '10000100001' AS account_no, '000000023129' AS open_bank_id
    UNION ALL
    SELECT '100596', 'HH1000000111002001', '对接账户2',
           '10000100002', '000000023130'
    UNION ALL
    SELECT '100596', 'HH1000000111002002', '对接账户3',
           '10000100003', '000000023131'
    UNION ALL
    SELECT '100596', 'HH1000000111002003', '对接账户4',
           '10000100004', '000000023132'
    UNION ALL
    SELECT '100596', 'HH1000000111002004', '对接账户5',
           '10000100005', '000000023133'
) seed
JOIN sim_enterprise_customer enterprise
  ON enterprise.business_channel_code = seed.business_channel_code
 AND enterprise.soc_code = seed.soc_code
WHERE NOT EXISTS (
    SELECT 1
    FROM sim_enterprise_settlement_account account
    WHERE account.account_no = seed.account_no
      AND account.open_bank_id = seed.open_bank_id
);
