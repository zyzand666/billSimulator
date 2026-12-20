package com.finance.billsim.web;

import com.finance.billsim.service.InboundResult;
import com.finance.billsim.service.ManualApprovalService;
import java.util.List;
import java.util.Map;
import lombok.Data;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 人工审批待办查询、同意、拒绝和撤销 API。
 *
 * <p><b>职责契约：</b>HTTP 边界：本类只负责请求绑定、管理查询或服务调用，不直接访问数据库，也不替代服务层执行金额、状态和权属校验。
 * <p><b>结构说明：</b>对外 HTTP 动作包括 `ApprovalAdminController`、`pending`、`decide`、`cancel`；返回对象直接决定管理端可观察的数据结构。
 * <p><b>关键不变量：</b>HTTP 层不得吞掉业务错误码；请求参数和服务返回值必须保持可追踪。
 */
@RestController
@RequestMapping("/api/approvals")
public class ApprovalAdminController {
    private final ManualApprovalService manualApprovalService;

    /**
     * 构造 `ApprovalAdminController` 并保存运行期协作者。注入内容包括：人工审批业务组件，用于完成对应的校验、编排或持久化
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param manualApprovalService 人工审批业务组件，用于完成对应的校验、编排或持久化。
     */
    public ApprovalAdminController(ManualApprovalService manualApprovalService) {
        this.manualApprovalService = manualApprovalService;
    }

    /**
     * 响应 `pending` 管理查询，读取报文、交易、票据或待办台账并转换为 HTTP JSON。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @return 返回mapstring结果列表；空集合表示查询成功但无匹配记录。
     */
    @GetMapping("/pending")
    public List<Map<String, Object>> pending() {
        return manualApprovalService.pending();
    }

    /**
     * 响应 `decide` 管理操作，调用业务服务改变审批或场景规则状态。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param taskId 人工审批待办标识。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    @PostMapping("/{taskId}/decision")
    public InboundResult decide(
        @PathVariable("taskId") Long taskId,
        @RequestBody DecisionRequest request
    ) {
        return manualApprovalService.decide(taskId, request.isAccepted(), request.getNote());
    }

    /**
     * 响应 `cancel` 管理操作，调用业务服务改变审批或场景规则状态。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param taskId 人工审批待办标识。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    @PostMapping("/{taskId}/cancel")
    public InboundResult cancel(
        @PathVariable("taskId") Long taskId,
        @RequestBody DecisionRequest request
    ) {
        return manualApprovalService.cancel(taskId, request.getNote());
    }

    /**
     * `ApprovalAdminController` 的内嵌 `DecisionRequest` 请求对象，用于把相关配置、请求或结果字段组织在所属类型的作用域内。
     *
     * <p><b>职责契约：</b>HTTP 边界：本类只负责请求绑定、管理查询或服务调用，不直接访问数据库，也不替代服务层执行金额、状态和权属校验。
     * <p><b>结构说明：</b>对外 HTTP 动作包括 构造器；返回对象直接决定管理端可观察的数据结构。
     * <p><b>关键不变量：</b>HTTP 层不得吞掉业务错误码；请求参数和服务返回值必须保持可追踪。
     */
    @Data
    public static class DecisionRequest {
        private boolean accepted;
        private String note;
    }
}
