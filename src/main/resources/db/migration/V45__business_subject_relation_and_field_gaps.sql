-- 业务主体规范差距修复：承接关系状态、MEM.002/003/005 字段和 MEM.007 附件。
-- 本迁移只做增量加列/建表，不修改 V1-V44 已执行脚本。

ALTER TABLE sim_branch_relation
    ADD COLUMN relation_status VARCHAR(8) NOT NULL DEFAULT 'ACTIVE';
ALTER TABLE sim_branch_relation
    ADD COLUMN revoked_date DATE;

CREATE INDEX idx_sim_branch_relation_original
    ON sim_branch_relation (original_participant_code, relation_status);

ALTER TABLE sim_branch_participant
    ADD COLUMN email VARCHAR(75);
ALTER TABLE sim_branch_participant
    ADD COLUMN lei_code VARCHAR(32);
ALTER TABLE sim_branch_participant
    ADD COLUMN ecds_acct_svcr VARCHAR(12);
ALTER TABLE sim_branch_participant
    ADD COLUMN ecds_acct_id VARCHAR(32);
ALTER TABLE sim_branch_participant
    ADD COLUMN br_acct_svcr VARCHAR(12);
ALTER TABLE sim_branch_participant
    ADD COLUMN br_acct_nm VARCHAR(30);
ALTER TABLE sim_branch_participant
    ADD COLUMN br_acct_id VARCHAR(32);
ALTER TABLE sim_branch_participant
    ADD COLUMN tx_acct_id VARCHAR(32);
ALTER TABLE sim_branch_participant
    ADD COLUMN reg_acct_id VARCHAR(32);
ALTER TABLE sim_branch_participant
    ADD COLUMN f_acct_no VARCHAR(32);
ALTER TABLE sim_branch_participant
    ADD COLUMN non_bk_acct_svcr VARCHAR(12);
ALTER TABLE sim_branch_participant
    ADD COLUMN non_bk_wd_acct_nm VARCHAR(150);
ALTER TABLE sim_branch_participant
    ADD COLUMN non_bk_wd_acct_id VARCHAR(32);
ALTER TABLE sim_branch_participant
    ADD COLUMN br_lv VARCHAR(1);
ALTER TABLE sim_branch_participant
    ADD COLUMN opr_tp VARCHAR(8);
ALTER TABLE sim_branch_participant
    ADD COLUMN br_adm_id1 VARCHAR(10);
ALTER TABLE sim_branch_participant
    ADD COLUMN br_adm_nm1 VARCHAR(50);
ALTER TABLE sim_branch_participant
    ADD COLUMN br_adm_sts1 VARCHAR(8);
ALTER TABLE sim_branch_participant
    ADD COLUMN br_adm_id2 VARCHAR(10);
ALTER TABLE sim_branch_participant
    ADD COLUMN br_adm_nm2 VARCHAR(50);
ALTER TABLE sim_branch_participant
    ADD COLUMN br_adm_sts2 VARCHAR(8);

ALTER TABLE sim_branch_trader
    ADD COLUMN personalized VARCHAR(300);
ALTER TABLE sim_branch_trader
    ADD COLUMN note1 VARCHAR(150);
ALTER TABLE sim_branch_trader
    ADD COLUMN note2 VARCHAR(150);

CREATE TABLE sim_enterprise_attachment (
    enterprise_id BIGINT NOT NULL,
    business_channel_code VARCHAR(6) NOT NULL,
    att_type VARCHAR(8) NOT NULL,
    att_batch_no VARCHAR(32) NOT NULL,
    attachment_status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
    registration_date DATE NOT NULL,
    version_no BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_sim_enterprise_attachment
        PRIMARY KEY (enterprise_id, att_type, att_batch_no)
);

CREATE INDEX idx_sim_enterprise_attachment_channel
    ON sim_enterprise_attachment (business_channel_code, enterprise_id);
