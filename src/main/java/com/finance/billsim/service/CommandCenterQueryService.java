package com.finance.billsim.service;

import com.finance.billsim.config.BusinessWindowPolicy;
import com.finance.billsim.config.InboundValidationPolicy;
import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BusinessChannelRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import com.finance.billsim.persistence.mapper.CommandCenterMapper;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

/**
 * 指挥大屏只读聚合、CPES 协议全景周期表与单票血缘星图组装服务。
 *
 * <p><b>职责契约：</b>只读查询并聚合报文吞吐、票据规模、清算金额、拓扑渠道状态、
 * 协议覆盖度矩阵、拦截错误排行、系统资源快照与单票拆分血缘树；不修改任何业务状态。
 * <p><b>结构说明：</b>对大屏高频轮询快照提供 3 秒内存缓存，避免多终端同时大屏展示时
 * 对数据库形成重复聚合压力；所有 SQL 返回的 Map 键均按大小写无关读取，兼容 PostgreSQL、
 * 达梦 DM8 与 GaussDB。
 * <p><b>关键不变量：</b>任何单项非核心统计异常不得导致整个大屏不可用；时间趋势分桶在 Java 侧
 * 完成，杜绝数据库方言日期函数依赖。
 */
@Service
public class CommandCenterQueryService {
    private static final long SNAPSHOT_CACHE_MILLIS = 5000L;
    private static final int TREND_MINUTES = 60;
    private static final int MAX_TREND_ROWS = 4000;
    private static final int MAX_TOPOLOGY_CHANNELS = 8;
    private static final DateTimeFormatter MINUTE_LABEL = DateTimeFormatter.ofPattern("HH:mm");

    /** 除 59 个已注册入站处理器外，纳入周期表展示的关键下行确认/转发/成交/清算通知编码。 */
    private static final List<String> KEY_DOWNLINK_CODES = Collections.unmodifiableList(Arrays.asList(
        "CIM.001.002",
        "CIM.003.002",
        "CIM.018.001",
        "CIM.019.001",
        "CIM.025.001",
        "CIM.033.001",
        "CAS.001.002",
        "CAS.002.002",
        "CES.003.002",
        "CES.006.002",
        "CES.009.002",
        "CES.010.002",
        "CES.012.002",
        "CES.021.002",
        "CES.023.002",
        "CES.024.002",
        "CES.026.002",
        "CES.027.002",
        "CES.034.002",
        "CCM.001.002",
        "CCM.002.002",
        "CCM.004.002",
        "CCM.006.002",
        "CCM.007.002",
        "CCM.014.002",
        "PKM.002.001",
        "PKM.004.001",
        "PAM.004.001"
    ));

    private static final List<String> FAMILY_ORDER = Collections.unmodifiableList(Arrays.asList(
        "NES", "CIM", "CES", "CAS", "MEM", "PAM", "CCM", "PKM"
    ));

    private final CommandCenterMapper commandCenterMapper;
    private final BusinessMapper businessMapper;
    private final BusinessSubjectMapper subjectMapper;
    private final BusinessDateService businessDateService;
    private final ChannelSessionAdminService channelSessionAdminService;
    private final MessageHandlerRegistry handlerRegistry;
    private final SystemMetricsService systemMetricsService;
    private final CommandCenterEventBus eventBus;
    private final InboundValidationPolicy validationPolicy;
    private final BusinessWindowPolicy windowPolicy;
    private final SimulatorProperties properties;
    private final Clock clock;
    private final AtomicReference<CachedSnapshot> snapshotCache =
        new AtomicReference<CachedSnapshot>();
    private CommandCenterAutopilotService autopilotService;
    private MessageQueryFeedService messageQueryFeedService;

    /**
     * 构造指挥大屏只读聚合服务。
     *
     * @param commandCenterMapper 指挥大屏聚合持久化接口。
     * @param businessMapper 票据详情持久化接口。
     * @param subjectMapper 业务渠道主数据接口。
     * @param businessDateService 业务日期与运行阶段服务。
     * @param channelSessionAdminService 渠道五维就绪状态服务。
     * @param handlerRegistry 已注册入站报文处理器清单。
     * @param systemMetricsService JVM 与连接池只读监控服务。
     * @param eventBus 指挥大屏 SSE 实时事件总线。
     * @param validationPolicy 安全准入门禁策略。
     * @param windowPolicy 营业窗口与截止时点策略。
     * @param properties 仿真器静态配置。
     * @param clock 统一业务时钟。
     */
    public CommandCenterQueryService(
        CommandCenterMapper commandCenterMapper,
        BusinessMapper businessMapper,
        BusinessSubjectMapper subjectMapper,
        BusinessDateService businessDateService,
        ChannelSessionAdminService channelSessionAdminService,
        MessageHandlerRegistry handlerRegistry,
        SystemMetricsService systemMetricsService,
        CommandCenterEventBus eventBus,
        InboundValidationPolicy validationPolicy,
        BusinessWindowPolicy windowPolicy,
        SimulatorProperties properties,
        Clock clock
    ) {
        this.commandCenterMapper = commandCenterMapper;
        this.businessMapper = businessMapper;
        this.subjectMapper = subjectMapper;
        this.businessDateService = businessDateService;
        this.channelSessionAdminService = channelSessionAdminService;
        this.handlerRegistry = handlerRegistry;
        this.systemMetricsService = systemMetricsService;
        this.eventBus = eventBus;
        this.validationPolicy = validationPolicy;
        this.windowPolicy = windowPolicy;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * 延迟注入自动驾驶演练服务，避免循环依赖并在快照中附带当前演练状态。
     *
     * @param autopilotService 自动驾驶演练服务。
     */
    @Autowired(required = false)
    public void setAutopilotService(@Lazy CommandCenterAutopilotService autopilotService) {
        this.autopilotService = autopilotService;
    }

    @Autowired(required = false)
    public void setMessageQueryFeedService(MessageQueryFeedService messageQueryFeedService) {
        this.messageQueryFeedService = messageQueryFeedService;
    }

    /**
     * 主动失效大屏 3 秒缓存（例如自动驾驶启停后需要前端立即看到新状态）。
     */
    public void invalidateCache() {
        snapshotCache.set(null);
    }

    /**
     * 读取指挥大屏完整态势快照，内置 3 秒只读缓存防止多屏刷新压垮数据库。
     *
     * @param forceRefresh 为 true 时忽略缓存立即重算。
     *
     * @return 大屏全景数据映射。
     */
    public Map<String, Object> snapshot(boolean forceRefresh) {
        long nowMillis = clock.millis();
        CachedSnapshot cached = snapshotCache.get();
        if (!forceRefresh && cached != null && nowMillis - cached.capturedAtMillis < SNAPSHOT_CACHE_MILLIS) {
            return attachDynamicRealtimeFields(cached.payload);
        }
        Map<String, Object> built = buildSnapshot();
        snapshotCache.set(new CachedSnapshot(nowMillis, built));
        return attachDynamicRealtimeFields(built);
    }

    /**
     * 查询代表性拆包/活跃票据的 30 位票包号，供指挥大屏血缘星图默认加载。
     *
     * @return 包含 packageNo 与血缘数据的映射；若库中尚无票据则返回 empty 标志。
     */
    public Map<String, Object> featuredGenealogy() {
        String packageNo = commandCenterMapper.findFeaturedSplitPackageNo();
        if (packageNo == null || packageNo.trim().isEmpty()) {
            packageNo = commandCenterMapper.findLatestActivePackageNo();
        }
        if (packageNo == null || packageNo.trim().isEmpty()) {
            Map<String, Object> empty = new LinkedHashMap<String, Object>();
            empty.put("found", false);
            empty.put("packageNo", null);
            empty.put("nodes", Collections.emptyList());
            empty.put("edges", Collections.emptyList());
            empty.put("timeline", Collections.emptyList());
            return empty;
        }
        return genealogy(packageNo);
    }

    /**
     * 按 30 位票据包号组装血缘拆分树（节点、父子拆分边、时间轴流转事件）。
     *
     * @param packageNo 30 位票据包号。
     *
     * @return 血缘星图结构数据。
     */
    public Map<String, Object> genealogy(String packageNo) {
        String trimmed = packageNo == null ? "" : packageNo.trim();
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("packageNo", trimmed);
        if (trimmed.isEmpty()) {
            result.put("found", false);
            result.put("nodes", Collections.emptyList());
            result.put("edges", Collections.emptyList());
            result.put("timeline", Collections.emptyList());
            return result;
        }
        List<BillRecord> bills = businessMapper.findBillDetailsByPackageNo(trimmed);
        if (bills == null || bills.isEmpty()) {
            result.put("found", false);
            result.put("nodes", Collections.emptyList());
            result.put("edges", Collections.emptyList());
            result.put("timeline", Collections.emptyList());
            return result;
        }
        bills.sort(Comparator.comparing(BillRecord::getId));

        List<Map<String, Object>> eventRows = commandCenterMapper.findGenealogyEventsByPackageNo(trimmed);
        Map<Long, Integer> eventCountsByBill = new HashMap<Long, Integer>();
        Map<Long, String> firstSplitMessageByBill = new HashMap<Long, String>();
        List<Map<String, Object>> timeline = new ArrayList<Map<String, Object>>();
        if (eventRows != null) {
            int stepIndex = 0;
            for (Map<String, Object> row : eventRows) {
                stepIndex++;
                Long billId = readLongObj(row, "bill_id");
                if (billId != null) {
                    eventCountsByBill.put(billId, eventCountsByBill.getOrDefault(billId, 0) + 1);
                    String triggerCode = readString(row, "trigger_message_code");
                    if (!firstSplitMessageByBill.containsKey(billId) && triggerCode != null) {
                        firstSplitMessageByBill.put(billId, triggerCode);
                    }
                }
                Map<String, Object> item = new LinkedHashMap<String, Object>();
                item.put("step", stepIndex);
                item.put("eventId", readLongObj(row, "event_id"));
                item.put("billId", billId);
                item.put("rangeStartNo", readString(row, "range_start_no"));
                item.put("rangeEndNo", readString(row, "range_end_no"));
                item.put("faceAmount", readBigDecimal(row, "face_amount"));
                item.put("eventType", readString(row, "event_type"));
                item.put("triggerMessageCode", readString(row, "trigger_message_code"));
                item.put("triggerMessageId", readString(row, "trigger_message_id"));
                item.put("triggerMessageInstanceId", readLongObj(row, "trigger_message_instance_id"));
                item.put("oldBillStatus", readString(row, "old_bill_status"));
                item.put("newBillStatus", readString(row, "new_bill_status"));
                item.put("oldCirculationFlag", readString(row, "old_circulation_flag"));
                item.put("newCirculationFlag", readString(row, "new_circulation_flag"));
                item.put("oldHolderCode", readString(row, "old_holder_participant_code"));
                item.put("newHolderCode", readString(row, "new_holder_participant_code"));
                item.put("eventTime", formatDateTime(row.get("event_time") != null
                    ? row.get("event_time")
                    : row.get("EVENT_TIME")));
                timeline.add(item);
            }
        }

        Map<Long, BillRecord> byId = new LinkedHashMap<Long, BillRecord>();
        for (BillRecord bill : bills) {
            byId.put(bill.getId(), bill);
        }

        Map<Long, Integer> depthMap = new HashMap<Long, Integer>();
        for (BillRecord bill : bills) {
            depthMap.put(bill.getId(), resolveDepth(bill, byId));
        }

        List<Map<String, Object>> nodes = new ArrayList<Map<String, Object>>();
        List<Map<String, Object>> edges = new ArrayList<Map<String, Object>>();
        BigDecimal totalOriginalAmount = BigDecimal.ZERO;
        BillRecord rootBill = bills.get(0);
        for (BillRecord bill : bills) {
            if (bill.getParentBillId() == null) {
                rootBill = bill;
                break;
            }
        }
        if (rootBill != null && rootBill.getFaceAmount() != null) {
            totalOriginalAmount = rootBill.getFaceAmount();
        }

        for (BillRecord bill : bills) {
            Map<String, Object> node = new LinkedHashMap<String, Object>();
            node.put("billId", bill.getId());
            node.put("parentBillId", bill.getParentBillId());
            node.put("depth", depthMap.getOrDefault(bill.getId(), 0));
            node.put("packageNo", bill.getPackageNo());
            node.put("rangeStartNo", bill.getRangeStartNo());
            node.put("rangeEndNo", bill.getRangeEndNo());
            node.put("billType", bill.getBillType());
            node.put("faceAmount", bill.getFaceAmount());
            node.put("billStatus", bill.getBillStatus());
            node.put("circulationFlag", bill.getCirculationFlag());
            node.put("riskStatus", bill.getRiskStatus());
            node.put("settledFlag", bill.getSettledFlag());
            node.put("frozenFlag", bill.getFrozenFlag());
            node.put("issueDate", bill.getIssueDate() == null ? null : bill.getIssueDate().toString());
            node.put("dueDate", bill.getDueDate() == null ? null : bill.getDueDate().toString());
            node.put("drawerName", firstNonBlank(bill.getDrawerName(), bill.getDrawerParticipantCode()));
            node.put("acceptorName", firstNonBlank(bill.getAcceptorName(), bill.getAcceptorParticipantCode()));
            node.put("currentHolderName", firstNonBlank(
                bill.getCurrentHolderName(),
                bill.getCurrentHolderParticipantCode()
            ));
            node.put("currentHolderChannel", bill.getCurrentHolderChannelCode());
            node.put("eventCount", eventCountsByBill.getOrDefault(bill.getId(), 0));
            node.put("createdAt", bill.getCreatedAt() == null ? null : bill.getCreatedAt().toString());
            nodes.add(node);

            if (bill.getParentBillId() != null && byId.containsKey(bill.getParentBillId())) {
                Map<String, Object> edge = new LinkedHashMap<String, Object>();
                edge.put("fromBillId", bill.getParentBillId());
                edge.put("toBillId", bill.getId());
                edge.put("label", firstNonBlank(firstSplitMessageByBill.get(bill.getId()), "拆分子票"));
                edge.put("splitAmount", bill.getFaceAmount());
                edges.add(edge);
            }
        }

        result.put("found", true);
        result.put("billType", rootBill == null ? null : rootBill.getBillType());
        result.put("issueDate", rootBill == null || rootBill.getIssueDate() == null ? null : rootBill.getIssueDate().toString());
        result.put("dueDate", rootBill == null || rootBill.getDueDate() == null ? null : rootBill.getDueDate().toString());
        result.put("drawerName", rootBill == null ? null : firstNonBlank(rootBill.getDrawerName(), rootBill.getDrawerParticipantCode()));
        result.put("acceptorName", rootBill == null ? null : firstNonBlank(rootBill.getAcceptorName(), rootBill.getAcceptorParticipantCode()));
        result.put("rootFaceAmount", totalOriginalAmount);
        result.put("subBillCount", bills.size());
        result.put("splitCount", edges.size());
        result.put("eventCount", timeline.size());
        result.put("nodes", nodes);
        result.put("edges", edges);
        result.put("timeline", timeline);
        return result;
    }

    private Map<String, Object> buildSnapshot() {
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDateTime dayStart = now.toLocalDate().atStartOfDay();
        Map<String, Object> dateStatus = businessDateService.status();
        LocalDate businessDate = businessDateService.currentDate();

        Map<String, Object> todayMsg = safeMap(commandCenterMapper.summarizeMessagesSince(dayStart));
        Map<String, Object> allTimeMsg = summarizeAllTimeMessagesFast();
        Map<String, Object> protoFailures = safeMap(commandCenterMapper.summarizeProtocolFailures(dayStart));
        Map<String, Object> billPortfolio = safeMap(commandCenterMapper.summarizeBillPortfolio());
        Map<String, Object> paymentToday = safeMap(commandCenterMapper.summarizePaymentSettlements(businessDate));
        Map<String, Object> tradeToday = safeMap(commandCenterMapper.summarizeTradeDeals(businessDate));
        Map<String, Object> outboxHealth = safeMap(commandCenterMapper.summarizeOutboxHealth(dayStart));
        long openApprovals = commandCenterMapper.countOpenApprovals();

        long todayTotal = readLong(todayMsg, "total_count");
        long todaySuccess = readLong(todayMsg, "success_count");
        long todayPending = readLong(todayMsg, "pending_count");
        long todayRejected = readLong(todayMsg, "rejected_count");
        long todayProtoFailures = readLong(protoFailures, "today_count");
        long totalInterceptedAllTime = readLong(allTimeMsg, "rejected_count") + readLong(protoFailures, "total_count");
        long totalTodayProcessed = todayTotal + todayProtoFailures;
        double passRate = totalTodayProcessed <= 0
            ? 100.0
            : BigDecimal.valueOf((todaySuccess + todayPending) * 100.0 / totalTodayProcessed)
                .setScale(1, RoundingMode.HALF_UP)
                .doubleValue();

        BigDecimal todayPaymentAmount = readBigDecimal(paymentToday, "payment_amount");
        BigDecimal todayTradeAmount = readBigDecimal(tradeToday, "settlement_amount");
        BigDecimal todaySettlementTotal = todayPaymentAmount.add(todayTradeAmount);

        Map<String, Object> kpi = new LinkedHashMap<String, Object>();
        kpi.put("todayMessageCount", todayTotal);
        kpi.put("todayInboundCount", readLong(todayMsg, "inbound_count"));
        kpi.put("todayOutboundCount", readLong(todayMsg, "outbound_count"));
        kpi.put("todaySuccessCount", todaySuccess);
        kpi.put("todayPendingCount", todayPending);
        kpi.put("todayRejectedCount", todayRejected);
        kpi.put("todayProtocolFailureCount", todayProtoFailures);
        kpi.put("todayPassRate", passRate);
        kpi.put("allTimeMessageCount", readLong(allTimeMsg, "total_count"));
        kpi.put("allTimeInterceptedCount", totalInterceptedAllTime);
        kpi.put("unresolvedFailureCount", readLong(protoFailures, "unresolved_count"));
        kpi.put("todaySettlementAmount", todaySettlementTotal);
        kpi.put("todayPaymentSettlementCount", readLong(paymentToday, "payment_count"));
        kpi.put("todayTradeDealCount", readLong(tradeToday, "deal_count"));
        kpi.put("activeBillCount", readLong(billPortfolio, "active_count"));
        kpi.put("activeBillAmount", readBigDecimal(billPortfolio, "active_amount"));
        kpi.put("totalBillCount", readLong(billPortfolio, "total_count"));
        kpi.put("pledgedBillCount", readLong(billPortfolio, "pledged_count"));
        kpi.put("pledgedBillAmount", readBigDecimal(billPortfolio, "pledged_amount"));
        kpi.put("settledBillCount", readLong(billPortfolio, "settled_count"));
        kpi.put("settledBillAmount", readBigDecimal(billPortfolio, "settled_amount"));
        kpi.put("riskBillCount", readLong(billPortfolio, "risk_count"));
        kpi.put("openApprovalCount", openApprovals);

        Map<String, Object> outbox = new LinkedHashMap<String, Object>();
        outbox.put("pendingCount", readLong(outboxHealth, "pending_count"));
        outbox.put("retryCount", readLong(outboxHealth, "retry_count"));
        outbox.put("failedCount", readLong(outboxHealth, "failed_count"));
        outbox.put("sentTodayCount", readLong(outboxHealth, "sent_today_count"));

        Map<String, Object> protocolMatrix = buildProtocolMatrix(dayStart);
        List<Map<String, Object>> familyBreakdown = buildFamilyBreakdown(protocolMatrix);
        List<Map<String, Object>> throughputTrend = buildThroughputTrend(now);
        Map<String, Object> topology = buildTopology(dayStart);
        List<Map<String, Object>> topErrors = buildTopInterceptedErrors();
        List<Map<String, Object>> recentFeed = buildInitialPulseFeed();

        Map<String, Object> environment = new LinkedHashMap<String, Object>();
        environment.put("environmentName", properties.getEnvironmentName());
        environment.put("exchangeChannelCode", properties.getExchangeChannelCode());
        environment.put("businessDate", businessDate.toString());
        environment.put("systemStatus", dateStatus.get("systemStatus"));
        environment.put("daytimeStart", BusinessWindowPolicy.format(windowPolicy.getDaytimeStart()));
        environment.put("daytimeEnd", BusinessWindowPolicy.format(windowPolicy.getDaytimeEnd()));
        environment.put("settlementCutoff", BusinessWindowPolicy.format(windowPolicy.getSettlementCutoff()));
        environment.put("verifyInboundSignature", validationPolicy.isVerifyInboundSignature());
        environment.put("requireCertificateBinding", validationPolicy.isRequireCertificateBinding());
        environment.put("requireLogin", validationPolicy.isRequireLogin());
        environment.put("requirePkmRegistration", validationPolicy.isRequirePkmRegistration());

        Map<String, Object> snapshot = new LinkedHashMap<String, Object>();
        snapshot.put("capturedAt", now.toString());
        snapshot.put("environment", environment);
        snapshot.put("kpi", kpi);
        snapshot.put("outbox", outbox);
        snapshot.put("familyBreakdown", familyBreakdown);
        snapshot.put("throughputTrend", throughputTrend);
        snapshot.put("topology", topology);
        snapshot.put("protocolMatrix", protocolMatrix);
        snapshot.put("topErrors", topErrors);
        snapshot.put("recentFeed", recentFeed);
        snapshot.put("systemMetrics", safeSystemMetrics());
        return snapshot;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> summarizeAllTimeMessagesFast() {
        if (messageQueryFeedService != null) {
            try {
                Map<String, Object> dash = messageQueryFeedService.getDashboardStats();
                long total = readLong(dash, "total");
                long rejected = 0L;
                Object statusObj = dash.get("statusCounts");
                if (statusObj instanceof List<?>) {
                    for (Object item : (List<?>) statusObj) {
                        if (item instanceof Map<?, ?>) {
                            Map<String, Object> row = (Map<String, Object>) item;
                            String st = readString(row, "status_name");
                            if ("REJECTED".equals(st) || "FAILED".equals(st) || "CLEARING_FAILED".equals(st)) {
                                rejected += readLong(row, "status_count");
                            }
                        }
                    }
                }
                Map<String, Object> fast = new LinkedHashMap<String, Object>();
                fast.put("total_count", total);
                fast.put("rejected_count", rejected);
                return fast;
            } catch (RuntimeException ignored) {
                // 回退至直接查询
            }
        }
        return safeMap(commandCenterMapper.summarizeAllTimeMessages());
    }

    private Map<String, Object> attachDynamicRealtimeFields(Map<String, Object> base) {
        Map<String, Object> copy = new LinkedHashMap<String, Object>(base);
        copy.put("activeViewers", eventBus.activeViewerCount());
        copy.put("serverTime", LocalDateTime.now(clock).toString());
        copy.put(
            "autopilot",
            autopilotService == null ? defaultAutopilotSnapshot() : autopilotService.status()
        );
        return copy;
    }

    private Map<String, Object> buildProtocolMatrix(LocalDateTime dayStart) {
        Map<String, long[]> todayByCode = indexCodeCounts(commandCenterMapper.countMessagesByCodeSince(dayStart));
        Map<String, long[]> allByCode = indexCodeCounts(commandCenterMapper.countMessagesByCodeAllTime());

        Set<String> inboundSet = new LinkedHashSet<String>(handlerRegistry.supportedCodes());
        Set<String> allCodes = new LinkedHashSet<String>(inboundSet);
        allCodes.addAll(KEY_DOWNLINK_CODES);
        allCodes.addAll(todayByCode.keySet());

        Map<String, List<Map<String, Object>>> grouped = new LinkedHashMap<String, List<Map<String, Object>>>();
        for (String family : FAMILY_ORDER) {
            grouped.put(family, new ArrayList<Map<String, Object>>());
        }

        int activeTodayHandlers = 0;
        int coveredAllTimeHandlers = 0;
        for (String code : allCodes) {
            String family = extractFamily(code);
            List<Map<String, Object>> bucket = grouped.computeIfAbsent(
                family,
                key -> new ArrayList<Map<String, Object>>()
            );
            long[] todayCounts = todayByCode.getOrDefault(code, new long[] { 0L, 0L });
            long[] allCounts = allByCode.getOrDefault(code, new long[] { 0L, 0L });
            boolean isInboundHandler = inboundSet.contains(code);
            if (isInboundHandler && todayCounts[0] > 0) {
                activeTodayHandlers++;
            }
            if (isInboundHandler && allCounts[0] > 0) {
                coveredAllTimeHandlers++;
            }
            Map<String, Object> cell = new LinkedHashMap<String, Object>();
            cell.put("code", code);
            cell.put("shortCode", shortenMessageCode(code));
            cell.put("family", family);
            cell.put("direction", isInboundHandler ? "U" : "D");
            cell.put("todayCount", todayCounts[0]);
            cell.put("todayRejected", todayCounts[1]);
            cell.put("allTimeCount", allCounts[0]);
            cell.put("allTimeRejected", allCounts[1]);
            bucket.add(cell);
        }

        for (List<Map<String, Object>> cells : grouped.values()) {
            cells.sort(Comparator.comparing(item -> String.valueOf(item.get("code"))));
        }

        Map<String, Object> matrix = new LinkedHashMap<String, Object>();
        matrix.put("registeredHandlerCount", inboundSet.size());
        matrix.put("activeTodayHandlerCount", activeTodayHandlers);
        matrix.put("coveredAllTimeHandlerCount", coveredAllTimeHandlers);
        matrix.put("families", grouped);
        return matrix;
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> buildFamilyBreakdown(Map<String, Object> protocolMatrix) {
        Map<String, List<Map<String, Object>>> families =
            (Map<String, List<Map<String, Object>>>) protocolMatrix.get("families");
        List<Map<String, Object>> list = new ArrayList<Map<String, Object>>();
        if (families == null) {
            return list;
        }
        for (Map.Entry<String, List<Map<String, Object>>> entry : families.entrySet()) {
            long todayTotal = 0L;
            long allTotal = 0L;
            long todayRejected = 0L;
            for (Map<String, Object> cell : entry.getValue()) {
                todayTotal += ((Number) cell.get("todayCount")).longValue();
                allTotal += ((Number) cell.get("allTimeCount")).longValue();
                todayRejected += ((Number) cell.get("todayRejected")).longValue();
            }
            Map<String, Object> row = new LinkedHashMap<String, Object>();
            row.put("family", entry.getKey());
            row.put("todayCount", todayTotal);
            row.put("allTimeCount", allTotal);
            row.put("todayRejected", todayRejected);
            list.add(row);
        }
        return list;
    }

    private List<Map<String, Object>> buildThroughputTrend(LocalDateTime now) {
        LocalDateTime alignedEnd = now.truncatedTo(ChronoUnit.MINUTES);
        LocalDateTime start = alignedEnd.minusMinutes(TREND_MINUTES - 1);
        long[] totalBuckets = new long[TREND_MINUTES];
        long[] inboundBuckets = new long[TREND_MINUTES];
        long[] rejectedBuckets = new long[TREND_MINUTES];

        List<Map<String, Object>> rows = commandCenterMapper.findRecentMessagesForTrend(start, MAX_TREND_ROWS);
        if (rows != null) {
            for (Map<String, Object> row : rows) {
                LocalDateTime created = readDateTime(row, "created_at");
                if (created == null) {
                    continue;
                }
                long minuteDiff = ChronoUnit.MINUTES.between(start, created.truncatedTo(ChronoUnit.MINUTES));
                if (minuteDiff < 0 || minuteDiff >= TREND_MINUTES) {
                    continue;
                }
                int idx = (int) minuteDiff;
                totalBuckets[idx]++;
                if ("U".equals(readString(row, "direction"))) {
                    inboundBuckets[idx]++;
                }
                String status = readString(row, "processing_status");
                if ("REJECTED".equals(status) || "FAILED".equals(status) || "CLEARING_FAILED".equals(status)) {
                    rejectedBuckets[idx]++;
                }
            }
        }

        List<Map<String, Object>> points = new ArrayList<Map<String, Object>>(TREND_MINUTES);
        for (int i = 0; i < TREND_MINUTES; i++) {
            LocalDateTime slot = start.plusMinutes(i);
            Map<String, Object> point = new LinkedHashMap<String, Object>();
            point.put("label", MINUTE_LABEL.format(slot));
            point.put("total", totalBuckets[i]);
            point.put("inbound", inboundBuckets[i]);
            point.put("rejected", rejectedBuckets[i]);
            points.add(point);
        }
        return points;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> buildTopology(LocalDateTime dayStart) {
        Map<String, Object> readiness = channelSessionAdminService.readiness();
        Map<String, Map<String, Object>> readinessByChannel =
            (Map<String, Map<String, Object>>) readiness.getOrDefault("channels", Collections.emptyMap());

        Map<String, Long> sentToday = new HashMap<String, Long>();
        Map<String, Long> receivedToday = new HashMap<String, Long>();
        List<Map<String, Object>> trafficRows = commandCenterMapper.countChannelTrafficSince(dayStart);
        if (trafficRows != null) {
            for (Map<String, Object> row : trafficRows) {
                String src = readString(row, "sender_channel_code");
                String dst = readString(row, "receiver_channel_code");
                long count = readLong(row, "msg_count");
                if (src != null) {
                    sentToday.put(src, sentToday.getOrDefault(src, 0L) + count);
                }
                if (dst != null) {
                    receivedToday.put(dst, receivedToday.getOrDefault(dst, 0L) + count);
                }
            }
        }

        String exchangeCode = properties.getExchangeChannelCode();
        List<BusinessChannelRecord> allChannels = subjectMapper.findChannels();
        List<Map<String, Object>> candidates = new ArrayList<Map<String, Object>>();
        if (allChannels != null) {
            for (BusinessChannelRecord channel : allChannels) {
                if (channel == null || channel.getChannelCode() == null) {
                    continue;
                }
                String code = channel.getChannelCode().trim();
                if (code.isEmpty() || exchangeCode.equals(code)) {
                    continue;
                }
                Map<String, Object> state = readinessByChannel.get(code);
                boolean internal = properties.isInternalSimulatedChannel(code);
                long tx = sentToday.getOrDefault(code, 0L);
                long rx = receivedToday.getOrDefault(code, 0L);
                Map<String, Object> node = new LinkedHashMap<String, Object>();
                node.put("channelCode", code);
                node.put("channelName", firstNonBlank(channel.getChannelName(), "渠道 " + code));
                node.put("internal", internal);
                node.put("channelStatus", channel.getChannelStatus());
                node.put("sessionStatus", state == null ? "LOGGED_OUT" : state.get("sessionStatus"));
                node.put("certBound", state != null && Boolean.TRUE.equals(state.get("certBound")));
                node.put("pkmRegistered", state != null && Boolean.TRUE.equals(state.get("pkmRegistered")));
                node.put("operatingFault", state != null && Boolean.TRUE.equals(state.get("operatingFault")));
                node.put("sentToday", tx);
                node.put("receivedToday", rx);
                node.put("totalToday", tx + rx);
                candidates.add(node);
            }
        }

        String participantAChannel = properties.getParticipantA().getChannelCode();
        String participantBChannel = properties.getParticipantB().getChannelCode();
        candidates.sort((left, right) -> {
            int lp = channelPriority(String.valueOf(left.get("channelCode")), participantAChannel, participantBChannel, left);
            int rp = channelPriority(String.valueOf(right.get("channelCode")), participantAChannel, participantBChannel, right);
            if (lp != rp) {
                return Integer.compare(lp, rp);
            }
            long lt = ((Number) left.get("totalToday")).longValue();
            long rt = ((Number) right.get("totalToday")).longValue();
            if (lt != rt) {
                return Long.compare(rt, lt);
            }
            return String.valueOf(left.get("channelCode")).compareTo(String.valueOf(right.get("channelCode")));
        });

        List<Map<String, Object>> displayed = new ArrayList<Map<String, Object>>();
        int limit = Math.min(candidates.size(), MAX_TOPOLOGY_CHANNELS);
        for (int i = 0; i < limit; i++) {
            displayed.add(candidates.get(i));
        }

        Map<String, Object> center = new LinkedHashMap<String, Object>();
        center.put("channelCode", exchangeCode);
        center.put("channelName", "CPES 仿真票交所核心");
        center.put("sentToday", sentToday.getOrDefault(exchangeCode, 0L));
        center.put("receivedToday", receivedToday.getOrDefault(exchangeCode, 0L));

        Map<String, Object> topology = new LinkedHashMap<String, Object>();
        topology.put("center", center);
        topology.put("nodes", displayed);
        topology.put("totalChannelCount", candidates.size());
        return topology;
    }

    private int channelPriority(
        String code,
        String participantAChannel,
        String participantBChannel,
        Map<String, Object> node
    ) {
        if (code.equals(participantAChannel)) {
            return 0;
        }
        if (code.equals(participantBChannel)) {
            return 1;
        }
        if (!Boolean.TRUE.equals(node.get("internal"))) {
            return 2;
        }
        return 3;
    }

    private List<Map<String, Object>> buildTopInterceptedErrors() {
        Map<String, Map<String, Object>> merged = new LinkedHashMap<String, Map<String, Object>>();
        List<Map<String, Object>> protoRows = commandCenterMapper.findTopProtocolFailureErrors(8);
        if (protoRows != null) {
            for (Map<String, Object> row : protoRows) {
                String code = readString(row, "error_code");
                if (code == null) {
                    continue;
                }
                Map<String, Object> item = new LinkedHashMap<String, Object>();
                item.put("errorCode", code);
                item.put("category", firstNonBlank(readString(row, "failure_stage"), "PROTOCOL"));
                item.put("count", readLong(row, "hit_count"));
                merged.put("P:" + code, item);
            }
        }
        List<Map<String, Object>> bizRows = commandCenterMapper.findTopRejectedMessageCodes(8);
        if (bizRows != null) {
            for (Map<String, Object> row : bizRows) {
                String code = readString(row, "error_code");
                if (code == null) {
                    continue;
                }
                Map<String, Object> item = new LinkedHashMap<String, Object>();
                item.put("errorCode", code);
                item.put("category", "BUSINESS");
                item.put("count", readLong(row, "hit_count"));
                merged.put("B:" + code, item);
            }
        }
        List<Map<String, Object>> sorted = new ArrayList<Map<String, Object>>(merged.values());
        sorted.sort((a, b) -> Long.compare(
            ((Number) b.get("count")).longValue(),
            ((Number) a.get("count")).longValue()
        ));
        return sorted.size() > 6 ? sorted.subList(0, 6) : sorted;
    }

    private List<Map<String, Object>> buildInitialPulseFeed() {
        List<CommandCenterPulseEvent> live = eventBus.recentPulses(30);
        if (!live.isEmpty()) {
            List<Map<String, Object>> result = new ArrayList<Map<String, Object>>(live.size());
            for (CommandCenterPulseEvent event : live) {
                result.add(pulseToMap(event));
            }
            return result;
        }
        List<Map<String, Object>> rows = commandCenterMapper.findRecentMessageFeed(25);
        List<Map<String, Object>> fallback = new ArrayList<Map<String, Object>>();
        if (rows != null) {
            long seq = 0L;
            for (Map<String, Object> row : rows) {
                seq++;
                String code = readString(row, "message_code");
                String status = readString(row, "processing_status");
                Map<String, Object> item = new LinkedHashMap<String, Object>();
                item.put("sequence", -seq);
                item.put("timestamp", formatDateTime(row.get("created_at") != null
                    ? row.get("created_at")
                    : row.get("CREATED_AT")));
                item.put("direction", firstNonBlank(readString(row, "direction"), "U"));
                item.put("messageCode", firstNonBlank(code, "UNKNOWN"));
                item.put("messageId", readString(row, "message_id"));
                item.put("messageInstanceId", readLongObj(row, "id"));
                item.put("sourceChannel", firstNonBlank(readString(row, "source_channel"), "000000"));
                item.put("targetChannel", firstNonBlank(readString(row, "target_channel"), "000000"));
                item.put("packageNo", readString(row, "package_no"));
                item.put("subrange", readString(row, "subrange"));
                item.put("outcome", classifyOutcome(code, status));
                item.put("errorCode", readString(row, "processing_result_code"));
                item.put("summary", status == null ? "已完成" : status);
                fallback.add(item);
            }
        }
        return fallback;
    }

    private Map<String, Object> pulseToMap(CommandCenterPulseEvent event) {
        Map<String, Object> map = new LinkedHashMap<String, Object>();
        map.put("sequence", event.getSequence());
        map.put("timestamp", event.getTimestamp());
        map.put("direction", event.getDirection());
        map.put("messageCode", event.getMessageCode());
        map.put("messageId", event.getMessageId());
        map.put("messageInstanceId", event.getMessageInstanceId());
        map.put("sourceChannel", event.getSourceChannel());
        map.put("targetChannel", event.getTargetChannel());
        map.put("packageNo", event.getPackageNo());
        map.put("subrange", event.getSubrange());
        map.put("outcome", event.getOutcome());
        map.put("errorCode", event.getErrorCode());
        map.put("amount", event.getAmount());
        map.put("summary", event.getSummary());
        return map;
    }

    private Map<String, Object> safeSystemMetrics() {
        try {
            return systemMetricsService.snapshot();
        } catch (RuntimeException exception) {
            return Collections.emptyMap();
        }
    }

    private Map<String, Object> defaultAutopilotSnapshot() {
        Map<String, Object> map = new LinkedHashMap<String, Object>();
        map.put("state", "IDLE");
        map.put("running", false);
        map.put("paused", false);
        return map;
    }

    private Map<String, long[]> indexCodeCounts(List<Map<String, Object>> rows) {
        Map<String, long[]> result = new HashMap<String, long[]>();
        if (rows == null) {
            return result;
        }
        for (Map<String, Object> row : rows) {
            String code = readString(row, "message_code");
            if (code == null) {
                continue;
            }
            result.put(code, new long[] {
                readLong(row, "total_count"),
                readLong(row, "rejected_count")
            });
        }
        return result;
    }

    private int resolveDepth(BillRecord bill, Map<Long, BillRecord> byId) {
        int depth = 0;
        Long parentId = bill.getParentBillId();
        Set<Long> visited = new LinkedHashSet<Long>();
        visited.add(bill.getId());
        while (parentId != null && byId.containsKey(parentId) && visited.add(parentId)) {
            depth++;
            parentId = byId.get(parentId).getParentBillId();
        }
        return depth;
    }

    /**
     * 按报文编码与处理状态映射大屏可视化结果色系分类。
     *
     * @param messageCode CPES 报文编号。
     * @param processingStatus 报文处理状态。
     *
     * @return SUCCESS / SETTLED / PENDING / REJECTED。
     */
    public static String classifyOutcome(String messageCode, String processingStatus) {
        if ("REJECTED".equals(processingStatus)
            || "FAILED".equals(processingStatus)
            || "CLEARING_FAILED".equals(processingStatus)) {
            return "REJECTED";
        }
        if ("RECEIVED".equals(processingStatus) || "APPLICATION_ACCEPTED".equals(processingStatus)) {
            return "PENDING";
        }
        if ("SETTLED".equals(processingStatus)
            || "PARTIALLY_SETTLED".equals(processingStatus)
            || (messageCode != null && (messageCode.startsWith("CAS.")
                || messageCode.equals("CES.003.002")
                || messageCode.equals("CES.006.002")
                || messageCode.equals("CES.009.002")
                || messageCode.equals("CES.021.002")
                || messageCode.equals("CES.023.002")
                || messageCode.equals("CES.034.002")))) {
            return "SETTLED";
        }
        return "SUCCESS";
    }

    private static String extractFamily(String code) {
        if (code == null) {
            return "OTHER";
        }
        int dot = code.indexOf('.');
        return dot > 0 ? code.substring(0, dot).toUpperCase(Locale.ROOT) : "OTHER";
    }

    private static String shortenMessageCode(String code) {
        if (code == null) {
            return "?";
        }
        String[] parts = code.split("\\.");
        if (parts.length >= 2) {
            return parts[0] + "." + parts[1];
        }
        return code;
    }

    private static Map<String, Object> safeMap(Map<String, Object> map) {
        return map == null ? Collections.emptyMap() : map;
    }

    private static Object readValue(Map<String, Object> map, String key) {
        if (map == null || key == null) {
            return null;
        }
        Object direct = map.get(key);
        if (direct != null) {
            return direct;
        }
        return map.get(key.toUpperCase(Locale.ROOT));
    }

    private static long readLong(Map<String, Object> map, String key) {
        Long value = readLongObj(map, key);
        return value == null ? 0L : value.longValue();
    }

    private static Long readLongObj(Map<String, Object> map, String key) {
        Object value = readValue(map, key);
        if (value == null) {
            return null;
        }
        if (value instanceof Number) {
            return ((Number) value).longValue();
        }
        try {
            return Long.valueOf(String.valueOf(value).trim());
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private static BigDecimal readBigDecimal(Map<String, Object> map, String key) {
        Object value = readValue(map, key);
        if (value == null) {
            return BigDecimal.ZERO;
        }
        if (value instanceof BigDecimal) {
            return (BigDecimal) value;
        }
        if (value instanceof Number) {
            return BigDecimal.valueOf(((Number) value).doubleValue());
        }
        try {
            return new BigDecimal(String.valueOf(value).trim());
        } catch (NumberFormatException exception) {
            return BigDecimal.ZERO;
        }
    }

    private static String readString(Map<String, Object> map, String key) {
        Object value = readValue(map, key);
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? null : text;
    }

    private static LocalDateTime readDateTime(Map<String, Object> map, String key) {
        Object value = readValue(map, key);
        if (value == null) {
            return null;
        }
        if (value instanceof LocalDateTime) {
            return (LocalDateTime) value;
        }
        if (value instanceof Timestamp) {
            return ((Timestamp) value).toLocalDateTime();
        }
        try {
            return LocalDateTime.parse(String.valueOf(value).trim().replace(' ', 'T'));
        } catch (RuntimeException exception) {
            return null;
        }
    }

    private static String formatDateTime(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof LocalDateTime) {
            return value.toString();
        }
        if (value instanceof Timestamp) {
            return ((Timestamp) value).toLocalDateTime().toString();
        }
        return String.valueOf(value);
    }

    private static String firstNonBlank(String primary, String fallback) {
        if (primary != null && !primary.trim().isEmpty()) {
            return primary.trim();
        }
        return fallback;
    }

    private static final class CachedSnapshot {
        private final long capturedAtMillis;
        private final Map<String, Object> payload;

        private CachedSnapshot(long capturedAtMillis, Map<String, Object> payload) {
            this.capturedAtMillis = capturedAtMillis;
            this.payload = payload;
        }
    }
}
