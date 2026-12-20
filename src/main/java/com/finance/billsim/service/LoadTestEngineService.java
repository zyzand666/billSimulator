package com.finance.billsim.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BranchParticipantRecord;
import com.finance.billsim.domain.BusinessCaseRecord;
import com.finance.billsim.domain.Cim018Notification;
import com.finance.billsim.domain.Cim019Notification;
import com.finance.billsim.domain.Cim025Detail;
import com.finance.billsim.domain.DeliveryAttemptRecord;
import com.finance.billsim.domain.DevWorkstationRecord;
import com.finance.billsim.domain.LoadTestItemRecord;
import com.finance.billsim.domain.LoadTestRunRecord;
import com.finance.billsim.domain.MessagePayloadRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.OutboxRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import com.finance.billsim.persistence.mapper.DownlinkMapper;
import com.finance.billsim.persistence.mapper.LoadTestMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.OutboxMapper;
import com.finance.billsim.persistence.mapper.ScenarioFactoryMapper;
import com.finance.billsim.protocol.CommonNotificationXmlWriter;
import com.finance.billsim.protocol.PublicControlXmlWriter;
import com.finance.billsim.protocol.SimulatorXmlWriter;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.protocol.TransportHeaderCodec;
import com.finance.billsim.protocol.XmlDeclarations;
import com.finance.billsim.protocol.XsdValidationService;
import com.finance.billsim.web.BusinessInitiationRequest;
import com.finance.billsim.web.LoadTestRequest;
import com.finance.billsim.web.LoadTestSinkConfigRequest;
import com.finance.billsim.web.SingleBillTimeWarpRequest;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;
import javax.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.RestTemplate;

/**
 * 批量压测造票与下行洪峰发射核心引擎。
 *
 * <p><b>职责契约：</b>提供两种面向压测与演示的大批量造数发包能力：
 * 1) {@code REAL_BUSINESS_BATCH}：严格走标准 CPES 业务协议异步批量造出 500~2000+ 张合规真实票据，
 * 捕获对应外部下行 Outbox 并蓄水，开闸后以多线程与精准 TPS 限流并发投递，同时保持 {@code sim_outbox}
 * 与 {@code sim_delivery_attempt} 台账一致，下游票据系统收包后可直接续作真实签收；
 * 2) {@code DOWNLINK_BURST}：高速构造 100% 符合 {@code xsd/down}、191 字节传输头与 SHA-256 摘要的
 * 下行报文洪峰（支持单类或混合配比，支持轻量高吞吐或全量入库留痕），精确压测下游接包吞吐、解析与并发能力。
 */
@Service
public class LoadTestEngineService {
    private static final Logger LOGGER = LoggerFactory.getLogger(LoadTestEngineService.class);
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    public static final String MODE_REAL_BUSINESS = "REAL_BUSINESS_BATCH";
    public static final String MODE_DOWNLINK_BURST = "DOWNLINK_BURST";

    public static final String FIRE_STAGED_BURST = "STAGED_BURST";
    public static final String FIRE_AUTO = "AUTO_FIRE";

    public static final String DEST_CHANNEL_POLICY = "CHANNEL_POLICY";
    public static final String DEST_WORKSTATION = "WORKSTATION";
    public static final String DEST_LOCAL_SINK = "LOCAL_SINK";
    public static final String DEST_CUSTOM_URL = "CUSTOM_URL";

    public static final String TPL_ISSUE_DELIVERY = "ISSUE_DELIVERY_PENDING";
    public static final String TPL_ENDORSE_PENDING = "ENDORSE_PENDING_SIGN";
    public static final String TPL_PROMPT_PAYMENT = "PROMPT_PAYMENT_PENDING";
    public static final String TPL_PLEDGE_PENDING = "PLEDGE_PENDING_SIGN";
    public static final String TPL_DISCOUNT_PENDING = "DISCOUNT_PENDING_SIGN";
    public static final String TPL_READY_HELD_SYNC = "READY_HELD_SYNC";

    public static final String TPL_BURST_CIM025 = "BURST_CIM025";
    public static final String TPL_BURST_CIM018 = "BURST_CIM018";
    public static final String TPL_BURST_CIM019 = "BURST_CIM019";
    public static final String TPL_BURST_CIM001 = "BURST_CIM001";
    public static final String TPL_BURST_CCM008 = "BURST_CCM008";
    public static final String TPL_BURST_MIXED = "BURST_MIXED";

    private static final int MAX_TARGET_COUNT = 5000;
    private static final int MAX_TARGET_TPS = 500;
    private static final int MAX_CONCURRENCY = 32;
    private static final int MAX_LIGHTWEIGHT_SUCCESS_SAMPLES = 60;
    private static final int MAX_LATENCY_RESERVOIR = 5000;
    private static final int MAX_FAILED_PAYLOAD_CACHE_ITEMS = 500;
    private static final long MAX_FAILED_PAYLOAD_CACHE_BYTES = 32L * 1024L * 1024L;
    private static final long COMPLETED_STATE_TTL_MS = 10L * 60L * 1000L;

    private final LoadTestMapper loadTestMapper;
    private final SequenceSource sequenceSource;
    private final BusinessInitiationService businessInitiationService;
    private final SingleBillTimeWarpService timeWarpService;
    private final Cim004ResponseService cim004ResponseService;
    private final Cim025Assembler cim025Assembler;
    private final MessageIdService messageIdService;
    private final TransportHeaderFactory headerFactory;
    private final TransportHeaderCodec headerCodec;
    private final XsdValidationService xsdValidationService;
    private final SimulatorXmlWriter xmlWriter;
    private final CommonNotificationXmlWriter commonNotificationXmlWriter;
    private final PublicControlXmlWriter publicControlXmlWriter;
    private final MessageRecorder messageRecorder;
    private final InboundMessageService inboundMessageService;
    private final OutboxService outboxService;
    private final OutboxMapper outboxMapper;
    private final MessageMapper messageMapper;
    private final BusinessMapper businessMapper;
    private final BusinessSubjectMapper businessSubjectMapper;
    private final ScenarioFactoryMapper scenarioFactoryMapper;
    private final DownlinkEndpointPolicy endpointPolicy;
    private final SimulatorProperties properties;
    private final BusinessDateProvider businessDateProvider;
    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    private DownlinkSmartRoutingService smartRoutingService;
    private DownlinkMapper downlinkMapper;

    private final ExecutorService coordinatorExecutor = Executors.newCachedThreadPool(
        daemonThreadFactory("load-test-coord-")
    );
    private final ConcurrentHashMap<Long, ActiveRunState> activeRuns =
        new ConcurrentHashMap<Long, ActiveRunState>();
    private final Set<String> verifiedBurstSchemas =
        Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());

    // 内置压测靶机状态与可配参数
    private final AtomicInteger sinkDelayMs = new AtomicInteger(5);
    private final AtomicInteger sinkJitterMs = new AtomicInteger(5);
    private final AtomicInteger sinkFailureRatePercent = new AtomicInteger(0);
    private final AtomicLong sinkReceivedCount = new AtomicLong(0L);
    private final AtomicLong sinkSuccessCount = new AtomicLong(0L);
    private final AtomicLong sinkFailedCount = new AtomicLong(0L);
    private final AtomicLong sinkTotalBytes = new AtomicLong(0L);

    @Autowired(required = false)
    public void setSmartRoutingService(DownlinkSmartRoutingService smartRoutingService) {
        this.smartRoutingService = smartRoutingService;
    }

    @Autowired(required = false)
    public void setDownlinkMapper(DownlinkMapper downlinkMapper) {
        this.downlinkMapper = downlinkMapper;
    }

    public LoadTestEngineService(
        LoadTestMapper loadTestMapper,
        SequenceSource sequenceSource,
        BusinessInitiationService businessInitiationService,
        SingleBillTimeWarpService timeWarpService,
        Cim004ResponseService cim004ResponseService,
        Cim025Assembler cim025Assembler,
        MessageIdService messageIdService,
        TransportHeaderFactory headerFactory,
        TransportHeaderCodec headerCodec,
        XsdValidationService xsdValidationService,
        SimulatorXmlWriter xmlWriter,
        CommonNotificationXmlWriter commonNotificationXmlWriter,
        PublicControlXmlWriter publicControlXmlWriter,
        MessageRecorder messageRecorder,
        InboundMessageService inboundMessageService,
        OutboxService outboxService,
        OutboxMapper outboxMapper,
        MessageMapper messageMapper,
        BusinessMapper businessMapper,
        BusinessSubjectMapper businessSubjectMapper,
        ScenarioFactoryMapper scenarioFactoryMapper,
        DownlinkEndpointPolicy endpointPolicy,
        SimulatorProperties properties,
        BusinessDateProvider businessDateProvider,
        RestTemplate restTemplate,
        ObjectMapper objectMapper,
        Clock clock
    ) {
        this.loadTestMapper = loadTestMapper;
        this.sequenceSource = sequenceSource;
        this.businessInitiationService = businessInitiationService;
        this.timeWarpService = timeWarpService;
        this.cim004ResponseService = cim004ResponseService;
        this.cim025Assembler = cim025Assembler;
        this.messageIdService = messageIdService;
        this.headerFactory = headerFactory;
        this.headerCodec = headerCodec;
        this.xsdValidationService = xsdValidationService;
        this.xmlWriter = xmlWriter;
        this.commonNotificationXmlWriter = commonNotificationXmlWriter;
        this.publicControlXmlWriter = publicControlXmlWriter;
        this.messageRecorder = messageRecorder;
        this.inboundMessageService = inboundMessageService;
        this.outboxService = outboxService;
        this.outboxMapper = outboxMapper;
        this.messageMapper = messageMapper;
        this.businessMapper = businessMapper;
        this.businessSubjectMapper = businessSubjectMapper;
        this.scenarioFactoryMapper = scenarioFactoryMapper;
        this.endpointPolicy = endpointPolicy;
        this.properties = properties;
        this.businessDateProvider = businessDateProvider;
        this.restTemplate = restTemplate;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @PreDestroy
    public void shutdown() {
        for (ActiveRunState state : activeRuns.values()) {
            state.stopRequested.set(true);
            state.paused.set(false);
        }
        coordinatorExecutor.shutdownNow();
    }

    /**
     * 返回压测台目录：双模式模板、可用外部渠道与企业账号、工作站列表、下行路由现状与内置靶机状态。
     */
    public Map<String, Object> catalog(String localBaseUrl) {
        return catalog(localBaseUrl, null);
    }

    /**
     * 返回压测台目录，并附带当前浏览器请求 IP 以高亮/自动预选本机工作站。
     */
    public Map<String, Object> catalog(String localBaseUrl, String currentClientIp) {
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("businessTemplates", buildBusinessTemplates());
        result.put("burstTemplates", buildBurstTemplates());
        result.put("externalChannels", buildExternalChannels());
        result.put("workstations", listWorkstations());
        result.put("currentClientIp", currentClientIp == null ? "" : currentClientIp);
        result.put("defaultDownlinkUrl", endpointPolicy.effectiveDefaultUrl());
        result.put("localSinkUrl", resolveLocalSinkUrl(localBaseUrl));
        result.put("sinkConfig", sinkSnapshot());
        result.put("limits", buildLimits());
        result.put("businessDate", DATE_FMT.format(businessDateProvider.currentDate()));
        return result;
    }

    /**
     * 创建批量压测任务并立即启动后台异步准备阶段；HTTP 请求瞬时返回。
     */
    public Map<String, Object> createRun(LoadTestRequest request, String localBaseUrl) {
        if (request == null) {
            throw new BusinessValidationException("LOAD_TEST_REQUEST_REQUIRED", "压测请求不能为空");
        }
        String mode = normalizeMode(request.getMode());
        String templateCode = normalizeTemplate(mode, request.getTemplateCode());
        String fireMode = normalizeFireMode(request.getFireMode());
        int targetCount = clamp(
            request.getTargetCount() == null ? 500 : request.getTargetCount(),
            1,
            MAX_TARGET_COUNT
        );
        int targetTps = clamp(
            request.getTargetTps() == null ? 100 : request.getTargetTps(),
            0,
            MAX_TARGET_TPS
        );
        int concurrency = clamp(
            request.getConcurrency() == null ? 16 : request.getConcurrency(),
            1,
            MAX_CONCURRENCY
        );
        int prepareConcurrency = request.getPrepareConcurrency() == null
            ? autoPrepareConcurrency(targetCount)
            : clamp(request.getPrepareConcurrency(), 1, 8);

        TargetChannelContext targetCtx = resolveTargetChannelContext(request);
        String targetUrl = resolveTargetUrl(request, targetCtx.channelCode, localBaseUrl);
        if (blank(targetUrl)) {
            throw new BusinessValidationException(
                "LOAD_TEST_ENDPOINT_REQUIRED",
                "未解析到有效回调地址：请配置渠道下行地址、选择本机工作站、填写自定义地址或改用内置压测靶机"
            );
        }

        // 规范化写回请求对象，便于完整序列化保存
        request.setMode(mode);
        request.setTemplateCode(templateCode);
        request.setFireMode(fireMode);
        request.setTargetCount(targetCount);
        request.setTargetTps(targetTps);
        request.setConcurrency(concurrency);
        request.setPrepareConcurrency(prepareConcurrency);
        request.setTargetChannelCode(targetCtx.channelCode);
        request.setTargetParticipantCode(targetCtx.participantCode);
        if (blank(request.getBillType())) {
            request.setBillType("AC01");
        }
        if (request.getMinAmount() == null || request.getMinAmount().compareTo(BigDecimal.ONE) < 0) {
            request.setMinAmount(new BigDecimal("10000.00"));
        }
        if (request.getMaxAmount() == null
            || request.getMaxAmount().compareTo(request.getMinAmount()) < 0) {
            request.setMaxAmount(request.getMinAmount().max(new BigDecimal("500000.00")));
        }
        if (request.getMinTenorDays() == null || request.getMinTenorDays() < 1) {
            request.setMinTenorDays(30);
        }
        if (request.getMaxTenorDays() == null || request.getMaxTenorDays() < request.getMinTenorDays()) {
            request.setMaxTenorDays(Math.max(request.getMinTenorDays(), 180));
        }
        if (blank(request.getSettlementMode())) {
            request.setSettlementMode("ST01");
        }
        if (request.getPersistMessages() == null) {
            request.setPersistMessages(Boolean.FALSE);
        }
        if (request.getPayloadKb() == null || request.getPayloadKb() < 0) {
            request.setPayloadKb(2);
        } else if (request.getPayloadKb() > 200) {
            request.setPayloadKb(200);
        }

        if (MODE_REAL_BUSINESS.equals(mode)) {
            validateRealBusinessAccounts(templateCode, request.getBillType(), targetCtx);
        }

        Long runId = sequenceSource.next("LOAD_TEST_RUN_ID");
        LocalDateTime now = LocalDateTime.now(clock);
        LoadTestRunRecord record = new LoadTestRunRecord();
        record.setId(runId);
        record.setRunName(blank(request.getRunName())
            ? defaultRunName(mode, templateCode, targetCount, targetTps)
            : request.getRunName().trim());
        record.setMode(mode);
        record.setTemplateCode(templateCode);
        record.setFireMode(fireMode);
        record.setRunStatus("PREPARING");
        record.setTargetChannelCode(targetCtx.channelCode);
        record.setTargetParticipantCode(targetCtx.participantCode);
        record.setTargetUrl(targetUrl);
        record.setTargetCount(targetCount);
        record.setTargetTps(targetTps);
        record.setConcurrency(concurrency);
        record.setPreparedBills(0);
        record.setPreparedMessages(0);
        record.setSentCount(0);
        record.setSuccessCount(0);
        record.setFailedCount(0);
        record.setActualTps(BigDecimal.ZERO);
        record.setAvgLatencyMs(0L);
        record.setP95LatencyMs(0L);
        record.setP99LatencyMs(0L);
        record.setMaxLatencyMs(0L);
        record.setRequestJson(toJson(request));
        record.setMetricsJson("{}");
        record.setPrepareStartedAt(now);
        record.setCreatedAt(now);
        record.setUpdatedAt(now);
        loadTestMapper.insertRun(record);

        ActiveRunState state = new ActiveRunState(record, request, targetCtx);
        activeRuns.put(runId, state);

        coordinatorExecutor.submit(new Runnable() {
            @Override
            public void run() {
                executePreparePhase(state);
            }
        });

        return buildRunDetailMap(record, state);
    }

    /**
     * 蓄水就绪后一键开闸发射（READY_TO_FIRE -> FIRING）。
     */
    public Map<String, Object> fireRun(Long runId) {
        ActiveRunState state = activeRuns.get(runId);
        LoadTestRunRecord record = loadTestMapper.findRunById(runId);
        if (record == null) {
            throw new BusinessValidationException("LOAD_TEST_RUN_NOT_FOUND", "压测批次不存在: " + runId);
        }
        if ("FIRING".equals(record.getRunStatus()) || "PAUSED".equals(record.getRunStatus())) {
            return buildRunDetailMap(record, state);
        }
        if (!"READY_TO_FIRE".equals(record.getRunStatus())) {
            throw new BusinessValidationException(
                "LOAD_TEST_INVALID_STATE",
                "当前批次状态为 " + record.getRunStatus() + "，仅 READY_TO_FIRE 状态可开闸发射"
            );
        }
        if (state == null) {
            state = rebuildStateFromDatabase(record);
            if (state.packets.isEmpty()) {
                throw new BusinessValidationException(
                    "LOAD_TEST_NO_PACKETS",
                    "未找到可发射的蓄水报文（可能已被清理或无可发样本）"
                );
            }
            activeRuns.put(runId, state);
        }
        startFireAsync(state);
        return buildRunDetailMap(state.record, state);
    }

    /**
     * 暂停发射中的批次。
     */
    public Map<String, Object> pauseRun(Long runId) {
        ActiveRunState state = requireActiveRun(runId);
        if (!"FIRING".equals(state.liveStatus)) {
            throw new BusinessValidationException("LOAD_TEST_NOT_FIRING", "当前批次未处于发射中，无法暂停");
        }
        state.paused.set(true);
        state.pauseStartNanos = System.nanoTime();
        state.setLiveStatus("PAUSED");
        syncAndPersistSnapshot(state);
        return buildRunDetailMap(state.record, state);
    }

    /**
     * 恢复已暂停的发射批次。
     */
    public Map<String, Object> resumeRun(Long runId) {
        ActiveRunState state = requireActiveRun(runId);
        if (!"PAUSED".equals(state.liveStatus)) {
            throw new BusinessValidationException("LOAD_TEST_NOT_PAUSED", "当前批次未处于暂停状态");
        }
        long pStart = state.pauseStartNanos;
        if (pStart > 0L) {
            state.pausedTotalNanos.addAndGet(Math.max(0L, System.nanoTime() - pStart));
            state.pauseStartNanos = 0L;
        }
        state.rateLimiter.resetAfterPause();
        state.setLiveStatus("FIRING");
        state.paused.set(false);
        syncAndPersistSnapshot(state);
        return buildRunDetailMap(state.record, state);
    }

    /**
     * 停止准备中或发射中的批次，并取消未发出的蓄水 Outbox。
     */
    public Map<String, Object> stopRun(Long runId) {
        LoadTestRunRecord record = loadTestMapper.findRunById(runId);
        if (record == null) {
            throw new BusinessValidationException("LOAD_TEST_RUN_NOT_FOUND", "压测批次不存在: " + runId);
        }
        ActiveRunState state = activeRuns.get(runId);
        if (state != null) {
            state.stopRequested.set(true);
            state.paused.set(false);
            if ("READY_TO_FIRE".equals(state.liveStatus)) {
                finalizeStoppedStaged(state);
            }
            return buildRunDetailMap(state.record, state);
        }
        if ("PREPARING".equals(record.getRunStatus())
            || "READY_TO_FIRE".equals(record.getRunStatus())
            || "FIRING".equals(record.getRunStatus())
            || "PAUSED".equals(record.getRunStatus())) {
            LocalDateTime now = LocalDateTime.now(clock);
            cancelStagedOutboxesForRun(runId, "压测批次已手工停止", now);
            loadTestMapper.cancelPendingItemsByRunId(runId, now);
            record.setRunStatus("STOPPED");
            record.setFireFinishedAt(now);
            record.setUpdatedAt(now);
            loadTestMapper.updateRun(record);
        }
        return buildRunDetailMap(record, null);
    }

    /**
     * 运行中动态热调目标 TPS（0 表示不限速全速）。
     */
    public Map<String, Object> updateTargetTps(Long runId, int newTps) {
        int clamped = clamp(newTps, 0, MAX_TARGET_TPS);
        LoadTestRunRecord record = loadTestMapper.findRunById(runId);
        if (record == null) {
            throw new BusinessValidationException("LOAD_TEST_RUN_NOT_FOUND", "压测批次不存在: " + runId);
        }
        ActiveRunState state = activeRuns.get(runId);
        if (state != null) {
            state.rateLimiter.updateTps(clamped);
            state.record.setTargetTps(clamped);
            state.request.setTargetTps(clamped);
            persistSnapshot(state);
            return buildRunDetailMap(state.record, state);
        }
        record.setTargetTps(clamped);
        record.setUpdatedAt(LocalDateTime.now(clock));
        loadTestMapper.updateRun(record);
        return buildRunDetailMap(record, null);
    }

    /**
     * 对当前批次中投递失败的明细执行一键重发。
     */
    public Map<String, Object> retryFailed(Long runId) {
        LoadTestRunRecord record = loadTestMapper.findRunById(runId);
        if (record == null) {
            throw new BusinessValidationException("LOAD_TEST_RUN_NOT_FOUND", "压测批次不存在: " + runId);
        }
        if ("PREPARING".equals(record.getRunStatus()) || "FIRING".equals(record.getRunStatus())) {
            throw new BusinessValidationException("LOAD_TEST_STILL_RUNNING", "批次仍在运行中，请等待完成或停止后再重发失败样本");
        }
        List<LoadTestItemRecord> failedItems = loadTestMapper.findItemsByRunAndStatus(runId, "FAILED");
        if (failedItems.isEmpty()) {
            throw new BusinessValidationException("LOAD_TEST_NO_FAILED_ITEMS", "当前批次没有可重发的失败报文");
        }
        ActiveRunState existing = activeRuns.get(runId);
        List<PreparedPacket> retryPackets = new ArrayList<PreparedPacket>();
        for (LoadTestItemRecord item : failedItems) {
            byte[] rawBytes = null;
            if (existing != null) {
                rawBytes = existing.failedPayloadCache.get(item.getId());
            }
            if (rawBytes == null && item.getMessageInstanceId() != null) {
                MessagePayloadRecord payload = messageMapper.findPayload(item.getMessageInstanceId());
                if (payload != null) {
                    rawBytes = payload.getRawTransportBytes();
                }
            }
            if (rawBytes == null) {
                // 轻量模式若已重启释放内存，重新基于原类型补造一条等量合规报文进行重测
                rawBytes = buildBurstPacketBytes(
                    item.getMessageCode(),
                    item.getTargetChannelCode() != null ? item.getTargetChannelCode() : record.getTargetChannelCode(),
                    item.getPackageNo(),
                    2
                );
            }
            PreparedPacket packet = new PreparedPacket(
                item.getId(),
                item.getSeqNo(),
                item.getItemKind(),
                item.getMessageCode(),
                item.getMessageId(),
                item.getPackageNo(),
                item.getBillId(),
                item.getMessageInstanceId(),
                item.getOutboxId(),
                item.getTargetChannelCode(),
                rawBytes,
                true
            );
            retryPackets.add(packet);
        }

        LoadTestRequest parsedReq = parseRequest(record.getRequestJson());
        TargetChannelContext targetCtx = new TargetChannelContext(
            record.getTargetChannelCode(),
            record.getTargetParticipantCode(),
            null,
            null
        );
        ActiveRunState retryState = new ActiveRunState(record, parsedReq, targetCtx);
        retryState.isRetryPass = true;
        retryState.retryPassNo = existing != null ? existing.retryPassNo + 1 : 2;
        retryState.preparedBills.set(record.getPreparedBills() == null ? 0 : record.getPreparedBills());
        retryState.preparedMessages.set(
            Math.max(
                record.getPreparedMessages() == null ? 0 : record.getPreparedMessages(),
                retryPackets.size()
            )
        );
        if (existing != null) {
            retryState.prepareErrors.set(existing.prepareErrors.get());
        }
        retryState.packets.addAll(retryPackets);
        // 保留既有成功数，仅扣减即将重测的失败数，使重测后统计口径准确
        int baseSuccess = record.getSuccessCount() == null ? 0 : record.getSuccessCount();
        int remainingFailed = Math.max(0, (record.getFailedCount() == null ? 0 : record.getFailedCount()) - retryPackets.size());
        retryState.baseSuccessOffset = baseSuccess;
        retryState.baseFailedOffset = remainingFailed;
        activeRuns.put(runId, retryState);

        startFireAsync(retryState);
        return buildRunDetailMap(retryState.record, retryState);
    }

    /**
     * 清理指定压测批次台账，并自动取消该批次尚未发出的 STAGED Outbox。
     */
    public Map<String, Object> cleanupRun(Long runId) {
        LoadTestRunRecord record = loadTestMapper.findRunById(runId);
        if (record == null) {
            throw new BusinessValidationException("LOAD_TEST_RUN_NOT_FOUND", "压测批次不存在: " + runId);
        }
        ActiveRunState state = activeRuns.remove(runId);
        if (state != null) {
            state.stopRequested.set(true);
            state.paused.set(false);
            state.packets.clear();
            state.failedPayloadCache.clear();
        }
        LocalDateTime now = LocalDateTime.now(clock);
        int canceledOutboxes = cancelStagedOutboxesForRun(runId, "压测批次已清理", now);
        int deletedItems = loadTestMapper.deleteItemsByRunId(runId);
        loadTestMapper.deleteRunById(runId);
        Map<String, Object> res = new LinkedHashMap<String, Object>();
        res.put("runId", runId);
        res.put("canceledOutboxes", canceledOutboxes);
        res.put("deletedItems", deletedItems);
        res.put("message", "已清理压测批次 #" + runId + "（取消未发蓄水下行 " + canceledOutboxes + " 条，清理样本明细 " + deletedItems + " 条）");
        return res;
    }

    /**
     * 分页查询压测批次列表。
     */
    public Map<String, Object> listRuns(String mode, String runStatus, int page, int size) {
        int safePage = Math.max(page, 0);
        int safeSize = clamp(size, 1, 100);
        List<LoadTestRunRecord> rows = loadTestMapper.findRuns(
            blankToNull(mode),
            blankToNull(runStatus),
            safePage * safeSize,
            safeSize
        );
        long total = loadTestMapper.countRuns(blankToNull(mode), blankToNull(runStatus));
        List<Map<String, Object>> items = new ArrayList<Map<String, Object>>();
        for (LoadTestRunRecord row : rows) {
            ActiveRunState active = activeRuns.get(row.getId());
            items.add(buildRunSummaryMap(active != null ? active.record : row, active));
        }
        Map<String, Object> res = new LinkedHashMap<String, Object>();
        res.put("items", items);
        res.put("total", total);
        res.put("page", safePage);
        res.put("size", safeSize);
        return res;
    }

    /**
     * 查询单个压测批次实时详情（优先合并内存实时状态，确保 500ms 轮询丝滑无延迟）。
     */
    public Map<String, Object> getRunDetail(Long runId) {
        ActiveRunState state = activeRuns.get(runId);
        if (state != null) {
            return buildRunDetailMap(state.record, state);
        }
        LoadTestRunRecord record = loadTestMapper.findRunById(runId);
        if (record == null) {
            throw new BusinessValidationException("LOAD_TEST_RUN_NOT_FOUND", "压测批次不存在: " + runId);
        }
        return buildRunDetailMap(record, null);
    }

    /**
     * 分页查询某个压测批次下的投递样本/失败明细。
     */
    public Map<String, Object> listItems(Long runId, String itemStatus, int page, int size) {
        int safePage = Math.max(page, 0);
        int safeSize = clamp(size, 1, 100);
        List<LoadTestItemRecord> rows = loadTestMapper.findItems(
            runId,
            blankToNull(itemStatus),
            safePage * safeSize,
            safeSize
        );
        long total = loadTestMapper.countItems(runId, blankToNull(itemStatus));
        Map<String, Object> res = new LinkedHashMap<String, Object>();
        res.put("items", rows);
        res.put("total", total);
        res.put("page", safePage);
        res.put("size", safeSize);
        return res;
    }

    /**
     * 内置压测靶机回环接收处理（供演示或本机压测自检使用）。
     */
    public ResponseEntity<Map<String, Object>> handleSink(byte[] payload) {
        long seq = sinkReceivedCount.incrementAndGet();
        int bytesLen = payload == null ? 0 : payload.length;
        sinkTotalBytes.addAndGet(bytesLen);

        int delay = sinkDelayMs.get();
        int jitter = sinkJitterMs.get();
        int sleepMs = delay + (jitter > 0 ? ThreadLocalRandom.current().nextInt(jitter + 1) : 0);
        if (sleepMs > 0) {
            try {
                Thread.sleep(sleepMs);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }

        int failRate = sinkFailureRatePercent.get();
        if (failRate > 0 && ThreadLocalRandom.current().nextInt(100) < failRate) {
            sinkFailedCount.incrementAndGet();
            Map<String, Object> err = new LinkedHashMap<String, Object>();
            err.put("status", "SIMULATED_OVERLOAD");
            err.put("seq", seq);
            err.put("message", "内置压测靶机按配置模拟返回 HTTP 503");
            return ResponseEntity.status(503).body(err);
        }

        boolean validHeader = payload != null
            && payload.length >= TransportHeaderCodec.HEADER_LENGTH
            && payload[0] == '{'
            && payload[1] == 'H'
            && payload[2] == ':';
        sinkSuccessCount.incrementAndGet();
        Map<String, Object> ok = new LinkedHashMap<String, Object>();
        ok.put("status", "ACCEPTED");
        ok.put("seq", seq);
        ok.put("bytes", bytesLen);
        ok.put("validHeader", validHeader);
        return ResponseEntity.ok(ok);
    }

    public Map<String, Object> sinkSnapshot() {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("simulatedDelayMs", sinkDelayMs.get());
        m.put("jitterMs", sinkJitterMs.get());
        m.put("failureRatePercent", sinkFailureRatePercent.get());
        m.put("receivedCount", sinkReceivedCount.get());
        m.put("successCount", sinkSuccessCount.get());
        m.put("failedCount", sinkFailedCount.get());
        m.put("totalBytes", sinkTotalBytes.get());
        return m;
    }

    public Map<String, Object> updateSinkConfig(LoadTestSinkConfigRequest req) {
        if (req != null) {
            if (req.getSimulatedDelayMs() != null) {
                sinkDelayMs.set(clamp(req.getSimulatedDelayMs(), 0, 2000));
            }
            if (req.getJitterMs() != null) {
                sinkJitterMs.set(clamp(req.getJitterMs(), 0, 1000));
            }
            if (req.getFailureRatePercent() != null) {
                sinkFailureRatePercent.set(clamp(req.getFailureRatePercent(), 0, 100));
            }
        }
        return sinkSnapshot();
    }

    public Map<String, Object> resetSinkStats() {
        sinkReceivedCount.set(0L);
        sinkSuccessCount.set(0L);
        sinkFailedCount.set(0L);
        sinkTotalBytes.set(0L);
        return sinkSnapshot();
    }

    // =========================================================================
    // 准备阶段：模式 A（真实业务批量造票） & 模式 B（纯下行报文洪峰）
    // =========================================================================

    private void executePreparePhase(ActiveRunState state) {
        try {
            if (MODE_REAL_BUSINESS.equals(state.record.getMode())) {
                prepareRealBusinessBatch(state);
            } else {
                prepareDownlinkBurst(state);
            }
            if (state.stopRequested.get()) {
                finalizeStoppedStaged(state);
                return;
            }
            LocalDateTime now = LocalDateTime.now(clock);
            int preparedMsgs = state.packets.size();
            state.preparedMessages.set(preparedMsgs);
            synchronized (state.dbLock) {
                state.record.setPrepareFinishedAt(now);
                state.record.setPreparedBills(state.preparedBills.get());
                state.record.setPreparedMessages(preparedMsgs);
            }
            if (state.packets.isEmpty()) {
                synchronized (state.dbLock) {
                    state.setLiveStatus("FAILED");
                    state.record.setErrorMessage(
                        abbreviate(
                            blank(state.firstPrepareError.get())
                                ? "准备阶段未生成任何可发射的下行报文，请检查目标渠道或企业账号配置"
                                : state.firstPrepareError.get(),
                            460
                        )
                    );
                }
                syncAndPersistSnapshot(state);
                activeRuns.remove(state.record.getId());
                return;
            }
            if (state.prepareErrors.get() > 0) {
                String prefix = state.prepareAbortedByErrors.get()
                    ? "造票阶段连续失败触发熔断（成功 " + state.preparedBills.get()
                        + " / 失败 " + state.prepareErrors.get() + "）："
                    : "造票阶段部分失败（失败 " + state.prepareErrors.get() + " 张）：";
                String errText = abbreviate(
                    prefix + (blank(state.firstPrepareError.get()) ? "未知异常" : state.firstPrepareError.get()),
                    460
                );
                synchronized (state.dbLock) {
                    state.record.setErrorMessage(errText);
                }
            }

            if (FIRE_AUTO.equals(state.record.getFireMode())) {
                // 造完自动发射模式直接原子进入 FIRING，避免短暂暴露 READY_TO_FIRE 导致前端轮询误停
                startFireAsync(state);
            } else {
                state.setLiveStatus("READY_TO_FIRE");
                syncAndPersistSnapshot(state);
            }
        } catch (Exception ex) {
            LOGGER.error("Load test prepare failed for run {}", state.record.getId(), ex);
            LocalDateTime now = LocalDateTime.now(clock);
            synchronized (state.dbLock) {
                state.setLiveStatus("FAILED");
                state.record.setPrepareFinishedAt(now);
                state.record.setErrorMessage(abbreviate(ex.getMessage(), 460));
            }
            syncAndPersistSnapshot(state);
            activeRuns.remove(state.record.getId());
        }
    }

    /**
     * 模式 A：真实业务批量造票并捕获全部外部下行 Outbox（STAGED 蓄水）。
     */
    private void prepareRealBusinessBatch(final ActiveRunState state) throws Exception {
        final List<BusinessInitiationAccount> allAccounts = businessInitiationService.accounts();
        final BusinessInitiationAccount targetAccount = resolveExternalAccount(
            allAccounts,
            state.targetCtx.channelCode,
            state.targetCtx.participantCode
        );
        final BusinessInitiationAccount internalDrawer = pickInternalEnterprise(allAccounts, null, targetAccount);
        final BusinessInitiationAccount internalHolder = pickInternalEnterprise(allAccounts, internalDrawer, targetAccount);
        final BusinessInitiationAccount internalAcceptor = pickInternalAcceptorBank(allAccounts);
        final BusinessInitiationAccount targetDiscountInvestor = resolveDiscountInvestorAccount(
            allAccounts,
            state.targetCtx.channelCode,
            targetAccount
        );

        final int total = state.record.getTargetCount();
        final int prepThreads = Math.min(
            Math.max(1, state.request.getPrepareConcurrency() == null ? 4 : state.request.getPrepareConcurrency()),
            Math.max(1, total)
        );
        final AtomicInteger cursor = new AtomicInteger(0);
        final AtomicInteger itemSeq = new AtomicInteger(0);
        final CountDownLatch latch = new CountDownLatch(prepThreads);
        ExecutorService prepPool = Executors.newFixedThreadPool(
            prepThreads,
            daemonThreadFactory("load-test-prep-" + state.record.getId() + "-")
        );

        try {
            for (int w = 0; w < prepThreads; w++) {
                prepPool.submit(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            while (!state.stopRequested.get() && !state.prepareAbortedByErrors.get()) {
                                int idx = cursor.getAndIncrement();
                                if (idx >= total) {
                                    break;
                                }
                                try {
                                    generateOneRealBusinessBill(
                                        state,
                                        idx + 1,
                                        itemSeq,
                                        internalDrawer,
                                        internalHolder,
                                        internalAcceptor,
                                        targetAccount,
                                        targetDiscountInvestor
                                    );
                                    state.consecutivePrepareErrors.set(0);
                                    int done = state.preparedBills.incrementAndGet();
                                    if (done % 10 == 0 || done == total) {
                                        persistSnapshotThrottled(state);
                                    }
                                } catch (Exception ex) {
                                    int errTotal = state.prepareErrors.incrementAndGet();
                                    int consec = state.consecutivePrepareErrors.incrementAndGet();
                                    String errMsg = "第 " + (idx + 1) + " 张造票失败：" + abbreviate(ex.getMessage(), 320);
                                    state.firstPrepareError.compareAndSet(null, errMsg);
                                    // 连续失败熔断：若 0 成功且连续失败 5 次，或中途连续失败 20 次，立即停止盲跑并上报原因
                                    if ((state.preparedBills.get() == 0 && consec >= 5) || consec >= 20) {
                                        if (state.prepareAbortedByErrors.compareAndSet(false, true)) {
                                            LOGGER.warn(
                                                "LoadTest run {} aborted prepare early after {} consecutive errors (total errors={}): {}",
                                                state.record.getId(),
                                                consec,
                                                errTotal,
                                                ex.getMessage()
                                            );
                                        }
                                    }
                                    if (errTotal <= 10 || errTotal % 50 == 0) {
                                        LOGGER.warn(
                                            "LoadTest run {} bill #{} prepare failed: {}",
                                            state.record.getId(),
                                            idx + 1,
                                            ex.getMessage()
                                        );
                                    }
                                    persistSnapshotThrottled(state);
                                }
                            }
                        } finally {
                            latch.countDown();
                        }
                    }
                });
            }
            latch.await();
        } finally {
            prepPool.shutdownNow();
        }
    }

    private void generateOneRealBusinessBill(
        final ActiveRunState state,
        int billIndex,
        final AtomicInteger itemSeq,
        BusinessInitiationAccount internalDrawer,
        BusinessInitiationAccount internalHolder,
        BusinessInitiationAccount internalAcceptor,
        BusinessInitiationAccount targetAccount,
        BusinessInitiationAccount targetDiscountInvestor
    ) {
        final String tpl = state.record.getTemplateCode();
        final LocalDate today = businessDateProvider.currentDate();
        final BigDecimal amount = randomAmount(state.request.getMinAmount(), state.request.getMaxAmount());
        final int tenorDays = randomTenor(state.request.getMinTenorDays(), state.request.getMaxTenorDays());
        final LocalDate dueDate = today.plusDays(tenorDays);
        final String billType = "AC02".equalsIgnoreCase(state.request.getBillType()) ? "AC02" : "AC01";
        final String settlementMode = "ST02".equalsIgnoreCase(state.request.getSettlementMode()) ? "ST02" : "ST01";
        final BusinessInitiationAccount chosenAcceptor = "AC02".equals(billType) ? internalDrawer : internalAcceptor;

        final List<StagedCapture> captured = new ArrayList<StagedCapture>();
        final ScenarioExecutionContext.StagedOutboxListener collector =
            new ScenarioExecutionContext.StagedOutboxListener() {
                @Override
                public void onStaged(OutboxRecord outbox, MessageRecord message) {
                    captured.add(new StagedCapture(outbox, message));
                }
            };

        BillRecord finalBill = null;
        if (TPL_ISSUE_DELIVERY.equals(tpl)) {
            // 1) 内场出票登记 + 提示承兑（承兑人由虚拟机构自动签收，抑制中间 Outbox）
            BusinessInitiationRequest issueReq = new BusinessInitiationRequest();
            issueReq.setBusinessCode("ISSUE");
            issueReq.setInitiatorChannelCode(internalDrawer.getChannelCode());
            issueReq.setInitiatorParticipantCode(internalDrawer.getParticipantCode());
            issueReq.setReceiverChannelCode(chosenAcceptor.getChannelCode());
            issueReq.setReceiverParticipantCode(chosenAcceptor.getParticipantCode());
            issueReq.setPayeeChannelCode(targetAccount.getChannelCode());
            issueReq.setPayeeParticipantCode(targetAccount.getParticipantCode());
            issueReq.setAmount(amount);
            issueReq.setDueDate(DATE_FMT.format(dueDate));
            issueReq.setSplitFlag("1");
            issueReq.setTransferabilityMark("EM00");
            issueReq.setBusinessCategory(billType);
            issueReq.setNote("LT#" + state.record.getId() + "-" + billIndex);

            InboundResult issueRes;
            try (ScenarioExecutionContext.Scope ignored = ScenarioExecutionContext.enterLoadTest(
                state.record.getId(), true, true, "AUTO_ACCEPT", false, false, null
            )) {
                issueRes = businessInitiationService.initiate(issueReq);
            }
            requireInitiationNotRejected(issueRes, "出票登记");
            BillRecord bill = findLatestBillByMessageId(issueRes.getMessageInstanceId());
            finalBill = bill;

            BusinessInitiationRequest acceptReq = new BusinessInitiationRequest();
            acceptReq.setBusinessCode("ACCEPTANCE");
            acceptReq.setInitiatorChannelCode(internalDrawer.getChannelCode());
            acceptReq.setInitiatorParticipantCode(internalDrawer.getParticipantCode());
            acceptReq.setBillId(bill.getId());
            acceptReq.setReceiverChannelCode(chosenAcceptor.getChannelCode());
            acceptReq.setReceiverParticipantCode(chosenAcceptor.getParticipantCode());
            InboundResult acceptRes;
            try (ScenarioExecutionContext.Scope ignored = ScenarioExecutionContext.enterLoadTest(
                state.record.getId(), true, true, "AUTO_ACCEPT", false, false, null
            )) {
                acceptRes = businessInitiationService.initiate(acceptReq);
            }
            requireInitiationNotRejected(acceptRes, "提示承兑");

            // 2) 提示收票（NES.003）发往外部目标企业，蓄水捕获 CIM.003 + CIM.025
            BusinessInitiationRequest deliveryReq = new BusinessInitiationRequest();
            deliveryReq.setBusinessCode("COLLECTION");
            deliveryReq.setInitiatorChannelCode(internalDrawer.getChannelCode());
            deliveryReq.setInitiatorParticipantCode(internalDrawer.getParticipantCode());
            deliveryReq.setBillId(bill.getId());
            deliveryReq.setReceiverChannelCode(targetAccount.getChannelCode());
            deliveryReq.setReceiverParticipantCode(targetAccount.getParticipantCode());
            InboundResult deliveryRes;
            try (ScenarioExecutionContext.Scope ignored = ScenarioExecutionContext.enterLoadTest(
                state.record.getId(), true, false, null, true, true, collector
            )) {
                deliveryRes = businessInitiationService.initiate(deliveryReq);
            }
            requireInitiationNotRejected(deliveryRes, "提示收票");
        } else if (TPL_ENDORSE_PENDING.equals(tpl)
            || TPL_PLEDGE_PENDING.equals(tpl)
            || TPL_DISCOUNT_PENDING.equals(tpl)) {
            // 1) 内场三合一秒出已持票
            BillRecord bill = createInternalHeldBill(
                state.record.getId(),
                billIndex,
                internalDrawer,
                chosenAcceptor,
                internalHolder,
                amount,
                dueDate,
                billType
            );
            finalBill = bill;

            // 2) 发起背书 / 质押 / 贴现指向外部目标渠道，蓄水捕获下行
            BusinessInitiationRequest actionReq = new BusinessInitiationRequest();
            actionReq.setInitiatorChannelCode(internalHolder.getChannelCode());
            actionReq.setInitiatorParticipantCode(internalHolder.getParticipantCode());
            actionReq.setBillId(bill.getId());
            actionReq.setAmount(amount);
            actionReq.setNote("LT#" + state.record.getId() + "-" + billIndex);

            if (TPL_ENDORSE_PENDING.equals(tpl)) {
                actionReq.setBusinessCode("ENDORSEMENT");
                actionReq.setReceiverChannelCode(targetAccount.getChannelCode());
                actionReq.setReceiverParticipantCode(targetAccount.getParticipantCode());
            } else if (TPL_PLEDGE_PENDING.equals(tpl)) {
                actionReq.setBusinessCode("PLEDGE");
                actionReq.setReceiverChannelCode(targetAccount.getChannelCode());
                actionReq.setReceiverParticipantCode(targetAccount.getParticipantCode());
            } else {
                actionReq.setBusinessCode("DISCOUNT");
                actionReq.setReceiverChannelCode(targetDiscountInvestor.getChannelCode());
                actionReq.setReceiverParticipantCode(targetDiscountInvestor.getParticipantCode());
                actionReq.setBusinessCategory("BC08");
                actionReq.setSettlementMode(settlementMode);
                actionReq.setDiscountRate(new BigDecimal("0.024"));
            }

            InboundResult actionRes;
            try (ScenarioExecutionContext.Scope ignored = ScenarioExecutionContext.enterLoadTest(
                state.record.getId(), true, false, null, true, true, collector
            )) {
                actionRes = businessInitiationService.initiate(actionReq);
            }
            requireInitiationNotRejected(actionRes, actionReq.getBusinessCode());
        } else if (TPL_PROMPT_PAYMENT.equals(tpl)) {
            // 1) AC01 银票由目标外部渠道金融机构承兑；AC02 商票由目标外部企业作为出票人兼承兑人签发并自承兑。
            //    完成承兑（模拟器静默代签）与内场持票人收票后，时空机折叠至今日到期，发起 NES.010 提示付款至目标外部渠道。
            BusinessInitiationAccount promptDrawer = "AC02".equals(billType) ? targetAccount : internalDrawer;
            BusinessInitiationAccount promptAcceptor = "AC02".equals(billType) ? targetAccount : targetDiscountInvestor;
            BusinessInitiationRequest issueReq = new BusinessInitiationRequest();
            issueReq.setBusinessCode("ISSUE");
            issueReq.setInitiatorChannelCode(promptDrawer.getChannelCode());
            issueReq.setInitiatorParticipantCode(promptDrawer.getParticipantCode());
            issueReq.setReceiverChannelCode(promptAcceptor.getChannelCode());
            issueReq.setReceiverParticipantCode(promptAcceptor.getParticipantCode());
            issueReq.setPayeeChannelCode(internalHolder.getChannelCode());
            issueReq.setPayeeParticipantCode(internalHolder.getParticipantCode());
            issueReq.setAmount(amount);
            issueReq.setDueDate(DATE_FMT.format(dueDate));
            issueReq.setSplitFlag("1");
            issueReq.setTransferabilityMark("EM00");
            issueReq.setBusinessCategory(billType);
            issueReq.setNote("LT#" + state.record.getId() + "-" + billIndex);

            InboundResult issueRes;
            try (ScenarioExecutionContext.Scope ignored = ScenarioExecutionContext.enterLoadTest(
                state.record.getId(), true, true, "AUTO_ACCEPT", false, false, null
            )) {
                issueRes = businessInitiationService.initiate(issueReq);
            }
            requireInitiationNotRejected(issueRes, "出票登记");
            BillRecord bill = findLatestBillByMessageId(issueRes.getMessageInstanceId());
            finalBill = bill;

            // 提示承兑至外部承兑方并由模拟器静默代签
            BusinessInitiationRequest acceptReq = new BusinessInitiationRequest();
            acceptReq.setBusinessCode("ACCEPTANCE");
            acceptReq.setInitiatorChannelCode(promptDrawer.getChannelCode());
            acceptReq.setInitiatorParticipantCode(promptDrawer.getParticipantCode());
            acceptReq.setBillId(bill.getId());
            acceptReq.setReceiverChannelCode(promptAcceptor.getChannelCode());
            acceptReq.setReceiverParticipantCode(promptAcceptor.getParticipantCode());
            InboundResult acceptRes;
            try (ScenarioExecutionContext.Scope ignored = ScenarioExecutionContext.enterLoadTest(
                state.record.getId(), true, true, null, true, false, null
            )) {
                acceptRes = businessInitiationService.initiate(acceptReq);
            }
            requireInitiationNotRejected(acceptRes, "提示承兑");
            proxySignLatestApplication(state.record.getId(), acceptRes.getMessageInstanceId(), true);

            // 提示收票至内场持票人（虚拟自动签收）
            BusinessInitiationRequest deliveryReq = new BusinessInitiationRequest();
            deliveryReq.setBusinessCode("COLLECTION");
            deliveryReq.setInitiatorChannelCode(promptDrawer.getChannelCode());
            deliveryReq.setInitiatorParticipantCode(promptDrawer.getParticipantCode());
            deliveryReq.setBillId(bill.getId());
            deliveryReq.setReceiverChannelCode(internalHolder.getChannelCode());
            deliveryReq.setReceiverParticipantCode(internalHolder.getParticipantCode());
            InboundResult deliveryRes;
            try (ScenarioExecutionContext.Scope ignored = ScenarioExecutionContext.enterLoadTest(
                state.record.getId(), true, true, "AUTO_ACCEPT", false, false, null
            )) {
                deliveryRes = businessInitiationService.initiate(deliveryReq);
            }
            requireInitiationNotRejected(deliveryRes, "提示收票");

            // 单票时空机折叠至今日到期
            SingleBillTimeWarpRequest warpReq = new SingleBillTimeWarpRequest();
            warpReq.setPackageNo(bill.getPackageNo());
            warpReq.setMode("SET_DUE_OFFSET");
            warpReq.setDueOffsetDays(0);
            warpReq.setTriggerPromptPayment(Boolean.FALSE);
            warpReq.setTriggerRepoMaturity(Boolean.FALSE);
            warpReq.setOperatorSource("LOAD_TEST");
            timeWarpService.warp(warpReq);

            // 内场持票人发起 NES.011 提示付款（规范强制 ST01 DVP），发往外部承兑渠道，蓄水捕获下行
            BusinessInitiationRequest promptReq = new BusinessInitiationRequest();
            promptReq.setBusinessCode("PROMPT_PAYMENT");
            promptReq.setInitiatorChannelCode(internalHolder.getChannelCode());
            promptReq.setInitiatorParticipantCode(internalHolder.getParticipantCode());
            promptReq.setBillId(bill.getId());
            promptReq.setSettlementMode("ST01");
            promptReq.setNote("LT#" + state.record.getId() + "-" + billIndex);
            InboundResult promptRes;
            try (ScenarioExecutionContext.Scope ignored = ScenarioExecutionContext.enterLoadTest(
                state.record.getId(), true, false, null, true, true, collector
            )) {
                promptRes = businessInitiationService.initiate(promptReq);
            }
            if (promptRes != null && "REJECTED".equalsIgnoreCase(promptRes.getStatus())) {
                throw new BusinessValidationException("LOAD_TEST_PROMPT_REJECTED", promptRes.getResultMessage());
            }
        } else {
            // TPL_READY_HELD_SYNC：直接造出归外部企业持有的已承兑可流转真票，并补推终态 CIM.025.001
            BusinessInitiationRequest issueReq = new BusinessInitiationRequest();
            issueReq.setBusinessCode("ISSUE");
            issueReq.setInitiatorChannelCode(internalDrawer.getChannelCode());
            issueReq.setInitiatorParticipantCode(internalDrawer.getParticipantCode());
            issueReq.setReceiverChannelCode(chosenAcceptor.getChannelCode());
            issueReq.setReceiverParticipantCode(chosenAcceptor.getParticipantCode());
            issueReq.setPayeeChannelCode(targetAccount.getChannelCode());
            issueReq.setPayeeParticipantCode(targetAccount.getParticipantCode());
            issueReq.setAmount(amount);
            issueReq.setDueDate(DATE_FMT.format(dueDate));
            issueReq.setSplitFlag("1");
            issueReq.setTransferabilityMark("EM00");
            issueReq.setBusinessCategory(billType);
            issueReq.setNote("LT#" + state.record.getId() + "-" + billIndex);

            InboundResult issueRes;
            try (ScenarioExecutionContext.Scope ignored = ScenarioExecutionContext.enterLoadTest(
                state.record.getId(), true, true, "AUTO_ACCEPT", false, false, null
            )) {
                issueRes = businessInitiationService.initiate(issueReq);
            }
            requireInitiationNotRejected(issueRes, "出票登记");
            BillRecord bill = findLatestBillByMessageId(issueRes.getMessageInstanceId());

            BusinessInitiationRequest acceptReq = new BusinessInitiationRequest();
            acceptReq.setBusinessCode("ACCEPTANCE");
            acceptReq.setInitiatorChannelCode(internalDrawer.getChannelCode());
            acceptReq.setInitiatorParticipantCode(internalDrawer.getParticipantCode());
            acceptReq.setBillId(bill.getId());
            acceptReq.setReceiverChannelCode(chosenAcceptor.getChannelCode());
            acceptReq.setReceiverParticipantCode(chosenAcceptor.getParticipantCode());
            InboundResult acceptRes;
            try (ScenarioExecutionContext.Scope ignored = ScenarioExecutionContext.enterLoadTest(
                state.record.getId(), true, true, "AUTO_ACCEPT", false, false, null
            )) {
                acceptRes = businessInitiationService.initiate(acceptReq);
            }
            requireInitiationNotRejected(acceptRes, "提示承兑");

            BusinessInitiationRequest deliveryReq = new BusinessInitiationRequest();
            deliveryReq.setBusinessCode("COLLECTION");
            deliveryReq.setInitiatorChannelCode(internalDrawer.getChannelCode());
            deliveryReq.setInitiatorParticipantCode(internalDrawer.getParticipantCode());
            deliveryReq.setBillId(bill.getId());
            deliveryReq.setReceiverChannelCode(targetAccount.getChannelCode());
            deliveryReq.setReceiverParticipantCode(targetAccount.getParticipantCode());
            InboundResult deliveryRes;
            try (ScenarioExecutionContext.Scope ignored = ScenarioExecutionContext.enterLoadTest(
                state.record.getId(), true, true, null, true, false, null
            )) {
                deliveryRes = businessInitiationService.initiate(deliveryReq);
            }
            requireInitiationNotRejected(deliveryRes, "提示收票");
            proxySignLatestApplication(state.record.getId(), deliveryRes.getMessageInstanceId(), true);

            finalBill = findLatestBillByPackage(bill.getPackageNo());
            try (ScenarioExecutionContext.Scope ignored = ScenarioExecutionContext.enterLoadTest(
                state.record.getId(), true, false, null, false, true, collector
            )) {
                emitFinalCim025(finalBill, targetAccount.getChannelCode());
            }
        }

        // 将本次业务捕获到的所有 STAGED Outbox 写入压测明细表和内存待发射队列
        LocalDateTime now = LocalDateTime.now(clock);
        for (StagedCapture cap : captured) {
            MessagePayloadRecord payloadRecord = messageMapper.findPayload(cap.outbox.getMessageInstanceId());
            if (payloadRecord == null || payloadRecord.getRawTransportBytes() == null) {
                continue;
            }
            int seq = itemSeq.incrementAndGet();
            Long itemId = sequenceSource.next("LOAD_TEST_ITEM_ID");
            LoadTestItemRecord item = new LoadTestItemRecord();
            item.setId(itemId);
            item.setRunId(state.record.getId());
            item.setSeqNo(seq);
            item.setItemKind("REAL_OUTBOX");
            item.setMessageCode(cap.message.getMessageCode());
            item.setMessageId(cap.message.getMessageId());
            item.setPackageNo(
                !blank(cap.message.getBusinessPackageNo())
                    ? cap.message.getBusinessPackageNo()
                    : (finalBill == null ? null : finalBill.getPackageNo())
            );
            item.setBillId(finalBill == null ? null : finalBill.getId());
            item.setMessageInstanceId(cap.message.getId());
            item.setOutboxId(cap.outbox.getId());
            item.setTargetChannelCode(state.targetCtx.channelCode);
            item.setEndpointUrl(state.record.getTargetUrl());
            item.setItemStatus("READY");
            item.setCreatedAt(now);
            item.setUpdatedAt(now);
            loadTestMapper.insertItem(item);

            state.packets.add(new PreparedPacket(
                itemId,
                seq,
                "REAL_OUTBOX",
                item.getMessageCode(),
                item.getMessageId(),
                item.getPackageNo(),
                item.getBillId(),
                item.getMessageInstanceId(),
                item.getOutboxId(),
                item.getTargetChannelCode(),
                payloadRecord.getRawTransportBytes(),
                true
            ));
            state.preparedMessages.incrementAndGet();
        }
    }

    /**
     * 模式 B：高速批量构造 100% 合规的 CPES 下行报文洪峰（支持轻量模式与完整落库留痕模式）。
     */
    private void prepareDownlinkBurst(ActiveRunState state) {
        int total = state.record.getTargetCount();
        boolean persistAll = Boolean.TRUE.equals(state.request.getPersistMessages());
        int payloadKb = state.request.getPayloadKb() == null ? 2 : state.request.getPayloadKb();
        String tpl = state.record.getTemplateCode();
        String targetChannel = state.targetCtx.channelCode;
        LocalDateTime now = LocalDateTime.now(clock);

        for (int i = 0; i < total; i++) {
            if (state.stopRequested.get()) {
                break;
            }
            String messageCode = resolveBurstMessageCode(tpl, i);
            String packageNo = messageIdService.nextBillPackageNo('5', "102100000010");
            String messageId = messageIdService.nextExchangeMessageId();
            LocalDateTime createdAt = LocalDateTime.now(clock);
            String xml = buildBurstXml(
                messageCode,
                messageId,
                createdAt,
                targetChannel,
                state.targetCtx.participantCode,
                packageNo,
                payloadKb,
                state.record.getId(),
                i + 1
            );
            String normalizedXml = XmlDeclarations.ensureDeclaration(xml);
            byte[] bodyBytes = normalizedXml.getBytes(StandardCharsets.UTF_8);

            // 每种下行报文模板首次生成时强制通过官方 xsd/down 校验，保证 100% 协议合规
            if (verifiedBurstSchemas.add(messageCode)) {
                XmlDeclarations.validateProlog(bodyBytes);
                xsdValidationService.validate(messageCode, "D", bodyBytes);
            }

            TransportHeader header = headerFactory.outgoing(
                messageCode,
                messageId,
                properties.getExchangeChannelCode(),
                targetChannel,
                properties.getExchangeChannelCode(),
                targetChannel,
                "D"
            );
            byte[] rawBytes;
            Long msgInstanceId = null;
            Long itemId = null;
            boolean persistedItem = false;

            if (persistAll) {
                String logicalDirection = properties.isParticipantAChannel(targetChannel)
                    ? "EX_TO_A"
                    : "EX_TO_EXT";
                MessageRecord saved = messageRecorder.recordGenerated(
                    messageCode,
                    normalizedXml,
                    header,
                    UUID.randomUUID().toString(),
                    null,
                    null,
                    null,
                    "EXCHANGE",
                    logicalDirection,
                    "COMPLETED"
                );
                msgInstanceId = saved.getId();
                MessagePayloadRecord payload = messageMapper.findPayload(saved.getId());
                rawBytes = payload != null && payload.getRawTransportBytes() != null
                    ? payload.getRawTransportBytes()
                    : headerCodec.assemble(header, bodyBytes);

                itemId = sequenceSource.next("LOAD_TEST_ITEM_ID");
                LoadTestItemRecord item = new LoadTestItemRecord();
                item.setId(itemId);
                item.setRunId(state.record.getId());
                item.setSeqNo(i + 1);
                item.setItemKind("BURST_MESSAGE");
                item.setMessageCode(messageCode);
                item.setMessageId(messageId);
                item.setPackageNo(packageNo);
                item.setMessageInstanceId(msgInstanceId);
                item.setTargetChannelCode(targetChannel);
                item.setEndpointUrl(state.record.getTargetUrl());
                item.setItemStatus("READY");
                item.setCreatedAt(now);
                item.setUpdatedAt(now);
                loadTestMapper.insertItem(item);
                persistedItem = true;
            } else {
                rawBytes = headerCodec.assemble(header, bodyBytes);
            }

            state.packets.add(new PreparedPacket(
                itemId,
                i + 1,
                "BURST_MESSAGE",
                messageCode,
                messageId,
                packageNo,
                null,
                msgInstanceId,
                null,
                targetChannel,
                rawBytes,
                persistedItem
            ));
            state.preparedMessages.incrementAndGet();
            int prepared = state.preparedBills.incrementAndGet();
            if (prepared % 50 == 0 || prepared == total) {
                persistSnapshotThrottled(state);
            }
        }
    }

    // =========================================================================
    // 发射阶段：多线程并发 + 精准无锁 TPS 令牌槽 + 实时监控时间序列
    // =========================================================================

    private void startFireAsync(final ActiveRunState state) {
        if (!state.fireStarted.compareAndSet(false, true)) {
            return;
        }
        LocalDateTime now = LocalDateTime.now(clock);
        synchronized (state.dbLock) {
            state.setLiveStatus("FIRING");
            if (state.record.getFireStartedAt() == null) {
                state.record.setFireStartedAt(now);
            }
            state.fireStartNanos = System.nanoTime();
            state.rateLimiter.start();
            syncMetricsIntoRecord(state);
            loadTestMapper.updateRun(state.record);
        }

        coordinatorExecutor.submit(new Runnable() {
            @Override
            public void run() {
                executeFirePhase(state);
            }
        });
    }

    private void executeFirePhase(final ActiveRunState state) {
        final int totalPackets = state.packets.size();
        final int workers = Math.min(
            Math.max(1, state.record.getConcurrency() == null ? 16 : state.record.getConcurrency()),
            Math.max(1, totalPackets)
        );
        final AtomicInteger index = new AtomicInteger(0);
        final CountDownLatch latch = new CountDownLatch(workers);
        ExecutorService firePool = Executors.newFixedThreadPool(
            workers,
            daemonThreadFactory("load-test-fire-" + state.record.getId() + "-")
        );

        try {
            for (int w = 0; w < workers; w++) {
                firePool.submit(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            while (!state.stopRequested.get()) {
                                while (state.paused.get() && !state.stopRequested.get()) {
                                    LockSupport.parkNanos(50_000_000L);
                                }
                                if (state.stopRequested.get()) {
                                    break;
                                }
                                int i = index.getAndIncrement();
                                if (i >= totalPackets) {
                                    break;
                                }
                                state.rateLimiter.acquire(state.paused, state.stopRequested);
                                if (state.stopRequested.get()) {
                                    break;
                                }
                                try {
                                    deliverOnePacket(state, state.packets.get(i));
                                } catch (Throwable ex) {
                                    LOGGER.warn(
                                        "LoadTest run {} worker unexpected error at packet #{}: {}",
                                        state.record.getId(),
                                        i + 1,
                                        ex.getMessage()
                                    );
                                }
                            }
                        } finally {
                            latch.countDown();
                        }
                    }
                });
            }
            latch.await();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } finally {
            firePool.shutdownNow();
        }

        LocalDateTime finishedAt = LocalDateTime.now(clock);
        long pStart = state.pauseStartNanos;
        if (pStart > 0L) {
            state.pausedTotalNanos.addAndGet(Math.max(0L, System.nanoTime() - pStart));
            state.pauseStartNanos = 0L;
        }
        state.fireEndNanos = System.nanoTime();
        if (state.stopRequested.get()) {
            try {
                cancelStagedOutboxesForRun(state.record.getId(), "压测批次发射中途停止", finishedAt);
                loadTestMapper.cancelPendingItemsByRunId(state.record.getId(), finishedAt);
            } catch (Exception dbEx) {
                LOGGER.warn("Cancel pending items on stop for run {} failed: {}", state.record.getId(), dbEx.getMessage());
            }
        }
        synchronized (state.dbLock) {
            state.record.setFireFinishedAt(finishedAt);
            state.setLiveStatus(state.stopRequested.get() ? "STOPPED" : "COMPLETED");
            syncMetricsIntoRecord(state);
            loadTestMapper.updateRun(state.record);
        }

        // 释放内存中的大载荷数组，仅在存在失败样本时短暂保留受限失败载荷以供一键重发（最长 10 分钟后自动回收）
        synchronized (state.packets) {
            for (PreparedPacket p : state.packets) {
                p.rawBytes = null;
            }
            state.packets.clear();
        }
        state.completedAtMillis = System.currentTimeMillis();
        if (state.failedPayloadCache.isEmpty()) {
            activeRuns.remove(state.record.getId());
        }
    }

    /** 定时清理已完成超过 10 分钟的压测内存缓存，杜绝大报文失败样本长期驻留引发 OOM。 */
    @Scheduled(fixedDelay = 60_000L)
    public void evictExpiredCompletedRuns() {
        long nowMs = System.currentTimeMillis();
        for (Map.Entry<Long, ActiveRunState> entry : activeRuns.entrySet()) {
            ActiveRunState st = entry.getValue();
            if (st == null || st.completedAtMillis <= 0L) {
                continue;
            }
            if (nowMs - st.completedAtMillis >= COMPLETED_STATE_TTL_MS) {
                st.clearFailedPayloadCache();
                activeRuns.remove(entry.getKey(), st);
            }
        }
    }

    private void deliverOnePacket(ActiveRunState state, PreparedPacket packet) {
        String targetUrl = state.record.getTargetUrl();
        LocalDateTime startedAt = LocalDateTime.now(clock);
        long startNanos = System.nanoTime();
        boolean success = false;
        Integer httpStatus = null;
        String errorCode = null;
        String errorMessage = null;
        String responseSummary = null;

        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_OCTET_STREAM);
            headers.set("X-Simulator-LoadTest-Run", String.valueOf(state.record.getId()));
            headers.set("X-Simulator-LoadTest-Seq", String.valueOf(packet.seqNo));
            if (packet.messageInstanceId != null) {
                headers.set("X-Simulator-Trace", String.valueOf(packet.messageInstanceId));
            }
            ResponseEntity<String> response = restTemplate.postForEntity(
                targetUrl,
                new HttpEntity<byte[]>(packet.rawBytes, headers),
                String.class
            );
            httpStatus = response.getStatusCodeValue();
            responseSummary = abbreviate(response.getBody(), 450);
            if (response.getStatusCode().is2xxSuccessful()) {
                success = true;
            } else {
                errorCode = "HTTP_" + httpStatus;
                errorMessage = "下行接口返回 HTTP " + httpStatus;
            }
        } catch (RestClientResponseException ex) {
            httpStatus = ex.getRawStatusCode();
            errorCode = "HTTP_" + httpStatus;
            errorMessage = abbreviate(ex.getMessage(), 450);
            responseSummary = abbreviate(ex.getResponseBodyAsString(), 450);
        } catch (Exception ex) {
            errorCode = "DELIVERY_FAILED";
            errorMessage = abbreviate(ex.getMessage(), 450);
        }

        long latencyMs = Math.max(0L, (System.nanoTime() - startNanos) / 1_000_000L);
        LocalDateTime finishedAt = LocalDateTime.now(clock);

        state.recordOutcome(success, httpStatus, latencyMs);

        // 同步更新真实业务模式对应的 sim_outbox 和 sim_delivery_attempt 台账（合并地址与状态为单次 UPDATE，避免双倍拦截器开销）
        if (packet.outboxId != null) {
            try {
                if (success) {
                    outboxMapper.markSentWithEndpoint(packet.outboxId, targetUrl, finishedAt);
                } else {
                    outboxMapper.markFailedWithEndpoint(packet.outboxId, targetUrl, errorCode, errorMessage, finishedAt);
                }
                DeliveryAttemptRecord attempt = new DeliveryAttemptRecord();
                attempt.setOutboxId(packet.outboxId);
                int nextAttemptNo = (!state.isRetryPass && state.retryPassNo <= 1)
                    ? 1
                    : resolveNextAttemptNo(packet.outboxId, state.retryPassNo);
                attempt.setAttemptNo(nextAttemptNo);
                attempt.setStartedAt(startedAt);
                attempt.setFinishedAt(finishedAt);
                attempt.setResultStatus(success ? "SUCCESS" : "FAILED");
                attempt.setHttpStatus(httpStatus);
                attempt.setResponseSummary(responseSummary);
                attempt.setErrorCode(errorCode);
                attempt.setErrorMessage(errorMessage);
                attempt.setDurationMs(latencyMs);
                attempt.setEndpointUrl(targetUrl);
                attempt.setRouteMatchType("LOAD_TEST");
                attempt.setRouteMatchLabel("压测批次 #" + state.record.getId());
                outboxMapper.insertDeliveryAttempt(attempt);
            } catch (Exception dbEx) {
                LOGGER.warn("Update outbox {} for load test failed: {}", packet.outboxId, dbEx.getMessage());
            }
        }

        // 持久化样本明细：已落库项直接更新；轻量洪峰模式仅落库前 60 条成功样本 + 全部失败样本
        try {
            if (packet.persistedItem && packet.itemId != null) {
                loadTestMapper.updateItemResult(
                    packet.itemId,
                    targetUrl,
                    success ? "SUCCESS" : "FAILED",
                    httpStatus,
                    latencyMs,
                    errorCode,
                    errorMessage,
                    responseSummary,
                    finishedAt,
                    finishedAt
                );
                if (!success && packet.rawBytes != null) {
                    state.cacheFailedPayload(packet.itemId, packet.rawBytes);
                }
            } else if (!success || state.lightweightSampleCounter.incrementAndGet() <= MAX_LIGHTWEIGHT_SUCCESS_SAMPLES) {
                Long itemId = sequenceSource.next("LOAD_TEST_ITEM_ID");
                LoadTestItemRecord item = new LoadTestItemRecord();
                item.setId(itemId);
                item.setRunId(state.record.getId());
                item.setSeqNo(packet.seqNo);
                item.setItemKind(packet.itemKind);
                item.setMessageCode(packet.messageCode);
                item.setMessageId(packet.messageId);
                item.setPackageNo(packet.packageNo);
                item.setBillId(packet.billId);
                item.setMessageInstanceId(packet.messageInstanceId);
                item.setOutboxId(packet.outboxId);
                item.setTargetChannelCode(packet.targetChannelCode);
                item.setEndpointUrl(targetUrl);
                item.setItemStatus(success ? "SUCCESS" : "FAILED");
                item.setHttpStatus(httpStatus);
                item.setLatencyMs(latencyMs);
                item.setErrorCode(errorCode);
                item.setErrorMessage(errorMessage);
                item.setResponseSummary(responseSummary);
                item.setSentAt(finishedAt);
                item.setCreatedAt(finishedAt);
                item.setUpdatedAt(finishedAt);
                loadTestMapper.insertItem(item);
                if (!success && packet.rawBytes != null) {
                    state.cacheFailedPayload(itemId, packet.rawBytes);
                }
            }
        } catch (Exception dbEx) {
            LOGGER.warn(
                "Persist load test item result for run {} seq #{} failed: {}",
                state.record.getId(),
                packet.seqNo,
                dbEx.getMessage()
            );
        }

        try {
            persistSnapshotThrottled(state);
        } catch (Exception dbEx) {
            LOGGER.warn("Persist load test snapshot for run {} failed: {}", state.record.getId(), dbEx.getMessage());
        }
    }

    // =========================================================================
    // 业务与报文构造辅助方法
    // =========================================================================

    private BillRecord createInternalHeldBill(
        Long runId,
        int billIndex,
        BusinessInitiationAccount drawer,
        BusinessInitiationAccount acceptor,
        BusinessInitiationAccount holder,
        BigDecimal amount,
        LocalDate dueDate,
        String billType
    ) {
        BusinessInitiationRequest req = new BusinessInitiationRequest();
        req.setBusinessCode("THREE_IN_ONE");
        req.setInitiatorChannelCode(drawer.getChannelCode());
        req.setInitiatorParticipantCode(drawer.getParticipantCode());
        req.setReceiverChannelCode(acceptor.getChannelCode());
        req.setReceiverParticipantCode(acceptor.getParticipantCode());
        req.setPayeeChannelCode(holder.getChannelCode());
        req.setPayeeParticipantCode(holder.getParticipantCode());
        req.setAmount(amount);
        req.setDueDate(DATE_FMT.format(dueDate));
        req.setSplitFlag("1");
        req.setTransferabilityMark("EM00");
        req.setBusinessCategory(billType);
        req.setNote("LT#" + runId + "-" + billIndex);
        ThreeInOneResult res;
        try (ScenarioExecutionContext.Scope ignored = ScenarioExecutionContext.enterLoadTest(
            runId, true, true, "AUTO_ACCEPT", false, false, null
        )) {
            res = businessInitiationService.initiateThreeInOne(req);
        }
        if (res == null || "REJECTED".equalsIgnoreCase(res.getStatus()) || blank(res.getPackageNo())) {
            String detail = res == null || blank(res.getMessage()) ? "内场三合一建票失败" : res.getMessage();
            throw new BusinessValidationException("LOAD_TEST_ISSUE_FAILED", detail);
        }
        return findLatestBillByPackage(res.getPackageNo());
    }

    private void requireInitiationNotRejected(InboundResult res, String stageLabel) {
        if (res != null && "REJECTED".equalsIgnoreCase(res.getStatus())) {
            String msg = blank(res.getResultMessage()) ? "业务被拒绝" : res.getResultMessage();
            throw new BusinessValidationException(
                "LOAD_TEST_STAGE_REJECTED",
                stageLabel + "失败：" + msg
            );
        }
    }

    private int resolveNextAttemptNo(Long outboxId, int fallbackAttemptNo) {
        if (downlinkMapper != null && outboxId != null) {
            try {
                List<DeliveryAttemptRecord> existing = downlinkMapper.findAttempts(outboxId);
                if (existing != null && !existing.isEmpty()) {
                    return existing.size() + 1;
                }
                return 1;
            } catch (Exception ignored) {
                // 回退到内存重发轮次
            }
        }
        return Math.max(1, fallbackAttemptNo);
    }

    private void proxySignLatestApplication(Long runId, Long applicationMessageId, boolean accepted) {
        if (applicationMessageId == null) {
            return;
        }
        MessageRecord application = messageMapper.findById(applicationMessageId);
        if (application == null || application.getBusinessCaseId() == null) {
            return;
        }
        BusinessCaseRecord businessCase = businessMapper.findBusinessCaseById(application.getBusinessCaseId());
        if (businessCase == null) {
            return;
        }
        String expectedChannel = cim004ResponseService.expectedSignerChannel(businessCase, application);
        if (blank(expectedChannel)) {
            expectedChannel = properties.getParticipantB().getChannelCode();
        }
        boolean sameParticipant = businessCase.getSameParticipantFlag() != null
            && businessCase.getSameParticipantFlag() == 1;
        String signerIdentifier = sameParticipant
            ? businessCase.getInitiatorParticipantCode()
            : businessCase.getCounterpartyParticipantCode();
        if (blank(signerIdentifier) || !signerIdentifier.matches("[0-9]{9}")) {
            signerIdentifier = resolveBranchCodeForChannel(expectedChannel);
        }
        String applicantChannel = application.getSenderChannelCode();
        if (blank(applicantChannel)) {
            applicantChannel = properties.getParticipantB().getChannelCode();
        }
        String responseId = messageIdService.nextChannelMessageId(
            expectedChannel,
            signerIdentifier != null && signerIdentifier.matches("[0-9]{9}") ? signerIdentifier : "000000000"
        );
        String body = xmlWriter.cim004(
            responseId,
            LocalDateTime.now(clock),
            application.getMessageId(),
            application.getMessageCreatedAt(),
            expectedChannel,
            signerIdentifier,
            accepted ? "SU00" : "SU01",
            null,
            "压测造票自动签收",
            null,
            false
        );
        TransportHeader header = headerFactory.outgoing(
            "CIM.004.002",
            responseId,
            expectedChannel,
            properties.getExchangeChannelCode(),
            applicantChannel,
            expectedChannel,
            "U"
        );
        byte[] payload = headerCodec.assemble(header, body.getBytes(StandardCharsets.UTF_8));
        try (ScenarioExecutionContext.Scope ignored = ScenarioExecutionContext.enterLoadTest(
            runId, true, true, null, false, false, null
        )) {
            inboundMessageService.handle(payload);
        }
    }

    private void emitFinalCim025(BillRecord bill, String targetChannelCode) {
        LocalDateTime now = LocalDateTime.now(clock);
        String messageId = messageIdService.nextExchangeMessageId();
        Cim025Detail detail = cim025Assembler.assemble(bill);
        String xml = xmlWriter.cim025(
            messageId,
            now,
            messageId,
            now,
            bill.getPackageNo(),
            formatSubrange(bill),
            bill.getFaceAmount(),
            bill.getStandardAmount(),
            bill.getBillType(),
            bill.getBillSource(),
            bill.getIssueDate(),
            bill.getDueDate(),
            bill.getBillStatus(),
            bill.getCirculationFlag(),
            bill.getRiskStatus(),
            bill.getCurrentHolderChannelCode(),
            bill.getCurrentHolderParticipantIdentifier(),
            bill.getTransferabilityMark(),
            detail
        );
        TransportHeader header = headerFactory.outgoing(
            "CIM.025.001",
            messageId,
            properties.getExchangeChannelCode(),
            targetChannelCode,
            properties.getExchangeChannelCode(),
            targetChannelCode,
            "D"
        );
        String logicalDirection = properties.isParticipantAChannel(targetChannelCode)
            ? "EX_TO_A"
            : "EX_TO_EXT";
        MessageRecord recorded = messageRecorder.recordGenerated(
            "CIM.025.001",
            xml,
            header,
            UUID.randomUUID().toString(),
            null,
            null,
            null,
            "EXCHANGE",
            logicalDirection,
            "COMPLETED"
        );
        outboxService.enqueueToA(recorded, 1);
    }

    private String resolveBurstMessageCode(String tpl, int index) {
        if (TPL_BURST_CIM025.equals(tpl)) {
            return "CIM.025.001";
        }
        if (TPL_BURST_CIM018.equals(tpl)) {
            return "CIM.018.001";
        }
        if (TPL_BURST_CIM019.equals(tpl)) {
            return "CIM.019.001";
        }
        if (TPL_BURST_CIM001.equals(tpl)) {
            return "CIM.001.002";
        }
        if (TPL_BURST_CCM008.equals(tpl)) {
            return "CCM.008.002";
        }
        // BURST_MIXED：35% CIM.025 + 25% CIM.018 + 20% CIM.019 + 10% CIM.001 + 10% CCM.008
        int mod = index % 20;
        if (mod < 7) {
            return "CIM.025.001";
        }
        if (mod < 12) {
            return "CIM.018.001";
        }
        if (mod < 16) {
            return "CIM.019.001";
        }
        if (mod < 18) {
            return "CIM.001.002";
        }
        return "CCM.008.002";
    }

    private byte[] buildBurstPacketBytes(
        String messageCode,
        String targetChannelCode,
        String packageNo,
        int payloadKb
    ) {
        String messageId = messageIdService.nextExchangeMessageId();
        LocalDateTime now = LocalDateTime.now(clock);
        String xml = buildBurstXml(
            messageCode,
            messageId,
            now,
            targetChannelCode,
            resolveBranchCodeForChannel(targetChannelCode),
            blank(packageNo) ? messageIdService.nextBillPackageNo('5', "102100000010") : packageNo,
            payloadKb,
            0L,
            1
        );
        byte[] bodyBytes = XmlDeclarations.ensureDeclaration(xml).getBytes(StandardCharsets.UTF_8);
        TransportHeader header = headerFactory.outgoing(
            messageCode,
            messageId,
            properties.getExchangeChannelCode(),
            targetChannelCode,
            properties.getExchangeChannelCode(),
            targetChannelCode,
            "D"
        );
        return headerCodec.assemble(header, bodyBytes);
    }

    private String buildBurstXml(
        String messageCode,
        String messageId,
        LocalDateTime createdAt,
        String targetChannelCode,
        String targetParticipantCode,
        String packageNo,
        int payloadKb,
        Long runId,
        int seqNo
    ) {
        LocalDate today = businessDateProvider.currentDate();
        BigDecimal amount = new BigDecimal("100000.00");
        BigDecimal stdAmount = new BigDecimal("0.01");
        String subrange = "000000000001,000010000000";
        String participantId = !blank(targetParticipantCode) && targetParticipantCode.matches("[0-9]{9}")
            ? targetParticipantCode
            : resolveBranchCodeForChannel(targetChannelCode);

        if ("CIM.018.001".equals(messageCode)) {
            Cim018Notification n = new Cim018Notification();
            n.setMessageId(messageId);
            n.setCreatedAt(createdAt);
            n.setOriginalMessageId(messageId);
            n.setOriginalCreatedAt(createdAt);
            n.setNotificationType("NT01");
            n.setBusinessDate(today);
            n.setSignUpMark("SU00");
            n.setSettlementResult("R20");
            n.setResultCode(null);
            n.setNote("压测洪峰通用通知 LT#" + runId + "-" + seqNo);
            n.setPackageNo(packageNo);
            n.setSubrange(subrange);
            n.setAmount(amount);
            n.setStandardAmount(stdAmount);
            return commonNotificationXmlWriter.cim018(n);
        }
        if ("CIM.019.001".equals(messageCode)) {
            Cim019Notification n = new Cim019Notification();
            n.setMessageId(messageId);
            n.setCreatedAt(createdAt);
            n.setPackageNo(packageNo);
            n.setSubrange(subrange);
            n.setAmount(amount);
            n.setStandardAmount(stdAmount);
            n.setMediaCode("ME02");
            n.setBillType("AC01");
            n.setBillSource("CS02");
            n.setIssueDate(today);
            n.setDueDate(today.plusDays(90));
            n.setTransferabilityMark("EM00");
            n.setRiskStatus("RS00");
            n.setBillStatus("CS02");
            n.setCirculationFlag("TF0301");
            n.setChangeDate(today);
            n.setChangeReason("AR05");
            n.setNote("压测洪峰票据变更通知 LT#" + runId + "-" + seqNo);
            n.setActorChannelCode(targetChannelCode);
            n.setActorIdentifier(participantId);
            return commonNotificationXmlWriter.cim019(n);
        }
        if ("CIM.001.002".equals(messageCode)) {
            return xmlWriter.cim001(
                messageId,
                createdAt,
                messageId,
                createdAt,
                properties.getSuccessCode(),
                "压测洪峰通用业务确认回执 LT#" + runId + "-" + seqNo,
                "LT-" + runId + "-" + seqNo
            );
        }
        if ("CCM.008.002".equals(messageCode)) {
            String attachment = null;
            String suffix = null;
            if (payloadKb > 0) {
                byte[] filler = new byte[payloadKb * 1024];
                Arrays.fill(filler, (byte) 'A');
                attachment = Base64.getEncoder().encodeToString(filler);
                suffix = "txt";
            }
            return publicControlXmlWriter.ccm008Down(
                messageId,
                createdAt,
                properties.getExchangeChannelCode(),
                properties.getExchangeParticipantCode(),
                targetChannelCode,
                participantId,
                "压测自由格式下行洪峰 LT#" + runId + "-" + seqNo,
                attachment,
                suffix,
                null
            );
        }
        // 默认 CIM.025.001
        return xmlWriter.cim025(
            messageId,
            createdAt,
            messageId,
            createdAt,
            packageNo,
            subrange,
            amount,
            stdAmount,
            "AC01",
            "CS02",
            today,
            today.plusDays(90),
            "已出票",
            "可流通",
            "RS00",
            targetChannelCode,
            participantId,
            "EM00",
            null
        );
    }

    // =========================================================================
    // 渠道、账户与路由解析
    // =========================================================================

    private TargetChannelContext resolveTargetChannelContext(LoadTestRequest request) {
        String channel = blank(request.getTargetChannelCode())
            ? properties.getParticipantA().getChannelCode()
            : request.getTargetChannelCode().trim();
        if (properties.isInternalSimulatedChannel(channel)) {
            throw new BusinessValidationException(
                "LOAD_TEST_TARGET_INTERNAL",
                "压测目标渠道 " + channel + " 属于模拟器内部虚拟渠道，不会产生外部 HTTP 下行，请选择外部渠道"
            );
        }
        String participant = blank(request.getTargetParticipantCode())
            ? null
            : request.getTargetParticipantCode().trim();
        return new TargetChannelContext(channel, participant, null, null);
    }

    private String resolveTargetUrl(LoadTestRequest request, String targetChannelCode, String localBaseUrl) {
        String destMode = blank(request.getDestinationMode())
            ? DEST_CHANNEL_POLICY
            : request.getDestinationMode().trim().toUpperCase(Locale.ROOT);
        request.setDestinationMode(destMode);

        if (DEST_LOCAL_SINK.equals(destMode)) {
            return resolveLocalSinkUrl(localBaseUrl);
        }
        if (DEST_CUSTOM_URL.equals(destMode)) {
            String custom = request.getCustomEndpointUrl() == null ? "" : request.getCustomEndpointUrl().trim();
            if (!custom.startsWith("http://") && !custom.startsWith("https://")) {
                throw new BusinessValidationException("LOAD_TEST_URL_INVALID", "自定义目标地址必须以 http:// 或 https:// 开头");
            }
            return custom;
        }
        if (DEST_WORKSTATION.equals(destMode)) {
            if (request.getWorkstationId() == null) {
                throw new BusinessValidationException("LOAD_TEST_WORKSTATION_REQUIRED", "请选择目标本机工作站");
            }
            for (DevWorkstationRecord ws : listWorkstations()) {
                if (Objects.equals(ws.getId(), request.getWorkstationId())) {
                    return ws.getCallbackUrl();
                }
            }
            throw new BusinessValidationException("LOAD_TEST_WORKSTATION_NOT_FOUND", "指定工作站不存在或已停用");
        }
        return endpointPolicy.resolveEndpoint(targetChannelCode);
    }

    private String resolveLocalSinkUrl(String localBaseUrl) {
        String base = blank(localBaseUrl) ? "http://127.0.0.1:8080" : localBaseUrl.trim();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base + "/api/load-test/sink";
    }

    private BusinessInitiationAccount resolveExternalAccount(
        List<BusinessInitiationAccount> allAccounts,
        String targetChannelCode,
        String preferredParticipant
    ) {
        if (!blank(preferredParticipant)) {
            for (BusinessInitiationAccount acc : allAccounts) {
                if (Objects.equals(acc.getChannelCode(), targetChannelCode)
                    && Objects.equals(acc.getParticipantCode(), preferredParticipant)) {
                    return acc;
                }
            }
        }
        // 优先选该渠道下的企业票据账户
        for (BusinessInitiationAccount acc : allAccounts) {
            if (Objects.equals(acc.getChannelCode(), targetChannelCode) && acc.isEnterprise()) {
                return acc;
            }
        }
        for (BusinessInitiationAccount acc : allAccounts) {
            if (Objects.equals(acc.getChannelCode(), targetChannelCode)) {
                return acc;
            }
        }
        throw new BusinessValidationException(
            "LOAD_TEST_NO_TARGET_ACCOUNT",
            "目标外部渠道 " + targetChannelCode + " 下未找到可用企业或机构参与者账户，请先在「业务主体」报备"
        );
    }

    private void validateRealBusinessAccounts(
        String templateCode,
        String billType,
        TargetChannelContext targetCtx
    ) {
        List<BusinessInitiationAccount> allAccounts = businessInitiationService.accounts();
        BusinessInitiationAccount targetAccount = resolveExternalAccount(
            allAccounts,
            targetCtx.channelCode,
            targetCtx.participantCode
        );
        BusinessInitiationAccount targetDiscountInvestor = resolveDiscountInvestorAccount(
            allAccounts,
            targetCtx.channelCode,
            targetAccount
        );

        boolean requiresEnterprise = TPL_ISSUE_DELIVERY.equals(templateCode)
            || TPL_ENDORSE_PENDING.equals(templateCode)
            || TPL_PLEDGE_PENDING.equals(templateCode)
            || TPL_READY_HELD_SYNC.equals(templateCode)
            || (TPL_PROMPT_PAYMENT.equals(templateCode) && "AC02".equalsIgnoreCase(billType));

        if (requiresEnterprise && !targetAccount.isEnterprise()) {
            throw new BusinessValidationException(
                "LOAD_TEST_TARGET_ENTERPRISE_REQUIRED",
                "当前模板要求目标账户为企业票据账户，但所选账户（"
                    + targetAccount.getDisplayName()
                    + "）是金融机构或该渠道暂无企业票据账户，请改选企业票据账户后重试"
            );
        }
        if (TPL_DISCOUNT_PENDING.equals(templateCode)) {
            if (!blank(targetCtx.participantCode) && targetAccount.isEnterprise()) {
                throw new BusinessValidationException(
                    "LOAD_TEST_TARGET_DISCOUNT_INVESTOR_REQUIRED",
                    "批量贴现待签收模板要求目标账户为可贴入的银行类金融机构或财务公司，请勿选择企业账户"
                );
            }
            if (targetDiscountInvestor == null
                || targetDiscountInvestor.isEnterprise()
                || !targetDiscountInvestor.isDiscountInvestor()) {
                throw new BusinessValidationException(
                    "LOAD_TEST_TARGET_DISCOUNT_INVESTOR_REQUIRED",
                    "目标外部渠道 " + targetCtx.channelCode + " 下未找到可贴入的银行类金融机构或财务公司账户"
                );
            }
        }
        if (TPL_PROMPT_PAYMENT.equals(templateCode) && !"AC02".equalsIgnoreCase(billType)) {
            if (!blank(targetCtx.participantCode) && targetAccount.isEnterprise()) {
                throw new BusinessValidationException(
                    "LOAD_TEST_TARGET_ACCEPTOR_REQUIRED",
                    "银票（AC01）到期提示付款要求目标账户为外部金融机构承兑人，若需压测企业承兑请切换为商业承兑汇票（AC02）"
                );
            }
            if (targetDiscountInvestor == null || targetDiscountInvestor.isEnterprise()) {
                throw new BusinessValidationException(
                    "LOAD_TEST_TARGET_ACCEPTOR_REQUIRED",
                    "目标外部渠道 " + targetCtx.channelCode + " 下未找到可用的金融机构承兑账户，请先在「业务主体」报备或切换为 AC02 商票"
                );
            }
        }

        // 预先校验内部发起账户存在性，避免异步启动后逐笔失败
        BusinessInitiationAccount internalDrawer = pickInternalEnterprise(allAccounts, null, targetAccount);
        pickInternalEnterprise(allAccounts, internalDrawer, targetAccount);
    }

    private BusinessInitiationAccount resolveDiscountInvestorAccount(
        List<BusinessInitiationAccount> allAccounts,
        String targetChannelCode,
        BusinessInitiationAccount fallback
    ) {
        if (fallback != null
            && Objects.equals(fallback.getChannelCode(), targetChannelCode)
            && !fallback.isEnterprise()
            && fallback.isDiscountInvestor()) {
            return fallback;
        }
        for (BusinessInitiationAccount acc : allAccounts) {
            if (Objects.equals(acc.getChannelCode(), targetChannelCode) && acc.isDiscountInvestor()) {
                return acc;
            }
        }
        if (fallback != null
            && Objects.equals(fallback.getChannelCode(), targetChannelCode)
            && !fallback.isEnterprise()) {
            return fallback;
        }
        for (BusinessInitiationAccount acc : allAccounts) {
            if (Objects.equals(acc.getChannelCode(), targetChannelCode) && !acc.isEnterprise()) {
                return acc;
            }
        }
        return fallback;
    }

    private BusinessInitiationAccount pickInternalAcceptorBank(List<BusinessInitiationAccount> allAccounts) {
        for (BusinessInitiationAccount acc : allAccounts) {
            if (acc.isInternal() && !acc.isEnterprise() && !properties.isPbocChannel(acc.getChannelCode())) {
                return acc;
            }
        }
        return new BusinessInitiationAccount(
            properties.getParticipantB().getChannelCode(),
            properties.getParticipantB().getParticipantCode(),
            "内部模拟金融机构",
            true,
            false,
            null
        );
    }

    private BusinessInitiationAccount pickInternalEnterprise(
        List<BusinessInitiationAccount> allAccounts,
        BusinessInitiationAccount exclude1,
        BusinessInitiationAccount exclude2
    ) {
        for (BusinessInitiationAccount acc : allAccounts) {
            if (!acc.isInternal() || !acc.isEnterprise()) {
                continue;
            }
            if (properties.isPbocChannel(acc.getChannelCode())) {
                continue;
            }
            if (sameEntity(acc, exclude1) || sameEntity(acc, exclude2)) {
                continue;
            }
            return acc;
        }
        for (BusinessInitiationAccount acc : allAccounts) {
            if (!acc.isInternal() || properties.isPbocChannel(acc.getChannelCode())) {
                continue;
            }
            if (sameEntity(acc, exclude1) || sameEntity(acc, exclude2)) {
                continue;
            }
            return acc;
        }
        throw new BusinessValidationException(
            "LOAD_TEST_NO_INTERNAL_ACCOUNT",
            "未找到可用的内部模拟企业账户用于造票发起"
        );
    }

    private boolean sameEntity(BusinessInitiationAccount a, BusinessInitiationAccount b) {
        if (a == null || b == null) {
            return false;
        }
        if (Objects.equals(a.getChannelCode(), b.getChannelCode())
            && Objects.equals(a.getParticipantCode(), b.getParticipantCode())) {
            return true;
        }
        return !blank(a.getSocialCode()) && Objects.equals(a.getSocialCode(), b.getSocialCode());
    }

    private BillRecord findLatestBillByMessageId(Long messageInstanceId) {
        MessageRecord msg = messageInstanceId == null ? null : messageMapper.findById(messageInstanceId);
        if (msg == null || blank(msg.getBusinessPackageNo())) {
            throw new BusinessValidationException("LOAD_TEST_BILL_NOT_FOUND", "出票报文未关联有效票据包号: " + messageInstanceId);
        }
        return findLatestBillByPackage(msg.getBusinessPackageNo());
    }

    private BillRecord findLatestBillByPackage(String packageNo) {
        List<BillRecord> bills = scenarioFactoryMapper.findBillsByPackageNo(packageNo);
        if (bills == null || bills.isEmpty()) {
            throw new BusinessValidationException("LOAD_TEST_BILL_NOT_FOUND", "未查到已生成的票据包: " + packageNo);
        }
        return bills.get(bills.size() - 1);
    }

    private String resolveBranchCodeForChannel(String channelCode) {
        if (!blank(channelCode)) {
            List<BranchParticipantRecord> branches = businessSubjectMapper.findBranches();
            if (branches != null) {
                for (BranchParticipantRecord b : branches) {
                    if (Objects.equals(channelCode, b.getBusinessChannelCode())
                        && !blank(b.getParticipantCode())) {
                        return b.getParticipantCode();
                    }
                }
            }
        }
        return properties.getParticipantA().getParticipantCode();
    }

    private int cancelStagedOutboxesForRun(Long runId, String reason, LocalDateTime now) {
        List<LoadTestItemRecord> readyItems = loadTestMapper.findItemsByRunAndStatus(runId, "READY");
        int count = 0;
        for (LoadTestItemRecord item : readyItems) {
            if (item.getOutboxId() != null) {
                count += outboxMapper.cancelStagedOutbox(item.getOutboxId(), reason, now);
            }
        }
        return count;
    }

    private void finalizeStoppedStaged(ActiveRunState state) {
        LocalDateTime now = LocalDateTime.now(clock);
        cancelStagedOutboxesForRun(state.record.getId(), "压测批次已手工停止", now);
        loadTestMapper.cancelPendingItemsByRunId(state.record.getId(), now);
        synchronized (state.dbLock) {
            state.setLiveStatus("STOPPED");
            state.record.setFireFinishedAt(now);
            syncMetricsIntoRecord(state);
            loadTestMapper.updateRun(state.record);
        }
        state.packets.clear();
        activeRuns.remove(state.record.getId());
    }

    private ActiveRunState rebuildStateFromDatabase(LoadTestRunRecord record) {
        LoadTestRequest req = parseRequest(record.getRequestJson());
        TargetChannelContext ctx = new TargetChannelContext(
            record.getTargetChannelCode(),
            record.getTargetParticipantCode(),
            null,
            null
        );
        ActiveRunState state = new ActiveRunState(record, req, ctx);
        state.preparedBills.set(record.getPreparedBills() == null ? 0 : record.getPreparedBills());
        List<LoadTestItemRecord> readyItems = loadTestMapper.findItemsByRunAndStatus(record.getId(), "READY");
        for (LoadTestItemRecord item : readyItems) {
            byte[] bytes = null;
            if (item.getMessageInstanceId() != null) {
                MessagePayloadRecord payload = messageMapper.findPayload(item.getMessageInstanceId());
                if (payload != null) {
                    bytes = payload.getRawTransportBytes();
                }
            }
            if (bytes == null && "BURST_MESSAGE".equals(item.getItemKind())) {
                bytes = buildBurstPacketBytes(
                    item.getMessageCode(),
                    item.getTargetChannelCode(),
                    item.getPackageNo(),
                    req.getPayloadKb() == null ? 2 : req.getPayloadKb()
                );
            }
            if (bytes != null) {
                state.packets.add(new PreparedPacket(
                    item.getId(),
                    item.getSeqNo(),
                    item.getItemKind(),
                    item.getMessageCode(),
                    item.getMessageId(),
                    item.getPackageNo(),
                    item.getBillId(),
                    item.getMessageInstanceId(),
                    item.getOutboxId(),
                    item.getTargetChannelCode(),
                    bytes,
                    true
                ));
            }
        }
        // 轻量下行洪峰（persistMessages=false）在 READY_TO_FIRE 期间若服务重启，内存队列清空，此处自动补齐待发报文避免 0 条空发
        if (state.packets.isEmpty() && MODE_DOWNLINK_BURST.equals(record.getMode())) {
            int expected = record.getPreparedMessages() != null && record.getPreparedMessages() > 0
                ? record.getPreparedMessages()
                : (record.getTargetCount() == null ? 0 : record.getTargetCount());
            int payloadKb = req.getPayloadKb() == null ? 2 : req.getPayloadKb();
            String tpl = record.getTemplateCode();
            String targetChannel = record.getTargetChannelCode();
            for (int i = 0; i < expected; i++) {
                String messageCode = resolveBurstMessageCode(tpl, i);
                String packageNo = messageIdService.nextBillPackageNo('5', "102100000010");
                String messageId = messageIdService.nextExchangeMessageId();
                LocalDateTime createdAt = LocalDateTime.now(clock);
                String xml = buildBurstXml(
                    messageCode,
                    messageId,
                    createdAt,
                    targetChannel,
                    record.getTargetParticipantCode(),
                    packageNo,
                    payloadKb,
                    record.getId(),
                    i + 1
                );
                byte[] bodyBytes = XmlDeclarations.ensureDeclaration(xml).getBytes(StandardCharsets.UTF_8);
                TransportHeader header = headerFactory.outgoing(
                    messageCode,
                    messageId,
                    properties.getExchangeChannelCode(),
                    targetChannel,
                    properties.getExchangeChannelCode(),
                    targetChannel,
                    "D"
                );
                state.packets.add(new PreparedPacket(
                    null,
                    i + 1,
                    "BURST_MESSAGE",
                    messageCode,
                    messageId,
                    packageNo,
                    null,
                    null,
                    null,
                    targetChannel,
                    headerCodec.assemble(header, bodyBytes),
                    false
                ));
            }
        }
        state.preparedMessages.set(
            Math.max(
                record.getPreparedMessages() == null ? 0 : record.getPreparedMessages(),
                state.packets.size()
            )
        );
        return state;
    }

    // =========================================================================
    // 目录与统计格式化
    // =========================================================================

    private List<Map<String, Object>> buildBusinessTemplates() {
        List<Map<String, Object>> list = new ArrayList<Map<String, Object>>();
        list.add(templateItem(
            TPL_ISSUE_DELIVERY,
            "批量出票待收票",
            "NES.001→002→003",
            "内场秒建已承兑票据并向目标渠道发起提示收票（NES.003），每张票下发 CIM.003 + CIM.025，下游可直接回发 CIM.004 签收持票。",
            "约 2 条下行/票"
        ));
        list.add(templateItem(
            TPL_ENDORSE_PENDING,
            "批量背书待签收",
            "三合一 → NES.006",
            "内场三合一秒出已持票并向目标渠道发起背书转让（NES.006），每张票下发 CIM.003 + CIM.025，最贴近企业收背书压测。",
            "约 2 条下行/票"
        ));
        list.add(templateItem(
            TPL_PROMPT_PAYMENT,
            "批量到期提示付款",
            "时空折叠 → NES.011 (ST01)",
            "批量签发票据并折叠至今日到期，由内场持票人向外部承兑渠道发起提示付款（NES.011），压测付款清算与签收峰值。",
            "约 2 条下行/票"
        ));
        list.add(templateItem(
            TPL_PLEDGE_PENDING,
            "批量质押待签收",
            "三合一 → NES.009",
            "内场三合一出票并向目标渠道发起质押申请（NES.009），压测质权人批量签收与台账冻结性能。",
            "约 2 条下行/票"
        ));
        list.add(templateItem(
            TPL_DISCOUNT_PENDING,
            "批量贴现待签收",
            "三合一 → NES.007 BC08",
            "内场三合一出票并向目标渠道贴入机构发起买断贴现申请（NES.007），压测贴现审批与清算入口吞吐。",
            "约 2 条下行/票"
        ));
        list.add(templateItem(
            TPL_READY_HELD_SYNC,
            "批量已持票直达库存",
            "三合一 + 代签 → CIM.025",
            "内场造好并代签使外部企业直接持有可用票据，随后批量推送终态 CIM.025.001，瞬间给下游账户灌入 500~2000 张可操作库存票！",
            "1 条下行/票"
        ));
        return list;
    }

    private List<Map<String, Object>> buildBurstTemplates() {
        List<Map<String, Object>> list = new ArrayList<Map<String, Object>>();
        list.add(templateItem(
            TPL_BURST_MIXED,
            "混合协议下行洪峰（推荐）",
            "CIM.025/018/019/001 + CCM.008",
            "按 35% CIM.025 + 25% CIM.018 + 20% CIM.019 + 10% CIM.001 + 10% CCM.008 混合生成 100% 符合 xsd/down 的真实下行报文洪峰。",
            "1 条下行/笔"
        ));
        list.add(templateItem(
            TPL_BURST_CIM025,
            "票据详情通知洪峰",
            "CIM.025.001",
            "纯 CIM.025.001 全量票据详细信息转发通知，压测下游大 XML 解析、票据主档同步与幂等去重性能。",
            "1 条下行/笔"
        ));
        list.add(templateItem(
            TPL_BURST_CIM018,
            "通用业务通知洪峰",
            "CIM.018.001 (NT01)",
            "批量生成 NT01 通用业务通知下行，压测下游异步通知消费者并发处理吞吐。",
            "1 条下行/笔"
        ));
        list.add(templateItem(
            TPL_BURST_CIM019,
            "票据状态变更通知洪峰",
            "CIM.019.001 (AR05)",
            "批量生成 AR05 票据信息变更通知下行，压测下游票据状态机更新与数据库行锁竞争。",
            "1 条下行/笔"
        ));
        list.add(templateItem(
            TPL_BURST_CIM001,
            "通用业务确认回执洪峰",
            "CIM.001.002",
            "批量生成轻量级通用确认回执报文，压测下游 HTTP 接入网关极限 QPS / TPS 天花板。",
            "1 条下行/笔"
        ));
        list.add(templateItem(
            TPL_BURST_CCM008,
            "自由格式大包洪峰",
            "CCM.008.002（可配 KB）",
            "带可配置 Base64 附件的自由格式下行报文（0~200 KB），专测大包网络带宽、SHA-256 摘要校验与内存占用。",
            "1 条下行/笔"
        ));
        return list;
    }

    private Map<String, Object> templateItem(
        String code,
        String name,
        String protocolBadge,
        String description,
        String downlinkRatio
    ) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("code", code);
        m.put("name", name);
        m.put("protocolBadge", protocolBadge);
        m.put("description", description);
        m.put("downlinkRatio", downlinkRatio);
        return m;
    }

    private List<Map<String, Object>> buildExternalChannels() {
        List<BusinessInitiationAccount> allAccounts = businessInitiationService.accounts();
        Map<String, List<Map<String, Object>>> byChannel = new LinkedHashMap<String, List<Map<String, Object>>>();
        for (BusinessInitiationAccount acc : allAccounts) {
            if (acc.isInternal()) {
                continue;
            }
            List<Map<String, Object>> accList = byChannel.get(acc.getChannelCode());
            if (accList == null) {
                accList = new ArrayList<Map<String, Object>>();
                byChannel.put(acc.getChannelCode(), accList);
            }
            Map<String, Object> item = new LinkedHashMap<String, Object>();
            item.put("participantCode", acc.getParticipantCode());
            item.put("displayName", acc.getDisplayName());
            item.put("enterprise", acc.isEnterprise());
            item.put("discountInvestor", acc.isDiscountInvestor());
            accList.add(item);
        }
        List<Map<String, Object>> channels = new ArrayList<Map<String, Object>>();
        for (Map.Entry<String, List<Map<String, Object>>> entry : byChannel.entrySet()) {
            String ch = entry.getKey();
            List<Map<String, Object>> accs = entry.getValue();
            boolean hasEnterprise = false;
            boolean hasFinancial = false;
            for (Map<String, Object> acc : accs) {
                if (Boolean.TRUE.equals(acc.get("enterprise"))) {
                    hasEnterprise = true;
                }
                if (Boolean.FALSE.equals(acc.get("enterprise"))
                    || Boolean.TRUE.equals(acc.get("discountInvestor"))) {
                    hasFinancial = true;
                }
            }
            Map<String, Object> row = new LinkedHashMap<String, Object>();
            row.put("channelCode", ch);
            row.put("endpointUrl", endpointPolicy.resolveEndpoint(ch));
            row.put("hasEnterprise", hasEnterprise);
            row.put("hasFinancialInstitution", hasFinancial);
            row.put("accounts", accs);
            channels.add(row);
        }
        // 优先将同时具备有效金融机构参与者与企业账户的渠道排在前面，避免默认选中纯企业/无活跃分支行渠道
        Collections.sort(channels, new Comparator<Map<String, Object>>() {
            @Override
            public int compare(Map<String, Object> a, Map<String, Object> b) {
                int scoreA = (Boolean.TRUE.equals(a.get("hasFinancialInstitution")) ? 2 : 0)
                    + (Boolean.TRUE.equals(a.get("hasEnterprise")) ? 1 : 0);
                int scoreB = (Boolean.TRUE.equals(b.get("hasFinancialInstitution")) ? 2 : 0)
                    + (Boolean.TRUE.equals(b.get("hasEnterprise")) ? 1 : 0);
                if (scoreB != scoreA) {
                    return Integer.compare(scoreB, scoreA);
                }
                return String.valueOf(a.get("channelCode")).compareTo(String.valueOf(b.get("channelCode")));
            }
        });
        return channels;
    }

    @SuppressWarnings("unchecked")
    private List<DevWorkstationRecord> listWorkstations() {
        if (smartRoutingService == null) {
            return Collections.emptyList();
        }
        try {
            Map<String, Object> snap = smartRoutingService.snapshot(null);
            Object wsObj = snap == null ? null : snap.get("workstations");
            if (wsObj instanceof List) {
                List<DevWorkstationRecord> list = new ArrayList<DevWorkstationRecord>();
                for (Object item : (List<?>) wsObj) {
                    if (item instanceof DevWorkstationRecord) {
                        DevWorkstationRecord ws = (DevWorkstationRecord) item;
                        if (ws.getEnabled() != null && ws.getEnabled() == 1) {
                            list.add(ws);
                        }
                    }
                }
                return list;
            }
        } catch (Exception ignored) {
            // 智能分流未启用时忽略
        }
        return Collections.emptyList();
    }

    private Map<String, Object> buildLimits() {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("maxTargetCount", MAX_TARGET_COUNT);
        m.put("maxTargetTps", MAX_TARGET_TPS);
        m.put("maxConcurrency", MAX_CONCURRENCY);
        m.put("recommendedCounts", Arrays.asList(100, 500, 1000, 2000));
        m.put("recommendedTps", Arrays.asList(50, 100, 150, 200, 0));
        m.put("recommendedConcurrency", Arrays.asList(4, 8, 16, 32));
        return m;
    }

    private ActiveRunState requireActiveRun(Long runId) {
        ActiveRunState state = activeRuns.get(runId);
        if (state == null) {
            throw new BusinessValidationException("LOAD_TEST_NOT_ACTIVE", "当前批次已结束或不在内存中运行");
        }
        return state;
    }

    private void syncMetricsIntoRecord(ActiveRunState state) {
        int currentSuccess = state.baseSuccessOffset + state.successCount.get();
        int currentFailed = state.baseFailedOffset + state.failedCount.get();
        int currentSent = currentSuccess + currentFailed;
        state.record.setSentCount(currentSent);
        state.record.setSuccessCount(currentSuccess);
        state.record.setFailedCount(currentFailed);
        state.record.setPreparedBills(state.preparedBills.get());
        int livePreparedMsgs = Math.max(state.preparedMessages.get(), state.packets.size());
        if (state.record.getPreparedMessages() == null || livePreparedMsgs > state.record.getPreparedMessages()) {
            state.record.setPreparedMessages(livePreparedMsgs);
        }

        double actualTps = state.computeActualTps();
        state.record.setActualTps(BigDecimal.valueOf(actualTps).setScale(2, RoundingMode.HALF_UP));

        LatencyStats stats = state.computeLatencyStats();
        state.record.setAvgLatencyMs(stats.avgMs);
        state.record.setP95LatencyMs(stats.p95Ms);
        state.record.setP99LatencyMs(stats.p99Ms);
        state.record.setMaxLatencyMs(stats.maxMs);
        state.record.setMetricsJson(toJson(state.buildMetricsPayload(stats)));
        state.record.setUpdatedAt(LocalDateTime.now(clock));
    }

    private void syncAndPersistSnapshot(ActiveRunState state) {
        synchronized (state.dbLock) {
            syncMetricsIntoRecord(state);
            loadTestMapper.updateRun(state.record);
        }
    }

    private void persistSnapshotThrottled(ActiveRunState state) {
        long nowMs = System.currentTimeMillis();
        long prev = state.lastDbFlushMs.get();
        if (nowMs - prev >= 400L && state.lastDbFlushMs.compareAndSet(prev, nowMs)) {
            synchronized (state.dbLock) {
                syncMetricsIntoRecord(state);
                loadTestMapper.updateRun(state.record);
            }
        }
    }

    private void persistSnapshot(ActiveRunState state) {
        synchronized (state.dbLock) {
            state.record.setUpdatedAt(LocalDateTime.now(clock));
            loadTestMapper.updateRun(state.record);
        }
    }

    private static boolean isTerminalRunStatus(String status) {
        return "COMPLETED".equals(status) || "STOPPED".equals(status) || "FAILED".equals(status);
    }

    private Map<String, Object> buildRunSummaryMap(LoadTestRunRecord record, ActiveRunState state) {
        return buildRunSummaryMap(record, state, null, null);
    }

    private Map<String, Object> buildRunSummaryMap(
        LoadTestRunRecord record,
        ActiveRunState state,
        LatencyStats precomputedStats,
        Map<String, Object> parsedMetrics
    ) {
        String status = state != null ? state.liveStatus : record.getRunStatus();
        boolean useLive = state != null && !isTerminalRunStatus(status);
        LatencyStats stats = useLive
            ? (precomputedStats != null ? precomputedStats : state.computeLatencyStats())
            : null;

        int preparedBills;
        int preparedMessages;
        int prepareErrors;
        int sentCount;
        int successCount;
        int failedCount;
        BigDecimal actualTps;
        long avgLatencyMs;
        long p95LatencyMs;
        long p99LatencyMs;
        long maxLatencyMs;
        String errorMessage;

        if (useLive) {
            preparedBills = state.preparedBills.get();
            preparedMessages = Math.max(
                state.preparedMessages.get(),
                record.getPreparedMessages() == null ? 0 : record.getPreparedMessages()
            );
            prepareErrors = state.prepareErrors.get();
            successCount = state.baseSuccessOffset + state.successCount.get();
            failedCount = state.baseFailedOffset + state.failedCount.get();
            sentCount = successCount + failedCount;
            actualTps = BigDecimal.valueOf(state.computeActualTps()).setScale(2, RoundingMode.HALF_UP);
            avgLatencyMs = stats.avgMs;
            p95LatencyMs = stats.p95Ms;
            p99LatencyMs = stats.p99Ms;
            maxLatencyMs = stats.maxMs;
            errorMessage = !blank(record.getErrorMessage())
                ? record.getErrorMessage()
                : state.firstPrepareError.get();
        } else {
            preparedBills = record.getPreparedBills() == null ? 0 : record.getPreparedBills();
            preparedMessages = record.getPreparedMessages() == null ? 0 : record.getPreparedMessages();
            prepareErrors = state != null
                ? state.prepareErrors.get()
                : extractIntMetric(parsedMetrics, "prepareErrors", 0);
            sentCount = record.getSentCount() == null ? 0 : record.getSentCount();
            successCount = record.getSuccessCount() == null ? 0 : record.getSuccessCount();
            failedCount = record.getFailedCount() == null ? 0 : record.getFailedCount();
            actualTps = record.getActualTps() == null ? BigDecimal.ZERO : record.getActualTps();
            avgLatencyMs = record.getAvgLatencyMs() == null ? 0L : record.getAvgLatencyMs();
            p95LatencyMs = record.getP95LatencyMs() == null ? 0L : record.getP95LatencyMs();
            p99LatencyMs = record.getP99LatencyMs() == null ? 0L : record.getP99LatencyMs();
            maxLatencyMs = record.getMaxLatencyMs() == null ? 0L : record.getMaxLatencyMs();
            errorMessage = record.getErrorMessage();
        }

        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("id", record.getId());
        m.put("runName", record.getRunName());
        m.put("mode", record.getMode());
        m.put("templateCode", record.getTemplateCode());
        m.put("fireMode", record.getFireMode());
        m.put("runStatus", status);
        m.put("targetChannelCode", record.getTargetChannelCode());
        m.put("targetParticipantCode", record.getTargetParticipantCode());
        m.put("targetUrl", record.getTargetUrl());
        m.put("targetCount", record.getTargetCount());
        m.put("targetTps", record.getTargetTps());
        m.put("concurrency", record.getConcurrency());
        m.put("preparedBills", preparedBills);
        m.put("preparedMessages", preparedMessages);
        m.put("prepareErrors", prepareErrors);
        m.put("sentCount", sentCount);
        m.put("successCount", successCount);
        m.put("failedCount", failedCount);
        m.put("actualTps", actualTps);
        m.put("avgLatencyMs", avgLatencyMs);
        m.put("p95LatencyMs", p95LatencyMs);
        m.put("p99LatencyMs", p99LatencyMs);
        m.put("maxLatencyMs", maxLatencyMs);
        m.put("errorMessage", errorMessage);
        m.put("prepareStartedAt", record.getPrepareStartedAt());
        m.put("prepareFinishedAt", record.getPrepareFinishedAt());
        m.put("fireStartedAt", record.getFireStartedAt());
        m.put("fireFinishedAt", record.getFireFinishedAt());
        m.put("createdAt", record.getCreatedAt());
        m.put("updatedAt", record.getUpdatedAt());
        return m;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> buildRunDetailMap(LoadTestRunRecord record, ActiveRunState state) {
        // 读接口完全无锁读取内存原子指标，避免被 dbLock 写库操作阻塞导致前端进度条卡顿
        Map<String, Object> detail = new LinkedHashMap<String, Object>();
        String status = state != null ? state.liveStatus : record.getRunStatus();
        boolean isTerminal = isTerminalRunStatus(status);
        if (state != null) {
            LatencyStats stats = state.computeLatencyStats();
            detail.put("run", buildRunSummaryMap(record, state, stats, null));
            detail.put("request", parseJsonMap(record.getRequestJson()));
            detail.put("metrics", state.buildMetricsPayload(stats));
            detail.put("prepareErrors", state.prepareErrors.get());
            detail.put("liveInMemory", !isTerminal);
        } else {
            Map<String, Object> parsedMetrics = parseJsonMap(record.getMetricsJson());
            detail.put("run", buildRunSummaryMap(record, null, null, parsedMetrics));
            detail.put("request", parseJsonMap(record.getRequestJson()));
            detail.put("metrics", parsedMetrics);
            detail.put("prepareErrors", extractIntMetric(parsedMetrics, "prepareErrors", 0));
            detail.put("liveInMemory", false);
        }
        return detail;
    }

    private static int extractIntMetric(Map<String, Object> metrics, String key, int defaultValue) {
        if (metrics == null || key == null) {
            return defaultValue;
        }
        Object value = metrics.get(key);
        if (value instanceof Number) {
            return ((Number) value).intValue();
        }
        if (value instanceof String) {
            try {
                return Integer.parseInt(((String) value).trim());
            } catch (NumberFormatException ignored) {
                return defaultValue;
            }
        }
        return defaultValue;
    }

    private String normalizeMode(String mode) {
        if (MODE_DOWNLINK_BURST.equalsIgnoreCase(mode)) {
            return MODE_DOWNLINK_BURST;
        }
        return MODE_REAL_BUSINESS;
    }

    private String normalizeTemplate(String mode, String tpl) {
        String value = blank(tpl) ? "" : tpl.trim().toUpperCase(Locale.ROOT);
        if (MODE_DOWNLINK_BURST.equals(mode)) {
            if (TPL_BURST_CIM025.equals(value)
                || TPL_BURST_CIM018.equals(value)
                || TPL_BURST_CIM019.equals(value)
                || TPL_BURST_CIM001.equals(value)
                || TPL_BURST_CCM008.equals(value)
                || TPL_BURST_MIXED.equals(value)) {
                return value;
            }
            return TPL_BURST_MIXED;
        }
        if (TPL_ISSUE_DELIVERY.equals(value)
            || TPL_ENDORSE_PENDING.equals(value)
            || TPL_PROMPT_PAYMENT.equals(value)
            || TPL_PLEDGE_PENDING.equals(value)
            || TPL_DISCOUNT_PENDING.equals(value)
            || TPL_READY_HELD_SYNC.equals(value)) {
            return value;
        }
        return TPL_ENDORSE_PENDING;
    }

    private String normalizeFireMode(String fireMode) {
        if (FIRE_AUTO.equalsIgnoreCase(fireMode)) {
            return FIRE_AUTO;
        }
        return FIRE_STAGED_BURST;
    }

    private String defaultRunName(String mode, String tpl, int count, int tps) {
        String modeLabel = MODE_DOWNLINK_BURST.equals(mode) ? "下行洪峰" : "真票批量";
        String tpsLabel = tps <= 0 ? "全速" : (tps + "TPS");
        return modeLabel + "·" + tpl + "·" + count + "笔@" + tpsLabel;
    }

    private BigDecimal randomAmount(BigDecimal min, BigDecimal max) {
        if (min == null) {
            return new BigDecimal("100000.00");
        }
        if (max == null || max.compareTo(min) <= 0) {
            return min.setScale(2, RoundingMode.HALF_UP);
        }
        long minYuan = min.longValue();
        long maxYuan = max.longValue();
        if (maxYuan <= minYuan) {
            return min.setScale(2, RoundingMode.HALF_UP);
        }
        long randomYuan = ThreadLocalRandom.current().nextLong(minYuan, maxYuan + 1L);
        // 优先取百元整，贴近真实票据金额视觉
        if (maxYuan - minYuan >= 1000L) {
            randomYuan = Math.max(minYuan, (randomYuan / 100L) * 100L);
        }
        return BigDecimal.valueOf(randomYuan).setScale(2, RoundingMode.HALF_UP);
    }

    private int randomTenor(int minDays, int maxDays) {
        if (maxDays <= minDays) {
            return Math.max(1, minDays);
        }
        return ThreadLocalRandom.current().nextInt(minDays, maxDays + 1);
    }

    private String formatSubrange(BillRecord bill) {
        if (bill.getRangeStartNo() == null || bill.getRangeEndNo() == null) {
            return "000000000001,000010000000";
        }
        return String.format("%012d,%012d", bill.getRangeStartNo(), bill.getRangeEndNo());
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception ex) {
            return "{}";
        }
    }

    private LoadTestRequest parseRequest(String json) {
        if (blank(json)) {
            return new LoadTestRequest();
        }
        try {
            return objectMapper.readValue(json, LoadTestRequest.class);
        } catch (Exception ex) {
            return new LoadTestRequest();
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseJsonMap(String json) {
        if (blank(json)) {
            return Collections.emptyMap();
        }
        try {
            return objectMapper.readValue(json, Map.class);
        } catch (Exception ex) {
            return Collections.emptyMap();
        }
    }

    private static int autoPrepareConcurrency(int targetCount) {
        if (targetCount <= 20) {
            return 2;
        }
        if (targetCount <= 150) {
            return 4;
        }
        if (targetCount <= 600) {
            return 6;
        }
        return 8;
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static boolean blank(String value) {
        return value == null || value.trim().isEmpty();
    }

    private static String blankToNull(String value) {
        return blank(value) ? null : value.trim();
    }

    private static String abbreviate(String text, int maxBytes) {
        if (text == null) {
            return null;
        }
        String trimmed = text.trim();
        if (maxBytes <= 0) {
            return "";
        }
        byte[] utf8 = trimmed.getBytes(StandardCharsets.UTF_8);
        if (utf8.length <= maxBytes && trimmed.length() <= maxBytes) {
            return trimmed;
        }
        // 同时保证字符数与 UTF-8 字节数均不超限，避免 DM8 字节语义 VARCHAR(500) 截断报错
        StringBuilder sb = new StringBuilder();
        int bytes = 0;
        for (int i = 0; i < trimmed.length() && i < maxBytes; ) {
            int cp = trimmed.codePointAt(i);
            int charCount = Character.charCount(cp);
            int cpBytes = cp <= 0x7F ? 1 : (cp <= 0x7FF ? 2 : (cp <= 0xFFFF ? 3 : 4));
            if (bytes + cpBytes > maxBytes) {
                break;
            }
            sb.appendCodePoint(cp);
            bytes += cpBytes;
            i += charCount;
        }
        return sb.toString();
    }

    private static ThreadFactory daemonThreadFactory(final String prefix) {
        final AtomicInteger seq = new AtomicInteger(1);
        return new ThreadFactory() {
            @Override
            public Thread newThread(Runnable runnable) {
                Thread t = new Thread(runnable, prefix + seq.getAndIncrement());
                t.setDaemon(true);
                return t;
            }
        };
    }

    // =========================================================================
    // 内部并发限流与实时指标聚合结构
    // =========================================================================

    private static final class TargetChannelContext {
        final String channelCode;
        final String participantCode;
        final String extra1;
        final String extra2;

        TargetChannelContext(String channelCode, String participantCode, String extra1, String extra2) {
            this.channelCode = channelCode;
            this.participantCode = participantCode;
            this.extra1 = extra1;
            this.extra2 = extra2;
        }
    }

    private static final class StagedCapture {
        final OutboxRecord outbox;
        final MessageRecord message;

        StagedCapture(OutboxRecord outbox, MessageRecord message) {
            this.outbox = outbox;
            this.message = message;
        }
    }

    private static final class PreparedPacket {
        final Long itemId;
        final int seqNo;
        final String itemKind;
        final String messageCode;
        final String messageId;
        final String packageNo;
        final Long billId;
        final Long messageInstanceId;
        final Long outboxId;
        final String targetChannelCode;
        volatile byte[] rawBytes;
        final boolean persistedItem;

        PreparedPacket(
            Long itemId,
            int seqNo,
            String itemKind,
            String messageCode,
            String messageId,
            String packageNo,
            Long billId,
            Long messageInstanceId,
            Long outboxId,
            String targetChannelCode,
            byte[] rawBytes,
            boolean persistedItem
        ) {
            this.itemId = itemId;
            this.seqNo = seqNo;
            this.itemKind = itemKind;
            this.messageCode = messageCode;
            this.messageId = messageId;
            this.packageNo = packageNo;
            this.billId = billId;
            this.messageInstanceId = messageInstanceId;
            this.outboxId = outboxId;
            this.targetChannelCode = targetChannelCode;
            this.rawBytes = rawBytes;
            this.persistedItem = persistedItem;
        }
    }

    /**
     * 无锁平滑 TPS 令牌槽限流器，支持运行中热改速率及暂停后平滑重启。
     */
    private static final class SmoothRateLimiter {
        private final AtomicInteger targetTps;
        private final AtomicLong nextSlotNanos = new AtomicLong(0L);

        SmoothRateLimiter(int initialTps) {
            this.targetTps = new AtomicInteger(Math.max(0, initialTps));
        }

        void start() {
            nextSlotNanos.set(System.nanoTime());
        }

        void resetAfterPause() {
            nextSlotNanos.set(System.nanoTime());
        }

        void updateTps(int newTps) {
            targetTps.set(Math.max(0, newTps));
            nextSlotNanos.set(System.nanoTime());
        }

        void acquire(AtomicBoolean paused, AtomicBoolean stopped) {
            int tps = targetTps.get();
            if (tps <= 0) {
                return;
            }
            long intervalNanos = 1_000_000_000L / tps;
            long mySlot;
            while (true) {
                long prev = nextSlotNanos.get();
                long now = System.nanoTime();
                long base = Math.max(prev, now);
                mySlot = base;
                if (nextSlotNanos.compareAndSet(prev, base + intervalNanos)) {
                    break;
                }
            }
            while (!stopped.get() && !paused.get()) {
                long remaining = mySlot - System.nanoTime();
                if (remaining <= 0L) {
                    return;
                }
                LockSupport.parkNanos(Math.min(remaining, 20_000_000L));
            }
        }
    }

    private static final class SecondBucket {
        final int secondOffset;
        final AtomicInteger success = new AtomicInteger(0);
        final AtomicInteger failed = new AtomicInteger(0);
        final AtomicLong totalLatencyMs = new AtomicLong(0L);

        SecondBucket(int secondOffset) {
            this.secondOffset = secondOffset;
        }
    }

    private static final class LatencyStats {
        final long avgMs;
        final long p50Ms;
        final long p95Ms;
        final long p99Ms;
        final long maxMs;

        LatencyStats(long avgMs, long p50Ms, long p95Ms, long p99Ms, long maxMs) {
            this.avgMs = avgMs;
            this.p50Ms = p50Ms;
            this.p95Ms = p95Ms;
            this.p99Ms = p99Ms;
            this.maxMs = maxMs;
        }
    }

    private static final class ActiveRunState {
        final LoadTestRunRecord record;
        final LoadTestRequest request;
        final TargetChannelContext targetCtx;
        final Object dbLock = new Object();
        final SmoothRateLimiter rateLimiter;

        final AtomicBoolean fireStarted = new AtomicBoolean(false);
        final AtomicBoolean paused = new AtomicBoolean(false);
        final AtomicBoolean stopRequested = new AtomicBoolean(false);
        final AtomicBoolean prepareAbortedByErrors = new AtomicBoolean(false);
        final AtomicInteger preparedBills = new AtomicInteger(0);
        final AtomicInteger preparedMessages = new AtomicInteger(0);
        final AtomicInteger prepareErrors = new AtomicInteger(0);
        final AtomicInteger consecutivePrepareErrors = new AtomicInteger(0);
        final java.util.concurrent.atomic.AtomicReference<String> firstPrepareError =
            new java.util.concurrent.atomic.AtomicReference<String>(null);
        volatile String liveStatus;

        final AtomicInteger successCount = new AtomicInteger(0);
        final AtomicInteger failedCount = new AtomicInteger(0);
        final AtomicInteger lightweightSampleCounter = new AtomicInteger(0);
        final AtomicLong totalLatencyMs = new AtomicLong(0L);
        final AtomicLong maxLatencyMs = new AtomicLong(0L);
        final AtomicLong lastDbFlushMs = new AtomicLong(0L);

        final List<PreparedPacket> packets = Collections.synchronizedList(new ArrayList<PreparedPacket>());
        final ConcurrentHashMap<Long, byte[]> failedPayloadCache = new ConcurrentHashMap<Long, byte[]>();
        final AtomicLong failedPayloadCacheBytes = new AtomicLong(0L);
        final ConcurrentHashMap<String, AtomicInteger> statusCounts = new ConcurrentHashMap<String, AtomicInteger>();
        final ConcurrentHashMap<Integer, SecondBucket> secondBuckets = new ConcurrentHashMap<Integer, SecondBucket>();
        final long[] latencyReservoir = new long[MAX_LATENCY_RESERVOIR];
        final AtomicInteger latencyCount = new AtomicInteger(0);

        volatile long fireStartNanos = 0L;
        volatile long fireEndNanos = 0L;
        volatile long pauseStartNanos = 0L;
        volatile long completedAtMillis = 0L;
        final AtomicLong pausedTotalNanos = new AtomicLong(0L);
        boolean isRetryPass = false;
        int retryPassNo = 1;
        int baseSuccessOffset = 0;
        int baseFailedOffset = 0;

        ActiveRunState(LoadTestRunRecord record, LoadTestRequest request, TargetChannelContext targetCtx) {
            this.record = record;
            this.request = request;
            this.targetCtx = targetCtx;
            this.liveStatus = record.getRunStatus();
            this.preparedMessages.set(record.getPreparedMessages() == null ? 0 : record.getPreparedMessages());
            this.rateLimiter = new SmoothRateLimiter(record.getTargetTps() == null ? 100 : record.getTargetTps());
        }

        void setLiveStatus(String status) {
            this.liveStatus = status;
            this.record.setRunStatus(status);
        }

        void cacheFailedPayload(Long itemId, byte[] rawBytes) {
            if (itemId == null || rawBytes == null || rawBytes.length == 0) {
                return;
            }
            if (failedPayloadCache.size() >= MAX_FAILED_PAYLOAD_CACHE_ITEMS) {
                return;
            }
            long nextBytes = failedPayloadCacheBytes.addAndGet(rawBytes.length);
            if (nextBytes > MAX_FAILED_PAYLOAD_CACHE_BYTES) {
                failedPayloadCacheBytes.addAndGet(-rawBytes.length);
                return;
            }
            byte[] prev = failedPayloadCache.put(itemId, rawBytes);
            if (prev != null) {
                failedPayloadCacheBytes.addAndGet(-prev.length);
            }
        }

        void clearFailedPayloadCache() {
            failedPayloadCache.clear();
            failedPayloadCacheBytes.set(0L);
        }

        void recordOutcome(boolean success, Integer httpStatus, long latencyMs) {
            if (success) {
                successCount.incrementAndGet();
            } else {
                failedCount.incrementAndGet();
            }
            totalLatencyMs.addAndGet(latencyMs);
            updateMax(maxLatencyMs, latencyMs);

            String statusKey = httpStatus == null ? "NETWORK_ERR" : String.valueOf(httpStatus);
            AtomicInteger counter = statusCounts.get(statusKey);
            if (counter == null) {
                AtomicInteger created = new AtomicInteger(0);
                AtomicInteger existing = statusCounts.putIfAbsent(statusKey, created);
                counter = existing != null ? existing : created;
            }
            counter.incrementAndGet();

            int idx = latencyCount.getAndIncrement();
            if (idx < MAX_LATENCY_RESERVOIR) {
                latencyReservoir[idx] = latencyMs;
            } else {
                int slot = ThreadLocalRandom.current().nextInt(idx + 1);
                if (slot < MAX_LATENCY_RESERVOIR) {
                    latencyReservoir[slot] = latencyMs;
                }
            }

            long start = fireStartNanos;
            int secOffset = start <= 0L
                ? 0
                : (int) Math.max(0L, (System.nanoTime() - start) / 1_000_000_000L);
            SecondBucket bucket = secondBuckets.get(secOffset);
            if (bucket == null) {
                SecondBucket created = new SecondBucket(secOffset);
                SecondBucket existing = secondBuckets.putIfAbsent(secOffset, created);
                bucket = existing != null ? existing : created;
            }
            if (success) {
                bucket.success.incrementAndGet();
            } else {
                bucket.failed.incrementAndGet();
            }
            bucket.totalLatencyMs.addAndGet(latencyMs);
        }

        double computeActualTps() {
            int done = successCount.get() + failedCount.get();
            if (done <= 0 || fireStartNanos <= 0L) {
                return 0.0;
            }
            long endNanos = fireEndNanos > 0L
                ? fireEndNanos
                : (pauseStartNanos > 0L ? pauseStartNanos : System.nanoTime());
            long activeNanos = Math.max(50_000_000L, (endNanos - fireStartNanos) - pausedTotalNanos.get());
            double elapsedSec = activeNanos / 1_000_000_000.0;
            return done / elapsedSec;
        }

        LatencyStats computeLatencyStats() {
            int total = Math.min(latencyCount.get(), MAX_LATENCY_RESERVOIR);
            int allSent = successCount.get() + failedCount.get();
            if (total <= 0 || allSent <= 0) {
                return new LatencyStats(0L, 0L, 0L, 0L, 0L);
            }
            long[] copy = Arrays.copyOf(latencyReservoir, total);
            Arrays.sort(copy);
            long avg = totalLatencyMs.get() / allSent;
            long p50 = copy[Math.min(total - 1, (int) Math.floor(total * 0.50))];
            long p95 = copy[Math.min(total - 1, (int) Math.floor(total * 0.95))];
            long p99 = copy[Math.min(total - 1, (int) Math.floor(total * 0.99))];
            return new LatencyStats(avg, p50, p95, p99, maxLatencyMs.get());
        }

        Map<String, Object> buildMetricsPayload(LatencyStats stats) {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("p50LatencyMs", stats.p50Ms);
            m.put("avgLatencyMs", stats.avgMs);
            m.put("p95LatencyMs", stats.p95Ms);
            m.put("p99LatencyMs", stats.p99Ms);
            m.put("maxLatencyMs", stats.maxMs);
            m.put("prepareErrors", prepareErrors.get());

            Map<String, Integer> statusMap = new LinkedHashMap<String, Integer>();
            List<String> keys = new ArrayList<String>(statusCounts.keySet());
            Collections.sort(keys);
            for (String k : keys) {
                statusMap.put(k, statusCounts.get(k).get());
            }
            m.put("statusCounts", statusMap);

            List<SecondBucket> ordered = new ArrayList<SecondBucket>(secondBuckets.values());
            Collections.sort(ordered, new Comparator<SecondBucket>() {
                @Override
                public int compare(SecondBucket a, SecondBucket b) {
                    return Integer.compare(a.secondOffset, b.secondOffset);
                }
            });
            // 仅保留最近 90 秒点位以保持图表紧凑
            int startIdx = Math.max(0, ordered.size() - 90);
            List<Map<String, Object>> series = new ArrayList<Map<String, Object>>();
            for (int i = startIdx; i < ordered.size(); i++) {
                SecondBucket b = ordered.get(i);
                int totalSec = b.success.get() + b.failed.get();
                Map<String, Object> point = new LinkedHashMap<String, Object>();
                point.put("sec", b.secondOffset + 1);
                point.put("tps", totalSec);
                point.put("success", b.success.get());
                point.put("failed", b.failed.get());
                point.put("avgLatencyMs", totalSec > 0 ? b.totalLatencyMs.get() / totalSec : 0L);
                series.add(point);
            }
            m.put("tpsSeries", series);
            return m;
        }

        private static void updateMax(AtomicLong maxHolder, long candidate) {
            while (true) {
                long cur = maxHolder.get();
                if (candidate <= cur || maxHolder.compareAndSet(cur, candidate)) {
                    return;
                }
            }
        }
    }
}
