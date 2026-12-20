package com.finance.billsim.protocol;

import com.finance.billsim.config.InboundValidationPolicy;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import org.springframework.stereotype.Component;

/**
 * 191 字节报文头的编解码、长度和 SHA-256 校验器。
 *
 * <p><b>职责契约：</b>协议边界：字段解析和生成必须服从 191 字节传输头、方向 XSD、XML 安全限制和字段基数；本类不得绕过统一入站校验直接调用业务处理器。
 * <p><b>结构说明：</b>协议处理入口/辅助操作包括 `parse`、`assemble`、`encodeHeader`、`sha256`；格式错误必须转换为统一协议异常。
 * <p><b>关键不变量：</b>长度、摘要、XSD、命名空间和外部实体限制必须先于业务字段使用。
 */
@Component
public class TransportHeaderCodec {
    public static final int HEADER_LENGTH = 191;
    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HHmmss");
    private final InboundValidationPolicy validationPolicy;

    /**
     * 构造报文头编解码器并注入运行参数策略。
     *
     * <p>实现要点：保存线程安全的校验策略引用，解析时按当前开关选择严格或宽松
     * 正文完整性处理，不在构造阶段执行报文校验。
     *
     * @param validationPolicy 入站报文校验策略。
     */
    public TransportHeaderCodec(InboundValidationPolicy validationPolicy) {
        this.validationPolicy = validationPolicy;
    }

    /**
     * 解析 191 字节定长传输头，并校验正文长度与 SHA-256 摘要。只有头部长度、正文边界和摘要全部匹配时，才返回可交给 XSD、XML 和业务层处理的传输快照。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * <p>失败语义：长度、摘要、XSD 或 XML 安全错误会抛出 ProtocolException。
     *
     * @param payload 待处理的完整传输报文或 HTTP 报文字节。
     *
     * @return 返回 `TransportMessage` 类型的处理结果。
     */
    public TransportMessage parse(byte[] payload) {
        // 没有完整定长头就无法定位正文字段和发展后续校验，因此先拒绝截断报文。
        if (payload == null || payload.length < HEADER_LENGTH) {
            throw new ProtocolException("HEADER_TOO_SHORT", "报文长度不足 191 字节");
        }

        byte[] headerBytes = Arrays.copyOfRange(payload, 0, HEADER_LENGTH);
        String headerText = new String(headerBytes, StandardCharsets.US_ASCII);
        TransportHeader header = parseHeader(headerText);
        byte[] receivedBody = Arrays.copyOfRange(payload, HEADER_LENGTH, payload.length);
        if (!validationPolicy.isValidateMessageLength()) {
            byte[] compactBody = compactFormattingWhitespace(receivedBody);
            return new TransportMessage(
                header,
                compactBody,
                assemble(header, compactBody)
            );
        }

        // Postman 等工具可能为了可读性格式化 XML；只有去除元素间空白后能还原头中声明的
        // 原始长度和 SHA-256 时才接受，不能用重新计算摘要的方式绕过完整性校验。
        byte[] body;
        if (receivedBody.length == header.getBodyLength()) {
            if (!sha256(receivedBody).equalsIgnoreCase(header.getBodyChecksum())) {
                byte[] compact = compactFormattingWhitespace(receivedBody);
                if (compact.length == header.getBodyLength()
                    && sha256(compact).equalsIgnoreCase(header.getBodyChecksum())) {
                    body = compact;
                } else {
                    throw new ProtocolException(
                        "BODY_CHECKSUM_MISMATCH",
                        "报文体 SHA-256 与报文头声明不一致"
                    );
                }
            } else {
                body = receivedBody;
            }
        } else {
            byte[] compact = compactFormattingWhitespace(receivedBody);
            if (compact.length != header.getBodyLength()) {
                throw new ProtocolException(
                    "BODY_LENGTH_MISMATCH",
                    "报文头声明正文 " + header.getBodyLength()
                        + " 字节，实际为 " + receivedBody.length
                        + " 字节，格式化还原后为 " + compact.length + " 字节"
                );
            }
            if (!sha256(compact).equalsIgnoreCase(header.getBodyChecksum())) {
                throw new ProtocolException(
                    "BODY_CHECKSUM_MISMATCH",
                    "格式化还原后的报文体 SHA-256 与报文头声明不一致"
                );
            }
            body = compact;
        }
        if (body.length != header.getBodyLength()) {
            throw new ProtocolException(
                "BODY_LENGTH_MISMATCH",
                "报文头声明正文 " + header.getBodyLength()
                    + " 字节，规范化正文为 " + body.length + " 字节"
            );
        }

        String actualChecksum = sha256(body);
        // 摘要必须覆盖报文头声明的原始正文字节，格式化还原也必须命中同一摘要。
        if (!actualChecksum.equalsIgnoreCase(header.getBodyChecksum())) {
            throw new ProtocolException("BODY_CHECKSUM_MISMATCH", "报文体 SHA-256 不匹配");
        }

        byte[] canonicalPayload = canonicalPayload(headerBytes, body);
        return new TransportMessage(header, body, canonicalPayload);
    }

    /**
     * 将元素之间的格式化空白压缩掉，并用报文头声明的长度和摘要验证是否还原成功。
     *
     * <p>实现要点：只删除标签之间纯空白以及 XML 声明后的格式空白，不删除文本节点、
     * CDATA 或属性值中的内容；任何与原始摘要不一致的请求仍不进入业务层。
     *
     * @param body 接收到的 XML 正文字节。
     *
     * @return 返回去除格式空白后的 UTF-8 正文字节。
     */
    private byte[] compactFormattingWhitespace(byte[] body) {
        String xml;
        try {
            xml = new String(body, StandardCharsets.UTF_8);
        } catch (RuntimeException exception) {
            throw new ProtocolException("XML_ENCODING_INVALID", "报文体不是有效 UTF-8", exception);
        }

        // XML 展示格式化通常只改变标签外围空白；保留报文体首位字符以便入站严格拦截前导空格，
        // 仅去除尾部空白、XML 声明后空白和标签间纯空白，不改动文本节点和 CDATA 内容。
        String compact = xml.replaceFirst("\\s+$", "")
            .replaceFirst("(?s)^(<\\?xml[^>]*\\?>)\\s+", "$1")
            .replaceAll(">[\\t\\r\\n ]+<", "><");
        return compact.getBytes(StandardCharsets.UTF_8);
    }

    /**
     * 将原始报文头和已校验正文重新组合，确保留痕、重放和 Outbox 使用同一份字节。
     *
     * <p>实现要点：分配固定头长度与正文长度之和的新数组，先复制原始头部再复制
     * 规范化正文，避免引用调用方可变数组。
     *
     * @param headerBytes 原始 191 字节报文头。
     * @param body 已完成长度和摘要校验的规范正文。
     *
     * @return 返回可持久化和可重放的完整传输报文。
     */
    private byte[] canonicalPayload(byte[] headerBytes, byte[] body) {
        byte[] payload = new byte[HEADER_LENGTH + body.length];
        System.arraycopy(headerBytes, 0, payload, 0, HEADER_LENGTH);
        System.arraycopy(body, 0, payload, HEADER_LENGTH, body.length);
        return payload;
    }

    /**
     * 按 191 字节定长协议组装最终传输报文，回填正文长度和 SHA-256，并在发送前再次确认真实字节长度没有偏离协议头。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * <p>失败语义：长度、摘要、XSD 或 XML 安全错误会抛出 ProtocolException。
     *
     * @param header 待解析、校验或编码的传输报文头。
     * @param body 待解析或组装的 XML/报文正文字节。
     *
     * @return 返回按传输协议组装的完整报文字节，包含定长头和 XML 正文。
     */
    public byte[] assemble(TransportHeader header, byte[] body) {
        // 发送前以真实正文重新计算长度和摘要，避免调用方传入过期头部元数据。
        header.setBodyLength(body.length);
        header.setBodyChecksum(sha256(body));
        byte[] headerBytes = encodeHeader(header).getBytes(StandardCharsets.US_ASCII);
        if (headerBytes.length != HEADER_LENGTH) {
            throw new ProtocolException("HEADER_LENGTH_INVALID", "生成的报文头不是 191 字节");
        }

        byte[] payload = new byte[HEADER_LENGTH + body.length];
        System.arraycopy(headerBytes, 0, payload, 0, HEADER_LENGTH);
        System.arraycopy(body, 0, payload, HEADER_LENGTH, body.length);
        return payload;
    }

    /**
     * 把传输头字段按固定宽度和顺序拼接为 191 字节字符串，超长或类型非法时拒绝。
     *
     * <p>实现要点：按固定顺序拼接字段，并由 pad/trim 辅助方法保证 191 字节总长度。
     *
     * @param header 待解析、校验或编码的传输报文头。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String encodeHeader(TransportHeader header) {
        // 字段顺序和宽度由 CPES 定长协议决定，不能按业务可读性调整。
        return padRight(header.getBeginFlag(), 3)
            + padRight(header.getVersionId(), 3)
            + padRight(header.getSenderId(), 6)
            + padRight(header.getReceiverId(), 6)
            + padRight(header.getOriginalSender(), 6)
            + padRight(header.getOriginalReceiver(), 6)
            + padRight(header.getOriginalSendDate().format(DATE_FORMAT), 8)
            + padRight(header.getOriginalSendTime().format(TIME_FORMAT), 6)
            + padRight(header.getMessageType(), 20)
            + padRight(header.getTransportMessageId(), 20)
            + padRight(header.getTransportReferenceId(), 20)
            + padRight(header.getDirection(), 1)
            + padRight(header.getPriority(), 1)
            + padRight(header.getEncryptFlag(), 1)
            + padLeft(String.valueOf(header.getBodyLength()), 8)
            + padRight(header.getBodyChecksum(), 64)
            + padRight(header.getOriginalSenderType(), 1)
            + padRight(header.getOriginalReceiverType(), 1)
            + padRight(header.getReserve() == null ? "       " : header.getReserve(), 7)
            + padRight(header.getEndFlag(), 3);
    }

    /**
     * 计算报文体 SHA-256 十六进制摘要，用于定长头的完整性校验。
     *
     * <p>实现要点：对完整正文字节计算 SHA-256，并转换为小写十六进制摘要。
     *
     * <p>失败语义：长度、摘要、XSD 或 XML 安全错误会抛出 ProtocolException。
     *
     * @param body 待解析或组装的 XML/报文正文字节。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String sha256(byte[] body) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(body);
            StringBuilder result = new StringBuilder(hash.length * 2);
            // 每个字节固定输出两位小写十六进制，保证摘要始终是 64 个字符。
            for (byte value : hash) {
                result.append(String.format("%02x", value));
            }
            return result.toString();
        } catch (Exception exception) {
            throw new ProtocolException("SHA256_FAILED", "计算报文体摘要失败", exception);
        }
    }

    /**
     * 仅解析 191 字节传输头字段，不校验正文长度或摘要，供无状态报文体检工具使用。
     *
     * @param payload 至少包含 191 字节头部的传输报文字节。
     *
     * @return 解析后的传输报文头对象。
     */
    public TransportHeader parseHeaderOnly(byte[] payload) {
        if (payload == null || payload.length < HEADER_LENGTH) {
            throw new ProtocolException("HEADER_TOO_SHORT", "报文长度不足 191 字节");
        }
        String headerText = new String(
            Arrays.copyOfRange(payload, 0, HEADER_LENGTH),
            StandardCharsets.US_ASCII
        );
        return parseHeader(headerText);
    }

    /**
     * 按 191 字节固定位置切分传输头字段，并解析方向、报文编号、参与机构和时间。
     *
     * <p>实现要点：先按协议位置读取固定字段，再解析日期、时间、方向、参与类型和正文摘要。
     *
     * <p>失败语义：长度、摘要、XSD 或 XML 安全错误会抛出 ProtocolException。
     *
     * @param headerText 完整 191 字节传输头文本。
     *
     * @return 返回已补齐时间、方向和关联信息的传输报文头。
     */
    private TransportHeader parseHeader(String headerText) {
        // 起止标志是定长头边界锚点；任一不匹配都说明报文字节布局不可信。
        if (!"{H:".equals(slice(headerText, 0, 3))) {
            throw new ProtocolException("HEADER_BEGIN_INVALID", "报文头起始标识错误");
        }
        if (!"}\r\n".equals(slice(headerText, 188, 191))) {
            throw new ProtocolException("HEADER_END_INVALID", "报文头结束标识错误");
        }

        TransportHeader header = new TransportHeader();
        header.setBeginFlag(slice(headerText, 0, 3));
        header.setVersionId(trimRight(slice(headerText, 3, 6)));
        header.setSenderId(trimRight(slice(headerText, 6, 12)));
        header.setReceiverId(trimRight(slice(headerText, 12, 18)));
        header.setOriginalSender(trimRight(slice(headerText, 18, 24)));
        header.setOriginalReceiver(trimRight(slice(headerText, 24, 30)));
        try {
            // 日期、时间和正文长度是报文头解析的基础元数据，格式错误直接阻断。
            header.setOriginalSendDate(LocalDate.parse(slice(headerText, 30, 38), DATE_FORMAT));
            header.setOriginalSendTime(LocalTime.parse(slice(headerText, 38, 44), TIME_FORMAT));
            header.setBodyLength(Integer.parseInt(slice(headerText, 107, 115)));
        } catch (RuntimeException exception) {
            throw new ProtocolException("HEADER_FIELD_INVALID", "报文头日期、时间或正文长度格式错误", exception);
        }
        header.setMessageType(trimRight(slice(headerText, 44, 64)));
        header.setTransportMessageId(trimRight(slice(headerText, 64, 84)));
        header.setTransportReferenceId(trimRight(slice(headerText, 84, 104)));
        header.setDirection(trimRight(slice(headerText, 104, 105)));
        header.setPriority(trimRight(slice(headerText, 105, 106)));
        header.setEncryptFlag(trimRight(slice(headerText, 106, 107)));
        header.setBodyChecksum(trimRight(slice(headerText, 115, 179)));
        String originalSenderType = trimRight(slice(headerText, 179, 180));
        String originalReceiverType = trimRight(slice(headerText, 180, 181));
        // 参与者类型仅允许 0、1 或空格，防止未知机构语义进入主体门禁。
        validateParticipantType("OrigSenderTp", originalSenderType);
        validateParticipantType("OrigReceiveTp", originalReceiverType);
        header.setOriginalSenderType(originalSenderType);
        header.setOriginalReceiverType(originalReceiverType);
        header.setReserve(slice(headerText, 181, 188));
        header.setEndFlag(slice(headerText, 188, 191));
        return header;
    }

    /**
     * 按起止下标截取定长头部字段，并拒绝越界或不完整的传输头。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param value 待规范化、拼接或编码的输入值。
     * @param start 定长头字段起始下标，按 0 开始计算。
     * @param end 定长头字段结束下标，按左闭右开区间解释。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String slice(String value, int start, int end) {
        return value.substring(start, end);
    }

    /**
     * 按定长传输字段规则处理`Right`，确保长度、方向和空白字符满足协议要求。
     *
     * <p>实现要点：只处理定长字段本身，不改变字段业务含义；超长输入会按字段规则拒绝或截断。
     *
     * @param value 待规范化、拼接或编码的输入值。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String trimRight(String value) {
        return value == null ? null : value.replaceAll("\\s+$", "");
    }

    /**
     * 校验参与者类型字段属于协议允许的机构类型集合。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * <p>失败语义：长度、摘要、XSD 或 XML 安全错误会抛出 ProtocolException。
     *
     * @param fieldName field名称字符串值，具体格式由对应协议字段约束。
     * @param value 待规范化、拼接或编码的输入值。
     */
    private void validateParticipantType(String fieldName, String value) {
        if (!value.isEmpty() && !"0".equals(value) && !"1".equals(value)) {
            throw new ProtocolException(
                "HEADER_FIELD_INVALID",
                fieldName + " 只能是 0、1 或空格"
            );
        }
    }

    /**
     * 按定长传输字段规则处理`Right`，确保长度、方向和空白字符满足协议要求。
     *
     * <p>实现要点：只处理定长字段本身，不改变字段业务含义；超长输入会按字段规则拒绝或截断。
     *
     * <p>失败语义：长度、摘要、XSD 或 XML 安全错误会抛出 ProtocolException。
     *
     * @param value 待规范化、拼接或编码的输入值。
     * @param length 输出定长字段的总字符数。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String padRight(String value, int length) {
        String safe = value == null ? "" : value;
        // 定长字段超长不能静默截断，否则会破坏后续字段的固定偏移。
        if (safe.length() > length) {
            throw new ProtocolException("HEADER_FIELD_TOO_LONG", "报文头字段超过固定长度：" + safe);
        }
        StringBuilder builder = new StringBuilder(safe);
        while (builder.length() < length) {
            builder.append(' ');
        }
        return builder.toString();
    }

    /**
     * 按定长传输字段规则处理`Left`，确保长度、方向和空白字符满足协议要求。
     *
     * <p>实现要点：只处理定长字段本身，不改变字段业务含义；超长输入会按字段规则拒绝或截断。
     *
     * <p>失败语义：长度、摘要、XSD 或 XML 安全错误会抛出 ProtocolException。
     *
     * @param value 待规范化、拼接或编码的输入值。
     * @param length 输出定长字段的总字符数。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String padLeft(String value, int length) {
        // 数字字段左补 0，不能使用空格，否则正文长度解析会失败。
        if (value.length() > length) {
            throw new ProtocolException("HEADER_FIELD_TOO_LONG", "报文头数字字段超过固定长度：" + value);
        }
        StringBuilder builder = new StringBuilder();
        while (builder.length() < length - value.length()) {
            builder.append('0');
        }
        return builder.append(value).toString();
    }
}
