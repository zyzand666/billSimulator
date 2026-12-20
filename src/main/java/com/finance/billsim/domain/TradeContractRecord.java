package com.finance.billsim.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 贸易信息合同/订单明细。
 *
 * <p><b>职责契约：</b>保存 CIM.031.001 的 ContInf 字段；不承担报文解析、
 * 唯一性和附件完整性校验，相关规则由 TradeInfoService 统一执行。
 */
@Data
public class TradeContractRecord {
    private Long id;
    private Long tradeInfoId;
    private String contType;
    private String contTradeMode;
    private String contNo;
    private LocalDate contDate;
    private BigDecimal contAmount;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
