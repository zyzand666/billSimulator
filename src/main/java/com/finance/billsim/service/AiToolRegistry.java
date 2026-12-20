package com.finance.billsim.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.finance.billsim.domain.AiToolAuditRecord;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BranchParticipantRecord;
import com.finance.billsim.domain.BusinessChannelRecord;
import com.finance.billsim.domain.ChaosEventRecord;
import com.finance.billsim.domain.ChaosRuleRecord;
import com.finance.billsim.domain.DownlinkRouteRuleRecord;
import com.finance.billsim.domain.EnterpriseCustomerRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.ProtocolFailureRecord;
import com.finance.billsim.persistence.mapper.AiToolAuditMapper;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import com.finance.billsim.persistence.mapper.ChaosMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.PaymentMapper;
import com.finance.billsim.persistence.mapper.RediscountMapper;
import com.finance.billsim.persistence.mapper.SimulationMapper;
import com.finance.billsim.persistence.mapper.TradeFamilyMapper;
import com.finance.billsim.persistence.mapper.TradeMapper;
import com.finance.billsim.protocol.ProtocolException;
import com.finance.billsim.web.BillAdminController;
import com.finance.billsim.web.BusinessInitiationRequest;
import com.finance.billsim.web.ChaosRuleCreateRequest;
import com.finance.billsim.web.DayEndAdminController;
import com.finance.billsim.web.MessageAdminController;
import com.finance.billsim.web.OnboardingController;
import com.finance.billsim.web.PkmAdminController;
import com.finance.billsim.web.PublicControlController;
import com.finance.billsim.web.RecourseAdminController;
import com.finance.billsim.web.ScenarioFactoryRequest;
import com.finance.billsim.web.ScenarioRecipeStep;
import com.finance.billsim.web.SingleBillTimeWarpRequest;
import com.finance.billsim.web.TradeAdminController;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;
import java.util.Arrays;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;

/**
 * 双模 AI 接入统一原子工具注册表与审计执行底座（共 76 个受控工具）。
 *
 * <p><b>职责契约：</b>一次注册同时驱动第 1 档（原生 Java 8 MCP Streamable HTTP / SSE 与 OpenAPI 3.0，支持按角色 Profile 裁剪）
 * 与第 2 档（动态 {@code SKILL.md}、标准 Skill 压缩包、PowerShell/Bash 零依赖 CLI、语义 REST API）。覆盖环境与门禁体检、
 * 全维度只读台账查询、协议报头/SM2 密码助手、XML 语义对比、CPES V1.4 公式试算、短超时等待断言以及受控演练写操作
 * （场景造票/代签续跑/单票时空机/多步 Playbook/混沌注入与清理/工作站认领/单步业务发起/人工审批决策/失败下行重发）。
 * <p><b>安全红线（Hard Deny）：</b>严禁注册切全局营业日、触发全库日终批处理、修改全局安全门禁、
 * 修改全局默认应答策略或删除主数据等高危运维工具；每次调用（含拒绝与异常）均写入 {@code sim_ai_tool_audit}。
 */
@Service
public class AiToolRegistry {
    public static final String CHANNEL_MCP_HTTP = "MCP_HTTP";
    public static final String CHANNEL_MCP_SSE = "MCP_SSE";
    public static final String CHANNEL_AI_CLI = "AI_CLI";
    public static final String CHANNEL_AI_REST = "AI_REST";

    public static final String STATUS_SUCCESS = "SUCCESS";
    public static final String STATUS_ERROR = "ERROR";
    public static final String STATUS_DENIED = "DENIED";

    private static final String CAT_ENV = "ENV_AND_ACCESS";
    private static final String CAT_BILLS = "BILLS_AND_GRAPHS";
    private static final String CAT_MESSAGES = "MESSAGES_AND_DIAGNOSIS";
    private static final String CAT_LEDGERS = "TRADES_AND_LEDGERS";
    private static final String CAT_SCENARIO = "SCENARIO_AND_TIMEWARP";
    private static final String CAT_CHAOS = "CHAOS_AND_PROTOCOL";

    private static final int MAX_AUDIT_ARGS_LENGTH = 3500;
    private static final int MAX_AUDIT_SUMMARY_LENGTH = 480;

    private static final Set<String> HARD_DENIED_PREFIXES = new HashSet<String>(Arrays.asList(
        "switch_business_date",
        "day_end_trigger",
        "delete_enterprise",
        "update_global_gate",
        "update_response_policy",
        "truncate_database"
    ));

    /** 工具函数接口（Java 8 兼容，供同包扩展注册器复用）。 */
    @FunctionalInterface
    interface ToolExecutor {
        Object invoke(Map<String, Object> args, String channelType, String clientIp);
    }

    private final AiToolAuditMapper auditMapper;
    private final SequenceSource sequenceSource;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final AiDiagnosisMarkdownBuilder markdownBuilder;

    private final OnboardingController onboardingController;
    private final BillAdminController billAdminController;
    private final MessageAdminController messageAdminController;
    private final RecourseAdminController recourseAdminController;
    private final TradeAdminController tradeAdminController;
    private final DayEndAdminController dayEndAdminController;
    private final PkmAdminController pkmAdminController;
    private final PublicControlController publicControlController;

    private final ScenarioFactoryService scenarioFactoryService;
    private final SingleBillTimeWarpService timeWarpService;
    private final ChaosEngineService chaosEngineService;
    private final ChaosMapper chaosMapper;
    private final MessageTraceService messageTraceService;
    private final BillCirculationGraphService billCirculationGraphService;
    private final BillSpecimenService billSpecimenService;
    private final BillGenealogyService billGenealogyService;
    private final RecourseLiabilityMapService recourseLiabilityMapService;
    private final DownlinkManagementService downlinkManagementService;
    private final DownlinkSmartRoutingService smartRoutingService;
    private final BusinessSubjectQueryService businessSubjectQueryService;
    private final BusinessSubjectMapper businessSubjectMapper;
    private final BusinessMapper businessMapper;
    private final MessageMapper messageMapper;
    private final SimulationMapper simulationMapper;
    private final TradeMapper tradeMapper;
    private final TradeFamilyMapper tradeFamilyMapper;
    private final RediscountMapper rediscountMapper;
    private final PaymentMapper paymentMapper;
    private final DvpClearingPolicy dvpClearingPolicy;
    private final DiscountLedgerService discountLedgerService;
    private final TradeInfoAdminService tradeInfoAdminService;
    private final CancellationQueryService cancellationQueryService;
    private final DayEndQueryService dayEndQueryService;
    private final FileQueryService fileQueryService;
    private final FilePreviewService filePreviewService;
    private final ResponsePolicyService responsePolicyService;
    private final ManualApprovalService manualApprovalService;
    private final BusinessInitiationService businessInitiationService;
    private final BusinessDateService businessDateService;
    private final IdeXmlPrecheckService xmlPrecheckService;
    private final IdeDictionaryAndSampleService dictionaryAndSampleService;
    private final SystemMetricsService systemMetricsService;
    private final AiExtendedToolRegistrar extendedToolRegistrar;
    private final AiSmartToolCatalog smartToolCatalog;
    private final AiPersonalContextService personalContextService;
    private final AiToolErgonomicsService ergonomicsService;
    private final AiExtendedErgonomicsService extendedErgonomicsService;

    private final Map<String, AiToolDefinition> definitions = new LinkedHashMap<String, AiToolDefinition>();
    private final Map<String, ToolExecutor> executors = new LinkedHashMap<String, ToolExecutor>();
    private final Map<String, AiToolDefinition> smartDefinitions = new LinkedHashMap<String, AiToolDefinition>();
    private final Map<String, ToolExecutor> smartExecutors = new LinkedHashMap<String, ToolExecutor>();
    private final Map<String, AiToolDefinition> smartDefinitionOverrides = new LinkedHashMap<String, AiToolDefinition>();

    /**
     * 构造统一 AI 工具注册表并注册全部 76 个受控原子工具。
     */
    @Autowired
    public AiToolRegistry(
        AiToolAuditMapper auditMapper,
        SequenceSource sequenceSource,
        ObjectMapper objectMapper,
        Clock clock,
        AiDiagnosisMarkdownBuilder markdownBuilder,
        OnboardingController onboardingController,
        BillAdminController billAdminController,
        MessageAdminController messageAdminController,
        RecourseAdminController recourseAdminController,
        TradeAdminController tradeAdminController,
        DayEndAdminController dayEndAdminController,
        PkmAdminController pkmAdminController,
        PublicControlController publicControlController,
        ScenarioFactoryService scenarioFactoryService,
        SingleBillTimeWarpService timeWarpService,
        ChaosEngineService chaosEngineService,
        ChaosMapper chaosMapper,
        MessageTraceService messageTraceService,
        BillCirculationGraphService billCirculationGraphService,
        BillSpecimenService billSpecimenService,
        BillGenealogyService billGenealogyService,
        RecourseLiabilityMapService recourseLiabilityMapService,
        DownlinkManagementService downlinkManagementService,
        DownlinkSmartRoutingService smartRoutingService,
        BusinessSubjectQueryService businessSubjectQueryService,
        BusinessSubjectMapper businessSubjectMapper,
        BusinessMapper businessMapper,
        MessageMapper messageMapper,
        SimulationMapper simulationMapper,
        TradeMapper tradeMapper,
        TradeFamilyMapper tradeFamilyMapper,
        RediscountMapper rediscountMapper,
        PaymentMapper paymentMapper,
        DvpClearingPolicy dvpClearingPolicy,
        DiscountLedgerService discountLedgerService,
        TradeInfoAdminService tradeInfoAdminService,
        CancellationQueryService cancellationQueryService,
        DayEndQueryService dayEndQueryService,
        FileQueryService fileQueryService,
        FilePreviewService filePreviewService,
        ResponsePolicyService responsePolicyService,
        ManualApprovalService manualApprovalService,
        BusinessInitiationService businessInitiationService,
        BusinessDateService businessDateService,
        IdeXmlPrecheckService xmlPrecheckService,
        IdeDictionaryAndSampleService dictionaryAndSampleService,
        SystemMetricsService systemMetricsService,
        AiExtendedToolRegistrar extendedToolRegistrar,
        AiSmartToolCatalog smartToolCatalog,
        AiPersonalContextService personalContextService,
        AiToolErgonomicsService ergonomicsService,
        AiExtendedErgonomicsService extendedErgonomicsService
    ) {
        this.auditMapper = auditMapper;
        this.sequenceSource = sequenceSource;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.markdownBuilder = markdownBuilder;
        this.onboardingController = onboardingController;
        this.billAdminController = billAdminController;
        this.messageAdminController = messageAdminController;
        this.recourseAdminController = recourseAdminController;
        this.tradeAdminController = tradeAdminController;
        this.dayEndAdminController = dayEndAdminController;
        this.pkmAdminController = pkmAdminController;
        this.publicControlController = publicControlController;
        this.scenarioFactoryService = scenarioFactoryService;
        this.timeWarpService = timeWarpService;
        this.chaosEngineService = chaosEngineService;
        this.chaosMapper = chaosMapper;
        this.messageTraceService = messageTraceService;
        this.billCirculationGraphService = billCirculationGraphService;
        this.billSpecimenService = billSpecimenService;
        this.billGenealogyService = billGenealogyService;
        this.recourseLiabilityMapService = recourseLiabilityMapService;
        this.downlinkManagementService = downlinkManagementService;
        this.smartRoutingService = smartRoutingService;
        this.businessSubjectQueryService = businessSubjectQueryService;
        this.businessSubjectMapper = businessSubjectMapper;
        this.businessMapper = businessMapper;
        this.messageMapper = messageMapper;
        this.simulationMapper = simulationMapper;
        this.tradeMapper = tradeMapper;
        this.tradeFamilyMapper = tradeFamilyMapper;
        this.rediscountMapper = rediscountMapper;
        this.paymentMapper = paymentMapper;
        this.dvpClearingPolicy = dvpClearingPolicy;
        this.discountLedgerService = discountLedgerService;
        this.tradeInfoAdminService = tradeInfoAdminService;
        this.cancellationQueryService = cancellationQueryService;
        this.dayEndQueryService = dayEndQueryService;
        this.fileQueryService = fileQueryService;
        this.filePreviewService = filePreviewService;
        this.responsePolicyService = responsePolicyService;
        this.manualApprovalService = manualApprovalService;
        this.businessInitiationService = businessInitiationService;
        this.businessDateService = businessDateService;
        this.xmlPrecheckService = xmlPrecheckService;
        this.dictionaryAndSampleService = dictionaryAndSampleService;
        this.systemMetricsService = systemMetricsService;
        this.extendedToolRegistrar = extendedToolRegistrar;
        this.smartToolCatalog = smartToolCatalog;
        this.personalContextService = personalContextService;
        this.ergonomicsService = ergonomicsService;
        this.extendedErgonomicsService = extendedErgonomicsService;

        registerAllTools();
    }

    /**
     * 获取已注册的全部原子工具定义（保持分组顺序）。
     *
     * @return 不可变工具定义列表。
     */
    public List<AiToolDefinition> listDefinitions() {
        return Collections.unmodifiableList(new ArrayList<AiToolDefinition>(definitions.values()));
    }

    /**
     * 按角色 Profile（{@code all / dev / qa / trade / readonly}）返回裁剪后的原子工具定义列表。
     *
     * @param profile 视图标识，为空或未知时回落 {@code all}。
     * @return 匹配的工具定义列表。
     */
    public List<AiToolDefinition> listDefinitionsByProfile(String profile) {
        String p = AiToolProfile.normalize(profile);
        if (AiToolProfile.isSmartFamily(p)) {
            List<String> order = AiToolProfile.PROFILE_SMART_READONLY.equals(p)
                ? AiSmartToolCatalog.SMART_READONLY_TOOL_ORDER
                : AiSmartToolCatalog.SMART_TOOL_ORDER;
            List<AiToolDefinition> smartList = new ArrayList<AiToolDefinition>();
            for (String name : order) {
                AiToolDefinition override = smartDefinitionOverrides.get(name);
                AiToolDefinition def = override != null ? override : findDefinition(name);
                if (def != null) {
                    smartList.add(def);
                }
            }
            return Collections.unmodifiableList(smartList);
        }
        if (AiToolProfile.PROFILE_ALL.equals(p)) {
            return listDefinitions();
        }
        List<AiToolDefinition> filtered = new ArrayList<AiToolDefinition>();
        for (AiToolDefinition def : definitions.values()) {
            if (AiToolProfile.matches(p, def)) {
                filtered.add(def);
            }
        }
        return Collections.unmodifiableList(filtered);
    }

    /**
     * 查找原始原子工具定义（不含 smart 覆盖，供构建 smart 视图对齐副本使用）。
     */
    AiToolDefinition findAtomicDefinition(String toolName) {
        return toolName == null ? null : definitions.get(toolName.trim());
    }

    /**
     * 按名称查找已注册工具定义（覆盖全部原子工具及 {@code smart} 聚合工具）。
     *
     * @param toolName 工具名。
     * @return 匹配的定义对象；未注册时返回 {@code null}。
     */
    public AiToolDefinition findDefinition(String toolName) {
        if (toolName == null) {
            return null;
        }
        String key = toolName.trim();
        AiToolDefinition def = definitions.get(key);
        return def != null ? def : smartDefinitions.get(key);
    }

    /**
     * 记录一次被拒绝的访问或调用尝试（如口令校验失败、总开关关闭、高危禁区拦截）。
     *
     * @param channelType 调用通道。
     * @param toolName 被拒工具名或端点。
     * @param clientIp 客户端 IP。
     * @param arguments 请求参数映射。
     * @param reason 拒绝原因摘要。
     * @return 落库后的审计记录主键。
     */
    public Long recordDeniedAudit(
        String channelType,
        String toolName,
        String clientIp,
        Map<String, Object> arguments,
        String reason
    ) {
        return insertAudit(channelType, toolName, clientIp, arguments, STATUS_DENIED, reason, 0L);
    }

    /**
     * 统一执行指定名称的 AI 原子工具，并强制写入审计记录。
     *
     * @param toolName 工具名。
     * @param rawArguments 入参键值映射，可为空。
     * @param channelType 调用通道（{@code MCP_HTTP} / {@code MCP_SSE} / {@code AI_CLI} / {@code AI_REST}）。
     * @param clientIp 调用方客户端 IP。
     * @return 包含执行结果、审计主键与耗时的统一返回包。
     */
    public AiToolExecutionResult execute(
        String toolName,
        Map<String, Object> rawArguments,
        String channelType,
        String clientIp
    ) {
        return execute(toolName, rawArguments, channelType, clientIp, AiToolProfile.PROFILE_ALL);
    }

    /**
     * 统一执行指定名称的 AI 工具（支持传入当前会话 {@code profile}，以对齐 {@code recoveryHint} 推荐工具名）。
     */
    public AiToolExecutionResult execute(
        String toolName,
        Map<String, Object> rawArguments,
        String channelType,
        String clientIp,
        String profile
    ) {
        String safeChannel = normalizeChannel(channelType);
        String safeName = toolName == null ? "" : toolName.trim();
        String safeProfile = AiToolProfile.normalize(profile);
        Map<String, Object> args = rawArguments == null
            ? Collections.<String, Object>emptyMap()
            : rawArguments;
        long startNanos = System.nanoTime();

        if (isHardDeniedName(safeName)) {
            String msg = "工具 [" + safeName + "] 触及安全红线（禁止 AI 修改全局营业日、全库日终、全局安全门禁或删库），已强制拒绝";
            Long auditId = insertAudit(safeChannel, safeName, clientIp, args, STATUS_DENIED, msg, 0L);
            return new AiToolExecutionResult(
                auditId, safeName, safeChannel, false, STATUS_DENIED, msg, 0L, null, "AI_HARD_DENY", msg
            );
        }

        ToolExecutor executor = executors.get(safeName);
        if (executor == null) {
            executor = smartExecutors.get(safeName);
        }
        if (executor == null) {
            String msg = "未注册的 AI 工具：" + safeName + "（可通过 GET /api/ai/tools 或 MCP tools/list 查看可用工具）";
            Long auditId = insertAudit(safeChannel, safeName, clientIp, args, STATUS_DENIED, msg, 0L);
            return new AiToolExecutionResult(
                auditId, safeName, safeChannel, false, STATUS_DENIED, msg, 0L, null, "AI_TOOL_NOT_FOUND", msg
            );
        }

        try {
            Object data = executor.invoke(args, safeChannel, clientIp);
            long elapsedMs = elapsedMs(startNanos);
            String summary = summarizeResult(safeName, args, data);
            Long auditId = insertAudit(safeChannel, safeName, clientIp, args, STATUS_SUCCESS, summary, elapsedMs);
            return new AiToolExecutionResult(
                auditId, safeName, safeChannel, true, STATUS_SUCCESS, summary, elapsedMs, data, null, null
            );
        } catch (ChaosValidationException ex) {
            long elapsedMs = elapsedMs(startNanos);
            String summary = ex.getCode() + ": " + ex.getMessage();
            Long auditId = insertAudit(safeChannel, safeName, clientIp, args, STATUS_ERROR, summary, elapsedMs);
            return new AiToolExecutionResult(
                auditId, safeName, safeChannel, false, STATUS_ERROR, summary, elapsedMs, null,
                ex.getCode(), ex.getMessage(), safeRecoveryHint(safeName, args, ex.getCode(), ex.getMessage(), safeProfile)
            );
        } catch (BusinessValidationException ex) {
            long elapsedMs = elapsedMs(startNanos);
            String summary = ex.getCode() + ": " + ex.getMessage();
            Long auditId = insertAudit(safeChannel, safeName, clientIp, args, STATUS_ERROR, summary, elapsedMs);
            return new AiToolExecutionResult(
                auditId, safeName, safeChannel, false, STATUS_ERROR, summary, elapsedMs, null,
                ex.getCode(), ex.getMessage(), safeRecoveryHint(safeName, args, ex.getCode(), ex.getMessage(), safeProfile)
            );
        } catch (ProtocolException ex) {
            long elapsedMs = elapsedMs(startNanos);
            String summary = ex.getCode() + ": " + ex.getMessage();
            Long auditId = insertAudit(safeChannel, safeName, clientIp, args, STATUS_ERROR, summary, elapsedMs);
            return new AiToolExecutionResult(
                auditId, safeName, safeChannel, false, STATUS_ERROR, summary, elapsedMs, null,
                ex.getCode(), ex.getMessage(), safeRecoveryHint(safeName, args, ex.getCode(), ex.getMessage(), safeProfile)
            );
        } catch (AiAccessException ex) {
            long elapsedMs = elapsedMs(startNanos);
            String status = ex.getHttpStatus() == HttpStatus.FORBIDDEN || ex.getHttpStatus() == HttpStatus.UNAUTHORIZED
                ? STATUS_DENIED
                : STATUS_ERROR;
            String summary = ex.getCode() + ": " + ex.getMessage();
            Long auditId = insertAudit(safeChannel, safeName, clientIp, args, status, summary, elapsedMs);
            Map<String, Object> hint = STATUS_DENIED.equals(status)
                ? null
                : safeRecoveryHint(safeName, args, ex.getCode(), ex.getMessage(), safeProfile);
            return new AiToolExecutionResult(
                auditId, safeName, safeChannel, false, status, summary, elapsedMs, null,
                ex.getCode(), ex.getMessage(), hint
            );
        } catch (Exception ex) {
            long elapsedMs = elapsedMs(startNanos);
            String msg = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
            String summary = "EXECUTION_ERROR: " + msg;
            Long auditId = insertAudit(safeChannel, safeName, clientIp, args, STATUS_ERROR, summary, elapsedMs);
            return new AiToolExecutionResult(
                auditId, safeName, safeChannel, false, STATUS_ERROR, summary, elapsedMs, null,
                "AI_TOOL_EXECUTION_ERROR", msg, safeRecoveryHint(safeName, args, "AI_TOOL_EXECUTION_ERROR", msg, safeProfile)
            );
        }
    }

    /**
     * 分页查询 AI 工具调用审计流。
     *
     * @param channelType 通道类型过滤条件。
     * @param toolName 工具名过滤条件。
     * @param resultStatus 执行状态过滤条件。
     * @param keyword 模糊关键字过滤条件。
     * @param page 0 起始页码。
     * @param size 每页条数（1..100）。
     * @return 包含 {@code items}、{@code total}、{@code page}、{@code size} 与 24 小时统计的结果映射。
     */
    public Map<String, Object> queryAudit(
        String channelType,
        String toolName,
        String resultStatus,
        String keyword,
        int page,
        int size
    ) {
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(size, 100));
        String ch = trimToEmpty(channelType);
        String tn = trimToEmpty(toolName);
        String st = trimToEmpty(resultStatus);
        String kw = trimToEmpty(keyword);
        long total = auditMapper.countAudit(ch, tn, st, kw);
        List<AiToolAuditRecord> items = total == 0
            ? Collections.<AiToolAuditRecord>emptyList()
            : auditMapper.findAuditPage(ch, tn, st, kw, safePage * safeSize, safeSize);
        LocalDateTime last24h = LocalDateTime.now(clock).minusHours(24);
        Map<String, Object> stats = new LinkedHashMap<String, Object>();
        stats.put("last24hTotal", auditMapper.countSince(last24h));
        stats.put("last24hSuccess", auditMapper.countStatusSince(last24h, STATUS_SUCCESS));
        stats.put("last24hError", auditMapper.countStatusSince(last24h, STATUS_ERROR));
        stats.put("last24hDenied", auditMapper.countStatusSince(last24h, STATUS_DENIED));

        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("items", items);
        out.put("total", total);
        out.put("page", safePage);
        out.put("size", safeSize);
        out.put("stats", stats);
        return out;
    }

    /**
     * 为任意目标（33 位 MsgId / 30 位票据包号 / 报文主键 / 协议失败主键）生成结构化诊断与 Markdown 报告。
     *
     * @param target 通用标识文本（自动识别 33 位报文标识、30 位包号或数字主键）。
     * @param messageInstanceId 可选报文数据库主键。
     * @param failureId 可选协议异常数据库主键。
     * @param packageNo 可选 30 位票据包号。
     * @param includeMarkdown 是否附带可直接复制给 DeepSeek 的 Markdown 诊断包。
     * @return 结构化根因诊断结果映射。
     */
    public Map<String, Object> diagnoseTarget(
        String target,
        Long messageInstanceId,
        Long failureId,
        String packageNo,
        boolean includeMarkdown
    ) {
        String cleanTarget = trimToEmpty(target);
        String resolvedBy = "UNKNOWN";
        Map<String, Object> trace = null;
        List<Map<String, Object>> failures = new ArrayList<Map<String, Object>>();
        List<Map<String, Object>> chaosEvents = new ArrayList<Map<String, Object>>();
        Map<String, Object> billSummary = null;
        String resolvedPackageNo = trimToEmpty(packageNo);
        Long resolvedMsgDbId = messageInstanceId;

        if (failureId != null) {
            resolvedBy = "PROTOCOL_FAILURE_ID";
            trace = messageTraceService.traceByProtocolFailureId(failureId);
            appendFailures(failures, "", "", "", failureId);
        } else if (resolvedMsgDbId != null) {
            resolvedBy = "MESSAGE_DB_ID";
            trace = messageTraceService.traceByMessageId(resolvedMsgDbId);
        } else if (!cleanTarget.isEmpty()) {
            MessageRecord byMsgId = messageMapper.findByMessageId(cleanTarget);
            if (byMsgId != null) {
                resolvedBy = "MESSAGE_ID";
                resolvedMsgDbId = byMsgId.getId();
                resolvedPackageNo = trimToEmpty(byMsgId.getBusinessPackageNo());
                trace = messageTraceService.traceByMessageId(byMsgId.getId());
                appendFailures(failures, cleanTarget, "", "", null);
            } else if (cleanTarget.matches("^[0-9]{10,40}$") && resolvedPackageNo.isEmpty()) {
                List<BillRecord> pkgBills = businessMapper.findBillsByPackageNo(cleanTarget);
                if (pkgBills != null && !pkgBills.isEmpty()) {
                    resolvedBy = "PACKAGE_NO";
                    resolvedPackageNo = cleanTarget;
                } else {
                    appendFailures(failures, cleanTarget, cleanTarget, "", null);
                    if (!failures.isEmpty()) {
                        resolvedBy = "PROTOCOL_FAILURE_MATCH";
                        Object firstId = failures.get(0).get("id");
                        if (firstId instanceof Number) {
                            trace = messageTraceService.traceByProtocolFailureId(((Number) firstId).longValue());
                        }
                    } else if (cleanTarget.length() <= 12) {
                        Long numericId = parseLong(cleanTarget);
                        if (numericId != null) {
                            MessageRecord byId = messageMapper.findById(numericId);
                            if (byId != null) {
                                resolvedBy = "MESSAGE_DB_ID";
                                resolvedMsgDbId = byId.getId();
                                resolvedPackageNo = trimToEmpty(byId.getBusinessPackageNo());
                                trace = messageTraceService.traceByMessageId(byId.getId());
                            }
                        }
                    }
                }
            }
        }

        if (!resolvedPackageNo.isEmpty()) {
            List<BillRecord> bills = businessMapper.findBillsByPackageNo(resolvedPackageNo);
            if (bills != null && !bills.isEmpty()) {
                BillRecord latest = bills.get(0);
                billSummary = summarizeBill(latest);
                if (trace == null) {
                    resolvedBy = "PACKAGE_NO";
                    List<MessageRecord> conv = messageMapper.findByPackageAndSubrangeCoverage(
                        latest.getPackageNo(),
                        latest.getId(),
                        latest.getRangeStartNo(),
                        latest.getRangeEndNo()
                    );
                    if (conv != null && !conv.isEmpty()) {
                        MessageRecord lastMsg = conv.get(conv.size() - 1);
                        resolvedMsgDbId = lastMsg.getId();
                        trace = messageTraceService.traceByMessageId(lastMsg.getId());
                    }
                }
            }
            appendFailures(failures, "", resolvedPackageNo, "", null);
            List<ChaosEventRecord> pkgChaos = chaosMapper.findEvents(
                null, null, null, null, resolvedPackageNo, null, 0, 20
            );
            appendChaosEvents(chaosEvents, pkgChaos);
        }

        if (resolvedMsgDbId != null && chaosEvents.isEmpty()) {
            List<ChaosEventRecord> msgChaos = chaosMapper.findEvents(
                null, null, null, null, null, resolvedMsgDbId, 0, 20
            );
            appendChaosEvents(chaosEvents, msgChaos);
        }

        Map<String, Object> chaosOverview = chaosEngineService.overview();
        List<Map<String, Object>> pendingApprovals = collectPendingApprovalsForPackage(resolvedPackageNo);
        List<Map<String, Object>> queuedClearings = collectQueuedClearingsForPackage(resolvedPackageNo);
        List<Map<String, Object>> downlinkOutbox = collectDownlinksForDiagnosis(resolvedPackageNo, cleanTarget);
        List<Map<String, Object>> channelGates = collectChannelGatesForDiagnosis(trace, downlinkOutbox, billSummary);
        List<String> rootCauseHints = buildRootCauseHints(
            trace, failures, chaosEvents, pendingApprovals, queuedClearings, downlinkOutbox, channelGates, resolvedBy
        );

        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("target", !cleanTarget.isEmpty() ? cleanTarget : (!resolvedPackageNo.isEmpty() ? resolvedPackageNo : String.valueOf(resolvedMsgDbId != null ? resolvedMsgDbId : failureId)));
        out.put("resolvedBy", resolvedBy);
        out.put("businessDate", businessDateService.currentDate().toString());
        out.put("activeChaosRuleCount", chaosOverview.get("activeRuleCount"));
        out.put("rootCauseHints", rootCauseHints);
        out.put("trace", trace);
        out.put("protocolFailures", failures);
        out.put("chaosEvents", chaosEvents);
        out.put("pendingApprovals", pendingApprovals);
        out.put("queuedClearings", queuedClearings);
        out.put("downlinkOutbox", downlinkOutbox);
        out.put("channelGateStatus", channelGates);
        out.put("billSummary", billSummary);
        if (includeMarkdown) {
            out.put("markdown", markdownBuilder.buildMarkdown(out));
        }
        return out;
    }

    // ==================== 注册全部 72 个统一原子工具 ====================

    private void registerAllTools() {
        registerEnvironmentAndAccessTools();
        registerBillAndGraphTools();
        registerMessageAndDiagnosisTools();
        registerTradeAndLedgerTools();
        registerScenarioAndTimeWarpTools();
        registerChaosAndProtocolTools();
        if (extendedToolRegistrar != null) {
            extendedToolRegistrar.registerAll(this);
        }
        if (smartToolCatalog != null) {
            smartToolCatalog.registerAll(this);
        }
    }

    /**
     * 供同包扩展注册器登记新增原子工具。
     *
     * @param definition 工具元数据定义。
     * @param executor 工具执行实现。
     */
    void registerTool(AiToolDefinition definition, ToolExecutor executor) {
        register(definition, executor);
    }

    /**
     * 供 {@link AiSmartToolCatalog} 注册高内聚聚合工具（独立于 76 个原始原子工具集，按需在 {@code profile=smart} 暴露，且随时支持按名直调）。
     */
    void registerSmartTool(AiToolDefinition definition, ToolExecutor executor) {
        smartDefinitions.put(definition.getName(), definition);
        smartExecutors.put(definition.getName(), executor);
    }

    /**
     * 为 {@code smart} / {@code smart-readonly} 视图注册旗舰原子工具的精简或描述对齐版定义（不改动底层原子工具）。
     */
    void registerSmartDefinitionOverride(AiToolDefinition definition) {
        if (definition != null) {
            smartDefinitionOverrides.put(definition.getName(), definition);
        }
    }

    /**
     * 供同包聚合门面内部委派执行底层原子工具（不重复写入二次审计日志）。
     */
    Object invokeInternal(String toolName, Map<String, Object> args, String channelType, String clientIp) {
        ToolExecutor executor = executors.get(toolName);
        if (executor == null) {
            throw new AiAccessException(HttpStatus.NOT_FOUND, "AI_TOOL_NOT_FOUND", "底层原子工具不存在：" + toolName);
        }
        return executor.invoke(args == null ? Collections.<String, Object>emptyMap() : args, channelType, clientIp);
    }

    private void registerEnvironmentAndAccessTools() {
        register(
            new AiToolDefinition(
                "cpes_get_environment_overview",
                "获取模拟器环境全景概览",
                CAT_ENV,
                "环境与门禁",
                AiToolDefinition.ACCESS_READ,
                "获取当前运行环境名称、票交所营业日、系统状态（SS00/SS01）、三级安全门禁开关、活跃混沌规则数、系统资源指标、已报备外部渠道与可用企业主体摘要。",
                "只读安全，无副作用",
                "overview",
                AiToolSchemaBuilder.object()
                    .boolProp("includeMetrics", "是否附带 JVM/数据库连接池资源指标，默认 true", false)
                    .build(),
                AiToolSchemaBuilder.example("includeMetrics", true)
            ),
            (args, ch, ip) -> {
                Map<String, Object> onboarding = onboardingController.onboarding();
                Map<String, Object> out = new LinkedHashMap<String, Object>(onboarding);
                out.put("chaosOverview", chaosEngineService.overview());
                out.put("messageDashboard", messageAdminController.dashboard());
                if (boolArg(args, "includeMetrics", true)) {
                    out.put("systemMetrics", systemMetricsService.snapshot());
                }
                return out;
            }
        );

        register(
            new AiToolDefinition(
                "cpes_check_channel_readiness",
                "渠道三级门禁与下行路由体检",
                CAT_ENV,
                "环境与门禁",
                AiToolDefinition.ACCESS_READ,
                "对指定 6 位外部渠道执行完整接入体检：检查 CCM.013 证书绑定、CCM.005 登录会话、PKM.003 公钥登记、CCM.014 故障状态、有效下行回调地址及 V64 智能分流覆盖情况。",
                "只读体检，不触发网络探针外呼或状态变更",
                "check-channel -Channel 100001",
                AiToolSchemaBuilder.object()
                    .stringProp("channelCode", "6 位业务办理渠道代码；为空时返回全部已报备外部渠道体检结果", false)
                    .build(),
                AiToolSchemaBuilder.example("channelCode", "100001")
            ),
            (args, ch, ip) -> {
                String channelCode = trimToEmpty(strArg(args, "channelCode"));
                Map<String, Object> onboarding = onboardingController.onboarding();
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> channels = (List<Map<String, Object>>) onboarding.get("externalChannels");
                List<Map<String, Object>> matched = new ArrayList<Map<String, Object>>();
                if (channels != null) {
                    for (Map<String, Object> item : channels) {
                        if (channelCode.isEmpty() || channelCode.equals(String.valueOf(item.get("channelCode")))) {
                            matched.add(item);
                        }
                    }
                }
                Map<String, Object> out = new LinkedHashMap<String, Object>();
                out.put("channelCode", channelCode.isEmpty() ? "ALL" : channelCode);
                out.put("businessDate", onboarding.get("businessDate"));
                out.put("systemStatus", onboarding.get("systemStatus"));
                out.put("gates", onboarding.get("gates"));
                out.put("channels", matched);
                out.put("found", !matched.isEmpty());
                return out;
            }
        );

        register(
            new AiToolDefinition(
                "cpes_query_subjects",
                "查询业务主体与账户主数据",
                CAT_ENV,
                "环境与门禁",
                AiToolDefinition.ACCESS_READ,
                "按维度结构化查询已报备的业务办理渠道、直连金融机构、企业客户、票据账户、结算账户、交易员、承接关系、主动管理账户(activeManagementAccounts)与信用查询记录(creditQueries)，支持按渠道号、关键字与分页筛选，或传 enterpriseId 查单户完整档案。",
                "只读查询，自动限制单次返回规模避免上下文溢出",
                "query-subjects -Scope enterprises -Channel 100001",
                AiToolSchemaBuilder.object()
                    .enumProp(
                        "scope",
                        "查询维度：summary(总览)/channels/branches/enterprises/ticketAccounts/settlementAccounts/traders/relations/activeManagementAccounts/creditQueries",
                        AiToolSchemaBuilder.enums("summary", "channels", "branches", "enterprises", "ticketAccounts", "settlementAccounts", "traders", "relations", "activeManagementAccounts", "creditQueries"),
                        false
                    )
                    .stringProp("channelCode", "可选 6 位渠道号精确过滤", false)
                    .stringProp("keyword", "可选名称、代码、社会信用代码或账号关键字结构化匹配", false)
                    .intProp("enterpriseId", "可选企业主数据主键；传入时直接返回该企业完整详情（含账户与最近变更事件）", false)
                    .intProp("page", "页码，从 0 开始，默认 0", false)
                    .intProp("limit", "每页最多返回条数（1~100，默认 30）", false)
                    .build(),
                AiToolSchemaBuilder.example("scope", "enterprises", "limit", 20)
            ),
            (args, ch, ip) -> {
                Long enterpriseId = longArg(args, "enterpriseId");
                if (enterpriseId != null) {
                    Map<String, Object> detail = businessSubjectQueryService.enterpriseDetail(enterpriseId);
                    if (detail.isEmpty()) {
                        throw new AiAccessException(HttpStatus.NOT_FOUND, "ENTERPRISE_NOT_FOUND", "企业主数据不存在 #" + enterpriseId);
                    }
                    return detail;
                }
                String scope = trimToEmpty(strArg(args, "scope"));
                if (scope.isEmpty()) {
                    scope = "summary";
                }
                String channelCode = trimToEmpty(strArg(args, "channelCode"));
                String keyword = trimToEmpty(strArg(args, "keyword")).toLowerCase(Locale.ROOT);
                int page = Math.max(0, intArg(args, "page", 0));
                int limit = clamp(intArg(args, "limit", 30), 1, 100);

                Map<String, Object> out = new LinkedHashMap<String, Object>();
                out.put("scope", scope);
                out.put("page", page);
                out.put("limit", limit);
                if ("summary".equalsIgnoreCase(scope) || "channels".equalsIgnoreCase(scope)) {
                    out.put("channels", filterStructuredPage(businessSubjectMapper.findChannels(), channelCode, keyword, page, limit));
                }
                if ("summary".equalsIgnoreCase(scope) || "branches".equalsIgnoreCase(scope)) {
                    out.put("branches", filterStructuredPage(businessSubjectMapper.findBranches(), channelCode, keyword, page, limit));
                }
                if ("summary".equalsIgnoreCase(scope) || "enterprises".equalsIgnoreCase(scope)) {
                    out.put("enterprises", filterStructuredPage(businessSubjectMapper.findEnterprises(), channelCode, keyword, page, limit));
                }
                if ("ticketAccounts".equalsIgnoreCase(scope)) {
                    out.put("ticketAccounts", filterStructuredPage(businessSubjectMapper.findTicketAccounts(), channelCode, keyword, page, limit));
                }
                if ("settlementAccounts".equalsIgnoreCase(scope)) {
                    out.put("settlementAccounts", filterStructuredPage(businessSubjectMapper.findSettlementAccounts(), channelCode, keyword, page, limit));
                }
                if ("traders".equalsIgnoreCase(scope)) {
                    out.put("traders", filterStructuredPage(businessSubjectMapper.findTraders(), channelCode, keyword, page, limit));
                }
                if ("relations".equalsIgnoreCase(scope)) {
                    out.put("relations", filterStructuredPage(businessSubjectMapper.findBranchRelations(), channelCode, keyword, page, limit));
                }
                if ("activeManagementAccounts".equalsIgnoreCase(scope)) {
                    out.put("activeManagementAccounts", filterStructuredPage(businessSubjectMapper.findActiveManagementAccounts(), channelCode, keyword, page, limit));
                }
                if ("creditQueries".equalsIgnoreCase(scope)) {
                    out.put("creditQueries", filterStructuredPage(businessSubjectMapper.findCreditQueries(), channelCode, keyword, page, limit));
                }
                return out;
            }
        );

        register(
            new AiToolDefinition(
                "cpes_query_security_and_public_control",
                "查询安全密钥、证书与公共控制记录",
                CAT_ENV,
                "环境与门禁",
                AiToolDefinition.ACCESS_READ,
                "只读查询 PKM 系统加密/签名公钥、渠道公钥登记台账、CCM.013 渠道数字证书绑定、公共控制目标渠道运行/登录态以及最近 CCM 报文发送记录。",
                "只读安全；不暴露禁用配置外的敏感操作，不主动下发 CCM 通知",
                "call cpes_query_security_and_public_control '{\"scope\":\"all\"}'",
                AiToolSchemaBuilder.object()
                    .enumProp("scope", "查询范围：all(全部)/pkm(安全密钥与证书)/ccmTargets(渠道会话与故障态)/ccmMessages(公共控制发送记录)", AiToolSchemaBuilder.enums("all", "pkm", "ccmTargets", "ccmMessages"), false)
                    .stringProp("messageCode", "按 CCM 报文号筛选公共控制记录，如 CCM.007.002", false)
                    .stringProp("keyword", "公共控制记录关键字", false)
                    .intProp("page", "页码，默认 0", false)
                    .intProp("size", "每页条数，默认 15", false)
                    .build(),
                AiToolSchemaBuilder.example("scope", "all", "size", 10)
            ),
            (args, ch, ip) -> {
                String scope = trimToEmpty(strArg(args, "scope"));
                if (scope.isEmpty()) {
                    scope = "all";
                }
                Map<String, Object> out = new LinkedHashMap<String, Object>();
                if ("all".equalsIgnoreCase(scope) || "pkm".equalsIgnoreCase(scope)) {
                    out.put("pkmOverview", pkmAdminController.overview());
                }
                if ("all".equalsIgnoreCase(scope) || "ccmTargets".equalsIgnoreCase(scope)) {
                    out.put("publicControlTargets", publicControlController.targets());
                }
                if ("all".equalsIgnoreCase(scope) || "ccmMessages".equalsIgnoreCase(scope)) {
                    int page = Math.max(0, intArg(args, "page", 0));
                    int size = clamp(intArg(args, "size", 15), 10, 50);
                    out.put("publicControlMessages", publicControlController.messages(
                        page, size, strArg(args, "messageCode"), null, strArg(args, "keyword")
                    ));
                }
                return out;
            }
        );

        register(
            new AiToolDefinition(
                "cpes_query_response_policies",
                "查询默认应答策略与人工审批待办",
                CAT_ENV,
                "环境与门禁",
                AiToolDefinition.ACCESS_READ,
                "只读查询虚拟机构自动应答总开关、17 项业务默认应答策略配置，以及当前挂起等待人工签收的待办列表（sim_approval_task）。",
                "只读查询，禁止 AI 修改全局应答策略",
                "call cpes_query_response_policies '{}'",
                AiToolSchemaBuilder.object().build(),
                AiToolSchemaBuilder.example()
            ),
            (args, ch, ip) -> {
                Map<String, Object> out = new LinkedHashMap<String, Object>();
                out.put("globalPolicy", responsePolicyService.global());
                out.put("policies", responsePolicyService.list());
                out.put("pendingApprovals", manualApprovalService.pending());
                return out;
            }
        );

        register(
            new AiToolDefinition(
                "cpes_decide_manual_approval",
                "审批虚拟机构人工待办任务",
                CAT_ENV,
                "环境与门禁",
                AiToolDefinition.ACCESS_CONTROLLED_WRITE,
                "对挂起中的虚拟机构人工应答待办（taskId，来自 cpes_query_response_policies）执行同意签收、拒绝签收或撤销操作，驱动真实应答报文流转。",
                "受控写操作，仅允许处理已挂起待办并走真实应答状态机",
                "call cpes_decide_manual_approval '{\"taskId\":1,\"action\":\"APPROVE\"}'",
                AiToolSchemaBuilder.object()
                    .intProp("taskId", "待办主键 ID（必填）", true)
                    .enumProp("action", "动作：APPROVE(同意签收) / REJECT(拒绝签收) / CANCEL(撤销待办)", AiToolSchemaBuilder.enums("APPROVE", "REJECT", "CANCEL"), true)
                    .stringProp("note", "可选审批备注", false)
                    .build(),
                AiToolSchemaBuilder.example("taskId", 1, "action", "APPROVE", "note", "AI 联调自动签收")
            ),
            (args, ch, ip) -> {
                Long taskId = requireLong(args, "taskId", "待办任务 ID");
                String action = requireString(args, "action", "审批动作").toUpperCase(Locale.ROOT);
                String note = trimToEmpty(strArg(args, "note"));
                if ("CANCEL".equals(action)) {
                    return manualApprovalService.cancel(taskId, note.isEmpty() ? "AI 取消待办" : note);
                }
                if ("APPROVE".equals(action) || "REJECT".equals(action)) {
                    return manualApprovalService.decide(taskId, "APPROVE".equals(action), note);
                }
                throw new AiAccessException(HttpStatus.BAD_REQUEST, "INVALID_APPROVAL_ACTION", "action 仅支持 APPROVE / REJECT / CANCEL");
            }
        );
    }

    private void registerBillAndGraphTools() {
        register(
            new AiToolDefinition(
                "cpes_query_bills",
                "多条件分页查询票据台账",
                CAT_BILLS,
                "票据与图谱",
                AiToolDefinition.ACCESS_READ,
                "按票据包号、票据种类(AC01/AC02)、票据状态、流通状态、出票人/承兑人/持票人名称、子票区间、限制标记（FROZEN/STOP_PAYMENT/OVERDUE/SETTLED/NON_TRANSFERABLE/HAS_RISK/BACK_ENDORSED）与到期日范围分页查询票据主档与统计。",
                "只读分页查询",
                "query-bills -PackageNo 6100... -BillStatus 已收票",
                AiToolSchemaBuilder.object()
                    .stringProp("packageNo", "30 位票据包号（支持片段模糊匹配）", false)
                    .enumProp("billType", "票据种类：AC01(银票/财票) / AC02(商票)", AiToolSchemaBuilder.enums("AC01", "AC02"), false)
                    .stringProp("billStatus", "票据状态，如 已出票 / 已承兑 / 已收票 / 已到期 / 已结清 / 已终止", false)
                    .stringProp("circulationFlag", "流通状态，如 可流通 / 待收票 / 处理中 / 已质押 / 追索中 / 已结束", false)
                    .stringProp("drawerName", "出票人名称关键字", false)
                    .stringProp("acceptorName", "承兑人名称关键字", false)
                    .stringProp("currentHolderName", "当前持票人名称关键字", false)
                    .intProp("subrangeStart", "子票起始序号下限", false)
                    .intProp("subrangeEnd", "子票截止序号上限", false)
                    .enumProp("restriction", "限制/特殊状态快捷筛选", AiToolSchemaBuilder.enums("FROZEN", "STOP_PAYMENT", "OVERDUE", "SETTLED", "NON_TRANSFERABLE", "NON_SPLITTABLE", "HAS_RISK", "BACK_ENDORSED"), false)
                    .stringProp("dueDateFrom", "到期日起（yyyy-MM-dd）", false)
                    .stringProp("dueDateTo", "到期日止（yyyy-MM-dd）", false)
                    .intProp("page", "页码，从 0 开始，默认 0", false)
                    .intProp("size", "每页条数（1~100，默认 20）", false)
                    .build(),
                AiToolSchemaBuilder.example("billStatus", "已收票", "page", 0, "size", 10)
            ),
            (args, ch, ip) -> {
                Map<String, Object> pageResult = new LinkedHashMap<String, Object>(billAdminController.page(
                    Math.max(0, intArg(args, "page", 0)),
                    clamp(intArg(args, "size", 20), 1, 100),
                    trimToEmpty(strArg(args, "packageNo")),
                    trimToEmpty(strArg(args, "billType")),
                    trimToEmpty(strArg(args, "billStatus")),
                    trimToEmpty(strArg(args, "circulationFlag")),
                    trimToEmpty(strArg(args, "drawerName")),
                    trimToEmpty(strArg(args, "acceptorName")),
                    trimToEmpty(strArg(args, "currentHolderName")),
                    longArg(args, "subrangeStart"),
                    longArg(args, "subrangeEnd"),
                    "",
                    null,
                    null,
                    trimToEmpty(strArg(args, "restriction")),
                    trimToEmpty(strArg(args, "dueDateFrom")),
                    trimToEmpty(strArg(args, "dueDateTo"))
                ));
                pageResult.put("_aiTip", AiExtendedErgonomicsService.QUERY_BILLS_AI_TIP);
                return pageResult;
            }
        );

        register(
            new AiToolDefinition(
                "cpes_inspect_bill",
                "深度透视单张票据或整包状态与对话链",
                CAT_BILLS,
                "票据与图谱",
                AiToolDefinition.ACCESS_READ,
                "按 billId 或 30 位 packageNo 深入查看票据完整主档、同包拆分子票、最新持票人、覆盖区间的报文对话链摘要与可用后续业务建议。面对多次拆包大包建议传 compact=true 或限制 maxConversation 节省上下文 Token。",
                "只读深度查询",
                "inspect-bill -PackageNo 6100...",
                AiToolSchemaBuilder.object()
                    .intProp("billId", "票据主档 ID（与 packageNo 二选一）", false)
                    .stringProp("packageNo", "30 位票据包号（与 billId 二选一）", false)
                    .boolProp("compact", "精简模式：为 true 时默认省略全包明细、全量对话链与谱系树，仅返回主档与动作建议（默认 false）", false)
                    .boolProp("includePackageBills", "是否附带同包全部拆分子票列表（compact=false 时默认 true）", false)
                    .boolProp("includeConversation", "是否附带关联报文对话链（compact=false 时默认 true）", false)
                    .intProp("maxConversation", "对话链最多返回最近条数（1~200，默认 50）", false)
                    .boolProp("includeActionHints", "是否附带结构化后续动作模板，默认 true", false)
                    .boolProp("includeGenealogy", "是否附带子票基因谱系摘要（compact=false 时默认 true）", false)
                    .build(),
                AiToolSchemaBuilder.example("billId", 1, "compact", false)
            ),
            (args, ch, ip) -> {
                BillRecord target = resolveTargetBill(args);
                boolean compact = boolArg(args, "compact", false);
                boolean includePkgBills = boolArg(args, "includePackageBills", !compact);
                boolean includeConv = boolArg(args, "includeConversation", !compact);
                boolean includeActionHints = boolArg(args, "includeActionHints", true);
                boolean includeGenealogy = boolArg(args, "includeGenealogy", !compact);
                int maxConv = clamp(intArg(args, "maxConversation", 50), 1, 200);

                List<BillRecord> siblingBills = businessMapper.findBillsByPackageNo(target.getPackageNo());
                List<MessageRecord> conversation = messageMapper.findByPackageAndSubrangeCoverage(
                    target.getPackageNo(),
                    target.getId(),
                    target.getRangeStartNo(),
                    target.getRangeEndNo()
                );
                Map<String, Object> out = new LinkedHashMap<String, Object>();
                out.put("compact", compact);
                out.put("bill", target);
                out.put("packageBillCount", siblingBills == null ? 0 : siblingBills.size());
                if (includePkgBills) {
                    out.put("packageBills", siblingBills == null ? Collections.emptyList() : siblingBills);
                }
                int convCount = conversation == null ? 0 : conversation.size();
                out.put("conversationCount", convCount);
                if (includeConv) {
                    if (conversation == null || conversation.isEmpty()) {
                        out.put("conversation", Collections.emptyList());
                    } else if (conversation.size() > maxConv) {
                        out.put("conversationTruncated", true);
                        out.put("conversation", new ArrayList<MessageRecord>(conversation.subList(conversation.size() - maxConv, conversation.size())));
                    } else {
                        out.put("conversation", conversation);
                    }
                }
                out.put("availableNextActions", suggestNextActions(target));
                if (includeActionHints) {
                    out.put("actionHints", ergonomicsService.buildBillActionHints(target));
                }
                if (includeGenealogy) {
                    out.put("genealogy", billGenealogyService.loadGenealogy(target.getId()));
                }
                return out;
            }
        );

        register(
            new AiToolDefinition(
                "cpes_get_bill_circulation_graph",
                "获取票据血缘流转星图与基因谱系",
                CAT_BILLS,
                "票据与图谱",
                AiToolDefinition.ACCESS_READ,
                "查询指定票据的单向血缘流转图谱（SUB_BILL 单子票含父代血缘，或 PACKAGE 全包拆分子票星图）及子票基因树，或按成交单号 dealId 查询交易流转图谱。",
                "只读图谱查询",
                "call cpes_get_bill_circulation_graph '{\"billId\":1,\"scope\":\"PACKAGE\"}'",
                AiToolSchemaBuilder.object()
                    .intProp("billId", "票据主键 ID（与 packageNo/dealId 任选其一）", false)
                    .stringProp("packageNo", "30 位票据包号", false)
                    .stringProp("dealId", "可选交易成交单编号（优先查交易流转图谱）", false)
                    .enumProp("scope", "图谱范围：SUB_BILL(单子票) / PACKAGE(全包星图，默认)", AiToolSchemaBuilder.enums("SUB_BILL", "PACKAGE"), false)
                    .build(),
                AiToolSchemaBuilder.example("billId", 1, "scope", "PACKAGE")
            ),
            (args, ch, ip) -> {
                String dealId = trimToEmpty(strArg(args, "dealId"));
                if (!dealId.isEmpty()) {
                    Map<String, Object> graph = billCirculationGraphService.buildForTradeDeal(dealId);
                    if (graph == null) {
                        throw new AiAccessException(HttpStatus.NOT_FOUND, "TRADE_DEAL_NOT_FOUND", "未找到交易成交单：" + dealId);
                    }
                    return graph;
                }
                BillRecord target = resolveTargetBill(args);
                String scope = trimToEmpty(strArg(args, "scope"));
                if (scope.isEmpty()) {
                    scope = "PACKAGE";
                }
                Map<String, Object> out = new LinkedHashMap<String, Object>();
                out.put("billId", target.getId());
                out.put("packageNo", target.getPackageNo());
                out.put("scope", scope);
                out.put("circulationGraph", billCirculationGraphService.buildForBill(target.getId(), scope));
                out.put("genealogy", billGenealogyService.loadGenealogy(target.getId()));
                return out;
            }
        );

        register(
            new AiToolDefinition(
                "cpes_get_bill_specimen",
                "获取票据正背面仿真票样数据",
                CAT_BILLS,
                "票据与图谱",
                AiToolDefinition.ACCESS_READ,
                "组装指定票据的标准电子商业汇票正面要素与背面历史流转记载（出票/承兑/背书/保证/质押/贴现/贸易背景摘要）。",
                "只读票样查询",
                "call cpes_get_bill_specimen '{\"billId\":1}'",
                AiToolSchemaBuilder.object()
                    .intProp("billId", "票据主键 ID（与 packageNo 二选一）", false)
                    .stringProp("packageNo", "30 位票据包号（与 billId 二选一）", false)
                    .build(),
                AiToolSchemaBuilder.example("billId", 1)
            ),
            (args, ch, ip) -> {
                BillRecord target = resolveTargetBill(args);
                Map<String, Object> specimen = billSpecimenService.loadSpecimen(target.getId());
                if (specimen == null) {
                    throw new AiAccessException(HttpStatus.NOT_FOUND, "BILL_SPECIMEN_NOT_FOUND", "无法组装票样 #" + target.getId());
                }
                return specimen;
            }
        );

        register(
            new AiToolDefinition(
                "cpes_get_recourse_liability_map",
                "获取追索权连带责任地图（含拒付预演）",
                CAT_BILLS,
                "票据与图谱",
                AiToolDefinition.ACCESS_READ,
                "解析指定票据的追索权连带责任地图（同时支持已拒付实战模式与未拒付预演模式），列出全部可追索连带前手、被排除主体及保证/质押/OP01/再追索规则解释。",
                "只读分析，不产生任何追索记录",
                "call cpes_get_recourse_liability_map '{\"billId\":1}'",
                AiToolSchemaBuilder.object()
                    .intProp("billId", "票据主键 ID（与 packageNo 二选一）", false)
                    .stringProp("packageNo", "30 位票据包号（与 billId 二选一）", false)
                    .build(),
                AiToolSchemaBuilder.example("billId", 1)
            ),
            (args, ch, ip) -> {
                BillRecord target = resolveTargetBill(args);
                Map<String, Object> map = recourseLiabilityMapService.buildForBill(target.getId());
                if (map == null) {
                    throw new AiAccessException(HttpStatus.NOT_FOUND, "RECOURSE_MAP_NOT_FOUND", "无法构建追索责任地图 #" + target.getId());
                }
                return map;
            }
        );

        register(
            new AiToolDefinition(
                "cpes_query_recourses",
                "查询追索台账、责任链与清偿记录",
                CAT_BILLS,
                "票据与图谱",
                AiToolDefinition.ACCESS_READ,
                "查询最近的追索通知、连带责任链与清偿/再追索记录，支持按票据包号过滤。",
                "只读查询",
                "call cpes_query_recourses '{\"limit\":20}'",
                AiToolSchemaBuilder.object()
                    .stringProp("packageNo", "可选 30 位票据包号精确过滤", false)
                    .intProp("limit", "返回条数上限（1~100，默认 20）", false)
                    .build(),
                AiToolSchemaBuilder.example("limit", 20)
            ),
            (args, ch, ip) -> {
                int limit = clamp(intArg(args, "limit", 20), 1, 100);
                Map<String, Object> ledger = recourseAdminController.ledger(limit);
                String packageNo = trimToEmpty(strArg(args, "packageNo"));
                if (packageNo.isEmpty()) {
                    return ledger;
                }
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> rows = (List<Map<String, Object>>) ledger.get("recourses");
                List<Map<String, Object>> filtered = new ArrayList<Map<String, Object>>();
                if (rows != null) {
                    for (Map<String, Object> row : rows) {
                        Object rec = row.get("recourse");
                        if (rec != null && String.valueOf(rec).contains(packageNo)) {
                            filtered.add(row);
                        }
                    }
                }
                Map<String, Object> out = new LinkedHashMap<String, Object>();
                out.put("packageNo", packageNo);
                out.put("recourses", filtered);
                return out;
            }
        );

        register(
            new AiToolDefinition(
                "cpes_query_business_initiation_candidates",
                "一步筹备票据业务发起候选与可直接调用参数",
                CAT_BILLS,
                "票据与图谱",
                AiToolDefinition.ACCESS_READ,
                "发起单步票据业务（如贴现 DISCOUNT、背书 ENDORSEMENT、质押 PLEDGE、提示付款 PROMPT_PAYMENT 等）前的推荐第一步：传入 businessCode 即可一步返回角色校验规则（roleGuide）、当前可办票据及每张票对应的准确发起账号（企业票据账号 vs 金融机构 9 位代码）、已过滤资格的合法接收方候选（receivers），以及可直接原样传给 cpes_initiate_business 的 readyToCallArguments 模板。",
                "只读候选查询",
                "call cpes_query_business_initiation_candidates '{\"businessCode\":\"DISCOUNT\"}'",
                AiToolSchemaBuilder.object()
                    .enumProp(
                        "businessCode",
                        "可选业务代码；不传则返回全部 16 项业务目录",
                        AiToolSchemaBuilder.enums(
                            "ISSUE", "THREE_IN_ONE", "ACCEPTANCE", "COLLECTION", "ENDORSEMENT",
                            "DISCOUNT", "PLEDGE", "PLEDGE_RELEASE", "PROMPT_PAYMENT", "ACTIVE_PAYMENT",
                            "RECOURSE_NOTICE", "RECOURSE_SETTLEMENT", "GENERAL_CANCEL",
                            "BILL_WITHDRAW", "TRANSFERABILITY_REVOKE", "BILL_FREEZE"
                        ),
                        false
                    )
                    .stringProp("channelCode", "可选发起账户 6 位渠道号过滤", false)
                    .stringProp("participantCode", "可选发起账户代码过滤（企业填票据账号，机构填 9 位参与者代码）", false)
                    .intProp("billId", "可选票据 ID，用于精准返回该票据的发起账号、接收方候选与 readyToCallArguments", false)
                    .stringProp("packageNo", "可选 30 位票据包号（可替代 billId 精准定位候选）", false)
                    .intProp("limit", "最多返回可办票据与账户条数（1~50，默认 15）", false)
                    .boolProp("includeCatalog", "是否同时附带全部 16 项业务目录（传 businessCode 时默认 false 以节省上下文）", false)
                    .build(),
                AiToolSchemaBuilder.example("businessCode", "DISCOUNT")
            ),
            (args, ch, ip) -> ergonomicsService.queryBusinessInitiationCandidates(args)
        );

        register(
            new AiToolDefinition(
                "cpes_initiate_business",
                "通过标准协议发起单步票据业务（支持按票自动推导账号）",
                CAT_BILLS,
                "票据与图谱",
                AiToolDefinition.ACCESS_CONTROLLED_WRITE,
                "调用真实业务发起服务组装标准上行 CPES XML 并走统一入站 XSD/状态机执行单步业务（背书、贴现、质押、解质押、提示付款、追索、撤票、冻结等）。【防呆增强】1) 非出票业务只要传 billId（或 packageNo），可省略 initiatorChannelCode/initiatorParticipantCode，系统自动反推持票企业票据账号/质权人/承兑人（若误传 9 位托管行号也会自动修正为企业票据账号）；2) 贴现 DISCOUNT 的接收方须为银行/财务公司 9 位机构代码，背书/质押接收方须为企业票据账号；未指定对手方时可传 autoSelectReceiver=true 或 receiverKeyword 模糊匹配；3) 若报错，请直接读取返回体中的 recoveryHint 修正重试。",
                "受控写操作，100% 经过标准 XSD、权属、金额与主体资格校验",
                "call cpes_initiate_business '{\"businessCode\":\"DISCOUNT\",\"billId\":1,\"autoSelectReceiver\":true,\"discountRate\":0.025}'",
                AiToolSchemaBuilder.object()
                    .enumProp(
                        "businessCode",
                        "业务代码（必填，16 项标准票据业务）",
                        AiToolSchemaBuilder.enums(
                            "ISSUE", "THREE_IN_ONE", "ACCEPTANCE", "COLLECTION", "ENDORSEMENT",
                            "DISCOUNT", "PLEDGE", "PLEDGE_RELEASE", "PROMPT_PAYMENT", "ACTIVE_PAYMENT",
                            "RECOURSE_NOTICE", "RECOURSE_SETTLEMENT", "GENERAL_CANCEL",
                            "BILL_WITHDRAW", "TRANSFERABILITY_REVOKE", "BILL_FREEZE"
                        ),
                        true
                    )
                    .intProp("billId", "目标票据 ID（除 ISSUE/THREE_IN_ONE 外推荐传入；传入后可自动推导发起账号，也可改传 packageNo）", false)
                    .stringProp("packageNo", "可选 30 位票据包号（未传 billId 时可自动定位包下可办子票）", false)
                    .stringProp("initiatorChannelCode", "发起账户 6 位渠道号（除出票外可省略，由 billId 自动推导）", false)
                    .stringProp("initiatorParticipantCode", "发起账户代码（注意：企业持票人须填票据账号 currentHolderParticipantIdentifier 而非 9 位行号；除出票外可省略由 billId 自动推导）", false)
                    .stringProp("receiverChannelCode", "接收方 6 位渠道号（可选；仅传 receiverParticipantCode 时可自动补全，或传 autoSelectReceiver=true 自动挑选）", false)
                    .stringProp("receiverParticipantCode", "接收方代码（贴现 DISCOUNT 与出票承兑人须填银行/财务公司 9 位机构代码；背书/质押须填企业票据账号；固定接收方业务可省略）", false)
                    .stringProp("receiverKeyword", "可选接收方名称或代码关键字（如「银行」「财司」「B公司」），自动在合法候选中匹配", false)
                    .boolProp("autoSelectReceiver", "可选：为 true 且未指定接收方时，从该业务合法候选中自动择优选取默认接收方（优先内部虚拟机构）", false)
                    .stringProp("payeeChannelCode", "收款人 6 位渠道号（仅出票 ISSUE/THREE_IN_ONE 场景）", false)
                    .stringProp("payeeParticipantCode", "收款人企业票据账号（仅出票场景，AC01 须与出票人不同企业）", false)
                    .numberProp("amount", "金额（元），拆包或出票时填写", false)
                    .stringProp("dueDate", "到期日（yyyy-MM-dd，出票时填写）", false)
                    .stringProp("splitFlag", "是否可拆分：1/0", false)
                    .stringProp("transferabilityMark", "不得转让标记：EM00/EM01", false)
                    .numberProp("discountRate", "贴现年利率（小数，如 0.025，默认 0.02）", false)
                    .stringProp("settlementMode", "结算方式：ST01(DVP) / ST02(FOP)", false)
                    .stringProp("businessCategory", "业务类别（如追索 BC14 拒付追索 / BC15 非拒付追索）", false)
                    .stringProp("originalMessageId", "原报文标识（通用撤销/追索清偿时填写；传 billId 时也可自动关联）", false)
                    .stringProp("freezeAction", "冻结动作（BILL_FREEZE 场景：ST01 冻结 / ST02 解冻）", false)
                    .stringProp("businessDate", "可选业务日期（yyyy-MM-dd，留空默认当前营业日）", false)
                    .stringProp("note", "业务备注", false)
                    .boolProp("dryRun", "可选：为 true 时仅执行账号推导与参数回显，不发送真实报文", false)
                    .build(),
                AiToolSchemaBuilder.example("businessCode", "DISCOUNT", "billId", 1, "autoSelectReceiver", true, "discountRate", 0.025)
            ),
            (args, ch, ip) -> ergonomicsService.resolveAndExecuteBusinessInitiation(args)
        );
    }

    private void registerMessageAndDiagnosisTools() {
        register(
            new AiToolDefinition(
                "cpes_query_messages",
                "全维度分页查询报文台账",
                CAT_MESSAGES,
                "报文与诊断",
                AiToolDefinition.ACCESS_READ,
                "按报文号（支持宽容简写如 nes006）、原报文号、票据包号、子票区间、33 位 MsgId/OrgnlMsgId、渠道号、方向(U/D/B)、处理状态、发送状态、投递地址、路由命中级别与日期区间分页查询报文。",
                "只读分页查询",
                "query-messages -MessageCode NES.006 -Size 15",
                AiToolSchemaBuilder.object()
                    .stringProp("messageCode", "报文编号（支持宽容简写如 nes006 / CIM.004）", false)
                    .stringProp("originalMessageCode", "原报文编号", false)
                    .stringProp("packageNo", "30 位票据包号", false)
                    .intProp("subrangeStart", "子票起始序号下限", false)
                    .intProp("subrangeEnd", "子票截止序号上限", false)
                    .stringProp("billType", "票据种类 AC01/AC02", false)
                    .stringProp("messageId", "33 位报文标识（支持片段）", false)
                    .stringProp("originalMessageId", "33 位原报文标识", false)
                    .stringProp("channelCode", "6 位渠道号（000000 表示票交所）", false)
                    .enumProp("direction", "传输方向：U(上行)/D(下行)/B(广播)", AiToolSchemaBuilder.enums("U", "D", "B"), false)
                    .stringProp("processingStatus", "处理状态，如 COMPLETED / REJECTED / APPLICATION_ACCEPTED / FAILED", false)
                    .stringProp("sendStatus", "下行发送状态，如 PENDING / SENT / FAILED / RETRY_WAIT / NOT_REQUIRED", false)
                    .stringProp("deliveryEndpoint", "下行投递地址关键字", false)
                    .stringProp("routeMatchType", "路由命中级别，如 BILL_CLAIM / LINEAGE / RULE_PATTERN / CHANNEL_DEFAULT", false)
                    .stringProp("timeFrom", "起始日期（yyyy-MM-dd）", false)
                    .stringProp("timeTo", "截止日期（yyyy-MM-dd）", false)
                    .intProp("page", "页码，默认 0", false)
                    .intProp("size", "每页条数（1~100，默认 20）", false)
                    .build(),
                AiToolSchemaBuilder.example("page", 0, "size", 10)
            ),
            (args, ch, ip) -> messageAdminController.messagePage(
                Math.max(0, intArg(args, "page", 0)),
                clamp(intArg(args, "size", 20), 1, 100),
                trimToEmpty(strArg(args, "messageCode")),
                trimToEmpty(strArg(args, "originalMessageCode")),
                trimToEmpty(strArg(args, "packageNo")),
                longArg(args, "subrangeStart"),
                longArg(args, "subrangeEnd"),
                trimToEmpty(strArg(args, "billType")),
                trimToEmpty(strArg(args, "messageId")),
                trimToEmpty(strArg(args, "originalMessageId")),
                trimToEmpty(strArg(args, "channelCode")),
                trimToEmpty(strArg(args, "direction")),
                trimToEmpty(strArg(args, "processingStatus")),
                trimToEmpty(strArg(args, "sendStatus")),
                trimToEmpty(strArg(args, "deliveryEndpoint")),
                trimToEmpty(strArg(args, "routeMatchType")),
                trimToEmpty(strArg(args, "timeFrom")),
                trimToEmpty(strArg(args, "timeTo")),
                null,
                ""
            )
        );

        register(
            new AiToolDefinition(
                "cpes_get_message_detail",
                "查看单条报文原始 XML、报头与下行投递详情",
                CAT_MESSAGES,
                "报文与诊断",
                AiToolDefinition.ACCESS_READ,
                "按报文数据库主键 id 或 33 位 messageId 读取完整报文元信息、191 字节传输头、XML 正文、完整传输文本及关联异步下行投递尝试记录。",
                "只读查询",
                "call cpes_get_message_detail '{\"messageId\":\"...\"}'",
                AiToolSchemaBuilder.object()
                    .intProp("id", "报文数据库主键 ID（与 messageId 二选一）", false)
                    .stringProp("messageId", "33 位报文标识（与 id 二选一）", false)
                    .boolProp("includeRawTransport", "是否返回完整 191B+XML 原始字符串，默认 false（仅返回解析后 XML 节省 token）", false)
                    .build(),
                AiToolSchemaBuilder.example("id", 1, "includeRawTransport", false)
            ),
            (args, ch, ip) -> {
                Long id = longArg(args, "id");
                if (id == null) {
                    String msgId = trimToEmpty(strArg(args, "messageId"));
                    if (msgId.isEmpty()) {
                        throw new AiAccessException(HttpStatus.BAD_REQUEST, "MESSAGE_KEY_REQUIRED", "请提供 id 或 33 位 messageId");
                    }
                    MessageRecord found = messageMapper.findByMessageId(msgId);
                    if (found == null) {
                        throw new AiAccessException(HttpStatus.NOT_FOUND, "MESSAGE_NOT_FOUND", "未找到报文：" + msgId);
                    }
                    id = found.getId();
                }
                ResponseEntity<Map<String, Object>> resp = messageAdminController.message(id);
                if (!resp.getStatusCode().is2xxSuccessful() || resp.getBody() == null) {
                    throw new AiAccessException(HttpStatus.NOT_FOUND, "MESSAGE_NOT_FOUND", "报文不存在 #" + id);
                }
                Map<String, Object> body = new LinkedHashMap<String, Object>(resp.getBody());
                if (!boolArg(args, "includeRawTransport", false)) {
                    body.remove("rawTransportMessage");
                }
                return body;
            }
        );

        register(
            new AiToolDefinition(
                "cpes_query_protocol_failures",
                "查询协议异常报文与阶段统计",
                CAT_MESSAGES,
                "报文与诊断",
                AiToolDefinition.ACCESS_READ,
                "按失败阶段（HEADER/XSD/XML/PROTOCOL/SYSTEM）、补收状态、错误关键字、渠道、报文号、票据包号分页查询协议失败报文及汇总统计。",
                "只读查询",
                "query-failures -Stage XSD -Size 15",
                AiToolSchemaBuilder.object()
                    .stringProp("messageCode", "报文编号", false)
                    .stringProp("packageNo", "30 位票据包号", false)
                    .stringProp("messageId", "33 位报文标识", false)
                    .enumProp("failureStage", "异常阶段：HEADER/XSD/XML/PROTOCOL/SYSTEM", AiToolSchemaBuilder.enums("HEADER", "XSD", "XML", "PROTOCOL", "SYSTEM"), false)
                    .enumProp("resolutionStatus", "处理状态：UNRESOLVED/OPEN/STILL_FAILED/FAILED/REPROCESSED/ALREADY_PROCESSED", AiToolSchemaBuilder.enums("UNRESOLVED", "OPEN", "STILL_FAILED", "FAILED", "REPROCESSED", "ALREADY_PROCESSED"), false)
                    .stringProp("errorKeyword", "错误码或异常原因关键字", false)
                    .stringProp("channelCode", "6 位渠道号", false)
                    .stringProp("timeFrom", "起始日期（yyyy-MM-dd）", false)
                    .stringProp("timeTo", "截止日期（yyyy-MM-dd）", false)
                    .intProp("page", "页码，默认 0", false)
                    .intProp("size", "每页条数（1~100，默认 20）", false)
                    .build(),
                AiToolSchemaBuilder.example("resolutionStatus", "UNRESOLVED", "size", 10)
            ),
            (args, ch, ip) -> messageAdminController.protocolFailurePage(
                Math.max(0, intArg(args, "page", 0)),
                clamp(intArg(args, "size", 20), 1, 100),
                trimToEmpty(strArg(args, "messageCode")),
                "",
                trimToEmpty(strArg(args, "packageNo")),
                null,
                null,
                trimToEmpty(strArg(args, "messageId")),
                "",
                trimToEmpty(strArg(args, "failureStage")),
                trimToEmpty(strArg(args, "resolutionStatus")),
                trimToEmpty(strArg(args, "errorKeyword")),
                trimToEmpty(strArg(args, "channelCode")),
                trimToEmpty(strArg(args, "timeFrom")),
                trimToEmpty(strArg(args, "timeTo"))
            )
        );

        register(
            new AiToolDefinition(
                "cpes_query_downlinks",
                "查询异步下行 Outbox 任务与投递尝试",
                CAT_MESSAGES,
                "报文与诊断",
                AiToolDefinition.ACCESS_READ,
                "按发送状态、任务类型、报文号、目标参与者/渠道、票据包号或错误关键字分页查询异步下行 Outbox 队列；传 outboxId 可直接查询单条任务的完整投递历史与路由快照。",
                "只读查询",
                "query-downlinks -SendStatus FAILED",
                AiToolSchemaBuilder.object()
                    .intProp("outboxId", "可选下行任务主键 ID；传入时直接返回该任务详情与全部重试尝试", false)
                    .enumProp("sendStatus", "发送状态：PENDING/CLAIMED/SENDING/SENT/RETRY_WAIT/FAILED/CANCELED", AiToolSchemaBuilder.enums("PENDING", "CLAIMED", "SENDING", "SENT", "RETRY_WAIT", "FAILED", "CANCELED"), false)
                    .stringProp("taskType", "任务类型：CONFIRMATION/FORWARD/DETAIL/NOTICE/MESSAGE", false)
                    .stringProp("messageCode", "下行报文号", false)
                    .stringProp("targetParticipantCode", "目标参与者或渠道代码", false)
                    .stringProp("packageNo", "30 位票据包号", false)
                    .stringProp("errorKeyword", "投递错误关键字", false)
                    .stringProp("messageId", "33 位报文标识", false)
                    .stringProp("businessDate", "业务日期（yyyy-MM-dd）", false)
                    .intProp("page", "页码，默认 0", false)
                    .intProp("size", "每页条数（1~100，默认 20）", false)
                    .build(),
                AiToolSchemaBuilder.example("sendStatus", "FAILED", "size", 15)
            ),
            (args, ch, ip) -> {
                Long outboxId = longArg(args, "outboxId");
                if (outboxId != null) {
                    Map<String, Object> detail = downlinkManagementService.detail(outboxId);
                    if (detail.isEmpty()) {
                        throw new AiAccessException(HttpStatus.NOT_FOUND, "DOWNLINK_NOT_FOUND", "下行任务不存在 #" + outboxId);
                    }
                    return detail;
                }
                return downlinkManagementService.page(
                    Math.max(0, intArg(args, "page", 0)),
                    clamp(intArg(args, "size", 20), 1, 100),
                    trimToEmpty(strArg(args, "sendStatus")),
                    trimToEmpty(strArg(args, "taskType")),
                    trimToEmpty(strArg(args, "messageCode")),
                    trimToEmpty(strArg(args, "targetParticipantCode")),
                    parseDate(strArg(args, "businessDate")),
                    trimToEmpty(strArg(args, "packageNo")),
                    null,
                    null,
                    trimToEmpty(strArg(args, "errorKeyword")),
                    trimToEmpty(strArg(args, "messageId"))
                );
            }
        );

        register(
            new AiToolDefinition(
                "cpes_resend_failed_downlink",
                "重发单条失败的异步下行任务",
                CAT_MESSAGES,
                "报文与诊断",
                AiToolDefinition.ACCESS_CONTROLLED_WRITE,
                "对指定主键（outboxId）且状态为 FAILED 的异步下行任务执行人工重发入队，便于被测系统修复回调接口后快速复测。",
                "受控写操作，仅允许重发 FAILED 状态任务",
                "call cpes_resend_failed_downlink '{\"outboxId\":1,\"reason\":\"回调修复后重发\"}'",
                AiToolSchemaBuilder.object()
                    .intProp("outboxId", "失败的下行任务主键 ID（必填）", true)
                    .stringProp("reason", "重发原因说明", false)
                    .build(),
                AiToolSchemaBuilder.example("outboxId", 1, "reason", "AI 辅助联调重发")
            ),
            (args, ch, ip) -> {
                Long outboxId = requireLong(args, "outboxId", "下行任务 ID");
                String reason = trimToEmpty(strArg(args, "reason"));
                return downlinkManagementService.resendFailed(outboxId, reason.isEmpty() ? "AI 触发失败重发" : reason);
            }
        );

        register(
            new AiToolDefinition(
                "cpes_diagnose_trace",
                "实景因果泳道与根因智能诊断",
                CAT_MESSAGES,
                "报文与诊断",
                AiToolDefinition.ACCESS_READ,
                "按 33 位 MsgId、30 位票据包号、报文主键或协议异常主键拉取完整实景因果泳道、协议失败原因、异步下行投递卡点与混沌故障注入红标，自动输出根因判断与 Markdown 诊断包。",
                "只读诊断",
                "diagnose -Target <MsgId或30位票号>",
                AiToolSchemaBuilder.object()
                    .stringProp("target", "通用目标（自动识别 33 位 MsgId、30 位票据包号或报文主键）", false)
                    .intProp("messageInstanceId", "可选报文实例数据库主键", false)
                    .intProp("failureId", "可选协议失败记录主键", false)
                    .stringProp("packageNo", "可选 30 位票据包号", false)
                    .boolProp("includeMarkdown", "是否同时输出 Markdown 格式诊断包，默认 true", false)
                    .build(),
                AiToolSchemaBuilder.example("target", "", "includeMarkdown", true)
            ),
            (args, ch, ip) -> {
                String target = trimToEmpty(strArg(args, "target"));
                Long msgId = longArg(args, "messageInstanceId");
                Long failureId = longArg(args, "failureId");
                String packageNo = trimToEmpty(strArg(args, "packageNo"));
                if (target.isEmpty() && msgId == null && failureId == null && packageNo.isEmpty()) {
                    throw new AiAccessException(
                        HttpStatus.BAD_REQUEST,
                        "DIAGNOSE_TARGET_REQUIRED",
                        "请至少提供 target、messageInstanceId、failureId 或 packageNo 之一"
                    );
                }
                return diagnoseTarget(target, msgId, failureId, packageNo, boolArg(args, "includeMarkdown", true));
            }
        );
    }

    private void registerTradeAndLedgerTools() {
        register(
            new AiToolDefinition(
                "cpes_query_trades",
                "查询转贴现与回购交易台账",
                CAT_LEDGERS,
                "交易与台账",
                AiToolDefinition.ACCESS_READ,
                "查询票据交易台账：对话报价(quotes)、意向询价(inquiries)、点击成交(clickQuotes)、质押式回购匿名点击(anonymousQuotes)、成交单(deals)、交易票据明细(bills)与交易参与者(participants)，支持按包号、业务类型(BT01/BT02/BT03)、状态、机构代码及单号精确过滤。",
                "只读查询",
                "query-trades -Ledger deals",
                AiToolSchemaBuilder.object()
                    .enumProp(
                        "ledger",
                        "台账类型：all(汇总)/quotes/inquiries/clickQuotes/anonymousQuotes/deals/bills/participants",
                        AiToolSchemaBuilder.enums("all", "quotes", "inquiries", "clickQuotes", "anonymousQuotes", "deals", "bills", "participants"),
                        false
                    )
                    .stringProp("packageNo", "可选 30 位票据包号过滤", false)
                    .stringProp("businessType", "可选业务类型过滤：BT01 / BT02 / BT03", false)
                    .stringProp("status", "可选状态过滤（如 OPEN / DEALT / CANCELED / EXPIRED / ACTIVE）", false)
                    .stringProp("branchCode", "可选 9 位机构参与者代码过滤", false)
                    .stringProp("quoteId", "可选报价单号/询价单号过滤", false)
                    .stringProp("dealId", "可选成交单号过滤", false)
                    .intProp("limit", "每个列表最多返回条数（1~50，默认 20）", false)
                    .build(),
                AiToolSchemaBuilder.example("ledger", "all", "limit", 10)
            ),
            (args, ch, ip) -> {
                String ledger = trimToEmpty(strArg(args, "ledger"));
                if (ledger.isEmpty()) {
                    ledger = "all";
                }
                int limit = clamp(intArg(args, "limit", 20), 1, 50);
                Map<String, String> filters = new LinkedHashMap<String, String>();
                putNonEmptyFilter(filters, "packageNo", strArg(args, "packageNo"));
                putNonEmptyFilter(filters, "businessType", strArg(args, "businessType"));
                putNonEmptyFilter(filters, "status", strArg(args, "status"));
                putNonEmptyFilter(filters, "branchCode", strArg(args, "branchCode"));
                putNonEmptyFilter(filters, "quoteId", strArg(args, "quoteId"));
                putNonEmptyFilter(filters, "dealId", strArg(args, "dealId"));

                Map<String, Object> out = new LinkedHashMap<String, Object>();
                out.put("ledger", ledger);
                if (!filters.isEmpty()) {
                    out.put("filters", filters);
                }
                if ("all".equalsIgnoreCase(ledger) || "quotes".equalsIgnoreCase(ledger)) {
                    out.put("quotes", filterRecordsByFields(tradeMapper.findRecentQuotes(), filters, limit));
                }
                if ("all".equalsIgnoreCase(ledger) || "inquiries".equalsIgnoreCase(ledger)) {
                    out.put("inquiries", filterRecordsByFields(tradeFamilyMapper.findRecentInquiries(), filters, limit));
                }
                if ("all".equalsIgnoreCase(ledger) || "clickQuotes".equalsIgnoreCase(ledger)) {
                    out.put("clickQuotes", filterRecordsByFields(tradeFamilyMapper.findRecentClickQuotes(), filters, limit));
                }
                if ("all".equalsIgnoreCase(ledger) || "anonymousQuotes".equalsIgnoreCase(ledger)) {
                    out.put("anonymousQuotes", filterRecordsByFields(tradeFamilyMapper.findRecentAnonymousQuotes(), filters, limit));
                }
                if ("all".equalsIgnoreCase(ledger) || "deals".equalsIgnoreCase(ledger)) {
                    out.put("deals", filterRecordsByFields(tradeFamilyMapper.findRecentDeals(), filters, limit));
                }
                if ("bills".equalsIgnoreCase(ledger)) {
                    out.put("bills", filterRecordsByFields(tradeFamilyMapper.findRecentTradeBills(), filters, limit));
                }
                if ("participants".equalsIgnoreCase(ledger)) {
                    out.put("participants", filterRecordsByFields(tradeAdminController.activeParticipants(), filters, limit));
                }
                return out;
            }
        );

        register(
            new AiToolDefinition(
                "cpes_query_rediscount",
                "查询再贴现申请、人行授信与受理关系台账",
                CAT_LEDGERS,
                "交易与台账",
                AiToolDefinition.ACCESS_READ,
                "查询再贴现质押/买断申请单（CES.020/022）、人行授信余额与月累额（CES.026）及再贴现受理关系（CES.027），支持按申请单号、状态、票据包号、业务类型与机构代码过滤。",
                "只读查询",
                "call cpes_query_rediscount '{\"limit\":20}'",
                AiToolSchemaBuilder.object()
                    .stringProp("branchCode", "可选 9 位机构参与者代码过滤授信与受理关系", false)
                    .stringProp("applyId", "可选再贴现申请单号过滤", false)
                    .stringProp("status", "可选申请状态过滤（如 PENDING / APPROVED / REJECTED / VOIDED）", false)
                    .stringProp("packageNo", "可选 30 位票据包号过滤", false)
                    .stringProp("businessType", "可选业务类型过滤：RBT01 / RBT02", false)
                    .intProp("limit", "申请单返回上限（1~50，默认 20）", false)
                    .build(),
                AiToolSchemaBuilder.example("limit", 20)
            ),
            (args, ch, ip) -> {
                String branchCode = trimToEmpty(strArg(args, "branchCode"));
                int limit = clamp(intArg(args, "limit", 20), 1, 50);
                Map<String, String> filters = new LinkedHashMap<String, String>();
                putNonEmptyFilter(filters, "applyId", strArg(args, "applyId"));
                putNonEmptyFilter(filters, "status", strArg(args, "status"));
                putNonEmptyFilter(filters, "packageNo", strArg(args, "packageNo"));
                putNonEmptyFilter(filters, "businessType", strArg(args, "businessType"));
                putNonEmptyFilter(filters, "branchCode", branchCode);
                Map<String, Object> out = new LinkedHashMap<String, Object>();
                out.put("applies", filterRecordsByFields(rediscountMapper.findRecentApplies(), filters, limit));
                out.put("credits", branchCode.isEmpty() ? rediscountMapper.findAllCredits() : rediscountMapper.findValidCreditsByBranch(branchCode));
                out.put("relations", branchCode.isEmpty() ? rediscountMapper.findAllRelations() : rediscountMapper.findRelationsByBranch(branchCode));
                return out;
            }
        );

        register(
            new AiToolDefinition(
                "cpes_query_discounts",
                "查询买断/回购式贴现台账与详情",
                CAT_LEDGERS,
                "交易与台账",
                AiToolDefinition.ACCESS_READ,
                "分页查询贴现台账（BC08 买断式 / BC09 回购式 / BC10 赎回）及金额汇总；传 discountId 可查单笔贴现及回购赎回完整明细。",
                "只读查询",
                "call cpes_query_discounts '{\"size\":20}'",
                AiToolSchemaBuilder.object()
                    .intProp("discountId", "可选贴现记录主键；传入时直接返回单笔详情", false)
                    .stringProp("businessCategory", "业务类别：BC08/BC09/BC10", false)
                    .stringProp("businessStatus", "状态：ACTIVE/REDEEMED/OVERDUE/REJECTED/CANCELED", false)
                    .stringProp("packageNo", "30 位票据包号", false)
                    .stringProp("dateFrom", "起始日期（yyyy-MM-dd）", false)
                    .stringProp("dateTo", "截止日期（yyyy-MM-dd）", false)
                    .intProp("page", "页码，默认 0", false)
                    .intProp("size", "每页条数（1~100，默认 20）", false)
                    .build(),
                AiToolSchemaBuilder.example("page", 0, "size", 10)
            ),
            (args, ch, ip) -> {
                Long discountId = longArg(args, "discountId");
                if (discountId != null) {
                    Map<String, Object> detail = discountLedgerService.detail(discountId);
                    if (detail == null || detail.isEmpty()) {
                        throw new AiAccessException(HttpStatus.NOT_FOUND, "DISCOUNT_NOT_FOUND", "贴现记录不存在 #" + discountId);
                    }
                    return detail;
                }
                LocalDate from = parseDate(strArg(args, "dateFrom"));
                LocalDate to = parseDate(strArg(args, "dateTo"));
                String cat = trimToEmpty(strArg(args, "businessCategory"));
                String status = trimToEmpty(strArg(args, "businessStatus"));
                String pkg = trimToEmpty(strArg(args, "packageNo"));
                Map<String, Object> out = new LinkedHashMap<String, Object>(
                    discountLedgerService.page(Math.max(0, intArg(args, "page", 0)), clamp(intArg(args, "size", 20), 1, 100), from, to, cat, status, pkg, null, null, "", "", "")
                );
                out.put("summary", discountLedgerService.summary(from, to, cat, status, pkg, null, null, "", "", ""));
                return out;
            }
        );

        register(
            new AiToolDefinition(
                "cpes_query_payments",
                "查询提示付款、主动付款与 DVP 清算台账",
                CAT_LEDGERS,
                "交易与台账",
                AiToolDefinition.ACCESS_READ,
                "查询最近的提示付款/主动付款记录、DVP 清算队列请求、CAS.001.002 清算结果通知以及当前 DVP 模拟清算策略，支持按票据包号、清算状态(QUEUED/SETTLED/FAILED)与付款类型过滤。",
                "只读查询",
                "call cpes_query_payments '{\"clearingStatus\":\"QUEUED\",\"limit\":20}'",
                AiToolSchemaBuilder.object()
                    .stringProp("packageNo", "可选 30 位票据包号过滤", false)
                    .stringProp("clearingStatus", "可选清算状态过滤：QUEUED / SETTLED / FAILED / COMPLETED", false)
                    .stringProp("paymentType", "可选付款类型或状态关键字过滤（如 PROMPT_PAYMENT / ACTIVE_PAYMENT / PAID / REJECTED）", false)
                    .intProp("limit", "每类台账返回上限（1~50，默认 20）", false)
                    .build(),
                AiToolSchemaBuilder.example("limit", 20)
            ),
            (args, ch, ip) -> {
                int limit = clamp(intArg(args, "limit", 20), 1, 50);
                String packageNo = trimToNull(strArg(args, "packageNo"));
                String paymentType = trimToNull(strArg(args, "paymentType"));
                String clearingStatus = trimToNull(strArg(args, "clearingStatus"));
                Map<String, Object> out = new LinkedHashMap<String, Object>();
                out.put("dvpOutcome", dvpClearingPolicy.currentOutcome());
                out.put("dvpAutoResetAfterOne", dvpClearingPolicy.isAutoResetAfterOne());
                out.put("payments", paymentMapper.findPaymentsFiltered(packageNo, paymentType, limit));
                out.put("clearingRequests", paymentMapper.findClearingRequestsFiltered(packageNo, clearingStatus, limit));
                out.put("clearingNotices", paymentMapper.findClearingNoticesFiltered(packageNo, limit));
                return out;
            }
        );

        register(
            new AiToolDefinition(
                "cpes_query_trade_info",
                "查询 CIM.031 贸易背景登记台账",
                CAT_LEDGERS,
                "交易与台账",
                AiToolDefinition.ACCESS_READ,
                "分页查询 CIM.031 贸易背景登记记录，支持按包号、票据行为、登记类型、企业或单据号筛选；传 tradeInfoId 可查合同/发票/凭证/附件与登记报文历史。",
                "只读查询",
                "call cpes_query_trade_info '{\"size\":15}'",
                AiToolSchemaBuilder.object()
                    .intProp("tradeInfoId", "可选贸易背景主键；传入时返回详情（合同/发票/凭证/附件）", false)
                    .stringProp("packageNo", "30 位票据包号", false)
                    .stringProp("billBehavior", "票据行为代码", false)
                    .stringProp("company", "买卖方企业关键字", false)
                    .stringProp("documentNo", "合同/发票单据编号关键字", false)
                    .intProp("page", "页码，默认 0", false)
                    .intProp("size", "每页条数（1~100，默认 20）", false)
                    .build(),
                AiToolSchemaBuilder.example("page", 0, "size", 10)
            ),
            (args, ch, ip) -> {
                Long id = longArg(args, "tradeInfoId");
                if (id != null) {
                    Map<String, Object> detail = tradeInfoAdminService.detail(id);
                    if (detail == null) {
                        throw new AiAccessException(HttpStatus.NOT_FOUND, "TRADE_INFO_NOT_FOUND", "贸易背景记录不存在 #" + id);
                    }
                    return detail;
                }
                return tradeInfoAdminService.page(
                    Math.max(0, intArg(args, "page", 0)),
                    clamp(intArg(args, "size", 20), 1, 100),
                    trimToNull(strArg(args, "packageNo")),
                    null,
                    null,
                    trimToNull(strArg(args, "billBehavior")),
                    null,
                    null,
                    null,
                    trimToNull(strArg(args, "company")),
                    trimToNull(strArg(args, "documentNo")),
                    null,
                    null
                );
            }
        );

        register(
            new AiToolDefinition(
                "cpes_query_cancellations",
                "查询撤票与通用撤销业务台账",
                CAT_LEDGERS,
                "交易与台账",
                AiToolDefinition.ACCESS_READ,
                "分页查询 CIM.002 通用业务撤销、NES.014 撤票申请与 NES.015 不得转让标记撤销记录；传 cancellationId 可查单笔撤销详情。",
                "只读查询",
                "call cpes_query_cancellations '{\"size\":15}'",
                AiToolSchemaBuilder.object()
                    .intProp("cancellationId", "可选撤销记录主键；传入时返回详情", false)
                    .enumProp("cancelType", "撤销类型：BILL_WITHDRAW/TRANSFERABILITY_REVOKE/CIM002", AiToolSchemaBuilder.enums("BILL_WITHDRAW", "TRANSFERABILITY_REVOKE", "CIM002"), false)
                    .stringProp("packageNo", "30 位票据包号", false)
                    .stringProp("status", "状态：APPLIED/SUCCEEDED/REJECTED/CONFLICT", false)
                    .stringProp("messageId", "33 位报文标识", false)
                    .intProp("page", "页码，默认 0", false)
                    .intProp("size", "每页条数（1~100，默认 20）", false)
                    .build(),
                AiToolSchemaBuilder.example("page", 0, "size", 10)
            ),
            (args, ch, ip) -> {
                Long id = longArg(args, "cancellationId");
                if (id != null) {
                    Map<String, Object> detail = cancellationQueryService.detail(id);
                    if (detail == null || detail.isEmpty()) {
                        throw new AiAccessException(HttpStatus.NOT_FOUND, "CANCELLATION_NOT_FOUND", "撤销记录不存在 #" + id);
                    }
                    return detail;
                }
                return cancellationQueryService.page(
                    Math.max(0, intArg(args, "page", 0)),
                    clamp(intArg(args, "size", 20), 1, 100),
                    null,
                    trimToEmpty(strArg(args, "cancelType")),
                    trimToEmpty(strArg(args, "packageNo")),
                    null,
                    null,
                    trimToEmpty(strArg(args, "status")),
                    trimToEmpty(strArg(args, "messageId")),
                    ""
                );
            }
        );

        register(
            new AiToolDefinition(
                "cpes_query_day_end_and_files",
                "只读查询日终看板、批量文件与对账结果",
                CAT_LEDGERS,
                "交易与台账",
                AiToolDefinition.ACCESS_READ,
                "只读查询指定业务日期的日终 7 节点流水线状态、候选数预览、日终批量文件列表、对账运行结果与差异；传 fileJobId 可在线预览文件内容（ESC 分隔符转竖线）。",
                "严格只读，绝不触发日终执行或切日",
                "call cpes_query_day_end_and_files '{\"scope\":\"pipeline\"}'",
                AiToolSchemaBuilder.object()
                    .enumProp("scope", "查询范围：pipeline(日终看板与预览)/files(批量文件)/reconciliations(对账结果)/all(全部汇总)", AiToolSchemaBuilder.enums("pipeline", "files", "reconciliations", "all"), false)
                    .stringProp("businessDate", "业务日期（yyyy-MM-dd），为空默认当前营业日", false)
                    .intProp("fileJobId", "可选文件任务主键；传入时直接预览该批量文件内容", false)
                    .intProp("reconciliationId", "可选对账运行主键；传入时返回该次对账差异明细", false)
                    .intProp("page", "页码，默认 0", false)
                    .intProp("size", "每页条数，默认 15", false)
                    .build(),
                AiToolSchemaBuilder.example("scope", "pipeline")
            ),
            (args, ch, ip) -> {
                Long fileJobId = longArg(args, "fileJobId");
                if (fileJobId != null) {
                    Map<String, Object> preview = filePreviewService.preview(fileJobId);
                    if (preview.isEmpty()) {
                        throw new AiAccessException(HttpStatus.NOT_FOUND, "FILE_JOB_NOT_FOUND", "文件任务不存在 #" + fileJobId);
                    }
                    return preview;
                }
                Long reconId = longArg(args, "reconciliationId");
                if (reconId != null) {
                    Map<String, Object> detail = fileQueryService.reconciliationDetail(reconId);
                    if (detail.isEmpty()) {
                        throw new AiAccessException(HttpStatus.NOT_FOUND, "RECON_NOT_FOUND", "对账记录不存在 #" + reconId);
                    }
                    return detail;
                }
                LocalDate bizDate = parseDate(strArg(args, "businessDate"));
                if (bizDate == null) {
                    bizDate = businessDateService.currentDate();
                }
                String scope = trimToEmpty(strArg(args, "scope"));
                if (scope.isEmpty()) {
                    scope = "pipeline";
                }
                int page = Math.max(0, intArg(args, "page", 0));
                int size = clamp(intArg(args, "size", 15), 1, 50);
                Map<String, Object> out = new LinkedHashMap<String, Object>();
                out.put("businessDate", bizDate.toString());
                if ("all".equalsIgnoreCase(scope) || "pipeline".equalsIgnoreCase(scope)) {
                    out.put("pipeline", dayEndQueryService.pipeline(bizDate));
                    out.put("preview", dayEndAdminController.preview(bizDate));
                    out.put("recentRuns", dayEndQueryService.page(page, size, "", bizDate, "", "", false));
                }
                if ("all".equalsIgnoreCase(scope) || "files".equalsIgnoreCase(scope)) {
                    out.put("files", fileQueryService.pageFiles(page, size, bizDate, "", ""));
                }
                if ("all".equalsIgnoreCase(scope) || "reconciliations".equalsIgnoreCase(scope)) {
                    out.put("reconciliations", fileQueryService.pageReconciliations(page, size, bizDate, ""));
                }
                return out;
            }
        );
    }

    private void registerScenarioAndTimeWarpTools() {
        register(
            new AiToolDefinition(
                "cpes_list_scenario_presets",
                "列出场景造票模板、自由组合步骤、可用主体与外部协同策略",
                CAT_SCENARIO,
                "造票与时空机",
                AiToolDefinition.ACCESS_READ,
                "返回全部经典造票模板、自由组合造票步骤字典（composableStepTypes）、系统内场与外部可用企业/直参机构列表（allEnterprises/allBranches）、外部协同策略与终态同步方式指引。",
                "只读查询",
                "presets",
                AiToolSchemaBuilder.object().build(),
                AiToolSchemaBuilder.example()
            ),
            (args, ch, ip) -> scenarioFactoryService.catalog()
        );

        register(
            new AiToolDefinition(
                "cpes_create_scenario_bill",
                "许愿式 / 自由组合 / 模板一键造票（支持自然语言 wishText、批量与代签加速）",
                CAT_SCENARIO,
                "造票与时空机",
                AiToolDefinition.ACCESS_CONTROLLED_WRITE,
                "通过真实 CPES 协议引擎合成任意合规测试票据。支持三种方式：① 许愿式直达：直接传一句自然语言 wishText（如「出3张50万银票，出票人A，承兑人兴业，收票人B，背书2手，回头票，拆包3笔，明日到期」）；② 自由组合编排：传 presetCode=COMPOSABLE_RECIPE + quantity + 三方主体 + 有序 steps 数组（ENDORSE/SPLIT/BACK_ENDORSE/PLEDGE/DISCOUNT_BUYOUT/DISCOUNT_REPO/TIME_WARP/DISHONOR）；③ 经典 10 大模板。传 dryRun=true 可仅解析预演不落库。",
                "强制走真实 XSD 与业务状态机，不直接插脏数据；单次批量上限 20 张；代签报文统一打标 SCENARIO_PROXY",
                "make-bill -Wish \"出2张50万银票 背书2手 出票人回头 拆包3笔 明日到期\"",
                AiToolSchemaBuilder.object()
                    .stringProp("wishText", "自然语言许愿造票描述（推荐，如「出3张50万银票，出票人A，承兑人兴业，收票人B，背书2手，回头票，拆包3笔，明日到期，交付993600」）；传此项时可省略 presetCode，亦可与下方结构化字段混用以显式覆盖", false)
                    .enumProp(
                        "presetCode",
                        "场景模板代码（传 wishText 或 steps 时可省略，默认 COMPOSABLE_RECIPE；支持自由组合 COMPOSABLE_RECIPE 及 10 大经典模板）",
                        AiToolSchemaBuilder.enums(
                            "COMPOSABLE_RECIPE",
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
                        ),
                        false
                    )
                    .intProp("quantity", "批量造票张数（1~20，默认 1）", false)
                    .boolProp("dryRun", "是否仅解析/预演配方并校验合规性，不真正落库造票（默认 false）", false)
                    .objectArrayProp("steps", "自由组合有序流转步骤数组，每项含 stepType（ENDORSE/SPLIT/BACK_ENDORSE/PLEDGE/PLEDGE_RELEASE/DISCOUNT_BUYOUT/DISCOUNT_REPO/TIME_WARP/DISHONOR/FREEZE）及对应参数（如 hops/splitCount/splitBusinessType/splitMode/backEndorseType/dueOffsetDays/tradeReady/openRepoWindow）", false)
                    .stringProp("runName", "可选演练名称", false)
                    .enumProp("billType", "票据种类：AC01(银票/财票，默认) / AC02(商票)", AiToolSchemaBuilder.enums("AC01", "AC02"), false)
                    .numberProp("amount", "单张票面金额（元），默认 100000.00", false)
                    .enumProp("splitFlag", "是否可拆分：1(可拆，默认) / 0(不可拆)", AiToolSchemaBuilder.enums("1", "0"), false)
                    .intProp("tenorDays", "初始到期天数（1~180，默认 90）", false)
                    .stringProp("drawerChannelCode", "可选指定出票人 6 位渠道号", false)
                    .stringProp("drawerParticipantCode", "可选指定出票人企业票据账号", false)
                    .stringProp("drawerKeyword", "可选出票人名称/账号模糊关键字（如「企业A」）", false)
                    .stringProp("acceptorChannelCode", "可选指定承兑人 6 位渠道号", false)
                    .stringProp("acceptorParticipantCode", "可选指定承兑人机构代码或企业票据账号", false)
                    .stringProp("acceptorKeyword", "可选承兑人名称/代码模糊关键字（如「兴业」「财务公司」）", false)
                    .stringProp("payeeChannelCode", "可选指定收票人 6 位渠道号", false)
                    .stringProp("payeeParticipantCode", "可选指定收票人企业票据账号", false)
                    .stringProp("payeeKeyword", "可选收票人名称/账号模糊关键字（如「企业B」）", false)
                    .enumProp("externalPolicy", "外部协同策略：INTERNAL_BUILD_HANDOFF / PROXY_AUTO_SIGN / WAIT_REAL_EXTERNAL / INTERNAL_ONLY", AiToolSchemaBuilder.enums("INTERNAL_BUILD_HANDOFF", "PROXY_AUTO_SIGN", "WAIT_REAL_EXTERNAL", "INTERNAL_ONLY"), false)
                    .enumProp("externalSyncMode", "终态同步模式：STOP_BEFORE_LAST_SIGN / SYNC_FINAL_CIM025 / SILENT_PROXY", AiToolSchemaBuilder.enums("STOP_BEFORE_LAST_SIGN", "SYNC_FINAL_CIM025", "SILENT_PROXY"), false)
                    .stringProp("targetChannelCode", "目标外部 6 位渠道号（INTERNAL_ONLY 时留空）", false)
                    .stringProp("targetParticipantCode", "可选目标企业票据账号或主体标识", false)
                    .intProp("endorseHops", "背书手数（1~5，默认 2；对经典模板生效）", false)
                    .numberArrayProp("splitAmounts", "可选拆包金额列表（元），如 [40000, 60000]", false)
                    .intProp("splitCount", "CUSTOM_MULTI_SPLIT 自定义拆包次数（1~20，默认 10）", false)
                    .enumProp("splitBusinessType", "拆包交易业务类型：MIXED(混合轮转) / ENDORSEMENT(背书拆包) / PLEDGE(质押拆包) / DISCOUNT(贴现拆包)", AiToolSchemaBuilder.enums("MIXED", "ENDORSEMENT", "PLEDGE", "DISCOUNT"), false)
                    .enumProp("splitMode", "拆包拓扑模式：REMAINDER_CHAIN(母票剥洋葱，默认) / CASCADE_CHILD(子票级联深拆)", AiToolSchemaBuilder.enums("REMAINDER_CHAIN", "CASCADE_CHILD"), false)
                    .stringArrayProp("splitOperations", "可选：精确指定每一轮拆包业务类型序列，如 [\"ENDORSEMENT\",\"PLEDGE\",\"DISCOUNT\"]", false)
                    .enumProp("backEndorseType", "回头票类型：DRAWER_RETURN(出票人回头) / PRIOR_ENDORSER_RETURN(前手回头) / ACCEPTOR_RETURN(承兑人回头AC02) / MULTI_LOOP(多次循环回头)", AiToolSchemaBuilder.enums("DRAWER_RETURN", "PRIOR_ENDORSER_RETURN", "ACCEPTOR_RETURN", "MULTI_LOOP"), false)
                    .numberProp("discountRate", "贴现年利率（小数，如 0.024）", false)
                    .enumProp("settlementMode", "清算方式：ST02(FOP，默认) / ST01(DVP)", AiToolSchemaBuilder.enums("ST02", "ST01"), false)
                    .intProp("claimWorkstationId", "可选认领工作站 ID（自动绑定 V64 智能分流）", false)
                    .boolProp("claimToCurrentWorkstation", "为 true 时自动按当前客户端 IP 匹配本机工作站并认领所造票据包（免查 workstationId）", false)
                    .build(),
                AiToolSchemaBuilder.example(
                    "wishText", "出2张50万银票，背书2手，出票人回头，拆包3笔，明日到期",
                    "externalPolicy", "INTERNAL_ONLY"
                )
            ),
            (rawArgs, ch, ip) -> {
                Map<String, Object> args = flattenNestedObjects(rawArgs, "parties", "options");
                ScenarioFactoryRequest req = new ScenarioFactoryRequest();
                req.setWishText(trimToNull(strArg(args, "wishText")));
                req.setPresetCode(trimToNull(strArg(args, "presetCode")));
                req.setQuantity(intObjArg(args, "quantity"));
                req.setDryRun(boolObjArg(args, "dryRun"));
                Object rawSteps = args.get("steps");
                if (rawSteps instanceof List) {
                    List<ScenarioRecipeStep> parsedSteps = new ArrayList<ScenarioRecipeStep>();
                    for (Object item : (List<?>) rawSteps) {
                        if (item != null) {
                            parsedSteps.add(objectMapper.convertValue(item, ScenarioRecipeStep.class));
                        }
                    }
                    req.setSteps(parsedSteps);
                }
                if (req.getPresetCode() == null && req.getWishText() == null
                    && (req.getSteps() == null || req.getSteps().isEmpty())) {
                    throw new AiAccessException(
                        HttpStatus.BAD_REQUEST,
                        "SCENARIO_PRESET_REQUIRED",
                        "请至少提供 wishText（自然语言许愿）、steps（自由组合步骤）或 presetCode（经典模板）之一"
                    );
                }
                req.setRunName(trimToNull(strArg(args, "runName")));
                req.setBillType(trimToNull(strArg(args, "billType")));
                req.setAmount(decimalArg(args, "amount"));
                req.setSplitFlag(trimToNull(strArg(args, "splitFlag")));
                req.setTenorDays(intObjArg(args, "tenorDays"));
                req.setDrawerChannelCode(trimToNull(strArg(args, "drawerChannelCode")));
                req.setDrawerParticipantCode(trimToNull(strArg(args, "drawerParticipantCode")));
                req.setDrawerKeyword(trimToNull(strArg(args, "drawerKeyword")));
                req.setAcceptorChannelCode(trimToNull(strArg(args, "acceptorChannelCode")));
                req.setAcceptorParticipantCode(trimToNull(strArg(args, "acceptorParticipantCode")));
                req.setAcceptorKeyword(trimToNull(strArg(args, "acceptorKeyword")));
                req.setPayeeChannelCode(trimToNull(strArg(args, "payeeChannelCode")));
                req.setPayeeParticipantCode(trimToNull(strArg(args, "payeeParticipantCode")));
                req.setPayeeKeyword(trimToNull(strArg(args, "payeeKeyword")));
                req.setExternalPolicy(trimToNull(strArg(args, "externalPolicy")));
                req.setExternalSyncMode(trimToNull(strArg(args, "externalSyncMode")));
                req.setTargetChannelCode(trimToNull(strArg(args, "targetChannelCode")));
                req.setTargetParticipantCode(trimToNull(strArg(args, "targetParticipantCode")));
                req.setEndorseHops(intObjArg(args, "endorseHops"));
                req.setSplitAmounts(decimalListArg(args, "splitAmounts"));
                req.setSplitCount(intObjArg(args, "splitCount"));
                req.setSplitBusinessType(trimToNull(strArg(args, "splitBusinessType")));
                req.setSplitMode(trimToNull(strArg(args, "splitMode")));
                req.setSplitOperations(stringListArg(args, "splitOperations"));
                req.setBackEndorseType(trimToNull(strArg(args, "backEndorseType")));
                req.setDiscountRate(decimalArg(args, "discountRate"));
                req.setSettlementMode(trimToNull(strArg(args, "settlementMode")));
                req.setClaimWorkstationId(longArg(args, "claimWorkstationId"));
                if (req.getClaimWorkstationId() == null && boolArg(args, "claimToCurrentWorkstation", false) && personalContextService != null) {
                    com.finance.billsim.domain.DevWorkstationRecord ws = personalContextService.findMatchedWorkstation(ip);
                    if (ws != null) {
                        req.setClaimWorkstationId(ws.getId());
                    }
                }
                req.setTriggerSource(mapTriggerSource(ch));
                extendedErgonomicsService.applyScenarioSmartDefaults(req);
                return scenarioFactoryService.createAndRun(req);
            }
        );

        register(
            new AiToolDefinition(
                "cpes_query_scenario_runs",
                "查询场景造票运行历史与步骤明细",
                CAT_SCENARIO,
                "造票与时空机",
                AiToolDefinition.ACCESS_READ,
                "分页查询场景造票运行历史，或传入 runId 查看单次造票全部编排步骤、耗时、代签标记及产出的票据包号与子票列表。",
                "只读查询",
                "call cpes_query_scenario_runs '{\"size\":15}'",
                AiToolSchemaBuilder.object()
                    .intProp("runId", "可选单次造票运行主键 ID；传入时返回完整步骤明细", false)
                    .stringProp("runStatus", "按运行状态筛选：COMPLETED / WAITING_EXTERNAL / FAILED / RUNNING", false)
                    .stringProp("presetCode", "按模板代码筛选", false)
                    .stringProp("packageNo", "按生成的 30 位票据包号筛选", false)
                    .intProp("page", "页码，默认 0", false)
                    .intProp("size", "每页条数（1~50，默认 15）", false)
                    .build(),
                AiToolSchemaBuilder.example("page", 0, "size", 10)
            ),
            (args, ch, ip) -> {
                Long runId = longArg(args, "runId");
                if (runId != null) {
                    return scenarioFactoryService.getRunDetail(runId);
                }
                return scenarioFactoryService.listRuns(
                    trimToNull(strArg(args, "runStatus")),
                    trimToNull(strArg(args, "presetCode")),
                    trimToNull(strArg(args, "packageNo")),
                    Math.max(0, intArg(args, "page", 0)),
                    clamp(intArg(args, "size", 15), 1, 50)
                );
            }
        );

        register(
            new AiToolDefinition(
                "cpes_resume_scenario_with_proxy",
                "挂起造票任务一键转模拟器代签续跑",
                CAT_SCENARIO,
                "造票与时空机",
                AiToolDefinition.ACCESS_CONTROLLED_WRITE,
                "当某次场景造票任务停在 WAITING_EXTERNAL（等待外部系统回传 CIM.004）时，一键由模拟器代签接管并继续走完后续全部步骤。",
                "受控写操作，仅限 WAITING_EXTERNAL 未完结任务",
                "resume-proxy -RunId 1",
                AiToolSchemaBuilder.object()
                    .intProp("runId", "挂起中的场景造票运行主键 ID（必填）", true)
                    .build(),
                AiToolSchemaBuilder.example("runId", 1)
            ),
            (args, ch, ip) -> scenarioFactoryService.proxyContinue(requireLong(args, "runId", "场景运行 ID"))
        );

        register(
            new AiToolDefinition(
                "cpes_time_warp_bill",
                "单票时空机（不动全局营业日平移单票日期）",
                CAT_SCENARIO,
                "造票与时空机",
                AiToolDefinition.ACCESS_CONTROLLED_WRITE,
                "在不改动全局 sim_business_date 的前提下，精准平移目标票据包/子票的到期日、出票日与回购日，可选立刻触发单票到期提示付款或回购解押检查。",
                "严禁修改全局营业日；全包子票保持日期一致性并写入 TIME_WARP 审计事件",
                "time-warp -PackageNo 6100... -DueOffsetDays 1",
                AiToolSchemaBuilder.object()
                    .intProp("billId", "票据主键 ID（与 packageNo 二选一）", false)
                    .stringProp("packageNo", "30 位票据包号（与 billId 二选一，优先按整包一致平移）", false)
                    .enumProp("mode", "调期模式：SET_DUE_OFFSET(按相对当前营业日偏移，默认) / SHIFT_DAYS(整体平移天数) / EXACT_DATES(指定精确日期)", AiToolSchemaBuilder.enums("SET_DUE_OFFSET", "SHIFT_DAYS", "EXACT_DATES"), false)
                    .intProp("dueOffsetDays", "mode=SET_DUE_OFFSET 时的偏移天数（1=明日T-1到期，0=今日到期，-1=已逾期1天）", false)
                    .intProp("deltaDays", "mode=SHIFT_DAYS 时的平移天数（负数代表往回推近到期）", false)
                    .stringProp("targetIssueDate", "mode=EXACT_DATES 时的出票日（yyyy-MM-dd）", false)
                    .stringProp("targetDueDate", "mode=EXACT_DATES 时的到期日（yyyy-MM-dd）", false)
                    .intProp("repoOpenOffsetDays", "可选回购式贴现回购开放日偏移天数", false)
                    .intProp("repoDueOffsetDays", "可选回购式贴现回购截止日偏移天数", false)
                    .boolProp("triggerPromptPayment", "若调期后已到期，是否立刻触发单票提示付款，默认 false", false)
                    .boolProp("triggerRepoMaturity", "若调期后回购已逾期，是否立刻触发单票回购解押，默认 false", false)
                    .build(),
                AiToolSchemaBuilder.example("packageNo", "", "mode", "SET_DUE_OFFSET", "dueOffsetDays", 1)
            ),
            (args, ch, ip) -> {
                SingleBillTimeWarpRequest req = new SingleBillTimeWarpRequest();
                req.setBillId(longArg(args, "billId"));
                req.setPackageNo(trimToNull(strArg(args, "packageNo")));
                if (req.getBillId() == null && req.getPackageNo() == null) {
                    throw new AiAccessException(HttpStatus.BAD_REQUEST, "TIME_WARP_TARGET_REQUIRED", "请提供 billId 或 30 位 packageNo");
                }
                req.setMode(trimToNull(strArg(args, "mode")));
                req.setDueOffsetDays(intObjArg(args, "dueOffsetDays"));
                req.setDeltaDays(intObjArg(args, "deltaDays"));
                req.setTargetIssueDate(trimToNull(strArg(args, "targetIssueDate")));
                req.setTargetDueDate(trimToNull(strArg(args, "targetDueDate")));
                req.setRepoOpenOffsetDays(intObjArg(args, "repoOpenOffsetDays"));
                req.setRepoDueOffsetDays(intObjArg(args, "repoDueOffsetDays"));
                req.setTriggerPromptPayment(boolObjArg(args, "triggerPromptPayment"));
                req.setTriggerRepoMaturity(boolObjArg(args, "triggerRepoMaturity"));
                req.setOperatorSource(mapTriggerSource(ch));
                extendedErgonomicsService.applyTimeWarpSmartDefaults(req);
                return timeWarpService.warp(req);
            }
        );
    }

    private void registerChaosAndProtocolTools() {
        register(
            new AiToolDefinition(
                "cpes_chaos_list_rules",
                "查询混沌故障规则与命中审计事件",
                CAT_CHAOS,
                "混沌与协议助手",
                AiToolDefinition.ACCESS_READ,
                "查询混沌总控概览、当前活跃与历史混沌规则列表以及最近的故障注入命中事件流。",
                "只读查询",
                "chaos-list",
                AiToolSchemaBuilder.object()
                    .enumProp("ruleStatus", "状态筛选：ACTIVE / DISABLED / EXPIRED / EXHAUSTED", AiToolSchemaBuilder.enums("ACTIVE", "DISABLED", "EXPIRED", "EXHAUSTED"), false)
                    .enumProp("direction", "方向筛选：OUTBOUND / INBOUND", AiToolSchemaBuilder.enums("OUTBOUND", "INBOUND"), false)
                    .stringProp("targetChannelCode", "按 6 位渠道号筛选", false)
                    .stringProp("targetPackageNo", "按 30 位票据包号筛选", false)
                    .boolProp("includeEvents", "是否同时返回最近 20 条命中事件，默认 true", false)
                    .intProp("page", "页码，默认 0", false)
                    .intProp("size", "每页条数（1~50，默认 20）", false)
                    .build(),
                AiToolSchemaBuilder.example("ruleStatus", "ACTIVE", "includeEvents", true)
            ),
            (args, ch, ip) -> {
                Map<String, Object> out = new LinkedHashMap<String, Object>();
                out.put("overview", chaosEngineService.overview());
                out.put("rules", chaosEngineService.listRules(
                    trimToNull(strArg(args, "ruleStatus")),
                    trimToNull(strArg(args, "direction")),
                    null,
                    trimToNull(strArg(args, "targetChannelCode")),
                    trimToNull(strArg(args, "targetPackageNo")),
                    Math.max(0, intArg(args, "page", 0)),
                    clamp(intArg(args, "size", 20), 1, 50)
                ));
                if (boolArg(args, "includeEvents", true)) {
                    out.put("recentEvents", chaosEngineService.listEvents(
                        null, null, null,
                        trimToNull(strArg(args, "targetChannelCode")),
                        trimToNull(strArg(args, "targetPackageNo")),
                        null, 0, 20
                    ));
                }
                return out;
            }
        );

        register(
            new AiToolDefinition(
                "cpes_chaos_inject_rule",
                "注入受控混沌工程故障规则",
                CAT_CHAOS,
                "混沌与协议助手",
                AiToolDefinition.ACCESS_CONTROLLED_WRITE,
                "在入站或下行链路注入金融级混沌故障（DELAY/REORDER/DUPLICATE/DROP_OR_FAIL/CHANNEL_STRIKE/GHOST_TIMEOUT/FORCE_REJECT）。必须指定渠道/工作站/票号作用域且 TTL 在 30~1800 秒内。",
                "强制作用域隔离 + 强制 TTL ≤ 1800 秒自动熔断 + 命中上限 ≤ 100 次",
                "chaos-inject -Channel 100001 -FaultType DUPLICATE -MessagePattern CIM.004.* -RepeatCount 3 -Ttl 300",
                AiToolSchemaBuilder.object()
                    .stringProp("ruleName", "规则名称", false)
                    .enumProp("direction", "拦截方向（可省略，按 faultType 自动推断）：OUTBOUND / INBOUND", AiToolSchemaBuilder.enums("OUTBOUND", "INBOUND"), false)
                    .enumProp("faultType", "七大故障原语（必填）", AiToolSchemaBuilder.enums("DELAY", "REORDER", "DUPLICATE", "DROP_OR_FAIL", "CHANNEL_STRIKE", "GHOST_TIMEOUT", "FORCE_REJECT"), true)
                    .stringProp("targetChannelCode", "作用域之一：6 位渠道号", false)
                    .intProp("targetWorkstationId", "作用域之一：V64 工作站 ID", false)
                    .stringProp("targetPackageNo", "作用域之一：30 位票据包号", false)
                    .intProp("billId", "可选票据主键 ID（未传 targetPackageNo 时自动反查 30 位票据包号作为作用域）", false)
                    .stringProp("messageCodePattern", "报文通配模式，如 CIM.004.* / CAS.001.002 / *", false)
                    .objectProp("config", "故障专属参数对象，如 {\"repeatCount\":3,\"intervalMs\":300} 或 {\"minDelayMs\":1000,\"maxDelayMs\":3000}", false)
                    .intProp("ttlSeconds", "自动熔断 TTL 秒数（30~1800，默认 300）", false)
                    .intProp("maxHits", "最大命中次数上限（1~100，默认 20）", false)
                    .stringProp("remark", "演练备注", false)
                    .build(),
                AiToolSchemaBuilder.example(
                    "ruleName", "AI 幂等重放演练",
                    "faultType", "DUPLICATE",
                    "targetChannelCode", "100001",
                    "messageCodePattern", "CIM.004.*",
                    "ttlSeconds", 180,
                    "config", AiToolSchemaBuilder.example("repeatCount", 3, "intervalMs", 200)
                )
            ),
            (args, ch, ip) -> {
                ChaosRuleCreateRequest req = new ChaosRuleCreateRequest();
                req.setRuleName(trimToNull(strArg(args, "ruleName")));
                req.setDirection(trimToNull(strArg(args, "direction")));
                req.setFaultType(requireString(args, "faultType", "故障类型").toUpperCase(Locale.ROOT));
                req.setTargetChannelCode(trimToNull(strArg(args, "targetChannelCode")));
                req.setTargetWorkstationId(longArg(args, "targetWorkstationId"));
                req.setTargetPackageNo(trimToNull(strArg(args, "targetPackageNo")));
                req.setMessageCodePattern(trimToNull(strArg(args, "messageCodePattern")));
                req.setConfig(mapArg(args, "config"));
                req.setTtlSeconds(intObjArg(args, "ttlSeconds"));
                req.setMaxHits(intObjArg(args, "maxHits"));
                req.setRemark(trimToNull(strArg(args, "remark")));
                req.setTriggerSource(mapTriggerSource(ch));
                extendedErgonomicsService.applyChaosSmartDefaults(req, longArg(args, "billId"));
                return chaosEngineService.createRule(req);
            }
        );

        register(
            new AiToolDefinition(
                "cpes_chaos_clear_rules",
                "停用指定混沌规则或一键清理现场",
                CAT_CHAOS,
                "混沌与协议助手",
                AiToolDefinition.ACCESS_CONTROLLED_WRITE,
                "支持按 ruleId 停用单条规则、按 channelCode/workstationId/packageNo 批量停用匹配规则，或传 emergencyStopAll=true 执行全局一键紧急熔断。",
                "幂等安全，推荐每次演练结束主动调用清理现场",
                "chaos-clear -Channel 100001",
                AiToolSchemaBuilder.object()
                    .intProp("ruleId", "可选：停用指定规则 ID", false)
                    .stringProp("channelCode", "可选：停用指定 6 位渠道下的全部活跃规则", false)
                    .intProp("workstationId", "可选：停用指定工作站下的全部活跃规则", false)
                    .stringProp("packageNo", "可选：停用指定票据包号下的全部活跃规则", false)
                    .boolProp("emergencyStopAll", "为 true 时立即停用全局全部 ACTIVE 混沌规则", false)
                    .build(),
                AiToolSchemaBuilder.example("emergencyStopAll", true)
            ),
            (args, ch, ip) -> {
                Long ruleId = longArg(args, "ruleId");
                if (ruleId != null) {
                    return chaosEngineService.disableRule(ruleId);
                }
                if (boolArg(args, "emergencyStopAll", false)) {
                    return chaosEngineService.emergencyStop();
                }
                String channelCode = trimToEmpty(strArg(args, "channelCode"));
                Long wsId = longArg(args, "workstationId");
                String packageNo = trimToEmpty(strArg(args, "packageNo"));
                if (channelCode.isEmpty() && wsId == null && packageNo.isEmpty()) {
                    return chaosEngineService.emergencyStop();
                }
                List<ChaosRuleRecord> activeRules = chaosMapper.findRules(
                    ChaosEngineService.STATUS_ACTIVE, null, null,
                    channelCode.isEmpty() ? null : channelCode,
                    packageNo.isEmpty() ? null : packageNo,
                    0, 200
                );
                int disabledCount = 0;
                List<Long> disabledIds = new ArrayList<Long>();
                if (activeRules != null) {
                    for (ChaosRuleRecord rule : activeRules) {
                        if (wsId != null && !wsId.equals(rule.getTargetWorkstationId())) {
                            continue;
                        }
                        chaosEngineService.disableRule(rule.getId());
                        disabledCount++;
                        disabledIds.add(rule.getId());
                    }
                }
                Map<String, Object> out = new LinkedHashMap<String, Object>();
                out.put("disabledCount", disabledCount);
                out.put("disabledRuleIds", disabledIds);
                out.put("overview", chaosEngineService.overview());
                return out;
            }
        );

        register(
            new AiToolDefinition(
                "cpes_workstation_claim_bill",
                "工作站智能分流查看、路由试算与票据包认领",
                CAT_CHAOS,
                "混沌与协议助手",
                AiToolDefinition.ACCESS_CONTROLLED_WRITE,
                "支持查看 V64 开发者工作站名片与分流快照（action=LIST）、按渠道/报文/票号执行路由干跑试算（action=DRY_RUN），或将 30 位票据包认领到指定工作站（action=CLAIM）防止共享环境回调串台。如需新建/修改/删除工作站名片请调用 cpes_manage_workstation，如需解除票据包认领或配置报文分流规则请调用 cpes_manage_smart_routing_rules。",
                "复用 V64 校验逻辑，不影响其他开发者工作站",
                "claim-bill -PackageNo 6100... -WorkstationId 1",
                AiToolSchemaBuilder.object()
                    .enumProp("action", "操作模式：LIST(查询工作站与认领列表，默认) / CLAIM(认领票据包) / DRY_RUN(路由测算)", AiToolSchemaBuilder.enums("LIST", "CLAIM", "DRY_RUN"), false)
                    .stringProp("packageNo", "30 位票据包号（CLAIM 时必填）", false)
                    .intProp("workstationId", "目标工作站 ID（CLAIM 时与 overrideEndpointUrl 二选一）", false)
                    .stringProp("channelCode", "可选 6 位渠道号（默认 * 全渠道）", false)
                    .stringProp("overrideEndpointUrl", "可选直填覆盖回调 URL", false)
                    .stringProp("messageCode", "DRY_RUN 路由试算时的报文号", false)
                    .stringProp("remark", "认领备注", false)
                    .build(),
                AiToolSchemaBuilder.example("action", "LIST")
            ),
            (args, ch, ip) -> {
                String action = trimToEmpty(strArg(args, "action")).toUpperCase(Locale.ROOT);
                if (action.isEmpty()) {
                    action = trimToEmpty(strArg(args, "packageNo")).isEmpty() ? "LIST" : "CLAIM";
                }
                if ("LIST".equals(action)) {
                    return smartRoutingService.snapshot(ip);
                }
                if ("DRY_RUN".equals(action)) {
                    return smartRoutingService.dryRun(
                        trimToEmpty(strArg(args, "channelCode")),
                        trimToEmpty(strArg(args, "messageCode")),
                        "",
                        "",
                        trimToEmpty(strArg(args, "packageNo")),
                        null
                    );
                }
                if ("CLAIM".equals(action)) {
                    String packageNo = requireString(args, "packageNo", "30 位票据包号");
                    DownlinkRouteRuleRecord claim = smartRoutingService.claimBillPackage(
                        packageNo,
                        trimToNull(strArg(args, "channelCode")),
                        longArg(args, "workstationId"),
                        trimToNull(strArg(args, "overrideEndpointUrl")),
                        trimToNull(strArg(args, "remark"))
                    );
                    Map<String, Object> out = new LinkedHashMap<String, Object>();
                    out.put("claim", claim);
                    out.put("claimsForPackage", smartRoutingService.findBillClaims(packageNo));
                    return out;
                }
                throw new AiAccessException(HttpStatus.BAD_REQUEST, "INVALID_WORKSTATION_ACTION", "action 仅支持 LIST / CLAIM / DRY_RUN");
            }
        );

        register(
            new AiToolDefinition(
                "cpes_protocol_assistant",
                "CPES 协议预检、完整 XSD 规范、标准 XML 样例与权威词典助手",
                CAT_CHAOS,
                "混沌与协议助手",
                AiToolDefinition.ACCESS_READ,
                "面向编码与联调的协议开发四合一助手：mode=VALIDATE 无状态校验纯 XML 或 191 字节传输报文（检测 BOM/前导空白/声明/长度/SHA-256/官方 XSD 违规，零落库）；mode=SCHEMA 解析官方 XSD 输出完整字段树（含全部可选节点、choice 互斥分支、长度/正则/精度/枚举约束，可选附带 rawXsd 原文）；mode=SAMPLE 拉取任意报文号的标准合规 XML 样例；mode=DICTIONARY 检索 CPES V1.4 权威报文、码值、XML 标签与错误码词典。",
                "完全只读无状态，零落库、零消耗流水号",
                "validate-xml -MessageCode NES.006 -Xml \"...\"",
                AiToolSchemaBuilder.object()
                    .enumProp("mode", "模式：VALIDATE(XSD/191B预检) / SCHEMA(完整XSD字段与约束树) / SAMPLE(标准合规XML样例) / DICTIONARY(CPES V1.4权威词典)", AiToolSchemaBuilder.enums("VALIDATE", "SCHEMA", "SAMPLE", "DICTIONARY"), true)
                    .stringProp("messageCode", "CPES 报文号（支持宽容写法如 nes006 / cim004 / ces001）", false)
                    .enumProp("direction", "可选报文方向：U(上行) / D(下行)", AiToolSchemaBuilder.enums("U", "D"), false)
                    .boolProp("includeRawXsd", "mode=SCHEMA 时是否附带官方 XSD 原文文本，默认 false", false)
                    .stringProp("payload", "mode=VALIDATE 时的待校验 XML 或 191B+XML 原文", false)
                    .stringProp("rawBase64", "mode=VALIDATE 时可选原始字节 Base64（精确检测 BOM）", false)
                    .stringProp("keyword", "mode=DICTIONARY 时的检索关键字（匹配报文/码值/XML标签/错误码）", false)
                    .build(),
                AiToolSchemaBuilder.example("mode", "SCHEMA", "messageCode", "NES.006.001", "direction", "U")
            ),
            (args, ch, ip) -> {
                String mode = requireString(args, "mode", "助手模式").toUpperCase(Locale.ROOT);
                if ("VALIDATE".equals(mode)) {
                    String payload = strArg(args, "payload");
                    String rawBase64 = strArg(args, "rawBase64");
                    if ((payload == null || payload.trim().isEmpty()) && (rawBase64 == null || rawBase64.trim().isEmpty())) {
                        throw new AiAccessException(HttpStatus.BAD_REQUEST, "XML_PAYLOAD_REQUIRED", "mode=VALIDATE 时必须提供 payload 或 rawBase64");
                    }
                    return xmlPrecheckService.precheck(
                        payload == null ? "" : payload,
                        rawBase64 == null ? "" : rawBase64,
                        trimToEmpty(strArg(args, "messageCode")),
                        trimToEmpty(strArg(args, "direction"))
                    );
                }
                if ("SCHEMA".equals(mode)) {
                    String code = requireString(args, "messageCode", "报文编号");
                    return dictionaryAndSampleService.schemaForMessage(
                        code,
                        trimToEmpty(strArg(args, "direction")),
                        boolArg(args, "includeRawXsd", false)
                    );
                }
                if ("SAMPLE".equals(mode)) {
                    String code = requireString(args, "messageCode", "报文编号");
                    return dictionaryAndSampleService.sampleForMessage(code, trimToEmpty(strArg(args, "direction")));
                }
                if ("DICTIONARY".equals(mode)) {
                    Map<String, Object> dict = dictionaryAndSampleService.dictionarySnapshot();
                    String kw = trimToEmpty(strArg(args, "keyword")).toLowerCase(Locale.ROOT);
                    if (kw.isEmpty()) {
                        return dict;
                    }
                    return filterDictionary(dict, kw);
                }
                throw new AiAccessException(HttpStatus.BAD_REQUEST, "INVALID_ASSISTANT_MODE", "mode 仅支持 VALIDATE / SCHEMA / SAMPLE / DICTIONARY");
            }
        );
    }

    // ==================== 内部辅助方法 ====================

    private void register(AiToolDefinition definition, ToolExecutor executor) {
        definitions.put(definition.getName(), definition);
        executors.put(definition.getName(), executor);
    }

    private BillRecord resolveTargetBill(Map<String, Object> args) {
        Long billId = longArg(args, "billId");
        if (billId != null) {
            BillRecord bill = businessMapper.findBillDetailById(billId);
            if (bill == null) {
                throw new AiAccessException(HttpStatus.NOT_FOUND, "BILL_NOT_FOUND", "票据不存在 #" + billId);
            }
            return bill;
        }
        String packageNo = trimToEmpty(strArg(args, "packageNo"));
        if (packageNo.isEmpty()) {
            throw new AiAccessException(HttpStatus.BAD_REQUEST, "BILL_KEY_REQUIRED", "请提供 billId 或 30 位 packageNo");
        }
        List<BillRecord> bills = businessMapper.findBillsByPackageNo(packageNo);
        if (bills == null || bills.isEmpty()) {
            throw new AiAccessException(HttpStatus.NOT_FOUND, "BILL_NOT_FOUND", "未找到票据包：" + packageNo);
        }
        BillRecord detailed = businessMapper.findBillDetailById(bills.get(0).getId());
        return detailed != null ? detailed : bills.get(0);
    }

    private List<String> suggestNextActions(BillRecord bill) {
        List<String> actions = new ArrayList<String>();
        if (bill == null) {
            return actions;
        }
        String status = trimToEmpty(bill.getBillStatus());
        String circ = trimToEmpty(bill.getCirculationFlag());
        if ("已出票".equals(status)) {
            actions.add("ACCEPTANCE (NES.002 提示承兑)");
            actions.add("BILL_WITHDRAW (NES.014 撤票)");
        } else if ("已承兑".equals(status)) {
            actions.add("COLLECTION (NES.003 提示收票)");
        } else if ("已收票".equals(status) && "可流通".equals(circ)) {
            actions.add("ENDORSEMENT (NES.006 背书转让)");
            actions.add("DISCOUNT (NES.007 贴现)");
            actions.add("PLEDGE (NES.009 质押)");
            actions.add("PROMPT_PAYMENT (NES.011 提示付款，到期前可先用 cpes_time_warp_bill 调期)");
        } else if ("已质押".equals(circ)) {
            actions.add("PLEDGE_RELEASE (NES.010 质押解除)");
        } else if ("追索中".equals(circ) || "已到期".equals(status)) {
            actions.add("RECOURSE_NOTICE (NES.012 追索通知，可先查 cpes_get_recourse_liability_map)");
            actions.add("PROMPT_PAYMENT (NES.011 提示付款)");
        }
        return actions;
    }

    private void appendFailures(
        List<Map<String, Object>> target,
        String messageId,
        String packageNo,
        String keyword,
        Long exactFailureId
    ) {
        List<ProtocolFailureRecord> found = simulationMapper.findProtocolFailurePage(
            0, 20, "", "", trimToEmpty(packageNo), null, null,
            trimToEmpty(messageId), "", "", "", trimToEmpty(keyword), "", null, null
        );
        if (found == null) {
            return;
        }
        for (ProtocolFailureRecord rec : found) {
            if (exactFailureId != null && !exactFailureId.equals(rec.getId())) {
                continue;
            }
            if (containsId(target, rec.getId())) {
                continue;
            }
            Map<String, Object> item = new LinkedHashMap<String, Object>();
            item.put("id", rec.getId());
            item.put("messageCode", rec.getMessageCode());
            item.put("messageId", rec.getMessageId());
            item.put("packageNo", rec.getBusinessPackageNo());
            item.put("failureStage", rec.getFailureStage());
            item.put("errorCode", rec.getErrorCode());
            item.put("errorMessage", rec.getErrorMessage());
            item.put("resolutionStatus", rec.getResolutionStatus());
            item.put("createdAt", rec.getCreatedAt());
            target.add(item);
        }
    }

    private void appendChaosEvents(List<Map<String, Object>> target, List<ChaosEventRecord> list) {
        if (list == null) {
            return;
        }
        for (ChaosEventRecord ev : list) {
            if (containsId(target, ev.getId())) {
                continue;
            }
            Map<String, Object> item = new LinkedHashMap<String, Object>();
            item.put("id", ev.getId());
            item.put("ruleId", ev.getRuleId());
            item.put("ruleName", ev.getRuleName());
            item.put("direction", ev.getDirection());
            item.put("faultType", ev.getFaultType());
            item.put("channelCode", ev.getChannelCode());
            item.put("packageNo", ev.getPackageNo());
            item.put("messageCode", ev.getMessageCode());
            item.put("actionSummary", ev.getActionSummary());
            item.put("createdAt", ev.getCreatedAt());
            target.add(item);
        }
    }

    private boolean containsId(List<Map<String, Object>> items, Long id) {
        if (id == null) {
            return false;
        }
        for (Map<String, Object> item : items) {
            if (id.equals(item.get("id"))) {
                return true;
            }
        }
        return false;
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> collectPendingApprovalsForPackage(String packageNo) {
        if (isBlank(packageNo)) {
            return Collections.emptyList();
        }
        List<Map<String, Object>> all = manualApprovalService.pending();
        List<Map<String, Object>> matched = new ArrayList<Map<String, Object>>();
        if (all != null) {
            for (Map<String, Object> item : all) {
                if (item != null && String.valueOf(item).contains(packageNo)) {
                    matched.add(item);
                    if (matched.size() >= 10) {
                        break;
                    }
                }
            }
        }
        return matched;
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> collectQueuedClearingsForPackage(String packageNo) {
        if (isBlank(packageNo)) {
            return Collections.emptyList();
        }
        List<?> rows = paymentMapper.findClearingRequestsFiltered(packageNo.trim(), "QUEUED", 10);
        List<Map<String, Object>> matched = new ArrayList<Map<String, Object>>();
        if (rows != null) {
            for (Object rec : rows) {
                Map<String, Object> m = toFieldMap(rec);
                if (m != null) {
                    matched.add(m);
                }
            }
        }
        return matched;
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> collectDownlinksForDiagnosis(String packageNo, String targetMsgId) {
        if (isBlank(packageNo) && isBlank(targetMsgId)) {
            return Collections.emptyList();
        }
        Map<String, Object> page = downlinkManagementService.page(
            0, 10, "", "", "", "", null,
            trimToEmpty(packageNo), null, null, "",
            (!isBlank(targetMsgId) && targetMsgId.length() == 33) ? targetMsgId : ""
        );
        List<?> items = page.get("items") instanceof List ? (List<?>) page.get("items") : Collections.emptyList();
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (Object item : items) {
            Map<String, Object> m = toFieldMap(item);
            if (m == null) {
                continue;
            }
            Map<String, Object> brief = new LinkedHashMap<String, Object>();
            brief.put("id", m.get("id"));
            brief.put("messageCode", m.get("messageCode"));
            brief.put("sendStatus", m.get("sendStatus"));
            brief.put("targetChannelCode", m.get("receiverChannelCode") != null ? m.get("receiverChannelCode") : m.get("targetParticipantCode"));
            brief.put("endpointUrl", m.get("endpointUrl"));
            brief.put("attemptCount", m.get("attemptCount"));
            brief.put("lastErrorMessage", m.get("lastErrorMessage"));
            out.add(brief);
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> collectChannelGatesForDiagnosis(
        Map<String, Object> trace,
        List<Map<String, Object>> downlinks,
        Map<String, Object> billSummary
    ) {
        Set<String> channels = new HashSet<String>();
        if (trace != null && trace.get("steps") instanceof List) {
            for (Object s : (List<?>) trace.get("steps")) {
                if (s instanceof Map) {
                    addIfSixDigitChannel(channels, ((Map<?, ?>) s).get("fromChannel"));
                    addIfSixDigitChannel(channels, ((Map<?, ?>) s).get("toChannel"));
                }
            }
        }
        if (downlinks != null) {
            for (Map<String, Object> dl : downlinks) {
                addIfSixDigitChannel(channels, dl.get("targetChannelCode"));
            }
        }
        if (channels.isEmpty()) {
            return Collections.emptyList();
        }
        Map<String, Object> env = onboardingController.onboarding();
        List<Map<String, Object>> extList = env.get("externalChannels") instanceof List
            ? (List<Map<String, Object>>) env.get("externalChannels")
            : Collections.<Map<String, Object>>emptyList();
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> ch : extList) {
            String code = ch.get("channelCode") == null ? "" : String.valueOf(ch.get("channelCode"));
            if (channels.contains(code)) {
                Map<String, Object> row = new LinkedHashMap<String, Object>();
                row.put("channelCode", code);
                row.put("channelName", ch.get("channelName"));
                row.put("effectiveDownlinkUrl", ch.get("effectiveDownlinkUrl"));
                row.put("gateStatus", ch.get("gateStatus"));
                out.add(row);
            }
        }
        return out;
    }

    private static void addIfSixDigitChannel(Set<String> target, Object val) {
        if (val == null) {
            return;
        }
        String s = String.valueOf(val).trim();
        if (s.matches("^[0-9]{6}$") && !"000000".equals(s) && !"999999".equals(s)) {
            target.add(s);
        }
    }

    @SuppressWarnings("unchecked")
    private List<String> buildRootCauseHints(
        Map<String, Object> trace,
        List<Map<String, Object>> failures,
        List<Map<String, Object>> chaosEvents,
        List<Map<String, Object>> pendingApprovals,
        List<Map<String, Object>> queuedClearings,
        List<Map<String, Object>> downlinkOutbox,
        List<Map<String, Object>> channelGates,
        String resolvedBy
    ) {
        List<String> hints = new ArrayList<String>();
        if (!chaosEvents.isEmpty()) {
            hints.add("检测到 " + chaosEvents.size() + " 条人为混沌故障注入命中记录（首个故障：" + chaosEvents.get(0).get("faultType") + "），如属误触发请调用 cpes_chaos_clear_rules 清理。");
        }
        if (!failures.isEmpty()) {
            Map<String, Object> f = failures.get(0);
            hints.add("发现协议层异常 [" + f.get("failureStage") + "/" + f.get("errorCode") + "]：" + f.get("errorMessage"));
        }
        if (pendingApprovals != null && !pendingApprovals.isEmpty()) {
            hints.add("检测到 " + pendingApprovals.size() + " 条挂起等待虚拟机构人工签收的待办（sim_approval_task），可调用 cpes_decide_manual_approval 推进签收。");
        }
        if (queuedClearings != null && !queuedClearings.isEmpty()) {
            hints.add("检测到 " + queuedClearings.size() + " 笔 DVP 清算请求处于 QUEUED 排队中（未出 CAS.001.002），可调用 cpes_complete_pending_clearing 释放清算。");
        }
        if (downlinkOutbox != null) {
            int failedOutbox = 0;
            for (Map<String, Object> dl : downlinkOutbox) {
                if ("FAILED".equals(dl.get("sendStatus")) || "RETRY_WAIT".equals(dl.get("sendStatus"))) {
                    failedOutbox++;
                }
            }
            if (failedOutbox > 0) {
                hints.add("异步下行 Outbox 中存在 " + failedOutbox + " 条 FAILED/RETRY_WAIT 投递记录，请核对 endpointUrl 与 lastErrorMessage 后调用 cpes_resend_failed_downlink 重发。");
            }
        }
        if (channelGates != null) {
            for (Map<String, Object> cg : channelGates) {
                Object gateObj = cg.get("gateStatus");
                if (gateObj instanceof Map && !Boolean.TRUE.equals(((Map<?, ?>) gateObj).get("businessReady"))) {
                    hints.add("关联外部渠道 " + cg.get("channelCode") + " 三级门禁未就绪（businessReady=false），建议调用 cpes_channel_security_onboarding 完成证书/登录/PKM 登记。");
                }
            }
        }
        if (trace != null && trace.get("steps") instanceof List) {
            List<Map<String, Object>> steps = (List<Map<String, Object>>) trace.get("steps");
            int failedDeliveries = 0;
            int rejectedSteps = 0;
            for (Map<String, Object> step : steps) {
                if ("FAILED".equals(step.get("sendStatus"))) {
                    failedDeliveries++;
                }
                if ("REJECTED".equals(step.get("processingStatus")) || "FAILED".equals(step.get("processingStatus"))) {
                    rejectedSteps++;
                }
            }
            if (rejectedSteps > 0) {
                hints.add("实景泳道中存在 " + rejectedSteps + " 个被拒绝/处理失败步骤，请重点核对对应 CIM.001 / CIM.004 响应码。");
            }
            if (failedDeliveries > 0 && (downlinkOutbox == null || downlinkOutbox.isEmpty())) {
                hints.add("存在 " + failedDeliveries + " 条异步下行投递失败（FAILED），请用 cpes_check_channel_readiness 检查回调地址后调用 cpes_resend_failed_downlink 重发。");
            }
            if (hints.isEmpty()) {
                hints.add("实景泳道共 " + steps.size() + " 个报文步骤，未检测到协议失败、投递异常、待办/清算阻塞或混沌注入拦截。");
            }
        } else if (hints.isEmpty()) {
            hints.add("未定位到匹配记录（解析方式：" + resolvedBy + "），请确认 33 位 MsgId 或 30 位票据包号是否正确。");
        }
        return hints;
    }

    private Map<String, Object> summarizeBill(BillRecord bill) {
        Map<String, Object> map = new LinkedHashMap<String, Object>();
        map.put("id", bill.getId());
        map.put("packageNo", bill.getPackageNo());
        map.put("rangeStartNo", bill.getRangeStartNo());
        map.put("rangeEndNo", bill.getRangeEndNo());
        map.put("billType", bill.getBillType());
        map.put("amount", bill.getFaceAmount());
        map.put("billStatus", bill.getBillStatus());
        map.put("circulationFlag", bill.getCirculationFlag());
        map.put("issueDate", bill.getIssueDate());
        map.put("dueDate", bill.getDueDate());
        map.put("currentHolderName", bill.getCurrentHolderName());
        return map;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> filterDictionary(Map<String, Object> dict, String keyword) {
        Map<String, Object> filtered = new LinkedHashMap<String, Object>();
        filtered.put("keyword", keyword);
        filtered.put("version", dict.get("version"));
        for (Map.Entry<String, Object> entry : dict.entrySet()) {
            if ("version".equals(entry.getKey())) {
                continue;
            }
            Object val = entry.getValue();
            if (val instanceof Map) {
                Map<String, Object> sub = new LinkedHashMap<String, Object>();
                for (Map.Entry<?, ?> e : ((Map<?, ?>) val).entrySet()) {
                    String text = (String.valueOf(e.getKey()) + " " + String.valueOf(e.getValue())).toLowerCase(Locale.ROOT);
                    if (text.contains(keyword)) {
                        sub.put(String.valueOf(e.getKey()), e.getValue());
                        if (sub.size() >= 30) {
                            break;
                        }
                    }
                }
                filtered.put(entry.getKey(), sub);
            } else if (val instanceof List) {
                List<Object> sub = new ArrayList<Object>();
                for (Object item : (List<?>) val) {
                    if (String.valueOf(item).toLowerCase(Locale.ROOT).contains(keyword)) {
                        sub.add(item);
                        if (sub.size() >= 30) {
                            break;
                        }
                    }
                }
                filtered.put(entry.getKey(), sub);
            }
        }
        return filtered;
    }

    private <T> List<T> filterStructuredPage(
        List<T> source,
        String channelCode,
        String lowerKeyword,
        int page,
        int limit
    ) {
        if (source == null || source.isEmpty()) {
            return Collections.emptyList();
        }
        List<T> matched = new ArrayList<T>();
        for (T item : source) {
            if (item == null) {
                continue;
            }
            Map<String, Object> fields = toFieldMap(item);
            if (!channelCode.isEmpty() && !matchesChannelField(fields, channelCode)) {
                continue;
            }
            if (!lowerKeyword.isEmpty() && !matchesKeywordField(fields, lowerKeyword)) {
                continue;
            }
            matched.add(item);
        }
        int from = page * limit;
        if (from >= matched.size()) {
            return Collections.emptyList();
        }
        int to = Math.min(matched.size(), from + limit);
        return new ArrayList<T>(matched.subList(from, to));
    }

    private <T> List<T> filterRecordsByFields(List<T> source, Map<String, String> filters, int limit) {
        if (source == null || source.isEmpty()) {
            return Collections.emptyList();
        }
        if (filters == null || filters.isEmpty()) {
            return limitList(source, limit);
        }
        List<T> result = new ArrayList<T>();
        for (T item : source) {
            if (item == null) {
                continue;
            }
            Map<String, Object> fields = toFieldMap(item);
            if (matchesAllFilters(fields, filters)) {
                result.add(item);
                if (result.size() >= limit) {
                    break;
                }
            }
        }
        return result;
    }

    private boolean matchesAllFilters(Map<String, Object> fields, Map<String, String> filters) {
        if (fields == null) {
            return false;
        }
        for (Map.Entry<String, String> f : filters.entrySet()) {
            String key = f.getKey();
            String expected = f.getValue().toLowerCase(Locale.ROOT);
            boolean hit = false;
            for (Map.Entry<String, Object> entry : fields.entrySet()) {
                if (entry.getValue() == null) {
                    continue;
                }
                String fk = entry.getKey().toLowerCase(Locale.ROOT);
                String fv = String.valueOf(entry.getValue()).toLowerCase(Locale.ROOT);
                if ("packageno".equalsIgnoreCase(key) && (fk.contains("package") || fk.contains("billno") || fk.contains("cdno"))) {
                    if (fv.contains(expected)) { hit = true; break; }
                } else if ("status".equalsIgnoreCase(key) && fk.contains("status")) {
                    if (fv.contains(expected)) { hit = true; break; }
                } else if ("businesstype".equalsIgnoreCase(key) && (fk.contains("businesstype") || fk.contains("trdtype") || fk.contains("biztype") || fk.contains("bt"))) {
                    if (fv.contains(expected)) { hit = true; break; }
                } else if ("branchcode".equalsIgnoreCase(key) && (fk.contains("branch") || fk.contains("participant") || fk.contains("buyer") || fk.contains("seller"))) {
                    if (fv.contains(expected)) { hit = true; break; }
                } else if ("quoteid".equalsIgnoreCase(key) && (fk.contains("quoteid") || fk.contains("reqid"))) {
                    if (fv.contains(expected)) { hit = true; break; }
                } else if ("dealid".equalsIgnoreCase(key) && fk.contains("dealid")) {
                    if (fv.contains(expected)) { hit = true; break; }
                } else if ("applyid".equalsIgnoreCase(key) && fk.contains("applyid")) {
                    if (fv.contains(expected)) { hit = true; break; }
                } else if ("paymenttype".equalsIgnoreCase(key) && (fk.contains("type") || fk.contains("status") || fk.contains("category"))) {
                    if (fv.contains(expected)) { hit = true; break; }
                }
            }
            if (!hit) {
                return false;
            }
        }
        return true;
    }

    private static boolean matchesChannelField(Map<String, Object> fields, String channelCode) {
        if (fields == null) {
            return false;
        }
        for (Map.Entry<String, Object> e : fields.entrySet()) {
            if (e.getValue() == null) {
                continue;
            }
            String k = e.getKey().toLowerCase(Locale.ROOT);
            if (k.contains("channel") && channelCode.equals(String.valueOf(e.getValue()).trim())) {
                return true;
            }
        }
        return false;
    }

    private static boolean matchesKeywordField(Map<String, Object> fields, String lowerKeyword) {
        if (fields == null) {
            return false;
        }
        for (Object v : fields.values()) {
            if (v != null && String.valueOf(v).toLowerCase(Locale.ROOT).contains(lowerKeyword)) {
                return true;
            }
        }
        return false;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> toFieldMap(Object obj) {
        if (obj == null) {
            return null;
        }
        if (obj instanceof Map) {
            return (Map<String, Object>) obj;
        }
        try {
            return objectMapper.convertValue(obj, Map.class);
        } catch (IllegalArgumentException ex) {
            return Collections.<String, Object>singletonMap("value", String.valueOf(obj));
        }
    }

    private static void putNonEmptyFilter(Map<String, String> target, String key, String value) {
        if (value != null && !value.trim().isEmpty()) {
            target.put(key, value.trim());
        }
    }

    private static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }

    private <T> List<T> limitList(List<T> list, int limit) {
        if (list == null || list.isEmpty()) {
            return Collections.emptyList();
        }
        return list.size() <= limit ? list : new ArrayList<T>(list.subList(0, limit));
    }

    private Long insertAudit(
        String channelType,
        String toolName,
        String clientIp,
        Map<String, Object> args,
        String resultStatus,
        String resultSummary,
        long elapsedMs
    ) {
        Long id = sequenceSource.next("AI_TOOL_AUDIT_ID");
        AiToolAuditRecord record = new AiToolAuditRecord();
        record.setId(id);
        record.setChannelType(normalizeChannel(channelType));
        record.setToolName(truncate(toolName == null || toolName.isEmpty() ? "UNKNOWN" : toolName, 64));
        record.setClientIp(truncate(clientIp == null || clientIp.isEmpty() ? "local" : clientIp, 64));
        record.setArgumentsJson(truncate(serializeSafely(args), MAX_AUDIT_ARGS_LENGTH));
        record.setResultStatus(resultStatus);
        record.setResultSummary(truncate(resultSummary, MAX_AUDIT_SUMMARY_LENGTH));
        record.setElapsedMs(elapsedMs);
        record.setCreatedAt(LocalDateTime.now(clock));
        auditMapper.insertAudit(record);
        return id;
    }

    private String serializeSafely(Object value) {
        if (value == null) {
            return "{}";
        }
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception ex) {
            return String.valueOf(value);
        }
    }

    private String summarizeResult(String toolName, Map<String, Object> args, Object data) {
        String routeTag = extractSmartRouteTag(toolName, args);
        String prefix = routeTag.isEmpty() ? "" : "[" + routeTag + "] ";
        if (data == null) {
            return prefix + "执行成功（空结果）";
        }
        if (data instanceof Map) {
            Map<?, ?> map = (Map<?, ?>) data;
            String core = summarizeMapCore(map);
            if (core != null) {
                return prefix + core;
            }
            if (map.get("summary") instanceof Map) {
                String nested = summarizeMapCore((Map<?, ?>) map.get("summary"));
                if (nested != null) {
                    return prefix + nested;
                }
            }
            return prefix + "执行成功（返回 " + map.size() + " 项字段）";
        }
        if (data instanceof List) {
            return prefix + "查询成功，返回 " + ((List<?>) data).size() + " 条记录";
        }
        return prefix + toolName + " 执行成功";
    }

    private static String summarizeMapCore(Map<?, ?> map) {
        if (map.containsKey("packageNo") && map.get("packageNo") != null) {
            return "成功，关联票据包号 " + map.get("packageNo");
        }
        Object billObj = map.get("bill");
        if (billObj instanceof BillRecord && ((BillRecord) billObj).getPackageNo() != null) {
            return "成功，关联票据包号 " + ((BillRecord) billObj).getPackageNo();
        }
        if (billObj instanceof Map && ((Map<?, ?>) billObj).get("packageNo") != null) {
            return "成功，关联票据包号 " + ((Map<?, ?>) billObj).get("packageNo");
        }
        if (map.containsKey("total")) {
            return "查询成功，命中总数 " + map.get("total");
        }
        Object ruleObj = map.get("rule");
        if (ruleObj instanceof ChaosRuleRecord) {
            ChaosRuleRecord r = (ChaosRuleRecord) ruleObj;
            return "混沌规则已生效 #" + r.getId() + " (" + r.getFaultType() + ")";
        }
        if (ruleObj instanceof Map) {
            Map<?, ?> r = (Map<?, ?>) ruleObj;
            return "混沌规则已生效 #" + r.get("id") + " (" + r.get("faultType") + ")";
        }
        if (map.containsKey("disabledCount")) {
            return "已停用混沌规则 " + map.get("disabledCount") + " 条";
        }
        if (map.containsKey("resolvedBy")) {
            return "完成根因诊断（解析方式：" + map.get("resolvedBy") + "）";
        }
        return null;
    }

    private static String extractSmartRouteTag(String toolName, Map<String, Object> args) {
        if (args == null || args.isEmpty() || toolName == null) {
            return "";
        }
        List<String> parts = new ArrayList<String>();
        for (String key : Arrays.asList("ledgerType", "scope", "mode", "view", "target", "action", "businessCode", "faultType", "formulaType", "cryptoAction", "topic")) {
            Object val = args.get(key);
            if (val != null && !(val instanceof Map) && !(val instanceof List)) {
                String s = String.valueOf(val).trim();
                if (!s.isEmpty()) {
                    parts.add(key + "=" + s);
                    if (parts.size() >= 2) {
                        break;
                    }
                }
            }
        }
        if (parts.isEmpty() && args.get("sections") != null) {
            parts.add("sections=" + args.get("sections"));
        } else if (parts.isEmpty() && args.get("views") != null) {
            parts.add("views=" + args.get("views"));
        }
        return String.join(", ", parts);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> flattenNestedObjects(Map<String, Object> rawArgs, String... nestedKeys) {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        if (rawArgs == null) {
            return out;
        }
        out.putAll(rawArgs);
        for (String key : nestedKeys) {
            Object nested = rawArgs.get(key);
            if (nested instanceof Map) {
                for (Map.Entry<?, ?> e : ((Map<?, ?>) nested).entrySet()) {
                    if (e.getKey() != null && !out.containsKey(String.valueOf(e.getKey()))) {
                        out.put(String.valueOf(e.getKey()), e.getValue());
                    }
                }
            }
        }
        return out;
    }

    private static boolean isHardDeniedName(String name) {
        if (name == null || name.isEmpty()) {
            return false;
        }
        String lower = name.toLowerCase(Locale.ROOT);
        for (String prefix : HARD_DENIED_PREFIXES) {
            if (lower.contains(prefix)) {
                return true;
            }
        }
        return false;
    }

    private static String mapTriggerSource(String channelType) {
        if (CHANNEL_MCP_HTTP.equals(channelType) || CHANNEL_MCP_SSE.equals(channelType)) {
            return "AI_MCP";
        }
        if (CHANNEL_AI_CLI.equals(channelType)) {
            return "AI_CLI";
        }
        return "AI_API";
    }

    private static String normalizeChannel(String channelType) {
        String clean = trimToEmpty(channelType).toUpperCase(Locale.ROOT);
        if (CHANNEL_MCP_HTTP.equals(clean) || CHANNEL_MCP_SSE.equals(clean)
            || CHANNEL_AI_CLI.equals(clean) || CHANNEL_AI_REST.equals(clean)) {
            return clean;
        }
        return CHANNEL_AI_REST;
    }

    private static long elapsedMs(long startNanos) {
        return Math.max(0L, (System.nanoTime() - startNanos) / 1_000_000L);
    }

    private static String requireString(Map<String, Object> args, String key, String label) {
        String val = trimToEmpty(strArg(args, key));
        if (val.isEmpty()) {
            throw new AiAccessException(HttpStatus.BAD_REQUEST, "AI_ARG_REQUIRED", "缺少必填参数 " + key + "（" + label + "）");
        }
        return val;
    }

    private static Long requireLong(Map<String, Object> args, String key, String label) {
        Long val = longArg(args, key);
        if (val == null) {
            throw new AiAccessException(HttpStatus.BAD_REQUEST, "AI_ARG_REQUIRED", "缺少必填整数参数 " + key + "（" + label + "）");
        }
        return val;
    }

    private static String strArg(Map<String, Object> args, String key) {
        if (args == null) {
            return null;
        }
        Object val = args.get(key);
        return val == null ? null : String.valueOf(val);
    }

    private static Long longArg(Map<String, Object> args, String key) {
        if (args == null || !args.containsKey(key) || args.get(key) == null) {
            return null;
        }
        Object val = args.get(key);
        if (val instanceof Number) {
            return ((Number) val).longValue();
        }
        return parseLong(String.valueOf(val));
    }

    private static Integer intObjArg(Map<String, Object> args, String key) {
        Long v = longArg(args, key);
        return v == null ? null : v.intValue();
    }

    private static int intArg(Map<String, Object> args, String key, int defaultValue) {
        Integer v = intObjArg(args, key);
        return v == null ? defaultValue : v;
    }

    private static BigDecimal decimalArg(Map<String, Object> args, String key) {
        if (args == null || args.get(key) == null) {
            return null;
        }
        String raw = String.valueOf(args.get(key)).trim();
        if (raw.isEmpty()) {
            return null;
        }
        try {
            return new BigDecimal(raw);
        } catch (NumberFormatException ex) {
            throw new AiAccessException(HttpStatus.BAD_REQUEST, "AI_ARG_INVALID_NUMBER", "参数 " + key + " 不是合法数字：" + raw);
        }
    }

    private static List<BigDecimal> decimalListArg(Map<String, Object> args, String key) {
        if (args == null || !(args.get(key) instanceof List)) {
            return null;
        }
        List<?> raw = (List<?>) args.get(key);
        List<BigDecimal> out = new ArrayList<BigDecimal>();
        for (Object item : raw) {
            if (item != null && !String.valueOf(item).trim().isEmpty()) {
                try {
                    out.add(new BigDecimal(String.valueOf(item).trim()));
                } catch (NumberFormatException ex) {
                    throw new AiAccessException(HttpStatus.BAD_REQUEST, "AI_ARG_INVALID_NUMBER", "参数 " + key + " 包含非法数字：" + item);
                }
            }
        }
        return out.isEmpty() ? null : out;
    }

    private static List<String> stringListArg(Map<String, Object> args, String key) {
        if (args == null || !(args.get(key) instanceof List)) {
            return null;
        }
        List<?> raw = (List<?>) args.get(key);
        List<String> out = new ArrayList<String>();
        for (Object item : raw) {
            if (item != null && !String.valueOf(item).trim().isEmpty()) {
                out.add(String.valueOf(item).trim());
            }
        }
        return out.isEmpty() ? null : out;
    }

    private static Boolean boolObjArg(Map<String, Object> args, String key) {
        if (args == null || args.get(key) == null) {
            return null;
        }
        Object val = args.get(key);
        if (val instanceof Boolean) {
            return (Boolean) val;
        }
        String s = String.valueOf(val).trim().toLowerCase(Locale.ROOT);
        if (s.isEmpty()) {
            return null;
        }
        return "true".equals(s) || "1".equals(s) || "yes".equals(s);
    }

    private static boolean boolArg(Map<String, Object> args, String key, boolean defaultValue) {
        Boolean v = boolObjArg(args, key);
        return v == null ? defaultValue : v;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> mapArg(Map<String, Object> args, String key) {
        if (args == null || !(args.get(key) instanceof Map)) {
            return null;
        }
        return new LinkedHashMap<String, Object>((Map<String, Object>) args.get(key));
    }

    private static Long parseLong(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        try {
            return Long.parseLong(trimmed);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static LocalDate parseDate(String value) {
        if (value == null || value.trim().isEmpty()) {
            return null;
        }
        try {
            return LocalDate.parse(value.trim());
        } catch (DateTimeParseException ex) {
            throw new AiAccessException(HttpStatus.BAD_REQUEST, "AI_ARG_INVALID_DATE", "日期格式错误（需 yyyy-MM-dd）：" + value);
        }
    }

    private static int clamp(int val, int min, int max) {
        return Math.max(min, Math.min(val, max));
    }

    private static String trimToEmpty(String s) {
        return s == null ? "" : s.trim();
    }

    private static String trimToNull(String s) {
        if (s == null) {
            return null;
        }
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }

    private Map<String, Object> safeRecoveryHint(
        String toolName,
        Map<String, Object> args,
        String errorCode,
        String errorMessage,
        String profile
    ) {
        if (ergonomicsService == null) {
            return null;
        }
        try {
            return ergonomicsService.buildErrorRecoveryHint(toolName, args, errorCode, errorMessage, profile);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String truncate(String s, int maxLen) {
        if (s == null) {
            return null;
        }
        return s.length() <= maxLen ? s : s.substring(0, maxLen - 3) + "...";
    }
}
