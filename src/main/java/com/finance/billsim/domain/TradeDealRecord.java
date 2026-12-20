package com.finance.billsim.domain;

import java.math.BigDecimal;
import lombok.Data;

/**
 * 票据交易成交单及清算结果记录。
 *
 * <p><b>职责契约：</b>数据载体边界：本类只保存数据库、Jackson 或内部调用传递的字段，通过 Lombok 提供访问器；跨字段金额、子票区间、状态和权属判断由业务服务统一完成。
 * <p><b>结构说明：</b>持久化/传输字段包括 `id`、`businessCaseId`、`tradeObjectType`、`tradeObjectId`、`dealId`、`tradeType`、`businessType`、`sellerBranch`、`buyerBranch`、`sellerUser`等 18 个字段；字段默认值和必输性由 SQL 表结构、报文 XSD 或构造调用方共同保证。
 * <p><b>关键不变量：</b>金额和区间字段由服务层按 0.01 元单位校验，状态和权属不得由 DTO 自动推导。
 */
@Data
public class TradeDealRecord {
    private Long id;
    private Long businessCaseId;
    private String tradeObjectType;
    private Long tradeObjectId;
    private String dealId;
    private String tradeType;
    private String businessType;
    private String sellerBranch;
    private String buyerBranch;
    private String sellerUser;
    private String buyerUser;
    private BigDecimal dealAmount;
    private BigDecimal settlementAmount;
    private BigDecimal secondSettlementAmount;
    private java.time.LocalDate firstSettlementDate;
    private java.time.LocalDate secondSettlementDate;
    private BigDecimal tradeRate;
    private BigDecimal secondTradeRate;
    private String settlementMode;
    private String clearType;
    private BigDecimal secondPayInterest;
    private String clearingStatus;
    private String dealStatus;
    private String failureReason;
    private Long responseMessageInstanceId;
}
