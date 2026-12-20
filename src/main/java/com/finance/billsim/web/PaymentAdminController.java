package com.finance.billsim.web;

import com.finance.billsim.domain.ClearingRequestRecord;
import com.finance.billsim.persistence.mapper.PaymentMapper;
import com.finance.billsim.service.DvpClearingPolicy;
import com.finance.billsim.service.InboundResult;
import com.finance.billsim.service.PaymentClearingService;
import com.finance.billsim.service.PaymentSampleService;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 付款、清算请求和清算通知查询 API。
 *
 * <p><b>职责契约：</b>HTTP 边界：本类只负责请求绑定、管理查询或服务调用，不直接访问数据库，也不替代服务层执行金额、状态和权属校验。
 * <p><b>结构说明：</b>对外 HTTP 动作包括 `PaymentAdminController`、`payments`、`promptPaymentSample`、`activePaymentSample`、`clearingCompleteSample`；返回对象直接决定管理端可观察的数据结构。
 * <p><b>关键不变量：</b>HTTP 层不得吞掉业务错误码；请求参数和服务返回值必须保持可追踪。
 */
@RestController
public class PaymentAdminController {
    private final PaymentMapper paymentMapper;
    private final PaymentSampleService sampleService;
    private final DvpClearingPolicy dvpClearingPolicy;
    private final PaymentClearingService clearingService;

    /**
     * 构造 `PaymentAdminController` 并保存运行期协作者。
     *
     * @param paymentMapper 付款持久化接口，用于读取或写入相关表。
     * @param sampleService 样例业务组件。
     * @param dvpClearingPolicy DVP 资金清算模拟策略服务。
     * @param clearingService DVP 清算处理服务。
     */
    public PaymentAdminController(
        PaymentMapper paymentMapper,
        PaymentSampleService sampleService,
        DvpClearingPolicy dvpClearingPolicy,
        PaymentClearingService clearingService
    ) {
        this.paymentMapper = paymentMapper;
        this.sampleService = sampleService;
        this.dvpClearingPolicy = dvpClearingPolicy;
        this.clearingService = clearingService;
    }

    /**
     * 响应 `payments` 管理查询，读取报文、交易、票据或待办台账并转换为 HTTP JSON。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * @return 返回 `Map<String, Object>` 类型的处理结果。
     */
    @GetMapping("/api/payments")
    public Map<String, Object> payments(
        @RequestParam(name = "limit", defaultValue = "200") int limit
    ) {
        int safeLimit = Math.max(1, Math.min(500, limit));
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("payments", paymentMapper.findPaymentsFiltered(null, null, safeLimit));
        result.put("clearingRequests", paymentMapper.findClearingRequestsFiltered(null, null, safeLimit));
        result.put("clearingNotices", paymentMapper.findClearingNoticesFiltered(null, safeLimit));
        return result;
    }

    /**
     * 响应 `promptPaymentSample` 联调请求，构造指定业务样例报文并交给统一入站流程。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param packageNo 30 位 CPES 票据包号。
     * @param matured 票据是否已到期。
     * @param clearingOutcome 清算结果，用于模拟成功或失败分支。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    @PostMapping("/api/dev/prompt-payment-sample")
    public InboundResult promptPaymentSample(
        @RequestParam String packageNo,
        @RequestParam(name = "matured", defaultValue = "false") boolean matured,
        @RequestParam(name = "clearingOutcome", defaultValue = "SUCCEEDED")
        String clearingOutcome
    ) {
        return sampleService.promptPayment(packageNo, matured, clearingOutcome);
    }

    /**
     * 响应 `activePaymentSample` 联调请求，构造指定业务样例报文并交给统一入站流程。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param packageNo 30 位 CPES 票据包号。
     * @param matured 票据是否已到期。
     * @param clearingOutcome 清算结果，用于模拟成功或失败分支。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    @PostMapping("/api/dev/active-payment-sample")
    public InboundResult activePaymentSample(
        @RequestParam String packageNo,
        @RequestParam(name = "matured", defaultValue = "true") boolean matured,
        @RequestParam(name = "clearingOutcome", defaultValue = "SUCCEEDED")
        String clearingOutcome
    ) {
        return sampleService.activePayment(packageNo, matured, clearingOutcome);
    }

    @PostMapping("/api/dev/clearing-complete-sample")
    public PaymentClearingService.PaymentClearingResult clearingCompleteSample(
        @RequestParam Long clearingRequestId,
        @RequestParam(name = "success", defaultValue = "true") boolean success,
        @RequestParam(name = "crossChannel", defaultValue = "false")
        boolean crossChannel
    ) {
        return sampleService.completeClearing(
            clearingRequestId,
            success,
            crossChannel
        );
    }

    /**
     * 读取当前 DVP 清算模拟策略与所有排队中的清算请求列表。
     *
     * @return 策略快照及排队清算请求列表。
     */
    @GetMapping("/api/payments/dvp-policy")
    public Map<String, Object> dvpPolicy() {
        Map<String, Object> result = new LinkedHashMap<String, Object>(
            dvpClearingPolicy.snapshot()
        );
        result.put("queuedRequests", findQueuedClearingRequests());
        return result;
    }

    /**
     * 更新 DVP 清算模拟策略（正常成功 / 排队 / 清算失败，及单次触发自动复位开关）。
     *
     * @param body 包含 {@code outcome} 与可选 {@code autoResetAfterOne} 的请求体。
     *
     * @return 更新后的策略快照及排队清算请求列表。
     */
    @PutMapping("/api/payments/dvp-policy")
    public Map<String, Object> updateDvpPolicy(
        @RequestBody(required = false) Map<String, Object> body
    ) {
        String outcome = body == null || body.get("outcome") == null
            ? PaymentClearingService.SUCCEEDED
            : String.valueOf(body.get("outcome"));
        boolean autoReset = body != null
            && Boolean.parseBoolean(String.valueOf(body.get("autoResetAfterOne")));
        Map<String, Object> result = new LinkedHashMap<String, Object>(
            dvpClearingPolicy.update(outcome, autoReset)
        );
        result.put("queuedRequests", findQueuedClearingRequests());
        return result;
    }

    /**
     * 人工释放一笔排队中的 DVP 清算请求，按付款类型或指定模式下发 CAS.001.002 / CAS.016.001 并更新票据状态。
     *
     * @param clearingRequestId 清算请求主键。
     * @param body 包含 {@code success}（默认 true）与可选 {@code crossChannel}（省略时按付款类型自动判定）。
     *
     * @return 释放后的清算结果。
     */
    @PostMapping("/api/payments/clearing/{clearingRequestId}/complete")
    public Map<String, Object> completeQueuedClearing(
        @PathVariable("clearingRequestId") Long clearingRequestId,
        @RequestBody(required = false) Map<String, Object> body
    ) {
        boolean success = body == null
            || body.get("success") == null
            || Boolean.parseBoolean(String.valueOf(body.get("success")));
        Boolean crossChannel = body == null || body.get("crossChannel") == null
            ? null
            : Boolean.valueOf(Boolean.parseBoolean(String.valueOf(body.get("crossChannel"))));
        PaymentClearingService.PaymentClearingResult clearingResult =
            clearingService.completeQueued(clearingRequestId, success, crossChannel);
        Map<String, Object> response = new LinkedHashMap<String, Object>();
        response.put("clearingRequestId", clearingRequestId);
        response.put("resultCode", clearingResult.getResultCode());
        response.put("resultMessage", clearingResult.getResultMessage());
        response.put("deliveryOrderNo", clearingResult.getClearing().getDeliveryOrderNo());
        response.put("noticeMessageId",
            clearingResult.getNotice() == null ? null : clearingResult.getNotice().getMessageId());
        response.put("noticeMessageCode",
            clearingResult.getNotice() == null ? null : clearingResult.getNotice().getMessageCode());
        response.put("queuedRequests", findQueuedClearingRequests());
        return response;
    }

    private List<ClearingRequestRecord> findQueuedClearingRequests() {
        List<ClearingRequestRecord> queued = paymentMapper.findClearingRequestsByStatus("QUEUED", 200);
        return queued == null ? new ArrayList<ClearingRequestRecord>() : queued;
    }
}
