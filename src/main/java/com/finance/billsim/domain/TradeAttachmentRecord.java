package com.finance.billsim.domain;

import java.time.LocalDateTime;
import lombok.Data;

/**
 * 贸易信息附件编号。
 *
 * <p><b>职责契约：</b>按单证明细保存合同、发票和其他凭证的附件编号；
 * 附件文件内容不在仿真器内存储。
 */
@Data
public class TradeAttachmentRecord {
    private Long id;
    private Long tradeInfoId;
    private String documentType;
    private String documentNo;
    private String attachmentNo;
    private LocalDateTime createdAt;
}
