package com.finance.billsim.web;

import com.finance.billsim.service.BillStatusChangeService;
import com.finance.billsim.service.InboundResult;
import com.finance.billsim.service.SampleEndorsementService;
import com.finance.billsim.service.SampleLifecycleService;
import com.finance.billsim.service.SampleApprovalService;
import com.finance.billsim.service.SampleDiscountService;
import com.finance.billsim.service.SampleRecourseService;
import com.finance.billsim.service.SampleTradeService;
import com.finance.billsim.service.BillCancellationSampleService;
import com.finance.billsim.service.TradeClickResponseService;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.TradeFamilyMapper;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.TradeClickQuoteRecord;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 各类业务流程联调样例和本地下行接收入口。
 *
 * <p><b>职责契约：</b>HTTP 边界：本类只负责请求绑定、管理查询或服务调用，不直接访问数据库，也不替代服务层执行金额、状态和权属校验。
 * <p><b>结构说明：</b>对外 HTTP 动作包括 `DevController`、`receiveDownlink`、`endorsementSample`、`issueSample`、`acceptanceSample`、`collectionSample`、`guaranteeSample`、`pledgeSample`；返回对象直接决定管理端可观察的数据结构。
 * <p><b>关键不变量：</b>HTTP 层不得吞掉业务错误码；请求参数和服务返回值必须保持可追踪。
 */
@RestController
public class DevController {
    private final SampleEndorsementService sampleEndorsementService;
    private final SampleLifecycleService sampleLifecycleService;
    private final SampleApprovalService sampleApprovalService;
    private final SampleDiscountService sampleDiscountService;
    private final SampleRecourseService sampleRecourseService;
    private final BillCancellationSampleService cancellationSampleService;
    private final SampleTradeService sampleTradeService;
    private final BillStatusChangeService billStatusChangeService;
    private final MessageMapper messageMapper;
    private final BusinessMapper businessMapper;
    private final TradeFamilyMapper tradeFamilyMapper;
    private final TradeClickResponseService tradeClickResponseService;

    /**
     * 构造 `DevController` 并保存运行期协作者。注入内容包括：样例背书业务组件，用于完成对应的校验、编排或持久化、样例lifecycle业务组件，用于完成对应的校验、编排或持久化、样例审批业务组件，用于完成对应的校验、编排或持久化、样例贴现业务组件，用于完成对应的校验、编排或持久化、样例追索业务组件，用于完成对应的校验、编排或持久化、cancellation样例业务组件，用于完成对应的校验、编排或持久化、样例交易业务组件，用于完成对应的校验、编排或持久化、报文持久化接口，用于读取或写入相关表、业务持久化接口，用于读取或写入相关表、交易family持久化接口，用于读取或写入相关表、交易点击成交应答业务组件，用于完成对应的校验、编排或持久化
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param sampleEndorsementService 样例背书业务组件，用于完成对应的校验、编排或持久化。
     * @param sampleLifecycleService 样例lifecycle业务组件，用于完成对应的校验、编排或持久化。
     * @param sampleApprovalService 样例审批业务组件，用于完成对应的校验、编排或持久化。
     * @param sampleDiscountService 样例贴现业务组件，用于完成对应的校验、编排或持久化。
     * @param sampleRecourseService 样例追索业务组件，用于完成对应的校验、编排或持久化。
     * @param cancellationSampleService cancellation样例业务组件，用于完成对应的校验、编排或持久化。
     * @param sampleTradeService 样例交易业务组件，用于完成对应的校验、编排或持久化。
     * @param billStatusChangeService 场务票据状态变更服务。
     * @param messageMapper 报文持久化接口，用于读取或写入相关表。
     * @param businessMapper 业务持久化接口，用于读取或写入相关表。
     * @param tradeFamilyMapper 交易family持久化接口，用于读取或写入相关表。
     * @param tradeClickResponseService 交易点击成交应答业务组件，用于完成对应的校验、编排或持久化。
     */
    public DevController(
        SampleEndorsementService sampleEndorsementService,
        SampleLifecycleService sampleLifecycleService,
        SampleApprovalService sampleApprovalService,
        SampleDiscountService sampleDiscountService,
        SampleRecourseService sampleRecourseService,
        BillCancellationSampleService cancellationSampleService,
        SampleTradeService sampleTradeService,
        BillStatusChangeService billStatusChangeService,
        MessageMapper messageMapper,
        BusinessMapper businessMapper,
        TradeFamilyMapper tradeFamilyMapper,
        TradeClickResponseService tradeClickResponseService
    ) {
        this.sampleEndorsementService = sampleEndorsementService;
        this.sampleLifecycleService = sampleLifecycleService;
        this.sampleApprovalService = sampleApprovalService;
        this.sampleDiscountService = sampleDiscountService;
        this.sampleRecourseService = sampleRecourseService;
        this.cancellationSampleService = cancellationSampleService;
        this.sampleTradeService = sampleTradeService;
        this.billStatusChangeService = billStatusChangeService;
        this.messageMapper = messageMapper;
        this.businessMapper = businessMapper;
        this.tradeFamilyMapper = tradeFamilyMapper;
        this.tradeClickResponseService = tradeClickResponseService;
    }

    /**
     * 处理 `receiveDownlink` HTTP 请求，绑定请求参数、调用对应业务服务并返回响应。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param payload 待处理的完整传输报文或 HTTP 报文字节。
     *
     * @return 返回 `Map<String, Object>` 类型的处理结果。
     */
    @PostMapping(value = "/dev/ticket-system/downlink", consumes = MediaType.ALL_VALUE)
    public Map<String, Object> receiveDownlink(@RequestBody byte[] payload) {
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("received", true);
        result.put("bytes", payload.length);
        return result;
    }

    /**
     * 响应 `endorsementSample` 联调请求，构造指定业务样例报文并交给统一入站流程。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param sameParticipant 交易双方是否映射为同一参与机构。
     * @param packageNo 票据包号；为空时自动选择第一张机构 A 可流通票据。
     * @param rangeEnd 部分背书截止序号；为空时按整包背书。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    @PostMapping("/api/dev/endorsement-sample")
    public InboundResult endorsementSample(
        @RequestParam(name = "sameParticipant", defaultValue = "false") boolean sameParticipant,
        @RequestParam(name = "packageNo", required = false) String packageNo,
        @RequestParam(name = "rangeEnd", required = false) Long rangeEnd
    ) {
        if (rangeEnd != null) {
            return sampleEndorsementService.sendPartial(packageNo, rangeEnd);
        }
        return sampleEndorsementService.send(packageNo, sameParticipant);
    }

    /**
     * 响应 `issueSample` 联调请求，构造指定业务样例报文并交给统一入站流程。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param billType 票据种类代码：AC01 银票/财票，AC02 商票；为空时按 AC01。
     * @param amount 票面金额；为空时使用 1000.00。
     * @param nonTransferable 是否在出票时登记不得转让（EM01）。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    @PostMapping("/api/dev/issue-sample")
    public InboundResult issueSample(
        @RequestParam(name = "billType", defaultValue = "AC01") String billType,
        @RequestParam(name = "amount", required = false) BigDecimal amount,
        @RequestParam(name = "nonTransferable", defaultValue = "false")
        boolean nonTransferable
    ) {
        return sampleLifecycleService.issueBill(billType, amount, nonTransferable);
    }

    /**
     * 响应 `acceptanceSample` 联调请求，构造指定业务样例报文并交给统一入站流程。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    @PostMapping("/api/dev/acceptance-sample")
    public InboundResult acceptanceSample() {
        return sampleLifecycleService.promptAcceptance();
    }

    /**
     * 响应 `collectionSample` 联调请求，构造指定业务样例报文并交给统一入站流程。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param sameParticipant 交易双方是否映射为同一参与机构。
     * @param packageNo 票据包号；为空时先创建一张已承兑票据再提示收票。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    @PostMapping("/api/dev/collection-sample")
    public InboundResult collectionSample(
        @RequestParam(name = "sameParticipant", defaultValue = "false") boolean sameParticipant,
        @RequestParam(name = "packageNo", required = false) String packageNo
    ) {
        if (packageNo != null && !packageNo.trim().isEmpty()) {
            return sampleApprovalService.collect(packageNo.trim());
        }
        return sampleApprovalService.collect(
            sampleApprovalService.issueAcceptedBill(sameParticipant).getPackageNo()
        );
    }

    /**
     * 响应 `guaranteeSample` 联调请求，构造指定业务样例报文并交给统一入站流程。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param packageNo 30 位 CPES 票据包号。
     * @param sameParticipant 交易双方是否映射为同一参与机构。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    @PostMapping("/api/dev/guarantee-sample")
    public InboundResult guaranteeSample(
        @RequestParam String packageNo,
        @RequestParam(name = "sameParticipant", defaultValue = "false") boolean sameParticipant
    ) {
        return sampleApprovalService.guarantee(packageNo, sameParticipant);
    }

    /**
     * 响应 `pledgeSample` 联调请求，构造指定业务样例报文并交给统一入站流程。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param packageNo 30 位 CPES 票据包号。
     * @param sameParticipant 交易双方是否映射为同一参与机构。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    @PostMapping("/api/dev/pledge-sample")
    public InboundResult pledgeSample(
        @RequestParam String packageNo,
        @RequestParam(name = "sameParticipant", defaultValue = "false") boolean sameParticipant
    ) {
        return sampleApprovalService.pledge(packageNo, sameParticipant);
    }

    /**
     * 响应 `creditEnhancementSample` 联调请求，构造指定业务样例报文并交给统一入站流程。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param businessCategory 票据业务类别。
     * @param registrationType 登记类型代码。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    @PostMapping("/api/dev/credit-enhancement-sample")
    public InboundResult creditEnhancementSample(
        @RequestParam(name = "businessCategory", defaultValue = "BC05") String businessCategory,
        @RequestParam(name = "registrationType", defaultValue = "OT01") String registrationType
    ) {
        return sampleApprovalService.creditEnhancement(businessCategory, registrationType);
    }

    /**
     * 响应 `discountSample` 联调请求，构造指定业务样例报文并交给统一入站流程。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param packageNo 30 位 CPES 票据包号。
     * @param businessCategory 票据业务类别。
     * @param sameParticipant 交易双方是否映射为同一参与机构。
     * @param settlementMode 结算mode字符串值，具体格式由对应协议字段约束。
     * @param guaranteeEnhancerChannelCode 保证enhancer相关 CPES 渠道代码。
     * @param discountGuarantorChannelCode 贴现guarantor相关 CPES 渠道代码。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    @PostMapping("/api/dev/discount-sample")
    public InboundResult discountSample(
        @RequestParam String packageNo,
        @RequestParam(name = "businessCategory", defaultValue = "BC09") String businessCategory,
        @RequestParam(name = "sameParticipant", defaultValue = "false") boolean sameParticipant,
        @RequestParam(name = "settlementMode", defaultValue = "ST02") String settlementMode,
        @RequestParam(name = "guaranteeEnhancerChannelCode", required = false)
        String guaranteeEnhancerChannelCode,
        @RequestParam(name = "discountGuarantorChannelCode", required = false)
        String discountGuarantorChannelCode
    ) {
        return sampleDiscountService.discount(
            packageNo,
            businessCategory,
            sameParticipant,
            settlementMode,
            guaranteeEnhancerChannelCode,
            discountGuarantorChannelCode
        );
    }

    /**
     * 响应 `discountRedemptionSample` 联调请求，构造指定业务样例报文并交给统一入站流程。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param packageNo 30 位 CPES 票据包号。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    @PostMapping("/api/dev/discount-redemption-sample")
    public InboundResult discountRedemptionSample(@RequestParam String packageNo) {
        return sampleDiscountService.redeem(packageNo);
    }

    /**
     * 响应 `recourseSample` 联调请求，构造指定业务样例报文并交给统一入站流程。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param packageNo 30 位 CPES 票据包号。
     * @param businessCategory 票据业务类别。
     * @param autoRecoursee 是否自动recoursee的开关。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    @PostMapping("/api/dev/recourse-sample")
    public InboundResult recourseSample(
        @RequestParam(required = false) String packageNo,
        @RequestParam(name = "businessCategory", defaultValue = "BC15")
        String businessCategory,
        @RequestParam(name = "autoRecoursee", defaultValue = "true")
        boolean autoRecoursee
    ) {
        return sampleRecourseService.recourseSample(
            packageNo,
            businessCategory,
            autoRecoursee
        );
    }

    /**
     * 响应 `billWithdrawSample` 联调请求，构造指定业务样例报文并交给统一入站流程。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param packageNo 30 位 CPES 票据包号。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    @PostMapping("/api/dev/bill-withdraw-sample")
    public InboundResult billWithdrawSample(
        @RequestParam(required = false) String packageNo
    ) {
        return cancellationSampleService.withdraw(packageNo);
    }

    /**
     * 响应 `acceptanceGuaranteeSample` 联调请求，构造承兑保证样例报文并交给统一入站流程。
     *
     * <p>实现要点：被保证人为票据承兑人，保证人为机构 A，用于验证承兑保证成功后的 AR05 出票人通知。
     *
     * @param packageNo 30 位 CPES 票据包号；为空时选择第一张已承兑票据。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    @PostMapping("/api/dev/acceptance-guarantee-sample")
    public InboundResult acceptanceGuaranteeSample(
        @RequestParam(required = false) String packageNo
    ) {
        return sampleApprovalService.acceptanceGuarantee(packageNo);
    }

    /**
     * 响应场务票据状态变更联调请求，变更票据状态或风险状态并生成 AR10 通知。
     *
     * <p>实现要点：只允许 CPES 已定义的状态和风险状态枚举，至少提供一个变更字段；
     * 变更类型为空时按实际变化字段推导，返回生成的 CIM.019 报文列表。
     *
     * @param packageNo 30 位 CPES 票据包号。
     * @param billStatus 变更后的票据状态，可为空。
     * @param riskStatus 变更后的风险状态，可为空。
     * @param changeType 变更类型 01/02/03，可为空。
     * @param note 场务备注，可为空。
     *
     * @return 返回生成的 CIM.019 报文列表。
     */
    @PostMapping("/api/dev/bill-state-change")
    public List<MessageRecord> billStateChangeSample(
        @RequestParam String packageNo,
        @RequestParam(required = false) String billStatus,
        @RequestParam(required = false) String riskStatus,
        @RequestParam(required = false) String changeType,
        @RequestParam(required = false) String note
    ) {
        return billStatusChangeService.change(
            packageNo,
            billStatus,
            riskStatus,
            changeType,
            note
        );
    }

    /**
     * 响应 `transferabilityRevokeSample` 联调请求，构造指定业务样例报文并交给统一入站流程。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param packageNo 30 位 CPES 票据包号。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    @PostMapping("/api/dev/transferability-revoke-sample")
    public InboundResult transferabilityRevokeSample(
        @RequestParam(required = false) String packageNo
    ) {
        return cancellationSampleService.revokeTransferability(packageNo);
    }

    /**
     * 响应 `recourseSettlementSample` 联调请求，构造指定业务样例报文并交给统一入站流程。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * @param applicationMessageInstanceId 申请相关报文实例数据库主键。
     * @param partial 是否仅处理部分子票区间或部分金额。
     * @param clearingOutcome 清算结果，用于模拟成功或失败分支。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    @PostMapping("/api/dev/recourse-settlement-sample")
    public InboundResult recourseSettlementSample(
        @RequestParam Long applicationMessageInstanceId,
        @RequestParam(defaultValue = "false") boolean partial,
        @RequestParam(name = "clearingOutcome", defaultValue = "SUCCEEDED")
        String clearingOutcome
    ) {
        MessageRecord application = messageMapper.findById(applicationMessageInstanceId);
        if (application == null) {
            throw new IllegalArgumentException("追索通知报文不存在");
        }
        return sampleRecourseService.settlementSample(
            application.getMessageId(),
            partial,
            "ST01",
            clearingOutcome
        );
    }

    /**
     * 响应 `transferDiscountQuoteSample` 联调请求，构造指定业务样例报文并交给统一入站流程。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param packageNo 30 位 CPES 票据包号。
     * @param sameParticipant 交易双方是否映射为同一参与机构。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    @PostMapping("/api/dev/transfer-discount-quote-sample")
    public InboundResult transferDiscountQuoteSample(
        @RequestParam String packageNo,
        @RequestParam(name = "sameParticipant", defaultValue = "false") boolean sameParticipant
    ) {
        return sampleTradeService.transferDiscountQuote(packageNo, sameParticipant);
    }

    /**
     * 响应 `transferDiscountQuoteModifySample` 联调请求，构造指定业务样例报文并交给统一入站流程。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param packageNo 30 位 CPES 票据包号。
     * @param quoteId 交易报价业务标识。
     * @param originalMessageId 需要关联或应答的原报文标识。
     * @param sameParticipant 交易双方是否映射为同一参与机构。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    @PostMapping("/api/dev/transfer-discount-quote-modify-sample")
    public InboundResult transferDiscountQuoteModifySample(
        @RequestParam String packageNo,
        @RequestParam String quoteId,
        @RequestParam String originalMessageId,
        @RequestParam(name = "sameParticipant", defaultValue = "true") boolean sameParticipant
    ) {
        return sampleTradeService.transferDiscountQuoteModification(
            packageNo,
            quoteId,
            originalMessageId,
            sameParticipant
        );
    }

    /**
     * 响应 `transferDiscountInquirySample` 联调请求，构造指定业务样例报文并交给统一入站流程。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param packageNo 30 位 CPES 票据包号。
     * @param sameParticipant 交易双方是否映射为同一参与机构。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    @PostMapping("/api/dev/transfer-discount-inquiry-sample")
    public InboundResult transferDiscountInquirySample(
        @RequestParam String packageNo,
        @RequestParam(name = "sameParticipant", defaultValue = "false")
        boolean sameParticipant
    ) {
        return sampleTradeService.transferDiscountInquiry(packageNo, sameParticipant);
    }

    /**
     * 响应 `transferDiscountInquiryModifySample` 联调请求，构造指定业务样例报文并交给统一入站流程。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param reqId req业务标识。
     * @param addPackageNo addpackageno号码。
     * @param deletePackageNo deletepackageno号码。
     * @param sameParticipant 交易双方是否映射为同一参与机构。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    @PostMapping("/api/dev/transfer-discount-inquiry-modify-sample")
    public InboundResult transferDiscountInquiryModifySample(
        @RequestParam String reqId,
        @RequestParam(required = false) String addPackageNo,
        @RequestParam(required = false) String deletePackageNo,
        @RequestParam(name = "sameParticipant", defaultValue = "false")
        boolean sameParticipant
    ) {
        return sampleTradeService.transferDiscountInquiryModification(
            reqId,
            addPackageNo,
            deletePackageNo,
            sameParticipant
        );
    }

    /**
     * 响应 `transferDiscountInquiryCancelSample` 联调请求，构造指定业务样例报文并交给统一入站流程。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param reqId req业务标识。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    @PostMapping("/api/dev/transfer-discount-inquiry-cancel-sample")
    public InboundResult transferDiscountInquiryCancelSample(@RequestParam String reqId) {
        return sampleTradeService.transferDiscountInquiryCancel(reqId);
    }

    /**
     * 响应 `clickQuoteSample` 联调请求，构造指定业务样例报文并交给统一入站流程。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param packageNos 参与本次业务的多个 CPES 票据包号。
     * @param partialDeal 是否允许部分成交。
     * @param sameParticipant 交易双方是否映射为同一参与机构。
     * @param autoRespond 是否自动应答的开关。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    @PostMapping("/api/dev/click-quote-sample")
    public InboundResult clickQuoteSample(
        @RequestParam String packageNos,
        @RequestParam(name = "partialDeal", defaultValue = "true") boolean partialDeal,
        @RequestParam(name = "sameParticipant", defaultValue = "false")
        boolean sameParticipant,
        @RequestParam(name = "autoRespond", defaultValue = "true") boolean autoRespond
    ) {
        return sampleTradeService.clickQuote(
            packageNos,
            partialDeal,
            sameParticipant,
            autoRespond
        );
    }

    /**
     * 响应 `clickResponseSample` 联调请求，构造指定业务样例报文并交给统一入站流程。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * @param applicationMessageInstanceId 申请相关报文实例数据库主键。
     * @param packageNo 30 位 CPES 票据包号。
     * @param clearingFailure 是否强制触发清算失败。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    @PostMapping("/api/dev/click-response-sample")
    public InboundResult clickResponseSample(
        @RequestParam Long applicationMessageInstanceId,
        @RequestParam(required = false) String packageNo,
        @RequestParam(name = "clearingFailure", defaultValue = "false")
        boolean clearingFailure
    ) {
        MessageRecord application =
            messageMapper.findById(applicationMessageInstanceId);
        TradeClickQuoteRecord quote = tradeFamilyMapper
            .findClickQuoteByApplicationMessageId(applicationMessageInstanceId);
        return tradeClickResponseService.respondAutomatically(
            application,
            businessMapper.findBusinessCaseById(quote.getBusinessCaseId()),
            quote,
            clearingFailure,
            packageNo
        );
    }

    /**
     * 响应 `clickCancelSample` 联调请求，构造指定业务样例报文并交给统一入站流程。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param quoteId 交易报价业务标识。
     * @param quoteRelId 报价rel业务标识。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    @PostMapping("/api/dev/click-cancel-sample")
    public InboundResult clickCancelSample(
        @RequestParam String quoteId,
        @RequestParam String quoteRelId
    ) {
        return sampleTradeService.clickCancel(quoteId, quoteRelId);
    }

    /**
     * 响应 `anonymousRepoQuoteSample` 联调请求，构造指定业务样例报文并交给统一入站流程。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param autoMatch 是否自动match的开关。
     * @param sameParticipant 交易双方是否映射为同一参与机构。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    @PostMapping("/api/dev/anonymous-repo-quote-sample")
    public InboundResult anonymousRepoQuoteSample(
        @RequestParam(name = "autoMatch", defaultValue = "true") boolean autoMatch,
        @RequestParam(name = "sameParticipant", defaultValue = "false")
        boolean sameParticipant
    ) {
        return sampleTradeService.anonymousRepoQuote(autoMatch, sameParticipant);
    }

    /**
     * 响应 `anonymousRepoSubmitSample` 联调请求，构造指定业务样例报文并交给统一入站流程。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param applicationMessageInstanceId 申请相关报文实例数据库主键。
     * @param packageNos 参与本次业务的多个 CPES 票据包号。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    @PostMapping("/api/dev/anonymous-repo-submit-sample")
    public InboundResult anonymousRepoSubmitSample(
        @RequestParam Long applicationMessageInstanceId,
        @RequestParam String packageNos
    ) {
        return sampleTradeService.anonymousRepoSubmit(
            applicationMessageInstanceId,
            packageNos
        );
    }

    /**
     * 响应 `anonymousRepoCancelSample` 联调请求，构造指定业务样例报文并交给统一入站流程。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param quoteId 交易报价业务标识。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    @PostMapping("/api/dev/anonymous-repo-cancel-sample")
    public InboundResult anonymousRepoCancelSample(@RequestParam String quoteId) {
        return sampleTradeService.anonymousRepoCancel(quoteId);
    }
}
