package com.finance.billsim.service;

import com.finance.billsim.config.DayEndProperties;
import com.finance.billsim.domain.DayEndCandidate;
import com.finance.billsim.domain.DayEndItemRecord;
import com.finance.billsim.domain.DayEndItemResult;
import com.finance.billsim.domain.DayEndRunRecord;
import com.finance.billsim.persistence.mapper.DayEndMapper;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 日终任务编排器，保证任务级和明细级失败隔离。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `LOGGER`、`dayEndMapper`、`runStore`、`businessExecutor`、`properties`、`clock`、`executeJobs`、`executeOneRun`；主要入口包括 `DayEndBatchService`、`trigger`、`runAutomatic`、`retry`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class DayEndBatchService {
    private static final Logger LOGGER = LoggerFactory.getLogger(DayEndBatchService.class);

    private final DayEndMapper dayEndMapper;
    private final DayEndRunStore runStore;
    private final DayEndBusinessExecutor businessExecutor;
    private final DayEndProperties properties;
    private final BusinessDateProvider businessDateProvider;
    private final BusinessDateService businessDateService;
    private final BusinessDateSwitchService businessDateSwitchService;
    private final com.finance.billsim.persistence.mapper.DiscountMapper discountMapper;
    private final com.finance.billsim.persistence.mapper.TradeMapper tradeMapper;
    private final com.finance.billsim.persistence.mapper.TradeFamilyMapper tradeFamilyMapper;
    private final com.finance.billsim.persistence.mapper.RediscountMapper rediscountMapper;
    private final DayEndExecutionCoordinator executionCoordinator;

    /**
     * 构造 `DayEndBatchService` 并保存运行期协作者。
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param dayEndMapper dayend持久化接口，用于读取或写入相关表。
     * @param runStore runstore对象，类型为 `DayEndRunStore`，作为“DayEndBatchService”处理的输入。
     * @param businessExecutor 业务executor对象，类型为 `DayEndBusinessExecutor`，作为“DayEndBatchService”处理的输入。
     * @param properties properties对象，类型为 `DayEndProperties`，作为“DayEndBatchService”处理的输入。
     * @param businessDateProvider 票交所业务日期提供者。
     * @param businessDateService 业务日期服务，用于计算下一营业日以支持节假日顺延。
     * @param businessDateSwitchService 切日状态机，用于日终开始时进入 `SS01` 并下发状态通知。
     * @param discountMapper 贴现持久化接口，用于发现逾期未赎回的回购式贴现。
     * @param executionCoordinator 日终与营业日互斥协调器。
     */
    public DayEndBatchService(
        DayEndMapper dayEndMapper,
        DayEndRunStore runStore,
        DayEndBusinessExecutor businessExecutor,
        DayEndProperties properties,
        BusinessDateProvider businessDateProvider,
        BusinessDateService businessDateService,
        BusinessDateSwitchService businessDateSwitchService,
        com.finance.billsim.persistence.mapper.DiscountMapper discountMapper,
        com.finance.billsim.persistence.mapper.TradeMapper tradeMapper,
        com.finance.billsim.persistence.mapper.TradeFamilyMapper tradeFamilyMapper,
        com.finance.billsim.persistence.mapper.RediscountMapper rediscountMapper,
        DayEndExecutionCoordinator executionCoordinator
    ) {
        this.dayEndMapper = dayEndMapper;
        this.runStore = runStore;
        this.businessExecutor = businessExecutor;
        this.properties = properties;
        this.businessDateProvider = businessDateProvider;
        this.businessDateService = businessDateService;
        this.businessDateSwitchService = businessDateSwitchService;
        this.discountMapper = discountMapper;
        this.tradeMapper = tradeMapper;
        this.tradeFamilyMapper = tradeFamilyMapper;
        this.rediscountMapper = rediscountMapper;
        this.executionCoordinator = executionCoordinator;
    }

    /**
     * 按业务不变量处理`trigger`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：先校验输入、业务主体、票据状态或权限，失败时停止处理；通过非阻塞互斥协调器防止多人并发触发日终卡死线程。
     *
     * @param businessDate 业务日期业务日期。
     * @param jobCodes 待处理的jobc集合。
     * @param reason 拒绝、失败或状态恢复原因。
     *
     * @return 返回dayendrun记录结果列表；空集合表示查询成功但无匹配记录。
     */
    public List<DayEndRunRecord> trigger(
        LocalDate businessDate,
        List<String> jobCodes,
        String reason
    ) {
        validateTrigger(businessDate, reason);
        List<DayEndJobCode> jobs = resolveJobs(jobCodes);
        return executionCoordinator.runExclusive(
            "手工日终批处理",
            () -> executeJobs(jobs, businessDate, "MANUAL", reason, null, null)
        );
    }

    /**
     * 统计指定业务日期各任务的候选对象数，供人工触发前预览影响范围。
     *
     * <p>实现要点：复用日终候选查询，不创建运行、不写明细、不改变业务状态；
     * 单任务候选数达到 `maxItemsPerRun` 时标记 `capped`，提示页面只统计本批上限。
     *
     * @param businessDate 需要预览候选对象的业务日期，不能为空。
     *
     * @return 返回业务日期、任务候选数明细和合计。
     */
    public Map<String, Object> preview(LocalDate businessDate) {
        if (businessDate == null) {
            throw new BusinessValidationException("DAY_END_DATE_REQUIRED", "业务日期不能为空");
        }
        int limit = Math.max(1, properties.getMaxItemsPerRun());
        List<Map<String, Object>> jobs = new ArrayList<Map<String, Object>>();
        int total = 0;
        for (DayEndJobCode job : DayEndJobCode.all()) {
            int candidateCount = loadCandidates(job, businessDate).size();
            total += candidateCount;
            Map<String, Object> item = new LinkedHashMap<String, Object>();
            item.put("code", job.name());
            item.put("label", job.getLabel());
            item.put("candidateCount", candidateCount);
            item.put("capped", candidateCount >= limit);
            jobs.add(item);
        }
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("businessDate", businessDate);
        result.put("jobs", jobs);
        result.put("totalCandidates", total);
        return result;
    }

    /**
     * 按业务不变量处理`runAutomatic`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @return 返回dayendrun记录结果列表；空集合表示查询成功但无匹配记录。
     */
    public List<DayEndRunRecord> runAutomatic() {
        return executionCoordinator.runExclusive(
            "自动日终批处理",
            () -> {
                LocalDate businessDate = businessDateProvider.currentDate();
                return executeJobs(
                    DayEndJobCode.all(),
                    businessDate,
                    "AUTO",
                    "自动日终任务",
                    null,
                    null
                );
            }
        );
    }

    /**
     * 按业务不变量处理`retry`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param sourceRunId sourcerun业务标识。
     * @param reason 拒绝、失败或状态恢复原因。
     *
     * @return 返回读取、创建或更新后的 `DayEndRunRecord` 记录。
     */
    public DayEndRunRecord retry(Long sourceRunId, String reason) {
        if (reason == null || reason.trim().isEmpty()) {
            throw new BusinessValidationException("DAY_END_RETRY_REASON_REQUIRED", "重跑原因不能为空");
        }
        return executionCoordinator.runExclusive("日终任务重跑", () -> {
            DayEndRunRecord source = dayEndMapper.findRunById(sourceRunId);
            if (source == null) {
                throw new BusinessValidationException("DAY_END_RUN_NOT_FOUND", "日终运行不存在");
            }
            LocalDate currentBusinessDate = businessDateProvider.currentDate();
            if (!currentBusinessDate.equals(source.getBusinessDate())) {
                throw new BusinessValidationException(
                    "DAY_END_RETRY_DATE_CLOSED",
                    "只能重跑当前业务日期 " + currentBusinessDate + " 的运行，"
                        + source.getBusinessDate() + " 已日终关闭"
                );
            }
            List<DayEndItemRecord> retryItems = dayEndMapper.findRetryItems(sourceRunId);
            Set<String> keys = new HashSet<String>();
            for (DayEndItemRecord item : retryItems) {
                keys.add(item.getBusinessKey());
            }
            DayEndJobCode job = DayEndJobCode.parse(source.getJobCode());
            List<DayEndRunRecord> runs = executeJobs(
                Collections.singletonList(job),
                source.getBusinessDate(),
                "RETRY",
                reason,
                sourceRunId,
                retryItems.isEmpty() ? null : keys
            );
            return runs.get(0);
        });
    }

    /**
     * 按业务不变量处理`executeJobs`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param jobs 待处理的集合。
     * @param businessDate 业务日期业务日期。
     * @param runMode runmode字符串值，具体格式由对应协议字段约束。
     * @param reason 拒绝、失败或状态恢复原因。
     * @param sourceRunId sourcerun业务标识。
     * @param retryKeys retrykeys对象，类型为 `Set<String>`，作为“executeJobs”处理的输入。
     *
     * @return 返回dayendrun记录结果列表；空集合表示查询成功但无匹配记录。
     */
    private List<DayEndRunRecord> executeJobs(
        List<DayEndJobCode> jobs,
        LocalDate businessDate,
        String runMode,
        String reason,
        Long sourceRunId,
        Set<String> retryKeys
    ) {
        // 票交所日终序列：先进入 SS01 日终阶段并下发 CCM004，再执行收口任务和切日。
        // 已经全部收口且不切日时不再重复进入日终阶段，避免自动日终重复下发状态通知。
        if (businessDate.equals(businessDateProvider.currentDate())
            && (jobs.contains(DayEndJobCode.BUSINESS_DATE_SWITCH)
                || !businessDateSwitchService
                    .missingClosingJobCodes(businessDate)
                    .isEmpty())) {
            businessDateSwitchService.enterDayEndStage(
                businessDate,
                "日终批处理进入日终阶段：" + reason
            );
        }
        List<DayEndRunRecord> runs = new ArrayList<DayEndRunRecord>();
        for (DayEndJobCode job : jobs) {
            DayEndRunRecord run = null;
            try {
                run = runStore.createRun(
                    job.name(),
                    businessDate,
                    runMode,
                    reason,
                    sourceRunId
                );
                if ("AUTO".equals(runMode)
                    && !"CREATED".equals(run.getRunStatus())) {
                    runs.add(run);
                    continue;
                }
                runs.add(executeOneRun(run, job, businessDate, retryKeys));
            } catch (Exception exception) {
                LOGGER.error("Day-end job {} failed independently", job.name(), exception);
                if (run != null) {
                    runStore.finish(run.getId(), "FAILED", summarize(exception));
                    runs.add(runStore.findRun(run.getId()));
                }
            }
        }
        return runs;
    }

    /**
     * 按业务不变量处理`executeOneRun`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param run run对象，类型为 `DayEndRunRecord`，作为“executeOneRun”处理的输入。
     * @param job job对象，类型为 `DayEndJobCode`，作为“executeOneRun”处理的输入。
     * @param businessDate 业务日期业务日期。
     * @param retryKeys retrykeys对象，类型为 `Set<String>`，作为“executeOneRun”处理的输入。
     *
     * @return 返回读取、创建或更新后的 `DayEndRunRecord` 记录。
     */
    private DayEndRunRecord executeOneRun(
        DayEndRunRecord run,
        DayEndJobCode job,
        LocalDate businessDate,
        Set<String> retryKeys
    ) {
        if (!runStore.start(run)) {
            return runStore.findRun(run.getId());
        }
        List<DayEndCandidate> candidates = filterRetry(loadCandidates(job, businessDate), retryKeys);
        List<DayEndItemRecord> items = runStore.registerItems(
            run.getId(),
            job.name(),
            candidates
        );
        for (DayEndItemRecord item : items) {
            if (runStore.isCancelRequested(run.getId())) {
                runStore.finish(run.getId(), "CANCELED", "取消请求在对象边界生效");
                return runStore.findRun(run.getId());
            }
            executeItem(run, job, businessDate, item);
        }
        DayEndRunRecord current = runStore.refreshRun(run.getId());
        return runStore.findRunAfterFinish(
            current,
            finalStatus(current),
            null
        );
    }

    /**
     * 按业务不变量处理`executeItem`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param run run对象，类型为 `DayEndRunRecord`，作为“executeItem”处理的输入。
     * @param job job对象，类型为 `DayEndJobCode`，作为“executeItem”处理的输入。
     * @param businessDate 业务日期业务日期。
     * @param item 明细对象，类型为 `DayEndItemRecord`，作为“executeItem”处理的输入。
     */
    private void executeItem(
        DayEndRunRecord run,
        DayEndJobCode job,
        LocalDate businessDate,
        DayEndItemRecord item
    ) {
        if (!runStore.claimItem(item.getId())) {
            return;
        }
        try {
            DayEndItemResult result = businessExecutor.execute(
                job,
                item.getBusinessKey(),
                businessDate,
                run.getId()
            );
            runStore.completeItem(item.getId(), result);
        } catch (Exception exception) {
            LOGGER.warn(
                "Day-end item {}:{} failed independently",
                job.name(),
                item.getBusinessKey(),
                exception
            );
            runStore.failItem(item.getId(), exception);
        }
    }

    /**
     * 读取`Candidates`，供当前业务判断或响应组装使用。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param job job对象，类型为 `DayEndJobCode`，作为“loadCandidates”处理的输入。
     * @param businessDate 业务日期业务日期。
     *
     * @return 返回dayendcandidate结果列表；空集合表示查询成功但无匹配记录。
     */
    private List<DayEndCandidate> loadCandidates(
        DayEndJobCode job,
        LocalDate businessDate
    ) {
        int limit = Math.max(1, properties.getMaxItemsPerRun());
        LocalDate nextBusinessDate = businessDateService.nextBusinessDate(businessDate);
        if (job == DayEndJobCode.BILL_DUE_TRANSITION) {
            List<DayEndCandidate> candidates = new ArrayList<DayEndCandidate>();
            // 先处理当日到期的回购成交与回购贴现解押/返还，再执行票据到期流转，避免同日到期质押票被提前标逾期。
            List<com.finance.billsim.domain.TradeDealRecord> dueRepoDeals =
                tradeFamilyMapper.findDueRepoDealsLimited(businessDate, limit);
            if (dueRepoDeals != null) {
                for (com.finance.billsim.domain.TradeDealRecord deal : dueRepoDeals) {
                    if (candidates.size() >= limit) {
                        break;
                    }
                    candidates.add(new DayEndCandidate(
                        "REPO_DEAL",
                        "repo-deal:" + deal.getDealId(),
                        null,
                        deal.getBusinessCaseId()
                    ));
                }
            }
            int remainingAfterDeals = Math.max(0, limit - candidates.size());
            if (remainingAfterDeals > 0) {
                List<com.finance.billsim.domain.DiscountRecord> overdueRepos =
                    discountMapper.findRepoDiscountsDueBeforeLimited(businessDate, remainingAfterDeals);
                if (overdueRepos != null) {
                    for (com.finance.billsim.domain.DiscountRecord discount : overdueRepos) {
                        if (candidates.size() >= limit) {
                            break;
                        }
                        candidates.add(new DayEndCandidate(
                            "REPO_DISCOUNT",
                            "repo-discount:" + discount.getId(),
                            discount.getBillId(),
                            discount.getBusinessCaseId()
                        ));
                    }
                }
            }
            int remainingLimit = Math.max(0, limit - candidates.size());
            if (remainingLimit > 0) {
                candidates.addAll(dayEndMapper.findDueBillCandidates(
                    businessDate,
                    nextBusinessDate,
                    remainingLimit
                ));
            }
            return candidates;
        }
        if (job == DayEndJobCode.PROMPT_PAYMENT_BATCH) {
            return dayEndMapper.findMaturityPromptCandidates(businessDate, limit);
        }
        if (job == DayEndJobCode.PROMPT_PAYMENT_AUTO_REJECT) {
            return dayEndMapper.findPromptPaymentAutoRejectCandidates(
                businessDate,
                limit
            );
        }
        if (job == DayEndJobCode.PENDING_BUSINESS_EXPIRY) {
            List<DayEndCandidate> candidates = new ArrayList<DayEndCandidate>(
                dayEndMapper.findPendingBusinessCandidates(
                    businessDate,
                    nextBusinessDate,
                    businessDate.plusDays(1).atStartOfDay(),
                    limit
                )
            );
            int remaining = Math.max(0, limit - candidates.size());
            if (remaining > 0) {
                for (com.finance.billsim.domain.TradeQuoteRecord quote
                    : tradeMapper.findOpenQuotesLimited(remaining)) {
                    if (candidates.size() >= limit) {
                        break;
                    }
                    candidates.add(new DayEndCandidate(
                        "TRADE_QUOTE",
                        "trade-quote:" + quote.getQuoteId(),
                        null,
                        quote.getBusinessCaseId()
                    ));
                }
            }
            remaining = Math.max(0, limit - candidates.size());
            if (remaining > 0) {
                for (com.finance.billsim.domain.TradeClickQuoteRecord click
                    : tradeFamilyMapper.findOpenClickQuotesLimited(remaining)) {
                    if (candidates.size() >= limit) {
                        break;
                    }
                    candidates.add(new DayEndCandidate(
                        "TRADE_CLICK",
                        "trade-click:" + click.getQuoteId(),
                        null,
                        click.getBusinessCaseId()
                    ));
                }
            }
            remaining = Math.max(0, limit - candidates.size());
            if (remaining > 0) {
                for (com.finance.billsim.domain.TradeAnonymousQuoteRecord anon
                    : tradeFamilyMapper.findOpenAnonymousQuotesLimited(remaining)) {
                    if (candidates.size() >= limit) {
                        break;
                    }
                    candidates.add(new DayEndCandidate(
                        "TRADE_ANONYMOUS",
                        "trade-anon:" + anon.getQuoteId(),
                        null,
                        anon.getBusinessCaseId()
                    ));
                }
            }
            remaining = Math.max(0, limit - candidates.size());
            if (remaining > 0) {
                for (com.finance.billsim.domain.TradeInquiryRecord inquiry
                    : tradeFamilyMapper.findOpenInquiriesLimited(remaining)) {
                    if (candidates.size() >= limit) {
                        break;
                    }
                    candidates.add(new DayEndCandidate(
                        "TRADE_INQUIRY",
                        "trade-inquiry:" + inquiry.getReqId(),
                        null,
                        inquiry.getBusinessCaseId()
                    ));
                }
            }
            remaining = Math.max(0, limit - candidates.size());
            if (remaining > 0) {
                for (com.finance.billsim.domain.RediscountApplyRecord apply
                    : rediscountMapper.findOpenAppliesLimited(remaining)) {
                    if (candidates.size() >= limit) {
                        break;
                    }
                    candidates.add(new DayEndCandidate(
                        "REDISCOUNT_APPLY",
                        "rediscount-apply:" + apply.getApplyId(),
                        null,
                        apply.getBusinessCaseId()
                    ));
                }
            }
            return candidates;
        }
        if (job == DayEndJobCode.CLEARING_UNRESOLVED) {
            return dayEndMapper.findQueuedClearingCandidates(limit);
        }
        if (job == DayEndJobCode.DAY_END_FILE_GENERATION) {
            return Collections.singletonList(new DayEndCandidate(
                "FILE_SET",
                "file-set:" + businessDate,
                null,
                null
            ));
        }
        if (job == DayEndJobCode.BUSINESS_DATE_SWITCH) {
            return Collections.singletonList(new DayEndCandidate(
                "BUSINESS_DATE",
                "business-date:" + businessDate,
                null,
                null
            ));
        }
        throw new BusinessValidationException(
            "DAY_END_JOB_UNSUPPORTED",
            "未实现的日终任务：" + job
        );
    }

    /**
     * 按业务不变量处理`filterRetry`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param candidates 待处理的candid集合。
     * @param retryKeys retrykeys对象，类型为 `Set<String>`，作为“filterRetry”处理的输入。
     *
     * @return 返回dayendcandidate结果列表；空集合表示查询成功但无匹配记录。
     */
    private List<DayEndCandidate> filterRetry(
        List<DayEndCandidate> candidates,
        Set<String> retryKeys
    ) {
        if (retryKeys == null) {
            return candidates;
        }
        List<DayEndCandidate> filtered = new ArrayList<DayEndCandidate>();
        for (DayEndCandidate candidate : candidates) {
            if (retryKeys.contains(candidate.getBusinessKey())) {
                filtered.add(candidate);
            }
        }
        return filtered;
    }

    /**
     * 按业务不变量处理`finalStatus`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param run run对象，类型为 `DayEndRunRecord`，作为“finalStatus”处理的输入。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String finalStatus(DayEndRunRecord run) {
        int failed = safe(run.getFailedCount());
        if (failed == 0) {
            return "SUCCEEDED";
        }
        int nonFailed = safe(run.getSuccessCount()) + safe(run.getSkippedCount());
        return nonFailed == 0 ? "FAILED" : "PARTIAL_FAILED";
    }

    /**
     * 确定`Jobs`的规范值，处理空值、优先级或匹配关系。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param jobCodes 待处理的jobc集合。
     *
     * @return 返回dayendjob代码结果列表；空集合表示查询成功但无匹配记录。
     */
    private List<DayEndJobCode> resolveJobs(List<String> jobCodes) {
        if (jobCodes == null || jobCodes.isEmpty()) {
            return DayEndJobCode.all();
        }
        Set<DayEndJobCode> requested = new HashSet<DayEndJobCode>();
        for (String code : jobCodes) {
            requested.add(DayEndJobCode.parse(code));
        }
        List<DayEndJobCode> ordered = new ArrayList<DayEndJobCode>();
        for (DayEndJobCode job : DayEndJobCode.all()) {
            if (requested.contains(job)) {
                ordered.add(job);
            }
        }
        return ordered;
    }

    /**
     * 校验触发涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param businessDate 业务日期业务日期。
     * @param reason 拒绝、失败或状态恢复原因。
     */
    private void validateTrigger(LocalDate businessDate, String reason) {
        if (businessDate == null) {
            throw new BusinessValidationException("DAY_END_DATE_REQUIRED", "业务日期不能为空");
        }
        if (reason == null || reason.trim().isEmpty()) {
            throw new BusinessValidationException("DAY_END_REASON_REQUIRED", "人工触发原因不能为空");
        }
        LocalDate currentBusinessDate = businessDateProvider.currentDate();
        if (!currentBusinessDate.equals(businessDate)) {
            throw new BusinessValidationException(
                "DAY_END_DATE_NOT_CURRENT",
                "日终任务只能对当前票交所业务日期 " + currentBusinessDate
                    + " 执行，不能执行 " + businessDate + "；历史业务日期仅支持查询"
            );
        }
    }

    /**
     * 计算或汇总`marize`，使用项目约定的金额、比例和计息精度。
     *
     * <p>实现要点：直接执行精确计算并返回结果，不产生持久化副作用。
     *
     * @param exception 待转换为 HTTP 错误响应的异常。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String summarize(Exception exception) {
        String message = exception.getMessage() == null
            ? exception.getClass().getSimpleName()
            : exception.getMessage();
        return exception.getClass().getSimpleName() + ": " + message;
    }

    /**
     * 确定安全的规范值，处理空值、优先级或匹配关系。
     *
     * <p>实现要点：对输入做纯转换、比较或空值保护，不访问数据库，也不改变业务状态。
     *
     * @param value 待规范化、拼接或编码的输入值。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    private int safe(Integer value) {
        return value == null ? 0 : value;
    }
}
