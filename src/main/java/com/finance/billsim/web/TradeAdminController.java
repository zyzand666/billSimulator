package com.finance.billsim.web;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BranchParticipantRecord;
import com.finance.billsim.domain.BranchTraderRecord;
import com.finance.billsim.domain.RediscountApplyRecord;
import com.finance.billsim.domain.RediscountCreditRecord;
import com.finance.billsim.domain.RediscountRelationRecord;
import com.finance.billsim.domain.TradeQuoteRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import com.finance.billsim.persistence.mapper.RediscountMapper;
import com.finance.billsim.persistence.mapper.TradeFamilyMapper;
import com.finance.billsim.persistence.mapper.TradeMapper;
import com.finance.billsim.service.BackEndorsementDetectionService;
import com.finance.billsim.service.BusinessDateProvider;
import com.finance.billsim.service.InboundResult;
import com.finance.billsim.service.RediscountService;
import com.finance.billsim.service.TradeUiInitiationService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 票据交易（转贴现、质押/买断式回购、点击成交、匿名点击、再贴现）台账查询与操控 API。
 *
 * <p><b>职责契约：</b>HTTP 边界：本类只负责请求参数解包与服务转发，所有交易与再贴现状态变更统一
 * 经由服务层和入站报文处理器完成，不直接绕过业务校验写表。
 * <p><b>结构说明：</b>覆盖转贴现页面与再贴现页面的全部台账查询、报文发起、修改、撤销、人工应答、人行审批及主动下发通知接口。
 * <p><b>关键不变量：</b>业务错误码经全局异常处理器原样透传给前端提示。
 */
@RestController
@RequestMapping("/api/trades")
public class TradeAdminController {
    private final TradeMapper tradeMapper;
    private final TradeFamilyMapper tradeFamilyMapper;
    private final RediscountMapper rediscountMapper;
    private final BusinessMapper businessMapper;
    private final BusinessSubjectMapper subjectMapper;
    private final TradeUiInitiationService initiationService;
    private final RediscountService rediscountService;
    private final BusinessDateProvider businessDateProvider;
    private final BackEndorsementDetectionService backEndorsementDetectionService;
    private final SimulatorProperties properties;

    /**
     * 兼容单元测试的 9 参构造器（使用默认模拟器参数）。
     */
    public TradeAdminController(
        TradeMapper tradeMapper,
        TradeFamilyMapper tradeFamilyMapper,
        RediscountMapper rediscountMapper,
        BusinessMapper businessMapper,
        BusinessSubjectMapper subjectMapper,
        TradeUiInitiationService initiationService,
        RediscountService rediscountService,
        BusinessDateProvider businessDateProvider,
        BackEndorsementDetectionService backEndorsementDetectionService
    ) {
        this(
            tradeMapper,
            tradeFamilyMapper,
            rediscountMapper,
            businessMapper,
            subjectMapper,
            initiationService,
            rediscountService,
            businessDateProvider,
            backEndorsementDetectionService,
            new SimulatorProperties()
        );
    }

    /**
     * 构造票据交易管理控制器。
     */
    @Autowired
    public TradeAdminController(
        TradeMapper tradeMapper,
        TradeFamilyMapper tradeFamilyMapper,
        RediscountMapper rediscountMapper,
        BusinessMapper businessMapper,
        BusinessSubjectMapper subjectMapper,
        TradeUiInitiationService initiationService,
        RediscountService rediscountService,
        BusinessDateProvider businessDateProvider,
        BackEndorsementDetectionService backEndorsementDetectionService,
        SimulatorProperties properties
    ) {
        this.tradeMapper = tradeMapper;
        this.tradeFamilyMapper = tradeFamilyMapper;
        this.rediscountMapper = rediscountMapper;
        this.businessMapper = businessMapper;
        this.subjectMapper = subjectMapper;
        this.initiationService = initiationService;
        this.rediscountService = rediscountService;
        this.businessDateProvider = businessDateProvider;
        this.backEndorsementDetectionService = backEndorsementDetectionService;
        this.properties = properties == null ? new SimulatorProperties() : properties;
    }

    private com.finance.billsim.service.BillSubjectDisplayCache billSubjectDisplayCache;

    @Autowired(required = false)
    public void setBillSubjectDisplayCache(
        com.finance.billsim.service.BillSubjectDisplayCache billSubjectDisplayCache
    ) {
        this.billSubjectDisplayCache = billSubjectDisplayCache;
    }

    /** 查询最近对话报价记录（BT01/BT02/BT03）。 */
    @GetMapping("/quotes")
    public List<TradeQuoteRecord> quotes() {
        return tradeMapper.findRecentQuotes();
    }

    /** 查询最近意向询价记录（BT01/BT02/BT03）。 */
    @GetMapping("/inquiries")
    public List<?> inquiries() {
        return tradeFamilyMapper.findRecentInquiries();
    }

    /** 查询最近转贴现点击成交报价记录。 */
    @GetMapping("/click-quotes")
    public List<?> clickQuotes() {
        return tradeFamilyMapper.findRecentClickQuotes();
    }

    /** 查询最近质押式回购匿名点击报价记录。 */
    @GetMapping("/anonymous-quotes")
    public List<?> anonymousQuotes() {
        return tradeFamilyMapper.findRecentAnonymousQuotes();
    }

    /** 查询最近成交单记录（含转贴现、回购与再贴现）。 */
    @GetMapping("/deals")
    public List<?> deals() {
        return tradeFamilyMapper.findRecentDeals();
    }

    /** 查询最近交易关联票据明细。 */
    @GetMapping("/bills")
    public List<?> bills() {
        return tradeFamilyMapper.findRecentTradeBills();
    }

    /**
     * 供内部服务/AI 工具无参调用的活跃机构参与者查询（默认排除再贴现专用内部人行渠道）。
     */
    public List<Map<String, Object>> activeParticipants() {
        return activeParticipants(false);
    }

    /**
     * 查询当前活跃的 9 位机构参与者清单及可用交易员信息（供前端下拉联想与智能默认值使用）。
     *
     * <p>中国人民银行再贴现专用内部渠道默认不出现在通用交易参与者列表中，仅当显式传入
     * {@code includePboc=true} 时才返回，确保非再贴现业务无法误选人行。
     */
    @GetMapping("/participants")
    public List<Map<String, Object>> activeParticipants(
        @RequestParam(value = "includePboc", defaultValue = "false") boolean includePboc
    ) {
        List<BranchParticipantRecord> branches = subjectMapper.findBranches();
        List<BranchTraderRecord> traders = subjectMapper.findTraders();
        Map<String, List<String>> activeTradersByBranch = new LinkedHashMap<String, List<String>>();
        if (traders != null) {
            for (BranchTraderRecord trader : traders) {
                if (isActiveTraderStatus(trader.getUserStatus())
                    && trader.getParticipantCode() != null
                    && trader.getUserId() != null
                    && !trader.getUserId().trim().isEmpty()) {
                    activeTradersByBranch
                        .computeIfAbsent(trader.getParticipantCode(), k -> new ArrayList<String>())
                        .add(trader.getUserId().trim());
                }
            }
        }
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        if (branches != null) {
            for (BranchParticipantRecord branch : branches) {
                if (!isActiveBranchStatus(branch.getBranchStatus())
                    || branch.getParticipantCode() == null
                    || !branch.getParticipantCode().matches("\\d{9}")
                    || "000000000".equals(branch.getParticipantCode())
                    || "000000".equals(branch.getBusinessChannelCode())) {
                    continue;
                }
                boolean isPboc = isPbocBranch(branch);
                if (!includePboc && isPboc) {
                    continue;
                }
                List<String> branchTraders = activeTradersByBranch.getOrDefault(
                    branch.getParticipantCode(),
                    Collections.<String>emptyList()
                );
                String displayName = branch.getShortNameZh() != null && !branch.getShortNameZh().isEmpty()
                    ? branch.getShortNameZh() : branch.getFullNameZh();
                Map<String, Object> row = new LinkedHashMap<String, Object>();
                row.put("participantCode", branch.getParticipantCode());
                row.put("name", displayName);
                row.put("participantName", displayName);
                row.put("fullName", branch.getFullNameZh());
                row.put("channelCode", branch.getBusinessChannelCode());
                row.put("branchClass", branch.getBranchClass());
                row.put("pboc", isPboc);
                row.put("hasActiveTrader", !branchTraders.isEmpty());
                row.put("activeTraders", branchTraders);
                result.add(row);
            }
        }
        result.sort((a, b) -> Boolean.compare(
            Boolean.TRUE.equals(b.get("hasActiveTrader")),
            Boolean.TRUE.equals(a.get("hasActiveTrader"))
        ));
        return result;
    }

    /**
     * 查询固定受理再贴现业务的专用内部人行渠道及机构信息。
     *
     * <p>优先读取数据库主数据表中的人行机构参与者记录；若尚未初始化则回退到配置默认值，
     * 供再贴现工作台右侧受理人行固定展示与弹窗锁定使用。
     */
    @GetMapping("/rediscount/pboc")
    public Map<String, Object> rediscountPboc() {
        BranchParticipantRecord branch = subjectMapper.findBranch(
            properties.getPbocChannelCode(),
            properties.getPbocParticipantCode()
        );
        if (branch == null) {
            branch = subjectMapper.findBranchByParticipantCode(properties.getPbocParticipantCode());
        }
        SimulatorProperties.Participant fallback = properties.buildPbocParticipant();
        String participantCode = branch != null && branch.getParticipantCode() != null
            ? branch.getParticipantCode()
            : fallback.getParticipantCode();
        String channelCode = branch != null && branch.getBusinessChannelCode() != null
            ? branch.getBusinessChannelCode()
            : fallback.getChannelCode();
        String shortName = branch != null && branch.getShortNameZh() != null && !branch.getShortNameZh().isEmpty()
            ? branch.getShortNameZh()
            : properties.getPbocShortName();
        String fullName = branch != null && branch.getFullNameZh() != null && !branch.getFullNameZh().isEmpty()
            ? branch.getFullNameZh()
            : properties.getPbocFullName();
        String branchClass = branch != null && branch.getBranchClass() != null
            ? branch.getBranchClass()
            : "101";
        String systemBankCode = branch != null && branch.getSystemBankCode() != null
            ? branch.getSystemBankCode()
            : fallback.getSystemBankCode();

        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("participantCode", participantCode);
        result.put("name", shortName);
        result.put("participantName", shortName);
        result.put("fullName", fullName);
        result.put("channelCode", channelCode);
        result.put("branchClass", branchClass);
        result.put("systemBankCode", systemBankCode);
        result.put("internal", true);
        result.put("pboc", true);
        return result;
    }

    private boolean isPbocBranch(BranchParticipantRecord branch) {
        if (branch == null) {
            return false;
        }
        return properties.isPbocChannel(branch.getBusinessChannelCode())
            || properties.isPbocParticipant(branch.getParticipantCode())
            || "101".equals(branch.getBranchClass());
    }

    private boolean isActiveBranchStatus(String status) {
        return "ST01".equals(status) || "ACTIVE".equals(status);
    }

    private boolean isActiveTraderStatus(String status) {
        return "ACTIVE".equals(status) || "US01".equals(status) || "ST01".equals(status);
    }

    /** 查询可用于发起转贴现/回购/再贴现的候选可流通电票清单（优先排布持票机构具备活跃交易员的票据）。 */
    @GetMapping("/eligible-bills")
    public List<Map<String, Object>> eligibleBills() {
        LocalDate today = businessDateProvider.currentDate();
        List<BranchTraderRecord> traders = subjectMapper.findTraders();
        java.util.Set<String> activeTraderBranches = new java.util.HashSet<String>();
        if (traders != null) {
            for (BranchTraderRecord trader : traders) {
                if (isActiveTraderStatus(trader.getUserStatus()) && trader.getParticipantCode() != null) {
                    activeTraderBranches.add(trader.getParticipantCode());
                }
            }
        }
        List<BillRecord> all = businessMapper.findTradeEligibleBills(today, 200);
        if (billSubjectDisplayCache != null && all != null && !all.isEmpty()) {
            billSubjectDisplayCache.enrichAll(all);
        }
        List<Map<String, Object>> candidates = new ArrayList<Map<String, Object>>();
        if (all == null) {
            return candidates;
        }
        for (BillRecord bill : all) {
            if (bill.getCurrentHolderParticipantCode() == null
                || !bill.getCurrentHolderParticipantCode().matches("\\d{9}")
                || properties.isPbocParticipant(bill.getCurrentHolderParticipantCode())
                || properties.isPbocChannel(bill.getCurrentHolderChannelCode())) {
                continue;
            }
            Map<String, Object> row = new LinkedHashMap<String, Object>();
            row.put("id", bill.getId());
            row.put("packageNo", bill.getPackageNo());
            row.put(
                "subrange",
                bill.getRangeStartNo() == null || bill.getRangeEndNo() == null
                    ? "0"
                    : String.format("%012d,%012d", bill.getRangeStartNo(), bill.getRangeEndNo())
            );
            row.put("billType", bill.getBillType());
            row.put("faceAmount", bill.getFaceAmount());
            row.put("issueDate", bill.getIssueDate());
            row.put("dueDate", bill.getDueDate());
            row.put("drawerName", bill.getDrawerName());
            row.put("acceptorName", bill.getAcceptorName());
            row.put("holderParticipantCode", bill.getCurrentHolderParticipantCode());
            row.put("holderChannelCode", bill.getCurrentHolderChannelCode());
            row.put("hasActiveTrader", activeTraderBranches.contains(bill.getCurrentHolderParticipantCode()));
            row.put("backEndorsed", Boolean.TRUE.equals(bill.getBackEndorsed()));
            row.put("currentlyBackEndorsed", Boolean.TRUE.equals(bill.getCurrentlyBackEndorsed()));
            row.put("backEndorseType", bill.getBackEndorseType());
            row.put("backEndorseLabel", bill.getBackEndorseLabel());
            row.put("backEndorseLoopSummary", bill.getBackEndorseLoopSummary());
            row.put("backEndorseLegalNotice", bill.getBackEndorseLegalNotice());
            candidates.add(row);
        }
        candidates.sort((a, b) -> Boolean.compare(
            Boolean.TRUE.equals(b.get("hasActiveTrader")),
            Boolean.TRUE.equals(a.get("hasActiveTrader"))
        ));
        return candidates;
    }

    /** 发起对话报价（BT01 CES.001 / BT02 CES.004 / BT03 CES.007；支持 autoRespond=false 双机构人工博弈）。 */
    @PostMapping("/dialogue/initiate")
    public InboundResult initiateDialogue(@RequestBody Map<String, Object> body) {
        return initiationService.initiateDialogueQuote(
            str(body, "businessType"),
            longVal(body, "billId"),
            str(body, "packageNo"),
            str(body, "counterpartyBranch"),
            dec(body, "buyAmount"),
            integer(body, "tenorDays"),
            dec(body, "tradeRate"),
            dec(body, "secondTradeRate"),
            str(body, "settlementMode"),
            str(body, "settlementSpeed"),
            boolStr(body, "partialDeal"),
            str(body, "selectType"),
            str(body, "packSeq"),
            !Boolean.FALSE.equals(body.get("autoRespond"))
        );
    }

    /** 修改未成交对话报价（QuoteOp=1，支持卖方或买方发起还盘修改，支持 autoRespond=false 人工博弈）。 */
    @PostMapping("/dialogue/{quoteId}/modify")
    public InboundResult modifyDialogue(
        @PathVariable("quoteId") String quoteId,
        @RequestBody Map<String, Object> body
    ) {
        return initiationService.modifyDialogueQuote(
            quoteId,
            dec(body, "buyAmount"),
            integer(body, "tenorDays"),
            dec(body, "tradeRate"),
            dec(body, "secondTradeRate"),
            str(body, "settlementMode"),
            Boolean.TRUE.equals(body.get("senderIsBuyer")),
            !Boolean.FALSE.equals(body.get("autoRespond"))
        );
    }

    /** 人工应答待处理对话报价（CES.011.002）。 */
    @PostMapping("/dialogue/{quoteId}/respond")
    public InboundResult respondDialogue(
        @PathVariable("quoteId") String quoteId,
        @RequestBody(required = false) Map<String, Object> body
    ) {
        boolean accepted = body == null || !Boolean.FALSE.equals(body.get("accepted"));
        return initiationService.respondDialogueQuote(quoteId, accepted);
    }

    /** 发起意向询价（BT01 CES.013 / BT02 CES.015 / BT03 CES.017）。 */
    @PostMapping("/inquiries/initiate")
    public InboundResult initiateInquiry(@RequestBody Map<String, Object> body) {
        return initiationService.initiateInquiry(
            str(body, "businessType"),
            str(body, "tradeDirection"),
            longVal(body, "billId"),
            str(body, "packageNo"),
            dec(body, "amount"),
            dec(body, "tradeRate"),
            dec(body, "secondTradeRate"),
            str(body, "sendRange"),
            str(body, "sendUsers"),
            str(body, "billType"),
            str(body, "minTenorCode"),
            str(body, "maxTenorCode"),
            str(body, "selectType"),
            str(body, "packSeq"),
            str(body, "notes")
        );
    }

    /** 修改已发送意向询价（QuoteOp=1）。 */
    @PostMapping("/inquiries/{reqId}/modify")
    public InboundResult modifyInquiry(
        @PathVariable("reqId") String reqId,
        @RequestBody Map<String, Object> body
    ) {
        return initiationService.modifyInquiry(
            reqId,
            dec(body, "amount"),
            dec(body, "tradeRate"),
            dec(body, "secondTradeRate"),
            str(body, "notes")
        );
    }

    /** 撤销意向询价（CES.019.002）。 */
    @PostMapping("/inquiries/{reqId}/cancel")
    public InboundResult cancelInquiry(
        @PathVariable("reqId") String reqId,
        @RequestBody(required = false) Map<String, Object> body
    ) {
        return initiationService.cancelInquiry(reqId, body == null ? null : str(body, "notes"));
    }

    /** 发起转贴现点击成交报价（CES.028.002）。 */
    @PostMapping("/click-quotes/initiate")
    public InboundResult initiateClickQuote(@RequestBody Map<String, Object> body) {
        return initiationService.initiateClickQuote(
            str(body, "tradeDirection"),
            longVal(body, "billId"),
            str(body, "packageNo"),
            dec(body, "sumAmount"),
            dec(body, "tradeRate"),
            str(body, "settlementMode"),
            str(body, "settlementSpeed"),
            str(body, "tradeScope"),
            Boolean.TRUE.equals(body.get("partialDeal")),
            dec(body, "minimumBillAmount"),
            !Boolean.FALSE.equals(body.get("autoRespond")),
            Boolean.TRUE.equals(body.get("sameParticipant")),
            str(body, "initiatorBranch"),
            str(body, "billType")
        );
    }

    /** 人工点击应答转贴现点击成交报价（CES.030.002）。 */
    @PostMapping("/click-quotes/{quoteId}/respond")
    public InboundResult respondClickQuote(
        @PathVariable("quoteId") String quoteId,
        @RequestBody(required = false) Map<String, Object> body
    ) {
        Map<String, Object> input = body == null ? Collections.<String, Object>emptyMap() : body;
        return initiationService.respondClickQuote(
            quoteId,
            str(input, "responderBranch"),
            longVal(input, "billId"),
            str(input, "packageNo")
        );
    }

    /** 撤销转贴现点击成交报价（CES.031.002）。 */
    @PostMapping("/click-quotes/{quoteId}/cancel")
    public InboundResult cancelClickQuote(@PathVariable("quoteId") String quoteId) {
        return initiationService.cancelClickQuote(quoteId);
    }

    /** 发起质押式回购匿名点击报价（CES.033.002）。 */
    @PostMapping("/anonymous-quotes/initiate")
    public InboundResult initiateAnonymousQuote(@RequestBody Map<String, Object> body) {
        return initiationService.initiateAnonymousQuote(
            str(body, "initiatorBranch"),
            str(body, "tradeDirection"),
            dec(body, "buyAmount"),
            str(body, "tenorCode"),
            integer(body, "tenorDays"),
            dec(body, "tradeRate"),
            str(body, "billType"),
            str(body, "acceptType"),
            str(body, "acceptingBranchType"),
            str(body, "settlementSpeed"),
            !Boolean.FALSE.equals(body.get("autoMatch")),
            Boolean.TRUE.equals(body.get("sameParticipant"))
        );
    }

    /** 质押式回购匿名点击提交标的票据（CES.035.002）。 */
    @PostMapping("/anonymous-quotes/{quoteId}/submit-bills")
    public InboundResult submitAnonymousBills(
        @PathVariable("quoteId") String quoteId,
        @RequestBody Map<String, Object> body
    ) {
        return initiationService.submitAnonymousBills(
            quoteId,
            longVal(body, "billId"),
            str(body, "packageNo")
        );
    }

    /** 撤销未匹配的质押式回购匿名点击报价（CES.036.002）。 */
    @PostMapping("/anonymous-quotes/{quoteId}/cancel")
    public InboundResult cancelAnonymousQuote(@PathVariable("quoteId") String quoteId) {
        return initiationService.cancelAnonymousQuote(quoteId);
    }

    /** 查询最近再贴现申请单台账。 */
    @GetMapping("/rediscount/applies")
    public List<RediscountApplyRecord> rediscountApplies() {
        return rediscountMapper.findRecentApplies();
    }

    /** 查询再贴现授信台账。 */
    @GetMapping("/rediscount/credits")
    public List<RediscountCreditRecord> rediscountCredits() {
        return rediscountMapper.findAllCredits();
    }

    /** 查询再贴现受理关系台账。 */
    @GetMapping("/rediscount/relations")
    public List<RediscountRelationRecord> rediscountRelations() {
        return rediscountMapper.findAllRelations();
    }

    /**
     * 按机构参与者代码聚合再贴现双维度授信水位与受理关系状态（与 {@code RediscountService} 校验口径严格一致）。
     *
     * <p>实现要点：读取 {@code sim_rediscount_credit} 生效额度，结合当前营业日计算授信余额（authType=2）与
     * 当月累计发生额（authType=3）的已用金额、剩余金额及占用百分比，并返回该机构的全部受理关系记录。
     *
     * @param branchCode 9 位申请机构参与者代码。
     * @return 包含 {@code balanceQuota}、{@code monthlyQuota}、{@code relations} 与 {@code hasActiveRelation} 的聚合视图。
     */
    @GetMapping("/rediscount/quota-summary")
    public Map<String, Object> rediscountQuotaSummary(
        @RequestParam("branchCode") String branchCode
    ) {
        String normalizedBranch = branchCode == null ? "" : branchCode.trim();
        LocalDate businessDate = businessDateProvider.currentDate();
        LocalDate monthStart = businessDate.withDayOfMonth(1);
        LocalDate monthEnd = businessDate.withDayOfMonth(businessDate.lengthOfMonth());

        List<RediscountCreditRecord> validCredits = normalizedBranch.isEmpty()
            ? Collections.<RediscountCreditRecord>emptyList()
            : rediscountMapper.findValidCreditsByBranch(normalizedBranch);
        BigDecimal usedBalance = normalizedBranch.isEmpty()
            ? BigDecimal.ZERO
            : safeZero(rediscountMapper.sumActiveRediscountBalance(normalizedBranch, null));
        BigDecimal usedMonthly = normalizedBranch.isEmpty()
            ? BigDecimal.ZERO
            : safeZero(rediscountMapper.sumMonthlyRediscountVolume(normalizedBranch, monthStart, monthEnd, null));
        List<RediscountRelationRecord> branchRelations = normalizedBranch.isEmpty()
            ? Collections.<RediscountRelationRecord>emptyList()
            : rediscountMapper.findRelationsByBranch(normalizedBranch);

        RediscountCreditRecord balanceCredit = null;
        RediscountCreditRecord monthlyCredit = null;
        if (validCredits != null) {
            for (RediscountCreditRecord credit : validCredits) {
                if ("2".equals(credit.getAuthType())) {
                    balanceCredit = credit;
                } else if ("3".equals(credit.getAuthType())) {
                    monthlyCredit = credit;
                }
            }
        }

        List<Map<String, Object>> relationRows = new ArrayList<Map<String, Object>>();
        boolean hasActiveRelation = false;
        if (branchRelations != null) {
            for (RediscountRelationRecord rel : branchRelations) {
                Map<String, Object> item = new LinkedHashMap<String, Object>();
                item.put("cpBranchCode", rel.getCpBranchCode());
                item.put("branchCode", rel.getBranchCode());
                item.put("relationStatus", rel.getRelationStatus());
                relationRows.add(item);
                if ("ACTIVE".equals(rel.getRelationStatus())) {
                    hasActiveRelation = true;
                }
            }
        }

        Map<String, Object> response = new LinkedHashMap<String, Object>();
        response.put("branchCode", normalizedBranch);
        response.put("businessDate", businessDate.toString());
        response.put("monthRange", monthStart + " ~ " + monthEnd);
        response.put("balanceQuota", buildQuotaBucket("2", balanceCredit, usedBalance));
        response.put("monthlyQuota", buildQuotaBucket("3", monthlyCredit, usedMonthly));
        response.put("relations", relationRows);
        response.put("hasActiveRelation", hasActiveRelation);
        return response;
    }

    /**
     * 组装单个维度（余额或月度）的再贴现授信水位统计对象。
     *
     * <p>实现要点：未配置生效授信时 {@code configured=false}、限额与剩余额返回 {@code null}、占用率返回 {@code 0.00}；
     * 已配置时使用 {@link BigDecimal} 精确计算剩余额（下限为 0 不显示负剩余）与百分比（保留两位小数）。
     *
     * @param authType 授信类型编码（2=授信余额，3=当月累计发生额）。
     * @param credit 生效授信记录，未配置时为 {@code null}。
     * @param usedAmount 当前已用金额。
     * @return 单维度水位统计映射。
     */
    private Map<String, Object> buildQuotaBucket(
        String authType,
        RediscountCreditRecord credit,
        BigDecimal usedAmount
    ) {
        BigDecimal used = safeZero(usedAmount).setScale(2, RoundingMode.HALF_UP);
        Map<String, Object> bucket = new LinkedHashMap<String, Object>();
        boolean configured = credit != null && credit.getAuthAmount() != null;
        bucket.put("configured", configured);
        bucket.put("authType", authType);
        if (!configured) {
            bucket.put("limitAmount", null);
            bucket.put("usedAmount", used);
            bucket.put("remainingAmount", null);
            bucket.put("usagePercent", BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
            return bucket;
        }
        BigDecimal limit = credit.getAuthAmount().setScale(2, RoundingMode.HALF_UP);
        BigDecimal remaining = limit.subtract(used);
        if (remaining.signum() < 0) {
            remaining = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        BigDecimal percent = limit.signum() <= 0
            ? (used.signum() > 0 ? new BigDecimal("100.00") : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP))
            : used.multiply(new BigDecimal("100")).divide(limit, 2, RoundingMode.HALF_UP);
        bucket.put("limitAmount", limit);
        bucket.put("usedAmount", used);
        bucket.put("remainingAmount", remaining);
        bucket.put("usagePercent", percent);
        return bucket;
    }

    /**
     * 将可空金额安全归一为零，防止汇总空结果触发空指针。
     *
     * <p>实现要点：纯空值兜底辅助，不改变非空金额精度。
     *
     * @param value 可空金额。
     * @return 非空金额值。
     */
    private BigDecimal safeZero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    /** 发起或修改再贴现申请（RBT02 CES.020.002 / RBT01 CES.022.002；支持 autoRespond=false 双屏人行人工审批）。 */
    @PostMapping("/rediscount/applies")
    public InboundResult submitRediscountApply(@RequestBody Map<String, Object> body) {
        return rediscountService.submitApplyFromUi(
            str(body, "businessType"),
            str(body, "actType"),
            str(body, "applyId"),
            str(body, "applyRelId"),
            longVal(body, "billId"),
            str(body, "packageNo"),
            str(body, "cpBranch"),
            dec(body, "buyAmount"),
            integer(body, "tenorDays"),
            dec(body, "tradeRate"),
            str(body, "settlementMode"),
            !Boolean.FALSE.equals(body.get("autoRespond"))
        );
    }

    /** 模拟人行审批同意，下发 CES.021.002（质押式）或 CES.023.002（买断）。 */
    @PostMapping("/rediscount/applies/{applyId}/approve")
    public Map<String, Object> approveRediscount(
        @PathVariable("applyId") String applyId,
        @RequestBody(required = false) Map<String, Object> body
    ) {
        Map<String, Object> input = body == null ? Collections.<String, Object>emptyMap() : body;
        return rediscountService.approveByPboc(
            applyId,
            str(input, "acptUsrId"),
            str(input, "acptUsrName"),
            str(input, "completeUsrId"),
            str(input, "completeUsrName"),
            str(input, "approvalUsrId"),
            str(input, "approvalUsrName")
        );
    }

    /** 模拟人行审批拒绝退回机构，下发 CES.024.002。 */
    @PostMapping("/rediscount/applies/{applyId}/reject")
    public Map<String, Object> rejectRediscount(
        @PathVariable("applyId") String applyId,
        @RequestBody(required = false) Map<String, Object> body
    ) {
        Map<String, Object> input = body == null ? Collections.<String, Object>emptyMap() : body;
        return rediscountService.rejectByPboc(
            applyId,
            str(input, "acptUsrId"),
            str(input, "acptUsrName"),
            str(input, "acptUsrNote"),
            str(input, "completeUsrId"),
            str(input, "completeUsrName"),
            str(input, "completeUsrNote"),
            str(input, "approvalUsrId"),
            str(input, "approvalUsrName"),
            str(input, "approvalUsrNote")
        );
    }

    /** 申请机构作废已退回的再贴现申请单（CES.025.002）。 */
    @PostMapping("/rediscount/applies/{applyId}/void")
    public InboundResult voidRediscount(
        @PathVariable("applyId") String applyId,
        @RequestBody(required = false) Map<String, Object> body
    ) {
        return rediscountService.submitVoidFromUi(
            applyId,
            body == null ? null : str(body, "note")
        );
    }

    /** 人行主动下发再贴现授信通知（CES.026.002）。 */
    @PostMapping("/rediscount/credit-notice")
    public Map<String, Object> sendRediscountCreditNotice(@RequestBody Map<String, Object> body) {
        String branchCode = str(body, "branchCode");
        String targetChannelCode = str(body, "targetChannelCode");
        List<RediscountCreditRecord> credits = new ArrayList<RediscountCreditRecord>();
        Object itemsObj = body.get("credits");
        if (itemsObj instanceof List) {
            for (Object raw : (List<?>) itemsObj) {
                if (raw instanceof Map) {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> item = (Map<String, Object>) raw;
                    RediscountCreditRecord record = new RediscountCreditRecord();
                    record.setAuthType(str(item, "authType"));
                    record.setAuthAmount(dec(item, "authAmount"));
                    record.setIsValid(str(item, "isValid"));
                    credits.add(record);
                }
            }
        } else {
            RediscountCreditRecord single = new RediscountCreditRecord();
            single.setAuthType(str(body, "authType"));
            single.setAuthAmount(dec(body, "authAmount"));
            single.setIsValid(str(body, "isValid"));
            credits.add(single);
        }
        return rediscountService.sendCreditNotice(branchCode, targetChannelCode, credits);
    }

    /** 人行主动下发再贴现受理关系通知（CES.027.002）。 */
    @PostMapping("/rediscount/relation-notice")
    public Map<String, Object> sendRediscountRelationNotice(@RequestBody Map<String, Object> body) {
        return rediscountService.sendRelationNotice(
            str(body, "tpMk"),
            str(body, "cpBranchCode"),
            str(body, "branchCode"),
            str(body, "targetChannelCode")
        );
    }

    private String str(Map<String, Object> map, String key) {
        Object value = map.get(key);
        return value == null ? null : String.valueOf(value).trim();
    }

    private String boolStr(Map<String, Object> map, String key) {
        Object value = map.get(key);
        if (value == null) {
            return null;
        }
        if (value instanceof Boolean) {
            return Boolean.TRUE.equals(value) ? "1" : "0";
        }
        String text = String.valueOf(value).trim();
        return "true".equalsIgnoreCase(text) || "1".equals(text) ? "1" : "0";
    }

    private BigDecimal dec(Map<String, Object> map, String key) {
        String value = str(map, key);
        if (value == null || value.isEmpty()) {
            return null;
        }
        return new BigDecimal(value);
    }

    private Integer integer(Map<String, Object> map, String key) {
        String value = str(map, key);
        if (value == null || value.isEmpty()) {
            return null;
        }
        return Integer.valueOf(value);
    }

    private Long longVal(Map<String, Object> map, String key) {
        String value = str(map, key);
        if (value == null || value.isEmpty()) {
            return null;
        }
        return Long.valueOf(value);
    }
}
