package com.finance.billsim.web;

import com.finance.billsim.domain.BillQueryCriteria;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.service.BackEndorsementDetectionService;
import com.finance.billsim.service.BillGenealogyService;
import com.finance.billsim.service.BillQueryFeedService;
import com.finance.billsim.service.BillSpecimenService;
import com.finance.billsim.service.BillSubjectDisplayCache;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 票据主档查询 API。
 *
 * <p><b>职责契约：</b>HTTP 边界只负责参数规范化、分页编排和结果组装，不修改票据状态，也不替代业务服务执行票据权属和金额判断。
 * <p><b>结构说明：</b>查询结果包含当前页票据、筛选总数、数据库全量状态分布及票据限制统计，供管理端“票据查询”页面展示。
 * <p><b>关键不变量：</b>分页偏移量、页大小和筛选条件必须显式传递到持久化层；空结果仍保留完整分页与统计结构。
 */
@RestController
@RequestMapping("/api/bills")
public class BillAdminController {
    private static final Set<String> VALID_RESTRICTIONS = new HashSet<String>(
        Arrays.asList(
            "FROZEN",
            "STOP_PAYMENT",
            "OVERDUE",
            "SETTLED",
            "NON_TRANSFERABLE",
            "NON_SPLITTABLE",
            "HAS_RISK",
            "BACK_ENDORSED"
        )
    );

    private static final int DEFAULT_COUNT_CAP = 10_000;

    private final BusinessMapper businessMapper;
    private final MessageMapper messageMapper;
    private final BillSpecimenService billSpecimenService;
    private final BillGenealogyService billGenealogyService;
    private final BackEndorsementDetectionService backEndorsementDetectionService;
    private final BillQueryFeedService billQueryFeedService;
    private final BillSubjectDisplayCache billSubjectDisplayCache;

    /**
     * 构造票据查询控制器并注入持久化与 V71 百万级查询性能协作者。
     */
    @Autowired
    public BillAdminController(
        BusinessMapper businessMapper,
        MessageMapper messageMapper,
        BillSpecimenService billSpecimenService,
        BillGenealogyService billGenealogyService,
        BackEndorsementDetectionService backEndorsementDetectionService,
        BillQueryFeedService billQueryFeedService,
        BillSubjectDisplayCache billSubjectDisplayCache
    ) {
        this.businessMapper = businessMapper;
        this.messageMapper = messageMapper;
        this.billSpecimenService = billSpecimenService;
        this.billGenealogyService = billGenealogyService;
        this.backEndorsementDetectionService = backEndorsementDetectionService;
        this.billQueryFeedService = billQueryFeedService;
        this.billSubjectDisplayCache = billSubjectDisplayCache;
    }

    /**
     * 兼容既有 5 参数构造器。
     */
    BillAdminController(
        BusinessMapper businessMapper,
        MessageMapper messageMapper,
        BillSpecimenService billSpecimenService,
        BillGenealogyService billGenealogyService,
        BackEndorsementDetectionService backEndorsementDetectionService
    ) {
        this(
            businessMapper,
            messageMapper,
            billSpecimenService,
            billGenealogyService,
            backEndorsementDetectionService,
            null,
            null
        );
    }

    /**
     * 兼容既有 4 参数构造器。
     */
    BillAdminController(
        BusinessMapper businessMapper,
        MessageMapper messageMapper,
        BillSpecimenService billSpecimenService,
        BillGenealogyService billGenealogyService
    ) {
        this(
            businessMapper,
            messageMapper,
            billSpecimenService,
            billGenealogyService,
            null
        );
    }

    /**
     * 兼容仅校验票样与分页的单元测试构造器。
     *
     * @param businessMapper 票据、业务案例和状态事件持久化接口。
     * @param messageMapper 报文实例与对话链查询接口。
     * @param billSpecimenService 票据正背面票样组装服务。
     */
    BillAdminController(
        BusinessMapper businessMapper,
        MessageMapper messageMapper,
        BillSpecimenService billSpecimenService
    ) {
        this(
            businessMapper,
            messageMapper,
            billSpecimenService,
            new BillGenealogyService(businessMapper)
        );
    }

    /**
     * 兼容仅校验分页和对话链的单元测试构造器。
     *
     * @param businessMapper 票据、业务案例和状态事件持久化接口。
     * @param messageMapper 报文实例与对话链查询接口。
     */
    BillAdminController(BusinessMapper businessMapper, MessageMapper messageMapper) {
        this(
            businessMapper,
            messageMapper,
            null,
            new BillGenealogyService(businessMapper)
        );
    }

    /**
     * 轻量零数据库水位线探针，供前端票据查询页自动刷新按需探测变化。
     */
    @GetMapping("/watermark")
    public Map<String, Object> watermark() {
        if (billQueryFeedService != null) {
            return billQueryFeedService.getWatermark();
        }
        Map<String, Object> fallback = new LinkedHashMap<String, Object>();
        fallback.put("version", 1L);
        fallback.put("latestBillId", 0L);
        fallback.put("total", 0L);
        return fallback;
    }

    /**
     * 分页查询流经模拟器的票据主档（V71 百万级性能架构 + 兼容传统查询）。
     */
    @GetMapping("/page")
    public Map<String, Object> page(
        @RequestParam(name = "page", defaultValue = "0") int page,
        @RequestParam(name = "size", defaultValue = "20") int size,
        @RequestParam(name = "packageNo", defaultValue = "") String packageNo,
        @RequestParam(name = "billType", defaultValue = "") String billType,
        @RequestParam(name = "billStatus", defaultValue = "") String billStatus,
        @RequestParam(name = "circulationFlag", defaultValue = "") String circulationFlag,
        @RequestParam(name = "drawerName", defaultValue = "")
            String drawerName,
        @RequestParam(name = "acceptorName", defaultValue = "")
            String acceptorName,
        @RequestParam(name = "currentHolderName", defaultValue = "")
            String currentHolderName,
        @RequestParam(name = "subrangeStart", required = false) Long subrangeStart,
        @RequestParam(name = "subrangeEnd", required = false) Long subrangeEnd,
        @RequestParam(name = "focusPackageNo", defaultValue = "")
            String focusPackageNo,
        @RequestParam(name = "focusSubrangeStart", required = false)
            Long focusSubrangeStart,
        @RequestParam(name = "focusSubrangeEnd", required = false)
            Long focusSubrangeEnd,
        @RequestParam(name = "restriction", defaultValue = "")
            String restriction,
        @RequestParam(name = "dueDateFrom", defaultValue = "")
            String dueDateFrom,
        @RequestParam(name = "dueDateTo", defaultValue = "")
            String dueDateTo,
        @RequestParam(name = "cursorId", required = false) Long cursorId,
        @RequestParam(name = "cursorCreatedAt", defaultValue = "")
            String cursorCreatedAt,
        @RequestParam(name = "cursorDirection", defaultValue = "")
            String cursorDirection,
        @RequestParam(name = "exactCount", defaultValue = "false")
            boolean exactCount,
        @RequestParam(name = "fuzzyMatch", defaultValue = "false")
            boolean fuzzyMatch,
        @RequestParam(name = "focusMode", defaultValue = "AUTO")
            String focusMode
    ) {
        long startNanos = System.nanoTime();
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 500);
        String safePackageNo = normalized(packageNo);
        String safeBillType = normalized(billType);
        String safeBillStatus = normalized(billStatus);
        String safeCirculationFlag = normalized(circulationFlag);
        String safeDrawerName = normalized(drawerName);
        String safeAcceptorName = normalized(acceptorName);
        String safeCurrentHolderName = normalized(currentHolderName);
        String safeFocusPackageNo = normalized(focusPackageNo);
        String normalizedRestriction =
            normalized(restriction).toUpperCase(Locale.ROOT);
        String safeRestriction = VALID_RESTRICTIONS.contains(normalizedRestriction)
            ? normalizedRestriction
            : "";
        LocalDate safeDueDateFrom = parseDate(dueDateFrom);
        LocalDate safeDueDateTo = parseDate(dueDateTo);

        if (billQueryFeedService != null && billSubjectDisplayCache != null) {
            return executeOptimizedBillPage(
                startNanos,
                safePage,
                safeSize,
                safePackageNo,
                safeBillType,
                safeBillStatus,
                safeCirculationFlag,
                safeDrawerName,
                safeAcceptorName,
                safeCurrentHolderName,
                subrangeStart,
                subrangeEnd,
                safeFocusPackageNo,
                focusSubrangeStart,
                focusSubrangeEnd,
                safeRestriction,
                safeDueDateFrom,
                safeDueDateTo,
                cursorId,
                parseDateTime(cursorCreatedAt),
                cursorDirection,
                exactCount,
                fuzzyMatch,
                focusMode
            );
        }

        return executeLegacyBillPage(
            startNanos,
            safePage,
            safeSize,
            safePackageNo,
            safeBillType,
            safeBillStatus,
            safeCirculationFlag,
            safeDrawerName,
            safeAcceptorName,
            safeCurrentHolderName,
            subrangeStart,
            subrangeEnd,
            safeFocusPackageNo,
            focusSubrangeStart,
            focusSubrangeEnd,
            safeRestriction,
            safeDueDateFrom,
            safeDueDateTo
        );
    }

    /**
     * 兼容既有 17 参数票据分页入口。
     */
    public Map<String, Object> page(
        int page,
        int size,
        String packageNo,
        String billType,
        String billStatus,
        String circulationFlag,
        String drawerName,
        String acceptorName,
        String currentHolderName,
        Long subrangeStart,
        Long subrangeEnd,
        String focusPackageNo,
        Long focusSubrangeStart,
        Long focusSubrangeEnd,
        String restriction,
        String dueDateFrom,
        String dueDateTo
    ) {
        return page(
            page,
            size,
            packageNo,
            billType,
            billStatus,
            circulationFlag,
            drawerName,
            acceptorName,
            currentHolderName,
            subrangeStart,
            subrangeEnd,
            focusPackageNo,
            focusSubrangeStart,
            focusSubrangeEnd,
            restriction,
            dueDateFrom,
            dueDateTo,
            null,
            "",
            "",
            false,
            false,
            "AUTO"
        );
    }

    /**
     * V71 百万级票据高性能分页执行通道：
     * SARGable 索引路由 + 尾号反转 + 内存主体反查与 O(1) 名称补齐 + 回头票物化零 N+1
     * + 16 槽分桶汇总表 + (created_at, id) Keyset 复合游标 / 末页反序 / 锚点直达 + 封顶计数。
     */
    private Map<String, Object> executeOptimizedBillPage(
        long startNanos,
        int safePage,
        int safeSize,
        String safePackageNo,
        String safeBillType,
        String safeBillStatus,
        String safeCirculationFlag,
        String safeDrawerName,
        String safeAcceptorName,
        String safeCurrentHolderName,
        Long subrangeStart,
        Long subrangeEnd,
        String safeFocusPackageNo,
        Long focusSubrangeStart,
        Long focusSubrangeEnd,
        String safeRestriction,
        LocalDate safeDueDateFrom,
        LocalDate safeDueDateTo,
        Long cursorId,
        LocalDateTime cursorCreatedAt,
        String cursorDirection,
        boolean exactCount,
        boolean fuzzyMatch,
        String focusMode
    ) {
        BillQueryCriteria criteria = new BillQueryCriteria();
        criteria.setPackageNo(safePackageNo);
        criteria.setBillType(safeBillType);
        criteria.setBillStatus(safeBillStatus);
        criteria.setCirculationFlag(safeCirculationFlag);
        criteria.setSubrangeStart(subrangeStart);
        criteria.setSubrangeEnd(subrangeEnd);
        criteria.setRestriction(safeRestriction);
        criteria.setDueDateFrom(safeDueDateFrom);
        criteria.setDueDateTo(safeDueDateTo);
        criteria.setDrawerName(safeDrawerName);
        criteria.setAcceptorName(safeAcceptorName);
        criteria.setCurrentHolderName(safeCurrentHolderName);
        criteria.setFuzzyMatch(fuzzyMatch);
        criteria.resolveMatchModes();
        billSubjectDisplayCache.populatePartyNameFilters(criteria);

        BillQueryFeedService.StatsSnapshot statsSnapshot = billQueryFeedService.getStatsSnapshot();

        // 1. 解析跨列表跳转目标票据主键与入库时间。
        Long focusBillId = null;
        LocalDateTime focusCreatedAt = null;
        if (!safeFocusPackageNo.isEmpty()) {
            BillRecord anchor = resolveFocusBillAnchor(
                safeFocusPackageNo,
                focusSubrangeStart,
                focusSubrangeEnd
            );
            if (anchor != null) {
                focusBillId = anchor.getId();
                focusCreatedAt = anchor.getCreatedAt();
            }
        }

        // 2. 主体名称字典零命中时直接 0ms 短路返回空结果。
        if (criteria.isShortCircuitEmpty()) {
            return buildOptimizedResult(
                startNanos,
                Collections.<BillRecord>emptyList(),
                0L,
                true,
                safePage,
                safeSize,
                false,
                false,
                false,
                focusBillId,
                false,
                0,
                statsSnapshot
            );
        }

        String normalizedCursorDir = cursorDirection == null ? "" : cursorDirection.trim().toUpperCase(Locale.ROOT);
        if (!"NEXT".equals(normalizedCursorDir)
            && !"PREV".equals(normalizedCursorDir)
            && !"LAST".equals(normalizedCursorDir)
            && !"ANCHOR".equals(normalizedCursorDir)) {
            normalizedCursorDir = "";
        }
        if (("NEXT".equals(normalizedCursorDir)
            || "PREV".equals(normalizedCursorDir)
            || "ANCHOR".equals(normalizedCursorDir))
            && (cursorId == null || cursorCreatedAt == null)) {
            normalizedCursorDir = "";
        }

        // 3. 单维度汇总 O(1) fast-path（无筛选、7 个快捷芯片、或单一票据状态直接读分桶汇总表）。
        boolean totalExact = true;
        long total = -1L;
        String singleStatKey = criteria.resolveSingleStatKey();
        if (singleStatKey != null && statsSnapshot.fromStatsTable) {
            Long statVal = statsSnapshot.totalsByKey.get(singleStatKey);
            total = statVal == null ? 0L : statVal.longValue();
            totalExact = true;
        }

        // 4. 跨列表聚焦定位（超 1 万行阈值自动切 0 OFFSET 锚点视图）。
        boolean anchorMode = false;
        boolean focusBillFound = false;
        int focusBillPage = 0;
        if (focusBillId != null) {
            criteria.setFocusBillId(focusBillId);
            criteria.setFocusCreatedAt(focusCreatedAt);
            Long matched = businessMapper.countBillSearchById(criteria);
            if (matched != null && matched.longValue() > 0L) {
                focusBillFound = true;
                String safeFocusMode = focusMode == null ? "AUTO" : focusMode.trim().toUpperCase(Locale.ROOT);
                boolean forceAnchor = "ANCHOR".equals(safeFocusMode) || focusCreatedAt == null;
                if (!forceAnchor) {
                    criteria.setCountCap(DEFAULT_COUNT_CAP + 1);
                    Long beforeCount = businessMapper.countBillSearchBefore(criteria);
                    long safeBefore = beforeCount == null ? 0L : beforeCount.longValue();
                    if (safeBefore <= DEFAULT_COUNT_CAP) {
                        focusBillPage = (int) (safeBefore / safeSize);
                    } else {
                        forceAnchor = true;
                    }
                }
                if (forceAnchor && focusCreatedAt != null) {
                    anchorMode = true;
                    normalizedCursorDir = "ANCHOR";
                    cursorId = focusBillId;
                    cursorCreatedAt = focusCreatedAt;
                    focusBillPage = safePage;
                }
            }
        }

        // 5. 末页模式计算精确尾页行数。
        int fetchSize = safeSize;
        if ("LAST".equals(normalizedCursorDir)) {
            if (total < 0L) {
                criteria.setCountCap(exactCount ? null : DEFAULT_COUNT_CAP + 1);
                Long counted = businessMapper.countBillSearch(criteria);
                long rawCount = counted == null ? 0L : counted.longValue();
                if (!exactCount && rawCount > DEFAULT_COUNT_CAP) {
                    total = DEFAULT_COUNT_CAP;
                    totalExact = false;
                } else {
                    total = rawCount;
                    totalExact = true;
                }
            }
            if (totalExact && total > 0L) {
                int remainder = (int) (total % safeSize);
                fetchSize = remainder == 0 ? safeSize : remainder;
                safePage = (int) ((total - 1L) / safeSize);
            } else if (!totalExact && total > 0L) {
                // 封顶计数场景（超过 1 万行未请求精确统计）：末页仍按满页取最旧记录，
                // 并将页码推进到封顶末页，避免返回 page=0 误判为首页实时尾流。
                safePage = (int) ((total - 1L) / safeSize);
            }
        }

        // 6. 执行单次高性能分页查询（多取 1 行精准判定 hasNext / hasPrev）。
        int fetchLimit = fetchSize + 1;
        criteria.setCursorDirection(normalizedCursorDir);
        criteria.setCursorId(cursorId);
        criteria.setCursorCreatedAt(cursorCreatedAt);
        criteria.setLimit(fetchLimit);
        criteria.setOffset(normalizedCursorDir.isEmpty() ? safePage * safeSize : 0);

        List<BillRecord> rawItems = (total == 0L)
            ? Collections.<BillRecord>emptyList()
            : businessMapper.searchBillPage(criteria);
        if (rawItems == null) {
            rawItems = Collections.emptyList();
        }

        boolean hasMoreInFetchDirection = rawItems.size() > fetchSize;
        List<BillRecord> items = hasMoreInFetchDirection
            ? new ArrayList<BillRecord>(rawItems.subList(0, fetchSize))
            : new ArrayList<BillRecord>(rawItems);

        boolean hasNext;
        boolean hasPrev;
        if ("PREV".equals(normalizedCursorDir)) {
            Collections.reverse(items);
            hasPrev = hasMoreInFetchDirection;
            hasNext = !items.isEmpty();
            if (!hasPrev && items.size() < safeSize && total != 0L) {
                criteria.setCursorDirection("");
                criteria.setCursorId(null);
                criteria.setCursorCreatedAt(null);
                criteria.setOffset(0);
                criteria.setLimit(safeSize + 1);
                List<BillRecord> firstRaw = businessMapper.searchBillPage(criteria);
                if (firstRaw != null) {
                    hasNext = firstRaw.size() > safeSize;
                    items = hasNext
                        ? new ArrayList<BillRecord>(firstRaw.subList(0, safeSize))
                        : new ArrayList<BillRecord>(firstRaw);
                }
                safePage = 0;
            }
        } else if ("LAST".equals(normalizedCursorDir)) {
            Collections.reverse(items);
            hasNext = false;
            hasPrev = hasMoreInFetchDirection;
        } else if ("NEXT".equals(normalizedCursorDir)) {
            hasNext = hasMoreInFetchDirection;
            hasPrev = true;
        } else if ("ANCHOR".equals(normalizedCursorDir)) {
            anchorMode = true;
            hasNext = hasMoreInFetchDirection;
            hasPrev = true;
        } else {
            hasNext = hasMoreInFetchDirection;
            hasPrev = safePage > 0;
        }

        // 7. 零开销总条数短路：第 0 页无下一页直接得精确 total，免跑 COUNT(*)。
        if (total < 0L) {
            if (normalizedCursorDir.isEmpty() && safePage == 0 && !hasNext) {
                total = items.size();
                totalExact = true;
            } else {
                criteria.setCountCap(exactCount ? null : DEFAULT_COUNT_CAP + 1);
                Long counted = businessMapper.countBillSearch(criteria);
                long rawCount = counted == null ? 0L : counted.longValue();
                if (!exactCount && rawCount > DEFAULT_COUNT_CAP) {
                    total = DEFAULT_COUNT_CAP;
                    totalExact = false;
                } else {
                    total = rawCount;
                    totalExact = true;
                }
            }
        }

        // 8. 进程内存 O(1) 补齐四方参与方名称（彻底告别 subjectNameCte）；
        //    回头票字段已由 V71 物化列直出，零 N+1 查询。
        billSubjectDisplayCache.enrichAll(items);
        normalizeUnmaterializedBackEndorseFields(items);

        return buildOptimizedResult(
            startNanos,
            items,
            total,
            totalExact,
            safePage,
            safeSize,
            hasNext,
            hasPrev,
            anchorMode,
            focusBillId,
            focusBillFound,
            focusBillPage,
            statsSnapshot
        );
    }

    private Map<String, Object> buildOptimizedResult(
        long startNanos,
        List<BillRecord> items,
        long total,
        boolean totalExact,
        int safePage,
        int safeSize,
        boolean hasNext,
        boolean hasPrev,
        boolean anchorMode,
        Long focusBillId,
        boolean focusBillFound,
        int focusBillPage,
        BillQueryFeedService.StatsSnapshot statsSnapshot
    ) {
        BillRecord first = items.isEmpty() ? null : items.get(0);
        BillRecord last = items.isEmpty() ? null : items.get(items.size() - 1);

        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("items", items);
        result.put("total", total);
        result.put("totalExact", totalExact);
        result.put("totalCap", DEFAULT_COUNT_CAP);
        result.put("page", safePage);
        result.put("size", safeSize);
        result.put("hasNext", hasNext);
        result.put("hasPrev", hasPrev);
        result.put("prevCursorId", first == null ? null : first.getId());
        result.put("prevCursorCreatedAt", first == null ? null : first.getCreatedAt());
        result.put("nextCursorId", last == null ? null : last.getId());
        result.put("nextCursorCreatedAt", last == null ? null : last.getCreatedAt());
        result.put("anchorMode", anchorMode);
        result.put("focusBillId", focusBillId);
        result.put("focusBillFound", focusBillFound);
        result.put("focusBillPage", focusBillPage);
        result.put("statusCounts", statsSnapshot.statusCounts);
        result.put("summary", statsSnapshot.summary);
        result.put("feedVersion", billQueryFeedService.getCurrentFeedVersion());
        result.put("queryTimeMs", Math.max(0L, (System.nanoTime() - startNanos) / 1_000_000L));
        return result;
    }

    private void normalizeUnmaterializedBackEndorseFields(List<BillRecord> items) {
        for (BillRecord bill : items) {
            if (bill == null) {
                continue;
            }
            if (bill.getBackEndorsed() == null) {
                bill.setBackEndorsed(Boolean.FALSE);
            }
            if (bill.getCurrentlyBackEndorsed() == null) {
                bill.setCurrentlyBackEndorsed(Boolean.FALSE);
            }
            if (bill.getBackEndorseType() == null || bill.getBackEndorseType().isEmpty()) {
                bill.setBackEndorseType(BackEndorsementDetectionService.TYPE_NONE);
            }
            if (bill.getBackEndorseCount() == null) {
                bill.setBackEndorseCount(0);
            }
        }
    }

    private Map<String, Object> executeLegacyBillPage(
        long startNanos,
        int safePage,
        int safeSize,
        String safePackageNo,
        String safeBillType,
        String safeBillStatus,
        String safeCirculationFlag,
        String safeDrawerName,
        String safeAcceptorName,
        String safeCurrentHolderName,
        Long subrangeStart,
        Long subrangeEnd,
        String safeFocusPackageNo,
        Long focusSubrangeStart,
        Long focusSubrangeEnd,
        String safeRestriction,
        LocalDate safeDueDateFrom,
        LocalDate safeDueDateTo
    ) {
        long total = businessMapper.countBillPageFiltered(
            safePackageNo,
            safeBillType,
            safeBillStatus,
            safeCirculationFlag,
            safeDrawerName,
            safeAcceptorName,
            safeCurrentHolderName,
            subrangeStart,
            subrangeEnd,
            safeRestriction,
            safeDueDateFrom,
            safeDueDateTo
        );
        List<BillRecord> items = total == 0
            ? Collections.<BillRecord>emptyList()
            : businessMapper.findBillPageFiltered(
                safePage * safeSize,
                safeSize,
                safePackageNo,
                safeBillType,
                safeBillStatus,
                safeCirculationFlag,
                safeDrawerName,
                safeAcceptorName,
                safeCurrentHolderName,
                subrangeStart,
                subrangeEnd,
                safeRestriction,
                safeDueDateFrom,
                safeDueDateTo
            );

        if (backEndorsementDetectionService != null && !items.isEmpty()) {
            backEndorsementDetectionService.enrichBills(items);
        }

        Long focusBillId = null;
        boolean focusBillFound = false;
        int focusBillPage = 0;
        if (!safeFocusPackageNo.isEmpty()) {
            focusBillId = resolveFocusBillId(
                safeFocusPackageNo,
                focusSubrangeStart,
                focusSubrangeEnd
            );
        }
        if (focusBillId != null) {
            long matching = businessMapper.countBillPageByIdFiltered(
                focusBillId,
                safePackageNo,
                safeBillType,
                safeBillStatus,
                safeCirculationFlag,
                safeDrawerName,
                safeAcceptorName,
                safeCurrentHolderName,
                subrangeStart,
                subrangeEnd,
                safeRestriction,
                safeDueDateFrom,
                safeDueDateTo
            );
            if (matching > 0) {
                long before = businessMapper.countBillPageBeforeFiltered(
                    focusBillId,
                    safePackageNo,
                    safeBillType,
                    safeBillStatus,
                    safeCirculationFlag,
                    safeDrawerName,
                    safeAcceptorName,
                    safeCurrentHolderName,
                    subrangeStart,
                    subrangeEnd,
                    safeRestriction,
                    safeDueDateFrom,
                    safeDueDateTo
                );
                focusBillFound = true;
                focusBillPage = (int) (before / safeSize);
            }
        }

        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("items", items);
        result.put("total", total);
        result.put("totalExact", true);
        result.put("page", safePage);
        result.put("size", safeSize);
        result.put("focusBillId", focusBillId);
        result.put("focusBillFound", focusBillFound);
        result.put("focusBillPage", focusBillPage);
        result.put("statusCounts", businessMapper.countBillStatuses());
        result.put("summary", businessMapper.summarizeBills());
        result.put("queryTimeMs", Math.max(0L, (System.nanoTime() - startNanos) / 1_000_000L));
        return result;
    }

    /**
     * 兼容既有集成测试的 14 参数票据分页入口。
     *
     * @param page 从 0 开始的页码。
     * @param size 每页记录数。
     * @param packageNo 票据包号模糊查询条件。
     * @param billType 票据种类精确查询条件。
     * @param billStatus 票据业务状态精确查询条件。
     * @param circulationFlag 票据流通状态精确查询条件。
     * @param drawerName 出票人账户名称模糊查询条件。
     * @param acceptorName 承兑人账户名称模糊查询条件。
     * @param currentHolderName 当前持票人账户名称模糊查询条件。
     * @param subrangeStart 子票区间起始序号下限。
     * @param subrangeEnd 子票区间截止序号上限。
     * @param focusPackageNo 需要定位的票据包号。
     * @param focusSubrangeStart 定位子票区间起始序号。
     * @param focusSubrangeEnd 定位子票区间截止序号。
     * @return 返回票据分页与定位结果。
     */
    public Map<String, Object> page(
        int page,
        int size,
        String packageNo,
        String billType,
        String billStatus,
        String circulationFlag,
        String drawerName,
        String acceptorName,
        String currentHolderName,
        Long subrangeStart,
        Long subrangeEnd,
        String focusPackageNo,
        Long focusSubrangeStart,
        Long focusSubrangeEnd
    ) {
        return page(
            page,
            size,
            packageNo,
            billType,
            billStatus,
            circulationFlag,
            drawerName,
            acceptorName,
            currentHolderName,
            subrangeStart,
            subrangeEnd,
            focusPackageNo,
            focusSubrangeStart,
            focusSubrangeEnd,
            "",
            "",
            ""
        );
    }

    /**
     * 解析跨列表跳转的目标票据主键。
     *
     * <p>实现要点：优先按包号和子票区间精确匹配；区间未命中或未提供区间时退化为仅按包号
     * 查找最近创建的票据，避免报文里的历史区间与当前票据主档区间不一致时无法定位。
     *
     * @param packageNo 票据包号精确查询条件。
     * @param subrangeStart 子票区间起始序号，可为空。
     * @param subrangeEnd 子票区间截止序号，可为空。
     *
     * @return 返回目标票据主键；没有匹配票据时返回 null。
     */
    private Long resolveFocusBillId(
        String packageNo,
        Long subrangeStart,
        Long subrangeEnd
    ) {
        Long billId = null;
        if (subrangeStart != null && subrangeEnd != null) {
            billId = businessMapper.findFocusBillId(
                packageNo,
                subrangeStart,
                subrangeEnd
            );
        }
        if (billId == null) {
            billId = businessMapper.findFocusBillId(packageNo, null, null);
        }
        return billId;
    }

    private BillRecord resolveFocusBillAnchor(
        String packageNo,
        Long subrangeStart,
        Long subrangeEnd
    ) {
        BillRecord anchor = null;
        if (subrangeStart != null && subrangeEnd != null) {
            anchor = businessMapper.findFocusBillAnchor(
                packageNo,
                subrangeStart,
                subrangeEnd
            );
        }
        if (anchor == null) {
            anchor = businessMapper.findFocusBillAnchor(packageNo, null, null);
        }
        return anchor;
    }

    /**
     * 查询单张票据详情，供票据查询页和日终明细抽屉展示票据要素、参与方名称和状态标记。
     *
     * <p>实现要点：按主键读取票据并带出出票人、承兑人、收款人和当前持票人的账户名称；
     * 只读查询，不修改票据状态和权属。
     *
     * @param id 票据数据库主键。
     *
     * @return 返回票据详情；票据不存在时返回 404。
     */
    @GetMapping("/{id}")
    public ResponseEntity<BillRecord> detail(@PathVariable("id") Long id) {
        BillRecord bill = businessMapper.findBillDetailById(id);
        if (bill == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(bill);
    }

    /**
     * 查询单张票据的正背面标准票样展示快照。
     *
     * <p>实现要点：委托 {@link BillSpecimenService} 聚合票据主档、业务日期、参与方主数据、
     * 背面历史行为链和贸易背景摘要，供管理端“票面正背面”弹窗直接渲染。
     *
     * @param id 票据数据库主键。
     *
     * @return 返回票样快照；票据不存在时返回 404。
     */
    @GetMapping("/{id}/specimen")
    public ResponseEntity<Map<String, Object>> specimen(@PathVariable("id") Long id) {
        if (billSpecimenService == null) {
            return ResponseEntity.notFound().build();
        }
        Map<String, Object> specimen = billSpecimenService.loadSpecimen(id);
        if (specimen == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(specimen);
    }

    /**
     * 查询指定票据所属 30 位票据包的子票基因谱系图（区间比例条、多代拆票树与拆票时间线）。
     *
     * <p>实现要点：委托 {@link BillGenealogyService} 只读聚合全包全部子票、拆票业务案例及状态事件计数，
     * 不修改任何票据状态。
     *
     * @param id 票据数据库主键。
     *
     * @return 返回子票基因谱系图视图模型；票据不存在时返回 404。
     */
    @GetMapping("/{id}/genealogy")
    public ResponseEntity<Map<String, Object>> genealogy(@PathVariable("id") Long id) {
        if (billGenealogyService == null) {
            return ResponseEntity.notFound().build();
        }
        Map<String, Object> genealogy = billGenealogyService.loadGenealogy(id);
        if (genealogy == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(genealogy);
    }

    /**
     * 查询指定票据生命周期内覆盖该票据子票区间的报文，供票据查询页展示对话链。
     *
     * <p>实现要点：先按主键确认票据存在，再按包号和子票区间覆盖关系读取报文；
     * 报文区间起止必须同时包住选中票据的起止，整包报文和包级报文保留。选中票据是
     * 拆票后继续持有的剩余包时，额外补充拆出其子票的业务申请报文，供页面标注拆票步骤。
     *
     * @param id 票据数据库主键。
     *
     * @return 返回覆盖该票据区间以及拆出其子票的报文列表；票据不存在时返回 404。
     */
    @GetMapping("/{id}/conversation")
    public ResponseEntity<List<MessageRecord>> conversation(@PathVariable("id") Long id) {
        BillRecord bill = businessMapper.findBillById(id);
        if (bill == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(
            messageMapper.findByPackageAndSubrangeCoverage(
                bill.getPackageNo(),
                bill.getId(),
                bill.getRangeStartNo(),
                bill.getRangeEndNo()
            )
        );
    }

    /**
     * 将可选文本查询参数转换为去除首尾空白的稳定值。
     *
     * <p>实现要点：空值转换为空字符串，其余值执行首尾空白裁剪，保证 Mapper 参数稳定。
     *
     * @param value 原始请求参数。
     * @return 空参数返回空字符串，其他值返回去除首尾空白后的文本。
     */
    private String normalized(String value) {
        return value == null ? "" : value.trim();
    }

    /**
     * 解析 `yyyy-MM-dd` 格式的日期查询条件；空白或格式非法时返回 null 表示不限制。
     *
     * @param value 日期字符串。
     * @return 解析后的日期对象或 null。
     */
    private static LocalDate parseDate(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        try {
            return LocalDate.parse(trimmed);
        } catch (DateTimeParseException error) {
            return null;
        }
    }

    private static LocalDateTime parseDateTime(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        try {
            return LocalDateTime.parse(trimmed);
        } catch (DateTimeParseException error) {
            return null;
        }
    }
}
