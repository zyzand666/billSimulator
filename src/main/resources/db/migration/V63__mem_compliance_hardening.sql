-- V63: 业务主体分册（MEM）合规加固
-- 1. 结算账户唯一键按业务办理渠道隔离，支持同账号跨渠道报备（如金融机构渠道 + 供应链平台渠道）
-- 2. 清理历史种子渠道中不符合 MEM.001 条件约束的遗留字段并规范渠道类型/清算模式代码
-- 3. 修正预置交易员用户类别为机构操作员 UT04（符合概述分册 3.1 代码表）

ALTER TABLE sim_enterprise_settlement_account
    DROP CONSTRAINT uk_sim_enterprise_settlement_account;

ALTER TABLE sim_enterprise_settlement_account
    ADD CONSTRAINT uk_sim_enterprise_settlement_account
        UNIQUE (business_channel_code, account_no, open_bank_id);

UPDATE sim_business_channel
SET channel_type = 'MT01'
WHERE channel_type = 'BANK';

UPDATE sim_business_channel
SET channel_type = 'MT02'
WHERE channel_type = 'NON_BANK';

UPDATE sim_business_channel
SET clearing_mode = 'CLE001'
WHERE clearing_mode = 'CM01';

UPDATE sim_business_channel
SET soc_code = NULL
WHERE channel_type IN ('MT01', 'MT02', 'MT03', 'MT04', 'EXCHANGE')
  AND soc_code IS NOT NULL;

UPDATE sim_business_channel
SET clearing_mode = NULL,
    clearing_bank_code = NULL,
    settlement_confirmation = NULL
WHERE channel_type IN ('MT05', 'MT06')
  AND (clearing_mode IS NOT NULL
       OR clearing_bank_code IS NOT NULL
       OR settlement_confirmation IS NOT NULL);

UPDATE sim_business_channel
SET settlement_confirmation = NULL
WHERE settlement_confirmation IS NOT NULL
  AND (clearing_mode IS NULL OR clearing_mode <> 'CLE002');

UPDATE sim_branch_trader
SET user_type = 'UT04'
WHERE user_type = 'UT01';
