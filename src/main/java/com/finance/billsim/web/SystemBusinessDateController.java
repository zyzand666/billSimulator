package com.finance.billsim.web;

import com.finance.billsim.service.BusinessDateAdjustmentService;
import com.finance.billsim.service.BusinessDateService;
import com.finance.billsim.service.BusinessDateSwitchResult;
import com.finance.billsim.service.IdeEnvironmentEventBus;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 票交所业务日期只读接口。
 *
 * <p><b>职责契约：</b>HTTP 边界：只返回当前业务日期、自然日、下一营业日和最近切日摘要，
 * 不修改业务日期，也不触发切日。
 * <p><b>结构说明：</b>前端右上角徽标每 30 秒轮询本接口；日终页和公共控制页复用同一份状态。
 * <p><b>关键不变量：</b>返回的业务日期必须来自持久化状态，不得用自然日替代。
 */
@RestController
@RequestMapping("/api/system")
public class SystemBusinessDateController {
    private final BusinessDateService businessDateService;
    private final BusinessDateAdjustmentService adjustmentService;
    private IdeEnvironmentEventBus ideEventBus;

    /**
     * 注入可选的 IDE 环境变更事件总线，用于广播业务日期与系统状态调整。
     *
     * @param ideEventBus IDE 环境变更事件总线。
     */
    @Autowired(required = false)
    public void setIdeEventBus(IdeEnvironmentEventBus ideEventBus) {
        this.ideEventBus = ideEventBus;
    }

    /**
     * 构造业务日期接口。
     *
     * <p>实现要点：保存查询服务和手工调整服务，构造器不读取数据库。
     *
     * @param businessDateService 业务日期服务。
     * @param adjustmentService 业务日期和系统状态手工调整服务。
     */
    public SystemBusinessDateController(
        BusinessDateService businessDateService,
        BusinessDateAdjustmentService adjustmentService
    ) {
        this.businessDateService = businessDateService;
        this.adjustmentService = adjustmentService;
    }

    /**
     * 返回当前票交所业务日期状态。
     *
     * <p>实现要点：委托业务日期服务读取数据库状态，不修改业务日期。
     *
     * @return 返回业务日期、自然日、下一营业日和最近切日摘要。
     */
    @GetMapping("/business-date")
    public Map<String, Object> businessDate() {
        return businessDateService.status();
    }

    /**
     * 手工调整票交所业务日期和系统状态。
     *
     * <p>实现要点：允许向前、向后或只改状态；实际发生变化时发送 `CCM.004.002` 并写调整历史。
     *
     * @param request 目标日期、目标状态和调整原因。
     *
     * @return 返回调整结果和最新业务日期状态。
     */
    @PostMapping("/business-date/adjust")
    public Map<String, Object> adjustBusinessDate(
        @RequestBody BusinessDateAdjustmentRequest request
    ) {
        BusinessDateSwitchResult result = adjustmentService.adjust(
            request.getBusinessDate(),
            request.getSystemStatus(),
            "ADMIN",
            request.getReason()
        );
        Map<String, Object> response = new java.util.LinkedHashMap<String, Object>();
        response.put("changed", !result.isAlreadySwitched());
        response.put("fromDate", result.getFromDate());
        response.put("toDate", result.getToDate());
        response.put("fromStatus", result.getFromStatus());
        response.put("toStatus", result.getToStatus());
        response.put("switchId", result.getSwitchId());
        response.put("notificationCount", result.getNotificationCount());
        response.put("skippedChannelCount", result.getSkippedChannelCount());
        response.put("notificationStatus", result.getNotificationStatus());
        response.put("messageIds", result.getMessageIds());
        response.put("businessDate", businessDateService.status());
        if (!result.isAlreadySwitched() && ideEventBus != null) {
            ideEventBus.publishGlobal(
                "BUSINESS_DATE_CHANGED",
                "CRITICAL",
                "全局业务日期 / 状态已手工调整",
                "业务日 " + result.getFromDate() + "(" + result.getFromStatus() + ") → "
                    + result.getToDate() + "(" + result.getToStatus() + ")"
                    + (request.getReason() == null ? "" : "，原因：" + request.getReason())
            );
        }
        return response;
    }
}
