package com.finance.billsim.web;

import com.finance.billsim.service.ScenarioFactoryService;
import com.finance.billsim.service.SingleBillTimeWarpService;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 测试工具：场景造票工厂与单票时空机 HTTP API。
 */
@RestController
@RequestMapping("/api/test-tools")
public class ScenarioFactoryController {
    private final ScenarioFactoryService scenarioFactoryService;
    private final SingleBillTimeWarpService timeWarpService;

    public ScenarioFactoryController(
        ScenarioFactoryService scenarioFactoryService,
        SingleBillTimeWarpService timeWarpService
    ) {
        this.scenarioFactoryService = scenarioFactoryService;
        this.timeWarpService = timeWarpService;
    }

    @GetMapping("/scenario-factory/presets")
    public Map<String, Object> presets() {
        return scenarioFactoryService.catalog();
    }

    @PostMapping("/scenario-factory/parse-wish")
    public Map<String, Object> parseWish(@RequestBody Map<String, Object> body) {
        String wishText = body == null || body.get("wishText") == null ? "" : String.valueOf(body.get("wishText"));
        return scenarioFactoryService.parseWish(wishText);
    }

    @PostMapping("/scenario-factory/preview")
    public Map<String, Object> preview(@RequestBody ScenarioFactoryRequest request) {
        return scenarioFactoryService.preview(request);
    }

    @PostMapping("/scenario-factory/runs")
    public Map<String, Object> createRun(@RequestBody ScenarioFactoryRequest request) {
        return scenarioFactoryService.createAndRun(request);
    }

    @GetMapping("/scenario-factory/runs")
    public Map<String, Object> listRuns(
        @RequestParam(value = "runStatus", required = false) String runStatus,
        @RequestParam(value = "presetCode", required = false) String presetCode,
        @RequestParam(value = "packageNo", required = false) String packageNo,
        @RequestParam(value = "page", defaultValue = "0") int page,
        @RequestParam(value = "size", defaultValue = "20") int size
    ) {
        return scenarioFactoryService.listRuns(runStatus, presetCode, packageNo, page, size);
    }

    @GetMapping("/scenario-factory/runs/{id}")
    public Map<String, Object> getRun(@PathVariable("id") Long id) {
        return scenarioFactoryService.getRunDetail(id);
    }

    @PostMapping("/scenario-factory/runs/{id}/proxy-continue")
    public Map<String, Object> proxyContinue(@PathVariable("id") Long id) {
        return scenarioFactoryService.proxyContinue(id);
    }

    @GetMapping("/time-warp/eligible-bills")
    public Map<String, Object> searchEligibleTimeWarpBills(
        @RequestParam(value = "keyword", required = false) String keyword,
        @RequestParam(value = "limit", defaultValue = "30") int limit
    ) {
        return timeWarpService.searchEligiblePackages(keyword, limit);
    }

    @PostMapping("/time-warp/bill")
    public Map<String, Object> timeWarpBill(@RequestBody SingleBillTimeWarpRequest request) {
        return timeWarpService.warp(request);
    }
}
