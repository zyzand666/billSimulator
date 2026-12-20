package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.OutboxRecord;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.protocol.XmlDeclarations;
import com.finance.billsim.protocol.XsdValidationService;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * 面向 IntelliJ IDEA 插件的 CPES V1.4 权威词典、报文号归一化、XSD 样例生成与模拟下行触发服务。
 *
 * <p><b>职责契约：</b>统一维护报文号宽容归一化规则、全量码值/XML 标签/错误码字典；基于类路径官方 XSD
 * 动态生成合规样例与字段速查；并支持向指定外部渠道发送带真实 SM2 签名的模拟下行报文。
 * <p><b>结构说明：</b>字典查询与样例生成完全无状态；触发模拟下行时复用 {@link MessageRecorder}、
 * {@link Ccm013CertificateService} 与 {@link OutboxService} 保证 100% 合规留痕。
 * <p><b>关键不变量：</b>上下行 XSD 严格隔离；生成的样例 XML 必须符合 CPES 概述分册紧凑 UTF-8 声明规范。
 */
@Service
public class IdeDictionaryAndSampleService {
    private static final String DICTIONARY_VERSION = "2026.12.05.1";
    private static final String XSD_NS = XMLConstants.W3C_XML_SCHEMA_NS_URI;
    private static final DateTimeFormatter ISO_DATE_TIME =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");
    private static final Pattern LOOSE_MESSAGE_CODE = Pattern.compile(
        "(?i)^([a-z]{3})[._-]?([0-9]{3})(?:[._-]?([0-9]{3}))?$"
    );
    private static final Pattern CHANNEL_PATTERN = Pattern.compile("^[0-9]{6}$");

    private final XsdValidationService xsdValidationService;
    private final BusinessDateProvider businessDateProvider;
    private final MessageIdService messageIdService;
    private final Ccm013CertificateService certificateService;
    private final MessageRecorder messageRecorder;
    private final OutboxService outboxService;
    private final DownlinkEndpointPolicy endpointPolicy;
    private final SimulatorProperties properties;
    private final Clock clock;

    private final Map<String, MessageMeta> messageCatalog;
    private final Map<String, String> shortCodeToStandard;
    private final Map<String, Map<String, Object>> codeCatalog;
    private final Map<String, String> xmlTagCatalog;
    private final Map<String, Map<String, String>> errorCodeCatalog;

    /**
     * 构造 IDE 词典、样例生成与模拟下行服务。
     */
    public IdeDictionaryAndSampleService(
        XsdValidationService xsdValidationService,
        BusinessDateProvider businessDateProvider,
        MessageIdService messageIdService,
        Ccm013CertificateService certificateService,
        MessageRecorder messageRecorder,
        OutboxService outboxService,
        DownlinkEndpointPolicy endpointPolicy,
        SimulatorProperties properties,
        Clock clock
    ) {
        this.xsdValidationService = xsdValidationService;
        this.businessDateProvider = businessDateProvider;
        this.messageIdService = messageIdService;
        this.certificateService = certificateService;
        this.messageRecorder = messageRecorder;
        this.outboxService = outboxService;
        this.endpointPolicy = endpointPolicy;
        this.properties = properties;
        this.clock = clock;

        this.messageCatalog = buildMessageCatalog();
        this.shortCodeToStandard = buildShortCodeIndex(this.messageCatalog);
        this.codeCatalog = buildCodeCatalog();
        this.xmlTagCatalog = buildXmlTagCatalog();
        this.errorCodeCatalog = buildErrorCodeCatalog();
    }

    /**
     * 将任意宽容写法的报文号归一化为标准 CPES V1.4 报文号。
     *
     * <p>实现要点：兼容大小写、无点号、无版本号、下划线与连字符写法（如 {@code nes006}、
     * {@code NES_006}、{@code ces004002}、{@code cim-025}）。
     *
     * @param raw 原始输入报文号。
     *
     * @return 标准报文号（如 {@code NES.006.001}）；无法识别时返回去空白后的大写文本。
     */
    public String normalizeMessageCode(String raw) {
        if (raw == null) {
            return "";
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            return "";
        }
        Matcher matcher = LOOSE_MESSAGE_CODE.matcher(trimmed);
        if (!matcher.matches()) {
            return trimmed.toUpperCase(Locale.ROOT);
        }
        String family = matcher.group(1).toUpperCase(Locale.ROOT);
        String number = matcher.group(2);
        String version = matcher.group(3);
        if (version != null && !version.isEmpty()) {
            return family + "." + number + "." + version;
        }
        String shortKey = family + "." + number;
        String known = shortCodeToStandard.get(shortKey);
        if (known != null) {
            return known;
        }
        String defaultVersion = defaultVersionForFamily(family);
        String candidate = shortKey + "." + defaultVersion;
        if (xsdValidationService.hasSchema(candidate, "U")
            || xsdValidationService.hasSchema(candidate, "D")) {
            return candidate;
        }
        String altVersion = "001".equals(defaultVersion) ? "002" : "001";
        String altCandidate = shortKey + "." + altVersion;
        if (xsdValidationService.hasSchema(altCandidate, "U")
            || xsdValidationService.hasSchema(altCandidate, "D")) {
            return altCandidate;
        }
        return candidate;
    }

    /**
     * 返回供 IDEA 插件本地缓存使用的 CPES V1.4 权威词典快照。
     *
     * @return 包含版本、报文清单、码值表、XML 标签中文释义与错误码指南的映射。
     */
    public Map<String, Object> dictionarySnapshot() {
        List<Map<String, Object>> messages = new ArrayList<Map<String, Object>>();
        for (MessageMeta meta : messageCatalog.values()) {
            Map<String, Object> item = new LinkedHashMap<String, Object>();
            item.put("code", meta.code);
            item.put("name", meta.name);
            item.put("family", meta.family);
            item.put("summary", meta.summary);
            boolean hasUp = xsdValidationService.hasSchema(meta.code, "U");
            boolean hasDown = xsdValidationService.hasSchema(meta.code, "D");
            item.put("hasUpSchema", hasUp);
            item.put("hasDownSchema", hasDown);
            item.put("defaultDirection", hasUp ? "U" : (hasDown ? "D" : ""));
            messages.add(item);
        }
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("version", DICTIONARY_VERSION);
        result.put("messages", messages);
        result.put("codes", codeCatalog);
        result.put("xmlTags", xmlTagCatalog);
        result.put("errorCodes", errorCodeCatalog);
        return result;
    }

    /**
     * 基于类路径官方 XSD 动态生成指定报文的标准合规 XML 样例与必填/关键字段速查表。
     *
     * @param rawCode 报文号（支持宽容写法）。
     * @param requestedDirection 可选方向（U 或 D）。
     *
     * @return 包含标准报文号、方向、紧凑 XML、格式化 XML、XSD 校验标记及字段速查列表的视图。
     */
    public Map<String, Object> sampleForMessage(String rawCode, String requestedDirection) {
        String code = normalizeMessageCode(rawCode);
        String direction = resolveSampleDirection(code, requestedDirection);
        if (direction.isEmpty()) {
            throw new BusinessValidationException(
                "XSD_NOT_FOUND",
                "未找到报文 " + code + " 对应的上行或下行 XSD 文件"
            );
        }
        String targetChannel = properties.getParticipantA().getChannelCode();
        String msgId = "U".equals(direction)
            ? formatSyntheticMessageId(targetChannel, properties.getParticipantA().getParticipantCode())
            : formatSyntheticMessageId(
                properties.getExchangeChannelCode(),
                properties.getExchangeParticipantCode()
            );
        String samplePackageNo = "5000000023129"
            + businessDateProvider.currentDate().format(DateTimeFormatter.BASIC_ISO_DATE)
            + "000000010";

        GeneratedSample generated = generateFromXsd(
            code,
            direction,
            msgId,
            targetChannel,
            samplePackageNo
        );
        boolean xsdValid = false;
        List<String> xsdWarnings = new ArrayList<String>();
        try {
            List<XsdValidationService.XsdValidationIssue> issues =
                xsdValidationService.validateDetailed(
                    code,
                    direction,
                    generated.compactXml.getBytes(java.nio.charset.StandardCharsets.UTF_8)
                );
            xsdValid = issues.isEmpty();
            for (XsdValidationService.XsdValidationIssue issue : issues) {
                xsdWarnings.add("line " + issue.getLine() + ": " + issue.getMessage());
            }
        } catch (Exception exception) {
            xsdWarnings.add(exception.getMessage());
        }

        MessageMeta meta = messageCatalog.get(code);
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("messageCode", code);
        result.put("messageName", meta == null ? code : meta.name);
        result.put("summary", meta == null ? "" : meta.summary);
        result.put("direction", direction);
        result.put("hasUpSchema", xsdValidationService.hasSchema(code, "U"));
        result.put("hasDownSchema", xsdValidationService.hasSchema(code, "D"));
        result.put("compactXml", generated.compactXml);
        result.put("prettyXml", generated.prettyXml);
        result.put("xsdValid", xsdValid);
        result.put("xsdWarnings", xsdWarnings);
        result.put("fields", generated.fields);
        return result;
    }

    /**
     * 解析类路径官方 XSD 文件，返回指定报文与方向的完整字段树、全部可选/必选约束、
     * {@code choice} 互斥分支、长度/正则/精度/枚举限制，以及可选的原始 XSD 文本。
     *
     * @param rawCode 报文号（支持宽容写法）。
     * @param requestedDirection 可选方向（U 或 D）。
     * @param includeRawXsd 是否附带官方 XSD 原文文本。
     * @return 结构化 XSD 报文规范视图。
     */
    public Map<String, Object> schemaForMessage(
        String rawCode,
        String requestedDirection,
        boolean includeRawXsd
    ) {
        String code = normalizeMessageCode(rawCode);
        String direction = resolveSampleDirection(code, requestedDirection);
        if (direction.isEmpty()) {
            throw new BusinessValidationException(
                "XSD_NOT_FOUND",
                "未找到报文 " + code + " 对应的上行或下行 XSD 文件"
            );
        }
        String path = "xsd/" + ("U".equals(direction) ? "up" : "down") + "/" + code + ".xsd";
        ClassPathResource resource = new ClassPathResource(path);
        if (!resource.exists()) {
            throw new BusinessValidationException("XSD_NOT_FOUND", "未找到 XSD 文件：" + path);
        }
        try {
            byte[] rawBytes = readAllBytes(resource);
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            DocumentBuilder builder = factory.newDocumentBuilder();
            Document doc;
            try (InputStream input = new java.io.ByteArrayInputStream(rawBytes)) {
                doc = builder.parse(input);
            }
            XsdSchemaModel model = XsdSchemaModel.parse(doc.getDocumentElement());
            Element rootElement = model.globalElements.get("Document");
            if (rootElement == null && !model.globalElements.isEmpty()) {
                rootElement = model.globalElements.values().iterator().next();
            }
            if (rootElement == null) {
                throw new BusinessValidationException("XSD_ROOT_MISSING", "XSD 中未定义根元素：" + path);
            }

            List<Map<String, Object>> nodes = new ArrayList<Map<String, Object>>();
            int[] choiceSeq = new int[] { 0 };
            inspectSchemaElement(model, rootElement, "", "1", "1", "", nodes, choiceSeq, 0);

            int requiredLeafCount = 0;
            int optionalLeafCount = 0;
            for (Map<String, Object> n : nodes) {
                if (!"COMPLEX".equals(n.get("nodeKind"))) {
                    if (Boolean.TRUE.equals(n.get("required"))) {
                        requiredLeafCount++;
                    } else {
                        optionalLeafCount++;
                    }
                }
            }

            MessageMeta meta = messageCatalog.get(code);
            Map<String, Object> result = new LinkedHashMap<String, Object>();
            result.put("messageCode", code);
            result.put("messageName", meta == null ? code : meta.name);
            result.put("family", meta == null ? (code.length() >= 3 ? code.substring(0, 3) : "") : meta.family);
            result.put("summary", meta == null ? "" : meta.summary);
            result.put("direction", direction);
            result.put("schemaPath", path);
            result.put("hasUpSchema", xsdValidationService.hasSchema(code, "U"));
            result.put("hasDownSchema", xsdValidationService.hasSchema(code, "D"));
            result.put("rootElement", rootElement.getAttribute("name"));
            result.put("totalNodeCount", nodes.size());
            result.put("requiredLeafCount", requiredLeafCount);
            result.put("optionalLeafCount", optionalLeafCount);
            result.put("nodes", nodes);
            if (includeRawXsd) {
                result.put("rawXsd", new String(rawBytes, StandardCharsets.UTF_8));
            }
            return result;
        } catch (BusinessValidationException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new BusinessValidationException(
                "XSD_SCHEMA_INSPECT_FAILED",
                "解析 XSD 结构失败：" + exception.getMessage()
            );
        }
    }

    private byte[] readAllBytes(ClassPathResource resource) throws Exception {
        try (InputStream in = resource.getInputStream();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int len;
            while ((len = in.read(buf)) != -1) {
                out.write(buf, 0, len);
            }
            return out.toByteArray();
        }
    }

    private void inspectSchemaElement(
        XsdSchemaModel model,
        Element elemDecl,
        String parentPath,
        String minOccurs,
        String maxOccurs,
        String choiceGroup,
        List<Map<String, Object>> outNodes,
        int[] choiceSeq,
        int depth
    ) {
        if (depth > 16 || outNodes.size() >= 1500) {
            return;
        }
        Element resolved = elemDecl;
        String ref = elemDecl.getAttribute("ref");
        if (ref != null && !ref.isEmpty()) {
            Element target = model.globalElements.get(stripPrefix(ref));
            if (target == null) {
                return;
            }
            resolved = target;
        }
        String name = resolved.getAttribute("name");
        if (name == null || name.isEmpty()) {
            return;
        }
        String currentPath = parentPath.isEmpty() ? name : (parentPath + "/" + name);
        String effMin = (minOccurs == null || minOccurs.isEmpty()) ? "1" : minOccurs;
        String effMax = (maxOccurs == null || maxOccurs.isEmpty()) ? "1" : maxOccurs;
        boolean required = !"0".equals(effMin);
        boolean repeatable = "unbounded".equalsIgnoreCase(effMax) || safeParseInt(effMax, 1) > 1;

        Element inlineComplex = firstChildByLocalName(resolved, "complexType");
        Element inlineSimple = firstChildByLocalName(resolved, "simpleType");
        String typeName = stripPrefix(resolved.getAttribute("type"));
        Element namedComplex = typeName.isEmpty() ? null : model.complexTypes.get(typeName);
        Element namedSimple = typeName.isEmpty() ? null : model.simpleTypes.get(typeName);
        Element complexType = inlineComplex != null ? inlineComplex : namedComplex;

        Map<String, Object> node = new LinkedHashMap<String, Object>();
        node.put("path", currentPath);
        node.put("tag", name);
        String zh = xmlTagCatalog.get(name);
        node.put("chineseName", zh != null ? zh : "");
        node.put("minOccurs", effMin);
        node.put("maxOccurs", effMax);
        node.put("required", required);
        node.put("repeatable", repeatable);
        if (choiceGroup != null && !choiceGroup.isEmpty()) {
            node.put("choiceGroup", choiceGroup);
        }

        if (complexType != null) {
            Element simpleContent = firstChildByLocalName(complexType, "simpleContent");
            if (simpleContent != null) {
                node.put("nodeKind", "SIMPLE_CONTENT");
                Element ext = firstChildByLocalName(simpleContent, "extension");
                String baseType = ext == null ? "" : stripPrefix(ext.getAttribute("base"));
                node.put("type", typeName.isEmpty() ? baseType : typeName);
                Element baseSimple = model.simpleTypes.get(baseType);
                populateFacetFields(node, model, baseSimple, baseType);
                if (ext != null) {
                    List<Map<String, Object>> attrs = new ArrayList<Map<String, Object>>();
                    for (Element attr : directChildrenByLocalName(ext, "attribute")) {
                        Map<String, Object> a = new LinkedHashMap<String, Object>();
                        a.put("name", attr.getAttribute("name"));
                        a.put("type", stripPrefix(attr.getAttribute("type")));
                        a.put("use", attr.getAttribute("use"));
                        attrs.add(a);
                    }
                    if (!attrs.isEmpty()) {
                        node.put("attributes", attrs);
                    }
                }
                outNodes.add(node);
                return;
            }
            node.put("nodeKind", "COMPLEX");
            node.put("type", typeName.isEmpty() ? "Complex" : typeName);
            outNodes.add(node);

            List<SchemaChildSpec> children = collectAllSchemaChildren(complexType, choiceSeq);
            for (SchemaChildSpec childSpec : children) {
                String cMin = childSpec.element.getAttribute("minOccurs");
                String cMax = childSpec.element.getAttribute("maxOccurs");
                inspectSchemaElement(
                    model,
                    childSpec.element,
                    currentPath,
                    cMin,
                    cMax,
                    childSpec.choiceGroup,
                    outNodes,
                    choiceSeq,
                    depth + 1
                );
            }
            return;
        }

        node.put("nodeKind", "LEAF");
        node.put("type", typeName.isEmpty() ? "string" : typeName);
        Element simpleType = inlineSimple != null ? inlineSimple : namedSimple;
        populateFacetFields(node, model, simpleType, typeName);
        outNodes.add(node);
    }

    private void populateFacetFields(
        Map<String, Object> node,
        XsdSchemaModel model,
        Element simpleType,
        String fallbackType
    ) {
        List<String> enums = extractEnumerations(model, simpleType);
        if (!enums.isEmpty()) {
            node.put("enums", enums);
        }
        FacetInfo facets = extractFacets(model, simpleType);
        if (facets.base != null && !facets.base.isEmpty()) {
            node.put("baseType", facets.base);
        } else if (fallbackType != null && !fallbackType.isEmpty()) {
            node.put("baseType", fallbackType);
        }
        if (facets.hasMinLength) {
            node.put("minLength", facets.minLength);
        }
        if (facets.maxLength > 0) {
            node.put("maxLength", facets.maxLength);
        }
        if (facets.pattern != null && !facets.pattern.isEmpty()) {
            node.put("pattern", facets.pattern);
        }
        if (facets.totalDigits > 0) {
            node.put("totalDigits", facets.totalDigits);
        }
        if (facets.fractionDigits >= 0) {
            node.put("fractionDigits", facets.fractionDigits);
        }
    }

    private List<SchemaChildSpec> collectAllSchemaChildren(Element complexType, int[] choiceSeq) {
        List<SchemaChildSpec> result = new ArrayList<SchemaChildSpec>();
        for (Element child : directElementChildren(complexType)) {
            String local = localName(child);
            if ("sequence".equals(local) || "all".equals(local)) {
                collectAllContainerItems(child, "", choiceSeq, result);
            } else if ("choice".equals(local)) {
                String grp = "choice#" + (++choiceSeq[0]);
                collectAllContainerItems(child, grp, choiceSeq, result);
            }
        }
        return result;
    }

    private void collectAllContainerItems(
        Element container,
        String choiceGroup,
        int[] choiceSeq,
        List<SchemaChildSpec> out
    ) {
        for (Element child : directElementChildren(container)) {
            String local = localName(child);
            if ("element".equals(local)) {
                out.add(new SchemaChildSpec(child, choiceGroup));
            } else if ("sequence".equals(local) || "all".equals(local)) {
                collectAllContainerItems(child, choiceGroup, choiceSeq, out);
            } else if ("choice".equals(local)) {
                String grp = "choice#" + (++choiceSeq[0]);
                collectAllContainerItems(child, grp, choiceSeq, out);
            }
        }
    }

    /**
     * 向指定 6 位外部渠道发送一条真实合规的模拟下行报文（带真实 SM2 CdesSgntr 签名与 Outbox 投递）。
     *
     * @param rawCode 目标下行报文号（支持宽容写法，如 cim004、cas001）。
     * @param targetChannelCode 目标 6 位业务办理渠道代码。
     * @param optionalPackageNo 可选 30 位票据包号。
     *
     * @return 发送结果（包含报文 ID、入库记录 ID、Outbox ID、目标回调地址与发送状态）。
     */
    @Transactional
    public Map<String, Object> triggerSampleDownlink(
        String rawCode,
        String targetChannelCode,
        String optionalPackageNo
    ) {
        String code = normalizeMessageCode(rawCode);
        if (!xsdValidationService.hasSchema(code, "D")) {
            throw new BusinessValidationException(
                "DOWNLINK_XSD_NOT_FOUND",
                "报文 " + code + " 没有对应的下行 XSD（xsd/down/" + code + ".xsd），无法作为下行推送"
            );
        }
        String channel = targetChannelCode == null ? "" : targetChannelCode.trim();
        if (!CHANNEL_PATTERN.matcher(channel).matches()) {
            throw new BusinessValidationException(
                "TARGET_CHANNEL_INVALID",
                "目标渠道代码必须为 6 位数字，当前值：" + channel
            );
        }
        if (properties.isInternalSimulatedTarget(channel)) {
            throw new BusinessValidationException(
                "TARGET_CHANNEL_INTERNAL",
                "渠道 " + channel + " 为模拟器内部虚拟渠道，请选择外部接入渠道（如 "
                    + properties.getParticipantA().getChannelCode() + "）"
            );
        }
        String endpointUrl = endpointPolicy.resolveEndpoint(channel);
        if (endpointUrl == null || endpointUrl.trim().isEmpty()) {
            throw new BusinessValidationException(
                "DOWNLINK_ENDPOINT_UNCONFIGURED",
                "渠道 " + channel + " 未配置下行回调地址，请先在「异步下行」或参数配置中设置"
            );
        }

        String msgId = messageIdService.nextExchangeMessageId();
        String packageNo = (optionalPackageNo != null && optionalPackageNo.trim().matches("^[0-9]{30}$"))
            ? optionalPackageNo.trim()
            : ("5000000023129"
                + businessDateProvider.currentDate().format(DateTimeFormatter.BASIC_ISO_DATE)
                + "000000010");

        GeneratedSample sample = generateFromXsd(code, "D", msgId, channel, packageNo);
        String signedXml = certificateService.signCdes(sample.compactXml);
        String normalizedXml = XmlDeclarations.ensureDeclaration(signedXml);

        TransportHeader header = buildDownlinkHeader(code, msgId, channel);
        String correlationId = "IDE-SAMPLE-" + msgId;
        MessageRecord record = messageRecorder.recordGenerated(
            code,
            normalizedXml,
            header,
            correlationId,
            null,
            null,
            null,
            "EXCHANGE",
            "DOWNLINK",
            "COMPLETED"
        );
        OutboxRecord outbox = outboxService.enqueueToA(record, 1);

        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("messageCode", code);
        result.put("messageId", msgId);
        result.put("messageRecordId", record.getId());
        result.put("targetChannelCode", channel);
        result.put("endpointUrl", endpointUrl);
        result.put("outboxId", outbox == null ? null : outbox.getId());
        result.put("sendStatus", outbox == null ? "NOT_REQUIRED" : outbox.getSendStatus());
        result.put("prettyXml", sample.prettyXml);
        return result;
    }

    private TransportHeader buildDownlinkHeader(
        String messageCode,
        String messageId,
        String targetChannel
    ) {
        TransportHeader header = new TransportHeader();
        header.setBeginFlag("{H:");
        header.setVersionId("01 ");
        header.setSenderId(properties.getExchangeChannelCode());
        header.setReceiverId(targetChannel);
        header.setOriginalSender(properties.getExchangeChannelCode());
        header.setOriginalReceiver(targetChannel);
        header.setOriginalSendDate(businessDateProvider.currentDate());
        header.setOriginalSendTime(LocalTime.now(clock));
        header.setMessageType(messageCode);
        String transportId = messageId.length() > 20
            ? messageId.substring(messageId.length() - 20)
            : messageId;
        header.setTransportMessageId(transportId);
        header.setTransportReferenceId("00000000000000000000");
        header.setDirection("D");
        header.setPriority("0");
        header.setEncryptFlag("0");
        header.setOriginalSenderType("0");
        header.setOriginalReceiverType("0");
        header.setReserve("       ");
        header.setEndFlag("}\r\n");
        return header;
    }

    private String resolveSampleDirection(String code, String requestedDirection) {
        if (requestedDirection != null && !requestedDirection.trim().isEmpty()) {
            String upper = requestedDirection.trim().toUpperCase(Locale.ROOT);
            String dir = upper.startsWith("D") ? "D" : "U";
            return xsdValidationService.hasSchema(code, dir) ? dir : "";
        }
        if (xsdValidationService.hasSchema(code, "U")) {
            return "U";
        }
        if (xsdValidationService.hasSchema(code, "D")) {
            return "D";
        }
        return "";
    }

    private String formatSyntheticMessageId(String channelCode, String participantCode) {
        String channel = channelCode == null || channelCode.length() != 6 ? "000000" : channelCode;
        String participant = participantCode == null || participantCode.length() != 9
            ? "000000000"
            : participantCode;
        String date = businessDateProvider.currentDate().format(DateTimeFormatter.BASIC_ISO_DATE);
        return channel + participant + date + "0000000001";
    }

    private GeneratedSample generateFromXsd(
        String messageCode,
        String direction,
        String msgId,
        String targetChannel,
        String packageNo
    ) {
        String path = "xsd/" + ("U".equals(direction) ? "up" : "down") + "/" + messageCode + ".xsd";
        ClassPathResource resource = new ClassPathResource(path);
        if (!resource.exists()) {
            throw new BusinessValidationException("XSD_NOT_FOUND", "未找到 XSD 文件：" + path);
        }
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            DocumentBuilder builder = factory.newDocumentBuilder();
            Document doc;
            try (InputStream input = resource.getInputStream()) {
                doc = builder.parse(input);
            }
            XsdSchemaModel model = XsdSchemaModel.parse(doc.getDocumentElement());
            Element rootElement = model.globalElements.get("Document");
            if (rootElement == null && !model.globalElements.isEmpty()) {
                rootElement = model.globalElements.values().iterator().next();
            }
            if (rootElement == null) {
                throw new BusinessValidationException("XSD_ROOT_MISSING", "XSD 中未定义根元素：" + path);
            }
            SampleContext ctx = new SampleContext(
                businessDateProvider.currentDate(),
                LocalDateTime.now(clock),
                msgId,
                targetChannel,
                properties.getParticipantA().getParticipantCode(),
                packageNo,
                xmlTagCatalog
            );
            StringBuilder compact = new StringBuilder(XmlDeclarations.UTF8_XML_DECLARATION);
            StringBuilder pretty = new StringBuilder(XmlDeclarations.UTF8_XML_DECLARATION).append("\n");
            List<Map<String, Object>> fields = new ArrayList<Map<String, Object>>();
            emitElement(model, rootElement, "", 0, true, compact, pretty, fields, ctx, 0);
            return new GeneratedSample(compact.toString(), pretty.toString().trim(), fields);
        } catch (BusinessValidationException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new BusinessValidationException(
                "XSD_SAMPLE_GENERATION_FAILED",
                "根据 XSD 生成样例失败：" + exception.getMessage()
            );
        }
    }

    private void emitElement(
        XsdSchemaModel model,
        Element elemDecl,
        String parentPath,
        int depth,
        boolean required,
        StringBuilder compact,
        StringBuilder pretty,
        List<Map<String, Object>> fields,
        SampleContext ctx,
        int recursionDepth
    ) {
        if (recursionDepth > 12) {
            return;
        }
        Element resolved = elemDecl;
        String ref = elemDecl.getAttribute("ref");
        if (ref != null && !ref.isEmpty()) {
            Element target = model.globalElements.get(stripPrefix(ref));
            if (target == null) {
                return;
            }
            resolved = target;
        }
        String name = resolved.getAttribute("name");
        if (name == null || name.isEmpty()) {
            return;
        }
        String currentPath = parentPath.isEmpty() ? name : (parentPath + "/" + name);
        Element inlineComplex = firstChildByLocalName(resolved, "complexType");
        Element inlineSimple = firstChildByLocalName(resolved, "simpleType");
        String typeName = stripPrefix(resolved.getAttribute("type"));
        Element namedComplex = typeName.isEmpty() ? null : model.complexTypes.get(typeName);
        Element namedSimple = typeName.isEmpty() ? null : model.simpleTypes.get(typeName);
        Element complexType = inlineComplex != null ? inlineComplex : namedComplex;

        if (complexType != null) {
            Element simpleContent = firstChildByLocalName(complexType, "simpleContent");
            if (simpleContent != null) {
                emitSimpleContentElement(
                    model,
                    name,
                    currentPath,
                    depth,
                    required,
                    simpleContent,
                    compact,
                    pretty,
                    fields,
                    ctx
                );
                return;
            }
            List<Element> children = collectSequenceOrChoiceChildren(complexType);
            indent(pretty, depth);
            compact.append('<').append(name).append('>');
            pretty.append('<').append(name).append(">\n");
            for (Element child : children) {
                String minOccurs = child.getAttribute("minOccurs");
                boolean childRequired = !"0".equals(minOccurs);
                String childMaxOccurs = child.getAttribute("maxOccurs");
                boolean include = childRequired || shouldIncludeOptionalChild(child, name);
                if (!include) {
                    recordFieldSummary(model, child, currentPath, false, childMaxOccurs, fields, ctx);
                    continue;
                }
                emitElement(
                    model,
                    child,
                    currentPath,
                    depth + 1,
                    childRequired,
                    compact,
                    pretty,
                    fields,
                    ctx,
                    recursionDepth + 1
                );
            }
            indent(pretty, depth);
            compact.append("</").append(name).append('>');
            pretty.append("</").append(name).append(">\n");
            return;
        }

        Element simpleType = inlineSimple != null ? inlineSimple : namedSimple;
        String sampleValue = sampleScalarValue(model, name, typeName, simpleType, ctx);
        List<String> enums = extractEnumerations(model, simpleType);
        recordLeafField(currentPath, name, typeName, required, "", enums, sampleValue, fields, ctx);

        indent(pretty, depth);
        String escaped = escapeXml(sampleValue);
        compact.append('<').append(name).append('>').append(escaped).append("</").append(name).append('>');
        pretty.append('<').append(name).append('>').append(escaped).append("</").append(name).append(">\n");
    }

    private void emitSimpleContentElement(
        XsdSchemaModel model,
        String name,
        String currentPath,
        int depth,
        boolean required,
        Element simpleContent,
        StringBuilder compact,
        StringBuilder pretty,
        List<Map<String, Object>> fields,
        SampleContext ctx
    ) {
        Element ext = firstChildByLocalName(simpleContent, "extension");
        String baseType = ext == null ? "" : stripPrefix(ext.getAttribute("base"));
        StringBuilder attrs = new StringBuilder();
        if (ext != null) {
            for (Element attr : directChildrenByLocalName(ext, "attribute")) {
                String attrName = attr.getAttribute("name");
                String attrType = stripPrefix(attr.getAttribute("type"));
                Element attrSimple = model.simpleTypes.get(attrType);
                String attrVal = "Ccy".equals(attrName)
                    ? "CNY"
                    : sampleScalarValue(model, attrName, attrType, attrSimple, ctx);
                attrs.append(' ').append(attrName).append("=\"").append(escapeXml(attrVal)).append('"');
            }
        }
        Element baseSimple = model.simpleTypes.get(baseType);
        String value = sampleScalarValue(model, name, baseType, baseSimple, ctx);
        recordLeafField(currentPath, name, baseType, required, "", Collections.emptyList(), value, fields, ctx);
        indent(pretty, depth);
        compact.append('<').append(name).append(attrs).append('>').append(escapeXml(value)).append("</").append(name).append('>');
        pretty.append('<').append(name).append(attrs).append('>').append(escapeXml(value)).append("</").append(name).append(">\n");
    }

    private boolean shouldIncludeOptionalChild(Element child, String parentName) {
        String name = child.getAttribute("name");
        if (name == null || name.isEmpty()) {
            name = stripPrefix(child.getAttribute("ref"));
        }
        // 常见关键业务可选节点包含少量代表性字段，保持样例既干净又具参考价值。
        return "CdRange".equals(name) || "DrtPtcptInf".equals(name);
    }

    private void recordFieldSummary(
        XsdSchemaModel model,
        Element child,
        String parentPath,
        boolean required,
        String maxOccurs,
        List<Map<String, Object>> fields,
        SampleContext ctx
    ) {
        String name = child.getAttribute("name");
        if (name == null || name.isEmpty()) {
            name = stripPrefix(child.getAttribute("ref"));
        }
        if (name == null || name.isEmpty()) {
            return;
        }
        String typeName = stripPrefix(child.getAttribute("type"));
        Element simple = model.simpleTypes.get(typeName);
        List<String> enums = extractEnumerations(model, simple);
        recordLeafField(
            parentPath + "/" + name,
            name,
            typeName.isEmpty() ? "Complex" : typeName,
            required,
            maxOccurs,
            enums,
            "",
            fields,
            ctx
        );
    }

    private void recordLeafField(
        String path,
        String tag,
        String typeName,
        boolean required,
        String maxOccurs,
        List<String> enums,
        String sampleValue,
        List<Map<String, Object>> fields,
        SampleContext ctx
    ) {
        if (fields.size() >= 120) {
            return;
        }
        Map<String, Object> item = new LinkedHashMap<String, Object>();
        item.put("path", path);
        item.put("tag", tag);
        item.put("chineseName", ctx.tagChineseName(tag));
        item.put("type", typeName == null || typeName.isEmpty() ? "string" : typeName);
        item.put("required", required);
        item.put("repeatable", "unbounded".equalsIgnoreCase(maxOccurs));
        if (enums != null && !enums.isEmpty()) {
            item.put("enums", enums);
        }
        if (sampleValue != null && !sampleValue.isEmpty()) {
            item.put("sampleValue", sampleValue);
        }
        fields.add(item);
    }

    private List<Element> collectSequenceOrChoiceChildren(Element complexType) {
        List<Element> result = new ArrayList<Element>();
        for (Element child : directElementChildren(complexType)) {
            String local = localName(child);
            if ("sequence".equals(local) || "all".equals(local)) {
                collectContainerItems(child, result);
            } else if ("choice".equals(local)) {
                List<Element> choiceItems = new ArrayList<Element>();
                collectContainerItems(child, choiceItems);
                if (!choiceItems.isEmpty()) {
                    result.add(choiceItems.get(0));
                }
            }
        }
        return result;
    }

    private void collectContainerItems(Element container, List<Element> out) {
        for (Element child : directElementChildren(container)) {
            String local = localName(child);
            if ("element".equals(local)) {
                out.add(child);
            } else if ("sequence".equals(local)) {
                collectContainerItems(child, out);
            } else if ("choice".equals(local)) {
                List<Element> choiceItems = new ArrayList<Element>();
                collectContainerItems(child, choiceItems);
                if (!choiceItems.isEmpty()) {
                    out.add(choiceItems.get(0));
                }
            }
        }
    }

    private String sampleScalarValue(
        XsdSchemaModel model,
        String tagName,
        String typeName,
        Element simpleType,
        SampleContext ctx
    ) {
        List<String> enums = extractEnumerations(model, simpleType);
        if (!enums.isEmpty()) {
            if (enums.contains("CNY")) {
                return "CNY";
            }
            if (enums.contains("ME02")) {
                return "ME02";
            }
            if (enums.contains("SU00")) {
                return "SU00";
            }
            if (enums.contains("AC01")) {
                return "AC01";
            }
            if (enums.contains("ST01")) {
                return "ST01";
            }
            return enums.get(0);
        }
        String lowerTag = tagName.toLowerCase(Locale.ROOT);
        String lowerType = typeName == null ? "" : typeName.toLowerCase(Locale.ROOT);

        if ("isodate".equals(lowerType) || "date".equals(lowerType)) {
            return "duedt".equals(lowerTag)
                ? ctx.businessDate.plusDays(180).toString()
                : ctx.businessDate.toString();
        }
        if ("isodatetime".equals(lowerType) || "datetime".equals(lowerType)) {
            return ctx.now.format(ISO_DATE_TIME);
        }
        if ("isotime".equals(lowerType) || "time".equals(lowerType)) {
            return ctx.now.toLocalTime().withNano(0).toString();
        }
        if (lowerType.contains("currencyandamount") || lowerType.contains("decimal")
            || lowerTag.endsWith("amt") || lowerTag.endsWith("int")) {
            return "10000.00";
        }
        if (lowerType.contains("rate") || lowerTag.endsWith("rate")) {
            return "0.0250";
        }
        if (lowerTag.equals("id") || lowerTag.endsWith("msgid")) {
            return ctx.msgId;
        }
        if (lowerTag.equals("cdno") || lowerTag.contains("packageno") || lowerType.contains("30numeric")) {
            return ctx.packageNo;
        }
        if (lowerTag.equals("cdrange") || lowerTag.equals("recrange")) {
            return "000000000001,000001000000";
        }
        if (lowerTag.equals("appbrid") || lowerTag.equals("mbrid") || lowerType.contains("min6numeric")) {
            return ctx.channelCode;
        }
        if (lowerTag.equals("ptcptid") || lowerTag.equals("curbrid") || lowerTag.equals("orgnlbrid")
            || lowerType.contains("min9numeric")) {
            return ctx.participantCode;
        }
        if (lowerTag.equals("acctsvcr") || lowerType.contains("min12numeric")) {
            return "102100099996";
        }
        if (lowerTag.equals("soccode") || lowerType.contains("min18")) {
            return "91310000MA1K3SAMPLE";
        }
        if (lowerTag.equals("cdessgntr") || lowerTag.equals("ptcptsgntr") || lowerType.equals("signature")) {
            return "SAMPLE_SIGNATURE_PLACEHOLDER";
        }

        // 读取 simpleType 中的长度/正则/数值限制以保证通过 XSD 校验
        FacetInfo facets = extractFacets(model, simpleType);
        if ("integer".equals(facets.base) || "int".equals(facets.base) || "long".equals(facets.base)) {
            return "1";
        }
        if ("decimal".equals(facets.base)) {
            return "1.00";
        }
        if ("boolean".equals(facets.base)) {
            return "true";
        }
        if (facets.pattern != null && !facets.pattern.isEmpty()) {
            String byPattern = synthesizeFromPattern(facets.pattern, facets.minLength);
            if (byPattern != null) {
                return byPattern;
            }
        }
        int targetLen = Math.max(1, facets.minLength);
        if (facets.maxLength > 0 && targetLen > facets.maxLength) {
            targetLen = facets.maxLength;
        }
        boolean numericOnly = lowerType.contains("numeric") && !lowerType.contains("alphanumeric");
        StringBuilder sb = new StringBuilder();
        String seed = numericOnly ? "1" : "A";
        if (targetLen == 1 && !numericOnly) {
            return "SAMPLE".substring(0, Math.min(6, facets.maxLength > 0 ? facets.maxLength : 6));
        }
        for (int i = 0; i < targetLen; i++) {
            sb.append(numericOnly ? ((i % 9) + 1) : seed);
        }
        return sb.toString();
    }

    private String synthesizeFromPattern(String pattern, int minLength) {
        if (pattern.contains("[0-9]{12},[0-9]{12}")) {
            return "000000000001,000001000000";
        }
        Matcher exactDigits = Pattern.compile("\\[0-9]\\{(\\d+)}").matcher(pattern);
        if (exactDigits.matches()) {
            int n = Integer.parseInt(exactDigits.group(1));
            return repeatDigit(n);
        }
        Matcher rangeDigits = Pattern.compile("\\[0-9]\\{(\\d+),(\\d+)}").matcher(pattern);
        if (rangeDigits.matches()) {
            int min = Math.max(minLength, Integer.parseInt(rangeDigits.group(1)));
            return repeatDigit(Math.max(1, min));
        }
        Matcher alphaNum = Pattern.compile("\\[a-zA-Z0-9[^]]*]\\{(\\d+),(\\d+)}").matcher(pattern);
        if (alphaNum.matches()) {
            int min = Math.max(minLength, Integer.parseInt(alphaNum.group(1)));
            int len = Math.max(1, min);
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < len; i++) {
                sb.append('1');
            }
            return sb.toString();
        }
        return null;
    }

    private String repeatDigit(int count) {
        StringBuilder sb = new StringBuilder(count);
        for (int i = 0; i < count; i++) {
            sb.append((i % 9) + 1);
        }
        return sb.toString();
    }

    private List<String> extractEnumerations(XsdSchemaModel model, Element simpleType) {
        if (simpleType == null) {
            return Collections.emptyList();
        }
        Element restriction = firstChildByLocalName(simpleType, "restriction");
        if (restriction == null) {
            return Collections.emptyList();
        }
        List<String> values = new ArrayList<String>();
        for (Element enumEl : directChildrenByLocalName(restriction, "enumeration")) {
            String value = enumEl.getAttribute("value");
            if (value != null && !value.isEmpty()) {
                values.add(value);
            }
        }
        if (!values.isEmpty()) {
            return values;
        }
        String base = stripPrefix(restriction.getAttribute("base"));
        Element baseSimple = model.simpleTypes.get(base);
        return baseSimple == null ? Collections.emptyList() : extractEnumerations(model, baseSimple);
    }

    private FacetInfo extractFacets(XsdSchemaModel model, Element simpleType) {
        FacetInfo info = new FacetInfo();
        if (simpleType == null) {
            return info;
        }
        Element restriction = firstChildByLocalName(simpleType, "restriction");
        if (restriction == null) {
            return info;
        }
        String base = stripPrefix(restriction.getAttribute("base"));
        if (model.simpleTypes.containsKey(base)) {
            info = extractFacets(model, model.simpleTypes.get(base));
        } else {
            info.base = base.toLowerCase(Locale.ROOT);
        }
        for (Element child : directElementChildren(restriction)) {
            String local = localName(child);
            String val = child.getAttribute("value");
            if ("minLength".equals(local)) {
                info.minLength = safeParseInt(val, info.minLength);
                info.hasMinLength = true;
            } else if ("maxLength".equals(local)) {
                info.maxLength = safeParseInt(val, info.maxLength);
            } else if ("length".equals(local)) {
                int exact = safeParseInt(val, 1);
                info.minLength = exact;
                info.hasMinLength = true;
                info.maxLength = exact;
            } else if ("pattern".equals(local)) {
                info.pattern = val;
            } else if ("totalDigits".equals(local)) {
                info.totalDigits = safeParseInt(val, info.totalDigits);
            } else if ("fractionDigits".equals(local)) {
                info.fractionDigits = safeParseInt(val, info.fractionDigits);
            }
        }
        return info;
    }

    private int safeParseInt(String value, int fallback) {
        try {
            return Integer.parseInt(value);
        } catch (Exception exception) {
            return fallback;
        }
    }

    private void indent(StringBuilder sb, int depth) {
        for (int i = 0; i < depth; i++) {
            sb.append("  ");
        }
    }

    private String escapeXml(String text) {
        if (text == null) {
            return "";
        }
        return text.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;");
    }

    private static String stripPrefix(String name) {
        if (name == null) {
            return "";
        }
        int colon = name.indexOf(':');
        return colon >= 0 ? name.substring(colon + 1) : name;
    }

    private static String localName(Element element) {
        String local = element.getLocalName();
        return local != null ? local : stripPrefix(element.getTagName());
    }

    private static List<Element> directElementChildren(Element parent) {
        List<Element> list = new ArrayList<Element>();
        NodeList children = parent.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node node = children.item(i);
            if (node instanceof Element) {
                list.add((Element) node);
            }
        }
        return list;
    }

    private static Element firstChildByLocalName(Element parent, String local) {
        for (Element child : directElementChildren(parent)) {
            if (local.equals(localName(child))) {
                return child;
            }
        }
        return null;
    }

    private static List<Element> directChildrenByLocalName(Element parent, String local) {
        List<Element> list = new ArrayList<Element>();
        for (Element child : directElementChildren(parent)) {
            if (local.equals(localName(child))) {
                list.add(child);
            }
        }
        return list;
    }

    private String defaultVersionForFamily(String family) {
        if ("NES".equals(family) || "PKM".equals(family) || "PAM".equals(family)) {
            return "001";
        }
        if ("CES".equals(family) || "CAS".equals(family) || "CCM".equals(family)) {
            return "002";
        }
        return "001";
    }

    private Map<String, String> buildShortCodeIndex(Map<String, MessageMeta> catalog) {
        Map<String, String> index = new LinkedHashMap<String, String>();
        for (String fullCode : catalog.keySet()) {
            int lastDot = fullCode.lastIndexOf('.');
            if (lastDot > 0) {
                index.put(fullCode.substring(0, lastDot), fullCode);
            }
        }
        return index;
    }

    private Map<String, MessageMeta> buildMessageCatalog() {
        Map<String, MessageMeta> map = new LinkedHashMap<String, MessageMeta>();
        // NES 票据业务
        putMsg(map, "NES.001.001", "出票信息登记申请", "NES", "电票出票登记（AC01 银票/财票、AC02 商票）");
        putMsg(map, "NES.002.001", "提示承兑申请", "NES", "出票人向承兑人发起提示承兑");
        putMsg(map, "NES.003.001", "提示收票申请", "NES", "出票人向收款人提示收票");
        putMsg(map, "NES.004.001", "保证申请", "NES", "出票/承兑/背书等阶段发起票据保证");
        putMsg(map, "NES.005.001", "增信申请", "NES", "金融机构或增信机构票据增信");
        putMsg(map, "NES.006.001", "背书转让申请", "NES", "整包或拆包背书转让给被背书人");
        putMsg(map, "NES.007.001", "贴现申请", "NES", "买断式（BC08）或回购式（BC09）贴现申请");
        putMsg(map, "NES.008.001", "贴现赎回申请", "NES", "回购式贴现到期赎回申请");
        putMsg(map, "NES.009.001", "质押申请", "NES", "持票人向质权人发起票据质押");
        putMsg(map, "NES.010.001", "解质押申请", "NES", "质权人发起票据解除质押");
        putMsg(map, "NES.011.001", "提示付款申请", "NES", "到期或逾期向承兑人发起提示付款");
        putMsg(map, "NES.012.001", "追索通知申请", "NES", "拒付后向前手发起追索通知");
        putMsg(map, "NES.013.001", "追索清偿申请", "NES", "被追索人发起清偿应答");
        putMsg(map, "NES.014.001", "撤票申请", "NES", "出票人撤销尚未签收（未用退回）的票据");
        putMsg(map, "NES.015.001", "不得转让标记撤销申请", "NES", "撤销已登记的不得转让（EM01）标记");
        putMsg(map, "NES.016.001", "主动付款申请", "NES", "承兑人主动发起票据付款或替代在途提示付款");
        // CIM 通用交互与信息
        putMsg(map, "CIM.001.002", "通用确认报文", "CIM", "票交所同步回执/协议与业务确认");
        putMsg(map, "CIM.002.002", "通用撤销申请/通知", "CIM", "撤销待应答的业务申请并通知对手");
        putMsg(map, "CIM.003.002", "通用业务转发通知", "CIM", "票交所将业务申请转发给应答方");
        putMsg(map, "CIM.004.002", "通用应答报文", "CIM", "应答方签收（SU00）或拒签（SU01）及结果回推");
        putMsg(map, "CIM.018.001", "通用业务通知（NT）", "CIM", "NT01-NT12 自动提示付款、自动应答、日终清退与清算结果通知");
        putMsg(map, "CIM.019.001", "票据信息变更通知（AR）", "CIM", "AR01-AR15 票据作废、撤票、逾期、追偿、保证、冻结与场务状态变更通知");
        putMsg(map, "CIM.023.001", "司法冻结/解冻申请", "CIM", "司法冻结与解除冻结操作");
        putMsg(map, "CIM.024.001", "票据详细信息查询申请", "CIM", "查询实时票面信息（CQT01/CQT03）");
        putMsg(map, "CIM.025.001", "票据详细信息通知/答复", "CIM", "返回票面、主体与 HistoryInf 流转历史");
        putMsg(map, "CIM.031.001", "贸易背景信息登记", "CIM", "出票（BB01）/背书（BB02）合同发票等贸易背景登记");
        putMsg(map, "CIM.032.001", "贸易背景信息查询申请", "CIM", "查询已登记的贸易背景与凭证信息");
        putMsg(map, "CIM.033.001", "贸易背景信息查询答复", "CIM", "返回已登记的贸易背景与凭证信息");
        // CAS 清算结算
        putMsg(map, "CAS.001.002", "通用结算结果通知", "CAS", "DVP 实时清算/结清结果通知（RE1011..RE4022）");
        putMsg(map, "CAS.002.002", "票据业务资金清算排队通知", "CAS", "DVP 资金清算进入排队状态通知");
        putMsg(map, "CAS.016.001", "资金清算结果通知", "CAS", "资金清算行处理结果通知");
        // CES 票据交易与再贴现
        putMsg(map, "CES.001.002", "转贴现对话报价申请", "CES", "发起/修改转贴现对话报价（BT01）");
        putMsg(map, "CES.002.002", "转贴现对话报价转发", "CES", "向对手行转发转贴现对话报价");
        putMsg(map, "CES.003.002", "转贴现成交单通知", "CES", "转贴现交易达成通知双方");
        putMsg(map, "CES.004.002", "质押式回购对话报价申请", "CES", "发起/修改质押式回购报价（BT02）");
        putMsg(map, "CES.005.002", "质押式回购对话报价转发", "CES", "转发质押式回购报价");
        putMsg(map, "CES.006.002", "质押式回购成交单通知", "CES", "质押式回购成交通知双方");
        putMsg(map, "CES.007.002", "买断式回购对话报价申请", "CES", "发起/修改买断式回购报价（BT03）");
        putMsg(map, "CES.008.002", "买断式回购对话报价转发", "CES", "转发买断式回购报价");
        putMsg(map, "CES.009.002", "买断式回购成交单通知", "CES", "买断式回购成交通知双方");
        putMsg(map, "CES.010.002", "交易通用确认报文", "CES", "CES 交易族专用确认回执");
        putMsg(map, "CES.011.002", "对话报价应答申请", "CES", "对话报价成交（RecCmd=0）或终止（RecCmd=1）");
        putMsg(map, "CES.012.002", "对话报价终止通知", "CES", "手工终止（RefCmd=0）或超时终止（RefCmd=1）");
        putMsg(map, "CES.013.002", "转贴现询价申请", "CES", "向定向/全市场发起转贴现询价");
        putMsg(map, "CES.014.002", "转贴现询价转发", "CES", "转发转贴现询价");
        putMsg(map, "CES.015.002", "质押式回购询价申请", "CES", "发起质押式回购询价");
        putMsg(map, "CES.016.002", "质押式回购询价转发", "CES", "转发质押式回购询价");
        putMsg(map, "CES.017.002", "买断式回购询价申请", "CES", "发起买断式回购询价");
        putMsg(map, "CES.018.002", "买断式回购询价转发", "CES", "转发买断式回购询价");
        putMsg(map, "CES.019.002", "询价终止申请/通知", "CES", "撤销或终止询价单");
        putMsg(map, "CES.020.002", "再贴现质押式回购申请", "CES", "向人行发起质押式再贴现申请（RBT02）");
        putMsg(map, "CES.021.002", "再贴现质押式回购审批通知", "CES", "人行审批通过或退回通知");
        putMsg(map, "CES.022.002", "再贴现买断申请", "CES", "向人行发起买断式再贴现申请（RBT01，ST02）");
        putMsg(map, "CES.023.002", "再贴现买断审批通知", "CES", "人行买断再贴现审批结果通知");
        putMsg(map, "CES.024.002", "再贴现退回/拒绝通知", "CES", "人行退回再贴现申请通知");
        putMsg(map, "CES.025.002", "再贴现申请作废", "CES", "作废待审批的再贴现申请");
        putMsg(map, "CES.026.002", "再贴现授信额度通知", "CES", "人行下发再贴现授信额度（余额/月度）");
        putMsg(map, "CES.027.002", "再贴现受理关系通知", "CES", "人行下发再贴现受理关系");
        putMsg(map, "CES.028.002", "点击成交报价申请", "CES", "发布点击成交报价");
        putMsg(map, "CES.029.002", "点击成交报价转发", "CES", "向对手范围转发点击报价");
        putMsg(map, "CES.030.002", "点击成交应答申请", "CES", "响应点击成交报价（支持部分成交）");
        putMsg(map, "CES.031.002", "点击成交撤销申请", "CES", "撤销未成交的点击报价");
        putMsg(map, "CES.032.002", "点击成交状态通知", "CES", "点击报价状态变更/过期通知（OS02）");
        putMsg(map, "CES.033.002", "匿名点击回购报价申请", "CES", "发起匿名点击正/逆回购报价");
        putMsg(map, "CES.034.002", "匿名点击回购撮合通知", "CES", "匿名点击撮合成交通知");
        putMsg(map, "CES.035.002", "匿名点击提票申请", "CES", "匿名回购成交后提交质押票据清单");
        putMsg(map, "CES.036.002", "匿名点击撤销申请", "CES", "撤销匿名点击未成交报价");
        putMsg(map, "CES.037.002", "匿名点击状态通知", "CES", "匿名报价/成交状态通知（AQS04/DS05）");
        // CCM 公共控制
        putMsg(map, "CCM.001.002", "营业日历调整通知", "CCM", "下发营业日/节假日日历");
        putMsg(map, "CCM.002.002", "公共数据变更通知", "CCM", "下发公共基础数据变更");
        putMsg(map, "CCM.004.002", "系统状态变更通知", "CCM", "切日或切换 SS00/SS01 系统状态通知");
        putMsg(map, "CCM.005.002", "登录/退出申请", "CCM", "渠道级登录（TM00）或退出（TM01）申请");
        putMsg(map, "CCM.006.002", "登录/退出应答", "CCM", "渠道登录/退出结果回执");
        putMsg(map, "CCM.007.002", "强制退出通知", "CCM", "票交所强制踢出在线渠道");
        putMsg(map, "CCM.008.002", "自由格式信息", "CCM", "渠道间或与票交所自由格式消息及附件");
        putMsg(map, "CCM.009.002", "通用查询书", "CCM", "渠道间业务查询书");
        putMsg(map, "CCM.010.002", "通用查复书", "CCM", "针对 CCM.009 的业务查复书");
        putMsg(map, "CCM.013.002", "数字证书变更通知/上送", "CCM", "证书绑定（CC00）/撤销（CC02）及票交所证书下发");
        putMsg(map, "CCM.014.002", "渠道运行状态变更通知", "CCM", "全市场广播渠道故障（FA00）/正常（FA01）");
        // PKM 安全控制
        putMsg(map, "PKM.001.001", "系统加密公钥申请", "PKM", "渠道申请获取票交所 SM2 加密公钥");
        putMsg(map, "PKM.002.001", "系统加密公钥应答", "PKM", "返回票交所 SM2 加密公钥（DER HEX）");
        putMsg(map, "PKM.003.001", "参与者公钥登记", "PKM", "渠道登记自身 SM2 加密/签名公钥");
        putMsg(map, "PKM.004.001", "系统密钥更新通知", "PKM", "票交所轮换系统 SM2 加密公钥通知");
        // MEM 主体管理与 PAM 主动管理
        putMsg(map, "MEM.001.002", "业务办理渠道信息通知", "MEM", "全市场广播业务办理渠道主数据变更");
        putMsg(map, "MEM.002.002", "机构参与者信息通知", "MEM", "全市场广播机构参与者公开主数据变更");
        putMsg(map, "MEM.003.002", "机构参与者交易员信息通知", "MEM", "广播非平台直连渠道交易员主数据变更");
        putMsg(map, "MEM.004.002", "机构参与者新原关系通知", "MEM", "全市场广播机构新原承接关系变更");
        putMsg(map, "MEM.005.002", "创建修改机构参与者通知", "MEM", "向机构所属渠道定向下发全量主数据");
        putMsg(map, "MEM.006.001", "机构参与者信息维护申请", "MEM", "渠道上送机构参与者联系/地址/LEI 等维护申请");
        putMsg(map, "MEM.007.001", "企业参与者信息维护申请", "MEM", "渠道上送企业开户（CC00）/分项维护（CC01）/注销（CC02）");
        putMsg(map, "MEM.008.001", "业务参与者信息查询申请", "MEM", "查询业务参与者基础信息");
        putMsg(map, "MEM.009.001", "业务参与者信息查询应答", "MEM", "业务参与者信息查询结果应答");
        putMsg(map, "MEM.011.001", "业务参与者支付信用查询申请", "MEM", "查询业务参与者支付信用信息");
        putMsg(map, "MEM.012.001", "业务参与者支付信用查询应答", "MEM", "业务参与者支付信用查询结果应答");
        putMsg(map, "MEM.013.001", "企业参与者补充信息登记确认", "MEM", "企业参与者补充信息登记与确认");
        putMsg(map, "PAM.001.001", "主动管理申请", "PAM", "企业主办/普通主动管理账户开通变更申请");
        putMsg(map, "PAM.002.001", "主动管理维护申请", "PAM", "主动管理账户信息维护申请");
        putMsg(map, "PAM.003.001", "主动管理权限维护申请", "PAM", "主动管理权限维护申请");
        putMsg(map, "PAM.004.001", "主动管理通知", "PAM", "主动管理变更结果下行通知");
        return map;
    }

    private void putMsg(
        Map<String, MessageMeta> map,
        String code,
        String name,
        String family,
        String summary
    ) {
        map.put(code, new MessageMeta(code, name, family, summary));
    }

    private Map<String, Map<String, Object>> buildCodeCatalog() {
        Map<String, Map<String, Object>> codes = new LinkedHashMap<String, Map<String, Object>>();
        putCode(codes, "ME02", "票据介质", "电子票据（CPES 电票）");
        putCode(codes, "AC01", "票据种类", "银行承兑汇票 / 财务公司承兑汇票");
        putCode(codes, "AC02", "票据种类", "商业承兑汇票");
        putCode(codes, "SU00", "签收标志", "同意签收");
        putCode(codes, "SU01", "签收标志", "拒绝签收");
        putCode(codes, "EM00", "不得转让标志", "可再转让");
        putCode(codes, "EM01", "不得转让标志", "不得转让");
        putCode(codes, "ST01", "清算方式", "线上清算（DVP）");
        putCode(codes, "ST02", "清算方式", "线下清算（FOP）");
        putCode(codes, "PS00", "代理签名标志", "非代理签名（企业自签）");
        putCode(codes, "PS01", "代理签名标志", "代理签名");
        putCode(codes, "SS00", "系统运行状态", "日间营业阶段");
        putCode(codes, "SS01", "系统运行状态", "日终批处理阶段");
        putCode(codes, "TM00", "登录退出类型", "渠道登录");
        putCode(codes, "TM01", "登录退出类型", "渠道退出");
        putCode(codes, "CC00", "证书变更类型", "证书绑定 / 新增启用");
        putCode(codes, "CC02", "证书变更类型", "证书撤销 / 停用");
        putCode(codes, "FA00", "渠道运行状态", "渠道故障（拒绝业务入站）");
        putCode(codes, "FA01", "渠道运行状态", "渠道恢复正常");
        putCode(codes, "FT00", "公共数据生效类型", "当日立即生效");
        putCode(codes, "FT01", "公共数据生效类型", "指定日期生效");
        putCode(codes, "BC08", "业务类型", "买断式贴现");
        putCode(codes, "BC09", "业务类型", "回购式贴现");
        putCode(codes, "BC14", "业务类型", "拒付追索");
        putCode(codes, "BT01", "交易业务类型", "转贴现（买断）");
        putCode(codes, "BT02", "交易业务类型", "质押式回购");
        putCode(codes, "BT03", "交易业务类型", "买断式回购");
        putCode(codes, "RBT01", "再贴现类型", "买断式再贴现（仅 ST02）");
        putCode(codes, "RBT02", "再贴现类型", "质押式再贴现回购");
        putCode(codes, "TDD01", "交易方向", "买入");
        putCode(codes, "TDD02", "交易方向", "卖出");
        putCode(codes, "CRD01", "回购方向", "逆回购（资金融出/收票）");
        putCode(codes, "CRD02", "回购方向", "正回购（资金融入/出票）");
        putCode(codes, "TT01", "交易方式", "询价 / 对话报价");
        putCode(codes, "TT02", "交易方式", "匿名点击");
        putCode(codes, "TT03", "交易方式", "点击成交");
        putCode(codes, "TS01", "结算速度", "T+0 清算（仅 ST01）");
        putCode(codes, "TS02", "结算速度", "T+1 清算（允许 ST01/ST02）");
        putCode(codes, "TS03", "结算速度", "T+0 实时（仅 ST01）");
        putCode(codes, "CQT01", "查询类型", "票据基本信息查询");
        putCode(codes, "CQT03", "查询类型", "票据正面与流转详情查询");
        putCode(codes, "BB01", "贸易背景行为", "出票登记贸易背景");
        putCode(codes, "BB02", "贸易背景行为", "背书转让贸易背景");
        putCode(codes, "RS01", "风险状态", "挂失止付");
        putCode(codes, "RS02", "风险状态", "公示催告");
        putCode(codes, "RS03", "风险状态", "司法冻结");
        putCode(codes, "RS04", "风险状态", "争议票据");
        putCode(codes, "RS05", "风险状态", "除权判决");
        putCode(codes, "RS06", "风险状态", "其他风险止付");
        putCode(codes, "AR01", "票据信息变更通知(CIM.019)", "票据作废（到期 T-1 日终待收票作废）");
        putCode(codes, "AR02", "票据信息变更通知(CIM.019)", "未用退回（NES.014 撤票成功）");
        putCode(codes, "AR03", "票据信息变更通知(CIM.019)", "票据权利已逾失效日（到期日日终逾期推进）");
        putCode(codes, "AR04", "票据信息变更通知(CIM.019)", "票据追偿清偿结果（NES.013 DVP 成功）");
        putCode(codes, "AR05", "票据信息变更通知(CIM.019)", "增加保证人（NES.004 承兑保证签收成功）");
        putCode(codes, "AR07", "票据信息变更通知(CIM.019)", "票据或有追偿（提示付款清算失败）");
        putCode(codes, "AR09", "票据信息变更通知(CIM.019)", "票据冻结/冻结解除登记（CIM.023）");
        putCode(codes, "AR10", "票据信息变更通知(CIM.019)", "场务状态变更");
        putCode(codes, "AR11", "票据信息变更通知(CIM.019)", "回购式贴现已逾赎回截止日");
        putCode(codes, "NT01", "通用业务通知(CIM.018)", "自动提示付款发起（到期日 10:00）");
        putCode(codes, "NT04", "通用业务通知(CIM.018)", "自动付款确认应答（拒绝）");
        putCode(codes, "NT05", "通用业务通知(CIM.018)", "自动提示付款应答（日终自动拒付/主动付款替代）");
        putCode(codes, "NT06", "通用业务通知(CIM.018)", "到期清退（到期前一日 CR03）");
        putCode(codes, "NT07", "通用业务通知(CIM.018)", "日终清退（日终未应答 CR02）");
        putCode(codes, "NT10", "通用业务通知(CIM.018)", "跨渠道清算成功通知（R20）");
        putCode(codes, "NT11", "通用业务通知(CIM.018)", "资金清算行处理结果（扣款确认失败 R21/R23）");
        putCode(codes, "RE1011", "清算业务代码", "转贴现首期清算完成");
        putCode(codes, "RE1021", "清算业务代码", "质押式回购首期清算完成");
        putCode(codes, "RE1022", "清算业务代码", "质押式回购到期解押清算");
        putCode(codes, "RE1031", "清算业务代码", "买断式回购首期清算完成");
        putCode(codes, "RE1032", "清算业务代码", "买断式回购到期返还清算");
        putCode(codes, "RE3022", "清算业务代码", "再贴现回购到期清算");
        putCode(codes, "RE4022", "清算业务代码", "回购式贴现赎回清算");
        putCode(codes, "OS01", "点击报价状态", "报价有效");
        putCode(codes, "OS02", "点击报价状态", "报价已过期/日终失效");
        putCode(codes, "AQS04", "匿名报价状态", "匿名报价已失效");
        putCode(codes, "DS05", "匿名成交状态", "匿名成交超时失效");
        return codes;
    }

    private void putCode(
        Map<String, Map<String, Object>> map,
        String code,
        String group,
        String meaning
    ) {
        Map<String, Object> item = new LinkedHashMap<String, Object>();
        item.put("code", code);
        item.put("group", group);
        item.put("meaning", meaning);
        map.put(code, item);
    }

    private Map<String, String> buildXmlTagCatalog() {
        Map<String, String> tags = new LinkedHashMap<String, String>();
        tags.put("MsgId", "报文标识组件");
        tags.put("OrgnlMsgId", "原报文标识组件");
        tags.put("CreDtTm", "报文创建时间");
        tags.put("MainBody", "报文主体（签名覆盖区）");
        tags.put("PtcptSgntr", "参与机构电子签名");
        tags.put("CdesSgntr", "票交所系统电子签名");
        tags.put("DraftBasicInf", "票据基础信息");
        tags.put("CdNo", "30位票据包号");
        tags.put("CdRange", "子票区间（起,止）");
        tags.put("RecRange", "追索/处理子票区间");
        tags.put("CdAmt", "票面金额");
        tags.put("StdAmt", "标准金额（分包单位）");
        tags.put("CdMedia", "票据介质（ME02电票）");
        tags.put("CdType", "票据种类（AC01/AC02）");
        tags.put("CdSplit", "可拆分标志");
        tags.put("IssDt", "出票日期");
        tags.put("DueDt", "汇票到期日");
        tags.put("BnedMtmrk", "不得转让标记（EM00/EM01）");
        tags.put("BnedMtmrkInf", "不得转让标记组件");
        tags.put("DwrInf", "出票人信息");
        tags.put("AcptPsnInf", "承兑人信息");
        tags.put("PyeeInf", "收款人信息");
        tags.put("RlvBnkInf", "承兑人开户行信息");
        tags.put("DsctBnkInf", "贴现行信息");
        tags.put("BedInf", "背书人信息");
        tags.put("BBedInf", "被背书人信息");
        tags.put("SgnPsnInf", "签收人/应答人信息");
        tags.put("AplPsnInf", "撤销申请人信息");
        tags.put("AppBrId", "6位业务办理渠道号");
        tags.put("DrtPtcptInf", "直接参与者信息（金融机构）");
        tags.put("NoDrtPtcptInf", "非直接参与者信息（企业）");
        tags.put("PtcptId", "9位直接参与者代码");
        tags.put("SocCode", "统一社会信用代码");
        tags.put("DistTp", "识别类型");
        tags.put("AcctInf", "账户信息");
        tags.put("AcctNo", "账号");
        tags.put("AcctSvcr", "12位开户行行号");
        tags.put("CdAcctInf", "票据账户信息");
        tags.put("BrAcctInf", "银行结算账户信息");
        tags.put("SgntrMk", "签章标记组件");
        tags.put("PrxySgntr", "代理签名标记（PS00/PS01）");
        tags.put("SgnUpInf", "应答签收信息");
        tags.put("SgnUpMk", "签收标志（SU00同意/SU01拒绝）");
        tags.put("SgnUpCode", "拒签原因代码");
        tags.put("UcondlConsgnmtMrk", "无条件委托付款标志");
        tags.put("BusiInf", "业务明细信息");
        tags.put("BusiCategory", "业务分类代码");
        tags.put("BusiType", "业务类型（BC08/BC09等）");
        tags.put("SetMode", "清算方式（ST01线上/ST02线下）");
        tags.put("SetAmt", "首期结算金额");
        tags.put("SetAmt2", "到期结算金额");
        tags.put("BuyAmt", "成交票面总额");
        tags.put("DsctInt", "贴现利息");
        tags.put("DsctRate", "贴现年利率");
        tags.put("PayInt", "应付利息");
        tags.put("YieldRate", "交易利率/收益率");
        tags.put("TrdDir", "交易方向（TDD01买/TDD02卖）");
        tags.put("TrdType", "交易方式（TT01/TT02/TT03）");
        tags.put("TrdScope", "交易范围");
        tags.put("SendRange", "询价发送范围");
        tags.put("SndList", "定向发送机构清单");
        tags.put("AddBlist", "询价补充票据列表");
        tags.put("QuoteOp", "报价操作类型（0新增/1修改）");
        tags.put("RecCmd", "报价应答指令（0成交/1终止）");
        tags.put("RefCmd", "终止原因（0手工/1超时）");
        tags.put("QuoteInf", "点击报价汇总信息");
        tags.put("UsrId", "交易员/经办人标识");
        tags.put("ComfirmUsrId", "复核确认员标识");
        tags.put("HistoryInf", "票据流转历史链");
        tags.put("EndorTp", "历史背书/业务行为类型");
        tags.put("BizCtrlInf", "业务控制回执信息");
        tags.put("DlvOrderNo", "清算交割指令号");
        tags.put("ExtInfs", "扩展信息列表");
        tags.put("ExtInf", "单条扩展属性");
        tags.put("MbrId", "6位渠道成员标识");
        tags.put("TpMk", "登录退出类型（TM00/TM01）");
        tags.put("FileSuffix", "附件文件后缀");
        tags.put("CmonDtTp", "公共数据类型");
        tags.put("QryId", "查询书编号");
        tags.put("RspnId", "查复书编号");
        tags.put("QryDt", "查询日期");
        tags.put("ReqMsgInf", "嵌套原申请报文片段");
        tags.put("RrIdRel", "承接关系机构映射");
        return tags;
    }

    private Map<String, Map<String, String>> buildErrorCodeCatalog() {
        Map<String, Map<String, String>> errors = new LinkedHashMap<String, Map<String, String>>();
        putErr(errors, "DVP_ON_HOLIDAY", "非营业日禁止 DVP 线上清算", "检查当前仿真器业务日是否落在周末/节假日，或在日终/业务日页面调整到工作日，或改用 ST02 线下清算。");
        putErr(errors, "XML_BOM_INVALID", "报文包含 UTF-8 BOM 头（EF BB BF）", "改为无 BOM 的 UTF-8 编码，确保第 0 字节为 <?xml。");
        putErr(errors, "XML_LEADING_WHITESPACE_INVALID", "XML 报文首字符存在空格或换行", "移除 <?xml 前的所有前导空白字符。");
        putErr(errors, "XML_DECLARATION_REQUIRED", "缺少标准 UTF-8 XML 声明", "在 <Document> 前紧凑拼接 <?xml version=\"1.0\" encoding=\"UTF-8\"?>。");
        putErr(errors, "BODY_LENGTH_MISMATCH", "191B 报头声明正文长度与实际 UTF-8 字节数不一致", "按 UTF-8 字节数（非 Java String.length() 字符数）重算 8 位左补零 BodyLength。");
        putErr(errors, "BODY_CHECKSUM_MISMATCH", "191B 报头 SHA-256 摘要与正文不匹配", "对包含 <?xml ...?> 在内的完整紧凑 UTF-8 报文字节重算 64 位小写 SHA-256。");
        putErr(errors, "MESSAGE_ID_CONFLICT", "不同渠道复用了相同的 33 位 MsgId", "确保 MsgId 前 6 位为当前发送渠道号且同日流水号全局唯一。");
        putErr(errors, "CERTIFICATE_NOT_BOUND", "渠道未完成 CCM.013.002 数字证书绑定", "前往仿真器「公共控制」完成该渠道的 CCM.013 CC00 证书绑定，或在测试期于「参数配置」关闭证书门禁。");
        putErr(errors, "CHANNEL_NOT_LOGGED_IN", "渠道尚未通过 CCM.005.002 登录或已被强制退出", "在「业务主体 -> 渠道与关系」发送 CCM.005 登录，或使用 IDEA 渠道体检核查会话状态。");
        putErr(errors, "PKM_KEY_NOT_REGISTERED", "渠道尚未完成 PKM.003 公钥登记", "通过业务系统上送 PKM.003.001 登记 SM2 公钥，或在「安全控制」核查登记状态。");
        putErr(errors, "CHANNEL_FAULT", "渠道当前被 CCM.014 标记为 FA00 故障状态", "在「公共控制」发送 CCM.014 将该渠道恢复为 FA01 正常。");
        putErr(errors, "OUTSIDE_BUSINESS_WINDOW", "当前真实时间不在仿真器营业窗口内", "在「参数配置」调大日间处理窗口（business.window.daytime）即可继续加班联调。");
        putErr(errors, "PAST_SETTLEMENT_CUTOFF", "已过当日结算指令截止时点（DVP）", "在「参数配置」延后结算截止时点（business.window.cutoff），或改用 ST02 线下清算。");
        putErr(errors, "SAME_LEGAL_ENTITY_NOT_ALLOWED", "同法人主体禁止出票/收款（统一社会信用代码相同）", "AC01 要求出票人 ≠ 收款人，AC02 要求承兑人 ≠ 收款人，请更换不同统一社会信用代码的企业。");
        putErr(errors, "BILL_FROZEN", "票据处于司法冻结或止付风险状态", "检查票据主档 frozen_flag / stop_payment_flag / risk_status，需先解冻或恢复正常后再流转。");
        return errors;
    }

    private void putErr(
        Map<String, Map<String, String>> map,
        String code,
        String cause,
        String fix
    ) {
        Map<String, String> item = new LinkedHashMap<String, String>();
        item.put("code", code);
        item.put("cause", cause);
        item.put("fix", fix);
        map.put(code, item);
    }

    private static final class MessageMeta {
        private final String code;
        private final String name;
        private final String family;
        private final String summary;

        private MessageMeta(String code, String name, String family, String summary) {
            this.code = code;
            this.name = name;
            this.family = family;
            this.summary = summary;
        }
    }

    private static final class GeneratedSample {
        private final String compactXml;
        private final String prettyXml;
        private final List<Map<String, Object>> fields;

        private GeneratedSample(
            String compactXml,
            String prettyXml,
            List<Map<String, Object>> fields
        ) {
            this.compactXml = compactXml;
            this.prettyXml = prettyXml;
            this.fields = fields;
        }
    }

    private static final class FacetInfo {
        private String base = "string";
        private int minLength = 1;
        private boolean hasMinLength = false;
        private int maxLength = 0;
        private String pattern = "";
        private int totalDigits = 0;
        private int fractionDigits = -1;
    }

    private static final class SchemaChildSpec {
        private final Element element;
        private final String choiceGroup;

        private SchemaChildSpec(Element element, String choiceGroup) {
            this.element = element;
            this.choiceGroup = choiceGroup;
        }
    }

    private static final class SampleContext {
        private final LocalDate businessDate;
        private final LocalDateTime now;
        private final String msgId;
        private final String channelCode;
        private final String participantCode;
        private final String packageNo;
        private final Map<String, String> tagCatalog;

        private SampleContext(
            LocalDate businessDate,
            LocalDateTime now,
            String msgId,
            String channelCode,
            String participantCode,
            String packageNo,
            Map<String, String> tagCatalog
        ) {
            this.businessDate = businessDate;
            this.now = now;
            this.msgId = msgId;
            this.channelCode = channelCode;
            this.participantCode = participantCode;
            this.packageNo = packageNo;
            this.tagCatalog = tagCatalog;
        }

        private String tagChineseName(String tag) {
            String direct = tagCatalog.get(tag);
            if (direct != null) {
                return direct;
            }
            for (Map.Entry<String, String> entry : tagCatalog.entrySet()) {
                if (entry.getKey().equalsIgnoreCase(tag)) {
                    return entry.getValue();
                }
            }
            return "";
        }
    }

    private static final class XsdSchemaModel {
        private final Map<String, Element> globalElements = new LinkedHashMap<String, Element>();
        private final Map<String, Element> complexTypes = new LinkedHashMap<String, Element>();
        private final Map<String, Element> simpleTypes = new LinkedHashMap<String, Element>();

        private static XsdSchemaModel parse(Element schemaRoot) {
            XsdSchemaModel model = new XsdSchemaModel();
            for (Element child : directElementChildren(schemaRoot)) {
                String local = localName(child);
                String name = child.getAttribute("name");
                if (name == null || name.isEmpty()) {
                    continue;
                }
                if ("element".equals(local)) {
                    model.globalElements.put(name, child);
                } else if ("complexType".equals(local)) {
                    model.complexTypes.put(name, child);
                } else if ("simpleType".equals(local)) {
                    model.simpleTypes.put(name, child);
                }
            }
            return model;
        }
    }
}
