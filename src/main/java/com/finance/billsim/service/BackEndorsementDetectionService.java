package com.finance.billsim.service;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.EndorsementRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.GraphTraceMapper;
import java.time.LocalDateTime;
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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * 回头票（回头背书 / 闭环回流票）全血缘只读识别服务。
 *
 * <p><b>职责契约：</b>仅做只读分析与可视化预警标记，不拦截业务流转。沿 {@code parent_bill_id}
 * 还原每张等分化子票从原始签发到当前持票的完整生效背书链，精准识别「出票人回头」「承兑人回头」
 * 「一般前手回头」与「多次循环空转」，并依据《票据法》第 69 条输出追索权受限说明。
 */
@Service
public class BackEndorsementDetectionService {

    public static final String TYPE_NONE = "NONE";
    public static final String TYPE_DRAWER = "DRAWER_RETURN";
    public static final String TYPE_ACCEPTOR = "ACCEPTOR_RETURN";
    public static final String TYPE_PRIOR = "PRIOR_ENDORSER_RETURN";
    public static final String TYPE_MULTI = "MULTI_LOOP";

    private final BusinessMapper businessMapper;
    private final GraphTraceMapper graphTraceMapper;
    private final BillSubjectDisplayCache billSubjectDisplayCache;

    @Autowired
    public BackEndorsementDetectionService(
        BusinessMapper businessMapper,
        GraphTraceMapper graphTraceMapper,
        BillSubjectDisplayCache billSubjectDisplayCache
    ) {
        this.businessMapper = businessMapper;
        this.graphTraceMapper = graphTraceMapper;
        this.billSubjectDisplayCache = billSubjectDisplayCache;
    }

    public BackEndorsementDetectionService(
        BusinessMapper businessMapper,
        GraphTraceMapper graphTraceMapper
    ) {
        this(businessMapper, graphTraceMapper, null);
    }

    /**
     * 批量为票据列表填充回头票展示字段（按票据包号分组查询，避免 N+1）。
     */
    public void enrichBills(List<BillRecord> bills) {
        if (bills == null || bills.isEmpty()) {
            return;
        }
        Map<String, PackageContext> cache = new HashMap<String, PackageContext>();
        Map<String, String> nameIndex = loadPartyNameIndex();
        for (BillRecord bill : bills) {
            if (bill == null || bill.getPackageNo() == null) {
                continue;
            }
            PackageContext ctx = cache.get(bill.getPackageNo());
            if (ctx == null) {
                ctx = loadPackageContext(bill.getPackageNo());
                cache.put(bill.getPackageNo(), ctx);
            }
            BackEndorsementReport report = analyzeWithContext(bill, ctx, nameIndex);
            applyToBill(bill, report);
        }
    }

    /**
     * 分析单张票据的完整回头背书报告。
     */
    public BackEndorsementReport analyzeBill(BillRecord bill) {
        if (bill == null || bill.getPackageNo() == null) {
            return BackEndorsementReport.empty();
        }
        PackageContext ctx = loadPackageContext(bill.getPackageNo());
        Map<String, String> nameIndex = loadPartyNameIndex();
        return analyzeWithContext(bill, ctx, nameIndex);
    }

    /**
     * 在已加载的票包数据上直接分析（供图谱、票样等已有上下文的服务零额外 DB 查询复用）。
     */
    public BackEndorsementReport analyzeInPackage(
        BillRecord target,
        List<BillRecord> packageBills,
        List<EndorsementRecord> packageEndorsements,
        Map<String, String> nameIndex
    ) {
        return analyzeInPackageStatic(target, packageBills, packageEndorsements, nameIndex);
    }

    /**
     * 纯内存无状态回头票分析（不依赖任何 Mapper Bean，供写时物化同步服务零循环依赖直接调用）。
     */
    public static BackEndorsementReport analyzeInPackageStatic(
        BillRecord target,
        List<BillRecord> packageBills,
        List<EndorsementRecord> packageEndorsements,
        Map<String, String> nameIndex
    ) {
        if (target == null) {
            return BackEndorsementReport.empty();
        }
        PackageContext ctx = buildPackageContextStatic(packageBills, packageEndorsements);
        return analyzeWithContextStatic(
            target,
            ctx,
            nameIndex != null ? nameIndex : Collections.<String, String>emptyMap()
        );
    }

    private PackageContext loadPackageContext(String packageNo) {
        List<BillRecord> pkgBills = businessMapper.findBillDetailsByPackageNo(packageNo);
        if (pkgBills == null || pkgBills.isEmpty()) {
            pkgBills = businessMapper.findBillsByPackageNo(packageNo);
        }
        List<EndorsementRecord> endorsements = graphTraceMapper.findEndorsementsByPackageNo(packageNo);
        return buildPackageContext(pkgBills, endorsements);
    }

    private PackageContext buildPackageContext(
        List<BillRecord> pkgBills,
        List<EndorsementRecord> endorsements
    ) {
        return buildPackageContextStatic(pkgBills, endorsements);
    }

    private static PackageContext buildPackageContextStatic(
        List<BillRecord> pkgBills,
        List<EndorsementRecord> endorsements
    ) {
        PackageContext ctx = new PackageContext();
        if (pkgBills != null) {
            for (BillRecord b : pkgBills) {
                if (b != null && b.getId() != null) {
                    ctx.billById.put(b.getId(), b);
                    if (b.getParentBillId() == null) {
                        ctx.rootBill = b;
                    }
                }
            }
            if (ctx.rootBill == null && !pkgBills.isEmpty()) {
                ctx.rootBill = pkgBills.get(0);
            }
        }
        if (endorsements != null) {
            for (EndorsementRecord e : endorsements) {
                if (e == null || !"ACCEPTED".equalsIgnoreCase(e.getApplicationStatus())) {
                    continue;
                }
                Long bid = e.getBillId();
                if (bid == null && ctx.rootBill != null) {
                    bid = ctx.rootBill.getId();
                }
                if (bid != null) {
                    List<EndorsementRecord> list = ctx.acceptedByBillId.get(bid);
                    if (list == null) {
                        list = new ArrayList<EndorsementRecord>();
                        ctx.acceptedByBillId.put(bid, list);
                    }
                    list.add(e);
                }
            }
            for (List<EndorsementRecord> list : ctx.acceptedByBillId.values()) {
                Collections.sort(list, new Comparator<EndorsementRecord>() {
                    @Override
                    public int compare(EndorsementRecord a, EndorsementRecord b) {
                        return Long.compare(a.getId() == null ? 0L : a.getId(), b.getId() == null ? 0L : b.getId());
                    }
                });
            }
        }
        return ctx;
    }

    private BackEndorsementReport analyzeWithContext(
        BillRecord target,
        PackageContext ctx,
        Map<String, String> nameIndex
    ) {
        return analyzeWithContextStatic(target, ctx, nameIndex);
    }

    private static BackEndorsementReport analyzeWithContextStatic(
        BillRecord target,
        PackageContext ctx,
        Map<String, String> nameIndex
    ) {
        BillRecord anchor = target.getId() != null && ctx.billById.containsKey(target.getId())
            ? ctx.billById.get(target.getId())
            : target;
        BillRecord root = ctx.rootBill != null ? ctx.rootBill : anchor;

        // 1. 沿 parent_bill_id 回溯完整血缘链 [root, ..., parent, anchor]
        List<BillRecord> lineage = new ArrayList<BillRecord>();
        Set<Long> visited = new HashSet<Long>();
        BillRecord cursor = anchor;
        while (cursor != null && (cursor.getId() == null || visited.add(cursor.getId()))) {
            lineage.add(cursor);
            Long pid = cursor.getParentBillId();
            cursor = (pid != null && ctx.billById.containsKey(pid)) ? ctx.billById.get(pid) : null;
        }
        Collections.reverse(lineage);

        String drawerKey = partyKey(root.getDrawerParticipantIdentifier(), root.getDrawerParticipantCode());
        String acceptorKey = partyKey(root.getAcceptorParticipantIdentifier(), root.getAcceptorParticipantCode());
        String payeeKey = partyKey(root.getPayeeParticipantIdentifier(), root.getPayeeParticipantCode());
        String holderKey = partyKey(anchor.getCurrentHolderParticipantIdentifier(), anchor.getCurrentHolderParticipantCode());

        Set<String> seenPriorParties = new LinkedHashSet<String>();
        if (drawerKey != null) seenPriorParties.add(drawerKey);
        if (acceptorKey != null) seenPriorParties.add(acceptorKey);
        if (payeeKey != null) seenPriorParties.add(payeeKey);

        List<EndorsementRecord> chain = new ArrayList<EndorsementRecord>();
        for (int i = 0; i < lineage.size(); i++) {
            BillRecord node = lineage.get(i);
            List<EndorsementRecord> list = node.getId() != null ? ctx.acceptedByBillId.get(node.getId()) : null;
            if (list == null || list.isEmpty()) {
                continue;
            }
            Long cutoffCaseId = (i + 1 < lineage.size()) ? lineage.get(i + 1).getSplitBusinessCaseId() : null;
            for (EndorsementRecord e : list) {
                if (cutoffCaseId != null && e.getBusinessCaseId() != null && e.getBusinessCaseId() > cutoffCaseId) {
                    continue;
                }
                chain.add(e);
            }
        }

        List<Map<String, Object>> hits = new ArrayList<Map<String, Object>>();
        Set<Long> hitIds = new LinkedHashSet<Long>();
        Set<String> hitSeqs = new LinkedHashSet<String>();
        boolean hasDrawerReturn = false;
        boolean hasAcceptorReturn = false;
        boolean hasPriorReturn = false;
        Set<String> restrictedNames = new LinkedHashSet<String>();

        for (EndorsementRecord e : chain) {
            String fromKey = partyKey(e.getEndorserParticipantIdentifier(), e.getEndorserParticipantCode());
            String toKey = partyKey(e.getEndorseeParticipantIdentifier(), e.getEndorseeParticipantCode());
            if (fromKey != null) {
                seenPriorParties.add(fromKey);
            }
            if (toKey != null && !toKey.equals(fromKey) && seenPriorParties.contains(toKey)) {
                String hitType;
                String hitLabel;
                String legalHint;
                if (toKey.equals(drawerKey)) {
                    hitType = TYPE_DRAWER;
                    hitLabel = "出票人回头";
                    legalHint = "《票据法》第69条：出票人作为回头被背书人，不得对其前手行使追索权";
                    hasDrawerReturn = true;
                } else if (toKey.equals(acceptorKey)) {
                    hitType = TYPE_ACCEPTOR;
                    hitLabel = "承兑人回头";
                    legalHint = "《票据法》第69条：承兑人回头持票至到期日发生混同，不得对前手行使追索权";
                    hasAcceptorReturn = true;
                } else {
                    hitType = TYPE_PRIOR;
                    hitLabel = toKey.equals(payeeKey) ? "首手收款人回头" : "前手回头";
                    legalHint = "《票据法》第69条：前手作为回头被背书人，不得对其闭环内后手行使追索权";
                    hasPriorReturn = true;
                }

                String fromName = resolveNameStatic(fromKey, e.getEndorserParticipantCode(), nameIndex, root);
                String toName = resolveNameStatic(toKey, e.getEndorseeParticipantCode(), nameIndex, root);
                restrictedNames.add(fromName);

                Map<String, Object> hit = new LinkedHashMap<String, Object>();
                hit.put("endorsementId", e.getId());
                hit.put("businessCaseId", e.getBusinessCaseId());
                hit.put("billId", e.getBillId());
                hit.put("behaviorSeq", e.getBehaviorSeq());
                hit.put("type", hitType);
                hit.put("typeLabel", hitLabel);
                hit.put("endorserKey", fromKey);
                hit.put("endorseeKey", toKey);
                hit.put("endorserName", fromName);
                hit.put("endorseeName", toName);
                hit.put("amount", e.getEndorsementAmount());
                hit.put("legalHint", legalHint);
                hits.add(hit);

                if (e.getId() != null) hitIds.add(e.getId());
                if (notBlank(e.getBehaviorSeq())) hitSeqs.add(e.getBehaviorSeq().trim());
            }
            if (toKey != null) {
                seenPriorParties.add(toKey);
            }
        }

        if (hits.isEmpty()) {
            return BackEndorsementReport.empty();
        }

        String primaryType;
        String primaryLabel;
        String severity;
        if (hits.size() >= 2) {
            primaryType = TYPE_MULTI;
            primaryLabel = "多次循环回头（" + hits.size() + "次）";
            severity = "HIGH";
        } else if (hasDrawerReturn) {
            primaryType = TYPE_DRAWER;
            primaryLabel = "出票人回头";
            severity = "HIGH";
        } else if (hasAcceptorReturn) {
            primaryType = TYPE_ACCEPTOR;
            primaryLabel = "承兑人回头";
            severity = "HIGH";
        } else {
            primaryType = TYPE_PRIOR;
            primaryLabel = String.valueOf(hits.get(0).get("typeLabel"));
            severity = "MEDIUM";
        }

        Map<String, Object> lastHit = hits.get(hits.size() - 1);
        boolean currentlyBack = holderKey != null && holderKey.equals(lastHit.get("endorseeKey"));
        String loopSummary = lastHit.get("endorserName") + " → ↺ " + lastHit.get("endorseeName")
            + "（" + lastHit.get("typeLabel") + "）";
        String legalNotice = String.valueOf(lastHit.get("legalHint"))
            + (currentlyBack ? "；当前持票人正处于回头持票状态。" : "；该票后续已再转出，但流转链含回头背书记录。");

        BackEndorsementReport report = new BackEndorsementReport();
        report.backEndorsed = true;
        report.currentlyBackEndorsed = currentlyBack;
        report.primaryType = primaryType;
        report.primaryLabel = primaryLabel;
        report.severity = severity;
        report.backEndorsementCount = hits.size();
        report.loopSummary = loopSummary;
        report.legalNotice = legalNotice;
        report.restrictedRecourseParties = new ArrayList<String>(restrictedNames);
        report.hits = hits;
        report.hitEndorsementIds = hitIds;
        report.hitBehaviorSeqs = hitSeqs;
        return report;
    }

    private void applyToBill(BillRecord bill, BackEndorsementReport report) {
        if (report == null || !report.backEndorsed) {
            bill.setBackEndorsed(Boolean.FALSE);
            bill.setCurrentlyBackEndorsed(Boolean.FALSE);
            bill.setBackEndorseType(TYPE_NONE);
            bill.setBackEndorseLabel(null);
            bill.setBackEndorseCount(0);
            bill.setBackEndorseLoopSummary(null);
            bill.setBackEndorseLegalNotice(null);
            return;
        }
        bill.setBackEndorsed(Boolean.TRUE);
        bill.setCurrentlyBackEndorsed(report.currentlyBackEndorsed);
        bill.setBackEndorseType(report.primaryType);
        bill.setBackEndorseLabel(report.primaryLabel);
        bill.setBackEndorseCount(report.backEndorsementCount);
        bill.setBackEndorseLoopSummary(report.loopSummary);
        bill.setBackEndorseLegalNotice(report.legalNotice);
    }

    private Map<String, String> loadPartyNameIndex() {
        if (billSubjectDisplayCache != null) {
            return billSubjectDisplayCache.getFlatPartyNameIndex();
        }
        Map<String, String> map = new HashMap<String, String>();
        List<Map<String, Object>> ents = graphTraceMapper.findEnterpriseDisplayIndex();
        if (ents != null) {
            for (Map<String, Object> row : ents) {
                String name = toText(rowValue(row, "customer_name"));
                String sub = toText(rowValue(row, "subject_identifier"));
                String soc = toText(rowValue(row, "soc_code"));
                if (name != null) {
                    if (sub != null) map.put(sub, name);
                    if (soc != null) map.putIfAbsent(soc, name);
                }
            }
        }
        List<Map<String, Object>> branches = graphTraceMapper.findBranchDisplayIndex();
        if (branches != null) {
            for (Map<String, Object> row : branches) {
                String code = toText(rowValue(row, "participant_code"));
                String name = firstNonBlank(
                    toText(rowValue(row, "short_name_zh")),
                    toText(rowValue(row, "full_name_zh"))
                );
                if (code != null && name != null) {
                    map.putIfAbsent(code, name);
                }
            }
        }
        return map;
    }

    private static String resolveNameStatic(String key, String fallbackCode, Map<String, String> nameIndex, BillRecord root) {
        if (key != null && nameIndex.containsKey(key)) {
            return nameIndex.get(key);
        }
        if (key != null) {
            String drawerKey = partyKey(root.getDrawerParticipantIdentifier(), root.getDrawerParticipantCode());
            if (key.equals(drawerKey) && notBlank(root.getDrawerName())) return root.getDrawerName();
            String acceptorKey = partyKey(root.getAcceptorParticipantIdentifier(), root.getAcceptorParticipantCode());
            if (key.equals(acceptorKey) && notBlank(root.getAcceptorName())) return root.getAcceptorName();
            String payeeKey = partyKey(root.getPayeeParticipantIdentifier(), root.getPayeeParticipantCode());
            if (key.equals(payeeKey) && notBlank(root.getPayeeName())) return root.getPayeeName();
        }
        return firstNonBlank(key, fallbackCode, "未知主体");
    }

    private static String partyKey(String identifier, String participantCode) {
        return firstNonBlank(identifier, participantCode);
    }

    private static Object rowValue(Map<String, Object> row, String key) {
        if (row == null || key == null) return null;
        if (row.containsKey(key)) return row.get(key);
        String upper = key.toUpperCase(Locale.ROOT);
        if (row.containsKey(upper)) return row.get(upper);
        return row.get(key.toLowerCase(Locale.ROOT));
    }

    private static String toText(Object v) {
        if (v == null) return null;
        String s = String.valueOf(v).trim();
        return s.isEmpty() ? null : s;
    }

    private static boolean notBlank(String v) {
        return v != null && !v.trim().isEmpty();
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) {
            if (notBlank(v)) return v.trim();
        }
        return null;
    }

    private static final class PackageContext {
        BillRecord rootBill;
        final Map<Long, BillRecord> billById = new LinkedHashMap<Long, BillRecord>();
        final Map<Long, List<EndorsementRecord>> acceptedByBillId = new HashMap<Long, List<EndorsementRecord>>();
    }

    /** 单张票据的回头背书结构化诊断结果。 */
    public static final class BackEndorsementReport {
        public boolean backEndorsed;
        public boolean currentlyBackEndorsed;
        public String primaryType = TYPE_NONE;
        public String primaryLabel;
        public String severity = "NONE";
        public int backEndorsementCount;
        public String loopSummary;
        public String legalNotice;
        public List<String> restrictedRecourseParties = Collections.emptyList();
        public List<Map<String, Object>> hits = Collections.emptyList();
        public Set<Long> hitEndorsementIds = Collections.emptySet();
        public Set<String> hitBehaviorSeqs = Collections.emptySet();

        public static BackEndorsementReport empty() {
            return new BackEndorsementReport();
        }

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("backEndorsed", backEndorsed);
            m.put("currentlyBackEndorsed", currentlyBackEndorsed);
            m.put("primaryType", primaryType);
            m.put("primaryLabel", primaryLabel);
            m.put("severity", severity);
            m.put("backEndorsementCount", backEndorsementCount);
            m.put("loopSummary", loopSummary);
            m.put("legalNotice", legalNotice);
            m.put("restrictedRecourseParties", restrictedRecourseParties);
            m.put("hits", hits);
            return m;
        }
    }
}
