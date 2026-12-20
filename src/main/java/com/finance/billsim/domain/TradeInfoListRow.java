package com.finance.billsim.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 贸易信息列表投影。
 *
 * <p><b>职责契约：</b>只承载管理端分页查询结果，不参与业务写入；三类明细数量
 * 和最近报文由查询 SQL 聚合带出，避免前端逐行再查。
 */
@Data
public class TradeInfoListRow {
    private Long id;
    private Long billId;
    private String packageNo;
    private String subrange;
    private Long rangeStartNo;
    private Long rangeEndNo;
    private String billBehavior;
    private String billBehaviorSeq;
    private LocalDate registrationDate;
    private String registrationType;
    private BigDecimal tradeAmount;
    private String tradeMode;
    private String buyerChannelCode;
    private String buyerIdentifier;
    private String buyerName;
    private String buyerDisplayName;
    private String sellerChannelCode;
    private String sellerIdentifier;
    private String sellerName;
    private String sellerDisplayName;
    private String registrantChannelCode;
    private String registrantIdentifier;
    private String registrantName;
    private String recordStatus;
    private int contractCount;
    private int invoiceCount;
    private int otherVoucherCount;
    private int attachmentCount;
    private Long lastMessageInstanceId;
    private String lastMessageCode;
    private String lastMessageId;
    private LocalDateTime updatedAt;
    private LocalDateTime createdAt;
}
