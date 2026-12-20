package com.finance.billsim.web;

import com.finance.billsim.service.TradeInfoAdminService;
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
 * 贸易信息登记管理端查询接口。
 *
 * <p><b>职责契约：</b>HTTP 边界：只负责请求参数绑定和只读视图返回，不修改贸易
 * 信息，也不替代 CIM.031 登记服务执行校验。
 * <p><b>关键不变量：</b>分页参数必须被规范化；不存在的详情返回 404；查询接口
 * 不触发任何业务写入或下行。
 */
@RestController
@RequestMapping("/api/trade-info")
public class TradeInfoAdminController {
    private final TradeInfoAdminService tradeInfoAdminService;

    /**
     * 构造贸易信息管理端控制器。
     *
     * @param tradeInfoAdminService 贸易信息管理端查询服务。
     */
    public TradeInfoAdminController(TradeInfoAdminService tradeInfoAdminService) {
        this.tradeInfoAdminService = tradeInfoAdminService;
    }

    /**
     * 分页查询贸易信息。
     *
     * @param page 页码，从 0 开始。
     * @param size 每页条数。
     * @param packageNo 票据包号。
     * @param subrangeStart 子票区间起始下限。
     * @param subrangeEnd 子票区间截止上限。
     * @param billBehavior 票据行为。
     * @param registrationType 登记类型。
     * @param status 记录状态。
     * @param tradeMode 贸易方式。
     * @param company 企业关键字。
     * @param documentNo 单据编号关键字。
     * @param dateFrom 登记日期起。
     * @param dateTo 登记日期止。
     * @return 返回分页视图。
     */
    @GetMapping("/page")
    public Map<String, Object> page(
        @RequestParam(name = "page", defaultValue = "0") int page,
        @RequestParam(name = "size", defaultValue = "20") int size,
        @RequestParam(name = "packageNo", required = false) String packageNo,
        @RequestParam(name = "subrangeStart", required = false)
            Long subrangeStart,
        @RequestParam(name = "subrangeEnd", required = false)
            Long subrangeEnd,
        @RequestParam(name = "billBehavior", required = false)
            String billBehavior,
        @RequestParam(name = "registrationType", required = false)
            String registrationType,
        @RequestParam(name = "status", required = false) String status,
        @RequestParam(name = "tradeMode", required = false) String tradeMode,
        @RequestParam(name = "company", required = false) String company,
        @RequestParam(name = "documentNo", required = false) String documentNo,
        @RequestParam(name = "dateFrom", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
        @RequestParam(name = "dateTo", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo
    ) {
        return tradeInfoAdminService.page(
            page,
            size,
            packageNo,
            subrangeStart,
            subrangeEnd,
            billBehavior,
            registrationType,
            status,
            tradeMode,
            company,
            documentNo,
            dateFrom,
            dateTo
        );
    }

    /**
     * 查询贸易信息详情。
     *
     * @param id 贸易信息主键。
     * @return 返回详情视图；记录不存在时返回 404。
     */
    @GetMapping("/{id}")
    public ResponseEntity<Map<String, Object>> detail(
        @PathVariable("id") Long id
    ) {
        Map<String, Object> detail = tradeInfoAdminService.detail(id);
        if (detail == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(detail);
    }
}
