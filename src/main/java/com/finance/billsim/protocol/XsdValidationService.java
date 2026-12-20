package com.finance.billsim.protocol;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import javax.xml.XMLConstants;
import javax.xml.transform.stream.StreamSource;
import javax.xml.validation.Schema;
import javax.xml.validation.SchemaFactory;
import javax.xml.validation.Validator;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.xml.sax.SAXParseException;

/**
 * 按报文编号和方向执行严格 XSD 校验。
 *
 * <p><b>职责契约：</b>协议边界：字段解析和生成必须服从 191 字节传输头、方向 XSD、XML 安全限制和字段基数；本类不得绕过统一入站校验直接调用业务处理器。
 * <p><b>结构说明：</b>协议处理入口/辅助操作包括 `validate`；格式错误必须转换为统一协议异常。
 * <p><b>关键不变量：</b>长度、摘要、XSD、命名空间和外部实体限制必须先于业务字段使用。
 */
@Service
public class XsdValidationService {
    private final Map<String, Schema> schemaCache = new ConcurrentHashMap<String, Schema>();

    /**
     * 按报文编号和传输方向选择唯一 XSD 对 XML 正文字节执行强校验。XSD 缺失、Schema 编译错误或 XML 不满足字段/cardinality 约束时，消息都会在进入业务处理器前失败。
     *
     * <p>实现要点：先校验输入、业务主体、票据状态或权限，失败时停止处理。
     *
     * <p>失败语义：长度、摘要、XSD 或 XML 安全错误会抛出 ProtocolException。
     *
     * @param messageCode CPES 报文编号。
     * @param direction 报文方向，U 表示上行，D 表示下行。
     * @param xmlBody 待按目标 XSD 校验的 XML 报文字节。
     */
    public void validate(String messageCode, String direction, byte[] xmlBody) {
        if (!"U".equals(direction) && !"D".equals(direction)) {
            throw new ProtocolException("XSD_DIRECTION_INVALID", "报文方向必须为 U 或 D");
        }
        // 方向决定唯一 Schema，禁止上下行结构不匹配时回退到另一方向。
        String schemaPath = resolveSchemaPath(messageCode, direction);
        // Schema 编译成本较高，按“方向 + 报文编号”缓存，避免每条报文重复解析 XSD。
        Schema schema = schemaCache.computeIfAbsent(schemaPath, this::loadSchema);
        List<String> errors = new ArrayList<String>();
        try {
            Validator validator = schema.newValidator();
            // 校验阶段同样禁止访问外部 DTD/Schema，防止 XSD 校验被利用读取本地或网络资源。
            validator.setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            validator.setProperty(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            validator.setErrorHandler(new CollectingErrorHandler(errors));
            validator.validate(new StreamSource(new ByteArrayInputStream(xmlBody)));
        } catch (SAXParseException exception) {
            errors.add(format(exception));
        } catch (Exception exception) {
            throw new ProtocolException("XSD_VALIDATION_ERROR", "XSD 校验执行失败", exception);
        }
        if (!errors.isEmpty()) {
            // 一次性汇总所有 Schema 违反项，便于调用方定位字段、基数和枚举问题。
            throw new ProtocolException(
                "XSD_VALIDATION_FAILED",
                "报文不符合 " + messageCode + " XSD：" + String.join("; ", errors)
            );
        }
    }

    /**
     * 判断指定报文编号和方向是否存在对应的 XSD 校验文件。
     *
     * @param messageCode CPES 报文编号。
     * @param direction 报文方向，U 表示上行，D 表示下行。
     *
     * @return 存在对应 XSD 返回 true，否则返回 false。
     */
    public boolean hasSchema(String messageCode, String direction) {
        if (messageCode == null || messageCode.trim().isEmpty()) {
            return false;
        }
        if (!"U".equals(direction) && !"D".equals(direction)) {
            return false;
        }
        String schemaPath = ("U".equals(direction) ? "up" : "down")
            + "/"
            + messageCode.trim()
            + ".xsd";
        return new ClassPathResource("xsd/" + schemaPath).exists();
    }

    /**
     * 执行无状态 XSD 详细校验，返回全部结构化行列报错列表而不抛出校验失败异常。
     *
     * <p>实现要点：复用已编译的 {@code schemaCache} 与安全属性，供 IDE 插件实时预检精准标红行列位置。
     *
     * @param messageCode CPES 报文编号。
     * @param direction 报文方向，U 表示上行，D 表示下行。
     * @param xmlBody 待校验的 XML 报文字节。
     *
     * @return 结构化校验问题列表；空列表表示完全通过 XSD 校验。
     */
    public List<XsdValidationIssue> validateDetailed(
        String messageCode,
        String direction,
        byte[] xmlBody
    ) {
        if (!"U".equals(direction) && !"D".equals(direction)) {
            throw new ProtocolException("XSD_DIRECTION_INVALID", "报文方向必须为 U 或 D");
        }
        String schemaPath = resolveSchemaPath(messageCode, direction);
        Schema schema = schemaCache.computeIfAbsent(schemaPath, this::loadSchema);
        List<XsdValidationIssue> issues = new ArrayList<XsdValidationIssue>();
        try {
            Validator validator = schema.newValidator();
            validator.setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            validator.setProperty(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            validator.setErrorHandler(new DetailedErrorHandler(issues));
            validator.validate(new StreamSource(new ByteArrayInputStream(xmlBody)));
        } catch (SAXParseException exception) {
            issues.add(new XsdValidationIssue(
                "FATAL",
                exception.getLineNumber(),
                exception.getColumnNumber(),
                exception.getMessage()
            ));
        } catch (Exception exception) {
            throw new ProtocolException("XSD_VALIDATION_ERROR", "XSD 校验执行失败", exception);
        }
        return issues;
    }

    /**
     * 根据报文方向选择 up/down 目录，并确认对应报文编号的 XSD 存在于类路径。
     *
     * <p>实现要点：根据报文方向选择 up/down 目录，并确认对应报文编号的 XSD 存在于类路径。
     *
     * <p>失败语义：长度、摘要、XSD 或 XML 安全错误会抛出 ProtocolException。
     *
     * @param messageCode CPES 报文编号。
     * @param direction 报文方向，U 表示上行，D 表示下行。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String resolveSchemaPath(String messageCode, String direction) {
        String schemaPath = ("U".equals(direction) ? "up" : "down")
            + "/"
            + messageCode
            + ".xsd";
        if (new ClassPathResource("xsd/" + schemaPath).exists()) {
            return schemaPath;
        }
        throw new ProtocolException(
            "XSD_NOT_FOUND",
            "未找到方向 " + direction + " 对应的报文 Schema：" + messageCode
        );
    }

    /**
     * 读取并编译指定 XSD，禁用外部 DTD 和外部 Schema；编译结果由调用方缓存。
     *
     * <p>实现要点：读取并编译指定 XSD，禁用外部 DTD 和外部 Schema；编译结果由调用方缓存。
     *
     * <p>失败语义：长度、摘要、XSD 或 XML 安全错误会抛出 ProtocolException。
     *
     * @param path 相对于类路径 `xsd/` 目录的 Schema 路径。
     *
     * @return 返回已编译且可复用的 XSD Schema 实例。
     */
    private Schema loadSchema(String path) {
        try {
            SchemaFactory factory = SchemaFactory.newInstance(XMLConstants.W3C_XML_SCHEMA_NS_URI);
            // 自定义 Schema 只能使用项目类路径内的定义，不能解析任意外部引用。
            factory.setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setProperty(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            try (InputStream input = new ClassPathResource("xsd/" + path).getInputStream()) {
                return factory.newSchema(new StreamSource(input));
            }
        } catch (Exception exception) {
            throw new ProtocolException("XSD_LOAD_FAILED", "加载 XSD 失败：" + path, exception);
        }
    }

    /**
     * 把 SAX 校验异常的定位坐标和说明格式化为可诊断错误文本。
     *
     * <p>实现要点：把 SAX 校验异常的行号、列号和说明格式化为可诊断文本。
     *
     * @param exception 待转换为 HTTP 错误响应的异常。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String format(SAXParseException exception) {
        return "line " + exception.getLineNumber() + ", column " + exception.getColumnNumber()
            + ": " + exception.getMessage();
    }

    /**
     * `XsdValidationService` 的内嵌 `CollectingErrorHandler` 类型，用于把相关配置、请求或结果字段组织在所属类型的作用域内。
     *
     * <p><b>职责契约：</b>协议边界：字段解析和生成必须服从 191 字节传输头、方向 XSD、XML 安全限制和字段基数；本类不得绕过统一入站校验直接调用业务处理器。
     * <p><b>结构说明：</b>协议处理入口/辅助操作包括 协议字段；格式错误必须转换为统一协议异常。
     * <p><b>关键不变量：</b>长度、摘要、XSD、命名空间和外部实体限制必须先于业务字段使用。
     */
    private class CollectingErrorHandler implements org.xml.sax.ErrorHandler {
        private final List<String> errors;

        /**
         * 构造嵌套类型 `CollectingErrorHandler`，初始化其校验状态或业务字段。
         *
         * <p>实现要点：构造 XSD 错误收集器，把校验器回调写入同一次校验的错误列表。
         *
         * @param errors 本轮验证中收集到的错误文本列表，最终用于汇总协议异常。
         */
        private CollectingErrorHandler(List<String> errors) {
            this.errors = errors;
        }

        /**
         * 收集 XSD 校验阶段的警告或错误，并保留行号、列号和可读错误信息。
         *
         * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
         *
         * @param exception 待转换为 HTTP 错误响应的异常。
         */
        @Override
        public void warning(SAXParseException exception) {
            errors.add(format(exception));
        }

        /**
         * 收集 XSD 校验阶段的警告或错误，并保留行号、列号和可读错误信息。
         *
         * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
         *
         * @param exception 待转换为 HTTP 错误响应的异常。
         */
        @Override
        public void error(SAXParseException exception) {
            errors.add(format(exception));
        }

        /**
         * 收集 XSD 校验阶段的警告或错误，并保留行号、列号和可读错误信息。
         *
         * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
         *
         * @param exception 待转换为 HTTP 错误响应的异常。
         */
        @Override
        public void fatalError(SAXParseException exception) {
            // fatalError 也必须收集后统一抛出，避免 SAX 默认直接中断并丢失前序错误上下文。
            errors.add(format(exception));
        }
    }

    /**
     * 结构化 XSD 校验问题，保留严重级别、行号、列号与原始报错文案。
     */
    public static final class XsdValidationIssue {
        private final String severity;
        private final int line;
        private final int column;
        private final String message;

        /**
         * 构造一条结构化 XSD 校验问题。
         *
         * @param severity 严重级别（WARNING / ERROR / FATAL）。
         * @param line 报错行号（从 1 开始，未知时为 -1）。
         * @param column 报错列号（从 1 开始，未知时为 -1）。
         * @param message SAX 校验器原始错误说明。
         */
        public XsdValidationIssue(String severity, int line, int column, String message) {
            this.severity = severity;
            this.line = line;
            this.column = column;
            this.message = message;
        }

        /** @return 严重级别。 */
        public String getSeverity() {
            return severity;
        }

        /** @return 报错行号。 */
        public int getLine() {
            return line;
        }

        /** @return 报错列号。 */
        public int getColumn() {
            return column;
        }

        /** @return 报错说明。 */
        public String getMessage() {
            return message;
        }
    }

    private static final class DetailedErrorHandler implements org.xml.sax.ErrorHandler {
        private final List<XsdValidationIssue> issues;

        private DetailedErrorHandler(List<XsdValidationIssue> issues) {
            this.issues = issues;
        }

        @Override
        public void warning(SAXParseException exception) {
            issues.add(new XsdValidationIssue(
                "WARNING",
                exception.getLineNumber(),
                exception.getColumnNumber(),
                exception.getMessage()
            ));
        }

        @Override
        public void error(SAXParseException exception) {
            issues.add(new XsdValidationIssue(
                "ERROR",
                exception.getLineNumber(),
                exception.getColumnNumber(),
                exception.getMessage()
            ));
        }

        @Override
        public void fatalError(SAXParseException exception) {
            issues.add(new XsdValidationIssue(
                "FATAL",
                exception.getLineNumber(),
                exception.getColumnNumber(),
                exception.getMessage()
            ));
        }
    }
}
