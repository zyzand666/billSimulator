package com.finance.billsim.domain;

import lombok.Data;

/**
 * 通用业务撤销在途案例聚合行。
 */
@Data
public class InitiationCancelCountRow {
    private String channelCode;
    private String senderParticipantCode;
    private String holderIdentifier;
    private String drawerIdentifier;
    private int eligibleCount;
}
