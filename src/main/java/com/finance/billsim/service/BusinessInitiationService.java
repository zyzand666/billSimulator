package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BranchParticipantRecord;
import com.finance.billsim.domain.BusinessCaseRecord;
import com.finance.billsim.domain.EnterpriseCustomerRecord;
import com.finance.billsim.domain.EnterpriseSettlementAccountRecord;
import com.finance.billsim.domain.EnterpriseTicketAccountRecord;
import com.finance.billsim.domain.InitiationAcceptorCountRow;
import com.finance.billsim.domain.InitiationCancelBillRow;
import com.finance.billsim.domain.InitiationCancelCountRow;
import com.finance.billsim.domain.InitiationHolderCountRow;
import com.finance.billsim.domain.InitiationPartyCountRow;
import com.finance.billsim.domain.InitiationPledgeBillRow;
import com.finance.billsim.domain.InitiationRecourseBillRow;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.PledgeRecord;
import com.finance.billsim.domain.RecourseRecord;
import com.finance.billsim.persistence.mapper.ApprovalMapper;
import com.finance.billsim.persistence.mapper.BusinessInitiationMapper;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.RecourseMapper;
import com.finance.billsim.protocol.BusinessInitiationXmlBuilder;
import com.finance.billsim.protocol.SimulatorXmlWriter;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.protocol.TransportHeaderCodec;
import com.finance.billsim.web.BusinessInitiationRequest;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * 业务发起页面的候选查询、校验和 NES 上行报文提交服务。
 *
 * <p><b>职责契约：</b>业务边界：本类按业务代码筛选账户、票据和接收方，组装标准上行
 * NES 报文并交给 {@link InboundMessageService}；不直接改变票据状态或创建 Outbox。
 * <p><b>结构说明：</b>首期账户使用有效机构参与者；固定接收方从票据或质押记录读取，
 * 可选接收方从机构参与者主数据读取；下行路由由现有 NES 处理器完成。
 * <p><b>关键不变量：</b>发起账户必须持有该票据；固定接收方不得由页面改写；
 * 任何报文都必须经过统一入站 XSD、业务和幂等校验。
 */
@Service
public class BusinessInitiationService {
    private static final String ISSUE = "ISSUE";
    private static final String THREE_IN_ONE = "THREE_IN_ONE";
    private static final String ACCEPTANCE = "ACCEPTANCE";
    private static final String COLLECTION = "COLLECTION";
    private static final String ENDORSEMENT = "ENDORSEMENT";
    private static final String DISCOUNT = "DISCOUNT";
    private static final String PLEDGE = "PLEDGE";
    private static final String PLEDGE_RELEASE = "PLEDGE_RELEASE";
    private static final String TRANSFERABILITY_REVOKE = "TRANSFERABILITY_REVOKE";
    private static final String BILL_WITHDRAW = "BILL_WITHDRAW";
    private static final String PROMPT_PAYMENT = "PROMPT_PAYMENT";
    private static final String ACTIVE_PAYMENT = "ACTIVE_PAYMENT";
    private static final String RECOURSE_NOTICE = "RECOURSE_NOTICE";
    private static final String RECOURSE_SETTLEMENT = "RECOURSE_SETTLEMENT";
    private static final String GENERAL_CANCEL = "GENERAL_CANCEL";
    private static final String BILL_FREEZE = "BILL_FREEZE";
    private static final List<String> TERMINAL_STATUSES =
        Arrays.asList("已结清", "已终止");

    private final BusinessMapper businessMapper;
    private final BusinessInitiationMapper initiationMapper;
    private final InitiationSummaryCache summaryCache;
    private final ApprovalMapper approvalMapper;
    private final BusinessSubjectMapper subjectMapper;
    private final MessageMapper messageMapper;
    private final RecourseMapper recourseMapper;
    private final BusinessEntityEligibilityService eligibilityService;
    private final BusinessInitiationXmlBuilder xmlBuilder;
    private final SimulatorXmlWriter xmlWriter;
    private final MessageIdService messageIdService;
    private final TransportHeaderFactory headerFactory;
    private final TransportHeaderCodec headerCodec;
    private final InboundMessageService inboundMessageService;
    private final SimulatorProperties properties;
    private final BusinessDateProvider businessDateProvider;
    private final Clock clock;

    /**
     * 构造业务发起服务并保存运行期协作者。
     *
     * @param businessMapper 票据查询接口。
     * @param initiationMapper 业务发起专用聚合与分页检索接口。
     * @param summaryCache 业务发起只读快照缓存。
     * @param approvalMapper 质押查询接口。
     * @param subjectMapper 机构参与者查询接口。
     * @param messageMapper 报文持久化接口，用于通用撤销和追索清偿关联原报文。
     * @param recourseMapper 追索记录持久化接口，用于查询可清偿的在途追索。
     * @param eligibilityService 主体资格校验服务。
     * @param xmlBuilder NES/CIM 上行 XML 组装器。
     * @param xmlWriter 通用 CIM.002 XML 组装器。
     * @param messageIdService 报文标识号生成组件。
     * @param headerFactory 传输报文头工厂。
     * @param headerCodec 报文头编解码器。
     * @param inboundMessageService 统一入站处理服务。
     * @param properties 仿真器运行配置。
     * @param businessDateProvider 票交所业务日期提供者。
     * @param clock 统一业务时钟。
     */
    public BusinessInitiationService(
        BusinessMapper businessMapper,
        BusinessInitiationMapper initiationMapper,
        InitiationSummaryCache summaryCache,
        ApprovalMapper approvalMapper,
        BusinessSubjectMapper subjectMapper,
        MessageMapper messageMapper,
        RecourseMapper recourseMapper,
        BusinessEntityEligibilityService eligibilityService,
        BusinessInitiationXmlBuilder xmlBuilder,
        SimulatorXmlWriter xmlWriter,
        MessageIdService messageIdService,
        TransportHeaderFactory headerFactory,
        TransportHeaderCodec headerCodec,
        InboundMessageService inboundMessageService,
        SimulatorProperties properties,
        BusinessDateProvider businessDateProvider,
        Clock clock
    ) {
        this.businessMapper = businessMapper;
        this.initiationMapper = initiationMapper;
        this.summaryCache = summaryCache;
        this.approvalMapper = approvalMapper;
        this.subjectMapper = subjectMapper;
        this.messageMapper = messageMapper;
        this.recourseMapper = recourseMapper;
        this.eligibilityService = eligibilityService;
        this.xmlBuilder = xmlBuilder;
        this.xmlWriter = xmlWriter;
        this.messageIdService = messageIdService;
        this.headerFactory = headerFactory;
        this.headerCodec = headerCodec;
        this.inboundMessageService = inboundMessageService;
        this.properties = properties;
        this.businessDateProvider = businessDateProvider;
        this.clock = clock;
    }

    /**
     * 返回业务发起页面可用的业务定义，并附带各业务当前可发起票据总张数。
     *
     * @return 返回按页面展示顺序排列且附带可发起张数的业务定义。
     */
    public List<BusinessInitiationDefinition> catalog() {
        return catalog(true);
    }

    /**
     * 返回业务发起页面可用的业务定义，可选择是否附带实时票据余量统计。
     *
     * <p>实现要点：{@code includeCounts=false} 时直接返回静态定义（0 次数据库查询），
     * 供前端工作台首屏瞬间渲染；{@code includeCounts=true} 时从缓存/单次聚合快照填充各业务余量。
     *
     * @param includeCounts 是否附带各业务当前可发起票据总张数。
     * @return 返回业务定义列表。
     */
    public List<BusinessInitiationDefinition> catalog(boolean includeCounts) {
        List<BusinessInitiationDefinition> baseDefinitions = catalogDefinitions();
        if (!includeCounts) {
            return baseDefinitions;
        }
        Map<String, Integer> counts = counts();
        List<BusinessInitiationDefinition> result =
            new ArrayList<BusinessInitiationDefinition>(baseDefinitions.size());
        for (BusinessInitiationDefinition definition : baseDefinitions) {
            if (definition.isRequiresBill()) {
                result.add(definition.withEligibleBillCount(
                    counts.getOrDefault(definition.getCode(), 0)
                ));
            } else {
                result.add(definition);
            }
        }
        return result;
    }

    /**
     * 返回各需选票业务当前可发起票据总张数映射。
     *
     * @return 返回业务代码到可发起张数的映射。
     */
    public Map<String, Integer> counts() {
        return new LinkedHashMap<String, Integer>(portfolioSnapshot().getBusinessTotals());
    }

    /**
     * 返回静态业务定义清单，不触发票据余量统计。
     *
     * @return 返回固定业务定义列表。
     */
    private List<BusinessInitiationDefinition> catalogDefinitions() {
        return Arrays.asList(
            definition(THREE_IN_ONE, "NES.001.001→NES.002.001→NES.003.001", "三合一出票", "填写一次出票信息，按出票登记、提示承兑、提示收票的顺序自动发起；每一步等待票据达到对应可发起状态后继续。", false, "ISSUE", true, true, false),
            definition(ISSUE, "NES.001.001", "出票登记", "选择出票人、承兑人和收款人，登记一张新的 CPES 银票/财票。", false, "ISSUE", true, true, false),
            definition(ACCEPTANCE, "NES.002.001", "提示承兑", "对已出票/待收票的票据发起提示承兑，接收方为票据承兑人。", true, "FIXED", false, false, false),
            definition(COLLECTION, "NES.003.001", "提示收票", "对已承兑/待收票的票据发起提示收票，接收方为票据收款人。", true, "FIXED", false, false, false),
            definition(ENDORSEMENT, "NES.006.001", "背书申请", "当前持票人把可流通票据背书给被背书人。", true, "SELECT", false, false, false),
            definition(DISCOUNT, "NES.007.001", "贴现申请", "当前持票人向贴入人发起买断式贴现，页面按利率计算利息和实付金额。", true, "SELECT", false, false, true),
            definition(PLEDGE, "NES.009.001", "质押申请", "当前持票人把可流通票据质押给质权人。", true, "SELECT", false, false, false),
            definition(PLEDGE_RELEASE, "NES.010.001", "解质押申请", "原质权人对 ACTIVE 质押票据发起解质押，接收方为出质人。", true, "FIXED", false, false, false),
            definition(TRANSFERABILITY_REVOKE, "NES.015.001", "不得转让标记撤销", "当前持票人对带不得转让标记的流通票据发起撤销。", true, "FIXED", false, false, false),
            definition(BILL_WITHDRAW, "NES.014.001", "撤票申请", "出票人对已出票或提示承兑已签收、仍处于待收票状态的票据发起撤票；出票人为系统内默认模拟机构时本机处理，机构 A 或外部渠道生成下行任务调用票据系统接口。", true, "EXCHANGE", false, false, false),
            definition(PROMPT_PAYMENT, "NES.011.001", "提示付款申请", "持票人向承兑人发起提示付款（支持 ST01 线上 DVP / ST02 线下 FOP），联动 DVP 清算策略与 CAS.001/002 通知。", true, "FIXED", false, false, false),
            definition(ACTIVE_PAYMENT, "NES.016.001", "主动付款申请", "承兑人直接向当前持票人发起主动付款并触发 DVP 清算，可替代在途提示付款并下发 NT05 通知。", true, "FIXED", false, false, false),
            definition(RECOURSE_NOTICE, "NES.012.001", "追索通知", "持票人对票据责任方发起拒付追索（BC14）或非拒付追索（BC15），向被追索人转发追索通知。", true, "SELECT", false, false, false),
            definition(RECOURSE_SETTLEMENT, "NES.013.001", "追索同意清偿", "被追索人对已收到的追索通知发起同意清偿申请（BC16），支持 DVP/FOP 清算并结清票据。", true, "FIXED", false, false, false),
            definition(GENERAL_CANCEL, "CIM.002.002", "通用业务撤销", "原业务发起方撤销处于待签收/待外部应答/已通知追索中的业务，恢复票据状态并向对手方转发撤销通知。", true, "EXCHANGE", false, false, false),
            definition(BILL_FREEZE, "CIM.023.001", "冻结 / 解除冻结", "承兑人对票据发起司法冻结（ST01 → RS03）或解除冻结（ST02 → RS00），并向持票人/质权人下发 CIM.019 AR09 通知。", true, "EXCHANGE", false, false, false)
        );
    }

    /**
     * 读取或聚合全局业务余量与分账户可办票据统计快照。
     *
     * <p>实现要点：未命中内存缓存时，仅执行 5 条 SQL 分组聚合查询（不再按账户循环扫表），
     * 在内存中与有效账户列表完成 O(账户数) 映射，同时服务 {@link #catalog()}、{@link #counts()}
     * 和 {@link #accounts(String)}。
     */
    private InitiationSummaryCache.PortfolioSnapshot portfolioSnapshot() {
        return summaryCache.getOrLoadPortfolio(this::buildPortfolioSnapshot);
    }

    private InitiationSummaryCache.PortfolioSnapshot buildPortfolioSnapshot() {
        List<BusinessInitiationDefinition> definitions = catalogDefinitions();
        Map<String, Integer> totals = new LinkedHashMap<String, Integer>();
        Map<String, Map<String, Integer>> byBusiness =
            new LinkedHashMap<String, Map<String, Integer>>();
        for (BusinessInitiationDefinition definition : definitions) {
            if (definition.isRequiresBill()) {
                totals.put(definition.getCode(), 0);
                byBusiness.put(definition.getCode(), new LinkedHashMap<String, Integer>());
            }
        }
        List<BusinessInitiationAccount> allAccounts = accounts();
        Map<String, List<BusinessInitiationAccount>> accountsByChannel =
            new LinkedHashMap<String, List<BusinessInitiationAccount>>();
        for (BusinessInitiationAccount account : allAccounts) {
            accountsByChannel
                .computeIfAbsent(
                    account.getChannelCode(),
                    ignored -> new ArrayList<BusinessInitiationAccount>()
                )
                .add(account);
        }

        for (InitiationHolderCountRow row : initiationMapper.aggregateHolderEligibleCounts()) {
            List<BusinessInitiationAccount> channelAccounts =
                accountsByChannel.get(row.getChannelCode());
            if (channelAccounts == null || channelAccounts.isEmpty()) {
                continue;
            }
            for (BusinessInitiationAccount account : channelAccounts) {
                String code = account.getParticipantCode();
                boolean matchesId = code.equals(row.getParticipantIdentifier());
                boolean matchesCode = code.equals(row.getParticipantCode());
                if (!matchesId && !matchesCode) {
                    continue;
                }
                String key = account.getChannelCode() + "|" + code;
                if (account.isEnterprise()) {
                    addCount(totals, byBusiness, ACCEPTANCE, key, row.getAcceptanceCount());
                    addCount(totals, byBusiness, COLLECTION, key, row.getCollectionCount());
                    addCount(totals, byBusiness, ENDORSEMENT, key, row.getCirculationTransferCount());
                    addCount(totals, byBusiness, DISCOUNT, key, row.getCirculationTransferCount());
                    addCount(totals, byBusiness, PLEDGE, key, row.getCirculationTransferCount());
                    addCount(
                        totals,
                        byBusiness,
                        TRANSFERABILITY_REVOKE,
                        key,
                        row.getTransferabilityRevokeCount()
                    );
                    int withdrawCount = matchesId
                        ? row.getWithdrawByIdCount()
                        : row.getWithdrawByCodeCount();
                    addCount(totals, byBusiness, BILL_WITHDRAW, key, withdrawCount);
                }
                addCount(totals, byBusiness, PROMPT_PAYMENT, key, row.getPromptRecourseCount());
                addCount(totals, byBusiness, RECOURSE_NOTICE, key, row.getPromptRecourseCount());
            }
        }

        for (InitiationAcceptorCountRow row : initiationMapper.aggregateAcceptorEligibleCounts()) {
            List<BusinessInitiationAccount> channelAccounts =
                accountsByChannel.get(row.getChannelCode());
            if (channelAccounts == null || channelAccounts.isEmpty()) {
                continue;
            }
            for (BusinessInitiationAccount account : channelAccounts) {
                String code = account.getParticipantCode();
                if (!code.equals(row.getParticipantIdentifier())
                    && !code.equals(row.getParticipantCode())) {
                    continue;
                }
                String key = account.getChannelCode() + "|" + code;
                addCount(totals, byBusiness, ACTIVE_PAYMENT, key, row.getActivePaymentCount());
                addCount(totals, byBusiness, BILL_FREEZE, key, row.getBillFreezeCount());
            }
        }

        for (InitiationPartyCountRow row : initiationMapper.aggregateActivePledgeCounts()) {
            List<BusinessInitiationAccount> channelAccounts =
                accountsByChannel.get(row.getChannelCode());
            if (channelAccounts == null || channelAccounts.isEmpty()) {
                continue;
            }
            for (BusinessInitiationAccount account : channelAccounts) {
                String code = account.getParticipantCode();
                if (!code.equals(row.getParticipantIdentifier())
                    && !code.equals(row.getParticipantCode())) {
                    continue;
                }
                addCount(
                    totals,
                    byBusiness,
                    PLEDGE_RELEASE,
                    account.getChannelCode() + "|" + code,
                    row.getEligibleCount()
                );
            }
        }

        for (InitiationPartyCountRow row : initiationMapper.aggregateOpenRecourseCounts()) {
            List<BusinessInitiationAccount> channelAccounts =
                accountsByChannel.get(row.getChannelCode());
            if (channelAccounts == null || channelAccounts.isEmpty()) {
                continue;
            }
            for (BusinessInitiationAccount account : channelAccounts) {
                String code = account.getParticipantCode();
                if (!code.equals(row.getParticipantIdentifier())
                    && !code.equals(row.getParticipantCode())) {
                    continue;
                }
                addCount(
                    totals,
                    byBusiness,
                    RECOURSE_SETTLEMENT,
                    account.getChannelCode() + "|" + code,
                    row.getEligibleCount()
                );
            }
        }

        for (InitiationCancelCountRow row : initiationMapper.aggregateCancellableCaseCounts()) {
            List<BusinessInitiationAccount> channelAccounts =
                accountsByChannel.get(row.getChannelCode());
            if (channelAccounts == null || channelAccounts.isEmpty()) {
                continue;
            }
            for (BusinessInitiationAccount account : channelAccounts) {
                String code = account.getParticipantCode();
                if (!code.equals(row.getSenderParticipantCode())
                    && !code.equals(row.getHolderIdentifier())
                    && !code.equals(row.getDrawerIdentifier())) {
                    continue;
                }
                addCount(
                    totals,
                    byBusiness,
                    GENERAL_CANCEL,
                    account.getChannelCode() + "|" + code,
                    row.getEligibleCount()
                );
            }
        }

        Map<String, Map<String, Integer>> immutableByBusiness =
            new LinkedHashMap<String, Map<String, Integer>>(byBusiness.size());
        for (Map.Entry<String, Map<String, Integer>> entry : byBusiness.entrySet()) {
            immutableByBusiness.put(
                entry.getKey(),
                Collections.unmodifiableMap(entry.getValue())
            );
        }
        return new InitiationSummaryCache.PortfolioSnapshot(totals, immutableByBusiness);
    }

    private void addCount(
        Map<String, Integer> totals,
        Map<String, Map<String, Integer>> byBusiness,
        String businessCode,
        String accountKey,
        int delta
    ) {
        if (delta <= 0) {
            return;
        }
        totals.put(businessCode, totals.getOrDefault(businessCode, 0) + delta);
        Map<String, Integer> accountCounts = byBusiness.get(businessCode);
        if (accountCounts != null) {
            accountCounts.put(accountKey, accountCounts.getOrDefault(accountKey, 0) + delta);
        }
    }

    /**
     * 返回有效的机构参与者账户候选（带快照缓存，批量加载角色映射消除 N+1）。
     *
     * @return 返回按渠道和参与者代码排序的可变账户列表副本。
     */
    public List<BusinessInitiationAccount> accounts() {
        return new ArrayList<BusinessInitiationAccount>(
            summaryCache.getOrLoadAccounts(this::loadAccountsFresh)
        );
    }

    private List<BusinessInitiationAccount> loadAccountsFresh() {
        Map<String, String> partyRoleTypes = eligibilityService.loadAllPartyRoleTypes();
        Map<String, BusinessInitiationAccount> result =
            new LinkedHashMap<String, BusinessInitiationAccount>();
        for (BranchParticipantRecord branch : subjectMapper.findBranches()) {
            if (!active(branch.getBranchStatus())
                || blank(branch.getBusinessChannelCode())
                || blank(branch.getParticipantCode())
                || properties.getExchangeChannelCode().equals(branch.getBusinessChannelCode())
                || properties.isPbocChannel(branch.getBusinessChannelCode())
                || properties.isPbocParticipant(branch.getParticipantCode())
                || "101".equals(branch.getBranchClass())) {
                continue;
            }
            String key = branch.getBusinessChannelCode() + "|" + branch.getParticipantCode();
            boolean discountInvestor = eligibilityService.isBankOrFinanceInstitution(
                branch,
                partyRoleTypes
            );
            result.put(key, new BusinessInitiationAccount(
                branch.getBusinessChannelCode(),
                branch.getParticipantCode(),
                displayName(branch),
                properties.isInternalSimulatedTarget(branch.getBusinessChannelCode()),
                false,
                null,
                discountInvestor,
                null
            ));
        }
        Map<Long, EnterpriseCustomerRecord> enterprises =
            new LinkedHashMap<Long, EnterpriseCustomerRecord>();
        for (EnterpriseCustomerRecord enterprise : subjectMapper.findEnterprises()) {
            enterprises.put(enterprise.getId(), enterprise);
        }
        for (EnterpriseTicketAccountRecord account : subjectMapper.findTicketAccounts()) {
            if (!active(account.getAccountStatus())
                || blank(account.getBusinessChannelCode())
                || blank(account.getAccountNo())) {
                continue;
            }
            EnterpriseCustomerRecord enterprise = enterprises.get(account.getEnterpriseId());
            if (enterprise == null || !active(enterprise.getCustomerStatus())) {
                continue;
            }
            String key = account.getBusinessChannelCode() + "|" + account.getAccountNo();
            result.put(key, new BusinessInitiationAccount(
                account.getBusinessChannelCode(),
                account.getAccountNo(),
                enterprise.getCustomerName() + " / " + account.getBusinessChannelCode()
                    + "·" + account.getAccountNo(),
                properties.isInternalSimulatedTarget(account.getBusinessChannelCode()),
                true,
                enterprise.getSocCode()
            ));
        }
        List<BusinessInitiationAccount> accounts =
            new ArrayList<BusinessInitiationAccount>(result.values());
        accounts.sort((left, right) -> {
            int byChannel = left.getChannelCode().compareTo(right.getChannelCode());
            return byChannel != 0
                ? byChannel
                : left.getParticipantCode().compareTo(right.getParticipantCode());
        });
        return accounts;
    }

    /**
     * 按业务代码返回可发起该业务的账户候选。
     *
     * <p>实现要点：未传业务代码或对应业务无需存量票据时返回全部有效账户；
     * 对于需选票业务，直接读取聚合快照中的分账户计数并按可发起张数降序排列。
     *
     * @param businessCode 业务代码，可为空。
     *
     * @return 返回筛选后的账户列表。
     */
    public List<BusinessInitiationAccount> accounts(String businessCode) {
        List<BusinessInitiationAccount> allAccounts = accounts();
        if (blank(businessCode)) {
            return allAccounts;
        }
        BusinessInitiationDefinition definition = requireDefinition(businessCode);
        if (!definition.isRequiresBill()) {
            return allAccounts;
        }
        Map<String, Integer> countsByAccount =
            portfolioSnapshot().accountCountsFor(definition.getCode());
        List<BusinessInitiationAccount> eligibleAccounts =
            new ArrayList<BusinessInitiationAccount>();
        boolean allowBranch = allowsBranchInitiator(definition.getCode());
        for (BusinessInitiationAccount account : allAccounts) {
            if (!allowBranch && !account.isEnterprise()) {
                continue;
            }
            String key = account.getChannelCode() + "|" + account.getParticipantCode();
            Integer count = countsByAccount.get(key);
            if (count != null && count > 0) {
                eligibleAccounts.add(account.withEligibleBillCount(count));
            }
        }
        eligibleAccounts.sort((left, right) -> {
            int leftCount = left.getEligibleBillCount() == null ? 0 : left.getEligibleBillCount();
            int rightCount = right.getEligibleBillCount() == null ? 0 : right.getEligibleBillCount();
            int byCount = Integer.compare(rightCount, leftCount);
            if (byCount != 0) {
                return byCount;
            }
            int byChannel = left.getChannelCode().compareTo(right.getChannelCode());
            return byChannel != 0
                ? byChannel
                : left.getParticipantCode().compareTo(right.getParticipantCode());
        });
        return eligibleAccounts;
    }

    /**
     * 查询账户下符合指定业务基础条件的全部票据（兼容接口，条件已全面下推至 SQL）。
     *
     * @param businessCode 业务代码。
     * @param channelCode 发起账户渠道。
     * @param participantCode 发起账户机构参与者代码。
     *
     * @return 返回可发起票据摘要列表。
     */
    public List<BusinessInitiationBill> bills(
        String businessCode,
        String channelCode,
        String participantCode
    ) {
        return queryBillsInternal(businessCode, channelCode, participantCode, null, null, null, null);
    }

    /**
     * 分页与关键词检索账户下可发起指定业务的票据，面向几千上万张存量票据的弹窗选票场景。
     *
     * @param businessCode 业务代码。
     * @param channelCode 发起账户渠道。
     * @param participantCode 发起账户机构参与者代码。
     * @param keyword 可选关键词（支持包号、金额、到期日或参与方名称/代码模糊搜索）。
     * @param focusPackageNo 可选优先置顶的票据包号（用于连贯发起下一笔业务时精准回填）。
     * @param page 页码（从 0 开始）。
     * @param size 每页条数（1～100，默认 50）。
     *
     * @return 返回分页票据结果。
     */
    public BusinessInitiationBillPage billsPage(
        String businessCode,
        String channelCode,
        String participantCode,
        String keyword,
        String focusPackageNo,
        int page,
        int size
    ) {
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(size <= 0 ? 50 : size, 100));
        BusinessInitiationDefinition definition = requireDefinition(businessCode);
        if (!definition.isRequiresBill()) {
            return new BusinessInitiationBillPage(
                Collections.<BusinessInitiationBill>emptyList(),
                0L,
                safePage,
                safeSize,
                false
            );
        }
        String code = definition.getCode();
        Map<String, BusinessInitiationAccount> accountMap = accountMap();
        KeywordCriteria criteria = parseKeywordCriteria(keyword, accountMap);
        long total = countBillsInternal(code, channelCode, participantCode, criteria);
        if (total <= 0L) {
            return new BusinessInitiationBillPage(
                Collections.<BusinessInitiationBill>emptyList(),
                0L,
                safePage,
                safeSize,
                false
            );
        }
        int offset = safePage * safeSize;
        String effectiveFocus = safePage == 0 && !blank(focusPackageNo)
            ? focusPackageNo.trim()
            : null;
        List<BusinessInitiationBill> items = queryBillsInternal(
            code,
            channelCode,
            participantCode,
            criteria,
            effectiveFocus,
            Integer.valueOf(offset),
            Integer.valueOf(safeSize),
            accountMap
        );
        boolean hasMore = (long) offset + items.size() < total;
        return new BusinessInitiationBillPage(items, total, safePage, safeSize, hasMore);
    }

    private long countBillsInternal(
        String code,
        String channelCode,
        String participantCode,
        KeywordCriteria criteria
    ) {
        if (PLEDGE_RELEASE.equals(code)) {
            return initiationMapper.countEligiblePledgeReleaseBills(
                channelCode,
                participantCode,
                criteria.keyword,
                criteria.keywordAmount,
                criteria.keywordDate,
                criteria.matchedCodes
            );
        }
        if (ACTIVE_PAYMENT.equals(code) || BILL_FREEZE.equals(code)) {
            return initiationMapper.countEligibleAcceptorBills(
                code,
                channelCode,
                participantCode,
                criteria.keyword,
                criteria.keywordAmount,
                criteria.keywordDate,
                criteria.matchedCodes
            );
        }
        if (RECOURSE_SETTLEMENT.equals(code)) {
            return initiationMapper.countEligibleRecourseSettlementBills(
                channelCode,
                participantCode,
                criteria.keyword,
                criteria.keywordAmount,
                criteria.keywordDate,
                criteria.matchedCodes
            );
        }
        if (GENERAL_CANCEL.equals(code)) {
            return initiationMapper.countEligibleCancelBills(
                channelCode,
                participantCode,
                criteria.keyword,
                criteria.keywordAmount,
                criteria.keywordDate,
                criteria.matchedCodes
            );
        }
        return initiationMapper.countEligibleHolderBills(
            code,
            channelCode,
            participantCode,
            criteria.keyword,
            criteria.keywordAmount,
            criteria.keywordDate,
            criteria.matchedCodes
        );
    }

    private List<BusinessInitiationBill> queryBillsInternal(
        String businessCode,
        String channelCode,
        String participantCode,
        KeywordCriteria criteria,
        String focusPackageNo,
        Integer offset,
        Integer size
    ) {
        BusinessInitiationDefinition definition = requireDefinition(businessCode);
        if (!definition.isRequiresBill()) {
            return new ArrayList<BusinessInitiationBill>();
        }
        return queryBillsInternal(
            definition.getCode(),
            channelCode,
            participantCode,
            criteria == null ? KeywordCriteria.EMPTY : criteria,
            focusPackageNo,
            offset,
            size,
            accountMap()
        );
    }

    private List<BusinessInitiationBill> queryBillsInternal(
        String code,
        String channelCode,
        String participantCode,
        KeywordCriteria criteria,
        String focusPackageNo,
        Integer offset,
        Integer size,
        Map<String, BusinessInitiationAccount> accountMap
    ) {
        List<BusinessInitiationBill> result = new ArrayList<BusinessInitiationBill>();
        if (PLEDGE_RELEASE.equals(code)) {
            for (InitiationPledgeBillRow row : initiationMapper.findEligiblePledgeReleaseBills(
                channelCode,
                participantCode,
                criteria.keyword,
                criteria.keywordAmount,
                criteria.keywordDate,
                criteria.matchedCodes,
                focusPackageNo,
                offset,
                size
            )) {
                BigDecimal available = row.getPledgeAmount().subtract(
                    row.getReleasedAmount() == null ? BigDecimal.ZERO : row.getReleasedAmount()
                );
                String billSubrange = formatRange(row.getRangeStartNo(), row.getRangeEndNo());
                String pledgeSubrange = blank(row.getPledgeSubrange())
                    ? billSubrange
                    : row.getPledgeSubrange();
                BigDecimal standard = row.getPledgeStandardAmount() != null
                    ? row.getPledgeStandardAmount()
                    : (row.getStandardAmount() == null
                        ? new BigDecimal("0.01")
                        : row.getStandardAmount());
                BusinessInitiationAccount receiver = accountMap.get(
                    row.getPledgorChannelCode() + "|" + row.getPledgorParticipantIdentifier()
                );
                result.add(new BusinessInitiationBill(
                    row.getBillId(),
                    row.getPackageNo(),
                    billSubrange,
                    row.getFaceAmount(),
                    available,
                    pledgeSubrange,
                    standard,
                    row.getDueDate() == null ? null : row.getDueDate().toString(),
                    row.getBillStatus(),
                    row.getCirculationFlag(),
                    row.getTransferabilityMark(),
                    null,
                    null,
                    null,
                    null,
                    row.getPledgorChannelCode(),
                    row.getPledgorParticipantIdentifier(),
                    receiver == null
                        ? (blank(row.getPledgorParticipantIdentifier())
                            ? null
                            : row.getPledgorParticipantIdentifier())
                        : receiver.getDisplayName(),
                    null,
                    null,
                    row.getFrozenFlag()
                ));
            }
            return result;
        }
        if (ACTIVE_PAYMENT.equals(code) || BILL_FREEZE.equals(code)) {
            for (BillRecord bill : initiationMapper.findEligibleAcceptorBills(
                code,
                channelCode,
                participantCode,
                criteria.keyword,
                criteria.keywordAmount,
                criteria.keywordDate,
                criteria.matchedCodes,
                focusPackageNo,
                offset,
                size
            )) {
                if (ACTIVE_PAYMENT.equals(code)) {
                    result.add(toBillWithContext(
                        bill,
                        bill.getCurrentHolderChannelCode(),
                        bill.getCurrentHolderParticipantIdentifier(),
                        accountMap,
                        null,
                        "到期日：" + (bill.getDueDate() == null ? "-" : bill.getDueDate())
                    ));
                } else {
                    boolean isFrozen = bill.getFrozenFlag() != null && bill.getFrozenFlag() != 0;
                    result.add(toBillWithContext(
                        bill,
                        null,
                        null,
                        accountMap,
                        null,
                        isFrozen ? "当前已冻结（可发起 ST02 解冻）" : "当前未冻结（可发起 ST01 冻结）"
                    ));
                }
            }
            return result;
        }
        if (RECOURSE_SETTLEMENT.equals(code)) {
            for (InitiationRecourseBillRow row : initiationMapper.findEligibleRecourseSettlementBills(
                channelCode,
                participantCode,
                criteria.keyword,
                criteria.keywordAmount,
                criteria.keywordDate,
                criteria.matchedCodes,
                focusPackageNo,
                offset,
                size
            )) {
                String subrange = formatRange(row.getRangeStartNo(), row.getRangeEndNo());
                BigDecimal standard = row.getStandardAmount() == null
                    ? new BigDecimal("0.01")
                    : row.getStandardAmount();
                BusinessInitiationAccount receiver = accountMap.get(
                    row.getRecourserChannelCode() + "|" + row.getRecourserIdentifier()
                );
                result.add(new BusinessInitiationBill(
                    row.getBillId(),
                    row.getPackageNo(),
                    subrange,
                    row.getFaceAmount(),
                    row.getFaceAmount(),
                    subrange,
                    standard,
                    row.getDueDate() == null ? null : row.getDueDate().toString(),
                    row.getBillStatus(),
                    row.getCirculationFlag(),
                    row.getTransferabilityMark(),
                    null,
                    null,
                    null,
                    null,
                    row.getRecourserChannelCode(),
                    row.getRecourserIdentifier(),
                    receiver == null
                        ? (blank(row.getRecourserIdentifier()) ? null : row.getRecourserIdentifier())
                        : receiver.getDisplayName(),
                    row.getOriginalMessageId(),
                    "原追索报文：" + row.getOriginalMessageId(),
                    row.getFrozenFlag()
                ));
            }
            return result;
        }
        if (GENERAL_CANCEL.equals(code)) {
            for (InitiationCancelBillRow row : initiationMapper.findEligibleCancelBills(
                channelCode,
                participantCode,
                criteria.keyword,
                criteria.keywordAmount,
                criteria.keywordDate,
                criteria.matchedCodes,
                focusPackageNo,
                offset,
                size
            )) {
                String subrange = formatRange(row.getRangeStartNo(), row.getRangeEndNo());
                BigDecimal standard = row.getStandardAmount() == null
                    ? new BigDecimal("0.01")
                    : row.getStandardAmount();
                result.add(new BusinessInitiationBill(
                    row.getBillId(),
                    row.getPackageNo(),
                    subrange,
                    row.getFaceAmount(),
                    row.getFaceAmount(),
                    subrange,
                    standard,
                    row.getDueDate() == null ? null : row.getDueDate().toString(),
                    row.getBillStatus(),
                    row.getCirculationFlag(),
                    row.getTransferabilityMark(),
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    row.getOriginalMessageId(),
                    row.getBusinessType()
                        + " · " + row.getBusinessStatus()
                        + "（" + row.getMessageCode() + "）",
                    row.getFrozenFlag()
                ));
            }
            return result;
        }
        for (BillRecord bill : initiationMapper.findEligibleHolderBills(
            code,
            channelCode,
            participantCode,
            criteria.keyword,
            criteria.keywordAmount,
            criteria.keywordDate,
            criteria.matchedCodes,
            focusPackageNo,
            offset,
            size
        )) {
            if (ACCEPTANCE.equals(code) || PROMPT_PAYMENT.equals(code)) {
                result.add(toBill(
                    bill,
                    bill.getAcceptorChannelCode(),
                    bill.getAcceptorParticipantIdentifier(),
                    accountMap
                ));
            } else if (COLLECTION.equals(code)) {
                result.add(toBill(
                    bill,
                    bill.getPayeeChannelCode(),
                    bill.getPayeeParticipantIdentifier(),
                    accountMap
                ));
            } else if (TRANSFERABILITY_REVOKE.equals(code)) {
                result.add(toBill(
                    bill,
                    bill.getDrawerChannelCode(),
                    bill.getDrawerParticipantIdentifier(),
                    accountMap
                ));
            } else {
                result.add(toBill(bill, null, null, accountMap));
            }
        }
        return result;
    }

    private KeywordCriteria parseKeywordCriteria(
        String rawKeyword,
        Map<String, BusinessInitiationAccount> accountMap
    ) {
        if (blank(rawKeyword)) {
            return KeywordCriteria.EMPTY;
        }
        String trimmed = rawKeyword.trim();
        BigDecimal amount = null;
        if (trimmed.matches("[0-9]+(\\.[0-9]{1,2})?")) {
            try {
                amount = new BigDecimal(trimmed);
            } catch (NumberFormatException ignored) {
                amount = null;
            }
        }
        LocalDate date = null;
        if (trimmed.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) {
            try {
                date = LocalDate.parse(trimmed);
            } catch (DateTimeParseException ignored) {
                date = null;
            }
        }
        Set<String> matchedCodes = new LinkedHashSet<String>();
        String lower = trimmed.toLowerCase(Locale.ROOT);
        for (BusinessInitiationAccount account : accountMap.values()) {
            if (account.getDisplayName() != null
                && account.getDisplayName().toLowerCase(Locale.ROOT).contains(lower)) {
                matchedCodes.add(account.getParticipantCode());
                if (matchedCodes.size() >= 50) {
                    break;
                }
            }
        }
        return new KeywordCriteria(
            trimmed,
            amount,
            date,
            matchedCodes.isEmpty() ? null : new ArrayList<String>(matchedCodes)
        );
    }

    private String formatRange(Long start, Long end) {
        return start == null || end == null
            ? "0"
            : String.format("%012d,%012d", start, end);
    }

    private static final class KeywordCriteria {
        private static final KeywordCriteria EMPTY = new KeywordCriteria(null, null, null, null);
        private final String keyword;
        private final BigDecimal keywordAmount;
        private final LocalDate keywordDate;
        private final List<String> matchedCodes;

        private KeywordCriteria(
            String keyword,
            BigDecimal keywordAmount,
            LocalDate keywordDate,
            List<String> matchedCodes
        ) {
            this.keyword = keyword;
            this.keywordAmount = keywordAmount;
            this.keywordDate = keywordDate;
            this.matchedCodes = matchedCodes;
        }
    }

    /**
     * 查询指定业务的接收方候选。
     *
     * <p>实现要点：出票和可选接收方返回全部有效账户；固定接收方只在能读取票据时返回
     * 票据上的承兑人、收款人或出票人；解质押的固定接收方由票据列表直接带出；撤票的
     * 接收方固定为票交所仿真端，不返回参与者候选。
     *
     * @param businessCode 业务代码。
     * @param billId 票据主键，可为空。
     * @param channelCode 发起账户渠道，可为空。
     * @param participantCode 发起账户机构参与者代码，可为空。
     *
     * @return 返回接收方模式和候选。
     */
    public BusinessInitiationReceiver receivers(
        String businessCode,
        Long billId,
        String channelCode,
        String participantCode
    ) {
        BusinessInitiationDefinition definition = requireDefinition(businessCode);
        if ("EXCHANGE".equals(definition.getReceiverMode())) {
            return new BusinessInitiationReceiver("EXCHANGE", new ArrayList<>());
        }
        if ("ISSUE".equals(definition.getReceiverMode())) {
            return new BusinessInitiationReceiver("ISSUE", accounts());
        }
        if ("SELECT".equals(definition.getReceiverMode())) {
            List<BusinessInitiationAccount> options = accounts();
            if (DISCOUNT.equals(definition.getCode())) {
                options.removeIf(account -> !account.isDiscountInvestor());
            } else if (ENDORSEMENT.equals(definition.getCode())
                || PLEDGE.equals(definition.getCode())) {
                options.removeIf(account -> !account.isEnterprise());
            }
            if (!blank(channelCode) && !blank(participantCode)) {
                options.removeIf(account ->
                    channelCode.equals(account.getChannelCode())
                        && participantCode.equals(account.getParticipantCode())
                );
            }
            return new BusinessInitiationReceiver("SELECT", options);
        }
        if (billId == null) {
            return new BusinessInitiationReceiver("FIXED", new ArrayList<>());
        }
        BillRecord bill = businessMapper.findBillById(billId);
        if (bill == null) {
            throw new BusinessValidationException("INITIATION_BILL_NOT_FOUND", "票据不存在");
        }
        Map<String, BusinessInitiationAccount> accountMap = accountMap();
        BusinessInitiationAccount receiver = null;
        if (ACCEPTANCE.equals(definition.getCode())
            || PROMPT_PAYMENT.equals(definition.getCode())) {
            receiver = account(
                bill.getAcceptorChannelCode(),
                bill.getAcceptorParticipantIdentifier(),
                accountMap
            );
        } else if (ACTIVE_PAYMENT.equals(definition.getCode())) {
            receiver = account(
                bill.getCurrentHolderChannelCode(),
                bill.getCurrentHolderParticipantIdentifier(),
                accountMap
            );
        } else if (COLLECTION.equals(definition.getCode())) {
            receiver = account(
                bill.getPayeeChannelCode(),
                bill.getPayeeParticipantIdentifier(),
                accountMap
            );
        } else if (TRANSFERABILITY_REVOKE.equals(definition.getCode())) {
            receiver = account(
                bill.getDrawerChannelCode(),
                bill.getDrawerParticipantIdentifier(),
                accountMap
            );
        }
        return new BusinessInitiationReceiver(
            "FIXED",
            receiver == null
                ? new ArrayList<>()
                : new ArrayList<>(Arrays.asList(receiver))
        );
    }

    /**
     * 执行“三合一出票”：出票登记 → 提示承兑 → 提示收票。
     *
     * <p>实现要点：每一步都先查询票据当前状态；只有达到下一步可发起状态才提交
     * 对应业务。内部默认渠道会立即完成并继续；外部渠道返回受理等待时停止，
     * 保留已完成阶段并把后续阶段标记为 WAITING。
     *
     * @param request 三合一出票请求，字段与出票登记一致。
     *
     * @return 返回三阶段结果。
     */
    public ThreeInOneResult initiateThreeInOne(BusinessInitiationRequest request) {
        BusinessInitiationRequest issueRequest = copyIssueRequest(request);
        List<ThreeInOneStage> stages = new ArrayList<ThreeInOneStage>();
        InboundResult issue = initiate(issueRequest);
        stages.add(stage("ISSUE", "出票登记", issue));
        if (!"COMPLETED".equals(issue.getStatus())) {
            return new ThreeInOneResult(
                issue.getStatus(),
                null,
                "出票登记未完成，后续承兑和收票未发起",
                stages
            );
        }
        String packageNo = extractPackageNo(issue.getResultMessage());
        BillRecord bill = businessMapper.findBillByPackageNo(packageNo);
        if (bill == null) {
            throw new BusinessValidationException(
                "THREE_IN_ONE_BILL_NOT_FOUND",
                "出票成功但未找到票据：" + packageNo
            );
        }
        if (!awaitBillState(bill.getId(), "已出票", "待收票")) {
            stages.add(waitingStage("ACCEPTANCE", "提示承兑", "等待票据进入已出票/待收票"));
            return new ThreeInOneResult(
                "PENDING",
                packageNo,
                "票据尚未进入可提示承兑状态，流程暂停",
                stages
            );
        }

        BusinessInitiationRequest acceptance = copyIssueRequest(request);
        acceptance.setBusinessCode(ACCEPTANCE);
        acceptance.setBillId(bill.getId());
        InboundResult accepted = initiate(acceptance);
        stages.add(stage("ACCEPTANCE", "提示承兑", accepted));
        if (!"COMPLETED".equals(accepted.getStatus())) {
            stages.add(waitingStage("COLLECTION", "提示收票", "等待承兑完成"));
            return new ThreeInOneResult(
                "PENDING".equals(accepted.getStatus())
                    || "APPLICATION_ACCEPTED".equals(accepted.getStatus())
                    ? "PENDING"
                    : accepted.getStatus(),
                packageNo,
                pendingMessage(accepted.getStatus(), "提示承兑"),
                stages
            );
        }
        if (!awaitBillState(bill.getId(), "已承兑", "待收票")) {
            stages.add(waitingStage("COLLECTION", "提示收票", "等待票据进入已承兑/待收票"));
            return new ThreeInOneResult(
                "PENDING",
                packageNo,
                "票据尚未进入可提示收票状态，流程暂停",
                stages
            );
        }

        BusinessInitiationRequest collection = copyIssueRequest(request);
        collection.setBusinessCode(COLLECTION);
        collection.setBillId(bill.getId());
        InboundResult collected = initiate(collection);
        stages.add(stage("COLLECTION", "提示收票", collected));
        if ("COMPLETED".equals(collected.getStatus())) {
            return new ThreeInOneResult(
                "COMPLETED",
                packageNo,
                "出票登记、提示承兑、提示收票均已完成",
                stages
            );
        }
        return new ThreeInOneResult(
            "PENDING".equals(collected.getStatus())
                || "APPLICATION_ACCEPTED".equals(collected.getStatus())
                ? "PENDING"
                : collected.getStatus(),
            packageNo,
            pendingMessage(collected.getStatus(), "提示收票"),
            stages
        );
    }

    /**
     * 复制出票请求，避免改变页面提交对象。
     *
     * @param request 原始请求。
     *
     * @return 返回业务代码为 ISSUE 的副本。
     */
    private BusinessInitiationRequest copyIssueRequest(BusinessInitiationRequest request) {
        if (request == null) {
            throw new BusinessValidationException("INITIATION_REQUEST_REQUIRED", "业务发起请求不能为空");
        }
        BusinessInitiationRequest copy = new BusinessInitiationRequest();
        copy.setBusinessCode(ISSUE);
        copy.setInitiatorChannelCode(request.getInitiatorChannelCode());
        copy.setInitiatorParticipantCode(request.getInitiatorParticipantCode());
        copy.setReceiverChannelCode(request.getReceiverChannelCode());
        copy.setReceiverParticipantCode(request.getReceiverParticipantCode());
        copy.setPayeeChannelCode(request.getPayeeChannelCode());
        copy.setPayeeParticipantCode(request.getPayeeParticipantCode());
        copy.setBusinessDate(request.getBusinessDate());
        copy.setAmount(request.getAmount());
        copy.setDueDate(request.getDueDate());
        copy.setSplitFlag(request.getSplitFlag());
        copy.setTransferabilityMark(request.getTransferabilityMark());
        copy.setBusinessCategory(request.getBusinessCategory());
        copy.setDiscountRate(request.getDiscountRate());
        return copy;
    }

    /**
     * 从出票结果说明中提取票据包号。
     *
     * @param message 出票处理说明。
     *
     * @return 返回票据包号。
     */
    private String extractPackageNo(String message) {
        if (message == null) {
            throw new BusinessValidationException("THREE_IN_ONE_PACKAGE_MISSING", "出票结果未返回票据包号");
        }
        String[] tokens = message.trim().split("\\s+");
        for (int index = tokens.length - 1; index >= 0; index--) {
            if (tokens[index].matches("[0-9]{20,}")) {
                return tokens[index];
            }
        }
        throw new BusinessValidationException("THREE_IN_ONE_PACKAGE_MISSING", "出票结果未返回票据包号");
    }

    /**
     * 等待票据达到指定状态。
     *
     * @param billId 票据主键。
     * @param billStatus 期望票据状态。
     * @param circulationFlag 期望流通标志，可为空。
     *
     * @return 达到状态时返回 true。
     */
    private boolean awaitBillState(Long billId, String billStatus, String circulationFlag) {
        for (int attempt = 0; attempt < 20; attempt++) {
            BillRecord bill = businessMapper.findBillById(billId);
            if (bill != null
                && billStatus.equals(bill.getBillStatus())
                && (blank(circulationFlag) || circulationFlag.equals(bill.getCirculationFlag()))) {
                return true;
            }
            try {
                Thread.sleep(100L);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return false;
    }

    /**
     * 构造等待中的阶段。
     *
     * @param code 阶段代码。
     * @param name 阶段名称。
     * @param message 等待说明。
     *
     * @return 阶段结果。
     */
    private ThreeInOneStage waitingStage(String code, String name, String message) {
        return new ThreeInOneStage(code, name, null, "WAITING", null, message);
    }

    /**
     * 构造阶段结果。
     *
     * @param code 阶段代码。
     * @param name 阶段名称。
     * @param result 入站结果。
     *
     * @return 阶段结果。
     */
    private ThreeInOneStage stage(String code, String name, InboundResult result) {
        return new ThreeInOneStage(
            code,
            name,
            result.getMessageCode(),
            result.getStatus(),
            result.getMessageInstanceId(),
            result.getResultMessage()
        );
    }

    /**
     * 生成等待外部处理的说明。
     *
     * @param status 当前状态。
     * @param label 阶段名称。
     *
     * @return 返回说明。
     */
    private String pendingMessage(String status, String label) {
        if ("APPLICATION_ACCEPTED".equals(status)) {
            return label + "已受理，等待外部渠道应答";
        }
        if ("PENDING".equals(status)) {
            return label + "等待处理";
        }
        return label + "未完成：" + status;
    }

    /**
     * 校验收发起请求、组装 NES 上行报文并交给统一入站流程。
     *
     * @param request 页面提交的业务发起请求。
     *
     * @return 返回统一入站处理结果。
     */
    public InboundResult initiate(BusinessInitiationRequest request) {
        if (request == null) {
            throw new BusinessValidationException("INITIATION_REQUEST_REQUIRED", "业务发起请求不能为空");
        }
        BusinessInitiationDefinition definition = requireDefinition(request.getBusinessCode());
        BusinessInitiationAccount initiator = requireAccount(
            request.getInitiatorChannelCode(),
            request.getInitiatorParticipantCode(),
            "发起账户"
        );
        if (!allowsBranchInitiator(definition.getCode())) {
            requireEnterprise(initiator, "发起账户");
        }
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDate businessDate = businessDateProvider.currentDate();
        String messageParticipant = initiator.getParticipantCode().matches("[0-9]{9}")
            ? initiator.getParticipantCode()
            : "000000000";
        String messageId = messageIdService.nextChannelMessageId(
            initiator.getChannelCode(),
            messageParticipant
        );
        String xml;
        String targetChannel;

        if (ISSUE.equals(definition.getCode())) {
            String billType = "AC02".equalsIgnoreCase(request.getBusinessCategory())
                ? "AC02"
                : "AC01";
            BusinessInitiationAccount acceptor = requireAccount(
                request.getReceiverChannelCode(),
                request.getReceiverParticipantCode(),
                "承兑人"
            );
            if ("AC02".equals(billType)) {
                requireEnterprise(acceptor, "承兑人");
            } else {
                requireBranch(acceptor, "承兑人");
            }
            BusinessInitiationAccount payee = requireAccount(
                request.getPayeeChannelCode(),
                request.getPayeeParticipantCode(),
                "收款人"
            );
            requireEnterprise(payee, "收款人");
            BigDecimal amount = request.getAmount();
            if (amount == null || amount.signum() <= 0) {
                throw new BusinessValidationException("INITIATION_AMOUNT_INVALID", "出票金额必须大于零");
            }
            LocalDate dueDate = parseDate(request.getDueDate(), "到期日");
            if (!dueDate.isAfter(businessDate)
                || dueDate.isAfter(businessDate.plusMonths(6))) {
                throw new BusinessValidationException("INITIATION_DUE_DATE_INVALID", "到期日必须晚于今天且不超过 6 个月");
            }
            String splitFlag = blank(request.getSplitFlag()) ? "1" : request.getSplitFlag().trim();
            String transferability = blank(request.getTransferabilityMark())
                ? "EM00"
                : request.getTransferabilityMark().trim();
            xml = xmlBuilder.issue(
                messageId,
                now,
                initiator.getChannelCode(),
                initiator.getParticipantCode(),
                acceptor.getChannelCode(),
                acceptor.getParticipantCode(),
                payee.getChannelCode(),
                payee.getParticipantCode(),
                amount,
                dueDate,
                splitFlag,
                transferability,
                billType
            );
            targetChannel = acceptor.getChannelCode();
        } else {
            boolean skipHolderCheck = PLEDGE_RELEASE.equals(definition.getCode())
                || ACTIVE_PAYMENT.equals(definition.getCode())
                || RECOURSE_SETTLEMENT.equals(definition.getCode())
                || GENERAL_CANCEL.equals(definition.getCode())
                || BILL_FREEZE.equals(definition.getCode());
            BillRecord bill = skipHolderCheck
                ? requireBill(request.getBillId())
                : requireHeldBill(request.getBillId(), initiator);
            if (PLEDGE_RELEASE.equals(definition.getCode())) {
                PledgeRecord pledge = requireActivePledge(bill, initiator);
                BigDecimal available = pledge.getPledgeAmount().subtract(
                    pledge.getReleasedAmount() == null
                        ? BigDecimal.ZERO
                        : pledge.getReleasedAmount()
                );
                BigDecimal standard = pledge.getStandardAmount() == null
                    ? bill.getStandardAmount()
                    : pledge.getStandardAmount();
                BigDecimal amount = resolveSplitAmount(request, available, standard);
                String subrange = splitSubrange(
                    pledgeSubrange(pledge, bill),
                    amount,
                    standard
                );
                xml = xmlBuilder.pledgeRelease(
                    messageId,
                    now,
                    bill,
                    initiator.getChannelCode(),
                    initiator.getParticipantCode(),
                    amount,
                    subrange
                );
                targetChannel = pledge.getPledgorChannelCode();
            } else if (ACCEPTANCE.equals(definition.getCode())) {
                requireEligible(definition.getCode(), bill);
                xml = xmlBuilder.acceptance(messageId, now, bill);
                targetChannel = bill.getAcceptorChannelCode();
            } else if (COLLECTION.equals(definition.getCode())) {
                requireEligible(definition.getCode(), bill);
                xml = xmlBuilder.collection(messageId, now, bill);
                targetChannel = bill.getPayeeChannelCode();
            } else if (ENDORSEMENT.equals(definition.getCode())) {
                requireEligible(definition.getCode(), bill);
                BusinessInitiationAccount receiver = requireReceiver(request, initiator);
                BigDecimal amount = resolveSplitAmount(
                    request,
                    bill.getFaceAmount(),
                    bill.getStandardAmount()
                );
                String subrange = splitSubrange(
                    fullSubrange(bill),
                    amount,
                    bill.getStandardAmount()
                );
                xml = xmlBuilder.endorsement(
                    messageId,
                    now,
                    bill,
                    initiator.getChannelCode(),
                    initiator.getParticipantCode(),
                    receiver.getChannelCode(),
                    receiver.getParticipantCode(),
                    amount,
                    subrange
                );
                targetChannel = receiver.getChannelCode();
            } else if (DISCOUNT.equals(definition.getCode())) {
                requireEligible(definition.getCode(), bill);
                BusinessInitiationAccount receiver = requireReceiver(request, initiator);
                BigDecimal rate = request.getDiscountRate() == null
                    ? new BigDecimal("0.02")
                    : request.getDiscountRate();
                if (rate.signum() < 0 || rate.compareTo(BigDecimal.ONE) >= 0) {
                    throw new BusinessValidationException("INITIATION_RATE_INVALID", "贴现利率必须满足 0 <= 利率 < 1");
                }
                BigDecimal amount = resolveSplitAmount(
                    request,
                    bill.getFaceAmount(),
                    bill.getStandardAmount()
                );
                String subrange = splitSubrange(
                    fullSubrange(bill),
                    amount,
                    bill.getStandardAmount()
                );
                xml = xmlBuilder.discount(
                    messageId,
                    now,
                    bill,
                    initiator.getChannelCode(),
                    initiator.getParticipantCode(),
                    receiver.getChannelCode(),
                    receiver.getParticipantCode(),
                    rate,
                    amount,
                    subrange
                );
                targetChannel = receiver.getChannelCode();
            } else if (PLEDGE.equals(definition.getCode())) {
                requireEligible(definition.getCode(), bill);
                BusinessInitiationAccount receiver = requireReceiver(request, initiator);
                BigDecimal amount = resolveSplitAmount(
                    request,
                    bill.getFaceAmount(),
                    bill.getStandardAmount()
                );
                String subrange = splitSubrange(
                    fullSubrange(bill),
                    amount,
                    bill.getStandardAmount()
                );
                xml = xmlBuilder.pledge(
                    messageId,
                    now,
                    bill,
                    initiator.getChannelCode(),
                    initiator.getParticipantCode(),
                    receiver.getChannelCode(),
                    receiver.getParticipantCode(),
                    amount,
                    subrange
                );
                targetChannel = receiver.getChannelCode();
            } else if (TRANSFERABILITY_REVOKE.equals(definition.getCode())) {
                requireEligible(definition.getCode(), bill);
                xml = xmlBuilder.transferabilityRevoke(
                    messageId,
                    now,
                    bill,
                    initiator.getChannelCode(),
                    initiator.getParticipantCode()
                );
                targetChannel = bill.getDrawerChannelCode();
            } else if (BILL_WITHDRAW.equals(definition.getCode())) {
                requireEligible(definition.getCode(), bill);
                requireDrawer(bill, initiator);
                xml = xmlBuilder.withdraw(
                    messageId,
                    now,
                    bill,
                    initiator.getChannelCode(),
                    initiator.getParticipantCode()
                );
                targetChannel = bill.getDrawerChannelCode();
            } else if (PROMPT_PAYMENT.equals(definition.getCode())) {
                requireEligible(definition.getCode(), bill);
                SettlementAccountProjection settlementAcct = resolveSettlementAccount(initiator);
                String settlementMode = blank(request.getSettlementMode())
                    ? "ST01"
                    : request.getSettlementMode().trim();
                xml = xmlBuilder.promptPayment(
                    messageId,
                    now,
                    bill,
                    initiator.getChannelCode(),
                    initiator.getParticipantCode(),
                    settlementMode,
                    settlementAcct.accountName,
                    settlementAcct.accountNo,
                    settlementAcct.branchId
                );
                targetChannel = bill.getAcceptorChannelCode();
            } else if (ACTIVE_PAYMENT.equals(definition.getCode())) {
                requireEligible(definition.getCode(), bill);
                requireAcceptor(bill, initiator);
                SettlementAccountProjection settlementAcct = resolveSettlementAccount(initiator);
                xml = xmlBuilder.activePayment(
                    messageId,
                    now,
                    bill,
                    initiator.getChannelCode(),
                    initiator.getParticipantCode(),
                    bill.getCurrentHolderChannelCode(),
                    bill.getCurrentHolderParticipantIdentifier(),
                    settlementAcct.accountName,
                    settlementAcct.accountNo,
                    settlementAcct.branchId
                );
                targetChannel = bill.getCurrentHolderChannelCode();
            } else if (RECOURSE_NOTICE.equals(definition.getCode())) {
                requireEligible(definition.getCode(), bill);
                BusinessInitiationAccount receiver = requireReceiver(request, initiator);
                String category = blank(request.getBusinessCategory())
                    ? ("追索中".equals(bill.getCirculationFlag()) ? "BC14" : "BC15")
                    : request.getBusinessCategory().trim();
                xml = xmlBuilder.recourseNotice(
                    messageId,
                    now,
                    bill,
                    initiator.getChannelCode(),
                    initiator.getParticipantCode(),
                    receiver.getChannelCode(),
                    receiver.getParticipantCode(),
                    category
                );
                targetChannel = receiver.getChannelCode();
            } else if (RECOURSE_SETTLEMENT.equals(definition.getCode())) {
                RecourseRecord recourse = requireOpenRecourse(bill, initiator, request.getOriginalMessageId());
                MessageRecord origMsg = messageMapper.findById(
                    recourse.getApplicationMessageInstanceId()
                );
                if (origMsg == null) {
                    throw new BusinessValidationException(
                        "INITIATION_RECOURSE_MESSAGE_MISSING",
                        "原追索通知报文不存在"
                    );
                }
                SettlementAccountProjection settlementAcct = resolveSettlementAccount(initiator);
                String settlementMode = blank(request.getSettlementMode())
                    ? "ST01"
                    : request.getSettlementMode().trim();
                xml = xmlBuilder.recourseSettlement(
                    messageId,
                    now,
                    origMsg,
                    bill,
                    initiator.getChannelCode(),
                    initiator.getParticipantCode(),
                    settlementMode,
                    settlementAcct.accountName,
                    settlementAcct.accountNo,
                    settlementAcct.branchId
                );
                targetChannel = recourse.getRecourserChannelCode();
            } else if (GENERAL_CANCEL.equals(definition.getCode())) {
                CancellableCaseView cancelTarget = requireCancellableCase(
                    bill,
                    initiator,
                    request.getOriginalMessageId()
                );
                String cancelParticipant = blank(cancelTarget.application.getSenderParticipantCode())
                    ? resolveChannelDirectParticipant(initiator.getChannelCode())
                    : cancelTarget.application.getSenderParticipantCode();
                if (cancelParticipant != null && cancelParticipant.matches("[0-9]{9}")) {
                    messageId = messageIdService.nextChannelMessageId(
                        initiator.getChannelCode(),
                        cancelParticipant
                    );
                }
                String note = blank(request.getNote())
                    ? "业务发起页面主动撤销待签收业务"
                    : request.getNote().trim();
                xml = xmlWriter.cim002(
                    messageId,
                    now,
                    cancelTarget.application.getMessageId(),
                    cancelTarget.application.getMessageCreatedAt(),
                    initiator.getChannelCode(),
                    cancelParticipant,
                    note
                );
                targetChannel = properties.getExchangeChannelCode();
            } else if (BILL_FREEZE.equals(definition.getCode())) {
                requireEligible(definition.getCode(), bill);
                requireAcceptor(bill, initiator);
                boolean currentlyFrozen = bill.getFrozenFlag() != null && bill.getFrozenFlag() != 0;
                String action = blank(request.getFreezeAction())
                    ? (currentlyFrozen ? "ST02" : "ST01")
                    : request.getFreezeAction().trim();
                xml = xmlBuilder.billFreeze(
                    messageId,
                    now,
                    bill,
                    initiator.getChannelCode(),
                    initiator.getParticipantCode(),
                    action
                );
                targetChannel = properties.getExchangeChannelCode();
            } else {
                throw new BusinessValidationException("INITIATION_BUSINESS_UNSUPPORTED", "不支持的业务类型");
            }
        }

        TransportHeader header = headerFactory.outgoing(
            definition.getMessageCode(),
            messageId,
            initiator.getChannelCode(),
            properties.getExchangeChannelCode(),
            initiator.getChannelCode(),
            targetChannel,
            "U"
        );
        return inboundMessageService.handle(
            headerCodec.assemble(header, xml.getBytes(StandardCharsets.UTF_8))
        );
    }

    /**
     * 校验票据由发起账户持有，并返回主档。
     *
     * @param billId 票据主键。
     * @param initiator 发起账户。
     *
     * @return 返回票据主档。
     */
    private BillRecord requireHeldBill(Long billId, BusinessInitiationAccount initiator) {
        if (billId == null) {
            throw new BusinessValidationException("INITIATION_BILL_REQUIRED", "请选择要发起业务的票据");
        }
        BillRecord bill = businessMapper.findBillById(billId);
        if (bill == null) {
            throw new BusinessValidationException("INITIATION_BILL_NOT_FOUND", "票据不存在");
        }
        if (!initiator.getChannelCode().equals(bill.getCurrentHolderChannelCode())
            || (!initiator.getParticipantCode().equals(bill.getCurrentHolderParticipantCode())
                && !initiator.getParticipantCode().equals(
                    bill.getCurrentHolderParticipantIdentifier()
                ))) {
            throw new BusinessValidationException("INITIATION_BILL_NOT_HELD", "票据不属于发起账户");
        }
        return bill;
    }

    /**
     * 判断指定账户是否为票据出票人。
     *
     * <p>实现要点：撤票申请人必须是出票人，渠道和机构参与者代码/企业标识任一匹配
     * 即可；企业票据账户使用账户识别码，机构参与者使用 9 位参与者代码。
     *
     * @param bill 票据主档，提供出票人渠道、参与者代码和企业标识。
     * @param channelCode 发起账户渠道。
     * @param participantCode 发起账户机构参与者代码或企业账户识别码。
     *
     * @return 是该票据出票人时返回 true。
     */
    private boolean isDrawer(BillRecord bill, String channelCode, String participantCode) {
        return bill != null
            && channelCode != null
            && channelCode.equals(bill.getDrawerChannelCode())
            && (participantCode != null
                && (participantCode.equals(bill.getDrawerParticipantIdentifier())
                    || participantCode.equals(bill.getDrawerParticipantCode())));
    }

    /**
     * 校验撤票申请人为票据出票人。
     *
     * <p>实现要点：调用 {@link #isDrawer} 同时比对渠道和参与者代码/企业标识，
     * 不满足时在组装报文前拒绝，避免依赖下游处理器返回通用拒绝。
     *
     * <p>失败语义：申请账户与票据出票人不一致时抛出
     * {@code INITIATION_WITHDRAW_DRAWER_REQUIRED}，不改变票据状态。
     *
     * @param bill 票据主档，提供出票人渠道、参与者代码和企业标识。
     * @param initiator 发起账户，提供渠道和机构参与者代码/企业账户识别码。
     */
    private void requireDrawer(BillRecord bill, BusinessInitiationAccount initiator) {
        if (!isDrawer(
            bill,
            initiator.getChannelCode(),
            initiator.getParticipantCode()
        )) {
            throw new BusinessValidationException(
                "INITIATION_WITHDRAW_DRAWER_REQUIRED",
                "撤票申请人必须为票据出票人"
            );
        }
    }

    /**
     * 读取指定票据，不做持票账户校验。
     *
     * <p>实现要点：解质押申请人是原质权人，不一定持有票据，因此只校验票据存在，
     * 再由 ACTIVE 质押记录校验质权人。
     *
     * @param billId 票据主键。
     *
     * @return 返回票据主档。
     */
    private BillRecord requireBill(Long billId) {
        if (billId == null) {
            throw new BusinessValidationException("INITIATION_BILL_REQUIRED", "请选择要发起业务的票据");
        }
        BillRecord bill = businessMapper.findBillById(billId);
        if (bill == null) {
            throw new BusinessValidationException("INITIATION_BILL_NOT_FOUND", "票据不存在");
        }
        return bill;
    }

    /**
     * 校验指定业务的票据基础可发起条件。
     *
     * @param businessCode 业务代码。
     * @param bill 票据主档。
     */
    private void requireEligible(String businessCode, BillRecord bill) {
        if (!eligible(businessCode, bill)) {
            throw new BusinessValidationException(
                "INITIATION_BILL_STATE_INVALID",
                "票据当前状态不满足该业务发起条件"
            );
        }
    }

    /**
     * 判断票据是否满足指定业务的基础条件。
     *
     * @param businessCode 业务代码。
     * @param bill 票据主档。
     *
     * @return 满足基础条件返回 true。
     */
    private boolean eligible(String businessCode, BillRecord bill) {
        if (bill == null || !"ME02".equals(bill.getMediaCode())) {
            return false;
        }
        if (BILL_FREEZE.equals(businessCode)) {
            return !TERMINAL_STATUSES.contains(bill.getBillStatus());
        }
        boolean frozen = bill.getFrozenFlag() != null && bill.getFrozenFlag() != 0;
        boolean stopped = bill.getStopPaymentFlag() != null && bill.getStopPaymentFlag() != 0;
        if (frozen || stopped) {
            return false;
        }
        if (PROMPT_PAYMENT.equals(businessCode) || RECOURSE_NOTICE.equals(businessCode)) {
            return ("已收票".equals(bill.getBillStatus()) || "已到期".equals(bill.getBillStatus()))
                && ("可流通".equals(bill.getCirculationFlag())
                    || "不可转让".equals(bill.getCirculationFlag())
                    || "追索中".equals(bill.getCirculationFlag()));
        }
        if (ACTIVE_PAYMENT.equals(businessCode)) {
            return ("已收票".equals(bill.getBillStatus()) || "已到期".equals(bill.getBillStatus()))
                && ("可流通".equals(bill.getCirculationFlag())
                    || "不可转让".equals(bill.getCirculationFlag())
                    || "托收在途".equals(bill.getCirculationFlag())
                    || "追索中".equals(bill.getCirculationFlag()));
        }
        if (BILL_WITHDRAW.equals(businessCode)) {
            return ("已出票".equals(bill.getBillStatus())
                    || "已承兑".equals(bill.getBillStatus()))
                && "待收票".equals(bill.getCirculationFlag());
        }
        if (ACCEPTANCE.equals(businessCode)) {
            return "已出票".equals(bill.getBillStatus())
                && "待收票".equals(bill.getCirculationFlag());
        }
        if (COLLECTION.equals(businessCode)) {
            return "已承兑".equals(bill.getBillStatus())
                && "待收票".equals(bill.getCirculationFlag());
        }
        if (ENDORSEMENT.equals(businessCode)
            || DISCOUNT.equals(businessCode)
            || PLEDGE.equals(businessCode)) {
            return "已收票".equals(bill.getBillStatus())
                && "可流通".equals(bill.getCirculationFlag())
                && !"EM01".equals(bill.getTransferabilityMark());
        }
        if (TRANSFERABILITY_REVOKE.equals(businessCode)) {
            return "EM01".equals(bill.getTransferabilityMark())
                && !TERMINAL_STATUSES.contains(bill.getBillStatus())
                && !"待收票".equals(bill.getCirculationFlag());
        }
        return false;
    }

    /**
     * 校验并返回可选接收方，且不允许与发起账户相同。
     *
     * @param request 发起请求。
     * @param initiator 发起账户。
     *
     * @return 返回接收方账户。
     */
    private BusinessInitiationAccount requireReceiver(
        BusinessInitiationRequest request,
        BusinessInitiationAccount initiator
    ) {
        BusinessInitiationAccount receiver = requireAccount(
            request.getReceiverChannelCode(),
            request.getReceiverParticipantCode(),
            "接收方"
        );
        if (receiver.getChannelCode().equals(initiator.getChannelCode())
            && receiver.getParticipantCode().equals(initiator.getParticipantCode())) {
            throw new BusinessValidationException("INITIATION_RECEIVER_INVALID", "接收方不能与发起账户相同");
        }
        if (ENDORSEMENT.equals(request.getBusinessCode())
            || PLEDGE.equals(request.getBusinessCode())) {
            requireEnterprise(receiver, "接收方");
        } else if (DISCOUNT.equals(request.getBusinessCode())) {
            requireBranch(receiver, "贴入人");
            if (!eligibilityService.isBankOrFinanceInstitution(
                receiver.getChannelCode(),
                receiver.getParticipantCode()
            )) {
                throw new BusinessValidationException(
                    "INITIATION_RECEIVER_INVALID",
                    "贴入人必须为银行类金融机构或财务公司"
                );
            }
        }
        return receiver;
    }

    /**
     * 校验账户为企业票据账户。
     *
     * @param account 账户。
     * @param label 中文角色名。
     */
    private void requireEnterprise(BusinessInitiationAccount account, String label) {
        if (!account.isEnterprise()) {
            throw new BusinessValidationException(
                "INITIATION_ENTERPRISE_REQUIRED",
                label + "必须为企业票据账户"
            );
        }
    }

    /**
     * 校验账户为机构参与者账户。
     *
     * @param account 账户。
     * @param label 中文角色名。
     */
    private void requireBranch(BusinessInitiationAccount account, String label) {
        if (account.isEnterprise()) {
            throw new BusinessValidationException(
                "INITIATION_BRANCH_REQUIRED",
                label + "必须为机构参与者账户"
            );
        }
    }

    /**
     * 校验解质押申请人为原质权人，并返回 ACTIVE 质押。
     *
     * @param bill 票据主档。
     * @param initiator 发起账户。
     *
     * @return 返回 ACTIVE 质押记录。
     */
    private PledgeRecord requireActivePledge(
        BillRecord bill,
        BusinessInitiationAccount initiator
    ) {
        for (PledgeRecord pledge : approvalMapper.findActivePledgesByPledgee(
            initiator.getChannelCode(),
            initiator.getParticipantCode()
        )) {
            if (bill.getId().equals(pledge.getBillId())) {
                return pledge;
            }
        }
        throw new BusinessValidationException("INITIATION_PLEDGE_NOT_FOUND", "该账户下没有该票据的 ACTIVE 质押");
    }

    /**
     * 校验发起账户存在并返回配置/DTO。
     *
     * @param channelCode 渠道代码。
     * @param participantCode 机构参与者代码。
     * @param label 中文角色名。
     *
     * @return 返回账户。
     */
    private BusinessInitiationAccount requireAccount(
        String channelCode,
        String participantCode,
        String label
    ) {
        BusinessInitiationAccount account = accountMap().get(channelCode + "|" + participantCode);
        if (account == null) {
            throw new BusinessValidationException(
                "INITIATION_ACCOUNT_INVALID",
                label + "不存在或已停用"
            );
        }
        return account;
    }

    /**
     * 按机构参与者代码构造账户映射。
     *
     * @return 返回以渠道和参与者代码为键的账户映射。
     */
    private Map<String, BusinessInitiationAccount> accountMap() {
        Map<String, BusinessInitiationAccount> result =
            new LinkedHashMap<String, BusinessInitiationAccount>();
        for (BusinessInitiationAccount account : accounts()) {
            result.put(account.getChannelCode() + "|" + account.getParticipantCode(), account);
        }
        return result;
    }

    /**
     * 把票据主档转换为页面票据摘要。
     *
     * @param bill 票据主档。
     * @param receiverChannel 固定接收方渠道，可为空。
     * @param receiverCode 固定接收方机构代码，可为空。
     * @param accounts 账户映射。
     *
     * @return 返回票据摘要。
     */
    private BusinessInitiationBill toBill(
        BillRecord bill,
        String receiverChannel,
        String receiverCode,
        Map<String, BusinessInitiationAccount> accounts
    ) {
        String subrange = bill.getRangeStartNo() == null || bill.getRangeEndNo() == null
            ? "0"
            : String.format("%012d,%012d", bill.getRangeStartNo(), bill.getRangeEndNo());
        return toBill(
            bill,
            receiverChannel,
            receiverCode,
            accounts,
            bill.getFaceAmount(),
            subrange,
            bill.getStandardAmount() == null
                ? new BigDecimal("0.01")
                : bill.getStandardAmount()
        );
    }

    /**
     * 把票据主档转换为页面票据摘要，并带出可拆包金额和区间。
     *
     * @param bill 票据主档。
     * @param receiverChannel 固定接收方渠道，可为空。
     * @param receiverCode 固定接收方机构代码，可为空。
     * @param accounts 账户映射。
     * @param availableAmount 本次可发起金额。
     * @param availableSubrange 本次可发起区间。
     * @param standardAmount 标准金额。
     *
     * @return 返回票据摘要。
     */
    private BusinessInitiationBill toBill(
        BillRecord bill,
        String receiverChannel,
        String receiverCode,
        Map<String, BusinessInitiationAccount> accounts,
        BigDecimal availableAmount,
        String availableSubrange,
        BigDecimal standardAmount
    ) {
        BusinessInitiationAccount receiver = accounts.get(receiverChannel + "|" + receiverCode);
        String subrange = bill.getRangeStartNo() == null || bill.getRangeEndNo() == null
            ? "0"
            : String.format("%012d,%012d", bill.getRangeStartNo(), bill.getRangeEndNo());
        return new BusinessInitiationBill(
            bill.getId(),
            bill.getPackageNo(),
            subrange,
            bill.getFaceAmount(),
            availableAmount,
            availableSubrange,
            standardAmount,
            bill.getDueDate() == null ? null : bill.getDueDate().toString(),
            bill.getBillStatus(),
            bill.getCirculationFlag(),
            bill.getTransferabilityMark(),
            resolvePartyDisplayName(
                bill.getCurrentHolderName(),
                bill.getCurrentHolderChannelCode(),
                bill.getCurrentHolderParticipantIdentifier(),
                bill.getCurrentHolderParticipantCode(),
                accounts
            ),
            resolvePartyDisplayName(
                bill.getDrawerName(),
                bill.getDrawerChannelCode(),
                bill.getDrawerParticipantIdentifier(),
                bill.getDrawerParticipantCode(),
                accounts
            ),
            resolvePartyDisplayName(
                bill.getAcceptorName(),
                bill.getAcceptorChannelCode(),
                bill.getAcceptorParticipantIdentifier(),
                bill.getAcceptorParticipantCode(),
                accounts
            ),
            resolvePartyDisplayName(
                bill.getPayeeName(),
                bill.getPayeeChannelCode(),
                bill.getPayeeParticipantIdentifier(),
                bill.getPayeeParticipantCode(),
                accounts
            ),
            receiverChannel,
            receiverCode,
            receiver == null
                ? (blank(receiverCode) ? null : receiverCode)
                : receiver.getDisplayName(),
            null,
            null,
            bill.getFrozenFlag()
        );
    }

    private String resolvePartyDisplayName(
        String existingName,
        String channelCode,
        String identifier,
        String participantCode,
        Map<String, BusinessInitiationAccount> accounts
    ) {
        if (!blank(existingName)) {
            return existingName;
        }
        if (blank(channelCode) || accounts == null) {
            return null;
        }
        BusinessInitiationAccount matched = !blank(identifier)
            ? accounts.get(channelCode + "|" + identifier)
            : null;
        if (matched == null && !blank(participantCode)) {
            matched = accounts.get(channelCode + "|" + participantCode);
        }
        if (matched == null || blank(matched.getDisplayName())) {
            return null;
        }
        String display = matched.getDisplayName();
        int slash = display.indexOf(" / ");
        return slash > 0 ? display.substring(0, slash) : display;
    }

    private BusinessInitiationBill toBillWithContext(
        BillRecord bill,
        String receiverChannel,
        String receiverCode,
        Map<String, BusinessInitiationAccount> accounts,
        String originalMessageId,
        String contextLabel
    ) {
        BusinessInitiationAccount receiver = accounts.get(receiverChannel + "|" + receiverCode);
        String subrange = bill.getRangeStartNo() == null || bill.getRangeEndNo() == null
            ? "0"
            : String.format("%012d,%012d", bill.getRangeStartNo(), bill.getRangeEndNo());
        BigDecimal standard = bill.getStandardAmount() == null
            ? new BigDecimal("0.01")
            : bill.getStandardAmount();
        return new BusinessInitiationBill(
            bill.getId(),
            bill.getPackageNo(),
            subrange,
            bill.getFaceAmount(),
            bill.getFaceAmount(),
            subrange,
            standard,
            bill.getDueDate() == null ? null : bill.getDueDate().toString(),
            bill.getBillStatus(),
            bill.getCirculationFlag(),
            bill.getTransferabilityMark(),
            resolvePartyDisplayName(
                bill.getCurrentHolderName(),
                bill.getCurrentHolderChannelCode(),
                bill.getCurrentHolderParticipantIdentifier(),
                bill.getCurrentHolderParticipantCode(),
                accounts
            ),
            resolvePartyDisplayName(
                bill.getDrawerName(),
                bill.getDrawerChannelCode(),
                bill.getDrawerParticipantIdentifier(),
                bill.getDrawerParticipantCode(),
                accounts
            ),
            resolvePartyDisplayName(
                bill.getAcceptorName(),
                bill.getAcceptorChannelCode(),
                bill.getAcceptorParticipantIdentifier(),
                bill.getAcceptorParticipantCode(),
                accounts
            ),
            resolvePartyDisplayName(
                bill.getPayeeName(),
                bill.getPayeeChannelCode(),
                bill.getPayeeParticipantIdentifier(),
                bill.getPayeeParticipantCode(),
                accounts
            ),
            receiverChannel,
            receiverCode,
            receiver == null
                ? (blank(receiverCode) ? null : receiverCode)
                : receiver.getDisplayName(),
            originalMessageId,
            contextLabel,
            bill.getFrozenFlag()
        );
    }

    private boolean isHolderDrivenBusiness(String code) {
        return ACCEPTANCE.equals(code)
            || COLLECTION.equals(code)
            || ENDORSEMENT.equals(code)
            || DISCOUNT.equals(code)
            || PLEDGE.equals(code)
            || TRANSFERABILITY_REVOKE.equals(code)
            || BILL_WITHDRAW.equals(code)
            || PROMPT_PAYMENT.equals(code)
            || RECOURSE_NOTICE.equals(code);
    }

    private boolean allowsBranchInitiator(String code) {
        return PLEDGE_RELEASE.equals(code)
            || ACTIVE_PAYMENT.equals(code)
            || BILL_FREEZE.equals(code)
            || RECOURSE_SETTLEMENT.equals(code)
            || GENERAL_CANCEL.equals(code)
            || PROMPT_PAYMENT.equals(code)
            || RECOURSE_NOTICE.equals(code);
    }

    private boolean matchesParticipant(
        String accountChannel,
        String accountCode,
        String targetChannel,
        String targetIdentifier,
        String targetParticipantCode
    ) {
        if (blank(accountChannel) || !accountChannel.equals(targetChannel)) {
            return false;
        }
        return !blank(accountCode)
            && (accountCode.equals(targetIdentifier)
                || accountCode.equals(targetParticipantCode));
    }

    private void requireAcceptor(BillRecord bill, BusinessInitiationAccount initiator) {
        if (!matchesParticipant(
            initiator.getChannelCode(),
            initiator.getParticipantCode(),
            bill.getAcceptorChannelCode(),
            bill.getAcceptorParticipantIdentifier(),
            bill.getAcceptorParticipantCode()
        )) {
            throw new BusinessValidationException(
                "INITIATION_ACCEPTOR_REQUIRED",
                "该业务必须由票据承兑人发起"
            );
        }
    }

    private List<RecourseRecord> loadOpenRecourses() {
        List<RecourseRecord> result = new ArrayList<RecourseRecord>();
        List<RecourseRecord> recent = recourseMapper.findRecentRecourses(100);
        if (recent == null) {
            return result;
        }
        for (RecourseRecord record : recent) {
            if (record == null || record.getApplicationMessageInstanceId() == null) {
                continue;
            }
            if ("NOTIFIED".equals(record.getRecourseStatus())
                || "PARTIALLY_SETTLED".equals(record.getRecourseStatus())) {
                result.add(record);
            }
        }
        return result;
    }

    private RecourseRecord requireOpenRecourse(
        BillRecord bill,
        BusinessInitiationAccount initiator,
        String originalMessageId
    ) {
        for (RecourseRecord record : loadOpenRecourses()) {
            if (!bill.getId().equals(record.getBillId())) {
                continue;
            }
            if (!matchesParticipant(
                initiator.getChannelCode(),
                initiator.getParticipantCode(),
                record.getRecourseeChannelCode(),
                record.getRecourseeIdentifier(),
                record.getRecourseeParticipantCode()
            )) {
                continue;
            }
            if (!blank(originalMessageId)) {
                MessageRecord msg = messageMapper.findById(
                    record.getApplicationMessageInstanceId()
                );
                if (msg == null || !originalMessageId.trim().equals(msg.getMessageId())) {
                    continue;
                }
            }
            return record;
        }
        throw new BusinessValidationException(
            "INITIATION_RECOURSE_NOT_FOUND",
            "该账户下没有可清偿的在途追索记录"
        );
    }

    private List<CancellableCaseView> loadCancellableCases() {
        List<CancellableCaseView> result = new ArrayList<CancellableCaseView>();
        List<BusinessCaseRecord> cases = businessMapper.findCancellableBusinessCases(100);
        if (cases == null) {
            return result;
        }
        for (BusinessCaseRecord bc : cases) {
            if (bc == null || bc.getRootMessageInstanceId() == null) {
                continue;
            }
            MessageRecord app = messageMapper.findById(bc.getRootMessageInstanceId());
            if (app == null || blank(app.getBusinessPackageNo())) {
                continue;
            }
            BillRecord bill = businessMapper.findBillByPackageNo(app.getBusinessPackageNo());
            if (bill == null) {
                continue;
            }
            result.add(new CancellableCaseView(bc, app, bill));
        }
        return result;
    }

    private boolean matchesCancelInitiator(
        String channelCode,
        String participantCode,
        CancellableCaseView item
    ) {
        if (blank(channelCode) || !channelCode.equals(item.application.getSenderChannelCode())) {
            return false;
        }
        if (participantCode.equals(item.application.getSenderParticipantCode())) {
            return true;
        }
        return participantCode.equals(item.bill.getCurrentHolderParticipantIdentifier())
            || participantCode.equals(item.bill.getDrawerParticipantIdentifier());
    }

    private CancellableCaseView requireCancellableCase(
        BillRecord bill,
        BusinessInitiationAccount initiator,
        String originalMessageId
    ) {
        for (CancellableCaseView item : loadCancellableCases()) {
            if (!bill.getId().equals(item.bill.getId())) {
                continue;
            }
            if (!matchesCancelInitiator(
                initiator.getChannelCode(),
                initiator.getParticipantCode(),
                item
            )) {
                continue;
            }
            if (!blank(originalMessageId)
                && !originalMessageId.trim().equals(item.application.getMessageId())) {
                continue;
            }
            return item;
        }
        throw new BusinessValidationException(
            "INITIATION_CANCEL_CASE_NOT_FOUND",
            "未找到该票据对应的可撤销在途业务案例"
        );
    }

    private SettlementAccountProjection resolveSettlementAccount(
        BusinessInitiationAccount initiator
    ) {
        if (initiator.isEnterprise()) {
            EnterpriseCustomerRecord enterprise = subjectMapper.findEnterpriseByIdentifier(
                initiator.getChannelCode(),
                initiator.getParticipantCode()
            );
            if (enterprise == null) {
                for (EnterpriseTicketAccountRecord ticket : subjectMapper.findTicketAccounts()) {
                    if (initiator.getChannelCode().equals(ticket.getBusinessChannelCode())
                        && initiator.getParticipantCode().equals(ticket.getAccountNo())) {
                        for (EnterpriseCustomerRecord customer : subjectMapper.findEnterprises()) {
                            if (customer.getId().equals(ticket.getEnterpriseId())) {
                                enterprise = customer;
                                break;
                            }
                        }
                        break;
                    }
                }
            }
            if (enterprise != null) {
                for (EnterpriseSettlementAccountRecord acct : subjectMapper.findSettlementAccounts()) {
                    if (enterprise.getId().equals(acct.getEnterpriseId())
                        && active(acct.getAccountStatus())) {
                        String branchId = blank(acct.getOpenBankId())
                            ? resolveChannelDirectParticipant(initiator.getChannelCode())
                            : acct.getOpenBankId();
                        if (!branchId.matches("[0-9]{9}")) {
                            branchId = resolveChannelDirectParticipant(initiator.getChannelCode());
                        }
                        return new SettlementAccountProjection(
                            blank(acct.getAccountName()) ? enterprise.getCustomerName() : acct.getAccountName(),
                            acct.getAccountNo(),
                            branchId
                        );
                    }
                }
            }
        }
        BranchParticipantRecord branch = subjectMapper.findBranch(
            initiator.getChannelCode(),
            initiator.getParticipantCode()
        );
        String directCode = branch != null && !blank(branch.getParticipantCode())
            ? branch.getParticipantCode()
            : resolveChannelDirectParticipant(initiator.getChannelCode());
        String name = branch != null && !blank(branch.getFullNameZh())
            ? branch.getFullNameZh()
            : initiator.getDisplayName();
        return new SettlementAccountProjection(name, directCode, directCode);
    }

    private String resolveChannelDirectParticipant(String channelCode) {
        for (BranchParticipantRecord branch : subjectMapper.findBranches()) {
            if (channelCode.equals(branch.getBusinessChannelCode())
                && !blank(branch.getParticipantCode())) {
                return branch.getParticipantCode();
            }
        }
        return "000000000";
    }

    private static final class CancellableCaseView {
        private final BusinessCaseRecord businessCase;
        private final MessageRecord application;
        private final BillRecord bill;

        private CancellableCaseView(
            BusinessCaseRecord businessCase,
            MessageRecord application,
            BillRecord bill
        ) {
            this.businessCase = businessCase;
            this.application = application;
            this.bill = bill;
        }
    }

    private static final class SettlementAccountProjection {
        private final String accountName;
        private final String accountNo;
        private final String branchId;

        private SettlementAccountProjection(
            String accountName,
            String accountNo,
            String branchId
        ) {
            this.accountName = accountName;
            this.accountNo = accountNo;
            this.branchId = branchId;
        }
    }

    /**
     * 构造固定业务定义。
     *
     * @return 返回业务定义。
     */
    private BusinessInitiationDefinition definition(
        String code,
        String messageCode,
        String name,
        String description,
        boolean requiresBill,
        String receiverMode,
        boolean requiresPayee,
        boolean requiresAmount,
        boolean requiresDiscountRate
    ) {
        return new BusinessInitiationDefinition(
            code,
            messageCode,
            name,
            description,
            requiresBill,
            receiverMode,
            requiresPayee,
            requiresAmount,
            requiresDiscountRate,
            null
        );
    }

    /**
     * 按业务代码查找定义。
     *
     * @param code 业务代码。
     *
     * @return 返回业务定义。
     */
    private BusinessInitiationDefinition requireDefinition(String code) {
        for (BusinessInitiationDefinition definition : catalogDefinitions()) {
            if (definition.getCode().equals(code)) {
                return definition;
            }
        }
        throw new BusinessValidationException("INITIATION_BUSINESS_UNSUPPORTED", "不支持的业务类型");
    }

    /**
     * 解析本次业务金额；为空时默认整包/全部可释放金额。
     *
     * @param request 发起请求。
     * @param maximum 可发起上限。
     * @param standardAmount 票据标准金额。
     *
     * @return 返回校验后的业务金额。
     */
    private BigDecimal resolveSplitAmount(
        BusinessInitiationRequest request,
        BigDecimal maximum,
        BigDecimal standardAmount
    ) {
        BigDecimal upper = maximum == null ? BigDecimal.ZERO : maximum;
        BigDecimal standard = standardAmount == null || standardAmount.signum() <= 0
            ? new BigDecimal("0.01")
            : standardAmount;
        BigDecimal amount = request.getAmount() == null ? upper : request.getAmount();
        if (amount.signum() <= 0 || amount.compareTo(upper) > 0) {
            throw new BusinessValidationException(
                "INITIATION_AMOUNT_INVALID",
                "交易金额必须大于 0 且不超过可发起金额 " + upper.toPlainString()
            );
        }
        if (amount.compareTo(standard) < 0 || amount.remainder(standard).signum() != 0) {
            throw new BusinessValidationException(
                "INITIATION_AMOUNT_STANDARD_INVALID",
                "交易金额必须是标准金额 " + standard.toPlainString() + " 的整数倍"
            );
        }
        return amount;
    }

    /**
     * 按交易金额计算本次发起的子票区间。
     *
     * @param availableSubrange 可发起区间。
     * @param amount 交易金额。
     * @param standardAmount 标准金额。
     *
     * @return 返回本次子票区间。
     */
    private String splitSubrange(
        String availableSubrange,
        BigDecimal amount,
        BigDecimal standardAmount
    ) {
        if (blank(availableSubrange) || "0".equals(availableSubrange.trim())) {
            return "0";
        }
        String[] values = availableSubrange.split(",");
        if (values.length != 2) {
            throw new BusinessValidationException("INITIATION_SUBRANGE_INVALID", "可发起子票区间格式错误");
        }
        long start;
        long end;
        try {
            start = Long.parseLong(values[0].trim());
            end = Long.parseLong(values[1].trim());
        } catch (NumberFormatException exception) {
            throw new BusinessValidationException("INITIATION_SUBRANGE_INVALID", "可发起子票区间必须为数字");
        }
        BigDecimal standard = standardAmount == null || standardAmount.signum() <= 0
            ? new BigDecimal("0.01")
            : standardAmount;
        long units = amount.divide(standard, 0, RoundingMode.DOWN).longValue();
        long targetEnd = start + units - 1;
        if (units <= 0 || targetEnd > end) {
            throw new BusinessValidationException("INITIATION_SUBRANGE_INVALID", "交易金额超过可发起区间");
        }
        return String.format("%012d,%012d", start, targetEnd);
    }

    /**
     * 返回票据当前持有区间。
     *
     * @param bill 票据主档。
     *
     * @return 返回完整子票区间。
     */
    private String fullSubrange(BillRecord bill) {
        return bill.getRangeStartNo() == null || bill.getRangeEndNo() == null
            ? "0"
            : String.format("%012d,%012d", bill.getRangeStartNo(), bill.getRangeEndNo());
    }

    /**
     * 返回质押记录对应的可释放区间。
     *
     * @param pledge 质押记录。
     * @param bill 票据主档。
     *
     * @return 返回质押区间；为空时回退票据区间。
     */
    private String pledgeSubrange(PledgeRecord pledge, BillRecord bill) {
        if (bill.getRangeStartNo() == null || bill.getRangeEndNo() == null) {
            return blank(pledge.getSubrange()) ? "0" : pledge.getSubrange();
        }
        long start = bill.getRangeStartNo();
        long end = bill.getRangeEndNo();
        if (!blank(pledge.getSubrange()) && !"0".equals(pledge.getSubrange().trim())) {
            String[] values = pledge.getSubrange().split(",");
            if (values.length == 2) {
                try {
                    end = Math.min(end, Long.parseLong(values[1].trim()));
                } catch (NumberFormatException exception) {
                    throw new BusinessValidationException(
                        "INITIATION_SUBRANGE_INVALID",
                        "质押子票区间必须为数字"
                    );
                }
            }
        }
        return String.format("%012d,%012d", start, end);
    }

    /**
     * 解析必填日期。
     *
     * @param value 日期文本。
     * @param label 中文标签。
     *
     * @return 返回日期。
     */
    private LocalDate parseDate(String value, String label) {
        try {
            return LocalDate.parse(value == null ? "" : value.trim());
        } catch (DateTimeParseException exception) {
            throw new BusinessValidationException(
                "INITIATION_DATE_INVALID",
                label + "必须为 yyyy-MM-dd"
            );
        }
    }

    /**
     * 判断机构参与者状态是否有效。
     *
     * @param status 状态。
     *
     * @return 有效返回 true。
     */
    private boolean active(String status) {
        return "ACTIVE".equals(status) || "ST01".equals(status);
    }

    /**
     * 判断字符串是否为空。
     *
     * @param value 字符串。
     *
     * @return 空返回 true。
     */
    private boolean blank(String value) {
        return value == null || value.trim().isEmpty();
    }

    /**
     * 生成机构参与者显示名。
     *
     * @param branch 机构参与者。
     *
     * @return 返回显示名。
     */
    private String displayName(BranchParticipantRecord branch) {
        String name = blank(branch.getFullNameZh())
            ? branch.getShortNameZh()
            : branch.getFullNameZh();
        if (blank(name)) {
            name = branch.getBusinessChannelCode() + "·" + branch.getParticipantCode();
        }
        return name + " / " + branch.getBusinessChannelCode() + "·" + branch.getParticipantCode();
    }

    /**
     * 从账户映射取账户，不存在时返回带代码的展示对象。
     *
     * @param channelCode 渠道。
     * @param participantCode 机构参与者。
     * @param accounts 账户映射。
     *
     * @return 返回账户对象。
     */
    private BusinessInitiationAccount account(
        String channelCode,
        String participantCode,
        Map<String, BusinessInitiationAccount> accounts
    ) {
        BusinessInitiationAccount account = accounts.get(channelCode + "|" + participantCode);
        if (account != null) {
            return account;
        }
        if (blank(channelCode) || blank(participantCode)) {
            return null;
        }
        return new BusinessInitiationAccount(
            channelCode,
            participantCode,
            channelCode + "·" + participantCode,
            properties.isInternalSimulatedTarget(channelCode),
            false,
            null
        );
    }
}
