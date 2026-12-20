package com.finance.billsim.domain;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 批量压测造票与下行洪峰发射批次记录。
 *
 * <p><b>职责契约：</b>数据载体边界：承载一次压测批次的配置参数、生成/发射进度与实时吞吐延迟指标，
 * 不含业务逻辑或远程调用。
 */
@Data
public class LoadTestRunRecord {
    private Long id;
    private String runName;
    private String mode;
    private String templateCode;
    private String fireMode;
    private String runStatus;
    private String targetChannelCode;
    private String targetParticipantCode;
    private String targetUrl;
    private Integer targetCount;
    private Integer targetTps;
    private Integer concurrency;
    private Integer preparedBills;
    private Integer preparedMessages;
    private Integer sentCount;
    private Integer successCount;
    private Integer failedCount;
    private BigDecimal actualTps;
    private Long avgLatencyMs;
    private Long p95LatencyMs;
    private Long p99LatencyMs;
    private Long maxLatencyMs;
    private String requestJson;
    private String metricsJson;
    private String errorMessage;
    private LocalDateTime prepareStartedAt;
    private LocalDateTime prepareFinishedAt;
    private LocalDateTime fireStartedAt;
    private LocalDateTime fireFinishedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
