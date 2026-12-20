package com.finance.billsim.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BusinessCaseRecord;
import com.finance.billsim.domain.Cim025Detail;
import com.finance.billsim.domain.DownlinkRouteRuleRecord;
import com.finance.billsim.domain.EnterpriseSettlementAccountRecord;
import com.finance.billsim.domain.EnterpriseTicketAccountRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.PledgeRecord;
import com.finance.billsim.domain.ScenarioFactoryRunRecord;
import com.finance.billsim.domain.ScenarioFactoryStepRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.RecourseHistoryMapper;
import com.finance.billsim.persistence.mapper.ScenarioFactoryMapper;
import com.finance.billsim.protocol.BusinessInitiationXmlBuilder;
import com.finance.billsim.protocol.SimulatorXmlWriter;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.protocol.TransportHeaderCodec;
import com.finance.billsim.web.ScenarioFactoryRequest;
import com.finance.billsim.web.ScenarioRecipeStep;
import com.finance.billsim.web.SingleBillTimeWarpRequest;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * 场景造票工厂核心编排服务。
 *
 * <p><b>职责契约：</b>严格通过标准 CPES 上行协议报文与 {@link InboundMessageService} 编排真实业务流水，
 * 不直接写脏票据表；支持 8 大预置模板、4 种外部渠道协同策略（内场秒造交棒 / 模拟器代签加速 /
 * 真实外部等待可接管 / 纯内场）及 3 档终态同步策略，自动联动 V64 本机工作站认领与单票时空机。
 */
@Service
public class ScenarioFactoryService {
    public static final String PRESET_READY_SPLITTABLE = "READY_SPLITTABLE_BILL";
    public static final String PRESET_SPLIT_MULTI_ENDORSE = "SPLIT_MULTI_ENDORSE";
    public static final String PRESET_PLEDGED_ACTIVE = "PLEDGED_ACTIVE";
    public static final String PRESET_DISCOUNT_BUYOUT = "DISCOUNT_BUYOUT_DONE";
    public static final String PRESET_DISCOUNT_REPO_NEAR_DUE = "DISCOUNT_REPO_NEAR_DUE";
    public static final String PRESET_DUE_TOMORROW = "DUE_TOMORROW_PROMPT";
    public static final String PRESET_DISHONORED_RECOURSE = "DISHONORED_FOR_RECOURSE";
    public static final String PRESET_TRADE_READY = "TRADE_READY_PACKAGE";
    public static final String PRESET_BACK_ENDORSEMENT = "BACK_ENDORSEMENT_LOOP";
    public static final String PRESET_CUSTOM_MULTI_SPLIT = "CUSTOM_MULTI_SPLIT";
    public static final String PRESET_COMPOSABLE_RECIPE = "COMPOSABLE_RECIPE";

    public static final String BACK_TYPE_DRAWER = "DRAWER_RETURN";
    public static final String BACK_TYPE_PRIOR = "PRIOR_ENDORSER_RETURN";
    public static final String BACK_TYPE_ACCEPTOR = "ACCEPTOR_RETURN";
    public static final String BACK_TYPE_MULTI = "MULTI_LOOP";

    public static final String SPLIT_BIZ_MIXED = "MIXED";
    public static final String SPLIT_BIZ_ENDORSEMENT = "ENDORSEMENT";
    public static final String SPLIT_BIZ_PLEDGE = "PLEDGE";
    public static final String SPLIT_BIZ_DISCOUNT = "DISCOUNT";

    public static final String SPLIT_MODE_REMAINDER = "REMAINDER_CHAIN";
    public static final String SPLIT_MODE_CASCADE = "CASCADE_CHILD";

    public static final String POLICY_INTERNAL_BUILD_HANDOFF = "INTERNAL_BUILD_HANDOFF";
    public static final String POLICY_PROXY_AUTO_SIGN = "PROXY_AUTO_SIGN";
    public static final String POLICY_WAIT_REAL_EXTERNAL = "WAIT_REAL_EXTERNAL";
    public static final String POLICY_INTERNAL_ONLY = "INTERNAL_ONLY";

    public static final String SYNC_STOP_BEFORE_LAST_SIGN = "STOP_BEFORE_LAST_SIGN";
    public static final String SYNC_FINAL_CIM025 = "SYNC_FINAL_CIM025";
    public static final String SYNC_SILENT_PROXY = "SILENT_PROXY";

    private static final Pattern PACKAGE_NO_PATTERN = Pattern.compile("([0-9]{30})");
    private static final BigDecimal DEFAULT_AMOUNT = new BigDecimal("100000.00");
    private static final BigDecimal DEFAULT_DISCOUNT_RATE = new BigDecimal("0.024");
    private static final BigDecimal MIN_UNIT = new BigDecimal("0.01");

    private final BusinessInitiationService businessInitiationService;
    private final BusinessInitiationXmlBuilder xmlBuilder;
    private final SimulatorXmlWriter xmlWriter;
    private final MessageIdService messageIdService;
    private final TransportHeaderFactory headerFactory;
    private final TransportHeaderCodec headerCodec;
    private final InboundMessageService inboundMessageService;
    private final Cim004ResponseService cim004ResponseService;
    private final Cim025Assembler cim025Assembler;
    private final MessageRecorder messageRecorder;
    private final OutboxService outboxService;
    private final TradeSupportService tradeSupportService;
    private final BusinessMapper businessMapper;
    private final BusinessSubjectMapper businessSubjectMapper;
    private final MessageMapper messageMapper;
    private final ScenarioFactoryMapper scenarioFactoryMapper;
    private final SingleBillTimeWarpService timeWarpService;
    private final SequenceSource sequenceSource;
    private final SimulatorProperties properties;
    private final BusinessDateProvider businessDateProvider;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private DownlinkSmartRoutingService smartRoutingService;
    private ScenarioWishParserService wishParserService;
    private BackEndorsementDetectionService backEndorsementDetectionService;
    private RecourseHistoryMapper recourseHistoryMapper;

    @Autowired(required = false)
    public void setRecourseHistoryMapper(RecourseHistoryMapper recourseHistoryMapper) {
        this.recourseHistoryMapper = recourseHistoryMapper;
    }

    @Autowired(required = false)
    public void setSmartRoutingService(DownlinkSmartRoutingService smartRoutingService) {
        this.smartRoutingService = smartRoutingService;
    }

    @Autowired(required = false)
    public void setWishParserService(ScenarioWishParserService wishParserService) {
        this.wishParserService = wishParserService;
    }

    @Autowired(required = false)
    public void setBackEndorsementDetectionService(BackEndorsementDetectionService backEndorsementDetectionService) {
        this.backEndorsementDetectionService = backEndorsementDetectionService;
    }

    public ScenarioFactoryService(
        BusinessInitiationService businessInitiationService,
        BusinessInitiationXmlBuilder xmlBuilder,
        SimulatorXmlWriter xmlWriter,
        MessageIdService messageIdService,
        TransportHeaderFactory headerFactory,
        TransportHeaderCodec headerCodec,
        InboundMessageService inboundMessageService,
        Cim004ResponseService cim004ResponseService,
        Cim025Assembler cim025Assembler,
        MessageRecorder messageRecorder,
        OutboxService outboxService,
        TradeSupportService tradeSupportService,
        BusinessMapper businessMapper,
        BusinessSubjectMapper businessSubjectMapper,
        MessageMapper messageMapper,
        ScenarioFactoryMapper scenarioFactoryMapper,
        SingleBillTimeWarpService timeWarpService,
        SequenceSource sequenceSource,
        SimulatorProperties properties,
        BusinessDateProvider businessDateProvider,
        ObjectMapper objectMapper,
        Clock clock
    ) {
        this.businessInitiationService = businessInitiationService;
        this.xmlBuilder = xmlBuilder;
        this.xmlWriter = xmlWriter;
        this.messageIdService = messageIdService;
        this.headerFactory = headerFactory;
        this.headerCodec = headerCodec;
        this.inboundMessageService = inboundMessageService;
        this.cim004ResponseService = cim004ResponseService;
        this.cim025Assembler = cim025Assembler;
        this.messageRecorder = messageRecorder;
        this.outboxService = outboxService;
        this.tradeSupportService = tradeSupportService;
        this.businessMapper = businessMapper;
        this.businessSubjectMapper = businessSubjectMapper;
        this.messageMapper = messageMapper;
        this.scenarioFactoryMapper = scenarioFactoryMapper;
        this.timeWarpService = timeWarpService;
        this.sequenceSource = sequenceSource;
        this.properties = properties;
        this.businessDateProvider = businessDateProvider;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    /**
     * 返回 8 大预置造票模板、外部协同策略与终态同步模式目录。
     */
    public Map<String, Object> catalog() {
        List<Map<String, Object>> presets = Arrays.asList(
            presetMeta(
                PRESET_READY_SPLITTABLE,
                "已收票可拆分电票",
                "基础起步",
                "NES.001 → NES.002 → NES.003",
                "快速合成一张已承兑、已收票且处于可流通状态的电票（支持银票 AC01 / 商票 AC02）。",
                "100000.00",
                90
            ),
            presetMeta(
                PRESET_SPLIT_MULTI_ENDORSE,
                "拆包 + 多手背书星图票",
                "流转拆包",
                "三合一出票 → 拆包背书 → 多手连续背书",
                "自动按拆包金额分裂为多个子票并完成多手背书，直接生成可观测的子票星图与复杂 CIM.025 历史链。",
                "500000.00",
                120
            ),
            presetMeta(
                PRESET_PLEDGED_ACTIVE,
                "已质押待解押票",
                "融资增信",
                "三合一出票 → NES.009 质押签收",
                "合成已生效质押票据，可直接联调 NES.010 质押解除或质押票据到期代理提示付款。",
                "200000.00",
                90
            ),
            presetMeta(
                PRESET_DISCOUNT_BUYOUT,
                "买断式贴现已结清票",
                "贴现融资",
                "三合一出票 → NES.007 (BC08 买断贴现)",
                "合成已完成买断式贴现并由金融机构持有的票据，附带完整贴现台账与清算结果。",
                "300000.00",
                120
            ),
            presetMeta(
                PRESET_DISCOUNT_REPO_NEAR_DUE,
                "回购式贴现临期票",
                "贴现融资",
                "三合一出票 → NES.007 (BC09 回购) → 单票调期",
                "合成已进入回购赎回窗口（开放日=昨日、截止日=明日）的回购式贴现票，随时可测 NES.008 赎回或逾期解押。",
                "250000.00",
                120
            ),
            presetMeta(
                PRESET_DUE_TOMORROW,
                "T-1 明日到期提示付款票",
                "到期清偿",
                "三合一出票 → 背书 → 单票时空机(T-1)",
                "不动全局营业日，直接把票据折叠为明日到期，方便立即发起提示付款、主动付款或测试日终前清退。",
                "150000.00",
                90
            ),
            presetMeta(
                PRESET_DISHONORED_RECOURSE,
                "已拒付待追索票（多前手）",
                "追索异常",
                "三合一出票 → 2手背书 → 调期当日到期 → NES.011 拒付(SU01)",
                "自动构造多前手责任链并在到期日触发真实拒付，立刻激活追索权连带责任地图（实战模式）与 NES.012 追索。",
                "180000.00",
                90
            ),
            presetMeta(
                PRESET_TRADE_READY,
                "转贴现 / 再贴现前置合规票",
                "票据交易",
                "银票三合一 → 商业银行 BC08 贴现（剩 120 天）",
                "合成由商业银行合法贴现持有、期限合规的银票，可直接进入转贴现对话报价或再贴现双屏审批台。",
                "1000000.00",
                120
            ),
            presetMeta(
                PRESET_BACK_ENDORSEMENT,
                "回头背书闭环票（回头票）",
                "追索异常",
                "三合一出票 → 多手背书 → ↺ 回流至出票人/承兑人/前手",
                "一键构造真实回头背书闭环（支持出票人回头、前手回头、承兑人回头与多次循环空转），立即触发回头票预警标记与《票据法》第69条追索受限提示。",
                "200000.00",
                90
            ),
            presetMeta(
                PRESET_CUSTOM_MULTI_SPLIT,
                "自定义多次拆包交易票（1~20次）",
                "流转拆包",
                "三合一出票 → N 次自定义拆包（背书 / 质押 / 贴现 / 混合）",
                "按自定义次数（如 10 次）对同一张可拆分电票连续发起背书拆包、质押拆包、贴现拆包或混合轮转拆包，支持母票剥洋葱与子票级联深拆两种拓扑。",
                "1000000.00",
                120
            )
        );

        List<Map<String, Object>> policies = Arrays.asList(
            optionMeta(
                POLICY_INTERNAL_BUILD_HANDOFF,
                "内场先造好 → 最后一步交外部（推荐）",
                "出票/承兑/背书等前置步骤由模拟器内置主体秒级跑完，零等待；仅最后一步把票交付给你的外部系统，适合外部未开发前置功能时使用。"
            ),
            optionMeta(
                POLICY_PROXY_AUTO_SIGN,
                "外部参与全流程，待签收时模拟器自动代签",
                "你的外部渠道直接作为出票/收票方参与前期流转，遇到需要外部签收的步骤时由模拟器自动代回 CIM.004 签收报文，无需手工配合。"
            ),
            optionMeta(
                POLICY_WAIT_REAL_EXTERNAL,
                "发给外部真实签收（超时可一键代签接管）",
                "流转到外部签收步骤时会向你的系统发出真实 CIM.003+CIM.025 下行并暂停，等你真实回复 CIM.004；如果外部未实现，随时可点按钮改为模拟器代签继续。"
            ),
            optionMeta(
                POLICY_INTERNAL_ONLY,
                "仅模拟器内场生成",
                "全程仅使用模拟器内置主体，不向任何外部系统发送 HTTP 回调，适合页面演示或快速造测试数据。"
            )
        );

        List<Map<String, Object>> syncModes = Arrays.asList(
            optionMeta(
                SYNC_STOP_BEFORE_LAST_SIGN,
                "停在最后一步，等你系统真签收",
                "前置步骤全部自动完成，最后一步交棒给外部系统时发出真实 CIM.003+CIM.025 并暂停，等你的系统亲手签收自然入库。"
            ),
            optionMeta(
                SYNC_FINAL_CIM025,
                "全流程直接跑完 + 补推终态通知（CIM.025）",
                "即使你的外部系统连签收接口都没开发，也会自动代签完结，并把含完整流转历史的 CIM.025 票据明细通知推给你的系统。"
            ),
            optionMeta(
                SYNC_SILENT_PROXY,
                "静默代签完结（不发中间推送）",
                "全程跳过中间过渡步骤的外部 HTTP 回调，直接在模拟器内完成合规状态流转，避免向尚未开发的外部接口报错。"
            )
        );

        List<BusinessInitiationAccount> allAccounts = businessInitiationService.accounts();
        Map<String, Boolean> activeChannelMap = new LinkedHashMap<String, Boolean>();
        for (com.finance.billsim.domain.BusinessChannelRecord ch : businessSubjectMapper.findChannels()) {
            activeChannelMap.put(ch.getChannelCode(), "ACTIVE".equals(ch.getChannelStatus()));
        }
        Map<String, EnterpriseSettlementAccountRecord> settlementByChannelTicket =
            preloadSettlementAccountIndex();
        Map<String, Map<String, Object>> externalChannels = new LinkedHashMap<String, Map<String, Object>>();
        for (BusinessInitiationAccount account : allAccounts) {
            if (account.isInternal()) {
                continue;
            }
            if (!Boolean.TRUE.equals(activeChannelMap.get(account.getChannelCode()))) {
                continue;
            }
            if (account.isEnterprise()
                && !settlementByChannelTicket.containsKey(
                    account.getChannelCode() + "|" + account.getParticipantCode()
                )) {
                continue;
            }
            Map<String, Object> ch = externalChannels.computeIfAbsent(
                account.getChannelCode(),
                code -> {
                    Map<String, Object> item = new LinkedHashMap<String, Object>();
                    item.put("channelCode", code);
                    item.put("enterprises", new ArrayList<Map<String, Object>>());
                    item.put("branches", new ArrayList<Map<String, Object>>());
                    return item;
                }
            );
            Map<String, Object> accView = new LinkedHashMap<String, Object>();
            accView.put("channelCode", account.getChannelCode());
            accView.put("participantCode", account.getParticipantCode());
            accView.put("displayName", account.getDisplayName());
            accView.put("socialCode", account.getSocialCode());
            accView.put("discountInvestor", account.isDiscountInvestor());
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> list = (List<Map<String, Object>>) ch.get(
                account.isEnterprise() ? "enterprises" : "branches"
            );
            list.add(accView);
        }
        List<Map<String, Object>> readyExternalChannels = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> ch : externalChannels.values()) {
            List<?> ents = (List<?>) ch.get("enterprises");
            List<?> brs = (List<?>) ch.get("branches");
            if (ents != null && !ents.isEmpty() && brs != null && !brs.isEmpty()) {
                readyExternalChannels.add(ch);
            }
        }

        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("businessDate", businessDateProvider.currentDate().toString());
        result.put("presets", presets);
        result.put("externalPolicies", policies);
        result.put("externalSyncModes", syncModes);
        result.put("backEndorseTypes", Arrays.asList(
            optionMeta(BACK_TYPE_DRAWER, "出票人回头（A→B→C→↺A）", "背书回流至原出票人，命中《票据法》第69条出票人回头（高危）"),
            optionMeta(BACK_TYPE_PRIOR, "前手 / 首手收款人回头（A→B→C→↺B）", "背书回流至原前手，闭环内后手丧失追索对象资格"),
            optionMeta(BACK_TYPE_ACCEPTOR, "承兑人回头（商票 AC02，B→…→↺承兑人）", "自动签发商票并回流至企业承兑人，到期发生债权债务混同"),
            optionMeta(BACK_TYPE_MULTI, "多次循环空转回头（2次以上闭环）", "连续多次在既有前手之间回流，生成多次循环回头红环星图")
        ));
        result.put("splitBusinessTypes", Arrays.asList(
            optionMeta(SPLIT_BIZ_MIXED, "混合轮转拆包（背书 → 质押 → 贴现）", "按背书拆包、质押拆包、贴现拆包循环交替拆出多类子票"),
            optionMeta(SPLIT_BIZ_ENDORSEMENT, "背书拆包（NES.006）", "全部轮次按背书转让逐笔拆出子票给不同企业"),
            optionMeta(SPLIT_BIZ_PLEDGE, "质押拆包（NES.009）", "全部轮次逐笔拆出子票并完成质押签收"),
            optionMeta(SPLIT_BIZ_DISCOUNT, "贴现拆包（NES.007 BC08）", "全部轮次逐笔拆出子票并向金融机构完成买断式贴现")
        ));
        result.put("splitModes", Arrays.asList(
            optionMeta(SPLIT_MODE_REMAINDER, "母票连续拆包（剥洋葱，推荐）", "每轮从母票剩余金额切出一笔，稳定支持背书/质押/贴现/混合连拆 1~20 次"),
            optionMeta(SPLIT_MODE_CASCADE, "子票级联深拆（多级血缘树）", "优先沿新拆出的可流通背书子票逐级继续往下拆，形成 N 层深度基因谱系")
        ));
        List<Map<String, Object>> allEnterprises = new ArrayList<Map<String, Object>>();
        List<Map<String, Object>> allBranches = new ArrayList<Map<String, Object>>();
        for (BusinessInitiationAccount account : allAccounts) {
            if (!Boolean.TRUE.equals(activeChannelMap.get(account.getChannelCode()))) {
                continue;
            }
            if (account.isEnterprise()
                && !account.isInternal()
                && !settlementByChannelTicket.containsKey(
                    account.getChannelCode() + "|" + account.getParticipantCode()
                )) {
                continue;
            }
            Map<String, Object> accView = new LinkedHashMap<String, Object>();
            accView.put("channelCode", account.getChannelCode());
            accView.put("participantCode", account.getParticipantCode());
            accView.put("displayName", account.getDisplayName());
            accView.put("socialCode", account.getSocialCode());
            accView.put("discountInvestor", account.isDiscountInvestor());
            accView.put("internal", account.isInternal());
            if (account.isEnterprise()) {
                allEnterprises.add(accView);
            } else {
                allBranches.add(accView);
            }
        }
        // 内场主体优先排前面，外部渠道排后面便于查找
        allEnterprises.sort((a, b) -> Boolean.compare(Boolean.TRUE.equals(b.get("internal")), Boolean.TRUE.equals(a.get("internal"))));
        allBranches.sort((a, b) -> Boolean.compare(Boolean.TRUE.equals(b.get("internal")), Boolean.TRUE.equals(a.get("internal"))));

        result.put("externalChannels", readyExternalChannels);
        result.put("allEnterprises", allEnterprises);
        result.put("allBranches", allBranches);
        result.put("composableStepTypes", Arrays.asList(
            optionMeta("ENDORSE", "连续背书转让 (NES.006)", "沿企业链连续背书 1~5 手，构建前手责任链"),
            optionMeta("SPLIT", "多次拆包交易 (1~20笔)", "支持纯背书/质押/贴现或混合轮转拆包，支持母票剥洋葱与级联深拆"),
            optionMeta("BACK_ENDORSE", "回头背书闭环 (↺第69条)", "支持出票人回头、前手回头、承兑人回头(AC02)与多次循环空转"),
            optionMeta("PLEDGE", "质押申请与签收 (NES.009)", "生成已质押待解押状态，可直接联调 NES.010 质押解除"),
            optionMeta("DISCOUNT_BUYOUT", "买断式贴现 (BC08)", "由金融机构买断持有；开启转贴现合规后可直接进入转贴现/再贴现"),
            optionMeta("DISCOUNT_REPO", "回购式贴现 (BC09)", "完成回购式贴现并自动用时空机打开赎回窗口"),
            optionMeta("TIME_WARP", "单票时空机调期", "不动全局营业日，直接折叠至明日到期(T-1)/今日到期(T=0)/已逾期"),
            optionMeta("DISHONOR", "到期拒付待追索 (NES.011)", "折叠当日到期并触发承兑人 SU01 拒付，激活追索权连带责任地图"),
            optionMeta("FREEZE", "司法冻结登记 (CIM.023)", "由承兑人发起司法冻结(ST01 → RS03)，自动触发 CIM.019 AR09 通知并验证风控拦截"),
            optionMeta("PLEDGE_RELEASE", "质押解除与签收 (NES.010)", "对已质押子票发起解质押并完成签收，恢复可流通状态")
        ));
        result.put("workstations", smartRoutingService == null
            ? Collections.emptyList()
            : smartRoutingService.snapshot("").get("workstations"));
        return result;
    }

    /**
     * 解析一句自然语言许愿造票文本为结构化组合配方预演。
     */
    public Map<String, Object> parseWish(String wishText) {
        if (wishParserService == null) {
            throw new BusinessValidationException("SCENARIO_WISH_PARSER_UNAVAILABLE", "自然语言解析服务未就绪");
        }
        return wishParserService.parseWish(wishText);
    }

    /**
     * 对自由组合造票请求进行预演（不落库、不发报文），返回合规联动提示与预计协议链。
     */
    public Map<String, Object> preview(ScenarioFactoryRequest rawRequest) {
        ScenarioFactoryRequest merged = mergeWishIfPresent(rawRequest, null);
        ScenarioFactoryRequest normalized = normalizeRequest(merged);
        if (wishParserService != null) {
            wishParserService.enrichMatchedParties(normalized, null);
            return wishParserService.previewRecipe(normalized, null);
        }
        Map<String, Object> fallback = new LinkedHashMap<String, Object>();
        fallback.put("request", normalized);
        return fallback;
    }

    /**
     * 启动一次场景造票编排任务（支持经典 10 大模板、自由组合 COMPOSABLE_RECIPE、自然语言 wishText、批量 quantity 与 dryRun 预演）。
     */
    public Map<String, Object> createAndRun(ScenarioFactoryRequest rawRequest) {
        List<String> wishAdjustments = new ArrayList<String>();
        ScenarioFactoryRequest effectiveRaw = mergeWishIfPresent(rawRequest, wishAdjustments);
        ScenarioFactoryRequest request = normalizeRequest(effectiveRaw);
        if (wishParserService != null) {
            wishParserService.enrichMatchedParties(request, wishAdjustments);
        }

        if (Boolean.TRUE.equals(request.getDryRun())) {
            Map<String, Object> preview = wishParserService != null
                ? wishParserService.previewRecipe(request, wishAdjustments)
                : new LinkedHashMap<String, Object>();
            preview.put("dryRun", true);
            preview.put("request", request);
            return preview;
        }

        int qty = request.getQuantity() == null ? 1 : Math.max(1, Math.min(20, request.getQuantity()));
        if (qty <= 1) {
            Map<String, Object> single = createSingleRun(request, null, 1, 1);
            if (!wishAdjustments.isEmpty()) {
                single.put("complianceAdjustments", wishAdjustments);
            }
            if (!blank(request.getWishText()) && wishParserService != null) {
                single.put("wishPreview", wishParserService.previewRecipe(request, wishAdjustments));
            }
            return single;
        }

        Map<String, Object> firstDetail = null;
        List<Map<String, Object>> batchRuns = new ArrayList<Map<String, Object>>();
        List<String> packageNos = new ArrayList<String>();
        for (int i = 1; i <= qty; i++) {
            Map<String, Object> detail = createSingleRun(request, null, i, qty);
            if (firstDetail == null) {
                firstDetail = detail;
            }
            ScenarioFactoryRunRecord runRec = (ScenarioFactoryRunRecord) detail.get("run");
            @SuppressWarnings("unchecked")
            List<BillRecord> bills = (List<BillRecord>) detail.get("bills");
            if (runRec != null && !blank(runRec.getPackageNo())) {
                packageNos.add(runRec.getPackageNo());
            }
            Map<String, Object> item = new LinkedHashMap<String, Object>();
            item.put("index", i);
            item.put("runId", runRec == null ? null : runRec.getId());
            item.put("runName", runRec == null ? null : runRec.getRunName());
            item.put("runStatus", runRec == null ? null : runRec.getRunStatus());
            item.put("packageNo", runRec == null ? null : runRec.getPackageNo());
            item.put("billCount", bills == null ? 0 : bills.size());
            item.put("bills", bills);
            batchRuns.add(item);
        }
        Map<String, Object> result = new LinkedHashMap<String, Object>(firstDetail);
        result.put("batchCount", qty);
        result.put("packageNos", packageNos);
        result.put("batchRuns", batchRuns);
        if (!wishAdjustments.isEmpty()) {
            result.put("complianceAdjustments", wishAdjustments);
        }
        if (!blank(request.getWishText()) && wishParserService != null) {
            result.put("wishPreview", wishParserService.previewRecipe(request, wishAdjustments));
        }
        return result;
    }

    private Map<String, Object> createSingleRun(
        ScenarioFactoryRequest request,
        String overrideRunName,
        int batchIndex,
        int batchTotal
    ) {
        long runId = sequenceSource.next("SCENARIO_RUN_ID");
        ScenarioFactoryRunRecord run = new ScenarioFactoryRunRecord();
        run.setId(runId);
        run.setPresetCode(request.getPresetCode());
        String baseName = !blank(overrideRunName)
            ? overrideRunName.trim()
            : (blank(request.getRunName()) ? defaultRunName(request) : request.getRunName().trim());
        run.setRunName(batchTotal > 1 ? baseName + " (" + batchIndex + "/" + batchTotal + ")" : baseName);
        run.setRunStatus("RUNNING");
        run.setExternalPolicy(request.getExternalPolicy());
        run.setExternalSyncMode(request.getExternalSyncMode());
        run.setTargetChannelCode(request.getTargetChannelCode());
        run.setClaimWorkstationId(request.getClaimWorkstationId());
        run.setTriggerSource(request.getTriggerSource());
        run.setRequestJson(toJson(request));
        scenarioFactoryMapper.insertRun(run);

        try {
            executePlan(run, request, false);
        } catch (RuntimeException exception) {
            run.setRunStatus("FAILED");
            run.setErrorMessage(truncate(exception.getMessage(), 480));
            scenarioFactoryMapper.updateRun(run);
            throw exception;
        }
        return getRunDetail(run.getId());
    }

    @SuppressWarnings("unchecked")
    private ScenarioFactoryRequest mergeWishIfPresent(ScenarioFactoryRequest raw, List<String> adjustmentsOut) {
        if (raw == null || blank(raw.getWishText()) || wishParserService == null) {
            return raw;
        }
        boolean hasExplicitPreset = !blank(raw.getPresetCode())
            && !PRESET_COMPOSABLE_RECIPE.equalsIgnoreCase(raw.getPresetCode().trim());
        boolean hasExplicitSteps = raw.getSteps() != null && !raw.getSteps().isEmpty();
        if (hasExplicitPreset || hasExplicitSteps) {
            return raw;
        }
        Map<String, Object> parsed = wishParserService.parseWish(raw.getWishText());
        ScenarioFactoryRequest base = (ScenarioFactoryRequest) parsed.get("request");
        if (adjustmentsOut != null && parsed.get("complianceAdjustments") instanceof List) {
            adjustmentsOut.addAll((List<String>) parsed.get("complianceAdjustments"));
        }
        // 允许调用方用显式字段覆盖许愿解析出的默认值（如额外指定外部渠道、工作站或张数）
        if (raw.getQuantity() != null) base.setQuantity(raw.getQuantity());
        if (!blank(raw.getRunName())) base.setRunName(raw.getRunName());
        if (!blank(raw.getBillType())) base.setBillType(raw.getBillType());
        if (raw.getAmount() != null) base.setAmount(raw.getAmount());
        if (!blank(raw.getSplitFlag())) base.setSplitFlag(raw.getSplitFlag());
        if (raw.getTenorDays() != null) base.setTenorDays(raw.getTenorDays());
        if (!blank(raw.getTargetChannelCode())) base.setTargetChannelCode(raw.getTargetChannelCode());
        if (!blank(raw.getTargetParticipantCode())) base.setTargetParticipantCode(raw.getTargetParticipantCode());
        if (!blank(raw.getExternalPolicy())) base.setExternalPolicy(raw.getExternalPolicy());
        if (!blank(raw.getExternalSyncMode())) base.setExternalSyncMode(raw.getExternalSyncMode());
        if (!blank(raw.getDrawerChannelCode())) base.setDrawerChannelCode(raw.getDrawerChannelCode());
        if (!blank(raw.getDrawerParticipantCode())) base.setDrawerParticipantCode(raw.getDrawerParticipantCode());
        if (!blank(raw.getDrawerKeyword())) base.setDrawerKeyword(raw.getDrawerKeyword());
        if (!blank(raw.getAcceptorChannelCode())) base.setAcceptorChannelCode(raw.getAcceptorChannelCode());
        if (!blank(raw.getAcceptorParticipantCode())) base.setAcceptorParticipantCode(raw.getAcceptorParticipantCode());
        if (!blank(raw.getAcceptorKeyword())) base.setAcceptorKeyword(raw.getAcceptorKeyword());
        if (!blank(raw.getPayeeChannelCode())) base.setPayeeChannelCode(raw.getPayeeChannelCode());
        if (!blank(raw.getPayeeParticipantCode())) base.setPayeeParticipantCode(raw.getPayeeParticipantCode());
        if (!blank(raw.getPayeeKeyword())) base.setPayeeKeyword(raw.getPayeeKeyword());
        if (raw.getClaimWorkstationId() != null) base.setClaimWorkstationId(raw.getClaimWorkstationId());
        if (!blank(raw.getTriggerSource())) base.setTriggerSource(raw.getTriggerSource());
        if (raw.getDryRun() != null) base.setDryRun(raw.getDryRun());
        if (raw.getDiscountRate() != null) base.setDiscountRate(raw.getDiscountRate());
        if (!blank(raw.getSettlementMode())) base.setSettlementMode(raw.getSettlementMode());
        return base;
    }

    /**
     * 当造票任务停在 {@code WAITING_EXTERNAL} 时，由模拟器代签接管（或识别外部已签收）并继续跑完剩余步骤。
     */
    public Map<String, Object> proxyContinue(Long runId) {
        ScenarioFactoryRunRecord run = scenarioFactoryMapper.findRunById(runId);
        if (run == null) {
            throw new BusinessValidationException("SCENARIO_RUN_NOT_FOUND", "造票任务不存在：" + runId);
        }
        if (!"WAITING_EXTERNAL".equals(run.getRunStatus())) {
            throw new BusinessValidationException(
                "SCENARIO_RUN_NOT_WAITING",
                "当前任务状态为 " + run.getRunStatus() + "，无需代签续跑"
            );
        }
        ScenarioFactoryRequest request = fromJson(run.getRequestJson(), ScenarioFactoryRequest.class);
        if (request == null) {
            throw new BusinessValidationException("SCENARIO_REQUEST_CORRUPT", "缺少原造票请求上下文");
        }
        List<ScenarioFactoryStepRecord> steps = scenarioFactoryMapper.findStepsByRunId(runId);
        ScenarioFactoryStepRecord waitingStep = null;
        for (ScenarioFactoryStepRecord step : steps) {
            if ("WAITING_EXTERNAL".equals(step.getStepStatus())) {
                waitingStep = step;
                break;
            }
        }
        if (waitingStep == null) {
            throw new BusinessValidationException("SCENARIO_WAITING_STEP_NOT_FOUND", "未找到等待外部签收的步骤");
        }

        run.setRunStatus("RUNNING");
        run.setErrorMessage(null);
        scenarioFactoryMapper.updateRun(run);

        try {
            long start = System.currentTimeMillis();
            if (waitingStep.getBusinessCaseId() != null && waitingStep.getMessageInstanceId() != null) {
                BusinessCaseRecord bc = businessMapper.findBusinessCaseById(waitingStep.getBusinessCaseId());
                MessageRecord appMsg = messageMapper.findById(waitingStep.getMessageInstanceId());
                if (bc != null && isWaitingStatus(bc.getBusinessStatus())) {
                    boolean suppressOutbox = SYNC_SILENT_PROXY.equals(request.getExternalSyncMode());
                    InboundResult proxyRes = proxySignBusinessCase(
                        run.getId(),
                        bc,
                        appMsg,
                        true,
                        suppressOutbox,
                        "[SCENARIO_PROXY_CONTINUE:runId=" + run.getId() + "]"
                    );
                    if ("REJECTED".equals(proxyRes.getStatus()) || "FAILED".equals(proxyRes.getStatus())) {
                        waitingStep.setStepStatus("FAILED");
                        waitingStep.setDetailMessage(truncate("代签失败：" + proxyRes.getResultMessage(), 480));
                        scenarioFactoryMapper.updateStep(waitingStep);
                        throw new BusinessValidationException(
                            "SCENARIO_PROXY_SIGN_FAILED",
                            "模拟器代签失败：" + proxyRes.getResultMessage()
                        );
                    }
                    waitingStep.setStepStatus("PROXY_SIGNED");
                    waitingStep.setProxySigned(1);
                    waitingStep.setDetailMessage(truncate(
                        "已由模拟器代签接管并完成签收：" + proxyRes.getResultMessage(),
                        480
                    ));
                } else {
                    waitingStep.setStepStatus("COMPLETED");
                    waitingStep.setDetailMessage("检测到外部渠道已完成真实签收，继续执行后续步骤");
                }
                waitingStep.setElapsedMs(
                    (waitingStep.getElapsedMs() == null ? 0L : waitingStep.getElapsedMs())
                        + (System.currentTimeMillis() - start)
                );
                scenarioFactoryMapper.updateStep(waitingStep);
            }
            // 将策略切换为代签加速续跑后续未完成步骤
            executePlan(run, request, true);
        } catch (RuntimeException exception) {
            run.setRunStatus("FAILED");
            run.setErrorMessage(truncate(exception.getMessage(), 480));
            scenarioFactoryMapper.updateRun(run);
            throw exception;
        }
        return getRunDetail(run.getId());
    }

    /**
     * 分页查询造票历史（支持状态、模板与票据包号片段模糊筛选）。
     */
    public Map<String, Object> listRuns(
        String runStatus,
        String presetCode,
        String packageNo,
        int page,
        int size
    ) {
        int safeSize = Math.max(1, Math.min(100, size));
        String safeStatus = blank(runStatus) ? null : runStatus.trim();
        String safePreset = blank(presetCode) ? null : presetCode.trim();
        String safePkgPattern = blank(packageNo) ? null : "%" + packageNo.trim() + "%";
        long total = scenarioFactoryMapper.countRuns(safeStatus, safePreset, safePkgPattern);
        int totalPages = total == 0 ? 1 : (int) ((total + safeSize - 1) / safeSize);
        int safePage = Math.max(0, Math.min(page, totalPages - 1));
        List<ScenarioFactoryRunRecord> rows = total == 0
            ? Collections.<ScenarioFactoryRunRecord>emptyList()
            : scenarioFactoryMapper.findRuns(
                safeStatus,
                safePreset,
                safePkgPattern,
                safePage * safeSize,
                safeSize
            );
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("content", rows);
        result.put("totalElements", total);
        result.put("totalPages", totalPages);
        result.put("page", safePage);
        result.put("size", safeSize);
        return result;
    }

    /**
     * 查询单次造票运行详情（含步骤列表、生成子票清单、认领信息）。
     */
    public Map<String, Object> getRunDetail(Long runId) {
        ScenarioFactoryRunRecord run = scenarioFactoryMapper.findRunById(runId);
        if (run == null) {
            throw new BusinessValidationException("SCENARIO_RUN_NOT_FOUND", "造票任务不存在：" + runId);
        }
        List<ScenarioFactoryStepRecord> steps = scenarioFactoryMapper.findStepsByRunId(runId);
        List<BillRecord> bills = blank(run.getPackageNo())
            ? Collections.emptyList()
            : scenarioFactoryMapper.findBillsByPackageNo(run.getPackageNo());
        if (backEndorsementDetectionService != null && !bills.isEmpty()) {
            backEndorsementDetectionService.enrichBills(bills);
        }
        List<DownlinkRouteRuleRecord> claims = (smartRoutingService == null || blank(run.getPackageNo()))
            ? Collections.emptyList()
            : smartRoutingService.findBillClaims(run.getPackageNo());

        Map<String, Object> detail = new LinkedHashMap<String, Object>();
        detail.put("run", run);
        detail.put("steps", steps);
        detail.put("bills", bills);
        detail.put("claims", claims);
        detail.put("summary", blank(run.getSummaryJson()) ? null : fromJson(run.getSummaryJson(), Map.class));
        return detail;
    }

    /**
     * 核心编排执行器（同时支持首次执行和从 WAITING_EXTERNAL 断点续跑）。
     */
    private void executePlan(
        ScenarioFactoryRunRecord run,
        ScenarioFactoryRequest request,
        boolean resumingFromWait
    ) {
        ParticipantRoster roster = resolveParticipants(request);
        List<ScenarioFactoryStepRecord> existingSteps = scenarioFactoryMapper.findStepsByRunId(run.getId());
        int nextOrder = existingSteps.size() + 1;

        String preset = request.getPresetCode();
        boolean externalInEarlySteps = roster.targetExternalEnterprise != null
            && (POLICY_PROXY_AUTO_SIGN.equals(request.getExternalPolicy())
                || POLICY_WAIT_REAL_EXTERNAL.equals(request.getExternalPolicy()));
        boolean handoffAtEnd = roster.targetExternalEnterprise != null
            && POLICY_INTERNAL_BUILD_HANDOFF.equals(request.getExternalPolicy());

        // 1. 出票 → 承兑 → 收票（若续跑时已有 packageNo，直接定位进度）
        BillRecord activeBill = null;
        if (!blank(run.getPackageNo())) {
            List<BillRecord> currentBills = scenarioFactoryMapper.findBillsByPackageNo(run.getPackageNo());
            if (!currentBills.isEmpty()) {
                activeBill = currentBills.get(currentBills.size() - 1);
            }
        }

        if (!hasFinishedStep(existingSteps, "ISSUE")) {
            BusinessInitiationAccount drawer = roster.drawer;
            BusinessInitiationAccount acceptor = roster.acceptor;
            BusinessInitiationAccount payee = externalInEarlySteps
                ? roster.targetExternalEnterprise
                : roster.internalPayee;

            LocalDate dueDate = businessDateProvider.currentDate().plusDays(
                request.getTenorDays() == null ? 90 : request.getTenorDays()
            );
            String splitFlag = "0".equals(request.getSplitFlag()) ? "0" : "1";
            StepExecutionResult issueRes = runBusinessStep(
                run,
                nextOrder++,
                "ISSUE",
                "出票信息登记 (NES.001)",
                drawer.getChannelCode(),
                drawer.getParticipantCode(),
                acceptor.getChannelCode(),
                "NES.001.001",
                (msgId, now) -> xmlBuilder.issue(
                    msgId,
                    now,
                    drawer.getChannelCode(),
                    drawer.getParticipantCode(),
                    acceptor.getChannelCode(),
                    acceptor.getParticipantCode(),
                    payee.getChannelCode(),
                    payee.getParticipantCode(),
                    request.getAmount(),
                    dueDate,
                    splitFlag,
                    "EM00",
                    request.getBillType()
                ),
                true,
                false,
                shouldSuppressIntermediateOutbox(request),
                false
            );
            String packageNo = extractPackageNo(issueRes.inboundResult.getResultMessage());
            if (blank(packageNo)) {
                throw new BusinessValidationException(
                    "SCENARIO_ISSUE_NO_PACKAGE",
                    "出票未返回 30 位票据包号：" + issueRes.inboundResult.getResultMessage()
                );
            }
            activeBill = businessMapper.findBillByPackageNo(packageNo);
            run.setPackageNo(packageNo);
            run.setRootBillId(activeBill.getId());
            scenarioFactoryMapper.updateRun(run);

            // 立刻自动认领票据包到发起者工作站（V64 智能分流）
            autoClaimWorkstationIfRequested(run, request, packageNo);
        } else {
            activeBill = businessMapper.findBillByPackageNo(run.getPackageNo());
        }

        if (!hasFinishedStep(existingSteps, "ACCEPTANCE")) {
            BillRecord billForAccept = businessMapper.findBillById(activeBill.getId());
            boolean waitHere = !resumingFromWait
                && POLICY_WAIT_REAL_EXTERNAL.equals(request.getExternalPolicy())
                && !properties.isInternalSimulatedTarget(billForAccept.getAcceptorChannelCode());
            StepExecutionResult accRes = runBusinessStep(
                run,
                nextOrder++,
                "ACCEPTANCE",
                "提示承兑 (NES.002)",
                billForAccept.getDrawerChannelCode(),
                billForAccept.getDrawerParticipantIdentifier(),
                billForAccept.getAcceptorChannelCode(),
                "NES.002.001",
                (msgId, now) -> xmlBuilder.acceptance(msgId, now, billForAccept),
                true,
                waitHere,
                !waitHere && shouldSuppressIntermediateOutbox(request),
                true
            );
            if (accRes.waitingExternal) {
                markRunWaitingExternal(run, "已发送提示承兑下行，等待外部渠道回复 CIM.004");
                return;
            }
        }

        if (!hasFinishedStep(existingSteps, "COLLECTION")) {
            BillRecord billForCollect = businessMapper.findBillById(activeBill.getId());
            boolean isExternalPayee = !properties.isInternalSimulatedTarget(billForCollect.getPayeeChannelCode());
            boolean isFinalStepForPreset = (PRESET_READY_SPLITTABLE.equals(preset)
                || (PRESET_COMPOSABLE_RECIPE.equals(preset)
                    && (request.getSteps() == null || request.getSteps().isEmpty())))
                && externalInEarlySteps;
            boolean waitHere = !resumingFromWait && isExternalPayee
                && (POLICY_WAIT_REAL_EXTERNAL.equals(request.getExternalPolicy())
                    || (isFinalStepForPreset && SYNC_STOP_BEFORE_LAST_SIGN.equals(request.getExternalSyncMode())));
            StepExecutionResult colRes = runBusinessStep(
                run,
                nextOrder++,
                "COLLECTION",
                "提示收票 (NES.003)",
                billForCollect.getDrawerChannelCode(),
                billForCollect.getDrawerParticipantIdentifier(),
                billForCollect.getPayeeChannelCode(),
                "NES.003.001",
                (msgId, now) -> xmlBuilder.collection(msgId, now, billForCollect),
                true,
                waitHere,
                !waitHere && shouldSuppressIntermediateOutbox(request),
                true
            );
            if (colRes.waitingExternal) {
                markRunWaitingExternal(run, "已发送提示收票下行，等待外部渠道回复 CIM.004");
                return;
            }
        }

        // 刷新当前主活跃票据（取最新处于有效状态的票）
        activeBill = findPreferredActiveBill(run.getPackageNo());

        // 2. 按不同预置模板推进后续真实业务链
        if (PRESET_SPLIT_MULTI_ENDORSE.equals(preset)) {
            nextOrder = runSplitAndMultiEndorse(
                run, request, roster, existingSteps, nextOrder, resumingFromWait, handoffAtEnd
            );
            if ("WAITING_EXTERNAL".equals(run.getRunStatus())) {
                return;
            }
        } else if (PRESET_PLEDGED_ACTIVE.equals(preset)) {
            if (handoffAtEnd && !hasFinishedStep(existingSteps, "HANDOFF_EXTERNAL")) {
                StepExecutionResult handoff = endorseToTarget(
                    run, request, activeBill, roster.targetExternalEnterprise,
                    nextOrder++, "HANDOFF_EXTERNAL", "交棒背书至外部渠道 (NES.006)",
                    false, resumingFromWait
                );
                if (handoff.waitingExternal) {
                    return;
                }
                activeBill = findBillHeldBy(run.getPackageNo(), roster.targetExternalEnterprise);
            }
            if (!hasFinishedStep(existingSteps, "PLEDGE")) {
                BillRecord billForPledge = activeBill;
                BusinessInitiationAccount pledgee = pickDistinctCounterparty(
                    roster.internalEnterprises,
                    billForPledge.getCurrentHolderChannelCode(),
                    billForPledge.getCurrentHolderParticipantIdentifier(),
                    roster.internalBranches
                );
                boolean waitHere = !resumingFromWait
                    && !properties.isInternalSimulatedTarget(pledgee.getChannelCode())
                    && POLICY_WAIT_REAL_EXTERNAL.equals(request.getExternalPolicy());
                StepExecutionResult pledgeRes = runBusinessStep(
                    run,
                    nextOrder++,
                    "PLEDGE",
                    "质押申请 (NES.009)",
                    billForPledge.getCurrentHolderChannelCode(),
                    billForPledge.getCurrentHolderParticipantIdentifier(),
                    pledgee.getChannelCode(),
                    "NES.009.001",
                    (msgId, now) -> xmlBuilder.pledge(
                        msgId, now, billForPledge,
                        billForPledge.getCurrentHolderChannelCode(),
                        billForPledge.getCurrentHolderParticipantIdentifier(),
                        pledgee.getChannelCode(),
                        pledgee.getParticipantCode(),
                        billForPledge.getFaceAmount(),
                        formatSubrange(billForPledge)
                    ),
                    true,
                    waitHere,
                    !waitHere && shouldSuppressIntermediateOutbox(request),
                    true
                );
                if (pledgeRes.waitingExternal) {
                    markRunWaitingExternal(run, "已发送质押下行，等待外部渠道签收");
                    return;
                }
            }
        } else if (PRESET_DISCOUNT_BUYOUT.equals(preset) || PRESET_TRADE_READY.equals(preset)) {
            if (handoffAtEnd && !hasFinishedStep(existingSteps, "HANDOFF_EXTERNAL")) {
                StepExecutionResult handoff = endorseToTarget(
                    run, request, activeBill, roster.targetExternalEnterprise,
                    nextOrder++, "HANDOFF_EXTERNAL", "交棒背书至外部渠道 (NES.006)",
                    false, resumingFromWait
                );
                if (handoff.waitingExternal) {
                    return;
                }
                activeBill = findBillHeldBy(run.getPackageNo(), roster.targetExternalEnterprise);
            }
            if (!hasFinishedStep(existingSteps, "DISCOUNT_BC08")) {
                BillRecord billForDiscount = activeBill;
                BusinessInitiationAccount investor = pickDiscountInvestor(
                    roster,
                    billForDiscount.getCurrentHolderChannelCode(),
                    billForDiscount.getCurrentHolderParticipantIdentifier(),
                    PRESET_TRADE_READY.equals(preset) && roster.targetExternalBranch != null
                        ? roster.targetExternalBranch
                        : null
                );
                BigDecimal rate = request.getDiscountRate() != null
                    ? request.getDiscountRate()
                    : DEFAULT_DISCOUNT_RATE;
                String setMode = "ST01".equalsIgnoreCase(request.getSettlementMode()) ? "ST01" : "ST02";
                boolean waitHere = !resumingFromWait
                    && !properties.isInternalSimulatedTarget(investor.getChannelCode())
                    && (POLICY_WAIT_REAL_EXTERNAL.equals(request.getExternalPolicy())
                        || SYNC_STOP_BEFORE_LAST_SIGN.equals(request.getExternalSyncMode()));
                StepExecutionResult discRes = runBusinessStep(
                    run,
                    nextOrder++,
                    "DISCOUNT_BC08",
                    "买断式贴现申请 (NES.007 BC08)",
                    billForDiscount.getCurrentHolderChannelCode(),
                    billForDiscount.getCurrentHolderParticipantIdentifier(),
                    investor.getChannelCode(),
                    "NES.007.001",
                    (msgId, now) -> xmlBuilder.discountWithCategory(
                        msgId, now, billForDiscount,
                        billForDiscount.getCurrentHolderChannelCode(),
                        billForDiscount.getCurrentHolderParticipantIdentifier(),
                        investor.getChannelCode(),
                        investor.getParticipantCode(),
                        rate,
                        billForDiscount.getFaceAmount(),
                        formatSubrange(billForDiscount),
                        "BC08",
                        null,
                        null,
                        setMode
                    ),
                    true,
                    waitHere,
                    !waitHere && shouldSuppressIntermediateOutbox(request),
                    true
                );
                if (discRes.waitingExternal) {
                    markRunWaitingExternal(run, "已发送买断式贴现下行，等待外部渠道签收");
                    return;
                }
            }
        } else if (PRESET_DISCOUNT_REPO_NEAR_DUE.equals(preset)) {
            if (handoffAtEnd && !hasFinishedStep(existingSteps, "HANDOFF_EXTERNAL")) {
                StepExecutionResult handoff = endorseToTarget(
                    run, request, activeBill, roster.targetExternalEnterprise,
                    nextOrder++, "HANDOFF_EXTERNAL", "交棒背书至外部渠道 (NES.006)",
                    false, resumingFromWait
                );
                if (handoff.waitingExternal) {
                    return;
                }
                activeBill = findBillHeldBy(run.getPackageNo(), roster.targetExternalEnterprise);
            }
            if (!hasFinishedStep(existingSteps, "DISCOUNT_BC09")) {
                BillRecord billForRepo = activeBill;
                BusinessInitiationAccount investor = pickDiscountInvestor(
                    roster,
                    billForRepo.getCurrentHolderChannelCode(),
                    billForRepo.getCurrentHolderParticipantIdentifier(),
                    null
                );
                BigDecimal rate = request.getDiscountRate() != null
                    ? request.getDiscountRate()
                    : DEFAULT_DISCOUNT_RATE;
                LocalDate today = businessDateProvider.currentDate();
                String setMode = "ST01".equalsIgnoreCase(request.getSettlementMode()) ? "ST01" : "ST02";
                runBusinessStep(
                    run,
                    nextOrder++,
                    "DISCOUNT_BC09",
                    "回购式贴现申请 (NES.007 BC09)",
                    billForRepo.getCurrentHolderChannelCode(),
                    billForRepo.getCurrentHolderParticipantIdentifier(),
                    investor.getChannelCode(),
                    "NES.007.001",
                    (msgId, now) -> xmlBuilder.discountWithCategory(
                        msgId, now, billForRepo,
                        billForRepo.getCurrentHolderChannelCode(),
                        billForRepo.getCurrentHolderParticipantIdentifier(),
                        investor.getChannelCode(),
                        investor.getParticipantCode(),
                        rate,
                        billForRepo.getFaceAmount(),
                        formatSubrange(billForRepo),
                        "BC09",
                        today.plusDays(1),
                        today.plusDays(30),
                        setMode
                    ),
                    true,
                    false,
                    shouldSuppressIntermediateOutbox(request),
                    true
                );
            }
            if (!hasFinishedStep(existingSteps, "TIME_WARP_REPO")) {
                SingleBillTimeWarpRequest warpReq = new SingleBillTimeWarpRequest();
                warpReq.setPackageNo(run.getPackageNo());
                warpReq.setMode("SET_DUE_OFFSET");
                warpReq.setDueOffsetDays(30);
                warpReq.setRepoOpenOffsetDays(-1);
                warpReq.setRepoDueOffsetDays(1);
                warpReq.setOperatorSource("SCENARIO_FACTORY");
                runTimeWarpStep(run, nextOrder++, "TIME_WARP_REPO", "单票时空机：打开回购赎回窗口（截止明日）", warpReq);
            }
        } else if (PRESET_DUE_TOMORROW.equals(preset)) {
            if (handoffAtEnd && !hasFinishedStep(existingSteps, "HANDOFF_EXTERNAL")) {
                StepExecutionResult handoff = endorseToTarget(
                    run, request, activeBill, roster.targetExternalEnterprise,
                    nextOrder++, "HANDOFF_EXTERNAL", "交棒背书至外部渠道 (NES.006)",
                    SYNC_STOP_BEFORE_LAST_SIGN.equals(request.getExternalSyncMode()), resumingFromWait
                );
                if (handoff.waitingExternal) {
                    return;
                }
            }
            if (!hasFinishedStep(existingSteps, "TIME_WARP_T1")) {
                SingleBillTimeWarpRequest warpReq = new SingleBillTimeWarpRequest();
                warpReq.setPackageNo(run.getPackageNo());
                warpReq.setMode("SET_DUE_OFFSET");
                warpReq.setDueOffsetDays(1);
                warpReq.setOperatorSource("SCENARIO_FACTORY");
                runTimeWarpStep(run, nextOrder++, "TIME_WARP_T1", "单票时空机：折叠到期日至明日 (T-1)", warpReq);
            }
        } else if (PRESET_DISHONORED_RECOURSE.equals(preset)) {
            int hops = Math.max(1, Math.min(3, request.getEndorseHops() == null ? 2 : request.getEndorseHops()));
            for (int hop = 1; hop <= hops; hop++) {
                String stepCode = "ENDORSE_" + hop;
                if (hasFinishedStep(existingSteps, stepCode)) {
                    activeBill = findPreferredActiveBill(run.getPackageNo());
                    continue;
                }
                boolean isLastHop = (hop == hops);
                BusinessInitiationAccount receiver = (isLastHop && handoffAtEnd)
                    ? roster.targetExternalEnterprise
                    : pickNextEndorsee(roster.internalEnterprises, activeBill, hop);
                StepExecutionResult endRes = endorseToTarget(
                    run, request, activeBill, receiver,
                    nextOrder++, stepCode,
                    isLastHop && handoffAtEnd
                        ? "第 " + hop + " 手背书交棒外部渠道 (NES.006)"
                        : "第 " + hop + " 手背书构建责任链 (NES.006)",
                    false, resumingFromWait
                );
                if (endRes.waitingExternal) {
                    return;
                }
                activeBill = findBillHeldBy(run.getPackageNo(), receiver);
            }
            if (!hasFinishedStep(existingSteps, "TIME_WARP_DUE_TODAY")) {
                SingleBillTimeWarpRequest warpReq = new SingleBillTimeWarpRequest();
                warpReq.setPackageNo(run.getPackageNo());
                warpReq.setMode("SET_DUE_OFFSET");
                warpReq.setDueOffsetDays(0);
                warpReq.setOperatorSource("SCENARIO_FACTORY");
                runTimeWarpStep(run, nextOrder++, "TIME_WARP_DUE_TODAY", "单票时空机：折叠到期日至今日 (T=0)", warpReq);
                activeBill = businessMapper.findBillById(activeBill.getId());
            }
            if (!hasFinishedStep(existingSteps, "PROMPT_PAYMENT_DISHONOR")) {
                BillRecord dueBill = businessMapper.findBillById(activeBill.getId());
                EnterpriseSettlementAccountRecord settlementAcct = resolveSettlementAccount(
                    dueBill.getCurrentHolderChannelCode(),
                    dueBill.getCurrentHolderParticipantIdentifier()
                );
                String acctName = settlementAcct != null ? settlementAcct.getAccountName() : "场景造票收款户";
                String acctNo = settlementAcct != null ? settlementAcct.getAccountNo() : "6222021001000001";
                String openBankId = settlementAcct != null
                    && !blank(settlementAcct.getOpenBankId())
                    && settlementAcct.getOpenBankId().trim().matches("[0-9]{1,9}")
                    ? settlementAcct.getOpenBankId().trim()
                    : resolveBranchCodeForChannel(dueBill.getCurrentHolderChannelCode());
                runBusinessStep(
                    run,
                    nextOrder++,
                    "PROMPT_PAYMENT_DISHONOR",
                    "到期提示付款并模拟拒付 (NES.011 → SU01)",
                    dueBill.getCurrentHolderChannelCode(),
                    dueBill.getCurrentHolderParticipantIdentifier(),
                    dueBill.getAcceptorChannelCode(),
                    "NES.011.001",
                    (msgId, now) -> xmlBuilder.promptPayment(
                        msgId,
                        now,
                        dueBill,
                        dueBill.getCurrentHolderChannelCode(),
                        dueBill.getCurrentHolderParticipantIdentifier(),
                        "ST01",
                        acctName,
                        acctNo,
                        openBankId
                    ),
                    false, // 强制拒付 SU01！
                    false,
                    shouldSuppressIntermediateOutbox(request),
                    true
                );
            }
        } else if (PRESET_READY_SPLITTABLE.equals(preset)) {
            if (handoffAtEnd && !hasFinishedStep(existingSteps, "HANDOFF_EXTERNAL")) {
                StepExecutionResult handoff = endorseToTarget(
                    run, request, activeBill, roster.targetExternalEnterprise,
                    nextOrder++, "HANDOFF_EXTERNAL", "交棒背书至外部渠道 (NES.006)",
                    SYNC_STOP_BEFORE_LAST_SIGN.equals(request.getExternalSyncMode()), resumingFromWait
                );
                if (handoff.waitingExternal) {
                    return;
                }
            }
        } else if (PRESET_BACK_ENDORSEMENT.equals(preset)) {
            nextOrder = runBackEndorsementLoop(
                run, request, roster, existingSteps, nextOrder, resumingFromWait, handoffAtEnd
            );
            if ("WAITING_EXTERNAL".equals(run.getRunStatus())) {
                return;
            }
        } else if (PRESET_CUSTOM_MULTI_SPLIT.equals(preset)) {
            nextOrder = runCustomMultiSplit(
                run, request, roster, existingSteps, nextOrder, resumingFromWait, handoffAtEnd
            );
            if ("WAITING_EXTERNAL".equals(run.getRunStatus())) {
                return;
            }
        } else if (PRESET_COMPOSABLE_RECIPE.equals(preset)) {
            nextOrder = runComposableRecipe(
                run, request, roster, existingSteps, nextOrder, resumingFromWait, handoffAtEnd
            );
            if ("WAITING_EXTERNAL".equals(run.getRunStatus())) {
                return;
            }
        }

        // 3. 终态补推全量 CIM.025.001（当配置了外部渠道且选择 SYNC_FINAL_CIM025 时）
        if (roster.targetExternalEnterprise != null
            && SYNC_FINAL_CIM025.equals(request.getExternalSyncMode())
            && !hasFinishedStep(existingSteps, "SYNC_FINAL_CIM025")) {
            BillRecord finalBill = findBillHeldBy(run.getPackageNo(), roster.targetExternalEnterprise);
            if (finalBill == null) {
                finalBill = findPreferredActiveBill(run.getPackageNo());
            }
            pushFinalCim025(run, nextOrder++, finalBill, roster.targetExternalEnterprise.getChannelCode());
        }

        // 4. 汇总产出并完结运行记录
        List<BillRecord> finalBills = scenarioFactoryMapper.findBillsByPackageNo(run.getPackageNo());
        Map<String, Object> summary = new LinkedHashMap<String, Object>();
        summary.put("packageNo", run.getPackageNo());
        summary.put("rootBillId", run.getRootBillId());
        summary.put("billCount", finalBills.size());
        summary.put("businessDate", businessDateProvider.currentDate().toString());
        summary.put("externalPolicy", request.getExternalPolicy());
        summary.put("externalSyncMode", request.getExternalSyncMode());
        summary.put("targetChannelCode", request.getTargetChannelCode());
        List<Map<String, Object>> billSummaries = new ArrayList<Map<String, Object>>();
        for (BillRecord b : finalBills) {
            Map<String, Object> bs = new LinkedHashMap<String, Object>();
            bs.put("billId", b.getId());
            bs.put("subrange", formatSubrange(b));
            bs.put("faceAmount", b.getFaceAmount());
            bs.put("billStatus", b.getBillStatus());
            bs.put("circulationFlag", b.getCirculationFlag());
            bs.put("holderChannel", b.getCurrentHolderChannelCode());
            bs.put("holderIdentifier", b.getCurrentHolderParticipantIdentifier());
            bs.put("dueDate", b.getDueDate() == null ? null : b.getDueDate().toString());
            billSummaries.add(bs);
        }
        summary.put("bills", billSummaries);

        run.setRunStatus("COMPLETED");
        run.setSummaryJson(toJson(summary));
        run.setErrorMessage(null);
        scenarioFactoryMapper.updateRun(run);
    }

    private int runSplitAndMultiEndorse(
        ScenarioFactoryRunRecord run,
        ScenarioFactoryRequest request,
        ParticipantRoster roster,
        List<ScenarioFactoryStepRecord> existingSteps,
        int nextOrder,
        boolean resumingFromWait,
        boolean handoffAtEnd
    ) {
        BillRecord rootBill = findPreferredActiveBill(run.getPackageNo());
        BigDecimal total = rootBill.getFaceAmount();
        BigDecimal firstSplit = resolveFirstSplitAmount(total, request.getSplitAmounts());

        BillRecord childA = null;
        if (!hasFinishedStep(existingSteps, "SPLIT_ENDORSE_1")) {
            BusinessInitiationAccount splitReceiver = pickNextEndorsee(roster.internalEnterprises, rootBill, 1);
            StepExecutionResult splitRes = runBusinessStep(
                run,
                nextOrder++,
                "SPLIT_ENDORSE_1",
                "拆包背书第 1 笔 (" + firstSplit.toPlainString() + " 元)",
                rootBill.getCurrentHolderChannelCode(),
                rootBill.getCurrentHolderParticipantIdentifier(),
                splitReceiver.getChannelCode(),
                "NES.006.001",
                (msgId, now) -> xmlBuilder.endorsement(
                    msgId, now, rootBill,
                    rootBill.getCurrentHolderChannelCode(),
                    rootBill.getCurrentHolderParticipantIdentifier(),
                    splitReceiver.getChannelCode(),
                    splitReceiver.getParticipantCode(),
                    firstSplit,
                    buildSplitSubrange(rootBill, firstSplit)
                ),
                true,
                false,
                shouldSuppressIntermediateOutbox(request),
                true
            );
            childA = findBillHeldBy(run.getPackageNo(), splitReceiver);
            if (childA != null) {
                splitRes.step.setTargetBillId(childA.getId());
                splitRes.step.setSubrangeText(formatSubrange(childA));
                scenarioFactoryMapper.updateStep(splitRes.step);
            }
        } else {
            List<BillRecord> all = scenarioFactoryMapper.findBillsByPackageNo(run.getPackageNo());
            for (BillRecord b : all) {
                if (b.getParentBillId() != null && "可流通".equals(b.getCirculationFlag())) {
                    childA = b;
                    break;
                }
            }
        }
        if (childA == null) {
            childA = findPreferredActiveBill(run.getPackageNo());
        }

        int extraHops = Math.max(1, Math.min(3, request.getEndorseHops() == null ? 2 : request.getEndorseHops())) - 1;
        BillRecord cursor = childA;
        for (int i = 1; i <= extraHops; i++) {
            String code = "CHILD_ENDORSE_" + i;
            if (hasFinishedStep(existingSteps, code)) {
                cursor = findPreferredActiveBill(run.getPackageNo());
                continue;
            }
            boolean isFinal = (i == extraHops);
            BusinessInitiationAccount nextReceiver = (isFinal && handoffAtEnd)
                ? roster.targetExternalEnterprise
                : pickNextEndorsee(roster.internalEnterprises, cursor, i + 1);
            boolean pauseAtLast = isFinal && handoffAtEnd
                && SYNC_STOP_BEFORE_LAST_SIGN.equals(request.getExternalSyncMode());
            StepExecutionResult hopRes = endorseToTarget(
                run, request, cursor, nextReceiver,
                nextOrder++, code,
                isFinal && handoffAtEnd
                    ? "子票第 " + (i + 1) + " 手背书交棒外部渠道 (NES.006)"
                    : "子票第 " + (i + 1) + " 手连续背书 (NES.006)",
                pauseAtLast, resumingFromWait
            );
            if (hopRes.waitingExternal) {
                return nextOrder;
            }
            cursor = findBillHeldBy(run.getPackageNo(), nextReceiver);
        }

        // 若 extraHops==0 且要求末尾交棒外部渠道，则将拆出子票交棒给外部
        if (extraHops == 0 && handoffAtEnd && !hasFinishedStep(existingSteps, "HANDOFF_EXTERNAL")) {
            endorseToTarget(
                run, request, cursor, roster.targetExternalEnterprise,
                nextOrder++, "HANDOFF_EXTERNAL", "拆包子票交棒外部渠道 (NES.006)",
                SYNC_STOP_BEFORE_LAST_SIGN.equals(request.getExternalSyncMode()), resumingFromWait
            );
        }
        return nextOrder;
    }

    /**
     * 编排回头背书闭环票：支持出票人回头、前手回头、承兑人回头（AC02）与多次循环回头。
     */
    private int runBackEndorsementLoop(
        ScenarioFactoryRunRecord run,
        ScenarioFactoryRequest request,
        ParticipantRoster roster,
        List<ScenarioFactoryStepRecord> existingSteps,
        int nextOrder,
        boolean resumingFromWait,
        boolean handoffAtEnd
    ) {
        BillRecord cursor = findPreferredActiveBill(run.getPackageNo());
        String loopType = blank(request.getBackEndorseType()) ? BACK_TYPE_DRAWER : request.getBackEndorseType();
        int requestedHops = request.getEndorseHops() == null
            ? 2
            : Math.max(1, Math.min(5, request.getEndorseHops()));

        BusinessInitiationAccount drawer = roster.drawer;
        BusinessInitiationAccount acceptor = roster.acceptor;
        BusinessInitiationAccount payee = findExactAccount(
            roster.internalEnterprises,
            cursor.getPayeeChannelCode(),
            cursor.getPayeeParticipantIdentifier()
        );
        if (payee == null) {
            payee = roster.internalPayee;
        }

        // 挑选可用于中转的其他企业（尽量与出票人、收款人、承兑人均不同）
        List<BusinessInitiationAccount> intermediates = new ArrayList<BusinessInitiationAccount>();
        for (BusinessInitiationAccount cand : roster.internalEnterprises) {
            if (sameAccountOrSoc(cand, drawer) || sameAccountOrSoc(cand, payee)) {
                continue;
            }
            if (BACK_TYPE_ACCEPTOR.equals(loopType) && sameAccountOrSoc(cand, acceptor)) {
                continue;
            }
            intermediates.add(cand);
        }

        List<BusinessInitiationAccount> targets = new ArrayList<BusinessInitiationAccount>();
        List<String> stepLabels = new ArrayList<String>();
        if (BACK_TYPE_PRIOR.equals(loopType)) {
            BusinessInitiationAccount relay = !intermediates.isEmpty() ? intermediates.get(0) : drawer;
            targets.add(relay);
            stepLabels.add("中转背书至第三方前手 (NES.006)");
            if (requestedHops >= 3 && intermediates.size() >= 2) {
                targets.add(intermediates.get(1));
                stepLabels.add("第 2 手中转背书延长闭环 (NES.006)");
            }
            targets.add(payee);
            stepLabels.add("↺ 回头背书回流至首手收款人/前手 (NES.006)");
        } else if (BACK_TYPE_ACCEPTOR.equals(loopType)) {
            BusinessInitiationAccount targetAcceptor = acceptor.isEnterprise() ? acceptor : drawer;
            if (requestedHops >= 2 && !intermediates.isEmpty()) {
                targets.add(intermediates.get(0));
                stepLabels.add("中转背书至流通前手 (NES.006)");
            }
            targets.add(targetAcceptor);
            stepLabels.add("↺ 回头背书回流至承兑人 (NES.006)");
        } else if (BACK_TYPE_MULTI.equals(loopType)) {
            BusinessInitiationAccount relay = !intermediates.isEmpty() ? intermediates.get(0) : null;
            if (relay != null) {
                targets.add(relay);
                stepLabels.add("第 1 手正常背书至中转企业 (NES.006)");
                targets.add(payee);
                stepLabels.add("↺ 第 1 次回头背书回流至首手收款人 (NES.006)");
                targets.add(relay);
                stepLabels.add("↺ 第 2 次循环背书回流至前手 (NES.006)");
                targets.add(drawer);
                stepLabels.add("↺ 第 3 次回头背书回流至原出票人 (NES.006)");
            } else {
                targets.add(drawer);
                stepLabels.add("↺ 第 1 次回头背书回流至出票人 (NES.006)");
                targets.add(payee);
                stepLabels.add("↺ 第 2 次循环背书回流至收款人 (NES.006)");
                targets.add(drawer);
                stepLabels.add("↺ 第 3 次回头背书回流至出票人 (NES.006)");
            }
        } else {
            // DRAWER_RETURN（默认）
            int extraMid = Math.max(0, Math.min(requestedHops - 1, intermediates.size()));
            for (int i = 0; i < extraMid; i++) {
                targets.add(intermediates.get(i));
                stepLabels.add("第 " + (i + 1) + " 手背书流转至中间企业 (NES.006)");
            }
            targets.add(drawer);
            stepLabels.add("↺ 回头背书回流至原出票人 (NES.006)");
        }

        for (int i = 0; i < targets.size(); i++) {
            String stepCode = "BACK_ENDORSE_" + (i + 1);
            BusinessInitiationAccount nextReceiver = targets.get(i);
            if (hasFinishedStep(existingSteps, stepCode)) {
                BillRecord refreshed = findBillHeldBy(run.getPackageNo(), nextReceiver);
                if (refreshed != null) {
                    cursor = refreshed;
                }
                continue;
            }
            // 防呆：避免当前持票人与下一接收方同账户或同社会信用代码
            if (sameAccount(nextReceiver, cursor.getCurrentHolderChannelCode(), cursor.getCurrentHolderParticipantIdentifier())) {
                continue;
            }
            StepExecutionResult res = endorseToTarget(
                run,
                request,
                cursor,
                nextReceiver,
                nextOrder++,
                stepCode,
                stepLabels.get(i),
                false,
                resumingFromWait
            );
            if (res.waitingExternal) {
                return nextOrder;
            }
            BillRecord nextBill = findBillHeldBy(run.getPackageNo(), nextReceiver);
            if (nextBill != null) {
                cursor = nextBill;
            }
        }

        if (handoffAtEnd && !hasFinishedStep(existingSteps, "HANDOFF_EXTERNAL")
            && !sameAccount(roster.targetExternalEnterprise, cursor.getCurrentHolderChannelCode(), cursor.getCurrentHolderParticipantIdentifier())) {
            endorseToTarget(
                run,
                request,
                cursor,
                roster.targetExternalEnterprise,
                nextOrder++,
                "HANDOFF_EXTERNAL",
                "回头票闭环后交棒外部渠道 (NES.006)",
                SYNC_STOP_BEFORE_LAST_SIGN.equals(request.getExternalSyncMode()),
                resumingFromWait
            );
        }
        return nextOrder;
    }

    /**
     * 编排自定义多次拆包交易票：支持 1~20 次连续拆包（背书/质押/贴现/混合）及母票连续拆包/子票级联深拆两种拓扑。
     */
    private int runCustomMultiSplit(
        ScenarioFactoryRunRecord run,
        ScenarioFactoryRequest request,
        ParticipantRoster roster,
        List<ScenarioFactoryStepRecord> existingSteps,
        int nextOrder,
        boolean resumingFromWait,
        boolean handoffAtEnd
    ) {
        int totalSplits = request.getSplitCount() == null
            ? 10
            : Math.max(1, Math.min(20, request.getSplitCount()));
        String splitBiz = blank(request.getSplitBusinessType()) ? SPLIT_BIZ_MIXED : request.getSplitBusinessType();
        String splitMode = blank(request.getSplitMode()) ? SPLIT_MODE_REMAINDER : request.getSplitMode();
        BigDecimal rate = request.getDiscountRate() != null ? request.getDiscountRate() : DEFAULT_DISCOUNT_RATE;
        String setMode = "ST01".equalsIgnoreCase(request.getSettlementMode()) ? "ST01" : "ST02";

        BillRecord initialRoot = businessMapper.findBillById(run.getRootBillId());
        BigDecimal cleanSlice = computeCleanSplitSlice(initialRoot.getFaceAmount(), totalSplits);
        Long cascadeBillId = run.getRootBillId();

        for (int idx = 1; idx <= totalSplits; idx++) {
            String stepCode = "CUSTOM_SPLIT_" + idx;
            String op = resolveSplitOperationForRound(idx, splitBiz, request.getSplitOperations());
            if (hasFinishedStep(existingSteps, stepCode)) {
                continue;
            }

            int remainingAfter = totalSplits - idx;
            BillRecord remainderBill = businessMapper.findBillById(run.getRootBillId());
            BillRecord sourceBill = remainderBill;
            boolean usingCascade = false;
            if (SPLIT_MODE_CASCADE.equals(splitMode) && cascadeBillId != null) {
                BillRecord cand = businessMapper.findBillById(cascadeBillId);
                BigDecimal minRequired = MIN_UNIT.multiply(BigDecimal.valueOf(remainingAfter + 2L));
                if (cand != null
                    && "已收票".equals(cand.getBillStatus())
                    && "可流通".equals(cand.getCirculationFlag())
                    && cand.getFaceAmount() != null
                    && cand.getFaceAmount().compareTo(minRequired) >= 0) {
                    sourceBill = cand;
                    usingCascade = true;
                }
            }
            if (sourceBill == null || !"可流通".equals(sourceBill.getCirculationFlag())) {
                sourceBill = findLargestCirculatableBill(run.getPackageNo());
            }
            if (sourceBill == null) {
                throw new BusinessValidationException(
                    "SCENARIO_NO_SPLITTABLE_BILL",
                    "第 " + idx + " 次拆包时未找到可流通且有余额的票据"
                );
            }

            BigDecimal splitAmount = computeRoundSplitAmount(
                sourceBill.getFaceAmount(),
                cleanSlice,
                idx,
                remainingAfter,
                usingCascade && SPLIT_BIZ_ENDORSEMENT.equals(op) && remainingAfter > 0,
                request.getSplitAmounts()
            );

            java.util.Set<Long> beforeIds = collectBillIds(run.getPackageNo());
            final BillRecord targetSource = sourceBill;
            final BigDecimal effectiveAmt = splitAmount;
            final String subrange = buildSplitSubrange(targetSource, effectiveAmt);
            StepExecutionResult stepRes;

            if (SPLIT_BIZ_PLEDGE.equals(op)) {
                BusinessInitiationAccount pledgee = pickDistinctCounterparty(
                    roster.internalEnterprises,
                    targetSource.getCurrentHolderChannelCode(),
                    targetSource.getCurrentHolderParticipantIdentifier(),
                    roster.internalBranches
                );
                stepRes = runBusinessStep(
                    run,
                    nextOrder++,
                    stepCode,
                    "第 " + idx + "/" + totalSplits + " 次质押拆包 (" + effectiveAmt.toPlainString() + " 元)",
                    targetSource.getCurrentHolderChannelCode(),
                    targetSource.getCurrentHolderParticipantIdentifier(),
                    pledgee.getChannelCode(),
                    "NES.009.001",
                    (msgId, now) -> xmlBuilder.pledge(
                        msgId, now, targetSource,
                        targetSource.getCurrentHolderChannelCode(),
                        targetSource.getCurrentHolderParticipantIdentifier(),
                        pledgee.getChannelCode(),
                        pledgee.getParticipantCode(),
                        effectiveAmt,
                        subrange
                    ),
                    true,
                    false,
                    shouldSuppressIntermediateOutbox(request),
                    true
                );
            } else if (SPLIT_BIZ_DISCOUNT.equals(op)) {
                BusinessInitiationAccount investor = pickDiscountInvestor(
                    roster,
                    targetSource.getCurrentHolderChannelCode(),
                    targetSource.getCurrentHolderParticipantIdentifier(),
                    null
                );
                stepRes = runBusinessStep(
                    run,
                    nextOrder++,
                    stepCode,
                    "第 " + idx + "/" + totalSplits + " 次贴现拆包 (" + effectiveAmt.toPlainString() + " 元)",
                    targetSource.getCurrentHolderChannelCode(),
                    targetSource.getCurrentHolderParticipantIdentifier(),
                    investor.getChannelCode(),
                    "NES.007.001",
                    (msgId, now) -> xmlBuilder.discountWithCategory(
                        msgId, now, targetSource,
                        targetSource.getCurrentHolderChannelCode(),
                        targetSource.getCurrentHolderParticipantIdentifier(),
                        investor.getChannelCode(),
                        investor.getParticipantCode(),
                        rate,
                        effectiveAmt,
                        subrange,
                        "BC08",
                        null,
                        null,
                        setMode
                    ),
                    true,
                    false,
                    shouldSuppressIntermediateOutbox(request),
                    true
                );
            } else {
                BusinessInitiationAccount endorsee = pickNextEndorsee(roster.internalEnterprises, targetSource, idx);
                stepRes = runBusinessStep(
                    run,
                    nextOrder++,
                    stepCode,
                    "第 " + idx + "/" + totalSplits + " 次背书拆包 (" + effectiveAmt.toPlainString() + " 元)",
                    targetSource.getCurrentHolderChannelCode(),
                    targetSource.getCurrentHolderParticipantIdentifier(),
                    endorsee.getChannelCode(),
                    "NES.006.001",
                    (msgId, now) -> xmlBuilder.endorsement(
                        msgId, now, targetSource,
                        targetSource.getCurrentHolderChannelCode(),
                        targetSource.getCurrentHolderParticipantIdentifier(),
                        endorsee.getChannelCode(),
                        endorsee.getParticipantCode(),
                        effectiveAmt,
                        subrange
                    ),
                    true,
                    false,
                    shouldSuppressIntermediateOutbox(request),
                    true
                );
            }

            BillRecord child = findNewlyCreatedBill(run.getPackageNo(), beforeIds);
            if (child != null) {
                stepRes.step.setTargetBillId(child.getId());
                stepRes.step.setSubrangeText(formatSubrange(child));
                scenarioFactoryMapper.updateStep(stepRes.step);
                if (SPLIT_MODE_CASCADE.equals(splitMode) && SPLIT_BIZ_ENDORSEMENT.equals(op)) {
                    cascadeBillId = child.getId();
                }
            }
        }

        if (handoffAtEnd && !hasFinishedStep(existingSteps, "HANDOFF_EXTERNAL")) {
            BillRecord handoffBill = findLargestCirculatableBill(run.getPackageNo());
            if (handoffBill != null
                && !sameAccount(roster.targetExternalEnterprise, handoffBill.getCurrentHolderChannelCode(), handoffBill.getCurrentHolderParticipantIdentifier())) {
                endorseToTarget(
                    run,
                    request,
                    handoffBill,
                    roster.targetExternalEnterprise,
                    nextOrder++,
                    "HANDOFF_EXTERNAL",
                    "多次拆包后剩余票据交棒外部渠道 (NES.006)",
                    SYNC_STOP_BEFORE_LAST_SIGN.equals(request.getExternalSyncMode()),
                    resumingFromWait
                );
            }
        }
        return nextOrder;
    }

    /**
     * 自由组合式配方有序编排执行器：严格按 {@code request.getSteps()} 顺序通过真实 CPES 协议逐步推进。
     */
    private int runComposableRecipe(
        ScenarioFactoryRunRecord run,
        ScenarioFactoryRequest request,
        ParticipantRoster roster,
        List<ScenarioFactoryStepRecord> existingSteps,
        int nextOrder,
        boolean resumingFromWait,
        boolean handoffAtEnd
    ) {
        List<ScenarioRecipeStep> recipeSteps = request.getSteps() == null
            ? Collections.<ScenarioRecipeStep>emptyList()
            : request.getSteps();
        boolean handoffDone = hasFinishedStep(existingSteps, "HANDOFF_EXTERNAL");
        boolean warpedToTodayOrPast = false;

        for (int idx = 0; idx < recipeSteps.size(); idx++) {
            ScenarioRecipeStep step = recipeSteps.get(idx);
            String st = ScenarioWishParserService.normalizeStepType(step.getStepType());
            String prefix = "RECIPE_" + (idx + 1) + "_";

            // 质押/贴现/拒付等终态类环节前，若配置了内场造好交棒外部，先把票交棒给外部企业，使外部企业成为业务发起/持票方
            if (handoffAtEnd && !handoffDone
                && ("PLEDGE".equals(st) || "DISCOUNT_BUYOUT".equals(st)
                    || "DISCOUNT_REPO".equals(st) || "DISHONOR".equals(st))) {
                BillRecord toHandoff = findLargestCirculatableBill(run.getPackageNo());
                if (toHandoff != null
                    && !sameAccount(roster.targetExternalEnterprise, toHandoff.getCurrentHolderChannelCode(), toHandoff.getCurrentHolderParticipantIdentifier())) {
                    StepExecutionResult handoff = endorseToTarget(
                        run, request, toHandoff, roster.targetExternalEnterprise,
                        nextOrder++, "HANDOFF_EXTERNAL", "交棒背书至外部渠道 (NES.006)",
                        false, resumingFromWait
                    );
                    if (handoff.waitingExternal) {
                        return nextOrder;
                    }
                    handoffDone = true;
                }
            }

            if ("ENDORSE".equals(st)) {
                int hops = step.getHops() == null ? 2 : Math.max(1, Math.min(5, step.getHops()));
                BillRecord cursor = findPreferredCirculatableBill(run.getPackageNo(), run.getRootBillId());
                if (cursor == null) {
                    throw new BusinessValidationException("SCENARIO_NO_CIRCULATABLE_BILL", "执行连续背书时未找到可流通票据，请检查步骤顺序");
                }
                final Long trackedBillId = cursor.getId();
                for (int hop = 1; hop <= hops; hop++) {
                    String stepCode = prefix + "ENDORSE_" + hop;
                    if (hasFinishedStep(existingSteps, stepCode)) {
                        cursor = businessMapper.findBillById(trackedBillId);
                        continue;
                    }
                    BusinessInitiationAccount nextReceiver = pickNextEndorsee(roster.internalEnterprises, cursor, hop);
                    StepExecutionResult res = endorseToTarget(
                        run, request, cursor, nextReceiver,
                        nextOrder++, stepCode,
                        "第 " + hop + "/" + hops + " 手连续背书转让 (NES.006)",
                        false, resumingFromWait
                    );
                    if (res.waitingExternal) {
                        return nextOrder;
                    }
                    cursor = businessMapper.findBillById(trackedBillId);
                }
            } else if ("BACK_ENDORSE".equals(st)) {
                BillRecord cursor = findPreferredCirculatableBill(run.getPackageNo(), run.getRootBillId());
                if (cursor == null) {
                    throw new BusinessValidationException("SCENARIO_NO_CIRCULATABLE_BILL", "执行回头背书时未找到可流通票据，请检查步骤顺序");
                }
                final Long trackedBillId = cursor.getId();
                String loopType = blank(step.getBackEndorseType()) ? BACK_TYPE_DRAWER : step.getBackEndorseType().trim().toUpperCase(Locale.ROOT);
                int requestedHops = step.getHops() == null ? 2 : Math.max(1, Math.min(5, step.getHops()));
                BusinessInitiationAccount drawer = roster.drawer;
                BusinessInitiationAccount acceptor = roster.acceptor;
                BusinessInitiationAccount payee = findExactAccount(
                    roster.internalEnterprises,
                    cursor.getPayeeChannelCode(),
                    cursor.getPayeeParticipantIdentifier()
                );
                if (payee == null) {
                    payee = roster.internalPayee;
                }
                List<BusinessInitiationAccount> intermediates = new ArrayList<BusinessInitiationAccount>();
                for (BusinessInitiationAccount cand : roster.internalEnterprises) {
                    if (sameAccountOrSoc(cand, drawer) || sameAccountOrSoc(cand, payee)) {
                        continue;
                    }
                    if (BACK_TYPE_ACCEPTOR.equals(loopType) && sameAccountOrSoc(cand, acceptor)) {
                        continue;
                    }
                    intermediates.add(cand);
                }
                List<BusinessInitiationAccount> targets = new ArrayList<BusinessInitiationAccount>();
                List<String> labels = new ArrayList<String>();
                if (BACK_TYPE_PRIOR.equals(loopType)) {
                    if (sameAccount(payee, cursor.getCurrentHolderChannelCode(), cursor.getCurrentHolderParticipantIdentifier())) {
                        BusinessInitiationAccount relay = !intermediates.isEmpty() ? intermediates.get(0) : drawer;
                        targets.add(relay);
                        labels.add("中转背书至第三方前手 (NES.006)");
                    }
                    targets.add(payee);
                    labels.add("↺ 回头背书回流至首手收款人/前手 (NES.006)");
                } else if (BACK_TYPE_ACCEPTOR.equals(loopType)) {
                    BusinessInitiationAccount targetAcceptor = acceptor.isEnterprise() ? acceptor : drawer;
                    if (sameAccount(targetAcceptor, cursor.getCurrentHolderChannelCode(), cursor.getCurrentHolderParticipantIdentifier())
                        && !intermediates.isEmpty()) {
                        targets.add(intermediates.get(0));
                        labels.add("中转背书至流通前手 (NES.006)");
                    } else if (requestedHops >= 2 && !intermediates.isEmpty()
                        && sameAccount(payee, cursor.getCurrentHolderChannelCode(), cursor.getCurrentHolderParticipantIdentifier())) {
                        targets.add(intermediates.get(0));
                        labels.add("中转背书至流通前手 (NES.006)");
                    }
                    targets.add(targetAcceptor);
                    labels.add("↺ 回头背书回流至承兑人 (NES.006)");
                } else if (BACK_TYPE_MULTI.equals(loopType)) {
                    BusinessInitiationAccount relay = !intermediates.isEmpty() ? intermediates.get(0) : null;
                    if (relay != null) {
                        if (!sameAccount(relay, cursor.getCurrentHolderChannelCode(), cursor.getCurrentHolderParticipantIdentifier())) {
                            targets.add(relay);
                            labels.add("第 1 手中转背书 (NES.006)");
                        }
                        targets.add(payee);
                        labels.add("↺ 第 1 次回头背书回流至首手收款人 (NES.006)");
                        targets.add(relay);
                        labels.add("↺ 第 2 次循环背书回流至前手 (NES.006)");
                        targets.add(drawer);
                        labels.add("↺ 第 3 次回头背书回流至原出票人 (NES.006)");
                    } else {
                        if (!sameAccount(drawer, cursor.getCurrentHolderChannelCode(), cursor.getCurrentHolderParticipantIdentifier())) {
                            targets.add(drawer);
                            labels.add("↺ 第 1 次回头背书回流至出票人 (NES.006)");
                        }
                        targets.add(payee);
                        labels.add("↺ 第 2 次循环背书回流至收款人 (NES.006)");
                        targets.add(drawer);
                        labels.add("↺ 第 3 次回头背书回流至出票人 (NES.006)");
                    }
                } else {
                    if (sameAccount(drawer, cursor.getCurrentHolderChannelCode(), cursor.getCurrentHolderParticipantIdentifier())) {
                        BusinessInitiationAccount relay = !intermediates.isEmpty() ? intermediates.get(0) : payee;
                        targets.add(relay);
                        labels.add("中转背书离场 (NES.006)");
                    } else {
                        int extraMid = Math.max(0, Math.min(requestedHops - 1, intermediates.size()));
                        for (int m = 0; m < extraMid; m++) {
                            if (!sameAccount(intermediates.get(m), cursor.getCurrentHolderChannelCode(), cursor.getCurrentHolderParticipantIdentifier())) {
                                targets.add(intermediates.get(m));
                                labels.add("中转背书至中间企业 (NES.006)");
                            }
                        }
                    }
                    targets.add(drawer);
                    labels.add("↺ 回头背书回流至原出票人 (NES.006)");
                }
                for (int t = 0; t < targets.size(); t++) {
                    String stepCode = prefix + "BACK_" + (t + 1);
                    BusinessInitiationAccount receiver = targets.get(t);
                    if (hasFinishedStep(existingSteps, stepCode)) {
                        cursor = businessMapper.findBillById(trackedBillId);
                        continue;
                    }
                    if (sameAccount(receiver, cursor.getCurrentHolderChannelCode(), cursor.getCurrentHolderParticipantIdentifier())) {
                        continue;
                    }
                    StepExecutionResult res = endorseToTarget(
                        run, request, cursor, receiver,
                        nextOrder++, stepCode, labels.get(t),
                        false, resumingFromWait
                    );
                    if (res.waitingExternal) {
                        return nextOrder;
                    }
                    // 关键：整张子票背书不会更换 bill_id，必须按原 trackedBillId 刷新，避免误跳到其他拆分子票！
                    cursor = businessMapper.findBillById(trackedBillId);
                }
            } else if ("SPLIT".equals(st)) {
                int totalSplits = step.getSplitCount() == null ? 3 : Math.max(1, Math.min(20, step.getSplitCount()));
                String splitBiz = blank(step.getSplitBusinessType()) ? SPLIT_BIZ_MIXED : step.getSplitBusinessType().trim().toUpperCase(Locale.ROOT);
                String splitMode = blank(step.getSplitMode()) ? SPLIT_MODE_REMAINDER : step.getSplitMode().trim().toUpperCase(Locale.ROOT);
                BigDecimal rate = step.getDiscountRate() != null
                    ? step.getDiscountRate()
                    : (request.getDiscountRate() != null ? request.getDiscountRate() : DEFAULT_DISCOUNT_RATE);
                String setMode = "ST01".equalsIgnoreCase(step.getSettlementMode())
                    || "ST01".equalsIgnoreCase(request.getSettlementMode()) ? "ST01" : "ST02";

                BillRecord baseSource = findLargestCirculatableBill(run.getPackageNo());
                if (baseSource == null) {
                    throw new BusinessValidationException("SCENARIO_NO_SPLITTABLE_BILL", "执行拆包时未找到可流通且有余额的票据");
                }
                BigDecimal cleanSlice = computeCleanSplitSlice(baseSource.getFaceAmount(), totalSplits);
                Long cascadeBillId = baseSource.getId();
                Long remainderBillId = baseSource.getId();

                for (int r = 1; r <= totalSplits; r++) {
                    String stepCode = prefix + "SPLIT_" + r;
                    String op = resolveSplitOperationForRound(r, splitBiz, step.getSplitOperations());
                    if (hasFinishedStep(existingSteps, stepCode)) {
                        continue;
                    }
                    int remainingAfter = totalSplits - r;
                    BillRecord sourceBill = businessMapper.findBillById(remainderBillId);
                    boolean usingCascade = false;
                    if (SPLIT_MODE_CASCADE.equals(splitMode) && cascadeBillId != null) {
                        BillRecord cand = businessMapper.findBillById(cascadeBillId);
                        BigDecimal minRequired = MIN_UNIT.multiply(BigDecimal.valueOf(remainingAfter + 2L));
                        if (cand != null
                            && "已收票".equals(cand.getBillStatus())
                            && "可流通".equals(cand.getCirculationFlag())
                            && cand.getFaceAmount() != null
                            && cand.getFaceAmount().compareTo(minRequired) >= 0) {
                            sourceBill = cand;
                            usingCascade = true;
                        }
                    }
                    if (sourceBill == null || !"可流通".equals(sourceBill.getCirculationFlag())) {
                        sourceBill = findLargestCirculatableBill(run.getPackageNo());
                    }
                    if (sourceBill == null) {
                        throw new BusinessValidationException("SCENARIO_NO_SPLITTABLE_BILL", "第 " + r + " 次拆包时未找到可流通票据");
                    }
                    BigDecimal splitAmount = computeRoundSplitAmount(
                        sourceBill.getFaceAmount(),
                        cleanSlice,
                        r,
                        remainingAfter,
                        usingCascade && SPLIT_BIZ_ENDORSEMENT.equals(op) && remainingAfter > 0,
                        step.getSplitAmounts()
                    );
                    java.util.Set<Long> beforeIds = collectBillIds(run.getPackageNo());
                    final BillRecord targetSource = sourceBill;
                    final BigDecimal effectiveAmt = splitAmount;
                    final String subrange = buildSplitSubrange(targetSource, effectiveAmt);
                    StepExecutionResult stepRes;
                    if (SPLIT_BIZ_PLEDGE.equals(op)) {
                        BusinessInitiationAccount pledgee = pickDistinctCounterparty(
                            roster.internalEnterprises,
                            targetSource.getCurrentHolderChannelCode(),
                            targetSource.getCurrentHolderParticipantIdentifier(),
                            roster.internalBranches
                        );
                        stepRes = runBusinessStep(
                            run, nextOrder++, stepCode,
                            "第 " + r + "/" + totalSplits + " 次质押拆包 (" + effectiveAmt.toPlainString() + " 元)",
                            targetSource.getCurrentHolderChannelCode(),
                            targetSource.getCurrentHolderParticipantIdentifier(),
                            pledgee.getChannelCode(),
                            "NES.009.001",
                            (msgId, now) -> xmlBuilder.pledge(
                                msgId, now, targetSource,
                                targetSource.getCurrentHolderChannelCode(),
                                targetSource.getCurrentHolderParticipantIdentifier(),
                                pledgee.getChannelCode(),
                                pledgee.getParticipantCode(),
                                effectiveAmt, subrange
                            ),
                            true, false, shouldSuppressIntermediateOutbox(request), true
                        );
                    } else if (SPLIT_BIZ_DISCOUNT.equals(op)) {
                        BusinessInitiationAccount investor = pickDiscountInvestor(
                            roster,
                            targetSource.getCurrentHolderChannelCode(),
                            targetSource.getCurrentHolderParticipantIdentifier(),
                            null
                        );
                        stepRes = runBusinessStep(
                            run, nextOrder++, stepCode,
                            "第 " + r + "/" + totalSplits + " 次贴现拆包 (" + effectiveAmt.toPlainString() + " 元)",
                            targetSource.getCurrentHolderChannelCode(),
                            targetSource.getCurrentHolderParticipantIdentifier(),
                            investor.getChannelCode(),
                            "NES.007.001",
                            (msgId, now) -> xmlBuilder.discountWithCategory(
                                msgId, now, targetSource,
                                targetSource.getCurrentHolderChannelCode(),
                                targetSource.getCurrentHolderParticipantIdentifier(),
                                investor.getChannelCode(),
                                investor.getParticipantCode(),
                                rate, effectiveAmt, subrange, "BC08", null, null, setMode
                            ),
                            true, false, shouldSuppressIntermediateOutbox(request), true
                        );
                    } else {
                        BusinessInitiationAccount endorsee = pickNextEndorsee(roster.internalEnterprises, targetSource, r);
                        stepRes = runBusinessStep(
                            run, nextOrder++, stepCode,
                            "第 " + r + "/" + totalSplits + " 次背书拆包 (" + effectiveAmt.toPlainString() + " 元)",
                            targetSource.getCurrentHolderChannelCode(),
                            targetSource.getCurrentHolderParticipantIdentifier(),
                            endorsee.getChannelCode(),
                            "NES.006.001",
                            (msgId, now) -> xmlBuilder.endorsement(
                                msgId, now, targetSource,
                                targetSource.getCurrentHolderChannelCode(),
                                targetSource.getCurrentHolderParticipantIdentifier(),
                                endorsee.getChannelCode(),
                                endorsee.getParticipantCode(),
                                effectiveAmt, subrange
                            ),
                            true, false, shouldSuppressIntermediateOutbox(request), true
                        );
                    }
                    BillRecord child = findNewlyCreatedBill(run.getPackageNo(), beforeIds);
                    if (child != null) {
                        stepRes.step.setTargetBillId(child.getId());
                        stepRes.step.setSubrangeText(formatSubrange(child));
                        scenarioFactoryMapper.updateStep(stepRes.step);
                        if (SPLIT_MODE_CASCADE.equals(splitMode) && SPLIT_BIZ_ENDORSEMENT.equals(op)) {
                            cascadeBillId = child.getId();
                        }
                    }
                }
            } else if ("PLEDGE".equals(st)) {
                String stepCode = prefix + "PLEDGE";
                if (!hasFinishedStep(existingSteps, stepCode)) {
                    BillRecord billForPledge = findLargestCirculatableBill(run.getPackageNo());
                    if (billForPledge == null) {
                        throw new BusinessValidationException("SCENARIO_NO_CIRCULATABLE_BILL", "执行质押时未找到可流通票据");
                    }
                    BusinessInitiationAccount pledgee = pickDistinctCounterparty(
                        roster.internalEnterprises,
                        billForPledge.getCurrentHolderChannelCode(),
                        billForPledge.getCurrentHolderParticipantIdentifier(),
                        roster.internalBranches
                    );
                    boolean waitHere = !resumingFromWait
                        && !properties.isInternalSimulatedTarget(pledgee.getChannelCode())
                        && POLICY_WAIT_REAL_EXTERNAL.equals(request.getExternalPolicy());
                    StepExecutionResult pledgeRes = runBusinessStep(
                        run, nextOrder++, stepCode, "质押申请 (NES.009)",
                        billForPledge.getCurrentHolderChannelCode(),
                        billForPledge.getCurrentHolderParticipantIdentifier(),
                        pledgee.getChannelCode(),
                        "NES.009.001",
                        (msgId, now) -> xmlBuilder.pledge(
                            msgId, now, billForPledge,
                            billForPledge.getCurrentHolderChannelCode(),
                            billForPledge.getCurrentHolderParticipantIdentifier(),
                            pledgee.getChannelCode(),
                            pledgee.getParticipantCode(),
                            billForPledge.getFaceAmount(),
                            formatSubrange(billForPledge)
                        ),
                        true, waitHere, !waitHere && shouldSuppressIntermediateOutbox(request), true
                    );
                    if (pledgeRes.waitingExternal) {
                        markRunWaitingExternal(run, "已发送质押下行，等待外部渠道签收");
                        return nextOrder;
                    }
                }
            } else if ("DISCOUNT_BUYOUT".equals(st)) {
                String stepCode = prefix + "DISCOUNT_BC08";
                if (!hasFinishedStep(existingSteps, stepCode)) {
                    BillRecord billForDiscount = findLargestCirculatableBill(run.getPackageNo());
                    if (billForDiscount == null) {
                        throw new BusinessValidationException("SCENARIO_NO_CIRCULATABLE_BILL", "执行买断式贴现时未找到可流通票据");
                    }
                    BusinessInitiationAccount investor = pickDiscountInvestor(
                        roster,
                        billForDiscount.getCurrentHolderChannelCode(),
                        billForDiscount.getCurrentHolderParticipantIdentifier(),
                        Boolean.TRUE.equals(step.getTradeReady()) && roster.targetExternalBranch != null
                            ? roster.targetExternalBranch : null
                    );
                    BigDecimal rate = step.getDiscountRate() != null
                        ? step.getDiscountRate()
                        : (request.getDiscountRate() != null ? request.getDiscountRate() : DEFAULT_DISCOUNT_RATE);
                    String setMode = "ST01".equalsIgnoreCase(step.getSettlementMode())
                        || "ST01".equalsIgnoreCase(request.getSettlementMode()) ? "ST01" : "ST02";
                    boolean waitHere = !resumingFromWait
                        && !properties.isInternalSimulatedTarget(investor.getChannelCode())
                        && (POLICY_WAIT_REAL_EXTERNAL.equals(request.getExternalPolicy())
                            || SYNC_STOP_BEFORE_LAST_SIGN.equals(request.getExternalSyncMode()));
                    StepExecutionResult discRes = runBusinessStep(
                        run, nextOrder++, stepCode, "买断式贴现申请 (NES.007 BC08)",
                        billForDiscount.getCurrentHolderChannelCode(),
                        billForDiscount.getCurrentHolderParticipantIdentifier(),
                        investor.getChannelCode(),
                        "NES.007.001",
                        (msgId, now) -> xmlBuilder.discountWithCategory(
                            msgId, now, billForDiscount,
                            billForDiscount.getCurrentHolderChannelCode(),
                            billForDiscount.getCurrentHolderParticipantIdentifier(),
                            investor.getChannelCode(),
                            investor.getParticipantCode(),
                            rate, billForDiscount.getFaceAmount(), formatSubrange(billForDiscount),
                            "BC08", null, null, setMode
                        ),
                        true, waitHere, !waitHere && shouldSuppressIntermediateOutbox(request), true
                    );
                    if (discRes.waitingExternal) {
                        markRunWaitingExternal(run, "已发送买断式贴现下行，等待外部渠道签收");
                        return nextOrder;
                    }
                }
            } else if ("DISCOUNT_REPO".equals(st)) {
                String stepCode = prefix + "DISCOUNT_BC09";
                if (!hasFinishedStep(existingSteps, stepCode)) {
                    BillRecord billForRepo = findLargestCirculatableBill(run.getPackageNo());
                    if (billForRepo == null) {
                        throw new BusinessValidationException("SCENARIO_NO_CIRCULATABLE_BILL", "执行回购式贴现时未找到可流通票据");
                    }
                    BusinessInitiationAccount investor = pickDiscountInvestor(
                        roster,
                        billForRepo.getCurrentHolderChannelCode(),
                        billForRepo.getCurrentHolderParticipantIdentifier(),
                        null
                    );
                    BigDecimal rate = step.getDiscountRate() != null
                        ? step.getDiscountRate()
                        : (request.getDiscountRate() != null ? request.getDiscountRate() : DEFAULT_DISCOUNT_RATE);
                    LocalDate today = businessDateProvider.currentDate();
                    String setMode = "ST01".equalsIgnoreCase(step.getSettlementMode())
                        || "ST01".equalsIgnoreCase(request.getSettlementMode()) ? "ST01" : "ST02";
                    runBusinessStep(
                        run, nextOrder++, stepCode, "回购式贴现申请 (NES.007 BC09)",
                        billForRepo.getCurrentHolderChannelCode(),
                        billForRepo.getCurrentHolderParticipantIdentifier(),
                        investor.getChannelCode(),
                        "NES.007.001",
                        (msgId, now) -> xmlBuilder.discountWithCategory(
                            msgId, now, billForRepo,
                            billForRepo.getCurrentHolderChannelCode(),
                            billForRepo.getCurrentHolderParticipantIdentifier(),
                            investor.getChannelCode(),
                            investor.getParticipantCode(),
                            rate, billForRepo.getFaceAmount(), formatSubrange(billForRepo),
                            "BC09", today.plusDays(1), today.plusDays(30), setMode
                        ),
                        true, false, shouldSuppressIntermediateOutbox(request), true
                    );
                }
                if (!Boolean.FALSE.equals(step.getOpenRepoWindow())
                    && !hasFinishedStep(existingSteps, prefix + "WARP_REPO")) {
                    SingleBillTimeWarpRequest warpReq = new SingleBillTimeWarpRequest();
                    warpReq.setPackageNo(run.getPackageNo());
                    warpReq.setMode("SET_DUE_OFFSET");
                    warpReq.setDueOffsetDays(30);
                    warpReq.setRepoOpenOffsetDays(-1);
                    warpReq.setRepoDueOffsetDays(1);
                    warpReq.setOperatorSource("SCENARIO_FACTORY");
                    runTimeWarpStep(run, nextOrder++, prefix + "WARP_REPO", "单票时空机：打开回购赎回窗口（截止明日）", warpReq);
                }
            } else if ("TIME_WARP".equals(st)) {
                String stepCode = prefix + "TIME_WARP";
                if (!hasFinishedStep(existingSteps, stepCode)) {
                    SingleBillTimeWarpRequest warpReq = new SingleBillTimeWarpRequest();
                    warpReq.setPackageNo(run.getPackageNo());
                    if (step.getDeltaDays() != null) {
                        warpReq.setMode("SHIFT_DAYS");
                        warpReq.setDeltaDays(step.getDeltaDays());
                    } else {
                        int dueOff = step.getDueOffsetDays() == null ? 1 : step.getDueOffsetDays();
                        warpReq.setMode("SET_DUE_OFFSET");
                        warpReq.setDueOffsetDays(dueOff);
                        if (dueOff <= 0) {
                            warpedToTodayOrPast = true;
                        }
                    }
                    warpReq.setRepoOpenOffsetDays(step.getRepoOpenOffsetDays());
                    warpReq.setRepoDueOffsetDays(step.getRepoDueOffsetDays());
                    warpReq.setTriggerPromptPayment(step.getTriggerPromptPayment());
                    warpReq.setTriggerRepoMaturity(step.getTriggerRepoMaturity());
                    warpReq.setOperatorSource("SCENARIO_FACTORY");
                    String label = step.getDueOffsetDays() == null
                        ? "单票时空机调期"
                        : (step.getDueOffsetDays() == 1 ? "单票时空机：折叠到期日至明日 (T-1)"
                            : (step.getDueOffsetDays() == 0 ? "单票时空机：折叠到期日至今日 (T=0)"
                                : "单票时空机：调期偏移 " + step.getDueOffsetDays() + " 天"));
                    runTimeWarpStep(run, nextOrder++, stepCode, label, warpReq);
                }
            } else if ("DISHONOR".equals(st)) {
                if (!warpedToTodayOrPast && !hasFinishedStep(existingSteps, prefix + "WARP_DUE_TODAY")) {
                    SingleBillTimeWarpRequest warpReq = new SingleBillTimeWarpRequest();
                    warpReq.setPackageNo(run.getPackageNo());
                    warpReq.setMode("SET_DUE_OFFSET");
                    warpReq.setDueOffsetDays(0);
                    warpReq.setOperatorSource("SCENARIO_FACTORY");
                    runTimeWarpStep(run, nextOrder++, prefix + "WARP_DUE_TODAY", "单票时空机：折叠到期日至今日 (T=0)", warpReq);
                    warpedToTodayOrPast = true;
                }
                String stepCode = prefix + "DISHONOR";
                if (!hasFinishedStep(existingSteps, stepCode)) {
                    BillRecord dueBill = findLargestCirculatableBill(run.getPackageNo());
                    if (dueBill == null) {
                        dueBill = findPreferredActiveBill(run.getPackageNo());
                    }
                    EnterpriseSettlementAccountRecord settlementAcct = resolveSettlementAccount(
                        dueBill.getCurrentHolderChannelCode(),
                        dueBill.getCurrentHolderParticipantIdentifier()
                    );
                    String acctName = settlementAcct != null ? settlementAcct.getAccountName() : "场景造票收款户";
                    String acctNo = settlementAcct != null ? settlementAcct.getAccountNo() : "6222021001000001";
                    String openBankId = settlementAcct != null
                        && !blank(settlementAcct.getOpenBankId())
                        && settlementAcct.getOpenBankId().trim().matches("[0-9]{1,9}")
                        ? settlementAcct.getOpenBankId().trim()
                        : resolveBranchCodeForChannel(dueBill.getCurrentHolderChannelCode());
                    final BillRecord targetDueBill = dueBill;
                    runBusinessStep(
                        run, nextOrder++, stepCode,
                        "到期提示付款并模拟拒付 (NES.011 → SU01)",
                        targetDueBill.getCurrentHolderChannelCode(),
                        targetDueBill.getCurrentHolderParticipantIdentifier(),
                        targetDueBill.getAcceptorChannelCode(),
                        "NES.011.001",
                        (msgId, now) -> xmlBuilder.promptPayment(
                            msgId, now, targetDueBill,
                            targetDueBill.getCurrentHolderChannelCode(),
                            targetDueBill.getCurrentHolderParticipantIdentifier(),
                            "ST01", acctName, acctNo, openBankId
                        ),
                        false, false, shouldSuppressIntermediateOutbox(request), true
                    );
                }
            } else if ("FREEZE".equals(st)) {
                String stepCode = prefix + "FREEZE";
                if (!hasFinishedStep(existingSteps, stepCode)) {
                    BillRecord targetBill = findPreferredActiveBill(run.getPackageNo());
                    if (targetBill == null) {
                        throw new BusinessValidationException("SCENARIO_NO_ACTIVE_BILL", "执行司法冻结时未找到活跃票据");
                    }
                    final BillRecord freezeBill = targetBill;
                    String maintainerCode = !blank(freezeBill.getAcceptorParticipantIdentifier())
                        ? freezeBill.getAcceptorParticipantIdentifier()
                        : freezeBill.getAcceptorParticipantCode();
                    runBusinessStep(
                        run, nextOrder++, stepCode,
                        "司法冻结登记 (CIM.023 ST01 → RS03)",
                        freezeBill.getAcceptorChannelCode(),
                        maintainerCode,
                        properties.getExchangeChannelCode(),
                        "CIM.023.001",
                        (msgId, now) -> xmlBuilder.billFreeze(
                            msgId, now, freezeBill,
                            freezeBill.getAcceptorChannelCode(),
                            maintainerCode,
                            "ST01"
                        ),
                        false, false, shouldSuppressIntermediateOutbox(request), false
                    );
                }
            } else if ("PLEDGE_RELEASE".equals(st)) {
                String stepCode = prefix + "PLEDGE_RELEASE";
                if (!hasFinishedStep(existingSteps, stepCode)) {
                    List<BillRecord> allPkgBills = businessMapper.findBillsByPackageNo(run.getPackageNo());
                    BillRecord pledgedBill = null;
                    if (allPkgBills != null) {
                        for (BillRecord b : allPkgBills) {
                            if ("已质押".equals(b.getCirculationFlag())) {
                                pledgedBill = b;
                                break;
                            }
                        }
                    }
                    if (pledgedBill == null) {
                        throw new BusinessValidationException("SCENARIO_NO_PLEDGED_BILL", "执行解质押步骤前未找到处于「已质押」状态的票据，请先安排 PLEDGE 步骤");
                    }
                    final BillRecord releaseBill = pledgedBill;
                    String pledgeeCh = "";
                    String pledgeeId = "";
                    PledgeRecord activePledgeRec = recourseHistoryMapper == null
                        ? null
                        : recourseHistoryMapper.findActivePledge(releaseBill.getId());
                    if (activePledgeRec != null) {
                        pledgeeCh = activePledgeRec.getPledgeeChannelCode() == null ? "" : activePledgeRec.getPledgeeChannelCode().trim();
                        pledgeeId = !blank(activePledgeRec.getPledgeeParticipantIdentifier())
                            ? activePledgeRec.getPledgeeParticipantIdentifier().trim()
                            : (activePledgeRec.getPledgeeParticipantCode() == null ? "" : activePledgeRec.getPledgeeParticipantCode().trim());
                    }
                    if (blank(pledgeeCh) || blank(pledgeeId)) {
                        Map<String, Object> activePledge = businessSubjectMapper.findActivePledge(releaseBill.getId());
                        if (blank(pledgeeCh)) {
                            pledgeeCh = mapStrIgnoreCase(activePledge, "pledgee_channel_code");
                        }
                        if (blank(pledgeeId)) {
                            pledgeeId = mapStrIgnoreCase(activePledge, "pledgee_participant_identifier");
                            if (blank(pledgeeId)) {
                                pledgeeId = mapStrIgnoreCase(activePledge, "pledgee_participant_code");
                            }
                        }
                    }
                    if (blank(pledgeeCh) || blank(pledgeeId)) {
                        throw new BusinessValidationException("SCENARIO_PLEDGEE_NOT_FOUND", "未找到已质押票据对应的有效质权人记录");
                    }
                    final String finalPledgeeCh = pledgeeCh;
                    final String finalPledgeeId = pledgeeId;
                    runBusinessStep(
                        run, nextOrder++, stepCode,
                        "质押解除与签收 (NES.010)",
                        finalPledgeeCh,
                        finalPledgeeId,
                        releaseBill.getCurrentHolderChannelCode(),
                        "NES.010.001",
                        (msgId, now) -> xmlBuilder.pledgeRelease(
                            msgId, now, releaseBill,
                            finalPledgeeCh, finalPledgeeId,
                            releaseBill.getFaceAmount(),
                            formatSubrange(releaseBill)
                        ),
                        true, false, shouldSuppressIntermediateOutbox(request), true
                    );
                }
            }
        }

        if (handoffAtEnd && !handoffDone && !hasFinishedStep(existingSteps, "HANDOFF_EXTERNAL")) {
            BillRecord handoffBill = findLargestCirculatableBill(run.getPackageNo());
            if (handoffBill != null
                && !sameAccount(roster.targetExternalEnterprise, handoffBill.getCurrentHolderChannelCode(), handoffBill.getCurrentHolderParticipantIdentifier())) {
                endorseToTarget(
                    run, request, handoffBill, roster.targetExternalEnterprise,
                    nextOrder++, "HANDOFF_EXTERNAL", "组合造票后交棒外部渠道 (NES.006)",
                    SYNC_STOP_BEFORE_LAST_SIGN.equals(request.getExternalSyncMode()), resumingFromWait
                );
            }
        }
        return nextOrder;
    }

    private String resolveSplitOperationForRound(int roundIndex, String splitBiz, List<String> customOps) {
        if (customOps != null && !customOps.isEmpty()) {
            String raw = customOps.get((roundIndex - 1) % customOps.size());
            String norm = normalizeSplitOperation(raw);
            if (norm != null) {
                return norm;
            }
        }
        if (SPLIT_BIZ_ENDORSEMENT.equals(splitBiz)
            || SPLIT_BIZ_PLEDGE.equals(splitBiz)
            || SPLIT_BIZ_DISCOUNT.equals(splitBiz)) {
            return splitBiz;
        }
        // MIXED：背书 → 质押 → 贴现轮转
        int mod = (roundIndex - 1) % 3;
        if (mod == 0) {
            return SPLIT_BIZ_ENDORSEMENT;
        }
        return mod == 1 ? SPLIT_BIZ_PLEDGE : SPLIT_BIZ_DISCOUNT;
    }

    private String normalizeSplitOperation(String raw) {
        if (blank(raw)) {
            return null;
        }
        String u = raw.trim().toUpperCase(Locale.ROOT);
        if ("ENDORSEMENT".equals(u) || "ENDORSE".equals(u) || "NES.006".equals(u)) {
            return SPLIT_BIZ_ENDORSEMENT;
        }
        if ("PLEDGE".equals(u) || "NES.009".equals(u)) {
            return SPLIT_BIZ_PLEDGE;
        }
        if ("DISCOUNT".equals(u) || "NES.007".equals(u)) {
            return SPLIT_BIZ_DISCOUNT;
        }
        return null;
    }

    private BigDecimal computeCleanSplitSlice(BigDecimal total, int splitCount) {
        BigDecimal divisor = BigDecimal.valueOf(splitCount + 1L);
        BigDecimal raw = total.divide(divisor, 2, RoundingMode.DOWN);
        if (raw.compareTo(new BigDecimal("1000.00")) >= 0) {
            BigDecimal hundreds = raw.divide(new BigDecimal("100"), 0, RoundingMode.DOWN)
                .multiply(new BigDecimal("100")).setScale(2, RoundingMode.DOWN);
            if (hundreds.signum() > 0) {
                return hundreds;
            }
        } else if (raw.compareTo(new BigDecimal("10.00")) >= 0) {
            BigDecimal wholes = raw.setScale(0, RoundingMode.DOWN).setScale(2, RoundingMode.DOWN);
            if (wholes.signum() > 0) {
                return wholes;
            }
        }
        return raw.compareTo(MIN_UNIT) < 0 ? MIN_UNIT : raw;
    }

    private BigDecimal computeRoundSplitAmount(
        BigDecimal available,
        BigDecimal cleanSlice,
        int roundIndex,
        int remainingAfter,
        boolean cascadeLeaveSliceOnParent,
        List<BigDecimal> requestedSplits
    ) {
        BigDecimal minReserve = MIN_UNIT.multiply(BigDecimal.valueOf(remainingAfter + 1L));
        BigDecimal maxAllowed = available.subtract(minReserve);
        if (maxAllowed.compareTo(MIN_UNIT) < 0) {
            maxAllowed = available.subtract(MIN_UNIT);
        }
        if (maxAllowed.compareTo(MIN_UNIT) < 0) {
            throw new BusinessValidationException(
                "SCENARIO_SPLIT_AMOUNT_EXHAUSTED",
                "第 " + roundIndex + " 次拆包时剩余可用金额不足以继续拆分：" + available.toPlainString()
            );
        }

        if (requestedSplits != null && roundIndex <= requestedSplits.size() && requestedSplits.get(roundIndex - 1) != null) {
            BigDecimal reqAmt = requestedSplits.get(roundIndex - 1).setScale(2, RoundingMode.HALF_UP);
            if (reqAmt.compareTo(MIN_UNIT) >= 0 && reqAmt.compareTo(maxAllowed) <= 0) {
                return reqAmt;
            }
        }

        if (cascadeLeaveSliceOnParent) {
            BigDecimal childAmt = available.subtract(cleanSlice);
            if (childAmt.compareTo(MIN_UNIT) >= 0 && childAmt.compareTo(available) < 0) {
                BigDecimal childMinNeeded = MIN_UNIT.multiply(BigDecimal.valueOf(remainingAfter + 1L));
                if (childAmt.compareTo(childMinNeeded) >= 0) {
                    return childAmt;
                }
            }
            BigDecimal fallback = available.subtract(MIN_UNIT);
            return fallback.compareTo(MIN_UNIT) < 0 ? MIN_UNIT : fallback;
        }

        if (cleanSlice.compareTo(maxAllowed) <= 0 && cleanSlice.compareTo(MIN_UNIT) >= 0) {
            return cleanSlice;
        }
        BigDecimal even = available.divide(BigDecimal.valueOf(remainingAfter + 2L), 2, RoundingMode.DOWN);
        if (even.compareTo(MIN_UNIT) < 0) {
            even = MIN_UNIT;
        }
        return even.compareTo(maxAllowed) > 0 ? maxAllowed : even;
    }

    private java.util.Set<Long> collectBillIds(String packageNo) {
        java.util.Set<Long> ids = new java.util.HashSet<Long>();
        for (BillRecord b : scenarioFactoryMapper.findBillsByPackageNo(packageNo)) {
            if (b != null && b.getId() != null) {
                ids.add(b.getId());
            }
        }
        return ids;
    }

    private BillRecord findNewlyCreatedBill(String packageNo, java.util.Set<Long> beforeIds) {
        List<BillRecord> all = scenarioFactoryMapper.findBillsByPackageNo(packageNo);
        for (int i = all.size() - 1; i >= 0; i--) {
            BillRecord b = all.get(i);
            if (b != null && b.getId() != null && !beforeIds.contains(b.getId())) {
                return b;
            }
        }
        return null;
    }

    private BillRecord findPreferredCirculatableBill(String packageNo, Long rootBillId) {
        if (rootBillId != null) {
            BillRecord root = businessMapper.findBillById(rootBillId);
            if (root != null && "已收票".equals(root.getBillStatus()) && "可流通".equals(root.getCirculationFlag())) {
                return root;
            }
        }
        return findLargestCirculatableBill(packageNo);
    }

    private BillRecord findLargestCirculatableBill(String packageNo) {
        BillRecord best = null;
        for (BillRecord b : scenarioFactoryMapper.findBillsByPackageNo(packageNo)) {
            if (b == null || !"已收票".equals(b.getBillStatus()) || !"可流通".equals(b.getCirculationFlag())) {
                continue;
            }
            if (best == null || (b.getFaceAmount() != null && best.getFaceAmount() != null
                && b.getFaceAmount().compareTo(best.getFaceAmount()) > 0)) {
                best = b;
            }
        }
        return best;
    }

    private boolean sameAccountOrSoc(BusinessInitiationAccount a, BusinessInitiationAccount b) {
        if (a == null || b == null) {
            return false;
        }
        return sameAccount(a, b.getChannelCode(), b.getParticipantCode()) || sameSocialCode(a, b);
    }

    private StepExecutionResult endorseToTarget(
        ScenarioFactoryRunRecord run,
        ScenarioFactoryRequest request,
        BillRecord bill,
        BusinessInitiationAccount receiver,
        int stepOrder,
        String stepCode,
        String stepName,
        boolean pauseForExternalStopMode,
        boolean resumingFromWait
    ) {
        boolean receiverExternal = !properties.isInternalSimulatedTarget(receiver.getChannelCode());
        boolean waitHere = !resumingFromWait && receiverExternal
            && (pauseForExternalStopMode || POLICY_WAIT_REAL_EXTERNAL.equals(request.getExternalPolicy()));
        StepExecutionResult res = runBusinessStep(
            run,
            stepOrder,
            stepCode,
            stepName,
            bill.getCurrentHolderChannelCode(),
            bill.getCurrentHolderParticipantIdentifier(),
            receiver.getChannelCode(),
            "NES.006.001",
            (msgId, now) -> xmlBuilder.endorsement(
                msgId, now, bill,
                bill.getCurrentHolderChannelCode(),
                bill.getCurrentHolderParticipantIdentifier(),
                receiver.getChannelCode(),
                receiver.getParticipantCode(),
                bill.getFaceAmount(),
                formatSubrange(bill)
            ),
            true,
            waitHere,
            !waitHere && shouldSuppressIntermediateOutbox(request),
            true
        );
        if (res.waitingExternal) {
            markRunWaitingExternal(run, "已向外部渠道发送背书转让下行 (CIM.003 + CIM.025)，等待外部签收或点击代签接管");
        }
        return res;
    }

    private StepExecutionResult runBusinessStep(
        ScenarioFactoryRunRecord run,
        int stepOrder,
        String stepCode,
        String stepName,
        String senderChannel,
        String senderIdentifier,
        String targetChannel,
        String messageCode,
        XmlSupplier xmlSupplier,
        boolean expectAccept,
        boolean waitForExternal,
        boolean suppressOutbox,
        boolean requiresCounterpartySign
    ) {
        ScenarioFactoryStepRecord step = new ScenarioFactoryStepRecord();
        step.setId(sequenceSource.next("SCENARIO_STEP_ID"));
        step.setRunId(run.getId());
        step.setStepOrder(stepOrder);
        step.setStepCode(stepCode);
        step.setStepName(stepName);
        step.setStepStatus("PENDING");
        step.setProxySigned(0);
        scenarioFactoryMapper.insertStep(step);

        long start = System.currentTimeMillis();
        LocalDateTime now = LocalDateTime.now(clock);
        String msgParticipant = (senderIdentifier != null && senderIdentifier.matches("[0-9]{9}"))
            ? senderIdentifier
            : "000000000";
        String messageId = messageIdService.nextChannelMessageId(senderChannel, msgParticipant);
        String xml = xmlSupplier.build(messageId, now);
        TransportHeader header = headerFactory.outgoing(
            messageCode,
            messageId,
            senderChannel,
            properties.getExchangeChannelCode(),
            senderChannel,
            targetChannel,
            "U"
        );
        byte[] payload = headerCodec.assemble(header, xml.getBytes(StandardCharsets.UTF_8));

        String forcedVirtualAction = requiresCounterpartySign
            ? (expectAccept ? "AUTO_ACCEPT" : "AUTO_REJECT")
            : null;

        InboundResult inboundResult;
        try (ScenarioExecutionContext.Scope ignored = ScenarioExecutionContext.enter(
            run.getId(),
            true,
            suppressOutbox,
            waitForExternal ? null : forcedVirtualAction,
            waitForExternal
        )) {
            inboundResult = inboundMessageService.handle(payload);
        }

        MessageRecord savedMessage = inboundResult.getMessageInstanceId() == null
            ? null
            : messageMapper.findById(inboundResult.getMessageInstanceId());
        Long businessCaseId = savedMessage == null ? null : savedMessage.getBusinessCaseId();
        step.setMessageInstanceId(inboundResult.getMessageInstanceId());
        step.setBusinessCaseId(businessCaseId);

        if ("REJECTED".equals(inboundResult.getStatus()) || "FAILED".equals(inboundResult.getStatus())) {
            step.setStepStatus("FAILED");
            step.setDetailMessage(truncate(inboundResult.getResultMessage(), 480));
            step.setElapsedMs(System.currentTimeMillis() - start);
            scenarioFactoryMapper.updateStep(step);
            throw new BusinessValidationException(
                "SCENARIO_STEP_FAILED",
                stepName + " 失败：" + inboundResult.getResultMessage()
            );
        }

        BusinessCaseRecord businessCase = businessCaseId == null
            ? null
            : businessMapper.findBusinessCaseById(businessCaseId);

        if (businessCase != null && isWaitingStatus(businessCase.getBusinessStatus())) {
            if (waitForExternal) {
                step.setStepStatus("WAITING_EXTERNAL");
                step.setDetailMessage(truncate("已生成业务转发下行，等待外部渠道回复 CIM.004", 480));
                step.setElapsedMs(System.currentTimeMillis() - start);
                scenarioFactoryMapper.updateStep(step);
                return new StepExecutionResult(step, inboundResult, true);
            }
            // 需要由模拟器自动代签推进（外部渠道未实现该功能时的核心解耦点！）
            InboundResult proxyResult = proxySignBusinessCase(
                run.getId(),
                businessCase,
                savedMessage,
                expectAccept,
                suppressOutbox,
                "[SCENARIO_PROXY:runId=" + run.getId() + "]"
            );
            if ("REJECTED".equals(proxyResult.getStatus()) || "FAILED".equals(proxyResult.getStatus())) {
                step.setStepStatus("FAILED");
                step.setDetailMessage(truncate("代签失败：" + proxyResult.getResultMessage(), 480));
                step.setElapsedMs(System.currentTimeMillis() - start);
                scenarioFactoryMapper.updateStep(step);
                throw new BusinessValidationException(
                    "SCENARIO_PROXY_SIGN_FAILED",
                    stepName + " 代签失败：" + proxyResult.getResultMessage()
                );
            }
            step.setStepStatus("PROXY_SIGNED");
            step.setProxySigned(1);
            step.setDetailMessage(truncate(
                (expectAccept ? "已由模拟器自动代签同意：" : "已由模拟器自动代签拒绝：")
                    + proxyResult.getResultMessage(),
                480
            ));
            step.setElapsedMs(System.currentTimeMillis() - start);
            scenarioFactoryMapper.updateStep(step);
            return new StepExecutionResult(step, proxyResult, false);
        }

        step.setStepStatus("COMPLETED");
        step.setDetailMessage(truncate(inboundResult.getResultMessage(), 480));
        step.setElapsedMs(System.currentTimeMillis() - start);
        scenarioFactoryMapper.updateStep(step);
        return new StepExecutionResult(step, inboundResult, false);
    }

    private void runTimeWarpStep(
        ScenarioFactoryRunRecord run,
        int stepOrder,
        String stepCode,
        String stepName,
        SingleBillTimeWarpRequest warpReq
    ) {
        ScenarioFactoryStepRecord step = new ScenarioFactoryStepRecord();
        step.setId(sequenceSource.next("SCENARIO_STEP_ID"));
        step.setRunId(run.getId());
        step.setStepOrder(stepOrder);
        step.setStepCode(stepCode);
        step.setStepName(stepName);
        step.setStepStatus("PENDING");
        step.setProxySigned(0);
        scenarioFactoryMapper.insertStep(step);

        long start = System.currentTimeMillis();
        Map<String, Object> res = timeWarpService.warp(warpReq);
        step.setStepStatus("COMPLETED");
        step.setDetailMessage(truncate(
            "单票日期已折叠：" + res.get("newIssueDate") + " ~ " + res.get("newDueDate")
                + "（全局营业日 " + res.get("globalBusinessDate") + " 未变动）",
            480
        ));
        step.setElapsedMs(System.currentTimeMillis() - start);
        scenarioFactoryMapper.updateStep(step);
    }

    private InboundResult proxySignBusinessCase(
        Long runId,
        BusinessCaseRecord businessCase,
        MessageRecord application,
        boolean accepted,
        boolean suppressOutbox,
        String note
    ) {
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
        String applicantChannel = tradeSupportService.channelForParticipant(
            businessCase.getInitiatorParticipantCode()
        );
        if (blank(applicantChannel)) {
            applicantChannel = application.getSenderChannelCode();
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
            note,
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
        try (ScenarioExecutionContext.Scope ignored = ScenarioExecutionContext.enter(
            runId,
            true,
            suppressOutbox,
            null,
            false
        )) {
            return inboundMessageService.handle(payload);
        }
    }

    private void pushFinalCim025(
        ScenarioFactoryRunRecord run,
        int stepOrder,
        BillRecord bill,
        String targetChannelCode
    ) {
        ScenarioFactoryStepRecord step = new ScenarioFactoryStepRecord();
        step.setId(sequenceSource.next("SCENARIO_STEP_ID"));
        step.setRunId(run.getId());
        step.setStepOrder(stepOrder);
        step.setStepCode("SYNC_FINAL_CIM025");
        step.setStepName("补推终态全量票据详情 (CIM.025.001)");
        step.setStepStatus("PENDING");
        step.setProxySigned(0);
        step.setTargetBillId(bill.getId());
        step.setSubrangeText(formatSubrange(bill));
        scenarioFactoryMapper.insertStep(step);

        long start = System.currentTimeMillis();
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

        step.setMessageInstanceId(recorded.getId());
        step.setStepStatus("COMPLETED");
        step.setDetailMessage("已向外部渠道 " + targetChannelCode + " 补推终态全量 CIM.025.001（含历史链）");
        step.setElapsedMs(System.currentTimeMillis() - start);
        scenarioFactoryMapper.updateStep(step);
    }

    private void autoClaimWorkstationIfRequested(
        ScenarioFactoryRunRecord run,
        ScenarioFactoryRequest request,
        String packageNo
    ) {
        if (smartRoutingService == null || request.getClaimWorkstationId() == null) {
            return;
        }
        String claimChannel = blank(request.getTargetChannelCode())
            ? DownlinkSmartRoutingService.ALL_CHANNELS
            : request.getTargetChannelCode().trim();
        smartRoutingService.claimBillPackage(
            packageNo,
            claimChannel,
            request.getClaimWorkstationId(),
            null,
            "场景造票工厂任务 #" + run.getId() + " 自动认领"
        );
    }

    private ParticipantRoster resolveParticipants(ScenarioFactoryRequest request) {
        List<BusinessInitiationAccount> all = businessInitiationService.accounts();
        List<BusinessInitiationAccount> internalBranches = new ArrayList<BusinessInitiationAccount>();
        List<BusinessInitiationAccount> internalEnterprises = new ArrayList<BusinessInitiationAccount>();
        List<BusinessInitiationAccount> externalBranches = new ArrayList<BusinessInitiationAccount>();
        List<BusinessInitiationAccount> externalEnterprises = new ArrayList<BusinessInitiationAccount>();

        for (BusinessInitiationAccount acc : all) {
            if (acc.isInternal()) {
                if (acc.isEnterprise()) {
                    internalEnterprises.add(acc);
                } else {
                    internalBranches.add(acc);
                }
            } else {
                if (acc.isEnterprise()) {
                    externalEnterprises.add(acc);
                } else {
                    externalBranches.add(acc);
                }
            }
        }

        // 若环境内内部企业不足 2 家，允许混入非目标渠道的其余企业做兜底
        List<BusinessInitiationAccount> poolEnterprises = new ArrayList<BusinessInitiationAccount>(internalEnterprises);
        if (poolEnterprises.size() < 3) {
            for (BusinessInitiationAccount ext : externalEnterprises) {
                if (blank(request.getTargetChannelCode())
                    || !ext.getChannelCode().equals(request.getTargetChannelCode())) {
                    poolEnterprises.add(ext);
                }
            }
        }
        List<BusinessInitiationAccount> poolBranches = new ArrayList<BusinessInitiationAccount>(internalBranches);
        if (poolBranches.isEmpty()) {
            poolBranches.addAll(externalBranches);
        }

        if (poolEnterprises.size() < 2) {
            throw new BusinessValidationException(
                "SCENARIO_INSUFFICIENT_ENTERPRISES",
                "系统中有效企业账户不足 2 家，无法完成合规出票造数"
            );
        }
        if (poolBranches.isEmpty() && !"AC02".equals(request.getBillType())) {
            throw new BusinessValidationException(
                "SCENARIO_INSUFFICIENT_BRANCHES",
                "系统中缺少有效直参承兑机构，无法签发银票 (AC01)"
            );
        }

        BusinessInitiationAccount targetExtEnterprise = null;
        BusinessInitiationAccount targetExtBranch = null;
        if (!POLICY_INTERNAL_ONLY.equals(request.getExternalPolicy())
            && !blank(request.getTargetChannelCode())) {
            String targetCh = request.getTargetChannelCode().trim();
            for (BusinessInitiationAccount acc : all) {
                if (!targetCh.equals(acc.getChannelCode())) {
                    continue;
                }
                if (acc.isEnterprise()) {
                    if (!blank(request.getTargetParticipantCode())
                        && request.getTargetParticipantCode().trim().equals(acc.getParticipantCode())) {
                        targetExtEnterprise = acc;
                        break;
                    }
                    if (targetExtEnterprise == null) {
                        targetExtEnterprise = acc;
                    }
                } else if (targetExtBranch == null) {
                    targetExtBranch = acc;
                }
            }
            if (targetExtEnterprise == null) {
                throw new BusinessValidationException(
                    "SCENARIO_TARGET_ENTERPRISE_NOT_FOUND",
                    "目标渠道 " + targetCh + " 下未找到已报备的有效企业票据账户"
                );
            }
        }

        // 选取不同社会信用代码的内部出票人与收款人（遵守 AC01 出票人!=收款人、AC02 承兑人!=收款人规则）
        BusinessInitiationAccount drawer = findExactAccount(
            all, request.getDrawerChannelCode(), request.getDrawerParticipantCode()
        );
        if (drawer == null && !blank(request.getDrawerKeyword()) && wishParserService != null) {
            drawer = wishParserService.matchAccountByKeyword(all, request.getDrawerKeyword(), true, false);
        }
        if (drawer == null) {
            drawer = pickFirstNotMatching(poolEnterprises, targetExtEnterprise);
        }

        BusinessInitiationAccount explicitPayee = findExactAccount(
            all, request.getPayeeChannelCode(), request.getPayeeParticipantCode()
        );
        if (explicitPayee == null && !blank(request.getPayeeKeyword()) && wishParserService != null) {
            explicitPayee = wishParserService.matchAccountByKeyword(all, request.getPayeeKeyword(), true, false);
        }
        BusinessInitiationAccount internalPayee = explicitPayee;
        if (internalPayee != null && !"AC02".equals(request.getBillType())
            && (sameAccount(internalPayee, drawer.getChannelCode(), drawer.getParticipantCode())
                || sameSocialCode(internalPayee, drawer))) {
            throw new BusinessValidationException(
                "SCENARIO_SAME_ENTITY_FORBIDDEN",
                "银票 (AC01) 出票人与收票人不能为同一企业主体，请更换出票人或收票人"
            );
        }
        if (internalPayee == null) {
            internalPayee = pickFirstDistinctEntity(
                poolEnterprises,
                drawer,
                targetExtEnterprise
            );
        }
        if (internalPayee == null) {
            internalPayee = pickFirstDistinctEntity(poolEnterprises, drawer, null);
        }
        if (internalPayee == null) {
            throw new BusinessValidationException(
                "SCENARIO_DISTINCT_PAYEE_NOT_FOUND",
                "未找到与出票人不同统一社会信用代码的收款人企业"
            );
        }

        BusinessInitiationAccount acceptor = findExactAccount(
            all, request.getAcceptorChannelCode(), request.getAcceptorParticipantCode()
        );
        if (acceptor == null && !blank(request.getAcceptorKeyword()) && wishParserService != null) {
            boolean wantEnt = "AC02".equals(request.getBillType());
            acceptor = wishParserService.matchAccountByKeyword(all, request.getAcceptorKeyword(), wantEnt, !wantEnt);
        }
        if (acceptor != null && "AC02".equals(request.getBillType())
            && (sameAccount(acceptor, internalPayee.getChannelCode(), internalPayee.getParticipantCode())
                || sameSocialCode(acceptor, internalPayee))) {
            throw new BusinessValidationException(
                "SCENARIO_SAME_ENTITY_FORBIDDEN",
                "商票 (AC02) 承兑人与收票人不能为同一企业主体，请更换承兑人或收票人"
            );
        }
        boolean needAcceptorReturn = (PRESET_BACK_ENDORSEMENT.equals(request.getPresetCode())
            && BACK_TYPE_ACCEPTOR.equals(request.getBackEndorseType()))
            || hasComposableAcceptorReturn(request);
        if (acceptor == null) {
            if ("AC02".equals(request.getBillType())) {
                if (needAcceptorReturn) {
                    // 承兑人回头优先选择独立于出票人与收款人的第 3 家企业作为承兑人，确保精准命中 ACCEPTOR_RETURN
                    BusinessInitiationAccount distinctAcceptor = pickFirstDistinctEntity(
                        poolEnterprises,
                        drawer,
                        internalPayee
                    );
                    acceptor = distinctAcceptor != null ? distinctAcceptor : drawer;
                } else {
                    // 商票承兑人为企业，且承兑人 != 收款人（允许出票人 == 承兑人）
                    acceptor = drawer;
                }
            } else {
                acceptor = poolBranches.get(0);
            }
        }

        return new ParticipantRoster(
            drawer,
            acceptor,
            internalPayee,
            targetExtEnterprise,
            targetExtBranch,
            poolEnterprises,
            poolBranches
        );
    }

    private BusinessInitiationAccount pickNextEndorsee(
        List<BusinessInitiationAccount> enterprises,
        BillRecord currentBill,
        int hopIndex
    ) {
        String curChannel = currentBill.getCurrentHolderChannelCode();
        String curCode = currentBill.getCurrentHolderParticipantIdentifier();
        String drawerChannel = currentBill.getDrawerChannelCode();
        String drawerCode = currentBill.getDrawerParticipantIdentifier();
        String payeeChannel = currentBill.getPayeeChannelCode();
        String payeeCode = currentBill.getPayeeParticipantIdentifier();
        BusinessInitiationAccount currentAccount = findExactAccount(enterprises, curChannel, curCode);
        BusinessInitiationAccount drawerAccount = findExactAccount(enterprises, drawerChannel, drawerCode);
        List<BusinessInitiationAccount> preferredFresh = new ArrayList<BusinessInitiationAccount>();
        List<BusinessInitiationAccount> fallbackCandidates = new ArrayList<BusinessInitiationAccount>();
        for (BusinessInitiationAccount candidate : enterprises) {
            if (sameAccount(candidate, curChannel, curCode)) {
                continue;
            }
            if (currentAccount != null && sameSocialCode(currentAccount, candidate)) {
                continue;
            }
            boolean isDrawer = sameAccount(candidate, drawerChannel, drawerCode)
                || (drawerAccount != null && sameSocialCode(drawerAccount, candidate));
            boolean isPayee = sameAccount(candidate, payeeChannel, payeeCode);
            if (!isDrawer && !isPayee) {
                preferredFresh.add(candidate);
            }
            if (!isDrawer) {
                fallbackCandidates.add(candidate);
            }
        }
        if (!preferredFresh.isEmpty()) {
            return preferredFresh.get((hopIndex - 1) % preferredFresh.size());
        }
        if (!fallbackCandidates.isEmpty()) {
            return fallbackCandidates.get((hopIndex - 1) % fallbackCandidates.size());
        }
        for (BusinessInitiationAccount candidate : enterprises) {
            if (!sameAccount(candidate, curChannel, curCode)
                && (currentAccount == null || !sameSocialCode(currentAccount, candidate))) {
                return candidate;
            }
        }
        throw new BusinessValidationException(
            "SCENARIO_NO_ENDORSEE_CANDIDATE",
            "缺少与当前持票人不同的被背书人企业账户"
        );
    }

    private BusinessInitiationAccount pickDistinctCounterparty(
        List<BusinessInitiationAccount> enterprises,
        String curChannel,
        String curCode,
        List<BusinessInitiationAccount> branches
    ) {
        for (BusinessInitiationAccount branch : branches) {
            if (!sameAccount(branch, curChannel, curCode)) {
                return branch;
            }
        }
        for (BusinessInitiationAccount ent : enterprises) {
            if (!sameAccount(ent, curChannel, curCode)) {
                return ent;
            }
        }
        throw new BusinessValidationException("SCENARIO_NO_COUNTERPARTY", "未找到可用对手方账户");
    }

    private BusinessInitiationAccount pickDiscountInvestor(
        ParticipantRoster roster,
        String holderChannel,
        String holderCode,
        BusinessInitiationAccount preferred
    ) {
        if (preferred != null && preferred.isDiscountInvestor()
            && !sameAccount(preferred, holderChannel, holderCode)) {
            return preferred;
        }
        for (BusinessInitiationAccount branch : roster.internalBranches) {
            if (branch.isDiscountInvestor() && !sameAccount(branch, holderChannel, holderCode)) {
                return branch;
            }
        }
        if (!roster.internalBranches.isEmpty()) {
            return roster.internalBranches.get(0);
        }
        throw new BusinessValidationException("SCENARIO_NO_DISCOUNT_INVESTOR", "未找到具备贴现资格的金融机构参与者");
    }

    private BigDecimal resolveFirstSplitAmount(BigDecimal total, List<BigDecimal> requestedSplits) {
        if (requestedSplits != null && !requestedSplits.isEmpty() && requestedSplits.get(0) != null) {
            BigDecimal candidate = requestedSplits.get(0).setScale(2, RoundingMode.HALF_UP);
            if (candidate.compareTo(MIN_UNIT) >= 0 && candidate.compareTo(total) < 0) {
                return candidate;
            }
        }
        BigDecimal fortyPercent = total.multiply(new BigDecimal("0.40")).setScale(2, RoundingMode.HALF_UP);
        if (fortyPercent.compareTo(MIN_UNIT) < 0 || fortyPercent.compareTo(total) >= 0) {
            return total.divide(new BigDecimal("2"), 2, RoundingMode.DOWN);
        }
        return fortyPercent;
    }

    private String buildSplitSubrange(BillRecord bill, BigDecimal splitAmount) {
        BigDecimal std = bill.getStandardAmount() == null ? MIN_UNIT : bill.getStandardAmount();
        long start = bill.getRangeStartNo() == null ? 1L : bill.getRangeStartNo();
        long count = splitAmount.divide(std, 0, RoundingMode.HALF_UP).longValue();
        long end = start + Math.max(1L, count) - 1L;
        return String.format("%012d,%012d", start, end);
    }

    private String formatSubrange(BillRecord bill) {
        if (bill == null || bill.getRangeStartNo() == null || bill.getRangeEndNo() == null) {
            return null;
        }
        return String.format("%012d,%012d", bill.getRangeStartNo(), bill.getRangeEndNo());
    }

    private BillRecord findPreferredActiveBill(String packageNo) {
        List<BillRecord> bills = scenarioFactoryMapper.findBillsByPackageNo(packageNo);
        for (int i = bills.size() - 1; i >= 0; i--) {
            BillRecord b = bills.get(i);
            if (!"已终止".equals(b.getBillStatus()) && !"已结清".equals(b.getBillStatus())
                && !"已结束".equals(b.getCirculationFlag())) {
                return b;
            }
        }
        return bills.isEmpty() ? null : bills.get(bills.size() - 1);
    }

    private BillRecord findBillHeldBy(String packageNo, BusinessInitiationAccount holder) {
        List<BillRecord> bills = scenarioFactoryMapper.findBillsByPackageNo(packageNo);
        for (int i = bills.size() - 1; i >= 0; i--) {
            BillRecord b = bills.get(i);
            if (holder.getChannelCode().equals(b.getCurrentHolderChannelCode())
                && holder.getParticipantCode().equals(b.getCurrentHolderParticipantIdentifier())) {
                return b;
            }
        }
        return null;
    }

    private Map<String, EnterpriseSettlementAccountRecord> preloadSettlementAccountIndex() {
        Map<Long, EnterpriseSettlementAccountRecord> activeSettlementByEnterprise =
            new LinkedHashMap<Long, EnterpriseSettlementAccountRecord>();
        List<EnterpriseSettlementAccountRecord> settlements = businessSubjectMapper.findSettlementAccounts();
        if (settlements != null) {
            for (EnterpriseSettlementAccountRecord sa : settlements) {
                if (sa != null
                    && sa.getEnterpriseId() != null
                    && "ACTIVE".equals(sa.getAccountStatus())
                    && !activeSettlementByEnterprise.containsKey(sa.getEnterpriseId())) {
                    activeSettlementByEnterprise.put(sa.getEnterpriseId(), sa);
                }
            }
        }
        Map<String, EnterpriseSettlementAccountRecord> index =
            new LinkedHashMap<String, EnterpriseSettlementAccountRecord>();
        List<EnterpriseTicketAccountRecord> tickets = businessSubjectMapper.findTicketAccounts();
        if (tickets != null) {
            for (EnterpriseTicketAccountRecord ta : tickets) {
                if (ta == null
                    || !"ACTIVE".equals(ta.getAccountStatus())
                    || ta.getEnterpriseId() == null
                    || ta.getBusinessChannelCode() == null
                    || ta.getAccountNo() == null) {
                    continue;
                }
                EnterpriseSettlementAccountRecord sa = activeSettlementByEnterprise.get(ta.getEnterpriseId());
                if (sa != null) {
                    index.put(ta.getBusinessChannelCode() + "|" + ta.getAccountNo(), sa);
                }
            }
        }
        return index;
    }

    private EnterpriseSettlementAccountRecord resolveSettlementAccount(
        String channelCode,
        String ticketAccountNo
    ) {
        if (blank(channelCode) || blank(ticketAccountNo)) {
            return null;
        }
        Long enterpriseId = null;
        for (EnterpriseTicketAccountRecord ta : businessSubjectMapper.findTicketAccounts()) {
            if (channelCode.equals(ta.getBusinessChannelCode())
                && ticketAccountNo.equals(ta.getAccountNo())
                && "ACTIVE".equals(ta.getAccountStatus())) {
                enterpriseId = ta.getEnterpriseId();
                break;
            }
        }
        if (enterpriseId == null) {
            return null;
        }
        for (EnterpriseSettlementAccountRecord sa : businessSubjectMapper.findSettlementAccounts()) {
            if (enterpriseId.equals(sa.getEnterpriseId())
                && "ACTIVE".equals(sa.getAccountStatus())) {
                return sa;
            }
        }
        return null;
    }

    private String resolveBranchCodeForChannel(String channelCode) {
        List<BusinessInitiationAccount> all = businessInitiationService.accounts();
        for (BusinessInitiationAccount acc : all) {
            if (!acc.isEnterprise() && channelCode.equals(acc.getChannelCode())
                && acc.getParticipantCode() != null && acc.getParticipantCode().matches("[0-9]{9}")) {
                return acc.getParticipantCode();
            }
        }
        return properties.getParticipantB().getParticipantCode();
    }

    private void markRunWaitingExternal(ScenarioFactoryRunRecord run, String message) {
        run.setRunStatus("WAITING_EXTERNAL");
        run.setErrorMessage(null);
        Map<String, Object> summary = new LinkedHashMap<String, Object>();
        summary.put("packageNo", run.getPackageNo());
        summary.put("rootBillId", run.getRootBillId());
        summary.put("waitingReason", message);
        summary.put("canProxyContinue", true);
        run.setSummaryJson(toJson(summary));
        scenarioFactoryMapper.updateRun(run);
    }

    private ScenarioFactoryRequest normalizeRequest(ScenarioFactoryRequest raw) {
        if (raw == null) {
            throw new BusinessValidationException("SCENARIO_PRESET_REQUIRED", "必须指定造票模板 presetCode、自由组合 steps 或自然语言 wishText");
        }
        boolean hasComposable = (raw.getSteps() != null && !raw.getSteps().isEmpty()) || !blank(raw.getWishText());
        String rawPreset = blank(raw.getPresetCode()) ? (hasComposable ? PRESET_COMPOSABLE_RECIPE : null) : raw.getPresetCode();
        if (blank(rawPreset)) {
            throw new BusinessValidationException("SCENARIO_PRESET_REQUIRED", "必须指定造票模板 presetCode、自由组合 steps 或自然语言 wishText");
        }
        ScenarioFactoryRequest req = new ScenarioFactoryRequest();
        String preset = rawPreset.trim().toUpperCase(Locale.ROOT);
        req.setPresetCode(preset);
        req.setWishText(blank(raw.getWishText()) ? null : raw.getWishText().trim());
        int qty = raw.getQuantity() == null ? 1 : raw.getQuantity();
        if (qty < 1 || qty > 20) {
            throw new BusinessValidationException("SCENARIO_QUANTITY_INVALID", "单次批量造票张数必须在 1~20 张之间");
        }
        req.setQuantity(qty);
        req.setDryRun(Boolean.TRUE.equals(raw.getDryRun()));
        req.setSteps(raw.getSteps());
        req.setRunName(raw.getRunName());
        req.setBillType("AC02".equalsIgnoreCase(raw.getBillType()) ? "AC02" : "AC01");
        BigDecimal amt = raw.getAmount() == null ? DEFAULT_AMOUNT : raw.getAmount().setScale(2, RoundingMode.HALF_UP);
        if (amt.compareTo(new BigDecimal("1.00")) < 0) {
            throw new BusinessValidationException("SCENARIO_AMOUNT_TOO_SMALL", "造票金额至少为 1.00 元");
        }
        req.setAmount(amt);
        req.setSplitFlag("0".equals(raw.getSplitFlag()) ? "0" : "1");
        int tenor = raw.getTenorDays() == null ? 90 : raw.getTenorDays();
        if (tenor < 1 || tenor > 180) {
            throw new BusinessValidationException("SCENARIO_TENOR_INVALID", "初始到期天数必须在 1~180 天之间");
        }
        req.setTenorDays(tenor);
        req.setTargetChannelCode(blank(raw.getTargetChannelCode()) ? null : raw.getTargetChannelCode().trim());
        req.setTargetParticipantCode(blank(raw.getTargetParticipantCode()) ? null : raw.getTargetParticipantCode().trim());
        req.setDrawerChannelCode(blank(raw.getDrawerChannelCode()) ? null : raw.getDrawerChannelCode().trim());
        req.setDrawerParticipantCode(blank(raw.getDrawerParticipantCode()) ? null : raw.getDrawerParticipantCode().trim());
        req.setDrawerKeyword(blank(raw.getDrawerKeyword()) ? null : raw.getDrawerKeyword().trim());
        req.setAcceptorChannelCode(blank(raw.getAcceptorChannelCode()) ? null : raw.getAcceptorChannelCode().trim());
        req.setAcceptorParticipantCode(blank(raw.getAcceptorParticipantCode()) ? null : raw.getAcceptorParticipantCode().trim());
        req.setAcceptorKeyword(blank(raw.getAcceptorKeyword()) ? null : raw.getAcceptorKeyword().trim());
        req.setPayeeChannelCode(blank(raw.getPayeeChannelCode()) ? null : raw.getPayeeChannelCode().trim());
        req.setPayeeParticipantCode(blank(raw.getPayeeParticipantCode()) ? null : raw.getPayeeParticipantCode().trim());
        req.setPayeeKeyword(blank(raw.getPayeeKeyword()) ? null : raw.getPayeeKeyword().trim());

        String policy = blank(raw.getExternalPolicy())
            ? (blank(req.getTargetChannelCode()) ? POLICY_INTERNAL_ONLY : POLICY_INTERNAL_BUILD_HANDOFF)
            : raw.getExternalPolicy().trim().toUpperCase(Locale.ROOT);
        req.setExternalPolicy(policy);

        String syncMode = blank(raw.getExternalSyncMode())
            ? SYNC_FINAL_CIM025
            : raw.getExternalSyncMode().trim().toUpperCase(Locale.ROOT);
        req.setExternalSyncMode(syncMode);

        req.setEndorseHops(raw.getEndorseHops());
        req.setSplitAmounts(raw.getSplitAmounts());
        String backType = blank(raw.getBackEndorseType())
            ? BACK_TYPE_DRAWER
            : raw.getBackEndorseType().trim().toUpperCase(Locale.ROOT);
        if (!BACK_TYPE_DRAWER.equals(backType)
            && !BACK_TYPE_PRIOR.equals(backType)
            && !BACK_TYPE_ACCEPTOR.equals(backType)
            && !BACK_TYPE_MULTI.equals(backType)) {
            throw new BusinessValidationException(
                "SCENARIO_BACK_ENDORSE_TYPE_INVALID",
                "回头票类型仅支持 DRAWER_RETURN / PRIOR_ENDORSER_RETURN / ACCEPTOR_RETURN / MULTI_LOOP"
            );
        }
        req.setBackEndorseType(backType);
        if ((PRESET_BACK_ENDORSEMENT.equals(preset) && BACK_TYPE_ACCEPTOR.equals(backType))
            || hasComposableAcceptorReturn(req)) {
            req.setBillType("AC02");
        }
        if (PRESET_COMPOSABLE_RECIPE.equals(preset) && req.getSteps() != null) {
            for (ScenarioRecipeStep st : req.getSteps()) {
                if ("SPLIT".equals(ScenarioWishParserService.normalizeStepType(st.getStepType()))) {
                    req.setSplitFlag("1");
                    int sc = st.getSplitCount() == null ? 3 : st.getSplitCount();
                    if (sc < 1 || sc > 20) {
                        throw new BusinessValidationException("SCENARIO_SPLIT_COUNT_INVALID", "拆包次数必须在 1~20 次之间");
                    }
                    BigDecimal minTotal = MIN_UNIT.multiply(BigDecimal.valueOf(sc + 1L));
                    if (req.getAmount().compareTo(minTotal) < 0) {
                        throw new BusinessValidationException("SCENARIO_SPLIT_AMOUNT_TOO_SMALL", "拆包 " + sc + " 次至少需要票面金额 " + minTotal.toPlainString() + " 元");
                    }
                }
            }
        }

        if (PRESET_CUSTOM_MULTI_SPLIT.equals(preset)) {
            req.setSplitFlag("1");
            int splitCount = raw.getSplitCount() == null ? 10 : raw.getSplitCount();
            if (splitCount < 1 || splitCount > 20) {
                throw new BusinessValidationException(
                    "SCENARIO_SPLIT_COUNT_INVALID",
                    "自定义拆包次数 splitCount 必须在 1~20 次之间"
                );
            }
            BigDecimal minTotal = MIN_UNIT.multiply(BigDecimal.valueOf(splitCount + 1L));
            if (req.getAmount().compareTo(minTotal) < 0) {
                throw new BusinessValidationException(
                    "SCENARIO_SPLIT_AMOUNT_TOO_SMALL",
                    "拆包 " + splitCount + " 次至少需要票面金额 " + minTotal.toPlainString() + " 元"
                );
            }
            req.setSplitCount(splitCount);
            String splitBiz = blank(raw.getSplitBusinessType())
                ? SPLIT_BIZ_MIXED
                : raw.getSplitBusinessType().trim().toUpperCase(Locale.ROOT);
            if (!SPLIT_BIZ_MIXED.equals(splitBiz)
                && !SPLIT_BIZ_ENDORSEMENT.equals(splitBiz)
                && !SPLIT_BIZ_PLEDGE.equals(splitBiz)
                && !SPLIT_BIZ_DISCOUNT.equals(splitBiz)) {
                throw new BusinessValidationException(
                    "SCENARIO_SPLIT_BIZ_TYPE_INVALID",
                    "拆包业务类型仅支持 MIXED / ENDORSEMENT / PLEDGE / DISCOUNT"
                );
            }
            req.setSplitBusinessType(splitBiz);
            String splitMode = blank(raw.getSplitMode())
                ? SPLIT_MODE_REMAINDER
                : raw.getSplitMode().trim().toUpperCase(Locale.ROOT);
            if (!SPLIT_MODE_REMAINDER.equals(splitMode) && !SPLIT_MODE_CASCADE.equals(splitMode)) {
                throw new BusinessValidationException(
                    "SCENARIO_SPLIT_MODE_INVALID",
                    "拆包拓扑模式仅支持 REMAINDER_CHAIN / CASCADE_CHILD"
                );
            }
            req.setSplitMode(splitMode);
            req.setSplitOperations(raw.getSplitOperations());
        } else {
            req.setSplitCount(raw.getSplitCount());
            req.setSplitBusinessType(raw.getSplitBusinessType());
            req.setSplitMode(raw.getSplitMode());
            req.setSplitOperations(raw.getSplitOperations());
        }
        req.setDiscountRate(raw.getDiscountRate());
        req.setSettlementMode(raw.getSettlementMode());
        req.setClaimWorkstationId(raw.getClaimWorkstationId());
        req.setTriggerSource(blank(raw.getTriggerSource())
            ? "WEB_UI"
            : raw.getTriggerSource().trim().toUpperCase(Locale.ROOT));
        return req;
    }

    private boolean shouldSuppressIntermediateOutbox(ScenarioFactoryRequest request) {
        return SYNC_SILENT_PROXY.equals(request.getExternalSyncMode())
            || POLICY_INTERNAL_BUILD_HANDOFF.equals(request.getExternalPolicy())
            || POLICY_INTERNAL_ONLY.equals(request.getExternalPolicy());
    }

    private boolean hasFinishedStep(List<ScenarioFactoryStepRecord> steps, String stepCode) {
        for (ScenarioFactoryStepRecord s : steps) {
            if (stepCode.equals(s.getStepCode())
                && ("COMPLETED".equals(s.getStepStatus()) || "PROXY_SIGNED".equals(s.getStepStatus()))) {
                return true;
            }
        }
        return false;
    }

    private boolean isWaitingStatus(String status) {
        return "WAIT_EXTERNAL_RESPONSE".equals(status) || "ACCEPTANCE_PENDING".equals(status);
    }

    private BusinessInitiationAccount findExactAccount(
        List<BusinessInitiationAccount> list,
        String channelCode,
        String participantCode
    ) {
        if (blank(channelCode) || blank(participantCode)) {
            return null;
        }
        for (BusinessInitiationAccount acc : list) {
            if (channelCode.trim().equals(acc.getChannelCode())
                && participantCode.trim().equals(acc.getParticipantCode())) {
                return acc;
            }
        }
        return null;
    }

    private BusinessInitiationAccount pickFirstNotMatching(
        List<BusinessInitiationAccount> list,
        BusinessInitiationAccount excluded
    ) {
        for (BusinessInitiationAccount acc : list) {
            if (excluded == null || !sameAccount(acc, excluded.getChannelCode(), excluded.getParticipantCode())) {
                return acc;
            }
        }
        return list.get(0);
    }

    private BusinessInitiationAccount pickFirstDistinctEntity(
        List<BusinessInitiationAccount> list,
        BusinessInitiationAccount first,
        BusinessInitiationAccount second
    ) {
        for (BusinessInitiationAccount acc : list) {
            if (first != null && (sameAccount(acc, first.getChannelCode(), first.getParticipantCode())
                || sameSocialCode(acc, first))) {
                continue;
            }
            if (second != null && (sameAccount(acc, second.getChannelCode(), second.getParticipantCode())
                || sameSocialCode(acc, second))) {
                continue;
            }
            return acc;
        }
        return null;
    }

    private boolean sameAccount(BusinessInitiationAccount acc, String channelCode, String participantCode) {
        return acc != null
            && channelCode != null
            && participantCode != null
            && channelCode.equals(acc.getChannelCode())
            && participantCode.equals(acc.getParticipantCode());
    }

    private boolean sameSocialCode(BusinessInitiationAccount left, BusinessInitiationAccount right) {
        return left != null
            && right != null
            && !blank(left.getSocialCode())
            && !blank(right.getSocialCode())
            && left.getSocialCode().trim().equalsIgnoreCase(right.getSocialCode().trim());
    }

    private String extractPackageNo(String message) {
        if (blank(message)) {
            return null;
        }
        Matcher matcher = PACKAGE_NO_PATTERN.matcher(message);
        return matcher.find() ? matcher.group(1) : null;
    }

    private boolean hasComposableAcceptorReturn(ScenarioFactoryRequest req) {
        if (req == null || !PRESET_COMPOSABLE_RECIPE.equals(req.getPresetCode()) || req.getSteps() == null) {
            return false;
        }
        for (ScenarioRecipeStep step : req.getSteps()) {
            if ("BACK_ENDORSE".equals(ScenarioWishParserService.normalizeStepType(step.getStepType()))
                && BACK_TYPE_ACCEPTOR.equalsIgnoreCase(step.getBackEndorseType())) {
                return true;
            }
        }
        return false;
    }

    private String defaultRunName(ScenarioFactoryRequest request) {
        if (request == null) {
            return "场景造票";
        }
        if (PRESET_COMPOSABLE_RECIPE.equals(request.getPresetCode())) {
            if (!blank(request.getWishText())) {
                return truncate("许愿造票：" + request.getWishText().trim(), 60);
            }
            List<ScenarioRecipeStep> steps = request.getSteps();
            if (steps == null || steps.isEmpty()) {
                return "自由组合：" + ("AC02".equals(request.getBillType()) ? "商票" : "银票");
            }
            List<String> tags = new ArrayList<String>();
            for (ScenarioRecipeStep s : steps) {
                String st = ScenarioWishParserService.normalizeStepType(s.getStepType());
                if ("ENDORSE".equals(st)) tags.add("背书" + (s.getHops() == null ? 2 : s.getHops()) + "手");
                else if ("SPLIT".equals(st)) tags.add("拆包" + (s.getSplitCount() == null ? 3 : s.getSplitCount()) + "笔");
                else if ("BACK_ENDORSE".equals(st)) tags.add("回头票");
                else if ("PLEDGE".equals(st)) tags.add("质押");
                else if ("DISCOUNT_BUYOUT".equals(st)) tags.add("买断贴现");
                else if ("DISCOUNT_REPO".equals(st)) tags.add("回购贴现");
                else if ("TIME_WARP".equals(st)) tags.add("调期");
                else if ("DISHONOR".equals(st)) tags.add("拒付追索");
                else if ("FREEZE".equals(st)) tags.add("司法冻结");
                else if ("PLEDGE_RELEASE".equals(st)) tags.add("质押解除");
            }
            return truncate("自由组合：" + String.join("+", tags), 60);
        }
        return defaultRunName(request.getPresetCode());
    }

    private String defaultRunName(String presetCode) {
        if (PRESET_READY_SPLITTABLE.equals(presetCode)) {
            return "已收票可拆分电票";
        }
        if (PRESET_SPLIT_MULTI_ENDORSE.equals(presetCode)) {
            return "拆包+多手背书星图票";
        }
        if (PRESET_PLEDGED_ACTIVE.equals(presetCode)) {
            return "已质押待解押票";
        }
        if (PRESET_DISCOUNT_BUYOUT.equals(presetCode)) {
            return "买断式贴现已结清票";
        }
        if (PRESET_DISCOUNT_REPO_NEAR_DUE.equals(presetCode)) {
            return "回购式贴现临期票";
        }
        if (PRESET_DUE_TOMORROW.equals(presetCode)) {
            return "T-1 明日到期提示付款票";
        }
        if (PRESET_DISHONORED_RECOURSE.equals(presetCode)) {
            return "已拒付待追索票";
        }
        if (PRESET_TRADE_READY.equals(presetCode)) {
            return "转贴现/再贴现前置合规票";
        }
        if (PRESET_BACK_ENDORSEMENT.equals(presetCode)) {
            return "回头背书闭环票";
        }
        if (PRESET_CUSTOM_MULTI_SPLIT.equals(presetCode)) {
            return "自定义多次拆包交易票";
        }
        return "场景造票：" + presetCode;
    }

    private Map<String, Object> presetMeta(
        String code,
        String title,
        String category,
        String chain,
        String description,
        String defaultAmount,
        int defaultTenorDays
    ) {
        Map<String, Object> map = new LinkedHashMap<String, Object>();
        map.put("presetCode", code);
        map.put("title", title);
        map.put("category", category);
        map.put("chain", chain);
        map.put("description", description);
        map.put("defaultAmount", defaultAmount);
        map.put("defaultTenorDays", defaultTenorDays);
        return map;
    }

    private Map<String, Object> optionMeta(String code, String label, String description) {
        Map<String, Object> map = new LinkedHashMap<String, Object>();
        map.put("code", code);
        map.put("label", label);
        map.put("description", description);
        return map;
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception exception) {
            return "{}";
        }
    }

    private <T> T fromJson(String json, Class<T> type) {
        if (blank(json)) {
            return null;
        }
        try {
            return objectMapper.readValue(json, type);
        } catch (Exception exception) {
            return null;
        }
    }

    private String truncate(String text, int maxLen) {
        if (text == null) {
            return null;
        }
        return text.length() <= maxLen ? text : text.substring(0, maxLen);
    }

    private boolean blank(String value) {
        return value == null || value.trim().isEmpty();
    }

    private static String mapStrIgnoreCase(Map<String, Object> map, String key) {
        if (map == null || key == null) {
            return "";
        }
        for (Map.Entry<String, Object> entry : map.entrySet()) {
            if (entry.getKey() != null && entry.getKey().equalsIgnoreCase(key) && entry.getValue() != null) {
                return String.valueOf(entry.getValue()).trim();
            }
        }
        return "";
    }

    @FunctionalInterface
    private interface XmlSupplier {
        String build(String messageId, LocalDateTime now);
    }

    private static final class StepExecutionResult {
        private final ScenarioFactoryStepRecord step;
        private final InboundResult inboundResult;
        private final boolean waitingExternal;

        private StepExecutionResult(
            ScenarioFactoryStepRecord step,
            InboundResult inboundResult,
            boolean waitingExternal
        ) {
            this.step = step;
            this.inboundResult = inboundResult;
            this.waitingExternal = waitingExternal;
        }
    }

    private static final class ParticipantRoster {
        private final BusinessInitiationAccount drawer;
        private final BusinessInitiationAccount acceptor;
        private final BusinessInitiationAccount internalPayee;
        private final BusinessInitiationAccount targetExternalEnterprise;
        private final BusinessInitiationAccount targetExternalBranch;
        private final List<BusinessInitiationAccount> internalEnterprises;
        private final List<BusinessInitiationAccount> internalBranches;

        private ParticipantRoster(
            BusinessInitiationAccount drawer,
            BusinessInitiationAccount acceptor,
            BusinessInitiationAccount internalPayee,
            BusinessInitiationAccount targetExternalEnterprise,
            BusinessInitiationAccount targetExternalBranch,
            List<BusinessInitiationAccount> internalEnterprises,
            List<BusinessInitiationAccount> internalBranches
        ) {
            this.drawer = drawer;
            this.acceptor = acceptor;
            this.internalPayee = internalPayee;
            this.targetExternalEnterprise = targetExternalEnterprise;
            this.targetExternalBranch = targetExternalBranch;
            this.internalEnterprises = internalEnterprises;
            this.internalBranches = internalBranches;
        }
    }
}
