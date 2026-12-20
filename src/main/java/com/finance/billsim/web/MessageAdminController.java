package com.finance.billsim.web;

import com.finance.billsim.catalog.MessageCatalogService;
import com.finance.billsim.catalog.MessageCodeSearchNormalizer;
import com.finance.billsim.domain.DeliveryAttemptRecord;
import com.finance.billsim.domain.DownlinkTaskRecord;
import com.finance.billsim.domain.MessagePayloadRecord;
import com.finance.billsim.domain.MessageQueryCriteria;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.ProtocolFailureRecord;
import com.finance.billsim.domain.ProtocolFailureSummary;
import com.finance.billsim.domain.ProtocolReprocessAttemptRecord;
import com.finance.billsim.persistence.mapper.DownlinkMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.SimulationMapper;
import com.finance.billsim.service.MessageQueryFeedService;
import com.finance.billsim.service.ProtocolFailureReprocessService;
import com.finance.billsim.service.ProtocolReprocessResult;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 报文列表、详情、对话链和协议失败查询 API。
 *
 * <p><b>职责契约：</b>HTTP 边界：本类只负责请求绑定、管理查询或服务调用，不直接访问数据库，也不替代服务层执行金额、状态和权属校验。
 * <p><b>结构说明：</b>对外 HTTP 动作包括 `MessageAdminController`、`dashboard`、`messages`、`messagePage`、`message`、`payload`、`conversation`、`protocolFailures`；返回对象直接决定管理端可观察的数据结构。
 * <p><b>关键不变量：</b>HTTP 层不得吞掉业务错误码；请求参数和服务返回值必须保持可追踪。
 */
@RestController
@RequestMapping("/api")
public class MessageAdminController {
    private static final Set<String> VALID_FAILURE_STAGES = new HashSet<String>(
        Arrays.asList("HEADER", "XSD", "XML", "PROTOCOL", "SYSTEM")
    );
    private static final Set<String> VALID_RESOLUTION_STATUSES = new HashSet<String>(
        Arrays.asList(
            "UNRESOLVED",
            "OPEN",
            "STILL_FAILED",
            "FAILED",
            "REPROCESSED",
            "ALREADY_PROCESSED"
        )
    );

    private static final Set<String> VALID_ROUTE_MATCH_TYPES = new HashSet<String>(
        Arrays.asList(
            "MANUAL_OVERRIDE",
            "UI_DEFAULT_CHANNEL",
            "BILL_CLAIM",
            "LINEAGE",
            "RULE_PATTERN",
            "CHANNEL_DEFAULT",
            "GLOBAL_DEFAULT",
            "NONE"
        )
    );

    private static final int DEFAULT_COUNT_CAP = 10_000;

    private final MessageMapper messageMapper;
    private final SimulationMapper simulationMapper;
    private final ProtocolFailureReprocessService reprocessService;
    private final MessageCatalogService messageCatalogService;
    private final DownlinkMapper downlinkMapper;
    private MessageQueryFeedService messageQueryFeedService;

    /**
     * 兼容构造器（测试或不注入下行任务查询时使用）。
     */
    public MessageAdminController(
        MessageMapper messageMapper,
        SimulationMapper simulationMapper,
        ProtocolFailureReprocessService reprocessService,
        MessageCatalogService messageCatalogService
    ) {
        this(messageMapper, simulationMapper, reprocessService, messageCatalogService, null);
    }

    /**
     * 构造 `MessageAdminController` 并保存运行期协作者。
     */
    @Autowired
    public MessageAdminController(
        MessageMapper messageMapper,
        SimulationMapper simulationMapper,
        ProtocolFailureReprocessService reprocessService,
        MessageCatalogService messageCatalogService,
        DownlinkMapper downlinkMapper
    ) {
        this.messageMapper = messageMapper;
        this.simulationMapper = simulationMapper;
        this.reprocessService = reprocessService;
        this.messageCatalogService = messageCatalogService;
        this.downlinkMapper = downlinkMapper;
    }

    /**
     * 注入可选的报文查询水位线与分桶统计服务（运行期自动注入；单测直构时为 null 保持兼容）。
     *
     * @param messageQueryFeedService 报文查询水位线与统计服务。
     */
    @Autowired(required = false)
    public void setMessageQueryFeedService(MessageQueryFeedService messageQueryFeedService) {
        this.messageQueryFeedService = messageQueryFeedService;
    }

    /**
     * 响应 `dashboard` 管理查询，读取报文、交易、票据或待办台账并转换为 HTTP JSON。
     *
     * <p>实现要点：优先从 16 槽分桶汇总表与短缓存读取，避免百万级全表 COUNT。
     *
     * @return 返回 `Map<String, Object>` 类型的处理结果。
     */
    @GetMapping("/dashboard")
    public Map<String, Object> dashboard() {
        if (messageQueryFeedService != null) {
            return messageQueryFeedService.getDashboardStats();
        }
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("total", messageMapper.countAll());
        result.put("statusCounts", messageMapper.countByStatus());
        return result;
    }

    /**
     * 报文列表轻量水位线探针（纯内存 O(1) 读取，0 次全表扫描），供前端自动刷新按需触发列表拉取。
     *
     * @return 包含 {@code version}、{@code latestMessageId} 与 {@code total} 的快照。
     */
    @GetMapping("/messages/watermark")
    public Map<String, Object> messageWatermark() {
        if (messageQueryFeedService != null) {
            return messageQueryFeedService.getWatermark();
        }
        Map<String, Object> fallback = new LinkedHashMap<String, Object>();
        Long total = messageMapper.countAll();
        fallback.put("version", total == null ? 0L : total.longValue());
        fallback.put("latestMessageId", 0L);
        fallback.put("total", total == null ? 0L : total.longValue());
        return fallback;
    }

    /**
     * 响应 `messages` 管理查询，读取报文、交易、票据或待办台账并转换为 HTTP JSON。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * @param page 分页页码，从 0 开始并用于计算 SQL 偏移量。
     * @param size 分页每页记录数。
     *
     * @return 返回报文记录结果列表；空集合表示查询成功但无匹配记录。
     */
    @GetMapping("/messages")
    public List<MessageRecord> messages(
        @RequestParam(name = "page", defaultValue = "0") int page,
        @RequestParam(name = "size", defaultValue = "50") int size
    ) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 200);
        return messageMapper.findRecent(safePage * safeSize, safeSize);
    }

    /**
     * 处理 `messagePage` HTTP 请求，绑定请求参数、调用对应业务服务并返回响应。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * @param page 分页页码，从 0 开始并用于计算 SQL 偏移量。
     * @param size 分页每页记录数。
     * @param messageCode CPES 报文编号。
     * @param originalMessageCode 当前处理的原报文编号。
     * @param packageNo 30 位 CPES 票据包号。
     * @param subrangeStart 子票区间起始序号下限。
     * @param subrangeEnd 子票区间截止序号上限。
     * @param billType 票据种类精确查询条件（AC01/AC02）。
     * @param messageId 本次报文或传输消息的业务标识。
     * @param originalMessageId 需要关联或应答的原报文标识。
     * @param channelCode 渠道号，匹配发送或接收渠道；`000000` 表示票交所。
     * @param direction 传输方向：`U` 上行（渠道到票交所）、`D` 下行（票交所到渠道）。
     * @param processingStatus 报文处理状态，按状态码精确匹配。
     * @param timeFrom 时间下界，按 `yyyy-MM-dd` 解析为当天 00:00:00（含）。
     * @param timeTo 时间上界，按 `yyyy-MM-dd` 解析为次日 00:00:00（不含），即包含截止日期当天。
     * @param focusMessageId 跨页跳转需要定位的目标报文主键，可为空。
     *
     * @return 返回 `Map<String, Object>` 类型的处理结果。
     */
    /**
     * 兼容未传入发送状态和业务消息定位参数的调用重载。
     *
     * @return 返回报文分页结果映射。
     */
    public Map<String, Object> messagePage(
        int page,
        int size,
        String messageCode,
        String originalMessageCode,
        String packageNo,
        Long subrangeStart,
        Long subrangeEnd,
        String billType,
        String messageId,
        String originalMessageId,
        String channelCode,
        String direction,
        String processingStatus,
        String timeFrom,
        String timeTo,
        Long focusMessageId
    ) {
        return messagePage(
            page,
            size,
            messageCode,
            originalMessageCode,
            packageNo,
            subrangeStart,
            subrangeEnd,
            billType,
            messageId,
            originalMessageId,
            channelCode,
            direction,
            processingStatus,
            "",
            "",
            "",
            timeFrom,
            timeTo,
            focusMessageId,
            ""
        );
    }

    /**
     * 兼容未传入投递路由筛选和业务消息定位参数的调用重载。
     *
     * @return 返回报文分页结果映射。
     */
    public Map<String, Object> messagePage(
        int page,
        int size,
        String messageCode,
        String originalMessageCode,
        String packageNo,
        Long subrangeStart,
        Long subrangeEnd,
        String billType,
        String messageId,
        String originalMessageId,
        String channelCode,
        String direction,
        String processingStatus,
        String sendStatus,
        String timeFrom,
        String timeTo,
        Long focusMessageId
    ) {
        return messagePage(
            page,
            size,
            messageCode,
            originalMessageCode,
            packageNo,
            subrangeStart,
            subrangeEnd,
            billType,
            messageId,
            originalMessageId,
            channelCode,
            direction,
            processingStatus,
            sendStatus,
            "",
            "",
            timeFrom,
            timeTo,
            focusMessageId,
            ""
        );
    }

    /**
     * 兼容未传入投递地址和路由命中级别参数的调用重载。
     *
     * @return 返回报文分页结果映射。
     */
    public Map<String, Object> messagePage(
        int page,
        int size,
        String messageCode,
        String originalMessageCode,
        String packageNo,
        Long subrangeStart,
        Long subrangeEnd,
        String billType,
        String messageId,
        String originalMessageId,
        String channelCode,
        String direction,
        String processingStatus,
        String sendStatus,
        String timeFrom,
        String timeTo,
        Long focusMessageId,
        String focusBusinessMessageId
    ) {
        return messagePage(
            page,
            size,
            messageCode,
            originalMessageCode,
            packageNo,
            subrangeStart,
            subrangeEnd,
            billType,
            messageId,
            originalMessageId,
            channelCode,
            direction,
            processingStatus,
            sendStatus,
            "",
            "",
            timeFrom,
            timeTo,
            focusMessageId,
            focusBusinessMessageId
        );
    }

    /**
     * 兼容未传入游标、封顶计数与模糊模式参数的调用重载。
     *
     * @return 返回报文分页结果映射。
     */
    public Map<String, Object> messagePage(
        int page,
        int size,
        String messageCode,
        String originalMessageCode,
        String packageNo,
        Long subrangeStart,
        Long subrangeEnd,
        String billType,
        String messageId,
        String originalMessageId,
        String channelCode,
        String direction,
        String processingStatus,
        String sendStatus,
        String deliveryEndpoint,
        String routeMatchType,
        String timeFrom,
        String timeTo,
        Long focusMessageId,
        String focusBusinessMessageId
    ) {
        return messagePage(
            page,
            size,
            messageCode,
            originalMessageCode,
            packageNo,
            subrangeStart,
            subrangeEnd,
            billType,
            messageId,
            originalMessageId,
            channelCode,
            direction,
            processingStatus,
            sendStatus,
            deliveryEndpoint,
            routeMatchType,
            timeFrom,
            timeTo,
            focusMessageId,
            focusBusinessMessageId,
            null,
            "",
            false,
            false,
            true,
            "AUTO"
        );
    }

    @GetMapping("/messages/page")
    public Map<String, Object> messagePage(
        @RequestParam(name = "page", defaultValue = "0") int page,
        @RequestParam(name = "size", defaultValue = "20") int size,
        @RequestParam(name = "messageCode", defaultValue = "") String messageCode,
        @RequestParam(name = "originalMessageCode", defaultValue = "") String originalMessageCode,
        @RequestParam(name = "packageNo", defaultValue = "") String packageNo,
        @RequestParam(name = "subrangeStart", required = false) Long subrangeStart,
        @RequestParam(name = "subrangeEnd", required = false) Long subrangeEnd,
        @RequestParam(name = "billType", defaultValue = "") String billType,
        @RequestParam(name = "messageId", defaultValue = "") String messageId,
        @RequestParam(name = "originalMessageId", defaultValue = "") String originalMessageId,
        @RequestParam(name = "channelCode", defaultValue = "") String channelCode,
        @RequestParam(name = "direction", defaultValue = "") String direction,
        @RequestParam(name = "processingStatus", defaultValue = "") String processingStatus,
        @RequestParam(name = "sendStatus", defaultValue = "") String sendStatus,
        @RequestParam(name = "deliveryEndpoint", defaultValue = "") String deliveryEndpoint,
        @RequestParam(name = "routeMatchType", defaultValue = "") String routeMatchType,
        @RequestParam(name = "timeFrom", defaultValue = "") String timeFrom,
        @RequestParam(name = "timeTo", defaultValue = "") String timeTo,
        @RequestParam(name = "focusMessageId", required = false) Long focusMessageId,
        @RequestParam(name = "focusBusinessMessageId", defaultValue = "")
            String focusBusinessMessageId,
        @RequestParam(name = "cursorId", required = false) Long cursorId,
        @RequestParam(name = "cursorDirection", defaultValue = "") String cursorDirection,
        @RequestParam(name = "exactCount", defaultValue = "false") boolean exactCount,
        @RequestParam(name = "fuzzyMatch", defaultValue = "false") boolean fuzzyMatch,
        @RequestParam(name = "includeMessageCodes", defaultValue = "true") boolean includeMessageCodes,
        @RequestParam(name = "focusMode", defaultValue = "AUTO") String focusMode
    ) {
        long startNanos = System.nanoTime();
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 500);
        String safeMessageCode = MessageCodeSearchNormalizer.normalize(messageCode);
        String safeOriginalMessageCode =
            MessageCodeSearchNormalizer.normalize(originalMessageCode);
        String safePackageNo = packageNo == null ? "" : packageNo.trim();
        String safeBillType = billType == null ? "" : billType.trim();
        String safeMessageId = messageId == null ? "" : messageId.trim();
        String safeOriginalMessageId =
            originalMessageId == null ? "" : originalMessageId.trim();
        String safeChannelCode = channelCode == null ? "" : channelCode.trim();
        String normalizedDirection =
            direction == null ? "" : direction.trim().toUpperCase();
        // 方向和状态只接受已知取值（U 上行、D 下行、B 全市场广播），非法值按未筛选处理。
        String safeDirection =
            "U".equals(normalizedDirection)
                || "D".equals(normalizedDirection)
                || "B".equals(normalizedDirection)
                ? normalizedDirection
                : "";
        String safeProcessingStatus =
            processingStatus == null ? "" : processingStatus.trim().toUpperCase();
        String safeSendStatus =
            sendStatus == null ? "" : sendStatus.trim().toUpperCase();
        String safeDeliveryEndpoint =
            deliveryEndpoint == null ? "" : deliveryEndpoint.trim();
        String normalizedRouteMatchType =
            routeMatchType == null ? "" : routeMatchType.trim().toUpperCase();
        String safeRouteMatchType = VALID_ROUTE_MATCH_TYPES.contains(normalizedRouteMatchType)
            ? normalizedRouteMatchType
            : "";
        LocalDateTime safeTimeFrom = startOfDay(timeFrom);
        // 上界取次日 00:00:00（不含），让“截止日期”当天完整包含在查询范围内。
        LocalDateTime safeTimeToExclusive = nextDayStart(timeTo);
        String safeFocusBusinessMessageId =
            focusBusinessMessageId == null ? "" : focusBusinessMessageId.trim();

        // 运行期注入了 MessageQueryFeedService 时，全面走 Phase 1 + Phase 2 极致查询通道。
        if (messageQueryFeedService != null) {
            return executeOptimizedMessagePage(
                startNanos,
                safePage,
                safeSize,
                safeMessageCode,
                safeOriginalMessageCode,
                safePackageNo,
                subrangeStart,
                subrangeEnd,
                safeBillType,
                safeMessageId,
                safeOriginalMessageId,
                safeChannelCode,
                safeDirection,
                safeProcessingStatus,
                safeSendStatus,
                safeDeliveryEndpoint,
                safeRouteMatchType,
                safeTimeFrom,
                safeTimeToExclusive,
                focusMessageId,
                safeFocusBusinessMessageId,
                cursorId,
                cursorDirection,
                exactCount,
                fuzzyMatch,
                includeMessageCodes,
                focusMode
            );
        }

        // 单测直构（未注入 feedService）时保留经典兼容路径。
        int offset = safePage * safeSize;
        boolean filterDelivery =
            !safeSendStatus.isEmpty()
                || !safeDeliveryEndpoint.isEmpty()
                || !safeRouteMatchType.isEmpty();
        long total = filterDelivery
            ? messageMapper.countMatchingWithSendStatus(
                safeMessageCode,
                safeOriginalMessageCode,
                safePackageNo,
                subrangeStart,
                subrangeEnd,
                safeBillType,
                safeMessageId,
                safeOriginalMessageId,
                safeChannelCode,
                safeDirection,
                safeProcessingStatus,
                safeSendStatus,
                safeDeliveryEndpoint,
                safeRouteMatchType,
                safeTimeFrom,
                safeTimeToExclusive
            )
            : messageMapper.countMatching(
                safeMessageCode,
                safeOriginalMessageCode,
                safePackageNo,
                subrangeStart,
                subrangeEnd,
                safeBillType,
                safeMessageId,
                safeOriginalMessageId,
                safeChannelCode,
                safeDirection,
                safeProcessingStatus,
                safeTimeFrom,
                safeTimeToExclusive
            );
        List<MessageRecord> items = total == 0
            ? Collections.<MessageRecord>emptyList()
            : (filterDelivery
                ? messageMapper.findPageWithSendStatus(
                    offset,
                    safeSize,
                    safeMessageCode,
                    safeOriginalMessageCode,
                    safePackageNo,
                    subrangeStart,
                    subrangeEnd,
                    safeBillType,
                    safeMessageId,
                    safeOriginalMessageId,
                    safeChannelCode,
                    safeDirection,
                    safeProcessingStatus,
                    safeSendStatus,
                    safeDeliveryEndpoint,
                    safeRouteMatchType,
                    safeTimeFrom,
                    safeTimeToExclusive
                )
                : messageMapper.findPage(
                    offset,
                    safeSize,
                    safeMessageCode,
                    safeOriginalMessageCode,
                    safePackageNo,
                    subrangeStart,
                    subrangeEnd,
                    safeBillType,
                    safeMessageId,
                    safeOriginalMessageId,
                    safeChannelCode,
                    safeDirection,
                    safeProcessingStatus,
                    safeTimeFrom,
                    safeTimeToExclusive
                ));
        Long resolvedFocusMessageId = focusMessageId;
        if (resolvedFocusMessageId == null && !safeFocusBusinessMessageId.isEmpty()) {
            MessageRecord target =
                messageMapper.findByMessageId(safeFocusBusinessMessageId);
            if (target != null) {
                resolvedFocusMessageId = target.getId();
            }
        }
        boolean focusMessageFound = false;
        int focusMessagePage = 0;
        if (resolvedFocusMessageId != null) {
            Long matched = filterDelivery
                ? messageMapper.countMatchingByIdWithSendStatus(
                    resolvedFocusMessageId,
                    safeMessageCode,
                    safeOriginalMessageCode,
                    safePackageNo,
                    subrangeStart,
                    subrangeEnd,
                    safeBillType,
                    safeMessageId,
                    safeOriginalMessageId,
                    safeChannelCode,
                    safeDirection,
                    safeProcessingStatus,
                    safeSendStatus,
                    safeDeliveryEndpoint,
                    safeRouteMatchType,
                    safeTimeFrom,
                    safeTimeToExclusive
                )
                : messageMapper.countMatchingById(
                    resolvedFocusMessageId,
                    safeMessageCode,
                    safeOriginalMessageCode,
                    safePackageNo,
                    subrangeStart,
                    subrangeEnd,
                    safeBillType,
                    safeMessageId,
                    safeOriginalMessageId,
                    safeChannelCode,
                    safeDirection,
                    safeProcessingStatus,
                    safeTimeFrom,
                    safeTimeToExclusive
                );
            if (matched != null && matched > 0) {
                Long before = filterDelivery
                    ? messageMapper.countMatchingBeforeWithSendStatus(
                        resolvedFocusMessageId,
                        safeMessageCode,
                        safeOriginalMessageCode,
                        safePackageNo,
                        subrangeStart,
                        subrangeEnd,
                        safeBillType,
                        safeMessageId,
                        safeOriginalMessageId,
                        safeChannelCode,
                        safeDirection,
                        safeProcessingStatus,
                        safeSendStatus,
                        safeDeliveryEndpoint,
                        safeRouteMatchType,
                        safeTimeFrom,
                        safeTimeToExclusive
                    )
                    : messageMapper.countMatchingBefore(
                        resolvedFocusMessageId,
                        safeMessageCode,
                        safeOriginalMessageCode,
                        safePackageNo,
                        subrangeStart,
                        subrangeEnd,
                        safeBillType,
                        safeMessageId,
                        safeOriginalMessageId,
                        safeChannelCode,
                        safeDirection,
                        safeProcessingStatus,
                        safeTimeFrom,
                        safeTimeToExclusive
                    );
                long safeBefore = before == null ? 0L : before;
                focusMessageFound = true;
                focusMessagePage = (int) (safeBefore / safeSize);
            }
        }
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("items", items);
        result.put("total", total);
        result.put("totalExact", true);
        result.put("page", safePage);
        result.put("size", safeSize);
        result.put("focusMessageId", resolvedFocusMessageId);
        result.put("focusMessageFound", focusMessageFound);
        result.put("focusMessagePage", focusMessagePage);
        Set<String> messageCodes = new TreeSet<String>(
            messageMapper.findDistinctMessageCodes()
        );
        messageCodes.addAll(messageCatalogService.all().keySet());
        result.put("messageCodes", messageCodes);
        return result;
    }

    /**
     * Phase 1 + Phase 2 高性能分页执行通道：
     * SARGable 索引路由 + 渠道双路 UNION 归并 + Keyset 游标/末页反序/锚点定位 + 封顶计数 + 内存报文号字典。
     */
    private Map<String, Object> executeOptimizedMessagePage(
        long startNanos,
        int safePage,
        int safeSize,
        String safeMessageCode,
        String safeOriginalMessageCode,
        String safePackageNo,
        Long subrangeStart,
        Long subrangeEnd,
        String safeBillType,
        String safeMessageId,
        String safeOriginalMessageId,
        String safeChannelCode,
        String safeDirection,
        String safeProcessingStatus,
        String safeSendStatus,
        String safeDeliveryEndpoint,
        String safeRouteMatchType,
        LocalDateTime safeTimeFrom,
        LocalDateTime safeTimeToExclusive,
        Long focusMessageId,
        String safeFocusBusinessMessageId,
        Long cursorId,
        String cursorDirection,
        boolean exactCount,
        boolean fuzzyMatch,
        boolean includeMessageCodes,
        String focusMode
    ) {
        MessageQueryCriteria criteria = new MessageQueryCriteria();
        criteria.setMessageCode(safeMessageCode);
        criteria.setOriginalMessageCode(safeOriginalMessageCode);
        criteria.setPackageNo(safePackageNo);
        criteria.setSubrangeStart(subrangeStart);
        criteria.setSubrangeEnd(subrangeEnd);
        criteria.setBillType(safeBillType);
        criteria.setMessageId(safeMessageId);
        criteria.setOriginalMessageId(safeOriginalMessageId);
        criteria.setChannelCode(safeChannelCode);
        criteria.setDirection(safeDirection);
        criteria.setProcessingStatus(safeProcessingStatus);
        criteria.setSendStatus(safeSendStatus);
        criteria.setDeliveryEndpoint(safeDeliveryEndpoint);
        criteria.setRouteMatchType(safeRouteMatchType);
        criteria.setTimeFrom(safeTimeFrom);
        criteria.setTimeToExclusive(safeTimeToExclusive);
        criteria.setFuzzyMatch(fuzzyMatch);
        criteria.resolveMatchModes();

        String normalizedCursorDir = cursorDirection == null ? "" : cursorDirection.trim().toUpperCase();
        if (!"NEXT".equals(normalizedCursorDir)
            && !"PREV".equals(normalizedCursorDir)
            && !"LAST".equals(normalizedCursorDir)
            && !"ANCHOR".equals(normalizedCursorDir)) {
            normalizedCursorDir = "";
        }
        if (("NEXT".equals(normalizedCursorDir)
            || "PREV".equals(normalizedCursorDir)
            || "ANCHOR".equals(normalizedCursorDir))
            && cursorId == null) {
            normalizedCursorDir = "";
        }

        // 1. 解析跨页聚焦目标报文主键（直接走 message_id 唯一索引）。
        Long resolvedFocusMessageId = focusMessageId;
        if (resolvedFocusMessageId == null && !safeFocusBusinessMessageId.isEmpty()) {
            MessageRecord target = messageMapper.findByMessageId(safeFocusBusinessMessageId);
            if (target != null) {
                resolvedFocusMessageId = target.getId();
            }
        }

        // 2. 先确定是否直接进入无筛选快速统计或封顶计数。
        boolean unfiltered = criteria.isUnfiltered();
        boolean totalExact = true;
        long total = -1L;

        if (unfiltered) {
            total = messageQueryFeedService.getTotalMessageCount();
            totalExact = true;
        }

        // 3. 决定本页数据拉取模式（Keyset / 末页反序 / 锚点 / 首屏 / 延迟关联偏移）。
        boolean anchorMode = false;
        boolean focusMessageFound = false;
        int focusMessagePage = 0;

        if (resolvedFocusMessageId != null) {
            criteria.setFocusMessageId(resolvedFocusMessageId);
            Long matched = messageMapper.countSearchById(criteria);
            if (matched != null && matched.longValue() > 0L) {
                focusMessageFound = true;
                String safeFocusMode = focusMode == null ? "AUTO" : focusMode.trim().toUpperCase();
                boolean forceAnchor = "ANCHOR".equals(safeFocusMode);
                if (!forceAnchor) {
                    criteria.setCountCap(DEFAULT_COUNT_CAP + 1);
                    Long beforeCount = messageMapper.countSearchBefore(criteria);
                    long safeBefore = beforeCount == null ? 0L : beforeCount.longValue();
                    if (safeBefore <= DEFAULT_COUNT_CAP) {
                        focusMessagePage = (int) (safeBefore / safeSize);
                    } else {
                        // 超出 1 万行阈值时自动切换为 0 OFFSET 锚点视图，避免深翻页扫描。
                        forceAnchor = true;
                    }
                }
                if (forceAnchor) {
                    anchorMode = true;
                    normalizedCursorDir = "ANCHOR";
                    cursorId = resolvedFocusMessageId;
                    focusMessagePage = safePage;
                }
            }
        }

        int fetchSize = safeSize;
        if ("LAST".equals(normalizedCursorDir)) {
            if (total < 0L) {
                criteria.setCountCap(exactCount ? null : DEFAULT_COUNT_CAP + 1);
                Long counted = messageMapper.countSearch(criteria);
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
            }
        }

        int fetchLimit = fetchSize + 1;
        criteria.setCursorDirection(normalizedCursorDir);
        criteria.setCursorId(cursorId);
        criteria.setLimit(fetchLimit);
        int offset = normalizedCursorDir.isEmpty() ? safePage * safeSize : 0;
        criteria.setOffset(offset);
        criteria.setChannelMergeLimit(
            normalizedCursorDir.isEmpty() && offset > 0 ? offset + fetchLimit : fetchLimit
        );

        List<MessageRecord> rawItems = (total == 0L)
            ? Collections.<MessageRecord>emptyList()
            : messageMapper.searchPage(criteria);
        if (rawItems == null) {
            rawItems = Collections.emptyList();
        }

        boolean hasMoreInFetchDirection = rawItems.size() > fetchSize;
        List<MessageRecord> items = hasMoreInFetchDirection
            ? new ArrayList<MessageRecord>(rawItems.subList(0, fetchSize))
            : new ArrayList<MessageRecord>(rawItems);

        boolean hasNext;
        boolean hasPrev;
        if ("PREV".equals(normalizedCursorDir)) {
            Collections.reverse(items);
            hasPrev = hasMoreInFetchDirection;
            hasNext = !items.isEmpty();
            // 若往前翻已经到顶且不足一页，自动补齐为首页视图避免出现残页。
            if (!hasPrev && items.size() < safeSize && total != 0L) {
                criteria.setCursorDirection("");
                criteria.setCursorId(null);
                criteria.setOffset(0);
                criteria.setLimit(safeSize + 1);
                criteria.setChannelMergeLimit(safeSize + 1);
                List<MessageRecord> firstRaw = messageMapper.searchPage(criteria);
                if (firstRaw != null) {
                    hasNext = firstRaw.size() > safeSize;
                    items = hasNext
                        ? new ArrayList<MessageRecord>(firstRaw.subList(0, safeSize))
                        : new ArrayList<MessageRecord>(firstRaw);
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

        // 4. 零开销总条数短路：第 0 页无下一页时直接得到精确 total，无需再跑 COUNT(*)！
        if (total < 0L) {
            if (normalizedCursorDir.isEmpty() && safePage == 0 && !hasNext) {
                total = items.size();
                totalExact = true;
            } else {
                criteria.setCountCap(exactCount ? null : DEFAULT_COUNT_CAP + 1);
                Long counted = messageMapper.countSearch(criteria);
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

        Long prevCursorId = items.isEmpty() ? null : items.get(0).getId();
        Long nextCursorId = items.isEmpty() ? null : items.get(items.size() - 1).getId();

        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("items", items);
        result.put("total", total);
        result.put("totalExact", totalExact);
        result.put("totalCap", DEFAULT_COUNT_CAP);
        result.put("page", safePage);
        result.put("size", safeSize);
        result.put("hasNext", hasNext);
        result.put("hasPrev", hasPrev);
        result.put("prevCursorId", prevCursorId);
        result.put("nextCursorId", nextCursorId);
        result.put("anchorMode", anchorMode);
        result.put("focusMessageId", resolvedFocusMessageId);
        result.put("focusMessageFound", focusMessageFound);
        result.put("focusMessagePage", focusMessagePage);
        result.put("feedVersion", messageQueryFeedService.getWatermark().get("version"));
        result.put("queryTimeMs", Math.max(0L, (System.nanoTime() - startNanos) / 1_000_000L));
        if (includeMessageCodes) {
            result.put("messageCodes", messageQueryFeedService.getAllMessageCodes());
        }
        return result;
    }

    /**
     * 把 `yyyy-MM-dd` 日期字符串解析为当天 00:00:00。
     *
     * <p>实现要点：空白或格式非法的值返回 `null`，表示不过滤；时间统一交给 JDBC 时间戳参数，
     * 不拼接 SQL 字面量，保证 PostgreSQL、GaussDB 和 DM8 行为一致。
     *
     * @param value 日期字符串，格式 `yyyy-MM-dd`。
     *
     * @return 当天起始时间；无效输入返回 `null`。
     */
    private static LocalDateTime startOfDay(String value) {
        String trimmed = value == null ? "" : value.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        try {
            return LocalDate.parse(trimmed).atStartOfDay();
        } catch (DateTimeParseException error) {
            return null;
        }
    }

    /**
     * 把 `yyyy-MM-dd` 日期字符串解析为次日 00:00:00，用作不含上界。
     *
     * <p>实现要点：复用 `startOfDay` 的解析与容错规则，再整体加一天；这样“截止日期”当天
     * 的时间戳全部落在 `< timeToExclusive` 内，不需要给上界补 23:59:59。
     *
     * @param value 日期字符串，格式 `yyyy-MM-dd`。
     *
     * @return 次日起始时间；无效输入返回 `null`。
     */
    private static LocalDateTime nextDayStart(String value) {
        LocalDateTime start = startOfDay(value);
        return start == null ? null : start.plusDays(1);
    }

    /**
     * 响应 `message` 管理查询，读取报文、交易、票据或待办台账并转换为 HTTP JSON。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * @param id 业务记录数据库主键。
     *
     * @return 返回 `ResponseEntity<Map<String, Object>>` 类型的处理结果。
     */
    @GetMapping("/messages/{id}")
    public ResponseEntity<Map<String, Object>> message(@PathVariable("id") Long id) {
        MessageRecord message = messageMapper.findById(id);
        if (message == null) {
            return ResponseEntity.notFound().build();
        }
        MessagePayloadRecord payload = messageMapper.findPayload(id);
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("message", message);
        result.put("payload", payload);
        if (payload != null && payload.getRawTransportBytes() != null) {
            result.put(
                "rawTransportMessage",
                new String(payload.getRawTransportBytes(), StandardCharsets.UTF_8)
            );
        }
        List<Map<String, Object>> downlinks = buildDownlinkDeliveries(id);
        result.put("downlinks", downlinks);
        result.put("deliveryInfo", buildDeliveryModeInfo(message, downlinks));
        return ResponseEntity.ok(result);
    }

    /**
     * 汇总外部下行的交付方式说明，覆盖异步 Outbox、同址合并去重与同步 HTTP 直返三种形态。
     */
    private Map<String, Object> buildDeliveryModeInfo(
        MessageRecord message,
        List<Map<String, Object>> downlinks
    ) {
        if (message == null || !"D".equalsIgnoreCase(message.getDirection())) {
            return null;
        }
        String mode = message.getDeliveryMode();
        if ("INTERNAL".equals(mode) || "NOT_REQUIRED".equals(message.getSendStatus())) {
            return null;
        }
        Map<String, Object> info = new LinkedHashMap<String, Object>();
        if (downlinks != null && !downlinks.isEmpty()) {
            info.put("mode", "ASYNC_OUTBOX");
            return info;
        }
        if ("DEDUP_MERGED".equals(mode) && message.getCorrelationId() != null) {
            info.put("mode", "DEDUP_MERGED");
            info.put("endpointUrl", message.getDeliveryEndpointUrl());
            info.put("routeMatchType", message.getDeliveryRouteMatchType());
            info.put("routeMatchLabel", message.getDeliveryRouteMatchLabel());
            List<MessageRecord> peers = messageMapper.findByCorrelationId(message.getCorrelationId());
            if (peers != null) {
                for (MessageRecord peer : peers) {
                    if (peer == null || peer.getId() == null || peer.getId().equals(message.getId())) {
                        continue;
                    }
                    if ("D".equalsIgnoreCase(peer.getDirection())
                        && peer.getMessageCode() != null
                        && peer.getMessageCode().equals(message.getMessageCode())
                        && peer.getDeliveryTargetCount() != null
                        && peer.getDeliveryTargetCount() > 0) {
                        info.put("mergedMessageId", peer.getId());
                        info.put("mergedSendStatus", peer.getSendStatus());
                        info.put("mergedTargetParticipantCode", peer.getReceiverParticipantCode());
                        info.put("mergedTargetDisplayName", peer.getReceiverDisplayName());
                        if (downlinkMapper != null) {
                            List<DownlinkTaskRecord> peerTasks =
                                downlinkMapper.findTasksByMessageInstanceId(peer.getId());
                            if (peerTasks != null && !peerTasks.isEmpty()) {
                                DownlinkTaskRecord first = peerTasks.get(0);
                                info.put("mergedOutboxId", first.getId());
                                info.put("endpointUrl", first.getEndpointUrl());
                                info.put("routeMatchType", first.getRouteMatchType());
                                info.put("routeMatchLabel", first.getRouteMatchLabel());
                            }
                        }
                        break;
                    }
                }
            }
            return info;
        }
        info.put("mode", "SYNC_RESPONSE");
        return info;
    }

    /**
     * 组装单条报文关联的全部异步下行投递记录及逐次尝试快照，供报文详情与复用的详情抽屉展示。
     */
    private List<Map<String, Object>> buildDownlinkDeliveries(Long messageInstanceId) {
        if (downlinkMapper == null || messageInstanceId == null) {
            return Collections.emptyList();
        }
        List<DownlinkTaskRecord> tasks = downlinkMapper.findTasksByMessageInstanceId(messageInstanceId);
        if (tasks == null || tasks.isEmpty()) {
            return Collections.emptyList();
        }
        List<Map<String, Object>> deliveries = new ArrayList<Map<String, Object>>(tasks.size());
        for (DownlinkTaskRecord task : tasks) {
            Map<String, Object> item = new LinkedHashMap<String, Object>();
            item.put("outboxId", task.getId());
            item.put("planId", task.getPlanId());
            item.put("taskType", task.getTaskType());
            item.put("targetParticipantCode", task.getTargetParticipantCode());
            item.put("targetParticipantName", task.getTargetParticipantName());
            item.put("sendStatus", task.getSendStatus());
            item.put("endpointUrl", task.getEndpointUrl());
            item.put("routeMatchType", task.getRouteMatchType());
            item.put("routeMatchLabel", task.getRouteMatchLabel());
            item.put("routeOverrideUrl", task.getRouteOverrideUrl());
            item.put("retryCount", task.getRetryCount());
            item.put("maxRetryCount", task.getMaxRetryCount());
            item.put("attemptCount", task.getAttemptCount());
            item.put("lastErrorCode", task.getLastErrorCode());
            item.put("lastErrorMessage", task.getLastErrorMessage());
            item.put("scheduledAt", task.getScheduledAt());
            item.put("updatedAt", task.getUpdatedAt());
            List<DeliveryAttemptRecord> attempts = downlinkMapper.findAttempts(task.getId());
            item.put("attempts", attempts == null ? Collections.emptyList() : attempts);
            deliveries.add(item);
        }
        return deliveries;
    }

    /**
     * 响应 `payload` 管理查询，读取报文、交易、票据或待办台账并转换为 HTTP JSON。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * @param id 业务记录数据库主键。
     *
     * @return 返回 `ResponseEntity<MessagePayloadRecord>` 类型的处理结果。
     */
    @GetMapping("/messages/{id}/payload")
    public ResponseEntity<MessagePayloadRecord> payload(@PathVariable("id") Long id) {
        MessagePayloadRecord payload = messageMapper.findPayload(id);
        return payload == null ? ResponseEntity.notFound().build() : ResponseEntity.ok(payload);
    }

    /**
     * 响应 `conversation` 管理查询，读取报文、交易、票据或待办台账并转换为 HTTP JSON。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * @param id 业务记录数据库主键。
     *
     * @return 返回 `ResponseEntity<List<MessageRecord>>` 类型的处理结果。
     */
    @GetMapping("/messages/{id}/conversation")
    public ResponseEntity<List<MessageRecord>> conversation(@PathVariable("id") Long id) {
        MessageRecord message = messageMapper.findById(id);
        if (message == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(messageMapper.findByCorrelationId(message.getCorrelationId()));
    }

    /**
     * 处理 `protocolFailures` HTTP 请求，绑定请求参数、调用对应业务服务并返回响应。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * @param limit 查询结果最大返回条数。
     *
     * @return 返回protocol失败记录结果列表；空集合表示查询成功但无匹配记录。
     */
    @GetMapping("/protocol-failures")
    public List<ProtocolFailureRecord> protocolFailures(
        @RequestParam(name = "limit", defaultValue = "20") int limit
    ) {
        int safeLimit = Math.min(Math.max(limit, 1), 100);
        return simulationMapper.findRecentProtocolFailures(safeLimit);
    }

    /**
     * 处理 `reprocessProtocolFailure` HTTP 请求，绑定请求参数、调用对应业务服务并返回响应。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param id 业务记录数据库主键。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    @PostMapping("/protocol-failures/{id}/reprocess")
    public ProtocolReprocessResult reprocessProtocolFailure(
        @PathVariable("id") Long id
    ) {
        return reprocessService.reprocess(id);
    }

    /**
     * 处理 `protocolFailureAttempts` HTTP 请求，绑定请求参数、调用对应业务服务并返回响应。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param id 业务记录数据库主键。
     *
     * @return 返回protocolreprocessattempt记录结果列表；空集合表示查询成功但无匹配记录。
     */
    @GetMapping("/protocol-failures/{id}/attempts")
    public List<ProtocolReprocessAttemptRecord> protocolFailureAttempts(
        @PathVariable("id") Long id
    ) {
        return reprocessService.attempts(id);
    }

    /**
     * 处理 `recentProtocolFailureAttempts` HTTP 请求，绑定请求参数、调用对应业务服务并返回响应。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param limit 查询结果最大返回条数。
     *
     * @return 返回protocolreprocessattempt记录结果列表；空集合表示查询成功但无匹配记录。
     */
    @GetMapping("/protocol-failure-attempts")
    public List<ProtocolReprocessAttemptRecord> recentProtocolFailureAttempts(
        @RequestParam(name = "limit", defaultValue = "200") int limit
    ) {
        return reprocessService.recentAttempts(limit);
    }

    /**
     * 按筛选条件分页查询协议异常，并返回快捷芯片所需的阶段与待补收汇总计数。
     *
     * <p>实现要点：非法异常阶段、非法补收状态或非法日期按未筛选处理，避免静默返回空列表；
     * 汇总计数仅应用基础搜索条件，不叠加阶段和补收状态芯片，便于用户直接切换维度。
     *
     * @param page 分页页码，从 0 开始并用于计算 SQL 偏移量。
     * @param size 分页每页记录数。
     * @param messageCode CPES 报文编号。
     * @param originalMessageCode 当前处理的原报文编号。
     * @param packageNo 30 位 CPES 票据包号。
     * @param subrangeStart 子票区间起始序号下限。
     * @param subrangeEnd 子票区间截止序号上限。
     * @param messageId 本次报文或传输消息的业务标识。
     * @param originalMessageId 需要关联或应答的原报文标识。
     * @param failureStage 异常发生阶段（HEADER/XSD/XML/PROTOCOL/SYSTEM）。
     * @param resolutionStatus 补收状态码或待补收分组 `UNRESOLVED`。
     * @param errorKeyword 错误码或异常原因模糊关键词。
     * @param channelCode 6 位渠道代码，匹配报文头发送方或接收方渠道。
     * @param timeFrom 起始日期，格式 `yyyy-MM-dd`（含当天 00:00:00）。
     * @param timeTo 截止日期，格式 `yyyy-MM-dd`（含当天全部时间）。
     *
     * @return 返回包含分页列表 `items`、总数 `total` 与快捷筛选汇总 `summary` 的映射结果。
     */
    @GetMapping("/protocol-failures/page")
    public Map<String, Object> protocolFailurePage(
        @RequestParam(name = "page", defaultValue = "0") int page,
        @RequestParam(name = "size", defaultValue = "20") int size,
        @RequestParam(name = "messageCode", defaultValue = "") String messageCode,
        @RequestParam(name = "originalMessageCode", defaultValue = "")
        String originalMessageCode,
        @RequestParam(name = "packageNo", defaultValue = "") String packageNo,
        @RequestParam(name = "subrangeStart", required = false) Long subrangeStart,
        @RequestParam(name = "subrangeEnd", required = false) Long subrangeEnd,
        @RequestParam(name = "messageId", defaultValue = "") String messageId,
        @RequestParam(name = "originalMessageId", defaultValue = "")
        String originalMessageId,
        @RequestParam(name = "failureStage", defaultValue = "") String failureStage,
        @RequestParam(name = "resolutionStatus", defaultValue = "")
        String resolutionStatus,
        @RequestParam(name = "errorKeyword", defaultValue = "") String errorKeyword,
        @RequestParam(name = "channelCode", defaultValue = "") String channelCode,
        @RequestParam(name = "timeFrom", defaultValue = "") String timeFrom,
        @RequestParam(name = "timeTo", defaultValue = "") String timeTo
    ) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 500);
        String safeMessageCode = MessageCodeSearchNormalizer.normalize(messageCode);
        String safeOriginalMessageCode =
            MessageCodeSearchNormalizer.normalize(originalMessageCode);
        String safePackageNo = packageNo == null ? "" : packageNo.trim();
        String safeMessageId = messageId == null ? "" : messageId.trim();
        String safeOriginalMessageId =
            originalMessageId == null ? "" : originalMessageId.trim();
        String normalizedStage =
            failureStage == null ? "" : failureStage.trim().toUpperCase();
        String safeFailureStage =
            VALID_FAILURE_STAGES.contains(normalizedStage) ? normalizedStage : "";
        String normalizedResolution =
            resolutionStatus == null ? "" : resolutionStatus.trim().toUpperCase();
        String safeResolutionStatus =
            VALID_RESOLUTION_STATUSES.contains(normalizedResolution)
                ? normalizedResolution
                : "";
        String safeErrorKeyword = errorKeyword == null ? "" : errorKeyword.trim();
        String safeChannelCode = channelCode == null ? "" : channelCode.trim();
        LocalDateTime safeTimeFrom = startOfDay(timeFrom);
        LocalDateTime safeTimeToExclusive = nextDayStart(timeTo);
        long total = simulationMapper.countProtocolFailures(
            safeMessageCode,
            safeOriginalMessageCode,
            safePackageNo,
            subrangeStart,
            subrangeEnd,
            safeMessageId,
            safeOriginalMessageId,
            safeFailureStage,
            safeResolutionStatus,
            safeErrorKeyword,
            safeChannelCode,
            safeTimeFrom,
            safeTimeToExclusive
        );
        List<ProtocolFailureRecord> items = total == 0
            ? Collections.<ProtocolFailureRecord>emptyList()
            : simulationMapper.findProtocolFailurePage(
                safePage * safeSize,
                safeSize,
                safeMessageCode,
                safeOriginalMessageCode,
                safePackageNo,
                subrangeStart,
                subrangeEnd,
                safeMessageId,
                safeOriginalMessageId,
                safeFailureStage,
                safeResolutionStatus,
                safeErrorKeyword,
                safeChannelCode,
                safeTimeFrom,
                safeTimeToExclusive
            );
        ProtocolFailureSummary summary = simulationMapper.summarizeProtocolFailures(
            safeMessageCode,
            safeOriginalMessageCode,
            safePackageNo,
            subrangeStart,
            subrangeEnd,
            safeMessageId,
            safeOriginalMessageId,
            safeErrorKeyword,
            safeChannelCode,
            safeTimeFrom,
            safeTimeToExclusive
        );
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("items", items);
        result.put("total", total);
        result.put("page", safePage);
        result.put("size", safeSize);
        result.put(
            "summary",
            summary == null ? new ProtocolFailureSummary() : summary
        );
        return result;
    }
}
