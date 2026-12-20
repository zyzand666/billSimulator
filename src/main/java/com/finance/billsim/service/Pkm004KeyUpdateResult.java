package com.finance.billsim.service;

import java.util.Collections;
import java.util.List;

/**
 * 发起 PKM.004.001（票据业务系统密钥更新广播/点对点补发）的执行结果汇总。
 *
 * <p><b>职责契约：</b>值对象边界：向安全控制页面和调用方返回本次 PKM.004.001 下行报文标识、
 * 下发范围与投递模式、是否轮换密钥、新旧系统加密公钥、票交所签名审计结果、Outbox 下行任务
 * 及已同步更新的渠道交付记录清单，不返回任何私钥。
 * <p><b>结构说明：</b>所有字段构造后只读；列表字段做不可变兜底。
 * <p><b>关键不变量：</b>`messageCode` 恒为 `PKM.004.001`；`outboxIds` 为空时 `outboxId` 也为空。
 */
public class Pkm004KeyUpdateResult {
    private final String messageCode;
    private final String messageId;
    private final Long messageInstanceId;
    private final String deliveryScope;
    private final String deliveryMode;
    private final String status;
    private final String targetChannelCode;
    private final boolean rotatedKey;
    private final String publicKey;
    private final String previousPublicKey;
    private final String signatureResult;
    private final String exchangeCertificateFingerprint;
    private final Long outboxId;
    private final List<Long> outboxIds;
    private final String sendStatus;
    private final int updatedChannelCount;
    private final List<String> updatedChannelCodes;
    private final String resultMessage;

    /**
     * 构造 PKM.004.001 发起结果汇总对象。
     *
     * @param messageCode 报文编号（`PKM.004.001`）。
     * @param messageId 33 位票交所下行报文标识号。
     * @param messageInstanceId `sim_message` 主键。
     * @param deliveryScope 下发范围（`BROADCAST` 或 `SINGLE`）。
     * @param deliveryMode 投递模式（`BROADCAST`、`DOWNLINK` 或 `INTERNAL`）。
     * @param status 报文处理状态（`GENERATED` 或 `COMPLETED`）。
     * @param targetChannelCode 接收方渠道代码（广播为 `999999`，点对点为 6 位渠道号）。
     * @param rotatedKey 本次是否执行了系统加密密钥轮换与旧密钥归档。
     * @param publicKey 本次 `PukCpeEnc` 下发的系统加密公钥标准 DER HEX。
     * @param previousPublicKey 已归档的共存期旧系统加密公钥标准 DER HEX（未轮换过时可为空）。
     * @param signatureResult 下行报文签名审计结果（`SIGNED_SM2`）。
     * @param exchangeCertificateFingerprint 用于生成 `CdesSgntr` 的票交所证书 SHA-256 指纹。
     * @param outboxId 首个 Outbox 任务主键；无外部下行时为 null。
     * @param outboxIds 全部扇出的 Outbox 任务主键列表。
     * @param sendStatus 首个 Outbox 发送状态或 `NOT_REQUIRED`。
     * @param updatedChannelCodes 已同步刷新 `SYSTEM_DELIVERY` 记录的渠道代码列表。
     * @param resultMessage 可读执行摘要。
     */
    public Pkm004KeyUpdateResult(
        String messageCode,
        String messageId,
        Long messageInstanceId,
        String deliveryScope,
        String deliveryMode,
        String status,
        String targetChannelCode,
        boolean rotatedKey,
        String publicKey,
        String previousPublicKey,
        String signatureResult,
        String exchangeCertificateFingerprint,
        Long outboxId,
        List<Long> outboxIds,
        String sendStatus,
        List<String> updatedChannelCodes,
        String resultMessage
    ) {
        this.messageCode = messageCode;
        this.messageId = messageId;
        this.messageInstanceId = messageInstanceId;
        this.deliveryScope = deliveryScope;
        this.deliveryMode = deliveryMode;
        this.status = status;
        this.targetChannelCode = targetChannelCode;
        this.rotatedKey = rotatedKey;
        this.publicKey = publicKey;
        this.previousPublicKey = previousPublicKey;
        this.signatureResult = signatureResult;
        this.exchangeCertificateFingerprint = exchangeCertificateFingerprint;
        this.outboxId = outboxId;
        this.outboxIds = outboxIds == null
            ? Collections.<Long>emptyList()
            : Collections.unmodifiableList(outboxIds);
        this.sendStatus = sendStatus;
        this.updatedChannelCodes = updatedChannelCodes == null
            ? Collections.<String>emptyList()
            : Collections.unmodifiableList(updatedChannelCodes);
        this.updatedChannelCount = this.updatedChannelCodes.size();
        this.resultMessage = resultMessage;
    }

    /** @return 报文编号（`PKM.004.001`）。 */
    public String getMessageCode() {
        return messageCode;
    }

    /** @return 33 位票交所下行报文标识号。 */
    public String getMessageId() {
        return messageId;
    }

    /** @return `sim_message` 主键。 */
    public Long getMessageInstanceId() {
        return messageInstanceId;
    }

    /** @return 下发范围（`BROADCAST` 或 `SINGLE`）。 */
    public String getDeliveryScope() {
        return deliveryScope;
    }

    /** @return 投递模式（`BROADCAST`、`DOWNLINK` 或 `INTERNAL`）。 */
    public String getDeliveryMode() {
        return deliveryMode;
    }

    /** @return 报文处理状态（`GENERATED` 或 `COMPLETED`）。 */
    public String getStatus() {
        return status;
    }

    /** @return 接收方渠道代码（广播为 `999999`，点对点为 6 位渠道号）。 */
    public String getTargetChannelCode() {
        return targetChannelCode;
    }

    /** @return 本次是否轮换生成了新的系统加密密钥对。 */
    public boolean isRotatedKey() {
        return rotatedKey;
    }

    /** @return 本次下发的系统加密公钥标准 DER HEX。 */
    public String getPublicKey() {
        return publicKey;
    }

    /** @return 已归档的旧系统加密公钥标准 DER HEX；未轮换过时为 null。 */
    public String getPreviousPublicKey() {
        return previousPublicKey;
    }

    /** @return 下行签名审计结果。 */
    public String getSignatureResult() {
        return signatureResult;
    }

    /** @return 票交所签名证书 SHA-256 指纹。 */
    public String getExchangeCertificateFingerprint() {
        return exchangeCertificateFingerprint;
    }

    /** @return 首个 Outbox 任务主键；无外部下行时为 null。 */
    public Long getOutboxId() {
        return outboxId;
    }

    /** @return 全部外部下行 Outbox 任务主键列表。 */
    public List<Long> getOutboxIds() {
        return outboxIds;
    }

    /** @return Outbox 发送状态或 `NOT_REQUIRED`。 */
    public String getSendStatus() {
        return sendStatus;
    }

    /** @return 已同步更新系统公钥交付记录的渠道数量。 */
    public int getUpdatedChannelCount() {
        return updatedChannelCount;
    }

    /** @return 已同步更新系统公钥交付记录的渠道代码列表。 */
    public List<String> getUpdatedChannelCodes() {
        return updatedChannelCodes;
    }

    /** @return 可读处理结果说明。 */
    public String getResultMessage() {
        return resultMessage;
    }
}
