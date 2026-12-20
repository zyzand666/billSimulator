package com.finance.billsim.service;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.RediscountApplyRecord;
import com.finance.billsim.domain.RediscountRelationRecord;
import com.finance.billsim.domain.TradeAnonymousQuoteRecord;
import com.finance.billsim.domain.TradeClickQuoteRecord;
import com.finance.billsim.domain.TradeInquiryRecord;
import com.finance.billsim.domain.TradeQuoteRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.RediscountMapper;
import com.finance.billsim.persistence.mapper.TradeFamilyMapper;
import com.finance.billsim.persistence.mapper.TradeMapper;
import com.finance.billsim.web.BusinessInitiationRequest;
import com.finance.billsim.web.TradeAdminController;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * 面向 AI / MCP 的业务发起与票据交易智能防呆编排服务。
 *
 * <p><b>职责契约：</b>不绕过任何 CPES 协议与状态机校验，专门解决大模型在调用
 * {@code cpes_initiate_business} 与 {@code cpes_trade_and_rediscount_action} 时常见的四类痛点：
 * <ol>
 *   <li>账号角色混淆（如把 9 位直连行号 {@code currentHolderParticipantCode} 误填为企业持票账号，
 *       或贴现贴入人误选企业账号而非银行/财务公司 9 位机构代码）；</li>
 *   <li>候选查询需多轮串联才能凑齐可办票据、发起账号与合法对手方；</li>
 *   <li>写工具校验失败时缺少可直接照抄修正的自愈线索（{@code recoveryHint}）；</li>
 *   <li>转贴现/回购/再贴现 18 项动作缺少显式 {@code payloadFields} 模板与默认值推导。</li>
 * </ol>
 */
@Service
public class AiToolErgonomicsService {
    private static final int DEFAULT_CANDIDATE_LIMIT = 15;
    private static final int MAX_CANDIDATE_LIMIT = 50;
    private static final int MAX_RECEIVER_PREVIEW = 20;
    private static final int MAX_HINT_ITEMS = 6;

    private static final Set<String> HOLDER_DRIVEN_CODES = new HashSet<String>(Arrays.asList(
        "ACCEPTANCE",
        "COLLECTION",
        "ENDORSEMENT",
        "DISCOUNT",
        "PLEDGE",
        "TRANSFERABILITY_REVOKE",
        "BILL_WITHDRAW",
        "PROMPT_PAYMENT",
        "RECOURSE_NOTICE"
    ));

    private static final Set<String> ACCEPTOR_DRIVEN_CODES = new HashSet<String>(Arrays.asList(
        "ACTIVE_PAYMENT",
        "BILL_FREEZE"
    ));

    private static final Set<String> SELECT_RECEIVER_CODES = new HashSet<String>(Arrays.asList(
        "ENDORSEMENT",
        "DISCOUNT",
        "PLEDGE",
        "RECOURSE_NOTICE"
    ));

    private static final Set<String> FIXED_OR_EXCHANGE_CODES = new HashSet<String>(Arrays.asList(
        "ACCEPTANCE",
        "COLLECTION",
        "PLEDGE_RELEASE",
        "TRANSFERABILITY_REVOKE",
        "BILL_WITHDRAW",
        "PROMPT_PAYMENT",
        "ACTIVE_PAYMENT",
        "RECOURSE_SETTLEMENT",
        "GENERAL_CANCEL",
        "BILL_FREEZE"
    ));

    private final BusinessInitiationService businessInitiationService;
    private final BusinessMapper businessMapper;
    private final BusinessDateProvider businessDateProvider;
    private final TradeAdminController tradeAdminController;
    private final TradeMapper tradeMapper;
    private final TradeFamilyMapper tradeFamilyMapper;
    private final RediscountMapper rediscountMapper;
    private final AiExtendedErgonomicsService extendedErgonomicsService;

    /**
     * 构造 AI / MCP 智能防呆与自愈引导服务。
     */
    @Autowired
    public AiToolErgonomicsService(
        BusinessInitiationService businessInitiationService,
        BusinessMapper businessMapper,
        BusinessDateProvider businessDateProvider,
        TradeAdminController tradeAdminController,
        TradeMapper tradeMapper,
        TradeFamilyMapper tradeFamilyMapper,
        RediscountMapper rediscountMapper,
        AiExtendedErgonomicsService extendedErgonomicsService
    ) {
        this.businessInitiationService = businessInitiationService;
        this.businessMapper = businessMapper;
        this.businessDateProvider = businessDateProvider;
        this.tradeAdminController = tradeAdminController;
        this.tradeMapper = tradeMapper;
        this.tradeFamilyMapper = tradeFamilyMapper;
        this.rediscountMapper = rediscountMapper;
        this.extendedErgonomicsService = extendedErgonomicsService;
    }

    // ==================== 一、单步业务发起候选一步筹备 ====================

    /**
     * 升级版单步业务候选查询：传 {@code businessCode} 时一步返回角色规则、可办票据（每条自带准确发起账号）、
     * 合法对手方候选以及可直接传给 {@code cpes_initiate_business} 的 {@code readyToCallArguments}。
     */
    public Map<String, Object> queryBusinessInitiationCandidates(Map<String, Object> args) {
        String businessCode = trimToEmpty(strArg(args, "businessCode")).toUpperCase(Locale.ROOT);
        String channelCode = trimToEmpty(strArg(args, "channelCode"));
        String participantCode = trimToEmpty(strArg(args, "participantCode"));
        Long billId = longArg(args, "billId");
        String packageNo = trimToEmpty(strArg(args, "packageNo"));
        int limit = clamp(intArg(args, "limit", DEFAULT_CANDIDATE_LIMIT), 1, MAX_CANDIDATE_LIMIT);
        boolean includeCatalog = boolArg(args, "includeCatalog", businessCode.isEmpty());

        Map<String, Object> out = new LinkedHashMap<String, Object>();
        if (includeCatalog || businessCode.isEmpty()) {
            out.put("catalog", businessInitiationService.catalog());
        }
        if (businessCode.isEmpty()) {
            out.put("usageTip", "请传入 businessCode（如 DISCOUNT/ENDORSEMENT/PLEDGE/PROMPT_PAYMENT/ISSUE 等）一步获取可办票据、准确发起账号、合法对手方及可直接执行的 readyToCallArguments。");
            return out;
        }

        out.put("businessCode", businessCode);
        out.put("roleGuide", buildBusinessRoleGuide(businessCode));

        List<BusinessInitiationAccount> eligibleAccounts = businessInitiationService.accounts(businessCode);
        out.put("accountCount", eligibleAccounts.size());
        out.put("accounts", formatAccountViews(eligibleAccounts, limit));

        boolean isIssueLike = "ISSUE".equals(businessCode) || "THREE_IN_ONE".equals(businessCode);
        if (isIssueLike) {
            return populateIssueCandidates(out, businessCode, eligibleAccounts, limit);
        }

        // 若传了 packageNo 但未传 billId，先尝试定位包下票据
        BillRecord targetBill = resolveBillRecord(billId, packageNo, businessCode);
        if (targetBill != null && billId == null) {
            billId = targetBill.getId();
        }

        // 一步汇总可办票据（即使未传 channelCode/participantCode 也自动聚合各持票账户下的可办票据）
        List<Map<String, Object>> aggregatedBills = aggregateEligibleBills(
            businessCode,
            channelCode,
            participantCode,
            billId,
            packageNo,
            eligibleAccounts,
            limit
        );
        out.put("billCount", aggregatedBills.size());
        out.put("bills", aggregatedBills);

        // 确定用于筛选接收方候选的参考票据与发起方
        Long refBillId = billId;
        String refChannel = channelCode;
        String refParticipant = participantCode;
        Map<String, Object> firstBillRow = aggregatedBills.isEmpty() ? null : aggregatedBills.get(0);
        if (firstBillRow != null) {
            if (refBillId == null && firstBillRow.get("billId") instanceof Number) {
                refBillId = ((Number) firstBillRow.get("billId")).longValue();
            }
            if (refChannel.isEmpty()) {
                refChannel = trimToEmpty(strVal(firstBillRow.get("initiatorChannelCode")));
            }
            if (refParticipant.isEmpty()) {
                refParticipant = trimToEmpty(strVal(firstBillRow.get("initiatorParticipantCode")));
            }
        }

        BusinessInitiationReceiver receiverInfo = businessInitiationService.receivers(
            businessCode,
            refBillId,
            refChannel.isEmpty() ? null : refChannel,
            refParticipant.isEmpty() ? null : refParticipant
        );
        List<BusinessInitiationAccount> sortedReceivers = sortReceiversPreferInternal(receiverInfo.getOptions());
        Map<String, Object> receiverSummary = new LinkedHashMap<String, Object>();
        receiverSummary.put("mode", receiverInfo.getMode());
        receiverSummary.put("total", sortedReceivers.size());
        receiverSummary.put("options", formatAccountViews(sortedReceivers, MAX_RECEIVER_PREVIEW));
        out.put("receivers", receiverSummary);

        // 生成可直接照抄调用 cpes_initiate_business 的 readyToCallArguments
        if (firstBillRow != null) {
            Map<String, Object> ready = buildReadyInitiationArguments(
                businessCode,
                firstBillRow,
                receiverInfo.getMode(),
                sortedReceivers
            );
            out.put("readyToCallArguments", ready);
        } else {
            out.put("readyToCallArguments", null);
            out.put("emptyHint", "当前没有满足 " + businessCode + " 条件的存量票据，可先调用 cpes_create_scenario_bill 造一张处于「已收票/可流通」状态的票据后再试。");
        }
        return out;
    }

    private Map<String, Object> populateIssueCandidates(
        Map<String, Object> out,
        String businessCode,
        List<BusinessInitiationAccount> allAccounts,
        int limit
    ) {
        List<BusinessInitiationAccount> enterpriseAccounts = new ArrayList<BusinessInitiationAccount>();
        List<BusinessInitiationAccount> branchAccounts = new ArrayList<BusinessInitiationAccount>();
        for (BusinessInitiationAccount acc : allAccounts) {
            if (acc.isEnterprise()) {
                enterpriseAccounts.add(acc);
            } else {
                branchAccounts.add(acc);
            }
        }
        enterpriseAccounts = sortReceiversPreferInternal(enterpriseAccounts);
        branchAccounts = sortReceiversPreferInternal(branchAccounts);

        out.put("drawerCandidates", formatAccountViews(enterpriseAccounts, limit));
        out.put("acceptorCandidates", formatAccountViews(branchAccounts, limit));
        out.put("payeeCandidates", formatAccountViews(enterpriseAccounts, limit));

        if (!enterpriseAccounts.isEmpty() && !branchAccounts.isEmpty()) {
            BusinessInitiationAccount drawer = enterpriseAccounts.get(0);
            BusinessInitiationAccount acceptor = branchAccounts.get(0);
            BusinessInitiationAccount payee = pickDistinctEnterprisePayee(enterpriseAccounts, drawer);
            if (payee != null) {
                Map<String, Object> ready = new LinkedHashMap<String, Object>();
                ready.put("businessCode", businessCode);
                ready.put("initiatorChannelCode", drawer.getChannelCode());
                ready.put("initiatorParticipantCode", drawer.getParticipantCode());
                ready.put("receiverChannelCode", acceptor.getChannelCode());
                ready.put("receiverParticipantCode", acceptor.getParticipantCode());
                ready.put("payeeChannelCode", payee.getChannelCode());
                ready.put("payeeParticipantCode", payee.getParticipantCode());
                ready.put("amount", new BigDecimal("100000"));
                ready.put("dueDate", businessDateProvider.currentDate().plusMonths(3).toString());
                ready.put("splitFlag", "1");
                ready.put("transferabilityMark", "EM00");
                out.put("readyToCallArguments", ready);
            }
        }
        return out;
    }

    // ==================== 二、单步业务发起智能推导与容错执行 ====================

    /**
     * 智能解析入参并通过标准 {@link BusinessInitiationService} 执行单步业务发起。
     *
     * <p>能力增强：
     * <ul>
     *   <li>支持 {@code packageNo} 替代 {@code billId}；</li>
     *   <li>非出票业务自动按 {@code billId} 反推唯一合法发起方（持票企业票据账号 / 质权人 / 承兑人 / 被追索人 / 原发起人）；</li>
     *   <li>自动修正把 9 位直连行号误填为企业票据账号的常见错误；</li>
     *   <li>仅传参与者/票据账号未传渠道号时自动补全唯一匹配渠道号；</li>
     *   <li>支持 {@code receiverKeyword} 模糊匹配与 {@code autoSelectReceiver=true} 自动挑选合法对手方；</li>
     *   <li>支持 {@code dryRun=true} 仅校验与回显解析结果，不落库发报。</li>
     * </ul>
     */
    public Map<String, Object> resolveAndExecuteBusinessInitiation(Map<String, Object> args) {
        String businessCode = requireText(strArg(args, "businessCode"), "业务代码(businessCode)").toUpperCase(Locale.ROOT);
        Long billId = longArg(args, "billId");
        String packageNo = trimToEmpty(strArg(args, "packageNo"));
        String initiatorChannel = trimToEmpty(strArg(args, "initiatorChannelCode"));
        String initiatorCode = trimToEmpty(strArg(args, "initiatorParticipantCode"));
        String receiverChannel = trimToEmpty(strArg(args, "receiverChannelCode"));
        String receiverCode = trimToEmpty(strArg(args, "receiverParticipantCode"));
        String receiverKeyword = trimToEmpty(strArg(args, "receiverKeyword"));
        boolean autoSelectReceiver = boolArg(args, "autoSelectReceiver", false);
        String payeeChannel = trimToEmpty(strArg(args, "payeeChannelCode"));
        String payeeCode = trimToEmpty(strArg(args, "payeeParticipantCode"));
        String originalMessageId = trimToEmpty(strArg(args, "originalMessageId"));
        boolean dryRun = boolArg(args, "dryRun", false);

        List<String> autoResolvedNotes = new ArrayList<String>();
        boolean isIssueLike = "ISSUE".equals(businessCode) || "THREE_IN_ONE".equals(businessCode);

        BillRecord bill = null;
        if (!isIssueLike) {
            if (billId == null && !packageNo.isEmpty()) {
                bill = resolveBillRecord(null, packageNo, businessCode);
                if (bill != null) {
                    billId = bill.getId();
                    autoResolvedNotes.add("根据 packageNo=" + packageNo + " 自动定位票据 billId=" + billId);
                }
            } else if (billId != null) {
                bill = businessMapper.findBillById(billId);
            }

            if (bill != null) {
                DerivedInitiator derived = deriveInitiatorForBill(businessCode, bill, originalMessageId);
                if (derived != null) {
                    boolean missingInitiator = initiatorChannel.isEmpty() || initiatorCode.isEmpty();
                    boolean mistookBranchForHolder = !missingInitiator
                        && HOLDER_DRIVEN_CODES.contains(businessCode)
                        && isNineDigitBranchMistakenForEnterprise(bill, initiatorChannel, initiatorCode, derived);
                    if (missingInitiator) {
                        initiatorChannel = derived.channelCode;
                        initiatorCode = derived.participantCode;
                        autoResolvedNotes.add(
                            "未传发起账号，已按票据 #" + bill.getId() + " 自动推导发起方："
                                + derived.channelCode + " / " + derived.participantCode + "（" + derived.reason + "）"
                        );
                    } else if (mistookBranchForHolder) {
                        String wrongCode = initiatorCode;
                        initiatorChannel = derived.channelCode;
                        initiatorCode = derived.participantCode;
                        autoResolvedNotes.add(
                            "检测到传入的 initiatorParticipantCode=" + wrongCode
                                + " 为 9 位直连行号而非当前持票企业票据账号，已自动修正为票据账号 " + derived.participantCode
                        );
                    }
                    if (originalMessageId.isEmpty() && !trimToEmpty(derived.originalMessageId).isEmpty()) {
                        originalMessageId = derived.originalMessageId;
                        autoResolvedNotes.add("已自动关联原业务报文 originalMessageId=" + originalMessageId);
                    }
                }
            }
        }

        // 若仅传了 initiatorParticipantCode 未传 initiatorChannelCode，按全量账户唯一反查
        if (initiatorChannel.isEmpty() && !initiatorCode.isEmpty()) {
            BusinessInitiationAccount matched = findUniqueAccountByCode(businessInitiationService.accounts(), initiatorCode);
            if (matched != null) {
                initiatorChannel = matched.getChannelCode();
                autoResolvedNotes.add("已按参与者/账号 " + initiatorCode + " 自动补全 initiatorChannelCode=" + initiatorChannel);
            }
        }

        // 若出票场景仅传 payeeParticipantCode 未传 payeeChannelCode，按企业账户唯一反查
        if (isIssueLike && payeeChannel.isEmpty() && !payeeCode.isEmpty()) {
            BusinessInitiationAccount matched = findUniqueAccountByCode(businessInitiationService.accounts(), payeeCode);
            if (matched != null) {
                payeeChannel = matched.getChannelCode();
                autoResolvedNotes.add("已按收款账号 " + payeeCode + " 自动补全 payeeChannelCode=" + payeeChannel);
            }
        }

        // 处理可选接收方：仅传代码补渠道、按关键词模糊匹配、或 autoSelectReceiver=true 自动择优
        if (SELECT_RECEIVER_CODES.contains(businessCode) || isIssueLike) {
            BusinessInitiationReceiver receiverCandidates = businessInitiationService.receivers(
                businessCode,
                billId,
                initiatorChannel.isEmpty() ? null : initiatorChannel,
                initiatorCode.isEmpty() ? null : initiatorCode
            );
            List<BusinessInitiationAccount> validReceivers = filterIssueAcceptorsIfNeeded(
                businessCode,
                sortReceiversPreferInternal(receiverCandidates.getOptions())
            );
            if (receiverChannel.isEmpty() && !receiverCode.isEmpty()) {
                BusinessInitiationAccount matched = findUniqueAccountByCode(validReceivers, receiverCode);
                if (matched == null) {
                    matched = findUniqueAccountByCode(businessInitiationService.accounts(), receiverCode);
                }
                if (matched != null) {
                    receiverChannel = matched.getChannelCode();
                    autoResolvedNotes.add("已按接收方代码 " + receiverCode + " 自动补全 receiverChannelCode=" + receiverChannel);
                }
            } else if (receiverChannel.isEmpty() && receiverCode.isEmpty() && !receiverKeyword.isEmpty()) {
                BusinessInitiationAccount matched = matchAccountByKeyword(validReceivers, receiverKeyword);
                if (matched != null) {
                    receiverChannel = matched.getChannelCode();
                    receiverCode = matched.getParticipantCode();
                    autoResolvedNotes.add(
                        "已按关键字「" + receiverKeyword + "」匹配合法接收方："
                            + matched.getDisplayName()
                    );
                } else {
                    throw new BusinessValidationException(
                        "INITIATION_RECEIVER_KEYWORD_NO_MATCH",
                        "未在 " + businessCode + " 的合法接收方候选中找到匹配「" + receiverKeyword + "」的账户"
                    );
                }
            } else if (receiverChannel.isEmpty() && receiverCode.isEmpty() && autoSelectReceiver) {
                if (!validReceivers.isEmpty()) {
                    BusinessInitiationAccount picked = validReceivers.get(0);
                    receiverChannel = picked.getChannelCode();
                    receiverCode = picked.getParticipantCode();
                    autoResolvedNotes.add(
                        "已启用 autoSelectReceiver，自动挑选合法接收方："
                            + picked.getDisplayName()
                    );
                } else {
                    throw new BusinessValidationException(
                        "INITIATION_NO_ELIGIBLE_RECEIVER",
                        "当前没有满足 " + businessCode + " 资格要求的合法接收方候选"
                    );
                }
            }
        }

        if (initiatorChannel.isEmpty() || initiatorCode.isEmpty()) {
            throw new BusinessValidationException(
                "INITIATION_ACCOUNT_REQUIRED",
                "缺少发起账户（initiatorChannelCode / initiatorParticipantCode）；请先传入有效 billId 或调用 cpes_query_business_initiation_candidates 获取准确发起账号"
            );
        }

        BusinessInitiationRequest req = new BusinessInitiationRequest();
        req.setBusinessCode(businessCode);
        req.setInitiatorChannelCode(initiatorChannel);
        req.setInitiatorParticipantCode(initiatorCode);
        req.setBillId(billId);
        req.setReceiverChannelCode(trimToNull(receiverChannel));
        req.setReceiverParticipantCode(trimToNull(receiverCode));
        req.setPayeeChannelCode(trimToNull(payeeChannel));
        req.setPayeeParticipantCode(trimToNull(payeeCode));
        req.setBusinessDate(trimToNull(strArg(args, "businessDate")));
        req.setAmount(decimalArg(args, "amount"));
        req.setDueDate(trimToNull(strArg(args, "dueDate")));
        req.setSplitFlag(trimToNull(strArg(args, "splitFlag")));
        req.setTransferabilityMark(trimToNull(strArg(args, "transferabilityMark")));
        req.setDiscountRate(decimalArg(args, "discountRate"));
        req.setSettlementMode(trimToNull(strArg(args, "settlementMode")));
        req.setBusinessCategory(trimToNull(strArg(args, "businessCategory")));
        req.setOriginalMessageId(trimToNull(originalMessageId));
        req.setFreezeAction(trimToNull(strArg(args, "freezeAction")));
        req.setNote(trimToNull(strArg(args, "note")));

        Map<String, Object> resolvedSummary = buildResolvedInitiationSummary(req);
        if (dryRun) {
            Map<String, Object> preview = new LinkedHashMap<String, Object>();
            preview.put("dryRun", true);
            preview.put("businessCode", businessCode);
            preview.put("roleGuide", buildBusinessRoleGuide(businessCode));
            preview.put("resolvedRequest", resolvedSummary);
            preview.put("autoResolvedNotes", autoResolvedNotes);
            return preview;
        }

        if ("THREE_IN_ONE".equals(businessCode)) {
            ThreeInOneResult result = businessInitiationService.initiateThreeInOne(req);
            Map<String, Object> out = new LinkedHashMap<String, Object>();
            out.put("status", result.getStatus());
            out.put("packageNo", result.getPackageNo());
            out.put("message", result.getMessage());
            out.put("stages", result.getStages());
            out.put("resolvedRequest", resolvedSummary);
            if (!autoResolvedNotes.isEmpty()) {
                out.put("autoResolvedNotes", autoResolvedNotes);
            }
            return out;
        }

        InboundResult result = businessInitiationService.initiate(req);
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("messageInstanceId", result.getMessageInstanceId());
        out.put("traceId", result.getTraceId());
        out.put("messageCode", result.getMessageCode());
        out.put("status", result.getStatus());
        out.put("resultMessage", result.getResultMessage());
        out.put("resolvedRequest", resolvedSummary);
        if (!autoResolvedNotes.isEmpty()) {
            out.put("autoResolvedNotes", autoResolvedNotes);
        }
        return out;
    }

    // ==================== 三、单票透视动作提示增强 ====================

    /**
     * 为 {@code cpes_inspect_bill} 生成结构化后续可执行动作清单（含准确发起账号、对手方规则与可直接调用入参）。
     */
    public List<Map<String, Object>> buildBillActionHints(BillRecord target) {
        List<Map<String, Object>> hints = new ArrayList<Map<String, Object>>();
        if (target == null || target.getId() == null) {
            return hints;
        }
        List<String> candidateCodes = candidateBusinessCodesForBill(target);
        for (String code : candidateCodes) {
            DerivedInitiator derived = deriveInitiatorForBill(code, target, "");
            if (derived == null) {
                continue;
            }
            // 校验在真实 BusinessInitiationService 下确实可办
            List<BusinessInitiationBill> eligibleBills = businessInitiationService.bills(
                code,
                derived.channelCode,
                derived.participantCode
            );
            BusinessInitiationBill matchedBill = null;
            for (BusinessInitiationBill item : eligibleBills) {
                if (target.getId().equals(item.getId())) {
                    matchedBill = item;
                    break;
                }
            }
            if (matchedBill == null) {
                continue;
            }
            BusinessInitiationReceiver receiverInfo = businessInitiationService.receivers(
                code,
                target.getId(),
                derived.channelCode,
                derived.participantCode
            );
            List<BusinessInitiationAccount> sortedReceivers = sortReceiversPreferInternal(receiverInfo.getOptions());

            Map<String, Object> billRow = formatInitiationBillRow(
                matchedBill,
                derived.channelCode,
                derived.participantCode,
                derived.enterprise,
                derived.displayName
            );
            Map<String, Object> hint = new LinkedHashMap<String, Object>();
            hint.put("businessCode", code);
            hint.put("roleGuide", buildBusinessRoleGuide(code));
            hint.put("initiatorChannelCode", derived.channelCode);
            hint.put("initiatorParticipantCode", derived.participantCode);
            hint.put("initiatorAccountType", derived.enterprise ? "ENTERPRISE_TICKET_ACCOUNT" : "FINANCIAL_INSTITUTION_BRANCH");
            hint.put("receiverMode", receiverInfo.getMode());
            if ("SELECT".equals(receiverInfo.getMode())) {
                hint.put("sampleReceivers", formatAccountViews(sortedReceivers, 3));
            } else if ("FIXED".equals(receiverInfo.getMode()) && !sortedReceivers.isEmpty()) {
                hint.put("fixedReceiver", formatAccountView(sortedReceivers.get(0)));
            }
            hint.put("readyToCallArguments", buildReadyInitiationArguments(code, billRow, receiverInfo.getMode(), sortedReceivers));
            hints.add(hint);
        }
        return hints;
    }

    // ==================== 四、转贴现 / 回购 / 再贴现筹备与防呆执行 ====================

    /**
     * 升级版交易/再贴现候选查询：除可交易电票清单外，同步返回活跃 9 位机构与交易员、
     * 以及目标 {@code action} 的 {@code payloadFields} 说明和可直接照抄调用的 {@code readyToCallArguments}。
     */
    public Map<String, Object> queryTradeEligibleBillsWithGuidance(Map<String, Object> args) {
        int limit = clamp(intArg(args, "limit", 30), 1, 100);
        String action = trimToEmpty(strArg(args, "action")).toUpperCase(Locale.ROOT);
        String businessType = trimToEmpty(strArg(args, "businessType")).toUpperCase(Locale.ROOT);
        Long billId = longArg(args, "billId");
        String packageNo = trimToEmpty(strArg(args, "packageNo"));

        List<Map<String, Object>> allBills = tradeAdminController.eligibleBills();
        List<Map<String, Object>> safeBills = allBills == null ? Collections.<Map<String, Object>>emptyList() : allBills;
        List<Map<String, Object>> participants = tradeAdminController.activeParticipants();
        List<Map<String, Object>> safeParticipants = participants == null
            ? Collections.<Map<String, Object>>emptyList()
            : participants;

        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("total", safeBills.size());
        out.put("items", safeBills.size() <= limit ? safeBills : safeBills.subList(0, limit));
        out.put(
            "activeParticipants",
            safeParticipants.size() <= 15 ? safeParticipants : safeParticipants.subList(0, 15)
        );
        String effectiveAction = action.isEmpty() ? "DIALOGUE_INITIATE" : action;
        out.put(
            "actionGuide",
            buildTradeActionGuide(effectiveAction, businessType, billId, packageNo, safeBills, safeParticipants)
        );
        if (action.isEmpty()) {
            out.put(
                "tip",
                "可传入 action（如 DIALOGUE_INITIATE/INQUIRY_INITIATE/CLICK_INITIATE/ANONYMOUS_INITIATE/REDISCOUNT_APPLY/DIALOGUE_RESPOND/REDISCOUNT_APPROVE 等）查看该动作精确 payloadFields、在途单号与 readyToCallArguments。"
            );
        }
        return out;
    }

    /**
     * 升级版 {@code cpes_trade_and_rediscount_action} 执行入口：
     * 自动从 {@code payload} 补救遗漏的顶层 {@code targetId}、补全不冲突的对手机构或人行受理机构，
     * 并支持 {@code dryRun=true} 预演。
     */
    @SuppressWarnings("unchecked")
    public Object resolveAndExecuteTradeAction(Map<String, Object> args) {
        String action = requireText(strArg(args, "action"), "交易动作类型(action)").toUpperCase(Locale.ROOT);
        String targetId = trimToEmpty(strArg(args, "targetId"));
        Map<String, Object> rawPayload = args.get("payload") instanceof Map
            ? (Map<String, Object>) args.get("payload")
            : Collections.<String, Object>emptyMap();
        Map<String, Object> payload = new LinkedHashMap<String, Object>(rawPayload);
        boolean dryRun = boolArg(args, "dryRun", false);
        List<String> autoResolvedNotes = new ArrayList<String>();

        // 1. 若大模型把 quoteId/reqId/applyId 误塞在 payload 中，自动提取为 targetId
        if (targetId.isEmpty()) {
            String extracted = extractTargetIdFromPayload(action, payload);
            if (!extracted.isEmpty()) {
                targetId = extracted;
                autoResolvedNotes.add("已从 payload 中自动提取 targetId=" + targetId);
            }
        }

        // 2. 针对常见交易动作做安全默认值推导
        if ("DIALOGUE_INITIATE".equals(action)) {
            if (isBlank(strVal(payload.get("businessType")))) {
                payload.put("businessType", "BT01");
                autoResolvedNotes.add("未传 businessType，默认设为 BT01(转贴现)");
            }
            BillRecord bill = resolveTradeBillFromPayload(payload);
            if (bill != null && isBlank(strVal(payload.get("counterpartyBranch")))) {
                String holderBranch = trimToEmpty(bill.getCurrentHolderParticipantCode());
                String counterparty = pickDistinctActiveTraderBranch(holderBranch);
                if (!counterparty.isEmpty()) {
                    payload.put("counterpartyBranch", counterparty);
                    autoResolvedNotes.add("未传 counterpartyBranch，已自动选择具备活跃交易员的对手机构 " + counterparty);
                }
            }
        } else if ("REDISCOUNT_APPLY".equals(action)) {
            if (isBlank(strVal(payload.get("businessType")))) {
                payload.put("businessType", "RBT02");
                autoResolvedNotes.add("未传 businessType，默认设为 RBT02(质押式再贴现)");
            }
            if (isBlank(strVal(payload.get("actType")))) {
                payload.put("actType", "0");
            }
            if (isBlank(strVal(payload.get("cpBranch")))) {
                BillRecord bill = resolveTradeBillFromPayload(payload);
                String cpBranch = pickActiveRediscountCpBranch(
                    bill == null ? "" : trimToEmpty(bill.getCurrentHolderParticipantCode())
                );
                if (!cpBranch.isEmpty()) {
                    payload.put("cpBranch", cpBranch);
                    autoResolvedNotes.add("未传 cpBranch，已按生效再贴现受理关系自动补全人行机构 " + cpBranch);
                }
            }
        } else if ("CLICK_INITIATE".equals(action)) {
            if (isBlank(strVal(payload.get("tradeDirection")))) {
                payload.put("tradeDirection", "TDD02");
            }
        } else if ("ANONYMOUS_INITIATE".equals(action)) {
            if (isBlank(strVal(payload.get("tradeDirection")))) {
                payload.put("tradeDirection", "CRD02");
            }
            if (isBlank(strVal(payload.get("initiatorBranch")))) {
                String branch = pickDistinctActiveTraderBranch("");
                if (!branch.isEmpty()) {
                    payload.put("initiatorBranch", branch);
                    autoResolvedNotes.add("未传 initiatorBranch，已自动选择具备活跃交易员的机构 " + branch);
                }
            }
        }

        if (dryRun) {
            Map<String, Object> preview = new LinkedHashMap<String, Object>();
            preview.put("dryRun", true);
            preview.put("action", action);
            preview.put("targetId", targetId);
            preview.put("resolvedPayload", payload);
            preview.put("autoResolvedNotes", autoResolvedNotes);
            return preview;
        }

        Object rawResult = dispatchTradeAction(action, targetId, payload);
        if (autoResolvedNotes.isEmpty()) {
            return rawResult;
        }
        return wrapTradeResultWithNotes(rawResult, targetId, payload, autoResolvedNotes);
    }

    private Object dispatchTradeAction(String action, String targetId, Map<String, Object> payload) {
        if ("DIALOGUE_INITIATE".equals(action)) {
            return tradeAdminController.initiateDialogue(payload);
        }
        if ("DIALOGUE_MODIFY".equals(action)) {
            return tradeAdminController.modifyDialogue(requireTargetId(targetId, "quoteId"), payload);
        }
        if ("DIALOGUE_RESPOND".equals(action)) {
            return tradeAdminController.respondDialogue(requireTargetId(targetId, "quoteId"), payload);
        }
        if ("INQUIRY_INITIATE".equals(action)) {
            return tradeAdminController.initiateInquiry(payload);
        }
        if ("INQUIRY_MODIFY".equals(action)) {
            return tradeAdminController.modifyInquiry(requireTargetId(targetId, "reqId"), payload);
        }
        if ("INQUIRY_CANCEL".equals(action)) {
            return tradeAdminController.cancelInquiry(requireTargetId(targetId, "reqId"), payload);
        }
        if ("CLICK_INITIATE".equals(action)) {
            return tradeAdminController.initiateClickQuote(payload);
        }
        if ("CLICK_RESPOND".equals(action)) {
            return tradeAdminController.respondClickQuote(requireTargetId(targetId, "quoteId"), payload);
        }
        if ("CLICK_CANCEL".equals(action)) {
            return tradeAdminController.cancelClickQuote(requireTargetId(targetId, "quoteId"));
        }
        if ("ANONYMOUS_INITIATE".equals(action)) {
            return tradeAdminController.initiateAnonymousQuote(payload);
        }
        if ("ANONYMOUS_SUBMIT_BILLS".equals(action)) {
            return tradeAdminController.submitAnonymousBills(requireTargetId(targetId, "quoteId"), payload);
        }
        if ("ANONYMOUS_CANCEL".equals(action)) {
            return tradeAdminController.cancelAnonymousQuote(requireTargetId(targetId, "quoteId"));
        }
        if ("REDISCOUNT_APPLY".equals(action)) {
            return tradeAdminController.submitRediscountApply(payload);
        }
        if ("REDISCOUNT_APPROVE".equals(action)) {
            return tradeAdminController.approveRediscount(requireTargetId(targetId, "applyId"), payload);
        }
        if ("REDISCOUNT_REJECT".equals(action)) {
            return tradeAdminController.rejectRediscount(requireTargetId(targetId, "applyId"), payload);
        }
        if ("REDISCOUNT_VOID".equals(action)) {
            return tradeAdminController.voidRediscount(requireTargetId(targetId, "applyId"), payload);
        }
        if ("REDISCOUNT_CREDIT_NOTICE".equals(action)) {
            return tradeAdminController.sendRediscountCreditNotice(payload);
        }
        if ("REDISCOUNT_RELATION_NOTICE".equals(action)) {
            return tradeAdminController.sendRediscountRelationNotice(payload);
        }
        throw new AiAccessException(HttpStatus.BAD_REQUEST, "INVALID_TRADE_ACTION", "不支持的交易动作：" + action);
    }

    // ==================== 五、写工具自愈式错误提示（recoveryHint） ====================

    /**
     * 在受控写工具执行报错时，按工具名和失败上下文组装可直接照抄修正的结构化 {@code recoveryHint}。
     */
    public Map<String, Object> buildErrorRecoveryHint(
        String toolName,
        Map<String, Object> args,
        String errorCode,
        String errorMessage
    ) {
        return buildErrorRecoveryHint(toolName, args, errorCode, errorMessage, AiToolProfile.PROFILE_ALL);
    }

    /**
     * 在工具执行报错时，按工具名、失败上下文与当前会话 {@code profile} 组装结构化 {@code recoveryHint}
     *（在 {@code smart}/{@code smart-readonly} 视图下自动对齐 30 工具命名）。
     */
    public Map<String, Object> buildErrorRecoveryHint(
        String toolName,
        Map<String, Object> args,
        String errorCode,
        String errorMessage,
        String profile
    ) {
        Map<String, Object> hint;
        if ("cpes_initiate_business".equals(toolName)) {
            hint = buildInitiationRecoveryHint(args, errorCode, errorMessage);
        } else if ("cpes_trade_and_rediscount_action".equals(toolName)) {
            hint = buildTradeRecoveryHint(args, errorCode, errorMessage);
        } else {
            hint = extendedErgonomicsService == null
                ? null
                : extendedErgonomicsService.buildExtendedErrorRecoveryHint(toolName, args, errorCode, errorMessage);
        }
        return extendedErgonomicsService == null
            ? hint
            : extendedErgonomicsService.adaptRecoveryHintForProfile(hint, profile);
    }

    private Map<String, Object> buildInitiationRecoveryHint(
        Map<String, Object> args,
        String errorCode,
        String errorMessage
    ) {
        Map<String, Object> hint = new LinkedHashMap<String, Object>();
        String businessCode = trimToEmpty(strArg(args, "businessCode")).toUpperCase(Locale.ROOT);
        Long billId = longArg(args, "billId");
        String packageNo = trimToEmpty(strArg(args, "packageNo"));

        hint.put("nextStep", "请依据下方 correctInitiator / validReceivers / readyToCallExample 修正入参后重试 cpes_initiate_business，或调用 cpes_query_business_initiation_candidates 获取完整候选。");
        if (businessCode.isEmpty()) {
            hint.put("supportedBusinessCodes", Arrays.asList(
                "ISSUE", "THREE_IN_ONE", "ACCEPTANCE", "COLLECTION", "ENDORSEMENT",
                "DISCOUNT", "PLEDGE", "PLEDGE_RELEASE", "TRANSFERABILITY_REVOKE",
                "BILL_WITHDRAW", "PROMPT_PAYMENT", "ACTIVE_PAYMENT", "RECOURSE_NOTICE",
                "RECOURSE_SETTLEMENT", "GENERAL_CANCEL", "BILL_FREEZE"
            ));
            return hint;
        }

        hint.put("businessCode", businessCode);
        hint.put("roleGuide", buildBusinessRoleGuide(businessCode));

        boolean isIssueLike = "ISSUE".equals(businessCode) || "THREE_IN_ONE".equals(businessCode);
        if (isIssueLike) {
            Map<String, Object> prep = queryBusinessInitiationCandidates(
                Collections.<String, Object>singletonMap("businessCode", businessCode)
            );
            hint.put("drawerCandidates", truncateList(prep.get("drawerCandidates"), MAX_HINT_ITEMS));
            hint.put("acceptorCandidates", truncateList(prep.get("acceptorCandidates"), MAX_HINT_ITEMS));
            hint.put("payeeCandidates", truncateList(prep.get("payeeCandidates"), MAX_HINT_ITEMS));
            hint.put("readyToCallExample", prep.get("readyToCallArguments"));
            return hint;
        }

        BillRecord bill = resolveBillRecord(billId, packageNo, businessCode);
        DerivedInitiator correctInitiator = bill == null ? null : deriveInitiatorForBill(businessCode, bill, "");
        if (bill != null) {
            Map<String, Object> billSnapshot = new LinkedHashMap<String, Object>();
            billSnapshot.put("billId", bill.getId());
            billSnapshot.put("packageNo", bill.getPackageNo());
            billSnapshot.put("billStatus", bill.getBillStatus());
            billSnapshot.put("circulationFlag", bill.getCirculationFlag());
            billSnapshot.put("faceAmount", bill.getFaceAmount());
            billSnapshot.put("currentHolderName", bill.getCurrentHolderName());
            billSnapshot.put("currentHolderChannelCode", bill.getCurrentHolderChannelCode());
            billSnapshot.put("currentHolderTicketAccount", bill.getCurrentHolderParticipantIdentifier());
            billSnapshot.put("currentHolderDirectBranchCode", bill.getCurrentHolderParticipantCode());
            hint.put("targetBill", billSnapshot);
        }

        if (correctInitiator != null) {
            Map<String, Object> initMap = new LinkedHashMap<String, Object>();
            initMap.put("initiatorChannelCode", correctInitiator.channelCode);
            initMap.put("initiatorParticipantCode", correctInitiator.participantCode);
            initMap.put("accountType", correctInitiator.enterprise ? "ENTERPRISE_TICKET_ACCOUNT" : "FINANCIAL_INSTITUTION_BRANCH");
            initMap.put("displayName", correctInitiator.displayName);
            initMap.put("note", correctInitiator.reason);
            hint.put("correctInitiator", initMap);
        }

        // 提供该业务当前合法接收方候选（特别是贴现贴入人、背书被背书人、质押质权人）
        String refChannel = correctInitiator != null ? correctInitiator.channelCode : trimToEmpty(strArg(args, "initiatorChannelCode"));
        String refCode = correctInitiator != null ? correctInitiator.participantCode : trimToEmpty(strArg(args, "initiatorParticipantCode"));
        BusinessInitiationReceiver receiverInfo = businessInitiationService.receivers(
            businessCode,
            bill == null ? null : bill.getId(),
            refChannel.isEmpty() ? null : refChannel,
            refCode.isEmpty() ? null : refCode
        );
        List<BusinessInitiationAccount> sortedReceivers = sortReceiversPreferInternal(receiverInfo.getOptions());
        hint.put("receiverMode", receiverInfo.getMode());
        if (!sortedReceivers.isEmpty()) {
            hint.put("validReceivers", formatAccountViews(sortedReceivers, MAX_HINT_ITEMS));
            if ("SELECT".equals(receiverInfo.getMode())) {
                hint.put("autoSelectTip", "若用户未指定具体对手方，可直接传 autoSelectReceiver=true 或 receiverKeyword=\"银行\" 自动选用合法对手方。");
            }
        }

        // 如果票据状态不满足当前业务，补充该票实际可办业务 + 系统里当前可办该业务的票据
        if (bill != null) {
            List<Map<String, Object>> billActions = buildBillActionHints(bill);
            if (!billActions.isEmpty()) {
                List<String> actionCodes = new ArrayList<String>();
                for (Map<String, Object> item : billActions) {
                    actionCodes.add(String.valueOf(item.get("businessCode")));
                }
                hint.put("availableActionsForThisBill", actionCodes);
            }
        }

        // 组装 readyToCallExample
        List<BusinessInitiationAccount> eligibleAccounts = businessInitiationService.accounts(businessCode);
        List<Map<String, Object>> eligibleBills = aggregateEligibleBills(
            businessCode,
            "",
            "",
            bill == null ? null : bill.getId(),
            "",
            eligibleAccounts,
            MAX_HINT_ITEMS
        );
        if (!eligibleBills.isEmpty()) {
            hint.put("eligibleBills", eligibleBills);
            Map<String, Object> chosenBill = eligibleBills.get(0);
            hint.put(
                "readyToCallExample",
                buildReadyInitiationArguments(businessCode, chosenBill, receiverInfo.getMode(), sortedReceivers)
            );
        }
        return hint;
    }

    private Map<String, Object> buildTradeRecoveryHint(
        Map<String, Object> args,
        String errorCode,
        String errorMessage
    ) {
        Map<String, Object> hint = new LinkedHashMap<String, Object>();
        String action = trimToEmpty(strArg(args, "action")).toUpperCase(Locale.ROOT);
        hint.put("nextStep", "请依据下方 actionGuide.payloadFields、openTargets 与 readyToCallArguments 修正入参后重试 cpes_trade_and_rediscount_action，或先调用 cpes_query_trade_eligible_bills(action=...)。");

        List<Map<String, Object>> bills = tradeAdminController.eligibleBills();
        List<Map<String, Object>> participants = tradeAdminController.activeParticipants();
        List<Map<String, Object>> safeBills = bills == null ? Collections.<Map<String, Object>>emptyList() : bills;
        List<Map<String, Object>> safeParticipants = participants == null
            ? Collections.<Map<String, Object>>emptyList()
            : participants;

        if (!action.isEmpty()) {
            hint.put("actionGuide", buildTradeActionGuide(action, "", null, "", safeBills, safeParticipants));
        } else {
            hint.put("supportedActions", Arrays.asList(
                "DIALOGUE_INITIATE", "DIALOGUE_MODIFY", "DIALOGUE_RESPOND",
                "INQUIRY_INITIATE", "INQUIRY_MODIFY", "INQUIRY_CANCEL",
                "CLICK_INITIATE", "CLICK_RESPOND", "CLICK_CANCEL",
                "ANONYMOUS_INITIATE", "ANONYMOUS_SUBMIT_BILLS", "ANONYMOUS_CANCEL",
                "REDISCOUNT_APPLY", "REDISCOUNT_APPROVE", "REDISCOUNT_REJECT",
                "REDISCOUNT_VOID", "REDISCOUNT_CREDIT_NOTICE", "REDISCOUNT_RELATION_NOTICE"
            ));
        }
        hint.put("validBills", safeBills.size() <= MAX_HINT_ITEMS ? safeBills : safeBills.subList(0, MAX_HINT_ITEMS));
        hint.put(
            "validParticipants",
            safeParticipants.size() <= MAX_HINT_ITEMS ? safeParticipants : safeParticipants.subList(0, MAX_HINT_ITEMS)
        );
        return hint;
    }

    // ==================== 内部辅助：单步业务角色规则与候选组装 ====================

    Map<String, Object> buildBusinessRoleGuide(String businessCode) {
        Map<String, Object> guide = new LinkedHashMap<String, Object>();
        guide.put("businessCode", businessCode);
        if ("DISCOUNT".equals(businessCode)) {
            guide.put("messageCode", "NES.007.001");
            guide.put("businessName", "贴现申请");
            guide.put("initiatorRule", "持票企业票据账户（取票据 currentHolderParticipantIdentifier，切勿传 9 位托管行号 currentHolderParticipantCode；传 billId 时可省略由服务端自动推导）");
            guide.put("receiverRule", "贴入人必须为银行类金融机构或财务公司的 9 位机构参与者代码（discountInvestor=true，不能传企业票据账号）");
            guide.put("optionalFields", Arrays.asList("amount(拆包金额)", "discountRate(贴现年利率小数如0.025，默认0.02)", "autoSelectReceiver(true=自动选默认合法金融机构)", "receiverKeyword(按机构名关键字匹配)"));
        } else if ("ENDORSEMENT".equals(businessCode)) {
            guide.put("messageCode", "NES.006.001");
            guide.put("businessName", "背书转让申请");
            guide.put("initiatorRule", "当前持票企业票据账户（currentHolderParticipantIdentifier；传 billId 可自动推导）");
            guide.put("receiverRule", "被背书人必须为企业票据账户（enterprise=true，且不能与发起账户相同）");
            guide.put("optionalFields", Arrays.asList("amount(拆包金额)", "transferabilityMark(EM00可转让/EM01不得转让)", "autoSelectReceiver", "receiverKeyword"));
        } else if ("PLEDGE".equals(businessCode)) {
            guide.put("messageCode", "NES.009.001");
            guide.put("businessName", "质押申请");
            guide.put("initiatorRule", "当前持票企业票据账户（currentHolderParticipantIdentifier；传 billId 可自动推导）");
            guide.put("receiverRule", "质权人必须为企业票据账户（enterprise=true，且不能与出质人相同）");
            guide.put("optionalFields", Arrays.asList("amount(拆包质押金额)", "autoSelectReceiver", "receiverKeyword"));
        } else if ("PLEDGE_RELEASE".equals(businessCode)) {
            guide.put("messageCode", "NES.010.001");
            guide.put("businessName", "解质押申请");
            guide.put("initiatorRule", "原质权人账户（传 billId 时自动从 ACTIVE 质押记录推导）");
            guide.put("receiverRule", "固定为原出质人（系统自动回填，无需手填）");
            guide.put("optionalFields", Arrays.asList("amount(部分解质押金额，留空为全额解除)"));
        } else if ("PROMPT_PAYMENT".equals(businessCode)) {
            guide.put("messageCode", "NES.011.001");
            guide.put("businessName", "提示付款申请");
            guide.put("initiatorRule", "当前持票人账户（企业票据账号或机构代码；传 billId 可自动推导）");
            guide.put("receiverRule", "固定为票据承兑人（系统自动回填，无需手填）");
            guide.put("optionalFields", Arrays.asList("settlementMode(ST01线上DVP/ST02线下FOP)"));
        } else if ("ACTIVE_PAYMENT".equals(businessCode)) {
            guide.put("messageCode", "NES.016.001");
            guide.put("businessName", "主动付款申请");
            guide.put("initiatorRule", "票据承兑人（传 billId 自动从承兑人字段推导）");
            guide.put("receiverRule", "固定为当前持票人（系统自动回填）");
            guide.put("optionalFields", Arrays.asList("settlementMode(ST01)"));
        } else if ("RECOURSE_NOTICE".equals(businessCode)) {
            guide.put("messageCode", "NES.012.001");
            guide.put("businessName", "追索通知");
            guide.put("initiatorRule", "当前持票人账户（传 billId 可自动推导）");
            guide.put("receiverRule", "从票据前手/承兑人/出票人等责任方候选中选择（可先查 cpes_get_recourse_liability_map）");
            guide.put("optionalFields", Arrays.asList("businessCategory(BC14拒付追索/BC15非拒付追索)", "amount", "autoSelectReceiver", "receiverKeyword"));
        } else if ("RECOURSE_SETTLEMENT".equals(businessCode)) {
            guide.put("messageCode", "NES.013.001");
            guide.put("businessName", "追索同意清偿");
            guide.put("initiatorRule", "在途追索的被追索人（传 billId 自动反推并带出 originalMessageId）");
            guide.put("receiverRule", "固定为原追索人（系统自动回填）");
            guide.put("optionalFields", Arrays.asList("originalMessageId", "settlementMode(ST01/ST02)", "amount"));
        } else if ("ISSUE".equals(businessCode) || "THREE_IN_ONE".equals(businessCode)) {
            guide.put("messageCode", "THREE_IN_ONE".equals(businessCode) ? "NES.001->002->003" : "NES.001.001");
            guide.put("businessName", "THREE_IN_ONE".equals(businessCode) ? "三合一出票" : "出票登记");
            guide.put("initiatorRule", "出票人必须为企业票据账户（enterprise=true）");
            guide.put("receiverRule", "承兑人（receiverChannelCode/receiverParticipantCode）必须为银行/财务公司 9 位机构代码（enterprise=false）");
            guide.put("payeeRule", "收款人（payeeChannelCode/payeeParticipantCode）必须为企业票据账户且统一社会信用代码不同于出票人（AC01）");
            guide.put("requiredFields", Arrays.asList("amount(>0)", "dueDate(yyyy-MM-dd，晚于营业日且<=6个月)"));
        } else if ("ACCEPTANCE".equals(businessCode)) {
            guide.put("messageCode", "NES.002.001");
            guide.put("businessName", "提示承兑");
            guide.put("initiatorRule", "出票人/当前持票企业票据账户（传 billId 可自动推导）");
            guide.put("receiverRule", "固定为票据承兑人（系统自动回填）");
        } else if ("COLLECTION".equals(businessCode)) {
            guide.put("messageCode", "NES.003.001");
            guide.put("businessName", "提示收票");
            guide.put("initiatorRule", "出票人/当前持票企业票据账户（传 billId 可自动推导）");
            guide.put("receiverRule", "固定为票据收款人（系统自动回填）");
        } else if ("BILL_WITHDRAW".equals(businessCode)) {
            guide.put("messageCode", "NES.014.001");
            guide.put("businessName", "撤票申请");
            guide.put("initiatorRule", "原出票人企业票据账户（传 billId 可自动推导）");
            guide.put("receiverRule", "固定发往票交所（EXCHANGE，无需填接收方）");
        } else if ("TRANSFERABILITY_REVOKE".equals(businessCode)) {
            guide.put("messageCode", "NES.015.001");
            guide.put("businessName", "不得转让标记撤销");
            guide.put("initiatorRule", "当前持票企业票据账户（传 billId 可自动推导）");
            guide.put("receiverRule", "固定为原出票人（系统自动回填）");
        } else if ("GENERAL_CANCEL".equals(businessCode)) {
            guide.put("messageCode", "CIM.002.002");
            guide.put("businessName", "通用业务撤销");
            guide.put("initiatorRule", "原待签收/待应答/在途追索业务的发起方（传 billId 自动反推并带出 originalMessageId）");
            guide.put("receiverRule", "固定由票交所转发原对手方（EXCHANGE，无需填接收方）");
        } else if ("BILL_FREEZE".equals(businessCode)) {
            guide.put("messageCode", "CIM.023.001");
            guide.put("businessName", "司法冻结 / 解除冻结");
            guide.put("initiatorRule", "票据承兑人（传 billId 自动推导）");
            guide.put("receiverRule", "发往票交所（EXCHANGE，无需填接收方）");
            guide.put("optionalFields", Arrays.asList("freezeAction(ST01冻结 / ST02解冻)"));
        }
        return guide;
    }

    private List<Map<String, Object>> aggregateEligibleBills(
        String businessCode,
        String channelCode,
        String participantCode,
        Long filterBillId,
        String filterPackageNo,
        List<BusinessInitiationAccount> eligibleAccounts,
        int limit
    ) {
        List<Map<String, Object>> rows = new ArrayList<Map<String, Object>>();
        if (!channelCode.isEmpty() && !participantCode.isEmpty()) {
            BusinessInitiationAccount matchedAccount = findAccount(eligibleAccounts, channelCode, participantCode);
            boolean enterprise = matchedAccount == null || matchedAccount.isEnterprise();
            String displayName = matchedAccount == null ? channelCode + "·" + participantCode : matchedAccount.getDisplayName();
            for (BusinessInitiationBill item : businessInitiationService.bills(businessCode, channelCode, participantCode)) {
                if (matchesBillFilter(item, filterBillId, filterPackageNo)) {
                    rows.add(formatInitiationBillRow(item, channelCode, participantCode, enterprise, displayName));
                    if (rows.size() >= limit) {
                        break;
                    }
                }
            }
            return rows;
        }

        List<BusinessInitiationAccount> orderedAccounts = sortAccountsPreferEnterprise(businessCode, eligibleAccounts);
        Set<Long> seenBillIds = new HashSet<Long>();
        for (BusinessInitiationAccount acc : orderedAccounts) {
            List<BusinessInitiationBill> accBills = businessInitiationService.bills(
                businessCode,
                acc.getChannelCode(),
                acc.getParticipantCode()
            );
            for (BusinessInitiationBill item : accBills) {
                if (matchesBillFilter(item, filterBillId, filterPackageNo)
                    && (item.getId() == null || seenBillIds.add(item.getId()))) {
                    rows.add(formatInitiationBillRow(
                        item,
                        acc.getChannelCode(),
                        acc.getParticipantCode(),
                        acc.isEnterprise(),
                        acc.getDisplayName()
                    ));
                    if (rows.size() >= limit) {
                        return rows;
                    }
                }
            }
        }
        return rows;
    }

    private boolean matchesBillFilter(BusinessInitiationBill item, Long filterBillId, String filterPackageNo) {
        if (filterBillId != null && !filterBillId.equals(item.getId())) {
            return false;
        }
        if (!filterPackageNo.isEmpty() && !filterPackageNo.equals(item.getPackageNo())) {
            return false;
        }
        return true;
    }

    private Map<String, Object> formatInitiationBillRow(
        BusinessInitiationBill item,
        String initChannel,
        String initCode,
        boolean enterprise,
        String initDisplayName
    ) {
        Map<String, Object> row = new LinkedHashMap<String, Object>();
        row.put("billId", item.getId());
        row.put("packageNo", item.getPackageNo());
        row.put("subrange", item.getSubrange());
        row.put("faceAmount", item.getFaceAmount());
        row.put("availableAmount", item.getAvailableAmount());
        row.put("dueDate", item.getDueDate());
        row.put("billStatus", item.getBillStatus());
        row.put("circulationFlag", item.getCirculationFlag());
        row.put("transferabilityMark", item.getTransferabilityMark());
        row.put("holderName", item.getHolderName());
        row.put("drawerName", item.getDrawerName());
        row.put("acceptorName", item.getAcceptorName());
        row.put("initiatorChannelCode", initChannel);
        row.put("initiatorParticipantCode", initCode);
        row.put("initiatorAccountType", enterprise ? "ENTERPRISE_TICKET_ACCOUNT" : "FINANCIAL_INSTITUTION_BRANCH");
        row.put("initiatorDisplayName", initDisplayName);
        if (!isBlank(item.getReceiverChannelCode()) || !isBlank(item.getReceiverParticipantCode())) {
            row.put("fixedReceiverChannelCode", item.getReceiverChannelCode());
            row.put("fixedReceiverParticipantCode", item.getReceiverParticipantCode());
            row.put("fixedReceiverDisplayName", item.getReceiverDisplayName());
        }
        if (!isBlank(item.getOriginalMessageId())) {
            row.put("originalMessageId", item.getOriginalMessageId());
        }
        if (!isBlank(item.getContextLabel())) {
            row.put("contextLabel", item.getContextLabel());
        }
        return row;
    }

    private Map<String, Object> buildReadyInitiationArguments(
        String businessCode,
        Map<String, Object> billRow,
        String receiverMode,
        List<BusinessInitiationAccount> sortedReceivers
    ) {
        Map<String, Object> ready = new LinkedHashMap<String, Object>();
        ready.put("businessCode", businessCode);
        ready.put("billId", billRow.get("billId"));
        ready.put("initiatorChannelCode", billRow.get("initiatorChannelCode"));
        ready.put("initiatorParticipantCode", billRow.get("initiatorParticipantCode"));
        if ("SELECT".equals(receiverMode) && sortedReceivers != null && !sortedReceivers.isEmpty()) {
            BusinessInitiationAccount receiver = sortedReceivers.get(0);
            ready.put("receiverChannelCode", receiver.getChannelCode());
            ready.put("receiverParticipantCode", receiver.getParticipantCode());
        }
        if ("DISCOUNT".equals(businessCode)) {
            ready.put("discountRate", new BigDecimal("0.025"));
        } else if ("PROMPT_PAYMENT".equals(businessCode)) {
            ready.put("settlementMode", "ST01");
        } else if ("RECOURSE_NOTICE".equals(businessCode)) {
            ready.put("businessCategory", "BC14");
        } else if ("BILL_FREEZE".equals(businessCode)) {
            ready.put("freezeAction", "ST01");
        }
        if (!isBlank(strVal(billRow.get("originalMessageId")))) {
            ready.put("originalMessageId", billRow.get("originalMessageId"));
        }
        return ready;
    }

    private DerivedInitiator deriveInitiatorForBill(
        String businessCode,
        BillRecord bill,
        String preferredOriginalMsgId
    ) {
        if (bill == null) {
            return null;
        }
        Map<String, BusinessInitiationAccount> allMap = accountMap();
        if (HOLDER_DRIVEN_CODES.contains(businessCode)) {
            String ch = trimToEmpty(bill.getCurrentHolderChannelCode());
            String code = !isBlank(bill.getCurrentHolderParticipantIdentifier())
                ? bill.getCurrentHolderParticipantIdentifier().trim()
                : trimToEmpty(bill.getCurrentHolderParticipantCode());
            if ("BILL_WITHDRAW".equals(businessCode) && !isBlank(bill.getDrawerChannelCode())) {
                ch = bill.getDrawerChannelCode().trim();
                code = !isBlank(bill.getDrawerParticipantIdentifier())
                    ? bill.getDrawerParticipantIdentifier().trim()
                    : trimToEmpty(bill.getDrawerParticipantCode());
            }
            BusinessInitiationAccount acc = allMap.get(ch + "|" + code);
            if (acc != null) {
                return new DerivedInitiator(
                    acc.getChannelCode(),
                    acc.getParticipantCode(),
                    acc.isEnterprise(),
                    acc.getDisplayName(),
                    acc.isEnterprise() ? "票据当前持票企业票据账户" : "票据当前持票机构账户",
                    null
                );
            }
        }
        if (ACCEPTOR_DRIVEN_CODES.contains(businessCode)) {
            String ch = trimToEmpty(bill.getAcceptorChannelCode());
            String code = !isBlank(bill.getAcceptorParticipantIdentifier())
                ? bill.getAcceptorParticipantIdentifier().trim()
                : trimToEmpty(bill.getAcceptorParticipantCode());
            BusinessInitiationAccount acc = allMap.get(ch + "|" + code);
            if (acc != null) {
                return new DerivedInitiator(
                    acc.getChannelCode(),
                    acc.getParticipantCode(),
                    acc.isEnterprise(),
                    acc.getDisplayName(),
                    "票据承兑人账户",
                    null
                );
            }
        }
        if ("PLEDGE_RELEASE".equals(businessCode)
            || "RECOURSE_SETTLEMENT".equals(businessCode)
            || "GENERAL_CANCEL".equals(businessCode)) {
            List<BusinessInitiationAccount> eligibleAccounts = sortAccountsPreferEnterprise(
                businessCode,
                businessInitiationService.accounts(businessCode)
            );
            for (BusinessInitiationAccount acc : eligibleAccounts) {
                List<BusinessInitiationBill> bills = businessInitiationService.bills(
                    businessCode,
                    acc.getChannelCode(),
                    acc.getParticipantCode()
                );
                for (BusinessInitiationBill item : bills) {
                    if (!bill.getId().equals(item.getId())) {
                        continue;
                    }
                    if (!isBlank(preferredOriginalMsgId)
                        && !preferredOriginalMsgId.equals(trimToEmpty(item.getOriginalMessageId()))) {
                        continue;
                    }
                    String role = "PLEDGE_RELEASE".equals(businessCode)
                        ? "当前 ACTIVE 质押的质权人"
                        : ("RECOURSE_SETTLEMENT".equals(businessCode) ? "在途追索的被追索人" : "可撤销在途业务的原发起方");
                    return new DerivedInitiator(
                        acc.getChannelCode(),
                        acc.getParticipantCode(),
                        acc.isEnterprise(),
                        acc.getDisplayName(),
                        role,
                        item.getOriginalMessageId()
                    );
                }
            }
        }
        return null;
    }

    private boolean isNineDigitBranchMistakenForEnterprise(
        BillRecord bill,
        String passedChannel,
        String passedCode,
        DerivedInitiator derived
    ) {
        if (!derived.enterprise) {
            return false;
        }
        if (passedCode.equals(derived.participantCode)) {
            return false;
        }
        String holderBranch = trimToEmpty(bill.getCurrentHolderParticipantCode());
        return !holderBranch.isEmpty()
            && passedCode.equals(holderBranch)
            && (passedChannel.isEmpty() || passedChannel.equals(derived.channelCode));
    }

    private BillRecord resolveBillRecord(Long billId, String packageNo, String businessCode) {
        if (billId != null) {
            return businessMapper.findBillById(billId);
        }
        if (isBlank(packageNo)) {
            return null;
        }
        List<BillRecord> siblings = businessMapper.findBillsByPackageNo(packageNo.trim());
        if (siblings == null || siblings.isEmpty()) {
            return null;
        }
        if (siblings.size() == 1 || isBlank(businessCode)) {
            return siblings.get(0);
        }
        // 多子票时优先挑可流通或未结束的子票
        for (BillRecord b : siblings) {
            if ("可流通".equals(b.getCirculationFlag()) && "已收票".equals(b.getBillStatus())) {
                return b;
            }
        }
        for (BillRecord b : siblings) {
            if (!"已结清".equals(b.getBillStatus()) && !"已终止".equals(b.getBillStatus())) {
                return b;
            }
        }
        return siblings.get(0);
    }

    private List<String> candidateBusinessCodesForBill(BillRecord bill) {
        List<String> codes = new ArrayList<String>();
        String status = trimToEmpty(bill.getBillStatus());
        String circ = trimToEmpty(bill.getCirculationFlag());
        if ("已出票".equals(status)) {
            codes.add("ACCEPTANCE");
            codes.add("BILL_WITHDRAW");
        } else if ("已承兑".equals(status)) {
            codes.add("COLLECTION");
            codes.add("BILL_WITHDRAW");
        } else if ("已收票".equals(status) && "可流通".equals(circ)) {
            codes.add("DISCOUNT");
            codes.add("ENDORSEMENT");
            codes.add("PLEDGE");
            codes.add("PROMPT_PAYMENT");
            codes.add("ACTIVE_PAYMENT");
            codes.add("RECOURSE_NOTICE");
        } else if ("已质押".equals(circ)) {
            codes.add("PLEDGE_RELEASE");
        } else if ("已到期".equals(status) || "追索中".equals(circ)) {
            codes.add("PROMPT_PAYMENT");
            codes.add("ACTIVE_PAYMENT");
            codes.add("RECOURSE_NOTICE");
            codes.add("RECOURSE_SETTLEMENT");
        }
        if ("EM01".equals(bill.getTransferabilityMark())) {
            codes.add("TRANSFERABILITY_REVOKE");
        }
        codes.add("GENERAL_CANCEL");
        if (!"已结清".equals(status) && !"已终止".equals(status)) {
            codes.add("BILL_FREEZE");
        }
        return codes;
    }

    private List<BusinessInitiationAccount> filterIssueAcceptorsIfNeeded(
        String businessCode,
        List<BusinessInitiationAccount> options
    ) {
        if (!"ISSUE".equals(businessCode) && !"THREE_IN_ONE".equals(businessCode)) {
            return options;
        }
        List<BusinessInitiationAccount> branches = new ArrayList<BusinessInitiationAccount>();
        for (BusinessInitiationAccount acc : options) {
            if (!acc.isEnterprise()) {
                branches.add(acc);
            }
        }
        return branches;
    }

    private BusinessInitiationAccount pickDistinctEnterprisePayee(
        List<BusinessInitiationAccount> enterprises,
        BusinessInitiationAccount drawer
    ) {
        for (BusinessInitiationAccount candidate : enterprises) {
            if (candidate.getChannelCode().equals(drawer.getChannelCode())
                && candidate.getParticipantCode().equals(drawer.getParticipantCode())) {
                continue;
            }
            if (!isBlank(drawer.getSocialCode()) && drawer.getSocialCode().equals(candidate.getSocialCode())) {
                continue;
            }
            return candidate;
        }
        return null;
    }

    private List<BusinessInitiationAccount> sortAccountsPreferEnterprise(
        String businessCode,
        List<BusinessInitiationAccount> accounts
    ) {
        if (accounts == null || accounts.size() <= 1) {
            return accounts == null ? Collections.<BusinessInitiationAccount>emptyList() : accounts;
        }
        if (ACCEPTOR_DRIVEN_CODES.contains(businessCode)) {
            return accounts;
        }
        List<BusinessInitiationAccount> copy = new ArrayList<BusinessInitiationAccount>(accounts);
        Collections.sort(copy, new Comparator<BusinessInitiationAccount>() {
            @Override
            public int compare(BusinessInitiationAccount a, BusinessInitiationAccount b) {
                int byEnterprise = Boolean.compare(b.isEnterprise(), a.isEnterprise());
                if (byEnterprise != 0) {
                    return byEnterprise;
                }
                int leftCount = a.getEligibleBillCount() == null ? 0 : a.getEligibleBillCount();
                int rightCount = b.getEligibleBillCount() == null ? 0 : b.getEligibleBillCount();
                int byCount = Integer.compare(rightCount, leftCount);
                if (byCount != 0) {
                    return byCount;
                }
                int byChannel = a.getChannelCode().compareTo(b.getChannelCode());
                return byChannel != 0 ? byChannel : a.getParticipantCode().compareTo(b.getParticipantCode());
            }
        });
        return copy;
    }

    private List<BusinessInitiationAccount> sortReceiversPreferInternal(List<BusinessInitiationAccount> options) {
        if (options == null || options.isEmpty()) {
            return Collections.emptyList();
        }
        List<BusinessInitiationAccount> copy = new ArrayList<BusinessInitiationAccount>(options);
        Collections.sort(copy, new Comparator<BusinessInitiationAccount>() {
            @Override
            public int compare(BusinessInitiationAccount a, BusinessInitiationAccount b) {
                int byInternal = Boolean.compare(b.isInternal(), a.isInternal());
                if (byInternal != 0) {
                    return byInternal;
                }
                int byChannel = a.getChannelCode().compareTo(b.getChannelCode());
                return byChannel != 0 ? byChannel : a.getParticipantCode().compareTo(b.getParticipantCode());
            }
        });
        return copy;
    }

    private List<Map<String, Object>> formatAccountViews(List<BusinessInitiationAccount> list, int limit) {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        if (list == null) {
            return out;
        }
        int count = Math.min(limit, list.size());
        for (int i = 0; i < count; i++) {
            out.add(formatAccountView(list.get(i)));
        }
        return out;
    }

    private Map<String, Object> formatAccountView(BusinessInitiationAccount acc) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("channelCode", acc.getChannelCode());
        m.put("participantCode", acc.getParticipantCode());
        m.put("displayName", acc.getDisplayName());
        m.put("accountType", acc.isEnterprise() ? "ENTERPRISE_TICKET_ACCOUNT" : "FINANCIAL_INSTITUTION_BRANCH");
        m.put("enterprise", acc.isEnterprise());
        m.put("discountInvestor", acc.isDiscountInvestor());
        m.put("internal", acc.isInternal());
        if (acc.getEligibleBillCount() != null) {
            m.put("eligibleBillCount", acc.getEligibleBillCount());
        }
        return m;
    }

    private Map<String, BusinessInitiationAccount> accountMap() {
        Map<String, BusinessInitiationAccount> map = new LinkedHashMap<String, BusinessInitiationAccount>();
        for (BusinessInitiationAccount acc : businessInitiationService.accounts()) {
            map.put(acc.getChannelCode() + "|" + acc.getParticipantCode(), acc);
        }
        return map;
    }

    private BusinessInitiationAccount findAccount(
        List<BusinessInitiationAccount> list,
        String channelCode,
        String participantCode
    ) {
        if (list == null) {
            return null;
        }
        for (BusinessInitiationAccount acc : list) {
            if (channelCode.equals(acc.getChannelCode()) && participantCode.equals(acc.getParticipantCode())) {
                return acc;
            }
        }
        return null;
    }

    private BusinessInitiationAccount findUniqueAccountByCode(
        List<BusinessInitiationAccount> list,
        String code
    ) {
        if (list == null || isBlank(code)) {
            return null;
        }
        BusinessInitiationAccount found = null;
        for (BusinessInitiationAccount acc : list) {
            if (code.equals(acc.getParticipantCode())) {
                if (found != null) {
                    return null;
                }
                found = acc;
            }
        }
        return found;
    }

    private BusinessInitiationAccount matchAccountByKeyword(
        List<BusinessInitiationAccount> list,
        String keyword
    ) {
        if (list == null || isBlank(keyword)) {
            return null;
        }
        String kw = keyword.trim().toLowerCase(Locale.ROOT);
        for (BusinessInitiationAccount acc : list) {
            if (acc.getDisplayName() != null && acc.getDisplayName().toLowerCase(Locale.ROOT).contains(kw)) {
                return acc;
            }
            if (acc.getParticipantCode() != null && acc.getParticipantCode().toLowerCase(Locale.ROOT).contains(kw)) {
                return acc;
            }
            if (acc.getChannelCode() != null && acc.getChannelCode().toLowerCase(Locale.ROOT).contains(kw)) {
                return acc;
            }
        }
        return null;
    }

    private Map<String, Object> buildResolvedInitiationSummary(BusinessInitiationRequest req) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("businessCode", req.getBusinessCode());
        m.put("billId", req.getBillId());
        m.put("initiatorChannelCode", req.getInitiatorChannelCode());
        m.put("initiatorParticipantCode", req.getInitiatorParticipantCode());
        if (req.getReceiverChannelCode() != null) {
            m.put("receiverChannelCode", req.getReceiverChannelCode());
        }
        if (req.getReceiverParticipantCode() != null) {
            m.put("receiverParticipantCode", req.getReceiverParticipantCode());
        }
        if (req.getPayeeChannelCode() != null) {
            m.put("payeeChannelCode", req.getPayeeChannelCode());
        }
        if (req.getPayeeParticipantCode() != null) {
            m.put("payeeParticipantCode", req.getPayeeParticipantCode());
        }
        if (req.getAmount() != null) {
            m.put("amount", req.getAmount());
        }
        if (req.getDiscountRate() != null) {
            m.put("discountRate", req.getDiscountRate());
        }
        if (req.getSettlementMode() != null) {
            m.put("settlementMode", req.getSettlementMode());
        }
        if (req.getOriginalMessageId() != null) {
            m.put("originalMessageId", req.getOriginalMessageId());
        }
        return m;
    }

    // ==================== 内部辅助：交易 / 再贴现 18 项动作模板与自愈 ====================

    private Map<String, Object> buildTradeActionGuide(
        String action,
        String preferredBusinessType,
        Long preferredBillId,
        String preferredPackageNo,
        List<Map<String, Object>> bills,
        List<Map<String, Object>> participants
    ) {
        Map<String, Object> guide = new LinkedHashMap<String, Object>();
        guide.put("action", action);

        Map<String, Object> chosenBill = pickBestTradeBill(bills, preferredBillId, preferredPackageNo);
        String holderBranch = chosenBill == null ? "" : trimToEmpty(strVal(chosenBill.get("holderParticipantCode")));
        String counterpartyBranch = pickDistinctActiveTraderBranchFromList(participants, holderBranch);
        String primaryBranch = !holderBranch.isEmpty()
            ? holderBranch
            : pickDistinctActiveTraderBranchFromList(participants, "");

        Map<String, String> fields = new LinkedHashMap<String, String>();
        Map<String, Object> readyPayload = new LinkedHashMap<String, Object>();
        String targetIdRule = "无需传 targetId";
        String sampleTargetId = null;
        List<Map<String, Object>> openTargets = Collections.emptyList();

        if ("DIALOGUE_INITIATE".equals(action)) {
            String bt = isBlank(preferredBusinessType) ? "BT01" : preferredBusinessType;
            guide.put("description", "发起对话报价：BT01 转贴现(CES.001) / BT02 质押式回购(CES.004) / BT03 买断式回购(CES.007)");
            fields.put("businessType", "BT01(转贴现，默认) / BT02(质押式回购) / BT03(买断式回购)");
            fields.put("billId", "标的票据 ID（推荐传精确 billId，可与 packageNo 二选一）");
            fields.put("counterpartyBranch", "9 位买方/逆回购方机构代码（须具备活跃交易员且不能与持票机构相同；省略时自动挑选）");
            fields.put("tradeRate", "首期年利率小数，如 0.022（默认 0.022）");
            fields.put("secondTradeRate", "BT03 到期年利率小数（可选，默认同 tradeRate）");
            fields.put("tenorDays", "回购天数（BT02/BT03 可选，默认 7 天）");
            fields.put("buyAmount", "BT02 融资金额（可选，默认票面金额）");
            fields.put("settlementMode", "ST01(DVP) / ST02(FOP，默认 ST02)");
            fields.put("settlementSpeed", "CS00(T+0，默认) / CS01(T+1)");
            fields.put("autoRespond", "true(默认自动成交) / false(人工博弈待应答)");
            readyPayload.put("businessType", bt);
            if (chosenBill != null) {
                readyPayload.put("billId", chosenBill.get("id"));
            }
            if (!counterpartyBranch.isEmpty()) {
                readyPayload.put("counterpartyBranch", counterpartyBranch);
            }
            readyPayload.put("tradeRate", new BigDecimal("0.022"));
            readyPayload.put("settlementMode", "ST02");
            readyPayload.put("autoRespond", true);
            if ("BT02".equals(bt) || "BT03".equals(bt)) {
                readyPayload.put("tenorDays", 7);
            }
        } else if ("DIALOGUE_MODIFY".equals(action)) {
            targetIdRule = "必填：待处理对话报价单号 quoteId";
            guide.put("description", "修改未成交对话报价（QuoteOp=1，支持卖方或买方还盘修改）");
            fields.put("tradeRate", "修改后的年利率小数，如 0.023");
            fields.put("buyAmount", "BT02 修改后的融资金额（可选）");
            fields.put("tenorDays", "BT02/BT03 修改后的回购天数（可选）");
            fields.put("settlementMode", "ST01 / ST02（可选）");
            fields.put("senderIsBuyer", "true=买方还盘修改 / false=卖方修改（默认 false）");
            fields.put("autoRespond", "true(默认) / false(人工博弈)");
            openTargets = findOpenDialogueQuotes();
            sampleTargetId = firstTargetId(openTargets, "quoteId");
            readyPayload.put("tradeRate", new BigDecimal("0.023"));
            readyPayload.put("senderIsBuyer", false);
            readyPayload.put("autoRespond", true);
        } else if ("DIALOGUE_RESPOND".equals(action)) {
            targetIdRule = "必填：待应答对话报价单号 quoteId";
            guide.put("description", "人工应答待处理对话报价（CES.011.002）");
            fields.put("accepted", "true=成交(RecCmd=0，默认) / false=终止拒绝(RecCmd=1)");
            openTargets = findOpenDialogueQuotes();
            sampleTargetId = firstTargetId(openTargets, "quoteId");
            readyPayload.put("accepted", true);
        } else if ("INQUIRY_INITIATE".equals(action)) {
            String bt = isBlank(preferredBusinessType) ? "BT01" : preferredBusinessType;
            guide.put("description", "发起意向询价（BT01 CES.013 / BT02 CES.015 / BT03 CES.017）");
            fields.put("businessType", "BT01(默认) / BT02 / BT03");
            fields.put("tradeDirection", "BT01: TDD01买入/TDD02卖出；BT02/BT03: CRD01逆回购/CRD02正回购");
            fields.put("billId", "卖出/正回购时可传标的票据 billId（或 packageNo）");
            fields.put("amount", "意向金额（元）");
            fields.put("tradeRate", "意向年利率小数，如 0.022");
            fields.put("sendRange", "1=全市场(默认) / 0=指定机构（需填 sendUsers）");
            fields.put("billType", "AC01 / AC02");
            fields.put("minTenorCode", "BT01 最小剩余期限枚举 TM000..TM360（可选）");
            fields.put("maxTenorCode", "BT01 最大剩余期限枚举 TM000..TM360（可选）");
            readyPayload.put("businessType", bt);
            readyPayload.put("tradeDirection", "BT01".equals(bt) ? "TDD02" : "CRD02");
            if (chosenBill != null) {
                readyPayload.put("billId", chosenBill.get("id"));
                readyPayload.put("amount", chosenBill.get("faceAmount"));
            } else {
                readyPayload.put("amount", new BigDecimal("100000"));
            }
            readyPayload.put("tradeRate", new BigDecimal("0.022"));
            readyPayload.put("sendRange", "1");
        } else if ("INQUIRY_MODIFY".equals(action)) {
            targetIdRule = "必填：已发送意向询价单号 reqId";
            guide.put("description", "修改已发送意向询价（QuoteOp=1）");
            fields.put("amount", "修改后的金额（可选）");
            fields.put("tradeRate", "修改后的年利率（可选）");
            fields.put("notes", "修改附言（可选）");
            openTargets = findOpenInquiries();
            sampleTargetId = firstTargetId(openTargets, "reqId");
            readyPayload.put("tradeRate", new BigDecimal("0.0215"));
            readyPayload.put("notes", "AI修改询价利率");
        } else if ("INQUIRY_CANCEL".equals(action)) {
            targetIdRule = "必填：待撤销意向询价单号 reqId";
            guide.put("description", "撤销意向询价（CES.019.002）");
            fields.put("notes", "撤销附言（可选）");
            openTargets = findOpenInquiries();
            sampleTargetId = firstTargetId(openTargets, "reqId");
            readyPayload.put("notes", "撤销询价");
        } else if ("CLICK_INITIATE".equals(action)) {
            guide.put("description", "发起转贴现点击成交报价（CES.028.002）");
            fields.put("tradeDirection", "TDD02(卖出，默认) / TDD01(买入)");
            fields.put("billId", "卖出方向时传标的票据 billId（买入方向可省略并传 initiatorBranch+sumAmount）");
            fields.put("tradeRate", "年利率小数，如 0.022");
            fields.put("settlementMode", "ST01(DVP) / ST02(FOP，TS01/TS03 强制 ST01)");
            fields.put("settlementSpeed", "CS00(T+0) / CS01(T+1)");
            fields.put("tradeScope", "TS01 / TS02(默认) / TS03");
            fields.put("autoRespond", "true(自动成交) / false(挂牌等待手动 CES.030 应答)");
            readyPayload.put("tradeDirection", "TDD02");
            if (chosenBill != null) {
                readyPayload.put("billId", chosenBill.get("id"));
            }
            readyPayload.put("tradeRate", new BigDecimal("0.022"));
            readyPayload.put("settlementMode", "ST01");
            readyPayload.put("tradeScope", "TS02");
            readyPayload.put("autoRespond", true);
        } else if ("CLICK_RESPOND".equals(action)) {
            targetIdRule = "必填：待应答点击成交报价单号 quoteId";
            guide.put("description", "人工点击应答转贴现点击成交报价（CES.030.002）");
            fields.put("responderBranch", "9 位应答机构代码（可选，留空自动选非报价方机构）");
            fields.put("billId", "应答买入报价(TDD01)时需传应答卖方所持票据 billId；应答卖出报价(TDD02)可留空");
            openTargets = findOpenClickQuotes();
            sampleTargetId = firstTargetId(openTargets, "quoteId");
            if (!counterpartyBranch.isEmpty()) {
                readyPayload.put("responderBranch", counterpartyBranch);
            }
        } else if ("CLICK_CANCEL".equals(action)) {
            targetIdRule = "必填：未成交点击成交报价单号 quoteId";
            guide.put("description", "撤销点击成交报价（CES.031.002）");
            openTargets = findOpenClickQuotes();
            sampleTargetId = firstTargetId(openTargets, "quoteId");
        } else if ("ANONYMOUS_INITIATE".equals(action)) {
            guide.put("description", "发起质押式回购匿名点击报价（CES.033.002）");
            fields.put("initiatorBranch", "9 位发起机构参与者代码（须有活跃交易员；省略时自动挑选）");
            fields.put("tradeDirection", "CRD02(正回购/融入资金，默认) / CRD01(逆回购/融出资金)");
            fields.put("buyAmount", "融资金额（元，默认 100000）");
            fields.put("tenorDays", "回购天数（如 7）");
            fields.put("tradeRate", "回购利率小数，如 0.020");
            fields.put("billType", "AC01(默认) / AC02");
            fields.put("autoMatch", "true(自动撮合匹配) / false(挂单等待真实对手报价)");
            if (!primaryBranch.isEmpty()) {
                readyPayload.put("initiatorBranch", primaryBranch);
            }
            readyPayload.put("tradeDirection", "CRD02");
            readyPayload.put("buyAmount", new BigDecimal("100000"));
            readyPayload.put("tenorDays", 7);
            readyPayload.put("tradeRate", new BigDecimal("0.020"));
            readyPayload.put("billType", "AC01");
            readyPayload.put("autoMatch", true);
        } else if ("ANONYMOUS_SUBMIT_BILLS".equals(action)) {
            targetIdRule = "必填：已撮合待提交标的的匿名报价单号 quoteId";
            guide.put("description", "质押式回购匿名点击提交标的票据（CES.035.002）");
            fields.put("billId", "用于质押提交的标的票据 billId（或 packageNo）");
            openTargets = findOpenAnonymousQuotes(true);
            sampleTargetId = firstTargetId(openTargets, "quoteId");
            if (chosenBill != null) {
                readyPayload.put("billId", chosenBill.get("id"));
            }
        } else if ("ANONYMOUS_CANCEL".equals(action)) {
            targetIdRule = "必填：未匹配匿名报价单号 quoteId";
            guide.put("description", "撤销未匹配匿名点击报价（CES.036.002）");
            openTargets = findOpenAnonymousQuotes(false);
            sampleTargetId = firstTargetId(openTargets, "quoteId");
        } else if ("REDISCOUNT_APPLY".equals(action)) {
            String bt = isBlank(preferredBusinessType) ? "RBT02" : preferredBusinessType;
            guide.put("description", "发起再贴现申请（RBT02 质押式再贴现 CES.020 / RBT01 买断式再贴现 CES.022）");
            fields.put("businessType", "RBT02(质押式再贴现，默认) / RBT01(买断式再贴现，固定 ST02)");
            fields.put("actType", "0(首次发送，默认) / 1(被退回后修改重发，需传 applyId 与 applyRelId)");
            fields.put("billId", "标的票据 billId（须由已开通人行受理关系的机构持有）");
            fields.put("cpBranch", "9 位人行受理机构代码（省略时按生效受理关系自动补全）");
            fields.put("buyAmount", "RBT02 融资金额（可选，默认票面金额）");
            fields.put("tenorDays", "RBT02 回购天数（可选，默认 7）");
            fields.put("tradeRate", "再贴现年利率小数，如 0.0175");
            fields.put("settlementMode", "RBT02 支持 ST01/ST02；RBT01 必须 ST02");
            fields.put("autoRespond", "true(人行自动审批成交) / false(进入人工审批台等待 REDISCOUNT_APPROVE/REJECT)");
            readyPayload.put("businessType", bt);
            readyPayload.put("actType", "0");
            if (chosenBill != null) {
                readyPayload.put("billId", chosenBill.get("id"));
            }
            String cp = pickActiveRediscountCpBranch(holderBranch);
            if (!cp.isEmpty()) {
                readyPayload.put("cpBranch", cp);
            }
            readyPayload.put("tradeRate", new BigDecimal("0.0175"));
            readyPayload.put("settlementMode", "ST02");
            if ("RBT02".equals(bt)) {
                readyPayload.put("tenorDays", 7);
            }
            readyPayload.put("autoRespond", true);
        } else if ("REDISCOUNT_APPROVE".equals(action)) {
            targetIdRule = "必填：待受理(PENDING_ACCEPT)再贴现申请单号 applyId";
            guide.put("description", "模拟人行审批同意再贴现申请（下发 CES.021/CES.023）");
            fields.put("acptUsrId", "受理人 ID（可选）");
            fields.put("approvalUsrId", "审批人 ID（可选）");
            openTargets = findOpenRediscountApplies("PENDING_ACCEPT");
            sampleTargetId = firstTargetId(openTargets, "applyId");
        } else if ("REDISCOUNT_REJECT".equals(action)) {
            targetIdRule = "必填：待受理(PENDING_ACCEPT)再贴现申请单号 applyId";
            guide.put("description", "模拟人行审批拒绝退回再贴现申请（下发 CES.024）");
            fields.put("approvalUsrNote", "审批退回原因说明（可选）");
            openTargets = findOpenRediscountApplies("PENDING_ACCEPT");
            sampleTargetId = firstTargetId(openTargets, "applyId");
            readyPayload.put("approvalUsrNote", "资料需补充");
        } else if ("REDISCOUNT_VOID".equals(action)) {
            targetIdRule = "必填：已退回(RETURNED)再贴现申请单号 applyId";
            guide.put("description", "作废已退回再贴现申请单（CES.025）");
            fields.put("note", "作废原因（可选）");
            openTargets = findOpenRediscountApplies("RETURNED");
            sampleTargetId = firstTargetId(openTargets, "applyId");
            readyPayload.put("note", "放弃本次再贴现申请");
        } else if ("REDISCOUNT_CREDIT_NOTICE".equals(action)) {
            guide.put("description", "人行主动下发再贴现授信通知（CES.026.002）");
            fields.put("branchCode", "9 位被授信机构代码（必填）");
            fields.put("authType", "2(授信余额上限) / 3(当月累计发生额上限)");
            fields.put("authAmount", "授信额度（元）");
            fields.put("isValid", "1(有效，默认) / 0(失效)");
            if (!primaryBranch.isEmpty()) {
                readyPayload.put("branchCode", primaryBranch);
            }
            readyPayload.put("authType", "2");
            readyPayload.put("authAmount", new BigDecimal("50000000"));
            readyPayload.put("isValid", "1");
        } else if ("REDISCOUNT_RELATION_NOTICE".equals(action)) {
            guide.put("description", "人行主动下发再贴现受理关系通知（CES.027.002）");
            fields.put("tpMk", "0(新增/生效，默认) / 1(解除)");
            fields.put("cpBranchCode", "9 位人行机构代码");
            fields.put("branchCode", "9 位商业银行/财务公司机构代码");
            readyPayload.put("tpMk", "0");
            String cp = pickActiveRediscountCpBranch(primaryBranch);
            readyPayload.put("cpBranchCode", cp.isEmpty() ? "999999001" : cp);
            if (!primaryBranch.isEmpty()) {
                readyPayload.put("branchCode", primaryBranch);
            }
        }

        guide.put("targetIdRule", targetIdRule);
        guide.put("payloadFields", fields);
        if (!openTargets.isEmpty()) {
            guide.put("openTargets", openTargets);
        }
        Map<String, Object> readyCall = new LinkedHashMap<String, Object>();
        readyCall.put("action", action);
        if (!isBlank(sampleTargetId)) {
            readyCall.put("targetId", sampleTargetId);
        }
        readyCall.put("payload", readyPayload);
        guide.put("readyToCallArguments", readyCall);
        return guide;
    }

    private Map<String, Object> pickBestTradeBill(
        List<Map<String, Object>> bills,
        Long preferredBillId,
        String preferredPackageNo
    ) {
        if (bills == null || bills.isEmpty()) {
            return null;
        }
        if (preferredBillId != null) {
            for (Map<String, Object> row : bills) {
                Object idObj = row.get("id");
                if (idObj instanceof Number && ((Number) idObj).longValue() == preferredBillId.longValue()) {
                    return row;
                }
            }
        }
        if (!isBlank(preferredPackageNo)) {
            for (Map<String, Object> row : bills) {
                if (preferredPackageNo.equals(strVal(row.get("packageNo")))) {
                    return row;
                }
            }
        }
        return bills.get(0);
    }

    private BillRecord resolveTradeBillFromPayload(Map<String, Object> payload) {
        Long billId = longArg(payload, "billId");
        if (billId != null) {
            return businessMapper.findBillById(billId);
        }
        String packageNo = trimToEmpty(strArg(payload, "packageNo"));
        if (!packageNo.isEmpty()) {
            List<BillRecord> list = businessMapper.findBillsByPackageNo(packageNo);
            if (list != null && !list.isEmpty()) {
                return list.get(0);
            }
        }
        return null;
    }

    private String pickDistinctActiveTraderBranch(String excludedBranch) {
        List<Map<String, Object>> participants = tradeAdminController.activeParticipants();
        return pickDistinctActiveTraderBranchFromList(participants, excludedBranch);
    }

    private String pickDistinctActiveTraderBranchFromList(
        List<Map<String, Object>> participants,
        String excludedBranch
    ) {
        if (participants == null || participants.isEmpty()) {
            return "";
        }
        for (Map<String, Object> p : participants) {
            String code = trimToEmpty(strVal(p.get("participantCode")));
            if (code.isEmpty() || code.equals(excludedBranch)) {
                continue;
            }
            if (Boolean.TRUE.equals(p.get("hasActiveTrader"))) {
                return code;
            }
        }
        for (Map<String, Object> p : participants) {
            String code = trimToEmpty(strVal(p.get("participantCode")));
            if (!code.isEmpty() && !code.equals(excludedBranch)) {
                return code;
            }
        }
        return "";
    }

    private String pickActiveRediscountCpBranch(String branchCode) {
        List<RediscountRelationRecord> relations = rediscountMapper.findAllRelations();
        if (relations == null || relations.isEmpty()) {
            return "";
        }
        if (!isBlank(branchCode)) {
            for (RediscountRelationRecord rel : relations) {
                if ("ACTIVE".equals(rel.getRelationStatus()) && branchCode.equals(rel.getBranchCode())) {
                    return trimToEmpty(rel.getCpBranchCode());
                }
            }
        }
        for (RediscountRelationRecord rel : relations) {
            if ("ACTIVE".equals(rel.getRelationStatus()) && !isBlank(rel.getCpBranchCode())) {
                return rel.getCpBranchCode().trim();
            }
        }
        return "";
    }

    private String extractTargetIdFromPayload(String action, Map<String, Object> payload) {
        if (action.startsWith("DIALOGUE_") || action.startsWith("CLICK_") || action.startsWith("ANONYMOUS_")) {
            return trimToEmpty(strArg(payload, "quoteId"));
        }
        if (action.startsWith("INQUIRY_")) {
            return trimToEmpty(strArg(payload, "reqId"));
        }
        if (action.startsWith("REDISCOUNT_")) {
            return trimToEmpty(strArg(payload, "applyId"));
        }
        return "";
    }

    private String requireTargetId(String targetId, String label) {
        if (isBlank(targetId)) {
            throw new AiAccessException(HttpStatus.BAD_REQUEST, "MISSING_ARGUMENT", "缺少必填参数 targetId（" + label + "）");
        }
        return targetId.trim();
    }

    private Map<String, Object> wrapTradeResultWithNotes(
        Object rawResult,
        String targetId,
        Map<String, Object> payload,
        List<String> notes
    ) {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        if (rawResult instanceof InboundResult) {
            InboundResult ir = (InboundResult) rawResult;
            out.put("messageInstanceId", ir.getMessageInstanceId());
            out.put("traceId", ir.getTraceId());
            out.put("messageCode", ir.getMessageCode());
            out.put("status", ir.getStatus());
            out.put("resultMessage", ir.getResultMessage());
        } else if (rawResult instanceof Map) {
            @SuppressWarnings("unchecked")
            Map<String, Object> map = (Map<String, Object>) rawResult;
            out.putAll(map);
        } else {
            out.put("result", rawResult);
        }
        if (!isBlank(targetId)) {
            out.put("resolvedTargetId", targetId);
        }
        out.put("resolvedPayload", payload);
        out.put("autoResolvedNotes", notes);
        return out;
    }

    private List<Map<String, Object>> findOpenDialogueQuotes() {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        List<TradeQuoteRecord> list = tradeMapper.findRecentQuotes();
        if (list == null) {
            return out;
        }
        for (TradeQuoteRecord q : list) {
            if (q == null || "DEALT".equals(q.getQuoteStatus()) || "TERMINATED".equals(q.getQuoteStatus())
                || "REJECTED".equals(q.getQuoteStatus()) || "EXPIRED".equals(q.getQuoteStatus())) {
                continue;
            }
            Map<String, Object> item = new LinkedHashMap<String, Object>();
            item.put("quoteId", q.getQuoteId());
            item.put("businessType", q.getBusinessType());
            item.put("quoteStatus", q.getQuoteStatus());
            item.put("sellerBranch", q.getSellerBranch());
            item.put("buyerBranch", q.getBuyerBranch());
            item.put("packageNo", q.getPackageNo());
            out.add(item);
            if (out.size() >= MAX_HINT_ITEMS) {
                break;
            }
        }
        return out;
    }

    private List<Map<String, Object>> findOpenInquiries() {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        List<TradeInquiryRecord> list = tradeFamilyMapper.findRecentInquiries();
        if (list == null) {
            return out;
        }
        for (TradeInquiryRecord rec : list) {
            if (rec == null || "CANCELLED".equals(rec.getInquiryStatus()) || "EXPIRED".equals(rec.getInquiryStatus())) {
                continue;
            }
            Map<String, Object> item = new LinkedHashMap<String, Object>();
            item.put("reqId", rec.getReqId());
            item.put("businessType", rec.getBusinessType());
            item.put("tradeDirection", rec.getTradeDirection());
            item.put("inquiryStatus", rec.getInquiryStatus());
            out.add(item);
            if (out.size() >= MAX_HINT_ITEMS) {
                break;
            }
        }
        return out;
    }

    private List<Map<String, Object>> findOpenClickQuotes() {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        List<TradeClickQuoteRecord> list = tradeFamilyMapper.findRecentClickQuotes();
        if (list == null) {
            return out;
        }
        for (TradeClickQuoteRecord rec : list) {
            if (rec == null || "DEALT".equals(rec.getQuoteStatus()) || "CANCELLED".equals(rec.getQuoteStatus())
                || "EXPIRED".equals(rec.getQuoteStatus())) {
                continue;
            }
            Map<String, Object> item = new LinkedHashMap<String, Object>();
            item.put("quoteId", rec.getQuoteId());
            item.put("tradeDirection", rec.getTradeDirection());
            item.put("quoteStatus", rec.getQuoteStatus());
            item.put("remainingAmount", rec.getRemainingAmount());
            out.add(item);
            if (out.size() >= MAX_HINT_ITEMS) {
                break;
            }
        }
        return out;
    }

    private List<Map<String, Object>> findOpenAnonymousQuotes(boolean matchedOnly) {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        List<TradeAnonymousQuoteRecord> list = tradeFamilyMapper.findRecentAnonymousQuotes();
        if (list == null) {
            return out;
        }
        for (TradeAnonymousQuoteRecord rec : list) {
            if (rec == null || "CANCELLED".equals(rec.getQuoteStatus()) || "EXPIRED".equals(rec.getQuoteStatus())
                || "DEALT".equals(rec.getDealStatus())) {
                continue;
            }
            boolean isMatched = "MATCHED".equals(rec.getQuoteStatus()) || "PARTIAL_MATCHED".equals(rec.getQuoteStatus());
            if (matchedOnly && !isMatched) {
                continue;
            }
            if (!matchedOnly && isMatched) {
                continue;
            }
            Map<String, Object> item = new LinkedHashMap<String, Object>();
            item.put("quoteId", rec.getQuoteId());
            item.put("tradeDirection", rec.getTradeDirection());
            item.put("quoteStatus", rec.getQuoteStatus());
            item.put("dealStatus", rec.getDealStatus());
            out.add(item);
            if (out.size() >= MAX_HINT_ITEMS) {
                break;
            }
        }
        return out;
    }

    private List<Map<String, Object>> findOpenRediscountApplies(String expectedStatus) {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        List<RediscountApplyRecord> list = rediscountMapper.findRecentApplies();
        if (list == null) {
            return out;
        }
        for (RediscountApplyRecord rec : list) {
            if (rec == null || !expectedStatus.equals(rec.getApplyStatus())) {
                continue;
            }
            Map<String, Object> item = new LinkedHashMap<String, Object>();
            item.put("applyId", rec.getApplyId());
            item.put("businessType", rec.getBusinessType());
            item.put("rqBranch", rec.getRqBranch());
            item.put("cpBranch", rec.getCpBranch());
            item.put("applyStatus", rec.getApplyStatus());
            out.add(item);
            if (out.size() >= MAX_HINT_ITEMS) {
                break;
            }
        }
        return out;
    }

    private String firstTargetId(List<Map<String, Object>> openTargets, String key) {
        if (openTargets == null || openTargets.isEmpty()) {
            return null;
        }
        return trimToNull(strVal(openTargets.get(0).get(key)));
    }

    @SuppressWarnings("unchecked")
    private Object truncateList(Object maybeList, int max) {
        if (!(maybeList instanceof List)) {
            return Collections.emptyList();
        }
        List<Object> list = (List<Object>) maybeList;
        return list.size() <= max ? list : list.subList(0, max);
    }

    // ==================== 通用参数解析工具 ====================

    private static String strArg(Map<String, Object> args, String key) {
        if (args == null || args.get(key) == null) {
            return null;
        }
        return String.valueOf(args.get(key));
    }

    private static String strVal(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private static String requireText(String val, String label) {
        String trimmed = trimToEmpty(val);
        if (trimmed.isEmpty()) {
            throw new AiAccessException(HttpStatus.BAD_REQUEST, "MISSING_ARGUMENT", "缺少必填参数：" + label);
        }
        return trimmed;
    }

    private static Long longArg(Map<String, Object> args, String key) {
        if (args == null || args.get(key) == null) {
            return null;
        }
        Object v = args.get(key);
        if (v instanceof Number) {
            return ((Number) v).longValue();
        }
        String text = String.valueOf(v).trim();
        if (text.isEmpty()) {
            return null;
        }
        try {
            return Long.valueOf(text);
        } catch (NumberFormatException ex) {
            throw new AiAccessException(HttpStatus.BAD_REQUEST, "INVALID_NUMBER", "参数 " + key + " 必须为整数：" + text);
        }
    }

    private static int intArg(Map<String, Object> args, String key, int defaultValue) {
        Long v = longArg(args, key);
        return v == null ? defaultValue : v.intValue();
    }

    private static BigDecimal decimalArg(Map<String, Object> args, String key) {
        if (args == null || args.get(key) == null) {
            return null;
        }
        Object v = args.get(key);
        if (v instanceof BigDecimal) {
            return (BigDecimal) v;
        }
        if (v instanceof Number) {
            return new BigDecimal(v.toString());
        }
        String text = String.valueOf(v).trim();
        if (text.isEmpty()) {
            return null;
        }
        try {
            return new BigDecimal(text);
        } catch (NumberFormatException ex) {
            throw new AiAccessException(HttpStatus.BAD_REQUEST, "INVALID_DECIMAL", "参数 " + key + " 必须为有效数值：" + text);
        }
    }

    private static boolean boolArg(Map<String, Object> args, String key, boolean defaultValue) {
        if (args == null || args.get(key) == null) {
            return defaultValue;
        }
        Object v = args.get(key);
        if (v instanceof Boolean) {
            return (Boolean) v;
        }
        String text = String.valueOf(v).trim();
        if (text.isEmpty()) {
            return defaultValue;
        }
        return "true".equalsIgnoreCase(text) || "1".equals(text);
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }

    private static String trimToEmpty(String s) {
        return s == null ? "" : s.trim();
    }

    private static String trimToNull(String s) {
        String trimmed = trimToEmpty(s);
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static final class DerivedInitiator {
        final String channelCode;
        final String participantCode;
        final boolean enterprise;
        final String displayName;
        final String reason;
        final String originalMessageId;

        DerivedInitiator(
            String channelCode,
            String participantCode,
            boolean enterprise,
            String displayName,
            String reason,
            String originalMessageId
        ) {
            this.channelCode = channelCode;
            this.participantCode = participantCode;
            this.enterprise = enterprise;
            this.displayName = displayName;
            this.reason = reason;
            this.originalMessageId = originalMessageId;
        }
    }
}
