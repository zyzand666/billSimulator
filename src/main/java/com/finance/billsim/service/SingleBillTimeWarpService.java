package com.finance.billsim.service;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BillStateEventRecord;
import com.finance.billsim.domain.DayEndItemResult;
import com.finance.billsim.domain.DiscountRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.ScenarioFactoryMapper;
import com.finance.billsim.web.SingleBillTimeWarpRequest;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 单票时空机服务：在不修改全局 {@code sim_business_date} 的前提下，对指定票据包及其关联回购台账
 * 执行合规日期折叠，并按需仅对该单票触发到期提示付款或回购逾期解押。
 */
@Service
public class SingleBillTimeWarpService {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    private final BusinessMapper businessMapper;
    private final ScenarioFactoryMapper scenarioFactoryMapper;
    private final BusinessDateProvider businessDateProvider;
    private final MaturityPromptPaymentService maturityPromptPaymentService;
    private final DiscountMaturityService discountMaturityService;
    private final Clock clock;

    public SingleBillTimeWarpService(
        BusinessMapper businessMapper,
        ScenarioFactoryMapper scenarioFactoryMapper,
        BusinessDateProvider businessDateProvider,
        MaturityPromptPaymentService maturityPromptPaymentService,
        DiscountMaturityService discountMaturityService,
        Clock clock
    ) {
        this.businessMapper = businessMapper;
        this.scenarioFactoryMapper = scenarioFactoryMapper;
        this.businessDateProvider = businessDateProvider;
        this.maturityPromptPaymentService = maturityPromptPaymentService;
        this.discountMaturityService = discountMaturityService;
        this.clock = clock;
    }

    /**
     * 按关键字实时检索系统中可发起业务的未结清票据包（按票据包去重聚合，最新优先）。
     *
     * @param keyword 票据包号片段、完整 30 位包号或持票渠道/账号关键字，可为空。
     * @param limit 返回的最大票据包条数（1~100）。
     * @return 包含当前全局营业日、命中数量及未结清票据包摘要列表的响应对象。
     */
    public Map<String, Object> searchEligiblePackages(String keyword, int limit) {
        int safeLimit = Math.min(Math.max(limit, 1), 100);
        String trimmed = keyword == null ? "" : keyword.trim();
        String keywordPattern = trimmed.isEmpty() ? null : "%" + trimmed + "%";
        String exactKeyword = trimmed.isEmpty() ? null : trimmed;
        String revPrefix = (!trimmed.isEmpty() && trimmed.matches("[0-9]{4,30}"))
            ? new StringBuilder(trimmed).reverse().toString() + "%"
            : null;
        int fetchLimit = Math.min(Math.max(safeLimit * 5, 150), 500);
        List<BillRecord> rows = scenarioFactoryMapper.findActiveUnsettledBills(
            keywordPattern,
            exactKeyword,
            revPrefix,
            fetchLimit
        );
        LocalDate globalBusinessDate = businessDateProvider.currentDate();

        Map<String, List<BillRecord>> grouped = new LinkedHashMap<String, List<BillRecord>>();
        if (rows != null) {
            for (BillRecord row : rows) {
                if (row == null || blank(row.getPackageNo())) {
                    continue;
                }
                List<BillRecord> bucket = grouped.get(row.getPackageNo());
                if (bucket == null) {
                    if (grouped.size() >= safeLimit) {
                        continue;
                    }
                    bucket = new ArrayList<BillRecord>();
                    grouped.put(row.getPackageNo(), bucket);
                }
                bucket.add(row);
            }
        }

        Map<String, DiscountRecord> latestRepoByPkg = new LinkedHashMap<String, DiscountRecord>();
        if (!grouped.isEmpty()) {
            List<DiscountRecord> batchRepos = scenarioFactoryMapper.findActiveRepoDiscountsByPackageNos(
                new ArrayList<String>(grouped.keySet())
            );
            if (batchRepos != null) {
                for (DiscountRecord repo : batchRepos) {
                    if (repo != null && repo.getPackageNo() != null && !latestRepoByPkg.containsKey(repo.getPackageNo())) {
                        latestRepoByPkg.put(repo.getPackageNo(), repo);
                    }
                }
            }
        }

        List<Map<String, Object>> items = new ArrayList<Map<String, Object>>();
        for (Map.Entry<String, List<BillRecord>> entry : grouped.entrySet()) {
            String packageNo = entry.getKey();
            List<BillRecord> bills = entry.getValue();
            BillRecord primary = bills.get(0);
            BigDecimal totalAmount = BigDecimal.ZERO;
            for (BillRecord b : bills) {
                if (b.getFaceAmount() != null) {
                    totalAmount = totalAmount.add(b.getFaceAmount());
                }
            }
            DiscountRecord latestRepo = latestRepoByPkg.get(packageNo);

            Map<String, Object> item = new LinkedHashMap<String, Object>();
            item.put("packageNo", packageNo);
            item.put("billId", primary.getId());
            item.put("billType", primary.getBillType());
            item.put(
                "billTypeLabel",
                "AC02".equals(primary.getBillType()) ? "商票" : "银票/财票"
            );
            item.put("totalFaceAmount", totalAmount);
            item.put("activeBillCount", bills.size());
            item.put("billStatus", primary.getBillStatus());
            item.put("circulationFlag", primary.getCirculationFlag());
            item.put(
                "issueDate",
                primary.getIssueDate() != null ? DATE.format(primary.getIssueDate()) : null
            );
            item.put(
                "dueDate",
                primary.getDueDate() != null ? DATE.format(primary.getDueDate()) : null
            );
            item.put(
                "daysToDue",
                primary.getDueDate() != null
                    ? ChronoUnit.DAYS.between(globalBusinessDate, primary.getDueDate())
                    : null
            );
            item.put("holderChannelCode", primary.getCurrentHolderChannelCode());
            item.put("holderIdentifier", primary.getCurrentHolderParticipantIdentifier());
            item.put("hasActiveRepoDiscount", latestRepo != null);
            item.put(
                "repoOpenDate",
                latestRepo != null && latestRepo.getRedemptionOpenDate() != null
                    ? DATE.format(latestRepo.getRedemptionOpenDate())
                    : null
            );
            item.put(
                "repoDueDate",
                latestRepo != null && latestRepo.getRedemptionDueDate() != null
                    ? DATE.format(latestRepo.getRedemptionDueDate())
                    : null
            );
            items.add(item);
        }

        Map<String, Object> response = new LinkedHashMap<String, Object>();
        response.put("businessDate", DATE.format(globalBusinessDate));
        response.put("keyword", trimmed);
        response.put("count", items.size());
        response.put("items", items.isEmpty() ? Collections.emptyList() : items);
        return response;
    }

    /**
     * 对指定票据包或子票执行合规时间折叠，绝不改动全局营业日。
     *
     * @param request 调期请求参数。
     * @return 包含调期前后日期、受影响子票数与单票加速触发结果的摘要对象。
     */
    public Map<String, Object> warp(SingleBillTimeWarpRequest request) {
        if (request == null) {
            throw new BusinessValidationException("TIME_WARP_REQUEST_REQUIRED", "单票时空机请求不能为空");
        }
        LocalDate globalBusinessDate = businessDateProvider.currentDate();
        BillRecord anchor = resolveAnchorBill(request);
        String packageNo = anchor.getPackageNo();
        List<BillRecord> packageBills = scenarioFactoryMapper.findBillsByPackageNo(packageNo);
        if (packageBills == null || packageBills.isEmpty()) {
            throw new BusinessValidationException(
                "TIME_WARP_BILL_NOT_FOUND",
                "未找到目标票据包：" + packageNo
            );
        }

        LocalDate originalIssueDate = anchor.getIssueDate() != null
            ? anchor.getIssueDate()
            : globalBusinessDate;
        LocalDate originalDueDate = anchor.getDueDate() != null
            ? anchor.getDueDate()
            : globalBusinessDate.plusDays(90);

        LocalDate[] resolvedDates = computeTargetDates(
            request,
            globalBusinessDate,
            originalIssueDate,
            originalDueDate
        );
        LocalDate newIssueDate = resolvedDates[0];
        LocalDate newDueDate = resolvedDates[1];

        validateDateInvariants(newIssueDate, newDueDate, globalBusinessDate);

        String operatorSource = blank(request.getOperatorSource())
            ? "WEB_UI"
            : request.getOperatorSource().trim().toUpperCase(Locale.ROOT);

        TimeWarpPersistenceSummary persisted = applyDatesTransactionally(
            packageNo,
            packageBills,
            newIssueDate,
            newDueDate,
            request.getRepoOpenOffsetDays(),
            request.getRepoDueOffsetDays(),
            globalBusinessDate,
            operatorSource
        );

        List<Map<String, Object>> promptResults = new ArrayList<Map<String, Object>>();
        if (Boolean.TRUE.equals(request.getTriggerPromptPayment())) {
            List<BillRecord> refreshed = scenarioFactoryMapper.findBillsByPackageNo(packageNo);
            for (BillRecord bill : refreshed) {
                if (bill.getSettledFlag() != null && bill.getSettledFlag() == 1) {
                    continue;
                }
                if ("已终止".equals(bill.getBillStatus()) || "已结清".equals(bill.getBillStatus())) {
                    continue;
                }
                String outcome = maturityPromptPaymentService.processBill(
                    bill.getId(),
                    bill.getPackageNo(),
                    globalBusinessDate
                );
                Map<String, Object> item = new LinkedHashMap<String, Object>();
                item.put("billId", bill.getId());
                item.put("subrange", formatSubrange(bill));
                item.put("outcome", outcome);
                promptResults.add(item);
            }
        }

        List<Map<String, Object>> repoMaturityResults = new ArrayList<Map<String, Object>>();
        if (Boolean.TRUE.equals(request.getTriggerRepoMaturity())) {
            List<DiscountRecord> activeRepos =
                scenarioFactoryMapper.findActiveRepoDiscountsByPackageNo(packageNo);
            for (DiscountRecord repo : activeRepos) {
                DayEndItemResult result = discountMaturityService.processOverdueRepoDiscount(
                    repo.getId(),
                    globalBusinessDate,
                    "time-warp-" + System.currentTimeMillis()
                );
                Map<String, Object> item = new LinkedHashMap<String, Object>();
                item.put("discountId", repo.getId());
                item.put("status", result.getStatus());
                item.put("resultCode", result.getResultCode());
                item.put("message", result.getResultMessage());
                repoMaturityResults.add(item);
            }
        }

        Map<String, Object> summary = new LinkedHashMap<String, Object>();
        summary.put("packageNo", packageNo);
        summary.put("anchorBillId", anchor.getId());
        summary.put("globalBusinessDate", DATE.format(globalBusinessDate));
        summary.put("globalBusinessDateChanged", false);
        summary.put("originalIssueDate", DATE.format(originalIssueDate));
        summary.put("originalDueDate", DATE.format(originalDueDate));
        summary.put("newIssueDate", DATE.format(newIssueDate));
        summary.put("newDueDate", DATE.format(newDueDate));
        summary.put("updatedBillCount", persisted.updatedBillCount);
        summary.put("updatedRepoDiscountCount", persisted.updatedRepoCount);
        summary.put("updatedRepoDiscounts", persisted.repoDetails);
        summary.put("promptPaymentResults", promptResults);
        summary.put("repoMaturityResults", repoMaturityResults);
        summary.put("operatorSource", operatorSource);
        return summary;
    }

    @Transactional
    protected TimeWarpPersistenceSummary applyDatesTransactionally(
        String packageNo,
        List<BillRecord> packageBills,
        LocalDate newIssueDate,
        LocalDate newDueDate,
        Integer repoOpenOffsetDays,
        Integer repoDueOffsetDays,
        LocalDate globalBusinessDate,
        String operatorSource
    ) {
        int updatedBills = scenarioFactoryMapper.updateBillDatesByPackageNo(
            packageNo,
            newIssueDate,
            newDueDate
        );
        LocalDateTime now = LocalDateTime.now(clock);
        for (BillRecord bill : packageBills) {
            BillStateEventRecord event = new BillStateEventRecord();
            event.setBillId(bill.getId());
            event.setEventType("TIME_WARP");
            event.setOldBillStatus(bill.getBillStatus());
            event.setNewBillStatus(bill.getBillStatus());
            event.setOldCirculationFlag(bill.getCirculationFlag());
            event.setNewCirculationFlag(bill.getCirculationFlag());
            event.setOldHolderParticipantCode(bill.getCurrentHolderParticipantCode());
            event.setNewHolderParticipantCode(bill.getCurrentHolderParticipantCode());
            event.setEventTime(now);
            event.setOperatorType(operatorSource);
            event.setOperatorId("TIME_WARP:" + DATE.format(newIssueDate) + "->" + DATE.format(newDueDate));
            businessMapper.insertBillStateEvent(event);
        }

        int updatedRepos = 0;
        List<Map<String, Object>> repoDetails = new ArrayList<Map<String, Object>>();
        if (repoOpenOffsetDays != null || repoDueOffsetDays != null) {
            List<DiscountRecord> repos =
                scenarioFactoryMapper.findActiveRepoDiscountsByPackageNo(packageNo);
            for (DiscountRecord repo : repos) {
                LocalDate nextOpen = repoOpenOffsetDays != null
                    ? globalBusinessDate.plusDays(repoOpenOffsetDays)
                    : repo.getRedemptionOpenDate();
                LocalDate nextDue = repoDueOffsetDays != null
                    ? globalBusinessDate.plusDays(repoDueOffsetDays)
                    : repo.getRedemptionDueDate();
                if (nextOpen != null && nextDue != null && nextOpen.isAfter(nextDue)) {
                    nextOpen = nextDue.minusDays(1);
                }
                updatedRepos += scenarioFactoryMapper.updateRepoDiscountDates(
                    repo.getId(),
                    nextOpen,
                    nextDue
                );
                Map<String, Object> detail = new LinkedHashMap<String, Object>();
                detail.put("discountId", repo.getId());
                detail.put("redemptionOpenDate", nextOpen == null ? null : DATE.format(nextOpen));
                detail.put("redemptionDueDate", nextDue == null ? null : DATE.format(nextDue));
                repoDetails.add(detail);
            }
        }
        return new TimeWarpPersistenceSummary(updatedBills, updatedRepos, repoDetails);
    }

    private BillRecord resolveAnchorBill(SingleBillTimeWarpRequest request) {
        if (request.getBillId() != null) {
            BillRecord byId = businessMapper.findBillById(request.getBillId());
            if (byId == null) {
                throw new BusinessValidationException(
                    "TIME_WARP_BILL_NOT_FOUND",
                    "未找到指定票据 ID：" + request.getBillId()
                );
            }
            return byId;
        }
        if (!blank(request.getPackageNo())) {
            BillRecord byPkg = businessMapper.findBillByPackageNo(request.getPackageNo().trim());
            if (byPkg == null) {
                throw new BusinessValidationException(
                    "TIME_WARP_BILL_NOT_FOUND",
                    "未找到指定票据包号：" + request.getPackageNo().trim()
                );
            }
            return byPkg;
        }
        throw new BusinessValidationException(
            "TIME_WARP_TARGET_REQUIRED",
            "必须提供 billId 或 30 位 packageNo"
        );
    }

    private LocalDate[] computeTargetDates(
        SingleBillTimeWarpRequest request,
        LocalDate globalBusinessDate,
        LocalDate originalIssueDate,
        LocalDate originalDueDate
    ) {
        String mode = blank(request.getMode())
            ? "SET_DUE_OFFSET"
            : request.getMode().trim().toUpperCase(Locale.ROOT);
        if ("SHIFT_DAYS".equals(mode)) {
            int delta = request.getDeltaDays() == null ? 0 : request.getDeltaDays();
            LocalDate nextDue = originalDueDate.plusDays(delta);
            LocalDate nextIssue = originalIssueDate.plusDays(delta);
            if (nextIssue.isAfter(globalBusinessDate)) {
                nextIssue = globalBusinessDate;
            }
            if (nextIssue.isAfter(nextDue)) {
                nextIssue = nextDue.minusDays(1);
            }
            return new LocalDate[] { nextIssue, nextDue };
        }
        if ("EXACT_DATES".equals(mode)) {
            if (blank(request.getTargetDueDate())) {
                throw new BusinessValidationException(
                    "TIME_WARP_DUE_DATE_REQUIRED",
                    "EXACT_DATES 模式必须指定 targetDueDate"
                );
            }
            LocalDate nextDue = parseDate(request.getTargetDueDate(), "目标到期日");
            LocalDate nextIssue = blank(request.getTargetIssueDate())
                ? originalIssueDate
                : parseDate(request.getTargetIssueDate(), "目标出票日");
            if (nextIssue.isAfter(globalBusinessDate)) {
                nextIssue = globalBusinessDate;
            }
            if (nextIssue.isAfter(nextDue)) {
                nextIssue = nextDue.minusDays(1);
            }
            return new LocalDate[] { nextIssue, nextDue };
        }
        // 默认模式：SET_DUE_OFFSET
        int offset = request.getDueOffsetDays() == null ? 1 : request.getDueOffsetDays();
        LocalDate nextDue = globalBusinessDate.plusDays(offset);
        long originalSpan = Math.max(
            30L,
            Math.min(180L, originalDueDate.toEpochDay() - originalIssueDate.toEpochDay())
        );
        LocalDate nextIssue = nextDue.minusDays(originalSpan);
        if (nextIssue.isAfter(globalBusinessDate)) {
            nextIssue = globalBusinessDate;
        }
        if (nextIssue.isAfter(nextDue)) {
            nextIssue = nextDue.minusDays(1);
        }
        return new LocalDate[] { nextIssue, nextDue };
    }

    private void validateDateInvariants(
        LocalDate issueDate,
        LocalDate dueDate,
        LocalDate globalBusinessDate
    ) {
        if (issueDate.isAfter(globalBusinessDate)) {
            throw new BusinessValidationException(
                "TIME_WARP_ISSUE_DATE_INVALID",
                "目标出票日不得晚于当前营业日 " + DATE.format(globalBusinessDate)
            );
        }
        if (dueDate.isBefore(issueDate)) {
            throw new BusinessValidationException(
                "TIME_WARP_DUE_DATE_INVALID",
                "目标到期日不得早于目标出票日"
            );
        }
        if (dueDate.isAfter(issueDate.plusYears(1))) {
            throw new BusinessValidationException(
                "TIME_WARP_TENOR_TOO_LONG",
                "调期后票据期限不得超过 1 年"
            );
        }
    }

    private LocalDate parseDate(String text, String label) {
        try {
            return LocalDate.parse(text.trim(), DATE);
        } catch (DateTimeParseException exception) {
            throw new BusinessValidationException(
                "TIME_WARP_DATE_FORMAT_INVALID",
                label + "格式必须为 yyyy-MM-dd：" + text
            );
        }
    }

    private String formatSubrange(BillRecord bill) {
        if (bill == null || bill.getRangeStartNo() == null || bill.getRangeEndNo() == null) {
            return null;
        }
        return String.format("%012d,%012d", bill.getRangeStartNo(), bill.getRangeEndNo());
    }

    private boolean blank(String value) {
        return value == null || value.trim().isEmpty();
    }

    private static final class TimeWarpPersistenceSummary {
        private final int updatedBillCount;
        private final int updatedRepoCount;
        private final List<Map<String, Object>> repoDetails;

        private TimeWarpPersistenceSummary(
            int updatedBillCount,
            int updatedRepoCount,
            List<Map<String, Object>> repoDetails
        ) {
            this.updatedBillCount = updatedBillCount;
            this.updatedRepoCount = updatedRepoCount;
            this.repoDetails = repoDetails;
        }
    }
}
