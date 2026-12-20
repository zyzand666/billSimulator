package com.finance.billsim.web;

import com.finance.billsim.service.BillCirculationGraphService;
import com.finance.billsim.service.MessageTraceService;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 实景报文链路泳道追踪器与票据流转交易星系图只读查询 API。
 *
 * <p><b>职责契约：</b>HTTP 边界仅负责参数解析与只读图谱返回，不修改业务状态。
 */
@RestController
@RequestMapping("/api")
public class GraphTraceController {

    private final MessageTraceService messageTraceService;
    private final BillCirculationGraphService billCirculationGraphService;

    /**
     * 构造图谱与链路追踪控制器。
     */
    public GraphTraceController(
        MessageTraceService messageTraceService,
        BillCirculationGraphService billCirculationGraphService
    ) {
        this.messageTraceService = messageTraceService;
        this.billCirculationGraphService = billCirculationGraphService;
    }

    /** 按报文实例主键获取完整实景报文泳道链路。 */
    @GetMapping("/messages/{id}/trace")
    public ResponseEntity<Map<String, Object>> traceByMessage(@PathVariable("id") Long id) {
        Map<String, Object> trace = messageTraceService.traceByMessageId(id);
        return trace == null ? ResponseEntity.notFound().build() : ResponseEntity.ok(trace);
    }

    /** 按业务案例主键获取完整实景报文泳道链路。 */
    @GetMapping("/business-cases/{caseId}/trace")
    public ResponseEntity<Map<String, Object>> traceByBusinessCase(@PathVariable("caseId") Long caseId) {
        Map<String, Object> trace = messageTraceService.traceByBusinessCaseId(caseId);
        return trace == null ? ResponseEntity.notFound().build() : ResponseEntity.ok(trace);
    }

    /** 按协议失败记录主键获取异常链路追踪泳道。 */
    @GetMapping("/protocol-failures/{id}/trace")
    public ResponseEntity<Map<String, Object>> traceByProtocolFailure(@PathVariable("id") Long id) {
        Map<String, Object> trace = messageTraceService.traceByProtocolFailureId(id);
        return trace == null ? ResponseEntity.notFound().build() : ResponseEntity.ok(trace);
    }

    /** 按票据主键获取票据单向线性流转图谱（默认 SUB_BILL 单子票含父代血缘，可选 PACKAGE 全包分流全景）。 */
    @GetMapping("/bills/{billId}/circulation-graph")
    public ResponseEntity<Map<String, Object>> billCirculationGraph(
        @PathVariable("billId") Long billId,
        @RequestParam(name = "scope", defaultValue = "SUB_BILL") String scope
    ) {
        Map<String, Object> graph = billCirculationGraphService.buildForBill(billId, scope);
        return graph == null ? ResponseEntity.notFound().build() : ResponseEntity.ok(graph);
    }

    /** 按交易成交单编号获取关联票据流转与交易关系图谱。 */
    @GetMapping("/trades/deals/{dealId}/flow-graph")
    public ResponseEntity<Map<String, Object>> tradeDealFlowGraph(@PathVariable("dealId") String dealId) {
        Map<String, Object> graph = billCirculationGraphService.buildForTradeDeal(dealId);
        return graph == null ? ResponseEntity.notFound().build() : ResponseEntity.ok(graph);
    }
}
