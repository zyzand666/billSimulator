package com.finance.billsim.domain;

import java.time.LocalDateTime;
import lombok.Value;

/**
 * 报文对账文件中的一条标准化记录。
 *
 * <p><b>职责契约：</b>数据载体边界：本类只保存数据库、Jackson 或内部调用传递的字段，通过 Lombok 提供访问器；跨字段金额、子票区间、状态和权属判断由业务服务统一完成。
 * <p><b>结构说明：</b>该数据载体当前没有持久化字段，重点是其语义类型和构造方式。
 * <p><b>关键不变量：</b>金额和区间字段由服务层按 0.01 元单位校验，状态和权属不得由 DTO 自动推导。
 */
@Value
public class MessageReconciliationEntry {
    String channelCode;
    String reconciliationDate;
    int direction;
    String messageType;
    String messageId;
    LocalDateTime messageTime;

    /**
     * 按业务不变量处理`key`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String key() {
        return direction + "|" + messageId;
    }
}
