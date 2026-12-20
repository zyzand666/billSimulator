package com.finance.billsim.web;

import com.finance.billsim.service.CancellationQueryService;
import java.time.LocalDate;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 撤销类业务分页和详情 API。
 *
 * <p><b>职责契约：</b>HTTP 边界：本类只负责请求绑定、管理查询或服务调用，不直接访问数据库，也不替代服务层执行金额、状态和权属校验。
 * <p><b>结构说明：</b>对外 HTTP 动作包括 `CancellationAdminController`、`page`、`detail`；返回对象直接决定管理端可观察的数据结构。
 * <p><b>关键不变量：</b>HTTP 层不得吞掉业务错误码；请求参数和服务返回值必须保持可追踪。
 */
@RestController
@RequestMapping("/api/cancellations")
public class CancellationAdminController {
    private final CancellationQueryService cancellationService;

    /**
     * 构造 `CancellationAdminController` 并保存运行期协作者。注入内容包括：cancellation业务组件，用于完成对应的校验、编排或持久化
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param cancellationService cancellation业务组件，用于完成对应的校验、编排或持久化。
     */
    public CancellationAdminController(CancellationQueryService cancellationService) {
        this.cancellationService = cancellationService;
    }

    /**
     * 处理 `page` HTTP 请求，绑定请求参数、调用对应业务服务并返回响应。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param page 分页页码，从 0 开始并用于计算 SQL 偏移量。
     * @param size 分页每页记录数。
     * @param businessDate 业务日期业务日期。
     * @param cancelType 撤销类型代码。
     * @param packageNo 30 位 CPES 票据包号。
     * @param subrangeStart 子票区间起始序号下限。
     * @param subrangeEnd 子票区间截止序号上限。
     * @param status 需要写入或查询的业务状态。
     *
     * @return 返回 `Map<String, Object>` 类型的处理结果。
     */
    @GetMapping("/page")
    public Map<String, Object> page(
        @RequestParam(name = "page", defaultValue = "0") int page,
        @RequestParam(name = "size", defaultValue = "20") int size,
        @RequestParam(name = "businessDate", required = false)
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate businessDate,
        @RequestParam(name = "cancelType", defaultValue = "") String cancelType,
        @RequestParam(name = "packageNo", defaultValue = "") String packageNo,
        @RequestParam(name = "subrangeStart", required = false) Long subrangeStart,
        @RequestParam(name = "subrangeEnd", required = false) Long subrangeEnd,
        @RequestParam(name = "status", defaultValue = "") String status,
        @RequestParam(name = "messageId", defaultValue = "") String messageId,
        @RequestParam(name = "reasonKeyword", defaultValue = "") String reasonKeyword
    ) {
        return cancellationService.page(
            page,
            size,
            businessDate,
            cancelType,
            packageNo,
            subrangeStart,
            subrangeEnd,
            status,
            messageId,
            reasonKeyword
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
        Map<String, Object> detail = cancellationService.detail(id);
        return detail.isEmpty()
            ? ResponseEntity.notFound().build()
            : ResponseEntity.ok(detail);
    }
}
