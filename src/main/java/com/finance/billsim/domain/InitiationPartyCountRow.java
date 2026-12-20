package com.finance.billsim.domain;

import lombok.Data;

/**
 * 按参与方（渠道 + 参与者代码/识别码）聚合的可发起业务张数行，复用于解质押与追索清偿。
 */
@Data
public class InitiationPartyCountRow {
    private String channelCode;
    private String participantCode;
    private String participantIdentifier;
    private int eligibleCount;
}
