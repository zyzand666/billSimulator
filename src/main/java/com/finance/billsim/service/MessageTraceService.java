package com.finance.billsim.service;

import com.finance.billsim.catalog.MessageCatalogService;
import com.finance.billsim.catalog.MessageDefinition;
import com.finance.billsim.domain.BusinessCaseRecord;
import com.finance.billsim.domain.ChaosEventRecord;
import com.finance.billsim.domain.DeliveryAttemptRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.OutboxRecord;
import com.finance.billsim.domain.ProtocolFailureRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.GraphTraceMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * 实景报文链路泳道追踪器聚合服务。
 *
 * <p><b>职责契约：</b>纯只读查询与拓扑编排服务。基于已落库的 {@code sim_message}、
 * {@code sim_message_payload}、{@code sim_outbox}、{@code sim_delivery_attempt} 与
 * {@code sim_protocol_failure}，按业务案、会话关联号、父子/原报文引用关系还原完整上下行
 * 交互泳道与投递卡点，不修改任何持久化状态。
 */
@Service
public class MessageTraceService {

    private static final String EXCHANGE_CHANNEL = "000000";
    private static final String BROADCAST_CHANNEL = "999999";
    private static final int MAX_TRACE_MESSAGES = 80;
    private static final DateTimeFormatter TS_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");

    private static final Map<String, String> BUSINESS_TYPE_LABELS = new HashMap<String, String>();

    static {
        BUSINESS_TYPE_LABELS.put("ISSUE", "出票登记");
        BUSINESS_TYPE_LABELS.put("ACCEPTANCE", "提示承兑");
        BUSINESS_TYPE_LABELS.put("COLLECTION", "提示收票");
        BUSINESS_TYPE_LABELS.put("ENDORSEMENT", "背书转让");
        BUSINESS_TYPE_LABELS.put("DISCOUNT", "票据贴现");
        BUSINESS_TYPE_LABELS.put("DISCOUNT_REDEMPTION", "回购贴现赎回");
        BUSINESS_TYPE_LABELS.put("PLEDGE", "票据质押");
        BUSINESS_TYPE_LABELS.put("PLEDGE_RELEASE", "质押解除");
        BUSINESS_TYPE_LABELS.put("GUARANTEE", "票据保证");
        BUSINESS_TYPE_LABELS.put("PROMPT_PAYMENT", "提示付款");
        BUSINESS_TYPE_LABELS.put("ACTIVE_PAYMENT", "主动付款");
        BUSINESS_TYPE_LABELS.put("RECOURSE", "票据追索");
        BUSINESS_TYPE_LABELS.put("RECOURSE_SETTLEMENT", "追索清偿");
        BUSINESS_TYPE_LABELS.put("TRADE_QUOTE", "转贴现/回购对话报价");
        BUSINESS_TYPE_LABELS.put("TRADE_INQUIRY", "意向询价");
        BUSINESS_TYPE_LABELS.put("TRADE_CLICK", "转贴现点击成交");
        BUSINESS_TYPE_LABELS.put("TRADE_ANONYMOUS", "质押式回购匿名点击");
        BUSINESS_TYPE_LABELS.put("TRADE_REPO_PLEDGE", "质押式回购（BT02）");
        BUSINESS_TYPE_LABELS.put("TRADE_REPO_BUYOUT", "买断式回购（BT03）");
        BUSINESS_TYPE_LABELS.put("REDISCOUNT_PLEDGE", "质押式再贴现（RBT02）");
        BUSINESS_TYPE_LABELS.put("REDISCOUNT_BUYOUT", "买断式再贴现（RBT01）");
    }

    private final GraphTraceMapper graphTraceMapper;
    private final MessageMapper messageMapper;
    private final BusinessMapper businessMapper;
    private final MessageCatalogService messageCatalogService;
    private ChaosEngineService chaosEngineService;

    /** 注入可选的混沌工程引擎，用于把 {@code sim_chaos_event} 关联到泳道步骤红标。 */
    @Autowired(required = false)
    public void setChaosEngineService(ChaosEngineService chaosEngineService) {
        this.chaosEngineService = chaosEngineService;
    }

    /**
     * 构造实景报文链路追踪服务。
     */
    public MessageTraceService(
        GraphTraceMapper graphTraceMapper,
        MessageMapper messageMapper,
        BusinessMapper businessMapper,
        MessageCatalogService messageCatalogService
    ) {
        this.graphTraceMapper = graphTraceMapper;
        this.messageMapper = messageMapper;
        this.businessMapper = businessMapper;
        this.messageCatalogService = messageCatalogService;
    }

    /**
     * 从任意一条报文实例主键反查完整实景报文泳道链路。
     *
     * @param messageInstanceId 报文实例主键。
     * @return 包含 summary、lanes、steps 的完整泳道结构；若报文不存在返回 {@code null}。
     */
    public Map<String, Object> traceByMessageId(Long messageInstanceId) {
        if (messageInstanceId == null) {
            return null;
        }
        List<MessageRecord> seedList = graphTraceMapper.findEnrichedMessagesByIds(
            Collections.singletonList(messageInstanceId)
        );
        if (seedList == null || seedList.isEmpty()) {
            return null;
        }
        MessageRecord seed = seedList.get(0);
        return assembleTrace(seed, seed.getBusinessCaseId(), null, messageInstanceId);
    }

    /**
     * 从业务案例主键直接组装完整实景报文泳道链路。
     *
     * @param businessCaseId 业务案例主键。
     * @return 包含 summary、lanes、steps 的完整泳道结构；若无任何记录返回 {@code null}。
     */
    public Map<String, Object> traceByBusinessCaseId(Long businessCaseId) {
        if (businessCaseId == null) {
            return null;
        }
        List<MessageRecord> caseMessages = graphTraceMapper.findEnrichedMessagesByBusinessCaseId(businessCaseId);
        BusinessCaseRecord businessCase = businessMapper.findBusinessCaseById(businessCaseId);
        if ((caseMessages == null || caseMessages.isEmpty()) && businessCase == null) {
            return null;
        }
        MessageRecord seed = (caseMessages != null && !caseMessages.isEmpty()) ? caseMessages.get(0) : null;
        return assembleTrace(seed, businessCaseId, null, seed != null ? seed.getId() : null);
    }

    /**
     * 从协议失败记录主键组装异常追踪泳道（兼容尚未落入 {@code sim_message} 的阻断失败报文）。
     *
     * @param failureId 协议失败记录主键。
     * @return 泳道追踪结构；不存在时返回 {@code null}。
     */
    public Map<String, Object> traceByProtocolFailureId(Long failureId) {
        if (failureId == null) {
            return null;
        }
        ProtocolFailureRecord failure = graphTraceMapper.findProtocolFailureById(failureId);
        if (failure == null) {
            return null;
        }
        MessageRecord seed = null;
        if (notBlank(failure.getMessageId())) {
            MessageRecord found = messageMapper.findByMessageId(failure.getMessageId());
            if (found != null) {
                List<MessageRecord> enriched = graphTraceMapper.findEnrichedMessagesByIds(
                    Collections.singletonList(found.getId())
                );
                if (enriched != null && !enriched.isEmpty()) {
                    seed = enriched.get(0);
                }
            }
        }
        if (seed == null && notBlank(failure.getOriginalMessageId())) {
            MessageRecord found = messageMapper.findByMessageId(failure.getOriginalMessageId());
            if (found != null) {
                List<MessageRecord> enriched = graphTraceMapper.findEnrichedMessagesByIds(
                    Collections.singletonList(found.getId())
                );
                if (enriched != null && !enriched.isEmpty()) {
                    seed = enriched.get(0);
                }
            }
        }
        return assembleTrace(seed, seed != null ? seed.getBusinessCaseId() : null, failure, seed != null ? seed.getId() : null);
    }

    private Map<String, Object> assembleTrace(
        MessageRecord seed,
        Long businessCaseId,
        ProtocolFailureRecord anchorFailure,
        Long focusMessageId
    ) {
        Map<Long, MessageRecord> byId = new LinkedHashMap<Long, MessageRecord>();
        if (seed != null && seed.getId() != null) {
            byId.put(seed.getId(), seed);
        }

        // 1. 按 businessCaseId / correlationId / rootMessageId 收集同会话报文
        if (businessCaseId != null) {
            mergeMessages(byId, graphTraceMapper.findEnrichedMessagesByBusinessCaseId(businessCaseId));
        }
        String correlationId = seed != null ? seed.getCorrelationId()
            : (anchorFailure != null ? anchorFailure.getCorrelationId() : null);
        if (notBlank(correlationId)) {
            mergeMessages(byId, graphTraceMapper.findEnrichedMessagesByCorrelationId(correlationId));
        }
        if (seed != null && seed.getRootMessageId() != null) {
            mergeMessages(byId, graphTraceMapper.findEnrichedMessagesByRootMessageId(seed.getRootMessageId()));
        } else if (seed != null && seed.getId() != null) {
            mergeMessages(byId, graphTraceMapper.findEnrichedMessagesByRootMessageId(seed.getId()));
        }

        // 2. 两跳扩展：按 originalMessageId 与 parentMessageId 补全跨案例往返对话（如 CES 报价/应答/成交）
        for (int hop = 0; hop < 2 && byId.size() < MAX_TRACE_MESSAGES; hop++) {
            Set<String> knownMsgIds = new LinkedHashSet<String>();
            Set<String> missingOriginalIds = new LinkedHashSet<String>();
            Set<Long> missingParentIds = new LinkedHashSet<Long>();

            for (MessageRecord msg : byId.values()) {
                if (notBlank(msg.getMessageId())) {
                    knownMsgIds.add(msg.getMessageId());
                }
            }
            for (MessageRecord msg : byId.values()) {
                if (notBlank(msg.getOriginalMessageId()) && !knownMsgIds.contains(msg.getOriginalMessageId())) {
                    missingOriginalIds.add(msg.getOriginalMessageId());
                }
                if (msg.getParentMessageId() != null && !byId.containsKey(msg.getParentMessageId())) {
                    missingParentIds.add(msg.getParentMessageId());
                }
            }

            int before = byId.size();
            if (!missingParentIds.isEmpty()) {
                mergeMessages(byId, graphTraceMapper.findEnrichedMessagesByIds(new ArrayList<Long>(missingParentIds)));
            }
            if (!missingOriginalIds.isEmpty()) {
                mergeMessages(byId, graphTraceMapper.findEnrichedMessagesByMessageIds(new ArrayList<String>(missingOriginalIds)));
            }
            if (!knownMsgIds.isEmpty()) {
                mergeMessages(byId, graphTraceMapper.findEnrichedMessagesByOriginalMessageIds(new ArrayList<String>(knownMsgIds)));
            }
            if (byId.size() == before) {
                break;
            }
        }

        // 3. 排序并截断到上限
        List<MessageRecord> messages = new ArrayList<MessageRecord>(byId.values());
        Collections.sort(messages, new Comparator<MessageRecord>() {
            @Override
            public int compare(MessageRecord a, MessageRecord b) {
                LocalDateTime ta = effectiveTime(a);
                LocalDateTime tb = effectiveTime(b);
                if (ta != null && tb != null) {
                    int cmp = ta.compareTo(tb);
                    if (cmp != 0) {
                        return cmp;
                    }
                }
                return Long.compare(a.getId() == null ? 0L : a.getId(), b.getId() == null ? 0L : b.getId());
            }
        });
        if (messages.size() > MAX_TRACE_MESSAGES) {
            messages = messages.subList(0, MAX_TRACE_MESSAGES);
        }

        // 4. 批量读取载荷审计元数据、Outbox 投递任务、HTTP 投递尝试及协议失败留痕
        List<Long> msgIds = new ArrayList<Long>();
        List<String> cpesMsgIds = new ArrayList<String>();
        for (MessageRecord m : messages) {
            if (m.getId() != null) {
                msgIds.add(m.getId());
            }
            if (notBlank(m.getMessageId())) {
                cpesMsgIds.add(m.getMessageId());
            }
        }

        Map<Long, Map<String, Object>> payloadMetaByMsgId = new HashMap<Long, Map<String, Object>>();
        Map<Long, List<OutboxRecord>> outboxesByMsgId = new HashMap<Long, List<OutboxRecord>>();
        Map<Long, List<DeliveryAttemptRecord>> attemptsByOutboxId = new HashMap<Long, List<DeliveryAttemptRecord>>();
        Map<Long, Long> outboxToMsgId = new HashMap<Long, Long>();
        Map<Long, List<Map<String, Object>>> chaosByMsgId = new HashMap<Long, List<Map<String, Object>>>();
        int totalChaosHits = 0;

        if (!msgIds.isEmpty()) {
            List<Map<String, Object>> metas = graphTraceMapper.findPayloadMetaByMessageIds(msgIds);
            if (metas != null) {
                for (Map<String, Object> row : metas) {
                    Long mid = toLong(rowValue(row, "message_instance_id"));
                    if (mid != null) {
                        payloadMetaByMsgId.put(mid, row);
                    }
                }
            }
            List<OutboxRecord> outboxes = graphTraceMapper.findOutboxesByMessageIds(msgIds);
            List<Long> outboxIds = new ArrayList<Long>();
            if (outboxes != null) {
                for (OutboxRecord o : outboxes) {
                    outboxesByMsgId.computeIfAbsent(o.getMessageInstanceId(), k -> new ArrayList<OutboxRecord>()).add(o);
                    if (o.getId() != null) {
                        outboxIds.add(o.getId());
                        outboxToMsgId.put(o.getId(), o.getMessageInstanceId());
                    }
                }
            }
            if (!outboxIds.isEmpty()) {
                List<DeliveryAttemptRecord> attempts = graphTraceMapper.findDeliveryAttemptsByOutboxIds(outboxIds);
                if (attempts != null) {
                    for (DeliveryAttemptRecord a : attempts) {
                        attemptsByOutboxId.computeIfAbsent(a.getOutboxId(), k -> new ArrayList<DeliveryAttemptRecord>()).add(a);
                    }
                }
            }
            if (chaosEngineService != null) {
                Map<Long, ChaosEventRecord> uniqueChaos = new LinkedHashMap<Long, ChaosEventRecord>();
                for (ChaosEventRecord ce : chaosEngineService.findEventsByMessageIds(msgIds)) {
                    if (ce != null && ce.getId() != null) {
                        uniqueChaos.put(ce.getId(), ce);
                    }
                }
                if (!outboxIds.isEmpty()) {
                    for (ChaosEventRecord ce : chaosEngineService.findEventsByOutboxIds(outboxIds)) {
                        if (ce != null && ce.getId() != null) {
                            uniqueChaos.put(ce.getId(), ce);
                        }
                    }
                }
                for (ChaosEventRecord ce : uniqueChaos.values()) {
                    Long mid = ce.getMessageInstanceId();
                    if (mid == null && ce.getOutboxTaskId() != null) {
                        mid = outboxToMsgId.get(ce.getOutboxTaskId());
                    }
                    if (mid != null) {
                        chaosByMsgId.computeIfAbsent(mid, k -> new ArrayList<Map<String, Object>>())
                            .add(chaosEngineService.toTraceBadge(ce));
                        totalChaosHits++;
                    }
                }
            }
        }

        Map<Long, ProtocolFailureRecord> failureMap = new LinkedHashMap<Long, ProtocolFailureRecord>();
        if (anchorFailure != null && anchorFailure.getId() != null) {
            failureMap.put(anchorFailure.getId(), anchorFailure);
        }
        if (notBlank(correlationId) || !cpesMsgIds.isEmpty()) {
            List<ProtocolFailureRecord> relatedFailures = graphTraceMapper.findProtocolFailuresByRefs(correlationId, cpesMsgIds);
            if (relatedFailures != null) {
                for (ProtocolFailureRecord f : relatedFailures) {
                    if (f != null && f.getId() != null) {
                        failureMap.put(f.getId(), f);
                    }
                }
            }
        }

        // 5. 加载渠道展示索引，构建泳道参与方
        Map<String, Map<String, Object>> channelIndex = loadChannelIndex();
        LinkedHashMap<String, Map<String, Object>> laneMap = new LinkedHashMap<String, Map<String, Object>>();
        String initiatorChannel = resolveInitiatorChannel(messages, anchorFailure);

        // 固定把发起方放左侧、票交所 CPES 放中枢，其余对手方/广播渠道排在右侧
        if (notBlank(initiatorChannel) && !EXCHANGE_CHANNEL.equals(initiatorChannel)) {
            ensureLane(laneMap, initiatorChannel, "INITIATOR", channelIndex, null);
        }
        ensureLane(laneMap, EXCHANGE_CHANNEL, "EXCHANGE", channelIndex, "票交所仿真器 (CPES)");

        // 6. 组装所有泳道步骤（正常报文 + 未入站协议失败）
        List<Map<String, Object>> steps = new ArrayList<Map<String, Object>>();
        int failedCount = 0;
        int warningCount = 0;
        long totalDurationMs = 0L;
        LocalDateTime firstTs = null;
        LocalDateTime lastTs = null;

        Set<String> coveredFailureMsgIds = new HashSet<String>();
        for (MessageRecord m : messages) {
            if (notBlank(m.getMessageId())) {
                coveredFailureMsgIds.add(m.getMessageId());
            }
            String fromCh = resolveChannel(m, true);
            String toCh = resolveChannel(m, false);
            ensureLane(laneMap, fromCh, laneRole(fromCh, initiatorChannel), channelIndex, m.getSenderDisplayName());
            ensureLane(laneMap, toCh, laneRole(toCh, initiatorChannel), channelIndex, m.getReceiverDisplayName());

            Map<String, Object> meta = payloadMetaByMsgId.get(m.getId());
            List<OutboxRecord> msgOutboxes = outboxesByMsgId.getOrDefault(m.getId(), Collections.emptyList());
            OutboxRecord primaryOutbox = pickPrimaryOutbox(msgOutboxes);
            List<DeliveryAttemptRecord> attempts = primaryOutbox != null
                ? attemptsByOutboxId.getOrDefault(primaryOutbox.getId(), Collections.emptyList())
                : Collections.emptyList();
            List<Map<String, Object>> outboxSummaries = new ArrayList<Map<String, Object>>(msgOutboxes.size());
            for (OutboxRecord ob : msgOutboxes) {
                outboxSummaries.add(buildOutboxSummary(
                    ob,
                    attemptsByOutboxId.getOrDefault(ob.getId(), Collections.emptyList())
                ));
            }

            long durationMs = computeDurationMs(m, attempts);
            String stepStatus = deriveStepStatus(m, primaryOutbox);
            if ("ERROR".equals(stepStatus)) {
                failedCount++;
            } else if ("WARN".equals(stepStatus)) {
                warningCount++;
            }

            LocalDateTime ts = effectiveTime(m);
            if (ts != null) {
                if (firstTs == null || ts.isBefore(firstTs)) {
                    firstTs = ts;
                }
                if (lastTs == null || ts.isAfter(lastTs)) {
                    lastTs = ts;
                }
            }

            Map<String, Object> step = new LinkedHashMap<String, Object>();
            step.put("stepKey", "MSG-" + m.getId());
            step.put("stepKind", "MESSAGE");
            step.put("messageInstanceId", m.getId());
            step.put("messageCode", m.getMessageCode());
            step.put("messageName", resolveMessageName(m.getMessageCode()));
            step.put("direction", m.getDirection());
            step.put("category", isNotificationCode(m.getMessageCode()) ? "NOTIFY" : "CORE");
            step.put("fromChannel", fromCh);
            step.put("toChannel", toCh);
            step.put("fromDisplayName", firstNonBlank(m.getSenderDisplayName(), laneLabel(laneMap, fromCh)));
            step.put("toDisplayName", firstNonBlank(m.getReceiverDisplayName(), laneLabel(laneMap, toCh)));
            step.put("messageId", m.getMessageId());
            step.put("originalMessageId", m.getOriginalMessageId());
            step.put("originalMessageCode", m.getOriginalMessageCode());
            step.put("businessCaseId", m.getBusinessCaseId());
            step.put("packageNo", m.getBusinessPackageNo());
            step.put("subrange", m.getBusinessSubrange());
            step.put("processingStatus", m.getProcessingStatus());
            step.put("processingResultCode", m.getProcessingResultCode());
            step.put("externalResultCode", m.getExternalResultCode());
            step.put("stepStatus", stepStatus);
            step.put("durationMs", durationMs);
            step.put("timestamp", formatTs(ts));
            step.put("sortTime", ts);
            step.put("bodyLength", meta != null ? toLong(rowValue(meta, "body_length")) : null);
            step.put("signatureResult", meta != null ? toText(rowValue(meta, "signature_result")) : null);
            step.put("outbox", primaryOutbox != null ? buildOutboxSummary(primaryOutbox, attempts) : null);
            step.put("outboxes", outboxSummaries);
            step.put("chaosEvents", chaosByMsgId.getOrDefault(m.getId(), Collections.<Map<String, Object>>emptyList()));
            step.put("failure", null);
            step.put("isFocus", focusMessageId != null && focusMessageId.equals(m.getId()));
            steps.add(step);
        }

        // 补充未进入 sim_message 的协议失败步骤（如 191B 头、XSD、SM2 验签阻断）
        for (ProtocolFailureRecord f : failureMap.values()) {
            if (notBlank(f.getMessageId()) && coveredFailureMsgIds.contains(f.getMessageId())
                && (anchorFailure == null || !f.getId().equals(anchorFailure.getId()))) {
                continue;
            }
            String fromCh = extractHeaderChannel(f.getRawHeader(), 13, 19);
            String toCh = extractHeaderChannel(f.getRawHeader(), 19, 25);
            if (!notBlank(fromCh)) {
                fromCh = notBlank(initiatorChannel) ? initiatorChannel : "EXT000";
            }
            if (!notBlank(toCh)) {
                toCh = EXCHANGE_CHANNEL;
            }
            ensureLane(laneMap, fromCh, laneRole(fromCh, initiatorChannel), channelIndex, null);
            ensureLane(laneMap, toCh, laneRole(toCh, initiatorChannel), channelIndex, null);
            failedCount++;

            LocalDateTime ts = f.getCreatedAt();
            if (ts != null) {
                if (firstTs == null || ts.isBefore(firstTs)) {
                    firstTs = ts;
                }
                if (lastTs == null || ts.isAfter(lastTs)) {
                    lastTs = ts;
                }
            }

            Map<String, Object> failureInfo = new LinkedHashMap<String, Object>();
            failureInfo.put("failureId", f.getId());
            failureInfo.put("failureStage", f.getFailureStage());
            failureInfo.put("errorCode", f.getErrorCode());
            failureInfo.put("errorMessage", f.getErrorMessage());
            failureInfo.put("resolutionStatus", f.getResolutionStatus());
            failureInfo.put("reprocessCount", f.getReprocessCount());

            Map<String, Object> step = new LinkedHashMap<String, Object>();
            step.put("stepKey", "FAIL-" + f.getId());
            step.put("stepKind", "PROTOCOL_FAILURE");
            step.put("messageInstanceId", null);
            step.put("failureId", f.getId());
            step.put("messageCode", firstNonBlank(f.getMessageCode(), "PROTOCOL_ERR"));
            step.put("messageName", firstNonBlank(resolveMessageName(f.getMessageCode()), "协议校验阻断"));
            step.put("direction", firstNonBlank(f.getDirection(), "U"));
            step.put("category", "CORE");
            step.put("fromChannel", fromCh);
            step.put("toChannel", toCh);
            step.put("fromDisplayName", laneLabel(laneMap, fromCh));
            step.put("toDisplayName", laneLabel(laneMap, toCh));
            step.put("messageId", f.getMessageId());
            step.put("originalMessageId", f.getOriginalMessageId());
            step.put("packageNo", f.getBusinessPackageNo());
            step.put("subrange", f.getBusinessSubrange());
            step.put("processingStatus", "FAILED");
            step.put("processingResultCode", f.getErrorCode());
            step.put("stepStatus", "ERROR");
            step.put("durationMs", 0L);
            step.put("timestamp", formatTs(ts));
            step.put("sortTime", ts);
            step.put("bodyLength", f.getBodyLength());
            step.put("signatureResult", "FAILURE:" + f.getFailureStage());
            step.put("outbox", null);
            step.put("chaosEvents", Collections.<Map<String, Object>>emptyList());
            step.put("failure", failureInfo);
            step.put("rawHeader", f.getRawHeader());
            step.put("rawXml", f.getRawXml());
            step.put("isFocus", anchorFailure != null && f.getId().equals(anchorFailure.getId()));
            steps.add(step);
        }

        // 按真实时间排序并分配 seq
        Collections.sort(steps, new Comparator<Map<String, Object>>() {
            @Override
            public int compare(Map<String, Object> a, Map<String, Object> b) {
                LocalDateTime ta = (LocalDateTime) a.get("sortTime");
                LocalDateTime tb = (LocalDateTime) b.get("sortTime");
                if (ta != null && tb != null) {
                    int cmp = ta.compareTo(tb);
                    if (cmp != 0) {
                        return cmp;
                    }
                }
                Long ida = toLong(a.get("messageInstanceId"));
                Long idb = toLong(b.get("messageInstanceId"));
                return Long.compare(ida == null ? Long.MAX_VALUE : ida, idb == null ? Long.MAX_VALUE : idb);
            }
        });
        for (int i = 0; i < steps.size(); i++) {
            steps.get(i).put("seq", i + 1);
            steps.get(i).remove("sortTime");
        }

        if (firstTs != null && lastTs != null && !lastTs.isBefore(firstTs)) {
            totalDurationMs = Duration.between(firstTs, lastTs).toMillis();
        }

        // 7. 业务案汇总信息
        Long resolvedCaseId = businessCaseId;
        String resolvedPackageNo = seed != null ? seed.getBusinessPackageNo()
            : (anchorFailure != null ? anchorFailure.getBusinessPackageNo() : null);
        if (resolvedCaseId == null) {
            for (MessageRecord m : messages) {
                if (m.getBusinessCaseId() != null) {
                    resolvedCaseId = m.getBusinessCaseId();
                    break;
                }
            }
        }
        if (!notBlank(resolvedPackageNo)) {
            for (MessageRecord m : messages) {
                if (notBlank(m.getBusinessPackageNo())) {
                    resolvedPackageNo = m.getBusinessPackageNo();
                    break;
                }
            }
        }
        BusinessCaseRecord bCase = resolvedCaseId != null ? businessMapper.findBusinessCaseById(resolvedCaseId) : null;

        String overallStatus = failedCount > 0 ? "HAS_ERROR" : (warningCount > 0 ? "IN_PROGRESS" : "HEALTHY");
        Map<String, Object> summary = new LinkedHashMap<String, Object>();
        summary.put("businessCaseId", resolvedCaseId);
        summary.put("businessType", bCase != null ? bCase.getBusinessType() : null);
        summary.put(
            "businessTypeLabel",
            bCase != null
                ? BUSINESS_TYPE_LABELS.getOrDefault(bCase.getBusinessType(), bCase.getBusinessType())
                : (seed != null ? resolveMessageName(seed.getMessageCode()) : "协议异常链路")
        );
        summary.put("businessStatus", bCase != null ? bCase.getBusinessStatus() : null);
        summary.put("packageNo", resolvedPackageNo);
        summary.put("correlationId", correlationId);
        summary.put("totalSteps", steps.size());
        summary.put("failedCount", failedCount);
        summary.put("warningCount", warningCount);
        summary.put("chaosHitCount", totalChaosHits);
        summary.put("hasChaosInjection", totalChaosHits > 0);
        summary.put("totalDurationMs", totalDurationMs);
        summary.put("overallStatus", overallStatus);
        summary.put("focusMessageId", focusMessageId);

        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("summary", summary);
        result.put("lanes", new ArrayList<Map<String, Object>>(laneMap.values()));
        result.put("steps", steps);
        return result;
    }

    private void mergeMessages(Map<Long, MessageRecord> target, List<MessageRecord> incoming) {
        if (incoming == null) {
            return;
        }
        for (MessageRecord m : incoming) {
            if (m != null && m.getId() != null && !target.containsKey(m.getId())) {
                target.put(m.getId(), m);
                if (target.size() >= MAX_TRACE_MESSAGES) {
                    return;
                }
            }
        }
    }

    private Map<String, Map<String, Object>> loadChannelIndex() {
        Map<String, Map<String, Object>> map = new HashMap<String, Map<String, Object>>();
        List<Map<String, Object>> rows = graphTraceMapper.findChannelDisplayIndex();
        if (rows != null) {
            for (Map<String, Object> row : rows) {
                String code = toText(rowValue(row, "channel_code"));
                if (notBlank(code)) {
                    map.put(code, row);
                }
            }
        }
        return map;
    }

    private String resolveInitiatorChannel(List<MessageRecord> messages, ProtocolFailureRecord failure) {
        if (messages != null && !messages.isEmpty()) {
            MessageRecord first = messages.get(0);
            String sender = resolveChannel(first, true);
            if (notBlank(sender) && !EXCHANGE_CHANNEL.equals(sender)) {
                return sender;
            }
            String receiver = resolveChannel(first, false);
            if (notBlank(receiver) && !EXCHANGE_CHANNEL.equals(receiver)) {
                return receiver;
            }
        }
        if (failure != null) {
            String h = extractHeaderChannel(failure.getRawHeader(), 13, 19);
            if (notBlank(h)) {
                return h;
            }
        }
        return null;
    }

    private String resolveChannel(MessageRecord m, boolean sender) {
        if (sender) {
            if ("D".equalsIgnoreCase(m.getDirection()) && !notBlank(m.getSenderChannelCode())) {
                return EXCHANGE_CHANNEL;
            }
            String ch = firstNonBlank(m.getSenderChannelCode(), normalizeChannelCode(m.getSenderParticipantCode()));
            return notBlank(ch) ? ch : ("D".equalsIgnoreCase(m.getDirection()) ? EXCHANGE_CHANNEL : "EXT000");
        }
        if ("U".equalsIgnoreCase(m.getDirection()) && !notBlank(m.getReceiverChannelCode())) {
            return EXCHANGE_CHANNEL;
        }
        String ch = firstNonBlank(m.getReceiverChannelCode(), normalizeChannelCode(m.getReceiverParticipantCode()));
        return notBlank(ch) ? ch : ("U".equalsIgnoreCase(m.getDirection()) ? EXCHANGE_CHANNEL : "EXT000");
    }

    private String normalizeChannelCode(String participantCode) {
        if (!notBlank(participantCode)) {
            return null;
        }
        String trimmed = participantCode.trim();
        if ("000000".equals(trimmed) || "000000000".equals(trimmed)) {
            return EXCHANGE_CHANNEL;
        }
        if ("999999".equals(trimmed) || "999999999".equals(trimmed)) {
            return BROADCAST_CHANNEL;
        }
        return trimmed.length() > 6 ? trimmed.substring(0, 6) : trimmed;
    }

    private String laneRole(String channelCode, String initiatorChannel) {
        if (EXCHANGE_CHANNEL.equals(channelCode)) {
            return "EXCHANGE";
        }
        if (BROADCAST_CHANNEL.equals(channelCode)) {
            return "BROADCAST";
        }
        if (channelCode != null && channelCode.equals(initiatorChannel)) {
            return "INITIATOR";
        }
        return "COUNTERPARTY";
    }

    private void ensureLane(
        LinkedHashMap<String, Map<String, Object>> laneMap,
        String channelCode,
        String role,
        Map<String, Map<String, Object>> channelIndex,
        String fallbackName
    ) {
        if (!notBlank(channelCode) || laneMap.containsKey(channelCode)) {
            return;
        }
        Map<String, Object> chRow = channelIndex.get(channelCode);
        String name;
        boolean internal;
        if (EXCHANGE_CHANNEL.equals(channelCode)) {
            name = "票交所仿真器 (CPES)";
            internal = true;
        } else if (BROADCAST_CHANNEL.equals(channelCode)) {
            name = "全市场广播通道";
            internal = true;
        } else {
            String dbName = chRow != null ? toText(rowValue(chRow, "channel_name")) : null;
            name = firstNonBlank(dbName, fallbackName, "渠道 " + channelCode);
            Long flag = chRow != null ? toLong(rowValue(chRow, "internal_flag")) : null;
            internal = flag != null && flag.longValue() == 1L;
        }
        Map<String, Object> lane = new LinkedHashMap<String, Object>();
        lane.put("channelCode", channelCode);
        lane.put("label", name);
        lane.put("role", role);
        lane.put("internal", internal);
        laneMap.put(channelCode, lane);
    }

    private String laneLabel(Map<String, Map<String, Object>> laneMap, String channelCode) {
        Map<String, Object> lane = laneMap.get(channelCode);
        return lane != null ? String.valueOf(lane.get("label")) : channelCode;
    }

    private OutboxRecord pickPrimaryOutbox(List<OutboxRecord> list) {
        if (list == null || list.isEmpty()) {
            return null;
        }
        OutboxRecord best = list.get(0);
        int bestRank = outboxPriorityRank(best.getSendStatus());
        for (int i = 1; i < list.size(); i++) {
            OutboxRecord cur = list.get(i);
            int rank = outboxPriorityRank(cur.getSendStatus());
            if (rank < bestRank) {
                best = cur;
                bestRank = rank;
            }
        }
        return best;
    }

    private int outboxPriorityRank(String status) {
        if ("FAILED".equals(status)) return 1;
        if ("RETRY_WAIT".equals(status)) return 2;
        if ("PENDING".equals(status) || "CLAIMED".equals(status)) return 3;
        if ("SENT".equals(status)) return 4;
        return 5;
    }

    private Map<String, Object> buildOutboxSummary(OutboxRecord o, List<DeliveryAttemptRecord> attempts) {
        Map<String, Object> map = new LinkedHashMap<String, Object>();
        map.put("outboxId", o.getId());
        map.put("sendStatus", o.getSendStatus());
        map.put("targetParticipantCode", o.getTargetParticipantCode());
        map.put("targetKind", o.getTargetKind());
        map.put("endpointUrl", o.getEndpointUrl());
        map.put("routeMatchType", o.getRouteMatchType());
        map.put("routeMatchLabel", o.getRouteMatchLabel());
        map.put("routeOverrideUrl", o.getRouteOverrideUrl());
        map.put("retryCount", o.getRetryCount());
        map.put("maxRetryCount", o.getMaxRetryCount());
        map.put("dependsOnOutboxId", o.getDependsOnOutboxId());
        map.put("lastErrorCode", o.getLastErrorCode());
        map.put("lastErrorMessage", o.getLastErrorMessage());

        List<Map<String, Object>> attemptItems = new ArrayList<Map<String, Object>>();
        if (attempts != null) {
            for (DeliveryAttemptRecord a : attempts) {
                Map<String, Object> item = new LinkedHashMap<String, Object>();
                item.put("id", a.getId());
                item.put("attemptNo", a.getAttemptNo());
                item.put("resultStatus", a.getResultStatus());
                item.put("httpStatus", a.getHttpStatus());
                item.put("durationMs", a.getDurationMs());
                item.put("errorCode", a.getErrorCode());
                item.put("errorMessage", a.getErrorMessage());
                item.put("endpointUrl", a.getEndpointUrl());
                item.put("routeMatchType", a.getRouteMatchType());
                item.put("routeMatchLabel", a.getRouteMatchLabel());
                item.put("startedAt", formatTs(a.getStartedAt()));
                attemptItems.add(item);
            }
        }
        map.put("attempts", attemptItems);
        return map;
    }

    private long computeDurationMs(MessageRecord m, List<DeliveryAttemptRecord> attempts) {
        if (attempts != null && !attempts.isEmpty()) {
            DeliveryAttemptRecord last = attempts.get(attempts.size() - 1);
            if (last.getDurationMs() != null && last.getDurationMs() >= 0) {
                return last.getDurationMs();
            }
        }
        LocalDateTime start = m.getReceivedAt() != null ? m.getReceivedAt() : m.getCreatedAt();
        LocalDateTime end = m.getCompletedAt() != null ? m.getCompletedAt() : m.getProcessedAt();
        if (start != null && end != null && !end.isBefore(start)) {
            return Duration.between(start, end).toMillis();
        }
        return 0L;
    }

    private String deriveStepStatus(MessageRecord m, OutboxRecord outbox) {
        if (outbox != null) {
            if ("FAILED".equals(outbox.getSendStatus())) {
                return "ERROR";
            }
            if ("RETRY_WAIT".equals(outbox.getSendStatus()) || "PENDING".equals(outbox.getSendStatus())) {
                return "WARN";
            }
        }
        String ps = m.getProcessingStatus();
        if ("FAILED".equals(ps) || "REJECTED".equals(ps)) {
            return "ERROR";
        }
        String rc = m.getProcessingResultCode();
        if (notBlank(rc) && (rc.startsWith("PE") || rc.startsWith("ER") || rc.contains("FAIL") || rc.contains("REJECT"))) {
            return "ERROR";
        }
        if ("RECEIVED".equals(ps) || "PROCESSING".equals(ps)) {
            return "WARN";
        }
        return "OK";
    }

    private boolean isNotificationCode(String code) {
        if (!notBlank(code)) {
            return false;
        }
        return code.startsWith("CIM.001")
            || code.startsWith("CIM.018")
            || code.startsWith("CIM.019")
            || code.startsWith("CIM.025")
            || code.startsWith("CAS.001");
    }

    private String resolveMessageName(String code) {
        if (!notBlank(code)) {
            return "未知报文";
        }
        if (messageCatalogService != null) {
            MessageDefinition def = messageCatalogService.all().get(code);
            if (def != null && notBlank(def.getMessageName())) {
                return def.getMessageName();
            }
        }
        return code;
    }

    private String extractHeaderChannel(String rawHeader, int start, int end) {
        if (rawHeader == null || rawHeader.length() < end) {
            return null;
        }
        String sub = rawHeader.substring(start, end).trim();
        return sub.matches("\\d{6}") ? sub : null;
    }

    private LocalDateTime effectiveTime(MessageRecord m) {
        if (m.getReceivedAt() != null) return m.getReceivedAt();
        if (m.getCreatedAt() != null) return m.getCreatedAt();
        return m.getMessageCreatedAt();
    }

    private String formatTs(LocalDateTime ts) {
        return ts == null ? null : ts.format(TS_FMT);
    }

    private static Object rowValue(Map<String, Object> row, String key) {
        if (row == null || key == null) return null;
        if (row.containsKey(key)) return row.get(key);
        String upper = key.toUpperCase(Locale.ROOT);
        if (row.containsKey(upper)) return row.get(upper);
        String lower = key.toLowerCase(Locale.ROOT);
        return row.get(lower);
    }

    private static Long toLong(Object value) {
        if (value == null) return null;
        if (value instanceof Number) return ((Number) value).longValue();
        try {
            return Long.parseLong(String.valueOf(value).trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static String toText(Object value) {
        if (value == null) return null;
        String s = String.valueOf(value).trim();
        return s.isEmpty() ? null : s;
    }

    private static boolean notBlank(String value) {
        return value != null && !value.trim().isEmpty();
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) {
            if (notBlank(v)) return v.trim();
        }
        return null;
    }
}
