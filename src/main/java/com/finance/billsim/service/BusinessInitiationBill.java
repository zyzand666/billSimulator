package com.finance.billsim.service;

import java.math.BigDecimal;
import lombok.AllArgsConstructor;
import lombok.Value;

/**
 * 业务发起页面可选择的票据摘要。
 *
 * <p><b>职责契约：</b>展示边界：本类只提供票据选择所需的包号、区间、金额、状态
 * 和固定接收方信息，不替代票据主档。
 * <p><b>结构说明：</b>{@code availableAmount} 是本次可发起金额（普通业务为票面金额，
 * 解质押为质押剩余金额）；{@code availableSubrange} 是对应的可拆分区间；
 * {@code standardAmount} 是票据标准金额，金额必须为其整数倍；
 * {@code originalMessageId} 与 {@code contextLabel} 用于通用撤销（CIM.002）和追索同意清偿（NES.013）
 * 关联原申请报文与当前状态提示。
 * <p><b>关键不变量：</b>金额和区间来自票据/质押主档，页面不得自行重算。
 */
@Value
@AllArgsConstructor
public class BusinessInitiationBill {
    Long id;
    String packageNo;
    String subrange;
    BigDecimal faceAmount;
    BigDecimal availableAmount;
    String availableSubrange;
    BigDecimal standardAmount;
    String dueDate;
    String billStatus;
    String circulationFlag;
    String transferabilityMark;
    String holderName;
    String drawerName;
    String acceptorName;
    String payeeName;
    String receiverChannelCode;
    String receiverParticipantCode;
    String receiverDisplayName;
    String originalMessageId;
    String contextLabel;
    Integer frozenFlag;

    /**
     * 兼容构造器：不携带原报文关联与附加说明时默认置空。
     *
     * @param id 票据主键。
     * @param packageNo 票据包号。
     * @param subrange 子票区间。
     * @param faceAmount 票面金额。
     * @param availableAmount 可发起金额。
     * @param availableSubrange 可拆分区间。
     * @param standardAmount 标准金额。
     * @param dueDate 到期日。
     * @param billStatus 票据状态。
     * @param circulationFlag 流通状态。
     * @param transferabilityMark 转让标记。
     * @param holderName 持票人名称。
     * @param drawerName 出票人名称。
     * @param acceptorName 承兑人名称。
     * @param payeeName 收款人名称。
     * @param receiverChannelCode 固定接收方渠道。
     * @param receiverParticipantCode 固定接收方参与者代码。
     * @param receiverDisplayName 固定接收方名称。
     */
    public BusinessInitiationBill(
        Long id,
        String packageNo,
        String subrange,
        BigDecimal faceAmount,
        BigDecimal availableAmount,
        String availableSubrange,
        BigDecimal standardAmount,
        String dueDate,
        String billStatus,
        String circulationFlag,
        String transferabilityMark,
        String holderName,
        String drawerName,
        String acceptorName,
        String payeeName,
        String receiverChannelCode,
        String receiverParticipantCode,
        String receiverDisplayName
    ) {
        this(
            id,
            packageNo,
            subrange,
            faceAmount,
            availableAmount,
            availableSubrange,
            standardAmount,
            dueDate,
            billStatus,
            circulationFlag,
            transferabilityMark,
            holderName,
            drawerName,
            acceptorName,
            payeeName,
            receiverChannelCode,
            receiverParticipantCode,
            receiverDisplayName,
            null,
            null,
            0
        );
    }
}
