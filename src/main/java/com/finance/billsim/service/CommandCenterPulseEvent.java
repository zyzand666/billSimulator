package com.finance.billsim.service;

import java.math.BigDecimal;

/**
 * 指挥大屏实时报文脉冲事件。
 *
 * <p><b>职责契约：</b>只承载单条报文在拓扑图粒子动画与实时雷达流中展示所需的轻量元数据，
 * 不包含完整 XML 或原始传输字节，避免占用 SSE 带宽与环形缓存内存。
 */
public class CommandCenterPulseEvent {
    private final long sequence;
    private final String timestamp;
    private final String direction;
    private final String messageCode;
    private final String messageId;
    private final Long messageInstanceId;
    private final String sourceChannel;
    private final String targetChannel;
    private final String packageNo;
    private final String subrange;
    private final String outcome;
    private final String errorCode;
    private final BigDecimal amount;
    private final String summary;

    /**
     * 构造一条不可变的指挥大屏脉冲事件。
     *
     * @param sequence 单调递增事件序号。
     * @param timestamp 事件发生时间（ISO-8601 字符串）。
     * @param direction 报文方向（U 上行 / D 下行）。
     * @param messageCode CPES 报文编号。
     * @param messageId 33 位报文标识号。
     * @param messageInstanceId 报文实例主键，协议失败时为空。
     * @param sourceChannel 发送方 6 位渠道代码。
     * @param targetChannel 接收方 6 位渠道代码。
     * @param packageNo 关联 30 位票据包号，可为空。
     * @param subrange 关联子票区间，可为空。
     * @param outcome 展示态结果分类（SUCCESS / SETTLED / PENDING / REJECTED / PROTOCOL_FAILURE）。
     * @param errorCode 失败或拦截错误码，成功时为空。
     * @param amount 关联金额，可为空。
     * @param summary 一句话可读摘要。
     */
    public CommandCenterPulseEvent(
        long sequence,
        String timestamp,
        String direction,
        String messageCode,
        String messageId,
        Long messageInstanceId,
        String sourceChannel,
        String targetChannel,
        String packageNo,
        String subrange,
        String outcome,
        String errorCode,
        BigDecimal amount,
        String summary
    ) {
        this.sequence = sequence;
        this.timestamp = timestamp;
        this.direction = direction;
        this.messageCode = messageCode;
        this.messageId = messageId;
        this.messageInstanceId = messageInstanceId;
        this.sourceChannel = sourceChannel;
        this.targetChannel = targetChannel;
        this.packageNo = packageNo;
        this.subrange = subrange;
        this.outcome = outcome;
        this.errorCode = errorCode;
        this.amount = amount;
        this.summary = summary;
    }

    /**
     * 返回事件递增序号。
     *
     * @return 单调递增序号。
     */
    public long getSequence() {
        return sequence;
    }

    /**
     * 返回事件时间文本。
     *
     * @return ISO-8601 时间字符串。
     */
    public String getTimestamp() {
        return timestamp;
    }

    /**
     * 返回报文传输方向。
     *
     * @return U 表示上行，D 表示下行。
     */
    public String getDirection() {
        return direction;
    }

    /**
     * 返回 CPES 报文编号。
     *
     * @return 报文编号，如 NES.001.001。
     */
    public String getMessageCode() {
        return messageCode;
    }

    /**
     * 返回报文标识号。
     *
     * @return 报文标识号。
     */
    public String getMessageId() {
        return messageId;
    }

    /**
     * 返回报文实例主键。
     *
     * @return 主键编号；协议级拦截失败未落入 sim_message 时为空。
     */
    public Long getMessageInstanceId() {
        return messageInstanceId;
    }

    /**
     * 返回发送方渠道代码。
     *
     * @return 6 位渠道代码。
     */
    public String getSourceChannel() {
        return sourceChannel;
    }

    /**
     * 返回接收方渠道代码。
     *
     * @return 6 位渠道代码。
     */
    public String getTargetChannel() {
        return targetChannel;
    }

    /**
     * 返回关联票据包号。
     *
     * @return 30 位票据包号或 null。
     */
    public String getPackageNo() {
        return packageNo;
    }

    /**
     * 返回关联子票区间。
     *
     * @return 子票区间文本或 null。
     */
    public String getSubrange() {
        return subrange;
    }

    /**
     * 返回结果展示分类。
     *
     * @return SUCCESS / SETTLED / PENDING / REJECTED / PROTOCOL_FAILURE。
     */
    public String getOutcome() {
        return outcome;
    }

    /**
     * 返回错误码。
     *
     * @return 错误码或 null。
     */
    public String getErrorCode() {
        return errorCode;
    }

    /**
     * 返回关联金额。
     *
     * @return 票面或结算金额，可能为 null。
     */
    public BigDecimal getAmount() {
        return amount;
    }

    /**
     * 返回简短摘要说明。
     *
     * @return 可读摘要。
     */
    public String getSummary() {
        return summary;
    }
}
