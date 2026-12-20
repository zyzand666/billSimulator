package com.finance.billsim.domain;

import lombok.Value;

/**
 * 自动责任顺序解析得到的候选被追索人。
 *
 * <p><b>职责契约：</b>数据载体边界：本类只保存数据库、Jackson 或内部调用传递的字段，通过 Lombok 提供访问器；跨字段金额、子票区间、状态和权属判断由业务服务统一完成。
 * <p><b>结构说明：</b>该数据载体当前没有持久化字段，重点是其语义类型和构造方式。
 * <p><b>关键不变量：</b>金额和区间字段由服务层按 0.01 元单位校验，状态和权属不得由 DTO 自动推导。
 */
@Value
public class RecourseCandidate {
    String partyRole;
    String channelCode;
    String participantCode;
    String identifier;
    String sourceType;
    Long sourceId;
}
