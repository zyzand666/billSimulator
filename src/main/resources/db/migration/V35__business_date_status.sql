-- 票交所业务日期手动调整与系统状态。
-- system_status 取 CCM.004.002 的 SysSts：SS00 营业阶段、SS01 日终阶段。
-- 切日历史补充前后状态，便于追溯日切和手工调整。

ALTER TABLE sim_business_date
    ADD COLUMN system_status VARCHAR(8) NOT NULL DEFAULT 'SS00';

ALTER TABLE sim_business_date_switch
    ADD COLUMN from_status VARCHAR(8);

ALTER TABLE sim_business_date_switch
    ADD COLUMN to_status VARCHAR(8);
