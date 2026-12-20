package com.finance.billsim.service;

import com.finance.billsim.domain.ApprovalTaskRecord;
import com.finance.billsim.domain.ScenarioRuleRecord;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 仿真策略计算得到的即时处理决定。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 无持久字段；主要入口包括 内部辅助方法。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Getter
@AllArgsConstructor
public class ApprovalDecision {
    boolean immediate;
    boolean accepted;
    ApprovalTaskRecord task;
    ScenarioRuleRecord scenarioRule;
    String reason;
}
