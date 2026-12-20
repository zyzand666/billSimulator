package com.finance.billsim.service;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.ChannelCertificateRecord;
import com.finance.billsim.domain.MessagePayloadRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.protocol.ProtocolException;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.protocol.TransportHeaderCodec;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * 面向开发者与测试工程师的高频提效原子工具内核实现：
 * <ol>
 *   <li>{@code cpes_protocol_crypto_helper}：191B 报头离线编解码、合规标识生成、SM2/PKCS#7 签名与验签诊断；</li>
 *   <li>{@code cpes_diff_xml}：报文 XML 语义级对比（缺失/多余/顺序偏差/值差异）；</li>
 *   <li>{@code cpes_calculate_cpes_formula}：CPES V1.4 贴现/转贴现/回购/再贴现/拆包区间高精度试算；</li>
 *   <li>{@code cpes_wait_and_assert}：短超时服务端轮询等待与条件断言。</li>
 * </ol>
 */
@Service
public class AiDeveloperAndQaToolsService {
    private static final Pattern PTCPT_SGNTR_PATTERN = Pattern.compile("(?s)<PtcptSgntr>(.*?)</PtcptSgntr>");
    private static final Pattern CDES_SGNTR_PATTERN = Pattern.compile("(?s)<CdesSgntr>(.*?)</CdesSgntr>");
    private static final Pattern XML_NS_CODE_PATTERN = Pattern.compile("urn:cpes:([A-Za-z]{3}\\.[0-9]{3}\\.[0-9]{3})");
    private static final Pattern XML_MSG_ID_PATTERN = Pattern.compile("<MsgId>\\s*<Id>\\s*([0-9]{33})\\s*</Id>");
    private static final Pattern SIX_DIGIT_PATTERN = Pattern.compile("^[0-9]{6}$");
    private static final Pattern PACKAGE_NO_PATTERN = Pattern.compile("^([56])([0-9]{12})([0-9]{8})([0-9]{8})([0-9])$");
    private static final BigDecimal DEFAULT_STD_AMT = new BigDecimal("0.01");
    private static final int MAX_DIFF_ITEMS = 120;

    private final TransportHeaderCodec headerCodec;
    private final TransportHeaderFactory headerFactory;
    private final Ccm013CertificateService certificateService;
    private final PtcptSignatureService ptcptSignatureService;
    private final ChannelCertificateService channelCertificateService;
    private final BusinessDateProvider businessDateProvider;
    private final TradeSupportService tradeSupportService;
    private final IdeDictionaryAndSampleService dictionaryAndSampleService;
    private final MessageMapper messageMapper;
    private final BusinessMapper businessMapper;
    private final DownlinkManagementService downlinkManagementService;
    private final ManualApprovalService manualApprovalService;

    @Autowired
    public AiDeveloperAndQaToolsService(
        TransportHeaderCodec headerCodec,
        TransportHeaderFactory headerFactory,
        Ccm013CertificateService certificateService,
        PtcptSignatureService ptcptSignatureService,
        ChannelCertificateService channelCertificateService,
        BusinessDateProvider businessDateProvider,
        TradeSupportService tradeSupportService,
        IdeDictionaryAndSampleService dictionaryAndSampleService,
        MessageMapper messageMapper,
        BusinessMapper businessMapper,
        DownlinkManagementService downlinkManagementService,
        ManualApprovalService manualApprovalService
    ) {
        this.headerCodec = headerCodec;
        this.headerFactory = headerFactory;
        this.certificateService = certificateService;
        this.ptcptSignatureService = ptcptSignatureService;
        this.channelCertificateService = channelCertificateService;
        this.businessDateProvider = businessDateProvider;
        this.tradeSupportService = tradeSupportService;
        this.dictionaryAndSampleService = dictionaryAndSampleService;
        this.messageMapper = messageMapper;
        this.businessMapper = businessMapper;
        this.downlinkManagementService = downlinkManagementService;
        this.manualApprovalService = manualApprovalService;
    }

    // ==================== 1. 协议报头与 SM2/PKCS#7 密码助手 ====================

    public Map<String, Object> protocolCryptoHelper(Map<String, Object> args) {
        String mode = requireString(args, "mode", "模式").toUpperCase(Locale.ROOT);
        if ("DECODE_HEADER".equals(mode)) {
            return decodeHeader(args);
        }
        if ("ENCODE_HEADER".equals(mode)) {
            return encodeHeader(args);
        }
        if ("GENERATE_IDS".equals(mode)) {
            return generateOrValidateIds(args);
        }
        if ("VERIFY_SIGNATURE".equals(mode)) {
            return verifySignature(args);
        }
        if ("SIGN_PREVIEW".equals(mode)) {
            return signPreview(args);
        }
        throw new AiAccessException(
            HttpStatus.BAD_REQUEST,
            "INVALID_CRYPTO_MODE",
            "mode 仅支持 DECODE_HEADER / ENCODE_HEADER / GENERATE_IDS / VERIFY_SIGNATURE / SIGN_PREVIEW"
        );
    }

    private Map<String, Object> decodeHeader(Map<String, Object> args) {
        byte[] rawBytes = resolveInputBytes(args);
        if (rawBytes.length < TransportHeaderCodec.HEADER_LENGTH) {
            throw new AiAccessException(
                HttpStatus.BAD_REQUEST,
                "HEADER_TOO_SHORT",
                "输入长度仅 " + rawBytes.length + " 字节，不足 191 字节标准传输头"
            );
        }
        TransportHeader header = headerCodec.parseHeaderOnly(rawBytes);
        byte[] bodyBytes = Arrays.copyOfRange(rawBytes, TransportHeaderCodec.HEADER_LENGTH, rawBytes.length);
        String actualSha256 = bodyBytes.length == 0 ? "" : headerCodec.sha256(bodyBytes);
        boolean lengthMatch = bodyBytes.length == header.getBodyLength();
        boolean checksumMatch = bodyBytes.length > 0 && actualSha256.equalsIgnoreCase(header.getBodyChecksum());

        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("mode", "DECODE_HEADER");
        out.put("headerLength", TransportHeaderCodec.HEADER_LENGTH);
        out.put("headerFields", headerToMap(header));
        out.put("actualBodyByteLength", bodyBytes.length);
        out.put("actualSha256", actualSha256);
        out.put("lengthMatch", lengthMatch);
        out.put("checksumMatch", checksumMatch);
        out.put("integrityOk", lengthMatch && checksumMatch);
        if (!lengthMatch || !checksumMatch) {
            List<String> hints = new ArrayList<String>();
            if (!lengthMatch) {
                hints.add("报头声明长度 " + header.getBodyLength() + " 字节，实际正文 UTF-8 字节长为 " + bodyBytes.length + "（注意：CPES 要求按 UTF-8 字节数而非字符数，且须含 <?xml ...?> 声明）");
            }
            if (!checksumMatch) {
                hints.add("报头 SHA-256 与实际正文不一致：期望 " + actualSha256 + "，报头为 " + header.getBodyChecksum());
            }
            out.put("diagnosticHints", hints);
        }
        return out;
    }

    private Map<String, Object> encodeHeader(Map<String, Object> args) {
        String xml = strArg(args, "xml");
        if (isBlank(xml)) {
            xml = strArg(args, "payload");
        }
        if (isBlank(xml)) {
            throw new AiAccessException(HttpStatus.BAD_REQUEST, "XML_REQUIRED", "ENCODE_HEADER 需提供 xml（或 payload）文本");
        }
        String cleanXml = xml.trim();
        if (cleanXml.startsWith("{H:") && cleanXml.length() > TransportHeaderCodec.HEADER_LENGTH) {
            cleanXml = cleanXml.substring(TransportHeaderCodec.HEADER_LENGTH);
        }
        String direction = trimToEmpty(strArg(args, "direction")).toUpperCase(Locale.ROOT);
        if (!"D".equals(direction)) {
            direction = "U";
        }
        String senderChannel = trimToEmpty(strArg(args, "senderChannelCode"));
        String msgId = extractFirstGroup(XML_MSG_ID_PATTERN, cleanXml);
        if (senderChannel.isEmpty() && msgId != null && msgId.length() >= 6) {
            senderChannel = msgId.substring(0, 6);
        }
        if (senderChannel.isEmpty()) {
            senderChannel = "D".equals(direction) ? "000000" : "100596";
        }
        String receiverChannel = trimToEmpty(strArg(args, "receiverChannelCode"));
        if (receiverChannel.isEmpty()) {
            receiverChannel = "D".equals(direction) ? "100596" : "000000";
        }
        String msgCode = dictionaryAndSampleService.normalizeMessageCode(strArg(args, "messageCode"));
        if (msgCode.isEmpty()) {
            String fromNs = extractFirstGroup(XML_NS_CODE_PATTERN, cleanXml);
            if (fromNs != null) {
                msgCode = fromNs.toUpperCase(Locale.ROOT);
            }
        }
        if (msgCode.isEmpty()) {
            throw new AiAccessException(HttpStatus.BAD_REQUEST, "MESSAGE_CODE_REQUIRED", "请提供 messageCode（如 NES.006.001）");
        }
        String transportMsgId = trimToEmpty(strArg(args, "transportMessageId"));
        if (transportMsgId.isEmpty()) {
            transportMsgId = (msgId != null && msgId.length() >= 20)
                ? msgId.substring(msgId.length() - 20)
                : String.format("%020d", System.currentTimeMillis() % 100000000000L);
        }
        TransportHeader header = headerFactory.outgoing(
            msgCode,
            transportMsgId,
            senderChannel,
            receiverChannel,
            senderChannel,
            receiverChannel,
            direction
        );
        byte[] bodyBytes = cleanXml.getBytes(StandardCharsets.UTF_8);
        byte[] assembled = headerCodec.assemble(header, bodyBytes);
        String headerText = new String(Arrays.copyOfRange(assembled, 0, TransportHeaderCodec.HEADER_LENGTH), StandardCharsets.US_ASCII);

        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("mode", "ENCODE_HEADER");
        out.put("messageCode", msgCode);
        out.put("direction", direction);
        out.put("headerLength", TransportHeaderCodec.HEADER_LENGTH);
        out.put("utf8BodyByteLength", bodyBytes.length);
        out.put("sha256", header.getBodyChecksum());
        out.put("headerText", headerText);
        out.put("headerFields", headerToMap(header));
        out.put("transportPayload", new String(assembled, StandardCharsets.UTF_8));
        out.put("transportBase64", Base64.getEncoder().encodeToString(assembled));
        return out;
    }

    private Map<String, Object> generateOrValidateIds(Map<String, Object> args) {
        LocalDate bizDate = businessDateProvider.currentDate();
        String dateCompact = bizDate.toString().replace("-", "");
        String channelCode = trimToEmpty(strArg(args, "senderChannelCode"));
        if (channelCode.isEmpty()) {
            channelCode = trimToEmpty(strArg(args, "channelCode"));
        }
        if (!SIX_DIGIT_PATTERN.matcher(channelCode).matches()) {
            channelCode = "100596";
        }
        String participantCode = trimToEmpty(strArg(args, "participantCode"));
        if (!participantCode.matches("^[0-9]{9}$")) {
            participantCode = "000000000";
        }
        String seq10 = String.format("%010d", Math.abs(System.nanoTime() % 10_000_000_000L));
        String sampleMsgId = channelCode + dateCompact + participantCode + seq10;

        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("mode", "GENERATE_IDS");
        out.put("businessDate", bizDate.toString());
        out.put("generatedMsgId", sampleMsgId);
        out.put("msgIdBreakdown", mapOf(
            "senderChannel6", channelCode,
            "businessDate8", dateCompact,
            "participant9", participantCode,
            "sequence10", seq10,
            "note", "渠道级报文（CCM.005/008/013、PKM.001/003）第 15~23 位固定填 000000000"
        ));

        String packageNo = trimToEmpty(strArg(args, "packageNo"));
        if (!packageNo.isEmpty()) {
            Matcher m = PACKAGE_NO_PATTERN.matcher(packageNo);
            Map<String, Object> pkgCheck = new LinkedHashMap<String, Object>();
            pkgCheck.put("packageNo", packageNo);
            pkgCheck.put("length", packageNo.length());
            pkgCheck.put("validFormat", m.matches());
            if (m.matches()) {
                pkgCheck.put("billTypeFlag", m.group(1) + ("5".equals(m.group(1)) ? " (AC01 银票/财票)" : " (AC02 商票)"));
                pkgCheck.put("drawerBankCode12", m.group(2));
                pkgCheck.put("issueDate8", m.group(3));
                pkgCheck.put("dailySequence8", m.group(4));
                pkgCheck.put("checkDigit1", m.group(5));
            } else {
                pkgCheck.put("error", "30 位票据包号结构应为：1位种类(5/6) + 12位开户行号 + 8位出票日(yyyyMMdd) + 8位流水 + 1位校验位");
            }
            out.put("packageNoCheck", pkgCheck);
        }
        return out;
    }

    private Map<String, Object> verifySignature(Map<String, Object> args) {
        String xml = strArg(args, "xml");
        if (isBlank(xml)) {
            xml = strArg(args, "payload");
        }
        String rawXml = xml == null ? "" : xml;
        if (rawXml.startsWith("{H:") && rawXml.length() > TransportHeaderCodec.HEADER_LENGTH) {
            rawXml = rawXml.substring(TransportHeaderCodec.HEADER_LENGTH);
        }
        String mainBody = strArg(args, "mainBodyXml");
        if (isBlank(mainBody) && !rawXml.isEmpty()) {
            try {
                mainBody = certificateService.extractMainBody(rawXml);
            } catch (Exception ex) {
                mainBody = "";
            }
        }
        String sig = trimToEmpty(strArg(args, "signatureBase64"));
        String sigType = trimToEmpty(strArg(args, "signatureType")).toUpperCase(Locale.ROOT);
        if (sigType.isEmpty()) {
            sigType = "AUTO";
        }
        boolean foundCdes = false;
        boolean foundPtcpt = false;
        if (sig.isEmpty() && !rawXml.isEmpty()) {
            String ptcpt = extractFirstGroup(PTCPT_SGNTR_PATTERN, rawXml);
            String cdes = extractFirstGroup(CDES_SGNTR_PATTERN, rawXml);
            if (ptcpt != null && !ptcpt.trim().isEmpty()) {
                sig = ptcpt.trim();
                foundPtcpt = true;
            } else if (cdes != null && !cdes.trim().isEmpty()) {
                sig = cdes.trim();
                foundCdes = true;
            }
        }
        String channelCode = trimToEmpty(strArg(args, "channelCode"));
        if (channelCode.isEmpty()) {
            channelCode = trimToEmpty(strArg(args, "senderChannelCode"));
        }
        if (channelCode.isEmpty()) {
            String msgId = extractFirstGroup(XML_MSG_ID_PATTERN, rawXml);
            if (msgId != null && msgId.length() >= 6) {
                channelCode = msgId.substring(0, 6);
            }
        }

        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("mode", "VERIFY_SIGNATURE");
        out.put("detectedMainBodyLength", mainBody == null ? 0 : mainBody.getBytes(StandardCharsets.UTF_8).length);
        out.put("signatureLength", sig.length());
        out.put("channelCode", channelCode);

        if (mainBody == null || mainBody.isEmpty()) {
            out.put("valid", false);
            out.put("failureStage", "MAIN_BODY_EXTRACT");
            out.put("failureReason", "未找到 <MainBody>...</MainBody> 待签原文，请传入完整 XML 或显式 mainBodyXml");
            return out;
        }
        if (sig.isEmpty()) {
            out.put("valid", false);
            out.put("failureStage", "SIGNATURE_EXTRACT");
            out.put("failureReason", "未找到 <PtcptSgntr>/<CdesSgntr> 签名值，请传入完整 XML 或显式 signatureBase64");
            return out;
        }

        if ("AUTO".equals(sigType)) {
            if (sig.length() > 300) {
                sigType = "PKCS7";
            } else if (foundCdes || "000000".equals(channelCode)) {
                sigType = "CDES_NAKED";
            } else {
                sigType = "PTCPT_NAKED";
            }
        }
        out.put("resolvedSignatureType", sigType);

        if ("PKCS7".equals(sigType)) {
            try {
                Ccm013Verification v = certificateService.verify(sig, mainBody);
                out.put("valid", true);
                out.put("verification", v);
                return out;
            } catch (Exception ex) {
                out.put("valid", false);
                out.put("failureStage", "PKCS7_VERIFY");
                out.put("failureReason", ex.getMessage());
                out.put("diagnosticHints", Arrays.asList(
                    "确认 PKCS#7 SignedData 签覆盖的是完整原始 <MainBody>...</MainBody> UTF-8 字节（含标签本身，无格式化改写）",
                    "确认内嵌证书为 SM2 签名证书且在有效期内，SignedAttrs 摘要算法与 SM3/SHA-256 匹配"
                ));
                return out;
            }
        }

        if ("CDES_NAKED".equals(sigType)) {
            boolean ok = certificateService.verifyNakedAsExchange(sig, mainBody);
            out.put("valid", ok);
            out.put("exchangeCertificate", certificateService.exchangeCertificate());
            if (!ok) {
                out.put("failureStage", "CDES_NAKED_VERIFY");
                out.put("failureReason", "使用当前票交所证书验签 CdesSgntr 失败（可能原因：<MainBody> 原文被格式化改动、票交所证书已轮换，或签名并非 SM3withSM2 裸签）");
            }
            return out;
        }

        // PTCPT_NAKED
        if (!SIX_DIGIT_PATTERN.matcher(channelCode).matches()) {
            out.put("valid", false);
            out.put("failureStage", "CHANNEL_REQUIRED");
            out.put("failureReason", "校验渠道 PtcptSgntr 裸签需要提供 6 位 channelCode");
            return out;
        }
        ChannelCertificateRecord activeCert = channelCertificateService.findActive(channelCode);
        out.put("channelHasBoundCertificate", activeCert != null);
        if (activeCert != null) {
            out.put("boundCertificateFingerprint", activeCert.getCertificateFingerprint());
            out.put("boundCertificateValidFrom", activeCert.getValidFrom());
            out.put("boundCertificateValidTo", activeCert.getValidTo());
        }
        PtcptSignatureVerification v = ptcptSignatureService.verify(channelCode, mainBody, sig);
        out.put("valid", v.isValid());
        out.put("failureReason", v.getFailureReason());
        out.put("certificateFingerprint", v.getCertificateFingerprint());
        if (!v.isValid()) {
            List<String> hints = new ArrayList<String>();
            if ("CERTIFICATE_NOT_BOUND".equals(v.getFailureReason())) {
                hints.add("渠道 " + channelCode + " 尚未绑定有效 CCM.013 证书，请先调用 cpes_channel_security_onboarding(action=\"ANNOUNCE_CERT\", channelCode=\"" + channelCode + "\")");
            } else {
                String compactMainBody = mainBody.replaceAll(">[\\t\\r\\n ]+<", "><");
                if (!compactMainBody.equals(mainBody) && ptcptSignatureService.verify(channelCode, compactMainBody, sig).isValid()) {
                    hints.add("定位到根因：压缩标签间格式化空白后的 <MainBody> 验签通过！说明签名是在紧凑 XML 上计算的，传输/粘贴时引入了缩进或换行。");
                } else {
                    hints.add("检查私钥是否与已绑定 CCM.013 证书（指纹 " + v.getCertificateFingerprint() + "）配对，以及待签原文是否精确为 <MainBody>...</MainBody> 的 UTF-8 字节（SM3withSM2 含默认 Z 值 1234567812345678）。");
                }
            }
            out.put("diagnosticHints", hints);
        }
        return out;
    }

    private Map<String, Object> signPreview(Map<String, Object> args) {
        String xml = strArg(args, "xml");
        if (isBlank(xml)) {
            xml = strArg(args, "payload");
        }
        if (isBlank(xml)) {
            throw new AiAccessException(HttpStatus.BAD_REQUEST, "XML_REQUIRED", "SIGN_PREVIEW 需提供 xml 文本");
        }
        String rawXml = xml.trim();
        if (rawXml.startsWith("{H:") && rawXml.length() > TransportHeaderCodec.HEADER_LENGTH) {
            rawXml = rawXml.substring(TransportHeaderCodec.HEADER_LENGTH);
        }
        String mainBody = certificateService.extractMainBody(rawXml);
        String sigType = trimToEmpty(strArg(args, "signatureType")).toUpperCase(Locale.ROOT);
        if (sigType.isEmpty()) {
            sigType = "PTCPT_NAKED";
        }
        String channelCode = trimToEmpty(strArg(args, "channelCode"));
        if (channelCode.isEmpty()) {
            channelCode = trimToEmpty(strArg(args, "senderChannelCode"));
        }

        String signature;
        String tagName;
        if ("CDES_NAKED".equals(sigType)) {
            signature = certificateService.signNakedAsExchange(mainBody);
            tagName = "CdesSgntr";
        } else if ("EXCHANGE_PKCS7".equals(sigType)) {
            signature = certificateService.signAsExchange(mainBody);
            tagName = "CdesSgntr";
        } else if ("PKCS7".equals(sigType)) {
            String ch = requireChannelCode(channelCode);
            signature = certificateService.signAsChannel(ch, mainBody);
            tagName = "PtcptSgntr";
        } else {
            String ch = requireChannelCode(channelCode);
            signature = certificateService.signNakedAsChannel(ch, mainBody);
            tagName = "PtcptSgntr";
        }
        String signedXml = injectSignatureTag(rawXml, tagName, signature);

        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("mode", "SIGN_PREVIEW");
        out.put("signatureType", sigType);
        out.put("tagName", tagName);
        out.put("channelCode", channelCode);
        out.put("signatureBase64", signature);
        out.put("signedXml", signedXml);
        out.put("note", "纯离线预览签名，未入站发送也未修改渠道证书绑定表");
        return out;
    }

    // ==================== 2. XML 语义级对比工具 ====================

    public Map<String, Object> diffXml(Map<String, Object> args) {
        String leftLabel;
        String rightLabel;
        String leftXml = resolveXmlInput(args, "leftXml", "leftMessageId", "leftId");
        leftLabel = resolveXmlLabel(args, "leftXml", "leftMessageId", "leftId", "左侧 XML");

        String rightXml;
        boolean compareWithSample = boolArg(args, "compareWithSample", false);
        if (compareWithSample) {
            String msgCode = trimToEmpty(strArg(args, "messageCode"));
            String dir = trimToEmpty(strArg(args, "direction"));
            if (msgCode.isEmpty()) {
                msgCode = extractFirstGroup(XML_NS_CODE_PATTERN, leftXml);
            }
            if (isBlank(msgCode)) {
                throw new AiAccessException(HttpStatus.BAD_REQUEST, "MESSAGE_CODE_REQUIRED", "compareWithSample=true 时请提供 messageCode（如 NES.006.001）");
            }
            Map<String, Object> sample = dictionaryAndSampleService.sampleForMessage(msgCode, dir);
            rightXml = sample.get("sampleXml") == null ? "" : String.valueOf(sample.get("sampleXml"));
            rightLabel = "官方标准样例 (" + sample.get("messageCode") + "/" + sample.get("direction") + ")";
        } else {
            rightXml = resolveXmlInput(args, "rightXml", "rightMessageId", "rightId");
            rightLabel = resolveXmlLabel(args, "rightXml", "rightMessageId", "rightId", "右侧 XML");
        }

        if (isBlank(leftXml) || isBlank(rightXml)) {
            throw new AiAccessException(
                HttpStatus.BAD_REQUEST,
                "DIFF_XML_REQUIRED",
                "请提供左右两侧待对比 XML（支持 leftXml/rightXml、leftId/rightId、leftMessageId/rightMessageId，或设置 compareWithSample=true 对比官方标准样例）"
            );
        }

        boolean ignoreValues = boolArg(args, "ignoreValues", false);
        Document leftDoc = parseXmlSafely(stripHeaderIfPresent(leftXml), "左侧 XML");
        Document rightDoc = parseXmlSafely(stripHeaderIfPresent(rightXml), "右侧 XML");

        List<Map<String, Object>> missingInLeft = new ArrayList<Map<String, Object>>();
        List<Map<String, Object>> missingInRight = new ArrayList<Map<String, Object>>();
        List<Map<String, Object>> valueDifferences = new ArrayList<Map<String, Object>>();
        List<Map<String, Object>> orderDifferences = new ArrayList<Map<String, Object>>();

        compareElements(
            "/" + leftDoc.getDocumentElement().getTagName(),
            leftDoc.getDocumentElement(),
            rightDoc.getDocumentElement(),
            ignoreValues,
            missingInLeft,
            missingInRight,
            valueDifferences,
            orderDifferences
        );

        int totalDiff = missingInLeft.size() + missingInRight.size() + valueDifferences.size() + orderDifferences.size();
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("leftLabel", leftLabel);
        out.put("rightLabel", rightLabel);
        out.put("ignoreValues", ignoreValues);
        out.put("identical", totalDiff == 0);
        out.put("totalDiffCount", totalDiff);
        out.put("missingInLeftCount", missingInLeft.size());
        out.put("missingInRightCount", missingInRight.size());
        out.put("orderDifferenceCount", orderDifferences.size());
        out.put("valueDifferenceCount", valueDifferences.size());
        out.put("missingInLeft", missingInLeft);
        out.put("missingInRight", missingInRight);
        out.put("orderDifferences", orderDifferences);
        out.put("valueDifferences", valueDifferences);
        if (!orderDifferences.isEmpty()) {
            out.put("xsdSequenceWarning", "检测到子节点顺序偏差：CPES XSD 严格使用 <xs:sequence>，标签顺序错误会直接触发 XSD 校验失败，请按右侧标准顺序调整。");
        }
        return out;
    }

    // ==================== 3. CPES V1.4 金融公式精确试算工具 ====================

    @SuppressWarnings("unchecked")
    public Map<String, Object> calculateCpesFormula(Map<String, Object> args) {
        String type = requireString(args, "formulaType", "公式类型").toUpperCase(Locale.ROOT);
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("formulaType", type);
        out.put("dayCountBasis", 360);

        if ("SUBRANGE".equals(type)) {
            return calculateSubrangeFormula(args, out);
        }

        BigDecimal annualRate = resolveAnnualRate(args);
        if ("DISCOUNT".equals(type)) {
            BigDecimal faceAmount = requireDecimal(args, "faceAmount", "票面金额");
            int days = resolveTenorDays(args, "tenorDays", "settlementDate", "dueDate");
            int adjustDays = intArg(args, "adjustDays", 0);
            int effectiveDays = Math.max(0, days + adjustDays);
            BigDecimal payInt = computeSimpleInterest(faceAmount, annualRate, effectiveDays);
            BigDecimal actualPayment = faceAmount.subtract(payInt).setScale(2, RoundingMode.HALF_UP);
            out.put("faceAmount", faceAmount.setScale(2, RoundingMode.HALF_UP));
            out.put("annualRate", annualRate);
            out.put("tenorDays", days);
            out.put("adjustDays", adjustDays);
            out.put("effectiveDays", effectiveDays);
            out.put("interestAmount", payInt);
            out.put("actualPaymentAmount", actualPayment);
            out.put("formula", "Interest = FaceAmt * Rate * EffectiveDays / 360 (HALF_UP, 2位); ActualPay = FaceAmt - Interest");
            return out;
        }

        if ("TRANSFER_DISCOUNT".equals(type) || "BT01".equals(type) || "RBT01".equals(type)) {
            LocalDate settleDate = parseOptionalDate(strArg(args, "settlementDate"), businessDateProvider.currentDate());
            List<Map<String, Object>> billInputs = args.get("bills") instanceof List
                ? (List<Map<String, Object>>) args.get("bills")
                : Collections.<Map<String, Object>>emptyList();

            if (!billInputs.isEmpty()) {
                BigDecimal sumAmt = BigDecimal.ZERO;
                BigDecimal totalPayInt = BigDecimal.ZERO;
                long weightedDaysNum = 0L;
                List<Map<String, Object>> details = new ArrayList<Map<String, Object>>();
                for (Map<String, Object> item : billInputs) {
                    BigDecimal amt = requireDecimal(item, "faceAmount", "单票金额");
                    int days = resolveTenorDays(item, "tenorDays", "settlementDate", "dueDate", settleDate);
                    int adj = intArg(item, "adjustDays", 0);
                    int effDays = Math.max(1, days + adj);
                    BigDecimal interest = computeSimpleInterest(amt, annualRate, effDays);
                    BigDecimal setAmt = amt.subtract(interest).setScale(2, RoundingMode.HALF_UP);
                    sumAmt = sumAmt.add(amt);
                    totalPayInt = totalPayInt.add(interest);
                    weightedDaysNum += effDays;
                    Map<String, Object> row = new LinkedHashMap<String, Object>();
                    row.put("faceAmount", amt.setScale(2, RoundingMode.HALF_UP));
                    row.put("effectiveDays", effDays);
                    row.put("payInterest", interest);
                    row.put("settlementAmount", setAmt);
                    details.add(row);
                }
                BigDecimal totalSetAmt = sumAmt.subtract(totalPayInt).setScale(2, RoundingMode.HALF_UP);
                int avgDays = Math.max(1, (int) (weightedDaysNum / billInputs.size()));
                out.put("settlementDate", settleDate.toString());
                out.put("annualRate", annualRate);
                out.put("billCount", billInputs.size());
                out.put("sumAmount", sumAmt.setScale(2, RoundingMode.HALF_UP));
                out.put("payInterest", totalPayInt.setScale(2, RoundingMode.HALF_UP));
                out.put("settlementAmount", totalSetAmt);
                out.put("yieldRate", tradeSupportService.computeYieldRate(sumAmt, totalSetAmt, avgDays, annualRate));
                out.put("bills", details);
                out.put("formula", "PayInt = Sum(FaceAmt_i * Rate * Days_i / 360); SetAmt = SumAmt - PayInt");
                return out;
            }

            BigDecimal sumAmt = decimalArg(args, "sumAmount");
            if (sumAmt == null) {
                sumAmt = requireDecimal(args, "faceAmount", "票面总额(sumAmount/faceAmount)");
            }
            int days = resolveTenorDays(args, "tenorDays", "settlementDate", "dueDate", settleDate);
            int adj = intArg(args, "adjustDays", 0);
            int effDays = Math.max(1, days + adj);
            BigDecimal payInt = computeSimpleInterest(sumAmt, annualRate, effDays);
            BigDecimal setAmt = sumAmt.subtract(payInt).setScale(2, RoundingMode.HALF_UP);
            out.put("settlementDate", settleDate.toString());
            out.put("annualRate", annualRate);
            out.put("effectiveDays", effDays);
            out.put("sumAmount", sumAmt.setScale(2, RoundingMode.HALF_UP));
            out.put("payInterest", payInt);
            out.put("settlementAmount", setAmt);
            out.put("yieldRate", tradeSupportService.computeYieldRate(sumAmt, setAmt, effDays, annualRate));
            out.put("formula", "PayInt = SumAmt * Rate * EffectiveDays / 360; SetAmt = SumAmt - PayInt");
            return out;
        }

        if ("PLEDGED_REPO".equals(type) || "BT02".equals(type) || "RBT02".equals(type)) {
            BigDecimal buyAmt = decimalArg(args, "buyAmount");
            if (buyAmt == null) {
                buyAmt = requireDecimal(args, "faceAmount", "回购票面总额(buyAmount/faceAmount)");
            }
            int repoDays = resolveTenorDays(args, "repoDays", "firstSettleDate", "secondSettleDate");
            BigDecimal payInt = computeSimpleInterest(buyAmt, annualRate, repoDays);
            BigDecimal setAmt1 = buyAmt.subtract(payInt).setScale(2, RoundingMode.HALF_UP);
            BigDecimal setAmt2 = buyAmt.setScale(2, RoundingMode.HALF_UP);
            BigDecimal yieldRate = tradeSupportService.computeYieldRate(setAmt2, setAmt1, repoDays, annualRate);
            out.put("buyAmount", buyAmt.setScale(2, RoundingMode.HALF_UP));
            out.put("annualRate", annualRate);
            out.put("repoDays", repoDays);
            out.put("payInterest", payInt);
            out.put("firstSettlementAmount", setAmt1);
            out.put("secondSettlementAmount", setAmt2);
            out.put("yieldRate", yieldRate);
            out.put("cpesV14Rule", "质押式回购（BT02/RBT02/匿名点击）：PayInt = BuyAmt * Rate * RepoDays / 360；首期 SetAmt = BuyAmt - PayInt；到期 SetAmt2 = BuyAmt");
            return out;
        }

        if ("OUTRIGHT_REPO".equals(type) || "BT03".equals(type)) {
            BigDecimal faceAmt = decimalArg(args, "faceAmount");
            if (faceAmt == null) {
                faceAmt = requireDecimal(args, "buyAmount", "票面总额(faceAmount/buyAmount)");
            }
            BigDecimal firstRate = decimalArg(args, "firstRate") != null ? decimalArg(args, "firstRate") : annualRate;
            BigDecimal secondRate = decimalArg(args, "secondRate") != null ? decimalArg(args, "secondRate") : firstRate;
            int remainingDays = intArg(args, "remainingDaysToDue", 90);
            int repoDays = intArg(args, "repoDays", 30);
            int daysAfterSecond = Math.max(0, remainingDays - repoDays);
            BigDecimal firstInt = computeSimpleInterest(faceAmt, firstRate, remainingDays);
            BigDecimal setAmt1 = faceAmt.subtract(firstInt).setScale(2, RoundingMode.HALF_UP);
            BigDecimal secondInt = computeSimpleInterest(faceAmt, secondRate, daysAfterSecond);
            BigDecimal setAmt2 = faceAmt.subtract(secondInt).setScale(2, RoundingMode.HALF_UP);
            BigDecimal repoInterest = setAmt2.subtract(setAmt1).setScale(2, RoundingMode.HALF_UP);
            out.put("faceAmount", faceAmt.setScale(2, RoundingMode.HALF_UP));
            out.put("firstRate", firstRate);
            out.put("secondRate", secondRate);
            out.put("remainingDaysToDue", remainingDays);
            out.put("repoDays", repoDays);
            out.put("remainingDaysAtMaturity", daysAfterSecond);
            out.put("firstPayInterest", firstInt);
            out.put("firstSettlementAmount", setAmt1);
            out.put("secondPayInterest", secondInt);
            out.put("secondSettlementAmount", setAmt2);
            out.put("netRepoInterest", repoInterest);
            out.put("yieldRate", tradeSupportService.computeYieldRate(setAmt2, setAmt1, Math.max(1, repoDays), firstRate));
            out.put("cpesV14Rule", "买断式回购（BT03）：首期 SetAmt = FaceAmt - FaceAmt*FirstRate*RemDays/360；到期 SetAmt2 = FaceAmt - FaceAmt*SecondRate*(RemDays-RepoDays)/360");
            return out;
        }

        throw new AiAccessException(
            HttpStatus.BAD_REQUEST,
            "INVALID_FORMULA_TYPE",
            "formulaType 仅支持 DISCOUNT / TRANSFER_DISCOUNT(BT01/RBT01) / PLEDGED_REPO(BT02/RBT02) / OUTRIGHT_REPO(BT03) / SUBRANGE"
        );
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> calculateSubrangeFormula(Map<String, Object> args, Map<String, Object> out) {
        BigDecimal stdAmt = decimalArg(args, "stdAmt");
        if (stdAmt == null || stdAmt.signum() <= 0) {
            stdAmt = DEFAULT_STD_AMT;
        }
        out.put("stdAmt", stdAmt);

        String subrange = trimToEmpty(strArg(args, "subrange"));
        if (!subrange.isEmpty()) {
            String[] parts = subrange.split("[,\\-~]");
            if (parts.length != 2) {
                throw new AiAccessException(HttpStatus.BAD_REQUEST, "INVALID_SUBRANGE", "subrange 格式应为 起始序号,截止序号（如 000000000001,000010000000）");
            }
            long start = Long.parseLong(parts[0].trim());
            long end = Long.parseLong(parts[1].trim());
            if (start <= 0 || end < start) {
                throw new AiAccessException(HttpStatus.BAD_REQUEST, "INVALID_SUBRANGE", "子票区间起止号不合法：" + subrange);
            }
            long pieces = end - start + 1;
            BigDecimal amount = stdAmt.multiply(BigDecimal.valueOf(pieces)).setScale(2, RoundingMode.HALF_UP);
            out.put("rangeStartNo", start);
            out.put("rangeEndNo", end);
            out.put("formattedSubrange", formatSubrange(start, end));
            out.put("pieceCount", pieces);
            out.put("amount", amount);
            return out;
        }

        long startNo = longArg(args, "startNo") == null ? 1L : Math.max(1L, longArg(args, "startNo"));
        BigDecimal faceAmount = decimalArg(args, "faceAmount");
        List<?> splitAmountsRaw = args.get("splitAmounts") instanceof List ? (List<?>) args.get("splitAmounts") : null;
        if (splitAmountsRaw != null && !splitAmountsRaw.isEmpty()) {
            List<Map<String, Object>> slices = new ArrayList<Map<String, Object>>();
            long cursor = startNo;
            BigDecimal allocated = BigDecimal.ZERO;
            for (int i = 0; i < splitAmountsRaw.size(); i++) {
                BigDecimal amt = new BigDecimal(String.valueOf(splitAmountsRaw.get(i)).trim());
                long pieces = amt.divide(stdAmt, 0, RoundingMode.UNNECESSARY).longValue();
                long end = cursor + pieces - 1;
                Map<String, Object> slice = new LinkedHashMap<String, Object>();
                slice.put("index", i + 1);
                slice.put("amount", amt.setScale(2, RoundingMode.HALF_UP));
                slice.put("rangeStartNo", cursor);
                slice.put("rangeEndNo", end);
                slice.put("formattedSubrange", formatSubrange(cursor, end));
                slice.put("pieceCount", pieces);
                slices.add(slice);
                cursor = end + 1;
                allocated = allocated.add(amt);
            }
            out.put("slices", slices);
            out.put("allocatedAmount", allocated.setScale(2, RoundingMode.HALF_UP));
            if (faceAmount != null) {
                BigDecimal rem = faceAmount.subtract(allocated);
                out.put("faceAmount", faceAmount.setScale(2, RoundingMode.HALF_UP));
                out.put("remainderAmount", rem.setScale(2, RoundingMode.HALF_UP));
                if (rem.signum() > 0) {
                    long remPieces = rem.divide(stdAmt, 0, RoundingMode.UNNECESSARY).longValue();
                    out.put("remainderSubrange", formatSubrange(cursor, cursor + remPieces - 1));
                }
            }
            return out;
        }

        BigDecimal amt = faceAmount != null ? faceAmount : requireDecimal(args, "amount", "金额(amount/faceAmount)");
        long pieces = amt.divide(stdAmt, 0, RoundingMode.UNNECESSARY).longValue();
        long endNo = startNo + pieces - 1;
        out.put("amount", amt.setScale(2, RoundingMode.HALF_UP));
        out.put("rangeStartNo", startNo);
        out.put("rangeEndNo", endNo);
        out.put("formattedSubrange", formatSubrange(startNo, endNo));
        out.put("pieceCount", pieces);
        return out;
    }

    // ==================== 4. 异步等待与条件断言工具 ====================

    @SuppressWarnings("unchecked")
    public Map<String, Object> waitAndAssert(Map<String, Object> args) {
        String targetType = requireString(args, "targetType", "目标断言类型").toUpperCase(Locale.ROOT);
        int timeoutSeconds = clamp(intArg(args, "timeoutSeconds", 5), 1, 15);
        int pollIntervalMs = clamp(intArg(args, "pollIntervalMs", 400), 100, 2000);
        long startMs = System.currentTimeMillis();
        long deadlineMs = startMs + timeoutSeconds * 1000L;

        int attempts = 0;
        Map<String, Object> lastCheck = Collections.emptyMap();
        boolean matched = false;

        while (true) {
            attempts++;
            if ("BILL_STATE".equals(targetType)) {
                lastCheck = evaluateBillState(args);
            } else if ("DOWNLINK_SENT".equals(targetType)) {
                lastCheck = evaluateDownlinkState(args);
            } else if ("MESSAGE_ARRIVED".equals(targetType)) {
                lastCheck = evaluateMessageArrived(args);
            } else if ("APPROVAL_PENDING".equals(targetType)) {
                lastCheck = evaluateApprovalPending(args);
            } else {
                throw new AiAccessException(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_WAIT_TARGET_TYPE",
                    "targetType 仅支持 BILL_STATE / DOWNLINK_SENT / MESSAGE_ARRIVED / APPROVAL_PENDING"
                );
            }

            matched = Boolean.TRUE.equals(lastCheck.get("matched"));
            long now = System.currentTimeMillis();
            if (matched || now >= deadlineMs) {
                break;
            }
            long sleepMs = Math.min(pollIntervalMs, deadlineMs - now);
            try {
                Thread.sleep(Math.max(50L, sleepMs));
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                break;
            }
        }

        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("targetType", targetType);
        out.put("matched", matched);
        out.put("attempts", attempts);
        out.put("elapsedMs", System.currentTimeMillis() - startMs);
        out.put("timeoutSeconds", timeoutSeconds);
        out.put("expected", lastCheck.get("expected"));
        out.put("actual", lastCheck.get("actual"));
        out.put("message", matched
            ? "断言条件已满足（共轮询 " + attempts + " 次）"
            : "在 " + timeoutSeconds + " 秒内未达到预期状态（共轮询 " + attempts + " 次）");
        return out;
    }

    private Map<String, Object> evaluateBillState(Map<String, Object> args) {
        Long billId = longArg(args, "billId");
        String packageNo = trimToEmpty(strArg(args, "packageNo"));
        BillRecord bill = null;
        if (billId != null) {
            bill = businessMapper.findBillById(billId);
        } else if (!packageNo.isEmpty()) {
            List<BillRecord> list = businessMapper.findBillsByPackageNo(packageNo);
            if (list != null && !list.isEmpty()) {
                bill = list.get(0);
            }
        }
        String expStatus = trimToEmpty(strArg(args, "expectedBillStatus"));
        String expCirc = trimToEmpty(strArg(args, "expectedCirculationFlag"));
        String expHolder = trimToEmpty(strArg(args, "expectedHolderKeyword"));

        Map<String, Object> expected = new LinkedHashMap<String, Object>();
        if (!expStatus.isEmpty()) expected.put("billStatus", expStatus);
        if (!expCirc.isEmpty()) expected.put("circulationFlag", expCirc);
        if (!expHolder.isEmpty()) expected.put("holderKeyword", expHolder);

        Map<String, Object> actual = new LinkedHashMap<String, Object>();
        boolean ok = bill != null;
        if (bill != null) {
            actual.put("billId", bill.getId());
            actual.put("packageNo", bill.getPackageNo());
            actual.put("billStatus", bill.getBillStatus());
            actual.put("circulationFlag", bill.getCirculationFlag());
            actual.put("currentHolderName", bill.getCurrentHolderName());
            actual.put("currentHolderChannelCode", bill.getCurrentHolderChannelCode());
            if (!expStatus.isEmpty() && !expStatus.equals(bill.getBillStatus())) {
                ok = false;
            }
            if (!expCirc.isEmpty() && !expCirc.equals(bill.getCirculationFlag())) {
                ok = false;
            }
            if (!expHolder.isEmpty()) {
                String holderText = (trimToEmpty(bill.getCurrentHolderName()) + " " + trimToEmpty(bill.getCurrentHolderChannelCode()) + " " + trimToEmpty(bill.getCurrentHolderParticipantIdentifier())).toLowerCase(Locale.ROOT);
                if (!holderText.contains(expHolder.toLowerCase(Locale.ROOT))) {
                    ok = false;
                }
            }
        }
        return mapOf("matched", ok, "expected", expected, "actual", actual);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> evaluateDownlinkState(Map<String, Object> args) {
        Long outboxId = longArg(args, "outboxId");
        String packageNo = trimToEmpty(strArg(args, "packageNo"));
        String msgCode = dictionaryAndSampleService.normalizeMessageCode(strArg(args, "messageCode"));
        String expStatus = trimToEmpty(strArg(args, "expectedSendStatus")).toUpperCase(Locale.ROOT);
        if (expStatus.isEmpty()) {
            expStatus = "SENT";
        }
        Map<String, Object> expected = mapOf("sendStatus", expStatus, "messageCode", msgCode, "packageNo", packageNo);
        if (outboxId != null) {
            Map<String, Object> detail = downlinkManagementService.detail(outboxId);
            Object taskObj = detail.get("task");
            String status = "";
            if (taskObj instanceof Map) {
                status = trimToEmpty(String.valueOf(((Map<?, ?>) taskObj).get("sendStatus")));
            } else if (taskObj != null) {
                try {
                    Object val = taskObj.getClass().getMethod("getSendStatus").invoke(taskObj);
                    status = val == null ? "" : String.valueOf(val);
                } catch (Exception ignored) {
                }
            }
            return mapOf("matched", expStatus.equalsIgnoreCase(status), "expected", expected, "actual", detail);
        }
        Map<String, Object> page = downlinkManagementService.page(
            0, 10, expStatus, "", msgCode, "", null, packageNo, null, null, "", ""
        );
        List<?> items = page.get("items") instanceof List ? (List<?>) page.get("items") : Collections.emptyList();
        return mapOf("matched", !items.isEmpty(), "expected", expected, "actual", mapOf("matchedCount", items.size(), "items", items));
    }

    private Map<String, Object> evaluateMessageArrived(Map<String, Object> args) {
        String packageNo = trimToEmpty(strArg(args, "packageNo"));
        String origMsgId = trimToEmpty(strArg(args, "originalMessageId"));
        String msgCode = dictionaryAndSampleService.normalizeMessageCode(strArg(args, "messageCode"));
        String expProc = trimToEmpty(strArg(args, "expectedProcessingStatus")).toUpperCase(Locale.ROOT);
        List<MessageRecord> found = messageMapper.findPage(
            0, 10, msgCode, "", packageNo, null, null, "", "", origMsgId, "", "", expProc, null, null
        );
        List<Map<String, Object>> brief = new ArrayList<Map<String, Object>>();
        if (found != null) {
            for (MessageRecord m : found) {
                brief.add(mapOf(
                    "id", m.getId(),
                    "messageCode", m.getMessageCode(),
                    "messageId", m.getMessageId(),
                    "direction", m.getDirection(),
                    "processingStatus", m.getProcessingStatus(),
                    "businessPackageNo", m.getBusinessPackageNo()
                ));
            }
        }
        return mapOf(
            "matched", !brief.isEmpty(),
            "expected", mapOf("messageCode", msgCode, "packageNo", packageNo, "originalMessageId", origMsgId, "processingStatus", expProc),
            "actual", mapOf("count", brief.size(), "messages", brief)
        );
    }

    private Map<String, Object> evaluateApprovalPending(Map<String, Object> args) {
        String packageNo = trimToEmpty(strArg(args, "packageNo"));
        boolean expectEmpty = boolArg(args, "expectEmpty", false);
        List<Map<String, Object>> allPending = manualApprovalService.pending();
        List<Map<String, Object>> matchedItems = new ArrayList<Map<String, Object>>();
        if (allPending != null) {
            for (Map<String, Object> item : allPending) {
                if (packageNo.isEmpty() || String.valueOf(item).contains(packageNo)) {
                    matchedItems.add(item);
                }
            }
        }
        boolean ok = expectEmpty ? matchedItems.isEmpty() : !matchedItems.isEmpty();
        return mapOf(
            "matched", ok,
            "expected", mapOf("packageNo", packageNo, "expectEmpty", expectEmpty),
            "actual", mapOf("pendingCount", matchedItems.size(), "tasks", matchedItems)
        );
    }

    // ==================== 内部工具方法 ====================

    private void compareElements(
        String path,
        Element left,
        Element right,
        boolean ignoreValues,
        List<Map<String, Object>> missingInLeft,
        List<Map<String, Object>> missingInRight,
        List<Map<String, Object>> valueDifferences,
        List<Map<String, Object>> orderDifferences
    ) {
        if (totalCount(missingInLeft, missingInRight, valueDifferences, orderDifferences) >= MAX_DIFF_ITEMS) {
            return;
        }
        List<Element> leftChildren = directChildElements(left);
        List<Element> rightChildren = directChildElements(right);

        if (leftChildren.isEmpty() && rightChildren.isEmpty()) {
            if (!ignoreValues) {
                String lv = trimToEmpty(left.getTextContent());
                String rv = trimToEmpty(right.getTextContent());
                if (!lv.equals(rv)) {
                    valueDifferences.add(mapOf("path", path, "leftValue", lv, "rightValue", rv));
                }
            }
            return;
        }

        // 检查共有标签的出现顺序（XSD xs:sequence 敏感）
        List<String> leftUniqueOrder = distinctTagOrder(leftChildren);
        List<String> rightUniqueOrder = distinctTagOrder(rightChildren);
        List<String> commonInLeft = new ArrayList<String>();
        for (String t : leftUniqueOrder) {
            if (rightUniqueOrder.contains(t)) {
                commonInLeft.add(t);
            }
        }
        List<String> commonInRight = new ArrayList<String>();
        for (String t : rightUniqueOrder) {
            if (leftUniqueOrder.contains(t)) {
                commonInRight.add(t);
            }
        }
        if (!commonInLeft.equals(commonInRight)) {
            orderDifferences.add(mapOf(
                "parentPath", path,
                "leftTagOrder", commonInLeft,
                "rightTagOrder", commonInRight
            ));
        }

        Map<String, List<Element>> leftByTag = groupByTag(leftChildren);
        Map<String, List<Element>> rightByTag = groupByTag(rightChildren);

        for (Map.Entry<String, List<Element>> e : leftByTag.entrySet()) {
            String tag = e.getKey();
            List<Element> lList = e.getValue();
            List<Element> rList = rightByTag.get(tag);
            if (rList == null) {
                missingInRight.add(mapOf("path", path + "/" + tag, "leftCount", lList.size()));
                continue;
            }
            int common = Math.min(lList.size(), rList.size());
            for (int i = 0; i < common; i++) {
                String childPath = (lList.size() > 1 || rList.size() > 1)
                    ? path + "/" + tag + "[" + i + "]"
                    : path + "/" + tag;
                compareElements(
                    childPath, lList.get(i), rList.get(i), ignoreValues,
                    missingInLeft, missingInRight, valueDifferences, orderDifferences
                );
            }
            if (lList.size() > rList.size()) {
                missingInRight.add(mapOf("path", path + "/" + tag, "leftCount", lList.size(), "rightCount", rList.size()));
            } else if (rList.size() > lList.size()) {
                missingInLeft.add(mapOf("path", path + "/" + tag, "leftCount", lList.size(), "rightCount", rList.size()));
            }
        }
        for (Map.Entry<String, List<Element>> e : rightByTag.entrySet()) {
            if (!leftByTag.containsKey(e.getKey())) {
                missingInLeft.add(mapOf("path", path + "/" + e.getKey(), "rightCount", e.getValue().size()));
            }
        }
    }

    private static int totalCount(List<?>... lists) {
        int sum = 0;
        for (List<?> l : lists) {
            sum += l.size();
        }
        return sum;
    }

    private static List<Element> directChildElements(Element el) {
        List<Element> out = new ArrayList<Element>();
        NodeList nl = el.getChildNodes();
        for (int i = 0; i < nl.getLength(); i++) {
            Node n = nl.item(i);
            if (n.getNodeType() == Node.ELEMENT_NODE) {
                out.add((Element) n);
            }
        }
        return out;
    }

    private static List<String> distinctTagOrder(List<Element> els) {
        List<String> out = new ArrayList<String>();
        for (Element e : els) {
            if (!out.contains(e.getTagName())) {
                out.add(e.getTagName());
            }
        }
        return out;
    }

    private static Map<String, List<Element>> groupByTag(List<Element> els) {
        Map<String, List<Element>> map = new LinkedHashMap<String, List<Element>>();
        for (Element e : els) {
            List<Element> list = map.get(e.getTagName());
            if (list == null) {
                list = new ArrayList<Element>();
                map.put(e.getTagName(), list);
            }
            list.add(e);
        }
        return map;
    }

    private Document parseXmlSafely(String xml, String sideLabel) {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setNamespaceAware(false);
            DocumentBuilder builder = factory.newDocumentBuilder();
            return builder.parse(new ByteArrayInputStream(xml.trim().getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new AiAccessException(HttpStatus.BAD_REQUEST, "XML_PARSE_ERROR", sideLabel + " 解析失败：" + ex.getMessage());
        }
    }

    private String resolveXmlInput(Map<String, Object> args, String xmlKey, String msgIdKey, String dbIdKey) {
        String direct = strArg(args, xmlKey);
        if (!isBlank(direct)) {
            return direct;
        }
        Long dbId = longArg(args, dbIdKey);
        if (dbId == null) {
            String msgId = trimToEmpty(strArg(args, msgIdKey));
            if (!msgId.isEmpty()) {
                MessageRecord rec = messageMapper.findByMessageId(msgId);
                if (rec == null) {
                    throw new AiAccessException(HttpStatus.NOT_FOUND, "MESSAGE_NOT_FOUND", "未找到报文：" + msgId);
                }
                dbId = rec.getId();
            }
        }
        if (dbId != null) {
            MessagePayloadRecord payload = messageMapper.findPayload(dbId);
            if (payload == null || isBlank(payload.getRawXml())) {
                throw new AiAccessException(HttpStatus.NOT_FOUND, "MESSAGE_PAYLOAD_NOT_FOUND", "报文 #" + dbId + " 无留存 XML 载荷");
            }
            return payload.getRawXml();
        }
        return "";
    }

    private String resolveXmlLabel(Map<String, Object> args, String xmlKey, String msgIdKey, String dbIdKey, String fallback) {
        if (!isBlank(strArg(args, msgIdKey))) {
            return "报文 MsgId=" + strArg(args, msgIdKey).trim();
        }
        if (longArg(args, dbIdKey) != null) {
            return "报文 #" + longArg(args, dbIdKey);
        }
        return fallback;
    }

    private static String stripHeaderIfPresent(String text) {
        String s = text == null ? "" : text.trim();
        if (s.startsWith("{H:") && s.length() > TransportHeaderCodec.HEADER_LENGTH) {
            return s.substring(TransportHeaderCodec.HEADER_LENGTH).trim();
        }
        return s;
    }

    private byte[] resolveInputBytes(Map<String, Object> args) {
        String rawB64 = trimToEmpty(strArg(args, "rawBase64"));
        if (!rawB64.isEmpty()) {
            try {
                return Base64.getDecoder().decode(rawB64);
            } catch (IllegalArgumentException ex) {
                throw new AiAccessException(HttpStatus.BAD_REQUEST, "INVALID_BASE64", "rawBase64 解码失败：" + ex.getMessage());
            }
        }
        String payload = strArg(args, "payload");
        if (isBlank(payload)) {
            payload = strArg(args, "xml");
        }
        if (isBlank(payload)) {
            throw new AiAccessException(HttpStatus.BAD_REQUEST, "PAYLOAD_REQUIRED", "请提供 payload 或 rawBase64");
        }
        return payload.getBytes(StandardCharsets.UTF_8);
    }

    private static Map<String, Object> headerToMap(TransportHeader h) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("versionId", h.getVersionId());
        m.put("senderId", h.getSenderId());
        m.put("receiverId", h.getReceiverId());
        m.put("originalSender", h.getOriginalSender());
        m.put("originalReceiver", h.getOriginalReceiver());
        m.put("originalSendDate", h.getOriginalSendDate());
        m.put("originalSendTime", h.getOriginalSendTime());
        m.put("messageType", h.getMessageType());
        m.put("transportMessageId", h.getTransportMessageId());
        m.put("transportReferenceId", h.getTransportReferenceId());
        m.put("direction", h.getDirection());
        m.put("priority", h.getPriority());
        m.put("encryptFlag", h.getEncryptFlag());
        m.put("bodyLength", h.getBodyLength());
        m.put("bodyChecksum", h.getBodyChecksum());
        m.put("originalSenderType", h.getOriginalSenderType());
        m.put("originalReceiverType", h.getOriginalReceiverType());
        return m;
    }

    private static String injectSignatureTag(String xml, String tagName, String signatureBase64) {
        String pattern = "(?s)<" + tagName + ">.*?</" + tagName + ">";
        String replacement = "<" + tagName + ">" + signatureBase64 + "</" + tagName + ">";
        if (Pattern.compile(pattern).matcher(xml).find()) {
            return xml.replaceFirst(pattern, Matcher.quoteReplacement(replacement));
        }
        int closeDoc = xml.lastIndexOf("</Document>");
        if (closeDoc > 0) {
            return xml.substring(0, closeDoc) + replacement + xml.substring(closeDoc);
        }
        return xml + replacement;
    }

    private BigDecimal resolveAnnualRate(Map<String, Object> args) {
        BigDecimal rate = decimalArg(args, "annualRate");
        if (rate == null) {
            rate = decimalArg(args, "rate");
        }
        if (rate == null) {
            BigDecimal pct = decimalArg(args, "ratePercent");
            if (pct != null) {
                rate = pct.divide(new BigDecimal("100"), 6, RoundingMode.HALF_UP);
            }
        }
        if (rate == null) {
            throw new AiAccessException(HttpStatus.BAD_REQUEST, "AI_ARG_REQUIRED", "缺少利率参数 annualRate（小数如 0.025）或 ratePercent（百分比如 2.5）");
        }
        return rate;
    }

    private int resolveTenorDays(Map<String, Object> args, String daysKey, String startKey, String endKey) {
        return resolveTenorDays(args, daysKey, startKey, endKey, businessDateProvider.currentDate());
    }

    private int resolveTenorDays(
        Map<String, Object> args,
        String daysKey,
        String startKey,
        String endKey,
        LocalDate defaultStart
    ) {
        Integer explicit = intObjArg(args, daysKey);
        if (explicit != null) {
            return Math.max(0, explicit);
        }
        String endStr = trimToEmpty(strArg(args, endKey));
        if (!endStr.isEmpty()) {
            LocalDate start = parseOptionalDate(strArg(args, startKey), defaultStart);
            LocalDate end = LocalDate.parse(endStr);
            return (int) Math.max(0L, ChronoUnit.DAYS.between(start, end));
        }
        throw new AiAccessException(HttpStatus.BAD_REQUEST, "AI_ARG_REQUIRED", "请提供天数参数 " + daysKey + " 或起止日期 " + startKey + "/" + endKey);
    }

    private static BigDecimal computeSimpleInterest(BigDecimal principal, BigDecimal annualRate, int days) {
        if (principal == null || annualRate == null || days <= 0) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        return principal.multiply(annualRate)
            .multiply(BigDecimal.valueOf(days))
            .divide(BigDecimal.valueOf(360), 2, RoundingMode.HALF_UP);
    }

    private static String formatSubrange(long start, long end) {
        return String.format("%012d,%012d", start, end);
    }

    private static String requireChannelCode(String ch) {
        if (ch == null || !SIX_DIGIT_PATTERN.matcher(ch.trim()).matches() || "000000".equals(ch.trim()) || "999999".equals(ch.trim())) {
            throw new AiAccessException(HttpStatus.BAD_REQUEST, "INVALID_CHANNEL_CODE", "请提供有效 6 位业务办理渠道代码 channelCode");
        }
        return ch.trim();
    }

    private static String extractFirstGroup(Pattern pattern, String text) {
        if (text == null || text.isEmpty()) {
            return null;
        }
        Matcher m = pattern.matcher(text);
        return m.find() ? m.group(1) : null;
    }

    private static LocalDate parseOptionalDate(String s, LocalDate fallback) {
        if (s == null || s.trim().isEmpty()) {
            return fallback;
        }
        return LocalDate.parse(s.trim());
    }

    private static Map<String, Object> mapOf(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put(String.valueOf(kv[i]), kv[i + 1]);
        }
        return m;
    }

    private static String requireString(Map<String, Object> args, String key, String label) {
        String v = trimToEmpty(strArg(args, key));
        if (v.isEmpty()) {
            throw new AiAccessException(HttpStatus.BAD_REQUEST, "AI_ARG_REQUIRED", "缺少必填参数 " + key + "（" + label + "）");
        }
        return v;
    }

    private static BigDecimal requireDecimal(Map<String, Object> args, String key, String label) {
        BigDecimal v = decimalArg(args, key);
        if (v == null) {
            throw new AiAccessException(HttpStatus.BAD_REQUEST, "AI_ARG_REQUIRED", "缺少必填数值参数 " + key + "（" + label + "）");
        }
        return v;
    }

    private static String strArg(Map<String, Object> args, String key) {
        if (args == null || args.get(key) == null) {
            return null;
        }
        return String.valueOf(args.get(key));
    }

    private static Long longArg(Map<String, Object> args, String key) {
        if (args == null || args.get(key) == null) {
            return null;
        }
        Object v = args.get(key);
        if (v instanceof Number) {
            return ((Number) v).longValue();
        }
        String s = String.valueOf(v).trim();
        if (s.isEmpty()) {
            return null;
        }
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static Integer intObjArg(Map<String, Object> args, String key) {
        Long v = longArg(args, key);
        return v == null ? null : v.intValue();
    }

    private static int intArg(Map<String, Object> args, String key, int fallback) {
        Integer v = intObjArg(args, key);
        return v == null ? fallback : v;
    }

    private static BigDecimal decimalArg(Map<String, Object> args, String key) {
        if (args == null || args.get(key) == null) {
            return null;
        }
        String s = String.valueOf(args.get(key)).trim();
        if (s.isEmpty()) {
            return null;
        }
        try {
            return new BigDecimal(s);
        } catch (NumberFormatException ex) {
            throw new AiAccessException(HttpStatus.BAD_REQUEST, "AI_ARG_INVALID_NUMBER", "参数 " + key + " 不是合法数字：" + s);
        }
    }

    private static boolean boolArg(Map<String, Object> args, String key, boolean fallback) {
        if (args == null || args.get(key) == null) {
            return fallback;
        }
        Object v = args.get(key);
        if (v instanceof Boolean) {
            return (Boolean) v;
        }
        String s = String.valueOf(v).trim().toLowerCase(Locale.ROOT);
        if (s.isEmpty()) {
            return fallback;
        }
        return "true".equals(s) || "1".equals(s) || "yes".equals(s);
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(v, max));
    }

    private static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }

    private static String trimToEmpty(String s) {
        return s == null ? "" : s.trim();
    }
}
