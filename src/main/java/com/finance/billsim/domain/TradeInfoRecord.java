package com.finance.billsim.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 贸易信息登记汇总记录。
 *
 * <p><b>职责契约：</b>保存 CIM.031.001 的票据行为、登记类型、贸易金额、贸易方式、
 * 买卖双方和登记方汇总字段；合同、发票、其他凭证和附件由独立明细表保存。
 * <p><b>关键不变量：</b>同一票据行为最多保留一条有效记录；明细总数必须与
 * 三类明细表一致，重复登记不得重复产生业务副作用。
 */
@Data
public class TradeInfoRecord {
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
    private String isVerified;
    private String notes;
    private String buyerChannelCode;
    private String buyerIdentifier;
    private String buyerName;
    private String buyerSocCode;
    private String buyerDistType;
    private String buyerPartyKind;
    private String buyerTicketAccount;
    private String buyerBankAccountName;
    private String buyerBankAccountNo;
    private String buyerOpenBranchId;
    private String sellerChannelCode;
    private String sellerIdentifier;
    private String sellerName;
    private String sellerSocCode;
    private String sellerDistType;
    private String sellerPartyKind;
    private String sellerTicketAccount;
    private String sellerBankAccountName;
    private String sellerBankAccountNo;
    private String sellerOpenBranchId;
    private String registrantChannelCode;
    private String registrantIdentifier;
    private String registrantName;
    private String registrantSocCode;
    private String registrantDistType;
    private String registrantPartyKind;
    private String registrantTicketAccount;
    private String registrantBankAccountName;
    private String registrantBankAccountNo;
    private String registrantOpenBranchId;
    private String recordStatus;
    private Long lastMessageInstanceId;
    private Long versionNo;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
