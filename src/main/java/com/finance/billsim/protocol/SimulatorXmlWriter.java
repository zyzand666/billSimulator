package com.finance.billsim.protocol;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import com.finance.billsim.domain.Cim025Detail;
import com.finance.billsim.domain.Cim025History;
import com.finance.billsim.domain.HistoryPartyInfo;
import com.finance.billsim.domain.TradeQuoteRecord;
import com.finance.billsim.service.BusinessDateProvider;
import org.springframework.stereotype.Component;

/**
 * 票交所公共确认、转发、详情和业务应答组装器。
 *
 * <p><b>职责契约：</b>协议边界：字段解析和生成必须服从 191 字节传输头、方向 XSD、XML 安全限制和字段基数；本类不得绕过统一入站校验直接调用业务处理器。
 * <p><b>结构说明：</b>协议处理入口/辅助操作包括 `cim001`、`cim001`、`cim003`、`cim025`、`cim004`、`cim002`、`ces010`、`ces010`；格式错误必须转换为统一协议异常。
 * <p><b>关键不变量：</b>长度、摘要、XSD、命名空间和外部实体限制必须先于业务字段使用。
 */
@Component
public class SimulatorXmlWriter {
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS");
    private static final DateTimeFormatter DATE_TIME_SECONDS = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    private final BusinessDateProvider businessDateProvider;

    /**
     * 构造票交所公共报文组装器。
     *
     * <p>实现要点：保存业务日期提供者，使签字日期和交易日期取票交所业务日期。
     *
     * @param businessDateProvider 票交所业务日期提供者，用于写入签字日期和交易日期。
     */
    public SimulatorXmlWriter(BusinessDateProvider businessDateProvider) {
        this.businessDateProvider = businessDateProvider;
    }

    /**
     * 按目标 XSD 结构生成`cim001`节点或报文片段。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param messageId 本次报文或传输消息的业务标识。
     * @param createdAt 报文创建时间。
     * @param originalMessageId 需要关联或应答的原报文标识。
     * @param originalCreatedAt originalcreatedat业务时间。
     * @param resultCode 结果代码字符串值，具体格式由对应协议字段约束。
     * @param resultMessage 结果报文字符串值，具体格式由对应协议字段约束。
     * @param note2 note2字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String cim001(
        String messageId,
        LocalDateTime createdAt,
        String originalMessageId,
        LocalDateTime originalCreatedAt,
        String resultCode,
        String resultMessage,
        String note2
    ) {
        return cim001(
            messageId,
            createdAt,
            originalMessageId,
            originalCreatedAt,
            resultCode,
            resultMessage,
            null,
            note2
        );
    }

    /**
     * 按目标 XSD 结构生成`cim001`节点或报文片段。
     *
     * <p>实现要点：按目标 XSD 的节点顺序拼接业务主体、参与者、票据和签名占位字段。
     *
     * @param messageId 本次报文或传输消息的业务标识。
     * @param createdAt 报文创建时间。
     * @param originalMessageId 需要关联或应答的原报文标识。
     * @param originalCreatedAt originalcreatedat业务时间。
     * @param resultCode 结果代码字符串值，具体格式由对应协议字段约束。
     * @param resultMessage 结果报文字符串值，具体格式由对应协议字段约束。
     * @param note1 note1字符串值，具体格式由对应协议字段约束。
     * @param note2 note2字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String cim001(
        String messageId,
        LocalDateTime createdAt,
        String originalMessageId,
        LocalDateTime originalCreatedAt,
        String resultCode,
        String resultMessage,
        String note1,
        String note2
    ) {
        StringBuilder xml = new StringBuilder();
        xml.append(XmlDeclarations.UTF8_XML_DECLARATION).append("<Document><MainBody>");
        appendMsgId(xml, messageId, createdAt);
        appendOriginalMsgId(xml, originalMessageId, originalCreatedAt);
        xml.append("<BizCtrlInf>")
            .append(element("PrcCd", resultCode));
        if (resultMessage != null) {
            xml.append(element("PrcMsg", resultMessage));
        }
        xml.append("</BizCtrlInf>");
        if (note1 != null) {
            xml.append(element("Note1", note1));
        }
        if (note2 != null) {
            xml.append(element("Note2", note2));
        }
        xml.append("</MainBody></Document>");
        return xml.toString();
    }

    /**
     * 按 PKM.002.001 XSD 生成票据业务系统加密公钥申请应答。
     *
     * <p>实现要点：成功时写入 `AnsInf/CPEPk`；失败时不写 `AnsInf`。`CdesSgntr` 使用配置的
     * 占位签名，满足本期“只做报文结构、不做真实签名”的边界。
     *
     * @param messageId 本次应答报文标识。
     * @param createdAt 应答创建时间。
     * @param originalMessageId 原 PKM.001 报文标识。
     * @param originalCreatedAt 原 PKM.001 创建时间。
     * @param resultCode 处理结果码，成功为 `F0I002000`。
     * @param resultMessage 处理结果说明，XSD 要求必填。
     * @param systemPublicKey 系统加密公钥；失败时传 null。
     * @param signaturePlaceholder 签名占位文本。
     *
     * @return 符合 PKM.002.001 XSD 的 XML 字符串。
     */
    public String pkm002(
        String messageId,
        LocalDateTime createdAt,
        String originalMessageId,
        LocalDateTime originalCreatedAt,
        String resultCode,
        String resultMessage,
        String systemPublicKey,
        String signaturePlaceholder
    ) {
        StringBuilder xml = new StringBuilder();
        xml.append(XmlDeclarations.UTF8_XML_DECLARATION).append("<Document><MainBody>");
        appendMsgIdSeconds(xml, messageId, createdAt);
        appendOriginalMsgIdSeconds(xml, originalMessageId, originalCreatedAt);
        String safeMessage = resultMessage == null || resultMessage.trim().isEmpty()
            ? "处理完成"
            : resultMessage.trim();
        if (safeMessage.length() > 256) {
            safeMessage = safeMessage.substring(0, 256);
        }
        xml.append("<BizCtrlInf>")
            .append(element("PrcCd", resultCode))
            .append(element("PrcMsg", safeMessage))
            .append("</BizCtrlInf>");
        if (systemPublicKey != null) {
            xml.append("<AnsInf>")
                .append(element("CPEPk", systemPublicKey))
                .append("</AnsInf>");
        }
        xml.append("</MainBody>")
            .append(element("CdesSgntr", signaturePlaceholder))
            .append("</Document>");
        return xml.toString();
    }

    /**
     * 按 up XSD 结构生成 PKM.001.001 票据业务系统加密公钥申请上行报文。
     *
     * <p>实现要点：按 `PKM.001.001.xsd` 节点顺序写入 `MsgId`、`MbrId` 和 `PtcptSgntr` 占位节点，
     * 由调用方再对 `<MainBody>` 生成真实 SM2 裸签并替换 `PtcptSgntr`。
     *
     * @param messageId 33 位渠道级报文标识号。
     * @param createdAt 报文创建时间。
     * @param memberId 6 位业务办理渠道代码。
     * @param signaturePlaceholder 签名占位文本。
     *
     * @return 符合 PKM.001.001 up XSD 的 XML 字符串。
     */
    public String pkm001Up(
        String messageId,
        LocalDateTime createdAt,
        String memberId,
        String signaturePlaceholder
    ) {
        StringBuilder xml = new StringBuilder();
        xml.append(XmlDeclarations.UTF8_XML_DECLARATION).append("<Document><MainBody>");
        appendMsgIdSeconds(xml, messageId, createdAt);
        xml.append(element("MbrId", memberId));
        xml.append("</MainBody>")
            .append(element("PtcptSgntr", signaturePlaceholder))
            .append("</Document>");
        return xml.toString();
    }

    /**
     * 按 up XSD 结构生成 PKM.003.001 业务办理渠道加密公钥登记上行报文。
     *
     * <p>实现要点：按 `PKM.003.001.xsd` 节点顺序写入 `MsgId`、`MbrId`、`MbrPk` 和 `PtcptSgntr`
     * 占位节点，由调用方再对 `<MainBody>` 生成真实 SM2 裸签并替换 `PtcptSgntr`。
     *
     * @param messageId 33 位渠道级报文标识号。
     * @param createdAt 报文创建时间。
     * @param memberId 6 位业务办理渠道代码。
     * @param memberPublicKey 渠道加密公钥标准 DER HEX。
     * @param signaturePlaceholder 签名占位文本。
     *
     * @return 符合 PKM.003.001 up XSD 的 XML 字符串。
     */
    public String pkm003Up(
        String messageId,
        LocalDateTime createdAt,
        String memberId,
        String memberPublicKey,
        String signaturePlaceholder
    ) {
        StringBuilder xml = new StringBuilder();
        xml.append(XmlDeclarations.UTF8_XML_DECLARATION).append("<Document><MainBody>");
        appendMsgIdSeconds(xml, messageId, createdAt);
        xml.append(element("MbrId", memberId))
            .append(element("MbrPk", memberPublicKey));
        xml.append("</MainBody>")
            .append(element("PtcptSgntr", signaturePlaceholder))
            .append("</Document>");
        return xml.toString();
    }

    /**
     * 按 down XSD 结构生成 PKM.004.001 票据业务系统密钥更新广播下行报文。
     *
     * <p>实现要点：按 `PKM.004.001.xsd` 节点顺序写入 `MsgId`、`PukCpeEnc` 和 `CdesSgntr` 占位节点，
     * 由调用方再使用与 `CCM.013` 同源的票交所证书私钥生成真实 SM2 裸签并替换 `CdesSgntr`。
     *
     * @param messageId 33 位票交所下行报文标识号。
     * @param createdAt 报文创建时间。
     * @param newSystemPublicKey 票据业务系统加密公钥标准 X.509 DER HEX。
     * @param signaturePlaceholder 签名占位文本。
     *
     * @return 符合 PKM.004.001 down XSD 的 XML 字符串。
     */
    public String pkm004(
        String messageId,
        LocalDateTime createdAt,
        String newSystemPublicKey,
        String signaturePlaceholder
    ) {
        StringBuilder xml = new StringBuilder();
        xml.append(XmlDeclarations.UTF8_XML_DECLARATION).append("<Document><MainBody>");
        appendMsgIdSeconds(xml, messageId, createdAt);
        xml.append(element("PukCpeEnc", newSystemPublicKey));
        xml.append("</MainBody>")
            .append(element("CdesSgntr", signaturePlaceholder))
            .append("</Document>");
        return xml.toString();
    }

    /**
     * 按目标 XSD 结构生成`cim003`节点或报文片段。
     *
     * <p>实现要点：按目标 XSD 的节点顺序拼接业务主体、参与者、票据和签名占位字段。
     *
     * @param messageId 本次报文或传输消息的业务标识。
     * @param createdAt 报文创建时间。
     * @param originalMainBodyXml originalmain报文体xml字符串值，具体格式由对应协议字段约束。
     * @param originalMessageCodeTag original报文代码标签字符串值，具体格式由对应协议字段约束。
     * @param autoSend 是否自动send的开关。
     * @param packageNo 30 位 CPES 票据包号。
     * @param subrange 12 位起止序号组成的包含端点子票区间。
     * @param amount 需要按金融精度处理的金额。
     * @param standardAmount CPES 电票标准金额，本项目强制为 0.01 元。
     * @param billType 票据类型代码。
     * @param billSource 票据source字符串值，具体格式由对应协议字段约束。
     * @param issueDate 出票日期业务日期。
     * @param dueDate 到期日期业务日期。
     * @param extensions 以业务键组织的extensi映射。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String cim003(
        String messageId,
        LocalDateTime createdAt,
        String originalMainBodyXml,
        String originalMessageCodeTag,
        boolean autoSend,
        String packageNo,
        String subrange,
        BigDecimal amount,
        BigDecimal standardAmount,
        String billType,
        String billSource,
        LocalDate issueDate,
        LocalDate dueDate,
        Map<String, String> extensions
    ) {
        StringBuilder xml = new StringBuilder();
        xml.append(XmlDeclarations.UTF8_XML_DECLARATION).append("<Document><MainBody>");
        appendMsgId(xml, messageId, createdAt);
        xml.append("<ReqMsgInf><").append(originalMessageCodeTag).append(">")
            .append(originalMainBodyXml)
            .append("</").append(originalMessageCodeTag).append("></ReqMsgInf>");
        xml.append("<AutoSend>").append(autoSend ? "1" : "0").append("</AutoSend>");
        xml.append("<DraftBasicInf>")
            .append(element("CdNo", packageNo));
        if (subrange != null) {
            xml.append(element("CdRange", subrange));
        }
        xml.append(moneyElement("CdAmt", amount));
        if (standardAmount != null) {
            xml.append(moneyElement("StdAmt", standardAmount));
        }
        xml.append("</DraftBasicInf>");
        xml.append("<DraftInf>")
            .append(element("CdMedia", "ME02"))
            .append(element("CdType", billType == null ? "AC01" : billType))
            .append(element("CdSource", billSource == null ? "CS02" : billSource))
            .append(element("IssDt", issueDate == null ? null : DATE.format(issueDate)))
            .append(element("DueDt", dueDate == null ? null : DATE.format(dueDate)))
            .append("</DraftInf>");
        appendExtensions(xml, extensions);
        xml.append("</MainBody><CdesSgntr>SIMULATED</CdesSgntr></Document>");
        return xml.toString();
    }

    /**
     * 按目标 XSD 结构生成`cim025`节点或报文片段。
     *
     * <p>实现要点：按目标 XSD 的节点顺序拼接业务主体、参与者、票据和签名占位字段。
     *
     * @param messageId 本次报文或传输消息的业务标识。
     * @param createdAt 报文创建时间。
     * @param originalMessageId 需要关联或应答的原报文标识。
     * @param originalCreatedAt originalcreatedat业务时间。
     * @param packageNo 30 位 CPES 票据包号。
     * @param subrange 12 位起止序号组成的包含端点子票区间。
     * @param amount 需要按金融精度处理的金额。
     * @param standardAmount CPES 电票标准金额，本项目强制为 0.01 元。
     * @param billType 票据类型代码。
     * @param billSource 票据source字符串值，具体格式由对应协议字段约束。
     * @param issueDate 出票日期业务日期。
     * @param dueDate 到期日期业务日期。
     * @param billStatus 票据当前业务状态码。
     * @param circulationFlag circulation状态标志。
     * @param riskStatus risk状态码。
     * @param holderChannelCode 当前持票机构渠道代码。
     * @param holderParticipantIdentifier 当前持票主体识别代码。
     * @param transferabilityMark transferability标记字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String cim025(
        String messageId,
        LocalDateTime createdAt,
        String originalMessageId,
        LocalDateTime originalCreatedAt,
        String packageNo,
        String subrange,
        BigDecimal amount,
        BigDecimal standardAmount,
        String billType,
        String billSource,
        LocalDate issueDate,
        LocalDate dueDate,
        String billStatus,
        String circulationFlag,
        String riskStatus,
        String holderChannelCode,
        String holderParticipantIdentifier,
        String transferabilityMark,
        Cim025Detail detail
    ) {
        StringBuilder xml = new StringBuilder();
        xml.append(XmlDeclarations.UTF8_XML_DECLARATION).append("<Document><MainBody>");
        appendMsgId(xml, messageId, createdAt);
        appendOriginalMsgId(xml, originalMessageId, originalCreatedAt);
        if (detail != null && !blank(detail.getProcessCode())) {
            xml.append("<BizCtrlInf>")
                .append(element("PrcCd", detail.getProcessCode()));
            if (!blank(detail.getProcessMessage())) {
                xml.append(element("PrcMsg", detail.getProcessMessage()));
            }
            xml.append("</BizCtrlInf>");
        }
        if (detail != null && !blank(detail.getDeliveryOrderNo())) {
            xml.append(element("DlvOrderNo", detail.getDeliveryOrderNo()));
        }
        boolean omitDraft = detail != null && detail.isOmitDraft();
        if (!omitDraft) {
            xml.append("<DraftBasicInf>")
                .append(element("CdNo", packageNo));
            if (subrange != null) {
                xml.append(element("CdRange", subrange));
            }
            xml.append(moneyElement("CdAmt", amount));
            if (standardAmount != null) {
                xml.append(moneyElement("StdAmt", standardAmount));
            }
            xml.append("</DraftBasicInf>");
            xml.append("<DraftInf>")
                .append(element("CdMedia", "ME02"))
                .append(element("CdType", billType == null ? "AC01" : billType))
                .append(element("CdSource", billSource == null ? "CS02" : billSource))
                .append(element("IssDt", issueDate == null ? null : DATE.format(issueDate)))
                .append(element("DueDt", dueDate == null ? null : DATE.format(dueDate)))
                .append("</DraftInf>");
            if (detail != null) {
                appendParty(xml, "DwrInf", detail.getDrawer());
                appendParty(xml, "AcptPsnInf", detail.getAcceptor());
                appendParty(xml, "PyeeInf", detail.getPayee());
                appendParty(xml, "RlvBnkInf", detail.getReleaseBank());
                appendParty(xml, "DsctBnkInf", detail.getDiscountBank());
            }
            HistoryPartyInfo holder = detail == null ? null : detail.getHolder();
            if (holder == null && holderChannelCode != null) {
                // 兼容旧调用：没有组装详情时仍按持票人字段下发最小 HldrInf。
                holder = new HistoryPartyInfo();
                holder.setChannelCode(holderChannelCode);
                holder.setParticipantCode(holderParticipantIdentifier);
                holder.setIdentifier(holderParticipantIdentifier);
            }
            appendParty(xml, "HldrInf", holder);
            xml.append("<DraftStatusInf>")
                .append(element("BnedMtmrk", transferabilityMark == null ? "EM00" : transferabilityMark))
                .append(element("RiskStatus", riskStatus == null ? "RS00" : riskStatus))
                .append(element("CdStatus", billStatusCode(billStatus)))
                .append(element("CdTransFlag", circulationFlagCode(circulationFlag)))
                .append("</DraftStatusInf>");
            if (detail != null) {
                appendHistory(xml, detail.getHistory());
                appendDetailExtensions(xml, detail);
            }
        }
        xml.append("</MainBody><CdesSgntr>SIMULATED</CdesSgntr></Document>");
        return xml.toString();
    }

    /**
     * 输出 CIM.025 参与者信息组件。
     *
     * <p>实现要点：企业等非直接主体输出 `NoDrtPtcptInf`（名称、统一识别代码、识别类型、
     * 票据账户、银行账户）；具有票据业务系统分配识别代码的主体输出 `DrtPtcptInf`。
     * 两者都缺少必要字段时不输出该块，避免生成不满足基数的 XML。
     *
     * @param xml 当前报文缓冲区。
     * @param tag 参与者组件标签，例如 `DwrInf`、`HldrInf`。
     * @param party 参与方信息。
     */
    private void appendParty(
        StringBuilder xml,
        String tag,
        HistoryPartyInfo party
    ) {
        if (party == null || blank(party.getChannelCode())) {
            return;
        }
        xml.append("<").append(tag).append(">");
        xml.append(element("AppBrId", party.getChannelCode()));
        String participantCode = trim(party.getParticipantCode());
        String identifier = trim(party.getIdentifier());
        boolean nonDirect = party.hasNonDirectInfo()
            || (!blank(identifier) && !identifier.equals(participantCode));
        if (nonDirect) {
            String ticketAccount = trim(party.getTicketAccountNo());
            String bankAccount = trim(party.getBankAccountNo());
            if (blank(ticketAccount) && blank(bankAccount) && !blank(identifier)) {
                // 主档可能只保存了主体识别代码；按票据账户回放，避免丢失主体。
                ticketAccount = identifier;
            }
            String distType = trim(party.getDistType());
            if (blank(distType)) {
                distType = blank(bankAccount) ? "DT01" : "DT02";
            }
            xml.append("<NoDrtPtcptInf>");
            String name = trim(party.getNonDirectName());
            if (!blank(name)) {
                xml.append(element("Name", truncate(name, 60)));
            }
            String socialCode = trim(party.getNonDirectIdentifier());
            if (!blank(socialCode)) {
                xml.append(element("SocCode", truncate(socialCode, 32)));
            }
            xml.append(element("DistTp", distType));
            if (!blank(ticketAccount)) {
                xml.append("<CdAcctInf>")
                    .append(element("Acct", truncate(ticketAccount, 32)))
                    .append("</CdAcctInf>");
            }
            String openBankId = trim(party.getOpenBankParticipantCode());
            if (!blank(bankAccount) && !blank(openBankId)) {
                String accountName = firstNonBlank(
                    party.getBankAccountName(),
                    party.getNonDirectName(),
                    identifier
                );
                xml.append("<BrAcctInf>")
                    .append(element("AcctName", truncate(accountName, 150)))
                    .append(element("Acct", truncate(bankAccount, 32)))
                    .append(element("OpenBrId", openBankId))
                    .append("</BrAcctInf>");
            }
            xml.append("</NoDrtPtcptInf>");
        } else {
            String participant = firstNonBlank(participantCode, identifier);
            if (!blank(participant)) {
                xml.append("<DrtPtcptInf>")
                    .append(element("PtcptId", participant))
                    .append("</DrtPtcptInf>");
            }
        }
        xml.append("</").append(tag).append(">");
    }

    /**
     * 输出 CIM.025 票据历史行为信息。
     *
     * @param xml 当前报文缓冲区。
     * @param history 历史行为列表。
     */
    private void appendHistory(
        StringBuilder xml,
        java.util.List<Cim025History> history
    ) {
        if (history == null || history.isEmpty()) {
            return;
        }
        for (Cim025History entry : history) {
            if (entry == null
                || entry.getApplicant() == null
                || blank(entry.getApplicant().getChannelCode())
                || blank(entry.getEndorType())) {
                continue;
            }
            xml.append("<HistoryInf>");
            appendParty(xml, "Rqstr", entry.getApplicant());
            if (entry.getRespondent() != null) {
                appendParty(xml, "Sgnr", entry.getRespondent());
            }
            xml.append("<DraftHistInf>")
                .append(element("EndorTp", entry.getEndorType()))
                .append(element(
                    "Dt",
                    entry.getDate() == null ? null : DATE.format(entry.getDate())
                ))
                .append(element("SgnUpMk", entry.getSignUpMark()))
                .append(element("SgnUpCode", entry.getSignUpCode()))
                .append(element("StlRst", entry.getSettlementResult()))
                .append(element("BillBehSeq", entry.getBillBehaviorSeq()))
                .append("</DraftHistInf>");
            xml.append("</HistoryInf>");
        }
    }

    /**
     * 输出 CIM.025 扩展信息。
     *
     * @param xml 当前报文缓冲区。
     * @param detail 组装详情。
     */
    private void appendDetailExtensions(StringBuilder xml, Cim025Detail detail) {
        if (blank(detail.getRecourseScope())) {
            return;
        }
        xml.append("<ExtInfs><ExtInf>")
            .append(element("Name", "RecRange"))
            .append(element("Value", detail.getRecourseScope()))
            .append("</ExtInf></ExtInfs>");
    }

    /**
     * 返回第一个非空白字符串。
     *
     * @param values 候选值。
     *
     * @return 第一个非空白值；全部为空时返回空串。
     */
    private String firstNonBlank(String... values) {
        if (values == null) {
            return "";
        }
        for (String value : values) {
            String trimmed = trim(value);
            if (!trimmed.isEmpty()) {
                return trimmed;
            }
        }
        return "";
    }

    /**
     * 去除字符串首尾空白。
     *
     * @param value 原始值。
     *
     * @return 去空白后的值；null 返回空串。
     */
    private String trim(String value) {
        return value == null ? "" : value.trim();
    }

    /**
     * 判断字符串是否为空。
     *
     * @param value 待判断值。
     *
     * @return 空值或全空白时返回 true。
     */
    private boolean blank(String value) {
        return value == null || value.trim().isEmpty();
    }

    /**
     * 按最大长度截断字符串，避免超出 XSD 约束。
     *
     * @param value 原始值。
     * @param maxLength 最大长度。
     *
     * @return 截断后的值。
     */
    private String truncate(String value, int maxLength) {
        String text = trim(value);
        if (text.length() <= maxLength) {
            return text;
        }
        return text.substring(0, maxLength);
    }

    /**
     * 按目标 XSD 结构生成`cim004`节点或报文片段。
     *
     * <p>实现要点：按目标 XSD 的节点顺序拼接业务主体、参与者、票据和签名占位字段。
     *
     * @param messageId 本次报文或传输消息的业务标识。
     * @param createdAt 报文创建时间。
     * @param originalMessageId 需要关联或应答的原报文标识。
     * @param originalCreatedAt originalcreatedat业务时间。
     * @param signerChannelCode 签收方相关 CPES 渠道代码。
     * @param signerParticipantIdentifier 签收方参与者相关主体识别代码。
     * @param signUpMark signup标记字符串值，具体格式由对应协议字段约束。
     * @param signUpCode signup代码字符串值，具体格式由对应协议字段约束。
     * @param note 业务处理说明或审批意见。
     * @param unconditionalCommitmentMark unconditionalcommitment标记字符串值，具体格式由对应协议字段约束。
     * @param exchangeSignature 是否exchangesignature的开关。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String cim004(
        String messageId,
        LocalDateTime createdAt,
        String originalMessageId,
        LocalDateTime originalCreatedAt,
        String signerChannelCode,
        String signerParticipantIdentifier,
        String signUpMark,
        String signUpCode,
        String note,
        String unconditionalCommitmentMark,
        boolean exchangeSignature
    ) {
        StringBuilder xml = new StringBuilder();
        xml.append(XmlDeclarations.UTF8_XML_DECLARATION).append("<Document><MainBody>");
        appendMsgId(xml, messageId, createdAt);
        appendOriginalMsgId(xml, originalMessageId, originalCreatedAt);
        // 清分失败时规范允许应答人信息为空，此时不输出空的 SgnPsnInf，避免违反子元素基数。
        if (signerChannelCode != null && !signerChannelCode.trim().isEmpty()) {
            xml.append("<SgnPsnInf>")
                .append(element("AppBrId", signerChannelCode))
                .append("<DrtPtcptInf>").append(element("PtcptId", signerParticipantIdentifier)).append("</DrtPtcptInf>")
                .append("</SgnPsnInf>");
        }
        xml.append("<SgnUpInf>")
            .append(element("Dt", DATE.format(businessDateProvider.currentDate())))
            .append(element("SgnUpMk", signUpMark));
        if (signUpCode != null) {
            xml.append(element("SgnUpCode", signUpCode));
        }
        if (note != null) {
            xml.append(element("OtherInf", note));
        }
        if (unconditionalCommitmentMark != null) {
            xml.append(element("UcondlConsgnmtMrk", unconditionalCommitmentMark));
        }
        xml.append("</SgnUpInf>");
        xml.append("</MainBody>")
            .append(exchangeSignature
                ? "<CdesSgntr>SIMULATED</CdesSgntr>"
                : "<PtcptSgntr>SIMULATED</PtcptSgntr>")
            .append("</Document>");
        return xml.toString();
    }

    /**
     * 按目标 XSD 结构生成`cim002`节点或报文片段。
     *
     * <p>实现要点：按目标 XSD 的节点顺序拼接业务主体、参与者、票据和签名占位字段。
     *
     * @param messageId 本次报文或传输消息的业务标识。
     * @param createdAt 报文创建时间。
     * @param originalMessageId 需要关联或应答的原报文标识。
     * @param originalCreatedAt originalcreatedat业务时间。
     * @param applicantChannelCode applicant相关 CPES 渠道代码。
     * @param applicantParticipantIdentifier applicant参与者相关主体识别代码。
     * @param note 业务处理说明或审批意见。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String cim002(
        String messageId,
        LocalDateTime createdAt,
        String originalMessageId,
        LocalDateTime originalCreatedAt,
        String applicantChannelCode,
        String applicantParticipantIdentifier,
        String note
    ) {
        return cim002(
            messageId,
            createdAt,
            originalMessageId,
            originalCreatedAt,
            applicantChannelCode,
            applicantParticipantIdentifier,
            note,
            false
        );
    }

    /**
     * 按目标 XSD 结构生成 CIM.002，并允许选择上行参与者签章或下行票交所签章。
     *
     * @param messageId 本次报文标识。
     * @param createdAt 报文创建时间。
     * @param originalMessageId 原申请报文标识。
     * @param originalCreatedAt 原申请报文时间。
     * @param applicantChannelCode 撤销申请人渠道。
     * @param applicantParticipantIdentifier 撤销申请人主体识别代码。
     * @param note 撤销说明。
     * @param exchangeSignature true 时输出 CdesSgntr（票交所下行），false 时输出 PtcptSgntr（参与者上行）。
     * @return 返回规范化后的 XML。
     */
    public String cim002(
        String messageId,
        LocalDateTime createdAt,
        String originalMessageId,
        LocalDateTime originalCreatedAt,
        String applicantChannelCode,
        String applicantParticipantIdentifier,
        String note,
        boolean exchangeSignature
    ) {
        StringBuilder xml = new StringBuilder();
        xml.append(XmlDeclarations.UTF8_XML_DECLARATION).append("<Document><MainBody>");
        appendMsgId(xml, messageId, createdAt);
        appendOriginalMsgId(xml, originalMessageId, originalCreatedAt);
        xml.append("<AplPsnInf>")
            .append(element("AppBrId", applicantChannelCode))
            .append("<DrtPtcptInf>")
            .append(element("PtcptId", applicantParticipantIdentifier))
            .append("</DrtPtcptInf>")
            .append("</AplPsnInf>");
        if (note != null) {
            xml.append(element("Note", note));
        }
        xml.append("</MainBody>")
            .append(exchangeSignature
                ? "<CdesSgntr>SIMULATED</CdesSgntr>"
                : "<PtcptSgntr>SIMULATED</PtcptSgntr>")
            .append("</Document>");
        return xml.toString();
    }

    /**
     * 按目标 XSD 结构生成`ces010`节点或报文片段。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param messageId 本次报文或传输消息的业务标识。
     * @param createdAt 报文创建时间。
     * @param originalMessageId 需要关联或应答的原报文标识。
     * @param originalCreatedAt originalcreatedat业务时间。
     * @param resultCode 结果代码字符串值，具体格式由对应协议字段约束。
     * @param message 待处理或解析的报文对象。
     * @param quoteId 交易报价业务标识。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String ces010(
        String messageId,
        LocalDateTime createdAt,
        String originalMessageId,
        LocalDateTime originalCreatedAt,
        String resultCode,
        String message,
        String quoteId
    ) {
        return ces010(
            messageId,
            createdAt,
            originalMessageId,
            originalCreatedAt,
            resultCode,
            message,
            quoteId,
            "BT01"
        );
    }

    /**
     * 按目标 XSD 结构生成`ces010`节点或报文片段。
     *
     * <p>实现要点：按目标 XSD 的节点顺序拼接业务主体、参与者、票据和签名占位字段。
     *
     * @param messageId 本次报文或传输消息的业务标识。
     * @param createdAt 报文创建时间。
     * @param originalMessageId 需要关联或应答的原报文标识。
     * @param originalCreatedAt originalcreatedat业务时间。
     * @param resultCode 结果代码字符串值，具体格式由对应协议字段约束。
     * @param message 待处理或解析的报文对象。
     * @param quoteId 交易报价业务标识。
     * @param businessType 票据业务类型或报文业务类别。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String ces010(
        String messageId,
        LocalDateTime createdAt,
        String originalMessageId,
        LocalDateTime originalCreatedAt,
        String resultCode,
        String message,
        String quoteId,
        String businessType
    ) {
        StringBuilder xml = new StringBuilder();
        xml.append(XmlDeclarations.UTF8_XML_DECLARATION).append("<Document><MainBody>");
        appendMsgId(xml, messageId, createdAt);
        appendOriginalMsgId(xml, originalMessageId, originalCreatedAt);
        xml.append("<BizCtrlInf>")
            .append(element("PrcCd", resultCode))
            .append(element("PrcMsg", truncate(message, 256)))
            .append("</BizCtrlInf>");
        if (quoteId != null && !quoteId.isEmpty()
            && businessType != null && !businessType.isEmpty()) {
            xml.append("<QuoteInf>")
                .append(element("QuoteId", quoteId))
                .append(element("BusiType", businessType))
                .append("</QuoteInf>");
        }
        xml.append("</MainBody><CdesSgntr>SIMULATED</CdesSgntr></Document>");
        return xml.toString();
    }

    /**
     * 按目标 XSD 结构生成转贴现对话报价发送/修改申请报文（CES.001.002）。
     *
     * @param messageId 上行报文标识号。
     * @param createdAt 报文创建时间。
     * @param originalMessageId 修改报价时关联的原报文标识号，首次发送可为空。
     * @param originalCreatedAt 原报文创建时间。
     * @param quote 报价要素记录。
     * @param quoteOp 报价操作标识（0=发送，1=修改发送）。
     * @param bills 报价关联票据清单。
     * @param senderIsBuyer 发送方是否为买入方（买方修改报价时翻转方向与本/对手方）。
     * @return 符合 up/CES.001.002.xsd 的 XML 报文。
     */
    public String ces001(
        String messageId,
        LocalDateTime createdAt,
        String originalMessageId,
        LocalDateTime originalCreatedAt,
        TradeQuoteRecord quote,
        String quoteOp,
        java.util.List<com.finance.billsim.domain.TradeBillRecord> bills,
        boolean senderIsBuyer
    ) {
        StringBuilder xml = new StringBuilder();
        xml.append(XmlDeclarations.UTF8_XML_DECLARATION).append("<Document><MainBody>");
        appendMsgId(xml, messageId, createdAt);
        if (originalMessageId != null && originalCreatedAt != null) {
            appendOriginalMsgId(xml, originalMessageId, originalCreatedAt);
        }
        xml.append("<QuoteInf>");
        if (quote.getQuoteId() != null && !quote.getQuoteId().isEmpty()) {
            xml.append(element("QuoteId", quote.getQuoteId()));
        }
        String direction = defaultText(quote.getTradeDirection(), "TDD02");
        if (senderIsBuyer) {
            direction = flipDirection(direction);
        }
        xml.append(element("QuoteOp", defaultText(quoteOp, "0")))
            .append(element("BusiType", "BT01"))
            .append(element("TrdDir", direction))
            .append("</QuoteInf>");
        appendTradeParticipants(xml, quote, senderIsBuyer);
        appendTradeQuoteFacts(xml, quote, true);
        appendTradeBillList(xml, quote, bills, false);
        xml.append("</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>");
        return xml.toString();
    }

    /**
     * 按目标 XSD 结构生成`ces011`节点或报文片段。
     *
     * <p>实现要点：按目标 XSD 的节点顺序拼接业务主体、参与者、票据和签名占位字段。
     *
     * @param messageId 本次报文或传输消息的业务标识。
     * @param createdAt 报文创建时间。
     * @param originalMessageId 需要关联或应答的原报文标识。
     * @param originalCreatedAt originalcreatedat业务时间。
     * @param quoteId 交易报价业务标识。
     * @param responderBranch responder分支机构字符串值，具体格式由对应协议字段约束。
     * @param responderUser responderuser字符串值，具体格式由对应协议字段约束。
     * @param accepted 业务对手方是否接受当前申请。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String ces011(
        String messageId,
        LocalDateTime createdAt,
        String originalMessageId,
        LocalDateTime originalCreatedAt,
        String quoteId,
        String responderBranch,
        String responderUser,
        boolean accepted
    ) {
        return ces011(
            messageId,
            createdAt,
            originalMessageId,
            originalCreatedAt,
            quoteId,
            "BT01",
            responderBranch,
            responderUser,
            accepted
        );
    }

    /**
     * 按目标 XSD 结构生成指定业务类型（BT01/BT02/BT03）的 CES.011.002 对话报价成交/终止应答报文。
     *
     * <p>实现要点：按 CES.011.002 上行 XSD 顺序组装报文标识、报价单编号、业务类型与应答指令。
     *
     * @param messageId 本次报文标识号。
     * @param createdAt 报文创建时间。
     * @param originalMessageId 原报价申请报文标识号。
     * @param originalCreatedAt 原报价申请报文时间。
     * @param quoteId 报价单编号。
     * @param businessType 业务类型（BT01/BT02/BT03）。
     * @param responderBranch 应答机构参与者代码。
     * @param responderUser 应答交易员 ID。
     * @param accepted 是否同意成交（true=0 成交，false=1 终止，符合票交所 RecCode 码表）。
     * @return 完整 XML 报文字符串。
     */
    public String ces011(
        String messageId,
        LocalDateTime createdAt,
        String originalMessageId,
        LocalDateTime originalCreatedAt,
        String quoteId,
        String businessType,
        String responderBranch,
        String responderUser,
        boolean accepted
    ) {
        StringBuilder xml = new StringBuilder();
        xml.append(XmlDeclarations.UTF8_XML_DECLARATION).append("<Document><MainBody>");
        appendMsgId(xml, messageId, createdAt);
        appendOriginalMsgId(xml, originalMessageId, originalCreatedAt);
        xml.append("<QuoteInf>")
            .append(element("QuoteId", quoteId))
            .append(element("BusiType", defaultText(businessType, "BT01")))
            .append("</QuoteInf>");
        xml.append("<RecInf>")
            .append(element("RecBranch", responderBranch))
            .append(element("RecUser", responderUser))
            .append(element("RecCmd", accepted ? "0" : "1"))
            .append("</RecInf>");
        xml.append("</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>");
        return xml.toString();
    }

    /**
     * 按目标 XSD 结构生成`ces002`节点或报文片段。
     *
     * <p>实现要点：按目标 XSD 的节点顺序拼接业务主体、参与者、票据和签名占位字段。
     *
     * @param messageId 本次报文或传输消息的业务标识。
     * @param createdAt 报文创建时间。
     * @param originalMessageId 需要关联或应答的原报文标识。
     * @param originalCreatedAt originalcreatedat业务时间。
     * @param quote 报价对象，类型为 `TradeQuoteRecord`，作为“ces002”处理的输入。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String ces002(
        String messageId,
        LocalDateTime createdAt,
        String originalMessageId,
        LocalDateTime originalCreatedAt,
        TradeQuoteRecord quote
    ) {
        return ces002(messageId, createdAt, originalMessageId, originalCreatedAt, quote, "0", null, true);
    }

    /**
     * 按目标 XSD 结构生成转贴现对话报价转发报文（CES.002.002），支持修改标识、多票据与接收方视角翻转。
     *
     * @param messageId 下行报文标识号。
     * @param createdAt 报文创建时间。
     * @param originalMessageId 原申请报文标识号。
     * @param originalCreatedAt 原申请报文时间。
     * @param quote 报价记录。
     * @param quoteOp 报价操作标识（0=发送，1=修改发送）。
     * @param bills 报价关联票据清单。
     * @param receiverIsBuyer 接收方是否为买入方（true 时翻转方向与本/对手方视角）。
     * @return 符合 down/CES.002.002.xsd 的 XML 报文。
     */
    public String ces002(
        String messageId,
        LocalDateTime createdAt,
        String originalMessageId,
        LocalDateTime originalCreatedAt,
        TradeQuoteRecord quote,
        String quoteOp,
        java.util.List<com.finance.billsim.domain.TradeBillRecord> bills,
        boolean receiverIsBuyer
    ) {
        StringBuilder xml = new StringBuilder();
        xml.append(XmlDeclarations.UTF8_XML_DECLARATION).append("<Document><MainBody>");
        appendMsgId(xml, messageId, createdAt);
        appendOriginalMsgId(xml, originalMessageId, originalCreatedAt);
        appendTradeQuoteHeader(xml, quote, quoteOp, receiverIsBuyer);
        appendTradeParticipants(xml, quote, receiverIsBuyer);
        appendTradeQuoteFacts(xml, quote, true);
        appendTradeBillList(xml, quote, bills, true);
        xml.append("</MainBody><CdesSgntr>SIMULATED</CdesSgntr></Document>");
        return xml.toString();
    }

    /**
     * 按目标 XSD 结构生成`ces003`节点或报文片段。
     *
     * <p>实现要点：按目标 XSD 的节点顺序拼接业务主体、参与者、票据和签名占位字段。
     *
     * @param messageId 本次报文或传输消息的业务标识。
     * @param createdAt 报文创建时间。
     * @param quote 报价对象，类型为 `TradeQuoteRecord`，作为“ces003”处理的输入。
     * @param dealId 成交业务标识。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String ces003(
        String messageId,
        LocalDateTime createdAt,
        TradeQuoteRecord quote,
        String dealId
    ) {
        return ces003(messageId, createdAt, quote, dealId, null, false);
    }

    /**
     * 按目标 XSD 结构生成转贴现成交通知报文（CES.003.002），支持多票据与买卖双方视角。
     *
     * @param messageId 下行报文标识号。
     * @param createdAt 报文创建时间。
     * @param quote 报价记录。
     * @param dealId 成交单编号。
     * @param bills 成交关联票据清单。
     * @param receiverIsBuyer 接收方是否为买入方。
     * @return 符合 down/CES.003.002.xsd 的 XML 报文。
     */
    public String ces003(
        String messageId,
        LocalDateTime createdAt,
        TradeQuoteRecord quote,
        String dealId,
        java.util.List<com.finance.billsim.domain.TradeBillRecord> bills,
        boolean receiverIsBuyer
    ) {
        StringBuilder xml = new StringBuilder();
        xml.append(XmlDeclarations.UTF8_XML_DECLARATION).append("<Document><MainBody>");
        appendMsgId(xml, messageId, createdAt);
        xml.append("<DealInf>")
            .append(element("DealId", dealId))
            .append(element("TrdType", "TT01"))
            .append(element("TrdDate", DATE.format(businessDateProvider.currentDate())))
            .append(element("DealTime", DATE_TIME.format(createdAt)))
            .append(element("DealSta", "DS01"))
            .append("</DealInf>");
        String direction = defaultText(quote.getTradeDirection(), "TDD02");
        if (receiverIsBuyer) {
            direction = flipDirection(direction);
        }
        xml.append("<QuoteInf>")
            .append(element("QuoteId", quote.getQuoteId()))
            .append(element("BusiType", "BT01"))
            .append(element("TrdDir", direction))
            .append("</QuoteInf>");
        appendTradeParticipants(xml, quote, receiverIsBuyer);
        appendTradeQuoteFacts(xml, quote, false);
        appendTradeBillList(xml, quote, bills, false);
        xml.append("</MainBody><CdesSgntr>SIMULATED</CdesSgntr></Document>");
        return xml.toString();
    }

    /**
     * 按目标 XSD 结构生成`ces012`节点或报文片段（默认手工终止 RefCmd=0）。
     *
     * @param messageId 本次报文或传输消息的业务标识。
     * @param createdAt 报文创建时间。
     * @param quote 报价对象，类型为 `TradeQuoteRecord`，作为“ces012”处理的输入。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String ces012(
        String messageId,
        LocalDateTime createdAt,
        TradeQuoteRecord quote
    ) {
        return ces012(messageId, createdAt, quote, "0");
    }

    /**
     * 按目标 XSD 结构生成对话报价终止通知报文（CES.012.002）。
     *
     * @param messageId 下行报文标识号。
     * @param createdAt 报文创建时间。
     * @param quote 报价记录。
     * @param refCmd 终止原因代码（0=手工终止，1=超时终止，符合票交所 TrcReason 码表）。
     * @return 符合 down/CES.012.002.xsd 的 XML 报文。
     */
    public String ces012(
        String messageId,
        LocalDateTime createdAt,
        TradeQuoteRecord quote,
        String refCmd
    ) {
        StringBuilder xml = new StringBuilder();
        xml.append(XmlDeclarations.UTF8_XML_DECLARATION).append("<Document><MainBody>");
        appendMsgId(xml, messageId, createdAt);
        xml.append("<QuoteInf>")
            .append(element("QuoteId", quote.getQuoteId()))
            .append(element("BusiType", defaultText(quote.getBusinessType(), "BT01")))
            .append("</QuoteInf>");
        xml.append("<RefInf>")
            .append(element("RefCmd", defaultText(refCmd, "0")))
            .append("</RefInf>");
        xml.append("</MainBody><CdesSgntr>SIMULATED</CdesSgntr></Document>");
        return xml.toString();
    }

    /**
     * 按目标 XSD 结构生成质押式回购对话报价发送/修改申请报文（CES.004.002）。
     *
     * <p>实现要点：严格遵循 up/CES.004.002.xsd 节点顺序，供前端发起或自动化样例联调使用。
     *
     * @param messageId 本次报文标识号。
     * @param createdAt 报文创建时间。
     * @param originalMessageId 修改发送时的原报文标识号，首次发送可为空。
     * @param originalCreatedAt 原报文创建时间。
     * @param quote 质押式回购报价记录。
     * @param quoteOp 报价操作标识（0=发送，1=修改发送）。
     * @param bills 报价关联票据清单。
     * @return 符合 up/CES.004.002.xsd 的 XML 报文。
     */
    public String ces004(
        String messageId,
        LocalDateTime createdAt,
        String originalMessageId,
        LocalDateTime originalCreatedAt,
        TradeQuoteRecord quote,
        String quoteOp,
        java.util.List<com.finance.billsim.domain.TradeBillRecord> bills
    ) {
        return ces004(
            messageId, createdAt, originalMessageId, originalCreatedAt, quote, quoteOp, bills, false
        );
    }

    /**
     * 按目标 XSD 结构生成质押式回购对话报价发送/修改申请报文（CES.004.002），支持逆回购方修改报价时翻转方向与本/对手方视角。
     */
    public String ces004(
        String messageId,
        LocalDateTime createdAt,
        String originalMessageId,
        LocalDateTime originalCreatedAt,
        TradeQuoteRecord quote,
        String quoteOp,
        java.util.List<com.finance.billsim.domain.TradeBillRecord> bills,
        boolean senderIsBuyer
    ) {
        StringBuilder xml = new StringBuilder();
        xml.append(XmlDeclarations.UTF8_XML_DECLARATION).append("<Document><MainBody>");
        appendMsgId(xml, messageId, createdAt);
        if (originalMessageId != null && originalCreatedAt != null) {
            appendOriginalMsgId(xml, originalMessageId, originalCreatedAt);
        }
        String direction = defaultText(quote.getTradeDirection(), "CRD02");
        if (senderIsBuyer) {
            direction = flipDirection(direction);
        }
        xml.append("<QuoteInf>");
        if (quote.getQuoteId() != null && !quote.getQuoteId().isEmpty()) {
            xml.append(element("QuoteId", quote.getQuoteId()));
        }
        xml.append(element("QuoteOp", defaultText(quoteOp, "0")))
            .append(element("BusiType", "BT02"))
            .append(element("TrdDir", direction))
            .append("</QuoteInf>");
        appendTradeParticipants(xml, quote, senderIsBuyer);
        appendPledgeRepoQuoteFacts(xml, quote, true);
        appendPledgeRepoBills(xml, quote, bills, false);
        xml.append("</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>");
        return xml.toString();
    }

    /**
     * 按目标 XSD 结构生成质押式回购对话报价转发报文（CES.005.002）。
     *
     * <p>实现要点：严格遵循 down/CES.005.002.xsd 节点顺序，向逆回购方转发完整回购要素与票据详情。
     *
     * @param messageId 下行报文标识号。
     * @param createdAt 报文创建时间。
     * @param originalMessageId 原申请报文标识号。
     * @param originalCreatedAt 原申请报文时间。
     * @param quote 报价记录。
     * @param quoteOp 报价操作标识。
     * @param bills 报价关联票据清单。
     * @return 符合 down/CES.005.002.xsd 的 XML 报文。
     */
    public String ces005(
        String messageId,
        LocalDateTime createdAt,
        String originalMessageId,
        LocalDateTime originalCreatedAt,
        TradeQuoteRecord quote,
        String quoteOp,
        java.util.List<com.finance.billsim.domain.TradeBillRecord> bills
    ) {
        return ces005(
            messageId, createdAt, originalMessageId, originalCreatedAt, quote, quoteOp, bills, true
        );
    }

    /**
     * 按目标 XSD 结构生成质押式回购对话报价转发报文（CES.005.002），支持接收方视角翻转。
     */
    public String ces005(
        String messageId,
        LocalDateTime createdAt,
        String originalMessageId,
        LocalDateTime originalCreatedAt,
        TradeQuoteRecord quote,
        String quoteOp,
        java.util.List<com.finance.billsim.domain.TradeBillRecord> bills,
        boolean receiverIsBuyer
    ) {
        StringBuilder xml = new StringBuilder();
        xml.append(XmlDeclarations.UTF8_XML_DECLARATION).append("<Document><MainBody>");
        appendMsgId(xml, messageId, createdAt);
        appendOriginalMsgId(xml, originalMessageId, originalCreatedAt);
        String direction = defaultText(quote.getTradeDirection(), "CRD02");
        if (receiverIsBuyer) {
            direction = flipDirection(direction);
        }
        xml.append("<QuoteInf>")
            .append(element("QuoteId", quote.getQuoteId()))
            .append(element("QuoteOp", defaultText(quoteOp, "0")))
            .append(element("BusiType", "BT02"))
            .append(element("TrdDir", direction))
            .append("</QuoteInf>");
        appendTradeParticipants(xml, quote, receiverIsBuyer);
        appendPledgeRepoQuoteFacts(xml, quote, true);
        appendPledgeRepoBills(xml, quote, bills, true);
        xml.append("</MainBody><CdesSgntr>SIMULATED</CdesSgntr></Document>");
        return xml.toString();
    }

    public String ces006(
        String messageId,
        LocalDateTime createdAt,
        TradeQuoteRecord quote,
        String dealId,
        java.util.List<com.finance.billsim.domain.TradeBillRecord> bills
    ) {
        return ces006(messageId, createdAt, quote, dealId, bills, false, "TT01");
    }

    /**
     * 按目标 XSD 结构生成质押式回购成交通知报文（CES.006.002），支持对话报价与匿名点击成交及视角翻转。
     */
    public String ces006(
        String messageId,
        LocalDateTime createdAt,
        TradeQuoteRecord quote,
        String dealId,
        java.util.List<com.finance.billsim.domain.TradeBillRecord> bills,
        boolean receiverIsBuyer,
        String tradeType
    ) {
        StringBuilder xml = new StringBuilder();
        xml.append(XmlDeclarations.UTF8_XML_DECLARATION).append("<Document><MainBody>");
        appendMsgId(xml, messageId, createdAt);
        xml.append("<DealInf>")
            .append(element("DealId", dealId))
            .append(element("TrdType", defaultText(tradeType, "TT01")))
            .append(element("TrdDate", DATE.format(businessDateProvider.currentDate())))
            .append(element("DealTime", DATE_TIME.format(createdAt)))
            .append(element("DealSta", "DS01"))
            .append("</DealInf>");
        String direction = defaultText(quote.getTradeDirection(), "CRD02");
        if (receiverIsBuyer) {
            direction = flipDirection(direction);
        }
        xml.append("<QuoteInf>")
            .append(element("QuoteId", quote.getQuoteId()))
            .append(element("BusiType", "BT02"))
            .append(element("TrdDir", direction))
            .append("</QuoteInf>");
        appendTradeParticipants(xml, quote, receiverIsBuyer);
        appendPledgeRepoQuoteFacts(xml, quote, false);
        appendPledgeRepoBills(xml, quote, bills, false);
        xml.append("</MainBody><CdesSgntr>SIMULATED</CdesSgntr></Document>");
        return xml.toString();
    }

    /**
     * 按目标 XSD 结构生成买断式回购对话报价发送/修改申请报文（CES.007.002）。
     *
     * <p>实现要点：严格遵循 up/CES.007.002.xsd 节点顺序（注意 Bill 节点中 TenorDays/TenorDays2 位于 SetAmt2 之后）。
     *
     * @param messageId 上行报文标识号。
     * @param createdAt 报文创建时间。
     * @param originalMessageId 修改发送时的原报文标识号。
     * @param originalCreatedAt 原报文创建时间。
     * @param quote 买断式回购报价记录。
     * @param quoteOp 报价操作标识（0=发送，1=修改发送）。
     * @param bills 报价关联票据清单。
     * @return 符合 up/CES.007.002.xsd 的 XML 报文。
     */
    public String ces007(
        String messageId,
        LocalDateTime createdAt,
        String originalMessageId,
        LocalDateTime originalCreatedAt,
        TradeQuoteRecord quote,
        String quoteOp,
        java.util.List<com.finance.billsim.domain.TradeBillRecord> bills
    ) {
        return ces007(
            messageId, createdAt, originalMessageId, originalCreatedAt, quote, quoteOp, bills, false
        );
    }

    /**
     * 按目标 XSD 结构生成买断式回购对话报价发送/修改申请报文（CES.007.002），支持逆回购方修改报价时翻转方向与本/对手方视角。
     */
    public String ces007(
        String messageId,
        LocalDateTime createdAt,
        String originalMessageId,
        LocalDateTime originalCreatedAt,
        TradeQuoteRecord quote,
        String quoteOp,
        java.util.List<com.finance.billsim.domain.TradeBillRecord> bills,
        boolean senderIsBuyer
    ) {
        StringBuilder xml = new StringBuilder();
        xml.append(XmlDeclarations.UTF8_XML_DECLARATION).append("<Document><MainBody>");
        appendMsgId(xml, messageId, createdAt);
        if (originalMessageId != null && originalCreatedAt != null) {
            appendOriginalMsgId(xml, originalMessageId, originalCreatedAt);
        }
        String direction = defaultText(quote.getTradeDirection(), "CRD02");
        if (senderIsBuyer) {
            direction = flipDirection(direction);
        }
        xml.append("<QuoteInf>");
        if (quote.getQuoteId() != null && !quote.getQuoteId().isEmpty()) {
            xml.append(element("QuoteId", quote.getQuoteId()));
        }
        xml.append(element("QuoteOp", defaultText(quoteOp, "0")))
            .append(element("BusiType", "BT03"))
            .append(element("TrdDir", direction))
            .append("</QuoteInf>");
        appendTradeParticipants(xml, quote, senderIsBuyer);
        appendBuyoutRepoQuoteFacts(xml, quote, true);
        appendBuyoutRepoBills(xml, quote, bills, false, true);
        xml.append("</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>");
        return xml.toString();
    }

    /**
     * 按目标 XSD 结构生成买断式回购对话报价转发报文（CES.008.002）。
     *
     * <p>实现要点：严格遵循 down/CES.008.002.xsd 节点顺序。
     *
     * @param messageId 下行报文标识号。
     * @param createdAt 报文创建时间。
     * @param originalMessageId 原申请报文标识号。
     * @param originalCreatedAt 原申请报文时间。
     * @param quote 报价记录。
     * @param quoteOp 报价操作标识。
     * @param bills 报价关联票据清单。
     * @return 符合 down/CES.008.002.xsd 的 XML 报文。
     */
    public String ces008(
        String messageId,
        LocalDateTime createdAt,
        String originalMessageId,
        LocalDateTime originalCreatedAt,
        TradeQuoteRecord quote,
        String quoteOp,
        java.util.List<com.finance.billsim.domain.TradeBillRecord> bills
    ) {
        return ces008(
            messageId, createdAt, originalMessageId, originalCreatedAt, quote, quoteOp, bills, true
        );
    }

    /**
     * 按目标 XSD 结构生成买断式回购对话报价转发报文（CES.008.002），支持接收方视角翻转。
     */
    public String ces008(
        String messageId,
        LocalDateTime createdAt,
        String originalMessageId,
        LocalDateTime originalCreatedAt,
        TradeQuoteRecord quote,
        String quoteOp,
        java.util.List<com.finance.billsim.domain.TradeBillRecord> bills,
        boolean receiverIsBuyer
    ) {
        StringBuilder xml = new StringBuilder();
        xml.append(XmlDeclarations.UTF8_XML_DECLARATION).append("<Document><MainBody>");
        appendMsgId(xml, messageId, createdAt);
        appendOriginalMsgId(xml, originalMessageId, originalCreatedAt);
        String direction = defaultText(quote.getTradeDirection(), "CRD02");
        if (receiverIsBuyer) {
            direction = flipDirection(direction);
        }
        xml.append("<QuoteInf>")
            .append(element("QuoteId", quote.getQuoteId()))
            .append(element("QuoteOp", defaultText(quoteOp, "0")))
            .append(element("BusiType", "BT03"))
            .append(element("TrdDir", direction))
            .append("</QuoteInf>");
        appendTradeParticipants(xml, quote, receiverIsBuyer);
        appendBuyoutRepoQuoteFacts(xml, quote, true);
        appendBuyoutRepoBills(xml, quote, bills, true, false);
        xml.append("</MainBody><CdesSgntr>SIMULATED</CdesSgntr></Document>");
        return xml.toString();
    }

    public String ces009(
        String messageId,
        LocalDateTime createdAt,
        TradeQuoteRecord quote,
        String dealId,
        java.util.List<com.finance.billsim.domain.TradeBillRecord> bills
    ) {
        return ces009(messageId, createdAt, quote, dealId, bills, false);
    }

    /**
     * 按目标 XSD 结构生成买断式回购成交通知报文（CES.009.002），支持买卖双方视角翻转。
     */
    public String ces009(
        String messageId,
        LocalDateTime createdAt,
        TradeQuoteRecord quote,
        String dealId,
        java.util.List<com.finance.billsim.domain.TradeBillRecord> bills,
        boolean receiverIsBuyer
    ) {
        StringBuilder xml = new StringBuilder();
        xml.append(XmlDeclarations.UTF8_XML_DECLARATION).append("<Document><MainBody>");
        appendMsgId(xml, messageId, createdAt);
        xml.append("<DealInf>")
            .append(element("DealId", dealId))
            .append(element("TrdType", "TT01"))
            .append(element("TrdDate", DATE.format(businessDateProvider.currentDate())))
            .append(element("DealTime", DATE_TIME.format(createdAt)))
            .append(element("DealSta", "DS01"))
            .append("</DealInf>");
        String direction = defaultText(quote.getTradeDirection(), "CRD02");
        if (receiverIsBuyer) {
            direction = flipDirection(direction);
        }
        xml.append("<QuoteInf>")
            .append(element("QuoteId", quote.getQuoteId()))
            .append(element("BusiType", "BT03"))
            .append(element("TrdDir", direction))
            .append("</QuoteInf>");
        appendTradeParticipants(xml, quote, receiverIsBuyer);
        appendBuyoutRepoQuoteFacts(xml, quote, false);
        appendBuyoutRepoBills(xml, quote, bills, false, false);
        xml.append("</MainBody><CdesSgntr>SIMULATED</CdesSgntr></Document>");
        return xml.toString();
    }

    /**
     * 组装质押式回购（BT02）的 QuoteFctInf 节点。
     *
     * @param xml XML 缓冲区。
     * @param quote 报价记录。
     * @param includeQuoteTiming 是否包含 SubDeal 与 QuoteTime。
     */
    private void appendPledgeRepoQuoteFacts(
        StringBuilder xml,
        TradeQuoteRecord quote,
        boolean includeQuoteTiming
    ) {
        BigDecimal buyAmount = quote.getBuyAmount() == null ? quote.getSumAmount() : quote.getBuyAmount();
        BigDecimal secondSetAmt = quote.getSecondSettlementAmount() == null
            ? buyAmount : quote.getSecondSettlementAmount();
        java.time.LocalDate secondSetDate = quote.getSecondSettlementDate() == null
            ? quote.getSettlementDate().plusDays(quote.getTenorDays() == null ? 7 : quote.getTenorDays())
            : quote.getSecondSettlementDate();
        xml.append("<QuoteFctInf>")
            .append(element("CdType", quote.getBillType()))
            .append(element("CdMedia", quote.getMediaCode()))
            .append(element("DrftNm", String.valueOf(quote.getDraftNumber())))
            .append(moneyElement("SumAmt", quote.getSumAmount()))
            .append(moneyElement("BuyAmt", buyAmount))
            .append(element("TenorDays", String.valueOf(quote.getTenorDays())));
        if (includeQuoteTiming) {
            xml.append(element("SubDeal", defaultText(quote.getPartialDeal(), "0")))
                .append(element("QuoteTime", defaultText(quote.getQuoteTime(), "16:30:00")));
        }
        xml.append(element("SetSpeed", quote.getSettlementSpeed()))
            .append(element("ClrTp", quote.getClearType()))
            .append(element("SetTime", defaultText(quote.getLatestSettlementTime(), "17:00:00")))
            .append(element("SetMode", quote.getSettlementMode()))
            .append(moneyElement("SetAmt", quote.getSettlementAmount()))
            .append(moneyElement("SetAmt2", secondSetAmt))
            .append(element("SetDate", DATE.format(quote.getSettlementDate())))
            .append(element("SetDate2", DATE.format(secondSetDate)))
            .append(element("TrdRate", formatRate(quote.getTradeRate())))
            .append(moneyElement("PayInt", quote.getPayInterest()))
            .append(element("YieldRate", formatRate(quote.getYieldRate())))
            .append(element("SelType", defaultText(quote.getSelectType(), "CSM01")));
        if (quote.getPackSeq() != null && !quote.getPackSeq().isEmpty()) {
            xml.append(element("PackSeq", quote.getPackSeq()));
        }
        xml.append("</QuoteFctInf>");
    }

    /**
     * 组装买断式回购（BT03）的 QuoteFctInf 节点。
     *
     * @param xml XML 缓冲区。
     * @param quote 报价记录。
     * @param includeQuoteTiming 是否包含 SubDeal 与 QuoteTime。
     */
    private void appendBuyoutRepoQuoteFacts(
        StringBuilder xml,
        TradeQuoteRecord quote,
        boolean includeQuoteTiming
    ) {
        BigDecimal secondRate = quote.getSecondTradeRate() == null
            ? quote.getTradeRate() : quote.getSecondTradeRate();
        BigDecimal secondPayInt = quote.getSecondPayInterest() == null
            ? quote.getPayInterest() : quote.getSecondPayInterest();
        BigDecimal secondSetAmt = quote.getSecondSettlementAmount() == null
            ? quote.getSumAmount().subtract(secondPayInt) : quote.getSecondSettlementAmount();
        java.time.LocalDate secondSetDate = quote.getSecondSettlementDate() == null
            ? quote.getSettlementDate().plusDays(quote.getTenorDays() == null ? 7 : quote.getTenorDays())
            : quote.getSecondSettlementDate();
        xml.append("<QuoteFctInf>")
            .append(element("CdType", quote.getBillType()))
            .append(element("CdMedia", quote.getMediaCode()))
            .append(element("DrftNm", String.valueOf(quote.getDraftNumber())))
            .append(moneyElement("SumAmt", quote.getSumAmount()))
            .append(element("TenorDays", String.valueOf(quote.getTenorDays())));
        if (includeQuoteTiming) {
            xml.append(element("SubDeal", defaultText(quote.getPartialDeal(), "0")))
                .append(element("QuoteTime", defaultText(quote.getQuoteTime(), "16:30:00")));
        }
        xml.append(element("SetSpeed", quote.getSettlementSpeed()))
            .append(element("ClrTp", quote.getClearType()))
            .append(element("SetTime", defaultText(quote.getLatestSettlementTime(), "17:00:00")))
            .append(element("SetMode", quote.getSettlementMode()))
            .append(moneyElement("SetAmt", quote.getSettlementAmount()))
            .append(moneyElement("SetAmt2", secondSetAmt))
            .append(element("SetDate", DATE.format(quote.getSettlementDate())))
            .append(element("SetDate2", DATE.format(secondSetDate)))
            .append(element("TrdRate", formatRate(quote.getTradeRate())))
            .append(element("TrdRate2", formatRate(secondRate)))
            .append(moneyElement("PayInt", quote.getPayInterest()))
            .append(moneyElement("PayInt2", secondPayInt))
            .append(element("YieldRate", formatRate(quote.getYieldRate())))
            .append("</QuoteFctInf>");
    }

    /**
     * 组装质押式回购（BT02）的 Blist 票据清单节点。
     *
     * @param xml XML 缓冲区。
     * @param quote 报价记录。
     * @param bills 票据清单。
     * @param includeForwardDetails 是否包含转发报文（CES.005）要求的票面详情字段。
     */
    private void appendPledgeRepoBills(
        StringBuilder xml,
        TradeQuoteRecord quote,
        java.util.List<com.finance.billsim.domain.TradeBillRecord> bills,
        boolean includeForwardDetails
    ) {
        xml.append("<Blist>");
        if (bills == null || bills.isEmpty()) {
            BigDecimal buyAmount = quote.getBuyAmount() == null ? quote.getSumAmount() : quote.getBuyAmount();
            appendSinglePledgeRepoBill(
                xml,
                quote,
                quote.getPackageNo(),
                quote.getSubrange(),
                quote.getSumAmount(),
                quote.getStandardAmount(),
                quote.getDueDate(),
                quote.getMaturityDate(),
                quote.getPayInterest(),
                quote.getSettlementAmount(),
                quote.getSecondSettlementAmount() == null ? buyAmount : quote.getSecondSettlementAmount(),
                includeForwardDetails
            );
        } else {
            for (com.finance.billsim.domain.TradeBillRecord bill : bills) {
                BigDecimal payInt = bill.getPayInterest() == null ? quote.getPayInterest() : bill.getPayInterest();
                BigDecimal setAmt = bill.getSettlementAmount() == null ? quote.getSettlementAmount() : bill.getSettlementAmount();
                BigDecimal setAmt2 = bill.getSecondSettlementAmount() == null
                    ? (quote.getSecondSettlementAmount() == null ? bill.getFaceAmount() : quote.getSecondSettlementAmount())
                    : bill.getSecondSettlementAmount();
                appendSinglePledgeRepoBill(
                    xml,
                    quote,
                    bill.getPackageNo(),
                    bill.getSubrange(),
                    bill.getFaceAmount(),
                    bill.getStandardAmount(),
                    bill.getDueDate(),
                    bill.getMaturityDate() == null ? bill.getDueDate() : bill.getMaturityDate(),
                    payInt,
                    setAmt,
                    setAmt2,
                    includeForwardDetails
                );
            }
        }
        xml.append("</Blist>");
    }

    /**
     * 组装单张质押式回购票据节点。
     */
    private void appendSinglePledgeRepoBill(
        StringBuilder xml,
        TradeQuoteRecord quote,
        String packageNo,
        String subrange,
        BigDecimal faceAmount,
        BigDecimal standardAmount,
        java.time.LocalDate dueDate,
        java.time.LocalDate maturityDate,
        BigDecimal payInterest,
        BigDecimal settlementAmount,
        BigDecimal secondSettlementAmount,
        boolean includeForwardDetails
    ) {
        xml.append("<Bill>")
            .append(element("CdNo", packageNo));
        if (subrange != null && !subrange.isEmpty()) {
            xml.append(element("CdRange", subrange));
        }
        xml.append(moneyElement("CdAmt", faceAmount));
        if (standardAmount != null) {
            xml.append(moneyElement("StdAmt", standardAmount));
        }
        xml.append(element("DueDt", DATE.format(dueDate)))
            .append(element("MatDt", DATE.format(maturityDate)));
        if (includeForwardDetails) {
            xml.append(element("DsctDt", DATE.format(quote.getSettlementDate())))
                .append(element("IssDt", DATE.format(dueDate.minusMonths(6))))
                .append(element("DwrName", "出票人"))
                .append(element("PayName", "承兑人"))
                .append(element("AcptSvcrBrId", quote.getBuyerBranch()))
                .append(element("DsctBrId", quote.getSellerBranch()));
        }
        xml.append(moneyElement("PayInt", payInterest))
            .append(moneyElement("SetAmt", settlementAmount))
            .append(moneyElement("SetAmt2", secondSettlementAmount))
            .append("</Bill>");
    }

    /**
     * 组装买断式回购（BT03）的 Blist 票据清单节点。
     *
     * @param xml XML 缓冲区。
     * @param quote 报价记录。
     * @param bills 票据清单。
     * @param includeForwardDetails 是否包含转发报文（CES.008）要求的票面详情字段。
     * @param tenorAtTail 上行 CES.007 的 XSD 规定 TenorDays/TenorDays2 在 SetAmt2 之后；下行 CES.008/009 在 PayInt 之前。
     */
    private void appendBuyoutRepoBills(
        StringBuilder xml,
        TradeQuoteRecord quote,
        java.util.List<com.finance.billsim.domain.TradeBillRecord> bills,
        boolean includeForwardDetails,
        boolean tenorAtTail
    ) {
        xml.append("<Blist>");
        if (bills == null || bills.isEmpty()) {
            BigDecimal payInt2 = quote.getSecondPayInterest() == null ? quote.getPayInterest() : quote.getSecondPayInterest();
            BigDecimal setAmt2 = quote.getSecondSettlementAmount() == null
                ? quote.getSumAmount().subtract(payInt2) : quote.getSecondSettlementAmount();
            int tenor1 = quote.getTenorDays() == null ? 30 : quote.getTenorDays();
            int tenor2 = Math.max(1, tenor1 - 7);
            appendSingleBuyoutRepoBill(
                xml, quote, quote.getPackageNo(), quote.getSubrange(),
                quote.getSumAmount(), quote.getStandardAmount(),
                quote.getDueDate(), quote.getMaturityDate(),
                tenor1, tenor2,
                quote.getPayInterest(), payInt2,
                quote.getSettlementAmount(), setAmt2,
                includeForwardDetails, tenorAtTail
            );
        } else {
            for (com.finance.billsim.domain.TradeBillRecord bill : bills) {
                int tenor1 = bill.getTenorDays() == null
                    ? (quote.getTenorDays() == null ? 30 : quote.getTenorDays()) : bill.getTenorDays();
                int tenor2 = bill.getSecondTenorDays() == null
                    ? Math.max(1, tenor1 - (quote.getTenorDays() == null ? 7 : Math.min(7, quote.getTenorDays())))
                    : bill.getSecondTenorDays();
                BigDecimal payInt1 = bill.getPayInterest() == null ? quote.getPayInterest() : bill.getPayInterest();
                BigDecimal payInt2 = bill.getSecondPayInterest() == null
                    ? (quote.getSecondPayInterest() == null ? payInt1 : quote.getSecondPayInterest())
                    : bill.getSecondPayInterest();
                BigDecimal setAmt1 = bill.getSettlementAmount() == null ? quote.getSettlementAmount() : bill.getSettlementAmount();
                BigDecimal setAmt2 = bill.getSecondSettlementAmount() == null
                    ? bill.getFaceAmount().subtract(payInt2) : bill.getSecondSettlementAmount();
                appendSingleBuyoutRepoBill(
                    xml, quote, bill.getPackageNo(), bill.getSubrange(),
                    bill.getFaceAmount(), bill.getStandardAmount(),
                    bill.getDueDate(), bill.getMaturityDate() == null ? bill.getDueDate() : bill.getMaturityDate(),
                    tenor1, tenor2, payInt1, payInt2, setAmt1, setAmt2,
                    includeForwardDetails, tenorAtTail
                );
            }
        }
        xml.append("</Blist>");
    }

    /**
     * 组装单张买断式回购票据节点。
     */
    private void appendSingleBuyoutRepoBill(
        StringBuilder xml,
        TradeQuoteRecord quote,
        String packageNo,
        String subrange,
        BigDecimal faceAmount,
        BigDecimal standardAmount,
        java.time.LocalDate dueDate,
        java.time.LocalDate maturityDate,
        int tenor1,
        int tenor2,
        BigDecimal payInt1,
        BigDecimal payInt2,
        BigDecimal setAmt1,
        BigDecimal setAmt2,
        boolean includeForwardDetails,
        boolean tenorAtTail
    ) {
        xml.append("<Bill>")
            .append(element("CdNo", packageNo));
        if (subrange != null && !subrange.isEmpty()) {
            xml.append(element("CdRange", subrange));
        }
        xml.append(moneyElement("CdAmt", faceAmount));
        if (standardAmount != null) {
            xml.append(moneyElement("StdAmt", standardAmount));
        }
        xml.append(element("DueDt", DATE.format(dueDate)))
            .append(element("MatDt", DATE.format(maturityDate)));
        if (includeForwardDetails) {
            xml.append(element("DsctDt", DATE.format(quote.getSettlementDate())))
                .append(element("IssDt", DATE.format(dueDate.minusMonths(6))))
                .append(element("DwrName", "出票人"))
                .append(element("PayName", "承兑人"))
                .append(element("AcptSvcrBrId", quote.getBuyerBranch()))
                .append(element("DsctBrId", quote.getSellerBranch()));
        }
        if (!tenorAtTail) {
            xml.append(element("TenorDays", String.valueOf(tenor1)))
                .append(element("TenorDays2", String.valueOf(tenor2)));
        }
        xml.append(moneyElement("PayInt", payInt1))
            .append(moneyElement("PayInt2", payInt2))
            .append(moneyElement("SetAmt", setAmt1))
            .append(moneyElement("SetAmt2", setAmt2));
        if (tenorAtTail) {
            xml.append(element("TenorDays", String.valueOf(tenor1)))
                .append(element("TenorDays2", String.valueOf(tenor2)));
        }
        xml.append("</Bill>");
    }

    /**
     * 按目标 XSD 结构生成`TradeQuoteHeader`节点或报文片段。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param xml xml对象，类型为 `StringBuilder`，作为“appendTradeQuoteHeader”处理的输入。
     * @param quote 报价对象，类型为 `TradeQuoteRecord`，作为“appendTradeQuoteHeader”处理的输入。
     */
    private void appendTradeQuoteHeader(
        StringBuilder xml,
        TradeQuoteRecord quote,
        String quoteOp,
        boolean receiverIsBuyer
    ) {
        String direction = defaultText(quote.getTradeDirection(), "TDD02");
        if (receiverIsBuyer) {
            direction = flipDirection(direction);
        }
        xml.append("<QuoteInf>")
            .append(element("QuoteId", quote.getQuoteId()))
            .append(element("QuoteOp", defaultText(quoteOp, "0")))
            .append(element("BusiType", quote.getBusinessType()))
            .append(element("TrdDir", direction))
            .append("</QuoteInf>");
    }

    private void appendTradeParticipants(StringBuilder xml, TradeQuoteRecord quote) {
        appendTradeParticipants(xml, quote, false);
    }

    private void appendTradeParticipants(
        StringBuilder xml,
        TradeQuoteRecord quote,
        boolean swapToBuyerPerspective
    ) {
        String selfBranch = swapToBuyerPerspective ? quote.getBuyerBranch() : quote.getSellerBranch();
        String selfUser = swapToBuyerPerspective
            ? defaultText(quote.getBuyerUser(), "BUYER")
            : defaultText(quote.getSellerUser(), "SELLER");
        String selfProduct = swapToBuyerPerspective
            ? quote.getBuyerProductId() : quote.getSellerProductId();
        String cpBranch = swapToBuyerPerspective ? quote.getSellerBranch() : quote.getBuyerBranch();
        String cpUser = swapToBuyerPerspective
            ? defaultText(quote.getSellerUser(), "SELLER")
            : defaultText(quote.getBuyerUser(), "BUYER");
        String cpProduct = swapToBuyerPerspective
            ? quote.getSellerProductId() : quote.getBuyerProductId();
        xml.append("<SlfInf>")
            .append(element("ReqBranch", selfBranch));
        if (selfProduct != null && !selfProduct.isEmpty()) {
            xml.append(element("ProductId", selfProduct));
        }
        xml.append(element("ReqUser", selfUser))
            .append("</SlfInf>");
        xml.append("<CpInf>")
            .append(element("CpBranch", cpBranch));
        if (cpProduct != null && !cpProduct.isEmpty()) {
            xml.append(element("CpProductId", cpProduct));
        }
        xml.append(element("CpUser", cpUser))
            .append("</CpInf>");
    }

    private void appendTradeQuoteFacts(
        StringBuilder xml,
        TradeQuoteRecord quote,
        boolean includeQuoteTiming
    ) {
        xml.append("<QuoteFctInf>")
            .append(element("CdType", quote.getBillType()))
            .append(element("CdMedia", quote.getMediaCode()))
            .append(element("DrftNm", String.valueOf(quote.getDraftNumber())))
            .append(moneyElement("SumAmt", quote.getSumAmount()))
            .append(element("TenorDays", String.valueOf(quote.getTenorDays())));
        if (includeQuoteTiming) {
            xml.append(element("SubDeal", defaultText(quote.getPartialDeal(), "0")))
                .append(element("QuoteTime", quote.getQuoteTime()));
        }
        xml.append(element("SetSpeed", quote.getSettlementSpeed()))
            .append(element("ClrTp", quote.getClearType()));
        xml.append(element("SetTime", quote.getLatestSettlementTime()))
            .append(element("SetMode", quote.getSettlementMode()))
            .append(moneyElement("SetAmt", quote.getSettlementAmount()))
            .append(element("SetDate", DATE.format(quote.getSettlementDate())))
            .append(element("TrdRate", formatRate(quote.getTradeRate())))
            .append(moneyElement("PayInt", quote.getPayInterest()))
            .append(element("YieldRate", formatRate(quote.getYieldRate())))
            .append("</QuoteFctInf>");
    }

    private void appendTradeBillList(
        StringBuilder xml,
        TradeQuoteRecord quote,
        java.util.List<com.finance.billsim.domain.TradeBillRecord> bills,
        boolean includeTransferDiscountDetails
    ) {
        xml.append("<Blist>");
        if (bills == null || bills.isEmpty()) {
            appendSingleTransferDiscountBill(
                xml,
                quote,
                quote.getPackageNo(),
                quote.getSubrange(),
                quote.getSumAmount(),
                quote.getStandardAmount(),
                quote.getDueDate(),
                quote.getMaturityDate(),
                null,
                null,
                quote.getTenorDays(),
                quote.getPayInterest(),
                quote.getSettlementAmount(),
                includeTransferDiscountDetails
            );
        } else {
            for (com.finance.billsim.domain.TradeBillRecord bill : bills) {
                appendSingleTransferDiscountBill(
                    xml,
                    quote,
                    bill.getPackageNo(),
                    bill.getSubrange(),
                    bill.getFaceAmount(),
                    bill.getStandardAmount(),
                    bill.getDueDate(),
                    bill.getMaturityDate() == null ? bill.getDueDate() : bill.getMaturityDate(),
                    bill.getIssueDate(),
                    bill.getDiscountDate(),
                    bill.getTenorDays() == null ? quote.getTenorDays() : bill.getTenorDays(),
                    bill.getPayInterest() == null ? quote.getPayInterest() : bill.getPayInterest(),
                    bill.getSettlementAmount() == null ? quote.getSettlementAmount() : bill.getSettlementAmount(),
                    includeTransferDiscountDetails
                );
            }
        }
        xml.append("</Blist>");
    }

    private void appendSingleTransferDiscountBill(
        StringBuilder xml,
        TradeQuoteRecord quote,
        String packageNo,
        String subrange,
        BigDecimal faceAmount,
        BigDecimal standardAmount,
        java.time.LocalDate dueDate,
        java.time.LocalDate maturityDate,
        java.time.LocalDate issueDate,
        java.time.LocalDate discountDate,
        Integer tenorDays,
        BigDecimal payInterest,
        BigDecimal settlementAmount,
        boolean includeTransferDiscountDetails
    ) {
        xml.append("<Bill>")
            .append(element("CdNo", packageNo));
        if (subrange != null && !subrange.isEmpty()) {
            xml.append(element("CdRange", subrange));
        }
        xml.append(moneyElement("CdAmt", faceAmount));
        if (standardAmount != null) {
            xml.append(moneyElement("StdAmt", standardAmount));
        }
        xml.append(element("DueDt", DATE.format(dueDate)))
            .append(element("MatDt", DATE.format(maturityDate)));
        if (includeTransferDiscountDetails) {
            java.time.LocalDate dsctDate = discountDate != null ? discountDate : quote.getSettlementDate();
            java.time.LocalDate issDate = issueDate != null ? issueDate : dueDate.minusMonths(6);
            xml.append(element("DsctDt", DATE.format(dsctDate)))
                .append(element("IssDt", DATE.format(issDate)))
                .append(element("DwrName", "出票人"))
                .append(element("PayName", "承兑人"))
                .append(element("AcptSvcrBrId", quote.getBuyerBranch()))
                .append(element("DsctBrId", quote.getSellerBranch()));
        }
        xml.append(element("TenorDays", String.valueOf(tenorDays == null ? 0 : tenorDays)))
            .append(moneyElement("PayInt", payInterest))
            .append(moneyElement("SetAmt", settlementAmount))
            .append("</Bill>");
    }

    private String flipDirection(String direction) {
        if ("TDD02".equals(direction)) {
            return "TDD01";
        }
        if ("TDD01".equals(direction)) {
            return "TDD02";
        }
        if ("CRD02".equals(direction)) {
            return "CRD01";
        }
        if ("CRD01".equals(direction)) {
            return "CRD02";
        }
        return direction;
    }

    private String formatRate(BigDecimal value) {
        if (value == null) {
            return "0.00";
        }
        BigDecimal scaled = value.setScale(6, BigDecimal.ROUND_HALF_UP).stripTrailingZeros();
        if (scaled.scale() < 2) {
            scaled = scaled.setScale(2, BigDecimal.ROUND_HALF_UP);
        }
        return scaled.toPlainString();
    }

    /**
     * 生成 XML 公共内容 `defaultText`，负责可选值、字符转义和文本规范化。
     *
     * <p>实现要点：对输入做纯转换、比较或空值保护，不访问数据库，也不改变业务状态。
     *
     * @param value 待规范化、拼接或编码的输入值。
     * @param fallback 输入为空时使用的协议缺省值。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String defaultText(String value, String fallback) {
        return value == null || value.isEmpty() ? fallback : value;
    }

    /**
     * 按目标 XSD 结构生成`MsgId`节点或报文片段。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param xml xml对象，类型为 `StringBuilder`，作为“appendMsgId”处理的输入。
     * @param messageId 本次报文或传输消息的业务标识。
     * @param createdAt 报文创建时间。
     */
    private void appendMsgIdSeconds(StringBuilder xml, String messageId, LocalDateTime createdAt) {
        xml.append("<MsgId>")
            .append(element("Id", messageId))
            .append(element("CreDtTm", DATE_TIME_SECONDS.format(createdAt)))
            .append("</MsgId>");
    }

    private void appendOriginalMsgIdSeconds(StringBuilder xml, String messageId, LocalDateTime createdAt) {
        if (messageId == null) {
            return;
        }
        xml.append("<OrgnlMsgId>")
            .append(element("Id", messageId));
        if (createdAt != null) {
            xml.append(element("CreDtTm", DATE_TIME_SECONDS.format(createdAt)));
        }
        xml.append("</OrgnlMsgId>");
    }

    private void appendMsgId(StringBuilder xml, String messageId, LocalDateTime createdAt) {
        // 下游应答必须使用新消息号，同时保留原始消息时间用于关联。
        xml.append("<MsgId>")
            .append(element("Id", messageId))
            .append(element("CreDtTm", DATE_TIME.format(createdAt)))
            .append("</MsgId>");
    }

    /**
     * 按目标 XSD 结构生成`OriginalMsgId`节点或报文片段。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param xml xml对象，类型为 `StringBuilder`，作为“appendOriginalMsgId”处理的输入。
     * @param messageId 本次报文或传输消息的业务标识。
     * @param createdAt 报文创建时间。
     */
    private void appendOriginalMsgId(StringBuilder xml, String messageId, LocalDateTime createdAt) {
        if (messageId == null) {
            return;
        }
        xml.append("<OrgnlMsgId>")
            .append(element("Id", messageId));
        if (createdAt != null) {
            xml.append(element("CreDtTm", DATE_TIME.format(createdAt)));
        }
        xml.append("</OrgnlMsgId>");
    }

    /**
     * 按目标 XSD 结构生成`Extensions`节点或报文片段。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param xml xml对象，类型为 `StringBuilder`，作为“appendExtensions”处理的输入。
     * @param extensions 以业务键组织的extensi映射。
     */
    private void appendExtensions(StringBuilder xml, Map<String, String> extensions) {
        if (extensions == null || extensions.isEmpty()) {
            return;
        }
        xml.append("<ExtInfs>");
        for (Map.Entry<String, String> entry : extensions.entrySet()) {
            xml.append("<ExtInf>")
                .append(element("Name", entry.getKey()))
                .append(element("Value", entry.getValue()))
                .append("</ExtInf>");
        }
        xml.append("</ExtInfs>");
    }

    /**
     * 按目标 XSD 结构生成金额节点或报文片段。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * @param value 待规范化、拼接或编码的输入值。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String money(BigDecimal value) {
        // 金融报文统一保留两位小数，禁止科学计数法和二进制浮点格式。
        return value == null ? null : value.setScale(2, BigDecimal.ROUND_HALF_UP).toPlainString();
    }

    /**
     * 生成 `moneyElement` 金额节点或字段，固定使用两位小数并满足 XSD 数字格式。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param name 名称字符串值，具体格式由对应协议字段约束。
     * @param value 待规范化、拼接或编码的输入值。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String moneyElement(String name, BigDecimal value) {
        if (value == null) {
            return "";
        }
        return "<" + name + " Ccy=\"CNY\">" + money(value) + "</" + name + ">";
    }

    /**
     * 按目标 XSD 结构生成票据状态代码节点或报文片段。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param billStatus 票据当前业务状态码。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String billStatusCode(String billStatus) {
        if ("已出票".equals(billStatus)) {
            return "CS01";
        }
        if ("已承兑".equals(billStatus)) {
            return "CS02";
        }
        if ("已收票".equals(billStatus)) {
            return "CS03";
        }
        if ("已到期".equals(billStatus) || "已拒付".equals(billStatus)) {
            return "CS04";
        }
        if ("已终止".equals(billStatus)
            || "已作废".equals(billStatus)
            || "已撤销".equals(billStatus)
            || "已取消".equals(billStatus)) {
            return "CS05";
        }
        if ("已结清".equals(billStatus)) {
            return "CS06";
        }
        return billStatus;
    }

    /**
     * 按目标 XSD 结构生成`circulationFlagCode`节点或报文片段。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param circulationFlag circulation状态标志。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String circulationFlagCode(String circulationFlag) {
        if ("待收票".equals(circulationFlag)) {
            return "TF0101";
        }
        if ("可流通".equals(circulationFlag)) {
            return "TF0301";
        }
        if ("处理中".equals(circulationFlag)) {
            return "TF0302";
        }
        if ("不可转让".equals(circulationFlag)) {
            return "TF0303";
        }
        if ("已质押".equals(circulationFlag)) {
            return "TF0304";
        }
        if ("待赎回".equals(circulationFlag)) {
            return "TF0305";
        }
        if ("托收在途".equals(circulationFlag)) {
            return "TF0401";
        }
        if ("追索中".equals(circulationFlag)) {
            return "TF0402";
        }
        if ("已结束".equals(circulationFlag)) {
            return "TF0501";
        }
        return circulationFlag;
    }

    /**
     * 生成 XML 公共内容 `element`，负责可选值、字符转义和文本规范化。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param name 名称字符串值，具体格式由对应协议字段约束。
     * @param value 待规范化、拼接或编码的输入值。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String element(String name, String value) {
        if (value == null) {
            return "";
        }
        return "<" + name + ">" + escape(value) + "</" + name + ">";
    }

    /**
     * 生成 XML 公共内容 `escape`，负责可选值、字符转义和文本规范化。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param value 待规范化、拼接或编码的输入值。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String escape(String value) {
        return value.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;");
    }
}
