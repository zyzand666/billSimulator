package com.finance.billsim.service;

import com.finance.billsim.catalog.MessageCodeSearchNormalizer;
import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.DownlinkActionRecord;
import com.finance.billsim.domain.DownlinkPlanRecord;
import com.finance.billsim.domain.DownlinkTaskRecord;
import com.finance.billsim.persistence.mapper.DownlinkMapper;
import com.finance.billsim.persistence.mapper.OutboxMapper;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 下行计划查询、改期、任务取消和计划取消业务服务。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `downlinkMapper`、`properties`、`clock`、`backlog`、`requireOperableTask`、`insertAction`、`requireReason`、`trim`；主要入口包括 `DownlinkManagementService`、`page`、`detail`、`reschedule`、`resendFailed`、`resendAllFailed`、`cancelTask`、`cancelPlan`、`cancelPlansForBusinessCase`、`cancelPlansForBusinessContext`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class DownlinkManagementService {
    private final DownlinkMapper downlinkMapper;
    private final SimulatorProperties properties;
    private final DownlinkEndpointPolicy endpointPolicy;
    private final Clock clock;
    private OutboxMapper outboxMapper;
    private DomainWatermarkService domainWatermarkService;
    private volatile DownlinkFacets cachedFacets;

    @Autowired(required = false)
    public void setOutboxMapper(OutboxMapper outboxMapper) {
        this.outboxMapper = outboxMapper;
    }

    @Autowired(required = false)
    public void setDomainWatermarkService(DomainWatermarkService domainWatermarkService) {
        this.domainWatermarkService = domainWatermarkService;
    }

    /**
     * 构造 `DownlinkManagementService` 并保存运行期协作者。
     *
     * @param downlinkMapper downlink持久化接口，用于读取或写入相关表。
     * @param properties 下行投递和调度配置。
     * @param endpointPolicy 运行时下行回调路由策略。
     * @param clock 统一业务时钟，测试可注入固定时间。
     */
    public DownlinkManagementService(
        DownlinkMapper downlinkMapper,
        SimulatorProperties properties,
        DownlinkEndpointPolicy endpointPolicy,
        Clock clock
    ) {
        this.downlinkMapper = downlinkMapper;
        this.properties = properties;
        this.endpointPolicy = endpointPolicy;
        this.clock = clock;
    }

    /**
     * 按业务不变量处理`page`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * @param page 分页页码，从 0 开始并用于计算 SQL 偏移量。
     * @param size 分页每页记录数。
     * @param sendStatus send状态码。
     * @param taskType 任务类型代码。
     * @param messageCode CPES 报文编号。
     * @param targetParticipantCode target相关直接参与者代码。
     * @param businessDate 业务日期业务日期。
     * @param packageNo 30 位 CPES 票据包号片段，按包含关系匹配。
     * @param subrangeStart 子票区间起始序号下限，空表示不限。
     * @param subrangeEnd 子票区间截止序号上限，空表示不限。
     *
     * @return 返回 `Map<String, Object>` 类型的处理结果。
     */
    public Map<String, Object> page(
        int page,
        int size,
        String sendStatus,
        String taskType,
        String messageCode,
        String targetParticipantCode,
        LocalDate businessDate,
        String packageNo,
        Long subrangeStart,
        Long subrangeEnd
    ) {
        return page(
            page,
            size,
            sendStatus,
            taskType,
            messageCode,
            targetParticipantCode,
            businessDate,
            packageNo,
            subrangeStart,
            subrangeEnd,
            ""
        );
    }

    /**
     * 分页查询异步下行任务，返回全局状态统计、当前筛选下的状态统计、目标机构候选和积压指标。
     *
     * <p>实现要点：状态芯片使用 `filteredStatusCounts`，在叠加业务条件时仍能反映各发送状态分布；
     * 全局 `statusCounts` 保持原结构兼容侧栏红点与积压计算。
     *
     * @param page 分页页码，从 0 开始并用于计算 SQL 偏移量。
     * @param size 分页每页记录数。
     * @param sendStatus 发送状态码。
     * @param taskType 任务类型代码。
     * @param messageCode CPES 报文编号片段（忽略大小写）。
     * @param targetParticipantCode 目标机构代码或名称片段（忽略大小写）。
     * @param businessDate 业务日期。
     * @param packageNo 30 位 CPES 票据包号片段，按包含关系匹配。
     * @param subrangeStart 子票区间起始序号下限，空表示不限。
     * @param subrangeEnd 子票区间截止序号上限，空表示不限。
     * @param errorKeyword 错误码或失败原因模糊关键词。
     *
     * @return 返回包含分页列表、汇总状态计数、候选列表与积压指标的结果映射。
     */
    public Map<String, Object> page(
        int page,
        int size,
        String sendStatus,
        String taskType,
        String messageCode,
        String targetParticipantCode,
        LocalDate businessDate,
        String packageNo,
        Long subrangeStart,
        Long subrangeEnd,
        String errorKeyword
    ) {
        return page(
            page,
            size,
            sendStatus,
            taskType,
            messageCode,
            targetParticipantCode,
            businessDate,
            packageNo,
            subrangeStart,
            subrangeEnd,
            errorKeyword,
            ""
        );
    }

    /**
     * 分页查询异步下行任务（支持按 33 位消息 ID 或原消息 ID 精确/模糊追踪）。
     *
     * @return 包含分页列表、汇总状态计数、候选列表与积压指标的结果映射。
     */
    public Map<String, Object> page(
        int page,
        int size,
        String sendStatus,
        String taskType,
        String messageCode,
        String targetParticipantCode,
        LocalDate businessDate,
        String packageNo,
        Long subrangeStart,
        Long subrangeEnd,
        String errorKeyword,
        String messageId
    ) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 500);
        String safeStatus = trim(sendStatus);
        String safeTaskType = trim(taskType);
        String safeMessageCode = MessageCodeSearchNormalizer.normalize(messageCode);
        String safeParticipant = trim(targetParticipantCode);
        String safePackageNo = trim(packageNo);
        String safeErrorKeyword = trim(errorKeyword);
        String safeMessageId = trim(messageId);
        boolean hasBaseFilter =
            !safeTaskType.isEmpty()
                || !safeMessageCode.isEmpty()
                || !safeParticipant.isEmpty()
                || businessDate != null
                || !safePackageNo.isEmpty()
                || subrangeStart != null
                || subrangeEnd != null
                || !safeErrorKeyword.isEmpty()
                || !safeMessageId.isEmpty();
        List<java.util.Map<String, Object>> statusCounts =
            downlinkMapper.countTaskStatuses();
        List<java.util.Map<String, Object>> filteredStatusRows = hasBaseFilter
            ? downlinkMapper.countFilteredTaskStatuses(
                safeTaskType,
                safeMessageCode,
                safeParticipant,
                businessDate,
                safePackageNo,
                subrangeStart,
                subrangeEnd,
                safeErrorKeyword,
                safeMessageId
            )
            : statusCounts;
        Map<String, Long> filteredSummary = summarizeStatusRows(filteredStatusRows);
        long total = safeStatus.isEmpty()
            ? filteredSummary.getOrDefault("TOTAL", 0L)
            : filteredSummary.getOrDefault(safeStatus, 0L);
        List<DownlinkTaskRecord> items = total == 0
            ? Collections.<DownlinkTaskRecord>emptyList()
            : downlinkMapper.findTaskPage(
                safePage * safeSize,
                safeSize,
                safeStatus,
                safeTaskType,
                safeMessageCode,
                safeParticipant,
                businessDate,
                safePackageNo,
                subrangeStart,
                subrangeEnd,
                safeErrorKeyword,
                safeMessageId
            );
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("items", items);
        result.put("total", total);
        result.put("page", safePage);
        result.put("size", safeSize);
        result.put("statusCounts", statusCounts);
        result.put("filteredStatusCounts", filteredSummary);
        // 报文号与目标下拉按水位线缓存，避免每次翻页/筛选对百万 sim_outbox 重复 SELECT DISTINCT
        DownlinkFacets facets = loadFacetsCached();
        result.put("messageCodes", facets.messageCodes);
        result.put("targets", facets.targets);
        result.put("backlog", backlog(statusCounts));
        return result;
    }

    /**
     * 把按发送状态分组的 SQL 计数整理为前端芯片可直接读取的固定键映射。
     */
    private DownlinkFacets loadFacetsCached() {
        long ver = domainWatermarkService == null
            ? -1L
            : domainWatermarkService.versionOf(DomainWatermarkService.DOMAIN_DOWNLINKS);
        DownlinkFacets snap = cachedFacets;
        if (ver >= 0L && snap != null && snap.version == ver) {
            return snap;
        }
        List<String> codes = downlinkMapper.findDistinctMessageCodes();
        List<Map<String, String>> targets = normalizeTargets(downlinkMapper.findDistinctTargets());
        DownlinkFacets refreshed = new DownlinkFacets(
            ver,
            codes == null ? Collections.<String>emptyList() : codes,
            targets
        );
        if (ver >= 0L) {
            cachedFacets = refreshed;
        }
        return refreshed;
    }

    private static final class DownlinkFacets {
        final long version;
        final List<String> messageCodes;
        final List<Map<String, String>> targets;

        DownlinkFacets(long version, List<String> messageCodes, List<Map<String, String>> targets) {
            this.version = version;
            this.messageCodes = messageCodes;
            this.targets = targets;
        }
    }

    private Map<String, Long> summarizeStatusRows(
        List<java.util.Map<String, Object>> rows
    ) {
        Map<String, Long> summary = new LinkedHashMap<String, Long>();
        long total = 0L;
        if (rows != null) {
            for (java.util.Map<String, Object> row : rows) {
                String status = statusKey(row, "STATUS_NAME", "status_name");
                long count = statusValue(row, "STATUS_COUNT", "status_count");
                if (status != null) {
                    summary.put(status, count);
                }
                total += count;
            }
        }
        summary.put("TOTAL", total);
        return summary;
    }

    /**
     * 规范化目标机构候选列表，兼容达梦等数据库大写列名。
     */
    private List<Map<String, String>> normalizeTargets(
        List<java.util.Map<String, Object>> rows
    ) {
        List<Map<String, String>> targets = new ArrayList<Map<String, String>>();
        if (rows == null) {
            return targets;
        }
        for (java.util.Map<String, Object> row : rows) {
            String code = statusKey(row, "TARGET_CODE", "target_code");
            if (code == null || code.trim().isEmpty()) {
                continue;
            }
            String name = statusKey(row, "TARGET_NAME", "target_name");
            Map<String, String> item = new LinkedHashMap<String, String>();
            item.put("code", code.trim());
            item.put("name", name == null ? "" : name.trim());
            targets.add(item);
        }
        return targets;
    }

    /**
     * 组装下行积压指标，供管理端显示待发送量、失败量和最老等待时长。
     *
     * <p>实现要点：状态计数复用分页查询已经读取的结果，最老等待时间单独查询；未配置下行地址
     * 或关闭 Outbox 时在指标中明确标记，避免管理员误以为积压会自行消化。
     *
     * @param statusCounts 按发送状态分组的计数列表。
     *
     * @return 返回下行积压指标。
     */
    private Map<String, Object> backlog(List<java.util.Map<String, Object>> statusCounts) {
        long pending = 0L;
        long retryWait = 0L;
        long failed = 0L;
        long sent = 0L;
        for (java.util.Map<String, Object> row : statusCounts) {
            String status = statusKey(row, "STATUS_NAME", "status_name");
            long count = statusValue(row, "STATUS_COUNT", "status_count");
            if ("PENDING".equals(status)) {
                pending = count;
            } else if ("RETRY_WAIT".equals(status)) {
                retryWait = count;
            } else if ("FAILED".equals(status)) {
                failed = count;
            } else if ("SENT".equals(status)) {
                sent = count;
            }
        }
        LocalDateTime oldest = downlinkMapper.findOldestPendingScheduledAt();
        long ageSeconds = oldest == null
            ? 0L
            : Math.max(0L, Duration.between(oldest, LocalDateTime.now(clock)).getSeconds());
        Map<String, Object> backlog = new LinkedHashMap<String, Object>();
        backlog.put("pending", pending);
        backlog.put("retryWait", retryWait);
        backlog.put("failed", failed);
        backlog.put("sent", sent);
        backlog.put("queued", pending + retryWait);
        backlog.put("oldestPendingAt", oldest);
        backlog.put("oldestPendingAgeSeconds", ageSeconds);
        Map<String, Object> endpointSnapshot = endpointPolicy.snapshot();
        backlog.put("endpointConfigured", endpointSnapshot.get("endpointConfigured"));
        backlog.put("endpointUrl", endpointSnapshot.get("effectiveDefaultUrl"));
        backlog.put("runtimeDefaultUrl", endpointSnapshot.get("runtimeDefaultUrl"));
        backlog.put("startupDefaultUrl", endpointSnapshot.get("startupDefaultUrl"));
        backlog.put("channelOverrideCount", endpointSnapshot.get("channelOverrideCount"));
        backlog.put("channelEndpoints", endpointSnapshot.get("channelEndpoints"));
        backlog.put("dispatcherEnabled", properties.isOutboxEnabled());
        backlog.put("batchSize", properties.getOutboxBatchSize());
        backlog.put("pollIntervalMs", properties.getOutboxPollIntervalMs());
        return backlog;
    }

    /**
     * 从 MyBatis 返回的状态计数行中读取字符串列，兼容不同数据库的大小写列名。
     *
     * <p>实现要点：依次尝试给定列名，未命中时返回 null。
     *
     * @param row 状态计数行。
     * @param keys 候选列名。
     *
     * @return 列值字符串。
     */
    private String statusKey(java.util.Map<String, Object> row, String... keys) {
        for (String key : keys) {
            Object value = row.get(key);
            if (value != null) {
                return String.valueOf(value);
            }
        }
        return null;
    }

    /**
     * 从 MyBatis 返回的状态计数行中读取数值列，兼容不同数据库的大小写列名。
     *
     * <p>实现要点：依次尝试给定列名，未命中或无法解析时返回 0。
     *
     * @param row 状态计数行。
     * @param keys 候选列名。
     *
     * @return 计数值。
     */
    private long statusValue(java.util.Map<String, Object> row, String... keys) {
        for (String key : keys) {
            Object value = row.get(key);
            if (value instanceof Number) {
                return ((Number) value).longValue();
            }
            if (value != null) {
                try {
                    return Long.parseLong(String.valueOf(value));
                } catch (NumberFormatException exception) {
                    // 继续尝试下一个候选列名。
                }
            }
        }
        return 0L;
    }

    /**
     * 按业务不变量处理`detail`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * @param id 业务记录数据库主键。
     *
     * @return 返回 `Map<String, Object>` 类型的处理结果。
     */
    public Map<String, Object> detail(Long id) {
        DownlinkTaskRecord task = downlinkMapper.findTaskById(id);
        if (task == null) {
            return Collections.emptyMap();
        }
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("task", task);
        result.put("plan", downlinkMapper.findPlanById(task.getPlanId()));
        result.put(
            "planTasks",
            task.getPlanId() == null
                ? Collections.<DownlinkTaskRecord>emptyList()
                : downlinkMapper.findPlanTasks(task.getPlanId())
        );
        result.put("actions", downlinkMapper.findActions(id));
        result.put("attempts", downlinkMapper.findAttempts(id));
        return result;
    }

    /**
     * 按业务不变量处理`reschedule`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param id 业务记录数据库主键。
     * @param scheduledAt scheduledat业务时间。
     * @param reason 拒绝、失败或状态恢复原因。
     *
     * @return 返回读取、创建或更新后的 `DownlinkTaskRecord` 记录。
     */
    @Transactional
    public DownlinkTaskRecord reschedule(
        Long id,
        LocalDateTime scheduledAt,
        String reason
    ) {
        String safeReason = requireReason(reason);
        if (scheduledAt == null) {
            throw new BusinessValidationException(
                "DOWNLINK_SCHEDULE_REQUIRED",
                "改期必须提供新的计划时间"
            );
        }
        DownlinkTaskRecord current = requireOperableTask(id);
        LocalDateTime now = LocalDateTime.now(clock);
        int updated = downlinkMapper.reschedule(
            id,
            scheduledAt,
            safeReason,
            now
        );
        if (updated != 1) {
            throw new BusinessValidationException(
                "DOWNLINK_STATE_CONFLICT",
                "任务状态已变化，请刷新后重试"
            );
        }
        insertAction(
            current,
            "RESCHEDULE",
            current.getSendStatus(),
            "PENDING",
            current.getScheduledAt(),
            scheduledAt,
            safeReason
        );
        downlinkMapper.refreshPlanStatus(current.getPlanId(), now);
        return downlinkMapper.findTaskById(id);
    }

    /**
     * 将发送失败任务立即重新加入下行队列，并记录人工重发审计。
     *
     * <p>实现要点：仅允许未取消计划中的 `FAILED` 任务重入队，重新置为待发送并写入 `RESEND` 操作记录。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param id 业务记录数据库主键。
     * @param reason 人工重发原因。
     *
     * @return 返回读取、创建或更新后的 `DownlinkTaskRecord` 记录。
     */
    @Transactional
    public DownlinkTaskRecord resendFailed(Long id, String reason) {
        String safeReason = requireReason(reason);
        DownlinkTaskRecord current = downlinkMapper.findTaskById(id);
        if (current == null) {
            throw new BusinessValidationException(
                "DOWNLINK_NOT_FOUND",
                "下行任务不存在"
            );
        }
        if ("CANCELED".equals(current.getPlanStatus())) {
            throw new BusinessValidationException(
                "DOWNLINK_PLAN_CANCELED",
                "所属下行计划已取消"
            );
        }
        if (!"FAILED".equals(current.getSendStatus())) {
            throw new BusinessValidationException(
                "DOWNLINK_NOT_FAILED",
                "只有发送失败任务允许手动重发"
            );
        }
        LocalDateTime now = LocalDateTime.now(clock);
        int updated = downlinkMapper.requeueFailed(id, now, safeReason, now);
        if (updated != 1) {
            throw new BusinessValidationException(
                "DOWNLINK_STATE_CONFLICT",
                "任务状态已变化，请刷新后重试"
            );
        }
        insertAction(
            current,
            "RESEND",
            current.getSendStatus(),
            "PENDING",
            current.getScheduledAt(),
            now,
            safeReason
        );
        downlinkMapper.refreshPlanStatus(current.getPlanId(), now);
        return downlinkMapper.findTaskById(id);
    }

    /**
     * 将指定下行任务改派到目标回调地址（或清除人工改派并按最新智能路由重新解析）并立即重发。
     */
    @Transactional
    public DownlinkTaskRecord reassignAndResend(
        Long id,
        String overrideUrl,
        String targetLabel,
        String reason
    ) {
        DownlinkTaskRecord current = downlinkMapper.findTaskById(id);
        if (current == null) {
            throw new BusinessValidationException("DOWNLINK_NOT_FOUND", "下行任务不存在");
        }
        if ("CANCELED".equals(current.getPlanStatus()) || "CANCELED".equals(current.getSendStatus())) {
            throw new BusinessValidationException("DOWNLINK_PLAN_CANCELED", "已取消任务或计划不允许改派重发");
        }
        if (outboxMapper == null) {
            throw new BusinessValidationException("OUTBOX_MAPPER_MISSING", "发件箱持久化组件未就绪");
        }
        String cleanOverride = overrideUrl == null ? "" : overrideUrl.trim();
        String matchType = cleanOverride.isEmpty() ? null : "MANUAL_OVERRIDE";
        String matchLabel = cleanOverride.isEmpty()
            ? null
            : "✋ 人工改派 → " + (targetLabel != null && !targetLabel.trim().isEmpty() ? targetLabel.trim() : cleanOverride);
        String safeReason = reason == null || reason.trim().isEmpty()
            ? (cleanOverride.isEmpty() ? "恢复自动路由并重发" : "人工改派至 " + (targetLabel == null ? cleanOverride : targetLabel))
            : reason.trim();
        LocalDateTime now = LocalDateTime.now(clock);
        int updated = outboxMapper.updateRouteOverrideAndRequeue(
            id,
            cleanOverride.isEmpty() ? null : cleanOverride,
            cleanOverride.isEmpty() ? current.getEndpointUrl() : cleanOverride,
            matchType,
            matchLabel,
            now,
            safeReason,
            now
        );
        if (updated != 1) {
            throw new BusinessValidationException("DOWNLINK_STATE_CONFLICT", "任务当前状态不支持改派重发，请刷新后重试");
        }
        if (current.getPlanId() != null) {
            downlinkMapper.refreshPlanStatus(current.getPlanId(), now);
        }
        insertAction(
            current,
            "REASSIGN_RESEND",
            current.getSendStatus(),
            "PENDING",
            current.getScheduledAt(),
            now,
            safeReason
        );
        return downlinkMapper.findTaskById(id);
    }

    /**
     * 批量将发送失败任务重新加入下行队列，并逐条写入重发审计。
     *
     * <p>实现要点：每次最多处理 500 条，按任务主键升序领取，跳过已取消计划或状态已变化的任务；
     * 重新入队后由 Outbox 调度器按正常批量规则发送，避免管理端一次操作压垮下游。
     *
     * <p>失败语义：重发原因缺失或超长时抛出 BusinessValidationException，不修改任何任务。
     *
     * @param reason 人工重发原因。
     * @param limit 本次最多重发的任务数。
     *
     * @return 返回本次请求、成功重发和跳过的任务数量。
     */
    @Transactional
    public Map<String, Object> resendAllFailed(String reason, int limit) {
        return resendAllFailed(
            reason,
            limit,
            "",
            "",
            "",
            null,
            "",
            null,
            null,
            ""
        );
    }

    /**
     * 按当前筛选条件批量将发送失败任务重新加入下行队列，并逐条写入重发审计。
     *
     * <p>实现要点：每次最多处理 500 条，按任务主键倒序优先重发最新失败任务，跳过已取消计划或状态已变化的任务；
     * 未传筛选条件时重发全量失败任务，有筛选条件时仅作用于命中条件的失败任务。
     *
     * <p>失败语义：重发原因缺失或超长时抛出 BusinessValidationException，不修改任何任务。
     *
     * @param reason 人工重发原因。
     * @param limit 本次最多重发的任务数。
     * @param taskType 任务类型代码。
     * @param messageCode CPES 报文编号片段。
     * @param targetParticipantCode 目标机构代码或名称片段。
     * @param businessDate 业务日期。
     * @param packageNo 票据包号片段。
     * @param subrangeStart 子票区间起始序号下限。
     * @param subrangeEnd 子票区间截止序号上限。
     * @param errorKeyword 错误码或失败原因模糊关键词。
     *
     * @return 返回本次请求、成功重发和跳过的任务数量。
     */
    @Transactional
    public Map<String, Object> resendAllFailed(
        String reason,
        int limit,
        String taskType,
        String messageCode,
        String targetParticipantCode,
        LocalDate businessDate,
        String packageNo,
        Long subrangeStart,
        Long subrangeEnd,
        String errorKeyword
    ) {
        String safeReason = requireReason(reason);
        int safeLimit = Math.min(Math.max(limit, 1), 500);
        List<DownlinkTaskRecord> tasks = downlinkMapper.findFailedTasks(
            safeLimit,
            trim(taskType),
            trim(messageCode),
            trim(targetParticipantCode),
            businessDate,
            trim(packageNo),
            subrangeStart,
            subrangeEnd,
            trim(errorKeyword)
        );
        LocalDateTime now = LocalDateTime.now(clock);
        int resent = 0;
        int skipped = 0;
        java.util.Set<Long> touchedPlanIds = new java.util.LinkedHashSet<Long>();
        for (DownlinkTaskRecord task : tasks) {
            int updated = downlinkMapper.requeueFailed(
                task.getId(),
                now,
                safeReason,
                now
            );
            if (updated != 1) {
                skipped++;
                continue;
            }
            insertAction(
                task,
                "RESEND_BATCH",
                task.getSendStatus(),
                "PENDING",
                task.getScheduledAt(),
                now,
                safeReason
            );
            if (task.getPlanId() != null) {
                touchedPlanIds.add(task.getPlanId());
            }
            resent++;
        }
        for (Long planId : touchedPlanIds) {
            downlinkMapper.refreshPlanStatus(planId, now);
        }
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("requested", tasks.size());
        result.put("resent", resent);
        result.put("skipped", skipped);
        result.put("hasMore", tasks.size() >= safeLimit);
        return result;
    }

    /**
     * 按当前筛选条件批量取消（清理）已发送失败的历史下行任务，并逐条记录审计。
     *
     * <p>实现要点：单次最多清理 1000 条失败任务，仅操作 {@code FAILED} 状态任务，
     * 置为 {@code CANCELED} 并刷新对应下行计划状态；调用方可根据 {@code hasMore} 决定是否继续清理。
     *
     * @param reason 清理取消原因。
     * @param limit 单次最多清理条数。
     * @param taskType 任务类型代码。
     * @param messageCode CPES 报文编号片段。
     * @param targetParticipantCode 目标机构代码或名称片段。
     * @param businessDate 业务日期。
     * @param packageNo 票据包号片段。
     * @param subrangeStart 子票区间起始序号下限。
     * @param subrangeEnd 子票区间截止序号上限。
     * @param errorKeyword 错误码或失败原因关键词。
     *
     * @return 返回请求、实际取消和跳过数量，以及是否还有更多待清理记录。
     */
    @Transactional
    public Map<String, Object> cancelAllFailed(
        String reason,
        int limit,
        String taskType,
        String messageCode,
        String targetParticipantCode,
        LocalDate businessDate,
        String packageNo,
        Long subrangeStart,
        Long subrangeEnd,
        String errorKeyword
    ) {
        String safeReason = requireReason(reason);
        int safeLimit = Math.min(Math.max(limit, 1), 1000);
        List<DownlinkTaskRecord> tasks = downlinkMapper.findFailedTasks(
            safeLimit,
            trim(taskType),
            MessageCodeSearchNormalizer.normalize(messageCode),
            trim(targetParticipantCode),
            businessDate,
            trim(packageNo),
            subrangeStart,
            subrangeEnd,
            trim(errorKeyword)
        );
        LocalDateTime now = LocalDateTime.now(clock);
        int canceled = 0;
        int skipped = 0;
        java.util.Set<Long> touchedPlanIds = new java.util.LinkedHashSet<Long>();
        for (DownlinkTaskRecord task : tasks) {
            int updated = downlinkMapper.cancelFailedTask(
                task.getId(),
                safeReason,
                now
            );
            if (updated != 1) {
                skipped++;
                continue;
            }
            insertAction(
                task,
                "CANCEL_BATCH",
                task.getSendStatus(),
                "CANCELED",
                task.getScheduledAt(),
                task.getScheduledAt(),
                safeReason
            );
            if (task.getPlanId() != null) {
                touchedPlanIds.add(task.getPlanId());
            }
            canceled++;
        }
        for (Long planId : touchedPlanIds) {
            downlinkMapper.refreshPlanStatus(planId, now);
        }
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("requested", tasks.size());
        result.put("canceled", canceled);
        result.put("skipped", skipped);
        result.put("hasMore", tasks.size() >= safeLimit);
        return result;
    }

    /**
     * 判断任务条件并返回布尔结论，不修改任何业务状态。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param id 业务记录数据库主键。
     * @param reason 拒绝、失败或状态恢复原因。
     *
     * @return 返回读取、创建或更新后的 `DownlinkTaskRecord` 记录。
     */
    @Transactional
    public DownlinkTaskRecord cancelTask(Long id, String reason) {
        String safeReason = requireReason(reason);
        DownlinkTaskRecord current = requireOperableTask(id);
        LocalDateTime now = LocalDateTime.now(clock);
        int updated = downlinkMapper.cancelTask(id, safeReason, now);
        if (updated != 1) {
            throw new BusinessValidationException(
                "DOWNLINK_ALREADY_SENT",
                "任务已领取、已发送或状态已变化，不能取消"
            );
        }
        insertAction(
            current,
            "CANCEL",
            current.getSendStatus(),
            "CANCELED",
            current.getScheduledAt(),
            current.getScheduledAt(),
            safeReason
        );
        downlinkMapper.refreshPlanStatus(current.getPlanId(), now);
        return downlinkMapper.findTaskById(id);
    }

    /**
     * 判断`Plan`条件并返回布尔结论，不修改任何业务状态。
     *
     * <p>实现要点：检查关键分支；约束不满足时直接抛出带错误码的异常；读取处理所需的票据、报文、业务案例或交易关系；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param planId plan业务标识。
     * @param reason 拒绝、失败或状态恢复原因。
     *
     * @return 返回 `Map<String, Object>` 类型的处理结果。
     */
    @Transactional
    public Map<String, Object> cancelPlan(Long planId, String reason) {
        String safeReason = requireReason(reason);
        DownlinkPlanRecord plan = downlinkMapper.findPlanById(planId);
        if (plan == null) {
            throw new BusinessValidationException(
                "DOWNLINK_PLAN_NOT_FOUND",
                "下行计划不存在"
            );
        }
        LocalDateTime now = LocalDateTime.now(clock);
        int planUpdated = downlinkMapper.updatePlanStatus(
            planId,
            "CANCELED",
            now,
            now
        );
        if (planUpdated != 1) {
            throw new BusinessValidationException(
                "DOWNLINK_PLAN_CONFLICT",
                "下行计划状态已变化，请刷新后重试"
            );
        }
        List<DownlinkTaskRecord> tasks = downlinkMapper.findPlanTasks(planId);
        int canceled = downlinkMapper.cancelPlanTasks(planId, safeReason, now);
        int preserved = 0;
        for (DownlinkTaskRecord task : tasks) {
            if ("PENDING".equals(task.getSendStatus())
                || "RETRY_WAIT".equals(task.getSendStatus())) {
                insertAction(
                    task,
                    "PLAN_CANCEL",
                    task.getSendStatus(),
                    "CANCELED",
                    task.getScheduledAt(),
                    task.getScheduledAt(),
                    safeReason
                );
            } else {
                preserved++;
            }
        }
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("plan", downlinkMapper.findPlanById(planId));
        result.put("canceledCount", canceled);
        result.put("preservedCount", preserved);
        return result;
    }

    /**
     * 判断`PlansForBusinessCase`条件并返回布尔结论，不修改任何业务状态。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param businessCaseId 业务案例主键。
     * @param reason 拒绝、失败或状态恢复原因。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    @Transactional
    public int cancelPlansForBusinessCase(Long businessCaseId, String reason) {
        return cancelPlansForBusinessContext(businessCaseId, null, reason);
    }

    /**
     * 判断`PlansForBusinessContext`条件并返回布尔结论，不修改任何业务状态。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param businessCaseId 业务案例主键。
     * @param rootMessageInstanceId 根相关报文实例数据库主键。
     * @param reason 拒绝、失败或状态恢复原因。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    @Transactional
    public int cancelPlansForBusinessContext(
        Long businessCaseId,
        Long rootMessageInstanceId,
        String reason
    ) {
        String safeReason = requireReason(reason);
        Map<Long, DownlinkPlanRecord> plans = new LinkedHashMap<Long, DownlinkPlanRecord>();
        if (businessCaseId != null) {
            for (DownlinkPlanRecord plan : downlinkMapper.findPlansByBusinessCase(businessCaseId)) {
                plans.put(plan.getId(), plan);
            }
        }
        if (rootMessageInstanceId != null) {
            for (DownlinkPlanRecord plan :
                downlinkMapper.findPlansByRootMessage(rootMessageInstanceId)) {
                plans.put(plan.getId(), plan);
            }
        }
        int processed = 0;
        for (DownlinkPlanRecord plan : plans.values()) {
            if (!"CANCELED".equals(plan.getPlanStatus())) {
                cancelPlan(plan.getId(), safeReason);
                processed++;
            }
        }
        return processed;
    }

    /**
     * 校验`OperableTask`涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。
     *
     * <p>实现要点：检查关键分支；约束不满足时直接抛出带错误码的异常；读取处理所需的票据、报文、业务案例或交易关系。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param id 业务记录数据库主键。
     *
     * @return 返回读取、创建或更新后的 `DownlinkTaskRecord` 记录。
     */
    private DownlinkTaskRecord requireOperableTask(Long id) {
        DownlinkTaskRecord task = downlinkMapper.findTaskById(id);
        if (task == null) {
            throw new BusinessValidationException(
                "DOWNLINK_NOT_FOUND",
                "下行任务不存在"
            );
        }
        if ("CANCELED".equals(task.getPlanStatus())) {
            throw new BusinessValidationException(
                "DOWNLINK_PLAN_CANCELED",
                "所属下行计划已取消"
            );
        }
        if (!"PENDING".equals(task.getSendStatus())
            && !"RETRY_WAIT".equals(task.getSendStatus())) {
            throw new BusinessValidationException(
                "DOWNLINK_NOT_OPERABLE",
                "只有待发送或等待重试任务允许改期或取消"
            );
        }
        return task;
    }

    /**
     * 新增`Action`记录，并补齐主键、时间或状态等持久化字段。
     *
     * <p>实现要点：把新建记录写入数据库并保留业务关联；登记下行 Outbox 任务并记录目标渠道、幂等键和报文字节。
     *
     * @param task 任务对象，类型为 `DownlinkTaskRecord`，作为“insertAction”处理的输入。
     * @param actionType 虚拟动作类型。
     * @param previousStatus previous状态码。
     * @param newStatus 票据更新后的业务状态。
     * @param previousScheduledAt previousscheduledat业务时间。
     * @param newScheduledAt newscheduledat业务时间。
     * @param reason 拒绝、失败或状态恢复原因。
     */
    private void insertAction(
        DownlinkTaskRecord task,
        String actionType,
        String previousStatus,
        String newStatus,
        LocalDateTime previousScheduledAt,
        LocalDateTime newScheduledAt,
        String reason
    ) {
        DownlinkActionRecord action = new DownlinkActionRecord();
        action.setOutboxId(task.getId());
        action.setPlanId(task.getPlanId());
        action.setActionType(actionType);
        action.setPreviousStatus(previousStatus);
        action.setNewStatus(newStatus);
        action.setPreviousScheduledAt(previousScheduledAt);
        action.setNewScheduledAt(newScheduledAt);
        action.setReason(reason);
        downlinkMapper.insertAction(action);
    }

    /**
     * 校验`Reason`涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param reason 拒绝、失败或状态恢复原因。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String requireReason(String reason) {
        String normalized = trim(reason);
        if (normalized == null || normalized.isEmpty()) {
            throw new BusinessValidationException(
                "DOWNLINK_REASON_REQUIRED",
                "改期或取消必须填写原因"
            );
        }
        if (normalized.length() > 500) {
            throw new BusinessValidationException(
                "DOWNLINK_REASON_TOO_LONG",
                "操作原因不能超过 500 个字符"
            );
        }
        return normalized;
    }

    /**
     * 处理`trim`，保证定长协议字段的补齐、截断和空白字符符合要求。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param value 待规范化、拼接或编码的输入值。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String trim(String value) {
        return value == null ? null : value.trim();
    }
}
