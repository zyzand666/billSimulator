-- 出票信息登记新增参与方同一人校验后，同机构样例需要“出票人 != 收款人”。
-- 渠道 A 下补充企业 C-CORP，使收款人仍为 A-CORP、拆包/同机构链路保持机构 A 持票。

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
    SELECT '100000' AS business_channel_code,
           '91310000MA1K3E001X' AS soc_code,
           '机构C客户有限公司' AS customer_name,
           'C-CORP' AS subject_identifier,
           'SC02' AS customer_scale, 'C0000' AS industry_code,
           '0' AS agriculture_flag, '0' AS green_flag,
           'CT01' AS customer_type, '0' AS technology_flag,
           '测试法人C' AS legal_representative_name,
           'DC01' AS legal_representative_doc_type,
           '310101199001010003' AS legal_representative_doc_no,
           'ACTIVE' AS customer_status, DATE '2026-01-01' AS reported_date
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
    SELECT '100000' AS business_channel_code,
           '91310000MA1K3E001X' AS soc_code,
           'C-CORP' AS account_no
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
    DATE '2026-01-01', '0', 'ACTIVE'
FROM (
    SELECT '100000' AS business_channel_code,
           '91310000MA1K3E001X' AS soc_code,
           '机构C客户有限公司' AS account_name,
           '6222000000000000003' AS account_no,
           '100000000001' AS open_bank_id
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
