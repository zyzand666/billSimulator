package com.finance.billsim.service;

import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.ProtocolFailureRecord;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.SimulationMapper;
import com.finance.billsim.protocol.ParsedXmlMessage;
import com.finance.billsim.protocol.ProtocolException;
import com.finance.billsim.protocol.TransportHeaderCodec;
import com.finance.billsim.protocol.TransportMessage;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 协议失败原始载荷和结构化错误留痕。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `LOGGER`、`simulationMapper`、`headerCodec`、`messageMapper`、`stage`、`nestedId`、`simpleTag`、`match`；主要入口包括 `ProtocolFailureRecorder`、`record`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class ProtocolFailureRecorder {
    private static final Logger LOGGER = LoggerFactory.getLogger(ProtocolFailureRecorder.class);

    private final SimulationMapper simulationMapper;
    private final TransportHeaderCodec headerCodec;
    private final MessageMapper messageMapper;
    private CommandCenterEventBus commandCenterEventBus;

    /**
     * 注入可选的指挥大屏实时脉冲总线，用于在协议拦截后广播红色护盾拦截脉冲。
     *
     * @param commandCenterEventBus 指挥大屏事件总线。
     */
    @Autowired(required = false)
    public void setCommandCenterEventBus(CommandCenterEventBus commandCenterEventBus) {
        this.commandCenterEventBus = commandCenterEventBus;
    }

    /**
     * 构造 `ProtocolFailureRecorder` 并保存运行期协作者。注入内容包括：simulation持久化接口，用于读取或写入相关表、报文传输格式编解码器，负责定长协议与摘要边界、报文持久化接口，用于读取或写入相关表
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param simulationMapper simulation持久化接口，用于读取或写入相关表。
     * @param headerCodec 报文传输格式编解码器，负责定长协议与摘要边界。
     * @param messageMapper 报文持久化接口，用于读取或写入相关表。
     */
    public ProtocolFailureRecorder(
        SimulationMapper simulationMapper,
        TransportHeaderCodec headerCodec,
        MessageMapper messageMapper
    ) {
        this.simulationMapper = simulationMapper;
        this.headerCodec = headerCodec;
        this.messageMapper = messageMapper;
    }

    /**
     * 保存记录的报文实例、原始载荷和关联关系，形成可追踪处理证据。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系；把新建记录写入数据库并保留业务关联。
     *
     * @param payload 待处理的完整传输报文或 HTTP 报文字节。
     * @param transport transport对象，类型为 `TransportMessage`，作为“record”处理的输入。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param exception 待转换为 HTTP 错误响应的异常。
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(
        byte[] payload,
        TransportMessage transport,
        ParsedXmlMessage request,
        ProtocolException exception
    ) {
        persist(
            payload,
            transport,
            request,
            exception.getCode(),
            exception.getMessage(),
            stage(transport, exception)
        );
    }

    /**
     * 保存未预期处理异常的原始载荷，便于在异常报文页面定位系统错误。
     *
     * <p>实现要点：使用独立事务记录统一错误码和 SYSTEM 阶段；即使原始业务事务
     * 因数据库或运行时异常回滚，失败现场仍可保留。
     *
     * @param payload 待处理的完整传输报文或 HTTP 报文字节。
     * @param transport 已解析的传输报文；解析前失败时可为空。
     * @param request 已解析的业务请求；协议解析前失败时可为空。
     * @param exception 未预期的运行时异常。
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordUnexpected(
        byte[] payload,
        TransportMessage transport,
        ParsedXmlMessage request,
        RuntimeException exception
    ) {
        persist(
            payload,
            transport,
            request,
            "INTERNAL_PROCESSING_ERROR",
            exception.getMessage(),
            "SYSTEM"
        );
    }

    /**
     * 写入协议或系统处理失败现场，并尽量从报文字节中提取关联标识。
     *
     * <p>实现要点：保存原始字节、报文头和 XML；优先使用已解析请求的消息标识，
     * 否则尝试从原始 XML 提取；任何留痕异常只记录日志，不覆盖原始业务异常。
     *
     * @param payload 待处理的完整传输报文或 HTTP 报文字节。
     * @param transport 已解析的传输报文；解析前失败时可为空。
     * @param request 已解析的业务请求；协议解析前失败时可为空。
     * @param errorCode 稳定错误码。
     * @param errorMessage 可读错误说明。
     * @param failureStage 协议异常或系统处理异常发生的处理阶段。
     */
    private void persist(
        byte[] payload,
        TransportMessage transport,
        ParsedXmlMessage request,
        String errorCode,
        String errorMessage,
        String failureStage
    ) {
        try {
            ProtocolFailureRecord failure = new ProtocolFailureRecord();
            failure.setCorrelationId(UUID.randomUUID().toString());
            failure.setErrorCode(truncateUtf8(errorCode, 64));
            failure.setErrorMessage(truncateUtf8(errorMessage, 1900));
            failure.setFailureStage(truncateUtf8(failureStage, 32));
            failure.setRawTransportBytes(payload);
            if (payload != null && payload.length > 0) {
                int headerLength = Math.min(TransportHeaderCodec.HEADER_LENGTH, payload.length);
                failure.setRawHeader(new String(
                    Arrays.copyOfRange(payload, 0, headerLength),
                    StandardCharsets.US_ASCII
                ));
                if (payload.length > headerLength) {
                    failure.setRawXml(new String(
                        Arrays.copyOfRange(payload, headerLength, payload.length),
                        StandardCharsets.UTF_8
                    ));
                }
            }
            String messageId = request == null ? null : request.getMessageId();
            String originalMessageId =
                request == null ? null : request.getOriginalMessageId();
            String packageNo = request == null ? null : request.getPackageNo();
            String subrange = request == null ? null : request.getSubrange();
            if (messageId == null) {
                messageId = nestedId(failure.getRawXml(), "MsgId");
            }
            if (originalMessageId == null) {
                originalMessageId = nestedId(failure.getRawXml(), "OrgnlMsgId");
            }
            if (packageNo == null) {
                packageNo = simpleTag(failure.getRawXml(), "CdNo");
            }
            if (subrange == null) {
                subrange = simpleTag(failure.getRawXml(), "CdRange");
            }
            failure.setMessageId(truncateUtf8(messageId, 35));
            failure.setOriginalMessageId(truncateUtf8(originalMessageId, 35));
            failure.setBusinessPackageNo(truncateUtf8(packageNo, 30));
            failure.setBusinessSubrange(truncateUtf8(subrange, 64));
            if (originalMessageId != null) {
                MessageRecord original = messageMapper.findByMessageId(originalMessageId);
                if (original != null) {
                    failure.setOriginalMessageCode(truncateUtf8(original.getMessageCode(), 20));
                }
            }
            if (transport != null) {
                failure.setMessageCode(truncateUtf8(transport.getHeader().getMessageType(), 20));
                failure.setDirection(truncateUtf8(transport.getHeader().getDirection(), 8));
                failure.setTransportMessageId(truncateUtf8(transport.getHeader().getTransportMessageId(), 20));
                failure.setBodyLength(transport.getBody().length);
                failure.setBodySha256(headerCodec.sha256(transport.getBody()));
            }
            simulationMapper.insertProtocolFailure(failure);
            if (commandCenterEventBus != null) {
                String sourceChannel = transport != null
                    ? transport.getHeader().getSenderId()
                    : extractHeaderChannel(failure.getRawHeader(), 6, 12);
                String targetChannel = transport != null
                    ? transport.getHeader().getReceiverId()
                    : extractHeaderChannel(failure.getRawHeader(), 12, 18);
                commandCenterEventBus.publishPulseAfterCommit(
                    failure.getDirection() == null ? "U" : failure.getDirection(),
                    failure.getMessageCode() == null ? "PROTOCOL" : failure.getMessageCode(),
                    failure.getMessageId(),
                    null,
                    sourceChannel,
                    targetChannel,
                    failure.getBusinessPackageNo(),
                    failure.getBusinessSubrange(),
                    "PROTOCOL_FAILURE",
                    failure.getErrorCode(),
                    null,
                    failure.getErrorMessage()
                );
            }
        } catch (RuntimeException recordingFailure) {
            LOGGER.error("Unable to persist protocol failure {}", errorCode, recordingFailure);
        }
    }

    /**
     * 按 UTF-8 字节上限安全截断字符串，兼容达梦 DM8 的字节/字符两种长度语义且不截断多字节汉字。
     *
     * <p>实现要点：按完整 Unicode 码点累加 UTF-8 字节长度，超出上限时保留前缀并追加 `...`，
     * 保证最终结果既不超过字符数上限也不超过 UTF-8 字节数上限。
     *
     * @param value 原始文本，允许为空。
     * @param maxBytes 允许的最大 UTF-8 字节数。
     *
     * @return 截断后的文本；输入为空时返回 null。
     */
    static String truncateUtf8(String value, int maxBytes) {
        if (value == null || maxBytes <= 0) {
            return value;
        }
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        if (bytes.length <= maxBytes) {
            return value;
        }
        String suffix = maxBytes > 3 ? "..." : "";
        int limit = maxBytes - suffix.length();
        StringBuilder result = new StringBuilder();
        int usedBytes = 0;
        int index = 0;
        while (index < value.length()) {
            int codePoint = value.codePointAt(index);
            int charCount = Character.charCount(codePoint);
            int byteLen = utf8ByteLength(codePoint);
            if (usedBytes + byteLen > limit) {
                break;
            }
            result.appendCodePoint(codePoint);
            usedBytes += byteLen;
            index += charCount;
        }
        result.append(suffix);
        return result.toString();
    }

    /**
     * 计算单个 Unicode 码点的 UTF-8 编码字节数。
     *
     * <p>实现要点：按 RFC 3629 区间直接返回 1 到 4 字节，避免逐字符分配字节数组。
     *
     * @param codePoint Unicode 码点。
     *
     * @return UTF-8 字节数。
     */
    private static int utf8ByteLength(int codePoint) {
        if (codePoint <= 0x7F) {
            return 1;
        }
        if (codePoint <= 0x7FF) {
            return 2;
        }
        if (codePoint <= 0xFFFF) {
            return 3;
        }
        return 4;
    }

    /**
     * 根据传输头解析进度判断协议失败阶段，用于失败台账分类。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param transport transport对象，类型为 `TransportMessage`，作为“stage”处理的输入。
     * @param exception 待转换为 HTTP 错误响应的异常。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String stage(TransportMessage transport, ProtocolException exception) {
        if (transport == null) {
            return "HEADER";
        }
        if (exception.getCode() != null && exception.getCode().startsWith("XSD_")) {
            return "XSD";
        }
        if (exception.getCode() != null && exception.getCode().startsWith("XML_")) {
            return "XML";
        }
        return "PROTOCOL";
    }

    /**
     * 从原始 191 字节报头中安全截取 6 位渠道代码，供协议拦截脉冲定位源/目标渠道。
     *
     * @param rawHeader 原始 ASCII 报文头文本。
     * @param start 起始偏移（包含）。
     * @param end 结束偏移（不包含）。
     *
     * @return 截取到的渠道代码；不足长度时返回票交所默认代码 000000。
     */
    private String extractHeaderChannel(String rawHeader, int start, int end) {
        if (rawHeader == null || rawHeader.length() < end) {
            return "000000";
        }
        String value = rawHeader.substring(start, end).trim();
        return value.isEmpty() ? "000000" : value;
    }

    /**
     * 按业务不变量处理`nestedId`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param xml xml字符串值，具体格式由对应协议字段约束。
     * @param tag 标签字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String nestedId(String xml, String tag) {
        return match(
            xml,
            "<" + tag + "\\b[^>]*>[\\s\\S]*?<Id>\\s*([^<]+?)\\s*</Id>"
        );
    }

    /**
     * 按业务不变量处理`simpleTag`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param xml xml字符串值，具体格式由对应协议字段约束。
     * @param tag 标签字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String simpleTag(String xml, String tag) {
        return match(xml, "<" + tag + "\\b[^>]*>\\s*([^<]+?)\\s*</" + tag + ">");
    }

    /**
     * 确定`match`的规范值，处理空值、优先级或匹配关系。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param xml xml字符串值，具体格式由对应协议字段约束。
     * @param expression expression字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String match(String xml, String expression) {
        if (xml == null) {
            return null;
        }
        Matcher matcher = Pattern.compile(
            expression,
            Pattern.CASE_INSENSITIVE
        ).matcher(xml);
        return matcher.find() ? matcher.group(1) : null;
    }
}
