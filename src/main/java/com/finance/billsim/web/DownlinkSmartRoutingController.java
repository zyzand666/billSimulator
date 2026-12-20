package com.finance.billsim.web;

import com.finance.billsim.domain.DevWorkstationRecord;
import com.finance.billsim.domain.DownlinkRouteRuleRecord;
import com.finance.billsim.domain.DownlinkTaskRecord;
import com.finance.billsim.service.BusinessValidationException;
import com.finance.billsim.service.DevLaneContext;
import com.finance.billsim.service.DownlinkManagementService;
import com.finance.billsim.service.DownlinkSmartRoutingService;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.servlet.http.HttpServletRequest;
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
 * 同渠道多开发者下行染色与智能分流管理 API（工作站名片、报文/业务类型分流、票据包认领、血缘记录与路由测算）。
 */
@RestController
@RequestMapping("/api/downlinks/smart-routing")
public class DownlinkSmartRoutingController {
    private final DownlinkSmartRoutingService smartRoutingService;
    private final DownlinkManagementService downlinkManagementService;

    public DownlinkSmartRoutingController(
        DownlinkSmartRoutingService smartRoutingService,
        DownlinkManagementService downlinkManagementService
    ) {
        this.smartRoutingService = smartRoutingService;
        this.downlinkManagementService = downlinkManagementService;
    }

    @GetMapping
    public Map<String, Object> snapshot(HttpServletRequest request) {
        return smartRoutingService.snapshot(resolveClientIp(request));
    }

    @PutMapping("/enabled")
    public Map<String, Object> setEnabled(
        @RequestBody(required = false) Map<String, Object> body,
        HttpServletRequest request
    ) {
        boolean enabled = body == null || !Boolean.FALSE.equals(body.get("enabled"));
        smartRoutingService.setSmartRoutingEnabled(enabled);
        return smartRoutingService.snapshot(resolveClientIp(request));
    }

    @PostMapping("/workstations")
    public Map<String, Object> createWorkstation(
        @RequestBody Map<String, Object> body,
        HttpServletRequest request
    ) {
        DevWorkstationRecord saved = smartRoutingService.saveWorkstation(
            null,
            str(body, "devName"),
            str(body, "workstationIp"),
            str(body, "channelCode"),
            str(body, "callbackUrl"),
            boolVal(body, "lineageEnabled"),
            boolVal(body, "enabled"),
            str(body, "remark")
        );
        return wrapWithSnapshot("workstation", saved, request);
    }

    @PutMapping("/workstations/{id}")
    public Map<String, Object> updateWorkstation(
        @PathVariable("id") Long id,
        @RequestBody Map<String, Object> body,
        HttpServletRequest request
    ) {
        DevWorkstationRecord saved = smartRoutingService.saveWorkstation(
            id,
            str(body, "devName"),
            str(body, "workstationIp"),
            str(body, "channelCode"),
            str(body, "callbackUrl"),
            boolVal(body, "lineageEnabled"),
            boolVal(body, "enabled"),
            str(body, "remark")
        );
        return wrapWithSnapshot("workstation", saved, request);
    }

    @DeleteMapping("/workstations/{id}")
    public Map<String, Object> deleteWorkstation(
        @PathVariable("id") Long id,
        HttpServletRequest request
    ) {
        smartRoutingService.deleteWorkstation(id);
        return smartRoutingService.snapshot(resolveClientIp(request));
    }

    @PostMapping("/rules")
    public Map<String, Object> createPatternRule(
        @RequestBody Map<String, Object> body,
        HttpServletRequest request
    ) {
        DownlinkRouteRuleRecord saved = smartRoutingService.savePatternRule(
            null,
            str(body, "ruleName"),
            str(body, "channelCode"),
            str(body, "messageCodePattern"),
            str(body, "businessType"),
            longVal(body, "workstationId"),
            str(body, "overrideEndpointUrl"),
            intVal(body, "priority"),
            boolVal(body, "enabled"),
            str(body, "remark")
        );
        return wrapWithSnapshot("rule", saved, request);
    }

    @PutMapping("/rules/{id}")
    public Map<String, Object> updatePatternRule(
        @PathVariable("id") Long id,
        @RequestBody Map<String, Object> body,
        HttpServletRequest request
    ) {
        DownlinkRouteRuleRecord saved = smartRoutingService.savePatternRule(
            id,
            str(body, "ruleName"),
            str(body, "channelCode"),
            str(body, "messageCodePattern"),
            str(body, "businessType"),
            longVal(body, "workstationId"),
            str(body, "overrideEndpointUrl"),
            intVal(body, "priority"),
            boolVal(body, "enabled"),
            str(body, "remark")
        );
        return wrapWithSnapshot("rule", saved, request);
    }

    @PutMapping("/rules/{id}/enabled")
    public Map<String, Object> toggleRule(
        @PathVariable("id") Long id,
        @RequestBody Map<String, Object> body,
        HttpServletRequest request
    ) {
        boolean enabled = body == null || !Boolean.FALSE.equals(body.get("enabled"));
        DownlinkRouteRuleRecord saved = smartRoutingService.toggleRule(id, enabled);
        return wrapWithSnapshot("rule", saved, request);
    }

    @DeleteMapping("/rules/{id}")
    public Map<String, Object> deleteRule(
        @PathVariable("id") Long id,
        HttpServletRequest request
    ) {
        smartRoutingService.deleteRule(id);
        return smartRoutingService.snapshot(resolveClientIp(request));
    }

    @PostMapping("/bill-claims")
    public Map<String, Object> claimBillPackage(
        @RequestBody Map<String, Object> body,
        HttpServletRequest request
    ) {
        DownlinkRouteRuleRecord saved = smartRoutingService.claimBillPackage(
            str(body, "packageNo"),
            str(body, "channelCode"),
            longVal(body, "workstationId"),
            str(body, "overrideEndpointUrl"),
            str(body, "remark")
        );
        return wrapWithSnapshot("claim", saved, request);
    }

    @GetMapping("/bill-claims/by-package")
    public Map<String, Object> billClaimsByPackage(
        @RequestParam("packageNo") String packageNo,
        HttpServletRequest request
    ) {
        List<DownlinkRouteRuleRecord> claims = smartRoutingService.findBillClaims(packageNo);
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("packageNo", packageNo);
        out.put("claims", claims);
        out.put("currentClientIp", resolveClientIp(request));
        return out;
    }

    @DeleteMapping("/lineages/{id}")
    public Map<String, Object> deleteLineage(
        @PathVariable("id") Long id,
        HttpServletRequest request
    ) {
        smartRoutingService.deleteLineage(id);
        return smartRoutingService.snapshot(resolveClientIp(request));
    }

    @DeleteMapping("/lineages")
    public Map<String, Object> clearLineages(HttpServletRequest request) {
        smartRoutingService.clearAllLineages();
        return smartRoutingService.snapshot(resolveClientIp(request));
    }

    @PostMapping("/dry-run")
    public Map<String, Object> dryRun(@RequestBody(required = false) Map<String, Object> body) {
        return smartRoutingService.dryRun(
            str(body, "channelCode"),
            str(body, "messageCode"),
            str(body, "originalMessageCode"),
            str(body, "businessType"),
            str(body, "packageNo"),
            longVal(body, "businessCaseId")
        );
    }

    @PostMapping("/tasks/{id}/reassign")
    public DownlinkTaskRecord reassignTask(
        @PathVariable("id") Long id,
        @RequestBody(required = false) Map<String, Object> body
    ) {
        Long workstationId = longVal(body, "workstationId");
        String overrideUrl = str(body, "endpointUrl");
        String targetLabel = str(body, "targetLabel");
        if (workstationId != null) {
            Map<String, Object> snap = smartRoutingService.snapshot("");
            @SuppressWarnings("unchecked")
            List<DevWorkstationRecord> list = (List<DevWorkstationRecord>) snap.get("workstations");
            DevWorkstationRecord matched = null;
            if (list != null) {
                for (DevWorkstationRecord ws : list) {
                    if (workstationId.equals(ws.getId())) {
                        matched = ws;
                        break;
                    }
                }
            }
            if (matched == null) {
                throw new BusinessValidationException("WORKSTATION_NOT_FOUND", "工作站名片不存在 #" + workstationId);
            }
            overrideUrl = matched.getCallbackUrl();
            targetLabel = matched.getDevName() + " (" + matched.getCallbackUrl() + ")";
        }
        return downlinkManagementService.reassignAndResend(
            id,
            overrideUrl,
            targetLabel,
            str(body, "reason")
        );
    }

    private Map<String, Object> wrapWithSnapshot(String key, Object value, HttpServletRequest request) {
        Map<String, Object> out = new LinkedHashMap<String, Object>(
            smartRoutingService.snapshot(resolveClientIp(request))
        );
        out.put(key, value);
        return out;
    }

    private String resolveClientIp(HttpServletRequest request) {
        if (request == null) {
            return "";
        }
        return DevLaneContext.normalizeIp(request.getRemoteAddr());
    }

    private String str(Map<String, Object> body, String key) {
        if (body == null || body.get(key) == null) {
            return "";
        }
        return String.valueOf(body.get(key)).trim();
    }

    private Long longVal(Map<String, Object> body, String key) {
        if (body == null || body.get(key) == null) {
            return null;
        }
        String text = String.valueOf(body.get(key)).trim();
        if (text.isEmpty()) {
            return null;
        }
        return Long.valueOf(text);
    }

    private Integer intVal(Map<String, Object> body, String key) {
        if (body == null || body.get(key) == null) {
            return null;
        }
        String text = String.valueOf(body.get(key)).trim();
        if (text.isEmpty()) {
            return null;
        }
        return Integer.valueOf(text);
    }

    private Boolean boolVal(Map<String, Object> body, String key) {
        if (body == null || !body.containsKey(key) || body.get(key) == null) {
            return null;
        }
        Object raw = body.get(key);
        if (raw instanceof Boolean) {
            return (Boolean) raw;
        }
        String s = String.valueOf(raw).trim();
        if (s.isEmpty()) {
            return null;
        }
        return "true".equalsIgnoreCase(s) || "1".equals(s);
    }
}
