-- 初始测试虚拟银行：渠道 100598，机构参与者 000023329。
-- 该银行及其票据、结算账户均为 ACTIVE，可供票据系统首次接入和跨渠道测试直接使用。
-- 所有记录均使用 NOT EXISTS 保护，可重复执行且不覆盖人工维护数据。

INSERT INTO sim_business_channel (
    channel_code, channel_type, channel_name, channel_status,
    soc_code, clearing_bank_code, clearing_mode, effective_from
)
SELECT
    '100598', 'MT01', '初始测试虚拟银行业务办理渠道', 'ACTIVE',
    '91310000MA1K00598X', '000000023329', 'CLE001', DATE '2026-01-01'
WHERE NOT EXISTS (
    SELECT 1 FROM sim_business_channel WHERE channel_code = '100598'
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
    '100598', '000023329', '100598000000000000001',
    'BT01', 'BC01',
    '票据系统初始测试虚拟银行股份有限公司',
    'Initial Test Virtual Bank Co., Ltd.',
    '初始测试虚拟银行', 'Test Virtual Bank',
    '91310000MA1K00598X', '310000', 'BC01',
    DATE '2026-01-01', DATE '2099-12-31',
    'ACTIVE', 'ACTIVE', 'ACTIVE',
    '测试法人', '上海市浦东新区银票测试路100598号', '虚拟银行测试员',
    '021-10059801', '021-10059801', '200120', '000000023329',
    '票据系统初始接入测试专用虚拟银行'
WHERE NOT EXISTS (
    SELECT 1
    FROM sim_branch_participant
    WHERE business_channel_code = '100598'
      AND participant_code = '000023329'
);

INSERT INTO sim_branch_trader (
    business_channel_code, participant_code, user_id, user_type,
    user_role, user_name, user_status, product_id, address,
    telephone, mobile_public_flag, mobile, email
)
SELECT
    '100598', '000023329', 'TRADER1', 'UT01', 'UR01',
    '初始测试虚拟银行交易员', 'ACTIVE', 'TP1005981', '上海',
    '021-10059801', '1', '13810059801',
    'trader1@virtual-bank-100598.test'
WHERE NOT EXISTS (
    SELECT 1
    FROM sim_branch_trader
    WHERE business_channel_code = '100598'
      AND participant_code = '000023329'
      AND user_id = 'TRADER1'
);

INSERT INTO sim_enterprise_customer (
    business_channel_code, soc_code, customer_name, subject_identifier,
    email, registered_address, business_address,
    customer_scale, industry_code, agriculture_flag, green_flag,
    customer_type, technology_flag, legal_representative_name,
    legal_representative_doc_type, legal_representative_doc_no,
    customer_status, reported_date
)
SELECT
    '100598', '91310000MA1K00598X',
    '票据系统初始测试虚拟银行股份有限公司',
    'VIRTUAL-BANK-100598',
    'bank-test@virtual-100598.test',
    '上海市浦东新区银票测试路100598号',
    '上海市浦东新区银票测试路100598号',
    'SC02', 'C0000', '0', '0',
    'CT01', '0', '测试法人',
    'DC01', '310101199001030001',
    'ACTIVE', DATE '2026-01-01'
WHERE NOT EXISTS (
    SELECT 1
    FROM sim_enterprise_customer
    WHERE business_channel_code = '100598'
      AND soc_code = '91310000MA1K00598X'
);

INSERT INTO sim_enterprise_ticket_account (
    enterprise_id, business_channel_code, account_no,
    account_status, effective_from
)
SELECT
    enterprise.id, enterprise.business_channel_code,
    'ENT91310000MA1K00598X', 'ACTIVE', TIMESTAMP '2026-01-01 00:00:00'
FROM sim_enterprise_customer enterprise
WHERE enterprise.business_channel_code = '100598'
  AND enterprise.soc_code = '91310000MA1K00598X'
  AND NOT EXISTS (
      SELECT 1
      FROM sim_enterprise_ticket_account account
      WHERE account.business_channel_code = '100598'
        AND account.account_no = 'ENT91310000MA1K00598X'
  );

INSERT INTO sim_enterprise_settlement_account (
    enterprise_id, business_channel_code, account_name, account_no,
    open_bank_id, account_type, effective_from, registration_date,
    backup_clearing_flag, account_status
)
SELECT
    enterprise.id, enterprise.business_channel_code,
    '票据系统初始测试虚拟银行股份有限公司',
    '1005980000000001', '000000023329', 'AT01',
    DATE '2026-01-01', DATE '2026-01-01', '0', 'ACTIVE'
FROM sim_enterprise_customer enterprise
WHERE enterprise.business_channel_code = '100598'
  AND enterprise.soc_code = '91310000MA1K00598X'
  AND NOT EXISTS (
      SELECT 1
      FROM sim_enterprise_settlement_account account
      WHERE account.account_no = '1005980000000001'
        AND account.open_bank_id = '000000023329'
  );
