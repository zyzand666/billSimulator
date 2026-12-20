package com.finance.billsim.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.finance.billsim.domain.DevWorkstationRecord;
import com.finance.billsim.domain.DownlinkRouteRuleRecord;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.protocol.TransportHeaderCodec;
import com.finance.billsim.web.AutomationConfigController;
import com.finance.billsim.web.BusinessSubjectAdminController;
import com.finance.billsim.web.BusinessSubjectNotificationRequest;
import com.finance.billsim.web.ChannelSessionActionRequest;
import com.finance.billsim.web.ChannelSessionController;
import com.finance.billsim.web.DownlinkAdminController;
import com.finance.billsim.web.DownlinkSmartRoutingController;
import com.finance.billsim.web.ExchangeController;
import com.finance.billsim.web.ExternalFileController;
import com.finance.billsim.web.FileAdminController;
import com.finance.billsim.web.LoadTestRequest;
import com.finance.billsim.web.LoadTestSinkConfigRequest;
import com.finance.billsim.web.Mem006UplinkRequest;
import com.finance.billsim.web.Mem007UplinkRequest;
import com.finance.billsim.web.MessageAdminController;
import com.finance.billsim.web.ParameterConfigController;
import com.finance.billsim.web.PaymentAdminController;
import com.finance.billsim.web.Pkm004KeyUpdateRequest;
import com.finance.billsim.web.PkmAdminController;
import com.finance.billsim.web.PkmChannelRequest;
import com.finance.billsim.web.PublicControlCertificateRequest;
import com.finance.billsim.web.PublicControlController;
import com.finance.billsim.web.PublicControlFreeFormatRequest;
import com.finance.billsim.web.PublicControlMessageRequest;
import com.finance.billsim.web.PublicControlQueryRequest;
import com.finance.billsim.web.PublicControlReplyRequest;
import com.finance.billsim.web.ScenarioAdminController;
import com.finance.billsim.web.SystemDatabaseController;
import com.finance.billsim.web.TradeAdminController;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.Base64;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;

/**
 * 扩展 AI 原子工具注册器（在既有 37 项基础上补充 25 项纯只读深度查询/开发提效工具 + 14 项受控联调动作，总计 76 项）。
 *
 * <p>严格遵守安全红线：不暴露任何修改全局营业日、触发全库日终、修改全局安全门禁/默认应答策略、
 * 删除主数据、修改共享渠道默认回调地址、清空全库血缘或全局强制退出/故障广播的工具；
 * 所有受控写工具均限定单对象/单批次并走真实协议与校验链路。
 */
@Component
public class AiExtendedToolRegistrar {
    private static final String CAT_ENV = "ENV_AND_ACCESS";
    private static final String CAT_MESSAGES = "MESSAGES_AND_DIAGNOSIS";
    private static final String CAT_LEDGERS = "TRADES_AND_LEDGERS";
    private static final String CAT_SCENARIO = "SCENARIO_AND_TIMEWARP";
    private static final String CAT_CHAOS = "CHAOS_AND_PROTOCOL";
    private static final int MAX_RAW_INBOUND_BYTES = 4 * 1024 * 1024;
    private static final Pattern XML_NS_CODE_PATTERN = Pattern.compile("urn:cpes:([A-Za-z]{3}\\.[0-9]{3}\\.[0-9]{3})");
    private static final Pattern XML_MSG_ID_PATTERN = Pattern.compile("<MsgId>\\s*<Id>\\s*([0-9]{33})\\s*</Id>");
    private static final Pattern SIX_DIGIT_CHANNEL_PATTERN = Pattern.compile("^[0-9]{6}$");

    private final ChannelSessionController channelSessionController;
    private final BusinessSubjectAdminController businessSubjectAdminController;
    private final BusinessSubjectMapper businessSubjectMapper;
    private final MessageAdminController messageAdminController;
    private final MessageTraceService messageTraceService;
    private final PkmAdminController pkmAdminController;
    private final PublicControlController publicControlController;
    private final TradeAdminController tradeAdminController;
    private final SingleBillTimeWarpService timeWarpService;
    private final ScenarioAdminController scenarioAdminController;
    private final DownlinkAdminController downlinkAdminController;
    private final DownlinkManagementService downlinkManagementService;
    private final DownlinkSmartRoutingController smartRoutingController;
    private final DownlinkSmartRoutingService smartRoutingService;
    private final DayEndQueryService dayEndQueryService;
    private final FileQueryService fileQueryService;
    private final FileAdminController fileAdminController;
    private final ExternalFileController externalFileController;
    private final ParameterConfigController parameterConfigController;
    private final AutomationConfigController automationConfigController;
    private final SystemDatabaseController systemDatabaseController;
    private final PaymentAdminController paymentAdminController;
    private final IdeDictionaryAndSampleService dictionaryAndSampleService;
    private final IdeEnvironmentEventBus ideEnvironmentEventBus;
    private final CommandCenterQueryService commandCenterQueryService;
    private final BusinessDateService businessDateService;
    private final ExchangeController exchangeController;
    private final TransportHeaderFactory transportHeaderFactory;
    private final TransportHeaderCodec transportHeaderCodec;
    private final CpesRulesKnowledgeService rulesKnowledgeService;
    private final CpesKnowledgeBaseService knowledgeBaseService;
    private final AiToolErgonomicsService ergonomicsService;
    private final AiExtendedErgonomicsService extendedErgonomicsService;
    private final AiDeveloperAndQaToolsService devAndQaToolsService;
    private final AiPlaybookService playbookService;
    private final MessageIdService messageIdService;
    private final Ccm013CertificateService certificateService;
    private final LoadTestEngineService loadTestEngineService;
    private final AiPersonalContextService personalContextService;
    private final int serverPort;
    private final ObjectMapper objectMapper;

    /**
     * 构造扩展 AI 工具注册器并注入既有业务控制器与只读查询服务。
     */
    @Autowired
    public AiExtendedToolRegistrar(
        ChannelSessionController channelSessionController,
        BusinessSubjectAdminController businessSubjectAdminController,
        BusinessSubjectMapper businessSubjectMapper,
        MessageAdminController messageAdminController,
        MessageTraceService messageTraceService,
        PkmAdminController pkmAdminController,
        PublicControlController publicControlController,
        TradeAdminController tradeAdminController,
        SingleBillTimeWarpService timeWarpService,
        ScenarioAdminController scenarioAdminController,
        DownlinkAdminController downlinkAdminController,
        DownlinkManagementService downlinkManagementService,
        DownlinkSmartRoutingController smartRoutingController,
        DownlinkSmartRoutingService smartRoutingService,
        DayEndQueryService dayEndQueryService,
        FileQueryService fileQueryService,
        FileAdminController fileAdminController,
        ExternalFileController externalFileController,
        ParameterConfigController parameterConfigController,
        AutomationConfigController automationConfigController,
        SystemDatabaseController systemDatabaseController,
        PaymentAdminController paymentAdminController,
        IdeDictionaryAndSampleService dictionaryAndSampleService,
        IdeEnvironmentEventBus ideEnvironmentEventBus,
        CommandCenterQueryService commandCenterQueryService,
        BusinessDateService businessDateService,
        ExchangeController exchangeController,
        TransportHeaderFactory transportHeaderFactory,
        TransportHeaderCodec transportHeaderCodec,
        CpesRulesKnowledgeService rulesKnowledgeService,
        CpesKnowledgeBaseService knowledgeBaseService,
        AiToolErgonomicsService ergonomicsService,
        AiExtendedErgonomicsService extendedErgonomicsService,
        AiDeveloperAndQaToolsService devAndQaToolsService,
        AiPlaybookService playbookService,
        MessageIdService messageIdService,
        Ccm013CertificateService certificateService,
        LoadTestEngineService loadTestEngineService,
        AiPersonalContextService personalContextService,
        @Value("${server.port:8080}") int serverPort,
        ObjectMapper objectMapper
    ) {
        this.channelSessionController = channelSessionController;
        this.businessSubjectAdminController = businessSubjectAdminController;
        this.businessSubjectMapper = businessSubjectMapper;
        this.messageAdminController = messageAdminController;
        this.messageTraceService = messageTraceService;
        this.pkmAdminController = pkmAdminController;
        this.publicControlController = publicControlController;
        this.tradeAdminController = tradeAdminController;
        this.timeWarpService = timeWarpService;
        this.scenarioAdminController = scenarioAdminController;
        this.downlinkAdminController = downlinkAdminController;
        this.downlinkManagementService = downlinkManagementService;
        this.smartRoutingController = smartRoutingController;
        this.smartRoutingService = smartRoutingService;
        this.dayEndQueryService = dayEndQueryService;
        this.fileQueryService = fileQueryService;
        this.fileAdminController = fileAdminController;
        this.externalFileController = externalFileController;
        this.parameterConfigController = parameterConfigController;
        this.automationConfigController = automationConfigController;
        this.systemDatabaseController = systemDatabaseController;
        this.paymentAdminController = paymentAdminController;
        this.dictionaryAndSampleService = dictionaryAndSampleService;
        this.ideEnvironmentEventBus = ideEnvironmentEventBus;
        this.commandCenterQueryService = commandCenterQueryService;
        this.businessDateService = businessDateService;
        this.exchangeController = exchangeController;
        this.transportHeaderFactory = transportHeaderFactory;
        this.transportHeaderCodec = transportHeaderCodec;
        this.rulesKnowledgeService = rulesKnowledgeService;
        this.knowledgeBaseService = knowledgeBaseService;
        this.ergonomicsService = ergonomicsService;
        this.extendedErgonomicsService = extendedErgonomicsService;
        this.devAndQaToolsService = devAndQaToolsService;
        this.playbookService = playbookService;
        this.messageIdService = messageIdService;
        this.certificateService = certificateService;
        this.loadTestEngineService = loadTestEngineService;
        this.personalContextService = personalContextService;
        this.serverPort = serverPort > 0 ? serverPort : 8080;
        this.objectMapper = objectMapper;
    }

    /**
     * 将全部扩展工具注册进 {@link AiToolRegistry}。
     *
     * @param registry 目标统一工具注册表。
     */
    void registerAll(AiToolRegistry registry) {
        registerExtendedReadTools(registry);
        registerExtendedWriteTools(registry);
    }

    private void registerExtendedReadTools(AiToolRegistry registry) {
        // 1. 渠道会话与登录事件诊断
        registry.registerTool(
            new AiToolDefinition(
                "cpes_query_channel_sessions",
                "查询渠道登录会话、五维健康矩阵与会话事件",
                CAT_ENV,
                "环境与门禁",
                AiToolDefinition.ACCESS_READ,
                "查询全部渠道会话列表、五维联调就绪矩阵，或指定 6 位 channelCode 查看该渠道会话详情、三类状态诊断与登录/退出/强制退出历史事件。",
                "只读查询",
                "call cpes_query_channel_sessions '{\"channelCode\":\"100596\"}'",
                AiToolSchemaBuilder.object()
                    .stringProp("channelCode", "可选 6 位渠道号；传入时返回该渠道会话详情、诊断与最近事件", false)
                    .stringProp("status", "列表模式下的会话状态过滤：LOGGED_IN/LOGGED_OUT/FORCED_OUT", false)
                    .stringProp("keyword", "渠道代码或名称关键字", false)
                    .intProp("page", "事件分页页码，默认 0", false)
                    .intProp("size", "事件分页大小（20~100，默认 20）", false)
                    .build(),
                AiToolSchemaBuilder.example("status", "")
            ),
            (args, ch, ip) -> {
                String code = trimToEmpty(strArg(args, "channelCode"));
                Map<String, Object> out = new LinkedHashMap<String, Object>();
                if (!code.isEmpty()) {
                    out.put("channelCode", code);
                    out.put("session", channelSessionController.detail(code));
                    ResponseEntity<Map<String, Object>> diag = channelSessionController.diagnostics(code);
                    out.put("diagnostics", diag.getStatusCode().is2xxSuccessful() ? diag.getBody() : null);
                    out.put("events", channelSessionController.events(
                        code, Math.max(0, intArg(args, "page", 0)), clamp(intArg(args, "size", 20), 20, 100)
                    ));
                    return out;
                }
                out.put("sessions", channelSessionController.list(trimToNull(strArg(args, "status")), trimToNull(strArg(args, "keyword"))));
                out.put("readiness", channelSessionController.readiness());
                return out;
            }
        );

        // 2. 企业主体准入资格校验
        registry.registerTool(
            new AiToolDefinition(
                "cpes_check_entity_eligibility",
                "校验企业主体与账号 CPES 准入资格",
                CAT_ENV,
                "环境与门禁",
                AiToolDefinition.ACCESS_READ,
                "按 6 位 channelCode 与企业识别码/票据账号/社会信用代码校验该主体是否已有效报备并具备办理票据业务资格。",
                "只读校验，不修改主数据",
                "call cpes_check_entity_eligibility '{\"channelCode\":\"100596\",\"identifier\":\"...\"}'",
                AiToolSchemaBuilder.object()
                    .stringProp("channelCode", "6 位业务办理渠道代码（必填）", true)
                    .stringProp("identifier", "企业主体识别码、票据账号或统一社会信用代码（必填）", true)
                    .build(),
                AiToolSchemaBuilder.example("channelCode", "100596", "identifier", "ENTHH1000000111002000")
            ),
            (args, ch, ip) -> {
                String channelCode = requireString(args, "channelCode", "渠道代码");
                String identifier = requireString(args, "identifier", "主体标识");
                try {
                    return businessSubjectAdminController.eligibility(channelCode, identifier);
                } catch (BusinessValidationException ex) {
                    Map<String, Object> denied = new LinkedHashMap<String, Object>();
                    denied.put("eligible", false);
                    denied.put("channelCode", channelCode);
                    denied.put("identifier", identifier);
                    denied.put("reasonCode", ex.getCode());
                    denied.put("reasonMessage", ex.getMessage());
                    return denied;
                }
            }
        );

        // 3. 主数据变更事件历史
        registry.registerTool(
            new AiToolDefinition(
                "cpes_query_subject_events",
                "查询业务主体主数据变更历史事件",
                CAT_ENV,
                "环境与门禁",
                AiToolDefinition.ACCESS_READ,
                "分页查询企业报备、变更、销户以及渠道/机构参与者维护的历史事件流，支持按渠道、主体类型、报文号筛选。",
                "只读查询",
                "call cpes_query_subject_events '{\"size\":20}'",
                AiToolSchemaBuilder.object()
                    .stringProp("channelCode", "可选 6 位渠道号", false)
                    .stringProp("entityType", "可选主体类型：ENTERPRISE/BRANCH/CHANNEL/TRADER", false)
                    .stringProp("entityKey", "可选主体键关键字", false)
                    .stringProp("messageCode", "可选触发报文号，如 MEM.007.001", false)
                    .stringProp("eventType", "可选事件类型", false)
                    .intProp("page", "页码，默认 0", false)
                    .intProp("size", "每页条数（1~100，默认 20）", false)
                    .build(),
                AiToolSchemaBuilder.example("page", 0, "size", 20)
            ),
            (args, ch, ip) -> {
                int page = Math.max(0, intArg(args, "page", 0));
                int size = clamp(intArg(args, "size", 20), 1, 100);
                String chCode = trimToEmpty(strArg(args, "channelCode"));
                String eType = trimToEmpty(strArg(args, "entityType"));
                String eKey = trimToEmpty(strArg(args, "entityKey"));
                String mCode = trimToEmpty(strArg(args, "messageCode"));
                String evType = trimToEmpty(strArg(args, "eventType"));
                Map<String, Object> out = new LinkedHashMap<String, Object>();
                out.put("items", businessSubjectMapper.findEventPage(page * size, size, chCode, eType, eKey, mCode, evType));
                out.put("total", businessSubjectMapper.countEventPage(chCode, eType, eKey, mCode, evType));
                out.put("page", page);
                out.put("size", size);
                return out;
            }
        );

        // 4. 单报文完整对话链与业务案例泳道
        registry.registerTool(
            new AiToolDefinition(
                "cpes_query_message_conversation",
                "查询报文对话链或业务案例实景泳道",
                CAT_MESSAGES,
                "报文与诊断",
                AiToolDefinition.ACCESS_READ,
                "按报文数据库主键 messageId 查完整同会话上下文报文对话链，或按 businessCaseId 直接拉取业务案例级实景因果泳道。",
                "只读查询",
                "call cpes_query_message_conversation '{\"messageId\":1}'",
                AiToolSchemaBuilder.object()
                    .intProp("messageId", "报文数据库主键 ID（与 businessCaseId 二选一）", false)
                    .intProp("businessCaseId", "业务案例主键 ID（与 messageId 二选一）", false)
                    .build(),
                AiToolSchemaBuilder.example("messageId", 1)
            ),
            (args, ch, ip) -> {
                Long caseId = longArg(args, "businessCaseId");
                Long msgId = longArg(args, "messageId");
                if (caseId == null && msgId == null) {
                    throw new AiAccessException(HttpStatus.BAD_REQUEST, "CONVERSATION_KEY_REQUIRED", "请提供 messageId 或 businessCaseId");
                }
                Map<String, Object> out = new LinkedHashMap<String, Object>();
                if (caseId != null) {
                    Map<String, Object> trace = messageTraceService.traceByBusinessCaseId(caseId);
                    if (trace == null) {
                        throw new AiAccessException(HttpStatus.NOT_FOUND, "BUSINESS_CASE_NOT_FOUND", "业务案例不存在 #" + caseId);
                    }
                    out.put("businessCaseId", caseId);
                    out.put("trace", trace);
                }
                if (msgId != null) {
                    out.put("messageId", msgId);
                    out.put("conversation", messageAdminController.conversation(msgId));
                }
                return out;
            }
        );

        // 5. 协议异常补收历史查询
        registry.registerTool(
            new AiToolDefinition(
                "cpes_query_protocol_failure_attempts",
                "查询协议异常补收重试历史记录",
                CAT_MESSAGES,
                "报文与诊断",
                AiToolDefinition.ACCESS_READ,
                "按 failureId 查询单条协议异常的历次补收尝试明细，或不传 failureId 查询全局最近补收尝试记录。",
                "只读查询",
                "call cpes_query_protocol_failure_attempts '{\"limit\":30}'",
                AiToolSchemaBuilder.object()
                    .intProp("failureId", "可选协议异常主键 ID；为空时查最近全局补收记录", false)
                    .intProp("limit", "全局模式最多返回条数（1~100，默认 30）", false)
                    .build(),
                AiToolSchemaBuilder.example("limit", 20)
            ),
            (args, ch, ip) -> {
                Long failureId = longArg(args, "failureId");
                Map<String, Object> out = new LinkedHashMap<String, Object>();
                if (failureId != null) {
                    out.put("failureId", failureId);
                    out.put("attempts", messageAdminController.protocolFailureAttempts(failureId));
                } else {
                    int limit = clamp(intArg(args, "limit", 30), 1, 100);
                    out.put("attempts", messageAdminController.recentProtocolFailureAttempts(limit));
                }
                return out;
            }
        );

        // 6. PKM SM2 公钥历史版本查询
        registry.registerTool(
            new AiToolDefinition(
                "cpes_query_pkm_key_history",
                "查询渠道 SM2 加密公钥历史版本演进",
                CAT_ENV,
                "环境与门禁",
                AiToolDefinition.ACCESS_READ,
                "按 6 位渠道号与密钥类型（CHANNEL / SYSTEM_DELIVERY）查询全部 SM2 公钥历史版本与生效状态。",
                "只读查询",
                "call cpes_query_pkm_key_history '{\"memberId\":\"100001\",\"keyType\":\"CHANNEL\"}'",
                AiToolSchemaBuilder.object()
                    .stringProp("memberId", "6 位业务办理渠道代码（必填）", true)
                    .enumProp("keyType", "密钥类型：CHANNEL(渠道公钥，默认) / SYSTEM_DELIVERY(系统下发加密公钥)", AiToolSchemaBuilder.enums("CHANNEL", "SYSTEM_DELIVERY"), false)
                    .build(),
                AiToolSchemaBuilder.example("memberId", "100001", "keyType", "CHANNEL")
            ),
            (args, ch, ip) -> {
                String memberId = requireString(args, "memberId", "渠道代码");
                String keyType = trimToEmpty(strArg(args, "keyType"));
                if (keyType.isEmpty()) {
                    keyType = "CHANNEL";
                }
                return pkmAdminController.keyHistory(memberId, keyType);
            }
        );

        // 7. 公共控制证书、基础数据目录与可查复下行查询书
        registry.registerTool(
            new AiToolDefinition(
                "cpes_query_public_control_details",
                "查询数字证书注册表、附录2基础数据与可查复查询书",
                CAT_ENV,
                "环境与门禁",
                AiToolDefinition.ACCESS_READ,
                "读取 CCM.013 票交所/渠道数字证书绑定总览、CCM.002 附录 2 公共数据类别目录，以及跨分页可查复的下行 CCM.009 业务查询书列表。",
                "只读查询",
                "call cpes_query_public_control_details '{\"scope\":\"all\"}'",
                AiToolSchemaBuilder.object()
                    .enumProp("scope", "范围：all(全部)/certificates(证书注册表)/commonData(附录2基础数据目录)/downlinkQueries(可查复CCM009)", AiToolSchemaBuilder.enums("all", "certificates", "commonData", "downlinkQueries"), false)
                    .intProp("limit", "下行查询书返回上限（1~50，默认 20）", false)
                    .build(),
                AiToolSchemaBuilder.example("scope", "all", "limit", 20)
            ),
            (args, ch, ip) -> {
                String scope = trimToEmpty(strArg(args, "scope"));
                if (scope.isEmpty()) {
                    scope = "all";
                }
                Map<String, Object> out = new LinkedHashMap<String, Object>();
                if ("all".equalsIgnoreCase(scope) || "certificates".equalsIgnoreCase(scope)) {
                    out.put("certificates", publicControlController.certificates());
                }
                if ("all".equalsIgnoreCase(scope) || "commonData".equalsIgnoreCase(scope)) {
                    out.put("commonDataCatalog", publicControlController.commonData());
                }
                if ("all".equalsIgnoreCase(scope) || "downlinkQueries".equalsIgnoreCase(scope)) {
                    out.put("downlinkQueries", publicControlController.downlinkQueries(clamp(intArg(args, "limit", 20), 1, 50)));
                }
                return out;
            }
        );

        // 8. 转贴现/回购/再贴现候选可交易票据与动作模板一步查询
        registry.registerTool(
            new AiToolDefinition(
                "cpes_query_trade_eligible_bills",
                "查询可交易电票、活跃机构及交易/再贴现动作模板",
                CAT_LEDGERS,
                "交易与台账",
                AiToolDefinition.ACCESS_READ,
                "筛选当前已收票、可流通、未冻结/止付/结清/逾期且未到期的合规电票（附带持票机构是否具备活跃交易员与回头票风险标记），同步返回活跃 9 位机构清单；传入 action（如 DIALOGUE_INITIATE / REDISCOUNT_APPLY / CLICK_INITIATE / ANONYMOUS_INITIATE / DIALOGUE_RESPOND 等）即可一步获得该动作精确的 payloadFields 说明、在途单号 openTargets 与可直接照抄传给 cpes_trade_and_rediscount_action 的 readyToCallArguments。",
                "只读候选查询",
                "call cpes_query_trade_eligible_bills '{\"action\":\"DIALOGUE_INITIATE\",\"limit\":20}'",
                AiToolSchemaBuilder.object()
                    .intProp("limit", "最多返回候选票据条数（1~100，默认 30）", false)
                    .enumProp(
                        "action",
                        "可选目标交易/再贴现动作，用于直接生成该动作的 payloadFields、在途单号与 readyToCallArguments",
                        AiToolSchemaBuilder.enums(
                            "DIALOGUE_INITIATE",
                            "DIALOGUE_MODIFY",
                            "DIALOGUE_RESPOND",
                            "INQUIRY_INITIATE",
                            "INQUIRY_MODIFY",
                            "INQUIRY_CANCEL",
                            "CLICK_INITIATE",
                            "CLICK_RESPOND",
                            "CLICK_CANCEL",
                            "ANONYMOUS_INITIATE",
                            "ANONYMOUS_SUBMIT_BILLS",
                            "ANONYMOUS_CANCEL",
                            "REDISCOUNT_APPLY",
                            "REDISCOUNT_APPROVE",
                            "REDISCOUNT_REJECT",
                            "REDISCOUNT_VOID",
                            "REDISCOUNT_CREDIT_NOTICE",
                            "REDISCOUNT_RELATION_NOTICE"
                        ),
                        false
                    )
                    .enumProp(
                        "businessType",
                        "可选业务类型提示：BT01(转贴现)/BT02(质押式回购)/BT03(买断式回购)/RBT01(买断再贴现)/RBT02(质押式再贴现)",
                        AiToolSchemaBuilder.enums("BT01", "BT02", "BT03", "RBT01", "RBT02"),
                        false
                    )
                    .intProp("billId", "可选指定标的票据 ID，用于基于该票生成 readyToCallArguments", false)
                    .stringProp("packageNo", "可选 30 位票据包号", false)
                    .build(),
                AiToolSchemaBuilder.example("action", "DIALOGUE_INITIATE", "limit", 20)
            ),
            (args, ch, ip) -> ergonomicsService.queryTradeEligibleBillsWithGuidance(args)
        );

        // 9. 再贴现双维度授信水位与受理关系试算
        registry.registerTool(
            new AiToolDefinition(
                "cpes_query_rediscount_quota_summary",
                "查询再贴现授信余额/月累额水位与受理关系",
                CAT_LEDGERS,
                "交易与台账",
                AiToolDefinition.ACCESS_READ,
                "按 9 位机构参与者代码聚合人行再贴现授信余额（authType=2）、当月累计发生额（authType=3）的限额、已用额、剩余额与占用百分比，以及有效受理关系。",
                "只读计算",
                "call cpes_query_rediscount_quota_summary '{\"branchCode\":\"000023129\"}'",
                AiToolSchemaBuilder.object()
                    .stringProp("branchCode", "9 位申请机构参与者代码（必填）", true)
                    .build(),
                AiToolSchemaBuilder.example("branchCode", "000023129")
            ),
            (args, ch, ip) -> tradeAdminController.rediscountQuotaSummary(requireString(args, "branchCode", "9 位机构参与者代码"))
        );

        // 10. 单票时空机候选票据包检索
        registry.registerTool(
            new AiToolDefinition(
                "cpes_query_time_warp_eligible_bills",
                "检索支持单票时空机调期的活跃票据包",
                CAT_SCENARIO,
                "造票与时空机",
                AiToolDefinition.ACCESS_READ,
                "按票号或名称关键字检索当前处于活跃状态、支持单票时间折叠（平移出票日/到期日/回购日）的票据包候选清单。",
                "只读查询",
                "call cpes_query_time_warp_eligible_bills '{\"limit\":20}'",
                AiToolSchemaBuilder.object()
                    .stringProp("keyword", "可选包号或参与方名称关键字", false)
                    .intProp("limit", "返回上限（1~50，默认 20）", false)
                    .build(),
                AiToolSchemaBuilder.example("keyword", "", "limit", 20)
            ),
            (args, ch, ip) -> timeWarpService.searchEligiblePackages(trimToNull(strArg(args, "keyword")), clamp(intArg(args, "limit", 20), 1, 50))
        );

        // 11. 虚拟应答场景规则只读查询
        registry.registerTool(
            new AiToolDefinition(
                "cpes_query_scenario_rules",
                "查询虚拟机构应答场景规则配置",
                CAT_ENV,
                "环境与门禁",
                AiToolDefinition.ACCESS_READ,
                "只读列出当前已配置的虚拟机构自定义应答场景规则（延迟响应、指定拒绝码、模拟无响应等规则清单）。",
                "只读查询",
                "call cpes_query_scenario_rules '{}'",
                AiToolSchemaBuilder.object().build(),
                AiToolSchemaBuilder.example()
            ),
            (args, ch, ip) -> {
                java.util.List<?> rules = scenarioAdminController.list();
                Map<String, Object> out = new LinkedHashMap<String, Object>();
                out.put("total", rules == null ? 0 : rules.size());
                out.put("rules", rules == null ? Collections.emptyList() : rules);
                return out;
            }
        );

        // 12. 下行回调路由配置查询与连通性探针
        registry.registerTool(
            new AiToolDefinition(
                "cpes_query_downlink_endpoints",
                "查询三级下行回调地址配置与连通性探针",
                CAT_MESSAGES,
                "报文与诊断",
                AiToolDefinition.ACCESS_READ,
                "查询外部渠道三级下行回调地址配置（渠道专属热配置 > 运行时全局默认 > 启动配置），并可选设置 probe=true 对目标渠道或指定 URL 执行安全 HTTP 连通性探测。",
                "只读查询（探针仅发单次带超时的 HTTP 探测，不改配置）",
                "call cpes_query_downlink_endpoints '{\"probe\":false}'",
                AiToolSchemaBuilder.object()
                    .boolProp("probe", "是否执行连通性探测，默认 false", false)
                    .stringProp("targetChannelCode", "probe=true 时可选目标 6 位渠道号", false)
                    .stringProp("endpointUrl", "probe=true 时可选显式回调 URL", false)
                    .build(),
                AiToolSchemaBuilder.example("probe", false)
            ),
            (args, ch, ip) -> {
                Map<String, Object> out = new LinkedHashMap<String, Object>(downlinkAdminController.endpoints());
                if (boolArg(args, "probe", false)) {
                    Map<String, String> probeReq = new LinkedHashMap<String, String>();
                    probeReq.put("targetChannelCode", trimToEmpty(strArg(args, "targetChannelCode")));
                    probeReq.put("endpointUrl", trimToEmpty(strArg(args, "endpointUrl")));
                    out.put("probeResult", downlinkAdminController.probeEndpoint(probeReq));
                }
                return out;
            }
        );

        // 13. 单次日终运行检查点明细与关联文件集
        registry.registerTool(
            new AiToolDefinition(
                "cpes_query_day_end_run_detail",
                "查询单次日终运行检查点明细与关联文件集",
                CAT_LEDGERS,
                "交易与台账",
                AiToolDefinition.ACCESS_READ,
                "按日终运行主键 runId 查询该次运行的逐笔检查点明细，若为日终文件生成运行则同时返回关联的 6 类批量文件任务。",
                "严格只读，不触发重跑或切日",
                "call cpes_query_day_end_run_detail '{\"runId\":1}'",
                AiToolSchemaBuilder.object()
                    .intProp("runId", "日终运行主键 ID（必填）", true)
                    .build(),
                AiToolSchemaBuilder.example("runId", 1)
            ),
            (args, ch, ip) -> {
                Long runId = requireLong(args, "runId", "日终运行 ID");
                Map<String, Object> detail = dayEndQueryService.detail(runId);
                if (detail == null || detail.isEmpty()) {
                    throw new AiAccessException(HttpStatus.NOT_FOUND, "DAY_END_RUN_NOT_FOUND", "日终运行不存在 #" + runId);
                }
                Map<String, Object> out = new LinkedHashMap<String, Object>(detail);
                Map<String, Object> linkedFiles = fileQueryService.dayEndFiles(runId);
                if (linkedFiles != null && !linkedFiles.isEmpty()) {
                    out.put("dayEndFiles", linkedFiles);
                }
                return out;
            }
        );

        // 14. 批量文件规范定义、外部可拉取文件清单与对账差异溯源
        registry.registerTool(
            new AiToolDefinition(
                "cpes_query_reconciliation_and_file_meta",
                "查询批量文件规范、外部可拉取文件与对账差异溯源",
                CAT_LEDGERS,
                "交易与台账",
                AiToolDefinition.ACCESS_READ,
                "查询 6 类日终批量文件规范定义、指定业务日期下外部系统可下载的 AVAILABLE 文件清单；传入 reconciliationRunId 与 differenceId 可精确溯源差异对应的本地报文/票据主键。",
                "严格只读",
                "call cpes_query_reconciliation_and_file_meta '{}'",
                AiToolSchemaBuilder.object()
                    .stringProp("businessDate", "业务日期（yyyy-MM-dd），默认当前营业日", false)
                    .stringProp("fileType", "可选文件类型过滤", false)
                    .intProp("reconciliationRunId", "可选对账运行主键（用于差异溯源）", false)
                    .intProp("differenceId", "可选对账差异主键（配合 reconciliationRunId 使用）", false)
                    .build(),
                AiToolSchemaBuilder.example()
            ),
            (args, ch, ip) -> {
                LocalDate bizDate = parseDate(strArg(args, "businessDate"));
                if (bizDate == null) {
                    bizDate = businessDateService.currentDate();
                }
                Map<String, Object> out = new LinkedHashMap<String, Object>();
                out.put("businessDate", bizDate.toString());
                out.put("fileDefinitions", fileAdminController.definitions());
                out.put("externalAvailableFiles", externalFileController.list(bizDate, trimToEmpty(strArg(args, "fileType"))));
                Long reconRunId = longArg(args, "reconciliationRunId");
                Long diffId = longArg(args, "differenceId");
                if (reconRunId != null && diffId != null) {
                    out.put("differenceSource", fileQueryService.reconciliationSource(reconRunId, diffId));
                }
                return out;
            }
        );

        // 15. 全站运行参数、数据库方言、防背刺变更事件与全景快照
        registry.registerTool(
            new AiToolDefinition(
                "cpes_query_system_config_and_runtime",
                "查询全站运行参数、数据库方言、共享环境变更与态势快照",
                CAT_ENV,
                "环境与门禁",
                AiToolDefinition.ACCESS_READ,
                "一次性只读获取入站校验与三级门禁配置、营业窗口与结算截止时间、贸易背景校验模式与单据上限、日终/提示付款调度开关、数据库兼容方言状态（PG/DM8/GaussDB/H2）、近期共享环境防背刺变更事件及全景指挥快照。",
                "严格只读，绝不修改任何全局配置",
                "call cpes_query_system_config_and_runtime '{\"includeCommandCenter\":false}'",
                AiToolSchemaBuilder.object()
                    .stringProp("channelCode", "可选 6 位渠道号，用于筛选该渠道专属共享环境防背刺变更事件", false)
                    .boolProp("includeCommandCenter", "是否附带全景指挥大屏统计快照，默认 false（按需开启节省 token）", false)
                    .build(),
                AiToolSchemaBuilder.example("includeCommandCenter", false)
            ),
            (args, ch, ip) -> {
                Map<String, Object> out = new LinkedHashMap<String, Object>();
                out.put("inboundValidationAndGates", parameterConfigController.inboundValidation());
                out.put("tradeValidation", parameterConfigController.tradeValidation());
                out.put("automationSchedulers", automationConfigController.settings());
                out.put("database", systemDatabaseController.database());
                out.put("recentEnvironmentEvents", ideEnvironmentEventBus.recent(trimToEmpty(strArg(args, "channelCode")), 20));
                if (boolArg(args, "includeCommandCenter", false)) {
                    out.put("commandCenterSnapshot", commandCenterQueryService.snapshot(false));
                }
                return out;
            }
        );

        // 16. CPES 业务规则、流转矩阵、交互时序、校验规范、AR/NT 通知场景与完整错误码知识库
        registry.registerTool(
            new AiToolDefinition(
                "cpes_query_rules_and_flows",
                "查询 CPES 业务规则、状态流转、交互时序、校验规范与错误码",
                CAT_CHAOS,
                "混沌与协议助手",
                AiToolDefinition.ACCESS_READ,
                "权威只读规则知识库，按 topic 分主题精准查询：OVERVIEW(规则索引)、PROTOCOL_SPEC(191B报头逐字段偏移/33位MsgId/30位包号/XML声明与SM2签名规范)、STATE_MACHINE(票据状态×流通状态流转矩阵与拆包保留规则)、BUSINESS_FLOWS(端到端报文交互时序)、VALIDATION_RULES(安全门禁/营业窗口/出票同法人/贴现质押追索/交易与再贴现公式/贸易背景三档校验)、NOTIFICATION_SCENARIOS(全部27项CIM.019 AR与CIM.018 NT触发矩阵)、ERROR_CODES(完整协议与业务错误码排错库)。配合 cpes_protocol_assistant(mode=SCHEMA/SAMPLE) 可获得单报文完整 XSD 约束与样例。",
                "纯只读静态权威规范查询，零副作用",
                "rules -Topic STATE_MACHINE -Keyword 背书",
                AiToolSchemaBuilder.object()
                    .enumProp(
                        "topic",
                        "查询主题（默认 OVERVIEW）：OVERVIEW / PROTOCOL_SPEC / STATE_MACHINE / BUSINESS_FLOWS / VALIDATION_RULES / NOTIFICATION_SCENARIOS / ERROR_CODES",
                        AiToolSchemaBuilder.enums(
                            "OVERVIEW",
                            "PROTOCOL_SPEC",
                            "STATE_MACHINE",
                            "BUSINESS_FLOWS",
                            "VALIDATION_RULES",
                            "NOTIFICATION_SCENARIOS",
                            "ERROR_CODES"
                        ),
                        false
                    )
                    .stringProp("domain", "可选领域/分组过滤（如 NES / CES_TRADE / SECURITY_GATES / TRADE_AND_REPO / AR / NT / HEADER / BILL_STATE）", false)
                    .stringProp("messageCode", "可选报文号过滤（如 NES.006 / CIM.031 / CES.004）", false)
                    .stringProp("keyword", "可选中文或代码关键字过滤（如 同法人 / 拆包 / DVP / SetAmt / AR05）", false)
                    .build(),
                AiToolSchemaBuilder.example("topic", "STATE_MACHINE", "domain", "NES")
            ),
            (args, ch, ip) -> rulesKnowledgeService.query(
                strArg(args, "topic"),
                strArg(args, "domain"),
                strArg(args, "messageCode"),
                strArg(args, "keyword")
            )
        );

        // 17. CPES 官方规范全文知识库检索（覆盖 8 本 V1.4 接口分册、全部附录、业务指南与 269 份 Schema 文档）
        registry.registerTool(
            new AiToolDefinition(
                "cpes_kb_search",
                "全文检索 CPES V1.4 官方接口分册、附录、业务指南与 Schema 知识库",
                CAT_CHAOS,
                "混沌与协议助手",
                AiToolDefinition.ACCESS_READ,
                "跨内置全部 311 份 CPES 官方 Markdown 规范资料（8 本 V1.4 接口分册、附录 1/2/6/7/8/9/10/12/13、《上海票据交易所业务指南》、《新一代票据业务系统业务方案》及 269 份 Schema 文档）执行 BM25 + CPES 离线语义词表混合检索：直接支持无空格中文自然语言大白话（如 '票到期拒付后怎么追索'、'质押式回购首期金额怎么算'）、无点报文简写（如 'NES006'）及精确 XML 标签/码值，返回命中意图、出处 docId、章节路径、行号与上下文片段。",
                "纯只读离线知识库检索，零副作用",
                "kb-search -Keyword \"票到期拒付后怎么追索\"",
                AiToolSchemaBuilder.object()
                    .stringProp("query", "检索问句或关键字（必填，支持中文自然语言大白话、无点报文号如 'NES006' 或多词组合如 '质押式回购 SetAmt'）", true)
                    .enumProp(
                        "category",
                        "检索范围：CORE(核心规范+附录+指南，默认) / ALL(含全部269份Schema文档) / V1.4_SPEC / APPENDIX / BATCH_FILES / BUSINESS_GUIDE / SCHEMA_DOC",
                        AiToolSchemaBuilder.enums("CORE", "ALL", "V1.4_SPEC", "APPENDIX", "BATCH_FILES", "BUSINESS_GUIDE", "SCHEMA_DOC"),
                        false
                    )
                    .stringProp("docId", "可选限定单篇文档 ID 或名称片段（如 spec/trade、appendix/6-state-transition）", false)
                    .intProp("limit", "最多返回命中章节数（1~30，默认 10）", false)
                    .build(),
                AiToolSchemaBuilder.example("query", "质押式回购 结算金额", "category", "CORE", "limit", 8)
            ),
            (args, ch, ip) -> knowledgeBaseService.search(
                requireString(args, "query", "检索关键字"),
                strArg(args, "category"),
                strArg(args, "docId"),
                intArg(args, "limit", 10)
            )
        );

        // 18. CPES 官方规范文档目录、章节大纲与原文精准阅读
        registry.registerTool(
            new AiToolDefinition(
                "cpes_kb_read_section",
                "列出 CPES 知识库目录、查看文档大纲或精准读取章节原文",
                CAT_CHAOS,
                "混沌与协议助手",
                AiToolDefinition.ACCESS_READ,
                "按需浏览 CPES 官方规范原文，支持三段式省 Token 阅读：mode=LIST_DOCS 查看全部核心规范 docId；mode=OUTLINE 查看指定文档完整标题大纲与 sectionIndex；mode=READ 按 sectionIndex、headingKeyword 或 startLine/endLine 精准拉取规范原文。",
                "纯只读知识库阅读，自动按 maxChars 截断防溢出",
                "kb-read -DocId spec/trade -Mode OUTLINE",
                AiToolSchemaBuilder.object()
                    .enumProp("mode", "阅读模式：LIST_DOCS(列出文档目录) / OUTLINE(查看章节大纲) / READ(读取章节或行范围原文)", AiToolSchemaBuilder.enums("LIST_DOCS", "OUTLINE", "READ"), false)
                    .enumProp(
                        "category",
                        "mode=LIST_DOCS 时的分类过滤：CORE(默认) / ALL / V1.4_SPEC / APPENDIX / BATCH_FILES / BUSINESS_GUIDE / SCHEMA_DOC",
                        AiToolSchemaBuilder.enums("CORE", "ALL", "V1.4_SPEC", "APPENDIX", "BATCH_FILES", "BUSINESS_GUIDE", "SCHEMA_DOC"),
                        false
                    )
                    .stringProp("docId", "文档 ID（如 spec/overview、spec/non-trade、spec/trade、appendix/6-state-transition、guide/shcpe-business-guide）或文件名关键字", false)
                    .intProp("sectionIndex", "mode=READ 时指定章节序号（来自 OUTLINE 或 cpes_kb_search）", false)
                    .stringProp("headingKeyword", "mode=READ 时按标题关键字定位章节", false)
                    .intProp("startLine", "mode=READ 时起始行号（1 起始）", false)
                    .intProp("endLine", "mode=READ 时截止行号（1 起始）", false)
                    .intProp("maxChars", "最大返回字符数（500~30000，默认 12000）", false)
                    .build(),
                AiToolSchemaBuilder.example("mode", "LIST_DOCS", "category", "CORE")
            ),
            (args, ch, ip) -> knowledgeBaseService.readSection(
                strArg(args, "mode"),
                strArg(args, "category"),
                strArg(args, "docId"),
                intObjArg(args, "sectionIndex"),
                strArg(args, "headingKeyword"),
                intObjArg(args, "startLine"),
                intObjArg(args, "endLine"),
                intObjArg(args, "maxChars")
            )
        );

        // 19. 附录 2 官方全量基础数据与 CDS 码表查询
        registry.registerTool(
            new AiToolDefinition(
                "cpes_kb_lookup_appendix_code",
                "查询《附录2：基础数据清单》全量官方 CDS 码表与运行参数",
                CAT_CHAOS,
                "混沌与协议助手",
                AiToolDefinition.ACCESS_READ,
                "结构化查询《附录2：基础数据清单》全部 570+ 条官方码值与参数（覆盖下发与不下发两张表，含 CDS00001 交易参数、CDS00002 运行时段、CDS00003 省份、CDS00004 机构类别、CDS00015/16 通知场景、CDS00017 历史行为 ET01-ET22、CDS00018 业务与行为映射、CDS00019 动账类型 RE1011..、CDS00021 企业类型等）。支持列举全部 CDS 分类、按码值反查或关键字模糊匹配。",
                "纯只读官方码表查询",
                "kb-code -Code RE1021",
                AiToolSchemaBuilder.object()
                    .stringProp("categoryCode", "可选 CDS 类别代码，如 CDS00001 / CDS00017 / CDS00019 / CDS00021", false)
                    .stringProp("code", "可选码值或数据代码反查，如 RE1021 / ET05 / AR05 / 1100 / CD000005", false)
                    .stringProp("keyword", "可选中文或代码模糊关键字，如 质押式回购 / 截止时点 / 历史行为", false)
                    .boolProp("listCategories", "为 true 时返回全部 CDS 类别汇总（所有过滤条件均为空时自动返回类别汇总）", false)
                    .intProp("limit", "最多返回明细条数（1~200，默认 60）", false)
                    .build(),
                AiToolSchemaBuilder.example("code", "RE1021")
            ),
            (args, ch, ip) -> knowledgeBaseService.lookupAppendixCode(
                strArg(args, "categoryCode"),
                strArg(args, "code"),
                strArg(args, "keyword"),
                boolArg(args, "listCategories", false),
                intArg(args, "limit", 60)
            )
        );

        // 20. 协议报头与 SM2/PKCS#7 密码助手
        registry.registerTool(
            new AiToolDefinition(
                "cpes_protocol_crypto_helper",
                "191B 报头编解码、合规标识生成与 SM2/PKCS#7 签验诊断助手",
                CAT_CHAOS,
                "混沌与协议助手",
                AiToolDefinition.ACCESS_READ,
                "纯离线无状态协议与密码研发助手：DECODE_HEADER（拆解 191B 报头全 20 字段并核对 UTF-8 字节长与 SHA-256）、ENCODE_HEADER（给纯 XML 自动封 191B 报头输出完整载荷与 Base64）、GENERATE_IDS（按当前营业日生成合规 33 位 MsgId 或校验 30 位票据包号结构）、VERIFY_SIGNATURE（精准诊断 PKCS#7 / PtcptSgntr 裸签 / CdesSgntr 验签失败原因，识别证书未绑定或格式化空白干扰）、SIGN_PREVIEW（使用本地测试证书离线预签 XML）。",
                "纯无状态计算与诊断，不发报、不落库、不改动证书注册表",
                "crypto-helper -Mode GENERATE_IDS -Channel 100596",
                AiToolSchemaBuilder.object()
                    .enumProp("mode", "模式（必填）：DECODE_HEADER / ENCODE_HEADER / GENERATE_IDS / VERIFY_SIGNATURE / SIGN_PREVIEW", AiToolSchemaBuilder.enums("DECODE_HEADER", "ENCODE_HEADER", "GENERATE_IDS", "VERIFY_SIGNATURE", "SIGN_PREVIEW"), true)
                    .stringProp("payload", "完整 191B+XML 或纯 XML 文本", false)
                    .stringProp("xml", "纯 XML 文本（与 payload 互为别名）", false)
                    .stringProp("rawBase64", "DECODE_HEADER 时可选原始传输字节 Base64", false)
                    .stringProp("mainBodyXml", "VERIFY_SIGNATURE 时可选显式 <MainBody>...</MainBody> 待签原文", false)
                    .stringProp("signatureBase64", "VERIFY_SIGNATURE 时可选显式签名 Base64", false)
                    .enumProp("signatureType", "签名类型：AUTO(自动识别) / PKCS7 / PTCPT_NAKED / CDES_NAKED / EXCHANGE_PKCS7", AiToolSchemaBuilder.enums("AUTO", "PKCS7", "PTCPT_NAKED", "CDES_NAKED", "EXCHANGE_PKCS7"), false)
                    .stringProp("channelCode", "6 位业务办理渠道代码", false)
                    .stringProp("senderChannelCode", "发送方 6 位渠道代码（ENCODE_HEADER / GENERATE_IDS）", false)
                    .stringProp("receiverChannelCode", "接收方 6 位渠道代码（ENCODE_HEADER，默认上行 000000）", false)
                    .stringProp("participantCode", "9 位机构参与者代码（GENERATE_IDS，渠道级默认 000000000）", false)
                    .stringProp("messageCode", "CPES 报文号（ENCODE_HEADER 如 NES.006.001）", false)
                    .enumProp("direction", "方向（ENCODE_HEADER）：U(上行，默认) / D(下行)", AiToolSchemaBuilder.enums("U", "D"), false)
                    .stringProp("packageNo", "GENERATE_IDS 时可选待校验 30 位票据包号", false)
                    .build(),
                AiToolSchemaBuilder.example("mode", "GENERATE_IDS", "senderChannelCode", "100596", "participantCode", "000000000")
            ),
            (args, ch, ip) -> devAndQaToolsService.protocolCryptoHelper(args)
        );

        // 21. XML 语义级对比工具
        registry.registerTool(
            new AiToolDefinition(
                "cpes_diff_xml",
                "对比两条报文 XML 或与官方标准样例的语义/顺序差异",
                CAT_CHAOS,
                "混沌与协议助手",
                AiToolDefinition.ACCESS_READ,
                "按 DOM 结构对比任意两条报文（支持按报文主键 leftId/rightId、33 位 leftMessageId/rightMessageId 或原始 leftXml/rightXml），或设置 compareWithSample=true 将被测 XML 直接与官方标准 XSD 样例对比，精确输出缺失节点、多余节点、XSD <xs:sequence> 标签顺序偏差与字段值差异。",
                "纯只读无状态 XML 分析，启用 XXE 防护",
                "diff-xml -MessageCode NES.006.001 -XmlFile sample.xml",
                AiToolSchemaBuilder.object()
                    .stringProp("leftXml", "左侧待对比 XML 或 191B+XML 原文", false)
                    .intProp("leftId", "左侧报文数据库主键 ID", false)
                    .stringProp("leftMessageId", "左侧报文 33 位 MsgId", false)
                    .stringProp("rightXml", "右侧基准 XML 或 191B+XML 原文", false)
                    .intProp("rightId", "右侧报文数据库主键 ID", false)
                    .stringProp("rightMessageId", "右侧报文 33 位 MsgId", false)
                    .boolProp("compareWithSample", "为 true 时自动以官方标准 XSD 样例作为右侧基准进行对比", false)
                    .stringProp("messageCode", "compareWithSample=true 时的报文号（如 NES.006.001）", false)
                    .enumProp("direction", "compareWithSample=true 时的方向：U / D", AiToolSchemaBuilder.enums("U", "D"), false)
                    .boolProp("ignoreValues", "为 true 时仅对比标签结构与顺序，忽略叶节点文本值差异（对比官方样例时推荐开启）", false)
                    .build(),
                AiToolSchemaBuilder.example("compareWithSample", true, "messageCode", "NES.006.001", "ignoreValues", true)
            ),
            (args, ch, ip) -> devAndQaToolsService.diffXml(args)
        );

        // 22. CPES V1.4 金融公式精确试算工具
        registry.registerTool(
            new AiToolDefinition(
                "cpes_calculate_cpes_formula",
                "CPES V1.4 贴现/转贴现/回购/再贴现/拆包区间高精度公式试算",
                CAT_LEDGERS,
                "交易与台账",
                AiToolDefinition.ACCESS_READ,
                "采用与仿真器完全一致的 BigDecimal（360 天基准、HALF_UP 2 位分/6 位收益率）精确试算：DISCOUNT（NES.007 贴现利息与实付）、TRANSFER_DISCOUNT / BT01 / RBT01（转贴现/买断再贴现逐票或汇总应付利息、结算金额与收益率）、PLEDGED_REPO / BT02 / RBT02（质押式回购 SetAmt=BuyAmt-PayInt & SetAmt2=BuyAmt）、OUTRIGHT_REPO / BT03（买断式回购首到期结算额）、SUBRANGE（金额↔子票区间及多次拆包连续区间推算）。",
                "纯只读确定性计算，避免大模型浮点误差",
                "calc-formula -Action PLEDGED_REPO -Amount 1000000",
                AiToolSchemaBuilder.object()
                    .enumProp("formulaType", "试算类型（必填）：DISCOUNT / TRANSFER_DISCOUNT / BT01 / RBT01 / PLEDGED_REPO / BT02 / RBT02 / OUTRIGHT_REPO / BT03 / SUBRANGE", AiToolSchemaBuilder.enums("DISCOUNT", "TRANSFER_DISCOUNT", "BT01", "RBT01", "PLEDGED_REPO", "BT02", "RBT02", "OUTRIGHT_REPO", "BT03", "SUBRANGE"), true)
                    .numberProp("faceAmount", "票面金额（元）", false)
                    .numberProp("sumAmount", "汇总票面金额（BT01/RBT01 可替代 faceAmount）", false)
                    .numberProp("buyAmount", "回购成交/买入票面总额（BT02/RBT02）", false)
                    .numberProp("annualRate", "年利率（小数，如 0.025 代表 2.5%）", false)
                    .numberProp("ratePercent", "年利率百分数（如 2.5 代表 2.5%，与 annualRate 二选一）", false)
                    .numberProp("firstRate", "BT03 首期利率（小数）", false)
                    .numberProp("secondRate", "BT03 到期利率（小数）", false)
                    .intProp("tenorDays", "计息天数（DISCOUNT / BT01）", false)
                    .intProp("adjustDays", "顺延/调整天数（默认 0）", false)
                    .intProp("repoDays", "回购期限天数（BT02 / BT03）", false)
                    .intProp("remainingDaysToDue", "BT03 首期结算日至票据到期日剩余天数", false)
                    .stringProp("settlementDate", "起息/结算日期 yyyy-MM-dd（默认当前营业日）", false)
                    .stringProp("dueDate", "到期日期 yyyy-MM-dd（用于自动推算 tenorDays）", false)
                    .stringProp("firstSettleDate", "回购首期结算日 yyyy-MM-dd", false)
                    .stringProp("secondSettleDate", "回购到期结算日 yyyy-MM-dd", false)
                    .objectArrayProp("bills", "BT01 多票批量试算数组：[{faceAmount, tenorDays|dueDate, adjustDays}]", false)
                    .stringProp("subrange", "SUBRANGE 反向换算金额时的区间字符串，如 000000000001,000010000000", false)
                    .intProp("startNo", "SUBRANGE 正向生成区间时的起始子票序号（默认 1）", false)
                    .numberProp("stdAmt", "标准分包金额（默认 0.01 元）", false)
                    .numberArrayProp("splitAmounts", "SUBRANGE 连续拆包金额列表，如 [30000, 20000]", false)
                    .build(),
                AiToolSchemaBuilder.example("formulaType", "PLEDGED_REPO", "buyAmount", 1000000, "annualRate", 0.024, "repoDays", 30)
            ),
            (args, ch, ip) -> devAndQaToolsService.calculateCpesFormula(args)
        );

        // 23. 异步等待与条件断言工具
        registry.registerTool(
            new AiToolDefinition(
                "cpes_wait_and_assert",
                "短超时服务端轮询等待并断言票据/下行/报文/待办状态",
                CAT_MESSAGES,
                "报文与诊断",
                AiToolDefinition.ACCESS_READ,
                "避免 AI 客户端反复多轮轮询：在服务端执行短超时（1~15 秒）轮询并断言目标状态达成。支持 BILL_STATE（等待票据状态/流通标志/持票人变更）、DOWNLINK_SENT（等待异步 Outbox 达到 SENT 等状态）、MESSAGE_ARRIVED（等待如 CAS.001.002 / CIM.004.002 等关联报文到达）、APPROVAL_PENDING（等待人工待办出现或清空）。",
                "纯只读短超时轮询（上限 15 秒），无写副作用",
                "wait-assert -PackageNo 6100... -BillStatus 已收票",
                AiToolSchemaBuilder.object()
                    .enumProp("targetType", "断言目标类型（必填）：BILL_STATE / DOWNLINK_SENT / MESSAGE_ARRIVED / APPROVAL_PENDING", AiToolSchemaBuilder.enums("BILL_STATE", "DOWNLINK_SENT", "MESSAGE_ARRIVED", "APPROVAL_PENDING"), true)
                    .intProp("billId", "BILL_STATE 可选票据 ID", false)
                    .stringProp("packageNo", "30 位票据包号", false)
                    .stringProp("expectedBillStatus", "BILL_STATE 预期票据状态，如 已收票 / 已结清", false)
                    .stringProp("expectedCirculationFlag", "BILL_STATE 预期流通状态，如 可流通 / 已质押 / 追索中", false)
                    .stringProp("expectedHolderKeyword", "BILL_STATE 预期持票人名称或渠道关键字", false)
                    .intProp("outboxId", "DOWNLINK_SENT 可选下行任务 ID", false)
                    .stringProp("expectedSendStatus", "DOWNLINK_SENT 预期发送状态（默认 SENT）", false)
                    .stringProp("messageCode", "DOWNLINK_SENT / MESSAGE_ARRIVED 目标报文号（如 CAS.001.002）", false)
                    .stringProp("originalMessageId", "MESSAGE_ARRIVED 关联原报文 33 位 MsgId", false)
                    .stringProp("expectedProcessingStatus", "MESSAGE_ARRIVED 预期处理状态（如 COMPLETED）", false)
                    .boolProp("expectEmpty", "APPROVAL_PENDING 时为 true 表示等待待办全部清空", false)
                    .intProp("timeoutSeconds", "最大等待秒数（1~15，默认 5）", false)
                    .intProp("pollIntervalMs", "轮询间隔毫秒（100~2000，默认 400）", false)
                    .build(),
                AiToolSchemaBuilder.example("targetType", "BILL_STATE", "packageNo", "", "expectedBillStatus", "已收票", "timeoutSeconds", 3)
            ),
            (args, ch, ip) -> devAndQaToolsService.waitAndAssert(args)
        );

        // 批量压测造票与下行洪峰目录
        registry.registerTool(
            new AiToolDefinition(
                "cpes_load_test_catalog",
                "查看批量压测造票与下行洪峰目录、模板与内置靶机状态",
                CAT_SCENARIO,
                "造票与时空机",
                AiToolDefinition.ACCESS_READ,
                "返回批量压测造票（REAL_BUSINESS_BATCH）与纯下行洪峰（DOWNLINK_BURST）全部可用模板、外部渠道与企业账号、本机工作站列表、下行默认路由、内置压测回环靶机地址与当前模拟参数、以及量级/TPS/并发上限。",
                "纯只读查询",
                "call cpes_load_test_catalog '{}'",
                AiToolSchemaBuilder.object().build(),
                AiToolSchemaBuilder.example()
            ),
            (args, ch, ip) -> loadTestEngineService.catalog(localBaseUrl(), ip)
        );

        // 批量压测批次、进度、延迟分位与逐条明细查询
        registry.registerTool(
            new AiToolDefinition(
                "cpes_load_test_query",
                "查询批量压测造票批次列表、实时进度、延迟分位与明细",
                CAT_SCENARIO,
                "造票与时空机",
                AiToolDefinition.ACCESS_READ,
                "分页查询历史/运行中的批量压测任务列表；或传入 runId 查看单批次实时准备/发射进度、实时 TPS、P50/P95/P99 延迟分布与失败原因汇总（传 includeItems=true 可附带逐条明细分页）；传 includeSink=true 可同时返回内置压测回环靶机最新统计。",
                "纯只读查询",
                "call cpes_load_test_query '{\"size\":10,\"includeSink\":true}'",
                AiToolSchemaBuilder.object()
                    .intProp("runId", "可选压测批次主键 ID；传入时返回该批次详情，否则分页列出全部批次", false)
                    .boolProp("includeItems", "指定 runId 时是否附带逐条明细分页列表（默认 false）", false)
                    .stringProp("itemStatus", "明细状态过滤：PREPARING / STAGED / SENT / FAILED / CANCELED", false)
                    .enumProp("mode", "列表模式下按压测模式筛选", AiToolSchemaBuilder.enums("REAL_BUSINESS_BATCH", "DOWNLINK_BURST"), false)
                    .stringProp("runStatus", "列表模式下按批次状态筛选：PREPARING / READY_TO_FIRE / FIRING / PAUSED / COMPLETED / STOPPED / FAILED", false)
                    .boolProp("includeSink", "是否附带内置压测回环靶机最新配置与统计快照（默认 false）", false)
                    .intProp("page", "页码，默认 0", false)
                    .intProp("size", "每页条数（1~50，默认 10）", false)
                    .build(),
                AiToolSchemaBuilder.example("page", 0, "size", 10, "includeSink", true)
            ),
            (args, ch, ip) -> {
                Long runId = longArg(args, "runId");
                int page = Math.max(0, intArg(args, "page", 0));
                int size = clamp(intArg(args, "size", 10), 1, 50);
                boolean includeSink = boolArg(args, "includeSink", false);
                Map<String, Object> out;
                if (runId != null) {
                    out = new LinkedHashMap<String, Object>(loadTestEngineService.getRunDetail(runId));
                    if (boolArg(args, "includeItems", false)) {
                        out.put("items", loadTestEngineService.listItems(runId, trimToNull(strArg(args, "itemStatus")), page, size));
                    }
                } else {
                    out = new LinkedHashMap<String, Object>(loadTestEngineService.listRuns(
                        trimToNull(strArg(args, "mode")),
                        trimToNull(strArg(args, "runStatus")),
                        page,
                        size
                    ));
                }
                if (includeSink) {
                    out.put("sink", loadTestEngineService.sinkSnapshot());
                }
                return out;
            }
        );
    }

    private void registerExtendedWriteTools(AiToolRegistry registry) {
        // 16. 协议异常单条补收
        registry.registerTool(
            new AiToolDefinition(
                "cpes_reprocess_protocol_failure",
                "对单条协议异常报文执行安全补收",
                CAT_MESSAGES,
                "报文与诊断",
                AiToolDefinition.ACCESS_CONTROLLED_WRITE,
                "对指定主键（failureId）且留存了原始传输字节的协议异常记录执行一次补收重入站，并返回最新补收结果与关联报文 ID。",
                "受控写操作，仅限单条异常记录且仍强制经过标准协议校验",
                "call cpes_reprocess_protocol_failure '{\"failureId\":1}'",
                AiToolSchemaBuilder.object()
                    .intProp("failureId", "协议异常记录主键 ID（必填）", true)
                    .build(),
                AiToolSchemaBuilder.example("failureId", 1)
            ),
            (args, ch, ip) -> messageAdminController.reprocessProtocolFailure(requireLong(args, "failureId", "协议异常 ID"))
        );

        // 17. 单条异步下行任务调度管理（改派/改期/取消）
        registry.registerTool(
            new AiToolDefinition(
                "cpes_manage_downlink_task",
                "单条异步下行任务改派工作站、改期或取消",
                CAT_MESSAGES,
                "报文与诊断",
                AiToolDefinition.ACCESS_CONTROLLED_WRITE,
                "针对单条异步下行 Outbox 任务（outboxId）执行精准联调操作：REASSIGN（改派到指定工作站或临时回调 URL 并立刻重发）、RESCHEDULE（改期到指定 ISO 时间）、CANCEL（取消该单条待发任务）。",
                "受控写操作，严格限定单条任务，禁止全库批量取消",
                "call cpes_manage_downlink_task '{\"outboxId\":1,\"action\":\"REASSIGN\",\"workstationId\":1}'",
                AiToolSchemaBuilder.object()
                    .intProp("outboxId", "异步下行 Outbox 任务主键 ID（必填）", true)
                    .enumProp("action", "动作（必填）：REASSIGN(改派并重发) / RESCHEDULE(改期) / CANCEL(取消)", AiToolSchemaBuilder.enums("REASSIGN", "RESCHEDULE", "CANCEL"), true)
                    .intProp("workstationId", "REASSIGN 时目标工作站 ID（与 endpointUrl 二选一）", false)
                    .stringProp("endpointUrl", "REASSIGN 时目标临时回调 URL", false)
                    .stringProp("scheduledAt", "RESCHEDULE 时目标计划时间（ISO 格式 yyyy-MM-ddTHH:mm:ss）", false)
                    .stringProp("reason", "操作原因说明", false)
                    .build(),
                AiToolSchemaBuilder.example("outboxId", 1, "action", "CANCEL", "reason", "AI 联调清理单条任务")
            ),
            (args, ch, ip) -> {
                Long outboxId = requireLong(args, "outboxId", "下行任务 ID");
                String action = requireString(args, "action", "操作类型").toUpperCase(Locale.ROOT);
                String reason = trimToEmpty(strArg(args, "reason"));
                if (reason.isEmpty()) {
                    reason = "AI 联调执行 " + action;
                }
                if ("REASSIGN".equals(action)) {
                    Map<String, Object> body = new LinkedHashMap<String, Object>();
                    Long wsId = longArg(args, "workstationId");
                    if (wsId != null) {
                        body.put("workstationId", wsId);
                    }
                    String ep = trimToEmpty(strArg(args, "endpointUrl"));
                    if (!ep.isEmpty()) {
                        body.put("endpointUrl", ep);
                    }
                    body.put("reason", reason);
                    return smartRoutingController.reassignTask(outboxId, body);
                }
                if ("RESCHEDULE".equals(action)) {
                    String schedText = requireString(args, "scheduledAt", "计划发送时间");
                    LocalDateTime dt;
                    try {
                        dt = LocalDateTime.parse(schedText);
                    } catch (DateTimeParseException ex) {
                        throw new AiAccessException(HttpStatus.BAD_REQUEST, "INVALID_DATETIME", "scheduledAt 格式须为 yyyy-MM-ddTHH:mm:ss");
                    }
                    return downlinkManagementService.reschedule(outboxId, dt, reason);
                }
                if ("CANCEL".equals(action)) {
                    return downlinkManagementService.cancelTask(outboxId, reason);
                }
                throw new AiAccessException(HttpStatus.BAD_REQUEST, "INVALID_DOWNLINK_ACTION", "action 仅支持 REASSIGN / RESCHEDULE / CANCEL");
            }
        );

        // 18. 触发带真实 SM2 签名的标准合规模拟下行报文
        registry.registerTool(
            new AiToolDefinition(
                "cpes_trigger_sample_downlink",
                "向指定外部渠道发送合规 SM2 签名模拟下行报文",
                CAT_CHAOS,
                "混沌与协议助手",
                AiToolDefinition.ACCESS_CONTROLLED_WRITE,
                "根据官方下行 XSD 自动组装一条带 191 字节报头、标准 XML 与真实 SM2 签名的模拟下行报文（如 CIM.003/CIM.018/CIM.025/CAS.001），并写入 Outbox 投递至指定 6 位外部渠道，快速验证被测系统下行回调解析。",
                "受控写操作，严格走下行 XSD 强校验、真实 SM2 签名与 Outbox 留痕",
                "call cpes_trigger_sample_downlink '{\"messageCode\":\"CIM.018.001\",\"targetChannelCode\":\"100001\"}'",
                AiToolSchemaBuilder.object()
                    .stringProp("messageCode", "下行报文号（必填，支持简写如 cim018 / cas001 / cim003）", true)
                    .stringProp("targetChannelCode", "目标外部 6 位渠道号（必填）", true)
                    .stringProp("packageNo", "可选 30 位票据包号（用于关联已有票据）", false)
                    .build(),
                AiToolSchemaBuilder.example("messageCode", "CIM.018.001", "targetChannelCode", "100001")
            ),
            (args, ch, ip) -> dictionaryAndSampleService.triggerSampleDownlink(
                requireString(args, "messageCode", "下行报文号"),
                requireString(args, "targetChannelCode", "目标渠道号"),
                trimToEmpty(strArg(args, "packageNo"))
            )
        );

        // 19. 推进排队中的单笔 DVP 清算请求
        registry.registerTool(
            new AiToolDefinition(
                "cpes_complete_pending_clearing",
                "推进排队中的单笔 DVP 清算请求（成功/失败）",
                CAT_LEDGERS,
                "交易与台账",
                AiToolDefinition.ACCESS_CONTROLLED_WRITE,
                "对处于 QUEUED 排队中的单笔 DVP 清算请求（clearingRequestId，来自 cpes_query_payments）执行清算释放，按 success=true/false 生成标准 CAS.001.002 清算结果通知并推进票据状态。",
                "受控写操作，仅作用于单笔排队中清算记录，不改动全局 DVP 策略",
                "call cpes_complete_pending_clearing '{\"clearingRequestId\":1,\"success\":true}'",
                AiToolSchemaBuilder.object()
                    .intProp("clearingRequestId", "排队中的清算请求主键 ID（必填）", true)
                    .boolProp("success", "模拟清算成功(true，默认) 或 清算失败(false)", false)
                    .boolProp("crossChannel", "可选是否强制跨渠道模式，省略时自动判定", false)
                    .build(),
                AiToolSchemaBuilder.example("clearingRequestId", 1, "success", true)
            ),
            (args, ch, ip) -> {
                Long reqId = requireLong(args, "clearingRequestId", "清算请求 ID");
                Map<String, Object> body = new LinkedHashMap<String, Object>();
                body.put("success", boolArg(args, "success", true));
                if (args != null && args.containsKey("crossChannel") && args.get("crossChannel") != null) {
                    body.put("crossChannel", boolArg(args, "crossChannel", false));
                }
                return paymentAdminController.completeQueuedClearing(reqId, body);
            }
        );

        // 20. 渠道间协同公共控制报文（CCM.008 / CCM.009 / CCM.010）
        registry.registerTool(
            new AiToolDefinition(
                "cpes_send_ccm_collab_message",
                "发送渠道间公共控制协同报文（自由格式/查询/查复）",
                CAT_CHAOS,
                "混沌与协议助手",
                AiToolDefinition.ACCESS_CONTROLLED_WRITE,
                "走真实上行协议链路发送渠道间点对点协同通信报文：CCM008（自由格式信息）、CCM009（业务查询书）或 CCM010（业务查复书）。【防呆增强】传 6 位渠道号时可省略 9 位机构代码，系统自动反推该渠道活跃直连机构；CCM010 传 originalQueryInstanceId 时可自动反推查复渠道与 9 位机构代码。严禁发送 CCM.007 强退或 CCM.014 故障广播。",
                "受控写操作，100% 经过标准 XSD、地址、书号唯一性与入站处理器校验",
                "call cpes_send_ccm_collab_message '{\"type\":\"CCM008\",\"senderChannelCode\":\"100596\",\"receiverChannelCode\":\"100597\",\"content\":\"AI联调测试\"}'",
                AiToolSchemaBuilder.object()
                    .enumProp("type", "协同报文类型（必填）：CCM008(自由格式) / CCM009(业务查询) / CCM010(业务查复)", AiToolSchemaBuilder.enums("CCM008", "CCM009", "CCM010"), true)
                    .stringProp("senderChannelCode", "发送方/查询方/查复方 6 位渠道号（CCM008/CCM009 必填；CCM010 传 originalQueryInstanceId 时可省略自动反推）", false)
                    .stringProp("senderParticipantCode", "发送方/查询方/查复方 9 位机构参与者代码（可省略，按渠道自动反推）", false)
                    .stringProp("receiverChannelCode", "接收方/查复方 6 位渠道号（CCM008/CCM009 必填，发票交所填 000000）", false)
                    .stringProp("receiverParticipantCode", "接收方/查复方 9 位机构参与者代码（可省略，按渠道自动反推）", false)
                    .stringProp("content", "正文内容（必填，最长 1000 字符）", true)
                    .stringProp("queryId", "CCM009 查询书号或 CCM010 查复书号（可选，留空自动生成）", false)
                    .intProp("originalQueryInstanceId", "CCM010 必填：原下行 CCM.009 报文主键 ID（来自 cpes_query_public_control_details 或报错 recoveryHint.replyableQueries）", false)
                    .build(),
                AiToolSchemaBuilder.example(
                    "type", "CCM008",
                    "senderChannelCode", "100596",
                    "receiverChannelCode", "000000",
                    "content", "AI 自由格式协同通信联调测试"
                )
            ),
            (args, ch, ip) -> {
                String type = requireString(args, "type", "协同报文类型").toUpperCase(Locale.ROOT);
                String senderCh = trimToEmpty(strArg(args, "senderChannelCode"));
                String senderPart = trimToEmpty(strArg(args, "senderParticipantCode"));
                String content = requireString(args, "content", "报文正文");
                if ("CCM008".equals(type)) {
                    senderCh = requireString(args, "senderChannelCode", "发送渠道号");
                    String receiverCh = requireString(args, "receiverChannelCode", "接收渠道号");
                    String receiverPart = trimToEmpty(strArg(args, "receiverParticipantCode"));
                    if (senderPart.isEmpty()) {
                        senderPart = extendedErgonomicsService.resolveActiveBranchForChannel(senderCh);
                    }
                    if (receiverPart.isEmpty()) {
                        receiverPart = extendedErgonomicsService.resolveActiveBranchForChannel(receiverCh);
                    }
                    PublicControlFreeFormatRequest req = new PublicControlFreeFormatRequest();
                    req.setSenderChannelCode(senderCh);
                    req.setSenderParticipantCode(trimToNull(senderPart));
                    req.setReceiverChannelCode(receiverCh);
                    req.setReceiverParticipantCode(trimToNull(receiverPart));
                    req.setContent(content);
                    return publicControlController.submitFreeFormat(req);
                }
                if ("CCM009".equals(type)) {
                    senderCh = requireString(args, "senderChannelCode", "查询方 6 位渠道号");
                    String receiverCh = requireString(args, "receiverChannelCode", "查复方 6 位渠道号");
                    String receiverPart = trimToEmpty(strArg(args, "receiverParticipantCode"));
                    if (senderPart.isEmpty()) {
                        senderPart = extendedErgonomicsService.resolveActiveBranchForChannel(senderCh);
                    }
                    if (receiverPart.isEmpty()) {
                        receiverPart = extendedErgonomicsService.resolveActiveBranchForChannel(receiverCh);
                    }
                    if (senderPart.isEmpty()) {
                        throw new AiAccessException(HttpStatus.BAD_REQUEST, "AI_ARG_REQUIRED", "未能自动推导查询方 9 位机构代码，请显式传入 senderParticipantCode");
                    }
                    if (receiverPart.isEmpty()) {
                        throw new AiAccessException(HttpStatus.BAD_REQUEST, "AI_ARG_REQUIRED", "未能自动推导查复方 9 位机构代码，请显式传入 receiverParticipantCode");
                    }
                    PublicControlQueryRequest req = new PublicControlQueryRequest();
                    req.setQueryChannelCode(senderCh);
                    req.setQueryParticipantCode(senderPart);
                    req.setResponderChannelCode(receiverCh);
                    req.setResponderParticipantCode(receiverPart);
                    req.setQueryDate(businessDateService.currentDate().toString());
                    String qid = trimToEmpty(strArg(args, "queryId"));
                    req.setQueryId(qid.isEmpty() ? extendedErgonomicsService.nextEightDigitCcmNumber() : qid);
                    req.setContent(content);
                    return publicControlController.submitQuery(req);
                }
                if ("CCM010".equals(type)) {
                    Long origId = requireLong(args, "originalQueryInstanceId", "原下行 CCM.009 主键 ID");
                    PublicControlDownlinkQueryView origQuery = extendedErgonomicsService.lookupDownlinkQuery(origId);
                    if (senderCh.isEmpty() && origQuery != null && origQuery.getReceiverChannelCode() != null) {
                        senderCh = origQuery.getReceiverChannelCode().trim();
                    }
                    if (senderPart.isEmpty() && origQuery != null && origQuery.getReceiverParticipantCode() != null) {
                        senderPart = origQuery.getReceiverParticipantCode().trim();
                    }
                    if (senderPart.isEmpty() && !senderCh.isEmpty()) {
                        senderPart = extendedErgonomicsService.resolveActiveBranchForChannel(senderCh);
                    }
                    if (senderCh.isEmpty()) {
                        throw new AiAccessException(HttpStatus.BAD_REQUEST, "AI_ARG_REQUIRED", "缺少查复方 6 位渠道号 senderChannelCode");
                    }
                    if (senderPart.isEmpty()) {
                        throw new AiAccessException(HttpStatus.BAD_REQUEST, "AI_ARG_REQUIRED", "缺少查复方 9 位机构代码 senderParticipantCode");
                    }
                    PublicControlReplyRequest req = new PublicControlReplyRequest();
                    req.setOriginalQueryInstanceId(origId);
                    req.setReplyChannelCode(senderCh);
                    req.setReplyParticipantCode(senderPart);
                    req.setReplyDate(businessDateService.currentDate().toString());
                    String rid = trimToEmpty(strArg(args, "queryId"));
                    req.setReplyId(rid.isEmpty() ? extendedErgonomicsService.nextEightDigitCcmNumber() : rid);
                    req.setContent(content);
                    return publicControlController.submitReply(req);
                }
                throw new AiAccessException(HttpStatus.BAD_REQUEST, "INVALID_CCM_COLLAB_TYPE", "type 仅支持 CCM008 / CCM009 / CCM010");
            }
        );

        // 21. 票据交易（转贴现/回购）与再贴现受控联调动作（补齐全部 18 项动作 + 防呆推导与自愈报错）
        registry.registerTool(
            new AiToolDefinition(
                "cpes_trade_and_rediscount_action",
                "执行转贴现/回购交易与再贴现全链路联调动作",
                CAT_LEDGERS,
                "交易与台账",
                AiToolDefinition.ACCESS_CONTROLLED_WRITE,
                "通过标准 CES 协议链路执行票据交易与再贴现操作：支持对话报价发起/修改/应答、意向询价发起/修改/撤销、点击成交发起/应答/撤销、匿名质押回购发起/提交标的票据/撤销，以及再贴现申请、人行审批同意/退回、作废与人行授信(CES.026)/受理关系(CES.027)通知。【推荐调用方式】先调 cpes_query_trade_eligible_bills(action=...) 获取该动作精确的 payloadFields 与 readyToCallArguments；本工具会自动从 payload 补救遗漏的 targetId、为对话报价自动挑选不同对手机构、为再贴现自动匹配人行受理机构；若报错请直接按返回体 recoveryHint 修正重试。",
                "受控写操作，100% 经过 CPES V1.4 CES 交易分册 XSD 与业务状态机校验",
                "call cpes_trade_and_rediscount_action '{\"action\":\"DIALOGUE_INITIATE\",\"payload\":{\"businessType\":\"BT01\",\"billId\":1,\"autoRespond\":true}}'",
                AiToolSchemaBuilder.object()
                    .enumProp(
                        "action",
                        "交易/再贴现动作类型（必填，共 18 项）",
                        AiToolSchemaBuilder.enums(
                            "DIALOGUE_INITIATE",
                            "DIALOGUE_MODIFY",
                            "DIALOGUE_RESPOND",
                            "INQUIRY_INITIATE",
                            "INQUIRY_MODIFY",
                            "INQUIRY_CANCEL",
                            "CLICK_INITIATE",
                            "CLICK_RESPOND",
                            "CLICK_CANCEL",
                            "ANONYMOUS_INITIATE",
                            "ANONYMOUS_SUBMIT_BILLS",
                            "ANONYMOUS_CANCEL",
                            "REDISCOUNT_APPLY",
                            "REDISCOUNT_APPROVE",
                            "REDISCOUNT_REJECT",
                            "REDISCOUNT_VOID",
                            "REDISCOUNT_CREDIT_NOTICE",
                            "REDISCOUNT_RELATION_NOTICE"
                        ),
                        true
                    )
                    .stringProp("targetId", "目标业务单号（如 quoteId / reqId / applyId；修改/应答/提交标的/撤销/审批动作时必填，若写在 payload 同名键内也会自动提取）", false)
                    .objectProp("payload", "对应动作的业务参数对象（可先用 cpes_query_trade_eligible_bills(action=...) 获取精确 payloadFields 与 readyToCallArguments）", false)
                    .boolProp("dryRun", "可选：为 true 时仅返回自动推导补全后的参数预览，不发送真实报文", false)
                    .build(),
                AiToolSchemaBuilder.example("action", "DIALOGUE_INITIATE", "payload", AiToolSchemaBuilder.example("businessType", "BT01", "autoRespond", true))
            ),
            (args, ch, ip) -> ergonomicsService.resolveAndExecuteTradeAction(args)
        );

        // 22. 开发者工作站名片绑定与维护（V64 智能分流核心 CRUD）
        registry.registerTool(
            new AiToolDefinition(
                "cpes_manage_workstation",
                "管理开发者工作站名片（绑定/更新/删除/查看）",
                CAT_CHAOS,
                "混沌与协议助手",
                AiToolDefinition.ACCESS_CONTROLLED_WRITE,
                "完整管理 V64 开发者工作站名片（sim_dev_workstation）：支持查看名片列表（LIST）、新建并绑定开发者工作站名片（CREATE，绑定本机 IP、6 位渠道号或 * 全渠道、本机回调 URL 与血缘自动染色开关）、更新名片（UPDATE）及删除名片（DELETE）。配合 cpes_workstation_claim_bill 与 cpes_manage_smart_routing_rules 可实现同渠道多开发者回调零串台。",
                "受控写操作，仅影响指定开发者工作站名片，不修改共享渠道全局默认回调地址",
                "workstation -Action CREATE -DevName 张三 -Channel 100001 -CallbackUrl http://10.0.0.12:8088/callback",
                AiToolSchemaBuilder.object()
                    .enumProp("action", "动作（必填）：LIST(查看名片与智能分流快照) / CREATE(新建并绑定工作站名片) / UPDATE(更新工作站名片) / DELETE(删除工作站名片)", AiToolSchemaBuilder.enums("LIST", "CREATE", "UPDATE", "DELETE"), true)
                    .intProp("workstationId", "目标工作站名片主键 ID（UPDATE / DELETE 时必填）", false)
                    .stringProp("devName", "开发者姓名或工作站名称（CREATE / UPDATE 时必填，最长 64 字符）", false)
                    .stringProp("workstationIp", "开发者本机 IP（用于血缘自动染色匹配；可留空或传 bindCurrentClientIp=true 自动使用当前调用方 IP）", false)
                    .boolProp("bindCurrentClientIp", "当 workstationIp 为空时是否自动绑定本次请求的客户端 IP，默认 false", false)
                    .stringProp("channelCode", "适用 6 位业务办理渠道代码；留空或传 * 表示全渠道生效", false)
                    .stringProp("callbackUrl", "本机下行回调 HTTP/HTTPS URL（CREATE / UPDATE 时必填，如 http://10.0.0.12:8088/cpes/downlink）", false)
                    .boolProp("lineageEnabled", "是否启用同渠道业务血缘自动染色（谁发起的业务回推给谁），默认 true", false)
                    .boolProp("enabled", "是否启用该工作站名片，默认 true", false)
                    .stringProp("remark", "可选备注说明（最长 200 字符）", false)
                    .build(),
                AiToolSchemaBuilder.example(
                    "action", "CREATE",
                    "devName", "张三本机",
                    "workstationIp", "10.0.0.12",
                    "channelCode", "*",
                    "callbackUrl", "http://10.0.0.12:8088/callback",
                    "lineageEnabled", true
                )
            ),
            (args, ch, ip) -> {
                String action = requireString(args, "action", "工作站操作类型").toUpperCase(Locale.ROOT);
                if ("LIST".equals(action)) {
                    return smartRoutingService.snapshot(ip);
                }
                if ("CREATE".equals(action) || "UPDATE".equals(action)) {
                    Long id = "UPDATE".equals(action) ? requireLong(args, "workstationId", "工作站名片 ID") : null;
                    String wsIp = trimToEmpty(strArg(args, "workstationIp"));
                    if (wsIp.isEmpty() && boolArg(args, "bindCurrentClientIp", false)) {
                        wsIp = DevLaneContext.normalizeIp(ip);
                    }
                    DevWorkstationRecord saved = smartRoutingService.saveWorkstation(
                        id,
                        requireString(args, "devName", "开发者/工作站名称"),
                        wsIp,
                        trimToEmpty(strArg(args, "channelCode")),
                        requireString(args, "callbackUrl", "回调地址 callbackUrl"),
                        boolObjArg(args, "lineageEnabled"),
                        boolObjArg(args, "enabled"),
                        strArg(args, "remark")
                    );
                    Map<String, Object> out = new LinkedHashMap<String, Object>();
                    out.put("action", action);
                    out.put("workstation", saved);
                    out.put("snapshot", smartRoutingService.snapshot(ip));
                    return out;
                }
                if ("DELETE".equals(action)) {
                    Long id = requireLong(args, "workstationId", "工作站名片 ID");
                    smartRoutingService.deleteWorkstation(id);
                    Map<String, Object> out = new LinkedHashMap<String, Object>();
                    out.put("action", "DELETE");
                    out.put("deletedWorkstationId", id);
                    out.put("snapshot", smartRoutingService.snapshot(ip));
                    return out;
                }
                throw new AiAccessException(HttpStatus.BAD_REQUEST, "INVALID_WORKSTATION_MANAGE_ACTION", "action 仅支持 LIST / CREATE / UPDATE / DELETE");
            }
        );

        // 23. 同渠道报文/业务分流规则管理、票据包解绑与单条血缘清理
        registry.registerTool(
            new AiToolDefinition(
                "cpes_manage_smart_routing_rules",
                "管理智能分流规则、票据包认领解绑与单条血缘",
                CAT_CHAOS,
                "混沌与协议助手",
                AiToolDefinition.ACCESS_CONTROLLED_WRITE,
                "管理 V64 同渠道智能分流规则：支持按 30 位票据包号轻查认领（LIST_CLAIMS_BY_PACKAGE）、新增/修改按报文号通配模式或业务类型路由的分流规则（CREATE_PATTERN_RULE / UPDATE_PATTERN_RULE）、启停单条规则（TOGGLE_RULE）、删除分流规则或解除票据包认领（DELETE_RULE）及删除单条误染色血缘（DELETE_LINEAGE）。",
                "受控写操作，禁止开关全局分流总控或清空全库血缘，仅限单条规则与血缘",
                "call cpes_manage_smart_routing_rules '{\"action\":\"CREATE_PATTERN_RULE\",\"channelCode\":\"100001\",\"messageCodePattern\":\"CIM.004.*\",\"workstationId\":1}'",
                AiToolSchemaBuilder.object()
                    .enumProp(
                        "action",
                        "操作类型（必填）",
                        AiToolSchemaBuilder.enums(
                            "LIST_CLAIMS_BY_PACKAGE",
                            "CREATE_PATTERN_RULE",
                            "UPDATE_PATTERN_RULE",
                            "TOGGLE_RULE",
                            "DELETE_RULE",
                            "DELETE_LINEAGE"
                        ),
                        true
                    )
                    .stringProp("packageNo", "30 位票据包号（LIST_CLAIMS_BY_PACKAGE 时必填）", false)
                    .intProp("ruleId", "分流规则或票据包认领规则主键 ID（UPDATE_PATTERN_RULE / TOGGLE_RULE / DELETE_RULE 时必填）", false)
                    .intProp("lineageId", "单条血缘染色记录主键 ID（DELETE_LINEAGE 时必填）", false)
                    .stringProp("ruleName", "分流规则名称（留空自动生成）", false)
                    .stringProp("channelCode", "适用 6 位渠道号或 * 全渠道", false)
                    .stringProp("messageCodePattern", "下行/原报文号通配模式，如 CIM.004.* / CES.*（与 businessType 至少填一项）", false)
                    .stringProp("businessType", "可选业务类型过滤，如 ENDORSEMENT / DISCOUNT / RECOURSE", false)
                    .intProp("workstationId", "目标工作站名片 ID（与 overrideEndpointUrl 二选一）", false)
                    .stringProp("overrideEndpointUrl", "可选直填覆盖回调 URL", false)
                    .intProp("priority", "规则优先级（1~9999，数值越小越优先，默认 100）", false)
                    .boolProp("enabled", "启用状态（TOGGLE_RULE 或创建/更新时使用，默认 true）", false)
                    .stringProp("remark", "规则备注", false)
                    .build(),
                AiToolSchemaBuilder.example(
                    "action", "CREATE_PATTERN_RULE",
                    "channelCode", "100001",
                    "messageCodePattern", "CIM.004.*",
                    "workstationId", 1,
                    "priority", 50
                )
            ),
            (args, ch, ip) -> {
                String action = requireString(args, "action", "分流规则操作类型").toUpperCase(Locale.ROOT);
                if ("LIST_CLAIMS_BY_PACKAGE".equals(action)) {
                    String packageNo = requireString(args, "packageNo", "30 位票据包号");
                    Map<String, Object> out = new LinkedHashMap<String, Object>();
                    out.put("packageNo", packageNo);
                    out.put("claims", smartRoutingService.findBillClaims(packageNo));
                    out.put("currentClientIp", DevLaneContext.normalizeIp(ip));
                    return out;
                }
                if ("CREATE_PATTERN_RULE".equals(action) || "UPDATE_PATTERN_RULE".equals(action)) {
                    Long ruleId = "UPDATE_PATTERN_RULE".equals(action) ? requireLong(args, "ruleId", "分流规则 ID") : null;
                    DownlinkRouteRuleRecord saved = smartRoutingService.savePatternRule(
                        ruleId,
                        strArg(args, "ruleName"),
                        trimToEmpty(strArg(args, "channelCode")),
                        strArg(args, "messageCodePattern"),
                        strArg(args, "businessType"),
                        longArg(args, "workstationId"),
                        strArg(args, "overrideEndpointUrl"),
                        intObjArg(args, "priority"),
                        boolObjArg(args, "enabled"),
                        strArg(args, "remark")
                    );
                    Map<String, Object> out = new LinkedHashMap<String, Object>();
                    out.put("action", action);
                    out.put("rule", saved);
                    return out;
                }
                if ("TOGGLE_RULE".equals(action)) {
                    Long ruleId = requireLong(args, "ruleId", "分流规则 ID");
                    boolean enabled = boolArg(args, "enabled", true);
                    DownlinkRouteRuleRecord saved = smartRoutingService.toggleRule(ruleId, enabled);
                    Map<String, Object> out = new LinkedHashMap<String, Object>();
                    out.put("action", "TOGGLE_RULE");
                    out.put("rule", saved);
                    return out;
                }
                if ("DELETE_RULE".equals(action)) {
                    Long ruleId = requireLong(args, "ruleId", "分流规则/认领 ID");
                    smartRoutingService.deleteRule(ruleId);
                    Map<String, Object> out = new LinkedHashMap<String, Object>();
                    out.put("action", "DELETE_RULE");
                    out.put("deletedRuleId", ruleId);
                    return out;
                }
                if ("DELETE_LINEAGE".equals(action)) {
                    Long lineageId = requireLong(args, "lineageId", "血缘记录 ID");
                    smartRoutingService.deleteLineage(lineageId);
                    Map<String, Object> out = new LinkedHashMap<String, Object>();
                    out.put("action", "DELETE_LINEAGE");
                    out.put("deletedLineageId", lineageId);
                    return out;
                }
                throw new AiAccessException(HttpStatus.BAD_REQUEST, "INVALID_ROUTING_RULE_ACTION", "不支持的分流规则动作：" + action);
            }
        );

        // 24. 单渠道三级安全门禁一键入网与安全点对点通知
        registry.registerTool(
            new AiToolDefinition(
                "cpes_channel_security_onboarding",
                "单渠道三级安全门禁入网与安全点对点通知",
                CAT_ENV,
                "环境与门禁",
                AiToolDefinition.ACCESS_CONTROLLED_WRITE,
                "帮助指定 6 位业务办理渠道走真实协议完成三级安全门禁入网与点对点联调：AUTO_ONBOARD_ALL（推荐：自动体检并补齐缺失的证书公告→登录→PKM登记全部门禁）、ANNOUNCE_CERT（上送 CCM.013 证书公告 CC00/CC02）、LOGIN / LOGOUT（上送 CCM.005 登录/退出）、PKM_REGISTER（一键完成 PKM.001 + PKM.003 公钥申请与登记）、PKM_001 / PKM_003（分步办理）、PKM_004_SINGLE（仅向单渠道点对点补发系统公钥，不轮换密钥）、SEND_CCM_SINGLE（仅向单渠道发送 CCM.001/CCM.002/CCM.013 安全下行）。严禁全市场广播(999999)、密钥轮换、CCM.007 强退或 CCM.014 故障广播。",
                "受控写操作，严格限定单个 6 位非票交所渠道，走真实 XSD/SM2/PKCS#7 链路，硬拦截广播/强退/故障/密钥轮换",
                "onboard-channel -Channel 100596 -Action AUTO_ONBOARD_ALL",
                AiToolSchemaBuilder.object()
                    .enumProp(
                        "action",
                        "安全入网与控制动作（必填）",
                        AiToolSchemaBuilder.enums(
                            "AUTO_ONBOARD_ALL",
                            "ANNOUNCE_CERT",
                            "LOGIN",
                            "LOGOUT",
                            "PKM_REGISTER",
                            "PKM_001",
                            "PKM_003",
                            "PKM_004_SINGLE",
                            "SEND_CCM_SINGLE"
                        ),
                        true
                    )
                    .stringProp("channelCode", "目标 6 位业务办理渠道代码（必填，禁止 000000 或 999999）", true)
                    .enumProp("changeType", "ANNOUNCE_CERT 时的证书变更类型：CC00(新增/更换，默认) / CC02(撤销)", AiToolSchemaBuilder.enums("CC00", "CC02"), false)
                    .stringProp("memberPublicKey", "PKM_003 / PKM_REGISTER 时可选渠道 SM2 加密公钥 HEX（留空服务端自动生成）", false)
                    .enumProp("messageCode", "SEND_CCM_SINGLE 时必填报文号：CCM.001.002 / CCM.002.002 / CCM.013.002", AiToolSchemaBuilder.enums("CCM.001.002", "CCM.002.002", "CCM.013.002"), false)
                    .objectProp("payload", "可选扩展载荷：如 SEND_CCM_SINGLE 的 businessDays/commonData/certificateChangeType/extensions，或 ANNOUNCE_CERT/LOGIN/LOGOUT 的 extensions", false)
                    .build(),
                AiToolSchemaBuilder.example("action", "PKM_REGISTER", "channelCode", "100596")
            ),
            (args, ch, ip) -> {
                String action = requireString(args, "action", "安全入网动作").toUpperCase(Locale.ROOT);
                String channelCode = requireSingleBusinessChannel(args, "channelCode");
                Map<String, Object> payload = mapArg(args, "payload");
                if ("AUTO_ONBOARD_ALL".equals(action)) {
                    return executeAutoOnboardAll(channelCode, trimToNull(strArg(args, "memberPublicKey")));
                }
                if ("ANNOUNCE_CERT".equals(action)) {
                    PublicControlCertificateRequest req = payload != null
                        ? convertPayload(payload, PublicControlCertificateRequest.class)
                        : new PublicControlCertificateRequest();
                    req.setChannelCode(channelCode);
                    String ct = trimToEmpty(strArg(args, "changeType"));
                    if (ct.isEmpty() && req.getChangeType() != null) {
                        ct = req.getChangeType().trim();
                    }
                    req.setChangeType(ct.isEmpty() ? "CC00" : ct.toUpperCase(Locale.ROOT));
                    return publicControlController.announceCertificate(req);
                }
                if ("LOGIN".equals(action) || "LOGOUT".equals(action)) {
                    ChannelSessionActionRequest req = payload != null
                        ? convertPayload(payload, ChannelSessionActionRequest.class)
                        : new ChannelSessionActionRequest();
                    req.setChannelCode(channelCode);
                    return "LOGIN".equals(action)
                        ? channelSessionController.login(req)
                        : channelSessionController.logout(req);
                }
                if ("PKM_REGISTER".equals(action) || "PKM_001".equals(action) || "PKM_003".equals(action)) {
                    PkmChannelRequest req = new PkmChannelRequest();
                    req.setChannelCode(channelCode);
                    req.setMemberPublicKey(trimToNull(strArg(args, "memberPublicKey")));
                    if ("PKM_001".equals(action)) {
                        return pkmAdminController.submitPkm001(req);
                    }
                    if ("PKM_003".equals(action)) {
                        return pkmAdminController.submitPkm003(req);
                    }
                    return pkmAdminController.registerOneStep(req);
                }
                if ("PKM_004_SINGLE".equals(action)) {
                    Pkm004KeyUpdateRequest req = new Pkm004KeyUpdateRequest();
                    req.setDeliveryScope("SINGLE");
                    req.setTargetChannelCode(channelCode);
                    req.setRotateKey(Boolean.FALSE);
                    return pkmAdminController.sendPkm004(req);
                }
                if ("SEND_CCM_SINGLE".equals(action)) {
                    String msgCode = trimToEmpty(strArg(args, "messageCode")).toUpperCase(Locale.ROOT);
                    if (msgCode.isEmpty() && payload != null && payload.get("messageCode") != null) {
                        msgCode = String.valueOf(payload.get("messageCode")).trim().toUpperCase(Locale.ROOT);
                    }
                    if ("CCM.007.002".equals(msgCode) || "CCM.014.002".equals(msgCode)) {
                        throw new AiAccessException(
                            HttpStatus.FORBIDDEN,
                            "AI_CCM_FORBIDDEN",
                            "安全红线拦截：严禁通过 AI 工具下发 CCM.007 强制退出或 CCM.014 故障广播"
                        );
                    }
                    if (!"CCM.001.002".equals(msgCode) && !"CCM.002.002".equals(msgCode) && !"CCM.013.002".equals(msgCode)) {
                        throw new AiAccessException(
                            HttpStatus.BAD_REQUEST,
                            "INVALID_CCM_SINGLE_CODE",
                            "SEND_CCM_SINGLE 仅支持 CCM.001.002 / CCM.002.002 / CCM.013.002"
                        );
                    }
                    if (payload != null && payload.get("deliveryScope") != null
                        && "BROADCAST".equalsIgnoreCase(String.valueOf(payload.get("deliveryScope")).trim())) {
                        throw new AiAccessException(
                            HttpStatus.FORBIDDEN,
                            "AI_BROADCAST_FORBIDDEN",
                            "安全红线拦截：AI 公共控制工具仅允许单渠道点对点下发，禁止全市场广播"
                        );
                    }
                    PublicControlMessageRequest req = payload != null
                        ? convertPayload(payload, PublicControlMessageRequest.class)
                        : new PublicControlMessageRequest();
                    req.setMessageCode(msgCode);
                    req.setTargetChannelCode(channelCode);
                    req.setDeliveryScope("SINGLE");
                    req.setRotateExchangeCertificate(Boolean.FALSE);
                    req.setNotifiedChannelCodes(null);
                    req.setStatusType(null);
                    req.setNoticeContent(null);
                    if ("CCM.013.002".equals(msgCode) && (req.getCertificateChangeType() == null || req.getCertificateChangeType().trim().isEmpty())) {
                        req.setCertificateChangeType("CC00");
                    }
                    return publicControlController.send(req);
                }
                throw new AiAccessException(HttpStatus.BAD_REQUEST, "INVALID_ONBOARDING_ACTION", "不支持的安全入网动作：" + action);
            }
        );

        // 25. 业务主体报备（MEM.006 / MEM.007）与场务主数据通知（MEM.001–MEM.005）
        registry.registerTool(
            new AiToolDefinition(
                "cpes_manage_business_subjects",
                "报备企业/机构主体（MEM.006/007）与发送主数据通知",
                CAT_ENV,
                "环境与门禁",
                AiToolDefinition.ACCESS_CONTROLLED_WRITE,
                "通过标准 MEM 协议链路完成业务主体报备与主数据同步：LIST_NOTIFICATION_TARGETS（查询可选金融机构目标）、SUBMIT_MEM006（上送 MEM.006.001 机构参与者维护）、SUBMIT_MEM007（上送 MEM.007.001 企业参与者开户 CC00 / 维护 CC01 / 注销 CC02）、SEND_NOTIFICATION（发送 MEM.001–MEM.005 业务主体通知）。严禁物理删除企业主数据。",
                "受控写操作，100% 经过标准 MEM 方向 XSD 与入站状态机校验，绝不暴露 DELETE 主数据接口",
                "call cpes_manage_business_subjects '{\"action\":\"LIST_NOTIFICATION_TARGETS\"}'",
                AiToolSchemaBuilder.object()
                    .enumProp(
                        "action",
                        "操作类型（必填）：LIST_NOTIFICATION_TARGETS / SUBMIT_MEM006 / SUBMIT_MEM007 / SEND_NOTIFICATION",
                        AiToolSchemaBuilder.enums(
                            "LIST_NOTIFICATION_TARGETS",
                            "SUBMIT_MEM006",
                            "SUBMIT_MEM007",
                            "SEND_NOTIFICATION"
                        ),
                        true
                    )
                    .objectProp("payload", "对应动作的业务请求对象；可先调 action=\"LIST_NOTIFICATION_TARGETS\" 获取 SUBMIT_MEM006 / SUBMIT_MEM007 / SEND_NOTIFICATION 的精确 payloadFields 与 readyToCallExample", false)
                    .build(),
                AiToolSchemaBuilder.example("action", "LIST_NOTIFICATION_TARGETS")
            ),
            (args, ch, ip) -> {
                String action = requireString(args, "action", "主体操作类型").toUpperCase(Locale.ROOT);
                if ("LIST_NOTIFICATION_TARGETS".equals(action)) {
                    Map<String, Object> out = new LinkedHashMap<String, Object>();
                    out.put("targets", businessSubjectAdminController.notificationTargets());
                    out.put("actionGuides", extendedErgonomicsService.buildBusinessSubjectActionGuides());
                    return out;
                }
                Map<String, Object> rawPayload = mapArg(args, "payload");
                if (rawPayload == null || rawPayload.isEmpty()) {
                    throw new AiAccessException(HttpStatus.BAD_REQUEST, "AI_ARG_REQUIRED", action + " 必须提供 payload 对象");
                }
                Map<String, Object> payload = extendedErgonomicsService.enrichBusinessSubjectPayload(action, rawPayload);
                if ("SUBMIT_MEM006".equals(action)) {
                    Mem006UplinkRequest req = convertPayload(payload, Mem006UplinkRequest.class);
                    return businessSubjectAdminController.submitMem006Uplink(req);
                }
                if ("SUBMIT_MEM007".equals(action)) {
                    Mem007UplinkRequest req = convertPayload(payload, Mem007UplinkRequest.class);
                    return businessSubjectAdminController.submitMem007Uplink(req);
                }
                if ("SEND_NOTIFICATION".equals(action)) {
                    BusinessSubjectNotificationRequest req = convertPayload(payload, BusinessSubjectNotificationRequest.class);
                    return businessSubjectAdminController.businessSubjectNotification(req);
                }
                throw new AiAccessException(HttpStatus.BAD_REQUEST, "INVALID_SUBJECT_ACTION", "不支持的主体操作动作：" + action);
            }
        );

        // 26. 发送原始 CPES 上行报文至统一入站引擎（POST /exchange/inbound）
        registry.registerTool(
            new AiToolDefinition(
                "cpes_send_raw_inbound",
                "发送原始 191B+XML（或纯 XML 自动封头/补MsgId/签名）至真实入站引擎",
                CAT_CHAOS,
                "混沌与协议助手",
                AiToolDefinition.ACCESS_CONTROLLED_WRITE,
                "将完整 191 字节传输头 + XML 报文（支持 payload 文本或 rawBase64 字节）真实送入 POST /exchange/inbound 统一入站链路执行，可用于联调 CIM.031 贸易背景登记、CIM.024 查票、CIM.004 外部应答回传等全部 59 类入站报文及负向异常测试。传 autoWrapHeader=true 时支持直接传入纯 XML 自动补齐 191B 报头；传 autoGenerateMsgId=true 自动按当前营业日生成 33 位合规 MsgId；传 autoSign=PTCPT_NAKED/PKCS7 自动使用渠道测试证书补签 <PtcptSgntr>。",
                "受控写操作，100% 经过 191B 报头、SHA-256、XSD、安全门禁与上行混沌拦截，绝不绕过入站校验",
                "send-raw -MessageCode CIM.024.001 -Channel 100596 -XmlFile req.xml",
                AiToolSchemaBuilder.object()
                    .stringProp("payload", "完整 191B+XML 报文字符串，或 autoWrapHeader=true 时的纯 XML 文本（与 rawBase64 二选一）", false)
                    .stringProp("rawBase64", "原始传输字节的 Base64 编码（用于精确保留 BOM 或字节级测试，与 payload 二选一）", false)
                    .boolProp("autoWrapHeader", "当传入纯 XML（未以 {H: 开头）时是否自动封装标准 191 字节上行报文头，默认 false", false)
                    .boolProp("autoGenerateMsgId", "可选：为 true 时自动按当前营业日与发送渠道生成全新 33 位 <MsgId><Id> 替换原值，避免日期/重复报错", false)
                    .enumProp("autoSign", "可选自动补签：NONE(默认不改动) / PTCPT_NAKED(渠道 SM2 裸签写入 <PtcptSgntr>) / PKCS7(渠道 PKCS#7 签名写入 <PtcptSgntr>)", AiToolSchemaBuilder.enums("NONE", "PTCPT_NAKED", "PKCS7"), false)
                    .stringProp("senderChannelCode", "autoWrapHeader/autoGenerateMsgId/autoSign 时的发送方 6 位渠道号（留空时自动尝试从 <MsgId> 前 6 位推断）", false)
                    .stringProp("senderParticipantCode", "autoGenerateMsgId=true 时可选 9 位参与者代码（渠道级报文默认 000000000）", false)
                    .stringProp("messageCode", "autoWrapHeader=true 时的 CPES 报文号如 CIM.024.001 / CIM.031.001（留空时自动尝试从 xmlns 推断）", false)
                    .build(),
                AiToolSchemaBuilder.example("autoWrapHeader", true, "autoGenerateMsgId", true, "senderChannelCode", "100596", "messageCode", "CIM.024.001", "payload", "<?xml version=\"1.0\" encoding=\"UTF-8\"?>...")
            ),
            (args, ch, ip) -> {
                String rawBase64 = trimToEmpty(strArg(args, "rawBase64"));
                String payloadText = strArg(args, "payload");
                boolean autoWrap = boolArg(args, "autoWrapHeader", false);
                boolean autoGenMsgId = boolArg(args, "autoGenerateMsgId", false);
                String autoSign = trimToEmpty(strArg(args, "autoSign")).toUpperCase(Locale.ROOT);
                byte[] transportBytes;
                boolean wrappedHeader = false;
                String generatedMsgId = null;

                if (!rawBase64.isEmpty()) {
                    try {
                        transportBytes = Base64.getDecoder().decode(rawBase64);
                    } catch (IllegalArgumentException ex) {
                        throw new AiAccessException(HttpStatus.BAD_REQUEST, "INVALID_BASE64", "rawBase64 解码失败：" + ex.getMessage());
                    }
                } else if (payloadText != null && !payloadText.trim().isEmpty()) {
                    String workingXml = payloadText;
                    String senderCh = trimToEmpty(strArg(args, "senderChannelCode"));
                    if (!workingXml.startsWith("{H:")) {
                        if (autoGenMsgId) {
                            String inferredCh = !senderCh.isEmpty() ? senderCh : inferSenderChannel(workingXml);
                            String partCode = trimToEmpty(strArg(args, "senderParticipantCode"));
                            if (!partCode.matches("^[0-9]{9}$")) {
                                partCode = inferParticipantOrDefault(workingXml, inferredCh);
                            }
                            if (SIX_DIGIT_CHANNEL_PATTERN.matcher(inferredCh).matches()) {
                                generatedMsgId = messageIdService.nextChannelMessageId(inferredCh, partCode);
                                workingXml = replaceMsgId(workingXml, generatedMsgId);
                                senderCh = inferredCh;
                            }
                        }
                        if ("PTCPT_NAKED".equals(autoSign) || "PKCS7".equals(autoSign)) {
                            String signCh = !senderCh.isEmpty() ? senderCh : inferSenderChannel(workingXml);
                            if (!SIX_DIGIT_CHANNEL_PATTERN.matcher(signCh).matches() || "000000".equals(signCh)) {
                                throw new AiAccessException(HttpStatus.BAD_REQUEST, "SENDER_CHANNEL_REQUIRED", "autoSign=" + autoSign + " 需提供有效 6 位 senderChannelCode");
                            }
                            String mainBody = certificateService.extractMainBody(workingXml);
                            String sig = "PKCS7".equals(autoSign)
                                ? certificateService.signAsChannel(signCh, mainBody)
                                : certificateService.signNakedAsChannel(signCh, mainBody);
                            workingXml = injectPtcptSignature(workingXml, sig);
                            senderCh = signCh;
                        }
                    }
                    if (autoWrap && !workingXml.startsWith("{H:")) {
                        transportBytes = wrapPureXmlForUplink(
                            workingXml,
                            senderCh,
                            trimToEmpty(strArg(args, "messageCode"))
                        );
                        wrappedHeader = true;
                    } else {
                        transportBytes = workingXml.getBytes(StandardCharsets.UTF_8);
                    }
                } else {
                    throw new AiAccessException(HttpStatus.BAD_REQUEST, "RAW_PAYLOAD_REQUIRED", "请提供 payload 或 rawBase64");
                }

                if (transportBytes.length == 0 || transportBytes.length > MAX_RAW_INBOUND_BYTES) {
                    throw new AiAccessException(HttpStatus.BAD_REQUEST, "RAW_PAYLOAD_SIZE_INVALID", "入站报文字节长度必须在 1 字节到 4MB 之间");
                }

                ResponseEntity<?> resp = exchangeController.inbound(transportBytes);
                Map<String, Object> out = new LinkedHashMap<String, Object>();
                out.put("httpStatus", resp.getStatusCodeValue());
                out.put("wrappedHeader", wrappedHeader);
                if (generatedMsgId != null) {
                    out.put("generatedMsgId", generatedMsgId);
                }
                if (!autoSign.isEmpty() && !"NONE".equals(autoSign)) {
                    out.put("autoSigned", autoSign);
                }
                out.put("payloadByteLength", transportBytes.length);
                out.put("result", resp.getBody());
                String wrapTip = extendedErgonomicsService.detectRawInboundWrapTip(
                    resp.getStatusCodeValue(),
                    wrappedHeader,
                    payloadText,
                    rawBase64
                );
                if (wrapTip != null) {
                    out.put("hint", wrapTip);
                }
                return out;
            }
        );

        // 27. 执行多步 JSON 演练剧本（支持递归变量传递、saveAs、断言与 finallySteps 兜底清理）
        registry.registerTool(
            new AiToolDefinition(
                "cpes_run_playbook",
                "执行多步 JSON 演练剧本（支持变量传递、断言与 finally 清理）",
                CAT_SCENARIO,
                "造票与时空机",
                AiToolDefinition.ACCESS_CONTROLLED_WRITE,
                "一次执行最多 20 步受控原子工具编排剧本 + 最多 5 步 finallySteps 兜底清理（例如无论中途成败均强制执行 cpes_chaos_clear_rules）。支持直接运行预置剧本（presetName=SPLIT_ENDORSE_TIMEWARP / CHAOS_DUPLICATE_CLEANUP / TRADE_DIALOGUE_DEAL / CHANNEL_ONBOARDING_CHECK）或自定义 steps；支持递归嵌套 Map/List 中的 {{lastPackageNo}}/{{lastBillId}}/{{lastQuoteId}} 等 13 类变量替换、步骤级 saveAs 路径提取、正向/负向 assert 断言与 dryRun=true 预演。",
                "受控编排：每一步仍独立过工具注册表安全护栏与审计，禁止递归调用自身",
                "run-playbook -File playbook.json",
                AiToolSchemaBuilder.object()
                    .stringProp("name", "剧本名称（可选）", false)
                    .enumProp("presetName", "可选预置剧本名（传此项时可省略 steps）", AiToolSchemaBuilder.enums("SPLIT_ENDORSE_TIMEWARP", "CHAOS_DUPLICATE_CLEANUP", "TRADE_DIALOGUE_DEAL", "CHANNEL_ONBOARDING_CHECK"), false)
                    .boolProp("stopOnError", "某步断言失败时是否立即中止主流程，默认 true（finallySteps 仍会执行）", false)
                    .boolProp("dryRun", "为 true 时仅校验剧本工具合法性并输出执行计划，不真正执行", false)
                    .objectProp("initialVariables", "可选初始上下文变量键值映射", false)
                    .objectArrayProp("steps", "主流程步骤数组：[{label, tool, arguments, saveAs, assert:{expectOk, expectErrorCode, expectContains, expectFieldEquals}}]", false)
                    .objectArrayProp("finallySteps", "可选兜底清理步骤数组（最多 5 步，无论主流程成功或失败均强制执行）", false)
                    .build(),
                AiToolSchemaBuilder.example("presetName", "SPLIT_ENDORSE_TIMEWARP")
            ),
            (args, ch, ip) -> playbookService.executePlaybook(args, registry, ch, ip)
        );

        // 28. 创建并启动批量压测造票 / 下行洪峰任务
        registry.registerTool(
            new AiToolDefinition(
                "cpes_load_test_create_run",
                "创建批量压测造票或纯下行报文洪峰发射任务（支持自然语言 wishText 与一键等战报）",
                CAT_SCENARIO,
                "造票与时空机",
                AiToolDefinition.ACCESS_CONTROLLED_WRITE,
                "异步创建批量压测任务并立即启动后台准备阶段：支持直接传一句自然语言 wishText（如「往我本机压 200 笔待签收背书，50 TPS，先蓄水」或「向内置靶机发 30 条 CIM.018 洪峰，自动开闸」），亦支持结构化字段精确覆盖。支持模式 A（REAL_BUSINESS_BATCH，真实 CPES 协议批量造票蓄水）与模式 B（DOWNLINK_BURST，纯下行洪峰）；传 waitSeconds（1~30）可在服务端自动等到蓄水就绪或发射结束并一次性返回 TPS/P95/P99 战报，省去多轮轮询。",
                "受控写操作：单批次上限 5000 条、TPS 上限 500、并发上限 32；AI 调用省略 targetCount 时安全默认 100；推荐先用 LOCAL_SINK 演练",
                "call cpes_load_test_create_run '{\"wishText\":\"向内置靶机发 20 条 CIM.018 洪峰，先蓄水\",\"waitSeconds\":5}'",
                AiToolSchemaBuilder.object()
                    .stringProp("wishText", "可选自然语言压测愿望（推荐，如「往我本机压 200 笔待签收背书，50 TPS，先蓄水」或「向内置靶机发 30 条 CIM.018 洪峰，自动开闸」）；下方显式字段优先级高于 wishText", false)
                    .intProp("waitSeconds", "可选服务端闭环等待秒数（0~30，默认 0 立即返回；STAGED_BURST 等到 READY_TO_FIRE，AUTO_FIRE 等到 COMPLETED/FAILED 并直接附带 TPS 与延迟战报）", false)
                    .stringProp("runName", "自定义压测批次名称（可选，留空自动生成）", false)
                    .enumProp("mode", "压测模式：REAL_BUSINESS_BATCH（真实业务批量造票，默认）/ DOWNLINK_BURST（纯下行报文洪峰）", AiToolSchemaBuilder.enums("REAL_BUSINESS_BATCH", "DOWNLINK_BURST"), false)
                    .enumProp(
                        "templateCode",
                        "模板代码：模式 A 支持 ISSUE_DELIVERY_PENDING/ENDORSE_PENDING_SIGN/PROMPT_PAYMENT_PENDING/PLEDGE_PENDING_SIGN/DISCOUNT_PENDING_SIGN/READY_HELD_SYNC；模式 B 支持 BURST_CIM025/BURST_CIM018/BURST_CIM019/BURST_CIM001/BURST_CCM008/BURST_MIXED",
                        AiToolSchemaBuilder.enums(
                            "ISSUE_DELIVERY_PENDING",
                            "ENDORSE_PENDING_SIGN",
                            "PROMPT_PAYMENT_PENDING",
                            "PLEDGE_PENDING_SIGN",
                            "DISCOUNT_PENDING_SIGN",
                            "READY_HELD_SYNC",
                            "BURST_CIM025",
                            "BURST_CIM018",
                            "BURST_CIM019",
                            "BURST_CIM001",
                            "BURST_CCM008",
                            "BURST_MIXED"
                        ),
                        false
                    )
                    .enumProp("fireMode", "发射模式：STAGED_BURST（先蓄水后开闸，默认）/ AUTO_FIRE（准备完成后自动发射）", AiToolSchemaBuilder.enums("STAGED_BURST", "AUTO_FIRE"), false)
                    .intProp("targetCount", "造票张数或洪峰报文总数（1~5000，默认 100）", false)
                    .intProp("targetTps", "目标发送速率 TPS（0~500，0=不限速全速冲刺，默认 100）", false)
                    .intProp("concurrency", "并发发射线程数（1~32，默认 16）", false)
                    .intProp("prepareConcurrency", "模式 A 造票准备阶段并行度（1~8，留空自动按量级决定）", false)
                    .stringProp("targetChannelCode", "目标外部 6 位渠道号（可选，留空自动选取有效外部渠道）", false)
                    .stringProp("targetParticipantCode", "模式 A 目标外部企业票据账号（可选，留空自动挑选该渠道下首个有效企业）", false)
                    .enumProp("destinationMode", "回调目标模式：CHANNEL_POLICY（按渠道配置，默认）/ WORKSTATION（指定工作站）/ LOCAL_SINK（内置压测靶机）/ CUSTOM_URL（自定义地址）", AiToolSchemaBuilder.enums("CHANNEL_POLICY", "WORKSTATION", "LOCAL_SINK", "CUSTOM_URL"), false)
                    .intProp("workstationId", "当 destinationMode=WORKSTATION 时的工作站主键 ID", false)
                    .stringProp("customEndpointUrl", "当 destinationMode=CUSTOM_URL 时的回调 URL（须以 http:// 或 https:// 开头）", false)
                    .enumProp("billType", "模式 A 票据类型：AC01（银票/财票，默认）/ AC02（商票）", AiToolSchemaBuilder.enums("AC01", "AC02"), false)
                    .numberProp("minAmount", "模式 A 最小票面金额（元），默认 10000.00", false)
                    .numberProp("maxAmount", "模式 A 最大票面金额（元），默认 500000.00", false)
                    .intProp("minTenorDays", "模式 A 最小到期天数，默认 30", false)
                    .intProp("maxTenorDays", "模式 A 最大到期天数，默认 180", false)
                    .enumProp("settlementMode", "模式 A 清算方式：ST02（FOP，默认）/ ST01（DVP）", AiToolSchemaBuilder.enums("ST02", "ST01"), false)
                    .boolProp("persistMessages", "模式 B 是否将纯下行洪峰报文完整写入 sim_message 台账（默认 false 轻量高吞吐）", false)
                    .intProp("payloadKb", "模式 B CCM.008 自由格式附件负载大小 KB（0~200，默认 2）", false)
                    .build(),
                AiToolSchemaBuilder.example(
                    "mode", "DOWNLINK_BURST",
                    "templateCode", "BURST_CIM018",
                    "fireMode", "STAGED_BURST",
                    "targetCount", 20,
                    "destinationMode", "LOCAL_SINK"
                )
            ),
            (rawArgs, ch, ip) -> {
                Map<String, Object> args = new LinkedHashMap<String, Object>();
                if (rawArgs != null) {
                    args.putAll(rawArgs);
                    Object opt = rawArgs.get("options");
                    if (opt instanceof Map) {
                        for (Map.Entry<?, ?> e : ((Map<?, ?>) opt).entrySet()) {
                            if (e.getKey() != null && !args.containsKey(String.valueOf(e.getKey()))) {
                                args.put(String.valueOf(e.getKey()), e.getValue());
                            }
                        }
                    }
                }
                LoadTestRequest req = new LoadTestRequest();
                req.setRunName(trimToNull(strArg(args, "runName")));
                req.setMode(trimToNull(strArg(args, "mode")));
                req.setTemplateCode(trimToNull(strArg(args, "templateCode")));
                req.setFireMode(trimToNull(strArg(args, "fireMode")));
                req.setTargetCount(intObjArg(args, "targetCount"));
                req.setTargetTps(intObjArg(args, "targetTps"));
                req.setConcurrency(intObjArg(args, "concurrency"));
                req.setPrepareConcurrency(intObjArg(args, "prepareConcurrency"));
                req.setTargetChannelCode(trimToNull(strArg(args, "targetChannelCode")));
                req.setTargetParticipantCode(trimToNull(strArg(args, "targetParticipantCode")));
                req.setDestinationMode(trimToNull(strArg(args, "destinationMode")));
                req.setWorkstationId(longArg(args, "workstationId"));
                req.setCustomEndpointUrl(trimToNull(strArg(args, "customEndpointUrl")));
                req.setBillType(trimToNull(strArg(args, "billType")));
                req.setMinAmount(decimalArg(args, "minAmount"));
                req.setMaxAmount(decimalArg(args, "maxAmount"));
                req.setMinTenorDays(intObjArg(args, "minTenorDays"));
                req.setMaxTenorDays(intObjArg(args, "maxTenorDays"));
                req.setSettlementMode(trimToNull(strArg(args, "settlementMode")));
                req.setPersistMessages(boolObjArg(args, "persistMessages"));
                req.setPayloadKb(intObjArg(args, "payloadKb"));

                String wishText = trimToNull(strArg(args, "wishText"));
                Map<String, Object> wishSummary = personalContextService.applyLoadTestWishDefaults(wishText, req, ip);
                if (req.getTargetCount() == null) {
                    req.setTargetCount(Integer.valueOf(100));
                }

                Map<String, Object> created = new LinkedHashMap<String, Object>(loadTestEngineService.createRun(req, localBaseUrl()));
                if (!wishSummary.isEmpty()) {
                    created.put("wishParsed", wishSummary);
                }
                int waitSec = clamp(intArg(args, "waitSeconds", 0), 0, 30);
                if (waitSec > 0 && created.get("run") != null) {
                    Long runId = extractRunId(created.get("run"));
                    if (runId != null) {
                        Map<String, Object> waited = waitForLoadTestProgress(runId, req.getFireMode(), waitSec);
                        created.putAll(waited);
                    }
                }
                return created;
            }
        );

        // 29. 压测批次生命周期控制与内置回环靶机配置
        registry.registerTool(
            new AiToolDefinition(
                "cpes_load_test_control",
                "控制压测批次（开闸/暂停/恢复/急停/调速/重试/清理）与配置内置靶机",
                CAT_SCENARIO,
                "造票与时空机",
                AiToolDefinition.ACCESS_CONTROLLED_WRITE,
                "按 action 执行压测生命周期控制：FIRE（对 READY_TO_FIRE 蓄水批次一键开闸发射）、PAUSE（暂停发射）、RESUME（恢复发射）、STOP（强制中止准备或发射）、UPDATE_RATE（动态调整目标 TPS）、RETRY_FAILED（重发失败明细）、CLEANUP（清理指定批次任务与暂存记录）；以及内置回环靶机控制：UPDATE_SINK（修改延迟/抖动/失败率）、RESET_SINK（重置靶机统计计数器）。",
                "受控写操作：严格限定单批次 runId 或内置回环靶机，不影响业务主数据",
                "call cpes_load_test_control '{\"action\":\"FIRE\",\"runId\":1}'",
                AiToolSchemaBuilder.object()
                    .enumProp(
                        "action",
                        "控制动作（必填）：FIRE / PAUSE / RESUME / STOP / UPDATE_RATE / RETRY_FAILED / CLEANUP / UPDATE_SINK / RESET_SINK",
                        AiToolSchemaBuilder.enums(
                            "FIRE",
                            "PAUSE",
                            "RESUME",
                            "STOP",
                            "UPDATE_RATE",
                            "RETRY_FAILED",
                            "CLEANUP",
                            "UPDATE_SINK",
                            "RESET_SINK"
                        ),
                        true
                    )
                    .intProp("runId", "目标压测批次主键 ID（FIRE/PAUSE/RESUME/STOP/UPDATE_RATE/RETRY_FAILED/CLEANUP 必填）", false)
                    .intProp("targetTps", "UPDATE_RATE 时新的目标速率 TPS（0~500，0=不限速）", false)
                    .intProp("simulatedDelayMs", "UPDATE_SINK 时模拟单次处理延迟毫秒（0~2000）", false)
                    .intProp("jitterMs", "UPDATE_SINK 时模拟随机延迟抖动毫秒（0~1000）", false)
                    .intProp("failureRatePercent", "UPDATE_SINK 时模拟失败率百分比（0~100，命中返回 HTTP 503）", false)
                    .build(),
                AiToolSchemaBuilder.example("action", "FIRE", "runId", 1)
            ),
            (args, ch, ip) -> {
                String action = requireString(args, "action", "压测控制动作").toUpperCase(Locale.ROOT);
                if ("FIRE".equals(action)) {
                    return loadTestEngineService.fireRun(requireLong(args, "runId", "压测批次 ID"));
                }
                if ("PAUSE".equals(action)) {
                    return loadTestEngineService.pauseRun(requireLong(args, "runId", "压测批次 ID"));
                }
                if ("RESUME".equals(action)) {
                    return loadTestEngineService.resumeRun(requireLong(args, "runId", "压测批次 ID"));
                }
                if ("STOP".equals(action)) {
                    return loadTestEngineService.stopRun(requireLong(args, "runId", "压测批次 ID"));
                }
                if ("UPDATE_RATE".equals(action)) {
                    Long runId = requireLong(args, "runId", "压测批次 ID");
                    Integer newTps = intObjArg(args, "targetTps");
                    if (newTps == null) {
                        throw new AiAccessException(HttpStatus.BAD_REQUEST, "AI_ARG_REQUIRED", "UPDATE_RATE 必须提供 targetTps（0~500）");
                    }
                    return loadTestEngineService.updateTargetTps(runId, newTps);
                }
                if ("RETRY_FAILED".equals(action)) {
                    return loadTestEngineService.retryFailed(requireLong(args, "runId", "压测批次 ID"));
                }
                if ("CLEANUP".equals(action)) {
                    return loadTestEngineService.cleanupRun(requireLong(args, "runId", "压测批次 ID"));
                }
                if ("UPDATE_SINK".equals(action)) {
                    LoadTestSinkConfigRequest sinkReq = new LoadTestSinkConfigRequest();
                    sinkReq.setSimulatedDelayMs(intObjArg(args, "simulatedDelayMs"));
                    sinkReq.setJitterMs(intObjArg(args, "jitterMs"));
                    sinkReq.setFailureRatePercent(intObjArg(args, "failureRatePercent"));
                    return loadTestEngineService.updateSinkConfig(sinkReq);
                }
                if ("RESET_SINK".equals(action)) {
                    return loadTestEngineService.resetSinkStats();
                }
                throw new AiAccessException(HttpStatus.BAD_REQUEST, "AI_ARG_INVALID_ACTION", "不支持的压测控制动作：" + action);
            }
        );
    }

    private String localBaseUrl() {
        return "http://127.0.0.1:" + serverPort;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> executeAutoOnboardAll(String channelCode, String memberPublicKey) {
        Map<String, Object> beforeAll = channelSessionController.readiness();
        Map<String, Object> beforeCh = extractChannelReadiness(beforeAll, channelCode);
        java.util.List<Map<String, Object>> executedSteps = new java.util.ArrayList<Map<String, Object>>();
        java.util.List<String> skippedSteps = new java.util.ArrayList<String>();

        boolean certReady = isTruthy(beforeCh, "certificateBound") || isTruthy(beforeCh, "certBound");
        if (!certReady) {
            PublicControlCertificateRequest certReq = new PublicControlCertificateRequest();
            certReq.setChannelCode(channelCode);
            certReq.setChangeType("CC00");
            Object res = publicControlController.announceCertificate(certReq);
            Map<String, Object> step = new LinkedHashMap<String, Object>();
            step.put("step", "ANNOUNCE_CERT");
            step.put("result", res);
            executedSteps.add(step);
        } else {
            skippedSteps.add("ANNOUNCE_CERT(已绑定)");
        }

        String sessionStatus = beforeCh == null || beforeCh.get("sessionStatus") == null
            ? ""
            : String.valueOf(beforeCh.get("sessionStatus"));
        if (!"LOGGED_IN".equalsIgnoreCase(sessionStatus)) {
            ChannelSessionActionRequest loginReq = new ChannelSessionActionRequest();
            loginReq.setChannelCode(channelCode);
            Object res = channelSessionController.login(loginReq);
            Map<String, Object> step = new LinkedHashMap<String, Object>();
            step.put("step", "LOGIN");
            step.put("result", res);
            executedSteps.add(step);
        } else {
            skippedSteps.add("LOGIN(已在线)");
        }

        boolean pkmReady = isTruthy(beforeCh, "pkmRegistered");
        if (!pkmReady) {
            PkmChannelRequest pkmReq = new PkmChannelRequest();
            pkmReq.setChannelCode(channelCode);
            pkmReq.setMemberPublicKey(memberPublicKey);
            Object res = pkmAdminController.registerOneStep(pkmReq);
            Map<String, Object> step = new LinkedHashMap<String, Object>();
            step.put("step", "PKM_REGISTER");
            step.put("result", res);
            executedSteps.add(step);
        } else {
            skippedSteps.add("PKM_REGISTER(已登记)");
        }

        Map<String, Object> afterAll = channelSessionController.readiness();
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("channelCode", channelCode);
        out.put("action", "AUTO_ONBOARD_ALL");
        out.put("executedStepCount", executedSteps.size());
        out.put("executedSteps", executedSteps);
        out.put("skippedSteps", skippedSteps);
        out.put("finalReadiness", extractChannelReadiness(afterAll, channelCode));
        return out;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> extractChannelReadiness(Map<String, Object> readiness, String channelCode) {
        if (readiness == null) {
            return null;
        }
        Object channelsObj = readiness.get("channels");
        if (channelsObj instanceof Map) {
            Object ch = ((Map<?, ?>) channelsObj).get(channelCode);
            if (ch instanceof Map) {
                return (Map<String, Object>) ch;
            }
        }
        return null;
    }

    private static boolean isTruthy(Map<String, Object> map, String key) {
        if (map == null || map.get(key) == null) {
            return false;
        }
        Object v = map.get(key);
        return Boolean.TRUE.equals(v) || "true".equalsIgnoreCase(String.valueOf(v));
    }

    private Long extractRunId(Object runObj) {
        if (runObj instanceof com.finance.billsim.domain.LoadTestRunRecord) {
            return ((com.finance.billsim.domain.LoadTestRunRecord) runObj).getId();
        }
        if (runObj instanceof Map) {
            Object id = ((Map<?, ?>) runObj).get("id");
            if (id instanceof Number) {
                return ((Number) id).longValue();
            }
        }
        return null;
    }

    private Map<String, Object> waitForLoadTestProgress(Long runId, String fireMode, int waitSeconds) {
        long start = System.currentTimeMillis();
        long deadline = start + waitSeconds * 1000L;
        boolean autoFire = LoadTestEngineService.FIRE_AUTO.equalsIgnoreCase(fireMode);
        Map<String, Object> latest = loadTestEngineService.getRunDetail(runId);
        while (System.currentTimeMillis() < deadline) {
            String st = extractRunStatus(latest.get("run"));
            if ("COMPLETED".equals(st) || "FAILED".equals(st) || "STOPPED".equals(st)) {
                break;
            }
            if (!autoFire && "READY_TO_FIRE".equals(st)) {
                break;
            }
            try {
                Thread.sleep(200L);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                break;
            }
            latest = loadTestEngineService.getRunDetail(runId);
        }
        Map<String, Object> out = new LinkedHashMap<String, Object>(latest);
        out.put("waitedMs", System.currentTimeMillis() - start);
        out.put("sink", loadTestEngineService.sinkSnapshot());
        String finalStatus = extractRunStatus(latest.get("run"));
        if ("READY_TO_FIRE".equals(finalStatus)) {
            Map<String, Object> next = new LinkedHashMap<String, Object>();
            next.put("tool", "cpes_load_test_control");
            Map<String, Object> nextArgs = new LinkedHashMap<String, Object>();
            nextArgs.put("action", "FIRE");
            nextArgs.put("runId", runId);
            next.put("arguments", nextArgs);
            out.put("nextAction", next);
        }
        return out;
    }

    private static String extractRunStatus(Object runObj) {
        if (runObj instanceof com.finance.billsim.domain.LoadTestRunRecord) {
            String s = ((com.finance.billsim.domain.LoadTestRunRecord) runObj).getRunStatus();
            return s == null ? "" : s;
        }
        if (runObj instanceof Map) {
            Object s = ((Map<?, ?>) runObj).get("runStatus");
            return s == null ? "" : String.valueOf(s);
        }
        return "";
    }

    private String inferSenderChannel(String xml) {
        String msgId = extractFirstGroup(XML_MSG_ID_PATTERN, xml);
        return (msgId != null && msgId.length() >= 6) ? msgId.substring(0, 6) : "";
    }

    private String inferParticipantOrDefault(String xml, String senderCh) {
        String msgId = extractFirstGroup(XML_MSG_ID_PATTERN, xml);
        if (msgId != null && msgId.length() >= 23) {
            return msgId.substring(14, 23);
        }
        String activeBranch = extendedErgonomicsService.resolveActiveBranchForChannel(senderCh);
        return activeBranch.matches("^[0-9]{9}$") ? activeBranch : "000000000";
    }

    private static String replaceMsgId(String xml, String newMsgId) {
        Pattern p = Pattern.compile("(<MsgId>\\s*<Id>)\\s*[^<]*\\s*(</Id>)");
        Matcher m = p.matcher(xml);
        if (m.find()) {
            return m.replaceFirst(Matcher.quoteReplacement(m.group(1) + newMsgId + m.group(2)));
        }
        return xml;
    }

    private static String injectPtcptSignature(String xml, String sig) {
        Pattern p = Pattern.compile("(?s)<PtcptSgntr>.*?</PtcptSgntr>");
        String replacement = "<PtcptSgntr>" + sig + "</PtcptSgntr>";
        if (p.matcher(xml).find()) {
            return p.matcher(xml).replaceFirst(Matcher.quoteReplacement(replacement));
        }
        int idx = xml.lastIndexOf("</Document>");
        if (idx > 0) {
            return xml.substring(0, idx) + replacement + xml.substring(idx);
        }
        return xml + replacement;
    }

    private byte[] wrapPureXmlForUplink(String xmlText, String senderChannelInput, String messageCodeInput) {
        String cleanXml = xmlText.trim();
        String msgId = extractFirstGroup(XML_MSG_ID_PATTERN, cleanXml);
        String senderChannel = senderChannelInput;
        if (senderChannel.isEmpty() && msgId != null && msgId.length() >= 6) {
            senderChannel = msgId.substring(0, 6);
        }
        if (!SIX_DIGIT_CHANNEL_PATTERN.matcher(senderChannel).matches() || "000000".equals(senderChannel) || "999999".equals(senderChannel)) {
            throw new AiAccessException(
                HttpStatus.BAD_REQUEST,
                "SENDER_CHANNEL_REQUIRED",
                "autoWrapHeader=true 时需提供有效 6 位发送渠道号 senderChannelCode（或确保 XML 含合法 33 位 <MsgId>）"
            );
        }
        String msgCode = normalizeMessageCode(messageCodeInput);
        if (msgCode.isEmpty()) {
            String fromNs = extractFirstGroup(XML_NS_CODE_PATTERN, cleanXml);
            if (fromNs != null) {
                msgCode = fromNs.toUpperCase(Locale.ROOT);
            }
        }
        if (msgCode.isEmpty()) {
            throw new AiAccessException(
                HttpStatus.BAD_REQUEST,
                "MESSAGE_CODE_REQUIRED",
                "autoWrapHeader=true 时需提供 messageCode（如 CIM.024.001）或在 XML 中携带 urn:cpes:<报文号> 命名空间"
            );
        }
        String effectiveMsgId = (msgId != null && !msgId.isEmpty()) ? msgId : "00000000000000000001";
        TransportHeader header = transportHeaderFactory.outgoing(
            msgCode,
            effectiveMsgId,
            senderChannel,
            "000000",
            senderChannel,
            "000000",
            "U"
        );
        return transportHeaderCodec.assemble(header, cleanXml.getBytes(StandardCharsets.UTF_8));
    }

    private String requireSingleBusinessChannel(Map<String, Object> args, String key) {
        String channelCode = requireString(args, key, "6 位业务办理渠道代码");
        if ("999999".equals(channelCode)) {
            throw new AiAccessException(HttpStatus.FORBIDDEN, "AI_BROADCAST_FORBIDDEN", "安全红线拦截：禁止对全市场广播地址 999999 执行操作");
        }
        if ("000000".equals(channelCode) || !SIX_DIGIT_CHANNEL_PATTERN.matcher(channelCode).matches()) {
            throw new AiAccessException(HttpStatus.BAD_REQUEST, "INVALID_CHANNEL_CODE", "channelCode 必须为 6 位非票交所业务办理渠道代码：" + channelCode);
        }
        return channelCode;
    }

    private <T> T convertPayload(Map<String, Object> payload, Class<T> targetClass) {
        try {
            return objectMapper.convertValue(payload, targetClass);
        } catch (IllegalArgumentException ex) {
            throw new AiAccessException(HttpStatus.BAD_REQUEST, "INVALID_PAYLOAD_FORMAT", "payload 字段格式不合法：" + ex.getMessage());
        }
    }

    private static String extractFirstGroup(Pattern pattern, String text) {
        if (text == null || text.isEmpty()) {
            return null;
        }
        Matcher matcher = pattern.matcher(text);
        return matcher.find() ? matcher.group(1) : null;
    }

    private static String normalizeMessageCode(String raw) {
        String clean = trimToEmpty(raw).toUpperCase(Locale.ROOT);
        if (clean.isEmpty()) {
            return "";
        }
        if (clean.matches("^[A-Z]{3}\\.[0-9]{3}\\.[0-9]{3}$")) {
            return clean;
        }
        return clean;
    }

    // ==================== 参数解析辅助 ====================

    private static String requireText(String val, String label) {
        if (val == null || val.trim().isEmpty()) {
            throw new AiAccessException(HttpStatus.BAD_REQUEST, "AI_ARG_REQUIRED", "缺少必填参数 targetId（" + label + "）");
        }
        return val.trim();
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
        String s = String.valueOf(val).trim();
        if (s.isEmpty()) {
            return null;
        }
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static int intArg(Map<String, Object> args, String key, int defaultValue) {
        Long v = longArg(args, key);
        return v == null ? defaultValue : v.intValue();
    }

    private static Integer intObjArg(Map<String, Object> args, String key) {
        Long v = longArg(args, key);
        return v == null ? null : v.intValue();
    }

    private static Boolean boolObjArg(Map<String, Object> args, String key) {
        if (args == null || !args.containsKey(key) || args.get(key) == null) {
            return null;
        }
        return boolArg(args, key, false);
    }

    private static boolean boolArg(Map<String, Object> args, String key, boolean defaultValue) {
        if (args == null || args.get(key) == null) {
            return defaultValue;
        }
        Object val = args.get(key);
        if (val instanceof Boolean) {
            return (Boolean) val;
        }
        String s = String.valueOf(val).trim().toLowerCase(Locale.ROOT);
        if (s.isEmpty()) {
            return defaultValue;
        }
        return "true".equals(s) || "1".equals(s) || "yes".equals(s);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> mapArg(Map<String, Object> args, String key) {
        if (args == null || !(args.get(key) instanceof Map)) {
            return null;
        }
        return new LinkedHashMap<String, Object>((Map<String, Object>) args.get(key));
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

    private static BigDecimal decimalArg(Map<String, Object> args, String key) {
        if (args == null || !args.containsKey(key) || args.get(key) == null) {
            return null;
        }
        Object val = args.get(key);
        if (val instanceof BigDecimal) {
            return (BigDecimal) val;
        }
        String s = String.valueOf(val).trim();
        if (s.isEmpty()) {
            return null;
        }
        try {
            return new BigDecimal(s);
        } catch (NumberFormatException ex) {
            throw new AiAccessException(HttpStatus.BAD_REQUEST, "AI_ARG_INVALID_NUMBER", "数字参数格式错误 " + key + "：" + s);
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
}
