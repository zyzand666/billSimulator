package com.finance.billsim.service;

import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * DVP 资金清算模拟结果运行时策略服务。
 *
 * <p><b>职责契约：</b>管理提示付款（NES.011）、主动付款（NES.016）和追索同意清偿（NES.013）
 * 在进入 DVP 资金清算时的默认模拟结果（正常成功、模拟资金排队、模拟清算失败），持久化至
 * {@code sim_runtime_parameter}，无需重启即可生效。
 * <p><b>结构说明：</b>支持三种结果模式 {@code SUCCEEDED}、{@code QUEUED}、{@code FAILED}，
 * 并可选开启 {@code autoResetAfterOne}（触发一次故障/排队后自动恢复为正常成功，避免误污染后续用例）。
 * <p><b>关键不变量：</b>报文扩展项显式传入 {@code ClearingOutcome} 或人工任务指定动作时，
 * 仍以显式指定优先；仅当未显式指定时读取本策略。
 */
@Service
public class DvpClearingPolicy {
    static final String KEY_OUTCOME = "dvp.clearing.outcome";
    static final String KEY_AUTO_RESET = "dvp.clearing.autoResetAfterOne";
    private static final Set<String> VALID_OUTCOMES = new HashSet<String>(
        Arrays.asList(
            PaymentClearingService.SUCCEEDED,
            PaymentClearingService.FAILED,
            PaymentClearingService.QUEUED
        )
    );

    private final RuntimeParameterStore store;

    /**
     * 构造 DVP 清算模拟策略服务。
     *
     * @param store 运行时参数持久化存储。
     */
    public DvpClearingPolicy(RuntimeParameterStore store) {
        this.store = store;
    }

    /**
     * 读取当前生效的 DVP 清算模拟结果（不触发一次性自动复位）。
     *
     * @return {@code SUCCEEDED}、{@code FAILED} 或 {@code QUEUED}。
     */
    public String currentOutcome() {
        String stored = store.find(KEY_OUTCOME);
        if (stored == null) {
            return PaymentClearingService.SUCCEEDED;
        }
        String normalized = stored.trim().toUpperCase(Locale.ROOT);
        return VALID_OUTCOMES.contains(normalized)
            ? normalized
            : PaymentClearingService.SUCCEEDED;
    }

    /**
     * 读取是否开启“触发一次后自动恢复正常”开关。
     *
     * @return 开启时返回 {@code true}。
     */
    public boolean isAutoResetAfterOne() {
        return "true".equalsIgnoreCase(String.valueOf(store.find(KEY_AUTO_RESET)).trim());
    }

    /**
     * 为付款清算（提示付款/主动付款）消费一次策略结果；若开启单次复位且结果非成功，消费后自动复位为成功。
     *
     * @return 本次应执行的清算结果。
     */
    public synchronized String consumeOutcomeForPayment() {
        String outcome = currentOutcome();
        if (!PaymentClearingService.SUCCEEDED.equals(outcome) && isAutoResetAfterOne()) {
            store.put(KEY_OUTCOME, PaymentClearingService.SUCCEEDED);
        }
        return outcome;
    }

    /**
     * 为追索同意清偿消费一次策略结果（追索清算支持成功或失败分支）。
     *
     * @return {@code SUCCEEDED} 或 {@code FAILED}。
     */
    public synchronized String consumeOutcomeForRecourse() {
        String outcome = currentOutcome();
        if (PaymentClearingService.FAILED.equals(outcome)) {
            if (isAutoResetAfterOne()) {
                store.put(KEY_OUTCOME, PaymentClearingService.SUCCEEDED);
            }
            return PaymentClearingService.FAILED;
        }
        return PaymentClearingService.SUCCEEDED;
    }

    /**
     * 更新 DVP 清算模拟策略并持久化到数据库。
     *
     * @param outcome 目标模拟结果：{@code SUCCEEDED}、{@code FAILED} 或 {@code QUEUED}。
     * @param autoResetAfterOne 是否在触发一次非成功结果后自动恢复为 {@code SUCCEEDED}。
     *
     * @return 更新后的策略快照。
     */
    public synchronized Map<String, Object> update(String outcome, boolean autoResetAfterOne) {
        String normalized = outcome == null
            ? PaymentClearingService.SUCCEEDED
            : outcome.trim().toUpperCase(Locale.ROOT);
        if (!VALID_OUTCOMES.contains(normalized)) {
            throw new BusinessValidationException(
                "DVP_CLEARING_OUTCOME_INVALID",
                "DVP 模拟结果仅支持 SUCCEEDED、QUEUED 或 FAILED"
            );
        }
        store.put(KEY_OUTCOME, normalized);
        store.put(KEY_AUTO_RESET, String.valueOf(autoResetAfterOne));
        return snapshot();
    }

    /**
     * 返回当前 DVP 模拟策略快照。
     *
     * @return 包含 {@code outcome} 与 {@code autoResetAfterOne} 的映射。
     */
    public Map<String, Object> snapshot() {
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("outcome", currentOutcome());
        result.put("autoResetAfterOne", isAutoResetAfterOne());
        return result;
    }
}
