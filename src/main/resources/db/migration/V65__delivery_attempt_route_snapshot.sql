-- V65: 单次下行投递尝试记录当次实际目标地址与四级路由命中快照
-- 跨 PostgreSQL 16 / DM8 / GaussDB / H2 可移植增量脚本。

ALTER TABLE sim_delivery_attempt ADD COLUMN endpoint_url VARCHAR(500);
ALTER TABLE sim_delivery_attempt ADD COLUMN route_match_type VARCHAR(32);
ALTER TABLE sim_delivery_attempt ADD COLUMN route_match_label VARCHAR(200);
