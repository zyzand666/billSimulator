-- 修复历史 MEM.005 通知缺少 BrAcctSvcr 时把机构参与者支付系统行号清空的问题。
-- 仅回填空值，已有非空行号保持不变。
UPDATE sim_branch_participant
SET system_bank_code = (
    SELECT channel.clearing_bank_code
    FROM sim_business_channel channel
    WHERE channel.channel_code = sim_branch_participant.business_channel_code
)
WHERE system_bank_code IS NULL
  AND EXISTS (
      SELECT 1
      FROM sim_business_channel channel
      WHERE channel.channel_code = sim_branch_participant.business_channel_code
        AND channel.clearing_bank_code IS NOT NULL
  );
