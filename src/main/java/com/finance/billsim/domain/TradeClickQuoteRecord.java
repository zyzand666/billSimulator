package com.finance.billsim.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import lombok.Data;

/**
 * 点击成交报价、成交和剩余金额记录。
 *
 * <p><b>职责契约：</b>数据载体边界：本类只保存数据库、Jackson 或内部调用传递的字段，通过 Lombok 提供访问器；跨字段金额、子票区间、状态和权属判断由业务服务统一完成。
 * <p><b>结构说明：</b>持久化/传输字段包括 `id`、`businessCaseId`、`applicationMessageInstanceId`、`currentMessageInstanceId`、`responseMessageInstanceId`、`quoteId`、`quoteRelId`、`forwardNumber`、`businessType`、`tradeDirection`等 52 个字段；字段默认值和必输性由 SQL 表结构、报文 XSD 或构造调用方共同保证。
 * <p><b>关键不变量：</b>金额和区间字段由服务层按 0.01 元单位校验，状态和权属不得由 DTO 自动推导。
 */
@Data
public class TradeClickQuoteRecord {
    private Long id;
    private Long businessCaseId;
    private Long applicationMessageInstanceId;
    private Long currentMessageInstanceId;
    private Long responseMessageInstanceId;
    private String quoteId;
    private String quoteRelId;
    private Integer forwardNumber;
    private String businessType;
    private String tradeDirection;
    private String anonymousFlag;
    private String tradeScope;
    private String initiatorBranch;
    private String initiatorUser;
    private String productId;
    private String responderBranch;
    private String responderUser;
    private String billType;
    private String mediaCode;
    private BigDecimal tradeRate;
    private String partialDeal;
    private String quoteTime;
    private String latestSettlementTime;
    private String settlementSpeed;
    private LocalDate settlementDate;
    private String settlementMode;
    private String clearType;
    private String paymentConfirmation;
    private Integer tenorDaysBegin;
    private Integer tenorDaysEnd;
    private LocalDate dueDateBegin;
    private LocalDate dueDateEnd;
    private BigDecimal sumAmount;
    private BigDecimal filledAmount;
    private BigDecimal remainingAmount;
    private BigDecimal minimumBillAmount;
    private Integer draftNumber;
    private BigDecimal payInterest;
    private BigDecimal settlementAmount;
    private Integer tenorAverageDays;
    private BigDecimal yieldRate;
    private String tradeCounterpartyType;
    private String clearMode;
    private String acceptType;
    private String acceptCode;
    private String acceptingBranchType;
    private String acceptingBranchCode;
    private String creditEnhancerType;
    private String creditEnhancerCode;
    private String quoteStatus;
    private String clearingStatus;
    private String dealId;
}
