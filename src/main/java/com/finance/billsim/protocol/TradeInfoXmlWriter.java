package com.finance.billsim.protocol;

import com.finance.billsim.domain.TradeAttachmentRecord;
import com.finance.billsim.domain.TradeContractRecord;
import com.finance.billsim.domain.TradeInfoExtensionRecord;
import com.finance.billsim.domain.TradeInfoRecord;
import com.finance.billsim.domain.TradeInvoiceRecord;
import com.finance.billsim.domain.TradeOtherVoucherRecord;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * 贸易信息查询应答（CIM.033.001）XML 生成器。
 *
 * <p><b>职责契约：</b>按 CIM.033.001 XSD 的节点顺序输出报文标识、处理结果、票据基本信息、
 * 买卖双方（含票据账户和银行账户）、合同、发票、其他凭证、是否匹配、备注和扩展属性；
 * 不执行业务校验，不访问数据库。
 * <p><b>关键不变量：</b>只输出已登记的明细、附件和扩展属性；金额统一两位小数；
 * 出票行为的票据行为流水号不输出；发票使用次数由调用方按发票代码 + 号码计算后传入。
 */
@Component
public class TradeInfoXmlWriter {
    private static final DateTimeFormatter DATE =
        DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter DATE_TIME =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS");
    private static final String PARTY_DIRECT = "D";
    private static final String ROOT_SEQUENCE = "0";

    /**
     * 生成成功的 CIM.033.001 应答。
     *
     * @param messageId 应答报文标识号。
     * @param createdAt 应答报文时间。
     * @param originalMessageId 查询申请报文标识号。
     * @param originalCreatedAt 查询申请报文时间。
     * @param resultCode 处理结果码。
     * @param resultMessage 处理结果说明。
     * @param query 查询申请解析结果。
     * @param info 贸易信息汇总。
     * @param contracts 合同明细。
     * @param invoices 发票明细。
     * @param vouchers 其他凭证明细。
     * @param attachments 附件明细。
     * @param extensions 扩展属性，按原始顺序。
     * @param usageCounts 发票使用次数，键为发票明细主键。
     * @return 返回 CIM.033.001 XML。
     */
    public String cim033(
        String messageId,
        LocalDateTime createdAt,
        String originalMessageId,
        LocalDateTime originalCreatedAt,
        String resultCode,
        String resultMessage,
        ParsedXmlMessage query,
        TradeInfoRecord info,
        List<TradeContractRecord> contracts,
        List<TradeInvoiceRecord> invoices,
        List<TradeOtherVoucherRecord> vouchers,
        List<TradeAttachmentRecord> attachments,
        List<TradeInfoExtensionRecord> extensions,
        Map<Long, Integer> usageCounts
    ) {
        StringBuilder xml = new StringBuilder(XmlDeclarations.UTF8_XML_DECLARATION);
        xml.append("<Document><MainBody>");
        xml.append("<MsgId>")
            .append(element("Id", messageId))
            .append(element("CreDtTm", DATE_TIME.format(createdAt)))
            .append("</MsgId>");
        xml.append("<OrgnlMsgId>")
            .append(element("Id", originalMessageId));
        if (originalCreatedAt != null) {
            xml.append(element("CreDtTm", DATE_TIME.format(originalCreatedAt)));
        }
        xml.append("</OrgnlMsgId>");
        xml.append("<BizCtrlInf>")
            .append(element("PrcCd", resultCode));
        if (resultMessage != null) {
            xml.append(element("PrcMsg", resultMessage));
        }
        xml.append("</BizCtrlInf>");
        xml.append(draftBasic(query, info));
        xml.append(participant("SlfInf", info.getBuyerPartyKind(),
            info.getBuyerChannelCode(), info.getBuyerIdentifier(),
            info.getBuyerName(), info.getBuyerSocCode(),
            info.getBuyerDistType(), info.getBuyerTicketAccount(),
            info.getBuyerBankAccountName(), info.getBuyerBankAccountNo(),
            info.getBuyerOpenBranchId()));
        xml.append(participant("CpInf", info.getSellerPartyKind(),
            info.getSellerChannelCode(), info.getSellerIdentifier(),
            info.getSellerName(), info.getSellerSocCode(),
            info.getSellerDistType(), info.getSellerTicketAccount(),
            info.getSellerBankAccountName(), info.getSellerBankAccountNo(),
            info.getSellerOpenBranchId()));
        Map<String, List<String>> contractAttachments =
            attachmentIndex(attachments, "CONTRACT");
        for (TradeContractRecord contract : contracts) {
            xml.append("<ContInf>")
                .append(element("TraInfTyp", contract.getContType()))
                .append(element("TraMod", contract.getContTradeMode()))
                .append(element("ContNo", contract.getContNo()))
                .append(element("Dt", date(contract.getContDate())))
                .append(moneyElement("ContAmt", contract.getContAmount()))
                .append(attachmentNos("AnxNos", "AnxNo",
                    contractAttachments.get(contract.getContNo())))
                .append("</ContInf>");
        }
        Map<String, List<String>> invoiceAttachments =
            attachmentIndex(attachments, "INVOICE");
        for (TradeInvoiceRecord invoice : invoices) {
            Integer used = usageCounts.get(invoice.getId());
            xml.append("<InvInf>")
                .append(element("CheckCode", invoice.getCheckCode()))
                .append(element("InvNum", invoice.getInvoiceNo()))
                .append(element("InvCd", invoice.getInvoiceCode()))
                .append(moneyElement("InvAmt", invoice.getInvoiceAmount()))
                .append(moneyElement("InvAmtTax", invoice.getAmountWithTax()))
                .append(moneyElement("InvAmtNoTax",
                    invoice.getAmountWithoutTax()))
                .append(element("InvDt", date(invoice.getInvoiceDate())))
                .append(element("InvTyp", invoice.getInvoiceType()))
                .append(attachmentNos("InvAnxNos", "InvAnxNo",
                    invoiceAttachments.get(invoice.getInvoiceCode()
                        + invoice.getInvoiceNo())))
                .append(element("UsedTimes", used == null ? "1"
                    : String.valueOf(used)))
                .append("</InvInf>");
        }
        Map<String, List<String>> otherAttachments =
            attachmentIndex(attachments, "OTHER");
        for (TradeOtherVoucherRecord voucher : vouchers) {
            xml.append("<OthVouInf>")
                .append(element("OthVouNum", voucher.getVoucherNo()))
                .append(element("OthVouPur", voucher.getPurpose()))
                .append(attachmentNos("OthVouNos", "OthVouNo",
                    otherAttachments.get(voucher.getVoucherNo())))
                .append("</OthVouInf>");
        }
        xml.append(element("IsVeriFic", info.getIsVerified()));
        xml.append(element("Notes", info.getNotes()));
        xml.append(extensionBlock(extensions));
        xml.append("</MainBody><CdesSgntr>SIMULATED</CdesSgntr></Document>");
        return xml.toString();
    }

    /**
     * 生成失败应答：只输出报文标识、原报文标识和处理结果，不输出业务明细。
     *
     * @param messageId 应答报文标识号。
     * @param createdAt 应答报文时间。
     * @param originalMessageId 查询申请报文标识号。
     * @param originalCreatedAt 查询申请报文时间。
     * @param resultCode 失败结果码。
     * @param resultMessage 失败原因。
     * @return 返回失败 CIM.033.001 XML。
     */
    public String cim033Failure(
        String messageId,
        LocalDateTime createdAt,
        String originalMessageId,
        LocalDateTime originalCreatedAt,
        String resultCode,
        String resultMessage
    ) {
        return XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + "<MsgId>"
            + element("Id", messageId)
            + element("CreDtTm", DATE_TIME.format(createdAt))
            + "</MsgId>"
            + "<OrgnlMsgId>"
            + element("Id", originalMessageId)
            + (originalCreatedAt == null
                ? ""
                : element("CreDtTm", DATE_TIME.format(originalCreatedAt)))
            + "</OrgnlMsgId>"
            + "<BizCtrlInf>"
            + element("PrcCd", resultCode)
            + element("PrcMsg", resultMessage)
            + "</BizCtrlInf>"
            + "</MainBody><CdesSgntr>SIMULATED</CdesSgntr></Document>";
    }

    /**
     * 票据基本信息按查询申请回显，贸易金额和贸易方式取登记值。
     */
    private String draftBasic(ParsedXmlMessage query, TradeInfoRecord info) {
        String packageNo = query.getPackageNo() == null
            ? info.getPackageNo()
            : query.getPackageNo();
        String subrange = query.getSubrange() == null
            ? info.getSubrange()
            : query.getSubrange();
        BigDecimal billAmount = query.getPackageAmount() == null
            ? info.getTradeAmount()
            : query.getPackageAmount();
        String behavior = query.getTradeBillBehavior() == null
            ? info.getBillBehavior()
            : query.getTradeBillBehavior();
        String sequence = query.getTradeBillBehaviorSeq() == null
            ? info.getBillBehaviorSeq()
            : query.getTradeBillBehaviorSeq();
        return "<DraftBasicInf>"
            + element("CdNo", packageNo)
            + element("CdRange", subrange)
            + moneyElement("CdAmt", billAmount)
            + moneyElement("StdAmt", query.getStandardAmount())
            + element("BillBeh", behavior)
            + element("BillBehSeq", ROOT_SEQUENCE.equals(sequence)
                ? null
                : sequence)
            + moneyElement("TraAmt", info.getTradeAmount())
            + element("TraMod", info.getTradeMode())
            + "</DraftBasicInf>";
    }

    /**
     * 输出参与者组件：直接主体只输出业务主体识别代码，非直接主体输出名称、社会信用代码、
     * 识别类型以及报文携带的票据账户和银行账户。
     */
    private String participant(
        String tag,
        String partyKind,
        String channelCode,
        String identifier,
        String name,
        String socialCode,
        String distributionType,
        String ticketAccountNo,
        String bankAccountName,
        String bankAccountNo,
        String openBranchId
    ) {
        boolean direct = PARTY_DIRECT.equals(partyKind)
            || (partyKind == null && name == null && socialCode == null);
        StringBuilder xml = new StringBuilder();
        xml.append("<").append(tag).append(">")
            .append(element("AppBrId", channelCode));
        if (direct) {
            xml.append("<DrtPtcptInf>")
                .append(element("PtcptId", identifier))
                .append("</DrtPtcptInf>");
        } else {
            xml.append("<NoDrtPtcptInf>")
                .append(element("Name", name))
                .append(element("SocCode", socialCode))
                .append(element("DistTp",
                    distributionType == null ? "DT01" : distributionType));
            if (ticketAccountNo != null) {
                xml.append("<CdAcctInf>")
                    .append(element("Acct", ticketAccountNo))
                    .append("</CdAcctInf>");
            }
            if (bankAccountName != null
                || bankAccountNo != null
                || openBranchId != null) {
                xml.append("<BrAcctInf>")
                    .append(element("AcctName", bankAccountName))
                    .append(element("Acct", bankAccountNo))
                    .append(element("OpenBrId", openBranchId))
                    .append("</BrAcctInf>");
            }
            xml.append("</NoDrtPtcptInf>");
        }
        return xml.append("</").append(tag).append(">").toString();
    }

    private String extensionBlock(List<TradeInfoExtensionRecord> extensions) {
        if (extensions == null || extensions.isEmpty()) {
            return "";
        }
        StringBuilder xml = new StringBuilder("<ExtInfs>");
        for (TradeInfoExtensionRecord extension : extensions) {
            xml.append("<ExtInf>")
                .append(element("Name", extension.getExtName()))
                .append(element("Value", extension.getExtValue()))
                .append("</ExtInf>");
        }
        return xml.append("</ExtInfs>").toString();
    }

    private String attachmentNos(
        String container,
        String item,
        List<String> values
    ) {
        if (values == null || values.isEmpty()) {
            return "";
        }
        StringBuilder xml = new StringBuilder();
        xml.append("<").append(container).append(">");
        for (String value : values) {
            xml.append(element(item, value));
        }
        return xml.append("</").append(container).append(">").toString();
    }

    private Map<String, List<String>> attachmentIndex(
        List<TradeAttachmentRecord> attachments,
        String documentType
    ) {
        Map<String, List<String>> index = new LinkedHashMap<String, List<String>>();
        for (TradeAttachmentRecord attachment : attachments) {
            if (!documentType.equals(attachment.getDocumentType())) {
                continue;
            }
            List<String> values = index.get(attachment.getDocumentNo());
            if (values == null) {
                values = new ArrayList<String>();
                index.put(attachment.getDocumentNo(), values);
            }
            values.add(attachment.getAttachmentNo());
        }
        return index;
    }

    private String moneyElement(String tag, BigDecimal value) {
        if (value == null) {
            return "";
        }
        return "<" + tag + " Ccy=\"CNY\">"
            + value.setScale(2, BigDecimal.ROUND_HALF_UP).toPlainString()
            + "</" + tag + ">";
    }

    private String element(String tag, String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        return "<" + tag + ">" + escape(value) + "</" + tag + ">";
    }

    private String date(LocalDate value) {
        return value == null ? null : DATE.format(value);
    }

    private String escape(String value) {
        return value.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;");
    }
}
