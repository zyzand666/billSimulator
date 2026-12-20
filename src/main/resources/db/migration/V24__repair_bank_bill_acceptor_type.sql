-- 修正历史银票/财票将企业客户当作承兑人的数据。
-- 仅当承兑人标识仍指向企业，且原承兑参与者代码能在同渠道机构主数据中命中时执行。

UPDATE sim_bill bill
SET acceptor_participant_identifier = bill.acceptor_participant_code
WHERE bill.bill_type = 'AC01'
  AND EXISTS (
      SELECT 1
      FROM sim_enterprise_customer enterprise
      WHERE enterprise.business_channel_code = bill.acceptor_channel_code
        AND enterprise.subject_identifier = bill.acceptor_participant_identifier
  )
  AND EXISTS (
      SELECT 1
      FROM sim_branch_participant branch
      WHERE branch.business_channel_code = bill.acceptor_channel_code
        AND branch.participant_code = bill.acceptor_participant_code
  );
