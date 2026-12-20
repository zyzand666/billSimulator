package com.finance.billsim.service;

import com.finance.billsim.domain.ChaosRuleRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.protocol.ParsedXmlMessage;
import com.finance.billsim.protocol.SecureXmlMessageParser;
import com.finance.billsim.protocol.TransportHeaderCodec;
import com.finance.billsim.protocol.TransportMessage;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 上行入站混沌工程拦截器（挂接于 {@code POST /exchange/inbound}）。
 *
 * <p><b>职责契约：</b>在不破坏原始报文字节的前提下，对命中的上行混沌规则执行：
 * <ul>
 *   <li>{@code FORCE_REJECT}：直接按指定错误码拒收（默认生成真实拒绝 {@code CIM.001.002} / {@code CES.010.002}
 *       并标记原报文 {@code REJECTED}，不执行业务处理器；也可配置 {@code HTTP_400} 协议层直拒）；</li>
 *   <li>{@code GHOST_TIMEOUT}：先正常走完 {@link InboundMessageService} 完成真实业务落库，
 *       再延迟指定毫秒后返回 HTTP 504（或指定状态码），模拟“已落库但外部超时”的经典金融异常。</li>
 * </ul>
 */
@Service
public class ChaosInboundInterceptor {
    private static final Logger LOGGER = LoggerFactory.getLogger(ChaosInboundInterceptor.class);
    private static final int HEADER_MIN_LENGTH = 64;
    private static final Pattern PACKAGE_NO_PATTERN = Pattern.compile(
        "<(?:CdNo|PackNo|BllNo)>\\s*([0-9]{10,40})\\s*</(?:CdNo|PackNo|BllNo)>"
    );

    private final ChaosEngineService chaosEngineService;
    private final TransportHeaderCodec headerCodec;
    private final SecureXmlMessageParser xmlParser;
    private final MessageRecorder messageRecorder;
    private final InboundConfirmationService confirmationService;
    private final MessageMapper messageMapper;
    private final TransactionTemplate transactionTemplate;

    public ChaosInboundInterceptor(
        ChaosEngineService chaosEngineService,
        TransportHeaderCodec headerCodec,
        SecureXmlMessageParser xmlParser,
        MessageRecorder messageRecorder,
        InboundConfirmationService confirmationService,
        MessageMapper messageMapper,
        TransactionTemplate transactionTemplate
    ) {
        this.chaosEngineService = chaosEngineService;
        this.headerCodec = headerCodec;
        this.xmlParser = xmlParser;
        this.messageRecorder = messageRecorder;
        this.confirmationService = confirmationService;
        this.messageMapper = messageMapper;
        this.transactionTemplate = transactionTemplate;
    }

    /**
     * 拦截 {@code POST /exchange/inbound} 原始报文字节并按匹配结果执行混沌注入或正常入站。
     */
    public ResponseEntity<?> handleInbound(byte[] payload, InboundMessageService inboundMessageService) {
        if (payload == null || !chaosEngineService.hasActiveInboundRules()) {
            return ResponseEntity.ok(inboundMessageService.handle(payload));
        }

        InboundPeek peek = peekPayload(payload);
        Long workstationId = chaosEngineService.resolveWorkstationIdFromCurrentRequest(peek.senderChannel);
        ChaosRuleRecord rule = chaosEngineService.matchInboundRule(
            peek.senderChannel,
            workstationId,
            peek.packageNo,
            peek.messageCode
        );
        if (rule == null) {
            return ResponseEntity.ok(inboundMessageService.handle(payload));
        }

        if (ChaosEngineService.FAULT_FORCE_REJECT.equals(rule.getFaultType())) {
            return executeForceReject(rule, payload, peek, workstationId);
        }
        if (ChaosEngineService.FAULT_GHOST_TIMEOUT.equals(rule.getFaultType())) {
            return executeGhostTimeout(rule, payload, peek, workstationId, inboundMessageService);
        }
        return ResponseEntity.ok(inboundMessageService.handle(payload));
    }

    private ResponseEntity<?> executeForceReject(
        ChaosRuleRecord rule,
        byte[] payload,
        InboundPeek peek,
        Long workstationId
    ) {
        Map<String, Object> cfg = chaosEngineService.parseConfig(rule.getConfigJson());
        String errorCode = chaosEngineService.asString(cfg.get("errorCode"), "PE000010");
        String errorMessage = chaosEngineService.asString(cfg.get("errorMessage"), "混沌工程注入：强制业务/协议拒收");
        String rejectMode = chaosEngineService.asString(cfg.get("rejectMode"), ChaosEngineService.REJECT_MODE_CIM001);

        if (ChaosEngineService.REJECT_MODE_CIM001.equalsIgnoreCase(rejectMode)) {
            InboundResult rejectedResult = tryRecordCim001Reject(payload, errorCode, errorMessage);
            if (rejectedResult != null) {
                MessageRecord saved = rejectedResult.getMessageInstanceId() != null
                    ? messageMapper.findById(rejectedResult.getMessageInstanceId())
                    : null;
                String pkg = saved != null && saved.getBusinessPackageNo() != null
                    ? saved.getBusinessPackageNo()
                    : peek.packageNo;
                String summary = "上行强制拒收（CIM.001/CES.010 拒绝确认）：错误码 " + errorCode + "，原因：" + errorMessage;
                chaosEngineService.recordHit(
                    rule,
                    peek.senderChannel,
                    workstationId,
                    pkg,
                    peek.messageCode,
                    rejectedResult.getMessageInstanceId(),
                    null,
                    summary
                );
                LOGGER.warn("Chaos FORCE_REJECT (CIM001) hit rule #{} on msgId={}",
                    rule.getId(), rejectedResult.getMessageInstanceId());
                return ResponseEntity.ok(rejectedResult);
            }
        }

        String summary = "上行强制拒收（HTTP 400 协议阻断）：错误码 " + errorCode + "，原因：" + errorMessage;
        chaosEngineService.recordHit(
            rule,
            peek.senderChannel,
            workstationId,
            peek.packageNo,
            peek.messageCode,
            null,
            null,
            summary
        );
        LOGGER.warn("Chaos FORCE_REJECT (HTTP 400) hit rule #{} on channel={} msgCode={}",
            rule.getId(), peek.senderChannel, peek.messageCode);
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("timestamp", LocalDateTime.now().toString());
        body.put("code", errorCode);
        body.put("message", errorMessage);
        body.put("chaosInjected", true);
        body.put("chaosRuleId", rule.getId());
        body.put("chaosFaultType", rule.getFaultType());
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(body);
    }

    private InboundResult tryRecordCim001Reject(byte[] payload, String errorCode, String errorMessage) {
        try {
            final TransportMessage transport = headerCodec.parse(payload);
            xmlParser.validateProlog(transport.getBody());
            final ParsedXmlMessage parsed = xmlParser.parse(transport.getBody());
            if (parsed.getMessageId() != null && messageMapper.findByMessageId(parsed.getMessageId()) != null) {
                return null;
            }
            return transactionTemplate.execute(status -> {
                MessageRecord source = messageRecorder.recordInbound(
                    UUID.randomUUID().toString(),
                    transport,
                    parsed
                );
                return confirmationService.reject(source, parsed, errorCode, errorMessage);
            });
        } catch (Exception ex) {
            LOGGER.debug("Chaos FORCE_REJECT falling back to HTTP_400 because payload parse/record failed: {}",
                ex.getMessage());
            return null;
        }
    }

    private ResponseEntity<?> executeGhostTimeout(
        ChaosRuleRecord rule,
        byte[] payload,
        InboundPeek peek,
        Long workstationId,
        InboundMessageService inboundMessageService
    ) {
        Map<String, Object> cfg = chaosEngineService.parseConfig(rule.getConfigJson());
        int delayMs = Math.max(0, Math.min(30000, chaosEngineService.asInt(cfg.get("delayMs"), 3000)));
        int returnHttpStatus = chaosEngineService.asInt(cfg.get("returnHttpStatus"), 504);

        // 先真实执行并提交入站业务，确保模拟器已真实落库
        InboundResult committed = inboundMessageService.handle(payload);
        Long messageInstanceId = committed != null ? committed.getMessageInstanceId() : null;
        MessageRecord saved = messageInstanceId != null ? messageMapper.findById(messageInstanceId) : null;
        String finalPackageNo = saved != null && saved.getBusinessPackageNo() != null
            ? saved.getBusinessPackageNo()
            : peek.packageNo;
        String finalMsgCode = saved != null && saved.getMessageCode() != null
            ? saved.getMessageCode()
            : peek.messageCode;

        String summary = "上行假超时（已真实落库，报文 #" + messageInstanceId + "）：延迟 "
            + delayMs + " ms 后返回 HTTP " + returnHttpStatus;
        chaosEngineService.recordHit(
            rule,
            peek.senderChannel,
            workstationId,
            finalPackageNo,
            finalMsgCode,
            messageInstanceId,
            null,
            summary
        );
        LOGGER.warn("Chaos GHOST_TIMEOUT hit rule #{} on committed message #{}: sleeping {}ms then HTTP {}",
            rule.getId(), messageInstanceId, delayMs, returnHttpStatus);

        if (delayMs > 0) {
            try {
                Thread.sleep(delayMs);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        }

        if (returnHttpStatus == 200) {
            return ResponseEntity.ok(committed);
        }
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("timestamp", LocalDateTime.now().toString());
        body.put("code", "CHAOS_GHOST_TIMEOUT");
        body.put("message", summary);
        body.put("chaosInjected", true);
        body.put("chaosRuleId", rule.getId());
        body.put("chaosFaultType", rule.getFaultType());
        body.put("committedStatus", committed != null ? committed.getStatus() : null);
        body.put("committedMessageInstanceId", messageInstanceId);
        return ResponseEntity.status(returnHttpStatus).body(body);
    }

    private InboundPeek peekPayload(byte[] payload) {
        String senderChannel = "";
        String messageCode = "";
        String packageNo = "";
        try {
            if (payload.length >= HEADER_MIN_LENGTH) {
                String head = new String(
                    payload,
                    0,
                    Math.min(payload.length, 191),
                    StandardCharsets.US_ASCII
                );
                if (head.length() >= 12) {
                    senderChannel = head.substring(6, 12).trim();
                }
                if (head.length() >= 64) {
                    messageCode = head.substring(44, 64).trim();
                }
            }
            if (payload.length > 191) {
                int scanLen = Math.min(payload.length - 191, 8192);
                String xmlHead = new String(payload, 191, scanLen, StandardCharsets.UTF_8);
                Matcher matcher = PACKAGE_NO_PATTERN.matcher(xmlHead);
                if (matcher.find()) {
                    packageNo = matcher.group(1);
                }
            }
        } catch (Exception ignored) {
            // 窥探失败时交给后续正常协议解析报错
        }
        return new InboundPeek(senderChannel, messageCode, packageNo);
    }

    private static final class InboundPeek {
        private final String senderChannel;
        private final String messageCode;
        private final String packageNo;

        private InboundPeek(String senderChannel, String messageCode, String packageNo) {
            this.senderChannel = senderChannel == null ? "" : senderChannel;
            this.messageCode = messageCode == null ? "" : messageCode;
            this.packageNo = packageNo == null ? "" : packageNo;
        }
    }
}
