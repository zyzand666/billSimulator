package com.finance.billsim.service;

import com.finance.billsim.config.InboundValidationPolicy;
import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.ApprovalTaskRecord;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.SimulationMapper;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.protocol.TransportHeaderCodec;
import com.finance.billsim.web.BusinessInitiationRequest;
import com.finance.billsim.web.ChannelSessionActionRequest;
import com.finance.billsim.web.PkmChannelRequest;
import com.finance.billsim.web.PublicControlCertificateRequest;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 指挥大屏一键自动驾驶演练调度器。
 *
 * <p><b>职责契约：</b>面向汇报与演示场景，按既定剧本与节拍在内部虚拟渠道间自动发送真实 CPES 报文，
 * 驱动指挥大屏拓扑粒子流、协议周期表与单票血缘星图实时演进；绝不向外部被测机构渠道投递 HTTP 下行，
 * 也不修改全局默认应答策略。
 * <p><b>结构说明：</b>内置三套剧本（{@code FULL_LIFECYCLE}、{@code TRADING_SHOWCASE}、
 * {@code COMPLIANCE_SHIELD}），以单实例守护线程顺序执行；若三道安全准入门禁开启且选中的内部虚拟渠道
 * 尚未完成准入，自动走真实 {@code CCM.013 → CCM.005 → PKM.001/003} 完成合规准入后再开始演练。
 * <p><b>关键不变量：</b>同一时刻全服务仅允许运行一个演练实例；连续运行超过 15 分钟自动安全停机，
 * 防止演示结束后遗忘关闭导致数据持续增长。
 */
@Service
public class CommandCenterAutopilotService {
    private static final Logger LOGGER = LoggerFactory.getLogger(CommandCenterAutopilotService.class);
    private static final long MAX_RUN_MILLIS = 15L * 60L * 1000L;
    private static final long MIN_INTERVAL_MS = 800L;
    private static final long MAX_INTERVAL_MS = 8000L;
    private static final int MAX_LOG_ENTRIES = 30;

    private final BusinessInitiationService businessInitiationService;
    private final TradeUiInitiationService tradeUiInitiationService;
    private final ManualApprovalService manualApprovalService;
    private final Ccm013CertificateAdminService ccm013CertificateAdminService;
    private final ChannelSessionAdminService channelSessionAdminService;
    private final PkmChannelAdminService pkmChannelAdminService;
    private final InboundMessageService inboundMessageService;
    private final MessageIdService messageIdService;
    private final TransportHeaderFactory headerFactory;
    private final TransportHeaderCodec headerCodec;
    private final BusinessMapper businessMapper;
    private final MessageMapper messageMapper;
    private final SimulationMapper simulationMapper;
    private final BusinessDateService businessDateService;
    private final InboundValidationPolicy validationPolicy;
    private final CommandCenterEventBus eventBus;
    private final CommandCenterQueryService queryService;
    private final SimulatorProperties properties;
    private final Clock clock;

    private final ExecutorService executor = Executors.newSingleThreadExecutor(new ThreadFactory() {
        @Override
        public Thread newThread(Runnable runnable) {
            Thread thread = new Thread(runnable, "command-center-autopilot");
            thread.setDaemon(true);
            return thread;
        }
    });

    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicBoolean stopRequested = new AtomicBoolean(false);
    private final AtomicBoolean paused = new AtomicBoolean(false);
    private final Deque<Map<String, Object>> stepLogs = new ConcurrentLinkedDeque<Map<String, Object>>();

    private volatile String activeScenarioCode = "FULL_LIFECYCLE";
    private volatile String activeScenarioName = "新一代票据全生命周期全景";
    private volatile long activeIntervalMs = 2000L;
    private volatile boolean activeLoop = false;
    private volatile String startedByIp = "";
    private volatile String startedAt = null;
    private volatile long startedAtMillis = 0L;
    private volatile int currentRound = 0;
    private volatile int completedSteps = 0;
    private volatile int totalStepsInRound = 0;
    private volatile String currentStepLabel = "待命";
    private volatile String latestPackageNo = null;
    private volatile String lastError = null;

    /**
     * 构造指挥大屏自动驾驶演练调度器。
     */
    public CommandCenterAutopilotService(
        BusinessInitiationService businessInitiationService,
        TradeUiInitiationService tradeUiInitiationService,
        ManualApprovalService manualApprovalService,
        Ccm013CertificateAdminService ccm013CertificateAdminService,
        ChannelSessionAdminService channelSessionAdminService,
        PkmChannelAdminService pkmChannelAdminService,
        InboundMessageService inboundMessageService,
        MessageIdService messageIdService,
        TransportHeaderFactory headerFactory,
        TransportHeaderCodec headerCodec,
        BusinessMapper businessMapper,
        MessageMapper messageMapper,
        SimulationMapper simulationMapper,
        BusinessDateService businessDateService,
        InboundValidationPolicy validationPolicy,
        CommandCenterEventBus eventBus,
        CommandCenterQueryService queryService,
        SimulatorProperties properties,
        Clock clock
    ) {
        this.businessInitiationService = businessInitiationService;
        this.tradeUiInitiationService = tradeUiInitiationService;
        this.manualApprovalService = manualApprovalService;
        this.ccm013CertificateAdminService = ccm013CertificateAdminService;
        this.channelSessionAdminService = channelSessionAdminService;
        this.pkmChannelAdminService = pkmChannelAdminService;
        this.inboundMessageService = inboundMessageService;
        this.messageIdService = messageIdService;
        this.headerFactory = headerFactory;
        this.headerCodec = headerCodec;
        this.businessMapper = businessMapper;
        this.messageMapper = messageMapper;
        this.simulationMapper = simulationMapper;
        this.businessDateService = businessDateService;
        this.validationPolicy = validationPolicy;
        this.eventBus = eventBus;
        this.queryService = queryService;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * 返回可选演练剧本清单。
     *
     * @return 三套内置汇报级剧本说明。
     */
    public List<Map<String, Object>> scenarios() {
        return Arrays.asList(
            scenarioMeta(
                "FULL_LIFECYCLE",
                "新一代票据全生命周期全景",
                "三合一签发银票 → 拆包部分背书 → 买断式贴现 → 对话报价转贴现 → 质押式回购，完整点亮 NES/CIM/CES/CAS 并生成血缘拆分树",
                7
            ),
            scenarioMeta(
                "TRADING_SHOWCASE",
                "票据交易与流转专场",
                "签发可拆分票 → 多手背书流转 → 买断贴现 → 转贴现对话报价成交 → 质押式回购成交 → 质押/解押演练",
                7
            ),
            scenarioMeta(
                "COMPLIANCE_SHIELD",
                "合规校验与风控拦截演练",
                "交替发出合规出票与非法 UTF-8 BOM、报头长度篡改、司法冻结后违规背书，直观演示核心合规护盾拦截",
                6
            )
        );
    }

    /**
     * 返回当前自动驾驶运行状态快照。
     *
     * @return 包含运行态、当前步骤、最新票包号与步骤日志的状态映射。
     */
    public Map<String, Object> status() {
        Map<String, Object> state = new LinkedHashMap<String, Object>();
        boolean isRunning = running.get();
        boolean isPaused = isRunning && paused.get();
        state.put("state", !isRunning ? "IDLE" : (isPaused ? "PAUSED" : "RUNNING"));
        state.put("running", isRunning);
        state.put("paused", isPaused);
        state.put("scenarioCode", activeScenarioCode);
        state.put("scenarioName", activeScenarioName);
        state.put("intervalMs", activeIntervalMs);
        state.put("loop", activeLoop);
        state.put("startedByIp", startedByIp);
        state.put("startedAt", startedAt);
        state.put("currentRound", currentRound);
        state.put("completedSteps", completedSteps);
        state.put("totalStepsInRound", totalStepsInRound);
        state.put("currentStepLabel", currentStepLabel);
        state.put("latestPackageNo", latestPackageNo);
        state.put("lastError", lastError);
        state.put("internalOnly", true);
        state.put("scenarios", scenarios());
        state.put("logs", new ArrayList<Map<String, Object>>(stepLogs));
        return state;
    }

    /**
     * 启动一次自动驾驶演练。
     *
     * @param scenarioCode 剧本代码，为空默认 FULL_LIFECYCLE。
     * @param intervalMs 步进间隔毫秒数（800..8000）。
     * @param loop 是否自动循环。
     * @param clientIp 发起者工作站 IP。
     *
     * @return 启动后的状态快照。
     */
    public Map<String, Object> start(String scenarioCode, Long intervalMs, Boolean loop, String clientIp) {
        String normalizedCode = normalizeScenario(scenarioCode);
        if (!"SS00".equals(String.valueOf(businessDateService.status().get("systemStatus")))) {
            throw new BusinessValidationException(
                "AUTOPILOT_SYSTEM_NOT_OPEN",
                "当前系统处于非营业阶段（SS01），请先切回 SS00 营业阶段再启动自动驾驶演练"
            );
        }
        if (!running.compareAndSet(false, true)) {
            throw new BusinessValidationException(
                "AUTOPILOT_ALREADY_RUNNING",
                "已有自动驾驶演练正在运行（发起端：" + startedByIp + "），请先停止后再重新启动"
            );
        }

        long boundedInterval = intervalMs == null
            ? 2000L
            : Math.max(MIN_INTERVAL_MS, Math.min(intervalMs.longValue(), MAX_INTERVAL_MS));
        this.activeScenarioCode = normalizedCode;
        this.activeScenarioName = scenarioNameOf(normalizedCode);
        this.activeIntervalMs = boundedInterval;
        this.activeLoop = Boolean.TRUE.equals(loop);
        this.startedByIp = clientIp == null ? "local" : clientIp;
        this.startedAt = LocalDateTime.now(clock).toString();
        this.startedAtMillis = clock.millis();
        this.currentRound = 1;
        this.completedSteps = 0;
        this.totalStepsInRound = scenarioStepsOf(normalizedCode);
        this.currentStepLabel = "正在检查内部虚拟渠道就绪态...";
        this.lastError = null;
        this.stopRequested.set(false);
        this.paused.set(false);
        this.stepLogs.clear();

        appendLog("INFO", "启动自动驾驶演练：" + activeScenarioName + "（仅内部虚拟渠道）");
        broadcastState();

        executor.submit(this::runLoop);
        return status();
    }

    /**
     * 控制正在运行的自动驾驶演练（暂停、继续、停止）。
     *
     * @param action PAUSE / RESUME / STOP。
     *
     * @return 更新后的状态快照。
     */
    public Map<String, Object> control(String action) {
        String cmd = action == null ? "" : action.trim().toUpperCase();
        if ("PAUSE".equals(cmd)) {
            if (running.get()) {
                paused.set(true);
                currentStepLabel = "演练已暂停";
                appendLog("WARN", "已暂停演练");
                broadcastState();
            }
        } else if ("RESUME".equals(cmd)) {
            if (running.get()) {
                paused.set(false);
                currentStepLabel = "正在恢复演练...";
                appendLog("INFO", "恢复演练");
                broadcastState();
            }
        } else if ("STOP".equals(cmd)) {
            stopRequested.set(true);
            paused.set(false);
            currentStepLabel = "正在停止演练...";
            appendLog("WARN", "已请求停止演练");
            broadcastState();
        } else {
            throw new BusinessValidationException(
                "AUTOPILOT_ACTION_INVALID",
                "不支持的控制指令：" + action + "（仅支持 PAUSE / RESUME / STOP）"
            );
        }
        return status();
    }

    /**
     * 应用关闭时优雅终止演练线程。
     */
    @PreDestroy
    public void shutdown() {
        stopRequested.set(true);
        executor.shutdownNow();
    }

    private void runLoop() {
        try {
            InternalPartyPool parties = resolveInternalParties();
            ensureInternalChannelsOnboarded(parties);
            if (stopRequested.get()) {
                return;
            }
            while (!stopRequested.get()) {
                if (clock.millis() - startedAtMillis > MAX_RUN_MILLIS) {
                    appendLog("WARN", "已达到 15 分钟安全运行时限，自动停止演练");
                    break;
                }
                completedSteps = 0;
                if ("TRADING_SHOWCASE".equals(activeScenarioCode)) {
                    runTradingShowcase(parties);
                } else if ("COMPLIANCE_SHIELD".equals(activeScenarioCode)) {
                    runComplianceShield(parties);
                } else {
                    runFullLifecycle(parties);
                }
                if (!activeLoop || stopRequested.get()) {
                    break;
                }
                currentRound++;
                pauseBetweenSteps();
            }
        } catch (RuntimeException exception) {
            lastError = exception.getMessage();
            LOGGER.warn("Command center autopilot stopped with error: {}", exception.getMessage());
            appendLog("ERROR", "演练中断：" + exception.getMessage());
        } finally {
            running.set(false);
            paused.set(false);
            currentStepLabel = stopRequested.get() ? "已停止" : "本轮演练已完成";
            broadcastState();
            queryService.invalidateCache();
        }
    }

    private void runFullLifecycle(InternalPartyPool parties) {
        String settlementMode = preferredSettlementMode();
        BigDecimal faceAmount = new BigDecimal("1000000.00");
        LocalDate dueDate = businessDateService.currentDate().plusDays(180);

        // 1. 出票登记 NES.001
        updateStep(1, "签发可拆分银票（NES.001）");
        BillRecord bill = issueBill(parties.drawer, parties.acceptor, parties.payee, faceAmount, dueDate, true);
        if (bill == null || !pauseBetweenSteps()) {
            return;
        }

        // 2. 提示承兑 NES.002 + 自动代签虚拟待办
        updateStep(2, "承兑人签收承兑（NES.002 → CIM.004）");
        if (!advanceSingleBillBusiness("ACCEPTANCE", parties.drawer, bill.getId(), null, null, null, null)) {
            return;
        }
        if (!pauseBetweenSteps()) {
            return;
        }

        // 3. 提示收票 NES.003 + 自动代签虚拟待办
        updateStep(3, "收款人提示收票（NES.003 → CIM.004）");
        if (!advanceSingleBillBusiness("COLLECTION", parties.drawer, bill.getId(), null, null, null, null)) {
            return;
        }
        if (!pauseBetweenSteps()) {
            return;
        }

        // 4. 拆包部分背书 NES.006（拆出 40% 给第三家企业，留 60% 母票余票，直接生成血缘星图！）
        updateStep(4, "拆包部分背书 40%（NES.006 → 裂变子票）");
        BigDecimal splitAmount = faceAmount.multiply(new BigDecimal("0.40")).setScale(2, RoundingMode.HALF_UP);
        if (!advanceSingleBillBusiness(
            "ENDORSEMENT",
            parties.payee,
            bill.getId(),
            parties.endorsee,
            splitAmount,
            null,
            null
        )) {
            return;
        }
        if (!pauseBetweenSteps()) {
            return;
        }

        // 找出背书后拆出的子票与留存子票
        List<BillRecord> subBills = businessMapper.findBillDetailsByPackageNo(bill.getPackageNo());
        BillRecord endorsedChild = findHeldCirculatingBill(subBills, parties.endorsee);
        BillRecord remainderBill = findHeldCirculatingBill(subBills, parties.payee);
        BillRecord discountTarget = endorsedChild != null ? endorsedChild : businessMapper.findBillById(bill.getId());
        BusinessInitiationAccount discountHolder = endorsedChild != null ? parties.endorsee : parties.payee;

        // 5. 买断式贴现 NES.007（BC08）
        updateStep(5, "买断式贴现融资（NES.007 → 机构持票）");
        if (!advanceDiscount(discountHolder, discountTarget.getId(), parties.discountBank, settlementMode)) {
            return;
        }
        if (!pauseBetweenSteps()) {
            return;
        }

        // 6. 转贴现对话报价 CES.001 → 成交 CES.003
        BillRecord discountedBill = businessMapper.findBillById(discountTarget.getId());
        if (discountedBill != null && parties.tradeCounterpartyBranch != null) {
            updateStep(6, "转贴现对话报价成交（CES.001 → CES.003）");
            executeDialogueTrade("BT01", discountedBill, parties.tradeCounterpartyBranch, settlementMode);
            if (!pauseBetweenSteps()) {
                return;
            }

            // 7. 质押式回购对话报价 CES.004 → CES.006（或对留存子票发起质押 NES.009）
            BillRecord afterTransfer = businessMapper.findBillById(discountedBill.getId());
            if (afterTransfer != null
                && "可流通".equals(afterTransfer.getCirculationFlag())
                && parties.discountBank != null
                && !parties.discountBank.getParticipantCode().equals(afterTransfer.getCurrentHolderParticipantCode())) {
                updateStep(7, "质押式回购成交（CES.004 → CES.006）");
                executeDialogueTrade("BT02", afterTransfer, parties.discountBank.getParticipantCode(), settlementMode);
            } else if (remainderBill != null) {
                updateStep(7, "留存子票发起质押（NES.009 → 已质押）");
                advanceSingleBillBusiness("PLEDGE", parties.payee, remainderBill.getId(), parties.endorsee, null, null, null);
            }
        }
    }

    private void runTradingShowcase(InternalPartyPool parties) {
        String settlementMode = preferredSettlementMode();
        BigDecimal faceAmount = new BigDecimal("2000000.00");
        LocalDate dueDate = businessDateService.currentDate().plusDays(150);

        updateStep(1, "三合一签发 200 万可拆分银票（NES.001→003）");
        BillRecord bill = issueBill(parties.drawer, parties.acceptor, parties.payee, faceAmount, dueDate, true);
        if (bill == null) {
            return;
        }
        if (!advanceSingleBillBusiness("ACCEPTANCE", parties.drawer, bill.getId(), null, null, null, null)) {
            return;
        }
        if (!advanceSingleBillBusiness("COLLECTION", parties.drawer, bill.getId(), null, null, null, null)) {
            return;
        }
        if (!pauseBetweenSteps()) {
            return;
        }

        updateStep(2, "首次拆包背书 50%（NES.006）");
        BigDecimal half = new BigDecimal("1000000.00");
        if (!advanceSingleBillBusiness("ENDORSEMENT", parties.payee, bill.getId(), parties.endorsee, half, null, null)) {
            return;
        }
        if (!pauseBetweenSteps()) {
            return;
        }

        List<BillRecord> subBills = businessMapper.findBillDetailsByPackageNo(bill.getPackageNo());
        BillRecord childA = findHeldCirculatingBill(subBills, parties.endorsee);
        BillRecord childB = findHeldCirculatingBill(subBills, parties.payee);

        if (childA != null) {
            updateStep(3, "子票 A 买断式贴现（NES.007 BC08）");
            if (!advanceDiscount(parties.endorsee, childA.getId(), parties.discountBank, settlementMode)) {
                return;
            }
            if (!pauseBetweenSteps()) {
                return;
            }
            BillRecord discounted = businessMapper.findBillById(childA.getId());
            if (discounted != null && parties.tradeCounterpartyBranch != null) {
                updateStep(4, "转贴现对话报价撮合成交（CES.001 → CES.003）");
                executeDialogueTrade("BT01", discounted, parties.tradeCounterpartyBranch, settlementMode);
                if (!pauseBetweenSteps()) {
                    return;
                }
                BillRecord afterBt01 = businessMapper.findBillById(discounted.getId());
                if (afterBt01 != null && "可流通".equals(afterBt01.getCirculationFlag())) {
                    updateStep(5, "质押式回购成交入库（CES.004 → CES.006）");
                    executeDialogueTrade("BT02", afterBt01, parties.discountBank.getParticipantCode(), settlementMode);
                    if (!pauseBetweenSteps()) {
                        return;
                    }
                }
            }
        }

        if (childB != null) {
            updateStep(6, "子票 B 发起质押（NES.009）");
            if (advanceSingleBillBusiness("PLEDGE", parties.payee, childB.getId(), parties.endorsee, null, null, null)) {
                if (!pauseBetweenSteps()) {
                    return;
                }
                updateStep(7, "子票 B 质押解除归还（NES.010）");
                advanceSingleBillBusiness("PLEDGE_RELEASE", parties.endorsee, childB.getId(), null, null, null, null);
            }
        }
    }

    private void runComplianceShield(InternalPartyPool parties) {
        LocalDate dueDate = businessDateService.currentDate().plusDays(120);

        updateStep(1, "合规基线：三合一签发银票（绿灯通过）");
        BillRecord bill = issueBill(parties.drawer, parties.acceptor, parties.payee, new BigDecimal("500000.00"), dueDate, true);
        if (bill != null) {
            advanceSingleBillBusiness("ACCEPTANCE", parties.drawer, bill.getId(), null, null, null, null);
            advanceSingleBillBusiness("COLLECTION", parties.drawer, bill.getId(), null, null, null, null);
        }
        if (!pauseBetweenSteps()) {
            return;
        }

        updateStep(2, "异常演练①：发送带非法 UTF-8 BOM 的上行 XML（预期拦截 XML_BOM_INVALID）");
        sendBomViolation(parties.drawer.getChannelCode(), parties.drawer.getParticipantCode());
        if (!pauseBetweenSteps()) {
            return;
        }

        updateStep(3, "异常演练②：发送 191 字节报头长度篡改报文（预期拦截 BODY_LENGTH_MISMATCH）");
        sendLengthMismatchViolation(parties.drawer.getChannelCode(), parties.drawer.getParticipantCode());
        if (!pauseBetweenSteps()) {
            return;
        }

        updateStep(4, "异常演练③：同法人银票自出票（预期业务合规拦截）");
        try {
            BusinessInitiationRequest sameEntity = new BusinessInitiationRequest();
            sameEntity.setBusinessCode("ISSUE");
            sameEntity.setInitiatorChannelCode(parties.drawer.getChannelCode());
            sameEntity.setInitiatorParticipantCode(parties.drawer.getParticipantCode());
            sameEntity.setReceiverChannelCode(parties.acceptor.getChannelCode());
            sameEntity.setReceiverParticipantCode(parties.acceptor.getParticipantCode());
            sameEntity.setPayeeChannelCode(parties.drawer.getChannelCode());
            sameEntity.setPayeeParticipantCode(parties.drawer.getParticipantCode());
            sameEntity.setAmount(new BigDecimal("100000.00"));
            sameEntity.setDueDate(dueDate.toString());
            sameEntity.setSplitFlag("0");
            sameEntity.setTransferabilityMark("EM00");
            businessInitiationService.initiate(sameEntity);
        } catch (RuntimeException expected) {
            appendLog("WARN", "合规规则拦截同法人出票：" + expected.getMessage());
        }
        if (!pauseBetweenSteps()) {
            return;
        }

        if (bill != null) {
            updateStep(5, "风控演练：承兑人发起司法冻结（CIM.023 → RS03）");
            BusinessInitiationRequest freeze = new BusinessInitiationRequest();
            freeze.setBusinessCode("BILL_FREEZE");
            freeze.setInitiatorChannelCode(parties.acceptor.getChannelCode());
            freeze.setInitiatorParticipantCode(parties.acceptor.getParticipantCode());
            freeze.setBillId(bill.getId());
            freeze.setFreezeAction("ST01");
            freeze.setNote("指挥大屏风控演练司法冻结");
            try {
                businessInitiationService.initiate(freeze);
                appendLog("INFO", "司法冻结生效：" + bill.getPackageNo());
            } catch (RuntimeException exception) {
                appendLog("WARN", "冻结步骤跳过：" + exception.getMessage());
            }
            if (!pauseBetweenSteps()) {
                return;
            }

            updateStep(6, "异常演练④：尝试对司法冻结票强行背书（预期风控阻断）");
            try {
                BusinessInitiationRequest frozenEndorse = new BusinessInitiationRequest();
                frozenEndorse.setBusinessCode("ENDORSEMENT");
                frozenEndorse.setInitiatorChannelCode(parties.payee.getChannelCode());
                frozenEndorse.setInitiatorParticipantCode(parties.payee.getParticipantCode());
                frozenEndorse.setBillId(bill.getId());
                frozenEndorse.setReceiverChannelCode(parties.endorsee.getChannelCode());
                frozenEndorse.setReceiverParticipantCode(parties.endorsee.getParticipantCode());
                businessInitiationService.initiate(frozenEndorse);
            } catch (RuntimeException expected) {
                appendLog("WARN", "风控护盾阻断冻结票流通：" + expected.getMessage());
            }
        }
    }

    private BillRecord issueBill(
        BusinessInitiationAccount drawer,
        BusinessInitiationAccount acceptor,
        BusinessInitiationAccount payee,
        BigDecimal amount,
        LocalDate dueDate,
        boolean allowSplit
    ) {
        BusinessInitiationRequest request = new BusinessInitiationRequest();
        request.setBusinessCode("ISSUE");
        request.setInitiatorChannelCode(drawer.getChannelCode());
        request.setInitiatorParticipantCode(drawer.getParticipantCode());
        request.setReceiverChannelCode(acceptor.getChannelCode());
        request.setReceiverParticipantCode(acceptor.getParticipantCode());
        request.setPayeeChannelCode(payee.getChannelCode());
        request.setPayeeParticipantCode(payee.getParticipantCode());
        request.setAmount(amount);
        request.setDueDate(dueDate.toString());
        request.setSplitFlag(allowSplit ? "1" : "0");
        request.setTransferabilityMark("EM00");
        InboundResult result = businessInitiationService.initiate(request);
        if (!"COMPLETED".equals(result.getStatus())) {
            appendLog("ERROR", "出票登记未完成：" + result.getStatus() + " " + result.getResultMessage());
            return null;
        }
        MessageRecord msg = messageMapper.findById(result.getMessageInstanceId());
        String pkg = msg == null ? null : msg.getBusinessPackageNo();
        if (pkg == null) {
            return null;
        }
        latestPackageNo = pkg;
        appendLog("SUCCESS", "签发成功：" + pkg + "（" + amount.toPlainString() + " 元）");
        broadcastState();
        return businessMapper.findBillByPackageNo(pkg);
    }

    private boolean advanceSingleBillBusiness(
        String businessCode,
        BusinessInitiationAccount initiator,
        Long billId,
        BusinessInitiationAccount receiver,
        BigDecimal amount,
        BigDecimal discountRate,
        String settlementMode
    ) {
        BusinessInitiationRequest request = new BusinessInitiationRequest();
        request.setBusinessCode(businessCode);
        request.setInitiatorChannelCode(initiator.getChannelCode());
        request.setInitiatorParticipantCode(initiator.getParticipantCode());
        request.setBillId(billId);
        if (receiver != null) {
            request.setReceiverChannelCode(receiver.getChannelCode());
            request.setReceiverParticipantCode(receiver.getParticipantCode());
        }
        request.setAmount(amount);
        request.setDiscountRate(discountRate);
        request.setSettlementMode(settlementMode);
        InboundResult result = businessInitiationService.initiate(request);
        approveOpenTaskIfPresent(result.getMessageInstanceId());
        if ("REJECTED".equals(result.getStatus()) || "FAILED".equals(result.getStatus())) {
            appendLog("WARN", businessCode + " 未通过：" + result.getResultMessage());
            return false;
        }
        appendLog("SUCCESS", businessCode + " 已推进（" + result.getMessageCode() + "）");
        return true;
    }

    private boolean advanceDiscount(
        BusinessInitiationAccount holder,
        Long billId,
        BusinessInitiationAccount discountBank,
        String settlementMode
    ) {
        BusinessInitiationRequest request = new BusinessInitiationRequest();
        request.setBusinessCode("DISCOUNT");
        request.setInitiatorChannelCode(holder.getChannelCode());
        request.setInitiatorParticipantCode(holder.getParticipantCode());
        request.setBillId(billId);
        request.setReceiverChannelCode(discountBank.getChannelCode());
        request.setReceiverParticipantCode(discountBank.getParticipantCode());
        request.setDiscountRate(new BigDecimal("2.35"));
        request.setBusinessCategory("BC08");
        request.setSettlementMode(settlementMode);
        InboundResult result = businessInitiationService.initiate(request);
        approveOpenTaskIfPresent(result.getMessageInstanceId());
        if ("REJECTED".equals(result.getStatus()) || "FAILED".equals(result.getStatus())) {
            appendLog("WARN", "贴现未通过：" + result.getResultMessage());
            return false;
        }
        appendLog("SUCCESS", "贴现完成（" + settlementMode + "）");
        return true;
    }

    private void executeDialogueTrade(
        String businessType,
        BillRecord bill,
        String counterpartyBranch,
        String settlementMode
    ) {
        try {
            InboundResult result = tradeUiInitiationService.initiateDialogueQuote(
                businessType,
                bill.getId(),
                bill.getPackageNo(),
                counterpartyBranch,
                null,
                7,
                new BigDecimal("0.021500"),
                null,
                settlementMode,
                "CS00",
                "0",
                null,
                null
            );
            approveOpenTaskIfPresent(result.getMessageInstanceId());
            appendLog("SUCCESS", businessType + " 交易已执行（" + result.getMessageCode() + "）");
        } catch (RuntimeException exception) {
            appendLog("WARN", businessType + " 交易跳过：" + exception.getMessage());
        }
    }

    private void approveOpenTaskIfPresent(Long messageInstanceId) {
        if (messageInstanceId == null) {
            return;
        }
        MessageRecord message = messageMapper.findById(messageInstanceId);
        if (message == null || message.getBusinessCaseId() == null) {
            return;
        }
        ApprovalTaskRecord task = simulationMapper.findApprovalTaskByBusinessCase(message.getBusinessCaseId());
        if (task != null && ("PENDING".equals(task.getActionStatus())
            || "SCHEDULED".equals(task.getActionStatus())
            || "WAITING_RESPONSE".equals(task.getActionStatus()))) {
            try {
                manualApprovalService.decide(task.getId(), true, "[指挥大屏演练自动应答]");
            } catch (RuntimeException exception) {
                LOGGER.debug("Auto-approve skipped for task {}: {}", task.getId(), exception.getMessage());
            }
        }
    }

    private void sendBomViolation(String channelCode, String participantCode) {
        String xmlWithBom = "\uFEFF<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody/></Document>";
        byte[] body = xmlWithBom.getBytes(StandardCharsets.UTF_8);
        String msgId = messageIdService.nextChannelMessageId(channelCode, "000000000");
        TransportHeader header = headerFactory.outgoing(
            "NES.001.001",
            msgId,
            channelCode,
            properties.getExchangeChannelCode(),
            channelCode,
            properties.getExchangeChannelCode(),
            "U"
        );
        byte[] payload = headerCodec.assemble(header, body);
        try {
            inboundMessageService.handle(payload);
        } catch (RuntimeException expected) {
            appendLog("WARN", "护盾成功拦截 BOM 异常：" + expected.getMessage());
        }
    }

    private void sendLengthMismatchViolation(String channelCode, String participantCode) {
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody><MsgId><Id>"
            + messageIdService.nextChannelMessageId(channelCode, "000000000")
            + "</Id></MsgId></MainBody></Document>";
        byte[] body = xml.getBytes(StandardCharsets.UTF_8);
        String msgId = messageIdService.nextChannelMessageId(channelCode, "000000000");
        TransportHeader header = headerFactory.outgoing(
            "NES.001.001",
            msgId,
            channelCode,
            properties.getExchangeChannelCode(),
            channelCode,
            properties.getExchangeChannelCode(),
            "U"
        );
        byte[] validPayload = headerCodec.assemble(header, body);
        byte[] tampered = Arrays.copyOf(validPayload, validPayload.length + 7);
        tampered[tampered.length - 1] = 'X';
        try {
            inboundMessageService.handle(tampered);
        } catch (RuntimeException expected) {
            appendLog("WARN", "护盾成功拦截报头长度篡改：" + expected.getMessage());
        }
    }

    @SuppressWarnings("unchecked")
    private void ensureInternalChannelsOnboarded(InternalPartyPool parties) {
        if (!validationPolicy.isRequireCertificateBinding()
            && !validationPolicy.isRequireLogin()
            && !validationPolicy.isRequirePkmRegistration()) {
            return;
        }
        Map<String, Object> readiness = channelSessionAdminService.readiness();
        Map<String, Map<String, Object>> byChannel =
            (Map<String, Map<String, Object>>) readiness.getOrDefault("channels", Collections.emptyMap());

        for (String channelCode : parties.allChannels) {
            if (stopRequested.get()) {
                return;
            }
            Map<String, Object> state = byChannel.get(channelCode);
            boolean certBound = state != null && Boolean.TRUE.equals(state.get("certBound"));
            boolean loggedIn = state != null && "LOGGED_IN".equals(state.get("sessionStatus"));
            boolean pkmRegistered = state != null && Boolean.TRUE.equals(state.get("pkmRegistered"));

            if (validationPolicy.isRequireCertificateBinding() && !certBound) {
                PublicControlCertificateRequest certReq = new PublicControlCertificateRequest();
                certReq.setChannelCode(channelCode);
                certReq.setChangeType("CC00");
                ccm013CertificateAdminService.announce(certReq);
                appendLog("INFO", "内部渠道 " + channelCode + " 已完成 CCM.013 证书绑定");
            }
            if (validationPolicy.isRequireLogin() && !loggedIn) {
                ChannelSessionActionRequest loginReq = new ChannelSessionActionRequest();
                loginReq.setChannelCode(channelCode);
                channelSessionAdminService.login(loginReq);
                appendLog("INFO", "内部渠道 " + channelCode + " 已完成 CCM.005 协议登录");
            }
            if (validationPolicy.isRequirePkmRegistration() && !pkmRegistered) {
                PkmChannelRequest pkmReq = new PkmChannelRequest();
                pkmReq.setChannelCode(channelCode);
                pkmChannelAdminService.registerOneStep(pkmReq);
                appendLog("INFO", "内部渠道 " + channelCode + " 已完成 PKM.001/003 公钥登记");
            }
        }
    }

    private InternalPartyPool resolveInternalParties() {
        List<BusinessInitiationAccount> all = businessInitiationService.accounts();
        List<BusinessInitiationAccount> internalEnterprises = new ArrayList<BusinessInitiationAccount>();
        List<BusinessInitiationAccount> internalBanks = new ArrayList<BusinessInitiationAccount>();
        for (BusinessInitiationAccount acct : all) {
            if (!acct.isInternal()) {
                continue;
            }
            if (acct.isEnterprise()) {
                internalEnterprises.add(acct);
            } else if (acct.isDiscountInvestor()) {
                internalBanks.add(acct);
            }
        }
        if (internalEnterprises.size() < 2 || internalBanks.isEmpty()) {
            throw new BusinessValidationException(
                "AUTOPILOT_INTERNAL_SUBJECTS_INSUFFICIENT",
                "内部虚拟渠道主体不足（至少需要 2 家不同统一社会信用代码的内部企业和 1 家内部金融机构）"
            );
        }

        BusinessInitiationAccount drawer = internalEnterprises.get(0);
        BusinessInitiationAccount payee = null;
        BusinessInitiationAccount endorsee = null;
        for (int i = 1; i < internalEnterprises.size(); i++) {
            BusinessInitiationAccount candidate = internalEnterprises.get(i);
            if (payee == null && !sameSocialCode(drawer, candidate)) {
                payee = candidate;
            } else if (endorsee == null
                && !sameSocialCode(drawer, candidate)
                && (payee == null || !sameSocialCode(payee, candidate))) {
                endorsee = candidate;
            }
        }
        if (payee == null) {
            throw new BusinessValidationException(
                "AUTOPILOT_DISTINCT_ENTERPRISE_REQUIRED",
                "缺少不同法人的内部虚拟企业用于出票与收款"
            );
        }
        if (endorsee == null) {
            endorsee = drawer;
        }

        BusinessInitiationAccount acceptor = internalBanks.get(0);
        BusinessInitiationAccount discountBank = internalBanks.size() > 1 ? internalBanks.get(1) : acceptor;
        String tradeCounterpartyBranch = null;
        for (BusinessInitiationAccount bank : internalBanks) {
            if (!bank.getParticipantCode().equals(discountBank.getParticipantCode())) {
                tradeCounterpartyBranch = bank.getParticipantCode();
                break;
            }
        }
        Set<String> allChannels = new LinkedHashSet<String>();
        allChannels.add(drawer.getChannelCode());
        allChannels.add(payee.getChannelCode());
        allChannels.add(endorsee.getChannelCode());
        allChannels.add(acceptor.getChannelCode());
        allChannels.add(discountBank.getChannelCode());
        for (BusinessInitiationAccount bank : internalBanks) {
            if (bank.getParticipantCode().equals(tradeCounterpartyBranch)) {
                allChannels.add(bank.getChannelCode());
            }
        }
        return new InternalPartyPool(
            drawer,
            payee,
            endorsee,
            acceptor,
            discountBank,
            tradeCounterpartyBranch,
            allChannels
        );
    }

    private BillRecord findHeldCirculatingBill(List<BillRecord> bills, BusinessInitiationAccount holder) {
        if (bills == null || holder == null) {
            return null;
        }
        for (BillRecord bill : bills) {
            if ("可流通".equals(bill.getCirculationFlag())
                && holder.getChannelCode().equals(bill.getCurrentHolderChannelCode())
                && (holder.getParticipantCode().equals(bill.getCurrentHolderParticipantIdentifier())
                    || holder.getParticipantCode().equals(bill.getCurrentHolderParticipantCode()))) {
                return bill;
            }
        }
        return null;
    }

    private boolean sameSocialCode(BusinessInitiationAccount left, BusinessInitiationAccount right) {
        if (left == null || right == null) {
            return false;
        }
        if (left.getSocialCode() != null && right.getSocialCode() != null) {
            return left.getSocialCode().equalsIgnoreCase(right.getSocialCode());
        }
        return left.getChannelCode().equals(right.getChannelCode())
            && left.getParticipantCode().equals(right.getParticipantCode());
    }

    private String preferredSettlementMode() {
        DayOfWeek day = businessDateService.currentDate().getDayOfWeek();
        return (day == DayOfWeek.SATURDAY || day == DayOfWeek.SUNDAY) ? "ST02" : "ST01";
    }

    private void updateStep(int stepNumber, String label) {
        this.completedSteps = stepNumber;
        this.currentStepLabel = label;
        broadcastState();
    }

    private boolean pauseBetweenSteps() {
        long remaining = activeIntervalMs;
        while (remaining > 0 || paused.get()) {
            if (stopRequested.get()) {
                return false;
            }
            long slice = paused.get() ? 250L : Math.min(remaining, 250L);
            try {
                Thread.sleep(slice);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                return false;
            }
            if (!paused.get()) {
                remaining -= slice;
            }
        }
        return !stopRequested.get();
    }

    private void appendLog(String level, String message) {
        Map<String, Object> entry = new LinkedHashMap<String, Object>();
        entry.put("time", LocalDateTime.now(clock).toString());
        entry.put("level", level);
        entry.put("message", message);
        stepLogs.addFirst(entry);
        while (stepLogs.size() > MAX_LOG_ENTRIES) {
            stepLogs.pollLast();
        }
    }

    private void broadcastState() {
        eventBus.publishAutopilotState(status());
    }

    private static String normalizeScenario(String code) {
        if ("TRADING_SHOWCASE".equalsIgnoreCase(code)) {
            return "TRADING_SHOWCASE";
        }
        if ("COMPLIANCE_SHIELD".equalsIgnoreCase(code)) {
            return "COMPLIANCE_SHIELD";
        }
        return "FULL_LIFECYCLE";
    }

    private static String scenarioNameOf(String code) {
        if ("TRADING_SHOWCASE".equals(code)) {
            return "票据交易与流转专场";
        }
        if ("COMPLIANCE_SHIELD".equals(code)) {
            return "合规校验与风控拦截演练";
        }
        return "新一代票据全生命周期全景";
    }

    private static int scenarioStepsOf(String code) {
        if ("COMPLIANCE_SHIELD".equals(code)) {
            return 6;
        }
        return 7;
    }

    private static Map<String, Object> scenarioMeta(
        String code,
        String name,
        String description,
        int stepCount
    ) {
        Map<String, Object> item = new LinkedHashMap<String, Object>();
        item.put("code", code);
        item.put("name", name);
        item.put("description", description);
        item.put("stepCount", stepCount);
        return item;
    }

    private static final class InternalPartyPool {
        private final BusinessInitiationAccount drawer;
        private final BusinessInitiationAccount payee;
        private final BusinessInitiationAccount endorsee;
        private final BusinessInitiationAccount acceptor;
        private final BusinessInitiationAccount discountBank;
        private final String tradeCounterpartyBranch;
        private final Set<String> allChannels;

        private InternalPartyPool(
            BusinessInitiationAccount drawer,
            BusinessInitiationAccount payee,
            BusinessInitiationAccount endorsee,
            BusinessInitiationAccount acceptor,
            BusinessInitiationAccount discountBank,
            String tradeCounterpartyBranch,
            Set<String> allChannels
        ) {
            this.drawer = drawer;
            this.payee = payee;
            this.endorsee = endorsee;
            this.acceptor = acceptor;
            this.discountBank = discountBank;
            this.tradeCounterpartyBranch = tradeCounterpartyBranch;
            this.allChannels = Collections.unmodifiableSet(allChannels);
        }
    }
}
