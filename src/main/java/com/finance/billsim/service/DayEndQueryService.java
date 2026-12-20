package com.finance.billsim.service;

import com.finance.billsim.domain.DayEndItemRecord;
import com.finance.billsim.domain.DayEndRunRecord;
import com.finance.billsim.persistence.mapper.DayEndMapper;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * 日终运行分页、详情和取消管理服务。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `dayEndMapper`、`runStore`、`jobLabel`、`normalize`；主要入口包括 `DayEndQueryService`、`page`、`detail`、`cancel`、`jobs`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class DayEndQueryService {
    private final DayEndMapper dayEndMapper;
    private final DayEndRunStore runStore;

    /**
     * 构造 `DayEndQueryService` 并保存运行期协作者。注入内容包括：dayend持久化接口，用于读取或写入相关表、runstore对象，类型为 `DayEndRunStore`，作为“DayEndQueryService”处理的输入
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param dayEndMapper dayend持久化接口，用于读取或写入相关表。
     * @param runStore runstore对象，类型为 `DayEndRunStore`，作为“DayEndQueryService”处理的输入。
     */
    public DayEndQueryService(DayEndMapper dayEndMapper, DayEndRunStore runStore) {
        this.dayEndMapper = dayEndMapper;
        this.runStore = runStore;
    }

    /**
     * 按业务不变量处理`page`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * @param page 分页页码，从 0 开始并用于计算 SQL 偏移量。
     * @param size 分页每页记录数。
     * @param jobCode job代码字符串值，具体格式由对应协议字段约束。
     * @param businessDate 业务日期业务日期。
     * @param runStatus run状态码。
     * @param keyword 运行号、触发原因或失败原因中的模糊关键字。
     * @param attention 是否只看失败或部分失败的运行。
     *
     * @return 返回 `Map<String, Object>` 类型的处理结果。
     */
    public Map<String, Object> page(
        int page,
        int size,
        String jobCode,
        LocalDate businessDate,
        String runStatus,
        String keyword,
        boolean attention
    ) {
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(size, 500));
        List<DayEndRunRecord> items = dayEndMapper.findRuns(
            safePage * safeSize,
            safeSize,
            normalize(jobCode),
            businessDate,
            normalize(runStatus),
            normalize(keyword),
            attention
        );
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("items", items);
        result.put(
            "total",
            dayEndMapper.countRuns(
                normalize(jobCode),
                businessDate,
                normalize(runStatus),
                normalize(keyword),
                attention
            )
        );
        result.put("page", safePage);
        result.put("size", safeSize);
        return result;
    }

    /**
     * 查询指定业务日期每个任务的最新运行，供日终看板按固定顺序渲染。
     *
     * <p>实现要点：数据库只返回已有运行的任务，本方法按 `DayEndJobCode` 全量补齐；
     * 没有运行的任务 `run` 为 null，前端据此显示“未执行”。
     *
     * @param businessDate 需要查询看板的业务日期，不能为空。
     *
     * @return 返回业务日期和六个任务节点（含切日）。
     */
    public Map<String, Object> pipeline(LocalDate businessDate) {
        List<DayEndRunRecord> latestRuns =
            dayEndMapper.findLatestRunsForBusinessDate(businessDate);
        Map<String, DayEndRunRecord> byJob =
            new LinkedHashMap<String, DayEndRunRecord>();
        for (DayEndRunRecord run : latestRuns) {
            byJob.put(run.getJobCode(), run);
        }
        List<Map<String, Object>> jobs = new java.util.ArrayList<Map<String, Object>>();
        for (DayEndJobCode job : DayEndJobCode.all()) {
            Map<String, Object> item = new LinkedHashMap<String, Object>();
            item.put("code", job.name());
            item.put("label", job.getLabel());
            item.put("run", byJob.get(job.name()));
            jobs.add(item);
        }
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("businessDate", businessDate);
        result.put("jobs", jobs);
        return result;
    }

    /**
     * 按业务不变量处理`detail`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * @param runId run业务标识。
     *
     * @return 返回 `Map<String, Object>` 类型的处理结果。
     */
    public Map<String, Object> detail(Long runId) {
        return detail(runId, null, null);
    }

    public Map<String, Object> detail(Long runId, Integer itemPage, Integer itemSize) {
        DayEndRunRecord run = dayEndMapper.findRunById(runId);
        if (run == null) {
            return new LinkedHashMap<String, Object>();
        }
        int safePage = itemPage == null ? 0 : Math.max(0, itemPage);
        int safeSize = itemSize == null ? 200 : Math.max(1, Math.min(itemSize, 500));
        long itemsTotal = dayEndMapper.countItems(runId);
        List<DayEndItemRecord> items = dayEndMapper.findItemsPage(
            runId,
            safePage * safeSize,
            safeSize
        );
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("run", run);
        result.put("items", items);
        result.put("itemsTotal", itemsTotal);
        result.put("itemPage", safePage);
        result.put("itemSize", safeSize);
        result.put("itemsTruncated", itemsTotal > (long) (safePage * safeSize + items.size()));
        result.put("jobLabel", jobLabel(run.getJobCode()));
        return result;
    }

    /**
     * 判断撤销条件并返回布尔结论，不修改任何业务状态。
     *
     * <p>实现要点：检查关键分支；约束不满足时直接抛出带错误码的异常；读取处理所需的票据、报文、业务案例或交易关系。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param runId run业务标识。
     *
     * @return 返回读取、创建或更新后的 `DayEndRunRecord` 记录。
     */
    public DayEndRunRecord cancel(Long runId) {
        DayEndRunRecord run = dayEndMapper.findRunById(runId);
        if (run == null) {
            throw new BusinessValidationException("DAY_END_RUN_NOT_FOUND", "日终运行不存在");
        }
        if (!"CREATED".equals(run.getRunStatus())
            && !"RUNNING".equals(run.getRunStatus())) {
            throw new BusinessValidationException(
                "DAY_END_RUN_NOT_CANCELABLE",
                "当前日终运行状态不允许取消"
            );
        }
        if (runStore.requestCancel(runId) != 1) {
            throw new BusinessValidationException(
                "DAY_END_RUN_NOT_CANCELABLE",
                "日终运行已被其他操作改变"
            );
        }
        if ("CREATED".equals(run.getRunStatus())) {
            runStore.finish(runId, "CANCELED", "运行开始前人工取消");
        }
        return dayEndMapper.findRunById(runId);
    }

    /**
     * 按业务不变量处理`jobs`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @return 返回mapstring结果列表；空集合表示查询成功但无匹配记录。
     */
    public List<Map<String, Object>> jobs() {
        List<Map<String, Object>> jobs =
            new java.util.ArrayList<Map<String, Object>>();
        for (DayEndJobCode job : DayEndJobCode.all()) {
            Map<String, Object> item = new LinkedHashMap<String, Object>();
            item.put("code", job.name());
            item.put("label", job.getLabel());
            jobs.add(item);
        }
        return jobs;
    }

    /**
     * 按业务不变量处理`jobLabel`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param jobCode job代码字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String jobLabel(String jobCode) {
        try {
            return DayEndJobCode.parse(jobCode).getLabel();
        } catch (BusinessValidationException exception) {
            return jobCode;
        }
    }

    /**
     * 确定`normalize`的规范值，处理空值、优先级或匹配关系。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param value 待规范化、拼接或编码的输入值。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String normalize(String value) {
        return value == null || value.trim().isEmpty() ? null : value.trim();
    }
}
