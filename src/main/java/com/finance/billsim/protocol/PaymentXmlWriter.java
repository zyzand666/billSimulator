package com.finance.billsim.protocol;

import com.finance.billsim.domain.ClearingRequestRecord;
import com.finance.billsim.domain.DiscountRecord;
import com.finance.billsim.domain.PaymentRecord;
import com.finance.billsim.domain.RecourseSettlementRecord;
import com.finance.billsim.domain.SettlementPartyRecord;
import com.finance.billsim.service.BusinessDateProvider;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import org.springframework.stereotype.Component;

/**
 * 付款、清算和结算结果报文的组装器。
 *
 * <p><b>职责契约：</b>协议边界：字段解析和生成必须服从 191 字节传输头、方向 XSD、XML 安全限制和字段基数；本类不得绕过统一入站校验直接调用业务处理器。
 * <p><b>结构说明：</b>协议处理入口/辅助操作包括 `cas001`、`discountCas001`、`recourseCas001`、`cas016`、`cas002`；格式错误必须转换为统一协议异常。
 * <p><b>关键不变量：</b>长度、摘要、XSD、命名空间和外部实体限制必须先于业务字段使用。
 */
@Component
public class PaymentXmlWriter {
    private static final DateTimeFormatter DATE_TIME =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS");
    private static final DateTimeFormatter BUSINESS_DATE =
        DateTimeFormatter.ofPattern("yyyyMMdd");

    private final BusinessDateProvider businessDateProvider;

    /**
     * 构造付款/清算报文组装器。
     *
     * @param businessDateProvider 票交所业务日期提供者，用于按日清算编号。
     */
    public PaymentXmlWriter(BusinessDateProvider businessDateProvider) {
        this.businessDateProvider = businessDateProvider;
    }

    /**
     * 按目标 XSD 结构生成`cas001`节点或报文片段。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * @param messageId 本次报文或传输消息的业务标识。
     * @param createdAt 报文创建时间。
     * @param payment 付款对象，类型为 `PaymentRecord`，作为“cas001”处理的输入。
     * @param clearing 清算对象，类型为 `ClearingRequestRecord`，作为“cas001”处理的输入。
     * @param resultCode 结果代码字符串值，具体格式由对应协议字段约束。
     * @param failureCode 失败代码字符串值，具体格式由对应协议字段约束。
     * @param failureReason 失败reason字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String cas001(
        String messageId,
        LocalDateTime createdAt,
        PaymentRecord payment,
        ClearingRequestRecord clearing,
        String resultCode,
        String failureCode,
        String failureReason
    ) {
        StringBuilder xml = documentStart(messageId, createdAt);
        xml.append("<StlInf>")
            .append(element("DlvOrderNo", clearing.getDeliveryOrderNo()))
            .append(element("StlTm", DATE_TIME.format(createdAt)))
            .append(element("StlTp", "RE2011"))
            .append(element("SetMode", "ST01"))
            .append(element("ClrTp", "CT01"))
            .append(moneyElement("SetAmt", payment.getPaymentAmount()))
            .append(moneyElement("PayInt", BigDecimal.ZERO))
            .append(element("DrftNm", "1"))
            .append(element("CdNo", payment.getPackageNo()));
        if (payment.getSubrange() != null) {
            xml.append(element("CdRange", payment.getSubrange()));
        }
        appendReceiptCorp(xml, payment);
        appendPaymentCorp(xml, payment);
        xml.append("</StlInf><StlRstInf>")
            .append(element("StlRlt", resultCode));
        if (failureCode != null) {
            xml.append(element("StlFailRsn", failureCode));
        }
        xml.append("</StlRstInf>");
        appendExtensions(xml, payment, failureReason);
        xml.append("</MainBody><CdesSgntr>SIMULATED</CdesSgntr></Document>");
        return xml.toString();
    }

    /**
     * 按目标 XSD 结构生成`discountCas001`节点或报文片段。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * @param messageId 本次报文或传输消息的业务标识。
     * @param createdAt 报文创建时间。
     * @param deliveryOrderNo deliveryorderno号码。
     * @param discount 贴现对象，类型为 `DiscountRecord`，作为“discountCas001”处理的输入。
     * @param receiver receiver对象，类型为 `SettlementPartyRecord`，作为“discountCas001”处理的输入。
     * @param payer payer对象，类型为 `SettlementPartyRecord`，作为“discountCas001”处理的输入。
     * @param resultCode 结果代码字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String discountCas001(
        String messageId,
        LocalDateTime createdAt,
        String deliveryOrderNo,
        DiscountRecord discount,
        SettlementPartyRecord receiver,
        SettlementPartyRecord payer,
        String resultCode
    ) {
        StringBuilder xml = documentStart(messageId, createdAt);
        xml.append("<StlInf>")
            .append(element("DlvOrderNo", deliveryOrderNo))
            .append(element("StlTm", DATE_TIME.format(createdAt)))
            .append(element("StlTp", discountSettlementType(discount)))
            .append(element("SetMode", discount.getSettlementMode()))
            .append(element("ClrTp", discount.getClearingType()));
        if ("ST01".equals(discount.getSettlementMode())) {
            xml.append(moneyElement("SetAmt", discount.getSettlementAmount()))
                .append(moneyElement("PayInt", discount.getDiscountInterest()));
        }
        xml.append(element("DrftNm", String.valueOf(draftNumber(discount.getSubrange()))))
            .append(element("CdNo", discount.getPackageNo()));
        if (discount.getSubrange() != null && !"0".equals(discount.getSubrange())) {
            xml.append(element("CdRange", discount.getSubrange()));
        }
        appendSettlementParty(xml, "Rcv", receiver);
        appendSettlementParty(xml, "Pay", payer);
        xml.append("</StlInf><StlRstInf>")
            .append(element("StlRlt", resultCode))
            .append("</StlRstInf>")
            .append("</MainBody><CdesSgntr>SIMULATED</CdesSgntr></Document>");
        return xml.toString();
    }

    /**
     * 按目标 XSD 结构生成回购式贴现赎回（RE4022）的 CAS.001.002 清算结果通知。
     *
     * @param messageId 报文标识。
     * @param createdAt 报文创建时间。
     * @param deliveryOrderNo 交割单号。
     * @param redemption 赎回记录。
     * @param receiver 收款方（原贴入人）。
     * @param payer 付款方（原贴现申请人）。
     * @param resultCode 清算结果代码（R20/R21）。
     * @return CAS.001.002 XML 字符串。
     */
    public String discountRedemptionCas001(
        String messageId,
        LocalDateTime createdAt,
        String deliveryOrderNo,
        com.finance.billsim.domain.DiscountRedemptionRecord redemption,
        SettlementPartyRecord receiver,
        SettlementPartyRecord payer,
        String resultCode
    ) {
        StringBuilder xml = documentStart(messageId, createdAt);
        xml.append("<StlInf>")
            .append(element("DlvOrderNo", deliveryOrderNo))
            .append(element("StlTm", DATE_TIME.format(createdAt)))
            .append(element("StlTp", "RE4022"))
            .append(element("SetMode", redemption.getSettlementMode()))
            .append(element("ClrTp", redemption.getClearingType()));
        if ("ST01".equals(redemption.getSettlementMode())) {
            xml.append(moneyElement("SetAmt", redemption.getSettlementAmount()))
                .append(moneyElement("PayInt", redemption.getRedemptionInterest()));
        }
        xml.append(element("DrftNm", String.valueOf(draftNumber(redemption.getSubrange()))))
            .append(element("CdNo", redemption.getPackageNo()));
        if (redemption.getSubrange() != null && !"0".equals(redemption.getSubrange())) {
            xml.append(element("CdRange", redemption.getSubrange()));
        }
        appendSettlementParty(xml, "Rcv", receiver);
        appendSettlementParty(xml, "Pay", payer);
        xml.append("</StlInf><StlRstInf>")
            .append(element("StlRlt", resultCode))
            .append("</StlRstInf>")
            .append("</MainBody><CdesSgntr>SIMULATED</CdesSgntr></Document>");
        return xml.toString();
    }

    /**
     * 按目标 XSD 结构生成交易与再贴现（转贴现/质押回购/买断回购/再贴现首期与到期）的 CAS.001.002 清算结果通知。
     *
     * @param messageId 下行报文标识号。
     * @param createdAt 报文创建时间。
     * @param deliveryOrderNo 交割单号。
     * @param settlementType 结算业务类型（RE1011/RE1021/RE1022/RE1031/RE1032/RE3011/RE3021/RE3022）。
     * @param settlementMode 结算方式（ST01/ST02）。
     * @param clearType 清算类型（CT01）。
     * @param settlementAmount 结算金额。
     * @param payInterest 应付利息。
     * @param draftNumber 票据张数。
     * @param packageNo 代表票据包号。
     * @param subrange 子票区间（可为空）。
     * @param receiver 收款方机构信息。
     * @param payer 付款方机构信息。
     * @param resultCode 清算结果代码（R20=成功，R21=失败）。
     * @param failureCode 失败代码（可为空）。
     * @return 符合 down/CAS.001.002.xsd 的 XML 报文。
     */
    public String tradeCas001(
        String messageId,
        LocalDateTime createdAt,
        String deliveryOrderNo,
        String dealId,
        String settlementType,
        String settlementMode,
        String clearType,
        BigDecimal settlementAmount,
        BigDecimal payInterest,
        int draftNumber,
        String packageNo,
        String subrange,
        SettlementPartyRecord receiver,
        SettlementPartyRecord payer,
        String resultCode,
        String failureCode
    ) {
        StringBuilder xml = documentStart(messageId, createdAt);
        String effectiveMode = settlementMode == null || settlementMode.isEmpty() ? "ST01" : settlementMode;
        String effectiveClear = clearType == null || clearType.isEmpty() ? "CT01" : clearType;
        boolean dvp = "ST01".equals(effectiveMode);
        xml.append("<StlInf>")
            .append(element("DlvOrderNo", deliveryOrderNo))
            .append(element("StlTm", DATE_TIME.format(createdAt)))
            .append(element("StlTp", settlementType))
            .append(element("SetMode", effectiveMode))
            .append(element("ClrTp", effectiveClear));
        if (dvp) {
            xml.append(moneyElement("SetAmt", settlementAmount))
                .append(moneyElement("PayInt", payInterest == null ? BigDecimal.ZERO : payInterest));
        }
        xml.append(element("DrftNm", String.valueOf(Math.max(1, draftNumber))));
        if (dealId != null && !dealId.isEmpty()) {
            xml.append(element("DealId", dealId));
        }
        xml.append(element("CdNo", packageNo));
        if (subrange != null && !subrange.isEmpty() && !"0".equals(subrange)) {
            xml.append(element("CdRange", subrange));
        }
        appendSettlementParty(xml, "Rcv", receiver, dvp);
        appendSettlementParty(xml, "Pay", payer, dvp);
        xml.append("</StlInf><StlRstInf>")
            .append(element("StlRlt", resultCode));
        if (failureCode != null && !failureCode.isEmpty()) {
            xml.append(element("StlFailRsn", failureCode));
        }
        xml.append("</StlRstInf>")
            .append("</MainBody><CdesSgntr>SIMULATED</CdesSgntr></Document>");
        return xml.toString();
    }

    /**
     * 按目标 XSD 结构生成`recourseCas001`节点或报文片段。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * @param messageId 本次报文或传输消息的业务标识。
     * @param createdAt 报文创建时间。
     * @param settlement 结算对象，类型为 `RecourseSettlementRecord`，作为“recourseCas001”处理的输入。
     * @param receiver receiver对象，类型为 `SettlementPartyRecord`，作为“recourseCas001”处理的输入。
     * @param payer payer对象，类型为 `SettlementPartyRecord`，作为“recourseCas001”处理的输入。
     * @param resultCode 结果代码字符串值，具体格式由对应协议字段约束。
     * @param failureCode 失败代码字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String recourseCas001(
        String messageId,
        LocalDateTime createdAt,
        RecourseSettlementRecord settlement,
        SettlementPartyRecord receiver,
        SettlementPartyRecord payer,
        String resultCode,
        String failureCode
    ) {
        StringBuilder xml = documentStart(messageId, createdAt);
        xml.append("<StlInf>")
            .append(element(
                "DlvOrderNo",
                "RE2021"
                    + BUSINESS_DATE.format(businessDateProvider.currentDate())
                    + String.format("%010d", settlement.getId())
            ))
            .append(element("StlTm", DATE_TIME.format(createdAt)))
            .append(element("StlTp", "RE2021"))
            .append(element("SetMode", settlement.getSettlementMode()))
            .append(element("ClrTp", settlement.getClearingType()));
        if ("ST01".equals(settlement.getSettlementMode())) {
            xml.append(moneyElement("SetAmt", settlement.getSettlementAmount()))
                .append(moneyElement("PayInt", BigDecimal.ZERO));
        }
        xml.append(element("DrftNm", String.valueOf(draftNumber(settlement.getSubrange()))))
            .append(element("CdNo", settlement.getPackageNo()));
        if (settlement.getSubrange() != null && !"0".equals(settlement.getSubrange())) {
            xml.append(element("CdRange", settlement.getSubrange()));
        }
        appendSettlementParty(xml, "Rcv", receiver);
        appendSettlementParty(xml, "Pay", payer);
        xml.append("</StlInf><StlRstInf>")
            .append(element("StlRlt", resultCode));
        if (failureCode != null) {
            xml.append(element("StlFailRsn", failureCode));
        }
        xml
            .append("</StlRstInf>")
            .append("</MainBody><CdesSgntr>SIMULATED</CdesSgntr></Document>");
        return xml.toString();
    }

    /**
     * 按目标 XSD 结构生成`cas016`节点或报文片段。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * @param messageId 本次报文或传输消息的业务标识。
     * @param createdAt 报文创建时间。
     * @param payment 付款对象，类型为 `PaymentRecord`，作为“cas016”处理的输入。
     * @param clearing 清算对象，类型为 `ClearingRequestRecord`，作为“cas016”处理的输入。
     * @param resultCode 结果代码字符串值，具体格式由对应协议字段约束。
     * @param failureCode 失败代码字符串值，具体格式由对应协议字段约束。
     * @param failureReason 失败reason字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String cas016(
        String messageId,
        LocalDateTime createdAt,
        PaymentRecord payment,
        ClearingRequestRecord clearing,
        String resultCode,
        String failureCode,
        String failureReason
    ) {
        StringBuilder xml = documentStart(messageId, createdAt);
        xml.append("<StlInf>")
            .append(element("DlvOrderNo", clearing.getDeliveryOrderNo()))
            .append(element("StlTm", DATE_TIME.format(createdAt)))
            .append(element("StlTp", "RE2011"))
            .append(element("SetMode", "ST01"))
            .append(element("ClrTp", "CT01"))
            .append(moneyElement("SetAmt", payment.getPaymentAmount()))
            .append(moneyElement("PayInt", BigDecimal.ZERO))
            .append(element("DrftNm", "1"))
            .append(element("CdNo", payment.getPackageNo()));
        if (payment.getSubrange() != null) {
            xml.append(element("CdRange", payment.getSubrange()));
        }
        appendReceiptCorp016(xml, payment);
        appendPaymentCorp016(xml, payment);
        xml.append("</StlInf><StlRstInf>")
            .append(element("StlRlt", resultCode));
        if (failureCode != null) {
            xml.append(element("StlFailRsn", failureCode));
        }
        xml.append("</StlRstInf>");
        appendExtensions(xml, payment, failureReason);
        xml.append("</MainBody><CdesSgntr>SIMULATED</CdesSgntr></Document>");
        return xml.toString();
    }

    /**
     * 按目标 XSD 结构生成`cas002`节点或报文片段。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * @param messageId 本次报文或传输消息的业务标识。
     * @param createdAt 报文创建时间。
     * @param payment 付款对象，类型为 `PaymentRecord`，作为“cas002”处理的输入。
     * @param clearing 清算对象，类型为 `ClearingRequestRecord`，作为“cas002”处理的输入。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String cas002(
        String messageId,
        LocalDateTime createdAt,
        PaymentRecord payment,
        ClearingRequestRecord clearing
    ) {
        StringBuilder xml = documentStart(messageId, createdAt);
        xml.append("<StlInf>")
            .append(element("StlReqNo", clearing.getRequestNo()))
            .append(element("StlTm", DATE_TIME.format(createdAt)))
            .append(element("StlTp", "RE2011"))
            .append(element("SetMode", "ST01"))
            .append(element("ClrTp", "CT01"))
            .append(moneyElement("SetAmt", payment.getPaymentAmount()))
            .append(element("CdNo", payment.getPackageNo()));
        if (payment.getSubrange() != null) {
            xml.append(element("CdRange", payment.getSubrange()));
        }
        xml.append(element("Dbtr", payment.getPayerParticipantCode()))
            .append(element("Crtr", payment.getReceiverParticipantCode()))
            .append("</StlInf>");
        appendExtensions(xml, payment, "付款方资金账户余额不足，资金进入清算排队");
        xml.append("</MainBody><CdesSgntr>SIMULATED</CdesSgntr></Document>");
        return xml.toString();
    }

    /**
     * 按目标 XSD 结构生成`ReceiptCorp`节点或报文片段。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param xml xml对象，类型为 `StringBuilder`，作为“appendReceiptCorp”处理的输入。
     * @param payment 付款对象，类型为 `PaymentRecord`，作为“appendReceiptCorp”处理的输入。
     */
    private void appendReceiptCorp(StringBuilder xml, PaymentRecord payment) {
        xml.append("<RcvCorpInf>")
            .append(element("OpenBrId", numeric9(payment.getReceiverParticipantCode())))
            .append(element("OpBkId", numeric12(payment.getReceiverOpenBranchId())))
            .append(element("SocCode", payment.getReceiverSocCode()))
            .append(element("Acct", payment.getReceiverAccountNo()))
            .append(element("Name", payment.getReceiverAccountName()))
            .append(element(
                "CdAcctNo",
                alphanumeric(payment.getReceiverSubjectIdentifier())
            ))
            .append("</RcvCorpInf>");
    }

    /**
     * 按目标 XSD 结构生成`PaymentCorp`节点或报文片段。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param xml xml对象，类型为 `StringBuilder`，作为“appendPaymentCorp”处理的输入。
     * @param payment 付款对象，类型为 `PaymentRecord`，作为“appendPaymentCorp”处理的输入。
     */
    private void appendPaymentCorp(StringBuilder xml, PaymentRecord payment) {
        xml.append("<PayCorpInf>")
            .append(element("OpenBrId", numeric9(payment.getPayerParticipantCode())))
            .append(element("OpBkId", numeric12(payment.getPayerOpenBranchId())))
            .append(element("SocCode", payment.getPayerSocCode()))
            .append(element("Acct", payment.getPayerAccountNo()))
            .append(element("Name", payment.getPayerAccountName()))
            .append(element(
                "CdAcctNo",
                alphanumeric(payment.getPayerSubjectIdentifier())
            ))
            .append("</PayCorpInf>");
    }

    /**
     * 按目标 XSD 结构生成`ReceiptCorp016`节点或报文片段。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param xml xml对象，类型为 `StringBuilder`，作为“appendReceiptCorp016”处理的输入。
     * @param payment 付款对象，类型为 `PaymentRecord`，作为“appendReceiptCorp016”处理的输入。
     */
    private void appendReceiptCorp016(StringBuilder xml, PaymentRecord payment) {
        String socCode = socialCode(payment.getReceiverSocCode());
        if (socCode == null) {
            return;
        }
        xml.append("<RcvCorpInf>")
            .append(element("OpenBrId", numeric9(payment.getReceiverParticipantCode())))
            .append(element("OpBkId", numeric12(payment.getReceiverOpenBranchId())))
            .append(element("SocCode", socCode))
            .append(element("Acct", payment.getReceiverAccountNo()))
            .append(element("Name", payment.getReceiverAccountName()))
            .append("</RcvCorpInf>");
    }

    /**
     * 按目标 XSD 结构生成`PaymentCorp016`节点或报文片段。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param xml xml对象，类型为 `StringBuilder`，作为“appendPaymentCorp016”处理的输入。
     * @param payment 付款对象，类型为 `PaymentRecord`，作为“appendPaymentCorp016”处理的输入。
     */
    private void appendPaymentCorp016(StringBuilder xml, PaymentRecord payment) {
        String socCode = socialCode(payment.getPayerSocCode());
        if (socCode == null) {
            return;
        }
        xml.append("<PayCorpInf>")
            .append(element("OpenBrId", numeric9(payment.getPayerParticipantCode())))
            .append(element("OpBkId", numeric12(payment.getPayerOpenBranchId())))
            .append(element("SocCode", socCode))
            .append(element("Acct", payment.getPayerAccountNo()))
            .append(element("Name", payment.getPayerAccountName()))
            .append("</PayCorpInf>");
    }

    /**
     * 按目标 XSD 结构生成结算参与方节点或报文片段。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param xml xml对象，类型为 `StringBuilder`，作为“appendSettlementParty”处理的输入。
     * @param rolePrefix roleprefix字符串值，具体格式由对应协议字段约束。
     * @param party 参与方对象，类型为 `SettlementPartyRecord`，作为“appendSettlementParty”处理的输入。
     */
    private void appendSettlementParty(
        StringBuilder xml,
        String rolePrefix,
        SettlementPartyRecord party,
        boolean includeFundAccount
    ) {
        if (party == null) {
            return;
        }
        if (party.isEnterprise()) {
            xml.append("<").append(rolePrefix).append("CorpInf>")
                .append(element("OpenBrId", party.getParticipantCode()))
                .append(element("OpBkId", numeric12(party.getOpenBankId())))
                .append(element("SocCode", socialCode(party.getSocialCode())))
                .append(element("Acct", party.getBankAccountNo()))
                .append(element(
                    "Name",
                    party.getAccountName() == null
                        ? party.getParticipantName()
                        : party.getAccountName()
                ));
            if (party.getTicketAccountNo() != null) {
                if (party.getTicketAccountNo().matches("[a-zA-Z0-9]{1,32}")) {
                    xml.append(element("CdAcctNo", party.getTicketAccountNo()));
                }
            }
            xml.append("</").append(rolePrefix).append("CorpInf>");
            return;
        }
        xml.append("<").append(rolePrefix).append("Inf>")
            .append(element("BrId", participantCode(party.getParticipantCode())))
            .append(element(
                "TAcctNo",
                alphanumeric(defaultText(party.getTicketAccountNo(), party.getParticipantCode()))
            ))
            .append(element(
                "TAcctNm",
                defaultText(party.getParticipantName(), party.getParticipantCode())
            ));
        if (includeFundAccount) {
            xml.append(element("FAcctNo", party.getBankAccountNo()))
                .append(element("FAcctNm", party.getAccountName()));
        }
        xml.append("</").append(rolePrefix).append("Inf>");
    }

    private void appendSettlementParty(
        StringBuilder xml,
        String rolePrefix,
        SettlementPartyRecord party
    ) {
        appendSettlementParty(xml, rolePrefix, party, true);
    }

    /**
     * 按目标 XSD 结构生成贴现结算类型节点或报文片段。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param discount 贴现对象，类型为 `DiscountRecord`，作为“discountSettlementType”处理的输入。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String discountSettlementType(DiscountRecord discount) {
        return "BC09".equals(discount.getBusinessCategory()) ? "RE4021" : "RE4011";
    }

    /**
     * 按目标 XSD 结构生成`Number`节点或报文片段。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * @param subrange 12 位起止序号组成的包含端点子票区间。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    private int draftNumber(String subrange) {
        if (subrange == null || subrange.isEmpty() || "0".equals(subrange)) {
            return 1;
        }
        String[] values = subrange.split(",");
        if (values.length != 2) {
            return 1;
        }
        try {
            long start = Long.parseLong(values[0]);
            long end = Long.parseLong(values[1]);
            long count = end - start + 1;
            return count <= 0 || count > Integer.MAX_VALUE ? 1 : (int) count;
        } catch (NumberFormatException exception) {
            return 1;
        }
    }

    /**
     * 按目标 XSD 结构生成参与者代码节点或报文片段。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param value 待规范化、拼接或编码的输入值。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String participantCode(String value) {
        if (value == null) {
            return null;
        }
        String digits = value.replaceAll("[^0-9]", "");
        return digits.length() == 9 ? digits : null;
    }

    /**
     * 按目标 XSD 结构生成`socialCode`节点或报文片段。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param value 待规范化、拼接或编码的输入值。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String socialCode(String value) {
        if (value == null) {
            return null;
        }
        String normalized = value.replaceAll("[^a-zA-Z0-9]", "");
        return normalized.length() == 18 ? normalized : null;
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
     * 按目标 XSD 结构生成`Extensions`节点或报文片段。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param xml xml对象，类型为 `StringBuilder`，作为“appendExtensions”处理的输入。
     * @param payment 付款对象，类型为 `PaymentRecord`，作为“appendExtensions”处理的输入。
     * @param failureReason 失败reason字符串值，具体格式由对应协议字段约束。
     */
    private void appendExtensions(
        StringBuilder xml,
        PaymentRecord payment,
        String failureReason
    ) {
        boolean active = "ACTIVE".equals(payment.getPaymentType());
        if (!active && failureReason == null) {
            return;
        }
        xml.append("<ExtInfs>");
        if (active) {
            xml.append("<ExtInf><Name>Note1</Name><Value>TP01</Value></ExtInf>");
        }
        if (failureReason != null) {
            xml.append("<ExtInf><Name>Note2</Name><Value>")
                .append(escape(failureReason))
                .append("</Value></ExtInf>");
        }
        xml.append("</ExtInfs>");
    }

    /**
     * 按目标 XSD 结构生成`documentStart`节点或报文片段。
     *
     * <p>实现要点：按目标 XSD 的节点顺序拼接业务主体、参与者、票据和签名占位字段。
     *
     * @param messageId 本次报文或传输消息的业务标识。
     * @param createdAt 报文创建时间。
     *
     * @return 返回 `StringBuilder` 类型的处理结果。
     */
    private StringBuilder documentStart(String messageId, LocalDateTime createdAt) {
        return new StringBuilder(XmlDeclarations.UTF8_XML_DECLARATION)
            .append("<Document><MainBody><MsgId>")
            .append(element("Id", messageId))
            .append(element("CreDtTm", DATE_TIME.format(createdAt)))
            .append("</MsgId>");
    }

    /**
     * 生成 `numeric12` 金额节点或字段，固定使用两位小数并满足 XSD 数字格式。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param value 待规范化、拼接或编码的输入值。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String numeric9(String value) {
        // 开户行代码字段固定 9 位；六位渠道代码补零，满足 XSD 的 MaxMin9NumericText。
        if (value == null) {
            return null;
        }
        String digits = value.replaceAll("[^0-9]", "");
        if (digits.isEmpty()) {
            return null;
        }
        if (digits.length() > 9) {
            return digits.substring(digits.length() - 9);
        }
        StringBuilder padded = new StringBuilder();
        for (int index = digits.length(); index < 9; index++) {
            padded.append('0');
        }
        return padded.append(digits).toString();
    }

    private String numeric12(String value) {
        // 开户行代码字段固定 12 位，业务账户值不满足时用零补齐。
        if (value == null) {
            return null;
        }
        String digits = value.replaceAll("[^0-9]", "");
        if (digits.length() >= 12) {
            return digits.substring(0, 12);
        }
        return null;
    }

    /**
     * 生成 XML 公共内容 `alphanumeric`，负责可选值、字符转义和文本规范化。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param value 待规范化、拼接或编码的输入值。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String alphanumeric(String value) {
        return value == null ? null : value.replaceAll("[^a-zA-Z0-9]", "");
    }

    /**
     * 生成 `moneyElement` 金额节点或字段，固定使用两位小数并满足 XSD 数字格式。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * @param name 名称字符串值，具体格式由对应协议字段约束。
     * @param value 待规范化、拼接或编码的输入值。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String moneyElement(String name, BigDecimal value) {
        BigDecimal safe = value == null ? BigDecimal.ZERO : value;
        return "<" + name + " Ccy=\"CNY\">"
            + safe.setScale(2, BigDecimal.ROUND_HALF_UP).toPlainString()
            + "</" + name + ">";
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
        if (value == null || value.isEmpty()) {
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
