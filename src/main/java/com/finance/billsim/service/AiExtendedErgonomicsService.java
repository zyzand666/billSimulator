package com.finance.billsim.service;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BranchParticipantRecord;
import com.finance.billsim.domain.BusinessChannelRecord;
import com.finance.billsim.domain.ClearingRequestRecord;
import com.finance.billsim.domain.ProtocolFailureRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import com.finance.billsim.persistence.mapper.PaymentMapper;
import com.finance.billsim.persistence.mapper.SimulationMapper;
import com.finance.billsim.web.ChaosRuleCreateRequest;
import com.finance.billsim.web.OnboardingController;
import com.finance.billsim.web.PublicControlController;
import com.finance.billsim.web.ScenarioFactoryRequest;
import com.finance.billsim.web.SingleBillTimeWarpRequest;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * 面向 AI / MCP 全量扩展写工具的智能防呆、默认值推导与自愈式错误引导服务。
 *
 * <p>覆盖 {@code cpes_manage_business_subjects}、{@code cpes_create_scenario_bill}、
 * {@code cpes_send_ccm_collab_message}、{@code cpes_chaos_inject_rule}、{@code cpes_time_warp_bill}、
 * {@code cpes_send_raw_inbound}、{@code cpes_channel_security_onboarding} 以及全部基于主键 ID 的
 * 审批/清算/下行/异常补收/造票续跑/工作站分流工具。
 */
@Service
public class AiExtendedErgonomicsService {
    private static final int MAX_HINT_ITEMS = 6;
    private static final AtomicInteger CCM_DOC_SEQ = new AtomicInteger(1);
    public static final String QUERY_BILLS_AI_TIP =
        "发起贴现/背书/质押/提示付款等单步业务时，可直接只传 billId 给 cpes_initiate_business 自动反推发起账号；"
            + "如需手填，企业持票账号取 currentHolderParticipantIdentifier（切勿填 9 位托管行号 currentHolderParticipantCode），"
            + "贴现贴入人须为银行/财务公司 9 位机构代码（未指定对手方可传 autoSelectReceiver=true）。";

    private final BusinessMapper businessMapper;
    private final BusinessSubjectMapper businessSubjectMapper;
    private final BusinessDateProvider businessDateProvider;
    private final OnboardingController onboardingController;
    private final PublicControlController publicControlController;
    private final ManualApprovalService manualApprovalService;
    private final PaymentMapper paymentMapper;
    private final DownlinkManagementService downlinkManagementService;
    private final ScenarioFactoryService scenarioFactoryService;
    private final SingleBillTimeWarpService timeWarpService;
    private final DownlinkSmartRoutingService smartRoutingService;
    private final SimulationMapper simulationMapper;
    private final ChaosEngineService chaosEngineService;
    private final LoadTestEngineService loadTestEngineService;

    /**
     * 构造扩展写工具智能防呆与自愈提示服务。
     */
    @Autowired
    public AiExtendedErgonomicsService(
        BusinessMapper businessMapper,
        BusinessSubjectMapper businessSubjectMapper,
        BusinessDateProvider businessDateProvider,
        OnboardingController onboardingController,
        PublicControlController publicControlController,
        ManualApprovalService manualApprovalService,
        PaymentMapper paymentMapper,
        DownlinkManagementService downlinkManagementService,
        ScenarioFactoryService scenarioFactoryService,
        SingleBillTimeWarpService timeWarpService,
        DownlinkSmartRoutingService smartRoutingService,
        SimulationMapper simulationMapper,
        ChaosEngineService chaosEngineService,
        LoadTestEngineService loadTestEngineService
    ) {
        this.businessMapper = businessMapper;
        this.businessSubjectMapper = businessSubjectMapper;
        this.businessDateProvider = businessDateProvider;
        this.onboardingController = onboardingController;
        this.publicControlController = publicControlController;
        this.manualApprovalService = manualApprovalService;
        this.paymentMapper = paymentMapper;
        this.downlinkManagementService = downlinkManagementService;
        this.scenarioFactoryService = scenarioFactoryService;
        this.timeWarpService = timeWarpService;
        this.smartRoutingService = smartRoutingService;
        this.simulationMapper = simulationMapper;
        this.chaosEngineService = chaosEngineService;
        this.loadTestEngineService = loadTestEngineService;
    }

    // ==================== 1. 业务主体报备（MEM.006/007 & MEM.001–005） ====================

    /**
     * 对 {@code cpes_manage_business_subjects} 的 {@code payload} 做安全默认值推导与别名归一。
     */
    public Map<String, Object> enrichBusinessSubjectPayload(String action, Map<String, Object> rawPayload) {
        Map<String, Object> payload = new LinkedHashMap<String, Object>();
        if (rawPayload != null) {
            payload.putAll(rawPayload);
        }
        if ("SUBMIT_MEM006".equals(action)) {
            String ch = trimToEmpty(strVal(payload.get("channelCode")));
            String part = trimToEmpty(strVal(payload.get("participantCode")));
            if (ch.isEmpty() && !part.isEmpty()) {
                String derivedCh = resolveChannelByBranchCode(part);
                if (!derivedCh.isEmpty()) {
                    payload.put("channelCode", derivedCh);
                }
            } else if (!ch.isEmpty() && part.isEmpty()) {
                String derivedPart = resolveActiveBranchForChannel(ch);
                if (!derivedPart.isEmpty()) {
                    payload.put("participantCode", derivedPart);
                }
            }
        } else if ("SUBMIT_MEM007".equals(action)) {
            if (isBlank(strVal(payload.get("channelCode"))) && !isBlank(strVal(payload.get("targetChannelCode")))) {
                payload.put("channelCode", strVal(payload.get("targetChannelCode")).trim());
            }
            if (isBlank(strVal(payload.get("changeCategory")))) {
                String alias = trimToEmpty(strVal(payload.get("changeType")));
                payload.put("changeCategory", alias.isEmpty() ? "CC00" : alias.toUpperCase(Locale.ROOT));
            }
            if (isBlank(strVal(payload.get("applyDate")))) {
                payload.put("applyDate", businessDateProvider.currentDate().toString());
            }
        } else if ("SEND_NOTIFICATION".equals(action)) {
            String msgCode = normalizeMemMessageCode(strVal(payload.get("messageCode")));
            if (!msgCode.isEmpty()) {
                payload.put("messageCode", msgCode);
            }
            if (isBlank(strVal(payload.get("channelCode"))) && !isBlank(strVal(payload.get("targetChannelCode")))) {
                payload.put("channelCode", strVal(payload.get("targetChannelCode")).trim());
            }
            if (isBlank(strVal(payload.get("changeType")))) {
                payload.put("changeType", "CC00");
            }
        }
        return payload;
    }

    /**
     * 构建 {@code cpes_manage_business_subjects} 全部写动作的字段说明与开箱即用样例。
     */
    public Map<String, Object> buildBusinessSubjectActionGuides() {
        String sampleCh = pickSampleChannelCode();
        String sampleBranch = resolveActiveBranchForChannel(sampleCh);
        String today = businessDateProvider.currentDate().toString();

        Map<String, Object> guides = new LinkedHashMap<String, Object>();

        Map<String, Object> mem006 = new LinkedHashMap<String, Object>();
        mem006.put("description", "上送 MEM.006.001 机构参与者信息维护申请");
        Map<String, String> mem006Fields = new LinkedHashMap<String, String>();
        mem006Fields.put("channelCode", "6 位业务办理渠道代码（填 participantCode 时可省略自动反推）");
        mem006Fields.put("participantCode", "9 位机构参与者代码（填 channelCode 时可省略自动取该渠道活跃直连机构）");
        mem006Fields.put("legalRepresentative", "法定代表人（可选）");
        mem006Fields.put("address", "机构地址（可选）");
        mem006Fields.put("contactName", "联系人（可选）");
        mem006Fields.put("contactPhone", "联系电话（可选）");
        mem006Fields.put("email", "联系邮箱（可选）");
        mem006Fields.put("note", "备注（可选）");
        mem006.put("payloadFields", mem006Fields);
        Map<String, Object> mem006Example = new LinkedHashMap<String, Object>();
        mem006Example.put("action", "SUBMIT_MEM006");
        Map<String, Object> mem006Payload = new LinkedHashMap<String, Object>();
        mem006Payload.put("channelCode", sampleCh);
        if (!sampleBranch.isEmpty()) {
            mem006Payload.put("participantCode", sampleBranch);
        }
        mem006Payload.put("contactName", "联调联系人");
        mem006Payload.put("contactPhone", "010-88886666");
        mem006Example.put("payload", mem006Payload);
        mem006.put("readyToCallExample", mem006Example);
        guides.put("SUBMIT_MEM006", mem006);

        Map<String, Object> mem007 = new LinkedHashMap<String, Object>();
        mem007.put("description", "上送 MEM.007.001 企业参与者开户(CC00)/维护(CC01)/注销(CC02)申请");
        Map<String, String> mem007Fields = new LinkedHashMap<String, String>();
        mem007Fields.put("channelCode", "6 位登记申请渠道代码（必填）");
        mem007Fields.put("changeCategory", "CC00(新增开户，默认) / CC01(维护，需配 subChangeCategory+subOperType) / CC02(注销)");
        mem007Fields.put("socCode", "18 位统一社会信用代码（必填）");
        mem007Fields.put("customerName", "企业全称（CC00 必填）");
        mem007Fields.put("applyDate", "申请日期 yyyy-MM-dd（留空默认当前营业日 " + today + "）");
        mem007Fields.put("corpScale", "企业规模（可选，如 CS02 中型）");
        mem007Fields.put("industryCode", "行业分类（可选，如 C39）");
        mem007Fields.put("legalRepName", "法定代表人姓名（可选）");
        mem007Fields.put("accounts", "可选结算账户数组 [{acctOperTp:\"OT01\",acctName,acctNo,acctSvcr,acctType:\"AT01\"}]");
        mem007.put("payloadFields", mem007Fields);
        Map<String, Object> mem007Example = new LinkedHashMap<String, Object>();
        mem007Example.put("action", "SUBMIT_MEM007");
        Map<String, Object> mem007Payload = new LinkedHashMap<String, Object>();
        mem007Payload.put("channelCode", sampleCh);
        mem007Payload.put("changeCategory", "CC00");
        mem007Payload.put("socCode", "91110000MA0199998X");
        mem007Payload.put("customerName", "示例联调企业有限公司");
        mem007Payload.put("applyDate", today);
        mem007Example.put("payload", mem007Payload);
        mem007.put("readyToCallExample", mem007Example);
        guides.put("SUBMIT_MEM007", mem007);

        Map<String, Object> notify = new LinkedHashMap<String, Object>();
        notify.put("description", "发送 MEM.001–MEM.005 场务主数据通知");
        Map<String, String> notifyFields = new LinkedHashMap<String, String>();
        notifyFields.put("messageCode", "MEM.001.002(渠道) / MEM.002.002(公开机构) / MEM.003.002(交易员) / MEM.004.002(承接关系) / MEM.005.002(全量机构)");
        notifyFields.put("changeType", "CC00(新增，默认) / CC01(变更) / CC02(注销)");
        notifyFields.put("channelCode", "所属 6 位渠道号");
        notifyFields.put("participantCode", "MEM.002/003/005 对应的 9 位机构代码");
        notifyFields.put("fullNameZh", "MEM.002/005 机构中文全称");
        notifyFields.put("userId", "MEM.003 交易员 ID");
        notifyFields.put("originalParticipantCode", "MEM.004 原机构代码");
        notifyFields.put("currentParticipantCode", "MEM.004 新承接机构代码");
        notify.put("payloadFields", notifyFields);
        guides.put("SEND_NOTIFICATION", notify);

        return guides;
    }

    // ==================== 2. 场景造票智能默认值 ====================

    /**
     * 对 {@code cpes_create_scenario_bill} 请求做安全智能补全：
     * <ul>
     *   <li>传了 {@code targetChannelCode} 且省略 {@code externalPolicy} 时，自动默认 {@code INTERNAL_BUILD_HANDOFF}；</li>
     *   <li>传了 {@code splitAmounts} 且省略 {@code amount} 时，自动按拆分金额总和计算票面金额。</li>
     * </ul>
     */
    public void applyScenarioSmartDefaults(ScenarioFactoryRequest req) {
        if (req == null) {
            return;
        }
        if (!isBlank(req.getTargetChannelCode()) && isBlank(req.getExternalPolicy())) {
            req.setExternalPolicy("INTERNAL_BUILD_HANDOFF");
        }
        if (req.getAmount() == null && req.getSplitAmounts() != null && !req.getSplitAmounts().isEmpty()) {
            BigDecimal sum = BigDecimal.ZERO;
            for (BigDecimal item : req.getSplitAmounts()) {
                if (item != null) {
                    sum = sum.add(item);
                }
            }
            if (sum.signum() > 0) {
                req.setAmount(sum);
            }
        }
    }

    // ==================== 3. CCM 渠道间协同通信智能推导 ====================

    /**
     * 解析渠道下的首个活跃 9 位直连机构参与者代码（供 CCM.008/009/010 与 MEM.006 自动补全）。
     * 票交所渠道 {@code 000000} 固定返回 {@code 000000000}。
     */
    public String resolveActiveBranchForChannel(String channelCode) {
        String ch = trimToEmpty(channelCode);
        if (ch.isEmpty()) {
            return "";
        }
        if ("000000".equals(ch)) {
            return "000000000";
        }
        List<BranchParticipantRecord> branches = businessSubjectMapper.findBranches();
        if (branches == null) {
            return "";
        }
        for (BranchParticipantRecord b : branches) {
            if (b == null || !ch.equals(b.getBusinessChannelCode())) {
                continue;
            }
            if (!isActiveStatus(b.getBranchStatus())) {
                continue;
            }
            if (b.getParticipantCode() != null && b.getParticipantCode().matches("\\d{9}")) {
                return b.getParticipantCode();
            }
        }
        return "";
    }

    /**
     * 按 9 位机构参与者代码反查其所属 6 位业务办理渠道。
     */
    public String resolveChannelByBranchCode(String participantCode) {
        String code = trimToEmpty(participantCode);
        if (code.isEmpty()) {
            return "";
        }
        List<BranchParticipantRecord> branches = businessSubjectMapper.findBranches();
        if (branches == null) {
            return "";
        }
        for (BranchParticipantRecord b : branches) {
            if (b != null && code.equals(b.getParticipantCode()) && !isBlank(b.getBusinessChannelCode())) {
                return b.getBusinessChannelCode().trim();
            }
        }
        return "";
    }

    /**
     * 生成 8 位纯数字查询/查复书号（当 AI 省略 {@code queryId} 时自动补齐，兑现工具描述的“留空自动生成”契约）。
     */
    public String nextEightDigitCcmNumber() {
        long timePart = (System.currentTimeMillis() / 100L) % 100000L;
        int seqPart = Math.abs(CCM_DOC_SEQ.getAndIncrement()) % 1000;
        return String.format("%05d%03d", timePart, seqPart);
    }

    /**
     * 针对 CCM.010 查复，按原下行 CCM.009 主键自动反推查复方渠道与 9 位机构代码。
     */
    public PublicControlDownlinkQueryView lookupDownlinkQuery(Long originalQueryInstanceId) {
        if (originalQueryInstanceId == null) {
            return null;
        }
        try {
            return publicControlController.downlinkQueryDetail(originalQueryInstanceId);
        } catch (Exception ignored) {
            return null;
        }
    }

    // ==================== 4. 混沌规则 billId -> targetPackageNo 与时空机 mode 推断 ====================

    /**
     * 当 {@code cpes_chaos_inject_rule} 传入了 {@code billId} 而未传 {@code targetPackageNo} 时，自动反查 30 位票据包号。
     */
    public void applyChaosSmartDefaults(ChaosRuleCreateRequest req, Long billId) {
        if (req == null) {
            return;
        }
        if (isBlank(req.getTargetPackageNo()) && billId != null) {
            BillRecord bill = businessMapper.findBillById(billId);
            if (bill != null && !isBlank(bill.getPackageNo())) {
                req.setTargetPackageNo(bill.getPackageNo());
            }
        }
    }

    /**
     * 当 {@code cpes_time_warp_bill} 省略 {@code mode} 时，依据传入参数自动推断调期模式。
     */
    public void applyTimeWarpSmartDefaults(SingleBillTimeWarpRequest req) {
        if (req == null || !isBlank(req.getMode())) {
            return;
        }
        if (!isBlank(req.getTargetDueDate()) || !isBlank(req.getTargetIssueDate())) {
            req.setMode("EXACT_DATES");
        } else if (req.getDeltaDays() != null) {
            req.setMode("SHIFT_DAYS");
        } else {
            req.setMode("SET_DUE_OFFSET");
        }
    }

    /**
     * 检测 {@code cpes_send_raw_inbound} 传入纯 XML 却未开启 {@code autoWrapHeader} 导致 4xx 的典型误用。
     */
    public String detectRawInboundWrapTip(
        int httpStatus,
        boolean wrappedHeader,
        String payloadText,
        String rawBase64
    ) {
        if (httpStatus < 400 || wrappedHeader || !isBlank(rawBase64) || isBlank(payloadText)) {
            return null;
        }
        String trimmed = payloadText.trim();
        if (trimmed.startsWith("<?xml") || trimmed.startsWith("<Document")) {
            return "检测到你传入的是纯 XML（未以 191 字节 {H:...} 传输头开头），但未开启 autoWrapHeader。"
                + "如非刻意测试报头异常，请补充 autoWrapHeader=true（并可选传 senderChannelCode 与 messageCode）重试，"
                + "或先调用 cpes_protocol_assistant(mode=\"VALIDATE\") 预检 XML。";
        }
        return null;
    }

    // ==================== 5. 全量扩展写工具统一自愈提示（recoveryHint） ====================

    /**
     * 为除单步业务与交易外的所有受控写工具生成结构化 {@code recoveryHint}。
     */
    public Map<String, Object> buildExtendedErrorRecoveryHint(
        String toolName,
        Map<String, Object> args,
        String errorCode,
        String errorMessage
    ) {
        if ("cpes_manage_business_subjects".equals(toolName)) {
            return buildBusinessSubjectHint(args);
        }
        if ("cpes_create_scenario_bill".equals(toolName)) {
            return buildScenarioCreateHint();
        }
        if ("cpes_resume_scenario_with_proxy".equals(toolName)) {
            return buildWaitingScenarioHint();
        }
        if ("cpes_send_ccm_collab_message".equals(toolName)) {
            return buildCcmCollabHint(args);
        }
        if ("cpes_chaos_inject_rule".equals(toolName)) {
            return buildChaosInjectHint(args);
        }
        if ("cpes_time_warp_bill".equals(toolName)) {
            return buildTimeWarpHint();
        }
        if ("cpes_decide_manual_approval".equals(toolName)) {
            return buildPendingApprovalsHint();
        }
        if ("cpes_complete_pending_clearing".equals(toolName)) {
            return buildQueuedClearingsHint();
        }
        if ("cpes_resend_failed_downlink".equals(toolName) || "cpes_manage_downlink_task".equals(toolName)) {
            return buildDownlinkHint(toolName);
        }
        if ("cpes_reprocess_protocol_failure".equals(toolName)) {
            return buildProtocolFailureHint();
        }
        if ("cpes_channel_security_onboarding".equals(toolName)) {
            return buildOnboardingHint(args);
        }
        if ("cpes_workstation_claim_bill".equals(toolName)
            || "cpes_manage_workstation".equals(toolName)
            || "cpes_manage_smart_routing_rules".equals(toolName)) {
            return buildWorkstationHint();
        }
        if ("cpes_send_raw_inbound".equals(toolName)) {
            return buildRawInboundHint(args);
        }
        if ("cpes_load_test_create_run".equals(toolName)) {
            return buildLoadTestCreateHint();
        }
        if ("cpes_load_test_control".equals(toolName)) {
            return buildLoadTestControlHint();
        }
        if ("cpes_run_playbook".equals(toolName)) {
            return buildPlaybookHint();
        }
        if ("cpes_wait_and_assert".equals(toolName)) {
            return buildWaitAndAssertHint();
        }
        if ("cpes_diagnose_trace".equals(toolName)) {
            return buildDiagnoseTraceHint();
        }
        if (toolName != null && toolName.startsWith("cpes_smart_")) {
            return buildSmartToolRecoveryHint(toolName, args, errorCode, errorMessage);
        }
        return null;
    }

    /**
     * 在 {@code smart} / {@code smart-readonly} 视图下，递归重写 {@code recoveryHint} 中的旧原子工具名，
     * 防止大模型看到未暴露于 {@code tools/list} 的工具名。
     */
    public Map<String, Object> adaptRecoveryHintForProfile(Map<String, Object> hint, String profile) {
        if (hint == null || hint.isEmpty() || !AiToolProfile.isSmartFamily(profile)) {
            return hint;
        }
        Object adapted = adaptTextValuesRecursive(hint);
        if (adapted instanceof Map) {
            Map<String, Object> out = new LinkedHashMap<String, Object>();
            for (Map.Entry<?, ?> e : ((Map<?, ?>) adapted).entrySet()) {
                if (e.getKey() != null) {
                    out.put(String.valueOf(e.getKey()), e.getValue());
                }
            }
            return out;
        }
        return hint;
    }

    private Object adaptTextValuesRecursive(Object node) {
        if (node instanceof String) {
            String s = (String) node;
            s = s.replace("cpes_protocol_assistant(", "cpes_smart_protocol_tools(");
            s = s.replace("cpes_protocol_assistant", "cpes_smart_protocol_tools");
            s = s.replace("cpes_query_trade_eligible_bills(", "cpes_smart_query_ledger(ledgerType=\"TRADE_ELIGIBLE\", ");
            s = s.replace("cpes_query_trade_eligible_bills", "cpes_smart_query_ledger(ledgerType=\"TRADE_ELIGIBLE\")");
            s = s.replace("cpes_chaos_clear_rules", "cpes_smart_chaos(action=\"CLEAR\", ...)");
            s = s.replace("cpes_get_recourse_liability_map", "cpes_smart_inspect_bill(views=[\"recourseMap\"])");
            s = s.replace("cpes_manage_workstation(", "cpes_smart_workstation_routing(scope=\"WORKSTATION\", ");
            return s;
        }
        if (node instanceof Map) {
            Map<String, Object> copy = new LinkedHashMap<String, Object>();
            for (Map.Entry<?, ?> e : ((Map<?, ?>) node).entrySet()) {
                if (e.getKey() != null) {
                    copy.put(String.valueOf(e.getKey()), adaptTextValuesRecursive(e.getValue()));
                }
            }
            return copy;
        }
        if (node instanceof List) {
            List<Object> copy = new ArrayList<Object>();
            for (Object item : (List<?>) node) {
                copy.add(adaptTextValuesRecursive(item));
            }
            return copy;
        }
        return node;
    }

    // ==================== Smart 聚合工具专属自愈引导（全覆盖 17 个 cpes_smart_*） ====================

    private Map<String, Object> buildSmartToolRecoveryHint(
        String toolName,
        Map<String, Object> args,
        String errorCode,
        String errorMessage
    ) {
        if ("cpes_smart_approve_and_clear".equals(toolName)) {
            String target = trimToEmpty(strArg(args, "target")).toUpperCase(Locale.ROOT);
            if ("CLEARING".equals(target) || "CLEAR".equals(target) || "DVP".equals(target)
                || (args != null && (args.get("clearingRequestId") != null || args.get("clearingId") != null || args.get("packageNo") != null))) {
                Map<String, Object> hint = buildQueuedClearingsHint();
                hint.put("nextStep", "请从 queuedClearings 选取状态为 QUEUED 的 clearingRequestId 或 30 位 packageNo，重试 cpes_smart_approve_and_clear(target=\"CLEARING\", clearingRequestId=..., outcome=\"SUCCESS\"|\"FAIL\")。");
                Map<String, Object> ex = new LinkedHashMap<String, Object>();
                ex.put("target", "CLEARING");
                ex.put("clearingRequestId", 1);
                ex.put("outcome", "SUCCESS");
                hint.put("readyToCallExample", ex);
                return hint;
            }
            if ("APPROVAL".equals(target) || "APPROVE".equals(target) || (args != null && args.get("taskId") != null)) {
                Map<String, Object> hint = buildPendingApprovalsHint();
                hint.put("nextStep", "请从 pendingApprovals 选取待办 id 作为 taskId，重试 cpes_smart_approve_and_clear(target=\"APPROVAL\", taskId=..., decision=\"APPROVE\"|\"REJECT\"|\"CANCEL\")。");
                Map<String, Object> ex = new LinkedHashMap<String, Object>();
                ex.put("target", "APPROVAL");
                ex.put("taskId", 1);
                ex.put("decision", "APPROVE");
                hint.put("readyToCallExample", ex);
                return hint;
            }
            Map<String, Object> hint = new LinkedHashMap<String, Object>();
            hint.put("nextStep", "请指定 target=\"APPROVAL\"（传 taskId + decision）或 target=\"CLEARING\"（传 clearingRequestId 或 packageNo + outcome）。");
            hint.put("validTargets", Arrays.asList("APPROVAL", "CLEARING"));
            hint.put("pendingApprovals", truncateList(manualApprovalService.pending(), MAX_HINT_ITEMS));
            hint.put("queuedClearings", buildQueuedClearingsHint().get("queuedClearings"));
            return hint;
        }
        if ("cpes_smart_ops_recover".equals(toolName)) {
            String action = trimToEmpty(strArg(args, "action")).toUpperCase(Locale.ROOT);
            if ("RESEND_DOWNLINK".equals(action) || "MANAGE_DOWNLINK".equals(action)) {
                Map<String, Object> hint = buildDownlinkHint("RESEND_DOWNLINK".equals(action) ? "cpes_resend_failed_downlink" : "cpes_manage_downlink_task");
                hint.put("nextStep", "RESEND_DOWNLINK" .equals(action)
                    ? "请从 recentDownlinks 选取 FAILED 状态的 outboxId，重试 cpes_smart_ops_recover(action=\"RESEND_DOWNLINK\", outboxId=...)。"
                    : "请传入 outboxId 与 manageAction(REASSIGN/RESCHEDULE/CANCEL)；REASSIGN 需传 workstationId 或 endpointUrl，RESCHEDULE 需传 scheduledAt(yyyy-MM-ddTHH:mm:ss)。");
                hint.put("validManageActions", Arrays.asList("REASSIGN", "RESCHEDULE", "CANCEL"));
                return hint;
            }
            if ("REPROCESS_FAILURE".equals(action)) {
                Map<String, Object> hint = buildProtocolFailureHint();
                hint.put("nextStep", "请从 recentFailures 选取 failureId 重试 cpes_smart_ops_recover(action=\"REPROCESS_FAILURE\", failureId=...)。");
                return hint;
            }
            if ("CCM_COLLAB".equals(action)) {
                Map<String, Object> hint = buildCcmCollabHint(args);
                hint.put("nextStep", "请指定 ccmType(CCM008/CCM009/CCM010)、senderChannelCode、receiverChannelCode 与 content 重试 cpes_smart_ops_recover(action=\"CCM_COLLAB\", ...)；CCM010 请从 replyableQueries 选 originalQueryInstanceId。");
                return hint;
            }
            if ("SAMPLE_DOWNLINK".equals(action)) {
                Map<String, Object> hint = new LinkedHashMap<String, Object>();
                hint.put("nextStep", "请传合法下行报文号 messageCode（如 CIM.018.001 / CAS.001.002 / CIM.003.002）与 6 位外部渠道号 channelCode 重试 cpes_smart_ops_recover(action=\"SAMPLE_DOWNLINK\", ...)。");
                hint.put("activeChannelBranches", listActiveChannelBranches(MAX_HINT_ITEMS));
                return hint;
            }
            Map<String, Object> hint = new LinkedHashMap<String, Object>();
            hint.put("nextStep", "请传入合法 action 重试 cpes_smart_ops_recover。");
            hint.put("validActions", Arrays.asList("RESEND_DOWNLINK", "MANAGE_DOWNLINK", "REPROCESS_FAILURE", "SAMPLE_DOWNLINK", "CCM_COLLAB"));
            return hint;
        }
        if ("cpes_smart_chaos".equals(toolName)) {
            String action = trimToEmpty(strArg(args, "action")).toUpperCase(Locale.ROOT);
            if ("CLEAR".equals(action) || "AI_CHAOS_CLEAR_SCOPE_REQUIRED".equals(errorCode)) {
                Map<String, Object> hint = new LinkedHashMap<String, Object>();
                hint.put("nextStep", "安全清理请传入 ruleId 或 targetChannelCode / targetWorkstationId / targetPackageNo 之一；若确认清空全站所有渠道规则，请显式传 emergencyStopAll=true。");
                if (chaosEngineService != null) {
                    hint.put("activeRules", chaosEngineService.listRules(ChaosEngineService.STATUS_ACTIVE, null, null, null, null, 0, MAX_HINT_ITEMS));
                }
                Map<String, Object> ex = new LinkedHashMap<String, Object>();
                ex.put("action", "CLEAR");
                ex.put("targetChannelCode", pickSampleChannelCode());
                hint.put("readyToCallExample", ex);
                return hint;
            }
            Map<String, Object> hint = buildChaosInjectHint(args);
            hint.put("nextStep", "cpes_smart_chaos(action=\"INJECT\") 仅支持 7 大真实故障原语：DELAY/REORDER/DUPLICATE/DROP_OR_FAIL/CHANNEL_STRIKE/GHOST_TIMEOUT/FORCE_REJECT，且须指定 targetChannelCode/targetWorkstationId/targetPackageNo/billId 之一，TTL 为 30~1800s。");
            hint.put("validActions", Arrays.asList("LIST", "INJECT", "CLEAR"));
            hint.put("validFaultTypes", Arrays.asList("DELAY", "REORDER", "DUPLICATE", "DROP_OR_FAIL", "CHANNEL_STRIKE", "GHOST_TIMEOUT", "FORCE_REJECT"));
            Map<String, Object> ex = new LinkedHashMap<String, Object>();
            ex.put("action", "INJECT");
            ex.put("faultType", "DUPLICATE");
            ex.put("targetChannelCode", pickSampleChannelCode());
            ex.put("messageCodePattern", "CIM.004.*");
            ex.put("ttlSeconds", 180);
            ex.put("config", defaultChaosConfigExample("DUPLICATE"));
            hint.put("readyToCallExample", ex);
            return hint;
        }
        if ("cpes_smart_workstation_routing".equals(toolName)) {
            Map<String, Object> hint = buildWorkstationHint();
            hint.put("nextStep", "请按 scope 与对应合法 action 重试 cpes_smart_workstation_routing：WORKSTATION(LIST/CREATE/UPDATE/DELETE)、CLAIM(LIST/DRY_RUN/CLAIM)、RULES(LIST/LIST_CLAIMS_BY_PACKAGE/CREATE_PATTERN_RULE/UPDATE_PATTERN_RULE/TOGGLE_RULE/DELETE_RULE/DELETE_LINEAGE)。");
            hint.put("validScopes", Arrays.asList("WORKSTATION", "CLAIM", "RULES"));
            return hint;
        }
        if ("cpes_smart_time_warp".equals(toolName)) {
            Map<String, Object> hint = buildTimeWarpHint();
            hint.put("nextStep", "可省略 billId/packageNo 直接调用 cpes_smart_time_warp({}) 查看候选票，或从 eligiblePackages 取 packageNo/billId 配 dueOffsetDays(1=明日到期/0=今日到期/-1=逾期1天) 调期。");
            return hint;
        }
        if ("cpes_smart_scenario_runs".equals(toolName)) {
            String action = trimToEmpty(strArg(args, "action")).toUpperCase(Locale.ROOT);
            if ("RESUME_PROXY".equals(action) || "RESUME".equals(action)) {
                Map<String, Object> hint = buildWaitingScenarioHint();
                hint.put("nextStep", "请从 waitingRuns 中选取 WAITING_EXTERNAL 状态的 runId，重试 cpes_smart_scenario_runs(action=\"RESUME_PROXY\", runId=...)。");
                return hint;
            }
            Map<String, Object> hint = new LinkedHashMap<String, Object>();
            hint.put("nextStep", "请传入合法 action（PRESETS / QUERY / RESUME_PROXY）重试 cpes_smart_scenario_runs。");
            hint.put("validActions", Arrays.asList("PRESETS", "QUERY", "RESUME_PROXY"));
            return hint;
        }
        if ("cpes_smart_protocol_tools".equals(toolName)) {
            Map<String, Object> hint = new LinkedHashMap<String, Object>();
            hint.put("nextStep", "请检查 mode 及对应子参数：SCHEMA/SAMPLE 需 messageCode；VALIDATE 需 xml 或 rawBase64；DIFF_XML 需 leftXml(+rightXml 或 compareWithSample=true)；CRYPTO 需 cryptoAction(DECODE_HEADER/ENCODE_HEADER/GENERATE_IDS/VERIFY_SIGNATURE/SIGN_PREVIEW)；FORMULA 需 formulaType(DISCOUNT/TRANSFER_DISCOUNT/BT01/RBT01/PLEDGED_REPO/BT02/RBT02/OUTRIGHT_REPO/BT03/SUBRANGE)。");
            hint.put("validModes", Arrays.asList("SCHEMA", "SAMPLE", "VALIDATE", "DICTIONARY", "DIFF_XML", "CRYPTO", "FORMULA"));
            hint.put("validCryptoActions", Arrays.asList("DECODE_HEADER", "ENCODE_HEADER", "GENERATE_IDS", "VERIFY_SIGNATURE", "SIGN_PREVIEW"));
            hint.put("validFormulaTypes", Arrays.asList("DISCOUNT", "TRANSFER_DISCOUNT", "BT01", "RBT01", "PLEDGED_REPO", "BT02", "RBT02", "OUTRIGHT_REPO", "BT03", "SUBRANGE"));
            return hint;
        }
        if ("cpes_smart_knowledge".equals(toolName)) {
            Map<String, Object> hint = new LinkedHashMap<String, Object>();
            hint.put("nextStep", "请传 mode=SEARCH(配 query) / READ(留空 docId 列目录，传 docId 看大纲，配 heading 精读) / APPENDIX2(配 code/categoryCode/query) / RULES(配 topic=OVERVIEW|PROTOCOL_SPEC|STATE_MACHINE|BUSINESS_FLOWS|VALIDATION_RULES|NOTIFICATION_SCENARIOS|ERROR_CODES)。");
            hint.put("validModes", Arrays.asList("SEARCH", "READ", "APPENDIX2", "RULES"));
            return hint;
        }
        if ("cpes_smart_query_ledger".equals(toolName)) {
            Map<String, Object> hint = new LinkedHashMap<String, Object>();
            hint.put("nextStep", "请传入合法 ledgerType 重试 cpes_smart_query_ledger。");
            hint.put("validLedgerTypes", Arrays.asList(
                "TRADES", "TRADE_ELIGIBLE", "REDISCOUNT", "REDISCOUNT_QUOTA",
                "DISCOUNTS", "PAYMENTS", "TRADE_INFO", "CANCELLATIONS", "RECOURSES"
            ));
            return hint;
        }
        if ("cpes_smart_inspect_channel".equals(toolName)) {
            Map<String, Object> hint = new LinkedHashMap<String, Object>();
            hint.put("nextStep", "合法 sections 为 readiness / session / security / pkmHistory / publicControl / endpoints；查询 pkmHistory 时请传 6 位 channelCode。");
            hint.put("validSections", Arrays.asList("readiness", "session", "security", "pkmHistory", "publicControl", "endpoints"));
            hint.put("activeChannelBranches", listActiveChannelBranches(MAX_HINT_ITEMS));
            return hint;
        }
        if ("cpes_smart_environment".equals(toolName)) {
            Map<String, Object> hint = new LinkedHashMap<String, Object>();
            hint.put("nextStep", "合法 sections 为 overview / myContext / config / policies / scenarioRules。");
            hint.put("validSections", Arrays.asList("overview", "myContext", "config", "policies", "scenarioRules"));
            return hint;
        }
        if ("cpes_smart_inspect_bill".equals(toolName)) {
            Map<String, Object> hint = new LinkedHashMap<String, Object>();
            hint.put("nextStep", "请传入有效 billId 或 30 位 packageNo；合法 views 为 summary / graph / specimen / recourseMap。");
            hint.put("validViews", Arrays.asList("summary", "graph", "specimen", "recourseMap"));
            return hint;
        }
        if ("cpes_smart_query_messages".equals(toolName)) {
            Map<String, Object> hint = new LinkedHashMap<String, Object>();
            hint.put("nextStep", "合法 scope 为 MESSAGES / DETAIL / CONVERSATION / FAILURES / FAILURE_ATTEMPTS / DOWNLINKS；DETAIL/CONVERSATION 请传 id 或 33 位 messageId（或 businessCaseId）。");
            hint.put("validScopes", Arrays.asList("MESSAGES", "DETAIL", "CONVERSATION", "FAILURES", "FAILURE_ATTEMPTS", "DOWNLINKS"));
            return hint;
        }
        if ("cpes_smart_query_subjects".equals(toolName)) {
            Map<String, Object> hint = new LinkedHashMap<String, Object>();
            hint.put("nextStep", "合法 view 为 LIST / ELIGIBILITY / EVENTS；ELIGIBILITY 需传 channelCode 与 identifier。");
            hint.put("validViews", Arrays.asList("LIST", "ELIGIBILITY", "EVENTS"));
            hint.put("activeChannelBranches", listActiveChannelBranches(MAX_HINT_ITEMS));
            return hint;
        }
        if ("cpes_smart_query_day_end".equals(toolName)) {
            Map<String, Object> hint = new LinkedHashMap<String, Object>();
            hint.put("nextStep", "合法 scope 为 OVERVIEW / RUN_DETAIL(需 runId) / FILES_AND_RECON。");
            hint.put("validScopes", Arrays.asList("OVERVIEW", "RUN_DETAIL", "FILES_AND_RECON"));
            return hint;
        }
        if ("cpes_smart_load_test_query".equals(toolName)) {
            Map<String, Object> hint = new LinkedHashMap<String, Object>();
            hint.put("nextStep", "合法 view 为 CATALOG / RUNS / DETAIL(需 runId) / SINK。");
            hint.put("validViews", Arrays.asList("CATALOG", "RUNS", "DETAIL", "SINK"));
            return hint;
        }
        if ("cpes_smart_query_ops".equals(toolName)) {
            Map<String, Object> hint = new LinkedHashMap<String, Object>();
            hint.put("nextStep", "合法 scope 为 CHAOS_RULES / SCENARIO_PRESETS / SCENARIO_RUNS / TIME_WARP_CANDIDATES / WORKSTATIONS / ROUTING_DRY_RUN / SUBJECT_TARGETS。");
            hint.put("validScopes", Arrays.asList(
                "CHAOS_RULES", "SCENARIO_PRESETS", "SCENARIO_RUNS",
                "TIME_WARP_CANDIDATES", "WORKSTATIONS", "ROUTING_DRY_RUN", "SUBJECT_TARGETS"
            ));
            return hint;
        }
        return null;
    }

    private Map<String, Object> buildBusinessSubjectHint(Map<String, Object> args) {
        Map<String, Object> hint = new LinkedHashMap<String, Object>();
        String action = trimToEmpty(strArg(args, "action")).toUpperCase(Locale.ROOT);
        Map<String, Object> allGuides = buildBusinessSubjectActionGuides();
        hint.put("nextStep", "请依据下方 actionGuide.payloadFields 与 readyToCallExample 构造 payload 后重试 cpes_manage_business_subjects。");
        if (!action.isEmpty() && allGuides.containsKey(action)) {
            hint.put("actionGuide", allGuides.get(action));
        } else {
            hint.put("actionGuides", allGuides);
        }
        hint.put("activeChannelBranches", listActiveChannelBranches(MAX_HINT_ITEMS));
        return hint;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> buildScenarioCreateHint() {
        Map<String, Object> hint = new LinkedHashMap<String, Object>();
        hint.put("nextStep", "请从下方 presetCodes 与 availableChannels 中选择合法参数重试 cpes_create_scenario_bill；外部系统未开发前置签收时优先传 externalPolicy=\"INTERNAL_BUILD_HANDOFF\"，纯内场造票传 externalPolicy=\"INTERNAL_ONLY\"。");
        hint.put("presetCodes", Arrays.asList(
            "READY_SPLITTABLE_BILL",
            "SPLIT_MULTI_ENDORSE",
            "PLEDGED_ACTIVE",
            "DISCOUNT_BUYOUT_DONE",
            "DISCOUNT_REPO_NEAR_DUE",
            "DUE_TOMORROW_PROMPT",
            "DISHONORED_FOR_RECOURSE",
            "TRADE_READY_PACKAGE",
            "BACK_ENDORSEMENT_LOOP",
            "CUSTOM_MULTI_SPLIT"
        ));
        Map<String, Object> env = onboardingController.onboarding();
        Object extObj = env.get("externalChannels");
        if (extObj instanceof List) {
            List<Map<String, Object>> channels = (List<Map<String, Object>>) extObj;
            List<Map<String, Object>> brief = new ArrayList<Map<String, Object>>();
            for (int i = 0; i < Math.min(MAX_HINT_ITEMS, channels.size()); i++) {
                Map<String, Object> ch = channels.get(i);
                Map<String, Object> row = new LinkedHashMap<String, Object>();
                row.put("channelCode", ch.get("channelCode"));
                row.put("channelName", ch.get("channelName"));
                row.put("enterprises", ch.get("enterprises"));
                brief.add(row);
            }
            hint.put("externalChannels", brief);
        }
        Map<String, Object> ex = new LinkedHashMap<String, Object>();
        ex.put("presetCode", "READY_SPLITTABLE_BILL");
        ex.put("amount", 100000);
        ex.put("externalPolicy", "INTERNAL_ONLY");
        hint.put("readyToCallExample", ex);
        return hint;
    }

    private Map<String, Object> buildWaitingScenarioHint() {
        Map<String, Object> hint = new LinkedHashMap<String, Object>();
        hint.put("nextStep", "请从下方 waitingRuns 中选取处于 WAITING_EXTERNAL 状态的 runId 重试 cpes_resume_scenario_with_proxy。");
        hint.put("waitingRuns", scenarioFactoryService.listRuns("WAITING_EXTERNAL", null, null, 0, MAX_HINT_ITEMS));
        return hint;
    }

    private Map<String, Object> buildCcmCollabHint(Map<String, Object> args) {
        Map<String, Object> hint = new LinkedHashMap<String, Object>();
        String type = trimToEmpty(strArg(args, "ccmType")).toUpperCase(Locale.ROOT);
        if (type.isEmpty()) {
            type = trimToEmpty(strArg(args, "type")).toUpperCase(Locale.ROOT);
        }
        hint.put("nextStep", "请从下方 activeChannelBranches 选择 6 位渠道号与 9 位机构代码（CCM008/CCM009 传渠道号时可省略 9 位机构代码自动反推）；CCM010 请从 replyableQueries 选取未查复的 originalQueryInstanceId。");
        hint.put("activeChannelBranches", listActiveChannelBranches(MAX_HINT_ITEMS));
        if ("CCM010".equals(type) || type.isEmpty()) {
            List<PublicControlDownlinkQueryView> queries = publicControlController.downlinkQueries(20);
            List<Map<String, Object>> brief = new ArrayList<Map<String, Object>>();
            if (queries != null) {
                for (PublicControlDownlinkQueryView q : queries) {
                    if (q == null || q.isReplied()) {
                        continue;
                    }
                    Map<String, Object> row = new LinkedHashMap<String, Object>();
                    row.put("originalQueryInstanceId", q.getId());
                    row.put("queryId", q.getQueryId());
                    row.put("senderChannelCode", q.getReceiverChannelCode());
                    row.put("senderParticipantCode", q.getReceiverParticipantCode());
                    row.put("originalQuerySender", q.getSenderChannelCode());
                    row.put("queryContent", q.getQueryContent());
                    brief.add(row);
                    if (brief.size() >= MAX_HINT_ITEMS) {
                        break;
                    }
                }
            }
            hint.put("replyableQueries", brief);
        }
        return hint;
    }

    private Map<String, Object> buildChaosInjectHint(Map<String, Object> args) {
        Map<String, Object> hint = new LinkedHashMap<String, Object>();
        String faultType = trimToEmpty(strArg(args, "faultType")).toUpperCase(Locale.ROOT);
        hint.put("nextStep", "注入混沌规则必须至少指定 targetChannelCode / targetWorkstationId / targetPackageNo（或 billId）之一，且 ttlSeconds 在 30~1800 秒、maxHits 在 1~100 次。");
        hint.put("configGuide", buildChaosConfigGuide(faultType));
        hint.put("activeChannelBranches", listActiveChannelBranches(MAX_HINT_ITEMS));
        Map<String, Object> wsSnap = smartRoutingService.snapshot(null);
        hint.put("workstations", truncateList(wsSnap.get("workstations"), MAX_HINT_ITEMS));
        String ch = pickSampleChannelCode();
        Map<String, Object> ex = new LinkedHashMap<String, Object>();
        ex.put("faultType", faultType.isEmpty() ? "DUPLICATE" : faultType);
        ex.put("targetChannelCode", ch);
        ex.put("messageCodePattern", "CIM.004.*");
        ex.put("ttlSeconds", 300);
        ex.put("maxHits", 20);
        ex.put("config", defaultChaosConfigExample(faultType.isEmpty() ? "DUPLICATE" : faultType));
        hint.put("readyToCallExample", ex);
        return hint;
    }

    private Map<String, Object> buildChaosConfigGuide(String faultType) {
        Map<String, Object> all = new LinkedHashMap<String, Object>();
        all.put("DELAY", "minDelayMs(100~60000，默认1000), maxDelayMs(>=minDelayMs，默认3000)");
        all.put("REORDER", "holdMs(200~60000，默认3000), holdMessageCodes(可选通配数组)");
        all.put("DUPLICATE", "repeatCount(2~5，默认3), intervalMs(0~5000，默认200)");
        all.put("DROP_OR_FAIL", "failTimes(1~5，默认2), httpStatus(408/429/500/502/503/504，默认502)");
        all.put("CHANNEL_STRIKE", "strikeType(CCM007_FORCE_LOGOUT/CCM014_FAULT), afterHitCount(1~20，默认1)");
        all.put("GHOST_TIMEOUT", "delayMs(0~30000，默认3000), returnHttpStatus(504/502/503/408/200，默认504)");
        all.put("FORCE_REJECT", "errorCode(<=32字符，默认PE000010), errorMessage, rejectMode(CIM001_REJECT/HTTP_400)");
        if (!faultType.isEmpty() && all.containsKey(faultType)) {
            Map<String, Object> single = new LinkedHashMap<String, Object>();
            single.put(faultType, all.get(faultType));
            return single;
        }
        return all;
    }

    private Map<String, Object> defaultChaosConfigExample(String faultType) {
        Map<String, Object> cfg = new LinkedHashMap<String, Object>();
        if ("DELAY".equals(faultType)) {
            cfg.put("minDelayMs", 1000);
            cfg.put("maxDelayMs", 3000);
        } else if ("REORDER".equals(faultType)) {
            cfg.put("holdMs", 3000);
        } else if ("DROP_OR_FAIL".equals(faultType)) {
            cfg.put("failTimes", 2);
            cfg.put("httpStatus", 502);
        } else if ("CHANNEL_STRIKE".equals(faultType)) {
            cfg.put("strikeType", "CCM007_FORCE_LOGOUT");
            cfg.put("afterHitCount", 1);
        } else if ("GHOST_TIMEOUT".equals(faultType)) {
            cfg.put("delayMs", 3000);
            cfg.put("returnHttpStatus", 504);
        } else if ("FORCE_REJECT".equals(faultType)) {
            cfg.put("errorCode", "PE000010");
            cfg.put("rejectMode", "CIM001_REJECT");
        } else {
            cfg.put("repeatCount", 3);
            cfg.put("intervalMs", 200);
        }
        return cfg;
    }

    private Map<String, Object> buildTimeWarpHint() {
        Map<String, Object> hint = new LinkedHashMap<String, Object>();
        hint.put("nextStep", "请传入活跃票据的 billId 或 30 位 packageNo；支持 SET_DUE_OFFSET(传 dueOffsetDays，如 1=明日到期/0=今日到期)、SHIFT_DAYS(传 deltaDays) 或 EXACT_DATES(传 targetDueDate/targetIssueDate)，省略 mode 时会自动推断。");
        hint.put("eligiblePackages", timeWarpService.searchEligiblePackages("", MAX_HINT_ITEMS));
        return hint;
    }

    private Map<String, Object> buildPendingApprovalsHint() {
        Map<String, Object> hint = new LinkedHashMap<String, Object>();
        hint.put("nextStep", "请从下方 pendingApprovals 中选取挂起待办的 id 作为 taskId 重试 cpes_decide_manual_approval（action=APPROVE/REJECT/CANCEL）。");
        hint.put("pendingApprovals", truncateList(manualApprovalService.pending(), MAX_HINT_ITEMS));
        return hint;
    }

    private Map<String, Object> buildQueuedClearingsHint() {
        Map<String, Object> hint = new LinkedHashMap<String, Object>();
        hint.put("nextStep", "请从下方 queuedClearings 中选取状态为 QUEUED 的 id 作为 clearingRequestId 重试 cpes_complete_pending_clearing。");
        List<ClearingRequestRecord> rows = paymentMapper.findClearingRequestsByStatus("QUEUED", MAX_HINT_ITEMS);
        List<Map<String, Object>> queued = new ArrayList<Map<String, Object>>();
        if (rows != null) {
            for (ClearingRequestRecord rec : rows) {
                if (rec == null) {
                    continue;
                }
                Map<String, Object> row = new LinkedHashMap<String, Object>();
                row.put("clearingRequestId", rec.getId());
                row.put("packageNo", rec.getPackageNo());
                row.put("settlementAmount", rec.getSettlementAmount());
                row.put("clearingStatus", rec.getClearingStatus());
                queued.add(row);
            }
        }
        hint.put("queuedClearings", queued);
        return hint;
    }

    private Map<String, Object> buildDownlinkHint(String toolName) {
        Map<String, Object> hint = new LinkedHashMap<String, Object>();
        String filterStatus = "cpes_resend_failed_downlink".equals(toolName) ? "FAILED" : "";
        hint.put("nextStep", "请从下方 recentDownlinks 中选择合法的 outboxId（重发仅支持 FAILED 状态；REASSIGN 需传 workstationId 或 endpointUrl；RESCHEDULE 需传 yyyy-MM-ddTHH:mm:ss）。");
        Map<String, Object> page = downlinkManagementService.page(
            0, MAX_HINT_ITEMS, filterStatus, "", "", "", null, "", null, null, "", ""
        );
        hint.put("recentDownlinks", page.get("items"));
        Map<String, Object> wsSnap = smartRoutingService.snapshot(null);
        hint.put("workstations", truncateList(wsSnap.get("workstations"), MAX_HINT_ITEMS));
        return hint;
    }

    private Map<String, Object> buildProtocolFailureHint() {
        Map<String, Object> hint = new LinkedHashMap<String, Object>();
        hint.put("nextStep", "请从下方 recentFailures 中选取留存了原始传输字节的 failureId 重试 cpes_reprocess_protocol_failure。");
        List<ProtocolFailureRecord> list = simulationMapper.findProtocolFailurePage(
            0, MAX_HINT_ITEMS, "", "", "", null, null, "", "", "", "", "", "OPEN", null, null
        );
        List<Map<String, Object>> brief = new ArrayList<Map<String, Object>>();
        if (list != null) {
            for (ProtocolFailureRecord rec : list) {
                Map<String, Object> row = new LinkedHashMap<String, Object>();
                row.put("failureId", rec.getId());
                row.put("messageCode", rec.getMessageCode());
                row.put("errorCode", rec.getErrorCode());
                row.put("errorMessage", rec.getErrorMessage());
                brief.add(row);
            }
        }
        hint.put("recentFailures", brief);
        return hint;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> buildOnboardingHint(Map<String, Object> args) {
        Map<String, Object> hint = new LinkedHashMap<String, Object>();
        String ch = trimToEmpty(strArg(args, "channelCode"));
        hint.put("nextStep", "新渠道安全入网标准顺序：ANNOUNCE_CERT(CCM.013证书绑定) -> LOGIN(CCM.005登录) -> PKM_REGISTER(PKM.001+003公钥登记)；SEND_CCM_SINGLE 仅支持 CCM.001.002 / CCM.002.002 / CCM.013.002。");
        hint.put("activeChannelBranches", listActiveChannelBranches(MAX_HINT_ITEMS));
        Map<String, Object> env = onboardingController.onboarding();
        if (!ch.isEmpty() && env.get("externalChannels") instanceof List) {
            for (Map<String, Object> item : (List<Map<String, Object>>) env.get("externalChannels")) {
                if (ch.equals(strVal(item.get("channelCode")))) {
                    hint.put("channelGateStatus", item.get("gateStatus"));
                    break;
                }
            }
        }
        return hint;
    }

    private Map<String, Object> buildWorkstationHint() {
        Map<String, Object> hint = new LinkedHashMap<String, Object>();
        hint.put("nextStep", "请从下方 workstations 与 rules 中确认有效的 workstationId / ruleId 后重试；新建工作站名片请调 cpes_manage_workstation(action=\"CREATE\", devName=..., callbackUrl=..., bindCurrentClientIp=true)。");
        Map<String, Object> snap = smartRoutingService.snapshot(null);
        hint.put("workstations", truncateList(snap.get("workstations"), MAX_HINT_ITEMS));
        hint.put("rules", truncateList(snap.get("rules"), MAX_HINT_ITEMS));
        return hint;
    }

    private Map<String, Object> buildRawInboundHint(Map<String, Object> args) {
        Map<String, Object> hint = new LinkedHashMap<String, Object>();
        hint.put("nextStep", "传入纯 XML 时请务必设置 autoWrapHeader=true，并传 6 位 senderChannelCode 与 messageCode（如 CIM.024.001）；发送前可先调 cpes_protocol_assistant(mode=\"SAMPLE\"/\"VALIDATE\") 获取或预检合规 XML。");
        hint.put("activeChannelBranches", listActiveChannelBranches(MAX_HINT_ITEMS));
        return hint;
    }

    private Map<String, Object> buildLoadTestCreateHint() {
        Map<String, Object> hint = new LinkedHashMap<String, Object>();
        hint.put("nextStep", "推荐使用自然语言 wishText（如「向内置靶机发 20 条 CIM.018 洪峰，50 TPS，先蓄水」）+ waitSeconds=5；限额为 targetCount 1~5000、targetTps 0~500、concurrency 1~32。");
        hint.put("validModes", Arrays.asList("REAL_BUSINESS_BATCH", "DOWNLINK_BURST"));
        hint.put("validDestinationModes", Arrays.asList("LOCAL_SINK", "WORKSTATION", "CHANNEL_POLICY", "CUSTOM_URL"));
        Map<String, Object> ex = new LinkedHashMap<String, Object>();
        ex.put("wishText", "向内置靶机发 20 条 CIM.018 洪峰，50 TPS，先蓄水");
        ex.put("waitSeconds", 5);
        hint.put("readyToCallExample", ex);
        return hint;
    }

    private Map<String, Object> buildLoadTestControlHint() {
        Map<String, Object> hint = new LinkedHashMap<String, Object>();
        hint.put("nextStep", "请从下方 recentRuns 中选择合法的 runId 与匹配当前状态的 action（READY_TO_FIRE 可 FIRE，FIRING 可 PAUSE/STOP/UPDATE_RATE）。");
        hint.put("validActions", Arrays.asList(
            "FIRE", "PAUSE", "RESUME", "STOP", "UPDATE_RATE",
            "RETRY_FAILED", "CLEANUP", "UPDATE_SINK", "RESET_SINK"
        ));
        if (loadTestEngineService != null) {
            try {
                Map<String, Object> page = loadTestEngineService.listRuns(null, null, 0, MAX_HINT_ITEMS);
                hint.put("recentRuns", page.get("items"));
            } catch (Exception ignored) {
                // ignore
            }
        }
        return hint;
    }

    private Map<String, Object> buildPlaybookHint() {
        Map<String, Object> hint = new LinkedHashMap<String, Object>();
        hint.put("nextStep", "请传 presetName（4 套开箱预置剧本之一）或合法的 steps 数组（1~20 步，每步含 tool 与 arguments，禁止嵌套调用 cpes_run_playbook），建议先传 dryRun=true 校验。");
        hint.put("validPresetNames", Arrays.asList(
            "SPLIT_ENDORSE_TIMEWARP",
            "CHAOS_DUPLICATE_CLEANUP",
            "TRADE_DIALOGUE_DEAL",
            "CHANNEL_ONBOARDING_CHECK"
        ));
        Map<String, Object> ex = new LinkedHashMap<String, Object>();
        ex.put("presetName", "SPLIT_ENDORSE_TIMEWARP");
        ex.put("dryRun", true);
        hint.put("readyToCallExample", ex);
        return hint;
    }

    private Map<String, Object> buildWaitAndAssertHint() {
        Map<String, Object> hint = new LinkedHashMap<String, Object>();
        hint.put("nextStep", "请指定 targetType（BILL_STATE/DOWNLINK_SENT/MESSAGE_ARRIVED/APPROVAL_PENDING）与对应检索键（packageNo/billId/outboxId/originalMessageId），timeoutSeconds 须在 1~15 秒内。");
        hint.put("validTargetTypes", Arrays.asList("BILL_STATE", "DOWNLINK_SENT", "MESSAGE_ARRIVED", "APPROVAL_PENDING"));
        hint.put("eligiblePackages", timeWarpService.searchEligiblePackages("", 4));
        return hint;
    }

    private Map<String, Object> buildDiagnoseTraceHint() {
        Map<String, Object> hint = new LinkedHashMap<String, Object>();
        hint.put("nextStep", "请传入 33 位 MsgId、30 位票据包号（target/packageNo）、报文主键（messageInstanceId）或协议异常主键（failureId）之一。");
        hint.put("recentEligiblePackages", timeWarpService.searchEligiblePackages("", 4));
        hint.put("recentFailures", buildProtocolFailureHint().get("recentFailures"));
        return hint;
    }

    // ==================== 内部工具方法 ====================

    private List<Map<String, Object>> listActiveChannelBranches(int limit) {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        List<BusinessChannelRecord> channels = businessSubjectMapper.findChannels();
        if (channels == null) {
            return out;
        }
        for (BusinessChannelRecord ch : channels) {
            if (ch == null || isBlank(ch.getChannelCode()) || "000000".equals(ch.getChannelCode())) {
                continue;
            }
            if (!isActiveStatus(ch.getChannelStatus())) {
                continue;
            }
            Map<String, Object> row = new LinkedHashMap<String, Object>();
            row.put("channelCode", ch.getChannelCode());
            row.put("channelName", ch.getChannelName());
            String branch = resolveActiveBranchForChannel(ch.getChannelCode());
            if (!branch.isEmpty()) {
                row.put("directParticipantCode", branch);
            }
            out.add(row);
            if (out.size() >= limit) {
                break;
            }
        }
        return out;
    }

    private String pickSampleChannelCode() {
        List<Map<String, Object>> list = listActiveChannelBranches(1);
        if (!list.isEmpty()) {
            return trimToEmpty(strVal(list.get(0).get("channelCode")));
        }
        return "100596";
    }

    private static String normalizeMemMessageCode(String raw) {
        String s = trimToEmpty(raw).toUpperCase(Locale.ROOT);
        if (s.isEmpty()) {
            return "";
        }
        if ("MEM001".equals(s) || "MEM.001".equals(s)) {
            return "MEM.001.002";
        }
        if ("MEM002".equals(s) || "MEM.002".equals(s)) {
            return "MEM.002.002";
        }
        if ("MEM003".equals(s) || "MEM.003".equals(s)) {
            return "MEM.003.002";
        }
        if ("MEM004".equals(s) || "MEM.004".equals(s)) {
            return "MEM.004.002";
        }
        if ("MEM005".equals(s) || "MEM.005".equals(s)) {
            return "MEM.005.002";
        }
        return s;
    }

    private static boolean isActiveStatus(String status) {
        return "ACTIVE".equals(status) || "ST01".equals(status) || "CS01".equals(status);
    }

    @SuppressWarnings("unchecked")
    private static Object truncateList(Object maybeList, int max) {
        if (!(maybeList instanceof List)) {
            return Collections.emptyList();
        }
        List<Object> list = (List<Object>) maybeList;
        return list.size() <= max ? list : list.subList(0, max);
    }

    private static String strArg(Map<String, Object> args, String key) {
        if (args == null || args.get(key) == null) {
            return null;
        }
        return String.valueOf(args.get(key));
    }

    private static String strVal(Object val) {
        return val == null ? null : String.valueOf(val);
    }

    private static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }

    private static String trimToEmpty(String s) {
        return s == null ? "" : s.trim();
    }
}
