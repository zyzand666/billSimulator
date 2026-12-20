package com.finance.billsim.protocol;

import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/**
 * CPES 标准 XML 报文声明常量、补齐与严格首部校验工具。
 *
 * <p><b>职责契约：</b>协议边界：依据《中国票据业务系统直连接口规范（概述分册）》V1.4 第 2.1 节
 * （报文结构）与第 2.5.2 节（UTF-8 的 BOM 问题），标准 XML 报文体不得包含 UTF-8 BOM、首位字符
 * 不允许出现空格等空白字符，且必须以 {@code <?xml version="1.0" encoding="UTF-8"?>} 开始。
 * <p><b>结构说明：</b>对外提供 {@link #UTF8_XML_DECLARATION}、{@link #ensureDeclaration(String)}
 * 与 {@link #validateProlog(byte[])}，分别供报文生成器和入站协议解析器复用。
 * <p><b>关键不变量：</b>不修改 {@code <MainBody>} 内部内容，因此不影响 SM2 裸签或 PKCS#7 签名覆盖范围。
 */
public final class XmlDeclarations {
    /** CPES 概述分册规定的标准 UTF-8 XML 报文声明。 */
    public static final String UTF8_XML_DECLARATION =
        "<?xml version=\"1.0\" encoding=\"UTF-8\"?>";

    /**
     * 合法 XML 声明首部匹配：首位无空白、version="1.0"、encoding="UTF-8"（大小写不敏感，允许可选 standalone）。
     */
    private static final Pattern VALID_XML_DECLARATION = Pattern.compile(
        "^<\\?xml\\s+version\\s*=\\s*[\"']1\\.0[\"']\\s+encoding\\s*=\\s*[\"'](?i:UTF-8)[\"']"
            + "(?:\\s+standalone\\s*=\\s*[\"'](?:yes|no)[\"'])?\\s*\\?>"
    );

    private XmlDeclarations() {
    }

    /**
     * 为模拟器生成的 XML 报文体补齐标准 UTF-8 XML 声明（幂等）。
     *
     * <p>实现要点：若输入已以 {@code <?xml} 开头则直接返回原文本，否则在其头部拼接
     * {@link #UTF8_XML_DECLARATION}，避免重复叠加声明。
     *
     * @param xml 已构造的 XML 报文体文本。
     *
     * @return 返回以标准 XML 声明开头的报文体文本；输入为空时原样返回。
     */
    public static String ensureDeclaration(String xml) {
        if (xml == null || xml.isEmpty()) {
            return xml;
        }
        if (xml.startsWith("<?xml")) {
            return xml;
        }
        return UTF8_XML_DECLARATION + xml;
    }

    /**
     * 严格校验 XML 报文字节首部是否符合概述分册要求：非空、无 UTF-8 BOM、首位无空白字符、
     * 且以 UTF-8 编码的 XML 1.0 声明开始。
     *
     * <p>失败语义：不满足任何一项约束时抛出带 {@code XML_*} 错误码的 {@link ProtocolException}，
     * 以便协议失败留痕归类到 {@code XML} 阶段。
     *
     * @param body 待校验的 XML 报文体字节数组。
     */
    public static void validateProlog(byte[] body) {
        if (body == null || body.length == 0) {
            throw new ProtocolException("XML_EMPTY", "报文体为空");
        }
        if (body.length >= 3
            && (body[0] & 0xff) == 0xef
            && (body[1] & 0xff) == 0xbb
            && (body[2] & 0xff) == 0xbf) {
            throw new ProtocolException("XML_BOM_INVALID", "报文不得包含 UTF-8 BOM");
        }
        String xml = new String(body, StandardCharsets.UTF_8);
        if (!xml.isEmpty()) {
            char first = xml.charAt(0);
            if (Character.isWhitespace(first) || Character.isSpaceChar(first)) {
                throw new ProtocolException(
                    "XML_LEADING_WHITESPACE_INVALID",
                    "标准 XML 报文首位字符不允许出现空格等空白字符，应以 "
                        + UTF8_XML_DECLARATION + " 开始"
                );
            }
        }
        if (!xml.startsWith("<?xml")) {
            throw new ProtocolException(
                "XML_DECLARATION_REQUIRED",
                "标准 XML 报文必须以 " + UTF8_XML_DECLARATION + " 开始"
            );
        }
        if (!VALID_XML_DECLARATION.matcher(xml).find()) {
            throw new ProtocolException(
                "XML_DECLARATION_INVALID",
                "XML 报文声明不合规，必须以 UTF-8 编码的 1.0 声明开始："
                    + UTF8_XML_DECLARATION
            );
        }
    }
}
