package com.finance.billsim.service;

import com.finance.billsim.domain.GeneratedFileContent;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import lombok.Getter;

/**
 * CPES 日终文本文件和简单 TAR 包的确定性编码工具。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `MESSAGE_TIME`、`safe`、`hex`、`put`；主要入口包括 `encodeRows`、`encodeRows`、`splitFields`、`formatMessageTime`、`amount`、`range`、`sha256`、`tar`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
public final class BatchFileCodec {
    public static final char FIELD_SEPARATOR = '\u001b';
    public static final String RECORD_SEPARATOR = "\r\n";
    private static final DateTimeFormatter MESSAGE_TIME =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS");

    /**
     * 创建 `BatchFileCodec` 实例；当前构造器没有运行期依赖，需结合类职责使用。
     *
     * <p>实现要点：执行无依赖的对象初始化；方法体为空时不产生状态、数据库或网络副作用。
     */
    private BatchFileCodec() {
    }

    /**
     * 按协议顺序组装`Rows`，保证字段类型和定长格式正确。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * @param rows 待处理的集合。
     *
     * @return 返回 `GeneratedFileContent` 类型的处理结果。
     */
    public static GeneratedFileContent encodeRows(List<List<String>> rows) {
        return encodeRows(rows, BigDecimal.ZERO);
    }

    /**
     * 按协议顺序组装`Rows`，保证字段类型和定长格式正确。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * @param rows 待处理的集合。
     * @param totalAmount total金额，必须保持金融精度。
     *
     * @return 返回 `GeneratedFileContent` 类型的处理结果。
     */
    public static GeneratedFileContent encodeRows(
        List<List<String>> rows,
        BigDecimal totalAmount
    ) {
        StringBuilder content = new StringBuilder();
        for (List<String> row : rows) {
            for (int index = 0; index < row.size(); index++) {
                if (index > 0) {
                    content.append(FIELD_SEPARATOR);
                }
                content.append(safe(row.get(index)));
            }
            content.append(RECORD_SEPARATOR);
        }
        return new GeneratedFileContent(
            content.toString().getBytes(StandardCharsets.UTF_8),
            rows.size(),
            totalAmount == null ? BigDecimal.ZERO : totalAmount
        );
    }

    /**
     * 按业务不变量处理`splitFields`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param line line字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回 `String[]` 类型的处理结果。
     */
    public static String[] splitFields(String line) {
        return line.split(String.valueOf(FIELD_SEPARATOR), -1);
    }

    /**
     * 按业务不变量处理`formatMessageTime`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param value 待规范化、拼接或编码的输入值。
     *
     * @return 返回规范化后的字符串结果。
     */
    public static String formatMessageTime(LocalDateTime value) {
        return value == null ? "" : MESSAGE_TIME.format(value);
    }

    /**
     * 计算或汇总`amount`，使用项目约定的金额、比例和计息精度。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * @param value 待规范化、拼接或编码的输入值。
     *
     * @return 返回规范化后的字符串结果。
     */
    public static String amount(BigDecimal value) {
        return value == null
            ? "0.00"
            : value.setScale(2, BigDecimal.ROUND_HALF_UP).toPlainString();
    }

    /**
     * 计算或汇总`range`，使用项目约定的金额、比例和计息精度。
     *
     * <p>实现要点：直接执行精确计算并返回结果，不产生持久化副作用。
     *
     * @param start 定长字段或子字符串的起始下标，按 0 开始计算。
     * @param end 子票区间的结束序号。
     *
     * @return 返回规范化后的字符串结果。
     */
    public static String range(Long start, Long end) {
        return String.format("%012d,%012d", start == null ? 0 : start, end == null ? 0 : end);
    }

    /**
     * 计算报文体 SHA-256 十六进制摘要，用于定长头的完整性校验。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param content 上游补充或维护报文的 XML 正文。
     *
     * @return 返回规范化后的字符串结果。
     */
    public static String sha256(byte[] content) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return hex(digest.digest(content));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 unavailable", exception);
        }
    }

    /**
     * 按业务不变量处理`tar`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param innerFileName innerfile名称字符串值，具体格式由对应协议字段约束。
     * @param content 上游补充或维护报文的 XML 正文。
     *
     * @return 返回按传输协议组装的完整报文字节，包含定长头和 XML 正文。
     */
    public static byte[] tar(String innerFileName, byte[] content) {
        try {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] header = new byte[512];
            put(header, 0, 100, innerFileName);
            put(header, 100, 8, "0000644\0");
            put(header, 108, 8, "0000000\0");
            put(header, 116, 8, "0000000\0");
            put(header, 124, 12, String.format("%011o\0", content.length));
            put(header, 136, 12, "00000000000\0");
            for (int index = 148; index < 156; index++) {
                header[index] = ' ';
            }
            header[156] = '0';
            put(header, 257, 6, "ustar\0");
            put(header, 263, 2, "00");
            int checksum = 0;
            for (byte value : header) {
                checksum += value & 0xFF;
            }
            put(header, 148, 8, String.format("%06o\0 ", checksum));
            output.write(header);
            output.write(content);
            int padding = (512 - (content.length % 512)) % 512;
            output.write(new byte[padding]);
            output.write(new byte[1024]);
            return output.toByteArray();
        } catch (java.io.IOException exception) {
            throw new IllegalStateException("Unable to create TAR content", exception);
        }
    }

    /**
     * 按业务不变量处理`randomTransferToken`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @return 返回规范化后的字符串结果。
     */
    public static String randomTransferToken() {
        byte[] random = new byte[16];
        new java.security.SecureRandom().nextBytes(random);
        return hex(random);
    }

    /**
     * 确定安全的规范值，处理空值、优先级或匹配关系。
     *
     * <p>实现要点：对输入做纯转换、比较或空值保护，不访问数据库，也不改变业务状态。
     *
     * @param value 待规范化、拼接或编码的输入值。
     *
     * @return 返回规范化后的字符串结果。
     */
    private static String safe(String value) {
        if (value == null) {
            return "";
        }
        return value.replace(String.valueOf(FIELD_SEPARATOR), "")
            .replace("\r", "")
            .replace("\n", "");
    }

    /**
     * 按业务不变量处理`hex`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param bytes bytes对象，类型为 `byte[]`，作为“hex”处理的输入。
     *
     * @return 返回规范化后的字符串结果。
     */
    private static String hex(byte[] bytes) {
        StringBuilder result = new StringBuilder(bytes.length * 2);
        for (byte value : bytes) {
            result.append(String.format("%02x", value & 0xFF));
        }
        return result.toString();
    }

    /**
     * 按业务不变量处理`put`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param target target对象，类型为 `byte[]`，作为“put”处理的输入。
     * @param offset 分页查询的 SQL 行偏移量。
     * @param length 协议字段或输出缓冲区要求的固定长度。
     * @param value 待规范化、拼接或编码的输入值。
     */
    private static void put(byte[] target, int offset, int length, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.US_ASCII);
        for (int index = 0; index < Math.min(length, bytes.length); index++) {
            target[offset + index] = bytes[index];
        }
    }
}
