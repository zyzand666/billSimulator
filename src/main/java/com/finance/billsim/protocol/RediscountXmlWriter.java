package com.finance.billsim.protocol;

import com.finance.billsim.domain.RediscountApplyRecord;
import com.finance.billsim.domain.RediscountCreditRecord;
import com.finance.billsim.domain.TradeBillRecord;
import com.finance.billsim.service.BusinessDateProvider;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * 再贴现全系列报文（CES.020 ～ CES.027）XML 组装器。
 *
 * <p><b>职责契约：</b>协议边界：严格按照 `xsd/up/CES.020/022/025.002.xsd` 与
 * `xsd/down/CES.021/023/024/026/027.002.xsd` 规定的标签名（含官方拼写 `ComfirmUsrId`）与顺序组装 XML。
 * <p><b>结构说明：</b>支持再贴现质押式回购申请与成交、再贴现买断申请与成交、
 * 人行审批拒绝退回通知、再贴现作废申请、人行授信通知及受理关系通知。
 * <p><b>关键不变量：</b>金额节点固定携带 `Ccy="CNY"` 与两位小数，利率节点符合 `PercentageRate` 格式。
 */
@Component
public class RediscountXmlWriter {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter DATE_TIME =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS");

    private final BusinessDateProvider businessDateProvider;

    /**
     * 构造再贴现报文组装器。
     *
     * @param businessDateProvider 票交所业务日期提供者。
     */
    public RediscountXmlWriter(BusinessDateProvider businessDateProvider) {
        this.businessDateProvider = businessDateProvider;
    }

    /**
     * 组装再贴现质押式回购发送/修改申请报文（CES.020.002）。
     *
     * @param messageId 上行报文标识号。
     * @param createdAt 报文创建时间。
     * @param apply 再贴现申请单要素。
     * @param bills 标的票据清单。
     * @return 符合 up/CES.020.002.xsd 的 XML 报文。
     */
    public String ces020(
        String messageId,
        LocalDateTime createdAt,
        RediscountApplyRecord apply,
        List<TradeBillRecord> bills
    ) {
        StringBuilder xml = startDocument(messageId, createdAt);
        xml.append("<ApplyAppInf>");
        optional(xml, "ApplyId", apply.getApplyId());
        xml.append(element("ActType", defaultText(apply.getActType(), "0")));
        optional(xml, "ApplyRelId", apply.getApplyRelId());
        xml.append(element("BusiType", "RBT02")).append("</ApplyAppInf>");
        appendRqBrInf(xml, apply);
        xml.append("<CpBrInf>").append(element("CpBrId", apply.getCpBranch())).append("</CpBrInf>");
        BigDecimal buyAmt = apply.getBuyAmount() == null ? apply.getSumAmount() : apply.getBuyAmount();
        BigDecimal payInt = apply.getPayInterest() == null ? BigDecimal.ZERO : apply.getPayInterest();
        BigDecimal setAmt = apply.getFirstSettlementAmount() == null
            ? buyAmt.subtract(payInt) : apply.getFirstSettlementAmount();
        BigDecimal setAmt2 = apply.getSecondSettlementAmount() == null
            ? buyAmt : apply.getSecondSettlementAmount();
        xml.append("<RqInf>")
            .append(element("CdType", apply.getBillType()))
            .append(element("CdMedia", defaultText(apply.getMediaCode(), "ME02")))
            .append(element("DrftNm", String.valueOf(apply.getDraftNumber())))
            .append(money("SumAmt", apply.getSumAmount()))
            .append(money("BuyAmt", buyAmt))
            .append(element("TenorDays", String.valueOf(apply.getTenorDays())))
            .append(element("SetSpeed", defaultText(apply.getSettlementSpeed(), "CS00")))
            .append(element("ClrTp", defaultText(apply.getClearType(), "CT01")))
            .append(element("SetMode", defaultText(apply.getSettlementMode(), "ST02")))
            .append(money("SetAmt", setAmt))
            .append(money("SetAmt2", setAmt2))
            .append(element("SetDate", DATE.format(apply.getFirstSettlementDate())))
            .append(element("SetDate2", DATE.format(
                apply.getSecondSettlementDate() == null
                    ? apply.getFirstSettlementDate().plusDays(apply.getTenorDays())
                    : apply.getSecondSettlementDate()
            )))
            .append(element("TrdRate", formatRate(apply.getTradeRate())))
            .append(money("PayInt", payInt))
            .append("</RqInf>");
        appendApplyBills(xml, bills);
        return finishDocument(xml, "PtcptSgntr");
    }

    /**
     * 组装再贴现质押式回购成交通知报文（CES.021.002）。
     *
     * @param messageId 下行报文标识号。
     * @param createdAt 报文创建时间。
     * @param apply 已成交的再贴现申请单。
     * @param bills 标的票据清单。
     * @return 符合 down/CES.021.002.xsd 的 XML 报文。
     */
    public String ces021(
        String messageId,
        LocalDateTime createdAt,
        RediscountApplyRecord apply,
        List<TradeBillRecord> bills
    ) {
        StringBuilder xml = startDocument(messageId, createdAt);
        appendDealInf(xml, apply, createdAt);
        xml.append("<ApplyAppInf>")
            .append(element("ApplyId", apply.getApplyId()))
            .append(element("BusiType", "RBT02"))
            .append("</ApplyAppInf>");
        appendRqBrInf(xml, apply);
        appendApprovedCpBrInf(xml, apply);
        BigDecimal buyAmt = apply.getBuyAmount() == null ? apply.getSumAmount() : apply.getBuyAmount();
        xml.append("<RqInf>")
            .append(element("CdType", apply.getBillType()))
            .append(element("CdMedia", defaultText(apply.getMediaCode(), "ME02")))
            .append(element("DrftNm", String.valueOf(apply.getDraftNumber())))
            .append(money("SumAmt", apply.getSumAmount()))
            .append(money("BuyAmt", buyAmt))
            .append(element("TenorDays", String.valueOf(apply.getTenorDays())))
            .append(element("SetSpeed", defaultText(apply.getSettlementSpeed(), "CS00")))
            .append(element("ClrTp", defaultText(apply.getClearType(), "CT01")))
            .append(element("SetMode", defaultText(apply.getSettlementMode(), "ST02")))
            .append(element("SetDate", DATE.format(apply.getFirstSettlementDate())))
            .append(element("SetDate2", DATE.format(
                apply.getSecondSettlementDate() == null
                    ? apply.getFirstSettlementDate().plusDays(apply.getTenorDays())
                    : apply.getSecondSettlementDate()
            )))
            .append(element("TrdRate", formatRate(apply.getTradeRate())))
            .append("</RqInf>");
        appendDealBills(xml, apply, bills, false);
        return finishDocument(xml, "CdesSgntr");
    }

    /**
     * 组装再贴现买断发送/修改申请报文（CES.022.002）。
     *
     * @param messageId 上行报文标识号。
     * @param createdAt 报文创建时间。
     * @param apply 再贴现申请单要素。
     * @param bills 标的票据清单。
     * @return 符合 up/CES.022.002.xsd 的 XML 报文。
     */
    public String ces022(
        String messageId,
        LocalDateTime createdAt,
        RediscountApplyRecord apply,
        List<TradeBillRecord> bills
    ) {
        StringBuilder xml = startDocument(messageId, createdAt);
        xml.append("<ApplyAppInf>");
        optional(xml, "ApplyId", apply.getApplyId());
        xml.append(element("ActType", defaultText(apply.getActType(), "0")));
        optional(xml, "ApplyRelId", apply.getApplyRelId());
        xml.append(element("BusiType", "RBT01")).append("</ApplyAppInf>");
        appendRqBrInf(xml, apply);
        xml.append("<CpBrInf>").append(element("CpBrId", apply.getCpBranch())).append("</CpBrInf>");
        BigDecimal payInt = apply.getPayInterest() == null ? BigDecimal.ZERO : apply.getPayInterest();
        BigDecimal setAmt = apply.getFirstSettlementAmount() == null
            ? apply.getSumAmount().subtract(payInt) : apply.getFirstSettlementAmount();
        xml.append("<RqInf>")
            .append(element("CdType", apply.getBillType()))
            .append(element("CdMedia", defaultText(apply.getMediaCode(), "ME02")))
            .append(element("DrftNm", String.valueOf(apply.getDraftNumber())))
            .append(money("SumAmt", apply.getSumAmount()))
            .append(element("TenorDays", String.valueOf(apply.getTenorDays())))
            .append(element("SetSpeed", defaultText(apply.getSettlementSpeed(), "CS00")))
            .append(element("ClrTp", defaultText(apply.getClearType(), "CT01")))
            .append(element("SetMode", defaultText(apply.getSettlementMode(), "ST02")))
            .append(money("SetAmt", setAmt))
            .append(element("SetDate", DATE.format(apply.getFirstSettlementDate())))
            .append(element("TrdRate", formatRate(apply.getTradeRate())))
            .append(money("PayInt", payInt))
            .append("</RqInf>");
        appendApplyBills(xml, bills);
        return finishDocument(xml, "PtcptSgntr");
    }

    /**
     * 组装再贴现买断成交通知报文（CES.023.002）。
     *
     * @param messageId 下行报文标识号。
     * @param createdAt 报文创建时间。
     * @param apply 已成交的再贴现买断申请单。
     * @param bills 标的票据清单。
     * @return 符合 down/CES.023.002.xsd 的 XML 报文。
     */
    public String ces023(
        String messageId,
        LocalDateTime createdAt,
        RediscountApplyRecord apply,
        List<TradeBillRecord> bills
    ) {
        StringBuilder xml = startDocument(messageId, createdAt);
        appendDealInf(xml, apply, createdAt);
        xml.append("<ApplyAppInf>")
            .append(element("ApplyId", apply.getApplyId()))
            .append(element("BusiType", "RBT01"))
            .append("</ApplyAppInf>");
        appendRqBrInf(xml, apply);
        appendApprovedCpBrInf(xml, apply);
        xml.append("<RqInf>")
            .append(element("CdType", apply.getBillType()))
            .append(element("CdMedia", defaultText(apply.getMediaCode(), "ME02")))
            .append(element("DrftNm", String.valueOf(apply.getDraftNumber())))
            .append(money("SumAmt", apply.getSumAmount()))
            .append(element("TenorDays", String.valueOf(apply.getTenorDays())))
            .append(element("SetSpeed", defaultText(apply.getSettlementSpeed(), "CS00")))
            .append(element("ClrTp", defaultText(apply.getClearType(), "CT01")))
            .append(element("SetMode", defaultText(apply.getSettlementMode(), "ST02")))
            .append(element("SetDate", DATE.format(apply.getFirstSettlementDate())))
            .append(element("TrdRate", formatRate(apply.getTradeRate())))
            .append("</RqInf>");
        appendDealBills(xml, apply, bills, true);
        return finishDocument(xml, "CdesSgntr");
    }

    /**
     * 组装再贴现审批结果通知报文（CES.024.002，人行拒绝退回机构）。
     *
     * @param messageId 下行报文标识号。
     * @param createdAt 报文创建时间。
     * @param apply 已退回的申请单记录（已写入新的 ApplyRelId 与人行审批意见）。
     * @param rejectedBills 被拒绝受理的票据清单（可选）。
     * @return 符合 down/CES.024.002.xsd 的 XML 报文。
     */
    public String ces024(
        String messageId,
        LocalDateTime createdAt,
        RediscountApplyRecord apply,
        List<TradeBillRecord> rejectedBills
    ) {
        StringBuilder xml = startDocument(messageId, createdAt);
        xml.append("<ApplyAppInf>")
            .append(element("ApplyId", apply.getApplyId()));
        optional(xml, "ApplyRelId", apply.getApplyRelId());
        xml.append(element("BusiType", apply.getBusinessType()))
            .append("</ApplyAppInf>");
        xml.append("<ApprInf>")
            .append(element("CpBrId", apply.getCpBranch()))
            .append(element("ApprResult", "SU01"))
            .append(element("AcptUsrId", defaultText(apply.getAcptUsrId(), "PBOC01")))
            .append(element("AcptUsrName", defaultText(apply.getAcptUsrName(), "人行受理审核员")))
            .append(element("AcptUsrNote", defaultText(apply.getAcptUsrNote(), "审核退回修改")));
        optional(xml, "CompleteUsrId", apply.getCompleteUsrId());
        optional(xml, "CompleteUsrName", apply.getCompleteUsrName());
        optional(xml, "CompleteUsrNote", apply.getCompleteUsrNote());
        optional(xml, "ApprovalUsrId", apply.getApprovalUsrId());
        optional(xml, "ApprovalUsrName", apply.getApprovalUsrName());
        optional(xml, "ApprovalUsrNote", apply.getApprovalUsrNote());
        xml.append("</ApprInf>");
        if (rejectedBills != null && !rejectedBills.isEmpty()) {
            xml.append("<Blist>");
            for (TradeBillRecord bill : rejectedBills) {
                xml.append("<Bill>")
                    .append(element("CdNo", bill.getPackageNo()));
                optional(xml, "CdRange", bill.getSubrange());
                xml.append("</Bill>");
            }
            xml.append("</Blist>");
        }
        return finishDocument(xml, "CdesSgntr");
    }

    /**
     * 组装再贴现作废申请报文（CES.025.002）。
     *
     * @param messageId 上行报文标识号。
     * @param createdAt 报文创建时间。
     * @param applyId 再贴现申请单编号。
     * @param applyRelId 最近一次退回下发的修改关联号。
     * @param businessType 业务类型（RBT01 / RBT02）。
     * @param rqBranch 申请方机构参与者代码。
     * @param rqUser 申请用户 ID。
     * @param note 作废说明（可选）。
     * @return 符合 up/CES.025.002.xsd 的 XML 报文。
     */
    public String ces025(
        String messageId,
        LocalDateTime createdAt,
        String applyId,
        String applyRelId,
        String businessType,
        String rqBranch,
        String rqUser,
        String note
    ) {
        StringBuilder xml = startDocument(messageId, createdAt);
        xml.append("<ApplyAppInf>")
            .append(element("ApplyId", applyId))
            .append(element("ApplyRelId", applyRelId))
            .append(element("BusiType", businessType))
            .append("</ApplyAppInf>");
        xml.append("<RqBrInf>")
            .append(element("RqBrId", rqBranch))
            .append(element("RqUsrId", defaultText(rqUser, "TRADER1")));
        optional(xml, "Note", note);
        xml.append("</RqBrInf>");
        return finishDocument(xml, "PtcptSgntr");
    }

    /**
     * 组装再贴现授信通知报文（CES.026.002）。
     *
     * @param messageId 下行报文标识号。
     * @param createdAt 报文创建时间。
     * @param branchCode 被授信机构参与者代码。
     * @param credits 授信项列表（1 至 2 条：2=授信余额，3=当月累计发生额）。
     * @return 符合 down/CES.026.002.xsd 的 XML 报文。
     */
    public String ces026(
        String messageId,
        LocalDateTime createdAt,
        String branchCode,
        List<RediscountCreditRecord> credits
    ) {
        StringBuilder xml = startDocument(messageId, createdAt);
        xml.append("<NtInf>")
            .append(element("BrId", branchCode))
            .append("<BrAuthList>");
        for (RediscountCreditRecord credit : credits) {
            xml.append("<BrAuth>")
                .append(element("BrAuthType", credit.getAuthType()))
                .append(money("BrAuthAmt", credit.getAuthAmount()))
                .append(element("IsValid", credit.getIsValid()))
                .append("</BrAuth>");
        }
        xml.append("</BrAuthList></NtInf>");
        return finishDocument(xml, "CdesSgntr");
    }

    /**
     * 组装再贴现受理关系通知报文（CES.027.002）。
     *
     * @param messageId 下行报文标识号。
     * @param createdAt 报文创建时间。
     * @param tpMk 操作类型（0=新增，1=删除）。
     * @param cpBranchCode 人行机构参与者代码。
     * @param branchCode 申请机构参与者代码。
     * @return 符合 down/CES.027.002.xsd 的 XML 报文。
     */
    public String ces027(
        String messageId,
        LocalDateTime createdAt,
        String tpMk,
        String cpBranchCode,
        String branchCode
    ) {
        StringBuilder xml = startDocument(messageId, createdAt);
        xml.append("<NtInf>")
            .append(element("TpMk", tpMk))
            .append(element("CpBrId", cpBranchCode))
            .append(element("BrId", branchCode))
            .append("</NtInf>");
        return finishDocument(xml, "CdesSgntr");
    }

    private StringBuilder startDocument(String messageId, LocalDateTime createdAt) {
        StringBuilder xml = new StringBuilder(XmlDeclarations.UTF8_XML_DECLARATION);
        xml.append("<Document><MainBody><MsgId>")
            .append(element("Id", messageId))
            .append(element("CreDtTm", DATE_TIME.format(createdAt)))
            .append("</MsgId>");
        return xml;
    }

    private String finishDocument(StringBuilder xml, String signatureTag) {
        xml.append("</MainBody><")
            .append(signatureTag)
            .append(">SIMULATED</")
            .append(signatureTag)
            .append("></Document>");
        return xml.toString();
    }

    private void appendDealInf(
        StringBuilder xml,
        RediscountApplyRecord apply,
        LocalDateTime createdAt
    ) {
        xml.append("<DealInf>")
            .append(element("DealId", apply.getDealId()))
            .append(element("TrdDate", DATE.format(businessDateProvider.currentDate())))
            .append(element("DealTime", DATE_TIME.format(createdAt)))
            .append(element("DealSta", "DS01"))
            .append("</DealInf>");
    }

    private void appendRqBrInf(StringBuilder xml, RediscountApplyRecord apply) {
        xml.append("<RqBrInf>")
            .append(element("RqBrId", apply.getRqBranch()))
            .append(element("UsrId", defaultText(apply.getRqUser(), "TRADER1")))
            .append(element("ComfirmUsrId", defaultText(apply.getConfirmUser(), "CONFIRM1")))
            .append("</RqBrInf>");
    }

    private void appendApprovedCpBrInf(StringBuilder xml, RediscountApplyRecord apply) {
        xml.append("<CpBrInf>")
            .append(element("CpBrId", apply.getCpBranch()))
            .append(element("AcptUsrId", defaultText(apply.getAcptUsrId(), "PBOC01")))
            .append(element("AcptUsrName", defaultText(apply.getAcptUsrName(), "人行受理审核员")))
            .append(element("CompleteUsrId", defaultText(apply.getCompleteUsrId(), "PBOC02")))
            .append(element("CompleteUsrName", defaultText(apply.getCompleteUsrName(), "人行复核员")))
            .append(element("ApprovalUsrId", defaultText(apply.getApprovalUsrId(), "PBOC03")))
            .append(element("ApprovalUsrName", defaultText(apply.getApprovalUsrName(), "人行审批员")))
            .append("</CpBrInf>");
    }

    private void appendApplyBills(StringBuilder xml, List<TradeBillRecord> bills) {
        xml.append("<Blist>");
        for (TradeBillRecord bill : bills) {
            xml.append("<Bill>")
                .append(element("CdNo", bill.getPackageNo()));
            optional(xml, "CdRange", bill.getSubrange());
            xml.append(money("CdAmt", bill.getFaceAmount()));
            if (bill.getStandardAmount() != null) {
                xml.append(money("StdAmt", bill.getStandardAmount()));
            }
            xml.append(element("DueDt", DATE.format(bill.getDueDate())))
                .append(element(
                    "MatDt",
                    DATE.format(bill.getMaturityDate() == null
                        ? bill.getDueDate() : bill.getMaturityDate())
                ))
                .append(element("IsDiscount", defaultText(bill.getIsDiscount(), "0")))
                .append(element("IsAllopatric", defaultText(bill.getIsAllopatric(), "0")))
                .append(element("IsMeetPolicy", defaultText(bill.getIsMeetPolicy(), "1")))
                .append("</Bill>");
        }
        xml.append("</Blist>");
    }

    private void appendDealBills(
        StringBuilder xml,
        RediscountApplyRecord apply,
        List<TradeBillRecord> bills,
        boolean includeTenorDays
    ) {
        xml.append("<Blist>");
        for (TradeBillRecord bill : bills) {
            LocalDate matDate = bill.getMaturityDate() == null
                ? bill.getDueDate() : bill.getMaturityDate();
            xml.append("<Bill>")
                .append(element("CdNo", bill.getPackageNo()));
            optional(xml, "CdRange", bill.getSubrange());
            xml.append(money("CdAmt", bill.getFaceAmount()));
            if (bill.getStandardAmount() != null) {
                xml.append(money("StdAmt", bill.getStandardAmount()));
            }
            xml.append(element("DueDt", DATE.format(bill.getDueDate())))
                .append(element("MatDt", DATE.format(matDate)));
            if (includeTenorDays) {
                int tenor;
                if (bill.getTenorDays() != null && bill.getTenorDays() > 0) {
                    tenor = bill.getTenorDays();
                } else if (apply.getFirstSettlementDate() != null && matDate != null) {
                    tenor = (int) Math.max(
                        1L,
                        ChronoUnit.DAYS.between(apply.getFirstSettlementDate(), matDate)
                    );
                } else {
                    tenor = apply.getTenorDays() == null ? 1 : Math.max(1, apply.getTenorDays());
                }
                xml.append(element("TenorDays", String.valueOf(tenor)));
            }
            xml.append("</Bill>");
        }
        xml.append("</Blist>");
    }

    private String formatRate(BigDecimal rate) {
        BigDecimal value = rate == null ? new BigDecimal("0.025000") : rate;
        return value.setScale(6, BigDecimal.ROUND_HALF_UP).toPlainString();
    }

    private String money(String name, BigDecimal value) {
        BigDecimal scaled = (value == null ? BigDecimal.ZERO : value)
            .setScale(2, BigDecimal.ROUND_HALF_UP);
        return "<" + name + " Ccy=\"CNY\">" + scaled.toPlainString() + "</" + name + ">";
    }

    private void optional(StringBuilder xml, String name, String value) {
        if (value != null && !value.isEmpty()) {
            xml.append(element(name, value));
        }
    }

    private String defaultText(String value, String fallback) {
        return value == null || value.isEmpty() ? fallback : value;
    }

    private String element(String name, String value) {
        if (value == null) {
            return "";
        }
        return "<" + name + ">" + escape(value) + "</" + name + ">";
    }

    private String escape(String value) {
        return value.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;");
    }
}
