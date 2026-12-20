package com.finance.billsim.domain;

import java.math.BigDecimal;
import lombok.Data;

/**
 * 按报文、业务、对手方和金额匹配的仿真场景规则。
 *
 * <p><b>职责契约：</b>数据载体边界：本类只保存数据库、Jackson 或内部调用传递的字段，通过 Lombok 提供访问器；跨字段金额、子票区间、状态和权属判断由业务服务统一完成。
 * <p><b>结构说明：</b>持久化/传输字段包括 `id`、`ruleName`、`priority`、`messageCode`、`businessType`、`counterpartyChannelCode`、`amountMin`、`amountMax`、`action`、`delaySeconds`等 13 个字段；字段默认值和必输性由 SQL 表结构、报文 XSD 或构造调用方共同保证。
 * <p><b>关键不变量：</b>金额和区间字段由服务层按 0.01 元单位校验，状态和权属不得由 DTO 自动推导。
 */
@Data
public class ScenarioRuleRecord {
    private Long id;
    private String ruleName;
    private Integer priority;
    private String messageCode;
    private String businessType;
    private String counterpartyChannelCode;
    private BigDecimal amountMin;
    private BigDecimal amountMax;
    private String action;
    private Integer delaySeconds;
    private Integer maxHits;
    private Integer hitCount;
    private Integer enabled;
}
