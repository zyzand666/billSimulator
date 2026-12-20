package com.finance.billsim.domain;

import java.time.LocalDateTime;
import lombok.Data;

/**
 * 压测批次下的单条下行投递明细与抽样留痕记录。
 *
 * <p><b>职责契约：</b>数据载体边界：关联单条压测下行报文、Outbox 任务、目标回调地址及投递结果，
 * 供实时面板抽样查看、失败重发与清理操作使用。
 */
@Data
public class LoadTestItemRecord {
    private Long id;
    private Long runId;
    private Integer seqNo;
    private String itemKind;
    private String messageCode;
    private String messageId;
    private String packageNo;
    private Long billId;
    private Long messageInstanceId;
    private Long outboxId;
    private String targetChannelCode;
    private String endpointUrl;
    private String itemStatus;
    private Integer httpStatus;
    private Long latencyMs;
    private String errorCode;
    private String errorMessage;
    private String responseSummary;
    private LocalDateTime sentAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
