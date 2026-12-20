-- V72: 全站百万级性能索引基座（Wave 1，PostgreSQL / GaussDB / DM8 / H2 通用 B-Tree，索引名均 <= 30 字符）。
-- 覆盖跨页共享链路追踪/流转图谱、全局侧栏统计、下行队列、异常失败、转贴现/再贴现、日终批处理、对账文件、混沌、压测、场景工厂与 AI 审计。

-- 1. 报文与泳道追踪 / 安全 PKM / 公共控制
CREATE INDEX idx_sim_msg_root_id
    ON sim_message (root_message_id, id);

CREATE INDEX idx_sim_msg_code_orig_id
    ON sim_message (message_code, original_message_id, id);

CREATE INDEX idx_sim_msg_code_dir_tm_id
    ON sim_message (message_code, direction, event_time, id);

-- 2. 协议失败与异常追踪
CREATE INDEX idx_sim_pf_corr_id
    ON sim_protocol_failure (correlation_id, id);

CREATE INDEX idx_sim_pf_stage_id
    ON sim_protocol_failure (failure_stage, id);

CREATE INDEX idx_sim_pf_res_id
    ON sim_protocol_failure (resolution_status, id);

-- 3. 下行队列与智能分流血缘
CREATE INDEX idx_sim_outbox_st_id
    ON sim_outbox (send_status, id);

CREATE INDEX idx_sim_outbox_tgt_id
    ON sim_outbox (target_participant_code, id);

CREATE INDEX idx_sim_outbox_type_id
    ON sim_outbox (task_type, id);

CREATE INDEX idx_sim_dl_lin_ws_id
    ON sim_downlink_lineage (workstation_id, id);

-- 4. 票据选票 / 日终到期 / 流转图谱 & 追索地图
CREATE INDEX idx_sim_bill_st_circ_cr
    ON sim_bill (bill_status, circulation_flag, created_at, id);

CREATE INDEX idx_sim_bill_set_due_st
    ON sim_bill (settled_flag, due_date, bill_status, circulation_flag);

CREATE INDEX idx_sim_guar_pkg_id
    ON sim_guarantee (package_no, id);

CREATE INDEX idx_sim_pay_pkg_id
    ON sim_payment (package_no, id);

CREATE INDEX idx_sim_pay_st_date_id
    ON sim_payment (payment_status, settlement_date, id);

CREATE INDEX idx_sim_clr_pkg_id
    ON sim_clearing_request (package_no, id);

CREATE INDEX idx_sim_clr_ntc_req_id
    ON sim_clearing_notice (clearing_request_id, id);

CREATE INDEX idx_sim_rec_pkg_id
    ON sim_recourse (package_no, id);

CREATE INDEX idx_sim_tbill_pkg_id
    ON sim_trade_bill (package_no, id);

-- 5. 转贴现 / 再贴现 / 贴现回购 / 撤回作废 / 业务案例
CREATE INDEX idx_sim_red_br_st_dt
    ON sim_rediscount_apply (rq_branch, apply_status, first_settlement_date);

CREATE INDEX idx_sim_red_cred_upd
    ON sim_rediscount_credit (updated_at, id);

CREATE INDEX idx_sim_red_rel_upd
    ON sim_rediscount_relation (updated_at, id);

CREATE INDEX idx_sim_disc_cat_st_due
    ON sim_discount (business_category, business_status, redemption_due_date, id);

CREATE INDEX idx_sim_tinq_st_id
    ON sim_trade_inquiry (inquiry_status, id);

CREATE INDEX idx_sim_tanon_deal_id
    ON sim_trade_anonymous_quote (deal_id, id);

CREATE INDEX idx_sim_cancel_st_id
    ON sim_cancellation (status, id);

CREATE INDEX idx_sim_cancel_tp_id
    ON sim_cancellation (cancel_type, id);

CREATE INDEX idx_sim_bcase_st_tp_id
    ON sim_business_case (business_status, business_type, id);

-- 6. 混沌 / 对账文件 / 压测 / 场景工厂 / 主体 / AI 审计
CREATE INDEX idx_sim_chaos_ev_ob_id
    ON sim_chaos_event (outbox_task_id, id);

CREATE INDEX idx_sim_chaos_ev_cr_id
    ON sim_chaos_event (created_at, id);

CREATE INDEX idx_sim_f_art_name_id
    ON sim_file_artifact (file_name, id);

CREATE INDEX idx_sim_recon_ext_id
    ON sim_reconciliation_run (external_file_id, id);

CREATE INDEX idx_sim_lt_run_cr_id
    ON sim_load_test_run (created_at, id);

CREATE INDEX idx_sim_sc_run_pre_id
    ON sim_scenario_run (preset_code, id);

CREATE INDEX idx_sim_ent_subj_id
    ON sim_enterprise_customer (subject_identifier);

CREATE INDEX idx_sim_cq_res_req_id
    ON sim_credit_query_result (request_id, id);

CREATE INDEX idx_sim_ai_aud_st_cr
    ON sim_ai_tool_audit (result_status, created_at, id);
