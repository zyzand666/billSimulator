-- V69: 票据业务发起页面高频聚合、账户筛选与分页选票复合索引（PostgreSQL / GaussDB / DM8 / H2 通用 B-Tree）。
-- 1. sim_bill：补齐机构持票代码、企业持票+状态+流通+主键、机构承兑代码及业务发起聚合所需索引。
-- 2. sim_pledge：补齐以 application_status 为前导列的活跃质押索引，加速解质押聚合与分页。
-- 3. sim_recourse：补齐以 recourse_status 为前导列的在途追索索引，加速追索清偿聚合与分页。

CREATE INDEX idx_sim_bill_holder_code
    ON sim_bill (current_holder_channel_code, current_holder_participant_code, id);

CREATE INDEX idx_sim_bill_holder_id_st
    ON sim_bill (current_holder_channel_code, current_holder_participant_identifier, bill_status, circulation_flag, id);

CREATE INDEX idx_sim_bill_acceptor_code
    ON sim_bill (acceptor_channel_code, acceptor_participant_code, id);

CREATE INDEX idx_sim_bill_init_agg
    ON sim_bill (media_code, bill_status, circulation_flag, frozen_flag, stop_payment_flag);

CREATE INDEX idx_sim_pledge_status_pledgee
    ON sim_pledge (application_status, pledgee_channel_code, pledgee_participant_identifier, id);

CREATE INDEX idx_sim_recourse_status_id
    ON sim_recourse (recourse_status, id);
