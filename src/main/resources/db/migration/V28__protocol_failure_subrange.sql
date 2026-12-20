-- 协议异常报文增加子票区间，支持异常查询按子票区间筛选。
ALTER TABLE sim_protocol_failure ADD COLUMN business_subrange VARCHAR(25);
