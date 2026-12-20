package com.finance.billsim.protocol;

import com.finance.billsim.domain.TradeAnonymousQuoteRecord;
import com.finance.billsim.domain.TradeBillRecord;
import com.finance.billsim.domain.TradeClickQuoteRecord;
import com.finance.billsim.domain.TradeInquiryRecord;
import com.finance.billsim.service.BusinessDateProvider;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * 交易族报价、询价、成交和状态通知报文组装器。
 *
 * <p><b>职责契约：</b>协议边界：字段解析和生成必须服从 191 字节传输头、方向 XSD、XML 安全限制和字段基数；本类不得绕过统一入站校验直接调用业务处理器。
 * <p><b>结构说明：</b>协议处理入口/辅助操作包括 `inquiry`、`inquiryForward`、`inquiryCancel`、`clickQuote`、`clickForward`、`clickResponse`、`clickCancel`、`clickStatus`；格式错误必须转换为统一协议异常。
 * <p><b>关键不变量：</b>长度、摘要、XSD、命名空间和外部实体限制必须先于业务字段使用。
 */
@Component
public class TradeFamilyXmlWriter {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter DATE_TIME =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS");

    private final BusinessDateProvider businessDateProvider;

    /**
     * 构造交易族报文组装器。
     *
     * <p>实现要点：保存业务日期提供者，使交易日期和询价日期取票交所业务日期。
     *
     * @param businessDateProvider 票交所业务日期提供者，用于写入交易日期和询价日期。
     */
    public TradeFamilyXmlWriter(BusinessDateProvider businessDateProvider) {
        this.businessDateProvider = businessDateProvider;
    }

    /**
     * 按目标 XSD 结构生成询价节点或报文片段。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param messageId 本次报文或传输消息的业务标识。
     * @param createdAt 报文创建时间。
     * @param originalMessageId 需要关联或应答的原报文标识。
     * @param originalCreatedAt originalcreatedat业务时间。
     * @param inquiry 询价对象，类型为 `TradeInquiryRecord`，作为“inquiry”处理的输入。
     * @param addedBills 待处理的addedb集合。
     * @param deletedBills 待处理的deletedb集合。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String inquiry(
        String messageId,
        LocalDateTime createdAt,
        String originalMessageId,
        LocalDateTime originalCreatedAt,
        TradeInquiryRecord inquiry,
        List<TradeBillRecord> addedBills,
        List<TradeBillRecord> deletedBills
    ) {
        String businessType = inquiry.getBusinessType() == null ? "BT01" : inquiry.getBusinessType();
        StringBuilder xml = document();
        appendMsg(xml, messageId, createdAt);
        // up/CES.013.002.xsd、up/CES.015.002.xsd、up/CES.017.002.xsd 均不含 OrgnlMsgId 节点。
        appendInquiryHeader(xml, inquiry, false);
        xml.append("<ReqInf>")
            .append(element("BranchId", inquiry.getInitiatorBranch()));
        optional(xml, "ProductId", inquiry.getProductId());
        xml.append(element("UserId", inquiry.getInitiatorUser())).append("</ReqInf>");
        appendInquiryFacts(xml, inquiry, businessType);
        // 上行意向询价（BT01/BT02/BT03）的 AddBlist 均仅含 6 个基础票面字段，不含下行补齐的票面详情。
        appendRepoInquiryUpBills(xml, "AddBlist", addedBills);
        appendInquiryBills(xml, "DelBlist", deletedBills, true);
        appendEnd(xml, "PtcptSgntr");
        return xml.toString();
    }

    /**
     * 按目标 XSD 结构生成`inquiryForward`节点或报文片段（支持 CES.014 / CES.016 / CES.018）。
     */
    public String inquiryForward(
        String messageId,
        LocalDateTime createdAt,
        String originalMessageId,
        LocalDateTime originalCreatedAt,
        TradeInquiryRecord inquiry,
        List<TradeBillRecord> bills
    ) {
        return inquiryForward(
            messageId,
            createdAt,
            originalMessageId,
            originalCreatedAt,
            inquiry,
            bills,
            java.util.Collections.emptyList()
        );
    }

    /**
     * 按目标 XSD 结构生成`inquiryForward`节点或报文片段（支持新增/删除票据增量及修改隐藏 SndList）。
     */
    public String inquiryForward(
        String messageId,
        LocalDateTime createdAt,
        String originalMessageId,
        LocalDateTime originalCreatedAt,
        TradeInquiryRecord inquiry,
        List<TradeBillRecord> addedBills,
        List<TradeBillRecord> deletedBills
    ) {
        String businessType = inquiry.getBusinessType() == null ? "BT01" : inquiry.getBusinessType();
        boolean isModify = "1".equals(inquiry.getQuoteOperation());
        StringBuilder xml = document();
        appendMsg(xml, messageId, createdAt);
        appendOriginal(xml, originalMessageId, originalCreatedAt);
        appendInquiryHeader(xml, inquiry, isModify);
        xml.append("<ReqInf>")
            .append(element("BranchId", inquiry.getInitiatorBranch()));
        optional(xml, "ProductId", inquiry.getProductId());
        xml.append(element("UserId", inquiry.getInitiatorUser())).append("</ReqInf>");
        appendInquiryFacts(xml, inquiry, businessType);
        appendInquiryBills(xml, "AddBlist", addedBills, false);
        if (isModify) {
            appendInquiryBills(xml, "DelBlist", deletedBills, true);
        }
        appendEnd(xml, "CdesSgntr");
        return xml.toString();
    }

    /**
     * 按业务类型（BT01/BT02/BT03）组装意向询价 ReqFctInf 节点。
     *
     * @param xml XML 缓冲区。
     * @param inquiry 询价记录。
     * @param businessType 业务类型。
     */
    private void appendInquiryFacts(
        StringBuilder xml,
        TradeInquiryRecord inquiry,
        String businessType
    ) {
        xml.append("<ReqFctInf>")
            .append(element("CdType", inquiry.getBillType()))
            .append(element("CdMedia", inquiry.getMediaCode()));
        if ("BT02".equals(businessType)) {
            BigDecimal buyAmt = inquiry.getBuyAmount() == null ? inquiry.getSumAmount() : inquiry.getBuyAmount();
            money(xml, "BuyAmt", buyAmt);
            optional(xml, "MinTenorDays", inquiry.getMinTenorCode());
            optional(xml, "MaxTenorDays", inquiry.getMaxTenorCode());
            optional(xml, "TrdRate", decimal(inquiry.getTradeRate()));
            optional(xml, "TradeCpType", inquiry.getTradeCounterpartyType());
            optional(xml, "AcceptType", inquiry.getAcceptType());
            optional(xml, "AcptbhType", inquiry.getAcceptingBranchType());
            xml.append(element(
                "SelType",
                inquiry.getSelectType() == null || inquiry.getSelectType().isEmpty()
                    ? "CSM01" : inquiry.getSelectType()
            ));
            optional(xml, "PackSeq", inquiry.getPackSeq());
            optional(xml, "Notes", inquiry.getNotes());
        } else if ("BT03".equals(businessType)) {
            money(xml, "SumAmt", inquiry.getSumAmount());
            optional(xml, "MinTenorDays", inquiry.getMinTenorCode());
            optional(xml, "MaxTenorDays", inquiry.getMaxTenorCode());
            optional(xml, "TrdRate", decimal(inquiry.getTradeRate()));
            optional(xml, "TrdRate2", decimal(inquiry.getSecondTradeRate()));
            optional(xml, "YieldRate", decimal(inquiry.getYieldRate()));
            optional(xml, "TradeCpType", inquiry.getTradeCounterpartyType());
            optional(xml, "AcceptType", inquiry.getAcceptType());
            optional(xml, "AcptbhType", inquiry.getAcceptingBranchType());
            optional(xml, "Notes", inquiry.getNotes());
        } else {
            money(xml, "SumAmt", inquiry.getSumAmount());
            optional(xml, "MinTenorDays", inquiry.getMinTenorCode());
            optional(xml, "MaxTenorDays", inquiry.getMaxTenorCode());
            optional(xml, "TrdRate", decimal(inquiry.getTradeRate()));
            optional(xml, "TradeCpType", inquiry.getTradeCounterpartyType());
            optional(xml, "AcceptType", inquiry.getAcceptType());
            optional(xml, "AcptbhType", inquiry.getAcceptingBranchType());
            optional(xml, "Notes", inquiry.getNotes());
        }
        xml.append("</ReqFctInf>");
    }

    /**
     * 按 up/CES.015.002.xsd 与 up/CES.017.002.xsd 组装回购意向询价上行 AddBlist 节点。
     *
     * @param xml XML 缓冲区。
     * @param container 容器标签名。
     * @param bills 票据清单。
     */
    private void appendRepoInquiryUpBills(
        StringBuilder xml,
        String container,
        List<TradeBillRecord> bills
    ) {
        if (bills == null || bills.isEmpty()) {
            return;
        }
        xml.append("<").append(container).append(">");
        for (TradeBillRecord bill : bills) {
            xml.append("<Bill>")
                .append(element("CdNo", bill.getPackageNo()));
            optional(xml, "CdRange", bill.getSubrange());
            xml.append(amount("CdAmt", bill.getFaceAmount()));
            if (bill.getStandardAmount() != null) {
                xml.append(amount("StdAmt", bill.getStandardAmount()));
            }
            xml.append(element("DueDt", DATE.format(bill.getDueDate())))
                .append(element(
                    "MatDt",
                    DATE.format(bill.getMaturityDate() == null
                        ? bill.getDueDate() : bill.getMaturityDate())
                ))
                .append("</Bill>");
        }
        xml.append("</").append(container).append(">");
    }

    /**
     * 按目标 XSD 结构生成询价撤销节点或报文片段。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param messageId 本次报文或传输消息的业务标识。
     * @param createdAt 报文创建时间。
     * @param inquiry 询价对象，类型为 `TradeInquiryRecord`，作为“inquiryCancel”处理的输入。
     * @param notes notes字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String inquiryCancel(
        String messageId,
        LocalDateTime createdAt,
        TradeInquiryRecord inquiry,
        String notes
    ) {
        return buildInquiryCancel(messageId, createdAt, inquiry, notes, "PtcptSgntr");
    }

    /**
     * 按目标 XSD 结构生成下行意向询价撤销转发通知（CES.019.002，使用 CdesSgntr 签名）。
     */
    public String inquiryCancelDown(
        String messageId,
        LocalDateTime createdAt,
        TradeInquiryRecord inquiry,
        String notes
    ) {
        return buildInquiryCancel(messageId, createdAt, inquiry, notes, "CdesSgntr");
    }

    private String buildInquiryCancel(
        String messageId,
        LocalDateTime createdAt,
        TradeInquiryRecord inquiry,
        String notes,
        String signatureTag
    ) {
        StringBuilder xml = document();
        appendMsg(xml, messageId, createdAt);
        xml.append("<CxlPropsr>")
            .append(element("ReqId", inquiry.getReqId()))
            .append(element("BusiType", inquiry.getBusinessType()))
            .append(element("BranchId", inquiry.getInitiatorBranch()));
        optional(xml, "ProductId", inquiry.getProductId());
        xml.append(element("UserId", inquiry.getInitiatorUser()));
        optional(xml, "Notes", notes);
        xml.append("</CxlPropsr>");
        appendEnd(xml, signatureTag);
        return xml.toString();
    }

    /**
     * 按目标 XSD 结构生成点击成交报价节点或报文片段。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param messageId 本次报文或传输消息的业务标识。
     * @param createdAt 报文创建时间。
     * @param quote 报价对象，类型为 `TradeClickQuoteRecord`，作为“clickQuote”处理的输入。
     * @param bills 待处理的b集合。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String clickQuote(
        String messageId,
        LocalDateTime createdAt,
        TradeClickQuoteRecord quote,
        List<TradeBillRecord> bills
    ) {
        StringBuilder xml = document();
        appendMsg(xml, messageId, createdAt);
        appendClickHeader(xml, quote, false);
        xml.append("<SlfInf>")
            .append(element("ReqBranch", quote.getInitiatorBranch()));
        optional(xml, "ProductId", quote.getProductId());
        xml.append(element("ReqUser", quote.getInitiatorUser())).append("</SlfInf>");
        appendClickFacts(xml, quote);
        appendClickBills(xml, bills, false);
        appendEnd(xml, "PtcptSgntr");
        return xml.toString();
    }

    /**
     * 按目标 XSD 结构生成`clickForward`节点或报文片段。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param messageId 本次报文或传输消息的业务标识。
     * @param createdAt 报文创建时间。
     * @param quote 报价对象，类型为 `TradeClickQuoteRecord`，作为“clickForward”处理的输入。
     * @param bills 待处理的b集合。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String clickForward(
        String messageId,
        LocalDateTime createdAt,
        TradeClickQuoteRecord quote,
        List<TradeBillRecord> bills
    ) {
        StringBuilder xml = document();
        appendMsg(xml, messageId, createdAt);
        appendClickHeader(xml, quote, true);
        if (!"1".equals(quote.getAnonymousFlag())) {
            xml.append("<SlfInf>")
                .append(element("ReqBranch", quote.getInitiatorBranch()));
            optional(xml, "ProductId", quote.getProductId());
            xml.append(element("ReqUser", quote.getInitiatorUser())).append("</SlfInf>");
        }
        appendClickFacts(xml, quote);
        appendClickBills(xml, bills, true);
        appendEnd(xml, "CdesSgntr");
        return xml.toString();
    }

    /**
     * 按目标 XSD 结构生成点击成交应答节点或报文片段。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param messageId 本次报文或传输消息的业务标识。
     * @param createdAt 报文创建时间。
     * @param quote 报价对象，类型为 `TradeClickQuoteRecord`，作为“clickResponse”处理的输入。
     * @param responderBranch responder分支机构字符串值，具体格式由对应协议字段约束。
     * @param responderUser responderuser字符串值，具体格式由对应协议字段约束。
     * @param responderProductId responderproduct业务标识。
     * @param bills 待处理的b集合。
     * @param sumAmount sum金额，必须保持金融精度。
     * @param payInterest pay利息金额或比例，必须使用金融精度。
     * @param settlementAmount 结算金额，必须保持金融精度。
     * @param tenorAverageDays tenoraveragedays数值，用于方法中的计数、序号或状态判断。
     * @param yieldRate yieldrate金额或比例，必须使用金融精度。
     * @param clearingFailure 是否强制触发清算失败。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String clickResponse(
        String messageId,
        LocalDateTime createdAt,
        TradeClickQuoteRecord quote,
        String responderBranch,
        String responderUser,
        String responderProductId,
        List<TradeBillRecord> bills,
        BigDecimal sumAmount,
        BigDecimal payInterest,
        BigDecimal settlementAmount,
        Integer tenorAverageDays,
        BigDecimal yieldRate,
        boolean clearingFailure
    ) {
        StringBuilder xml = document();
        appendMsg(xml, messageId, createdAt);
        xml.append("<QuoteInf>")
            .append(element("QuoteId", quote.getQuoteId()))
            .append(element("QuoteRelId", quote.getQuoteRelId()))
            .append(element("BusiType", quote.getBusinessType()))
            .append(element("TrdDir", quote.getTradeDirection()))
            .append(element("DrftNm", String.valueOf(bills.size())))
            .append(amount("SumAmt", sumAmount))
            .append(amount("PayInt", payInterest))
            .append(amount("SetAmt", settlementAmount))
            .append(element("TenorAvDays", String.valueOf(tenorAverageDays)))
            .append(element("YieldRate", decimal(yieldRate)))
            .append("</QuoteInf>");
        appendClickBills(xml, bills, false);
        xml.append("<RecInf>")
            .append(element("RecBranch", responderBranch))
            .append(element("RecUser", responderUser));
        optional(xml, "RecProductId", responderProductId);
        xml.append("</RecInf>");
        if (clearingFailure) {
            xml.append("<ExtInfs><ExtInf><Name>SimulatorClearingResult</Name>")
                .append("<Value>FAILED</Value></ExtInf></ExtInfs>");
        }
        appendEnd(xml, "PtcptSgntr");
        return xml.toString();
    }

    /**
     * 按目标 XSD 结构生成点击成交撤销节点或报文片段。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param messageId 本次报文或传输消息的业务标识。
     * @param createdAt 报文创建时间。
     * @param quote 报价对象，类型为 `TradeClickQuoteRecord`，作为“clickCancel”处理的输入。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String clickCancel(
        String messageId,
        LocalDateTime createdAt,
        TradeClickQuoteRecord quote
    ) {
        StringBuilder xml = document();
        appendMsg(xml, messageId, createdAt);
        xml.append("<CxlPropsr>")
            .append(element("QuoteId", quote.getQuoteId()))
            .append(element("QuoteRelId", quote.getQuoteRelId()))
            .append(element("BusiType", quote.getBusinessType()))
            .append(element("ReqBranch", quote.getInitiatorBranch()));
        optional(xml, "ProductId", quote.getProductId());
        xml.append(element("ReqUser", quote.getInitiatorUser()))
            .append("</CxlPropsr>");
        appendEnd(xml, "PtcptSgntr");
        return xml.toString();
    }

    /**
     * 按目标 XSD 结构生成点击成交状态节点或报文片段。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param messageId 本次报文或传输消息的业务标识。
     * @param createdAt 报文创建时间。
     * @param quote 报价对象，类型为 `TradeClickQuoteRecord`，作为“clickStatus”处理的输入。
     * @param quoteStatus 报价状态码。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String clickStatus(
        String messageId,
        LocalDateTime createdAt,
        TradeClickQuoteRecord quote,
        String quoteStatus
    ) {
        StringBuilder xml = document();
        appendMsg(xml, messageId, createdAt);
        xml.append("<QuoteInf>")
            .append(element("QuoteId", quote.getQuoteId()))
            .append(element("QuoteRelId", quote.getQuoteRelId()))
            .append(element("BusiType", quote.getBusinessType()))
            .append(element("TrdType", "TT03"))
            .append(element("QuoteSta", quoteStatus))
            .append("</QuoteInf>");
        appendEnd(xml, "CdesSgntr");
        return xml.toString();
    }

    /**
     * 按目标 XSD 结构生成点击成交成交通知节点或报文片段。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param messageId 本次报文或传输消息的业务标识。
     * @param createdAt 报文创建时间。
     * @param quote 报价对象，类型为 `TradeClickQuoteRecord`，作为“clickDealNotice”处理的输入。
     * @param bills 待处理的b集合。
     * @param dealId 成交业务标识。
     * @param sellerBranch 卖方分支机构字符串值，具体格式由对应协议字段约束。
     * @param sellerUser 卖方user字符串值，具体格式由对应协议字段约束。
     * @param buyerBranch 买方分支机构字符串值，具体格式由对应协议字段约束。
     * @param buyerUser 买方user字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String clickDealNotice(
        String messageId,
        LocalDateTime createdAt,
        TradeClickQuoteRecord quote,
        List<TradeBillRecord> bills,
        String dealId,
        String sellerBranch,
        String sellerUser,
        String buyerBranch,
        String buyerUser
    ) {
        return clickDealNotice(
            messageId,
            createdAt,
            quote,
            bills,
            dealId,
            sellerBranch,
            sellerUser,
            buyerBranch,
            buyerUser,
            quote.getFilledAmount(),
            quote.getPayInterest(),
            quote.getSettlementAmount(),
            quote.getTenorAverageDays(),
            quote.getYieldRate(),
            false
        );
    }

    /**
     * 按目标 XSD 结构生成点击成交成交通知（CES.003.002），支持单次成交金额与买卖双方视角。
     */
    public String clickDealNotice(
        String messageId,
        LocalDateTime createdAt,
        TradeClickQuoteRecord quote,
        List<TradeBillRecord> bills,
        String dealId,
        String sellerBranch,
        String sellerUser,
        String buyerBranch,
        String buyerUser,
        BigDecimal dealAmount,
        BigDecimal payInterest,
        BigDecimal settlementAmount,
        Integer tenorDays,
        BigDecimal yieldRate,
        boolean receiverIsBuyer
    ) {
        StringBuilder xml = document();
        appendMsg(xml, messageId, createdAt);
        xml.append("<DealInf>")
            .append(element("DealId", dealId))
            .append(element("TrdType", "TT03"))
            .append(element("TrdDate", DATE.format(businessDateProvider.currentDate())))
            .append(element("DealTime", DATE_TIME.format(createdAt)))
            .append(element("DealSta", "DS01"))
            .append("</DealInf>");
        String direction = receiverIsBuyer ? "TDD01" : "TDD02";
        xml.append("<QuoteInf>")
            .append(element("QuoteId", quote.getQuoteId()))
            .append(element("BusiType", quote.getBusinessType()))
            .append(element("TrdDir", direction))
            .append("</QuoteInf>");
        xml.append("<SlfInf>")
            .append(element("ReqBranch", receiverIsBuyer ? buyerBranch : sellerBranch))
            .append(element("ReqUser", receiverIsBuyer ? buyerUser : sellerUser))
            .append("</SlfInf>");
        xml.append("<CpInf>")
            .append(element("CpBranch", receiverIsBuyer ? sellerBranch : buyerBranch))
            .append(element("CpUser", receiverIsBuyer ? sellerUser : buyerUser))
            .append("</CpInf>");
        BigDecimal effectiveSum = dealAmount != null ? dealAmount : quote.getFilledAmount();
        BigDecimal effectivePayInt = payInterest != null ? payInterest : BigDecimal.ZERO;
        BigDecimal effectiveSetAmt = settlementAmount != null
            ? settlementAmount
            : (effectiveSum == null ? BigDecimal.ZERO : effectiveSum.subtract(effectivePayInt));
        BigDecimal effectiveYield = yieldRate != null
            ? yieldRate
            : (quote.getYieldRate() != null ? quote.getYieldRate() : quote.getTradeRate());
        xml.append("<QuoteFctInf>")
            .append(element("CdType", quote.getBillType()))
            .append(element("CdMedia", quote.getMediaCode()))
            .append(element("DrftNm", String.valueOf(
                bills.isEmpty()
                    ? (quote.getDraftNumber() == null ? 1 : quote.getDraftNumber())
                    : bills.size()
            )))
            .append(amount("SumAmt", effectiveSum))
            .append(element(
                "TenorDays",
                String.valueOf(tenorDays == null ? 1 : tenorDays)
            ))
            .append(element("SetSpeed", quote.getSettlementSpeed()))
            .append(element("ClrTp", quote.getClearType()))
            .append(element("SetTime", quote.getLatestSettlementTime()))
            .append(element("SetMode", quote.getSettlementMode()))
            .append(amount("SetAmt", effectiveSetAmt))
            .append(element("SetDate", DATE.format(quote.getSettlementDate())))
            .append(element("TrdRate", decimal(quote.getTradeRate())))
            .append(amount("PayInt", effectivePayInt))
            .append(element("YieldRate", decimal(effectiveYield)))
            .append("</QuoteFctInf>");
        appendClickBills(xml, bills, false);
        appendEnd(xml, "CdesSgntr");
        return xml.toString();
    }

    /**
     * 按目标 XSD 结构生成匿名报价节点或报文片段。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param messageId 本次报文或传输消息的业务标识。
     * @param createdAt 报文创建时间。
     * @param quote 报价对象，类型为 `TradeAnonymousQuoteRecord`，作为“anonymousQuote”处理的输入。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String anonymousQuote(
        String messageId,
        LocalDateTime createdAt,
        TradeAnonymousQuoteRecord quote
    ) {
        StringBuilder xml = document();
        appendMsg(xml, messageId, createdAt);
        appendAnonymousHeader(xml, quote);
        xml.append("<SlfInf>")
            .append(element("ReqBranch", quote.getInitiatorBranch()));
        optional(xml, "ProductId", quote.getProductId());
        xml.append(element("ReqUser", quote.getInitiatorUser())).append("</SlfInf>");
        appendAnonymousFacts(xml, quote);
        appendEnd(xml, "PtcptSgntr");
        return xml.toString();
    }

    /**
     * 按目标 XSD 结构生成匿名成交节点或报文片段。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * @param messageId 本次报文或传输消息的业务标识。
     * @param createdAt 报文创建时间。
     * @param quote 报价对象，类型为 `TradeAnonymousQuoteRecord`，作为“anonymousDeal”处理的输入。
     * @param dealId 成交业务标识。
     * @param receiverIsInitiator 是否receiverisinitiator的开关。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String anonymousDeal(
        String messageId,
        LocalDateTime createdAt,
        TradeAnonymousQuoteRecord quote,
        String dealId,
        boolean receiverIsInitiator
    ) {
        StringBuilder xml = document();
        appendMsg(xml, messageId, createdAt);
        xml.append("<DealInf>")
            .append(element("DealId", dealId))
            .append(element("TrdType", "TT02"))
            .append(element("TrdDate", DATE.format(businessDateProvider.currentDate())))
            .append(element("DealTime", DATE_TIME.format(createdAt)))
            .append(element("DealSta", "DS03"))
            .append("</DealInf>");
        String receiverDirection = receiverIsInitiator
            ? quote.getTradeDirection()
            : ("CRD02".equals(quote.getTradeDirection()) ? "CRD01" : "CRD02");
        xml.append("<QuoteInf>")
            .append(element("QuoteId", quote.getQuoteId()))
            .append(element("BusiType", quote.getBusinessType()))
            .append(element("TrdDir", receiverDirection))
            .append("</QuoteInf>");
        String selfBranch = receiverIsInitiator
            ? quote.getInitiatorBranch() : quote.getMatchedBranch();
        String selfUser = receiverIsInitiator
            ? quote.getInitiatorUser() : quote.getMatchedUser();
        String otherBranch = receiverIsInitiator
            ? quote.getMatchedBranch() : quote.getInitiatorBranch();
        String otherUser = receiverIsInitiator
            ? quote.getMatchedUser() : quote.getInitiatorUser();
        xml.append("<SlfInf>")
            .append(element("ReqBranch", selfBranch))
            .append(element("ReqUser", selfUser))
            .append("</SlfInf>");
        xml.append("<CpInf>")
            .append(element("CpBranch", otherBranch))
            .append(element("CpUser", otherUser))
            .append("</CpInf>");
        // 票交所质押式回购公式：PayInt = BuyAmt * TrdRate * TenorDays / 360，
        // 首期结算金额 SetAmt = BuyAmt - PayInt，到期结算金额 SetAmt2 = BuyAmt。
        BigDecimal buyAmount = moneyValue(quote.getBuyAmount());
        int tenorDays = quote.getTenorDays() == null || quote.getTenorDays() <= 0
            ? 1 : quote.getTenorDays();
        BigDecimal interest = buyAmount
            .multiply(quote.getTradeRate())
            .multiply(BigDecimal.valueOf(tenorDays))
            .divide(BigDecimal.valueOf(360), 2, BigDecimal.ROUND_HALF_UP);
        BigDecimal firstSetAmt = buyAmount.subtract(interest);
        BigDecimal secondSetAmt = buyAmount;
        BigDecimal yieldRate = firstSetAmt.signum() > 0
            ? secondSetAmt.divide(firstSetAmt, 12, BigDecimal.ROUND_HALF_UP)
                .subtract(BigDecimal.ONE)
                .multiply(BigDecimal.valueOf(360))
                .divide(BigDecimal.valueOf(tenorDays), 6, BigDecimal.ROUND_HALF_UP)
            : quote.getTradeRate();
        xml.append("<DealDetail>")
            .append(element("CdType", quote.getBillType()))
            .append(element("CdMedia", quote.getMediaCode()))
            .append(amount("BuyAmt", buyAmount))
            .append(element("TenorCode", quote.getTenorCode()))
            .append(element("TenorDays", String.valueOf(tenorDays)))
            .append(element("SetSpeed", quote.getSettlementSpeed()))
            .append(element("ClrTp", quote.getClearType()))
            .append(element("SetTime", "23:59:00"))
            .append(element("SetMode", quote.getSettlementMode()))
            .append(amount("SetAmt", firstSetAmt))
            .append(amount("SetAmt2", secondSetAmt))
            .append(element("SetDate", DATE.format(quote.getFirstSettlementDate())))
            .append(element("SetDate2", DATE.format(quote.getSecondSettlementDate())))
            .append(element("TrdRate", decimal(quote.getTradeRate())))
            .append(amount("PayInt", interest))
            .append(element("YieldRate", decimal(yieldRate)))
            .append(element("CloseTime", quote.getCloseTime() == null ? "23:59:00" : quote.getCloseTime()))
            .append("</DealDetail>");
        appendEnd(xml, "CdesSgntr");
        return xml.toString();
    }

    /**
     * 按目标 XSD 结构生成匿名票据集合节点或报文片段。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * @param messageId 本次报文或传输消息的业务标识。
     * @param createdAt 报文创建时间。
     * @param originalMessageId 需要关联或应答的原报文标识。
     * @param originalCreatedAt originalcreatedat业务时间。
     * @param quote 报价对象，类型为 `TradeAnonymousQuoteRecord`，作为“anonymousBills”处理的输入。
     * @param bills 待处理的b集合。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String anonymousBills(
        String messageId,
        LocalDateTime createdAt,
        String originalMessageId,
        LocalDateTime originalCreatedAt,
        TradeAnonymousQuoteRecord quote,
        List<TradeBillRecord> bills
    ) {
        String sellerBranch = "CRD02".equals(quote.getTradeDirection())
            ? quote.getInitiatorBranch() : quote.getMatchedBranch();
        String sellerUser = "CRD02".equals(quote.getTradeDirection())
            ? quote.getInitiatorUser() : quote.getMatchedUser();
        return anonymousBills(
            messageId,
            createdAt,
            originalMessageId,
            originalCreatedAt,
            quote,
            bills,
            sellerBranch,
            sellerUser
        );
    }

    /**
     * 按目标 XSD 结构生成匿名点击正回购方提票申请（CES.035.002），支持显式指定正回购机构与用户。
     */
    public String anonymousBills(
        String messageId,
        LocalDateTime createdAt,
        String originalMessageId,
        LocalDateTime originalCreatedAt,
        TradeAnonymousQuoteRecord quote,
        List<TradeBillRecord> bills,
        String sellerBranch,
        String sellerUser
    ) {
        StringBuilder xml = document();
        appendMsg(xml, messageId, createdAt);
        appendOriginal(xml, originalMessageId, originalCreatedAt);
        xml.append("<DealInf>")
            .append(element("DealId", quote.getDealId()))
            .append(element("BusiType", quote.getBusinessType()))
            .append(element("TrdDir", "CRD02"))
            .append("</DealInf>");
        xml.append("<SlfInf>")
            .append(element("ReqBranch", sellerBranch));
        optional(xml, "ProductId", quote.getProductId());
        xml.append(element("ReqUser", sellerUser)).append("</SlfInf>");
        BigDecimal sum = sumBills(bills);
        xml.append("<BillInf>")
            .append(element("CdType", quote.getBillType()))
            .append(element("CdMedia", quote.getMediaCode()))
            .append(element("AcceptType", creditType(quote.getAcceptType())))
            .append(element("AcptbhType", creditType(quote.getAcceptingBranchType())))
            .append(amount("SumAmt", sum))
            .append(element("DrftNm", String.valueOf(bills.size())))
            .append("</BillInf>");
        appendAnonymousSubmittedBills(xml, bills, quote);
        appendEnd(xml, "PtcptSgntr");
        return xml.toString();
    }

    /**
     * 按目标 XSD 结构生成匿名撤销节点或报文片段。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param messageId 本次报文或传输消息的业务标识。
     * @param createdAt 报文创建时间。
     * @param quote 报价对象，类型为 `TradeAnonymousQuoteRecord`，作为“anonymousCancel”处理的输入。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String anonymousCancel(
        String messageId,
        LocalDateTime createdAt,
        TradeAnonymousQuoteRecord quote
    ) {
        StringBuilder xml = document();
        appendMsg(xml, messageId, createdAt);
        xml.append("<CxlPropsr>")
            .append(element("ReqId", quote.getQuoteId()))
            .append(element("BusiType", quote.getBusinessType()))
            .append(element("TrdDir", quote.getTradeDirection()))
            .append(element("CdType", quote.getBillType()))
            .append(element("CdMedia", quote.getMediaCode()))
            .append(element("TenorCode", quote.getTenorCode()))
            .append(element("ReqBranch", quote.getInitiatorBranch()));
        optional(xml, "ProductId", quote.getProductId());
        xml.append(element("UserId", quote.getInitiatorUser()))
            .append("</CxlPropsr>");
        appendEnd(xml, "PtcptSgntr");
        return xml.toString();
    }

    /**
     * 按目标 XSD 结构生成匿名状态节点或报文片段。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param messageId 本次报文或传输消息的业务标识。
     * @param createdAt 报文创建时间。
     * @param quote 报价对象，类型为 `TradeAnonymousQuoteRecord`，作为“anonymousStatus”处理的输入。
     * @param quoteStatus 报价状态码。
     * @param dealStatus 成交状态码。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String anonymousStatus(
        String messageId,
        LocalDateTime createdAt,
        TradeAnonymousQuoteRecord quote,
        String quoteStatus,
        String dealStatus
    ) {
        StringBuilder xml = document();
        appendMsg(xml, messageId, createdAt);
        String busiId = ("DS05".equals(dealStatus) && quote.getDealId() != null && !quote.getDealId().isEmpty())
            ? quote.getDealId()
            : quote.getQuoteId();
        xml.append("<BusiInf>")
            .append(element("QuoteId", busiId))
            .append(element("BusiType", quote.getBusinessType()))
            .append(element("TrdType", "TT02"));
        optional(xml, "QuoteSta", quoteStatus);
        optional(xml, "DealSta", dealStatus);
        xml.append("</BusiInf>");
        appendEnd(xml, "CdesSgntr");
        return xml.toString();
    }

    /**
     * 按目标 XSD 结构生成`InquiryHeader`节点或报文片段。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param xml xml对象，类型为 `StringBuilder`，作为“appendInquiryHeader”处理的输入。
     * @param inquiry 询价对象，类型为 `TradeInquiryRecord`，作为“appendInquiryHeader”处理的输入。
     */
    private void appendInquiryHeader(
        StringBuilder xml,
        TradeInquiryRecord inquiry,
        boolean suppressSendList
    ) {
        xml.append("<IoiReqInf>");
        optional(xml, "ReqId", inquiry.getReqId());
        xml.append(element("ReqTime", DATE.format(inquiry.getReqTime())))
            .append(element("QuoteOp", inquiry.getQuoteOperation()));
        if (inquiry.getModificationCount() != null
            && inquiry.getModificationCount() > 0) {
            xml.append(element("ModTimes", String.valueOf(inquiry.getModificationCount())));
        }
        xml.append(element("BusiType", inquiry.getBusinessType()))
            .append(element("TrdDir", inquiry.getTradeDirection()))
            .append(element("SendRange", inquiry.getSendRange()));
        if (!suppressSendList
            && inquiry.getSendUsers() != null
            && !inquiry.getSendUsers().isEmpty()) {
            xml.append("<SndList>");
            for (String user : inquiry.getSendUsers().split(",")) {
                if (!user.trim().isEmpty()) {
                    xml.append(element("UserId", user.trim()));
                }
            }
            xml.append("</SndList>");
        }
        xml.append("</IoiReqInf>");
    }

    /**
     * 按目标 XSD 结构生成询价票据集合节点或报文片段。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * @param xml xml对象，类型为 `StringBuilder`，作为“appendInquiryBills”处理的输入。
     * @param container container字符串值，具体格式由对应协议字段约束。
     * @param bills 待处理的b集合。
     * @param deleteOnly 是否deleteonly的开关。
     */
    private void appendInquiryBills(
        StringBuilder xml,
        String container,
        List<TradeBillRecord> bills,
        boolean deleteOnly
    ) {
        if (bills == null || bills.isEmpty()) {
            return;
        }
        xml.append("<").append(container).append(">");
        for (TradeBillRecord bill : bills) {
            xml.append("<Bill>")
                .append(element("CdNo", bill.getPackageNo()));
            optional(xml, "CdRange", bill.getSubrange());
            if (!deleteOnly) {
                xml.append(amount("CdAmt", bill.getFaceAmount()));
                if (bill.getStandardAmount() != null) {
                    xml.append(amount("StdAmt", bill.getStandardAmount()));
                }
                xml.append(element("DueDt", DATE.format(bill.getDueDate())))
                    .append(element(
                        "MatDt",
                        DATE.format(bill.getMaturityDate() == null
                            ? bill.getDueDate() : bill.getMaturityDate())
                    ))
                    .append(element(
                        "DsctDt",
                        DATE.format(bill.getDiscountDate() == null
                            ? bill.getDueDate().minusMonths(6) : bill.getDiscountDate())
                    ))
                    .append(element(
                        "IssDt",
                        DATE.format(bill.getIssueDate() == null
                            ? bill.getDueDate().minusMonths(12) : bill.getIssueDate())
                    ))
                    .append(element("DwrName", "出票人"))
                    .append(element("PayName", "承兑人"))
                    .append(element("AcptSvcrBrId", "100000001"))
                    .append(element("DsctBrId", "100000001"))
                    .append(element("AcceptType", "201"))
                    .append(element("AcptbhType", "201"));
            }
            xml.append("</Bill>");
        }
        xml.append("</").append(container).append(">");
    }

    /**
     * 按目标 XSD 结构生成`ClickHeader`节点或报文片段。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param xml xml对象，类型为 `StringBuilder`，作为“appendClickHeader”处理的输入。
     * @param quote 报价对象，类型为 `TradeClickQuoteRecord`，作为“appendClickHeader”处理的输入。
     * @param forwarding 是否forwarding的开关。
     */
    private void appendClickHeader(
        StringBuilder xml,
        TradeClickQuoteRecord quote,
        boolean forwarding
    ) {
        xml.append("<QuoteInf>");
        if (forwarding) {
            xml.append(element("QuoteId", quote.getQuoteId()))
                .append(element("QuoteRelId", quote.getQuoteRelId()))
                .append(element("ForwardNum", String.valueOf(quote.getForwardNumber())));
        }
        xml.append(element("BusiType", quote.getBusinessType()))
            .append(element("TrdDir", quote.getTradeDirection()))
            .append(element("IsAno", quote.getAnonymousFlag()))
            .append(element("TrdScope", quote.getTradeScope()))
            .append("</QuoteInf>");
    }

    /**
     * 按目标 XSD 结构生成`ClickFacts`节点或报文片段。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param xml xml对象，类型为 `StringBuilder`，作为“appendClickFacts”处理的输入。
     * @param quote 报价对象，类型为 `TradeClickQuoteRecord`，作为“appendClickFacts”处理的输入。
     */
    private void appendClickFacts(StringBuilder xml, TradeClickQuoteRecord quote) {
        xml.append("<QuoteFctInf>")
            .append(element("CdType", quote.getBillType()))
            .append(element("CdMedia", quote.getMediaCode()))
            .append(element("TrdRate", decimal(quote.getTradeRate())))
            .append(element("SubDeal", quote.getPartialDeal()))
            .append(element("QuoteTime", quote.getQuoteTime()))
            .append(element("SetTime", quote.getLatestSettlementTime()))
            .append(element("SetSpeed", quote.getSettlementSpeed()))
            .append(element("SetDate", DATE.format(quote.getSettlementDate())))
            .append(element("SetMode", quote.getSettlementMode()))
            .append(element("ClrTp", quote.getClearType()));
        optional(xml, "Paycfm", quote.getPaymentConfirmation());
        if (quote.getTenorDaysBegin() != null) {
            xml.append(element("TenorDaysB", String.valueOf(quote.getTenorDaysBegin())));
        }
        if (quote.getTenorDaysEnd() != null) {
            xml.append(element("TenorDaysE", String.valueOf(quote.getTenorDaysEnd())));
        }
        if (quote.getDueDateBegin() != null) {
            xml.append(element("DueDtB", DATE.format(quote.getDueDateBegin())));
        }
        if (quote.getDueDateEnd() != null) {
            xml.append(element("DueDtE", DATE.format(quote.getDueDateEnd())));
        }
        BigDecimal effectiveSum = quote.getRemainingAmount() != null
            && quote.getFilledAmount() != null
            && quote.getFilledAmount().signum() > 0
            ? quote.getRemainingAmount()
            : quote.getSumAmount();
        xml.append(amount("SumAmt", effectiveSum));
        if (quote.getMinimumBillAmount() != null) {
            xml.append(amount("MinCdAmt", quote.getMinimumBillAmount()));
        }
        if (quote.getDraftNumber() != null) {
            xml.append(element("DrftNm", String.valueOf(quote.getDraftNumber())));
        }
        if (quote.getPayInterest() != null) {
            xml.append(amount("PayInt", quote.getPayInterest()));
        }
        if (quote.getSettlementAmount() != null) {
            xml.append(amount("SetAmt", quote.getSettlementAmount()));
        }
        if (quote.getTenorAverageDays() != null) {
            xml.append(element("TenorAvDays", String.valueOf(quote.getTenorAverageDays())));
        }
        if (quote.getYieldRate() != null) {
            xml.append(element("YieldRate", decimal(quote.getYieldRate())));
        }
        optional(xml, "TradeCpType", quote.getTradeCounterpartyType());
        optional(xml, "ClearMode", quote.getClearMode());
        optional(xml, "AcceptType", quote.getAcceptType());
        optional(xml, "AcceptCode", quote.getAcceptCode());
        optional(xml, "AcptbhType", quote.getAcceptingBranchType());
        optional(xml, "AcptbhCode", quote.getAcceptingBranchCode());
        optional(xml, "AddcrtType", quote.getCreditEnhancerType());
        optional(xml, "AddcrtCode", quote.getCreditEnhancerCode());
        xml.append("</QuoteFctInf>");
    }

    /**
     * 按目标 XSD 结构生成点击成交票据集合节点或报文片段。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * @param xml xml对象，类型为 `StringBuilder`，作为“appendClickBills”处理的输入。
     * @param bills 待处理的b集合。
     * @param includeTransferDetails 是否nclude转让details的开关。
     */
    private void appendClickBills(
        StringBuilder xml,
        List<TradeBillRecord> bills,
        boolean includeTransferDetails
    ) {
        if (bills == null || bills.isEmpty()) {
            return;
        }
        xml.append("<Blist>");
        for (TradeBillRecord bill : bills) {
            xml.append("<Bill>")
                .append(element("CdNo", bill.getPackageNo()));
            optional(xml, "CdRange", bill.getSubrange());
            xml.append(amount("CdAmt", bill.getFaceAmount()));
            if (bill.getStandardAmount() != null) {
                xml.append(amount("StdAmt", bill.getStandardAmount()));
            }
            xml.append(element("DueDt", DATE.format(bill.getDueDate())))
                .append(element(
                    "MatDt",
                    DATE.format(bill.getMaturityDate() == null
                        ? bill.getDueDate() : bill.getMaturityDate())
                ));
            if (includeTransferDetails) {
                xml.append(element(
                    "DsctDt",
                    DATE.format(bill.getDiscountDate() == null
                        ? bill.getDueDate().minusMonths(6) : bill.getDiscountDate())
                )).append(element(
                    "IssDt",
                    DATE.format(bill.getIssueDate() == null
                        ? bill.getDueDate().minusMonths(12) : bill.getIssueDate())
                )).append(element("DwrName", "出票人"))
                    .append(element("PayName", "承兑人"))
                    .append(element("AcptSvcrBrId", "100000001"))
                    .append(element("DsctBrId", "100000001"))
                    .append(element("AcceptType", "201"))
                    .append(element("AcptbhType", "201"));
            }
            xml.append(element("TenorDays", String.valueOf(
                bill.getTenorDays() == null ? 100 : bill.getTenorDays()
            )));
            xml.append(amount("PayInt", bill.getPayInterest()));
            xml.append(amount("SetAmt", bill.getSettlementAmount()));
            xml.append("</Bill>");
        }
        xml.append("</Blist>");
    }

    /**
     * 按目标 XSD 结构生成`AnonymousHeader`节点或报文片段。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param xml xml对象，类型为 `StringBuilder`，作为“appendAnonymousHeader”处理的输入。
     * @param quote 报价对象，类型为 `TradeAnonymousQuoteRecord`，作为“appendAnonymousHeader”处理的输入。
     */
    private void appendAnonymousHeader(
        StringBuilder xml,
        TradeAnonymousQuoteRecord quote
    ) {
        xml.append("<QuoteInf>")
            .append(element("BusiType", quote.getBusinessType()))
            .append(element("TrdDir", quote.getTradeDirection()))
            .append("</QuoteInf>");
    }

    /**
     * 按目标 XSD 结构生成`AnonymousFacts`节点或报文片段。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param xml xml对象，类型为 `StringBuilder`，作为“appendAnonymousFacts”处理的输入。
     * @param quote 报价对象，类型为 `TradeAnonymousQuoteRecord`，作为“appendAnonymousFacts”处理的输入。
     */
    private void appendAnonymousFacts(
        StringBuilder xml,
        TradeAnonymousQuoteRecord quote
    ) {
        xml.append("<QuoteFctInf>")
            .append(element("CdType", quote.getBillType()))
            .append(element("CdMedia", quote.getMediaCode()))
            .append(element("TrdRate", decimal(quote.getTradeRate())))
            .append(amount("BuyAmt", quote.getBuyAmount()))
            .append(element("TenorDays", String.valueOf(quote.getTenorDays())))
            .append(element("TenorCode", quote.getTenorCode()))
            .append(element("SetDate", DATE.format(quote.getFirstSettlementDate())))
            .append(element("SetDate2", DATE.format(quote.getSecondSettlementDate())))
            .append(element("SetSpeed", quote.getSettlementSpeed()))
            .append(element("SetMode", quote.getSettlementMode()))
            .append(element("ClrTp", quote.getClearType()));
        optional(xml, "AcceptType", creditType(quote.getAcceptType()));
        optional(xml, "AcptbhType", creditType(quote.getAcceptingBranchType()));
        xml.append("</QuoteFctInf>");
    }

    /**
     * 按目标 XSD 结构生成`AnonymousSubmittedBills`节点或报文片段。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * @param xml xml对象，类型为 `StringBuilder`，作为“appendAnonymousSubmittedBills”处理的输入。
     * @param bills 待处理的b集合。
     * @param quote 报价对象，类型为 `TradeAnonymousQuoteRecord`，作为“appendAnonymousSubmittedBills”处理的输入。
     */
    private void appendAnonymousSubmittedBills(
        StringBuilder xml,
        List<TradeBillRecord> bills,
        TradeAnonymousQuoteRecord quote
    ) {
        sqlBillListStart(xml);
        BigDecimal totalFace = sumBills(bills);
        BigDecimal buyAmount = moneyValue(quote.getBuyAmount());
        int tenorDays = quote.getTenorDays() == null || quote.getTenorDays() <= 0
            ? 1 : quote.getTenorDays();
        BigDecimal totalPayInt = buyAmount.multiply(quote.getTradeRate())
            .multiply(BigDecimal.valueOf(tenorDays))
            .divide(BigDecimal.valueOf(360), 2, BigDecimal.ROUND_HALF_UP);
        // 尾差调整落在 (CdNo, CdRange) 字典序最大的票据上，确保单张合计严格等于总金额/总利息。
        int tailIndex = 0;
        String maxKey = "";
        for (int index = 0; index < bills.size(); index++) {
            TradeBillRecord bill = bills.get(index);
            String key = (bill.getPackageNo() == null ? "" : bill.getPackageNo())
                + "|" + (bill.getSubrange() == null ? "" : bill.getSubrange());
            if (index == 0 || key.compareTo(maxKey) > 0) {
                maxKey = key;
                tailIndex = index;
            }
        }
        BigDecimal[] setAmt2s = new BigDecimal[bills.size()];
        BigDecimal[] payInts = new BigDecimal[bills.size()];
        BigDecimal[] setAmts = new BigDecimal[bills.size()];
        BigDecimal allocatedSecond = BigDecimal.ZERO;
        BigDecimal allocatedInterest = BigDecimal.ZERO;
        boolean allPrepopulated = true;
        for (int index = 0; index < bills.size(); index++) {
            TradeBillRecord bill = bills.get(index);
            if (bill.getSecondSettlementAmount() == null
                || bill.getPayInterest() == null
                || bill.getSettlementAmount() == null) {
                allPrepopulated = false;
                break;
            }
        }
        for (int index = 0; index < bills.size(); index++) {
            TradeBillRecord bill = bills.get(index);
            if (allPrepopulated) {
                setAmt2s[index] = moneyValue(bill.getSecondSettlementAmount());
                payInts[index] = moneyValue(bill.getPayInterest());
                setAmts[index] = moneyValue(bill.getSettlementAmount());
            } else if (index != tailIndex) {
                BigDecimal setAmt2 = totalFace.signum() > 0
                    ? buyAmount.multiply(bill.getFaceAmount())
                        .divide(totalFace, 2, BigDecimal.ROUND_HALF_UP)
                    : BigDecimal.ZERO;
                BigDecimal payInt = setAmt2.multiply(quote.getTradeRate())
                    .multiply(BigDecimal.valueOf(tenorDays))
                    .divide(BigDecimal.valueOf(360), 2, BigDecimal.ROUND_HALF_UP);
                setAmt2s[index] = setAmt2;
                payInts[index] = payInt;
                setAmts[index] = setAmt2.subtract(payInt);
                allocatedSecond = allocatedSecond.add(setAmt2);
                allocatedInterest = allocatedInterest.add(payInt);
            }
        }
        if (!allPrepopulated && !bills.isEmpty()) {
            BigDecimal tailSecond = buyAmount.subtract(allocatedSecond);
            BigDecimal tailInterest = totalPayInt.subtract(allocatedInterest);
            setAmt2s[tailIndex] = tailSecond;
            payInts[tailIndex] = tailInterest;
            setAmts[tailIndex] = tailSecond.subtract(tailInterest);
        }
        for (int index = 0; index < bills.size(); index++) {
            TradeBillRecord bill = bills.get(index);
            xml.append("<Bill>")
                .append(element("CdNo", bill.getPackageNo()));
            optional(xml, "CdRange", bill.getSubrange());
            xml.append(amount("CdAmt", bill.getFaceAmount()));
            if (bill.getStandardAmount() != null) {
                xml.append(amount("StdAmt", bill.getStandardAmount()));
            }
            xml.append(element("DueDt", DATE.format(bill.getDueDate())))
                .append(element(
                    "MatDt",
                    DATE.format(bill.getMaturityDate() == null
                        ? bill.getDueDate() : bill.getMaturityDate())
                ))
                .append(amount("PayInt", payInts[index]))
                .append(amount("SetAmt", setAmts[index]))
                .append(amount("SetAmt2", setAmt2s[index]))
                .append("</Bill>");
        }
        xml.append("</Blist>");
    }

    /**
     * 按目标 XSD 结构生成`sqlBillListStart`节点或报文片段。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param xml xml对象，类型为 `StringBuilder`，作为“sqlBillListStart”处理的输入。
     */
    private void sqlBillListStart(StringBuilder xml) {
        xml.append("<Blist>");
    }

    /**
     * 按目标 XSD 结构生成`Msg`节点或报文片段。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param xml xml对象，类型为 `StringBuilder`，作为“appendMsg”处理的输入。
     * @param messageId 本次报文或传输消息的业务标识。
     * @param createdAt 报文创建时间。
     */
    private void appendMsg(
        StringBuilder xml,
        String messageId,
        LocalDateTime createdAt
    ) {
        xml.append("<MsgId>")
            .append(element("Id", messageId))
            .append(element("CreDtTm", DATE_TIME.format(createdAt)))
            .append("</MsgId>");
    }

    /**
     * 按目标 XSD 结构生成`Original`节点或报文片段。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param xml xml对象，类型为 `StringBuilder`，作为“appendOriginal”处理的输入。
     * @param messageId 本次报文或传输消息的业务标识。
     * @param createdAt 报文创建时间。
     */
    private void appendOriginal(
        StringBuilder xml,
        String messageId,
        LocalDateTime createdAt
    ) {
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
     * 按目标 XSD 结构生成`document`节点或报文片段。
     *
     * <p>实现要点：按目标 XSD 的节点顺序拼接业务主体、参与者、票据和签名占位字段。
     *
     * @return 返回 `StringBuilder` 类型的处理结果。
     */
    private StringBuilder document() {
        return new StringBuilder(XmlDeclarations.UTF8_XML_DECLARATION)
            .append("<Document><MainBody>");
    }

    /**
     * 按目标 XSD 结构生成`End`节点或报文片段。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param xml xml对象，类型为 `StringBuilder`，作为“appendEnd”处理的输入。
     * @param signatureName signature名称字符串值，具体格式由对应协议字段约束。
     */
    private void appendEnd(StringBuilder xml, String signatureName) {
        xml.append("</MainBody><")
            .append(signatureName)
            .append(">SIMULATED</")
            .append(signatureName)
            .append("></Document>");
    }

    /**
     * 生成 `amount` 金额节点或字段，固定使用两位小数并满足 XSD 数字格式。
     *
     * <p>实现要点：直接执行精确计算并返回结果，不产生持久化副作用。
     *
     * @param name 名称字符串值，具体格式由对应协议字段约束。
     * @param value 待规范化、拼接或编码的输入值。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String amount(String name, BigDecimal value) {
        if (value == null) {
            return "";
        }
        return "<" + name + " Ccy=\"CNY\">" + moneyValue(value).toPlainString()
            + "</" + name + ">";
    }

    /**
     * 按目标 XSD 结构生成金额节点或报文片段。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param xml xml对象，类型为 `StringBuilder`，作为“money”处理的输入。
     * @param name 名称字符串值，具体格式由对应协议字段约束。
     * @param value 待规范化、拼接或编码的输入值。
     */
    private void money(StringBuilder xml, String name, BigDecimal value) {
        if (value != null) {
            xml.append(amount(name, value));
        }
    }

    /**
     * 按目标 XSD 结构生成值节点或报文片段。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * @param value 待规范化、拼接或编码的输入值。
     *
     * @return 返回按金融精度计算的金额。
     */
    private BigDecimal moneyValue(BigDecimal value) {
        return value.setScale(2, BigDecimal.ROUND_HALF_UP);
    }

    /**
     * 按目标 XSD 结构生成票据集合节点或报文片段。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * @param bills 待处理的b集合。
     *
     * @return 返回按金融精度计算的金额。
     */
    private BigDecimal sumBills(List<TradeBillRecord> bills) {
        BigDecimal sum = BigDecimal.ZERO;
        for (TradeBillRecord bill : bills) {
            sum = sum.add(bill.getFaceAmount());
        }
        return sum;
    }

    /**
     * 按目标 XSD 结构生成授信类型节点或报文片段。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param value 待规范化、拼接或编码的输入值。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String creditType(String value) {
        if (value == null || value.trim().isEmpty()) {
            return "201";
        }
        return value.split(",")[0].trim();
    }

    /**
     * 按目标 XSD 结构生成代码节点或报文片段。
     *
     * <p>实现要点：对输入做纯转换、比较或空值保护，不访问数据库，也不改变业务状态。
     *
     * @param ignored ignored字符串值，具体格式由对应协议字段约束。
     * @param fallback 输入为空时使用的协议缺省值。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String defaultCode(String ignored, String fallback) {
        return fallback;
    }

    /**
     * 按目标 XSD 结构生成小数节点或报文片段。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param value 待规范化、拼接或编码的输入值。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String decimal(BigDecimal value) {
        if (value == null) {
            return null;
        }
        BigDecimal scaled = value.setScale(6, BigDecimal.ROUND_HALF_UP).stripTrailingZeros();
        if (scaled.scale() < 2) {
            scaled = scaled.setScale(2, BigDecimal.ROUND_HALF_UP);
        }
        return scaled.toPlainString();
    }

    /**
     * 按目标 XSD 结构生成可选节点或报文片段。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param xml xml对象，类型为 `StringBuilder`，作为“optional”处理的输入。
     * @param name 名称字符串值，具体格式由对应协议字段约束。
     * @param value 待规范化、拼接或编码的输入值。
     */
    private void optional(StringBuilder xml, String name, String value) {
        if (value != null && !value.isEmpty()) {
            xml.append(element(name, value));
        }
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
