package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.ChaosEventRecord;
import com.finance.billsim.domain.ChaosRuleRecord;
import com.finance.billsim.domain.DeliveryAttemptRecord;
import com.finance.billsim.domain.MessagePayloadRecord;
import com.finance.billsim.domain.OutboxRecord;
import com.finance.billsim.persistence.mapper.DownlinkMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.OutboxMapper;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.RestTemplate;

/**
 * 事务性 Outbox 的领取、HTTP 投递、重试和结果记录。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `LOGGER`、`outboxMapper`、`downlinkMapper`、`messageMapper`、`restTemplate`、`properties`、`clock`、`workerId`；主要入口包括 `OutboxDispatcher`、`dispatch`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class OutboxDispatcher {
    private static final Logger LOGGER = LoggerFactory.getLogger(OutboxDispatcher.class);
    private static final String BROADCAST_CHANNEL_CODE = "999999";

    private final OutboxMapper outboxMapper;
    private final DownlinkMapper downlinkMapper;
    private final MessageMapper messageMapper;
    private final RestTemplate restTemplate;
    private final SimulatorProperties properties;
    private final DownlinkEndpointPolicy endpointPolicy;
    private final Clock clock;
    private final String workerId = UUID.randomUUID().toString();
    private DownlinkSmartRoutingService smartRoutingService;
    private ChaosEngineService chaosEngineService;

    @Autowired(required = false)
    public void setSmartRoutingService(DownlinkSmartRoutingService smartRoutingService) {
        this.smartRoutingService = smartRoutingService;
    }

    /** 注入可选的下行混沌工程故障注入引擎。 */
    @Autowired(required = false)
    public void setChaosEngineService(ChaosEngineService chaosEngineService) {
        this.chaosEngineService = chaosEngineService;
    }

    /**
     * 构造 `OutboxDispatcher`（测试兼容重载，不注入运行时路由策略时直接沿用任务已记录地址）。
     *
     * @param outboxMapper 待发送箱持久化接口，用于读取或写入相关表。
     * @param downlinkMapper downlink持久化接口，用于读取或写入相关表。
     * @param messageMapper 报文持久化接口，用于读取或写入相关表。
     * @param restTemplate HTTP 客户端。
     * @param properties 下行配置属性。
     * @param clock 统一业务时钟。
     */
    public OutboxDispatcher(
        OutboxMapper outboxMapper,
        DownlinkMapper downlinkMapper,
        MessageMapper messageMapper,
        RestTemplate restTemplate,
        SimulatorProperties properties,
        Clock clock
    ) {
        this(
            outboxMapper,
            downlinkMapper,
            messageMapper,
            restTemplate,
            properties,
            null,
            clock
        );
    }

    /**
     * 构造 `OutboxDispatcher` 并保存运行期协作者与运行时下行路由策略。
     *
     * @param outboxMapper 待发送箱持久化接口，用于读取或写入相关表。
     * @param downlinkMapper downlink持久化接口，用于读取或写入相关表。
     * @param messageMapper 报文持久化接口，用于读取或写入相关表。
     * @param restTemplate HTTP 客户端。
     * @param properties 下行配置属性。
     * @param endpointPolicy 运行时下行回调路由策略。
     * @param clock 统一业务时钟。
     */
    @Autowired
    public OutboxDispatcher(
        OutboxMapper outboxMapper,
        DownlinkMapper downlinkMapper,
        MessageMapper messageMapper,
        RestTemplate restTemplate,
        SimulatorProperties properties,
        DownlinkEndpointPolicy endpointPolicy,
        Clock clock
    ) {
        this.outboxMapper = outboxMapper;
        this.downlinkMapper = downlinkMapper;
        this.messageMapper = messageMapper;
        this.restTemplate = restTemplate;
        this.properties = properties;
        this.endpointPolicy = endpointPolicy;
        this.clock = clock;
    }

    /**
     * 扫描到期 Outbox 任务，以条件更新抢占发送权后执行 HTTP 投递，避免多实例或并发调度重复发送同一报文。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系；登记下行 Outbox 任务并记录目标渠道、幂等键和报文字节。
     */
    @Scheduled(fixedDelayString = "${simulator.outbox-poll-interval-ms:1000}")
    public void dispatch() {
        if (!properties.isOutboxEnabled()) {
            return;
        }
        LocalDateTime scanNow = LocalDateTime.now(clock);
        List<OutboxRecord> due = outboxMapper.findDue(scanNow, properties.getOutboxBatchSize());
        for (OutboxRecord outbox : due) {
            // 每条任务独立取实时时钟，避免批次中前面任务超时后导致后续任务的租约刚领取就过期。
            LocalDateTime claimNow = LocalDateTime.now(clock);
            // 领取条件同时校验依赖和计划取消状态，避免取消后的任务继续发送。
            if (outboxMapper.claim(outbox.getId(), workerId, claimNow.plusSeconds(30), claimNow) != 1) {
                continue;
            }
            // 租约可能在此前被其他实例重新领取，发送前再次确认当前实例仍持有发送权。
            if (outboxMapper.countOwnedClaim(outbox.getId(), workerId, claimNow) != 1) {
                continue;
            }
            deliver(outbox);
        }
    }

    /**
     * 读取待发送的不可变传输字节并投递到目标端点。成功和失败都会记录 HTTP 状态、耗时、响应摘要和下次重试信息。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突；登记下行 Outbox 任务并记录目标渠道、幂等键和报文字节。
     *
     * @param outbox 待发送箱对象，类型为 `OutboxRecord`，作为“deliver”处理的输入。
     */
    private void deliver(OutboxRecord outbox) {
        LocalDateTime startedAt = LocalDateTime.now(clock);
        long startedNanos = System.nanoTime();
        try {
            ResolvedDeliveryTarget target = resolveDeliveryTarget(outbox, startedAt);
            String effectiveUrl = target.endpointUrl;
            if (effectiveUrl == null || effectiveUrl.trim().isEmpty()) {
                handleFailure(
                    outbox,
                    startedAt,
                    startedNanos,
                    "DOWNLINK_ENDPOINT_NOT_CONFIGURED",
                    "未配置 TICKET_SYSTEM_DOWNLINK_URL 或渠道专属回调地址，不能将报文标记为已发送",
                    false,
                    null,
                    null,
                    null
                );
                return;
            }
            // 发送前重新读取不可变传输字节，避免重新序列化导致长度或摘要变化。
            MessagePayloadRecord payload = messageMapper.findPayload(outbox.getMessageInstanceId());
            if (payload == null || payload.getRawTransportBytes() == null) {
                handleFailure(
                    outbox,
                    startedAt,
                    startedNanos,
                    "MESSAGE_PAYLOAD_MISSING",
                    "缺少待发送报文原始字节",
                    false,
                    null,
                    null,
                    null
                );
                return;
            }

            // 下行混沌工程前切面：匹配 REORDER / DELAY / DROP_OR_FAIL
            List<ChaosRuleRecord> chaosRules = chaosEngineService != null
                ? chaosEngineService.matchOutboundRules(
                    target.channelCode,
                    target.workstationId,
                    outbox.getBusinessPackageNo(),
                    outbox.getMessageCode()
                )
                : Collections.<ChaosRuleRecord>emptyList();
            if (!chaosRules.isEmpty()
                && handlePreDeliveryChaos(outbox, target, chaosRules, startedAt, startedNanos)) {
                return;
            }

            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_OCTET_STREAM);
            headers.set("X-Simulator-Trace", String.valueOf(outbox.getMessageInstanceId()));
            ResponseEntity<String> response = restTemplate.postForEntity(
                effectiveUrl,
                new HttpEntity<byte[]>(payload.getRawTransportBytes(), headers),
                String.class
            );

            LocalDateTime finishedAt = LocalDateTime.now(clock);
            if (!response.getStatusCode().is2xxSuccessful()) {
                int httpStatus = response.getStatusCodeValue();
                String responseSummary = abbreviate(response.getBody());
                String message = "下行接口返回 HTTP " + httpStatus
                    + (isRetryableStatus(httpStatus)
                        ? "，按可重试失败处理"
                        : "，仅 HTTP 2xx 视为发送成功");
                handleFailure(
                    outbox,
                    startedAt,
                    startedNanos,
                    "HTTP_" + httpStatus,
                    message,
                    isRetryableStatus(httpStatus),
                    httpStatus,
                    responseSummary,
                    retryAfterSeconds(response.getHeaders())
                );
                return;
            }
            int updated = outboxMapper.markSentOwned(outbox.getId(), workerId, finishedAt);
            if (updated == 0) {
                LOGGER.warn("Outbox {} lease lost before markSent for worker {}", outbox.getId(), workerId);
            } else {
                refreshPlan(outbox, finishedAt);
            }
            insertAttempt(
                outbox,
                startedAt,
                finishedAt,
                "SUCCESS",
                response.getStatusCodeValue(),
                abbreviate(response.getBody()),
                null,
                null,
                elapsedMillis(startedNanos)
            );
            LOGGER.info("Delivered outbox {} message {}", outbox.getId(), outbox.getMessageInstanceId());

            // 下行混沌工程后切面：幂等重复轰炸（DUPLICATE）与渠道突袭（CHANNEL_STRIKE）
            if (!chaosRules.isEmpty()) {
                handlePostDeliveryChaos(outbox, target, payload, effectiveUrl, chaosRules);
            }
        } catch (RestClientResponseException exception) {
            // 4xx/5xx 是否重试由状态码决定：429/408/5xx 可重试，其余 4xx 属于明确拒绝。
            int httpStatus = exception.getRawStatusCode();
            handleFailure(
                outbox,
                startedAt,
                startedNanos,
                "HTTP_" + httpStatus,
                abbreviate(exception.getMessage()),
                isRetryableStatus(httpStatus),
                httpStatus,
                abbreviate(exception.getResponseBodyAsString()),
                retryAfterSeconds(exception.getResponseHeaders())
            );
        } catch (Exception exception) {
            handleFailure(
                outbox,
                startedAt,
                startedNanos,
                "DELIVERY_FAILED",
                abbreviate(exception.getMessage()),
                true,
                null,
                null,
                null
            );
        }
    }

    /**
     * 处理失败相关业务分支，并返回该分支的处理状态或应答说明。
     *
     * <p>实现要点：按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突；登记下行 Outbox 任务并记录目标渠道、幂等键和报文字节。
     *
     * @param outbox 待发送箱对象，类型为 `OutboxRecord`，作为“handleFailure”处理的输入。
     * @param startedAt startedat业务时间。
     * @param startedNanos startednanos数值，用于方法中的计数、序号或状态判断。
     * @param errorCode error代码字符串值，具体格式由对应协议字段约束。
     * @param failureMessage 投递失败摘要。
     * @param retryable 是否retryable的开关。
     * @param httpStatus 下游 HTTP 响应码。
     * @param responseSummary 下游响应摘要。
     * @param retryAfterSeconds 下游 Retry-After 建议的等待秒数；没有时传 null。
     */
    private ResolvedDeliveryTarget resolveDeliveryTarget(OutboxRecord outbox, LocalDateTime now) {
        String existing = outbox.getEndpointUrl() == null
            ? ""
            : outbox.getEndpointUrl().trim();
        // 与 OutboxService 保持一致：点对点报文优先按 191 字节报文头接收渠道匹配渠道分流；
        // 999999 全市场广播扇出任务按各任务自身的 targetParticipantCode 解析实时回调地址。
        String receiverChannel = outbox.getReceiverChannelCode() == null
            ? ""
            : outbox.getReceiverChannelCode().trim();
        String routingTarget = !receiverChannel.isEmpty()
            && !BROADCAST_CHANNEL_CODE.equals(receiverChannel)
            ? receiverChannel
            : outbox.getTargetParticipantCode();
        if (endpointPolicy == null) {
            return new ResolvedDeliveryTarget(existing, routingTarget, null);
        }
        if (smartRoutingService != null) {
            DownlinkSmartRoutingService.RouteContext ctx = new DownlinkSmartRoutingService.RouteContext();
            ctx.setRoutingTarget(routingTarget);
            ctx.setMessageCode(outbox.getMessageCode());
            ctx.setOriginalMessageCode(outbox.getOriginalMessageCode());
            ctx.setBusinessType(outbox.getBusinessType());
            ctx.setPackageNo(outbox.getBusinessPackageNo());
            ctx.setBusinessCaseId(outbox.getBusinessCaseId());
            ctx.setRootMessageInstanceId(outbox.getRootMessageInstanceId());
            ctx.setParentMessageInstanceId(outbox.getParentMessageInstanceId());
            ctx.setBroadcast(BROADCAST_CHANNEL_CODE.equals(receiverChannel));
            ctx.setManualOverrideUrl(outbox.getRouteOverrideUrl());
            DownlinkSmartRoutingService.ResolvedRoute resolved = smartRoutingService.resolveRoute(ctx);
            String normalizedLive = resolved.getEndpointUrl() == null
                ? ""
                : resolved.getEndpointUrl().trim();
            boolean changed = !normalizedLive.equals(existing)
                || !safeEquals(resolved.getMatchType(), outbox.getRouteMatchType())
                || !safeEquals(resolved.getMatchLabel(), outbox.getRouteMatchLabel());
            if (changed) {
                outbox.setEndpointUrl(normalizedLive);
                outbox.setRouteMatchType(resolved.getMatchType());
                outbox.setRouteMatchLabel(resolved.getMatchLabel());
                outboxMapper.updateRouteResolution(
                    outbox.getId(),
                    normalizedLive,
                    resolved.getMatchType(),
                    resolved.getMatchLabel(),
                    now
                );
            }
            return new ResolvedDeliveryTarget(normalizedLive, routingTarget, resolved.getWorkstationId());
        }
        String live = endpointPolicy.resolveEndpoint(routingTarget);
        String normalizedLive = live == null ? "" : live.trim();
        if (!normalizedLive.equals(existing)) {
            outbox.setEndpointUrl(normalizedLive);
            outboxMapper.updateEndpointUrl(outbox.getId(), normalizedLive, now);
        }
        return new ResolvedDeliveryTarget(normalizedLive, routingTarget, null);
    }

    /** 执行投递前混沌拦截（REORDER / DELAY / DROP_OR_FAIL）；返回 true 表示本次已拦截，跳过真实 HTTP POST。 */
    private boolean handlePreDeliveryChaos(
        OutboxRecord outbox,
        ResolvedDeliveryTarget target,
        List<ChaosRuleRecord> rules,
        LocalDateTime startedAt,
        long startedNanos
    ) {
        // 1. REORDER（按 holdMessageCodes 扣留指定报文，让后续关联报文抢先送达）
        for (ChaosRuleRecord rule : rules) {
            if (!ChaosEngineService.FAULT_REORDER.equals(rule.getFaultType())) {
                continue;
            }
            Map<String, Object> cfg = chaosEngineService.parseConfig(rule.getConfigJson());
            List<String> holdCodes = chaosEngineService.asStringList(
                cfg.get("holdMessageCodes"),
                Collections.singletonList("CIM.004.*")
            );
            if (!chaosEngineService.matchesAnyPattern(holdCodes, outbox.getMessageCode())) {
                continue;
            }
            if (chaosEngineService.countRuleHitsForOutbox(rule.getId(), outbox.getId()) > 0) {
                continue;
            }
            int holdMs = Math.max(200, Math.min(60000, chaosEngineService.asInt(cfg.get("holdMs"), 3000)));
            String summary = "报文乱序扣留：" + outbox.getMessageCode() + " 延后 " + holdMs + " ms 投递（允许后续关联报文抢先送达）";
            ChaosEventRecord hit = chaosEngineService.recordHit(
                rule,
                target.channelCode,
                target.workstationId,
                outbox.getBusinessPackageNo(),
                outbox.getMessageCode(),
                outbox.getMessageInstanceId(),
                outbox.getId(),
                summary
            );
            if (hit != null) {
                outboxMapper.deferOwned(
                    outbox.getId(),
                    workerId,
                    startedAt.plus(Duration.ofMillis(holdMs)),
                    "CHAOS_REORDER",
                    summary,
                    startedAt
                );
                LOGGER.warn("Chaos REORDER deferred outbox {} ({}) by {}ms via rule #{}",
                    outbox.getId(), outbox.getMessageCode(), holdMs, rule.getId());
                return true;
            }
        }

        // 2. DELAY（无损延后投递）
        for (ChaosRuleRecord rule : rules) {
            if (!ChaosEngineService.FAULT_DELAY.equals(rule.getFaultType())) {
                continue;
            }
            if (chaosEngineService.countRuleHitsForOutbox(rule.getId(), outbox.getId()) > 0) {
                continue;
            }
            Map<String, Object> cfg = chaosEngineService.parseConfig(rule.getConfigJson());
            int minDelayMs = Math.max(100, Math.min(60000, chaosEngineService.asInt(cfg.get("minDelayMs"), 1000)));
            int maxDelayMs = Math.max(minDelayMs, Math.min(60000, chaosEngineService.asInt(cfg.get("maxDelayMs"), 3000)));
            int delayMs = minDelayMs == maxDelayMs
                ? minDelayMs
                : ThreadLocalRandom.current().nextInt(minDelayMs, maxDelayMs + 1);
            String summary = "下行网络延迟注入：Outbox #" + outbox.getId() + " 延后 " + delayMs + " ms 投递";
            ChaosEventRecord hit = chaosEngineService.recordHit(
                rule,
                target.channelCode,
                target.workstationId,
                outbox.getBusinessPackageNo(),
                outbox.getMessageCode(),
                outbox.getMessageInstanceId(),
                outbox.getId(),
                summary
            );
            if (hit != null) {
                outboxMapper.deferOwned(
                    outbox.getId(),
                    workerId,
                    startedAt.plus(Duration.ofMillis(delayMs)),
                    "CHAOS_DELAY",
                    summary,
                    startedAt
                );
                LOGGER.warn("Chaos DELAY deferred outbox {} by {}ms via rule #{}",
                    outbox.getId(), delayMs, rule.getId());
                return true;
            }
        }

        // 3. DROP_OR_FAIL（前 failTimes 次模拟 HTTP 失败触发真实重试，第 failTimes + 1 次放行）
        for (ChaosRuleRecord rule : rules) {
            if (!ChaosEngineService.FAULT_DROP_OR_FAIL.equals(rule.getFaultType())) {
                continue;
            }
            Map<String, Object> cfg = chaosEngineService.parseConfig(rule.getConfigJson());
            int failTimes = Math.max(1, Math.min(5, chaosEngineService.asInt(cfg.get("failTimes"), 2)));
            int httpStatus = chaosEngineService.asInt(cfg.get("httpStatus"), 502);
            int priorHits = chaosEngineService.countRuleHitsForOutbox(rule.getId(), outbox.getId());
            if (priorHits >= failTimes) {
                continue;
            }
            String summary = "下行瞬断抖动注入：第 " + (priorHits + 1) + "/" + failTimes
                + " 次模拟 HTTP " + httpStatus + " 失败，交由 Outbox 退避重试";
            ChaosEventRecord hit = chaosEngineService.recordHit(
                rule,
                target.channelCode,
                target.workstationId,
                outbox.getBusinessPackageNo(),
                outbox.getMessageCode(),
                outbox.getMessageInstanceId(),
                outbox.getId(),
                summary
            );
            if (hit != null) {
                handleFailure(
                    outbox,
                    startedAt,
                    startedNanos,
                    "CHAOS_HTTP_" + httpStatus,
                    summary,
                    true,
                    httpStatus,
                    "CHAOS_DROP_OR_FAIL",
                    1L
                );
                LOGGER.warn("Chaos DROP_OR_FAIL failed outbox {} ({}/{}) with HTTP {} via rule #{}",
                    outbox.getId(), priorHits + 1, failTimes, httpStatus, rule.getId());
                return true;
            }
        }
        return false;
    }

    /** 执行投递成功后的混沌动作（DUPLICATE 幂等重复轰炸 / CHANNEL_STRIKE 渠道突袭）。 */
    private void handlePostDeliveryChaos(
        OutboxRecord outbox,
        ResolvedDeliveryTarget target,
        MessagePayloadRecord payload,
        String effectiveUrl,
        List<ChaosRuleRecord> rules
    ) {
        for (ChaosRuleRecord rule : rules) {
            if (ChaosEngineService.FAULT_DUPLICATE.equals(rule.getFaultType())) {
                Map<String, Object> cfg = chaosEngineService.parseConfig(rule.getConfigJson());
                int repeatCount = Math.max(2, Math.min(5, chaosEngineService.asInt(cfg.get("repeatCount"), 3)));
                int intervalMs = Math.max(0, Math.min(5000, chaosEngineService.asInt(cfg.get("intervalMs"), 200)));
                String summary = "幂等重复轰炸：同 MsgId 下行报文连续投递 " + repeatCount
                    + " 次（间隔 " + intervalMs + " ms）";
                ChaosEventRecord hit = chaosEngineService.recordHit(
                    rule,
                    target.channelCode,
                    target.workstationId,
                    outbox.getBusinessPackageNo(),
                    outbox.getMessageCode(),
                    outbox.getMessageInstanceId(),
                    outbox.getId(),
                    summary
                );
                if (hit != null) {
                    int baseAttempt = (outbox.getRetryCount() == null ? 0 : outbox.getRetryCount()) + 1;
                    for (int shot = 2; shot <= repeatCount; shot++) {
                        if (intervalMs > 0) {
                            try {
                                Thread.sleep(intervalMs);
                            } catch (InterruptedException ex) {
                                Thread.currentThread().interrupt();
                                break;
                            }
                        }
                        LocalDateTime dupStart = LocalDateTime.now(clock);
                        long dupNanos = System.nanoTime();
                        try {
                            HttpHeaders dupHeaders = new HttpHeaders();
                            dupHeaders.setContentType(MediaType.APPLICATION_OCTET_STREAM);
                            dupHeaders.set("X-Simulator-Trace", String.valueOf(outbox.getMessageInstanceId()));
                            dupHeaders.set("X-Simulator-Chaos-Duplicate", shot + "/" + repeatCount);
                            ResponseEntity<String> dupResp = restTemplate.postForEntity(
                                effectiveUrl,
                                new HttpEntity<byte[]>(payload.getRawTransportBytes(), dupHeaders),
                                String.class
                            );
                            insertAttemptWithNo(
                                outbox,
                                baseAttempt + (shot - 1),
                                dupStart,
                                LocalDateTime.now(clock),
                                dupResp.getStatusCode().is2xxSuccessful() ? "SUCCESS" : "FAILED",
                                dupResp.getStatusCodeValue(),
                                abbreviate("[CHAOS_DUPLICATE " + shot + "/" + repeatCount + "] "
                                    + (dupResp.getBody() == null ? "" : dupResp.getBody())),
                                dupResp.getStatusCode().is2xxSuccessful() ? null : "HTTP_" + dupResp.getStatusCodeValue(),
                                null,
                                elapsedMillis(dupNanos)
                            );
                        } catch (Exception ex) {
                            insertAttemptWithNo(
                                outbox,
                                baseAttempt + (shot - 1),
                                dupStart,
                                LocalDateTime.now(clock),
                                "FAILED",
                                null,
                                null,
                                "CHAOS_DUP_ERR",
                                abbreviate("[CHAOS_DUPLICATE " + shot + "/" + repeatCount + "] " + ex.getMessage()),
                                elapsedMillis(dupNanos)
                            );
                        }
                    }
                    LOGGER.warn("Chaos DUPLICATE replayed outbox {} x{} via rule #{}",
                        outbox.getId(), repeatCount, rule.getId());
                }
            } else if (ChaosEngineService.FAULT_CHANNEL_STRIKE.equals(rule.getFaultType())) {
                Map<String, Object> cfg = chaosEngineService.parseConfig(rule.getConfigJson());
                int afterHitCount = Math.max(1, Math.min(20, chaosEngineService.asInt(cfg.get("afterHitCount"), 1)));
                int nextHit = (rule.getHitCount() == null ? 0 : rule.getHitCount()) + 1;
                String strikeChannel = rule.getTargetChannelCode() != null && !rule.getTargetChannelCode().trim().isEmpty()
                    ? rule.getTargetChannelCode().trim()
                    : target.channelCode;
                String summary;
                if (nextHit >= afterHitCount) {
                    summary = chaosEngineService.executeChannelStrike(rule, strikeChannel);
                } else {
                    summary = "渠道突袭命中计数累积（" + nextHit + "/" + afterHitCount + "），尚未达到突袭触发阈值";
                }
                chaosEngineService.recordHit(
                    rule,
                    strikeChannel,
                    target.workstationId,
                    outbox.getBusinessPackageNo(),
                    outbox.getMessageCode(),
                    outbox.getMessageInstanceId(),
                    outbox.getId(),
                    summary
                );
            }
        }
    }

    private static final class ResolvedDeliveryTarget {
        private final String endpointUrl;
        private final String channelCode;
        private final Long workstationId;

        private ResolvedDeliveryTarget(String endpointUrl, String channelCode, Long workstationId) {
            this.endpointUrl = endpointUrl == null ? "" : endpointUrl;
            this.channelCode = channelCode == null ? "" : channelCode;
            this.workstationId = workstationId;
        }
    }

    private boolean safeEquals(String a, String b) {
        if (a == null) {
            return b == null;
        }
        return a.equals(b);
    }

    private void handleFailure(
        OutboxRecord outbox,
        LocalDateTime startedAt,
        long startedNanos,
        String errorCode,
        String failureMessage,
        boolean retryable,
        Integer httpStatus,
        String responseSummary,
        Long retryAfterSeconds
    ) {
        LocalDateTime finishedAt = LocalDateTime.now(clock);
        int retryCount = outbox.getRetryCount() == null ? 1 : outbox.getRetryCount() + 1;
        int maxRetryCount = outbox.getMaxRetryCount() == null
            ? properties.getOutboxMaxRetryCount()
            : outbox.getMaxRetryCount();
        String message = abbreviate(failureMessage);
        if (retryable && retryCount < maxRetryCount) {
            // 指数退避最大封顶 30 秒，并尊重下游 Retry-After，避免持续冲击不可用下游。
            long delaySeconds = Math.min(30L, 1L << Math.min(retryCount, 4));
            if (retryAfterSeconds != null && retryAfterSeconds > 0) {
                delaySeconds = Math.max(
                    delaySeconds,
                    Math.min(properties.getOutboxMaxRetryDelaySeconds(), retryAfterSeconds)
                );
            }
            int updated = outboxMapper.markRetryOwned(
                outbox.getId(),
                workerId,
                retryCount,
                finishedAt.plusSeconds(delaySeconds),
                errorCode,
                message,
                finishedAt
            );
            if (updated == 0) {
                LOGGER.warn("Outbox {} lease lost before markRetry for worker {}", outbox.getId(), workerId);
            }
            LOGGER.warn(
                "Delivery retry {} for outbox {} in {}s: {}",
                retryCount,
                outbox.getId(),
                delaySeconds,
                message
            );
        } else {
            int updated = outboxMapper.markFailedOwned(
                outbox.getId(),
                workerId,
                errorCode,
                message,
                finishedAt
            );
            if (updated == 0) {
                LOGGER.warn("Outbox {} lease lost before markFailed for worker {}", outbox.getId(), workerId);
            } else {
                refreshPlan(outbox, finishedAt);
            }
            LOGGER.error(
                "Delivery failed for outbox {} after {} attempt(s): {}",
                outbox.getId(),
                retryCount,
                message
            );
        }
        insertAttempt(
            outbox,
            startedAt,
            finishedAt,
            "FAILED",
            httpStatus,
            responseSummary,
            errorCode,
            message,
            elapsedMillis(startedNanos)
        );
    }

    /**
     * 判断 HTTP 状态码是否属于可重试失败。
     *
     * <p>实现要点：408 请求超时、425 过早、429 限流和全部 5xx 可重试；其余 4xx 是明确拒绝，
     * 3xx 不满足下行契约，均直接进入终态失败等待人工处理。
     *
     * @param status HTTP 状态码。
     *
     * @return 可重试时返回 true。
     */
    private boolean isRetryableStatus(int status) {
        return status == 408 || status == 425 || status == 429 || status >= 500;
    }

    /**
     * 从下游响应头解析 Retry-After 秒数。
     *
     * <p>实现要点：只处理数字秒格式；HTTP-date 格式或非法值返回 null，回退到指数退避。
     *
     * @param headers 下游响应头。
     *
     * @return 解析出的等待秒数；无法解析时返回 null。
     */
    private Long retryAfterSeconds(HttpHeaders headers) {
        if (headers == null) {
            return null;
        }
        String value = headers.getFirst("Retry-After");
        if (value == null || value.trim().isEmpty()) {
            return null;
        }
        try {
            long seconds = Long.parseLong(value.trim());
            return seconds >= 0 ? seconds : null;
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    /**
     * 新增`Attempt`记录，并补齐主键、时间或状态等持久化字段。
     *
     * <p>实现要点：把新建记录写入数据库并保留业务关联；登记下行 Outbox 任务并记录目标渠道、幂等键和报文字节。
     *
     * @param outbox 待发送箱对象，类型为 `OutboxRecord`，作为“insertAttempt”处理的输入。
     * @param startedAt startedat业务时间。
     * @param finishedAt finishedat业务时间。
     * @param status 需要写入或查询的业务状态。
     * @param httpStatus http状态码。
     * @param response 对手方返回的业务应答对象。
     * @param errorCode error代码字符串值，具体格式由对应协议字段约束。
     * @param errorMessage error报文字符串值，具体格式由对应协议字段约束。
     * @param durationMs durationms数值，用于方法中的计数、序号或状态判断。
     */
    private void insertAttempt(
        OutboxRecord outbox,
        LocalDateTime startedAt,
        LocalDateTime finishedAt,
        String status,
        Integer httpStatus,
        String response,
        String errorCode,
        String errorMessage,
        long durationMs
    ) {
        insertAttemptWithNo(
            outbox,
            (outbox.getRetryCount() == null ? 0 : outbox.getRetryCount()) + 1,
            startedAt,
            finishedAt,
            status,
            httpStatus,
            response,
            errorCode,
            errorMessage,
            durationMs
        );
    }

    private void insertAttemptWithNo(
        OutboxRecord outbox,
        int attemptNo,
        LocalDateTime startedAt,
        LocalDateTime finishedAt,
        String status,
        Integer httpStatus,
        String response,
        String errorCode,
        String errorMessage,
        long durationMs
    ) {
        DeliveryAttemptRecord attempt = new DeliveryAttemptRecord();
        attempt.setOutboxId(outbox.getId());
        attempt.setAttemptNo(attemptNo);
        attempt.setStartedAt(startedAt);
        attempt.setFinishedAt(finishedAt);
        attempt.setResultStatus(status);
        attempt.setHttpStatus(httpStatus);
        attempt.setResponseSummary(response);
        attempt.setErrorCode(errorCode);
        attempt.setErrorMessage(errorMessage);
        attempt.setDurationMs(durationMs);
        String snapshotUrl = outbox.getEndpointUrl() == null ? "" : outbox.getEndpointUrl().trim();
        attempt.setEndpointUrl(snapshotUrl.isEmpty() ? null : snapshotUrl);
        attempt.setRouteMatchType(outbox.getRouteMatchType());
        attempt.setRouteMatchLabel(outbox.getRouteMatchLabel());
        outboxMapper.insertDeliveryAttempt(attempt);
    }

    /**
     * 把单调纳秒计时差转换为毫秒，用于记录下行投递耗时。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param startedNanos startednanos数值，用于方法中的计数、序号或状态判断。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    private long elapsedMillis(long startedNanos) {
        return (System.nanoTime() - startedNanos) / 1_000_000L;
    }

    /**
     * 按业务不变量处理`refreshPlan`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：登记下行 Outbox 任务并记录目标渠道、幂等键和报文字节。
     *
     * @param outbox 待发送箱对象，类型为 `OutboxRecord`，作为“refreshPlan”处理的输入。
     * @param now now业务时间。
     */
    private void refreshPlan(OutboxRecord outbox, LocalDateTime now) {
        if (outbox.getPlanId() != null) {
            // 计划终态由全部任务状态汇总得出，已取消计划在 SQL 中保持不变。
            downlinkMapper.refreshPlanStatus(outbox.getPlanId(), now);
        }
    }

    /**
     * 处理`abbreviate`，保证值符合定长字段的补齐、截断或长度限制。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param value 待规范化、拼接或编码的输入值。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String abbreviate(String value) {
        if (value == null) {
            return null;
        }
        return value.length() <= 900 ? value : value.substring(0, 900);
    }
}
