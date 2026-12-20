package com.finance.billsim.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import lombok.Data;

/**
 * 追索同意清偿区间、DVP 结算和应答结果记录。
 *
 * <p><b>职责契约：</b>数据载体边界：本类只保存数据库、Jackson 或内部调用传递的字段，通过 Lombok 提供访问器；跨字段金额、子票区间、状态和权属判断由业务服务统一完成。
 * <p><b>结构说明：</b>持久化/传输字段包括 `id`、`businessCaseId`、`applicationMessageInstanceId`、`recourseId`、`billId`、`packageNo`、`subrange`、`settlementAmount`、`standardAmount`、`settlementMode`等 26 个字段；字段默认值和必输性由 SQL 表结构、报文 XSD 或构造调用方共同保证。
 * <p><b>关键不变量：</b>金额和区间字段由服务层按 0.01 元单位校验，状态和权属不得由 DTO 自动推导。
 */
@Data
public class RecourseSettlementRecord {
    private Long id;
    private Long businessCaseId;
    private Long applicationMessageInstanceId;
    private Long recourseId;
    private Long billId;
    private String packageNo;
    private String subrange;
    private BigDecimal settlementAmount;
    private BigDecimal standardAmount;
    private String settlementMode;
    private String clearingType;
    private LocalDate businessDate;
    private LocalDate settlementDate;
    private String applicantChannelCode;
    private String applicantParticipantCode;
    private String applicantIdentifier;
    private String accountName;
    private String accountNo;
    private String accountBranchId;
    private String settlementStatus;
    private Long responseMessageInstanceId;
    private Long clearingMessageInstanceId;
    private String failureCode;
    private String failureReason;
    private String simulatedClearingOutcome;
    private Long versionNo;
}
