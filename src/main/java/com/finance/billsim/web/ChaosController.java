package com.finance.billsim.web;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BusinessChannelRecord;
import com.finance.billsim.domain.DevWorkstationRecord;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import com.finance.billsim.persistence.mapper.DownlinkRoutingMapper;
import com.finance.billsim.service.ChaosEngineService;
import com.finance.billsim.service.ChaosValidationException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 混沌工程故障注入台 HTTP API（对应设计文档 33 第二期）。
 *
 * <p><b>职责契约：</b>提供混沌总控概览、规则创建/查询/停用、全局一键紧急熔断、总开关切换、
 * 审计事件流与候选作用域查询接口；规则校验失败统一抛出 {@link ChaosValidationException}
 * 并由全局异常处理器映射为 HTTP 400。
 */
@RestController
@RequestMapping("/api/chaos")
public class ChaosController {
    private final ChaosEngineService chaosEngineService;
    private final SimulatorProperties simulatorProperties;
    private BusinessSubjectMapper businessSubjectMapper;
    private DownlinkRoutingMapper downlinkRoutingMapper;

    public ChaosController(
        ChaosEngineService chaosEngineService,
        SimulatorProperties simulatorProperties
    ) {
        this.chaosEngineService = chaosEngineService;
        this.simulatorProperties = simulatorProperties;
    }

    @Autowired(required = false)
    public void setBusinessSubjectMapper(BusinessSubjectMapper businessSubjectMapper) {
        this.businessSubjectMapper = businessSubjectMapper;
    }

    @Autowired(required = false)
    public void setDownlinkRoutingMapper(DownlinkRoutingMapper downlinkRoutingMapper) {
        this.downlinkRoutingMapper = downlinkRoutingMapper;
    }

    /** 混沌总控概览（供页面头、全局红条与定时轮询使用）。 */
    @GetMapping("/overview")
    public Map<String, Object> overview() {
        return chaosEngineService.overview();
    }

    /** 切换全局混沌总开关（持久化于 {@code sim_runtime_parameter}）。 */
    @PutMapping("/global-enabled")
    public Map<String, Object> setGlobalEnabled(@RequestBody Map<String, Object> body) {
        if (body == null || !body.containsKey("enabled")) {
            throw new ChaosValidationException("CHAOS_ENABLED_REQUIRED", "请提供 enabled 布尔开关");
        }
        boolean enabled = Boolean.TRUE.equals(body.get("enabled"))
            || "true".equalsIgnoreCase(String.valueOf(body.get("enabled")));
        return chaosEngineService.setGlobalEnabled(enabled);
    }

    /** 返回前端候选作用域（已报备业务办理渠道 + V64 开发者工作站名片）。 */
    @GetMapping("/options")
    public Map<String, Object> options() {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        List<Map<String, Object>> channels = new ArrayList<Map<String, Object>>();
        if (businessSubjectMapper != null) {
            List<BusinessChannelRecord> list = businessSubjectMapper.findChannels();
            if (list != null) {
                for (BusinessChannelRecord ch : list) {
                    if (ch == null || ch.getChannelCode() == null) {
                        continue;
                    }
                    Map<String, Object> item = new LinkedHashMap<String, Object>();
                    item.put("channelCode", ch.getChannelCode());
                    item.put("channelName", ch.getChannelName());
                    item.put("internal", simulatorProperties.isInternalSimulatedTarget(ch.getChannelCode()));
                    channels.add(item);
                }
            }
        }
        List<Map<String, Object>> workstations = new ArrayList<Map<String, Object>>();
        if (downlinkRoutingMapper != null) {
            List<DevWorkstationRecord> list = downlinkRoutingMapper.findAllWorkstations();
            if (list != null) {
                for (DevWorkstationRecord ws : list) {
                    if (ws == null) {
                        continue;
                    }
                    Map<String, Object> item = new LinkedHashMap<String, Object>();
                    item.put("id", ws.getId());
                    item.put("devName", ws.getDevName());
                    item.put("workstationIp", ws.getWorkstationIp());
                    item.put("channelCode", ws.getChannelCode());
                    item.put("callbackUrl", ws.getCallbackUrl());
                    item.put("enabled", ws.getEnabled() != null && ws.getEnabled() == 1);
                    workstations.add(item);
                }
            }
        }
        out.put("channels", channels);
        out.put("workstations", workstations);
        out.put("overview", chaosEngineService.overview());
        return out;
    }

    /** 分页查询混沌规则列表。 */
    @GetMapping("/rules")
    public Map<String, Object> listRules(
        @RequestParam(value = "ruleStatus", required = false) String ruleStatus,
        @RequestParam(value = "direction", required = false) String direction,
        @RequestParam(value = "faultType", required = false) String faultType,
        @RequestParam(value = "targetChannelCode", required = false) String targetChannelCode,
        @RequestParam(value = "targetPackageNo", required = false) String targetPackageNo,
        @RequestParam(value = "page", defaultValue = "0") int page,
        @RequestParam(value = "size", defaultValue = "20") int size
    ) {
        return chaosEngineService.listRules(
            ruleStatus,
            direction,
            faultType,
            targetChannelCode,
            targetPackageNo,
            page,
            size
        );
    }

    /** 创建并激活一条混沌故障规则（强制作用域 + TTL + 命中上限校验）。 */
    @PostMapping("/rules")
    public Map<String, Object> createRule(@RequestBody ChaosRuleCreateRequest request) {
        return chaosEngineService.createRule(request);
    }

    /** 手动停用指定活跃混沌规则。 */
    @PostMapping("/rules/{id}/disable")
    public Map<String, Object> disableRule(@PathVariable("id") Long id) {
        return chaosEngineService.disableRule(id);
    }

    /** 全局一键紧急熔断：立即停用全部 ACTIVE 混沌规则。 */
    @PostMapping("/emergency-stop")
    public Map<String, Object> emergencyStop() {
        return chaosEngineService.emergencyStop();
    }

    /** 分页查询混沌命中审计事件。 */
    @GetMapping("/events")
    public Map<String, Object> listEvents(
        @RequestParam(value = "ruleId", required = false) Long ruleId,
        @RequestParam(value = "faultType", required = false) String faultType,
        @RequestParam(value = "direction", required = false) String direction,
        @RequestParam(value = "channelCode", required = false) String channelCode,
        @RequestParam(value = "packageNo", required = false) String packageNo,
        @RequestParam(value = "messageInstanceId", required = false) Long messageInstanceId,
        @RequestParam(value = "page", defaultValue = "0") int page,
        @RequestParam(value = "size", defaultValue = "20") int size
    ) {
        return chaosEngineService.listEvents(
            ruleId,
            faultType,
            direction,
            channelCode,
            packageNo,
            messageInstanceId,
            page,
            size
        );
    }
}
