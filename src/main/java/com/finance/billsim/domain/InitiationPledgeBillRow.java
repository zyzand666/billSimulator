package com.finance.billsim.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import lombok.Data;

/**
 * 解质押候选票据（sim_pledge JOIN sim_bill）单次查询投影。
 */
@Data
public class InitiationPledgeBillRow {
    private Long pledgeId;
    private BigDecimal pledgeAmount;
    private BigDecimal releasedAmount;
    private String pledgeSubrange;
    private BigDecimal pledgeStandardAmount;
    private String pledgorChannelCode;
    private String pledgorParticipantIdentifier;

    private Long billId;
    private String packageNo;
    private Long rangeStartNo;
    private Long rangeEndNo;
    private BigDecimal faceAmount;
    private BigDecimal standardAmount;
    private LocalDate dueDate;
    private String billStatus;
    private String circulationFlag;
    private String transferabilityMark;
    private Integer frozenFlag;
}
