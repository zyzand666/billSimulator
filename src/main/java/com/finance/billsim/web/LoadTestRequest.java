package com.finance.billsim.web;

import java.math.BigDecimal;
import lombok.Data;

/**
 * 批量压测造票与下行洪峰发射创建请求。
 */
@Data
public class LoadTestRequest {
    /** 自定义压测批次名称，为空时自动按模板与量级生成。 */
    private String runName;
    /** 压测模式：REAL_BUSINESS_BATCH（真实业务批量造票）或 DOWNLINK_BURST（纯下行报文洪峰）。 */
    private String mode;
    /** 场景/报文模板代码。 */
    private String templateCode;
    /** 发射模式：STAGED_BURST（先蓄水后一键开闸）或 AUTO_FIRE（造完自动开闸）。 */
    private String fireMode;
    /** 造票张数或洪峰报文总数（1~5000，默认 500）。 */
    private Integer targetCount;
    /** 目标发送速率（TPS，0=不限速全速冲刺，默认 100）。 */
    private Integer targetTps;
    /** 并发发射线程数（1~32，默认 16）。 */
    private Integer concurrency;
    /** 真实业务造票阶段的并行度（1~8，默认 4）。 */
    private Integer prepareConcurrency;
    /** 目标外部渠道代码（6 位）。 */
    private String targetChannelCode;
    /** 目标外部企业票据账号（模式 A 可选，不填自动挑选该渠道下首个有效企业）。 */
    private String targetParticipantCode;
    /** 回调目标模式：CHANNEL_POLICY（按渠道配置）/ WORKSTATION（指定工作站）/ LOCAL_SINK（内置压测靶机）/ CUSTOM_URL（临时自定义地址）。 */
    private String destinationMode;
    /** 当 destinationMode=WORKSTATION 时的工作站 ID。 */
    private Long workstationId;
    /** 当 destinationMode=CUSTOM_URL 时的目标回调地址。 */
    private String customEndpointUrl;
    /** 模式 A：票据类型 AC01（银票/财票，默认）或 AC02（商票）。 */
    private String billType;
    /** 模式 A：最小票面金额（元），默认 10000.00。 */
    private BigDecimal minAmount;
    /** 模式 A：最大票面金额（元），默认 500000.00。 */
    private BigDecimal maxAmount;
    /** 模式 A：最小到期天数，默认 30。 */
    private Integer minTenorDays;
    /** 模式 A：最大到期天数，默认 180。 */
    private Integer maxTenorDays;
    /** 模式 A：贴现/提示付款清算方式 ST02（FOP，默认）或 ST01（DVP）。 */
    private String settlementMode;
    /** 模式 B：纯下行洪峰是否完整写入 sim_message 台账（默认 false 轻量高吞吐）。 */
    private Boolean persistMessages;
    /** 模式 B：CCM.008 自由格式附件负载大小（KB，0~200，默认 2）。 */
    private Integer payloadKb;
}
