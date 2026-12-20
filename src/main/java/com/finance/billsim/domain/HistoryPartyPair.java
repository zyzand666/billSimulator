package com.finance.billsim.domain;

import lombok.Value;

/**
 * 一条票据历史行为对应的申请人和应答人。
 *
 * <p><b>职责契约：</b>数据载体边界：本类只组合两个参与方，不判断事件类型或业务状态。
 * <p><b>结构说明：</b>申请人对应文件字段 10–17，应答人对应字段 18–25。
 * <p><b>关键不变量：</b>无法解析参与方时对应字段必须为空，不得回退到其他业务角色。
 */
@Value
public class HistoryPartyPair {
    HistoryPartyInfo applicant;
    HistoryPartyInfo respondent;
}
