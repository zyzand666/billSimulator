package com.finance.billsim.protocol;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import lombok.Data;

/**
 * CIM.031.001 合同/订单信息。
 *
 * <p><b>职责契约：</b>协议解析结果载体，只保存报文原始字段；金额、编号和附件
 * 规则由贸易信息登记服务统一校验。
 */
@Data
public class TradeContractInfo {
    private String contType;
    private String contTradeMode;
    private String contNo;
    private LocalDate contDate;
    private BigDecimal contAmount;
    private List<String> attachmentNos = new ArrayList<String>();
}
