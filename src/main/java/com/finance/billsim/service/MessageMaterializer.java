package com.finance.billsim.service;

/**
 * 报文检索宽表列纯函数物化器。
 *
 * <p><b>职责契约：</b>提供无状态、无数据库依赖的字段推导函数，把原列表 SQL 中的子票区间解析、
 * XML 结果提取、子类型提取、广播判定、尾号反转与 Outbox 状态优先级排序全部收敛为统一口径，
 * 供写时同步、历史回填与单元测试复用。
 */
public final class MessageMaterializer {

    private MessageMaterializer() {}

    /**
     * 反转非空字符串（去首尾空白），供尾号前缀索引（如 package_no_rev、message_id_rev）使用。
     *
     * @param value 原始编号文本。
     * @return 反转后的文本；为空或纯空白时返回 {@code null}。
     */
    public static String reverse(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return new StringBuilder(trimmed).reverse().toString();
    }

    /**
     * 解析子票区间起始序号（形如 {@code 000000000001,000000030000}）。
     *
     * @param subrange 子票区间字符串。
     * @return 起始序号；格式不含逗号或非数字时返回 {@code null}。
     */
    public static Long parseSubrangeStart(String subrange) {
        if (subrange == null) {
            return null;
        }
        int comma = subrange.indexOf(',');
        if (comma <= 0) {
            return null;
        }
        try {
            return Long.parseLong(subrange.substring(0, comma).trim());
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    /**
     * 解析子票区间截止序号（形如 {@code 000000000001,000000030000}）。
     *
     * @param subrange 子票区间字符串。
     * @return 截止序号；格式不含逗号或非数字时返回 {@code null}。
     */
    public static Long parseSubrangeEnd(String subrange) {
        if (subrange == null) {
            return null;
        }
        int comma = subrange.indexOf(',');
        if (comma < 0 || comma + 1 >= subrange.length()) {
            return null;
        }
        try {
            return Long.parseLong(subrange.substring(comma + 1).trim());
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    /**
     * 判定报文是否为全市场广播下行（方向为 D 且接收方为 999999/999999999 或逻辑方向为 EX_TO_ALL）。
     *
     * @param direction 传输方向（U/D）。
     * @param receiverParticipantCode 接收方代码。
     * @param logicalDirection 逻辑方向。
     * @return 广播返回 1，否则返回 0。
     */
    public static int isBroadcast(
        String direction,
        String receiverParticipantCode,
        String logicalDirection
    ) {
        if (!"D".equalsIgnoreCase(direction)) {
            return 0;
        }
        if ("999999".equals(receiverParticipantCode)
            || "999999999".equals(receiverParticipantCode)
            || "EX_TO_ALL".equalsIgnoreCase(logicalDirection)) {
            return 1;
        }
        return 0;
    }

    /**
     * 按《概述分册》附录 5（处理码编码规则）与《安全控制分册》5.2（PKM.002 专属成功码 {@code F0I002000}）
     * 判定 9 位 CPES 处理码（{@code PrcCd}）对应的业务结果状态。
     *
     * <p>规则要点：
     * <ul>
     *   <li>格式：系统类型（1位 R/C/E/M/U/F/B/Z）+ 节点类型（1位 0/1/2）+ 信息类型（1位 I/W/O/S）
     *       + 处理结果（1位 0=成功、1-9=失败）+ 功能板块（2位）+ 信息编号（3位）。</li>
     *   <li>成功：第 3 位为 {@code I}（通知）且第 4 位为 {@code 0}（成功），覆盖常规成功码（如 {@code R0I000000}、
     *       {@code E0I000000}、{@code F2I000000}）及 PKM.002 专属成功码 {@code F0I002000}。</li>
     *   <li>失败：第 4 位为 {@code 1-9}（失败），或第 3 位为 {@code O}/{@code S}（兼容历史错误码）。</li>
     * </ul>
     *
     * @param processingResultCode 9 位 CPES 处理结果码。
     * @return {@code SUCCESS}、{@code FAILURE}，非合法 9 位处理码或纯成功预警返回 {@code null}。
     */
    public static String classifyPrcCd(String processingResultCode) {
        if (processingResultCode == null) {
            return null;
        }
        String code = processingResultCode.trim().toUpperCase();
        if (code.length() < 6 || code.length() > 9) {
            return null;
        }
        char sys = code.charAt(0);
        if ("RCEMUFZB".indexOf(sys) < 0) {
            return null;
        }
        char node = code.charAt(1);
        if (node < '0' || node > '2') {
            return null;
        }
        char level = code.charAt(2);
        if ("IWOS".indexOf(level) < 0) {
            return null;
        }
        char result = code.charAt(3);
        if (result < '0' || result > '9') {
            return null;
        }
        for (int i = 4; i < code.length(); i++) {
            char c = code.charAt(i);
            if (!((c >= '0' && c <= '9') || (c >= 'A' && c <= 'Z'))) {
                return null;
            }
        }
        if (level == 'I' && result == '0') {
            return "SUCCESS";
        }
        if (level == 'O' || level == 'S' || result != '0') {
            return "FAILURE";
        }
        return null;
    }

    /**
     * 推导报文内联业务结果状态（SUCCESS / FAILURE），遵循附录 5 处理码编码规则与 PKM.002 专属成功码。
     *
     * @param messageCode 报文编号。
     * @param processingResultCode 处理结果码（如 R0I000000 / F0I002000 / R0O100001 / F0O100001）。
     * @param rawXml 原始 XML 报文体，可为空。
     * @return {@code SUCCESS}、{@code FAILURE} 或 {@code null}。
     */
    public static String extractBusinessResultStatus(
        String messageCode,
        String processingResultCode,
        String rawXml
    ) {
        String byCode = classifyPrcCd(processingResultCode);
        if (byCode != null) {
            return byCode;
        }
        if (rawXml == null || rawXml.isEmpty()) {
            return null;
        }
        String xmlPrcCd = extractTagValue(rawXml, "<PrcCd>", "</PrcCd>");
        String byXmlPrcCd = classifyPrcCd(xmlPrcCd);
        if (byXmlPrcCd != null) {
            return byXmlPrcCd;
        }
        if ("CAS.001.002".equals(messageCode)) {
            if (rawXml.contains("<StlRlt>R20</StlRlt>")) {
                return "SUCCESS";
            }
            if (rawXml.contains("<StlRlt>R21</StlRlt>")) {
                return "FAILURE";
            }
        }
        return null;
    }

    private static String extractTagValue(String rawXml, String openTag, String closeTag) {
        int start = rawXml.indexOf(openTag);
        if (start < 0) {
            return null;
        }
        int contentStart = start + openTag.length();
        int end = rawXml.indexOf(closeTag, contentStart);
        if (end < 0 || end <= contentStart) {
            return null;
        }
        return rawXml.substring(contentStart, end).trim();
    }

    /**
     * 提取报文列表展示所需的业务子类型（CIM.019 Rsn、CIM.018 NtType、CIM.004 SgnUpMk）。
     *
     * @param messageCode 报文编号。
     * @param rawXml 原始 XML 报文体。
     * @return 4 位子类型码；不适用或缺失时返回 {@code null}。
     */
    public static String extractBusinessSubtype(String messageCode, String rawXml) {
        if (messageCode == null || rawXml == null || rawXml.isEmpty()) {
            return null;
        }
        if ("CIM.019.001".equals(messageCode)) {
            return extractFixedTagValue(rawXml, "<Rsn>", 4);
        }
        if ("CIM.018.001".equals(messageCode)) {
            return extractFixedTagValue(rawXml, "<NtType>", 4);
        }
        if ("CIM.004.002".equals(messageCode)) {
            return extractFixedTagValue(rawXml, "<SgnUpMk>", 4);
        }
        return null;
    }

    /**
     * 计算 Outbox 发送状态的展示聚合优先级（数字越小优先级越高）。
     *
     * @param sendStatus Outbox 发送状态。
     * @return 1..7 优先级序号。
     */
    public static int outboxStatusPriority(String sendStatus) {
        if ("FAILED".equals(sendStatus)) {
            return 1;
        }
        if ("RETRY_WAIT".equals(sendStatus)) {
            return 2;
        }
        if ("CLAIMED".equals(sendStatus)) {
            return 3;
        }
        if ("PENDING".equals(sendStatus)) {
            return 4;
        }
        if ("SENT".equals(sendStatus)) {
            return 5;
        }
        if ("CANCELED".equals(sendStatus)) {
            return 6;
        }
        return 7;
    }

    private static String extractFixedTagValue(String xml, String openTag, int length) {
        int idx = xml.indexOf(openTag);
        if (idx < 0) {
            return null;
        }
        int start = idx + openTag.length();
        int end = Math.min(start + length, xml.length());
        if (end <= start) {
            return null;
        }
        String value = xml.substring(start, end).trim();
        return value.isEmpty() ? null : value;
    }
}
