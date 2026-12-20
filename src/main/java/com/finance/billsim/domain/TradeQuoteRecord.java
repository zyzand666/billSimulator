package com.finance.billsim.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 转贴现对话报价及成交状态记录。
 *
 * <p><b>职责契约：</b>数据载体边界：本类只保存数据库、Jackson 或内部调用传递的字段，通过 Lombok 提供访问器；跨字段金额、子票区间、状态和权属判断由业务服务统一完成。
 * <p><b>结构说明：</b>持久化/传输字段包括 `id`、`businessCaseId`、`applicationMessageInstanceId`、`quoteId`、`quoteMessageId`、`businessType`、`tradeDirection`、`sellerBranch`、`sellerUser`、`buyerBranch`等 45 个字段；字段默认值和必输性由 SQL 表结构、报文 XSD 或构造调用方共同保证。
 * <p><b>关键不变量：</b>金额和区间字段由服务层按 0.01 元单位校验，状态和权属不得由 DTO 自动推导。
 */
@Data
public class TradeQuoteRecord {
    private Long id;
    private Long businessCaseId;
    private Long applicationMessageInstanceId;
    private String quoteId;
    private String quoteMessageId;
    private String businessType;
    private String tradeDirection;
    private String sellerBranch;
    private String sellerUser;
    private String buyerBranch;
    private String buyerUser;
    private String packageNo;
    private String subrange;
    private String billType;
    private String mediaCode;
    private Integer draftNumber;
    private BigDecimal sumAmount;
    private BigDecimal standardAmount;
    private Integer tenorDays;
    private String partialDeal;
    private String quoteTime;
    private String settlementSpeed;
    private String clearType;
    private String latestSettlementTime;
    private String settlementMode;
    private BigDecimal settlementAmount;
    private LocalDate settlementDate;
    private BigDecimal tradeRate;
    private BigDecimal payInterest;
    private BigDecimal yieldRate;
    private LocalDate dueDate;
    private LocalDate maturityDate;
    private String originalBillStatus;
    private String originalCirculationFlag;
    private String originalHolderParticipantCode;
    private String originalHolderParticipantIdentifier;
    private String originalHolderChannelCode;
    private String quoteStatus;
    private Long responseMessageInstanceId;
    private String dealId;
    private LocalDateTime dealTime;
    private BigDecimal originalSumAmount;
    private BigDecimal filledAmount;
    private BigDecimal remainingAmount;
    private String clearingStatus;
    private BigDecimal buyAmount;
    private BigDecimal secondSettlementAmount;
    private LocalDate secondSettlementDate;
    private BigDecimal secondTradeRate;
    private BigDecimal secondPayInterest;
    private String selectType;
    private String packSeq;
    private String lastSenderBranch;
    private String forwardMessageId;
    private String sellerProductId;
    private String buyerProductId;
}
