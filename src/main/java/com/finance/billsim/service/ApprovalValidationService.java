package com.finance.billsim.service;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.protocol.ParsedXmlMessage;
import java.math.BigDecimal;
import org.springframework.stereotype.Service;

/**
 * 审批类业务共用金额、子区间和票据连续性校验。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `packageNumberValidator`；主要入口包括 `ApprovalValidationService`、`validateBillBase`、`validateBillIdentity`、`validateBusinessDateBeforeDue`、`validateAmountAndSubrange`、`parseSubrange`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class ApprovalValidationService {
    private final PackageNumberValidator packageNumberValidator;
    private final BusinessDateProvider businessDateProvider;

    /**
     * 构造 `ApprovalValidationService` 并保存运行期协作者。注入内容包括：协议字段校验组件
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param packageNumberValidator 协议字段校验组件。
     * @param businessDateProvider 票交所业务日期提供者。
     */
    public ApprovalValidationService(
        PackageNumberValidator packageNumberValidator,
        BusinessDateProvider businessDateProvider
    ) {
        this.packageNumberValidator = packageNumberValidator;
        this.businessDateProvider = businessDateProvider;
    }

    /**
     * 校验报文申请日期等于当前票交所业务日期。
     *
     * @param request 已解析的报文。
     */
    public void validateCurrentBusinessDate(ParsedXmlMessage request) {
        if (request.getBusinessDate() == null) {
            throw new BusinessValidationException("BUSINESS_DATE_MISSING", "缺少业务申请日期");
        }
        if (!businessDateProvider.currentDate().equals(request.getBusinessDate())) {
            throw new BusinessValidationException(
                "BUSINESS_DATE_NOT_CURRENT",
                "业务申请日期必须为当前票交所业务日期 "
                    + businessDateProvider.currentDate()
            );
        }
    }

    /**
     * 校验`BillBase`涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。
     *
     * <p>实现要点：先校验输入、业务主体、票据状态或权限，失败时停止处理。
     *
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param bill 票据对象，类型为 `BillRecord`，作为“validateBillBase”处理的输入。
     */
    public void validateBillBase(ParsedXmlMessage request, BillRecord bill) {
        validateBillIdentity(request, bill);
        validateBusinessDateBeforeDue(request, bill);
    }

    /**
     * 校验`BillIdentity`涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。
     *
     * <p>实现要点：先校验输入、业务主体、票据状态或权限，失败时停止处理。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param bill 票据对象，类型为 `BillRecord`，作为“validateBillIdentity”处理的输入。
     */
    public void validateBillIdentity(ParsedXmlMessage request, BillRecord bill) {
        if (bill == null) {
            throw new BusinessValidationException("BILL_NOT_FOUND", "票据包不存在");
        }
        packageNumberValidator.validate(request.getPackageNo(), bill.getBillType());
        if (!"ME02".equals(bill.getMediaCode())) {
            throw new BusinessValidationException("MEDIA_NOT_CPES", "仅支持 CPES 电票");
        }
    }

    /**
     * 校验`BusinessDateBeforeDue`涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param bill 票据对象，类型为 `BillRecord`，作为“validateBusinessDateBeforeDue”处理的输入。
     */
    public void validateBusinessDateBeforeDue(ParsedXmlMessage request, BillRecord bill) {
        if (request.getBusinessDate() == null) {
            throw new BusinessValidationException("BUSINESS_DATE_MISSING", "缺少业务申请日期");
        }
        if (!request.getBusinessDate().isBefore(bill.getDueDate())) {
            throw new BusinessValidationException(
                "BUSINESS_DATE_INVALID",
                "业务申请日期必须早于票面到期日"
            );
        }
    }

    /**
     * 校验`AmountAndSubrange`涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。
     *
     * <p>实现要点：检查关键分支；约束不满足时直接抛出带错误码的异常；按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param bill 票据对象，类型为 `BillRecord`，作为“validateAmountAndSubrange”处理的输入。
     */
    public void validateAmountAndSubrange(ParsedXmlMessage request, BillRecord bill) {
        BigDecimal amount = request.getPackageAmount();
        if (amount == null || amount.signum() <= 0 || amount.compareTo(bill.getFaceAmount()) > 0) {
            throw new BusinessValidationException(
                "AMOUNT_INVALID",
                "业务金额必须大于零且不得超过当前票据包金额"
            );
        }
        BigDecimal standard = request.getStandardAmount() == null
            ? bill.getStandardAmount()
            : request.getStandardAmount();
        if (request.getStandardAmount() != null
            && bill.getStandardAmount() != null
            && request.getStandardAmount().compareTo(bill.getStandardAmount()) != 0) {
            throw new BusinessValidationException(
                "STANDARD_AMOUNT_MISMATCH",
                "业务标准金额必须与票据主档标准金额一致"
            );
        }
        if (standard != null && standard.signum() > 0 && amount.remainder(standard).signum() != 0) {
            throw new BusinessValidationException(
                "AMOUNT_NOT_STANDARD_MULTIPLE",
                "业务金额必须为标准金额整数倍"
            );
        }
        String subrange = request.getSubrange();
        if (subrange == null || subrange.isEmpty()) {
            throw new BusinessValidationException("SUBRANGE_MISSING", "CPES 电票必须填写子票区间");
        }
        if ("0".equals(subrange)) {
            if (bill.getRangeStartNo() != null || bill.getRangeEndNo() != null) {
                throw new BusinessValidationException(
                    "SUBRANGE_INVALID",
                    "可分包票据不得使用整包标识 0"
                );
            }
            if (amount.compareTo(bill.getFaceAmount()) != 0) {
                throw new BusinessValidationException(
                    "AMOUNT_MISMATCH",
                    "不可分包票据业务金额必须等于票据包金额"
                );
            }
            return;
        }
        if (bill.getRangeStartNo() == null || bill.getRangeEndNo() == null) {
            throw new BusinessValidationException(
                "SUBRANGE_INVALID",
                "不可分包票据必须使用整包标识 0"
            );
        }
        long[] parts = parseSubrange(subrange);
        if (bill.getRangeStartNo() != null && parts[0] < bill.getRangeStartNo()) {
            throw new BusinessValidationException(
                "SUBRANGE_OUT_OF_RANGE",
                "子票区间起始值小于当前持有区间"
            );
        }
        if (bill.getRangeEndNo() != null && parts[1] > bill.getRangeEndNo()) {
            throw new BusinessValidationException(
                "SUBRANGE_OUT_OF_RANGE",
                "子票区间结束值超过当前持有区间"
            );
        }
        if (standard != null
            && standard.signum() > 0
            && amount.remainder(standard).signum() == 0) {
            long expectedCount = amount.divide(standard).longValue();
            if (parts[1] - parts[0] + 1 != expectedCount) {
                throw new BusinessValidationException(
                    "SUBRANGE_AMOUNT_MISMATCH",
                    "子票张数与业务金额不匹配"
                );
            }
        }
    }

    /**
     * 校验订单信息扩展字段的三项同填规则。
     *
     * <p>订单编号、编号类型、订单交易金额必须同时填写；业务来源只能在订单信息
     * 已填写时出现。
     *
     * @param request 业务申请。
     */
    public void validateOrderInformation(ParsedXmlMessage request) {
        String orderId = trim(request.getExtensions().get("OrdrId"));
        String orderType = trim(request.getExtensions().get("OrdrType"));
        String orderAmount = trim(request.getExtensions().get("OrdrAmt"));
        String orderSource = trim(request.getExtensions().get("OrdrSource"));
        boolean anyOrder = orderId != null || orderType != null || orderAmount != null;
        boolean allOrder = orderId != null && orderType != null && orderAmount != null;
        if (anyOrder && !allOrder) {
            throw new BusinessValidationException(
                "ORDER_INFORMATION_INCOMPLETE",
                "订单编号、编号类型、订单交易金额必须同时填写"
            );
        }
        if (orderSource != null && !allOrder) {
            throw new BusinessValidationException(
                "ORDER_SOURCE_WITHOUT_ORDER",
                "未填写订单信息时不能填写业务来源"
            );
        }
    }

    /**
     * 去掉首尾空白，空字符串归一化为 null。
     *
     * @param value 输入值。
     * @return 规范化后的字符串。
     */
    private String trim(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /**
     * 校验业务子票区间起点等于当前持有区间起点。
     *
     * <p>规范要求部分保证、贴现、质押的起始序号必须与持票人当前持有的子票区间起点一致。
     *
     * @param request 业务申请。
     * @param bill 当前票据。
     */
    public void validateSubrangeStartsAtHolding(
        ParsedXmlMessage request,
        BillRecord bill
    ) {
        String subrange = request.getSubrange();
        if (subrange == null
            || subrange.isEmpty()
            || "0".equals(subrange)
            || bill.getRangeStartNo() == null) {
            return;
        }
        long[] parts = parseSubrange(subrange);
        if (parts[0] != bill.getRangeStartNo()) {
            throw new BusinessValidationException(
                "SUBRANGE_START_INVALID",
                "子票区间起始序号必须等于当前持有区间起点 "
                    + bill.getRangeStartNo()
            );
        }
    }

    /**
     * 从输入内容中解析`Subrange`，并完成类型转换与缺失值处理。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param subrange 12 位起止序号组成的包含端点子票区间。
     *
     * @return 返回 `long[]` 类型的处理结果。
     */
    public long[] parseSubrange(String subrange) {
        String[] values = subrange == null ? new String[0] : subrange.split(",");
        if (values.length != 2) {
            throw new BusinessValidationException(
                "SUBRANGE_INVALID",
                "子票区间格式应为 12 位起始序号,12 位结束序号"
            );
        }
        try {
            long start = Long.parseLong(values[0]);
            long end = Long.parseLong(values[1]);
            if (start <= 0 || end < start) {
                throw new BusinessValidationException("SUBRANGE_INVALID", "子票区间范围无效");
            }
            return new long[]{start, end};
        } catch (NumberFormatException exception) {
            throw new BusinessValidationException("SUBRANGE_INVALID", "子票区间必须为数字");
        }
    }
}
