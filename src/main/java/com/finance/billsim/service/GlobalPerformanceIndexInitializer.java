package com.finance.billsim.service;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * V72 全站百万级性能索引基座幂等自动补齐器。
 *
 * <p><b>职责契约：</b>在禁用 Flyway 的存量达梦 DM8 或未跑迁移的数据库实例启动完成后，
 * 幂等检查并补齐 {@code V72__global_performance_indexes.sql} 定义的全部 35 个三库通用 B-Tree 复合索引；
 * 已存在索引或测试库中由 Flyway 已创建的索引均静默跳过，不阻断应用启动。
 */
@Component
public class GlobalPerformanceIndexInitializer {
    private static final Logger LOGGER = LoggerFactory.getLogger(GlobalPerformanceIndexInitializer.class);

    private static final List<IndexSpec> V72_INDEXES = Collections.unmodifiableList(Arrays.asList(
        new IndexSpec("sim_message", "idx_sim_msg_root_id", "(root_message_id, id)"),
        new IndexSpec("sim_message", "idx_sim_msg_code_orig_id", "(message_code, original_message_id, id)"),
        new IndexSpec("sim_message", "idx_sim_msg_code_dir_tm_id", "(message_code, direction, event_time, id)"),
        new IndexSpec("sim_protocol_failure", "idx_sim_pf_corr_id", "(correlation_id, id)"),
        new IndexSpec("sim_protocol_failure", "idx_sim_pf_stage_id", "(failure_stage, id)"),
        new IndexSpec("sim_protocol_failure", "idx_sim_pf_res_id", "(resolution_status, id)"),
        new IndexSpec("sim_outbox", "idx_sim_outbox_st_id", "(send_status, id)"),
        new IndexSpec("sim_outbox", "idx_sim_outbox_tgt_id", "(target_participant_code, id)"),
        new IndexSpec("sim_downlink_lineage", "idx_sim_dl_lin_ws_id", "(workstation_id, id)"),
        new IndexSpec("sim_bill", "idx_sim_bill_st_circ_cr", "(bill_status, circulation_flag, created_at, id)"),
        new IndexSpec("sim_bill", "idx_sim_bill_set_due_st", "(settled_flag, due_date, bill_status, circulation_flag)"),
        new IndexSpec("sim_guarantee", "idx_sim_guar_pkg_id", "(package_no, id)"),
        new IndexSpec("sim_payment", "idx_sim_pay_pkg_id", "(package_no, id)"),
        new IndexSpec("sim_payment", "idx_sim_pay_st_date_id", "(payment_status, settlement_date, id)"),
        new IndexSpec("sim_clearing_request", "idx_sim_clr_pkg_id", "(package_no, id)"),
        new IndexSpec("sim_clearing_notice", "idx_sim_clr_ntc_req_id", "(clearing_request_id, id)"),
        new IndexSpec("sim_recourse", "idx_sim_rec_pkg_id", "(package_no, id)"),
        new IndexSpec("sim_trade_bill", "idx_sim_tbill_pkg_id", "(package_no, id)"),
        new IndexSpec("sim_rediscount_apply", "idx_sim_red_br_st_dt", "(rq_branch, apply_status, first_settlement_date)"),
        new IndexSpec("sim_rediscount_credit", "idx_sim_red_cred_upd", "(updated_at, id)"),
        new IndexSpec("sim_rediscount_relation", "idx_sim_red_rel_upd", "(updated_at, id)"),
        new IndexSpec("sim_discount", "idx_sim_disc_cat_st_due", "(business_category, business_status, redemption_due_date, id)"),
        new IndexSpec("sim_trade_inquiry", "idx_sim_tinq_st_id", "(inquiry_status, id)"),
        new IndexSpec("sim_trade_anonymous_quote", "idx_sim_tanon_deal_id", "(deal_id, id)"),
        new IndexSpec("sim_cancellation", "idx_sim_cancel_st_id", "(status, id)"),
        new IndexSpec("sim_cancellation", "idx_sim_cancel_tp_id", "(cancel_type, id)"),
        new IndexSpec("sim_business_case", "idx_sim_bcase_st_tp_id", "(business_status, business_type, id)"),
        new IndexSpec("sim_chaos_event", "idx_sim_chaos_ev_ob_id", "(outbox_task_id, id)"),
        new IndexSpec("sim_chaos_event", "idx_sim_chaos_ev_cr_id", "(created_at, id)"),
        new IndexSpec("sim_file_artifact", "idx_sim_f_art_name_id", "(file_name, id)"),
        new IndexSpec("sim_reconciliation_run", "idx_sim_recon_ext_id", "(external_file_id, id)"),
        new IndexSpec("sim_load_test_run", "idx_sim_lt_run_cr_id", "(created_at, id)"),
        new IndexSpec("sim_scenario_run", "idx_sim_sc_run_pre_id", "(preset_code, id)"),
        new IndexSpec("sim_enterprise_customer", "idx_sim_ent_subj_id", "(subject_identifier)"),
        new IndexSpec("sim_credit_query_result", "idx_sim_cq_res_req_id", "(request_id, id)"),
        new IndexSpec("sim_ai_tool_audit", "idx_sim_ai_aud_st_cr", "(result_status, created_at, id)")
    ));

    /**
     * V73 写入性能优化需裁剪的冗余前缀/超低区分度索引清单（与 {@code V73__write_performance_index_pruning.sql} 严格同步）。
     */
    private static final List<IndexRef> V73_PRUNED_INDEXES = Collections.unmodifiableList(Arrays.asList(
        // sim_bill (14)
        new IndexRef("sim_bill", "idx_sim_bill_package"),
        new IndexRef("sim_bill", "idx_sim_bill_pkg_type"),
        new IndexRef("sim_bill", "idx_sim_bill_holder"),
        new IndexRef("sim_bill", "idx_sim_bill_holder_code"),
        new IndexRef("sim_bill", "idx_sim_bill_acceptor"),
        new IndexRef("sim_bill", "idx_sim_bill_status_circ"),
        new IndexRef("sim_bill", "idx_sim_bill_due_acceptor"),
        new IndexRef("sim_bill", "idx_sim_bill_type_cr"),
        new IndexRef("sim_bill", "idx_sim_bill_circ_cr"),
        new IndexRef("sim_bill", "idx_sim_bill_overdue_cr"),
        new IndexRef("sim_bill", "idx_sim_bill_settled_cr"),
        new IndexRef("sim_bill", "idx_sim_bill_transf_cr"),
        new IndexRef("sim_bill", "idx_sim_bill_split_cr"),
        new IndexRef("sim_bill", "idx_sim_bill_risk_cr"),
        // sim_message (11)
        new IndexRef("sim_message", "idx_sim_message_correlation"),
        new IndexRef("sim_message", "idx_sim_message_package"),
        new IndexRef("sim_message", "idx_sim_message_original_id"),
        new IndexRef("sim_message", "idx_sim_message_processing_status"),
        new IndexRef("sim_message", "idx_sim_message_code"),
        new IndexRef("sim_message", "idx_sim_message_created_at"),
        new IndexRef("sim_message", "idx_sim_message_received_at"),
        new IndexRef("sim_message", "idx_sim_message_dir_status"),
        new IndexRef("sim_message", "idx_sim_message_receiver_id"),
        new IndexRef("sim_message", "idx_sim_msg_bill_type_id"),
        new IndexRef("sim_message", "idx_sim_msg_route_type_id"),
        // sim_outbox (3)
        new IndexRef("sim_outbox", "idx_sim_outbox_status_scheduled"),
        new IndexRef("sim_outbox", "idx_sim_outbox_due"),
        new IndexRef("sim_outbox", "idx_sim_outbox_type_id")
    ));

    private final JdbcTemplate jdbcTemplate;

    public GlobalPerformanceIndexInitializer(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /** 应用就绪后幂等检查并补齐 V72 缺失性能索引。 */
    @EventListener(ApplicationReadyEvent.class)
    public void ensureV72IndexesOnStartup() {
        int created = 0;
        for (IndexSpec spec : V72_INDEXES) {
            try {
                if (isIndexPresent(spec.tableName, spec.indexName)) {
                    continue;
                }
                jdbcTemplate.execute(spec.createSql());
                created++;
            } catch (RuntimeException ex) {
                // 索引已存在或表尚未就绪时静默跳过，避免阻断应用启动
                LOGGER.debug("V72 index {} skipped: {}", spec.indexName, ex.getMessage());
            }
        }
        if (created > 0) {
            LOGGER.info("V72 全站百万级性能索引基座已自动补齐 {} 个缺失索引", created);
        }
        pruneRedundantIndexes();
    }

    /** 幂等清理 V73 标记的冗余前缀与低区分度索引，降低达梦 DM8 等存量库的写入与更新放大。 */
    private void pruneRedundantIndexes() {
        int dropped = 0;
        for (IndexRef ref : V73_PRUNED_INDEXES) {
            try {
                if (!isIndexPresent(ref.tableName, ref.indexName)) {
                    continue;
                }
                jdbcTemplate.execute("DROP INDEX " + ref.indexName);
                dropped++;
            } catch (RuntimeException ex) {
                LOGGER.debug("V73 prune index {} skipped: {}", ref.indexName, ex.getMessage());
            }
        }
        if (dropped > 0) {
            LOGGER.info("V73 写入性能优化已自动裁剪 {} 个冗余/低区分度索引", dropped);
        }
    }

    private boolean isIndexPresent(String tableName, String indexName) {
        if (jdbcTemplate == null || jdbcTemplate.getDataSource() == null) {
            return true;
        }
        try (Connection conn = jdbcTemplate.getDataSource().getConnection()) {
            DatabaseMetaData meta = conn.getMetaData();
            String schema = resolveSchema(conn);
            if (hasIndexInMeta(meta, schema, tableName, indexName)) {
                return true;
            }
            if (hasIndexInMeta(meta, schema, tableName.toUpperCase(Locale.ROOT), indexName)) {
                return true;
            }
            return hasIndexInMeta(meta, null, tableName.toUpperCase(Locale.ROOT), indexName);
        } catch (Exception ex) {
            return false;
        }
    }

    private boolean hasIndexInMeta(
        DatabaseMetaData meta,
        String schema,
        String tableName,
        String indexName
    ) {
        try (ResultSet rs = meta.getIndexInfo(null, schema, tableName, false, true)) {
            while (rs.next()) {
                String found = rs.getString("INDEX_NAME");
                if (found != null && found.equalsIgnoreCase(indexName)) {
                    return true;
                }
            }
        } catch (Exception ignored) {
            // 忽略特定方言元数据查询异常，交给 CREATE INDEX 幂等兜底
        }
        return false;
    }

    private String resolveSchema(Connection conn) {
        try {
            String schema = conn.getSchema();
            return (schema != null && !schema.trim().isEmpty()) ? schema.trim() : null;
        } catch (Exception ignored) {
            return null;
        }
    }

    private static final class IndexSpec {
        final String tableName;
        final String indexName;
        final String columnExpr;

        IndexSpec(String tableName, String indexName, String columnExpr) {
            this.tableName = tableName;
            this.indexName = indexName;
            this.columnExpr = columnExpr;
        }

        String createSql() {
            return "CREATE INDEX " + indexName + " ON " + tableName + " " + columnExpr;
        }
    }

    private static final class IndexRef {
        final String tableName;
        final String indexName;

        IndexRef(String tableName, String indexName) {
            this.tableName = tableName;
            this.indexName = indexName;
        }
    }
}
