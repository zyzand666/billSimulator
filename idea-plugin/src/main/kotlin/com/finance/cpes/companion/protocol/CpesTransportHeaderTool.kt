package com.finance.cpes.companion.protocol

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicLong

/**
 * CPES 191 字节定长传输头拆解、校验、一键封头组装与 XML Diff 归一化纯逻辑工具。
 * 零 IntelliJ UI 依赖，便于单元测试验证。
 */
object CpesTransportHeaderTool {
    const val HEADER_LENGTH = 191
    private val seqCounter = AtomicLong(System.currentTimeMillis() % 1_000_000_000L)
    private val XML_DECL = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"

    data class HeaderSegment(
        val offset: String,
        val length: Int,
        val field: String,
        val rawValue: String,
        val ok: Boolean,
        val note: String
    )

    data class ParsedTransportMessage(
        val hasHeader: Boolean,
        val allValid: Boolean,
        val messageCode: String,
        val messageId: String,
        val senderChannel: String,
        val receiverChannel: String,
        val direction: String,
        val declaredBodyLength: Int?,
        val actualBodyLength: Int,
        val declaredSha256: String,
        val actualSha256: String,
        val segments: List<HeaderSegment>,
        val rawXml: String,
        val prettyXml: String
    )

    data class BuiltInboundPacket(
        val messageCode: String,
        val messageId: String,
        val senderChannel: String,
        val bodyLength: Int,
        val sha256: String,
        val headerString: String,
        val compactXml: String,
        val rawBytes: ByteArray
    )

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val sb = StringBuilder(64)
        for (b in digest) {
            sb.append(String.format("%02x", b))
        }
        return sb.toString()
    }

    /**
     * 拆解并离线校验 191 字节传输报文（兼容纯 XML 与含 {H: 报头的完整字节流）。
     */
    fun parse191Payload(rawInput: ByteArray, expectedBusinessDate: String = ""): ParsedTransportMessage {
        val startsWithHeader = rawInput.size >= 3 &&
            rawInput[0] == '{'.code.toByte() &&
            rawInput[1] == 'H'.code.toByte() &&
            rawInput[2] == ':'.code.toByte()

        if (!startsWithHeader || rawInput.size < HEADER_LENGTH) {
            val xml = String(rawInput, StandardCharsets.UTF_8)
            val sha = sha256Hex(rawInput)
            val seg = HeaderSegment(
                offset = "1-191",
                length = rawInput.size,
                field = "Header",
                rawValue = if (startsWithHeader) "仅 ${rawInput.size} 字节（不足 191B）" else "未检测到 {H: 报头起始标识",
                ok = false,
                note = "未包含完整 191 字节传输头，仅展示正文与 SHA-256"
            )
            return ParsedTransportMessage(
                hasHeader = false,
                allValid = false,
                messageCode = detectMessageCodeFromXml(xml),
                messageId = detectTagValue(xml, "Id"),
                senderChannel = "",
                receiverChannel = "",
                direction = "",
                declaredBodyLength = null,
                actualBodyLength = rawInput.size,
                declaredSha256 = "",
                actualSha256 = sha,
                segments = listOf(seg),
                rawXml = xml,
                prettyXml = prettyXml(xml)
            )
        }

        val headerBytes = rawInput.copyOfRange(0, HEADER_LENGTH)
        val bodyBytes = rawInput.copyOfRange(HEADER_LENGTH, rawInput.size)
        val headerStr = String(headerBytes, StandardCharsets.US_ASCII)
        val rawXml = String(bodyBytes, StandardCharsets.UTF_8)
        val actualSha = sha256Hex(bodyBytes)
        val actualLen = bodyBytes.size

        fun slice(start1: Int, end1: Int): String = headerStr.substring(start1 - 1, end1)

        val beginFlag = slice(1, 3)
        val version = slice(4, 5)
        val senderId = slice(6, 11)
        val receiverId = slice(12, 17)
        val msgType = slice(18, 37)
        val msgId = slice(38, 70)
        val orgnlMsgId = slice(71, 103)
        val direction = slice(104, 104)
        val bodyLenStr = slice(105, 114)
        val checksum = slice(115, 178)
        val reserved = slice(179, 188)
        val endFlag = slice(189, 191)

        val declaredLen = bodyLenStr.trim().toIntOrNull()
        val compactDate = expectedBusinessDate.replace("-", "").trim()
        val msgIdTrim = msgId.trim()
        val msgIdFormatOk = msgIdTrim.matches(Regex("^\\d{33}$"))
        val msgIdDateOk = !msgIdFormatOk || compactDate.length != 8 || msgIdTrim.substring(6, 14) == compactDate
        val msgIdPrefixOk = !msgIdFormatOk || direction != "U" || msgIdTrim.startsWith(senderId.trim())

        val segments = listOf(
            HeaderSegment("1-3", 3, "BeginFlag", beginFlag, beginFlag == "{H:", if (beginFlag == "{H:") "合规" else "应为 {H:"),
            HeaderSegment("4-5", 2, "Version", version, version.isNotBlank(), "协议版本号"),
            HeaderSegment("6-11", 6, "SenderID", senderId, senderId.matches(Regex("^\\d{6}$")), "发送方 6 位渠道代码"),
            HeaderSegment("12-17", 6, "ReceiverID", receiverId, receiverId.matches(Regex("^\\d{6}$")), if (direction == "U" && receiverId != "000000") "上行接收方通常为 000000" else "接收方 6 位渠道代码"),
            HeaderSegment("18-37", 20, "MsgType", msgType.trim(), msgType.trim().matches(Regex("^[A-Z]{3}\\.\\d{3}\\.\\d{3}$")), "20 字节右补空格"),
            HeaderSegment(
                "38-70", 33, "MsgId", msgIdTrim,
                msgIdFormatOk && msgIdDateOk && msgIdPrefixOk,
                when {
                    !msgIdFormatOk -> "应为 33 位纯数字"
                    !msgIdPrefixOk -> "上行 MsgId 前 6 位与 SenderID($senderId) 不一致"
                    !msgIdDateOk -> "日期段 ${msgIdTrim.substring(6, 14)} ≠ 当前仿真营业日 $compactDate"
                    else -> "33 位格式与营业日校验通过"
                }
            ),
            HeaderSegment("71-103", 33, "OrgnlMsgId", orgnlMsgId.trim().ifBlank { "(空/33空格)" }, orgnlMsgId.isBlank() || orgnlMsgId.trim().matches(Regex("^\\d{33}$")), "关联原报文标识"),
            HeaderSegment("104", 1, "Direction", direction, direction == "U" || direction == "D", if (direction == "U") "U=上行（渠道→票交所）" else if (direction == "D") "D=下行（票交所→渠道）" else "仅允许 U 或 D"),
            HeaderSegment(
                "105-114", 10, "BodyLength", bodyLenStr,
                declaredLen != null && declaredLen == actualLen,
                if (declaredLen == actualLen) "与实际 UTF-8 正文 $actualLen B 一致" else "声明 ${declaredLen ?: "非法"} B ≠ 实际 $actualLen B"
            ),
            HeaderSegment(
                "115-178", 64, "BodyChecksum", checksum,
                checksum.equals(actualSha, ignoreCase = false),
                if (checksum == actualSha) "SHA-256 摘要一致" else "摘要不匹配，实际为 ${actualSha.take(16)}…"
            ),
            HeaderSegment("179-188", 10, "Reserved", reserved.trim().ifBlank { "(10空格)" }, true, "保留位"),
            HeaderSegment(
                "189-191", 3, "EndFlag", endFlag.replace("\r", "\\r").replace("\n", "\\n"),
                endFlag == "}\r\n",
                if (endFlag == "}\r\n") "合规 (}\\r\\n)" else "必须以 }\\r\\n 结尾（注意 Windows/Linux 换行）"
            )
        )

        return ParsedTransportMessage(
            hasHeader = true,
            allValid = segments.all { it.ok },
            messageCode = msgType.trim(),
            messageId = msgIdTrim,
            senderChannel = senderId.trim(),
            receiverChannel = receiverId.trim(),
            direction = direction,
            declaredBodyLength = declaredLen,
            actualBodyLength = actualLen,
            declaredSha256 = checksum,
            actualSha256 = actualSha,
            segments = segments,
            rawXml = rawXml,
            prettyXml = prettyXml(rawXml)
        )
    }

    /**
     * 将编辑器 XML 清洗为紧凑 UTF-8 合规格式，自动刷新当前营业日 MsgId 并封装标准 191 字节上行报头。
     */
    fun build191InboundPacket(
        rawXmlInput: String,
        senderChannelCode: String,
        messageCode: String,
        businessDate: String,
        refreshMsgId: Boolean = true,
        participantCode: String = "000000000",
        originalMessageId: String = ""
    ): BuiltInboundPacket {
        val cleanChannel = senderChannelCode.trim().padEnd(6, '0').take(6)
        val cleanMsgCode = messageCode.trim().uppercase()
        val cleanPart = participantCode.trim().filter { it.isDigit() }.padEnd(9, '0').take(9)
        val cleanDate = businessDate.trim().ifBlank { LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE) }
        val compactDate = cleanDate.replace("-", "").take(8)

        // 若输入本身已含 191B 头，剥离旧头只保留 XML 正文
        var xml = rawXmlInput.removePrefix("\uFEFF").trim()
        if (xml.startsWith("{H:")) {
            val idx = xml.indexOf("<?xml")
            val docIdx = xml.indexOf("<Document")
            val cut = when {
                idx > 0 -> idx
                docIdx > 0 -> docIdx
                else -> -1
            }
            if (cut > 0) xml = xml.substring(cut).trim()
        }

        // 压缩标签间缩进与换行，保证符合 CPES 紧凑 UTF-8 声明规范
        xml = xml.replace(Regex(">\\s+<"), "><")
        if (!xml.startsWith("<?xml")) {
            xml = XML_DECL + xml
        } else {
            val endDecl = xml.indexOf("?>")
            if (endDecl > 0) {
                xml = XML_DECL + xml.substring(endDecl + 2).trimStart()
            }
        }

        val existingMsgId = detectTagValue(xml, "Id")
        val finalMsgId = if (refreshMsgId || !existingMsgId.matches(Regex("^\\d{33}$"))) {
            generateCompliantMsgId(cleanChannel, compactDate, cleanPart, cleanMsgCode)
        } else {
            existingMsgId
        }

        if (refreshMsgId) {
            xml = replaceFirstTagValue(xml, "Id", finalMsgId)
            val creDtTm = "${cleanDate}T${LocalDateTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"))}"
            xml = replaceFirstTagValue(xml, "CreDtTm", creDtTm)
        }

        val bodyBytes = xml.toByteArray(StandardCharsets.UTF_8)
        val sha256 = sha256Hex(bodyBytes)
        val orgnl = originalMessageId.trim().padEnd(33, ' ').take(33)
        val header = buildString(HEADER_LENGTH) {
            append("{H:")
            append("02")
            append(cleanChannel)
            append("000000")
            append(cleanMsgCode.padEnd(20, ' ').take(20))
            append(finalMsgId.padEnd(33, ' ').take(33))
            append(orgnl)
            append('U')
            append(String.format("%010d", bodyBytes.size))
            append(sha256)
            append("          ")
            append("}\r\n")
        }
        val headerBytes = header.toByteArray(StandardCharsets.US_ASCII)
        val full = ByteArray(headerBytes.size + bodyBytes.size)
        System.arraycopy(headerBytes, 0, full, 0, headerBytes.size)
        System.arraycopy(bodyBytes, 0, full, headerBytes.size, bodyBytes.size)

        return BuiltInboundPacket(
            messageCode = cleanMsgCode,
            messageId = finalMsgId,
            senderChannel = cleanChannel,
            bodyLength = bodyBytes.size,
            sha256 = sha256,
            headerString = header,
            compactXml = xml,
            rawBytes = full
        )
    }

    fun generateCompliantMsgId(
        channelCode: String,
        compactDate: String,
        participantCode: String = "000000000",
        messageCode: String = ""
    ): String {
        val ch = channelCode.filter { it.isDigit() }.padEnd(6, '0').take(6)
        val dt = compactDate.replace("-", "").filter { it.isDigit() }.padEnd(8, '0').take(8)
        val isChannelLevel = messageCode.startsWith("CCM.") || messageCode.startsWith("PKM.")
        val part = if (isChannelLevel) "000000000" else participantCode.filter { it.isDigit() }.padEnd(9, '0').take(9)
        val seq = String.format("%010d", (seqCounter.incrementAndGet() % 10_000_000_000L))
        return ch + dt + part + seq
    }

    /**
     * 对 XML 进行格式化并可选屏蔽动态噪音字段，供 IDEA 原生 Side-by-Side Diff 专注比对结构与业务差异。
     */
    fun normalizeXmlForDiff(rawXml: String, ignoreNoise: Boolean = true): String {
        var text = rawXml.removePrefix("\uFEFF").trim()
        if (text.startsWith("{H:")) {
            val cut = text.indexOf("<?xml").takeIf { it > 0 } ?: text.indexOf("<Document").takeIf { it > 0 } ?: -1
            if (cut > 0) text = text.substring(cut)
        }
        var formatted = prettyXml(text)
        if (ignoreNoise) {
            val noisyTags = listOf("Id", "CreDtTm", "OrgnlMsgId", "PtcptSgntr", "CdesSgntr")
            for (tag in noisyTags) {
                formatted = formatted.replace(
                    Regex("<$tag>[^<]*</$tag>"),
                    "<$tag>[IGNORED]</$tag>"
                )
            }
        }
        return formatted
    }

    fun detectMessageCodeFromXml(xml: String): String {
        val m = Regex("<(?:MesgType|MsgTp|OrgnlMsgTp)>\\s*([A-Za-z]{3}\\.\\d{3}\\.\\d{3})\\s*</").find(xml)
        return m?.groupValues?.getOrNull(1)?.uppercase().orEmpty()
    }

    fun detectTagValue(xml: String, tag: String): String {
        val m = Regex("<$tag>\\s*([^<\\s]+)\\s*</$tag>").find(xml)
        return m?.groupValues?.getOrNull(1).orEmpty()
    }

    private fun replaceFirstTagValue(xml: String, tag: String, newValue: String): String {
        val regex = Regex("<$tag>[^<]*</$tag>")
        return if (regex.containsMatchIn(xml)) {
            regex.replaceFirst(xml, "<$tag>$newValue</$tag>")
        } else {
            xml
        }
    }

    fun prettyXml(xml: String): String {
        val trimmed = xml.trim()
        if (!trimmed.startsWith("<")) return xml
        return runCatching {
            val factory = javax.xml.parsers.DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = true
                setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            }
            val doc = factory.newDocumentBuilder()
                .parse(org.xml.sax.InputSource(java.io.StringReader(trimmed)))
            val tf = javax.xml.transform.TransformerFactory.newInstance()
            val transformer = tf.newTransformer().apply {
                setOutputProperty(javax.xml.transform.OutputKeys.INDENT, "yes")
                setOutputProperty(javax.xml.transform.OutputKeys.ENCODING, "UTF-8")
                setOutputProperty("{http://xml.apache.org/xslt}indent-amount", "2")
            }
            val sw = java.io.StringWriter()
            transformer.transform(javax.xml.transform.dom.DOMSource(doc), javax.xml.transform.stream.StreamResult(sw))
            sw.toString().trim()
        }.getOrDefault(trimmed)
    }
}
