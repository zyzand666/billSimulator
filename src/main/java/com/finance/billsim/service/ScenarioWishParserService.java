package com.finance.billsim.service;

import com.finance.billsim.web.ScenarioFactoryRequest;
import com.finance.billsim.web.ScenarioRecipeStep;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/**
 * 自然语言“许愿式造票”解析与 CPES 组合配方预检服务（纯离线规则引擎，零外部大模型依赖）。
 *
 * <p>同时服务于：
 * <ol>
 *   <li>前端造票工作台顶部的「一句话许愿解析」栏；</li>
 *   <li>内网 AI / MCP 调用 {@code cpes_create_scenario_bill(wishText=...)} 时的直接自然语言解析与 {@code dryRun=true} 预演。</li>
 * </ol>
 */
@Service
public class ScenarioWishParserService {
    private static final String CN_NUM = "(?:二十|十[一二两三四五六七八九]?|[一二两三四五六七八九]|[0-9]{1,2})";

    /** 仅匹配「张/份」作为票据张数，绝不误把「拆包3笔」「拆成4张」当成批量张数。 */
    private static final Pattern QTY_PATTERN = Pattern.compile(
        "(?<!拆包)(?<!拆分)(?<!拆出)(?<!拆成)(?<!拆)(" + CN_NUM + ")\\s*[张份]"
    );

    /** 阿拉伯数字 + 万/w/W（支持千分位与小数，如 50万 / 20w / 100W / 25.5万元）。 */
    private static final Pattern AMOUNT_ARABIC_WAN_PATTERN = Pattern.compile(
        "([0-9][0-9,]*(?:\\.[0-9]+)?)\\s*[万wW](?:元)?"
    );
    /** 中文大写/口语金额（如 一百万 / 两百万 / 五十万 / 十万 / 五万）。 */
    private static final Pattern AMOUNT_CN_WAN_PATTERN = Pattern.compile(
        "([一二两三四五六七八九十百]+)\\s*(百万|千万|万)(?:元)?"
    );
    /** 明确带「元/块」或金额前缀的阿拉伯数字（支持千分位，如 500,000元 / 面额200000 / 金额 150,000.50）。 */
    private static final Pattern AMOUNT_YUAN_PATTERN = Pattern.compile(
        "(?:(?:单张|每张)?(?:面额|金额|票面)(?:是|为|:|：)?\\s*([0-9][0-9,]*(?:\\.[0-9]{1,2})?)(?:\\s*[元块])?|([0-9][0-9,]*(?:\\.[0-9]{1,2})?)\\s*[元块])"
    );

    private static final Pattern TENOR_DAYS_PATTERN = Pattern.compile("([0-9]{1,3})\\s*天(?:后到期|期|期限|到期)");
    private static final Pattern TENOR_MONTHS_PATTERN = Pattern.compile("([1-6一二三四五六])\\s*个月");

    /** 排除「回头背书」的普通连续背书匹配。 */
    private static final Pattern ENDORSE_HOPS_PATTERN = Pattern.compile(
        "(?<!回头)(?:连续)?背书\\s*(" + CN_NUM + ")\\s*[手次笔]"
    );
    private static final Pattern BACK_ENDORSE_HOPS_PATTERN = Pattern.compile(
        "回头(?:背书|流转)?\\s*(" + CN_NUM + ")\\s*[手次]"
    );
    private static final Pattern SPLIT_COUNT_PATTERN = Pattern.compile(
        "(?:混合|背书|质押|贴现|级联)?(?:拆包|拆分|拆出|拆)\\s*(" + CN_NUM + ")\\s*[手次笔份张]?"
    );
    private static final Pattern SPLIT_INTO_PATTERN = Pattern.compile(
        "拆成\\s*(" + CN_NUM + ")\\s*[张份笔块]"
    );

    private static final Pattern RATE_PCT_PATTERN = Pattern.compile("(?:利率|年化)\\s*([0-9]+(?:\\.[0-9]+)?)\\s*%");
    private static final Pattern OVERDUE_DAYS_PATTERN = Pattern.compile("逾期\\s*([0-9]{1,2})\\s*天");
    private static final Pattern CHANNEL_EXPLICIT_PATTERN = Pattern.compile(
        "(?:外部)?(?:渠道|交付|推给|推送给?|发给|送给|交棒)(?:给|至|到)?(?:外部)?(?:渠道)?\\s*([0-9]{6})"
    );
    private static final Pattern ANY_SIX_DIGIT_PATTERN = Pattern.compile("(?<![0-9])([0-9]{6})(?![0-9]|\\s*[元块万wW])");

    /** 主体名称捕获边界：遇到标点、空白或下一角色/动作词立即截断，且绝不把「出票人回头」「承兑人回头」误当成主体名。 */
    private static final String PARTY_VALUE = "([^，,。；;、\\s]+?)";
    private static final String PARTY_STOP = "(?=$|[，,。；;、\\s]|出票人|承兑人|收票人|收款人|其中|并且|然后|再|背书|拆包|拆分|拆出|拆成|回头|质押|贴现|买断|回购|到期|明日|明天|今日|今天|逾期|拒付|追索|交付|推给|发给)";

    private static final Pattern DRAWER_KV_PATTERN = Pattern.compile(
        "出票人(?!回头|回流)(?:是|为|:|：)?\\s*" + PARTY_VALUE + PARTY_STOP
    );
    private static final Pattern DRAWER_BY_PATTERN = Pattern.compile(
        "由\\s*" + PARTY_VALUE + "\\s*出票"
    );
    private static final Pattern ACCEPTOR_KV_PATTERN = Pattern.compile(
        "承兑人(?!回头|回流)(?:是|为|:|：)?\\s*" + PARTY_VALUE + PARTY_STOP
    );
    private static final Pattern ACCEPTOR_BY_PATTERN = Pattern.compile(
        "(?:由|、|，|,)\\s*([^，,。；;、\\s出票人收票人]+?)\\s*承兑(?!汇票|人)"
    );
    private static final Pattern PAYEE_KV_PATTERN = Pattern.compile(
        "(?:收票人|收款人)(?!回头|回流)(?:是|为|:|：)?\\s*" + PARTY_VALUE + PARTY_STOP
    );
    private static final Pattern PAYEE_TO_PATTERN = Pattern.compile(
        "(?:签发给|收票给|开给)\\s*" + PARTY_VALUE + PARTY_STOP
    );

    private final BusinessInitiationService businessInitiationService;

    public ScenarioWishParserService(BusinessInitiationService businessInitiationService) {
        this.businessInitiationService = businessInitiationService;
    }

    /**
     * 解析一句中文/英文自然语言许愿为结构化 {@link ScenarioFactoryRequest}（{@code COMPOSABLE_RECIPE}），
     * 并附带反译确认句、CPES 合规联动说明、解析警告与预计协议报文链。
     */
    public Map<String, Object> parseWish(String rawWishText) {
        String text = rawWishText == null ? "" : rawWishText.trim();
        if (text.isEmpty()) {
            throw new BusinessValidationException("SCENARIO_WISH_EMPTY", "请输入造票描述，例如：出3张50万银票，背书2手，回头票，拆包3笔，明日到期");
        }

        ScenarioFactoryRequest req = new ScenarioFactoryRequest();
        req.setPresetCode(ScenarioFactoryService.PRESET_COMPOSABLE_RECIPE);
        req.setWishText(text);
        req.setBillType("AC01");
        req.setAmount(new BigDecimal("100000.00"));
        req.setSplitFlag("1");
        req.setTenorDays(90);
        req.setQuantity(1);
        req.setExternalPolicy(ScenarioFactoryService.POLICY_INTERNAL_ONLY);
        req.setExternalSyncMode(ScenarioFactoryService.SYNC_FINAL_CIM025);

        List<String> adjustments = new ArrayList<String>();
        List<String> parseWarnings = new ArrayList<String>();

        // 1. 批量张数（仅识别「张/份」且排除拆包/拆成）
        Matcher qtyMatcher = QTY_PATTERN.matcher(text);
        if (qtyMatcher.find()) {
            int qty = parseChineseOrDigitInt(qtyMatcher.group(1), 1);
            if (qty > 20) {
                qty = 20;
                adjustments.add("单次批量造票上限为 20 张，已自动收敛为 20 张");
            }
            req.setQuantity(Math.max(1, qty));
        }

        // 2. 票据类型
        String upper = text.toUpperCase(Locale.ROOT);
        if (text.contains("商票") || text.contains("商业承兑") || upper.contains("AC02")) {
            req.setBillType("AC02");
        } else if (text.contains("银票") || text.contains("财票") || text.contains("银行承兑") || upper.contains("AC01")) {
            req.setBillType("AC01");
        }

        // 3. 票面金额（优先 万/w/W -> 中文万/百万 -> 千分位元/金额前缀）
        BigDecimal parsedAmount = parseAmount(text);
        if (parsedAmount != null && parsedAmount.compareTo(new BigDecimal("1.00")) >= 0) {
            req.setAmount(parsedAmount);
        }

        // 4. 可拆分标识
        if (text.contains("不可拆") || text.contains("不能拆") || text.contains("不要拆")
            || text.contains("整张") || text.contains("不拆")) {
            req.setSplitFlag("0");
        }

        // 5. 初始期限（支持 N天 / N个月 / 半年期）
        Matcher tenorDaysMatcher = TENOR_DAYS_PATTERN.matcher(text);
        if (tenorDaysMatcher.find()) {
            int days = Integer.parseInt(tenorDaysMatcher.group(1));
            req.setTenorDays(Math.max(1, Math.min(180, days)));
        } else if (text.contains("半年")) {
            req.setTenorDays(180);
        } else {
            Matcher tenorMonthMatcher = TENOR_MONTHS_PATTERN.matcher(text);
            if (tenorMonthMatcher.find()) {
                int months = parseChineseOrDigitInt(tenorMonthMatcher.group(1), 3);
                req.setTenorDays(Math.max(1, Math.min(180, months * 30)));
            }
        }

        // 6. 贴现利率与清算方式
        Matcher rateMatcher = RATE_PCT_PATTERN.matcher(text);
        BigDecimal parsedRate = null;
        if (rateMatcher.find()) {
            parsedRate = new BigDecimal(rateMatcher.group(1))
                .divide(new BigDecimal("100"), 4, RoundingMode.HALF_UP);
            req.setDiscountRate(parsedRate);
        }
        if (upper.contains("DVP") || upper.contains("ST01") || text.contains("线上清算")) {
            req.setSettlementMode("ST01");
        } else if (upper.contains("FOP") || upper.contains("ST02") || text.contains("线下清算")) {
            req.setSettlementMode("ST02");
        }

        // 7. 三方主体关键字识别（排除「出票人回头」「承兑人回头」「收款人回头」误匹配）
        String drawerKw = extractPartyKeyword(text, DRAWER_KV_PATTERN, DRAWER_BY_PATTERN);
        if (drawerKw != null) {
            req.setDrawerKeyword(drawerKw);
        }
        String acceptorKw = extractPartyKeyword(text, ACCEPTOR_KV_PATTERN, ACCEPTOR_BY_PATTERN);
        if (acceptorKw != null) {
            req.setAcceptorKeyword(acceptorKw);
        }
        String payeeKw = extractPartyKeyword(text, PAYEE_KV_PATTERN, PAYEE_TO_PATTERN);
        if (payeeKw != null) {
            req.setPayeeKeyword(payeeKw);
        }

        // 8. 按原句中出现的先后顺序收集组合流转步骤
        List<PositionedStep> positioned = new ArrayList<PositionedStep>();

        // 8.1 回头票（支持明确回头手数与 4 种回头类型）
        int backIdx = indexOfAny(
            text,
            "承兑人回头", "出票人回头", "前手回头", "收款人回头", "收票人回头",
            "多次循环", "多次回头", "循环空转", "循环回头", "回头背书", "回头票", "回头给", "回头"
        );
        if (backIdx >= 0) {
            ScenarioRecipeStep step = new ScenarioRecipeStep();
            step.setStepType("BACK_ENDORSE");
            int backHops = 2;
            Matcher bhMatcher = BACK_ENDORSE_HOPS_PATTERN.matcher(text);
            if (bhMatcher.find()) {
                backHops = Math.max(1, Math.min(5, parseChineseOrDigitInt(bhMatcher.group(1), 2)));
            }
            step.setHops(backHops);

            if (text.contains("承兑人回头") || text.contains("回头给承兑")) {
                step.setBackEndorseType(ScenarioFactoryService.BACK_TYPE_ACCEPTOR);
                if (!"AC02".equals(req.getBillType())) {
                    req.setBillType("AC02");
                    adjustments.add("识别到「承兑人回头」，已自动切换票据类型为商票（AC02）");
                }
            } else if (text.contains("多次循环") || text.contains("多次回头")
                || text.contains("循环空转") || text.contains("循环回头")
                || text.matches(".*回头\\s*[2-9两二三四五]\\s*次.*")) {
                step.setBackEndorseType(ScenarioFactoryService.BACK_TYPE_MULTI);
            } else if (text.contains("前手回头") || text.contains("收款人回头")
                || text.contains("收票人回头") || text.contains("回头给前手") || text.contains("回头给收")) {
                step.setBackEndorseType(ScenarioFactoryService.BACK_TYPE_PRIOR);
            } else {
                step.setBackEndorseType(ScenarioFactoryService.BACK_TYPE_DRAWER);
            }
            positioned.add(new PositionedStep(backIdx, step));
        }

        // 8.2 连续背书（严格排除「回头背书」与「背书拆包」避免重复生成）
        Matcher endorseMatcher = ENDORSE_HOPS_PATTERN.matcher(text);
        if (endorseMatcher.find()) {
            ScenarioRecipeStep step = new ScenarioRecipeStep();
            step.setStepType("ENDORSE");
            int hops = Math.max(1, Math.min(5, parseChineseOrDigitInt(endorseMatcher.group(1), 2)));
            step.setHops(hops);
            positioned.add(new PositionedStep(endorseMatcher.start(), step));
        } else if (text.contains("背书") && backIdx < 0 && !text.contains("背书拆包") && !text.contains("背书拆")) {
            ScenarioRecipeStep step = new ScenarioRecipeStep();
            step.setStepType("ENDORSE");
            step.setHops(2);
            positioned.add(new PositionedStep(text.indexOf("背书"), step));
        }

        // 8.3 多次拆包（支持 拆包3手 / 拆3笔 / 拆成4张 / 混合拆包5次 / 质押拆包 / 贴现拆包 / 级联深拆）
        int splitIdx = -1;
        int splitCount = 3;
        Matcher splitIntoMatcher = SPLIT_INTO_PATTERN.matcher(text);
        Matcher splitMatcher = SPLIT_COUNT_PATTERN.matcher(text);
        if (splitIntoMatcher.find()) {
            splitIdx = splitIntoMatcher.start();
            int totalPieces = parseChineseOrDigitInt(splitIntoMatcher.group(1), 4);
            splitCount = Math.max(1, Math.min(20, totalPieces - 1));
        } else if (splitMatcher.find()) {
            splitIdx = splitMatcher.start();
            splitCount = Math.max(1, Math.min(20, parseChineseOrDigitInt(splitMatcher.group(1), 3)));
        } else if (text.contains("拆包") || text.contains("星图")) {
            splitIdx = indexOfAny(text, "拆包", "星图");
            splitCount = 3;
        }
        if (splitIdx >= 0) {
            ScenarioRecipeStep step = new ScenarioRecipeStep();
            step.setStepType("SPLIT");
            step.setSplitCount(splitCount);
            if (text.contains("质押拆包") || text.contains("纯质押拆")) {
                step.setSplitBusinessType(ScenarioFactoryService.SPLIT_BIZ_PLEDGE);
            } else if (text.contains("贴现拆包") || text.contains("纯贴现拆")) {
                step.setSplitBusinessType(ScenarioFactoryService.SPLIT_BIZ_DISCOUNT);
            } else if (text.contains("混合拆") || text.contains("混合轮转") || text.contains("混合")) {
                step.setSplitBusinessType(ScenarioFactoryService.SPLIT_BIZ_MIXED);
            } else {
                step.setSplitBusinessType(ScenarioFactoryService.SPLIT_BIZ_ENDORSEMENT);
            }
            if (text.contains("级联") || text.contains("深拆") || text.contains("多级")) {
                step.setSplitMode(ScenarioFactoryService.SPLIT_MODE_CASCADE);
            } else {
                step.setSplitMode(ScenarioFactoryService.SPLIT_MODE_REMAINDER);
            }
            if ("0".equals(req.getSplitFlag())) {
                req.setSplitFlag("1");
                adjustments.add("包含「拆包」环节，已自动开启可拆分标识（splitFlag=1）");
            }
            positioned.add(new PositionedStep(splitIdx, step));
        }

        // 8.4 质押
        int pledgeIdx = (text.contains("质押拆包") || text.contains("纯质押拆"))
            ? -1
            : indexOfAny(text, "质押", "待解押");
        if (pledgeIdx >= 0) {
            ScenarioRecipeStep step = new ScenarioRecipeStep();
            step.setStepType("PLEDGE");
            positioned.add(new PositionedStep(pledgeIdx, step));
        }

        // 8.5 贴现 / 转贴现前置
        int repoDiscIdx = indexOfAny(text, "回购贴现", "回购式贴现", "BC09");
        int tradeReadyIdx = indexOfAny(text, "转贴现", "再贴现");
        int buyoutIdx = (text.contains("贴现拆包") || text.contains("纯贴现拆"))
            ? -1
            : indexOfAny(text, "买断贴现", "买断式贴现", "贴现", "BC08");
        if (repoDiscIdx >= 0) {
            ScenarioRecipeStep step = new ScenarioRecipeStep();
            step.setStepType("DISCOUNT_REPO");
            step.setDiscountRate(parsedRate);
            step.setSettlementMode(req.getSettlementMode());
            step.setOpenRepoWindow(Boolean.TRUE);
            positioned.add(new PositionedStep(repoDiscIdx, step));
        } else if (tradeReadyIdx >= 0 || buyoutIdx >= 0) {
            ScenarioRecipeStep step = new ScenarioRecipeStep();
            step.setStepType("DISCOUNT_BUYOUT");
            step.setDiscountRate(parsedRate);
            step.setSettlementMode(req.getSettlementMode());
            step.setTradeReady(tradeReadyIdx >= 0);
            if (tradeReadyIdx >= 0 && req.getTenorDays() < 120) {
                req.setTenorDays(120);
            }
            positioned.add(new PositionedStep(tradeReadyIdx >= 0 ? tradeReadyIdx : buyoutIdx, step));
        }

        // 8.6 单票时空机调期（支持 明天/明日、今天/今日/当天/当日、昨天/昨日/逾期N天/临期）
        int warpIdx = indexOfAny(
            text,
            "明日到期", "明天到期", "T-1", "t-1",
            "今日到期", "今天到期", "当日到期", "当天到期", "T=0", "t=0",
            "昨日到期", "昨天到期", "已逾期", "逾期", "临期"
        );
        if (warpIdx >= 0) {
            ScenarioRecipeStep step = new ScenarioRecipeStep();
            step.setStepType("TIME_WARP");
            Matcher overdueDays = OVERDUE_DAYS_PATTERN.matcher(text);
            if (overdueDays.find()) {
                step.setDueOffsetDays(-Math.max(1, Integer.parseInt(overdueDays.group(1))));
            } else if (text.contains("已逾期") || text.contains("逾期") || text.contains("昨日到期") || text.contains("昨天到期")) {
                step.setDueOffsetDays(-1);
            } else if (text.contains("今日到期") || text.contains("今天到期")
                || text.contains("当日到期") || text.contains("当天到期") || upper.contains("T=0")) {
                step.setDueOffsetDays(0);
                if (text.contains("提示付款")) {
                    step.setTriggerPromptPayment(Boolean.TRUE);
                }
            } else {
                step.setDueOffsetDays(1);
            }
            positioned.add(new PositionedStep(warpIdx, step));
        }

        // 8.7 司法冻结 / 质押解除
        int freezeIdx = indexOfAny(text, "司法冻结", "冻结票", "冻结");
        if (freezeIdx >= 0 && !text.contains("解冻")) {
            ScenarioRecipeStep step = new ScenarioRecipeStep();
            step.setStepType("FREEZE");
            positioned.add(new PositionedStep(freezeIdx, step));
        }
        int pledgeRelIdx = indexOfAny(text, "解质押", "质押解除", "解除质押");
        if (pledgeRelIdx >= 0 && !text.contains("待解押")) {
            ScenarioRecipeStep step = new ScenarioRecipeStep();
            step.setStepType("PLEDGE_RELEASE");
            positioned.add(new PositionedStep(pledgeRelIdx, step));
        }

        // 8.8 拒付待追索
        int dishonorIdx = indexOfAny(text, "拒付", "追索", "待追索");
        if (dishonorIdx >= 0) {
            ScenarioRecipeStep step = new ScenarioRecipeStep();
            step.setStepType("DISHONOR");
            positioned.add(new PositionedStep(dishonorIdx, step));
        }

        Collections.sort(positioned, Comparator.comparingInt(p -> p.position));
        List<ScenarioRecipeStep> orderedSteps = new ArrayList<ScenarioRecipeStep>();
        for (PositionedStep ps : positioned) {
            orderedSteps.add(ps.step);
        }
        req.setSteps(orderedSteps);

        // 9. 外部渠道交付识别（只匹配系统中真实存在的外部渠道，避免把 100000 金额误当渠道号）
        String targetChannel = resolveExternalChannelFromWish(text, parseWarnings);
        if (targetChannel != null) {
            req.setTargetChannelCode(targetChannel);
            if (text.contains("等真签收") || text.contains("等待真实签收") || text.contains("真实签收")) {
                req.setExternalPolicy(ScenarioFactoryService.POLICY_WAIT_REAL_EXTERNAL);
                req.setExternalSyncMode(ScenarioFactoryService.SYNC_STOP_BEFORE_LAST_SIGN);
            } else if (text.contains("全流程") || text.contains("代签加速")) {
                req.setExternalPolicy(ScenarioFactoryService.POLICY_PROXY_AUTO_SIGN);
                req.setExternalSyncMode(ScenarioFactoryService.SYNC_FINAL_CIM025);
            } else {
                req.setExternalPolicy(ScenarioFactoryService.POLICY_INTERNAL_BUILD_HANDOFF);
                req.setExternalSyncMode(ScenarioFactoryService.SYNC_FINAL_CIM025);
            }
        }

        // 10. 自动匹配系统真实主体账号，未命中时明确提示
        enrichMatchedParties(req, adjustments, parseWarnings);

        Map<String, Object> preview = previewRecipe(req, adjustments, parseWarnings);
        preview.put("wishText", text);
        return preview;
    }

    public Map<String, Object> previewRecipe(ScenarioFactoryRequest req, List<String> initialAdjustments) {
        return previewRecipe(req, initialAdjustments, null);
    }

    /**
     * 对任意结构化造票请求生成实时预演结果（含 CPES 合规校验、主体解析预览、反译自然语言确认句及预计报文链）。
     */
    public Map<String, Object> previewRecipe(
        ScenarioFactoryRequest req,
        List<String> initialAdjustments,
        List<String> initialWarnings
    ) {
        List<String> adjustments = new ArrayList<String>();
        if (initialAdjustments != null) {
            adjustments.addAll(initialAdjustments);
        }
        List<String> warnings = new ArrayList<String>();
        if (initialWarnings != null) {
            warnings.addAll(initialWarnings);
        }

        List<ScenarioRecipeStep> steps = req.getSteps() == null
            ? Collections.<ScenarioRecipeStep>emptyList()
            : req.getSteps();

        int buyoutIdx = -1;
        int dishonorIdx = -1;
        int splitIdx = -1;
        int backIdx = -1;
        for (int i = 0; i < steps.size(); i++) {
            String st = normalizeStepType(steps.get(i).getStepType());
            if ("DISCOUNT_BUYOUT".equals(st) && buyoutIdx < 0) buyoutIdx = i;
            if ("DISHONOR".equals(st) && dishonorIdx < 0) dishonorIdx = i;
            if ("SPLIT".equals(st) && splitIdx < 0) splitIdx = i;
            if ("BACK_ENDORSE".equals(st) && backIdx < 0) backIdx = i;

            if ("BACK_ENDORSE".equals(st)
                && ScenarioFactoryService.BACK_TYPE_ACCEPTOR.equalsIgnoreCase(steps.get(i).getBackEndorseType())
                && !"AC02".equalsIgnoreCase(req.getBillType())) {
                req.setBillType("AC02");
                adjustments.add("「承兑人回头」仅适用于商业承兑汇票，已自动切换为 AC02");
            }
            if ("SPLIT".equals(st) && "0".equals(req.getSplitFlag())) {
                req.setSplitFlag("1");
                adjustments.add("包含拆包步骤，已自动开启可拆分标识（splitFlag=1）");
            }
            if (buyoutIdx >= 0 && i > buyoutIdx && ("ENDORSE".equals(st) || "BACK_ENDORSE".equals(st) || "PLEDGE".equals(st))) {
                warnings.add("第 " + (buyoutIdx + 1) + " 步已买断贴现，其后的「" + stepLabel(steps.get(i)) + "」需针对未贴现子票或调整到贴现之前执行。");
            }
            if (dishonorIdx >= 0 && i > dishonorIdx && !"TIME_WARP".equals(st)) {
                warnings.add("第 " + (dishonorIdx + 1) + " 步已触发到期拒付，建议将其放在流转链路最后一步。");
            }
        }
        if (splitIdx >= 0 && backIdx > splitIdx) {
            adjustments.add("当前顺序为「先拆包 → 后回头」：仅母票主尾票会形成回头票闭环；若希望全部拆分子票均带回头票标记，可将「回头票」移到「拆包」之前。");
        }

        int qty = req.getQuantity() == null ? 1 : Math.max(1, Math.min(20, req.getQuantity()));
        int estBillsPerPkg = 1;
        List<String> protocolSteps = new ArrayList<String>();
        protocolSteps.add("NES.001 出票信息登记");
        protocolSteps.add("NES.002 提示承兑签收");
        protocolSteps.add("NES.003 提示收票签收");

        List<String> stepSummaries = new ArrayList<String>();
        for (ScenarioRecipeStep s : steps) {
            String st = normalizeStepType(s.getStepType());
            if ("ENDORSE".equals(st)) {
                int hops = s.getHops() == null ? 2 : Math.max(1, Math.min(5, s.getHops()));
                protocolSteps.add("NES.006 连续背书 × " + hops + " 手");
                stepSummaries.add("连续背书 " + hops + " 手");
            } else if ("BACK_ENDORSE".equals(st)) {
                String bt = backEndorseLabel(s.getBackEndorseType());
                protocolSteps.add("NES.006 回头背书闭环（" + bt + "）");
                stepSummaries.add(bt);
            } else if ("SPLIT".equals(st)) {
                int cnt = s.getSplitCount() == null ? 3 : Math.max(1, Math.min(20, s.getSplitCount()));
                estBillsPerPkg += cnt;
                String biz = splitBizLabel(s.getSplitBusinessType());
                protocolSteps.add("拆包交易 × " + cnt + " 笔（" + biz + "）");
                stepSummaries.add("拆包 " + cnt + " 笔（" + biz + "）");
            } else if ("PLEDGE".equals(st)) {
                protocolSteps.add("NES.009 质押申请与签收");
                stepSummaries.add("质押签收");
            } else if ("DISCOUNT_BUYOUT".equals(st)) {
                protocolSteps.add("NES.007 买断式贴现（BC08）");
                stepSummaries.add(Boolean.TRUE.equals(s.getTradeReady()) ? "银行买断贴现（转贴现合规）" : "买断式贴现");
            } else if ("DISCOUNT_REPO".equals(st)) {
                protocolSteps.add("NES.007 回购式贴现（BC09）");
                if (!Boolean.FALSE.equals(s.getOpenRepoWindow())) {
                    protocolSteps.add("单票时空机 · 打开回购赎回窗口");
                }
                stepSummaries.add("回购式贴现");
            } else if ("TIME_WARP".equals(st)) {
                String wl = warpLabel(s.getDueOffsetDays());
                protocolSteps.add("单票时空机 · " + wl);
                stepSummaries.add(wl);
            } else if ("DISHONOR".equals(st)) {
                protocolSteps.add("单票时空机 · 折叠至当日到期 (T=0)");
                protocolSteps.add("NES.011 提示付款并拒付 (SU01)");
                stepSummaries.add("到期拒付待追索");
            } else if ("FREEZE".equals(st)) {
                protocolSteps.add("CIM.023 司法冻结登记 (ST01 → RS03)");
                stepSummaries.add("司法冻结");
            } else if ("PLEDGE_RELEASE".equals(st)) {
                protocolSteps.add("NES.010 质押解除与签收");
                stepSummaries.add("质押解除");
            }
        }
        if (req.getTargetChannelCode() != null && !req.getTargetChannelCode().trim().isEmpty()
            && !ScenarioFactoryService.POLICY_INTERNAL_ONLY.equals(req.getExternalPolicy())) {
            protocolSteps.add("CIM.003 + CIM.025 下行交付外部渠道 " + req.getTargetChannelCode().trim());
        }

        String billTypeName = "AC02".equalsIgnoreCase(req.getBillType()) ? "商业承兑汇票(AC02)" : "银票/财票(AC01)";
        BigDecimal amt = req.getAmount() == null ? new BigDecimal("100000.00") : req.getAmount();
        String drawerDesc = describeParty(req.getDrawerKeyword(), req.getDrawerChannelCode(), req.getDrawerParticipantCode(), "自动匹配出票人");
        String acceptorDesc = describeParty(req.getAcceptorKeyword(), req.getAcceptorChannelCode(), req.getAcceptorParticipantCode(), "自动匹配承兑人");
        String payeeDesc = describeParty(req.getPayeeKeyword(), req.getPayeeChannelCode(), req.getPayeeParticipantCode(), "自动匹配收票人");
        String deliveryDesc = (req.getTargetChannelCode() == null || req.getTargetChannelCode().trim().isEmpty()
            || ScenarioFactoryService.POLICY_INTERNAL_ONLY.equals(req.getExternalPolicy()))
            ? "仅模拟器内场生成"
            : "交付外部渠道 " + req.getTargetChannelCode().trim() + "（" + req.getExternalPolicy() + "）";

        String humanSummary = "将合成 " + qty + " 张 " + formatAmountShort(amt) + " "
            + ("0".equals(req.getSplitFlag()) ? "不可拆分" : "可拆分") + billTypeName
            + "（" + (req.getTenorDays() == null ? 90 : req.getTenorDays()) + "天后到期），"
            + "主体：" + drawerDesc + " → " + acceptorDesc + " → " + payeeDesc + "，"
            + (stepSummaries.isEmpty() ? "保持已收票可流通状态" : "依次执行：" + String.join(" → ", stepSummaries))
            + "，最终" + deliveryDesc + "。";

        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("request", req);
        out.put("humanSummary", humanSummary);
        out.put("complianceAdjustments", adjustments);
        out.put("warnings", warnings);
        out.put("estimatedProtocolSteps", protocolSteps);
        out.put("estimatedPackageCount", qty);
        out.put("estimatedBillCount", qty * estBillsPerPkg);
        out.put("totalFaceAmount", amt.multiply(BigDecimal.valueOf(qty)).setScale(2, RoundingMode.HALF_UP));
        return out;
    }

    public void enrichMatchedParties(ScenarioFactoryRequest req, List<String> adjustments) {
        enrichMatchedParties(req, adjustments, null);
    }

    /**
     * 按关键字匹配系统已报备的企业/机构账户，未命中时向 warnings 输出清晰提示。
     */
    public void enrichMatchedParties(
        ScenarioFactoryRequest req,
        List<String> adjustments,
        List<String> warnings
    ) {
        List<BusinessInitiationAccount> all = businessInitiationService.accounts();
        if (req.getDrawerChannelCode() == null && req.getDrawerKeyword() != null) {
            BusinessInitiationAccount matched = matchAccountByKeyword(all, req.getDrawerKeyword(), true, false);
            if (matched != null) {
                req.setDrawerChannelCode(matched.getChannelCode());
                req.setDrawerParticipantCode(matched.getParticipantCode());
            } else if (warnings != null) {
                warnings.add("未在系统中找到匹配「" + req.getDrawerKeyword() + "」的出票人企业，已暂按自动匹配处理（可点击「出票人」词块手动选择）。");
            }
        }
        if (req.getAcceptorChannelCode() == null && req.getAcceptorKeyword() != null) {
            boolean wantEnterprise = "AC02".equalsIgnoreCase(req.getBillType());
            BusinessInitiationAccount matched = matchAccountByKeyword(all, req.getAcceptorKeyword(), wantEnterprise, !wantEnterprise);
            if (matched == null) {
                matched = matchAccountByKeyword(all, req.getAcceptorKeyword(), true, true);
                if (matched != null && matched.isEnterprise() && !"AC02".equalsIgnoreCase(req.getBillType())) {
                    req.setBillType("AC02");
                    if (adjustments != null) {
                        adjustments.add("匹配到企业承兑人「" + matched.getDisplayName() + "」，已自动切换为商票（AC02）");
                    }
                }
            }
            if (matched != null) {
                req.setAcceptorChannelCode(matched.getChannelCode());
                req.setAcceptorParticipantCode(matched.getParticipantCode());
            } else if (warnings != null) {
                warnings.add("未在系统中找到匹配「" + req.getAcceptorKeyword() + "」的承兑人，已暂按自动匹配处理（可点击「承兑人」词块手动选择）。");
            }
        }
        if (req.getPayeeChannelCode() == null && req.getPayeeKeyword() != null) {
            BusinessInitiationAccount matched = matchAccountByKeyword(all, req.getPayeeKeyword(), true, false);
            if (matched != null) {
                req.setPayeeChannelCode(matched.getChannelCode());
                req.setPayeeParticipantCode(matched.getParticipantCode());
            } else if (warnings != null) {
                warnings.add("未在系统中找到匹配「" + req.getPayeeKeyword() + "」的收票人企业，已暂按自动匹配处理（可点击「收票人」词块手动选择）。");
            }
        }
    }

    public BusinessInitiationAccount matchAccountByKeyword(
        List<BusinessInitiationAccount> accounts,
        String rawKeyword,
        boolean allowEnterprise,
        boolean allowBranch
    ) {
        if (rawKeyword == null || rawKeyword.trim().isEmpty() || accounts == null) {
            return null;
        }
        String kw = rawKeyword.trim().toLowerCase(Locale.ROOT);
        BusinessInitiationAccount best = null;
        int bestScore = -1;
        for (BusinessInitiationAccount acc : accounts) {
            if (acc.isEnterprise() && !allowEnterprise) continue;
            if (!acc.isEnterprise() && !allowBranch) continue;
            String display = acc.getDisplayName() == null ? "" : acc.getDisplayName().toLowerCase(Locale.ROOT);
            String shortName = display.contains(" / ") ? display.substring(0, display.indexOf(" / ")).trim() : display;
            String part = acc.getParticipantCode() == null ? "" : acc.getParticipantCode().toLowerCase(Locale.ROOT);
            String ch = acc.getChannelCode() == null ? "" : acc.getChannelCode().toLowerCase(Locale.ROOT);

            int score = -1;
            if (part.equals(kw) || shortName.equals(kw) || display.equals(kw)) {
                score = 100;
            } else if (shortName.startsWith(kw) || part.endsWith(kw)) {
                score = 80;
            } else if (shortName.contains(kw)) {
                score = 60;
            } else if (display.contains(kw) || part.contains(kw) || ch.equals(kw)) {
                score = 40;
            }
            if (score > 0 && acc.isInternal()) {
                score += 5;
            }
            if (score > bestScore) {
                bestScore = score;
                best = acc;
            }
        }
        return best;
    }

    private BigDecimal parseAmount(String text) {
        Matcher arabicWan = AMOUNT_ARABIC_WAN_PATTERN.matcher(text);
        if (arabicWan.find()) {
            String raw = arabicWan.group(1).replace(",", "");
            return new BigDecimal(raw).multiply(new BigDecimal("10000")).setScale(2, RoundingMode.HALF_UP);
        }
        Matcher cnWan = AMOUNT_CN_WAN_PATTERN.matcher(text);
        if (cnWan.find()) {
            int base = parseChineseNumber(cnWan.group(1));
            if (base > 0) {
                String unit = cnWan.group(2);
                BigDecimal multiplier = "千万".equals(unit)
                    ? new BigDecimal("10000000")
                    : ("百万".equals(unit) ? new BigDecimal("1000000") : new BigDecimal("10000"));
                return BigDecimal.valueOf(base).multiply(multiplier).setScale(2, RoundingMode.HALF_UP);
            }
        }
        Matcher yuanMatcher = AMOUNT_YUAN_PATTERN.matcher(text);
        if (yuanMatcher.find()) {
            String raw = yuanMatcher.group(1) != null ? yuanMatcher.group(1) : yuanMatcher.group(2);
            if (raw != null) {
                String cleaned = raw.replace(",", "");
                return new BigDecimal(cleaned).setScale(2, RoundingMode.HALF_UP);
            }
        }
        return null;
    }

    private String resolveExternalChannelFromWish(String text, List<String> warnings) {
        Set<String> externalChannelCodes = new HashSet<String>();
        for (BusinessInitiationAccount acc : businessInitiationService.accounts()) {
            if (!acc.isInternal() && acc.getChannelCode() != null) {
                externalChannelCodes.add(acc.getChannelCode().trim());
            }
        }
        Matcher explicit = CHANNEL_EXPLICIT_PATTERN.matcher(text);
        if (explicit.find()) {
            String code = explicit.group(1);
            if (externalChannelCodes.contains(code)) {
                return code;
            }
            if (warnings != null) {
                warnings.add("渠道 " + code + " 不是系统中已报备的外部渠道，已暂按仅模拟器内场生成（可点击「交付」词块选择有效外部渠道）。");
            }
            return null;
        }
        if (text.contains("外部") || text.contains("交付") || text.contains("推给") || text.contains("发给")) {
            Matcher any6 = ANY_SIX_DIGIT_PATTERN.matcher(text);
            while (any6.find()) {
                String code = any6.group(1);
                if (externalChannelCodes.contains(code)) {
                    return code;
                }
            }
        }
        return null;
    }

    private String extractPartyKeyword(String text, Pattern kvPattern, Pattern naturalPattern) {
        Matcher m1 = kvPattern.matcher(text);
        if (m1.find()) {
            String v = cleanPartyToken(m1.group(1));
            if (v != null && !isInvalidPartyWord(v)) {
                return v;
            }
        }
        Matcher m2 = naturalPattern.matcher(text);
        if (m2.find()) {
            String v = cleanPartyToken(m2.group(1));
            if (v != null && !isInvalidPartyWord(v)) {
                return v;
            }
        }
        return null;
    }

    private boolean isInvalidPartyWord(String v) {
        return v.isEmpty()
            || "回头".equals(v)
            || "回头票".equals(v)
            || "自动".equals(v)
            || "默认".equals(v)
            || "随机".equals(v)
            || "任意".equals(v)
            || v.startsWith("自动匹配");
    }

    private String cleanPartyToken(String token) {
        if (token == null) {
            return null;
        }
        String cleaned = token.replaceAll("^(?:是|为|的)", "").replaceAll("(?:的)$", "").trim();
        return cleaned.isEmpty() ? null : cleaned;
    }

    private int parseChineseOrDigitInt(String raw, int fallback) {
        if (raw == null || raw.trim().isEmpty()) {
            return fallback;
        }
        String s = raw.trim();
        if (s.matches("[0-9]+")) {
            return Integer.parseInt(s);
        }
        int val = parseChineseNumber(s);
        return val > 0 ? val : fallback;
    }

    /** 解析常见中文整数（1~999，如 一 / 两 / 十 / 十二 / 二十 / 五十 / 一百）。 */
    private int parseChineseNumber(String s) {
        if (s == null || s.trim().isEmpty()) return 0;
        String t = s.trim();
        int total = 0;
        int current = 0;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            int digit = chineseDigit(c);
            if (digit >= 0) {
                current = digit;
            } else if (c == '十') {
                total += (current == 0 ? 1 : current) * 10;
                current = 0;
            } else if (c == '百') {
                total += (current == 0 ? 1 : current) * 100;
                current = 0;
            }
        }
        return total + current;
    }

    private int chineseDigit(char c) {
        switch (c) {
            case '零': return 0;
            case '一': return 1;
            case '二':
            case '两': return 2;
            case '三': return 3;
            case '四': return 4;
            case '五': return 5;
            case '六': return 6;
            case '七': return 7;
            case '八': return 8;
            case '九': return 9;
            default: return -1;
        }
    }

    public static String normalizeStepType(String raw) {
        if (raw == null) return "";
        String u = raw.trim().toUpperCase(Locale.ROOT);
        if ("ENDORSEMENT".equals(u)) return "ENDORSE";
        if ("BACK_ENDORSEMENT".equals(u) || "RETURN_ENDORSE".equals(u)) return "BACK_ENDORSE";
        if ("MULTI_SPLIT".equals(u)) return "SPLIT";
        if ("DISCOUNT".equals(u) || "BUYOUT_DISCOUNT".equals(u)) return "DISCOUNT_BUYOUT";
        if ("REPO_DISCOUNT".equals(u)) return "DISCOUNT_REPO";
        if ("WARP".equals(u)) return "TIME_WARP";
        if ("RECOURSE".equals(u)) return "DISHONOR";
        if ("BILL_FREEZE".equals(u) || "JUDICIAL_FREEZE".equals(u)) return "FREEZE";
        if ("UNPLEDGE".equals(u) || "RELEASE_PLEDGE".equals(u)) return "PLEDGE_RELEASE";
        return u;
    }

    private int indexOfAny(String text, String... tokens) {
        int best = -1;
        for (String t : tokens) {
            int idx = text.indexOf(t);
            if (idx >= 0 && (best < 0 || idx < best)) {
                best = idx;
            }
        }
        return best;
    }

    private String describeParty(String keyword, String ch, String part, String defaultLabel) {
        if (part != null && !part.trim().isEmpty()) {
            return (ch != null ? ch + "/" : "") + part;
        }
        if (keyword != null && !keyword.trim().isEmpty()) {
            return keyword;
        }
        return defaultLabel;
    }

    private String formatAmountShort(BigDecimal amt) {
        BigDecimal wan = new BigDecimal("10000");
        if (amt.compareTo(wan) >= 0 && amt.remainder(wan).compareTo(BigDecimal.ZERO) == 0) {
            return amt.divide(wan, 0, RoundingMode.DOWN).toPlainString() + "万元";
        }
        return amt.toPlainString() + "元";
    }

    private String backEndorseLabel(String type) {
        if (ScenarioFactoryService.BACK_TYPE_ACCEPTOR.equalsIgnoreCase(type)) return "承兑人回头(AC02)";
        if (ScenarioFactoryService.BACK_TYPE_PRIOR.equalsIgnoreCase(type)) return "前手回头";
        if (ScenarioFactoryService.BACK_TYPE_MULTI.equalsIgnoreCase(type)) return "多次循环回头";
        return "出票人回头";
    }

    private String splitBizLabel(String biz) {
        if (ScenarioFactoryService.SPLIT_BIZ_ENDORSEMENT.equalsIgnoreCase(biz)) return "纯背书拆包";
        if (ScenarioFactoryService.SPLIT_BIZ_PLEDGE.equalsIgnoreCase(biz)) return "纯质押拆包";
        if (ScenarioFactoryService.SPLIT_BIZ_DISCOUNT.equalsIgnoreCase(biz)) return "纯贴现拆包";
        return "混合轮转";
    }

    private String warpLabel(Integer dueOffsetDays) {
        int d = dueOffsetDays == null ? 1 : dueOffsetDays;
        if (d == 1) return "调期至明日到期(T-1)";
        if (d == 0) return "调期至今日到期(T=0)";
        if (d < 0) return "调期至已逾期" + Math.abs(d) + "天";
        return "调期至" + d + "天后到期";
    }

    private String stepLabel(ScenarioRecipeStep s) {
        String st = normalizeStepType(s.getStepType());
        if ("ENDORSE".equals(st)) return "连续背书";
        if ("BACK_ENDORSE".equals(st)) return "回头背书";
        if ("SPLIT".equals(st)) return "多次拆包";
        if ("PLEDGE".equals(st)) return "质押签收";
        if ("DISCOUNT_BUYOUT".equals(st)) return "买断贴现";
        if ("DISCOUNT_REPO".equals(st)) return "回购贴现";
        if ("TIME_WARP".equals(st)) return "单票调期";
        if ("DISHONOR".equals(st)) return "到期拒付";
        if ("FREEZE".equals(st)) return "司法冻结";
        if ("PLEDGE_RELEASE".equals(st)) return "质押解除";
        return st;
    }

    private static final class PositionedStep {
        private final int position;
        private final ScenarioRecipeStep step;

        private PositionedStep(int position, ScenarioRecipeStep step) {
            this.position = position;
            this.step = step;
        }
    }
}
