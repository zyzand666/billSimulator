-- PKM 页面需要区分“触发请求”和“携带公钥的应答”，避免把系统公钥交付误关联到 PKM.001 请求。
-- 历史记录用 source_message_id 回填 request_message_id；response_message_id 由新代码在应答生成后回填。

ALTER TABLE sim_security_key ADD COLUMN request_message_id VARCHAR(35);
ALTER TABLE sim_security_key ADD COLUMN response_message_id VARCHAR(35);

UPDATE sim_security_key
SET request_message_id = source_message_id
WHERE request_message_id IS NULL;
