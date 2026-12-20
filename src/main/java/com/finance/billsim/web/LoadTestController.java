package com.finance.billsim.web;

import com.finance.billsim.service.DevLaneContext;
import com.finance.billsim.service.LoadTestEngineService;
import java.util.Map;
import javax.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 批量压测造票与下行洪峰发射 HTTP API 及内置演示压测靶机入口。
 */
@RestController
@RequestMapping("/api/load-test")
public class LoadTestController {
    private final LoadTestEngineService loadTestEngineService;

    public LoadTestController(LoadTestEngineService loadTestEngineService) {
        this.loadTestEngineService = loadTestEngineService;
    }

    @GetMapping("/catalog")
    public Map<String, Object> catalog(HttpServletRequest servletRequest) {
        String clientIp = servletRequest == null ? "" : DevLaneContext.normalizeIp(servletRequest.getRemoteAddr());
        return loadTestEngineService.catalog(resolveLocalBaseUrl(servletRequest), clientIp);
    }

    @GetMapping("/runs")
    public Map<String, Object> listRuns(
        @RequestParam(value = "mode", required = false) String mode,
        @RequestParam(value = "runStatus", required = false) String runStatus,
        @RequestParam(value = "page", defaultValue = "0") int page,
        @RequestParam(value = "size", defaultValue = "10") int size
    ) {
        return loadTestEngineService.listRuns(mode, runStatus, page, size);
    }

    @PostMapping("/runs")
    public Map<String, Object> createRun(
        @RequestBody LoadTestRequest request,
        HttpServletRequest servletRequest
    ) {
        return loadTestEngineService.createRun(request, resolveLocalBaseUrl(servletRequest));
    }

    @GetMapping("/runs/{id}")
    public Map<String, Object> getRun(@PathVariable("id") Long id) {
        return loadTestEngineService.getRunDetail(id);
    }

    @GetMapping("/runs/{id}/items")
    public Map<String, Object> listItems(
        @PathVariable("id") Long id,
        @RequestParam(value = "itemStatus", required = false) String itemStatus,
        @RequestParam(value = "page", defaultValue = "0") int page,
        @RequestParam(value = "size", defaultValue = "20") int size
    ) {
        return loadTestEngineService.listItems(id, itemStatus, page, size);
    }

    @PostMapping("/runs/{id}/fire")
    public Map<String, Object> fireRun(@PathVariable("id") Long id) {
        return loadTestEngineService.fireRun(id);
    }

    @PostMapping("/runs/{id}/pause")
    public Map<String, Object> pauseRun(@PathVariable("id") Long id) {
        return loadTestEngineService.pauseRun(id);
    }

    @PostMapping("/runs/{id}/resume")
    public Map<String, Object> resumeRun(@PathVariable("id") Long id) {
        return loadTestEngineService.resumeRun(id);
    }

    @PostMapping("/runs/{id}/stop")
    public Map<String, Object> stopRun(@PathVariable("id") Long id) {
        return loadTestEngineService.stopRun(id);
    }

    @PostMapping("/runs/{id}/rate")
    public Map<String, Object> updateRate(
        @PathVariable("id") Long id,
        @RequestBody LoadTestRateUpdateRequest request
    ) {
        int newTps = request == null || request.getTargetTps() == null ? 100 : request.getTargetTps();
        return loadTestEngineService.updateTargetTps(id, newTps);
    }

    @PostMapping("/runs/{id}/retry-failed")
    public Map<String, Object> retryFailed(@PathVariable("id") Long id) {
        return loadTestEngineService.retryFailed(id);
    }

    @DeleteMapping("/runs/{id}")
    public Map<String, Object> cleanupRun(@PathVariable("id") Long id) {
        return loadTestEngineService.cleanupRun(id);
    }

    /**
     * 内置压测靶机回环接口，接收标准 191 字节头 + XML 下行报文并按配置返回 200 / 503。
     */
    @PostMapping(value = "/sink", consumes = MediaType.ALL_VALUE)
    public ResponseEntity<Map<String, Object>> sink(@RequestBody(required = false) byte[] payload) {
        return loadTestEngineService.handleSink(payload);
    }

    @GetMapping("/sink/config")
    public Map<String, Object> getSinkConfig() {
        return loadTestEngineService.sinkSnapshot();
    }

    @PutMapping("/sink/config")
    public Map<String, Object> updateSinkConfig(@RequestBody LoadTestSinkConfigRequest request) {
        return loadTestEngineService.updateSinkConfig(request);
    }

    @PostMapping("/sink/reset")
    public Map<String, Object> resetSink() {
        return loadTestEngineService.resetSinkStats();
    }

    private String resolveLocalBaseUrl(HttpServletRequest req) {
        if (req == null) {
            return "http://127.0.0.1:8080";
        }
        String scheme = req.getScheme() == null ? "http" : req.getScheme();
        int port = req.getLocalPort() > 0 ? req.getLocalPort() : req.getServerPort();
        if (port <= 0) {
            port = 8080;
        }
        return scheme + "://127.0.0.1:" + port;
    }
}
