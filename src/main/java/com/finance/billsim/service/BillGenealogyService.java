package com.finance.billsim.service;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BusinessCaseRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * 等分化票据子票基因谱系图只读聚合服务。
 *
 * <p><b>职责契约：</b>只读查询与视图模型组装：按 30 位票据包号聚合全部子票主档、拆票来源业务案例
 * 与状态事件计数，还原整包区间分布条、多代拆票血缘树与按时间排序的拆票轨迹，不修改任何票据状态。
 * <p><b>结构说明：</b>由于 CPES 拆包固定从低序号切出子包、剩余包原地保留高序号并通过
 * {@code parent_bill_id} 关联，本服务仅靠现有 {@code sim_bill} 与 {@code sim_business_case}
 * 即可精确反推出原始整包范围及每次拆票前后的区间演变。
 * <p><b>关键不变量：</b>输入票据不存在时返回 {@code null}；对存在异常环路或孤立父引用的历史数据必须
 * 具备防环保护，保证树与时间线始终稳定返回。
 */
@Service
public class BillGenealogyService {
    private static final Map<String, String> BUSINESS_TYPE_LABELS;
    private static final Map<String, String> VISUAL_CATEGORY_LABELS;

    static {
        Map<String, String> types = new LinkedHashMap<String, String>();
        types.put("ISSUE", "出票登记");
        types.put("ACCEPTANCE", "提示承兑");
        types.put("COLLECTION", "提示收票");
        types.put("ENDORSEMENT", "背书转让");
        types.put("PLEDGE", "质押申请");
        types.put("PLEDGE_RELEASE", "解质押");
        types.put("GUARANTEE", "保证申请");
        types.put("DISCOUNT", "贴现申请");
        types.put("DISCOUNT_REDEMPTION", "贴现赎回");
        types.put("PROMPT_PAYMENT", "提示付款");
        types.put("ACTIVE_PAYMENT", "主动付款");
        types.put("RECOURSE", "追索通知");
        types.put("RECOURSE_SETTLEMENT", "同意清偿");
        types.put("STOP_PAYMENT", "止付/冻结");
        types.put("VOID", "票据作废");
        types.put("TRADE_QUOTE", "对话报价交易");
        types.put("TRADE_CLICK", "点击成交交易");
        types.put("TRADE_ANONYMOUS", "匿名点击交易");
        types.put("REDISCOUNT", "再贴现");
        BUSINESS_TYPE_LABELS = Collections.unmodifiableMap(types);

        Map<String, String> categories = new LinkedHashMap<String, String>();
        categories.put("CIRCULABLE", "可流通");
        categories.put("PROCESSING", "处理中");
        categories.put("PLEDGED", "已质押");
        categories.put("SETTLED", "已结清");
        categories.put("RESTRICTED", "冻结/止付/风险");
        categories.put("OVERDUE", "已到期/逾期");
        categories.put("PENDING", "待承兑/待收票");
        categories.put("TERMINATED", "已终止/作废");
        VISUAL_CATEGORY_LABELS = Collections.unmodifiableMap(categories);
    }

    private final BusinessMapper businessMapper;

    /**
     * 构造子票基因谱系图服务。
     *
     * @param businessMapper 票据、业务案例与状态事件查询接口。
     */
    public BillGenealogyService(BusinessMapper businessMapper) {
        this.businessMapper = businessMapper;
    }

    /**
     * 按票据主键聚合所属 30 位票据包的完整子票基因谱系图。
     *
     * @param billId 当前选中的票据主键。
     * @return 包含整包汇总、区间基因条、拆票血缘树与拆票时间线的视图对象；票据不存在时返回 {@code null}。
     */
    public Map<String, Object> loadGenealogy(Long billId) {
        if (billId == null) {
            return null;
        }
        BillRecord anchor = businessMapper.findBillDetailById(billId);
        if (anchor == null) {
            return null;
        }
        String packageNo = anchor.getPackageNo();
        List<BillRecord> bills = businessMapper.findBillDetailsByPackageNo(packageNo);
        if (bills == null || bills.isEmpty()) {
            bills = Collections.singletonList(anchor);
        }

        Map<Long, BusinessCaseRecord> caseMap = indexBusinessCases(
            businessMapper.findSplitBusinessCasesByPackageNo(packageNo)
        );
        Map<Long, Long> eventCounts = indexEventCounts(
            businessMapper.findBillEventCountsByPackageNo(packageNo)
        );
        List<Map<String, Object>> lifecycleEvents = buildLifecycleEvents(
            businessMapper.findBillLifecycleEventsByPackageNo(packageNo)
        );

        Map<Long, BillRecord> billById = new LinkedHashMap<Long, BillRecord>();
        Map<Long, List<BillRecord>> childrenByParent = new HashMap<Long, List<BillRecord>>();
        for (BillRecord bill : bills) {
            billById.put(bill.getId(), bill);
        }
        List<BillRecord> roots = new ArrayList<BillRecord>();
        for (BillRecord bill : bills) {
            Long parentId = bill.getParentBillId();
            if (parentId != null && !parentId.equals(bill.getId()) && billById.containsKey(parentId)) {
                List<BillRecord> siblings = childrenByParent.get(parentId);
                if (siblings == null) {
                    siblings = new ArrayList<BillRecord>();
                    childrenByParent.put(parentId, siblings);
                }
                siblings.add(bill);
            } else {
                roots.add(bill);
            }
        }
        Comparator<BillRecord> rangeOrder = new Comparator<BillRecord>() {
            @Override
            public int compare(BillRecord left, BillRecord right) {
                long leftStart = left.getRangeStartNo() == null ? Long.MAX_VALUE : left.getRangeStartNo();
                long rightStart = right.getRangeStartNo() == null ? Long.MAX_VALUE : right.getRangeStartNo();
                int cmp = Long.compare(leftStart, rightStart);
                if (cmp != 0) {
                    return cmp;
                }
                long leftId = left.getId() == null ? 0L : left.getId();
                long rightId = right.getId() == null ? 0L : right.getId();
                return Long.compare(leftId, rightId);
            }
        };
        Collections.sort(roots, rangeOrder);
        for (List<BillRecord> siblings : childrenByParent.values()) {
            Collections.sort(siblings, rangeOrder);
        }

        BigDecimal totalAmount = BigDecimal.ZERO;
        Long totalRangeStart = null;
        Long totalRangeEnd = null;
        for (BillRecord bill : bills) {
            if (bill.getFaceAmount() != null) {
                totalAmount = totalAmount.add(bill.getFaceAmount());
            }
            if (bill.getRangeStartNo() != null
                && (totalRangeStart == null || bill.getRangeStartNo() < totalRangeStart)) {
                totalRangeStart = bill.getRangeStartNo();
            }
            if (bill.getRangeEndNo() != null
                && (totalRangeEnd == null || bill.getRangeEndNo() > totalRangeEnd)) {
                totalRangeEnd = bill.getRangeEndNo();
            }
        }
        long totalUnits = (totalRangeStart != null && totalRangeEnd != null && totalRangeEnd >= totalRangeStart)
            ? (totalRangeEnd - totalRangeStart + 1L)
            : 0L;

        List<BillRecord> sortedBills = new ArrayList<BillRecord>(bills);
        Collections.sort(sortedBills, rangeOrder);

        List<Map<String, Object>> segments = new ArrayList<Map<String, Object>>();
        Map<String, Map<String, Object>> categoryBuckets = new LinkedHashMap<String, Map<String, Object>>();
        for (BillRecord bill : sortedBills) {
            Map<String, Object> segment = buildSegment(
                bill,
                billId,
                totalAmount,
                totalUnits,
                caseMap.get(bill.getSplitBusinessCaseId()),
                eventCounts.get(bill.getId())
            );
            segments.add(segment);
            accumulateCategory(categoryBuckets, segment, bill.getFaceAmount());
        }

        List<Map<String, Object>> timeline = new ArrayList<Map<String, Object>>();
        List<Map<String, Object>> treeRoots = new ArrayList<Map<String, Object>>();
        Set<Long> visited = new HashSet<Long>();
        for (BillRecord root : roots) {
            treeRoots.add(
                buildTreeNode(
                    root,
                    billId,
                    childrenByParent,
                    caseMap,
                    eventCounts,
                    totalAmount,
                    totalUnits,
                    timeline,
                    visited,
                    0
                )
            );
        }
        sortTimeline(timeline);

        BillRecord representative = roots.isEmpty() ? anchor : roots.get(0);
        Map<String, Object> summary = new LinkedHashMap<String, Object>();
        summary.put("packageNo", packageNo);
        summary.put("selectedBillId", billId);
        summary.put("billType", representative.getBillType());
        summary.put("mediaCode", representative.getMediaCode());
        summary.put("billSource", representative.getBillSource());
        summary.put("issueDate", representative.getIssueDate());
        summary.put("dueDate", representative.getDueDate());
        summary.put("standardAmount", representative.getStandardAmount());
        summary.put("splitFlag", representative.getSplitFlag());
        summary.put("drawerName", firstNonBlank(representative.getDrawerName(), representative.getDrawerParticipantIdentifier()));
        summary.put("acceptorName", firstNonBlank(representative.getAcceptorName(), representative.getAcceptorParticipantIdentifier()));
        summary.put("payeeName", firstNonBlank(representative.getPayeeName(), representative.getPayeeParticipantIdentifier()));
        summary.put("totalRangeStart", totalRangeStart);
        summary.put("totalRangeEnd", totalRangeEnd);
        summary.put("totalRangeText", formatRange(totalRangeStart, totalRangeEnd));
        summary.put("totalAmount", totalAmount);
        summary.put("subBillCount", bills.size());
        summary.put("splitCount", Math.max(0, bills.size() - roots.size()));
        summary.put("hasSplits", bills.size() > 1);
        summary.put("maxDepth", computeMaxDepth(treeRoots));
        summary.put("lifecycleEventCount", lifecycleEvents.size());
        summary.put("categoryBreakdown", new ArrayList<Map<String, Object>>(categoryBuckets.values()));

        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("summary", summary);
        result.put("segments", segments);
        result.put("tree", treeRoots.size() == 1 ? treeRoots.get(0) : wrapForest(summary, treeRoots));
        result.put("splitTimeline", timeline);
        result.put("lifecycleEvents", lifecycleEvents);
        return result;
    }

    private Map<String, Object> buildTreeNode(
        BillRecord bill,
        Long selectedBillId,
        Map<Long, List<BillRecord>> childrenByParent,
        Map<Long, BusinessCaseRecord> caseMap,
        Map<Long, Long> eventCounts,
        BigDecimal totalAmount,
        long totalUnits,
        List<Map<String, Object>> timeline,
        Set<Long> visited,
        int depth
    ) {
        if (!visited.add(bill.getId())) {
            return buildLeafNode(bill, selectedBillId, caseMap, eventCounts, totalAmount, totalUnits, false, depth);
        }
        List<BillRecord> directChildren = childrenByParent.get(bill.getId());
        if (directChildren == null || directChildren.isEmpty()) {
            return buildLeafNode(bill, selectedBillId, caseMap, eventCounts, totalAmount, totalUnits, false, depth);
        }

        List<Map<String, Object>> childNodes = new ArrayList<Map<String, Object>>();
        BigDecimal subtreeAmount = bill.getFaceAmount() == null ? BigDecimal.ZERO : bill.getFaceAmount();
        Long unionStart = bill.getRangeStartNo();
        Long unionEnd = bill.getRangeEndNo();

        // 计算拆票前的完整区间与每一步拆票的时间线快照。
        List<SubtreeMetrics> childMetrics = new ArrayList<SubtreeMetrics>();
        for (BillRecord child : directChildren) {
            Map<String, Object> childNode = buildTreeNode(
                child,
                selectedBillId,
                childrenByParent,
                caseMap,
                eventCounts,
                totalAmount,
                totalUnits,
                timeline,
                visited,
                depth + 1
            );
            SubtreeMetrics metrics = extractMetrics(childNode, child);
            childMetrics.add(metrics);
            subtreeAmount = subtreeAmount.add(metrics.amount);
            if (metrics.rangeStart != null && (unionStart == null || metrics.rangeStart < unionStart)) {
                unionStart = metrics.rangeStart;
            }
            if (metrics.rangeEnd != null && (unionEnd == null || metrics.rangeEnd > unionEnd)) {
                unionEnd = metrics.rangeEnd;
            }
            childNode.put("splitOrder", childNodes.size() + 1);
            childNodes.add(childNode);
        }

        // 逐笔还原从低位向高位依次拆出的时间线：拆前区间 = [当前子票起点 .. 父包终点]。
        for (int i = 0; i < directChildren.size(); i++) {
            BillRecord child = directChildren.get(i);
            SubtreeMetrics metrics = childMetrics.get(i);
            BusinessCaseRecord splitCase = caseMap.get(child.getSplitBusinessCaseId());
            Long sourceStart = metrics.rangeStart;
            Long sourceEnd = unionEnd;
            Long remainderStart = metrics.rangeEnd == null ? null : metrics.rangeEnd + 1L;
            Long remainderEnd = unionEnd;

            Map<String, Object> step = new LinkedHashMap<String, Object>();
            step.put("parentBillId", bill.getId());
            step.put("childBillId", child.getId());
            step.put("splitAt", child.getCreatedAt());
            step.put("businessCaseId", child.getSplitBusinessCaseId());
            step.put("businessType", splitCase == null ? null : splitCase.getBusinessType());
            step.put("businessTypeLabel", businessTypeLabel(splitCase == null ? null : splitCase.getBusinessType()));
            step.put("businessStatus", splitCase == null ? null : splitCase.getBusinessStatus());
            step.put("sourceRangeStart", sourceStart);
            step.put("sourceRangeEnd", sourceEnd);
            step.put("sourceRangeText", formatRange(sourceStart, sourceEnd));
            step.put("childRangeStart", metrics.rangeStart);
            step.put("childRangeEnd", metrics.rangeEnd);
            step.put("childRangeText", formatRange(metrics.rangeStart, metrics.rangeEnd));
            step.put("childAmount", metrics.amount);
            step.put("remainderRangeStart", remainderStart);
            step.put("remainderRangeEnd", remainderEnd);
            step.put("remainderRangeText", formatRange(remainderStart, remainderEnd));
            step.put("childHolderName", firstNonBlank(child.getCurrentHolderName(), child.getCurrentHolderParticipantIdentifier()));
            step.put("childBillStatus", child.getBillStatus());
            step.put("childCirculationFlag", child.getCirculationFlag());
            step.put("childVisualCategory", visualCategory(child));
            step.put("retainedOnRejectOrCancel", isRejectedOrCanceled(splitCase));
            timeline.add(step);
        }

        // 原记录本身保留为剩余包叶子节点，挂在分支末尾。
        Map<String, Object> remainderLeaf = buildLeafNode(
            bill,
            selectedBillId,
            caseMap,
            eventCounts,
            totalAmount,
            totalUnits,
            true,
            depth + 1
        );
        childNodes.add(remainderLeaf);

        BusinessCaseRecord originSplitCase = caseMap.get(bill.getSplitBusinessCaseId());
        Map<String, Object> originNode = new LinkedHashMap<String, Object>();
        originNode.put("nodeKey", "origin-" + bill.getId());
        originNode.put("kind", depth == 0 ? "ORIGIN_PACKAGE" : "SPLIT_PARENT");
        originNode.put("billId", bill.getId());
        originNode.put("rangeStartNo", unionStart);
        originNode.put("rangeEndNo", unionEnd);
        originNode.put("subrangeText", formatRange(unionStart, unionEnd));
        originNode.put("faceAmount", subtreeAmount);
        originNode.put("ratioPercent", computeRatio(subtreeAmount, totalAmount, unionStart, unionEnd, totalUnits));
        originNode.put("splitChildCount", directChildren.size());
        originNode.put("splitBusinessCaseId", bill.getSplitBusinessCaseId());
        originNode.put("splitBusinessType", originSplitCase == null ? null : originSplitCase.getBusinessType());
        originNode.put("splitBusinessTypeLabel", businessTypeLabel(originSplitCase == null ? null : originSplitCase.getBusinessType()));
        originNode.put("splitBusinessStatus", originSplitCase == null ? null : originSplitCase.getBusinessStatus());
        originNode.put("retainedOnRejectOrCancel", isRejectedOrCanceled(originSplitCase));
        originNode.put("createdAt", bill.getCreatedAt());
        originNode.put("depth", depth);
        originNode.put("children", childNodes);
        return originNode;
    }

    private Map<String, Object> buildLeafNode(
        BillRecord bill,
        Long selectedBillId,
        Map<Long, BusinessCaseRecord> caseMap,
        Map<Long, Long> eventCounts,
        BigDecimal totalAmount,
        long totalUnits,
        boolean remainder,
        int depth
    ) {
        Map<String, Object> leaf = buildSegment(
            bill,
            selectedBillId,
            totalAmount,
            totalUnits,
            remainder ? null : caseMap.get(bill.getSplitBusinessCaseId()),
            eventCounts.get(bill.getId())
        );
        leaf.put("nodeKey", (remainder ? "rem-" : "bill-") + bill.getId());
        leaf.put("kind", remainder ? "REMAINDER" : "SUB_BILL");
        leaf.put("isRemainder", remainder);
        leaf.put("depth", depth);
        leaf.put("children", Collections.emptyList());
        return leaf;
    }

    private Map<String, Object> buildSegment(
        BillRecord bill,
        Long selectedBillId,
        BigDecimal totalAmount,
        long totalUnits,
        BusinessCaseRecord splitCase,
        Long eventCount
    ) {
        String category = visualCategory(bill);
        Map<String, Object> seg = new LinkedHashMap<String, Object>();
        seg.put("billId", bill.getId());
        seg.put("parentBillId", bill.getParentBillId());
        seg.put("rangeStartNo", bill.getRangeStartNo());
        seg.put("rangeEndNo", bill.getRangeEndNo());
        seg.put("subrangeText", formatRange(bill.getRangeStartNo(), bill.getRangeEndNo()));
        seg.put("faceAmount", bill.getFaceAmount());
        seg.put(
            "ratioPercent",
            computeRatio(
                bill.getFaceAmount(),
                totalAmount,
                bill.getRangeStartNo(),
                bill.getRangeEndNo(),
                totalUnits
            )
        );
        seg.put("billStatus", bill.getBillStatus());
        seg.put("circulationFlag", bill.getCirculationFlag());
        seg.put("visualCategory", category);
        seg.put("visualCategoryLabel", VISUAL_CATEGORY_LABELS.getOrDefault(category, category));
        seg.put("riskStatus", bill.getRiskStatus());
        seg.put("transferabilityMark", bill.getTransferabilityMark());
        seg.put("frozenFlag", bill.getFrozenFlag());
        seg.put("stopPaymentFlag", bill.getStopPaymentFlag());
        seg.put("settledFlag", bill.getSettledFlag());
        seg.put("overdueFlag", bill.getOverdueFlag());
        seg.put(
            "currentHolderName",
            firstNonBlank(bill.getCurrentHolderName(), bill.getCurrentHolderParticipantIdentifier())
        );
        seg.put("currentHolderChannelCode", bill.getCurrentHolderChannelCode());
        seg.put("currentHolderParticipantCode", bill.getCurrentHolderParticipantCode());
        seg.put("currentHolderParticipantIdentifier", bill.getCurrentHolderParticipantIdentifier());
        seg.put("splitBusinessCaseId", bill.getSplitBusinessCaseId());
        seg.put("splitBusinessType", splitCase == null ? null : splitCase.getBusinessType());
        seg.put(
            "splitBusinessTypeLabel",
            splitCase == null ? null : businessTypeLabel(splitCase.getBusinessType())
        );
        seg.put("splitBusinessStatus", splitCase == null ? null : splitCase.getBusinessStatus());
        seg.put("retainedOnRejectOrCancel", isRejectedOrCanceled(splitCase));
        seg.put("eventCount", eventCount == null ? 0L : eventCount);
        seg.put("createdAt", bill.getCreatedAt());
        seg.put("updatedAt", bill.getUpdatedAt());
        seg.put("selected", selectedBillId != null && selectedBillId.equals(bill.getId()));
        seg.put("isRootRemainder", bill.getParentBillId() == null);
        return seg;
    }

    private void accumulateCategory(
        Map<String, Map<String, Object>> buckets,
        Map<String, Object> segment,
        BigDecimal amount
    ) {
        String key = String.valueOf(segment.get("visualCategory"));
        Map<String, Object> bucket = buckets.get(key);
        if (bucket == null) {
            bucket = new LinkedHashMap<String, Object>();
            bucket.put("category", key);
            bucket.put("label", VISUAL_CATEGORY_LABELS.getOrDefault(key, key));
            bucket.put("count", 0);
            bucket.put("amount", BigDecimal.ZERO);
            buckets.put(key, bucket);
        }
        bucket.put("count", ((Integer) bucket.get("count")) + 1);
        BigDecimal prev = (BigDecimal) bucket.get("amount");
        bucket.put("amount", prev.add(amount == null ? BigDecimal.ZERO : amount));
    }

    private Map<String, Object> wrapForest(
        Map<String, Object> summary,
        List<Map<String, Object>> roots
    ) {
        Map<String, Object> wrapper = new LinkedHashMap<String, Object>();
        wrapper.put("nodeKey", "package-" + summary.get("packageNo"));
        wrapper.put("kind", "ORIGIN_PACKAGE");
        wrapper.put("rangeStartNo", summary.get("totalRangeStart"));
        wrapper.put("rangeEndNo", summary.get("totalRangeEnd"));
        wrapper.put("subrangeText", summary.get("totalRangeText"));
        wrapper.put("faceAmount", summary.get("totalAmount"));
        wrapper.put("ratioPercent", new BigDecimal("100.00"));
        wrapper.put("splitChildCount", roots.size());
        wrapper.put("depth", 0);
        wrapper.put("children", roots);
        return wrapper;
    }

    private int computeMaxDepth(List<Map<String, Object>> nodes) {
        int max = 0;
        for (Map<String, Object> node : nodes) {
            max = Math.max(max, computeNodeDepth(node));
        }
        return max;
    }

    @SuppressWarnings("unchecked")
    private int computeNodeDepth(Map<String, Object> node) {
        List<Map<String, Object>> children = (List<Map<String, Object>>) node.get("children");
        if (children == null || children.isEmpty()) {
            return 1;
        }
        int best = 0;
        for (Map<String, Object> child : children) {
            best = Math.max(best, computeNodeDepth(child));
        }
        return best + 1;
    }

    private void sortTimeline(List<Map<String, Object>> timeline) {
        Collections.sort(timeline, new Comparator<Map<String, Object>>() {
            @Override
            public int compare(Map<String, Object> left, Map<String, Object> right) {
                Object lt = left.get("splitAt");
                Object rt = right.get("splitAt");
                if (lt != null && rt != null && lt instanceof Comparable) {
                    @SuppressWarnings("unchecked")
                    int cmp = ((Comparable<Object>) lt).compareTo(rt);
                    if (cmp != 0) {
                        return cmp;
                    }
                }
                Long lc = (Long) left.get("childBillId");
                Long rc = (Long) right.get("childBillId");
                return Long.compare(lc == null ? 0L : lc, rc == null ? 0L : rc);
            }
        });
        for (int i = 0; i < timeline.size(); i++) {
            timeline.get(i).put("stepNo", i + 1);
        }
    }

    private SubtreeMetrics extractMetrics(Map<String, Object> node, BillRecord fallback) {
        BigDecimal amount = node.get("faceAmount") instanceof BigDecimal
            ? (BigDecimal) node.get("faceAmount")
            : (fallback.getFaceAmount() == null ? BigDecimal.ZERO : fallback.getFaceAmount());
        Long start = node.get("rangeStartNo") instanceof Long
            ? (Long) node.get("rangeStartNo")
            : fallback.getRangeStartNo();
        Long end = node.get("rangeEndNo") instanceof Long
            ? (Long) node.get("rangeEndNo")
            : fallback.getRangeEndNo();
        return new SubtreeMetrics(amount, start, end);
    }

    private BigDecimal computeRatio(
        BigDecimal amount,
        BigDecimal totalAmount,
        Long start,
        Long end,
        long totalUnits
    ) {
        if (totalUnits > 0 && start != null && end != null && end >= start) {
            long units = end - start + 1L;
            return BigDecimal.valueOf(units)
                .multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(totalUnits), 2, RoundingMode.HALF_UP);
        }
        if (amount != null && totalAmount != null && totalAmount.signum() > 0) {
            return amount.multiply(BigDecimal.valueOf(100))
                .divide(totalAmount, 2, RoundingMode.HALF_UP);
        }
        return new BigDecimal("100.00");
    }

    private String visualCategory(BillRecord bill) {
        if (Integer.valueOf(1).equals(bill.getFrozenFlag())
            || Integer.valueOf(1).equals(bill.getStopPaymentFlag())
            || (bill.getRiskStatus() != null && !"RS00".equals(bill.getRiskStatus()) && !bill.getRiskStatus().trim().isEmpty())) {
            return "RESTRICTED";
        }
        if (Integer.valueOf(1).equals(bill.getSettledFlag())
            || "已结清".equals(bill.getBillStatus())
            || "已结束".equals(bill.getCirculationFlag())) {
            return "SETTLED";
        }
        if ("已终止".equals(bill.getBillStatus()) || "已作废".equals(bill.getBillStatus())) {
            return "TERMINATED";
        }
        if (Integer.valueOf(1).equals(bill.getOverdueFlag())
            || "已到期".equals(bill.getBillStatus())
            || "已拒付".equals(bill.getBillStatus())
            || "追索中".equals(bill.getCirculationFlag())) {
            return "OVERDUE";
        }
        if ("已质押".equals(bill.getCirculationFlag())) {
            return "PLEDGED";
        }
        if ("处理中".equals(bill.getCirculationFlag()) || "托收在途".equals(bill.getCirculationFlag())) {
            return "PROCESSING";
        }
        if ("已出票".equals(bill.getBillStatus()) || "已承兑".equals(bill.getBillStatus())) {
            return "PENDING";
        }
        return "CIRCULABLE";
    }

    private boolean isRejectedOrCanceled(BusinessCaseRecord splitCase) {
        if (splitCase == null || splitCase.getBusinessStatus() == null) {
            return false;
        }
        String status = splitCase.getBusinessStatus();
        return "REJECTED".equals(status) || "CANCELED".equals(status) || "EXPIRED".equals(status);
    }

    private String businessTypeLabel(String businessType) {
        if (businessType == null || businessType.trim().isEmpty()) {
            return "拆包业务";
        }
        return BUSINESS_TYPE_LABELS.getOrDefault(businessType, businessType);
    }

    private Map<Long, BusinessCaseRecord> indexBusinessCases(List<BusinessCaseRecord> cases) {
        Map<Long, BusinessCaseRecord> map = new HashMap<Long, BusinessCaseRecord>();
        if (cases == null) {
            return map;
        }
        for (BusinessCaseRecord record : cases) {
            if (record != null && record.getId() != null) {
                map.put(record.getId(), record);
            }
        }
        return map;
    }

    private Map<Long, Long> indexEventCounts(List<Map<String, Object>> rows) {
        Map<Long, Long> map = new HashMap<Long, Long>();
        if (rows == null) {
            return map;
        }
        for (Map<String, Object> row : rows) {
            if (row == null) {
                continue;
            }
            Long billId = toLong(rowValue(row, "bill_id"));
            Long count = toLong(rowValue(row, "event_count"));
            if (billId != null) {
                map.put(billId, count == null ? 0L : count);
            }
        }
        return map;
    }

    private List<Map<String, Object>> buildLifecycleEvents(List<Map<String, Object>> rows) {
        List<Map<String, Object>> events = new ArrayList<Map<String, Object>>();
        if (rows == null || rows.isEmpty()) {
            return events;
        }
        int step = 0;
        for (Map<String, Object> row : rows) {
            if (row == null) {
                continue;
            }
            step++;
            Long rangeStart = toLong(rowValue(row, "range_start_no"));
            Long rangeEnd = toLong(rowValue(row, "range_end_no"));
            Map<String, Object> item = new LinkedHashMap<String, Object>();
            item.put("step", step);
            item.put("eventId", toLong(rowValue(row, "event_id")));
            item.put("billId", toLong(rowValue(row, "bill_id")));
            item.put("rangeStartNo", rangeStart);
            item.put("rangeEndNo", rangeEnd);
            item.put("subrangeText", formatRange(rangeStart, rangeEnd));
            item.put("faceAmount", toBigDecimal(rowValue(row, "face_amount")));
            item.put("businessCaseId", toLong(rowValue(row, "business_case_id")));
            item.put("triggerMessageInstanceId", toLong(rowValue(row, "trigger_message_instance_id")));
            item.put("triggerMessageCode", toText(rowValue(row, "trigger_message_code")));
            item.put("triggerMessageId", toText(rowValue(row, "trigger_message_id")));
            item.put("eventType", toText(rowValue(row, "event_type")));
            item.put("oldBillStatus", toText(rowValue(row, "old_bill_status")));
            item.put("newBillStatus", toText(rowValue(row, "new_bill_status")));
            item.put("oldCirculationFlag", toText(rowValue(row, "old_circulation_flag")));
            item.put("newCirculationFlag", toText(rowValue(row, "new_circulation_flag")));
            item.put("oldHolderCode", toText(rowValue(row, "old_holder_participant_code")));
            item.put("newHolderCode", toText(rowValue(row, "new_holder_participant_code")));
            item.put("eventTime", formatDateTime(rowValue(row, "event_time")));
            events.add(item);
        }
        return events;
    }

    private BigDecimal toBigDecimal(Object value) {
        if (value == null) {
            return BigDecimal.ZERO;
        }
        if (value instanceof BigDecimal) {
            return (BigDecimal) value;
        }
        if (value instanceof Number) {
            return BigDecimal.valueOf(((Number) value).doubleValue());
        }
        try {
            return new BigDecimal(String.valueOf(value).trim());
        } catch (NumberFormatException exception) {
            return BigDecimal.ZERO;
        }
    }

    private String toText(Object value) {
        if (value == null) {
            return null;
        }
        String trimmed = String.valueOf(value).trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private String formatDateTime(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof LocalDateTime) {
            return value.toString();
        }
        if (value instanceof Timestamp) {
            return ((Timestamp) value).toLocalDateTime().toString();
        }
        return String.valueOf(value);
    }

    private Object rowValue(Map<String, Object> row, String lowerKey) {
        if (row.containsKey(lowerKey)) {
            return row.get(lowerKey);
        }
        return row.get(lowerKey.toUpperCase());
    }

    private Long toLong(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number) {
            return ((Number) value).longValue();
        }
        try {
            return Long.valueOf(String.valueOf(value));
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private String formatRange(Long start, Long end) {
        if (start == null || end == null) {
            return "整包（不可分包）";
        }
        return String.format("%012d,%012d", start, end);
    }

    private String firstNonBlank(String primary, String fallback) {
        if (primary != null && !primary.trim().isEmpty()) {
            return primary.trim();
        }
        if (fallback != null && !fallback.trim().isEmpty()) {
            return fallback.trim();
        }
        return "-";
    }

    private static final class SubtreeMetrics {
        private final BigDecimal amount;
        private final Long rangeStart;
        private final Long rangeEnd;

        private SubtreeMetrics(BigDecimal amount, Long rangeStart, Long rangeEnd) {
            this.amount = amount;
            this.rangeStart = rangeStart;
            this.rangeEnd = rangeEnd;
        }
    }
}
