package com.finance.billsim.service;

import lombok.Value;

/**
 * 业务发起页面可选业务定义。
 *
 * <p><b>职责契约：</b>展示边界：本类描述一个 NES 发起业务及其表单要求，
 * 不保存票据或账户状态，也不决定受理结果。
 * <p><b>结构说明：</b>{@code receiverMode} 为 {@code FIXED}、{@code SELECT}、
 * {@code ISSUE} 或 {@code EXCHANGE}；{@code ISSUE} 由出票表单分别选择承兑人和收款人，
 * {@code EXCHANGE} 表示接收方固定为票交所仿真端（撤票申请）。
 * <p><b>关键不变量：</b>业务代码和报文编号必须与处理器注册表一致。
 */
@Value
public class BusinessInitiationDefinition {
    String code;
    String messageCode;
    String name;
    String description;
    boolean requiresBill;
    String receiverMode;
    boolean requiresPayee;
    boolean requiresAmount;
    boolean requiresDiscountRate;
    Integer eligibleBillCount;

    /**
     * 返回附加可发起票据数量的业务定义副本。
     *
     * @param count 当前可发起票据总张数，无需选票时可为空。
     *
     * @return 返回新的业务定义对象。
     */
    public BusinessInitiationDefinition withEligibleBillCount(Integer count) {
        return new BusinessInitiationDefinition(
            code,
            messageCode,
            name,
            description,
            requiresBill,
            receiverMode,
            requiresPayee,
            requiresAmount,
            requiresDiscountRate,
            count
        );
    }
}
