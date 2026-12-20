package com.finance.billsim.web;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BusinessChannelRecord;
import com.finance.billsim.domain.DownlinkTaskRecord;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import com.finance.billsim.service.DownlinkEndpointPolicy;
import com.finance.billsim.service.DownlinkManagementService;
import com.finance.billsim.service.IdeEnvironmentEventBus;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.format.annotation.DateTimeFormat;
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
 * 下行计划、任务、改期和取消管理 API。
 *
 * <p><b>职责契约：</b>HTTP 边界：本类只负责请求绑定、管理查询或服务调用，不直接访问数据库，也不替代服务层执行金额、状态和权属校验。
 * <p><b>结构说明：</b>对外 HTTP 动作包括 `DownlinkAdminController`、`page`、`detail`、`reschedule`、`resend`、`resendAllFailed`、`cancelTask`、`cancelPlan`；返回对象直接决定管理端可观察的数据结构。
 * <p><b>关键不变量：</b>HTTP 层不得吞掉业务错误码；请求参数和服务返回值必须保持可追踪。
 */
@RestController
@RequestMapping("/api/downlinks")
public class DownlinkAdminController {
    private final DownlinkManagementService downlinkService;
    private final DownlinkEndpointPolicy endpointPolicy;
    private final BusinessSubjectMapper subjectMapper;
    private final SimulatorProperties properties;
    private IdeEnvironmentEventBus ideEventBus;

    /**
     * 注入可选的 IDE 环境变更事件总线，用于广播全局或渠道回调地址变更。
     *
     * @param ideEventBus IDE 环境变更事件总线。
     */
    @Autowired(required = false)
    public void setIdeEventBus(IdeEnvironmentEventBus ideEventBus) {
        this.ideEventBus = ideEventBus;
    }

    /**
     * 构造 `DownlinkAdminController` 并保存运行期协作者。
     *
     * @param downlinkService downlink业务组件。
     * @param endpointPolicy 运行时下行回调路由策略。
     * @param subjectMapper 业务主体映射，用于列出外部渠道候选。
     * @param properties 模拟器运行配置。
     */
    public DownlinkAdminController(
        DownlinkManagementService downlinkService,
        DownlinkEndpointPolicy endpointPolicy,
        BusinessSubjectMapper subjectMapper,
        SimulatorProperties properties
    ) {
        this.downlinkService = downlinkService;
        this.endpointPolicy = endpointPolicy;
        this.subjectMapper = subjectMapper;
        this.properties = properties;
    }

    /**
     * 处理 `page` HTTP 请求，绑定请求参数、调用对应业务服务并返回响应。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param page 分页页码，从 0 开始并用于计算 SQL 偏移量。
     * @param size 分页每页记录数。
     * @param sendStatus send状态码。
     * @param taskType 任务类型代码。
     * @param messageCode CPES 报文编号。
     * @param targetParticipantCode target相关直接参与者代码。
     * @param businessDate 业务日期业务日期。
     * @param packageNo 30 位 CPES 票据包号片段，按包含关系匹配。
     * @param subrangeStart 子票区间起始序号下限，空表示不限。
     * @param subrangeEnd 子票区间截止序号上限，空表示不限。
     *
     * @return 返回 `Map<String, Object>` 类型的处理结果。
     */
    @GetMapping("/page")
    public Map<String, Object> page(
        @RequestParam(name = "page", defaultValue = "0") int page,
        @RequestParam(name = "size", defaultValue = "20") int size,
        @RequestParam(name = "sendStatus", defaultValue = "") String sendStatus,
        @RequestParam(name = "taskType", defaultValue = "") String taskType,
        @RequestParam(name = "messageCode", defaultValue = "") String messageCode,
        @RequestParam(name = "targetParticipantCode", defaultValue = "")
        String targetParticipantCode,
        @RequestParam(name = "businessDate", required = false)
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate businessDate,
        @RequestParam(name = "packageNo", defaultValue = "") String packageNo,
        @RequestParam(name = "subrangeStart", required = false) Long subrangeStart,
        @RequestParam(name = "subrangeEnd", required = false) Long subrangeEnd,
        @RequestParam(name = "errorKeyword", defaultValue = "") String errorKeyword,
        @RequestParam(name = "messageId", defaultValue = "") String messageId
    ) {
        return downlinkService.page(
            page,
            size,
            sendStatus,
            taskType,
            messageCode,
            targetParticipantCode,
            businessDate,
            packageNo,
            subrangeStart,
            subrangeEnd,
            errorKeyword,
            messageId
        );
    }

    /**
     * 处理 `detail` HTTP 请求，绑定请求参数、调用对应业务服务并返回响应。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param id 业务记录数据库主键。
     *
     * @return 返回 `ResponseEntity<Map<String, Object>>` 类型的处理结果。
     */
    @GetMapping("/{id}")
    public ResponseEntity<Map<String, Object>> detail(@PathVariable("id") Long id) {
        Map<String, Object> detail = downlinkService.detail(id);
        return detail.isEmpty()
            ? ResponseEntity.notFound().build()
            : ResponseEntity.ok(detail);
    }

    /**
     * 处理 `reschedule` HTTP 请求，绑定请求参数、调用对应业务服务并返回响应。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param id 业务记录数据库主键。
     * @param scheduledAt scheduledat业务时间。
     * @param reason 拒绝、失败或状态恢复原因。
     *
     * @return 返回读取、创建或更新后的 `DownlinkTaskRecord` 记录。
     */
    @PostMapping("/{id}/reschedule")
    public DownlinkTaskRecord reschedule(
        @PathVariable("id") Long id,
        @RequestParam("scheduledAt")
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime scheduledAt,
        @RequestParam("reason") String reason
    ) {
        return downlinkService.reschedule(id, scheduledAt, reason);
    }

    /**
     * 将发送失败任务立即重新加入下行队列。
     *
     * <p>实现要点：绑定任务主键和人工重发原因后调用下行管理服务，由服务层完成状态校验和审计。
     *
     * @param id 业务记录数据库主键。
     * @param reason 人工重发原因。
     *
     * @return 返回重新入队后的下行任务。
     */
    @PostMapping("/{id}/resend")
    public DownlinkTaskRecord resend(
        @PathVariable("id") Long id,
        @RequestParam("reason") String reason
    ) {
        return downlinkService.resendFailed(id, reason);
    }

    /**
     * 批量重发发送失败的下行任务。
     *
     * <p>实现要点：一次最多重发 500 条，由服务层逐条校验计划状态并写入重发审计；调用方可以
     * 根据 `hasMore` 决定是否继续调用。
     *
     * @param reason 人工重发原因。
     * @param limit 本次最多重发的任务数。
     *
     * @return 返回请求、成功重发和跳过的数量。
     */
    @PostMapping("/resend-failed")
    public Map<String, Object> resendAllFailed(
        @RequestParam("reason") String reason,
        @RequestParam(name = "limit", defaultValue = "200") int limit,
        @RequestParam(name = "taskType", defaultValue = "") String taskType,
        @RequestParam(name = "messageCode", defaultValue = "") String messageCode,
        @RequestParam(name = "targetParticipantCode", defaultValue = "")
        String targetParticipantCode,
        @RequestParam(name = "businessDate", required = false)
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate businessDate,
        @RequestParam(name = "packageNo", defaultValue = "") String packageNo,
        @RequestParam(name = "subrangeStart", required = false) Long subrangeStart,
        @RequestParam(name = "subrangeEnd", required = false) Long subrangeEnd,
        @RequestParam(name = "errorKeyword", defaultValue = "") String errorKeyword
    ) {
        return downlinkService.resendAllFailed(
            reason,
            limit,
            taskType,
            messageCode,
            targetParticipantCode,
            businessDate,
            packageNo,
            subrangeStart,
            subrangeEnd,
            errorKeyword
        );
    }

    /**
     * 处理 `cancelTask` HTTP 请求，绑定请求参数、调用对应业务服务并返回响应。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param id 业务记录数据库主键。
     * @param reason 拒绝、失败或状态恢复原因。
     *
     * @return 返回读取、创建或更新后的 `DownlinkTaskRecord` 记录。
     */
    @PostMapping("/{id}/cancel")
    public DownlinkTaskRecord cancelTask(
        @PathVariable("id") Long id,
        @RequestParam("reason") String reason
    ) {
        return downlinkService.cancelTask(id, reason);
    }

    /**
     * 处理 `cancelPlan` HTTP 请求，绑定请求参数、调用对应业务服务并返回响应。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param planId plan业务标识。
     * @param reason 拒绝、失败或状态恢复原因。
     *
     * @return 返回 `Map<String, Object>` 类型的处理结果。
     */
    @PostMapping("/plans/{planId}/cancel")
    public Map<String, Object> cancelPlan(
        @PathVariable("planId") Long planId,
        @RequestParam("reason") String reason
    ) {
        return downlinkService.cancelPlan(planId, reason);
    }

    /**
     * 按当前筛选条件批量取消历史失败的下行任务。
     *
     * @param reason 清理取消原因。
     * @param limit 本次最多清理条数，默认 500，上限 1000。
     * @param taskType 任务类型过滤。
     * @param messageCode 报文号过滤。
     * @param targetParticipantCode 目标机构过滤。
     * @param businessDate 业务日期过滤。
     * @param packageNo 票据包号过滤。
     * @param subrangeStart 子票区间起。
     * @param subrangeEnd 子票区间止。
     * @param errorKeyword 错误关键词过滤。
     *
     * @return 返回批量取消统计结果。
     */
    @PostMapping("/cancel-failed")
    public Map<String, Object> cancelAllFailed(
        @RequestParam(name = "reason", defaultValue = "批量清理历史失败下行任务") String reason,
        @RequestParam(name = "limit", defaultValue = "500") int limit,
        @RequestParam(name = "taskType", defaultValue = "") String taskType,
        @RequestParam(name = "messageCode", defaultValue = "") String messageCode,
        @RequestParam(name = "targetParticipantCode", defaultValue = "")
        String targetParticipantCode,
        @RequestParam(name = "businessDate", required = false)
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate businessDate,
        @RequestParam(name = "packageNo", defaultValue = "") String packageNo,
        @RequestParam(name = "subrangeStart", required = false) Long subrangeStart,
        @RequestParam(name = "subrangeEnd", required = false) Long subrangeEnd,
        @RequestParam(name = "errorKeyword", defaultValue = "") String errorKeyword
    ) {
        return downlinkService.cancelAllFailed(
            reason,
            limit,
            taskType,
            messageCode,
            targetParticipantCode,
            businessDate,
            packageNo,
            subrangeStart,
            subrangeEnd,
            errorKeyword
        );
    }

    /**
     * 查询当前下行回调路由配置及已登记的外部渠道列表。
     *
     * @return 包含默认回调地址、按渠道覆盖表与外部渠道候选的完整视图。
     */
    @GetMapping("/endpoints")
    public Map<String, Object> endpoints() {
        Map<String, Object> result = new LinkedHashMap<String, Object>(endpointPolicy.snapshot());
        result.put("externalChannels", externalChannels());
        return result;
    }

    /**
     * 更新运行时全局默认下行回调地址。
     *
     * @param body 请求体，包含 {@code endpointUrl} 字段（空串表示恢复启动配置默认值）。
     *
     * @return 更新后的回调路由视图。
     */
    @PutMapping("/endpoints/default")
    public Map<String, Object> updateDefaultEndpoint(
        @RequestBody(required = false) Map<String, String> body
    ) {
        String url = body == null ? "" : body.get("endpointUrl");
        Map<String, Object> result = new LinkedHashMap<String, Object>(
            endpointPolicy.updateDefaultEndpoint(url)
        );
        if (ideEventBus != null) {
            ideEventBus.publishGlobal(
                "DOWNLINK_DEFAULT_ENDPOINT_CHANGED",
                "WARN",
                "全局默认下行回调地址已变更",
                url == null || url.trim().isEmpty()
                    ? "全局默认下行地址已清除/恢复启动默认配置"
                    : "全局默认下行回调地址已修改为：" + url.trim()
            );
        }
        result.put("externalChannels", externalChannels());
        return result;
    }

    /**
     * 新增或更新指定 6 位渠道的专属下行回调地址。
     *
     * @param channelCode 6 位渠道代码。
     * @param body 请求体，包含 {@code endpointUrl} 字段。
     *
     * @return 更新后的回调路由视图。
     */
    @PutMapping("/endpoints/channels/{channelCode}")
    public Map<String, Object> putChannelEndpoint(
        @PathVariable("channelCode") String channelCode,
        @RequestBody(required = false) Map<String, String> body
    ) {
        String url = body == null ? "" : body.get("endpointUrl");
        Map<String, Object> result = new LinkedHashMap<String, Object>(
            endpointPolicy.putChannelEndpoint(channelCode, url)
        );
        if (ideEventBus != null) {
            ideEventBus.publishChannel(
                channelCode,
                "CHANNEL_ENDPOINT_CHANGED",
                "CRITICAL",
                "渠道 " + channelCode + " 下行回调地址被修改",
                "渠道 " + channelCode + " 专属回调地址已修改为：" + (url == null ? "" : url.trim())
            );
        }
        result.put("externalChannels", externalChannels());
        return result;
    }

    /**
     * 移除指定渠道的专属回调地址覆盖，回退到全局默认地址。
     *
     * @param channelCode 6 位渠道代码。
     *
     * @return 更新后的回调路由视图。
     */
    @DeleteMapping("/endpoints/channels/{channelCode}")
    public Map<String, Object> removeChannelEndpoint(
        @PathVariable("channelCode") String channelCode
    ) {
        Map<String, Object> result = new LinkedHashMap<String, Object>(
            endpointPolicy.removeChannelEndpoint(channelCode)
        );
        if (ideEventBus != null) {
            ideEventBus.publishChannel(
                channelCode,
                "CHANNEL_ENDPOINT_REMOVED",
                "WARN",
                "渠道 " + channelCode + " 专属回调地址已移除",
                "渠道 " + channelCode + " 专属回调覆盖已被删除，将回退至全局默认地址"
            );
        }
        result.put("externalChannels", externalChannels());
        return result;
    }

    /**
     * 探测指定回调地址或目标渠道生效地址的网络与 HTTP 连通性。
     *
     * @param body 请求体，可包含 {@code targetChannelCode} 与 {@code endpointUrl}。
     *
     * @return 探测结果详情。
     */
    @PostMapping("/endpoints/probe")
    public Map<String, Object> probeEndpoint(
        @RequestBody(required = false) Map<String, String> body
    ) {
        String channelCode = body == null ? "" : body.get("targetChannelCode");
        String endpointUrl = body == null ? "" : body.get("endpointUrl");
        return endpointPolicy.probe(channelCode, endpointUrl);
    }

    private List<Map<String, Object>> externalChannels() {
        List<Map<String, Object>> list = new ArrayList<Map<String, Object>>();
        Map<String, String> overrides = endpointPolicy.channelEndpoints();
        List<BusinessChannelRecord> channels = subjectMapper.findChannels();
        if (channels == null) {
            return list;
        }
        for (BusinessChannelRecord channel : channels) {
            if (channel == null || channel.getChannelCode() == null) {
                continue;
            }
            String code = channel.getChannelCode().trim();
            if ("000000".equals(code) || properties.isInternalSimulatedTarget(code)) {
                continue;
            }
            Map<String, Object> item = new LinkedHashMap<String, Object>();
            item.put("channelCode", code);
            item.put("channelName", channel.getChannelName());
            item.put("channelStatus", channel.getChannelStatus());
            item.put("overrideUrl", overrides.getOrDefault(code, ""));
            item.put("effectiveUrl", endpointPolicy.resolveEndpoint(code));
            list.add(item);
        }
        return list;
    }
}
