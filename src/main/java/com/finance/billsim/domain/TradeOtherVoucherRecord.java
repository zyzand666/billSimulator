package com.finance.billsim.domain;

import java.time.LocalDateTime;
import lombok.Data;

/**
 * 贸易信息其他凭证明细。
 *
 * <p><b>职责契约：</b>保存 CIM.031.001 的 OthVouInf 编号和用途；至少一个附件
 * 编号由 TradeInfoService 校验。
 */
@Data
public class TradeOtherVoucherRecord {
    private Long id;
    private Long tradeInfoId;
    private String voucherNo;
    private String purpose;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
