package com.finance.billsim.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 贴现台账列表和详情使用的跨表只读视图。
 *
 * <p><b>职责契约：</b>数据载体边界：本类只保存数据库、Jackson 或内部调用传递的字段，通过 Lombok 提供访问器；跨字段金额、子票区间、状态和权属判断由业务服务统一完成。
 * <p><b>结构说明：</b>持久化/传输字段包括 `id`、`businessCaseId`、`applicationMessageInstanceId`、`billId`、`packageNo`、`subrange`、`discountAmount`、`businessCategory`、`businessStatus`、`discountRate`等 36 个字段；字段默认值和必输性由 SQL 表结构、报文 XSD 或构造调用方共同保证。
 * <p><b>关键不变量：</b>金额和区间字段由服务层按 0.01 元单位校验，状态和权属不得由 DTO 自动推导。
 */
@Data
public class DiscountLedgerRecord {
    private Long id;
    private Long businessCaseId;
    private Long applicationMessageInstanceId;
    private Long billId;
    private String packageNo;
    private String subrange;
    private BigDecimal discountAmount;
    private String businessCategory;
    private String businessStatus;
    private BigDecimal discountRate;
    private BigDecimal discountInterest;
    private String settlementMode;
    private String clearingType;
    private LocalDate settlementDate;
    private BigDecimal settlementAmount;
    private LocalDate redemptionOpenDate;
    private LocalDate redemptionDueDate;
    private String applicantChannelCode;
    private String applicantParticipantCode;
    private String applicantParticipantIdentifier;
    private String investorChannelCode;
    private String investorParticipantCode;
    private String investorParticipantIdentifier;
    private String clearingOrderNo;
    private String settlementStatus;
    private String settlementResultCode;
    private String settlementFailureCode;
    private LocalDateTime settlementCompletedAt;
    private String billStatus;
    private String circulationFlag;
    private String currentHolderParticipantCode;
    private String currentHolderParticipantIdentifier;
    private String messageId;
    private String originalMessageId;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
