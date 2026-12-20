package com.finance.billsim.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import lombok.Data;

/**
 * 追索同意清偿候选票据（sim_recourse JOIN sim_bill JOIN sim_message）单次查询投影。
 */
@Data
public class InitiationRecourseBillRow {
    private Long recourseId;
    private String recourserChannelCode;
    private String recourserIdentifier;
    private String originalMessageId;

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
