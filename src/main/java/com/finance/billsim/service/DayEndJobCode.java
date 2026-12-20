package com.finance.billsim.service;

import java.util.ArrayList;
import java.util.List;
import lombok.Getter;

/**
 * 日终任务编码及其固定执行顺序。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `label`；主要入口包括 `parse`、`all`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 *
 * <p>到期与逾期按票交所口径合并为一个任务，并在同一任务内处理票面到期日 T-1 的自动作废，
 * 沿用 `BILL_DUE_TRANSITION` 编码以保持历史运行可追溯；未应答业务清退必须排在到期/逾期推进
 * 之前，避免 T-1 已作废票据被在途业务恢复。已下线的 `BILL_OVERDUE_TRANSITION` 只在历史运行中
 * 通过前端历史标签展示，不能再次触发。
 */
@Getter
public enum DayEndJobCode {
    PENDING_BUSINESS_EXPIRY("未应答业务日终清退"),
    BILL_DUE_TRANSITION("到期/逾期状态推进"),
    PROMPT_PAYMENT_AUTO_REJECT("提示付款日终自动拒付"),
    PROMPT_PAYMENT_BATCH("批量提示付款"),
    CLEARING_UNRESOLVED("清算未完成检查"),
    DAY_END_FILE_GENERATION("日终文件生成"),
    BUSINESS_DATE_SWITCH("切日");

    private final String label;

    /**
     * 构造一个日终任务编码。
     *
     * <p>实现要点：枚举实例只携带展示名称，不持有运行状态。
     *
     * @param label 面向页面展示的中文名称。
     */
    DayEndJobCode(String label) {
        this.label = label;
    }

    /**
     * 从输入内容中解析`parse`，并完成类型转换与缺失值处理。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param code 业务或协议结果代码。
     *
     * @return 返回 `DayEndJobCode` 类型的处理结果。
     */
    public static DayEndJobCode parse(String code) {
        if (code == null || code.trim().isEmpty()) {
            throw new BusinessValidationException("DAY_END_JOB_REQUIRED", "日终任务编码不能为空");
        }
        try {
            return valueOf(code.trim().toUpperCase());
        } catch (IllegalArgumentException exception) {
            throw new BusinessValidationException(
                "DAY_END_JOB_UNSUPPORTED",
                "不支持的日终任务：" + code
            );
        }
    }

    /**
     * 按业务不变量处理`all`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @return 返回dayendjob代码结果列表；空集合表示查询成功但无匹配记录。
     */
    public static List<DayEndJobCode> all() {
        List<DayEndJobCode> jobs = new ArrayList<DayEndJobCode>();
        for (DayEndJobCode job : values()) {
            jobs.add(job);
        }
        return jobs;
    }

    /**
     * 返回日终收口任务，不包含最后的切日任务。
     *
     * <p>实现要点：六个收口任务必须在切日前全部成功；自动日终和人工“全部任务”
     * 都按 {@link #all()} 的顺序执行，切日固定最后，本列表只用于切日前置校验。
     *
     * @return 返回按固定顺序排列的收口任务。
     */
    public static List<DayEndJobCode> closing() {
        List<DayEndJobCode> jobs = new ArrayList<DayEndJobCode>();
        for (DayEndJobCode job : values()) {
            if (job != BUSINESS_DATE_SWITCH) {
                jobs.add(job);
            }
        }
        return jobs;
    }
}
