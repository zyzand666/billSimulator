package com.finance.billsim.service;

import com.finance.billsim.protocol.ProtocolException;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.protocol.TransportHeaderCodec;
import com.finance.billsim.protocol.XmlDeclarations;
import com.finance.billsim.protocol.XsdValidationService;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/**
 * 面向 IntelliJ IDEA 插件的无状态 XML XSD 预检与 191 字节报头体检服务（F-03）。
 *
 * <p><b>职责契约：</b>严格复用 {@link TransportHeaderCodec}、{@link XmlDeclarations} 与
 * {@link XsdValidationService} 的权威规则；执行过程零落库、零消耗流水号、零触发业务副作用。
 * <p><b>结构说明：</b>同时兼容纯 XML 片段与完整 `191B Header + XML` 载荷，自动检测 UTF-8 BOM、
 * 前导空白、XML 声明、精确 UTF-8 字节长、SHA-256 摘要以及 W3C XSD 全部行列违规。
 * <p><b>关键不变量：</b>不向对方方向回退 XSD；校验结果必须清晰区分 HEADER / PROLOG / XSD 三个阶段。
 */
@Service
public class IdeXmlPrecheckService {
    private static final Pattern MESG_TYPE_TAG = Pattern.compile(
        "<(?:MesgType|MsgTp|OrgnlMsgTp)>\\s*([^<\\s]+)\\s*</(?:MesgType|MsgTp|OrgnlMsgTp)>"
    );

    private final TransportHeaderCodec headerCodec;
    private final XsdValidationService xsdValidationService;
    private final IdeDictionaryAndSampleService dictionaryService;

    /**
     * 构造无状态报文预检服务。
     *
     * @param headerCodec 191 字节传输头编解码器。
     * @param xsdValidationService XSD 校验服务。
     * @param dictionaryService 报文号归一化与词典服务。
     */
    public IdeXmlPrecheckService(
        TransportHeaderCodec headerCodec,
        XsdValidationService xsdValidationService,
        IdeDictionaryAndSampleService dictionaryService
    ) {
        this.headerCodec = headerCodec;
        this.xsdValidationService = xsdValidationService;
        this.dictionaryService = dictionaryService;
    }

    /**
     * 对输入 XML 或完整 191 字节传输报文执行无状态全面体检。
     *
     * @param payload 待体检文本（纯 XML 或 191B 报头 + XML）。
     * @param rawBase64 可选的原始载荷 Base64（需要精确检测 UTF-8 BOM 字节时可传）。
     * @param requestedMessageCode 可选的 CPES 报文号（支持宽容写法如 nes006）。
     * @param requestedDirection 可选的方向（U 或 D）。
     *
     * @return 结构化体检结果，包含报头字段、长度摘要、首部规范状态与全部问题列表。
     */
    public Map<String, Object> precheck(
        String payload,
        String rawBase64,
        String requestedMessageCode,
        String requestedDirection
    ) {
        List<Map<String, Object>> issues = new ArrayList<Map<String, Object>>();
        byte[] rawBytes = resolvePayloadBytes(payload, rawBase64, issues);

        boolean hasTransportHeader = false;
        TransportHeader parsedHeader = null;
        byte[] bodyBytes = rawBytes;

        if (rawBytes.length >= 3
            && rawBytes[0] == '{'
            && rawBytes[1] == 'H'
            && rawBytes[2] == ':') {
            hasTransportHeader = true;
            if (rawBytes.length < TransportHeaderCodec.HEADER_LENGTH) {
                issues.add(issue(
                    "HEADER",
                    "ERROR",
                    "HEADER_TOO_SHORT",
                    1,
                    1,
                    "检测到 {H: 报头起始标识，但总长度仅 " + rawBytes.length + " 字节，不足 191 字节"
                ));
                bodyBytes = new byte[0];
            } else {
                try {
                    parsedHeader = headerCodec.parseHeaderOnly(rawBytes);
                } catch (ProtocolException exception) {
                    issues.add(issue(
                        "HEADER",
                        "ERROR",
                        exception.getCode(),
                        1,
                        1,
                        exception.getMessage()
                    ));
                }
                bodyBytes = Arrays.copyOfRange(
                    rawBytes,
                    TransportHeaderCodec.HEADER_LENGTH,
                    rawBytes.length
                );
            }
        }

        String actualSha256 = bodyBytes.length == 0 ? "" : headerCodec.sha256(bodyBytes);
        byte[] compactBytes = compactWhitespace(bodyBytes);
        String compactSha256 = compactBytes.length == 0 ? "" : headerCodec.sha256(compactBytes);

        if (parsedHeader != null) {
            if (bodyBytes.length != parsedHeader.getBodyLength()) {
                String hint = compactBytes.length == parsedHeader.getBodyLength()
                    ? "（去除格式化空白后为 " + compactBytes.length + " 字节，与报头一致）"
                    : "（去除格式化空白后为 " + compactBytes.length + " 字节）";
                issues.add(issue(
                    "HEADER",
                    "ERROR",
                    "BODY_LENGTH_MISMATCH",
                    1,
                    108,
                    "191B 报头声明正文 " + parsedHeader.getBodyLength()
                        + " 字节，实际正文为 " + bodyBytes.length + " 字节" + hint
                ));
            }
            if (!actualSha256.equalsIgnoreCase(parsedHeader.getBodyChecksum())) {
                String hint = compactSha256.equalsIgnoreCase(parsedHeader.getBodyChecksum())
                    ? "（去除格式化空白后的 SHA-256 匹配）"
                    : "";
                issues.add(issue(
                    "HEADER",
                    "ERROR",
                    "BODY_CHECKSUM_MISMATCH",
                    1,
                    116,
                    "191B 报头声明 SHA-256 与实际报文体不一致" + hint
                ));
            }
        }

        boolean prologValid = checkProlog(bodyBytes, issues);

        String resolvedMessageCode = resolveMessageCode(
            requestedMessageCode,
            parsedHeader,
            bodyBytes
        );
        String resolvedDirection = resolveDirection(
            requestedDirection,
            parsedHeader,
            resolvedMessageCode
        );

        String schemaPath = "";
        boolean xsdChecked = false;
        if (resolvedMessageCode == null || resolvedMessageCode.isEmpty()) {
            issues.add(issue(
                "XSD",
                "WARN",
                "MESSAGE_CODE_UNSPECIFIED",
                1,
                1,
                "未能从输入或报头自动识别 CPES 报文号，请在预检框中指定报文号（如 NES.006.001 / nes006）"
            ));
        } else if (resolvedDirection == null || resolvedDirection.isEmpty()) {
            issues.add(issue(
                "XSD",
                "ERROR",
                "XSD_NOT_FOUND",
                1,
                1,
                "未找到报文 " + resolvedMessageCode + " 对应的上行或下行 XSD Schema"
            ));
        } else if (!xsdValidationService.hasSchema(resolvedMessageCode, resolvedDirection)) {
            issues.add(issue(
                "XSD",
                "ERROR",
                "XSD_NOT_FOUND",
                1,
                1,
                "未找到方向 " + resolvedDirection + " 对应的报文 Schema：" + resolvedMessageCode
            ));
        } else if (bodyBytes.length > 0) {
            schemaPath = ("U".equals(resolvedDirection) ? "up/" : "down/")
                + resolvedMessageCode + ".xsd";
            xsdChecked = true;
            byte[] bytesForXsd = stripUtf8BomIfPresent(bodyBytes);
            try {
                List<XsdValidationService.XsdValidationIssue> xsdIssues =
                    xsdValidationService.validateDetailed(
                        resolvedMessageCode,
                        resolvedDirection,
                        bytesForXsd
                    );
                for (XsdValidationService.XsdValidationIssue item : xsdIssues) {
                    issues.add(issue(
                        "XSD",
                        item.getSeverity(),
                        "XSD_VALIDATION_FAILED",
                        item.getLine(),
                        item.getColumn(),
                        item.getMessage()
                    ));
                }
            } catch (ProtocolException exception) {
                issues.add(issue(
                    "XSD",
                    "ERROR",
                    exception.getCode(),
                    1,
                    1,
                    exception.getMessage()
                ));
            }
        }

        boolean valid = xsdChecked && issues.stream().noneMatch(
            item -> !"WARNING".equals(item.get("severity"))
        );

        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("valid", valid);
        result.put("prologValid", prologValid);
        result.put("xsdChecked", xsdChecked);
        result.put("messageCode", resolvedMessageCode == null ? "" : resolvedMessageCode);
        result.put("direction", resolvedDirection == null ? "" : resolvedDirection);
        result.put("schemaPath", schemaPath);
        result.put("hasTransportHeader", hasTransportHeader);
        result.put("header", toHeaderMap(parsedHeader));
        result.put("utf8ByteLength", bodyBytes.length);
        result.put("compactUtf8ByteLength", compactBytes.length);
        result.put("sha256", actualSha256);
        result.put("compactSha256", compactSha256);
        result.put("issueCount", issues.size());
        result.put("issues", issues);
        return result;
    }

    private byte[] resolvePayloadBytes(
        String payload,
        String rawBase64,
        List<Map<String, Object>> issues
    ) {
        if (rawBase64 != null && !rawBase64.trim().isEmpty()) {
            try {
                return Base64.getDecoder().decode(rawBase64.trim());
            } catch (IllegalArgumentException exception) {
                issues.add(issue(
                    "INPUT",
                    "ERROR",
                    "RAW_BASE64_INVALID",
                    1,
                    1,
                    "rawBase64 解码失败：" + exception.getMessage()
                ));
                return new byte[0];
            }
        }
        if (payload == null) {
            return new byte[0];
        }
        return payload.getBytes(StandardCharsets.UTF_8);
    }

    private boolean checkProlog(byte[] bodyBytes, List<Map<String, Object>> issues) {
        if (bodyBytes.length == 0) {
            issues.add(issue("PROLOG", "ERROR", "XML_EMPTY", 1, 1, "报文体为空"));
            return false;
        }
        boolean ok = true;
        if (hasUtf8Bom(bodyBytes)) {
            issues.add(issue(
                "PROLOG",
                "ERROR",
                "XML_BOM_INVALID",
                1,
                1,
                "报文包含 UTF-8 BOM（0xEF 0xBB 0xBF），CPES 概述分册 §2.5.2 严禁包含 BOM"
            ));
            ok = false;
        }
        byte[] withoutBom = stripUtf8BomIfPresent(bodyBytes);
        try {
            XmlDeclarations.validateProlog(withoutBom);
        } catch (ProtocolException exception) {
            issues.add(issue(
                "PROLOG",
                "ERROR",
                exception.getCode(),
                1,
                1,
                exception.getMessage()
            ));
            ok = false;
        }
        return ok;
    }

    private String resolveMessageCode(
        String requestedMessageCode,
        TransportHeader header,
        byte[] bodyBytes
    ) {
        if (requestedMessageCode != null && !requestedMessageCode.trim().isEmpty()) {
            return dictionaryService.normalizeMessageCode(requestedMessageCode);
        }
        if (header != null && header.getMessageType() != null && !header.getMessageType().trim().isEmpty()) {
            return dictionaryService.normalizeMessageCode(header.getMessageType());
        }
        if (bodyBytes.length > 0) {
            String xml = new String(stripUtf8BomIfPresent(bodyBytes), StandardCharsets.UTF_8);
            Matcher matcher = MESG_TYPE_TAG.matcher(xml);
            if (matcher.find()) {
                return dictionaryService.normalizeMessageCode(matcher.group(1));
            }
        }
        return "";
    }

    private String resolveDirection(
        String requestedDirection,
        TransportHeader header,
        String messageCode
    ) {
        if (requestedDirection != null && !requestedDirection.trim().isEmpty()) {
            String upper = requestedDirection.trim().toUpperCase();
            if ("U".equals(upper) || "UP".equals(upper)) {
                return "U";
            }
            if ("D".equals(upper) || "DOWN".equals(upper)) {
                return "D";
            }
            return upper;
        }
        if (header != null && header.getDirection() != null && !header.getDirection().trim().isEmpty()) {
            return header.getDirection().trim().toUpperCase();
        }
        if (messageCode != null && !messageCode.isEmpty()) {
            boolean hasUp = xsdValidationService.hasSchema(messageCode, "U");
            boolean hasDown = xsdValidationService.hasSchema(messageCode, "D");
            if (hasUp && !hasDown) {
                return "U";
            }
            if (hasDown && !hasUp) {
                return "D";
            }
            if (hasUp) {
                return "U";
            }
        }
        return "";
    }

    private boolean hasUtf8Bom(byte[] bytes) {
        return bytes.length >= 3
            && (bytes[0] & 0xff) == 0xef
            && (bytes[1] & 0xff) == 0xbb
            && (bytes[2] & 0xff) == 0xbf;
    }

    private byte[] stripUtf8BomIfPresent(byte[] bytes) {
        if (hasUtf8Bom(bytes)) {
            return Arrays.copyOfRange(bytes, 3, bytes.length);
        }
        return bytes;
    }

    private byte[] compactWhitespace(byte[] body) {
        if (body.length == 0) {
            return body;
        }
        String xml = new String(stripUtf8BomIfPresent(body), StandardCharsets.UTF_8);
        String compact = xml.replaceFirst("\\s+$", "")
            .replaceFirst("(?s)^(<\\?xml[^>]*\\?>)\\s+", "$1")
            .replaceAll(">[\\t\\r\\n ]+<", "><");
        return compact.getBytes(StandardCharsets.UTF_8);
    }

    private Map<String, Object> toHeaderMap(TransportHeader header) {
        if (header == null) {
            return null;
        }
        Map<String, Object> map = new LinkedHashMap<String, Object>();
        map.put("versionId", header.getVersionId());
        map.put("senderId", header.getSenderId());
        map.put("receiverId", header.getReceiverId());
        map.put("originalSender", header.getOriginalSender());
        map.put("originalReceiver", header.getOriginalReceiver());
        map.put("originalSendDate", header.getOriginalSendDate() == null ? "" : header.getOriginalSendDate().toString());
        map.put("originalSendTime", header.getOriginalSendTime() == null ? "" : header.getOriginalSendTime().toString());
        map.put("messageType", header.getMessageType());
        map.put("transportMessageId", header.getTransportMessageId());
        map.put("transportReferenceId", header.getTransportReferenceId());
        map.put("direction", header.getDirection());
        map.put("priority", header.getPriority());
        map.put("encryptFlag", header.getEncryptFlag());
        map.put("declaredBodyLength", header.getBodyLength());
        map.put("declaredBodyChecksum", header.getBodyChecksum());
        map.put("originalSenderType", header.getOriginalSenderType());
        map.put("originalReceiverType", header.getOriginalReceiverType());
        return map;
    }

    private Map<String, Object> issue(
        String stage,
        String severity,
        String code,
        int line,
        int column,
        String message
    ) {
        Map<String, Object> map = new LinkedHashMap<String, Object>();
        map.put("stage", stage);
        map.put("severity", severity);
        map.put("code", code);
        map.put("line", line);
        map.put("column", column);
        map.put("message", message);
        return map;
    }
}
