package com.finance.billsim.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import lombok.Data;

/**
 * 交易业务与票据范围的关联记录。
 *
 * <p><b>职责契约：</b>数据载体边界：本类只保存数据库、Jackson 或内部调用传递的字段，通过 Lombok 提供访问器；跨字段金额、子票区间、状态和权属判断由业务服务统一完成。
 * <p><b>结构说明：</b>持久化/传输字段包括 `id`、`tradeObjectType`、`tradeObjectId`、`packageNo`、`subrange`、`billType`、`mediaCode`、`faceAmount`、`standardAmount`、`issueDate`等 17 个字段；字段默认值和必输性由 SQL 表结构、报文 XSD 或构造调用方共同保证。
 * <p><b>关键不变量：</b>金额和区间字段由服务层按 0.01 元单位校验，状态和权属不得由 DTO 自动推导。
 */
@Data
public class TradeBillRecord {
    private Long id;
    private String tradeObjectType;
    private Long tradeObjectId;
    private String packageNo;
    private String subrange;
    private String billType;
    private String mediaCode;
    private BigDecimal faceAmount;
    private BigDecimal standardAmount;
    private LocalDate issueDate;
    private LocalDate dueDate;
    private LocalDate maturityDate;
    private LocalDate discountDate;
    private Integer tenorDays;
    private Integer secondTenorDays;
    private BigDecimal payInterest;
    private BigDecimal secondPayInterest;
    private BigDecimal settlementAmount;
    private BigDecimal secondSettlementAmount;
    private String isDiscount;
    private String isAllopatric;
    private String isMeetPolicy;
    private String imgInfoJson;
    private String instrumentStatus;
}
