package com.finance.billsim.protocol;

import java.util.ArrayList;
import java.util.List;
import lombok.Data;

/**
 * CIM.031.001 其他凭证信息。
 *
 * <p><b>职责契约：</b>协议解析结果载体，只保存编号、用途和附件编号；其他凭证
 * 必须带附件由贸易信息登记服务校验。
 */
@Data
public class TradeOtherVoucherInfo {
    private String voucherNo;
    private String purpose;
    private List<String> attachmentNos = new ArrayList<String>();
}
