-- 并发安全与下行积压修复。
-- 1. 历史数据中同一 MsgId 的重复报文保留最早一条，其余追加 #DUP + 报文主键后缀，
--    既保留审计记录，又为唯一索引让路。新库执行时该 UPDATE 不命中任何行。
-- 2. 上行 MsgId 在数据库层唯一，关闭“先查后插”的并发窗口。
-- 3. 为 Outbox 积压统计和到期扫描增加状态+计划时间索引。

UPDATE sim_message m
SET message_id = LEFT(m.message_id, 21) || '#DUP' || RIGHT(CAST(m.id AS VARCHAR), 10)
WHERE m.message_id IS NOT NULL
  AND EXISTS (
      SELECT 1
      FROM sim_message earlier
      WHERE earlier.message_id = m.message_id
        AND earlier.id < m.id
  );

CREATE UNIQUE INDEX uk_sim_message_message_id
    ON sim_message (message_id);

CREATE INDEX idx_sim_outbox_status_scheduled
    ON sim_outbox (send_status, scheduled_at);
