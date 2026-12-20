package com.finance.billsim.domain;

import lombok.Data;

/**
 * 承兑人维度的主动付款与冻结业务可办张数单次聚合行。
 */
@Data
public class InitiationAcceptorCountRow {
    private String channelCode;
    private String participantCode;
    private String participantIdentifier;
    private int activePaymentCount;
    private int billFreezeCount;
}
