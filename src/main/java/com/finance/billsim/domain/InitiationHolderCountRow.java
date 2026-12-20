package com.finance.billsim.domain;

import lombok.Data;

/**
 * 持票人维度的业务发起可办张数单次聚合行。
 */
@Data
public class InitiationHolderCountRow {
    private String channelCode;
    private String participantCode;
    private String participantIdentifier;
    private int acceptanceCount;
    private int collectionCount;
    private int circulationTransferCount;
    private int transferabilityRevokeCount;
    private int withdrawByIdCount;
    private int withdrawByCodeCount;
    private int promptRecourseCount;
}
