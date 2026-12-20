package com.finance.billsim.service;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BusinessCaseRecord;
import com.finance.billsim.domain.DiscountRecord;
import com.finance.billsim.domain.EndorsementRecord;
import com.finance.billsim.domain.GuaranteeRecord;
import com.finance.billsim.domain.PaymentRecord;
import com.finance.billsim.domain.PledgeRecord;
import com.finance.billsim.domain.RecourseRecord;
import com.finance.billsim.domain.TradeBillRecord;
import com.finance.billsim.domain.TradeDealRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.GraphTraceMapper;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * 票据单向线性流转图聚合服务。
 *
 * <p><b>职责契约：</b>纯只读查询与线性流转视图组装服务。按时间顺序从「出票登记 → 承兑签收 → 收票签收」
 * 主干出发，严格从左向右展开单子票完整血缘线性链（自动沿 {@code parent_bill_id} 回溯父代拆票历程）
 * 与全包等分化分流泳道树，彻底消除主体去重网图造成的回头飞线与跨阶段业务混包。
 */
@Service
public class BillCirculationGraphService {

    private static final DateTimeFormatter TS_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final Map<String, String> TRADE_BIZ_LABELS = new HashMap<String, String>();

    static {
        TRADE_BIZ_LABELS.put("BT01", "转贴现（买断）");
        TRADE_BIZ_LABELS.put("BT02", "质押式回购");
        TRADE_BIZ_LABELS.put("BT03", "买断式回购");
        TRADE_BIZ_LABELS.put("RBT01", "买断式再贴现");
        TRADE_BIZ_LABELS.put("RBT02", "质押式再贴现");
    }

    private final BusinessMapper businessMapper;
    private final GraphTraceMapper graphTraceMapper;

    /**
     * 构造票据单向线性流转图服务。
     */
    public BillCirculationGraphService(
        BusinessMapper businessMapper,
        GraphTraceMapper graphTraceMapper
    ) {
        this.businessMapper = businessMapper;
        this.graphTraceMapper = graphTraceMapper;
    }

    /**
     * 按票据主键聚合单向线性流转图谱。
     *
     * @param billId 票据主档主键。
     * @param scope 默认展示视角：{@code SUB_BILL}（默认，当前子票含父代完整来历）或 {@code PACKAGE}（全包分流全景）。
     * @return 含 summary、trunk、segments、subBillChain、packageTree 的图谱结构；票据不存在时返回 {@code null}。
     */
    public Map<String, Object> buildForBill(Long billId, String scope) {
        if (billId == null) {
            return null;
        }
        BillRecord anchor = businessMapper.findBillDetailById(billId);
        if (anchor == null) {
            anchor = businessMapper.findBillById(billId);
        }
        if (anchor == null) {
            return null;
        }
        String effectiveScope = "PACKAGE".equalsIgnoreCase(scope) ? "PACKAGE" : "SUB_BILL";
        String packageNo = anchor.getPackageNo();
        List<BillRecord> packageBills = businessMapper.findBillDetailsByPackageNo(packageNo);
        if (packageBills == null || packageBills.isEmpty()) {
            packageBills = businessMapper.findBillsByPackageNo(packageNo);
        }
        if (packageBills == null || packageBills.isEmpty()) {
            packageBills = Collections.singletonList(anchor);
        }
        return assembleLinearGraph(anchor, packageBills, effectiveScope, null);
    }

    /**
     * 按交易成交单编号聚合该笔交易关联票包的线性流转图谱，并聚焦该成交单。
     *
     * @param dealId 交易成交单编号。
     * @return 图谱结构；成交单或关联票据不存在时返回 {@code null}。
     */
    public Map<String, Object> buildForTradeDeal(String dealId) {
        if (!notBlank(dealId)) {
            return null;
        }
        TradeDealRecord deal = graphTraceMapper.findTradeDealByDealId(dealId.trim());
        if (deal == null) {
            return null;
        }
        List<TradeBillRecord> tradeBills = graphTraceMapper.findTradeBillsByObject(
            deal.getTradeObjectType(),
            deal.getTradeObjectId()
        );
        if (tradeBills == null || tradeBills.isEmpty()) {
            return null;
        }
        String packageNo = tradeBills.get(0).getPackageNo();
        List<BillRecord> packageBills = businessMapper.findBillDetailsByPackageNo(packageNo);
        if (packageBills == null || packageBills.isEmpty()) {
            packageBills = businessMapper.findBillsByPackageNo(packageNo);
        }
        if (packageBills == null || packageBills.isEmpty()) {
            return null;
        }
        BillRecord anchor = packageBills.get(0);
        String firstSub = clean(tradeBills.get(0).getSubrange());
        if (firstSub != null) {
            for (BillRecord b : packageBills) {
                if (firstSub.equals(formatSubrange(b.getRangeStartNo(), b.getRangeEndNo()))) {
                    anchor = b;
                    break;
                }
            }
        }
        String scope = tradeBills.size() > 1 ? "PACKAGE" : "SUB_BILL";
        return assembleLinearGraph(anchor, packageBills, scope, dealId.trim());
    }

    private Map<String, Object> assembleLinearGraph(
        BillRecord anchor,
        List<BillRecord> packageBills,
        String scope,
        String focusDealId
    ) {
        String packageNo = anchor.getPackageNo();
        PartyDirectory dir = loadPartyDirectory();

        // 1. 索引票包内全部子票与父子血缘关系
        Map<Long, BillRecord> billById = new LinkedHashMap<Long, BillRecord>();
        Map<String, BillRecord> billBySubrange = new HashMap<String, BillRecord>();
        Map<Long, BillRecord> splitChildByCaseId = new HashMap<Long, BillRecord>();
        Map<Long, List<BillRecord>> childrenByParent = new HashMap<Long, List<BillRecord>>();

        BigDecimal totalAmount = BigDecimal.ZERO;
        Long totalRangeStart = null;
        Long totalRangeEnd = null;
        BillRecord rootBill = null;

        for (BillRecord b : packageBills) {
            billById.put(b.getId(), b);
            String sub = formatSubrange(b.getRangeStartNo(), b.getRangeEndNo());
            if (notBlank(sub)) {
                billBySubrange.put(sub, b);
            }
            if (b.getSplitBusinessCaseId() != null) {
                splitChildByCaseId.put(b.getSplitBusinessCaseId(), b);
            }
            if (b.getFaceAmount() != null) {
                totalAmount = totalAmount.add(b.getFaceAmount());
            }
            if (b.getRangeStartNo() != null
                && (totalRangeStart == null || b.getRangeStartNo() < totalRangeStart)) {
                totalRangeStart = b.getRangeStartNo();
            }
            if (b.getRangeEndNo() != null
                && (totalRangeEnd == null || b.getRangeEndNo() > totalRangeEnd)) {
                totalRangeEnd = b.getRangeEndNo();
            }
            if (b.getParentBillId() == null) {
                rootBill = b;
            }
        }
        if (rootBill == null) {
            rootBill = anchor;
        }
        for (BillRecord b : packageBills) {
            Long pid = b.getParentBillId();
            if (pid != null && !pid.equals(b.getId()) && billById.containsKey(pid)) {
                List<BillRecord> kids = childrenByParent.get(pid);
                if (kids == null) {
                    kids = new ArrayList<BillRecord>();
                    childrenByParent.put(pid, kids);
                }
                kids.add(b);
            }
        }
        Comparator<BillRecord> rangeComparator = new Comparator<BillRecord>() {
            @Override
            public int compare(BillRecord a, BillRecord b) {
                long sa = a.getRangeStartNo() == null ? Long.MAX_VALUE : a.getRangeStartNo();
                long sb = b.getRangeStartNo() == null ? Long.MAX_VALUE : b.getRangeStartNo();
                int cmp = Long.compare(sa, sb);
                if (cmp != 0) {
                    return cmp;
                }
                return Long.compare(a.getId() == null ? 0L : a.getId(), b.getId() == null ? 0L : b.getId());
            }
        };
        for (List<BillRecord> kids : childrenByParent.values()) {
            Collections.sort(kids, rangeComparator);
        }

        // 计算每个子票（含其拆出子树）的拆前原始区间与总金额
        Map<Long, SubtreeSpan> spanByBillId = new HashMap<Long, SubtreeSpan>();
        computeSubtreeSpan(rootBill, childrenByParent, spanByBillId, new HashSet<Long>());
        for (BillRecord b : packageBills) {
            if (!spanByBillId.containsKey(b.getId())) {
                computeSubtreeSpan(b, childrenByParent, spanByBillId, new HashSet<Long>());
            }
        }

        // 2. 加载生命周期事件（用于提取出票/承兑/收票案例与精确排序时间戳）及拆票案例状态
        List<Map<String, Object>> lifecycleEvents = businessMapper.findBillLifecycleEventsByPackageNo(packageNo);
        Map<Long, LocalDateTime> caseTimeMap = new HashMap<Long, LocalDateTime>();
        EventRef issueRef = null;
        EventRef acceptRef = null;
        EventRef collectRef = null;
        if (lifecycleEvents != null) {
            for (Map<String, Object> ev : lifecycleEvents) {
                Long cid = toLong(rowValue(ev, "business_case_id"));
                LocalDateTime et = toLocalDateTime(rowValue(ev, "event_time"));
                if (cid != null && et != null && !caseTimeMap.containsKey(cid)) {
                    caseTimeMap.put(cid, et);
                }
                String type = toText(rowValue(ev, "event_type"));
                Long mid = toLong(rowValue(ev, "trigger_message_instance_id"));
                if ("ISSUE_REGISTERED".equals(type) && issueRef == null) {
                    issueRef = new EventRef(cid, mid, et, type);
                } else if ("ACCEPTANCE_ACCEPTED".equals(type)) {
                    acceptRef = new EventRef(cid, mid, et, type);
                } else if ("ACCEPTANCE_APPLIED".equals(type) && acceptRef == null) {
                    acceptRef = new EventRef(cid, mid, et, type);
                } else if ("COLLECTION_ACCEPTED".equals(type)) {
                    collectRef = new EventRef(cid, mid, et, type);
                } else if ("COLLECTION_APPLIED".equals(type) && collectRef == null) {
                    collectRef = new EventRef(cid, mid, et, type);
                }
            }
        }

        Map<Long, BusinessCaseRecord> splitCaseMap = new HashMap<Long, BusinessCaseRecord>();
        List<BusinessCaseRecord> splitCases = businessMapper.findSplitBusinessCasesByPackageNo(packageNo);
        if (splitCases != null) {
            for (BusinessCaseRecord bc : splitCases) {
                if (bc != null && bc.getId() != null) {
                    splitCaseMap.put(bc.getId(), bc);
                }
            }
        }

        // 3. 解析基础三方与观察渠道
        Set<String> observedChannels = new LinkedHashSet<String>();
        Set<String> riskBadges = new LinkedHashSet<String>();

        PartyInfo drawer = resolveParty(
            dir,
            rootBill.getDrawerParticipantIdentifier(),
            rootBill.getDrawerParticipantCode(),
            rootBill.getDrawerName(),
            rootBill.getDrawerChannelCode(),
            "ENTERPRISE",
            observedChannels
        );
        PartyInfo acceptor = resolveParty(
            dir,
            rootBill.getAcceptorParticipantIdentifier(),
            rootBill.getAcceptorParticipantCode(),
            rootBill.getAcceptorName(),
            rootBill.getAcceptorChannelCode(),
            "AC01".equalsIgnoreCase(rootBill.getBillType()) ? "BANK" : "ENTERPRISE",
            observedChannels
        );
        PartyInfo payee = resolveParty(
            dir,
            rootBill.getPayeeParticipantIdentifier(),
            rootBill.getPayeeParticipantCode(),
            rootBill.getPayeeName(),
            rootBill.getPayeeChannelCode(),
            "ENTERPRISE",
            observedChannels
        );

        // 4. 加载保证增信（按阶段挂载为附属徽标，不拉跨屏飞线）
        List<Map<String, Object>> issueGuarantees = new ArrayList<Map<String, Object>>();
        List<Map<String, Object>> acceptGuarantees = new ArrayList<Map<String, Object>>();
        Map<Long, List<Map<String, Object>>> billGuarantees = new HashMap<Long, List<Map<String, Object>>>();
        List<GuaranteeRecord> guarantees = graphTraceMapper.findGuaranteesByPackageNo(packageNo);
        if (guarantees != null) {
            for (GuaranteeRecord g : guarantees) {
                if (isCanceledOrRejected(g.getApplicationStatus())) {
                    continue;
                }
                PartyInfo guarantor = resolveParty(
                    dir,
                    g.getGuarantorParticipantIdentifier(),
                    g.getGuarantorParticipantCode(),
                    null,
                    g.getGuarantorChannelCode(),
                    "BANK",
                    observedChannels
                );
                PartyInfo guaranteed = resolveParty(
                    dir,
                    g.getGuaranteedPartyParticipantIdentifier(),
                    g.getGuaranteedPartyParticipantCode(),
                    null,
                    g.getGuaranteedPartyChannelCode(),
                    "ENTERPRISE",
                    observedChannels
                );
                Map<String, Object> att = new LinkedHashMap<String, Object>();
                att.put("id", "GUAR-" + g.getId());
                att.put("category", "GUARANTEE");
                att.put("title", "票据保证增信");
                att.put("messageCode", "NES.004");
                att.put("label", "保证：" + guarantor.shortName + " · " + shortWan(g.getGuaranteeAmount()));
                att.put("partyName", guarantor.name);
                att.put("partyType", guarantor.partyType);
                att.put("channelCode", guarantor.channelCode);
                att.put("faceAmount", g.getGuaranteeAmount());
                att.put("status", firstNonBlank(g.getApplicationStatus(), "ACTIVE"));
                att.put("billId", g.getBillId());
                att.put("businessCaseId", g.getBusinessCaseId());
                att.put("messageInstanceId", g.getApplicationMessageInstanceId());
                att.put(
                    "detail",
                    "保证增信（保证人：" + guarantor.name
                        + "，被保证人：" + guaranteed.name
                        + "，保证金额 CNY " + formatPlainAmount(g.getGuaranteeAmount())
                        + "，状态：" + firstNonBlank(g.getApplicationStatus(), "-") + "）"
                );
                String origStatus = clean(g.getOriginalBillStatus());
                if ("已出票".equals(origStatus)) {
                    issueGuarantees.add(att);
                } else if ("已承兑".equals(origStatus)
                    || (g.getBillId() != null && g.getBillId().equals(rootBill.getId()) && packageBills.size() > 1)) {
                    acceptGuarantees.add(att);
                } else {
                    Long targetBillId = g.getBillId() != null ? g.getBillId() : rootBill.getId();
                    List<Map<String, Object>> list = billGuarantees.get(targetBillId);
                    if (list == null) {
                        list = new ArrayList<Map<String, Object>>();
                        billGuarantees.put(targetBillId, list);
                    }
                    list.add(att);
                }
            }
        }

        // 5. 构建共享签发主干（01 出票登记 → 02 承兑签收 → 03 收票签收）
        String fullRangeShort = shortRange(totalRangeStart, totalRangeEnd);
        String fullRangeText = formatSubrange(totalRangeStart, totalRangeEnd);
        List<Map<String, Object>> trunk = buildTrunkSteps(
            rootBill,
            drawer,
            acceptor,
            payee,
            totalAmount,
            fullRangeShort,
            fullRangeText,
            issueRef,
            acceptRef,
            collectRef,
            issueGuarantees,
            acceptGuarantees
        );

        // 6. 收集全包全部流转/融资/交易/清偿/追索步骤，精确归属到对应 billId
        Map<Long, List<FlowStep>> stepsByBillId = new HashMap<Long, List<FlowStep>>();
        int seqCounter = 0;
        int tradeCount = 0;
        int dvpCount = 0;

        // 6.1 背书转让（sim_endorsement）— 按每张子票血缘动态追踪全部前手，识别出票人/承兑人/任意前手闭环回头背书
        List<EndorsementRecord> endorsements = graphTraceMapper.findEndorsementsByPackageNo(packageNo);
        int endorseIdx = 0;
        Map<Long, Set<String>> priorKeysByBillId = new HashMap<Long, Set<String>>();
        if (endorsements != null) {
            for (EndorsementRecord e : endorsements) {
                Long ownerBillId = resolveOwningBillId(
                    e.getBusinessCaseId(),
                    e.getBillId(),
                    e.getSubrange(),
                    splitChildByCaseId,
                    billById,
                    billBySubrange,
                    anchor.getId()
                );
                boolean canceledOrRejected = isCanceledOrRejected(e.getApplicationStatus());
                boolean createdSplit = e.getBusinessCaseId() != null
                    && splitChildByCaseId.containsKey(e.getBusinessCaseId());

                PartyInfo endorser = resolveParty(
                    dir,
                    e.getEndorserParticipantIdentifier(),
                    e.getEndorserParticipantCode(),
                    null,
                    null,
                    "ENTERPRISE",
                    observedChannels
                );
                PartyInfo endorsee = resolveParty(
                    dir,
                    e.getEndorseeParticipantIdentifier(),
                    e.getEndorseeParticipantCode(),
                    null,
                    e.getEndorseeChannelCode(),
                    "ENTERPRISE",
                    observedChannels
                );

                FlowStep st = new FlowStep();
                st.id = "ENDR-" + e.getId();
                st.seq = ++seqCounter;
                st.billId = ownerBillId;
                st.businessCaseId = e.getBusinessCaseId();
                st.messageInstanceId = e.getApplicationMessageInstanceId();
                st.category = "ENDORSE";
                st.messageCode = canceledOrRejected ? "NES.006 + CIM.002" : "NES.006";
                st.faceAmount = e.getEndorsementAmount();
                st.status = e.getApplicationStatus();
                st.occurredTime = caseTimeMap.get(e.getBusinessCaseId());
                st.fromParty = endorser;

                if (canceledOrRejected && createdSplit) {
                    boolean isRejected = "REJECTED".equalsIgnoreCase(e.getApplicationStatus());
                    st.splitRetained = true;
                    st.dashed = true;
                    st.voidedAttempt = false;
                    st.title = isRejected ? "背书拆出(拒签保留)" : "背书拆出(撤回保留)";
                    st.edgeLabel = isRejected ? "拆包背书(拒签)" : "拆包背书(撤回)";
                    st.party = endorser;
                    st.roleLabel = "保留原持票人";
                    st.semanticBadge = isRejected ? "拒签保留" : "撤回保留";
                    st.semanticTone = "amber";
                    st.detail = "向 " + endorsee.name + " 发起背书转让拆出子区间后"
                        + (isRejected ? "被拒签" : "撤回")
                        + "；按 CPES 等分化规范，拆出子区间永久保留，票据仍由 " + endorser.name + " 持有。";
                } else if (canceledOrRejected) {
                    boolean isRejected = "REJECTED".equalsIgnoreCase(e.getApplicationStatus());
                    st.voidedAttempt = true;
                    st.dashed = true;
                    st.title = isRejected ? "背书转让(拒签)" : "背书转让(已撤回)";
                    st.edgeLabel = isRejected ? "背书(拒签)" : "背书(撤回)";
                    st.party = endorsee;
                    st.roleLabel = "被背书人（未成交）";
                    st.semanticBadge = isRejected ? "已拒签" : "已撤回";
                    st.semanticTone = "gray";
                    st.detail = endorser.name + " 向 " + endorsee.name + " 发起背书转让（CNY "
                        + formatPlainAmount(e.getEndorsementAmount()) + "），状态："
                        + firstNonBlank(e.getApplicationStatus(), "-") + "（未生效）。";
                } else {
                    endorseIdx++;
                    String seqTag = notBlank(e.getBehaviorSeq()) ? "#" + e.getBehaviorSeq() : "#" + endorseIdx;
                    String nonTransfer = "EM01".equalsIgnoreCase(e.getTransferabilityMark()) ? "·禁转" : "";

                    Set<String> seenOnBill = collectLineagePriorKeys(
                        ownerBillId, billById, priorKeysByBillId, drawer, acceptor, payee
                    );
                    seenOnBill.add(endorser.key);
                    boolean isBackEndorse = seenOnBill.contains(endorsee.key)
                        && !endorser.key.equals(endorsee.key);
                    seenOnBill.add(endorsee.key);

                    boolean crossChannel = notBlank(endorsee.channelCode)
                        && notBlank(endorser.channelCode)
                        && !endorsee.channelCode.equals(endorser.channelCode);
                    if (isBackEndorse) {
                        riskBadges.add("存在回头背书");
                    }
                    st.title = "背书转让 " + seqTag + nonTransfer;
                    st.edgeLabel = "背书 " + seqTag + nonTransfer;
                    st.party = endorsee;
                    st.roleLabel = "被背书人";
                    if (isBackEndorse) {
                        st.semanticBadge = endorsee.key.equals(drawer.key)
                            ? "↺ 回头背书(出票人)"
                            : endorsee.key.equals(acceptor.key)
                                ? "↺ 回头背书(承兑人)"
                                : endorsee.key.equals(payee.key)
                                    ? "↺ 回头背书(收款人)"
                                    : "↺ 前手回头背书";
                        st.semanticTone = "red";
                    } else if (crossChannel) {
                        st.semanticBadge = "跨渠道 " + endorsee.channelCode;
                        st.semanticTone = "blue";
                    } else if ("EM01".equalsIgnoreCase(e.getTransferabilityMark())) {
                        st.semanticBadge = "不得转让";
                        st.semanticTone = "amber";
                    }
                    st.detail = endorser.name + " 背书转让给 " + endorsee.name
                        + "（CNY " + formatPlainAmount(e.getEndorsementAmount())
                        + "，状态：" + firstNonBlank(e.getApplicationStatus(), "-")
                        + (isBackEndorse ? "，检测到回头背书（《票据法》第69条提示追索权受限）" : "")
                        + ("EM01".equalsIgnoreCase(e.getTransferabilityMark()) ? "，标注不得转让" : "") + "）。";
                }
                addStep(stepsByBillId, ownerBillId, st);
            }
        }

        // 6.2 票据质押（sim_pledge）
        Map<Long, PledgeRecord> pledgeById = new HashMap<Long, PledgeRecord>();
        List<PledgeRecord> pledges = graphTraceMapper.findPledgesByPackageNo(packageNo);
        if (pledges != null) {
            for (PledgeRecord p : pledges) {
                pledgeById.put(p.getId(), p);
                Long ownerBillId = resolveOwningBillId(
                    p.getBusinessCaseId(),
                    p.getBillId(),
                    p.getSubrange(),
                    splitChildByCaseId,
                    billById,
                    billBySubrange,
                    anchor.getId()
                );
                boolean canceledOrRejected = isCanceledOrRejected(p.getApplicationStatus());
                boolean createdSplit = p.getBusinessCaseId() != null
                    && splitChildByCaseId.containsKey(p.getBusinessCaseId());

                PartyInfo pledgor = resolveParty(
                    dir,
                    p.getPledgorParticipantIdentifier(),
                    p.getPledgorParticipantCode(),
                    null,
                    p.getPledgorChannelCode(),
                    "ENTERPRISE",
                    observedChannels
                );
                PartyInfo pledgee = resolveParty(
                    dir,
                    p.getPledgeeParticipantIdentifier(),
                    p.getPledgeeParticipantCode(),
                    null,
                    p.getPledgeeChannelCode(),
                    "BANK",
                    observedChannels
                );

                FlowStep st = new FlowStep();
                st.id = "PLDG-" + p.getId();
                st.seq = ++seqCounter;
                st.billId = ownerBillId;
                st.businessCaseId = p.getBusinessCaseId();
                st.messageInstanceId = p.getApplicationMessageInstanceId();
                st.category = "PLEDGE";
                st.messageCode = "NES.009";
                st.faceAmount = p.getPledgeAmount();
                st.status = p.getApplicationStatus();
                st.occurredTime = caseTimeMap.get(p.getBusinessCaseId());
                st.fromParty = pledgor;

                if (canceledOrRejected && createdSplit) {
                    st.splitRetained = true;
                    st.dashed = true;
                    st.title = "质押拆出(撤回/拒签保留)";
                    st.edgeLabel = "拆包质押(撤回)";
                    st.party = pledgor;
                    st.roleLabel = "保留原持票人";
                    st.semanticBadge = "撤回保留";
                    st.semanticTone = "amber";
                    st.detail = "质押申请拆出子区间后撤回/拒签，子区间保留由 " + pledgor.name + " 持有。";
                } else if (canceledOrRejected) {
                    st.voidedAttempt = true;
                    st.dashed = true;
                    st.title = "票据质押(未生效)";
                    st.edgeLabel = "质押(未生效)";
                    st.party = pledgee;
                    st.roleLabel = "质权人";
                    st.semanticBadge = "已撤回/拒签";
                    st.semanticTone = "gray";
                    st.detail = "向 " + pledgee.name + " 发起的质押申请未生效（状态："
                        + firstNonBlank(p.getApplicationStatus(), "-") + "）。";
                } else {
                    boolean released = p.getReleasedAt() != null
                        || "RELEASED".equalsIgnoreCase(p.getApplicationStatus());
                    if (!released) {
                        riskBadges.add("含质押锁定");
                    }
                    st.title = createdSplit ? "拆包质押" : "票据质押";
                    st.edgeLabel = createdSplit ? "拆包质押" : "质押生效";
                    st.party = pledgee;
                    st.roleLabel = "质权人";
                    if (pledgee.key.equals(drawer.key)) {
                        st.semanticBadge = "质权人(↺出票人)";
                        st.semanticTone = "indigo";
                    } else {
                        st.semanticBadge = released ? "质押(已解押)" : "质押锁定";
                        st.semanticTone = "indigo";
                    }
                    st.detail = pledgor.name + " 将票据质押给 " + pledgee.name
                        + "（CNY " + formatPlainAmount(p.getPledgeAmount())
                        + "，" + (released ? "后续已解质押" : "当前处于质押生效状态") + "）。";
                }
                addStep(stepsByBillId, ownerBillId, st);
            }
        }

        // 6.3 解质押（sim_pledge_release）
        List<Map<String, Object>> pledgeReleases = graphTraceMapper.findPledgeReleasesByPackageNo(packageNo);
        if (pledgeReleases != null) {
            for (Map<String, Object> pr : pledgeReleases) {
                Long prId = toLong(rowValue(pr, "id"));
                Long caseId = toLong(rowValue(pr, "business_case_id"));
                Long pledgeId = toLong(rowValue(pr, "pledge_id"));
                String prSubrange = toText(rowValue(pr, "subrange"));
                BigDecimal relAmt = toBigDecimal(rowValue(pr, "release_amount"));
                String relStatus = toText(rowValue(pr, "release_status"));
                PledgeRecord parentPledge = pledgeId != null ? pledgeById.get(pledgeId) : null;
                Long fallbackBillId = parentPledge != null && parentPledge.getBillId() != null
                    ? parentPledge.getBillId()
                    : anchor.getId();
                Long ownerBillId = resolveOwningBillId(
                    caseId,
                    null,
                    prSubrange,
                    splitChildByCaseId,
                    billById,
                    billBySubrange,
                    fallbackBillId
                );

                boolean canceledOrRejected = isCanceledOrRejected(relStatus);
                boolean createdSplit = caseId != null && splitChildByCaseId.containsKey(caseId);

                // 解质押后票据回到原出质人
                PartyInfo receiver = parentPledge != null
                    ? resolveParty(
                        dir,
                        parentPledge.getPledgorParticipantIdentifier(),
                        parentPledge.getPledgorParticipantCode(),
                        null,
                        parentPledge.getPledgorChannelCode(),
                        "ENTERPRISE",
                        observedChannels
                    )
                    : resolveParty(
                        dir,
                        toText(rowValue(pr, "applicant_participant_identifier")),
                        toText(rowValue(pr, "applicant_participant_code")),
                        null,
                        toText(rowValue(pr, "applicant_channel_code")),
                        "ENTERPRISE",
                        observedChannels
                    );

                FlowStep st = new FlowStep();
                st.id = "PREL-" + prId;
                st.seq = ++seqCounter;
                st.billId = ownerBillId;
                st.businessCaseId = caseId;
                st.messageInstanceId = toLong(rowValue(pr, "application_message_instance_id"));
                st.category = "PLEDGE_RELEASE";
                st.messageCode = "NES.010";
                st.faceAmount = relAmt;
                st.status = relStatus;
                st.occurredTime = firstDateTime(caseTimeMap.get(caseId), toLocalDateTime(rowValue(pr, "created_at")));
                st.party = receiver;

                if (canceledOrRejected && !createdSplit) {
                    st.voidedAttempt = true;
                    st.dashed = true;
                    st.title = "解质押(未生效)";
                    st.edgeLabel = "解质押(未生效)";
                    st.roleLabel = "出质人";
                    st.semanticBadge = "已撤回/拒签";
                    st.semanticTone = "gray";
                    st.detail = "解质押申请未生效（状态：" + firstNonBlank(relStatus, "-") + "）。";
                } else {
                    st.title = createdSplit ? "部分解质押" : "解除质押";
                    st.edgeLabel = createdSplit ? "部分解质押" : "解除质押";
                    st.roleLabel = "解押恢复持票";
                    st.semanticBadge = createdSplit ? "部分解押回流" : "已解押";
                    st.semanticTone = "teal";
                    if (canceledOrRejected) {
                        st.splitRetained = true;
                        st.dashed = true;
                        st.semanticBadge = "撤回保留";
                        st.semanticTone = "amber";
                    }
                    st.detail = (createdSplit ? "对质押票据发起部分解质押并切出子区间" : "解除票据质押锁定")
                        + "（CNY " + formatPlainAmount(relAmt) + "），恢复由 " + receiver.name + " 持票可流通。";
                }
                addStep(stepsByBillId, ownerBillId, st);
            }
        }

        // 6.4 票据贴现（sim_discount）
        Map<Long, DiscountRecord> discountById = new HashMap<Long, DiscountRecord>();
        List<DiscountRecord> discounts = graphTraceMapper.findDiscountsByPackageNo(packageNo);
        if (discounts != null) {
            for (DiscountRecord d : discounts) {
                discountById.put(d.getId(), d);
                Long ownerBillId = resolveOwningBillId(
                    d.getBusinessCaseId(),
                    d.getBillId(),
                    d.getSubrange(),
                    splitChildByCaseId,
                    billById,
                    billBySubrange,
                    anchor.getId()
                );
                boolean canceledOrRejected = isCanceledOrRejected(d.getBusinessStatus());
                boolean createdSplit = d.getBusinessCaseId() != null
                    && splitChildByCaseId.containsKey(d.getBusinessCaseId());

                PartyInfo applicant = resolveParty(
                    dir,
                    d.getApplicantParticipantIdentifier(),
                    d.getApplicantParticipantCode(),
                    null,
                    d.getApplicantChannelCode(),
                    "ENTERPRISE",
                    observedChannels
                );
                PartyInfo investor = resolveParty(
                    dir,
                    d.getInvestorParticipantIdentifier(),
                    d.getInvestorParticipantCode(),
                    null,
                    d.getInvestorChannelCode(),
                    "BANK",
                    observedChannels
                );
                boolean isDvp = "ST01".equalsIgnoreCase(d.getSettlementMode());
                boolean isRepoDiscount = "RM01".equalsIgnoreCase(d.getBusinessCategory());
                String rateText = formatRate(d.getDiscountRate());

                FlowStep st = new FlowStep();
                st.id = "DISC-" + d.getId();
                st.seq = ++seqCounter;
                st.billId = ownerBillId;
                st.businessCaseId = d.getBusinessCaseId();
                st.messageInstanceId = d.getApplicationMessageInstanceId();
                st.category = "DISCOUNT";
                st.messageCode = "NES.007";
                st.faceAmount = d.getDiscountAmount();
                st.settlementAmount = d.getSettlementAmount();
                st.rateText = rateText;
                st.settlementMode = d.getSettlementMode();
                st.dvp = isDvp;
                st.status = d.getBusinessStatus();
                st.occurredTime = firstDateTime(caseTimeMap.get(d.getBusinessCaseId()), d.getCreatedAt());
                st.fromParty = applicant;

                if (canceledOrRejected && createdSplit) {
                    st.splitRetained = true;
                    st.dashed = true;
                    st.title = "贴现拆出(撤回/拒签保留)";
                    st.edgeLabel = "拆包贴现(撤回)";
                    st.party = applicant;
                    st.roleLabel = "保留原持票人";
                    st.semanticBadge = "撤回保留";
                    st.semanticTone = "amber";
                    st.detail = "贴现申请拆出子区间后撤回/拒签，子区间保留由 " + applicant.name + " 持有。";
                } else if (canceledOrRejected) {
                    st.voidedAttempt = true;
                    st.dashed = true;
                    st.title = (isRepoDiscount ? "回购贴现" : "买断贴现") + "(未生效)";
                    st.edgeLabel = "贴现(未生效)";
                    st.party = investor;
                    st.roleLabel = "贴入行";
                    st.semanticBadge = "已撤回/拒签";
                    st.semanticTone = "gray";
                    st.detail = "向 " + investor.name + " 发起贴现申请未生效（状态："
                        + firstNonBlank(d.getBusinessStatus(), "-") + "）。";
                } else {
                    tradeCount++;
                    if (isDvp) {
                        dvpCount++;
                    }
                    st.title = isRepoDiscount ? "回购式贴现" : "买断式贴现";
                    st.edgeLabel = (isRepoDiscount ? "回购贴现" : "买断贴现")
                        + (notBlank(rateText) ? " " + rateText : "");
                    st.party = investor;
                    st.roleLabel = "贴入行";
                    st.dvpText = d.getSettlementAmount() != null
                        ? (isDvp ? "⇄ DVP " : "FOP 实付 ") + shortWan(d.getSettlementAmount())
                        : null;
                    BillRecord ownerBill = billById.get(ownerBillId);
                    if (isRepoDiscount || (ownerBill != null && "待赎回".equals(ownerBill.getCirculationFlag()))) {
                        st.semanticBadge = "贴入行 · 待赎回";
                        st.semanticTone = "amber";
                    } else {
                        st.semanticBadge = "贴入行";
                        st.semanticTone = "blue";
                    }
                    st.detail = applicant.name + " 向 " + investor.name + " 办理"
                        + (isRepoDiscount ? "回购式贴现" : "买断式贴现")
                        + (notBlank(rateText) ? "，贴现利率 " + rateText : "")
                        + (d.getSettlementAmount() != null ? "，实付 CNY " + formatPlainAmount(d.getSettlementAmount()) : "")
                        + (isDvp ? "（ST01 DVP 线上清算）" : "（ST02 FOP 线下清算）") + "。";
                }
                addStep(stepsByBillId, ownerBillId, st);
            }
        }

        // 6.5 贴现赎回（sim_discount_redemption）
        List<Map<String, Object>> redemptions = graphTraceMapper.findDiscountRedemptionsByPackageNo(packageNo);
        if (redemptions != null) {
            for (Map<String, Object> dr : redemptions) {
                Long drId = toLong(rowValue(dr, "id"));
                Long caseId = toLong(rowValue(dr, "business_case_id"));
                Long discountId = toLong(rowValue(dr, "discount_id"));
                String drSubrange = toText(rowValue(dr, "subrange"));
                BigDecimal redAmt = toBigDecimal(rowValue(dr, "redemption_amount"));
                BigDecimal setAmt = toBigDecimal(rowValue(dr, "settlement_amount"));
                String setMode = toText(rowValue(dr, "settlement_mode"));
                String redStatus = toText(rowValue(dr, "redemption_status"));
                DiscountRecord parentDisc = discountId != null ? discountById.get(discountId) : null;
                Long fallbackBillId = parentDisc != null && parentDisc.getBillId() != null
                    ? parentDisc.getBillId()
                    : anchor.getId();
                Long ownerBillId = resolveOwningBillId(
                    caseId,
                    null,
                    drSubrange,
                    splitChildByCaseId,
                    billById,
                    billBySubrange,
                    fallbackBillId
                );

                PartyInfo redeemer = parentDisc != null
                    ? resolveParty(
                        dir,
                        parentDisc.getApplicantParticipantIdentifier(),
                        parentDisc.getApplicantParticipantCode(),
                        null,
                        parentDisc.getApplicantChannelCode(),
                        "ENTERPRISE",
                        observedChannels
                    )
                    : resolveParty(
                        dir,
                        toText(rowValue(dr, "applicant_participant_identifier")),
                        toText(rowValue(dr, "applicant_participant_code")),
                        null,
                        toText(rowValue(dr, "applicant_channel_code")),
                        "ENTERPRISE",
                        observedChannels
                    );

                boolean canceledOrRejected = isCanceledOrRejected(redStatus);
                boolean isDvp = "ST01".equalsIgnoreCase(setMode);
                FlowStep st = new FlowStep();
                st.id = "DRED-" + drId;
                st.seq = ++seqCounter;
                st.billId = ownerBillId;
                st.businessCaseId = caseId;
                st.messageInstanceId = toLong(rowValue(dr, "application_message_instance_id"));
                st.category = "DISCOUNT_REDEMPTION";
                st.messageCode = "NES.008";
                st.faceAmount = redAmt;
                st.settlementAmount = setAmt;
                st.settlementMode = setMode;
                st.dvp = isDvp;
                st.status = redStatus;
                st.occurredTime = firstDateTime(caseTimeMap.get(caseId), toLocalDateTime(rowValue(dr, "created_at")));
                st.party = redeemer;
                if (canceledOrRejected) {
                    st.voidedAttempt = true;
                    st.dashed = true;
                    st.title = "贴现赎回(未生效)";
                    st.edgeLabel = "贴现赎回(未生效)";
                    st.roleLabel = "赎回申请方";
                    st.semanticBadge = "已撤回/拒签";
                    st.semanticTone = "gray";
                } else {
                    if (isDvp) {
                        dvpCount++;
                    }
                    st.title = "贴现赎回";
                    st.edgeLabel = "贴现赎回";
                    st.roleLabel = "原贴出人赎回";
                    st.dvpText = setAmt != null ? (isDvp ? "⇄ DVP " : "FOP ") + shortWan(setAmt) : null;
                    st.semanticBadge = "已赎回";
                    st.semanticTone = "teal";
                }
                st.detail = "回购式贴现赎回（CNY " + formatPlainAmount(redAmt)
                    + (setAmt != null ? "，赎回结算 CNY " + formatPlainAmount(setAmt) : "")
                    + "，状态：" + firstNonBlank(redStatus, "-") + "）。";
                addStep(stepsByBillId, ownerBillId, st);
            }
        }

        // 6.6 二级市场交易成交单（sim_trade_deal + sim_trade_bill）
        List<Map<String, Object>> dealRows = graphTraceMapper.findTradeDealsWithBillByPackageNo(packageNo);
        Set<String> coveredDealIds = new HashSet<String>();
        if (dealRows != null) {
            for (Map<String, Object> row : dealRows) {
                String rowSubrange = toText(rowValue(row, "subrange"));
                String dealId = toText(rowValue(row, "deal_id"));
                if (notBlank(dealId)) {
                    coveredDealIds.add(dealId);
                }
                Long caseId = toLong(rowValue(row, "business_case_id"));
                Long ownerBillId = resolveOwningBillId(
                    caseId,
                    null,
                    rowSubrange,
                    splitChildByCaseId,
                    billById,
                    billBySubrange,
                    anchor.getId()
                );
                String bizType = toText(rowValue(row, "business_type"));
                boolean isRediscount = "RBT01".equalsIgnoreCase(bizType)
                    || "RBT02".equalsIgnoreCase(bizType)
                    || "REDISCOUNT_APPLY".equalsIgnoreCase(toText(rowValue(row, "trade_object_type")));
                String sellerBranch = toText(rowValue(row, "seller_branch"));
                String buyerBranch = toText(rowValue(row, "buyer_branch"));

                PartyInfo seller = resolveParty(dir, null, sellerBranch, null, null, "BANK", observedChannels);
                PartyInfo buyer = resolveParty(
                    dir,
                    null,
                    buyerBranch,
                    isRediscount ? "中国人民银行（再贴现）" : null,
                    null,
                    isRediscount ? "PBOC" : "BANK",
                    observedChannels
                );

                BigDecimal faceAmt = firstBigDecimal(
                    toBigDecimal(rowValue(row, "bill_face_amount")),
                    toBigDecimal(rowValue(row, "deal_amount"))
                );
                BigDecimal setAmt = firstBigDecimal(
                    toBigDecimal(rowValue(row, "bill_settlement_amount")),
                    toBigDecimal(rowValue(row, "deal_settlement_amount"))
                );
                BigDecimal setAmt2 = firstBigDecimal(
                    toBigDecimal(rowValue(row, "bill_second_settlement_amount")),
                    toBigDecimal(rowValue(row, "deal_second_settlement_amount"))
                );
                String setMode = firstNonBlank(toText(rowValue(row, "settlement_mode")), "ST01");
                boolean isDvp = "ST01".equalsIgnoreCase(setMode);
                if (isDvp) {
                    dvpCount++;
                }
                tradeCount++;
                String dealStatus = firstNonBlank(
                    toText(rowValue(row, "deal_status")),
                    toText(rowValue(row, "clearing_status"))
                );
                if (("BT02".equalsIgnoreCase(bizType) || "BT03".equalsIgnoreCase(bizType))
                    && !"MATURED".equalsIgnoreCase(dealStatus)
                    && !"SETTLED".equalsIgnoreCase(dealStatus)) {
                    riskBadges.add("含未到期回购 " + bizType);
                }
                if (isRediscount) {
                    riskBadges.add("已入央行再贴现");
                }

                String bizLabel = TRADE_BIZ_LABELS.getOrDefault(bizType, firstNonBlank(bizType, "票据交易"));
                String rateText = formatRate(toBigDecimal(rowValue(row, "trade_rate")));

                FlowStep st = new FlowStep();
                st.id = "DEAL-" + toLong(rowValue(row, "deal_pk")) + "-" + toLong(rowValue(row, "trade_bill_id"));
                st.seq = ++seqCounter;
                st.billId = ownerBillId;
                st.businessCaseId = caseId;
                st.dealId = dealId;
                st.messageInstanceId = toLong(rowValue(row, "response_message_instance_id"));
                st.category = isRediscount ? "REDISCOUNT" : "TRADE";
                st.messageCode = isRediscount ? "CES.021/023" : "CES.003";
                st.title = bizLabel;
                st.edgeLabel = bizLabel + (notBlank(rateText) ? " " + rateText : "");
                st.party = buyer;
                st.fromParty = seller;
                st.roleLabel = isRediscount ? "人民银行（再贴现）" : "买入/逆回购方";
                st.faceAmount = faceAmt;
                st.settlementAmount = setAmt;
                st.secondSettlementAmount = setAmt2;
                st.rateText = rateText;
                st.settlementMode = setMode;
                st.dvp = isDvp;
                st.dvpText = setAmt != null
                    ? (isDvp ? "⇄ DVP " : "FOP ") + shortWan(setAmt)
                    : null;
                st.status = dealStatus;
                st.occurredTime = firstDateTime(
                    toLocalDateTime(rowValue(row, "deal_created_at")),
                    caseTimeMap.get(caseId)
                );
                st.isFocus = notBlank(focusDealId) && focusDealId.equals(dealId);
                if (isRediscount) {
                    st.semanticBadge = "央行再贴现";
                    st.semanticTone = "red";
                } else if (notBlank(buyer.channelCode)) {
                    st.semanticBadge = "同业成交 · " + buyer.channelCode;
                    st.semanticTone = "blue";
                } else {
                    st.semanticBadge = "同业成交";
                    st.semanticTone = "blue";
                }
                st.detail = seller.name + " 卖出/正回购给 " + buyer.name
                    + " · " + bizLabel + "成交单 " + firstNonBlank(dealId, "-")
                    + (notBlank(rateText) ? "，成交利率 " + rateText : "")
                    + (setAmt != null ? "，首期结算 CNY " + formatPlainAmount(setAmt) : "")
                    + (setAmt2 != null ? "，到期结算 CNY " + formatPlainAmount(setAmt2) : "") + "。";
                addStep(stepsByBillId, ownerBillId, st);
            }
        }

        // 6.7 未生成成交单的再贴现申请（含已退回/作废，默认归入 voidedAttempt 隐藏，可切换展开）
        List<Map<String, Object>> rediscountRows = graphTraceMapper.findRediscountAppliesWithBillByPackageNo(packageNo);
        if (rediscountRows != null) {
            for (Map<String, Object> row : rediscountRows) {
                String dealId = toText(rowValue(row, "deal_id"));
                if (notBlank(dealId) && coveredDealIds.contains(dealId)) {
                    continue;
                }
                String applyStatus = toText(rowValue(row, "apply_status"));
                String rowSubrange = toText(rowValue(row, "subrange"));
                Long caseId = toLong(rowValue(row, "business_case_id"));
                Long ownerBillId = resolveOwningBillId(
                    caseId,
                    null,
                    rowSubrange,
                    splitChildByCaseId,
                    billById,
                    billBySubrange,
                    anchor.getId()
                );
                String bizType = toText(rowValue(row, "business_type"));
                PartyInfo rq = resolveParty(dir, null, toText(rowValue(row, "rq_branch")), null, null, "BANK", observedChannels);
                PartyInfo pboc = resolveParty(dir, null, toText(rowValue(row, "cp_branch")), "中国人民银行（再贴现）", null, "PBOC", observedChannels);

                BigDecimal faceAmt = firstBigDecimal(
                    toBigDecimal(rowValue(row, "bill_face_amount")),
                    toBigDecimal(rowValue(row, "sum_amount"))
                );
                BigDecimal setAmt = firstBigDecimal(
                    toBigDecimal(rowValue(row, "bill_settlement_amount")),
                    toBigDecimal(rowValue(row, "first_settlement_amount"))
                );
                String rateText = formatRate(toBigDecimal(rowValue(row, "trade_rate")));
                String bizLabel = TRADE_BIZ_LABELS.getOrDefault(bizType, "再贴现");
                boolean isVoided = isCanceledOrRejected(applyStatus) || "VOIDED".equalsIgnoreCase(applyStatus);

                FlowStep st = new FlowStep();
                st.id = "RDISC-" + toLong(rowValue(row, "apply_pk")) + "-" + toLong(rowValue(row, "trade_bill_id"));
                st.seq = ++seqCounter;
                st.billId = ownerBillId;
                st.businessCaseId = caseId;
                st.dealId = firstNonBlank(dealId, toText(rowValue(row, "apply_id")));
                st.messageInstanceId = toLong(rowValue(row, "application_message_instance_id"));
                st.category = "REDISCOUNT";
                st.messageCode = "RBT01".equalsIgnoreCase(bizType) ? "CES.022" : "CES.020";
                st.party = pboc;
                st.fromParty = rq;
                st.faceAmount = faceAmt;
                st.settlementAmount = setAmt;
                st.secondSettlementAmount = toBigDecimal(rowValue(row, "second_settlement_amount"));
                st.rateText = rateText;
                st.settlementMode = toText(rowValue(row, "settlement_mode"));
                st.dvp = "ST01".equalsIgnoreCase(st.settlementMode);
                st.status = applyStatus;
                st.occurredTime = firstDateTime(
                    toLocalDateTime(rowValue(row, "apply_created_at")),
                    caseTimeMap.get(caseId)
                );

                if (isVoided) {
                    st.voidedAttempt = true;
                    st.dashed = true;
                    st.title = bizLabel + "(退回/作废)";
                    st.edgeLabel = "再贴现(退回)";
                    st.roleLabel = "审批未成交";
                    st.semanticBadge = "未生效 · " + firstNonBlank(applyStatus, "VOIDED");
                    st.semanticTone = "gray";
                    st.detail = rq.name + " 发起的" + bizLabel + "申请单 "
                        + firstNonBlank(toText(rowValue(row, "apply_id")), "-")
                        + " 已退回/作废（状态：" + firstNonBlank(applyStatus, "-") + "），票据权属未转移。";
                } else {
                    tradeCount++;
                    riskBadges.add("已入央行再贴现");
                    st.title = bizLabel + "申请";
                    st.edgeLabel = bizLabel;
                    st.roleLabel = "人民银行";
                    st.semanticBadge = firstNonBlank(applyStatus, "审批中");
                    st.semanticTone = "red";
                    st.detail = rq.name + " 向 " + pboc.name + " 提交" + bizLabel + "申请单 "
                        + firstNonBlank(toText(rowValue(row, "apply_id")), "-")
                        + "（状态：" + firstNonBlank(applyStatus, "-") + "）。";
                }
                addStep(stepsByBillId, ownerBillId, st);
            }
        }

        // 6.8 提示付款 / 主动付款（sim_payment）
        List<PaymentRecord> payments = graphTraceMapper.findPaymentsByPackageNo(packageNo);
        if (payments != null) {
            for (PaymentRecord pay : payments) {
                Long ownerBillId = resolveOwningBillId(
                    pay.getBusinessCaseId(),
                    pay.getBillId(),
                    pay.getSubrange(),
                    splitChildByCaseId,
                    billById,
                    billBySubrange,
                    anchor.getId()
                );
                PartyInfo holder = resolveParty(
                    dir,
                    pay.getReceiverSubjectIdentifier(),
                    pay.getReceiverParticipantCode(),
                    pay.getReceiverAccountName(),
                    pay.getReceiverChannelCode(),
                    "ENTERPRISE",
                    observedChannels
                );
                PartyInfo payer = resolveParty(
                    dir,
                    pay.getPayerSubjectIdentifier(),
                    pay.getPayerParticipantCode(),
                    pay.getPayerAccountName(),
                    pay.getPayerChannelCode(),
                    "AC01".equalsIgnoreCase(rootBill.getBillType()) ? "BANK" : "ENTERPRISE",
                    observedChannels
                );
                boolean isCanceled = "CANCELED".equalsIgnoreCase(pay.getPaymentStatus());
                boolean settled = "SETTLED".equalsIgnoreCase(pay.getPaymentStatus())
                    || "SETTLED".equalsIgnoreCase(pay.getClearingStatus())
                    || "COMPLETED".equalsIgnoreCase(pay.getPaymentStatus());
                boolean refused = "REJECTED".equalsIgnoreCase(pay.getPaymentStatus())
                    || "REFUSED".equalsIgnoreCase(pay.getPaymentStatus());
                boolean isDvp = "ST01".equalsIgnoreCase(pay.getSettlementMode());
                boolean isActivePay = "ACTIVE".equalsIgnoreCase(pay.getPaymentType());

                FlowStep st = new FlowStep();
                st.id = "PAY-" + pay.getId();
                st.seq = ++seqCounter;
                st.billId = ownerBillId;
                st.businessCaseId = pay.getBusinessCaseId();
                st.messageInstanceId = pay.getApplicationMessageInstanceId();
                st.category = "PAYMENT";
                st.messageCode = isActivePay ? "NES.015" : "NES.011";
                st.faceAmount = pay.getPaymentAmount();
                st.settlementAmount = settled ? pay.getPaymentAmount() : null;
                st.settlementMode = pay.getSettlementMode();
                st.dvp = isDvp && settled;
                st.status = firstNonBlank(pay.getPaymentStatus(), pay.getClearingStatus());
                st.occurredTime = firstDateTime(
                    caseTimeMap.get(pay.getBusinessCaseId()),
                    pay.getSettlementDate() != null ? pay.getSettlementDate().atStartOfDay() : null
                );
                st.fromParty = holder;
                st.party = payer;
                st.roleLabel = "付款人/承兑人";

                if (isCanceled) {
                    st.voidedAttempt = true;
                    st.dashed = true;
                    st.title = "提示付款(已撤回)";
                    st.edgeLabel = "提示付款(撤回)";
                    st.semanticBadge = "已撤回";
                    st.semanticTone = "gray";
                    st.detail = holder.name + " 发起的提示付款已撤回。";
                } else if (refused) {
                    riskBadges.add("存在提示付款拒付");
                    st.title = "提示付款 · 拒付";
                    st.edgeLabel = "提示付款";
                    st.semanticBadge = "✕ 付款拒付";
                    st.semanticTone = "red";
                    st.detail = holder.name + " 向 " + payer.name + " 提示付款（CNY "
                        + formatPlainAmount(pay.getPaymentAmount()) + "）被拒付（状态："
                        + firstNonBlank(pay.getPaymentStatus(), "REJECTED") + "），持票人可行使追索权。";
                } else if (settled) {
                    if (isDvp) {
                        dvpCount++;
                    }
                    st.title = isActivePay ? "主动付款结清" : "提示付款结清";
                    st.edgeLabel = isActivePay ? "主动付款" : "提示付款";
                    st.dvpText = isDvp ? "⇄ DVP " + shortWan(pay.getPaymentAmount()) : "FOP 结清";
                    st.semanticBadge = "✓ 已结清";
                    st.semanticTone = "green";
                    st.detail = holder.name + " 向 " + payer.name + " 办理"
                        + (isActivePay ? "主动付款" : "提示付款")
                        + "并完成清算（CNY " + formatPlainAmount(pay.getPaymentAmount()) + "），该段票据已结清结束。";
                } else {
                    st.title = isActivePay ? "主动付款处理中" : "提示付款待签收";
                    st.edgeLabel = isActivePay ? "主动付款" : "提示付款";
                    st.semanticBadge = "待付款签收";
                    st.semanticTone = "amber";
                    st.detail = holder.name + " 向 " + payer.name + " 发起提示付款（状态："
                        + firstNonBlank(pay.getPaymentStatus(), "-") + "）。";
                }
                addStep(stepsByBillId, ownerBillId, st);
            }
        }

        // 6.9 追索通知与清偿（sim_recourse）— 显式区分已撤销脏边！
        List<RecourseRecord> recourses = graphTraceMapper.findRecoursesByPackageNo(packageNo);
        if (recourses != null) {
            for (RecourseRecord rec : recourses) {
                Long ownerBillId = resolveOwningBillId(
                    rec.getBusinessCaseId(),
                    rec.getBillId(),
                    rec.getSubrange(),
                    splitChildByCaseId,
                    billById,
                    billBySubrange,
                    anchor.getId()
                );
                PartyInfo recourser = resolveParty(
                    dir,
                    rec.getRecourserIdentifier(),
                    rec.getRecourserParticipantCode(),
                    null,
                    rec.getRecourserChannelCode(),
                    "ENTERPRISE",
                    observedChannels
                );
                PartyInfo recoursee = resolveParty(
                    dir,
                    rec.getRecourseeIdentifier(),
                    rec.getRecourseeParticipantCode(),
                    null,
                    rec.getRecourseeChannelCode(),
                    "ENTERPRISE",
                    observedChannels
                );

                boolean isVoided = isCanceledOrRejected(rec.getRecourseStatus())
                    || "VOIDED".equalsIgnoreCase(rec.getRecourseStatus());
                boolean settled = "SETTLED".equalsIgnoreCase(rec.getRecourseStatus())
                    || "COMPLETED".equalsIgnoreCase(rec.getRecourseStatus());

                FlowStep st = new FlowStep();
                st.id = "REC-" + rec.getId();
                st.seq = ++seqCounter;
                st.billId = ownerBillId;
                st.businessCaseId = rec.getBusinessCaseId();
                st.messageInstanceId = rec.getApplicationMessageInstanceId();
                st.category = "RECOURSE";
                st.messageCode = settled ? "NES.012/013" : "NES.012";
                st.faceAmount = rec.getRecourseAmount();
                st.status = rec.getRecourseStatus();
                st.occurredTime = caseTimeMap.get(rec.getBusinessCaseId());
                st.fromParty = recourser;
                st.party = recoursee;

                if (isVoided) {
                    st.voidedAttempt = true;
                    st.dashed = true;
                    st.title = "追索通知(已撤销)";
                    st.edgeLabel = "追索(已撤销)";
                    st.roleLabel = "被追索人（未生效）";
                    st.semanticBadge = firstNonBlank(rec.getRecourseStatus(), "CANCELED");
                    st.semanticTone = "gray";
                    st.detail = recourser.name + " 向 " + recoursee.name + " 发起的追索通知已撤销/作废（状态："
                        + firstNonBlank(rec.getRecourseStatus(), "-") + "）。";
                } else {
                    riskBadges.add("触发拒付追索");
                    st.title = settled ? "拒付追索清偿" : "发起拒付追索";
                    st.edgeLabel = settled ? "追索清偿" : "追索通知";
                    st.roleLabel = settled ? "清偿受让前手" : "被追索人";
                    st.semanticBadge = settled ? "追索清偿" : "追索中";
                    st.semanticTone = "orange";
                    st.detail = recourser.name + " 向前手 " + recoursee.name + " 发起票据追索（CNY "
                        + formatPlainAmount(rec.getRecourseAmount()) + "，状态："
                        + firstNonBlank(rec.getRecourseStatus(), "-") + "）。";
                }
                addStep(stepsByBillId, ownerBillId, st);
            }
        }

        // 7. 为每张子票内部步骤按时间严格升序排列，并检测同渠道直连行入市桥梁（消除孤岛断链）
        Comparator<FlowStep> stepTimeComparator = new Comparator<FlowStep>() {
            @Override
            public int compare(FlowStep a, FlowStep b) {
                if (a.occurredTime != null && b.occurredTime != null) {
                    int cmp = a.occurredTime.compareTo(b.occurredTime);
                    if (cmp != 0) return cmp;
                } else if (a.occurredTime != null) {
                    return -1;
                } else if (b.occurredTime != null) {
                    return 1;
                }
                if (a.businessCaseId != null && b.businessCaseId != null) {
                    int cmp = Long.compare(a.businessCaseId, b.businessCaseId);
                    if (cmp != 0) return cmp;
                }
                return Integer.compare(a.seq, b.seq);
            }
        };
        for (Map.Entry<Long, List<FlowStep>> entry : stepsByBillId.entrySet()) {
            List<FlowStep> list = entry.getValue();
            Collections.sort(list, stepTimeComparator);
            PartyInfo runningHolder = payee;
            for (FlowStep st : list) {
                if (!st.voidedAttempt && !st.splitRetained) {
                    if (("TRADE".equals(st.category) || "REDISCOUNT".equals(st.category))
                        && st.fromParty != null
                        && runningHolder != null
                        && !st.fromParty.key.equals(runningHolder.key)) {
                        String chTag = notBlank(st.fromParty.channelCode) ? "(" + st.fromParty.channelCode + ")" : "";
                        st.bridgeNote = "经" + st.fromParty.shortName + chTag + "入市";
                    }
                    if (st.party != null && !"PAYMENT".equals(st.category)) {
                        runningHolder = st.party;
                    }
                }
            }
            // 将子票级保证徽标挂在该子票首条有效步骤上
            List<Map<String, Object>> extraGuars = billGuarantees.get(entry.getKey());
            if (extraGuars != null && !extraGuars.isEmpty() && !list.isEmpty()) {
                list.get(0).attachments.addAll(extraGuars);
            }
        }

        // 8. 补充全包级风险徽标与持票统计
        int settledCount = 0;
        for (BillRecord b : packageBills) {
            boolean isSettled = Integer.valueOf(1).equals(b.getSettledFlag())
                || "已结清".equals(b.getBillStatus())
                || "已终止".equals(b.getBillStatus());
            if (isSettled) {
                settledCount++;
                continue;
            }
            if (Integer.valueOf(1).equals(b.getFrozenFlag()) || Integer.valueOf(1).equals(b.getStopPaymentFlag())) {
                riskBadges.add("存在冻结/止付风险");
            }
            if ("已质押".equals(b.getCirculationFlag())) {
                riskBadges.add("含质押锁定");
            }
            if (notBlank(b.getCurrentHolderChannelCode()) && !"000000".equals(b.getCurrentHolderChannelCode())) {
                observedChannels.add(b.getCurrentHolderChannelCode());
            }
        }
        if (settledCount > 0 && settledCount == packageBills.size()) {
            riskBadges.add("已全部结清");
        }
        if (observedChannels.size() > 1) {
            riskBadges.add("跨渠道流转 " + observedChannels.size() + " 家");
        }

        // 9. 构建顶部 DNA 区间联动列表（按区间起点升序）
        List<BillRecord> sortedBills = new ArrayList<BillRecord>(packageBills);
        Collections.sort(sortedBills, rangeComparator);
        long totalUnits = (totalRangeStart != null && totalRangeEnd != null && totalRangeEnd >= totalRangeStart)
            ? (totalRangeEnd - totalRangeStart + 1L)
            : 0L;
        List<Map<String, Object>> segments = new ArrayList<Map<String, Object>>();
        for (BillRecord b : sortedBills) {
            Map<String, Object> seg = new LinkedHashMap<String, Object>();
            seg.put("billId", b.getId());
            seg.put("parentBillId", b.getParentBillId());
            seg.put("rangeStartNo", b.getRangeStartNo());
            seg.put("rangeEndNo", b.getRangeEndNo());
            seg.put("subrangeText", formatSubrange(b.getRangeStartNo(), b.getRangeEndNo()));
            seg.put("rangeShort", shortRange(b.getRangeStartNo(), b.getRangeEndNo()));
            seg.put("faceAmount", b.getFaceAmount());
            seg.put("ratioPercent", computeRatioPercent(b, totalAmount, totalUnits));
            seg.put("billStatus", b.getBillStatus());
            seg.put("circulationFlag", b.getCirculationFlag());
            seg.put("visualCategory", visualCategory(b));
            PartyInfo holder = resolveParty(
                dir,
                b.getCurrentHolderParticipantIdentifier(),
                b.getCurrentHolderParticipantCode(),
                b.getCurrentHolderName(),
                b.getCurrentHolderChannelCode(),
                "ENTERPRISE",
                observedChannels
            );
            seg.put("currentHolderName", holder.name);
            seg.put("currentHolderShortName", holder.shortName);
            seg.put("currentHolderChannelCode", holder.channelCode);
            seg.put("isSelected", b.getId().equals(anchor.getId()));
            seg.put("isRootRemainder", b.getParentBillId() == null && packageBills.size() > 1);
            BusinessCaseRecord sc = splitCaseMap.get(b.getSplitBusinessCaseId());
            seg.put("retainedOnRejectOrCancel", sc != null && isCanceledOrRejected(sc.getBusinessStatus()));
            segments.add(seg);
        }

        // 10. 构建视角 A：当前子票含父代完整血缘的单向线性链（subBillChain）
        Map<String, Object> subBillChain = buildSubBillChain(
            anchor,
            rootBill,
            billById,
            spanByBillId,
            stepsByBillId,
            trunk,
            dir,
            packageBills.size() > 1
        );

        // 11. 构建视角 B：全包分流线性泳道树（packageTree）
        Map<String, Object> packageTree = buildPackageTree(
            rootBill,
            anchor.getId(),
            childrenByParent,
            spanByBillId,
            stepsByBillId,
            dir,
            packageBills.size() > 1
        );

        // 统计当前子票与全包的步骤数和未成交尝试数
        int subVoidedCount = countVoidedInList((List<Map<String, Object>>) subBillChain.get("steps"));
        int pkgVoidedCount = countVoidedInAllBills(stepsByBillId);

        Map<String, Object> summary = new LinkedHashMap<String, Object>();
        summary.put("packageNo", packageNo);
        summary.put("selectedBillId", anchor.getId());
        summary.put("selectedSubrange", formatSubrange(anchor.getRangeStartNo(), anchor.getRangeEndNo()));
        summary.put("selectedRangeShort", shortRange(anchor.getRangeStartNo(), anchor.getRangeEndNo()));
        summary.put("scope", scope);
        summary.put("billType", rootBill.getBillType());
        summary.put("issueDate", rootBill.getIssueDate() != null ? rootBill.getIssueDate().toString() : null);
        summary.put("dueDate", rootBill.getDueDate() != null ? rootBill.getDueDate().toString() : null);
        summary.put("totalAmount", totalAmount);
        summary.put("selectedAmount", anchor.getFaceAmount() != null ? anchor.getFaceAmount() : totalAmount);
        summary.put("subBillCount", packageBills.size());
        summary.put("hasSplits", packageBills.size() > 1);
        summary.put("tradeCount", tradeCount);
        summary.put("dvpCount", dvpCount);
        summary.put("subVoidedAttemptCount", subVoidedCount);
        summary.put("packageVoidedAttemptCount", pkgVoidedCount);
        summary.put("focusDealId", focusDealId);
        summary.put("riskBadges", new ArrayList<String>(riskBadges));

        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("summary", summary);
        result.put("trunk", trunk);
        result.put("segments", segments);
        result.put("subBillChain", subBillChain);
        result.put("packageTree", packageTree);
        return result;
    }

    private List<Map<String, Object>> buildTrunkSteps(
        BillRecord rootBill,
        PartyInfo drawer,
        PartyInfo acceptor,
        PartyInfo payee,
        BigDecimal totalAmount,
        String fullRangeShort,
        String fullRangeText,
        EventRef issueRef,
        EventRef acceptRef,
        EventRef collectRef,
        List<Map<String, Object>> issueGuarantees,
        List<Map<String, Object>> acceptGuarantees
    ) {
        List<Map<String, Object>> trunk = new ArrayList<Map<String, Object>>();
        String issueTime = issueRef != null && issueRef.time != null
            ? issueRef.time.format(TS_FMT)
            : (rootBill.getIssueDate() != null ? rootBill.getIssueDate().toString() : null);

        Map<String, Object> s1 = new LinkedHashMap<String, Object>();
        s1.put("id", "TRUNK-ISSUE");
        s1.put("stepNo", "01");
        s1.put("phase", "ANCESTOR");
        s1.put("category", "ISSUE");
        s1.put("title", "出票登记");
        s1.put("edgeLabel", null);
        s1.put("messageCode", "NES.001");
        s1.put("partyName", drawer.name);
        s1.put("partyShortName", drawer.shortName);
        s1.put("partyType", drawer.partyType);
        s1.put("roleLabel", "出票人");
        s1.put("channelCode", drawer.channelCode);
        s1.put("subrangeText", fullRangeText);
        s1.put("rangeShort", fullRangeShort);
        s1.put("faceAmount", totalAmount);
        s1.put("status", "COMPLETED");
        s1.put("occurredAt", issueTime);
        s1.put("billId", rootBill.getId());
        s1.put("businessCaseId", issueRef != null ? issueRef.businessCaseId : null);
        s1.put("messageInstanceId", issueRef != null ? issueRef.messageInstanceId : null);
        s1.put("dashed", false);
        s1.put("voidedAttempt", false);
        s1.put("attachments", issueGuarantees);
        s1.put(
            "detail",
            drawer.name + " 开立 " + ("AC01".equalsIgnoreCase(rootBill.getBillType()) ? "AC01 银行承兑汇票" : "AC02 商业承兑汇票")
                + " 整包（区间 " + fullRangeShort + "，票面 CNY " + formatPlainAmount(totalAmount) + "）。"
        );
        trunk.add(s1);

        boolean accepted = acceptRef != null && "ACCEPTANCE_ACCEPTED".equals(acceptRef.eventType)
            || !"已出票".equals(rootBill.getBillStatus());
        Map<String, Object> s2 = new LinkedHashMap<String, Object>();
        s2.put("id", "TRUNK-ACCEPT");
        s2.put("stepNo", "02");
        s2.put("phase", "ANCESTOR");
        s2.put("category", "ISSUE");
        s2.put("title", accepted ? "承兑签收" : "待提示承兑");
        s2.put("edgeLabel", "提示承兑");
        s2.put("messageCode", "NES.002");
        s2.put("partyName", acceptor.name);
        s2.put("partyShortName", acceptor.shortName);
        s2.put("partyType", acceptor.partyType);
        s2.put("roleLabel", "承兑人");
        s2.put("channelCode", acceptor.channelCode);
        s2.put("subrangeText", fullRangeText);
        s2.put("rangeShort", fullRangeShort);
        s2.put("faceAmount", totalAmount);
        s2.put("status", accepted ? "COMPLETED" : "PENDING");
        s2.put("occurredAt", acceptRef != null && acceptRef.time != null ? acceptRef.time.format(TS_FMT) : issueTime);
        s2.put("billId", rootBill.getId());
        s2.put("businessCaseId", acceptRef != null ? acceptRef.businessCaseId : null);
        s2.put("messageInstanceId", acceptRef != null ? acceptRef.messageInstanceId : null);
        s2.put("dashed", !accepted);
        s2.put("voidedAttempt", false);
        s2.put("attachments", acceptGuarantees);
        s2.put(
            "detail",
            acceptor.name + (accepted ? " 完成承兑签收" : " 尚未完成承兑签收")
                + "（" + firstNonBlank(rootBill.getBillType(), "AC01") + "）"
                + (!acceptGuarantees.isEmpty() ? "，已挂载 " + acceptGuarantees.size() + " 项保证增信。" : "。")
        );
        trunk.add(s2);

        boolean collected = collectRef != null && "COLLECTION_ACCEPTED".equals(collectRef.eventType)
            || (!"已出票".equals(rootBill.getBillStatus()) && !"已承兑".equals(rootBill.getBillStatus()));
        Map<String, Object> s3 = new LinkedHashMap<String, Object>();
        s3.put("id", "TRUNK-COLLECT");
        s3.put("stepNo", "03");
        s3.put("phase", "ANCESTOR");
        s3.put("category", "ISSUE");
        s3.put("title", collected ? "收票签收" : "待提示收票");
        s3.put("edgeLabel", "交付收票");
        s3.put("messageCode", "NES.003");
        s3.put("partyName", payee.name);
        s3.put("partyShortName", payee.shortName);
        s3.put("partyType", payee.partyType);
        s3.put("roleLabel", "首手收款人");
        s3.put("channelCode", payee.channelCode);
        s3.put("subrangeText", fullRangeText);
        s3.put("rangeShort", fullRangeShort);
        s3.put("faceAmount", totalAmount);
        s3.put("status", collected ? "COMPLETED" : "PENDING");
        s3.put("occurredAt", collectRef != null && collectRef.time != null ? collectRef.time.format(TS_FMT) : issueTime);
        s3.put("billId", rootBill.getId());
        s3.put("businessCaseId", collectRef != null ? collectRef.businessCaseId : null);
        s3.put("messageInstanceId", collectRef != null ? collectRef.messageInstanceId : null);
        s3.put("dashed", !collected);
        s3.put("voidedAttempt", false);
        s3.put("attachments", Collections.emptyList());
        s3.put(
            "detail",
            "首手收款人 " + payee.name + (collected ? " 完成收票签收，票据正式进入流通阶段。" : " 尚未完成收票签收。")
        );
        trunk.add(s3);

        return trunk;
    }

    private Map<String, Object> buildSubBillChain(
        BillRecord anchor,
        BillRecord rootBill,
        Map<Long, BillRecord> billById,
        Map<Long, SubtreeSpan> spanByBillId,
        Map<Long, List<FlowStep>> stepsByBillId,
        List<Map<String, Object>> trunk,
        PartyDirectory dir,
        boolean hasSplits
    ) {
        // 1. 沿 parentBillId 向上回溯完整血缘链 [root, ..., parent, anchor]
        List<BillRecord> lineage = new ArrayList<BillRecord>();
        Set<Long> visited = new HashSet<Long>();
        BillRecord cursor = anchor;
        while (cursor != null && visited.add(cursor.getId())) {
            lineage.add(cursor);
            Long pid = cursor.getParentBillId();
            cursor = (pid != null && billById.containsKey(pid)) ? billById.get(pid) : null;
        }
        Collections.reverse(lineage);
        if (lineage.isEmpty() || !lineage.get(0).getId().equals(rootBill.getId())) {
            if (!visited.contains(rootBill.getId())) {
                lineage.add(0, rootBill);
            }
        }

        List<Long> ancestorBillIds = new ArrayList<Long>();
        List<String> ancestorNames = new ArrayList<String>();
        for (BillRecord b : lineage) {
            ancestorBillIds.add(b.getId());
            if (b.getId().equals(rootBill.getId())) {
                ancestorNames.add("整包 #" + b.getId());
            } else if (b.getId().equals(anchor.getId())) {
                ancestorNames.add("本票 #" + b.getId());
            } else {
                ancestorNames.add("父子票 #" + b.getId());
            }
        }

        List<Map<String, Object>> steps = new ArrayList<Map<String, Object>>();
        int stepCounter = 0;

        // 2. 放入共享签发主干（单票未拆时全部归属 CURRENT，有拆包时归属 ANCESTOR）
        for (Map<String, Object> t : trunk) {
            Map<String, Object> copy = new LinkedHashMap<String, Object>(t);
            copy.put("phase", hasSplits ? "ANCESTOR" : "CURRENT");
            stepCounter++;
            copy.put("stepNo", String.format("%02d", stepCounter));
            steps.add(copy);
        }

        // 3. 依次加入每个父代在拆出下一代之前经历的步骤
        for (int i = 0; i < lineage.size() - 1; i++) {
            BillRecord anc = lineage.get(i);
            BillRecord nextChild = lineage.get(i + 1);
            List<FlowStep> ancSteps = stepsByBillId.get(anc.getId());
            if (ancSteps == null || ancSteps.isEmpty()) {
                continue;
            }
            LocalDateTime cutoffTime = nextChild.getCreatedAt();
            Long cutoffCaseId = nextChild.getSplitBusinessCaseId();
            SubtreeSpan ancSpan = spanByBillId.get(anc.getId());

            for (FlowStep st : ancSteps) {
                if (st.voidedAttempt) {
                    continue; // 父代上的未成交尝试不污染当前子票主链
                }
                boolean beforeChildSplit = isStepAtOrBeforeSplit(st, anc, cutoffTime, cutoffCaseId);
                if (!beforeChildSplit) {
                    continue;
                }
                stepCounter++;
                Map<String, Object> m = st.toMap(
                    String.format("%02d", stepCounter),
                    "ANCESTOR",
                    ancSpan != null ? ancSpan.rangeShort() : shortRange(anc.getRangeStartNo(), anc.getRangeEndNo()),
                    ancSpan != null ? ancSpan.rangeText() : formatSubrange(anc.getRangeStartNo(), anc.getRangeEndNo())
                );
                if (anc.getSplitBusinessCaseId() != null && anc.getSplitBusinessCaseId().equals(st.businessCaseId)) {
                    m.put("edgeLabel", "拆出 #" + anc.getId() + " · " + shortWan(st.faceAmount));
                }
                steps.add(m);
            }
        }

        // 4. 加入当前子票（anchor）自身的全部步骤（包含拆出保留与可开关的未成交尝试）
        List<FlowStep> ownSteps = stepsByBillId.get(anchor.getId());
        String anchorRangeShort = shortRange(anchor.getRangeStartNo(), anchor.getRangeEndNo());
        String anchorRangeText = formatSubrange(anchor.getRangeStartNo(), anchor.getRangeEndNo());
        if (ownSteps != null) {
            for (FlowStep st : ownSteps) {
                stepCounter++;
                Map<String, Object> m = st.toMap(
                    String.format("%02d", stepCounter),
                    "CURRENT",
                    anchorRangeShort,
                    anchorRangeText
                );
                if (anchor.getSplitBusinessCaseId() != null && anchor.getSplitBusinessCaseId().equals(st.businessCaseId)) {
                    m.put("edgeLabel", "拆出本票 #" + anchor.getId() + " · " + shortWan(anchor.getFaceAmount()));
                }
                steps.add(m);
            }
        }

        // 5. 追加最右侧「终态 / 当前持票状态」锚点卡片，让每张子票都有清晰落点
        PartyInfo currentHolder = resolveParty(
            dir,
            anchor.getCurrentHolderParticipantIdentifier(),
            anchor.getCurrentHolderParticipantCode(),
            anchor.getCurrentHolderName(),
            anchor.getCurrentHolderChannelCode(),
            "ENTERPRISE",
            new HashSet<String>()
        );
        boolean isSettled = Integer.valueOf(1).equals(anchor.getSettledFlag())
            || "已结清".equals(anchor.getBillStatus())
            || "已终止".equals(anchor.getBillStatus());
        String visualCat = visualCategory(anchor);

        Map<String, Object> terminal = new LinkedHashMap<String, Object>();
        terminal.put("id", "TERMINAL-" + anchor.getId());
        terminal.put("stepNo", "终态");
        terminal.put("phase", "CURRENT");
        terminal.put("category", "TERMINAL");
        terminal.put("title", isSettled ? "票据已结清" : "当前持票状态");
        terminal.put("edgeLabel", isSettled ? "生命周期结束" : "当前归属");
        terminal.put("messageCode", firstNonBlank(anchor.getCirculationFlag(), anchor.getBillStatus(), "-"));
        terminal.put("partyName", currentHolder.name);
        terminal.put("partyShortName", currentHolder.shortName);
        terminal.put("partyType", currentHolder.partyType);
        terminal.put("roleLabel", isSettled ? "最终状态" : "当前持票人");
        terminal.put("channelCode", currentHolder.channelCode);
        terminal.put(
            "semanticBadge",
            firstNonBlank(anchor.getBillStatus(), "-") + " · " + firstNonBlank(anchor.getCirculationFlag(), "-")
        );
        terminal.put("semanticTone", toneForVisualCategory(visualCat));
        terminal.put("subrangeText", anchorRangeText);
        terminal.put("rangeShort", anchorRangeShort);
        terminal.put("faceAmount", anchor.getFaceAmount());
        terminal.put("status", anchor.getBillStatus());
        terminal.put("occurredAt", anchor.getUpdatedAt() != null ? anchor.getUpdatedAt().format(TS_FMT) : "当前最新");
        terminal.put("billId", anchor.getId());
        terminal.put("dashed", false);
        terminal.put("voidedAttempt", false);
        terminal.put("isTerminal", true);
        terminal.put("visualCategory", visualCat);
        terminal.put("attachments", Collections.emptyList());
        terminal.put(
            "detail",
            "子票 #" + anchor.getId() + "（区间 " + anchorRangeShort
                + "，票面 CNY " + formatPlainAmount(anchor.getFaceAmount())
                + "）当前持票人：" + currentHolder.name
                + (notBlank(currentHolder.channelCode) ? "（渠道 " + currentHolder.channelCode + "）" : "")
                + "，业务状态：" + firstNonBlank(anchor.getBillStatus(), "-")
                + "，流通状态：" + firstNonBlank(anchor.getCirculationFlag(), "-") + "。"
        );
        steps.add(terminal);

        Map<String, Object> chain = new LinkedHashMap<String, Object>();
        chain.put("targetBillId", anchor.getId());
        chain.put("ancestorBillIds", ancestorBillIds);
        chain.put("ancestorSummary", String.join(" → ", ancestorNames));
        chain.put("hasAncestorSteps", hasSplits);
        chain.put("steps", steps);
        return chain;
    }

    private Map<String, Object> buildPackageTree(
        BillRecord rootBill,
        Long targetBillId,
        Map<Long, List<BillRecord>> childrenByParent,
        Map<Long, SubtreeSpan> spanByBillId,
        Map<Long, List<FlowStep>> stepsByBillId,
        PartyDirectory dir,
        boolean hasSplits
    ) {
        List<Map<String, Object>> branches = new ArrayList<Map<String, Object>>();
        Set<Long> visited = new HashSet<Long>();

        if (!hasSplits) {
            branches.add(
                buildLeafBranch(
                    rootBill,
                    targetBillId,
                    stepsByBillId.get(rootBill.getId()),
                    dir,
                    false
                )
            );
        } else {
            visited.add(rootBill.getId());
            List<BillRecord> rootChildren = childrenByParent.get(rootBill.getId());
            if (rootChildren != null) {
                for (BillRecord child : rootChildren) {
                    branches.add(
                        buildBranchNode(
                            child,
                            targetBillId,
                            childrenByParent,
                            spanByBillId,
                            stepsByBillId,
                            dir,
                            visited
                        )
                    );
                }
            }
            // 原包高位剩余区间放在最后一条泳道
            List<FlowStep> rootRemSteps = filterRemainderSteps(
                rootBill,
                stepsByBillId.get(rootBill.getId()),
                rootChildren
            );
            branches.add(buildLeafBranch(rootBill, targetBillId, rootRemSteps, dir, true));
        }

        Map<String, Object> tree = new LinkedHashMap<String, Object>();
        tree.put("rootBillId", rootBill.getId());
        tree.put("hasSplits", hasSplits);
        tree.put("branches", branches);
        return tree;
    }

    private Map<String, Object> buildBranchNode(
        BillRecord bill,
        Long targetBillId,
        Map<Long, List<BillRecord>> childrenByParent,
        Map<Long, SubtreeSpan> spanByBillId,
        Map<Long, List<FlowStep>> stepsByBillId,
        PartyDirectory dir,
        Set<Long> visited
    ) {
        if (!visited.add(bill.getId())) {
            return buildLeafBranch(bill, targetBillId, stepsByBillId.get(bill.getId()), dir, false);
        }
        List<BillRecord> directChildren = childrenByParent.get(bill.getId());
        if (directChildren == null || directChildren.isEmpty()) {
            return buildLeafBranch(bill, targetBillId, stepsByBillId.get(bill.getId()), dir, false);
        }

        // 存在二次拆包：拆出公共前缀步骤 + 子泳道 + 自身剩余泳道
        List<FlowStep> allOwn = stepsByBillId.get(bill.getId());
        List<FlowStep> prefixSteps = new ArrayList<FlowStep>();
        List<FlowStep> remainderSteps = new ArrayList<FlowStep>();
        LocalDateTime earliestChildTime = earliestChildCreatedAt(directChildren);
        Long earliestChildCase = earliestChildSplitCaseId(directChildren);

        if (allOwn != null) {
            for (FlowStep st : allOwn) {
                if (!st.voidedAttempt && isStepAtOrBeforeSplit(st, bill, earliestChildTime, earliestChildCase)) {
                    prefixSteps.add(st);
                } else {
                    remainderSteps.add(st);
                }
            }
        }

        List<Map<String, Object>> childBranches = new ArrayList<Map<String, Object>>();
        List<Long> coveredBillIds = new ArrayList<Long>();
        boolean containsTarget = bill.getId().equals(targetBillId);

        for (BillRecord child : directChildren) {
            Map<String, Object> cb = buildBranchNode(
                child,
                targetBillId,
                childrenByParent,
                spanByBillId,
                stepsByBillId,
                dir,
                visited
            );
            childBranches.add(cb);
            @SuppressWarnings("unchecked")
            List<Long> cids = (List<Long>) cb.get("billIds");
            if (cids != null) {
                coveredBillIds.addAll(cids);
            }
            if (Boolean.TRUE.equals(cb.get("containsTarget"))) {
                containsTarget = true;
            }
        }

        Map<String, Object> remLeaf = buildLeafBranch(bill, targetBillId, remainderSteps, dir, true);
        childBranches.add(remLeaf);
        coveredBillIds.add(bill.getId());

        SubtreeSpan span = spanByBillId.get(bill.getId());
        String spanShort = span != null ? span.rangeShort() : shortRange(bill.getRangeStartNo(), bill.getRangeEndNo());
        String spanText = span != null ? span.rangeText() : formatSubrange(bill.getRangeStartNo(), bill.getRangeEndNo());

        List<Map<String, Object>> prefixMaps = new ArrayList<Map<String, Object>>();
        int idx = 0;
        for (FlowStep st : prefixSteps) {
            prefixMaps.add(st.toMap(String.valueOf(++idx), "GROUP", spanShort, spanText));
        }

        Map<String, Object> group = new LinkedHashMap<String, Object>();
        group.put("branchId", "GRP-" + bill.getId());
        group.put("billId", bill.getId());
        group.put("billIds", coveredBillIds);
        group.put("rangeStartNo", span != null ? span.minStart : bill.getRangeStartNo());
        group.put("rangeEndNo", span != null ? span.maxEnd : bill.getRangeEndNo());
        group.put("rangeShort", spanShort);
        group.put("faceAmount", span != null ? span.totalAmount : bill.getFaceAmount());
        group.put("visualCategory", visualCategory(bill));
        group.put("statusLabel", "二次拆包分支（" + coveredBillIds.size() + "段）");
        group.put("isGroup", true);
        group.put("isTarget", bill.getId().equals(targetBillId));
        group.put("containsTarget", containsTarget);
        group.put("steps", prefixMaps);
        group.put("children", childBranches);
        return group;
    }

    private Map<String, Object> buildLeafBranch(
        BillRecord bill,
        Long targetBillId,
        List<FlowStep> rawSteps,
        PartyDirectory dir,
        boolean isRemainder
    ) {
        String rShort = shortRange(bill.getRangeStartNo(), bill.getRangeEndNo());
        String rText = formatSubrange(bill.getRangeStartNo(), bill.getRangeEndNo());
        PartyInfo holder = resolveParty(
            dir,
            bill.getCurrentHolderParticipantIdentifier(),
            bill.getCurrentHolderParticipantCode(),
            bill.getCurrentHolderName(),
            bill.getCurrentHolderChannelCode(),
            "ENTERPRISE",
            new HashSet<String>()
        );
        String visualCat = visualCategory(bill);

        List<Map<String, Object>> stepMaps = new ArrayList<Map<String, Object>>();
        int nonVoidedCount = 0;
        if (rawSteps != null) {
            int idx = 0;
            for (FlowStep st : rawSteps) {
                if (!st.voidedAttempt) {
                    nonVoidedCount++;
                }
                stepMaps.add(st.toMap(String.valueOf(++idx), "LEAF", rShort, rText));
            }
        }

        // 若该子票/剩余区间尚无主链步骤，补一张清晰的「剩余持票状态」卡片，避免空轨
        if (nonVoidedCount == 0) {
            Map<String, Object> holdCard = new LinkedHashMap<String, Object>();
            holdCard.put("id", "HOLD-" + bill.getId());
            holdCard.put("stepNo", "1");
            holdCard.put("phase", "LEAF");
            holdCard.put("category", "TERMINAL");
            holdCard.put(
                "title",
                isRemainder
                    ? (bill.getParentBillId() == null ? "原包剩余区间" : "拆后剩余区间")
                    : "当前持票状态"
            );
            holdCard.put(
                "edgeLabel",
                isRemainder
                    ? ("已质押".equals(bill.getCirculationFlag()) ? "剩余继续质押" : "拆后保留")
                    : "当前持有"
            );
            holdCard.put("messageCode", firstNonBlank(bill.getCirculationFlag(), bill.getBillStatus(), "-"));
            holdCard.put("partyName", holder.name);
            holdCard.put("partyShortName", holder.shortName);
            holdCard.put("partyType", holder.partyType);
            holdCard.put("roleLabel", "已质押".equals(bill.getCirculationFlag()) ? "质押锁定中" : "当前持票人");
            holdCard.put("channelCode", holder.channelCode);
            holdCard.put(
                "semanticBadge",
                firstNonBlank(bill.getCirculationFlag(), bill.getBillStatus(), "可流通")
                    + " " + shortWan(bill.getFaceAmount())
            );
            holdCard.put("semanticTone", toneForVisualCategory(visualCat));
            holdCard.put("subrangeText", rText);
            holdCard.put("rangeShort", rShort);
            holdCard.put("faceAmount", bill.getFaceAmount());
            holdCard.put("status", bill.getBillStatus());
            holdCard.put("billId", bill.getId());
            holdCard.put("dashed", false);
            holdCard.put("voidedAttempt", false);
            holdCard.put("isTerminal", true);
            holdCard.put("attachments", Collections.emptyList());
            holdCard.put(
                "detail",
                "子票 #" + bill.getId() + "（区间 " + rShort + "，CNY " + formatPlainAmount(bill.getFaceAmount())
                    + "）当前由 " + holder.name + " 持有，状态："
                    + firstNonBlank(bill.getBillStatus(), "-") + " / "
                    + firstNonBlank(bill.getCirculationFlag(), "-") + "。"
            );
            stepMaps.add(0, holdCard);
        }

        Map<String, Object> leaf = new LinkedHashMap<String, Object>();
        leaf.put("branchId", "LEAF-" + bill.getId());
        leaf.put("billId", bill.getId());
        leaf.put("billIds", Collections.singletonList(bill.getId()));
        leaf.put("rangeStartNo", bill.getRangeStartNo());
        leaf.put("rangeEndNo", bill.getRangeEndNo());
        leaf.put("rangeShort", rShort);
        leaf.put("faceAmount", bill.getFaceAmount());
        leaf.put("billStatus", bill.getBillStatus());
        leaf.put("circulationFlag", bill.getCirculationFlag());
        leaf.put("visualCategory", visualCat);
        leaf.put("statusLabel", firstNonBlank(bill.getCirculationFlag(), bill.getBillStatus(), "-"));
        leaf.put("currentHolderName", holder.name);
        leaf.put("currentHolderShortName", holder.shortName);
        leaf.put("currentHolderChannelCode", holder.channelCode);
        leaf.put("isGroup", false);
        leaf.put("isRemainder", isRemainder);
        leaf.put("isTarget", bill.getId().equals(targetBillId));
        leaf.put("containsTarget", bill.getId().equals(targetBillId));
        leaf.put("steps", stepMaps);
        leaf.put("children", Collections.emptyList());
        return leaf;
    }

    private List<FlowStep> filterRemainderSteps(
        BillRecord rootBill,
        List<FlowStep> ownSteps,
        List<BillRecord> rootChildren
    ) {
        if (ownSteps == null || ownSteps.isEmpty()) {
            return Collections.emptyList();
        }
        return ownSteps;
    }

    private boolean isStepAtOrBeforeSplit(
        FlowStep st,
        BillRecord parentBill,
        LocalDateTime childCreatedAt,
        Long childSplitCaseId
    ) {
        if (st == null) {
            return false;
        }
        if (parentBill.getSplitBusinessCaseId() != null
            && parentBill.getSplitBusinessCaseId().equals(st.businessCaseId)) {
            return true;
        }
        if (st.businessCaseId != null && childSplitCaseId != null) {
            return st.businessCaseId < childSplitCaseId;
        }
        if (st.occurredTime != null && childCreatedAt != null) {
            return !st.occurredTime.isAfter(childCreatedAt);
        }
        return false;
    }

    private LocalDateTime earliestChildCreatedAt(List<BillRecord> children) {
        LocalDateTime min = null;
        for (BillRecord c : children) {
            if (c.getCreatedAt() != null && (min == null || c.getCreatedAt().isBefore(min))) {
                min = c.getCreatedAt();
            }
        }
        return min;
    }

    private Long earliestChildSplitCaseId(List<BillRecord> children) {
        Long min = null;
        for (BillRecord c : children) {
            if (c.getSplitBusinessCaseId() != null && (min == null || c.getSplitBusinessCaseId() < min)) {
                min = c.getSplitBusinessCaseId();
            }
        }
        return min;
    }

    private SubtreeSpan computeSubtreeSpan(
        BillRecord bill,
        Map<Long, List<BillRecord>> childrenByParent,
        Map<Long, SubtreeSpan> memo,
        Set<Long> visiting
    ) {
        if (memo.containsKey(bill.getId())) {
            return memo.get(bill.getId());
        }
        SubtreeSpan span = new SubtreeSpan(
            bill.getRangeStartNo(),
            bill.getRangeEndNo(),
            bill.getFaceAmount() == null ? BigDecimal.ZERO : bill.getFaceAmount()
        );
        if (!visiting.add(bill.getId())) {
            return span;
        }
        List<BillRecord> kids = childrenByParent.get(bill.getId());
        if (kids != null) {
            for (BillRecord kid : kids) {
                SubtreeSpan cs = computeSubtreeSpan(kid, childrenByParent, memo, visiting);
                if (cs.minStart != null && (span.minStart == null || cs.minStart < span.minStart)) {
                    span.minStart = cs.minStart;
                }
                if (cs.maxEnd != null && (span.maxEnd == null || cs.maxEnd > span.maxEnd)) {
                    span.maxEnd = cs.maxEnd;
                }
                span.totalAmount = span.totalAmount.add(cs.totalAmount);
            }
        }
        memo.put(bill.getId(), span);
        return span;
    }

    private Long resolveOwningBillId(
        Long businessCaseId,
        Long recordBillId,
        String recordSubrange,
        Map<Long, BillRecord> splitChildByCaseId,
        Map<Long, BillRecord> billById,
        Map<String, BillRecord> billBySubrange,
        Long fallbackBillId
    ) {
        if (businessCaseId != null && splitChildByCaseId.containsKey(businessCaseId)) {
            return splitChildByCaseId.get(businessCaseId).getId();
        }
        if (recordBillId != null && billById.containsKey(recordBillId)) {
            return recordBillId;
        }
        String cleanSub = clean(recordSubrange);
        if (cleanSub != null && billBySubrange.containsKey(cleanSub)) {
            return billBySubrange.get(cleanSub).getId();
        }
        return fallbackBillId;
    }

    private void addStep(Map<Long, List<FlowStep>> map, Long billId, FlowStep step) {
        if (billId == null || step == null) {
            return;
        }
        List<FlowStep> list = map.get(billId);
        if (list == null) {
            list = new ArrayList<FlowStep>();
            map.put(billId, list);
        }
        list.add(step);
    }

    private int countVoidedInList(List<Map<String, Object>> steps) {
        int c = 0;
        if (steps != null) {
            for (Map<String, Object> s : steps) {
                if (Boolean.TRUE.equals(s.get("voidedAttempt"))) {
                    c++;
                }
            }
        }
        return c;
    }

    private int countVoidedInAllBills(Map<Long, List<FlowStep>> stepsByBillId) {
        int c = 0;
        for (List<FlowStep> list : stepsByBillId.values()) {
            for (FlowStep s : list) {
                if (s.voidedAttempt) {
                    c++;
                }
            }
        }
        return c;
    }

    private Set<String> collectLineagePriorKeys(
        Long billId,
        Map<Long, BillRecord> billById,
        Map<Long, Set<String>> priorKeysByBillId,
        PartyInfo drawer,
        PartyInfo acceptor,
        PartyInfo payee
    ) {
        Set<String> set = priorKeysByBillId.get(billId);
        if (set == null) {
            set = new HashSet<String>();
            if (drawer != null) set.add(drawer.key);
            if (acceptor != null) set.add(acceptor.key);
            if (payee != null) set.add(payee.key);
            // 继承父代已积累的前手集合（防环）
            Set<Long> visited = new HashSet<Long>();
            BillRecord cur = billById.get(billId);
            while (cur != null && cur.getParentBillId() != null && visited.add(cur.getParentBillId())) {
                Set<String> parentSet = priorKeysByBillId.get(cur.getParentBillId());
                if (parentSet != null) {
                    set.addAll(parentSet);
                }
                cur = billById.get(cur.getParentBillId());
            }
            priorKeysByBillId.put(billId, set);
        }
        return set;
    }

    private boolean isCanceledOrRejected(String status) {
        if (status == null) {
            return false;
        }
        return "CANCELED".equalsIgnoreCase(status)
            || "CANCELLED".equalsIgnoreCase(status)
            || "REJECTED".equalsIgnoreCase(status);
    }

    private String visualCategory(BillRecord bill) {
        if (bill == null) {
            return "CIRCULABLE";
        }
        if (Integer.valueOf(1).equals(bill.getSettledFlag()) || "已结清".equals(bill.getBillStatus())) {
            return "SETTLED";
        }
        if ("已终止".equals(bill.getBillStatus()) || "已作废".equals(bill.getBillStatus())) {
            return "TERMINATED";
        }
        if (Integer.valueOf(1).equals(bill.getFrozenFlag())
            || Integer.valueOf(1).equals(bill.getStopPaymentFlag())
            || (notBlank(bill.getRiskStatus()) && !"RS00".equalsIgnoreCase(bill.getRiskStatus()))) {
            return "RESTRICTED";
        }
        if (Integer.valueOf(1).equals(bill.getOverdueFlag())
            || "已到期".equals(bill.getBillStatus())
            || "追索中".equals(bill.getCirculationFlag())) {
            return "OVERDUE";
        }
        if ("已质押".equals(bill.getCirculationFlag())) {
            return "PLEDGED";
        }
        if ("处理中".equals(bill.getCirculationFlag())) {
            return "PROCESSING";
        }
        if ("已出票".equals(bill.getBillStatus()) || "已承兑".equals(bill.getBillStatus())) {
            return "PENDING";
        }
        return "CIRCULABLE";
    }

    private String toneForVisualCategory(String visualCat) {
        if ("SETTLED".equals(visualCat)) return "green";
        if ("PLEDGED".equals(visualCat)) return "indigo";
        if ("OVERDUE".equals(visualCat)) return "orange";
        if ("RESTRICTED".equals(visualCat)) return "red";
        if ("PROCESSING".equals(visualCat)) return "amber";
        if ("PENDING".equals(visualCat)) return "blue";
        if ("TERMINATED".equals(visualCat)) return "gray";
        return "teal";
    }

    private BigDecimal computeRatioPercent(BillRecord bill, BigDecimal totalAmount, long totalUnits) {
        if (bill.getRangeStartNo() != null && bill.getRangeEndNo() != null
            && bill.getRangeEndNo() >= bill.getRangeStartNo() && totalUnits > 0) {
            long units = bill.getRangeEndNo() - bill.getRangeStartNo() + 1L;
            return BigDecimal.valueOf(units * 100.0d / totalUnits).setScale(2, RoundingMode.HALF_UP);
        }
        if (bill.getFaceAmount() != null && totalAmount != null && totalAmount.compareTo(BigDecimal.ZERO) > 0) {
            return bill.getFaceAmount()
                .multiply(new BigDecimal("100"))
                .divide(totalAmount, 2, RoundingMode.HALF_UP);
        }
        return BigDecimal.ZERO;
    }

    private PartyInfo resolveParty(
        PartyDirectory dir,
        String subjectId,
        String participantCode,
        String explicitName,
        String channelCode,
        String fallbackType,
        Set<String> observedChannels
    ) {
        String cleanSub = clean(subjectId);
        String cleanPart = clean(participantCode);
        String cleanCh = clean(channelCode);
        String resolvedName = clean(explicitName);
        String resolvedShort = null;
        String resolvedType = fallbackType;

        if (cleanSub != null && dir.enterpriseBySubject.containsKey(cleanSub)) {
            Map<String, Object> ent = dir.enterpriseBySubject.get(cleanSub);
            if (resolvedName == null) resolvedName = toText(rowValue(ent, "customer_name"));
            if (cleanCh == null) cleanCh = toText(rowValue(ent, "business_channel_code"));
            resolvedType = "ENTERPRISE";
        } else if (cleanPart != null && dir.branchByParticipant.containsKey(cleanPart)) {
            Map<String, Object> br = dir.branchByParticipant.get(cleanPart);
            String shortZh = toText(rowValue(br, "short_name_zh"));
            String fullZh = toText(rowValue(br, "full_name_zh"));
            if (resolvedName == null) {
                resolvedName = firstNonBlank(fullZh, shortZh, cleanPart);
            }
            resolvedShort = firstNonBlank(shortZh, resolvedName);
            if (cleanCh == null) cleanCh = toText(rowValue(br, "business_channel_code"));
            String bt = toText(rowValue(br, "branch_type"));
            if ("PBOC".equalsIgnoreCase(fallbackType) || "900000".equals(cleanCh)
                || (resolvedName != null && resolvedName.contains("人民银行"))
                || "B01".equalsIgnoreCase(bt)) {
                resolvedType = "PBOC";
            } else {
                resolvedType = "BANK";
            }
        } else if (cleanCh != null && dir.channelByCode.containsKey(cleanCh)) {
            Map<String, Object> ch = dir.channelByCode.get(cleanCh);
            if (resolvedName == null) resolvedName = toText(rowValue(ch, "channel_name"));
        }

        if (resolvedName == null) {
            resolvedName = firstNonBlank(cleanSub, cleanPart, cleanCh, "未知参与方");
        }
        if (resolvedShort == null) {
            resolvedShort = shortenDisplayName(resolvedName);
        }
        if ("PBOC".equalsIgnoreCase(fallbackType) || "900000".equals(cleanCh) || resolvedName.contains("人民银行")) {
            resolvedType = "PBOC";
        }
        if (cleanCh != null && !"000000".equals(cleanCh)) {
            observedChannels.add(cleanCh);
        }

        String key = "PARTY:" + resolvedType + ":" + firstNonBlank(cleanSub, cleanPart, resolvedName);
        return new PartyInfo(key, resolvedName, resolvedShort, resolvedType, cleanPart, cleanCh);
    }

    private String shortenDisplayName(String full) {
        if (full == null) {
            return "-";
        }
        String s = full.trim();
        s = s.replace("股份有限公司总行营业部", "总营");
        s = s.replace("股份有限公司总行", "总行");
        s = s.replace("有限责任公司", "");
        s = s.replace("股份有限公司", "");
        s = s.replace("有限公司", "");
        return s.isEmpty() ? full.trim() : s;
    }

    private PartyDirectory loadPartyDirectory() {
        PartyDirectory dir = new PartyDirectory();
        List<Map<String, Object>> ents = graphTraceMapper.findEnterpriseDisplayIndex();
        if (ents != null) {
            for (Map<String, Object> row : ents) {
                String sub = toText(rowValue(row, "subject_identifier"));
                String soc = toText(rowValue(row, "soc_code"));
                if (sub != null) dir.enterpriseBySubject.put(sub, row);
                if (soc != null) dir.enterpriseBySubject.putIfAbsent(soc, row);
            }
        }
        List<Map<String, Object>> branches = graphTraceMapper.findBranchDisplayIndex();
        if (branches != null) {
            for (Map<String, Object> row : branches) {
                String code = toText(rowValue(row, "participant_code"));
                if (code != null) dir.branchByParticipant.put(code, row);
            }
        }
        List<Map<String, Object>> channels = graphTraceMapper.findChannelDisplayIndex();
        if (channels != null) {
            for (Map<String, Object> row : channels) {
                String code = toText(rowValue(row, "channel_code"));
                if (code != null) dir.channelByCode.put(code, row);
            }
        }
        return dir;
    }

    private String formatSubrange(Long start, Long end) {
        if (start == null || end == null) return null;
        return String.format("%012d,%012d", start, end);
    }

    private String shortRange(Long start, Long end) {
        if (start == null || end == null) return "整包";
        return String.format(Locale.US, "%,d ~ %,d", start, end);
    }

    private String shortWan(BigDecimal amount) {
        if (amount == null) return "-";
        BigDecimal wan = new BigDecimal("10000");
        if (amount.compareTo(wan) >= 0) {
            BigDecimal v = amount.divide(wan, 2, RoundingMode.HALF_UP).stripTrailingZeros();
            return "¥" + v.toPlainString() + "万";
        }
        return "¥" + amount.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    private String formatPlainAmount(BigDecimal amount) {
        if (amount == null) return "0.00";
        return amount.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    private String formatRate(BigDecimal rate) {
        if (rate == null) return null;
        BigDecimal pct = rate.compareTo(BigDecimal.ONE) < 0
            ? rate.multiply(new BigDecimal("100"))
            : rate;
        return pct.setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() + "%";
    }

    private LocalDateTime toLocalDateTime(Object val) {
        if (val == null) return null;
        if (val instanceof LocalDateTime) return (LocalDateTime) val;
        if (val instanceof Timestamp) return ((Timestamp) val).toLocalDateTime();
        if (val instanceof LocalDate) return ((LocalDate) val).atStartOfDay();
        String s = clean(String.valueOf(val));
        if (s == null) return null;
        try {
            return LocalDateTime.parse(s.replace(" ", "T"));
        } catch (Exception ex) {
            try {
                return LocalDate.parse(s.substring(0, Math.min(10, s.length()))).atStartOfDay();
            } catch (Exception ex2) {
                return null;
            }
        }
    }

    private LocalDateTime firstDateTime(LocalDateTime a, LocalDateTime b) {
        return a != null ? a : b;
    }

    private static Object rowValue(Map<String, Object> row, String key) {
        if (row == null || key == null) return null;
        if (row.containsKey(key)) return row.get(key);
        String upper = key.toUpperCase(Locale.ROOT);
        if (row.containsKey(upper)) return row.get(upper);
        return row.get(key.toLowerCase(Locale.ROOT));
    }

    private static Long toLong(Object v) {
        if (v == null) return null;
        if (v instanceof Number) return ((Number) v).longValue();
        try {
            return Long.parseLong(String.valueOf(v).trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static BigDecimal toBigDecimal(Object v) {
        if (v == null) return null;
        if (v instanceof BigDecimal) return (BigDecimal) v;
        try {
            return new BigDecimal(String.valueOf(v).trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static BigDecimal firstBigDecimal(BigDecimal a, BigDecimal b) {
        return a != null ? a : b;
    }

    private static String toText(Object v) {
        return v == null ? null : clean(String.valueOf(v));
    }

    private static String clean(String v) {
        if (v == null) return null;
        String t = v.trim();
        return t.isEmpty() ? null : t;
    }

    private static boolean notBlank(String v) {
        return clean(v) != null;
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) {
            if (notBlank(v)) return v.trim();
        }
        return null;
    }

    private static final class PartyDirectory {
        final Map<String, Map<String, Object>> enterpriseBySubject = new HashMap<String, Map<String, Object>>();
        final Map<String, Map<String, Object>> branchByParticipant = new HashMap<String, Map<String, Object>>();
        final Map<String, Map<String, Object>> channelByCode = new HashMap<String, Map<String, Object>>();
    }

    private static final class PartyInfo {
        final String key;
        final String name;
        final String shortName;
        final String partyType;
        final String participantCode;
        final String channelCode;

        PartyInfo(
            String key,
            String name,
            String shortName,
            String partyType,
            String participantCode,
            String channelCode
        ) {
            this.key = key;
            this.name = name;
            this.shortName = shortName;
            this.partyType = partyType;
            this.participantCode = participantCode;
            this.channelCode = channelCode;
        }
    }

    private static final class EventRef {
        final Long businessCaseId;
        final Long messageInstanceId;
        final LocalDateTime time;
        final String eventType;

        EventRef(Long businessCaseId, Long messageInstanceId, LocalDateTime time, String eventType) {
            this.businessCaseId = businessCaseId;
            this.messageInstanceId = messageInstanceId;
            this.time = time;
            this.eventType = eventType;
        }
    }

    private static final class SubtreeSpan {
        Long minStart;
        Long maxEnd;
        BigDecimal totalAmount;

        SubtreeSpan(Long minStart, Long maxEnd, BigDecimal totalAmount) {
            this.minStart = minStart;
            this.maxEnd = maxEnd;
            this.totalAmount = totalAmount;
        }

        String rangeShort() {
            if (minStart == null || maxEnd == null) return "整包";
            return String.format(Locale.US, "%,d ~ %,d", minStart, maxEnd);
        }

        String rangeText() {
            if (minStart == null || maxEnd == null) return null;
            return String.format("%012d,%012d", minStart, maxEnd);
        }
    }

    private static final class FlowStep {
        String id;
        int seq;
        Long billId;
        Long businessCaseId;
        String dealId;
        Long messageInstanceId;
        String category;
        String messageCode;
        String title;
        String edgeLabel;
        PartyInfo party;
        PartyInfo fromParty;
        String roleLabel;
        String semanticBadge;
        String semanticTone;
        String bridgeNote;
        BigDecimal faceAmount;
        BigDecimal settlementAmount;
        BigDecimal secondSettlementAmount;
        String rateText;
        String settlementMode;
        boolean dvp;
        String dvpText;
        String status;
        LocalDateTime occurredTime;
        boolean dashed;
        boolean splitRetained;
        boolean voidedAttempt;
        boolean isFocus;
        String detail;
        final List<Map<String, Object>> attachments = new ArrayList<Map<String, Object>>();

        Map<String, Object> toMap(String stepNo, String phase, String rangeShort, String subrangeText) {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("id", id);
            m.put("stepNo", stepNo);
            m.put("phase", phase);
            m.put("category", category);
            m.put("title", title);
            m.put("edgeLabel", edgeLabel);
            m.put("messageCode", messageCode);
            m.put("partyName", party != null ? party.name : "-");
            m.put("partyShortName", party != null ? party.shortName : "-");
            m.put("partyType", party != null ? party.partyType : "ENTERPRISE");
            m.put("fromPartyName", fromParty != null ? fromParty.name : null);
            m.put("roleLabel", roleLabel);
            m.put("channelCode", party != null ? party.channelCode : null);
            m.put("semanticBadge", semanticBadge);
            m.put("semanticTone", semanticTone);
            m.put("bridgeNote", bridgeNote);
            m.put("subrangeText", subrangeText);
            m.put("rangeShort", rangeShort);
            m.put("faceAmount", faceAmount);
            m.put("settlementAmount", settlementAmount);
            m.put("secondSettlementAmount", secondSettlementAmount);
            m.put("rateText", rateText);
            m.put("settlementMode", settlementMode);
            m.put("dvp", dvp);
            m.put("dvpText", dvpText);
            m.put("status", status);
            m.put("occurredAt", occurredTime != null ? occurredTime.format(TS_FMT) : null);
            m.put("billId", billId);
            m.put("businessCaseId", businessCaseId);
            m.put("dealId", dealId);
            m.put("messageInstanceId", messageInstanceId);
            m.put("dashed", dashed);
            m.put("splitRetained", splitRetained);
            m.put("voidedAttempt", voidedAttempt);
            m.put("isTerminal", false);
            m.put("isFocus", isFocus);
            m.put("attachments", new ArrayList<Map<String, Object>>(attachments));
            m.put("detail", detail);
            return m;
        }
    }
}
