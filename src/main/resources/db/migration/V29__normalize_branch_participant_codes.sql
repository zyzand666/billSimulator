-- V29：机构参与者主数据代码规范化。
-- 依据《中国票据业务系统直连接口规范（概述分册）》代码集和附录2基础数据清单：
--   BranchType 为 1 位数字（1 中央银行、2 银行业机构、3 非银行金融机构、4 非法人产品、
--     5 虚拟资管参与者、6 非金融机构、7 存托类非法人产品、8 存托类虚拟系统参与者）；
--   BranchClass 为 3 位数字（101 中国人民银行、202 国有商业银行等）；
--   CorpClass 为 CC00 法人、CC01 分支机构、CC02 非法人产品；
--   BrStatus 为 ST01 活动、ST02 待活动/禁用、ST03 注销；
--   Province 为 2 位数字。
-- 历史种子数据使用 BT01/BC01/ACTIVE/310000 等仿真自定义值，这里统一替换为规范代码。
-- 票交所本体（渠道 000000）不是机构参与者报文的对象，保留原值。

UPDATE sim_branch_participant
SET branch_type = CASE
        WHEN LENGTH(branch_type) = 1 THEN branch_type
        ELSE '2'
    END,
    branch_class = CASE
        WHEN LENGTH(branch_class) = 3 THEN branch_class
        ELSE '202'
    END,
    corporate_class = CASE
        WHEN corporate_class IN ('CC00', 'CC01', 'CC02') THEN corporate_class
        ELSE 'CC00'
    END,
    province_code = CASE
        WHEN province_code IS NOT NULL AND LENGTH(province_code) > 2
            THEN SUBSTRING(province_code, 1, 2)
        ELSE province_code
    END,
    branch_status = CASE
        WHEN branch_status = 'ACTIVE' THEN 'ST01'
        WHEN branch_status = 'INACTIVE' THEN 'ST02'
        WHEN branch_status = 'CANCELED' THEN 'ST03'
        ELSE branch_status
    END,
    transaction_account_status = CASE
        WHEN transaction_account_status = 'ACTIVE' THEN 'ST01'
        WHEN transaction_account_status = 'INACTIVE' THEN 'ST02'
        WHEN transaction_account_status = 'CANCELED' THEN 'ST03'
        ELSE transaction_account_status
    END,
    custody_account_status = CASE
        WHEN custody_account_status = 'ACTIVE' THEN 'ST01'
        WHEN custody_account_status = 'INACTIVE' THEN 'ST02'
        WHEN custody_account_status = 'CANCELED' THEN 'ST03'
        ELSE custody_account_status
    END,
    updated_at = CURRENT_TIMESTAMP
WHERE business_channel_code <> '000000';

-- 21 位机构参与者编码：1 位法人级别 + 1 位机构类别 + 6 位渠道 + 2 位省份 + 9 位参与者 + 2 位备用。
-- 规范未给出法人级别位的取值表，本模拟器按 CorpClass 顺序映射：CC00→1、CC01→2、CC02→3。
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
WHERE business_channel_code <> '000000';
