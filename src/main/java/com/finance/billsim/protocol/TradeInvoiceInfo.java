package com.finance.billsim.protocol;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import lombok.Data;

/**
 * CIM.031.001 发票信息。
 *
 * <p><b>职责契约：</b>协议解析结果载体，只保存报文原始字段；发票代码 + 号码的
 * 唯一性和重复使用次数由贸易信息登记服务处理。
 */
@Data
public class TradeInvoiceInfo {
    private String checkCode;
    private String invoiceNo;
    private String invoiceCode;
    private BigDecimal invoiceAmount;
    private BigDecimal amountWithTax;
    private BigDecimal amountWithoutTax;
    private LocalDate invoiceDate;
    private String invoiceType;
    private List<String> attachmentNos = new ArrayList<String>();
}
