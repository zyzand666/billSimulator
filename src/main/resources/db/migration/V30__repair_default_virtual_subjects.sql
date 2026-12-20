-- V30：修复并统一 10 个默认虚拟业务主体。
-- 背景：V21 定义 100596 对接账户 1-5、100597 跨渠道账户 1-5 的机构参与者、企业、
-- 票据账户和交易员；其中 100596/000023129 的历史行曾被主数据通知样例覆盖，
-- 名称、联系人和代码与 V21 初始定义不一致。本迁移恢复该行，并把 10 个默认主体
-- 统一为 CPES 规范代码：BrTp=2、BrClss=202、BrCorpClss=CC00、PrCd=31、BrSts=ST01。

UPDATE sim_branch_participant
SET branch_type = '2',
    branch_class = '202',
    corporate_class = 'CC00',
    province_code = '31',
    branch_status = 'ST01',
    transaction_account_status = 'ST01',
    custody_account_status = 'ST01',
    updated_at = CURRENT_TIMESTAMP
WHERE (business_channel_code = '100596'
        AND participant_code IN ('000023129', '000023130', '000023131', '000023132', '000023133'))
    OR (business_channel_code = '100597'
        AND participant_code IN ('000023229', '000023230', '000023231', '000023232', '000023233'));

UPDATE sim_branch_participant
SET full_name_zh = '虚拟开户机构100596-1',
    full_name_en = 'Virtual Institution 100596-1',
    short_name_zh = '虚拟机构1',
    short_name_en = 'Virtual 1',
    contact_name = '主数据测试员1',
    contact_phone = '021-10059601',
    fax = '021-10059601',
    note = '默认虚拟测试机构1',
    updated_at = CURRENT_TIMESTAMP
WHERE business_channel_code = '100596'
  AND participant_code = '000023129';

UPDATE sim_branch_participant
SET participant_business_code = CONCAT(
        CASE corporate_class
            WHEN 'CC00' THEN '1'
            WHEN 'CC01' THEN '2'
            WHEN 'CC02' THEN '3'
            ELSE '1'
        END,
        branch_type,
        business_channel_code,
        province_code,
        participant_code,
        '00'
    ),
    updated_at = CURRENT_TIMESTAMP
WHERE (business_channel_code = '100596'
        AND participant_code IN ('000023129', '000023130', '000023131', '000023132', '000023133'))
    OR (business_channel_code = '100597'
        AND participant_code IN ('000023229', '000023230', '000023231', '000023232', '000023233'));
