package com.finance.billsim.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 贸易信息发票明细。
 *
 * <p><b>职责契约：</b>保存 CIM.031.001 的 InvInf 字段；发票代码和号码的组合
 * 用于跨登记记录统计重复使用次数。
 */
@Data
public class TradeInvoiceRecord {
    private Long id;
    private Long tradeInfoId;
    private String checkCode;
    private String invoiceNo;
    private String invoiceCode;
    private BigDecimal invoiceAmount;
    private BigDecimal amountWithTax;
    private BigDecimal amountWithoutTax;
    private LocalDate invoiceDate;
    private String invoiceType;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
