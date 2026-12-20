package com.finance.billsim.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import lombok.Data;

/**
 * 通用业务撤销候选票据（sim_business_case JOIN sim_message JOIN sim_bill）单次查询投影。
 */
@Data
public class InitiationCancelBillRow {
    private Long businessCaseId;
    private String businessType;
    private String businessStatus;
    private String originalMessageId;
    private String messageCode;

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
