package com.finance.billsim.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import lombok.Data;

/**
 * 提示付款或主动付款业务、参与方和清算状态记录。
 *
 * <p><b>职责契约：</b>数据载体边界：本类只保存数据库、Jackson 或内部调用传递的字段，通过 Lombok 提供访问器；跨字段金额、子票区间、状态和权属判断由业务服务统一完成。
 * <p><b>结构说明：</b>持久化/传输字段包括 `id`、`businessCaseId`、`applicationMessageInstanceId`、`responseMessageInstanceId`、`paymentType`、`billId`、`packageNo`、`subrange`、`paymentAmount`、`standardAmount`等 34 个字段；字段默认值和必输性由 SQL 表结构、报文 XSD 或构造调用方共同保证。
 * <p><b>关键不变量：</b>金额和区间字段由服务层按 0.01 元单位校验，状态和权属不得由 DTO 自动推导。
 */
@Data
public class PaymentRecord {
    private Long id;
    private Long businessCaseId;
    private Long applicationMessageInstanceId;
    private Long responseMessageInstanceId;
    private String paymentType;
    private Long billId;
    private String packageNo;
    private String subrange;
    private BigDecimal paymentAmount;
    private BigDecimal standardAmount;
    private String settlementMode;
    private String clearingType;
    private LocalDate settlementDate;
    private String payerChannelCode;
    private String payerParticipantCode;
    private String payerSubjectIdentifier;
    private String payerSocCode;
    private String payerAccountName;
    private String payerAccountNo;
    private String payerOpenBranchId;
    private String receiverChannelCode;
    private String receiverParticipantCode;
    private String receiverSubjectIdentifier;
    private String receiverSocCode;
    private String receiverAccountName;
    private String receiverAccountNo;
    private String receiverOpenBranchId;
    private String originalBillStatus;
    private String originalCirculationFlag;
    private String paymentStatus;
    private String failureCode;
    private String failureReason;
    private Long clearingRequestId;
    private String clearingStatus;
}
