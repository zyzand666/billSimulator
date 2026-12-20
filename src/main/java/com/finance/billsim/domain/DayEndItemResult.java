package com.finance.billsim.domain;

import lombok.Value;

/**
 * 单个日终明细在独立事务中返回的处理结论。
 *
 * <p><b>职责契约：</b>数据载体边界：本类只保存数据库、Jackson 或内部调用传递的字段，通过 Lombok 提供访问器；跨字段金额、子票区间、状态和权属判断由业务服务统一完成。
 * <p><b>结构说明：</b>该数据载体当前没有持久化字段，重点是其语义类型和构造方式。
 * <p><b>关键不变量：</b>金额和区间字段由服务层按 0.01 元单位校验，状态和权属不得由 DTO 自动推导。
 */
@Value
public class DayEndItemResult {
    String status;
    String resultCode;
    String resultMessage;
    Long messageInstanceId;

    /**
     * 按业务不变量处理`succeeded`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param resultCode 结果代码字符串值，具体格式由对应协议字段约束。
     * @param resultMessage 结果报文字符串值，具体格式由对应协议字段约束。
     * @param messageInstanceId 报文instance业务标识。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    public static DayEndItemResult succeeded(
        String resultCode,
        String resultMessage,
        Long messageInstanceId
    ) {
        return new DayEndItemResult("SUCCEEDED", resultCode, resultMessage, messageInstanceId);
    }

    /**
     * 按业务不变量处理`skipped`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param resultCode 结果代码字符串值，具体格式由对应协议字段约束。
     * @param resultMessage 结果报文字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    public static DayEndItemResult skipped(String resultCode, String resultMessage) {
        return new DayEndItemResult("SKIPPED", resultCode, resultMessage, null);
    }

    /**
     * 处理`ed`的拒绝、撤销、回滚或状态恢复分支。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param resultCode 结果代码字符串值，具体格式由对应协议字段约束。
     * @param resultMessage 结果报文字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    public static DayEndItemResult failed(
        String resultCode,
        String resultMessage
    ) {
        return new DayEndItemResult("FAILED", resultCode, resultMessage, null);
    }
}
