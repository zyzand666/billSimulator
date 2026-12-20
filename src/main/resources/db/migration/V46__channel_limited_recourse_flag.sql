-- 有限追索服务参与渠道标记；默认已参与，避免存量渠道被误拒绝。
ALTER TABLE sim_business_channel
    ADD COLUMN limited_recourse_flag VARCHAR(1) NOT NULL DEFAULT '1';
