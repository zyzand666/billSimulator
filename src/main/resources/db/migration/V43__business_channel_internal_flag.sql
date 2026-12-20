-- 业务办理渠道增加内部模拟标记。
-- 报文列表据此判断下行是否"无需投递"，替代 SQL 中写死的内部渠道清单；
-- 动态报备渠道新增时默认为 0（外部），需要内部模拟时显式置 1。
ALTER TABLE sim_business_channel ADD COLUMN internal_flag SMALLINT NOT NULL DEFAULT 0;

UPDATE sim_business_channel
SET internal_flag = 1,
    updated_at = CURRENT_TIMESTAMP
WHERE channel_code IN ('200000', '100596', '100597', '100598');
