package com.finance.billsim.domain;

import lombok.Data;

/**
 * CIM.025 票据历史行为条目。
 *
 * <p><b>职责契约：</b>数据载体边界：本类只保存一条已发生历史行为的展示字段，行为是否
 * 应下发、以何种 EndorTp 编码由服务层决定；不得在 DTO 内推导业务状态。
 * <p><b>结构说明：</b>核心字段包括申请人、应答人、历史行为种类、行为日期、应答标识、
 * 结算结果和票据行为流水号。
 * <p><b>关键不变量：</b>申请人和 EndorTp 必须有值；应答人可为空，但不得用其他角色顶替。
 */
@Data
public class Cim025History {
    private HistoryPartyInfo applicant;
    private HistoryPartyInfo respondent;
    private String endorType;
    private java.time.LocalDate date;
    private String signUpMark;
    private String signUpCode;
    private String settlementResult;
    private String billBehaviorSeq;
}
