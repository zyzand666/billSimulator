package com.finance.billsim.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import lombok.Data;

/**
 * 转贴现意向询价和修改历史记录。
 *
 * <p><b>职责契约：</b>数据载体边界：本类只保存数据库、Jackson 或内部调用传递的字段，通过 Lombok 提供访问器；跨字段金额、子票区间、状态和权属判断由业务服务统一完成。
 * <p><b>结构说明：</b>持久化/传输字段包括 `id`、`businessCaseId`、`applicationMessageInstanceId`、`currentMessageInstanceId`、`responseMessageInstanceId`、`reqId`、`reqTime`、`quoteOperation`、`modificationCount`、`businessType`等 29 个字段；字段默认值和必输性由 SQL 表结构、报文 XSD 或构造调用方共同保证。
 * <p><b>关键不变量：</b>金额和区间字段由服务层按 0.01 元单位校验，状态和权属不得由 DTO 自动推导。
 */
@Data
public class TradeInquiryRecord {
    private Long id;
    private Long businessCaseId;
    private Long applicationMessageInstanceId;
    private Long currentMessageInstanceId;
    private Long responseMessageInstanceId;
    private String reqId;
    private LocalDate reqTime;
    private String quoteOperation;
    private Integer modificationCount;
    private String businessType;
    private String tradeDirection;
    private String sendRange;
    private String sendUsers;
    private String initiatorBranch;
    private String productId;
    private String initiatorUser;
    private String forwardBranch;
    private String forwardUser;
    private String billType;
    private String mediaCode;
    private BigDecimal sumAmount;
    private BigDecimal buyAmount;
    private String minTenorCode;
    private String maxTenorCode;
    private BigDecimal tradeRate;
    private BigDecimal secondTradeRate;
    private BigDecimal yieldRate;
    private String selectType;
    private String packSeq;
    private String tradeCounterpartyType;
    private String acceptType;
    private String acceptingBranchType;
    private String notes;
    private String inquiryStatus;
}
