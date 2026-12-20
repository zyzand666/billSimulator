-- 记录拆出业务包所属的业务案例，拒绝或撤销时只合并本业务拆出的子区间。
ALTER TABLE sim_bill ADD COLUMN split_business_case_id BIGINT;

-- 升级前已存在且仍待签收的拆包业务，按业务记录中的 bill_id 回填来源，保证撤销/拒绝仍可合并。
UPDATE sim_bill bill
SET split_business_case_id = (
    SELECT MAX(endorsement.business_case_id)
    FROM sim_endorsement endorsement
    WHERE endorsement.bill_id = bill.id
      AND endorsement.application_status = 'APPLIED'
)
WHERE bill.parent_bill_id IS NOT NULL
  AND bill.split_business_case_id IS NULL
  AND EXISTS (
      SELECT 1 FROM sim_endorsement endorsement
      WHERE endorsement.bill_id = bill.id
        AND endorsement.application_status = 'APPLIED'
  );

UPDATE sim_bill bill
SET split_business_case_id = (
    SELECT MAX(guarantee.business_case_id)
    FROM sim_guarantee guarantee
    WHERE guarantee.bill_id = bill.id
      AND guarantee.application_status = 'APPLIED'
)
WHERE bill.parent_bill_id IS NOT NULL
  AND bill.split_business_case_id IS NULL
  AND EXISTS (
      SELECT 1 FROM sim_guarantee guarantee
      WHERE guarantee.bill_id = bill.id
        AND guarantee.application_status = 'APPLIED'
  );

UPDATE sim_bill bill
SET split_business_case_id = (
    SELECT MAX(pledge.business_case_id)
    FROM sim_pledge pledge
    WHERE pledge.bill_id = bill.id
      AND pledge.application_status = 'APPLIED'
)
WHERE bill.parent_bill_id IS NOT NULL
  AND bill.split_business_case_id IS NULL
  AND EXISTS (
      SELECT 1 FROM sim_pledge pledge
      WHERE pledge.bill_id = bill.id
        AND pledge.application_status = 'APPLIED'
  );

UPDATE sim_bill bill
SET split_business_case_id = (
    SELECT MAX(discount.business_case_id)
    FROM sim_discount discount
    WHERE discount.bill_id = bill.id
      AND discount.business_status = 'APPLIED'
)
WHERE bill.parent_bill_id IS NOT NULL
  AND bill.split_business_case_id IS NULL
  AND EXISTS (
      SELECT 1 FROM sim_discount discount
      WHERE discount.bill_id = bill.id
        AND discount.business_status = 'APPLIED'
  );
