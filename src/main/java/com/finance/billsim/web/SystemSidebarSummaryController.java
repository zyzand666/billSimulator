package com.finance.billsim.web;

import com.finance.billsim.domain.ProtocolFailureSummary;
import com.finance.billsim.persistence.mapper.DownlinkMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.SimulationMapper;
import com.finance.billsim.service.ChaosEngineService;
import com.finance.billsim.service.ManualApprovalService;
import com.finance.billsim.service.MessageQueryFeedService;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 侧栏与全局外壳轻量聚合汇总接口。
 *
 * <p>将前端原本分散的 4 路侧栏红标轮询（下行失败、协议异常、待审批数、混沌活跃规则）
 * 与成就系统报文总数查询收敛为单次轻量聚合查询，减少后台 HTTP 连接占用与数据库往返；
 * 并内置 5 秒内存快照缓存，防止多浏览器标签页/多工位并发轮询放大数据库负载。
 */
@RestController
@RequestMapping("/api/system")
public class SystemSidebarSummaryController {
    private static final long SUMMARY_CACHE_TTL_MS = 5_000L;

    private final DownlinkMapper downlinkMapper;
    private final SimulationMapper simulationMapper;
    private final MessageMapper messageMapper;
    private final ManualApprovalService manualApprovalService;
    private final AtomicReference<CachedSummary> summaryCache =
        new AtomicReference<CachedSummary>();
    private ChaosEngineService chaosEngineService;
    private MessageQueryFeedService messageQueryFeedService;

    public SystemSidebarSummaryController(
        DownlinkMapper downlinkMapper,
        SimulationMapper simulationMapper,
        MessageMapper messageMapper,
        ManualApprovalService manualApprovalService
    ) {
        this.downlinkMapper = downlinkMapper;
        this.simulationMapper = simulationMapper;
        this.messageMapper = messageMapper;
        this.manualApprovalService = manualApprovalService;
    }

    @Autowired(required = false)
    public void setChaosEngineService(ChaosEngineService chaosEngineService) {
        this.chaosEngineService = chaosEngineService;
    }

    @Autowired(required = false)
    public void setMessageQueryFeedService(MessageQueryFeedService messageQueryFeedService) {
        this.messageQueryFeedService = messageQueryFeedService;
    }

    /** 主动失效侧栏汇总短缓存（例如人工审批或混沌急停后立即刷新）。 */
    public void invalidateCache() {
        summaryCache.set(null);
    }

    /** 返回侧栏红标计数、混沌活跃态与报文总量快照（5 秒内存短缓存）。 */
    @GetMapping("/sidebar-summary")
    public Map<String, Object> sidebarSummary() {
        long nowMs = System.currentTimeMillis();
        CachedSummary cached = summaryCache.get();
        if (cached != null && nowMs - cached.capturedAtMs < SUMMARY_CACHE_TTL_MS) {
            return new LinkedHashMap<String, Object>(cached.payload);
        }
        Map<String, Object> result = buildSummary();
        summaryCache.set(new CachedSummary(nowMs, result));
        return new LinkedHashMap<String, Object>(result);
    }

    private Map<String, Object> buildSummary() {
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("downlinkStatusCounts", summarizeDownlinkStatuses());
        result.put("failureSummary", summarizeProtocolFailures());
        long pendingCount = manualApprovalService.pendingCount();
        result.put("pendingApprovalCount", (int) Math.min(Integer.MAX_VALUE, Math.max(0L, pendingCount)));
        result.put(
            "chaosOverview",
            chaosEngineService == null
                ? Collections.<String, Object>emptyMap()
                : chaosEngineService.sidebarBadge()
        );
        result.put("messageTotal", countTotalMessages());
        return result;
    }

    private static final class CachedSummary {
        final long capturedAtMs;
        final Map<String, Object> payload;

        CachedSummary(long capturedAtMs, Map<String, Object> payload) {
            this.capturedAtMs = capturedAtMs;
            this.payload = payload;
        }
    }

    private Map<String, Long> summarizeDownlinkStatuses() {
        Map<String, Long> counts = new LinkedHashMap<String, Long>();
        List<Map<String, Object>> rows = downlinkMapper.countTaskStatuses();
        if (rows == null) {
            return counts;
        }
        for (Map<String, Object> row : rows) {
            if (row == null) {
                continue;
            }
            Object rawKey = row.containsKey("STATUS_NAME")
                ? row.get("STATUS_NAME")
                : row.get("status_name");
            Object rawVal = row.containsKey("STATUS_COUNT")
                ? row.get("STATUS_COUNT")
                : row.get("status_count");
            String key = rawKey == null ? "UNKNOWN" : String.valueOf(rawKey);
            counts.put(key, toLong(rawVal));
        }
        return counts;
    }

    private Map<String, Long> summarizeProtocolFailures() {
        ProtocolFailureSummary summary = simulationMapper.summarizeProtocolFailures(
            "",
            "",
            "",
            null,
            null,
            "",
            "",
            "",
            "",
            null,
            null
        );
        Map<String, Long> out = new LinkedHashMap<String, Long>();
        out.put("total", summary == null ? 0L : summary.getTotal());
        out.put("unresolved", summary == null ? 0L : summary.getUnresolved());
        out.put("header", summary == null ? 0L : summary.getHeader());
        out.put("xsd", summary == null ? 0L : summary.getXsd());
        out.put("xml", summary == null ? 0L : summary.getXml());
        out.put("protocol", summary == null ? 0L : summary.getProtocol());
        out.put("system", summary == null ? 0L : summary.getSystem());
        return out;
    }

    private long countTotalMessages() {
        if (messageQueryFeedService != null) {
            return messageQueryFeedService.getTotalMessageCount();
        }
        Long total = messageMapper.countAll();
        return total == null ? 0L : total.longValue();
    }

    private static long toLong(Object value) {
        if (value instanceof Number) {
            return ((Number) value).longValue();
        }
        if (value == null) {
            return 0L;
        }
        try {
            return Long.parseLong(String.valueOf(value));
        } catch (NumberFormatException ignored) {
            return 0L;
        }
    }
}
