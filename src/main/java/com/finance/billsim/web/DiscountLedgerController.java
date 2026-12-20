package com.finance.billsim.web;

import com.finance.billsim.domain.DiscountLedgerSummary;
import com.finance.billsim.service.DiscountLedgerService;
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
 * 贴现台账分页、汇总和详情 API。
 *
 * <p><b>职责契约：</b>HTTP 边界：本类只负责请求绑定、管理查询或服务调用，不直接访问数据库，也不替代服务层执行金额、状态和权属校验。
 * <p><b>结构说明：</b>对外 HTTP 动作包括 `DiscountLedgerController`、`page`、`summary`、`detail`；返回对象直接决定管理端可观察的数据结构。
 * <p><b>关键不变量：</b>HTTP 层不得吞掉业务错误码；请求参数和服务返回值必须保持可追踪。
 */
@RestController
@RequestMapping("/api/discounts")
public class DiscountLedgerController {
    private final DiscountLedgerService discountService;

    /**
     * 构造 `DiscountLedgerController` 并保存运行期协作者。注入内容包括：贴现业务组件，用于完成对应的校验、编排或持久化
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param discountService 贴现业务组件，用于完成对应的校验、编排或持久化。
     */
    public DiscountLedgerController(DiscountLedgerService discountService) {
        this.discountService = discountService;
    }

    /**
     * 处理 `page` HTTP 请求，绑定请求参数、调用对应业务服务并返回响应。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param page 分页页码，从 0 开始并用于计算 SQL 偏移量。
     * @param size 分页每页记录数。
     * @param dateFrom 日期from业务日期。
     * @param dateTo 日期至业务日期。
     * @param businessCategory 票据业务类别。
     * @param businessStatus 业务案例的最新状态。
     * @param packageNo 30 位 CPES 票据包号。
     * @param subrangeStart 子票区间起始序号下限。
     * @param subrangeEnd 子票区间截止序号上限。
     * @param applicantParticipantCode applicant相关直接参与者代码。
     * @param investorParticipantCode investor相关直接参与者代码。
     * @param clearingOrderNo 清算orderno号码。
     *
     * @return 返回 `Map<String, Object>` 类型的处理结果。
     */
    @GetMapping("/page")
    public Map<String, Object> page(
        @RequestParam(name = "page", defaultValue = "0") int page,
        @RequestParam(name = "size", defaultValue = "20") int size,
        @RequestParam(name = "dateFrom", required = false)
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
        @RequestParam(name = "dateTo", required = false)
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo,
        @RequestParam(name = "businessCategory", defaultValue = "")
        String businessCategory,
        @RequestParam(name = "businessStatus", defaultValue = "")
        String businessStatus,
        @RequestParam(name = "packageNo", defaultValue = "") String packageNo,
        @RequestParam(name = "subrangeStart", required = false) Long subrangeStart,
        @RequestParam(name = "subrangeEnd", required = false) Long subrangeEnd,
        @RequestParam(name = "applicantParticipantCode", defaultValue = "")
        String applicantParticipantCode,
        @RequestParam(name = "investorParticipantCode", defaultValue = "")
        String investorParticipantCode,
        @RequestParam(name = "clearingOrderNo", defaultValue = "")
        String clearingOrderNo
    ) {
        return discountService.page(
            page,
            size,
            dateFrom,
            dateTo,
            businessCategory,
            businessStatus,
            packageNo,
            subrangeStart,
            subrangeEnd,
            applicantParticipantCode,
            investorParticipantCode,
            clearingOrderNo
        );
    }

    /**
     * 处理 `summary` HTTP 请求，绑定请求参数、调用对应业务服务并返回响应。
     *
     * <p>实现要点：直接执行精确计算并返回结果，不产生持久化副作用。
     *
     * @param dateFrom 日期from业务日期。
     * @param dateTo 日期至业务日期。
     * @param businessCategory 票据业务类别。
     * @param businessStatus 业务案例的最新状态。
     * @param packageNo 30 位 CPES 票据包号。
     * @param subrangeStart 子票区间起始序号下限。
     * @param subrangeEnd 子票区间截止序号上限。
     * @param applicantParticipantCode applicant相关直接参与者代码。
     * @param investorParticipantCode investor相关直接参与者代码。
     * @param clearingOrderNo 清算orderno号码。
     *
     * @return 返回 `DiscountLedgerSummary` 类型的处理结果。
     */
    @GetMapping("/summary")
    public DiscountLedgerSummary summary(
        @RequestParam(name = "dateFrom", required = false)
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
        @RequestParam(name = "dateTo", required = false)
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo,
        @RequestParam(name = "businessCategory", defaultValue = "")
        String businessCategory,
        @RequestParam(name = "businessStatus", defaultValue = "")
        String businessStatus,
        @RequestParam(name = "packageNo", defaultValue = "") String packageNo,
        @RequestParam(name = "subrangeStart", required = false) Long subrangeStart,
        @RequestParam(name = "subrangeEnd", required = false) Long subrangeEnd,
        @RequestParam(name = "applicantParticipantCode", defaultValue = "")
        String applicantParticipantCode,
        @RequestParam(name = "investorParticipantCode", defaultValue = "")
        String investorParticipantCode,
        @RequestParam(name = "clearingOrderNo", defaultValue = "")
        String clearingOrderNo
    ) {
        return discountService.summary(
            dateFrom,
            dateTo,
            businessCategory,
            businessStatus,
            packageNo,
            subrangeStart,
            subrangeEnd,
            applicantParticipantCode,
            investorParticipantCode,
            clearingOrderNo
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
        Map<String, Object> detail = discountService.detail(id);
        return detail.isEmpty()
            ? ResponseEntity.notFound().build()
            : ResponseEntity.ok(detail);
    }
}
