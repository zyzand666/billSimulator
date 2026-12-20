package com.finance.billsim.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import lombok.Data;

/**
 * 质押式回购匿名点击报价及匹配记录。
 *
 * <p><b>职责契约：</b>数据载体边界：本类只保存数据库、Jackson 或内部调用传递的字段，通过 Lombok 提供访问器；跨字段金额、子票区间、状态和权属判断由业务服务统一完成。
 * <p><b>结构说明：</b>持久化/传输字段包括 `id`、`businessCaseId`、`applicationMessageInstanceId`、`currentMessageInstanceId`、`responseMessageInstanceId`、`quoteId`、`businessType`、`tradeDirection`、`initiatorBranch`、`initiatorUser`等 32 个字段；字段默认值和必输性由 SQL 表结构、报文 XSD 或构造调用方共同保证。
 * <p><b>关键不变量：</b>金额和区间字段由服务层按 0.01 元单位校验，状态和权属不得由 DTO 自动推导。
 */
@Data
public class TradeAnonymousQuoteRecord {
    private Long id;
    private Long businessCaseId;
    private Long applicationMessageInstanceId;
    private Long currentMessageInstanceId;
    private Long responseMessageInstanceId;
    private String quoteId;
    private String businessType;
    private String tradeDirection;
    private String initiatorBranch;
    private String initiatorUser;
    private String productId;
    private String matchedBranch;
    private String matchedUser;
    private String billType;
    private String mediaCode;
    private BigDecimal tradeRate;
    private BigDecimal buyAmount;
    private Integer tenorDays;
    private String tenorCode;
    private LocalDate firstSettlementDate;
    private LocalDate secondSettlementDate;
    private String settlementSpeed;
    private String settlementMode;
    private String clearType;
    private String acceptType;
    private String acceptingBranchType;
    private String quoteStatus;
    private String dealStatus;
    private String dealId;
    private BigDecimal submittedAmount;
    private Integer submittedNumber;
    private String closeTime;
}
