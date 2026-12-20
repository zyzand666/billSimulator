-- 回填历史报文缺失的票据包号和子票区间。
-- 生成报文只有在 XML 自带业务索引时才会在插入时落库；早期确认、应答和通知
-- 未携带这两个字段，导致票据查询和对话链无法按票据包号聚合。这里按父报文、
-- 根报文、原报文的顺序补齐，已有值不覆盖。

UPDATE sim_message AS m
SET business_package_no = COALESCE(
        m.business_package_no,
        (SELECT p.business_package_no
         FROM sim_message p
         WHERE p.id = m.parent_message_id),
        (SELECT r.business_package_no
         FROM sim_message r
         WHERE r.id = m.root_message_id),
        (SELECT o.business_package_no
         FROM sim_message o
         WHERE o.message_id = m.original_message_id)
    ),
    business_subrange = COALESCE(
        m.business_subrange,
        (SELECT p.business_subrange
         FROM sim_message p
         WHERE p.id = m.parent_message_id),
        (SELECT r.business_subrange
         FROM sim_message r
         WHERE r.id = m.root_message_id),
        (SELECT o.business_subrange
         FROM sim_message o
         WHERE o.message_id = m.original_message_id)
    ),
    updated_at = CURRENT_TIMESTAMP,
    version_no = m.version_no + 1
WHERE m.business_package_no IS NULL
   OR m.business_subrange IS NULL;
