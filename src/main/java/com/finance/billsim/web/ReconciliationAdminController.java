package com.finance.billsim.web;

import com.finance.billsim.service.FileQueryService;
import com.finance.billsim.service.ReconciliationService;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 对账运行、重新对账和差异处理 API。
 *
 * <p><b>职责契约：</b>HTTP 边界：本类只负责请求绑定、管理查询或服务调用，不直接访问数据库，也不替代服务层执行金额、状态和权属校验。
 * <p><b>结构说明：</b>对外 HTTP 动作包括 `ReconciliationAdminController`、`page`、`detail`、`rerun`、`handleDifference`；返回对象直接决定管理端可观察的数据结构。
 * <p><b>关键不变量：</b>HTTP 层不得吞掉业务错误码；请求参数和服务返回值必须保持可追踪。
 */
@RestController
@RequestMapping("/api/reconciliations")
public class ReconciliationAdminController {
    private final FileQueryService queryService;
    private final ReconciliationService reconciliationService;

    /**
     * 构造 `ReconciliationAdminController` 并保存运行期协作者。注入内容包括：query业务组件，用于完成对应的校验、编排或持久化、reconciliation业务组件，用于完成对应的校验、编排或持久化
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param queryService query业务组件，用于完成对应的校验、编排或持久化。
     * @param reconciliationService reconciliation业务组件，用于完成对应的校验、编排或持久化。
     */
    public ReconciliationAdminController(
        FileQueryService queryService,
        ReconciliationService reconciliationService
    ) {
        this.queryService = queryService;
        this.reconciliationService = reconciliationService;
    }

    /**
     * 处理 `page` HTTP 请求，绑定请求参数、调用对应业务服务并返回响应。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param page 分页页码，从 0 开始并用于计算 SQL 偏移量。
     * @param size 分页每页记录数。
     * @param businessDate 业务日期业务日期。
     * @param reconStatus recon状态码。
     *
     * @return 返回 `Map<String, Object>` 类型的处理结果。
     */
    @GetMapping("/page")
    public Map<String, Object> page(
        @RequestParam(name = "page", defaultValue = "0") int page,
        @RequestParam(name = "size", defaultValue = "20") int size,
        @RequestParam(name = "businessDate", required = false)
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate businessDate,
        @RequestParam(name = "reconStatus", defaultValue = "") String reconStatus
    ) {
        return queryService.pageReconciliations(page, size, businessDate, reconStatus);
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
    public ResponseEntity<Map<String, Object>> detail(
        @PathVariable("id") Long id,
        @RequestParam(name = "diffPage", required = false) Integer diffPage,
        @RequestParam(name = "diffSize", required = false) Integer diffSize
    ) {
        Map<String, Object> detail = queryService.reconciliationDetail(id, diffPage, diffSize);
        return detail.isEmpty()
            ? ResponseEntity.notFound().build()
            : ResponseEntity.ok(detail);
    }

    /**
     * 按差异标识查找本地报文或票据。
     *
     * <p>实现要点：委托只读文件服务验证差异归属并定位本地来源。
     *
     * @param runId 对账运行号。
     * @param id 对账差异主键。
     * @return 本地记录的主键，未精确匹配时返回 404。
     */
    @GetMapping("/{runId}/differences/{id}/source")
    public ResponseEntity<Map<String, Long>> differenceSource(
        @PathVariable("runId") Long runId, @PathVariable("id") Long id
    ) {
        Map<String, Long> result = queryService.reconciliationSource(runId, id);
        return result.isEmpty() ? ResponseEntity.notFound().build() : ResponseEntity.ok(result);
    }

    /**
     * 处理 `rerun` HTTP 请求，绑定请求参数、调用对应业务服务并返回响应。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param id 业务记录数据库主键。
     *
     * @return 返回 `Object` 类型的处理结果。
     */
    @PostMapping("/{id}/rerun")
    public Object rerun(@PathVariable("id") Long id) {
        return reconciliationService.rerun(id);
    }

    /**
     * 处理 `handleDifference` HTTP 请求，绑定请求参数、调用对应业务服务并返回响应。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param id 业务记录数据库主键。
     * @param status 需要写入或查询的业务状态。
     * @param reason 拒绝、失败或状态恢复原因。
     *
     * @return 返回 `Object` 类型的处理结果。
     */
    @PostMapping("/differences/{id}/handle")
    public Object handleDifference(
        @PathVariable("id") Long id,
        @RequestParam("status") String status,
        @RequestParam("reason") String reason
    ) {
        return reconciliationService.handleDifference(id, status, reason);
    }

    @PostMapping("/{runId}/differences/handle-batch")
    public Map<String, Object> handleDifferencesBatch(
        @PathVariable("runId") Long runId,
        @RequestBody Map<String, Object> body
    ) {
        List<Long> ids = new java.util.ArrayList<Long>();
        Object rawIds = body == null ? null : body.get("ids");
        if (rawIds instanceof List) {
            for (Object item : (List<?>) rawIds) {
                if (item != null) {
                    ids.add(Long.valueOf(String.valueOf(item)));
                }
            }
        }
        String status = body == null || body.get("status") == null
            ? ""
            : String.valueOf(body.get("status"));
        String reason = body == null || body.get("reason") == null
            ? ""
            : String.valueOf(body.get("reason"));
        return reconciliationService.handleDifferencesBatch(runId, ids, status, reason);
    }
}
