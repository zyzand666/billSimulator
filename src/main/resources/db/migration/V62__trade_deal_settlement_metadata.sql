-- V62: 补充交易成交单结算方式、清算类型与买断回购到期利息，支持到期解押/返还按原成交方式出具 CAS.001。
-- 跨 PostgreSQL 16 / DM8 / GaussDB / H2 可移植增量脚本。

ALTER TABLE sim_trade_deal ADD COLUMN settlement_mode VARCHAR(8);
ALTER TABLE sim_trade_deal ADD COLUMN clear_type VARCHAR(8);
ALTER TABLE sim_trade_deal ADD COLUMN second_pay_interest NUMERIC(20, 2);
