package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.TradeAnonymousQuoteRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.TradeFamilyMapper;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.protocol.TransportHeaderCodec;
import com.finance.billsim.protocol.XmlDeclarations;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * 转贴现报价、询价、点击成交和匿名回购样例。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `DATE`、`DATE_TIME`、`businessMapper`、`messageIdService`、`headerFactory`、`headerCodec`、`inboundMessageService`、`tradeFamilyMapper`；主要入口包括 `SampleTradeService`、`transferDiscountQuote`、`transferDiscountQuoteModification`、`transferDiscountQuoteModification`、`transferDiscountInquiry`、`transferDiscountInquiryModification`、`transferDiscountInquiryCancel`、`clickQuote`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class SampleTradeService {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter DATE_TIME =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS");

    private final BusinessMapper businessMapper;
    private final MessageIdService messageIdService;
    private final TransportHeaderFactory headerFactory;
    private final TransportHeaderCodec headerCodec;
    private final InboundMessageService inboundMessageService;
    private final TradeFamilyMapper tradeFamilyMapper;
    private final SimulatorProperties properties;
    private final BusinessDateProvider businessDateProvider;
    private final Clock clock;

    /**
     * 构造 `SampleTradeService` 并保存运行期协作者。注入内容包括：业务持久化接口，用于读取或写入相关表、报文id业务组件，用于完成对应的校验、编排或持久化、传输报文头工厂，用于生成方向、参与机构和关联报文信息、报文传输格式编解码器，负责定长协议与摘要边界、inbound报文业务组件，用于完成对应的校验、编排或持久化、交易family持久化接口，用于读取或写入相关表、properties对象，类型为 `SimulatorProperties`，作为“SampleTradeService”处理的输入、统一业务时钟，测试可注入固定时间
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param businessMapper 业务持久化接口，用于读取或写入相关表。
     * @param messageIdService 报文id业务组件，用于完成对应的校验、编排或持久化。
     * @param headerFactory 传输报文头工厂，用于生成方向、参与机构和关联报文信息。
     * @param headerCodec 报文传输格式编解码器，负责定长协议与摘要边界。
     * @param inboundMessageService inbound报文业务组件，用于完成对应的校验、编排或持久化。
     * @param tradeFamilyMapper 交易family持久化接口，用于读取或写入相关表。
     * @param properties properties对象，类型为 `SimulatorProperties`，作为“SampleTradeService”处理的输入。
     * @param businessDateProvider 票交所业务日期提供者。
     * @param clock 统一业务时钟，测试可注入固定时间。
     */
    public SampleTradeService(
        BusinessMapper businessMapper,
        MessageIdService messageIdService,
        TransportHeaderFactory headerFactory,
        TransportHeaderCodec headerCodec,
        InboundMessageService inboundMessageService,
        TradeFamilyMapper tradeFamilyMapper,
        SimulatorProperties properties,
        BusinessDateProvider businessDateProvider,
        Clock clock
    ) {
        this.businessMapper = businessMapper;
        this.messageIdService = messageIdService;
        this.headerFactory = headerFactory;
        this.headerCodec = headerCodec;
        this.inboundMessageService = inboundMessageService;
        this.tradeFamilyMapper = tradeFamilyMapper;
        this.properties = properties;
        this.businessDateProvider = businessDateProvider;
        this.clock = clock;
    }

    /**
     * 构造转让贴现报价样例报文并提交到统一入站入口，返回受理状态、消息实例和业务错误说明。
     *
     * <p>实现要点：返回前先生成符合样例业务场景的报文，再把原始字节交给统一入站流程完成协议和业务处理。
     *
     * @param packageNo 30 位 CPES 票据包号。
     * @param sameParticipant 交易双方是否映射为同一参与机构。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    public InboundResult transferDiscountQuote(String packageNo, boolean sameParticipant) {
        BillRecord bill = requireBill(packageNo);
        String messageId = messageIdService.nextParticipantAMessageId();
        LocalDateTime now = LocalDateTime.now(clock);
        String buyerBranch = sameParticipant
            ? properties.getParticipantA().getParticipantCode()
            : properties.getParticipantB().getParticipantCode();
        String range = range(bill);
        BigDecimal amount = bill.getFaceAmount();
        BigDecimal payInterest = amount.multiply(new BigDecimal("0.02"))
            .multiply(new BigDecimal("100"))
            .divide(new BigDecimal("360"), 2, BigDecimal.ROUND_HALF_UP);
        if (payInterest.compareTo(amount) >= 0) {
            payInterest = new BigDecimal("0.01");
        }
        BigDecimal setAmount = amount.subtract(payInterest);
        String body = XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + "<MsgId><Id>" + messageId + "</Id><CreDtTm>"
            + DATE_TIME.format(now) + "</CreDtTm></MsgId>"
            + "<QuoteInf><QuoteOp>0</QuoteOp><BusiType>BT01</BusiType>"
            + "<TrdDir>TDD02</TrdDir></QuoteInf>"
            + "<SlfInf><ReqBranch>" + properties.getParticipantA().getParticipantCode()
            + "</ReqBranch><ReqUser>TRADER1</ReqUser></SlfInf>"
            + "<CpInf><CpBranch>" + buyerBranch
            + "</CpBranch><CpUser>TRADER2</CpUser></CpInf>"
            + "<QuoteFctInf><CdType>" + bill.getBillType() + "</CdType>"
            + "<CdMedia>ME02</CdMedia><DrftNm>1</DrftNm>"
            + "<SumAmt Ccy=\"CNY\">" + money(amount) + "</SumAmt>"
            + "<TenorDays>100</TenorDays><SubDeal>0</SubDeal>"
            + "<QuoteTime>23:00:00</QuoteTime><SetSpeed>CS00</SetSpeed>"
            + "<ClrTp>CT01</ClrTp><SetTime>23:59:00</SetTime>"
            + "<SetMode>ST02</SetMode>"
            + "<SetAmt Ccy=\"CNY\">" + money(setAmount) + "</SetAmt>"
            + "<SetDate>" + DATE.format(businessDateProvider.currentDate()) + "</SetDate>"
            + "<TrdRate>0.02</TrdRate>"
            + "<PayInt Ccy=\"CNY\">" + money(payInterest) + "</PayInt>"
            + "<YieldRate>0.020112</YieldRate></QuoteFctInf>"
            + "<Blist><Bill><CdNo>" + bill.getPackageNo() + "</CdNo>"
            + "<CdRange>" + range + "</CdRange>"
            + "<CdAmt Ccy=\"CNY\">" + money(amount) + "</CdAmt>";
        if (bill.getStandardAmount() != null) {
            body += "<StdAmt Ccy=\"CNY\">" + money(bill.getStandardAmount()) + "</StdAmt>";
        }
        body += "<DueDt>" + DATE.format(bill.getDueDate()) + "</DueDt>"
            + "<MatDt>" + DATE.format(bill.getDueDate()) + "</MatDt>"
            + "<TenorDays>100</TenorDays>"
            + "<PayInt Ccy=\"CNY\">" + money(payInterest) + "</PayInt>"
            + "<SetAmt Ccy=\"CNY\">" + money(setAmount) + "</SetAmt>"
            + "</Bill></Blist></MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        TransportHeader header = headerFactory.outgoing(
            "CES.001.002",
            messageId,
            properties.getParticipantA().getChannelCode(),
            properties.getExchangeChannelCode(),
            properties.getParticipantA().getChannelCode(),
            sameParticipant
                ? properties.getParticipantA().getChannelCode()
                : properties.getParticipantB().getChannelCode(),
            "U"
        );
        return inboundMessageService.handle(
            headerCodec.assemble(header, body.getBytes(StandardCharsets.UTF_8))
        );
    }

    /**
     * 构造`transferDiscountQuoteModification`样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param packageNo 30 位 CPES 票据包号。
     * @param quoteId 交易报价业务标识。
     * @param originalMessageId 需要关联或应答的原报文标识。
     * @param sameParticipant 交易双方是否映射为同一参与机构。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    public InboundResult transferDiscountQuoteModification(
        String packageNo,
        String quoteId,
        String originalMessageId,
        boolean sameParticipant
    ) {
        return transferDiscountQuoteModification(
            packageNo,
            quoteId,
            originalMessageId,
            sameParticipant,
            null,
            null,
            null
        );
    }

    /**
     * 构造`transferDiscountQuoteModification`样例报文并提交到统一入站入口，返回受理状态、消息实例和业务错误说明。
     *
     * <p>实现要点：返回前先生成符合样例业务场景的报文，再把原始字节交给统一入站流程完成协议和业务处理。
     *
     * @param packageNo 30 位 CPES 票据包号。
     * @param quoteId 交易报价业务标识。
     * @param originalMessageId 需要关联或应答的原报文标识。
     * @param sameParticipant 交易双方是否映射为同一参与机构。
     * @param requestedRange requestedrange字符串值，具体格式由对应协议字段约束。
     * @param requestedAmount requested金额，必须保持金融精度。
     * @param requestedRate requestedrate金额或比例，必须使用金融精度。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    public InboundResult transferDiscountQuoteModification(
        String packageNo,
        String quoteId,
        String originalMessageId,
        boolean sameParticipant,
        String requestedRange,
        BigDecimal requestedAmount,
        BigDecimal requestedRate
    ) {
        BillRecord bill = requireBill(packageNo);
        String messageId = messageIdService.nextParticipantAMessageId();
        LocalDateTime now = LocalDateTime.now(clock);
        String buyerBranch = sameParticipant
            ? properties.getParticipantA().getParticipantCode()
            : properties.getParticipantB().getParticipantCode();
        String range = requestedRange != null ? requestedRange : range(bill);
        BigDecimal amount = requestedAmount != null ? requestedAmount : bill.getFaceAmount();
        BigDecimal tradeRate = requestedRate == null
            ? new BigDecimal("0.01") : requestedRate;
        BigDecimal payInterest = amount.multiply(tradeRate)
            .multiply(new BigDecimal("100"))
            .divide(new BigDecimal("360"), 2, BigDecimal.ROUND_HALF_UP);
        if (payInterest.compareTo(amount) >= 0) {
            payInterest = new BigDecimal("0.01");
        }
        BigDecimal setAmount = amount.subtract(payInterest);
        String body = XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + "<MsgId><Id>" + messageId + "</Id><CreDtTm>"
            + DATE_TIME.format(now) + "</CreDtTm></MsgId>"
            + "<OrgnlMsgId><Id>" + originalMessageId + "</Id><CreDtTm>"
            + DATE_TIME.format(now.minusMinutes(1)) + "</CreDtTm></OrgnlMsgId>"
            + "<QuoteInf><QuoteId>" + quoteId + "</QuoteId><QuoteOp>1</QuoteOp>"
            + "<BusiType>BT01</BusiType><TrdDir>TDD02</TrdDir></QuoteInf>"
            + "<SlfInf><ReqBranch>" + properties.getParticipantA().getParticipantCode()
            + "</ReqBranch><ReqUser>TRADER1</ReqUser></SlfInf>"
            + "<CpInf><CpBranch>" + buyerBranch
            + "</CpBranch><CpUser>TRADER2</CpUser></CpInf>"
            + "<QuoteFctInf><CdType>" + bill.getBillType() + "</CdType>"
            + "<CdMedia>ME02</CdMedia><DrftNm>1</DrftNm>"
            + "<SumAmt Ccy=\"CNY\">" + money(amount) + "</SumAmt>"
            + "<TenorDays>100</TenorDays><SubDeal>0</SubDeal>"
            + "<QuoteTime>23:00:00</QuoteTime><SetSpeed>CS00</SetSpeed>"
            + "<ClrTp>CT01</ClrTp><SetTime>23:59:00</SetTime>"
            + "<SetMode>ST02</SetMode>"
            + "<SetAmt Ccy=\"CNY\">" + money(setAmount) + "</SetAmt>"
            + "<SetDate>" + DATE.format(businessDateProvider.currentDate()) + "</SetDate>"
            + "<TrdRate>" + tradeRate.toPlainString() + "</TrdRate>"
            + "<PayInt Ccy=\"CNY\">" + money(payInterest) + "</PayInt>"
            + "<YieldRate>0.010028</YieldRate></QuoteFctInf>"
            + "<Blist><Bill><CdNo>" + bill.getPackageNo() + "</CdNo>"
            + "<CdRange>" + range + "</CdRange>"
            + "<CdAmt Ccy=\"CNY\">" + money(amount) + "</CdAmt>"
            + "<StdAmt Ccy=\"CNY\">" + money(bill.getStandardAmount()) + "</StdAmt>"
            + "<DueDt>" + DATE.format(bill.getDueDate()) + "</DueDt>"
            + "<MatDt>" + DATE.format(bill.getDueDate()) + "</MatDt>"
            + "<TenorDays>100</TenorDays>"
            + "<PayInt Ccy=\"CNY\">" + money(payInterest) + "</PayInt>"
            + "<SetAmt Ccy=\"CNY\">" + money(setAmount) + "</SetAmt>"
            + "</Bill></Blist></MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        TransportHeader header = headerFactory.outgoing(
            "CES.001.002",
            messageId,
            properties.getParticipantA().getChannelCode(),
            properties.getExchangeChannelCode(),
            properties.getParticipantA().getChannelCode(),
            sameParticipant
                ? properties.getParticipantA().getChannelCode()
                : properties.getParticipantB().getChannelCode(),
            "U"
        );
        return inboundMessageService.handle(
            headerCodec.assemble(header, body.getBytes(StandardCharsets.UTF_8))
        );
    }

    /**
     * 构造转让贴现询价样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param packageNo 30 位 CPES 票据包号。
     * @param sameParticipant 交易双方是否映射为同一参与机构。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    public InboundResult transferDiscountInquiry(String packageNo, boolean sameParticipant) {
        BillRecord bill = requireBill(packageNo);
        return sendInquiry(
            null,
            bill,
            "0",
            bill,
            null,
            sameParticipant
        );
    }

    /**
     * 构造`transferDiscountInquiryModification`样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param reqId req业务标识。
     * @param addPackageNo addpackageno号码。
     * @param deletePackageNo deletepackageno号码。
     * @param sameParticipant 交易双方是否映射为同一参与机构。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    public InboundResult transferDiscountInquiryModification(
        String reqId,
        String addPackageNo,
        String deletePackageNo,
        boolean sameParticipant
    ) {
        BillRecord addBill = addPackageNo == null || addPackageNo.isEmpty()
            ? null : requireBill(addPackageNo);
        return sendInquiry(
            reqId,
            addBill,
            "1",
            null,
            deletePackageNo,
            sameParticipant
        );
    }

    /**
     * 构造转让贴现询价撤销样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：按目标 XSD 的节点顺序拼接业务主体、参与者、票据和签名占位字段。
     *
     * @param reqId req业务标识。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    public InboundResult transferDiscountInquiryCancel(String reqId) {
        String messageId = messageIdService.nextParticipantAMessageId();
        LocalDateTime now = LocalDateTime.now(clock);
        String body = XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + "<MsgId><Id>" + messageId + "</Id><CreDtTm>"
            + DATE_TIME.format(now) + "</CreDtTm></MsgId>"
            + "<CxlPropsr><ReqId>" + reqId + "</ReqId>"
            + "<BusiType>BT01</BusiType><BranchId>"
            + properties.getParticipantA().getParticipantCode()
            + "</BranchId><UserId>TRADER1</UserId>"
            + "<Notes>撤销转贴现意向询价</Notes></CxlPropsr>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        return send(
            "CES.019.002",
            body,
            properties.getParticipantA().getChannelCode()
        );
    }

    /**
     * 构造点击成交报价样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：按目标 XSD 的节点顺序拼接业务主体、参与者、票据和签名占位字段。
     *
     * @param packageNos 参与本次业务的多个 CPES 票据包号。
     * @param partialDeal 是否允许部分成交。
     * @param sameParticipant 交易双方是否映射为同一参与机构。
     * @param autoRespond 是否自动应答的开关。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    public InboundResult clickQuote(
        String packageNos,
        boolean partialDeal,
        boolean sameParticipant,
        boolean autoRespond
    ) {
        List<BillRecord> bills = requireBills(packageNos);
        String messageId = messageIdService.nextParticipantAMessageId();
        LocalDateTime now = LocalDateTime.now(clock);
        BigDecimal sum = BigDecimal.ZERO;
        BigDecimal interest = BigDecimal.ZERO;
        for (BillRecord bill : bills) {
            sum = sum.add(bill.getFaceAmount());
            interest = interest.add(new BigDecimal("0.01"));
        }
        BigDecimal settlement = sum.subtract(interest);
        StringBuilder body = new StringBuilder(XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>")
            .append("<MsgId><Id>").append(messageId).append("</Id><CreDtTm>")
            .append(DATE_TIME.format(now)).append("</CreDtTm></MsgId>")
            .append("<QuoteInf><BusiType>BT01</BusiType><TrdDir>TDD02</TrdDir>")
            .append("<IsAno>0</IsAno><TrdScope>")
            .append(sameParticipant ? "TS02" : "TS03")
            .append("</TrdScope></QuoteInf>")
            .append("<SlfInf><ReqBranch>")
            .append(properties.getParticipantA().getParticipantCode())
            .append("</ReqBranch><ReqUser>TRADER1</ReqUser></SlfInf>")
            .append("<QuoteFctInf><CdType>").append(bills.get(0).getBillType())
            .append("</CdType><CdMedia>ME02</CdMedia>")
            .append("<TrdRate>0.02</TrdRate><SubDeal>")
            .append(partialDeal ? "1" : "0")
            .append("</SubDeal><QuoteTime>23:00:00</QuoteTime>")
            .append("<SetTime>23:59:00</SetTime><SetSpeed>CS00</SetSpeed>")
            .append("<SetDate>").append(DATE.format(businessDateProvider.currentDate()))
            .append("</SetDate><SetMode>ST01</SetMode><ClrTp>CT01</ClrTp>")
            .append("<SumAmt Ccy=\"CNY\">").append(money(sum)).append("</SumAmt>")
            .append("<DrftNm>").append(bills.size()).append("</DrftNm>")
            .append("<PayInt Ccy=\"CNY\">").append(money(interest)).append("</PayInt>")
            .append("<SetAmt Ccy=\"CNY\">").append(money(settlement)).append("</SetAmt>")
            .append("<TenorAvDays>100</TenorAvDays><YieldRate>0.03</YieldRate>")
            .append("</QuoteFctInf><Blist>");
        for (BillRecord bill : bills) {
            body.append(clickBillXml(bill, new BigDecimal("0.01")));
        }
        body.append("</Blist>");
        if (!autoRespond) {
            body.append("<ExtInfs><ExtInf><Name>SimulatorAutoRespond</Name>")
                .append("<Value>0</Value></ExtInf></ExtInfs>");
        }
        body.append("</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>");
        return send(
            "CES.028.002",
            body.toString(),
            sameParticipant
                ? properties.getParticipantA().getChannelCode()
                : properties.getParticipantB().getChannelCode()
        );
    }

    /**
     * 构造点击成交撤销样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：按目标 XSD 的节点顺序拼接业务主体、参与者、票据和签名占位字段。
     *
     * @param quoteId 交易报价业务标识。
     * @param quoteRelId 报价rel业务标识。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    public InboundResult clickCancel(String quoteId, String quoteRelId) {
        String messageId = messageIdService.nextParticipantAMessageId();
        LocalDateTime now = LocalDateTime.now(clock);
        String body = XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + "<MsgId><Id>" + messageId + "</Id><CreDtTm>"
            + DATE_TIME.format(now) + "</CreDtTm></MsgId>"
            + "<CxlPropsr><QuoteId>" + quoteId + "</QuoteId>"
            + "<QuoteRelId>" + quoteRelId + "</QuoteRelId>"
            + "<BusiType>BT01</BusiType><ReqBranch>"
            + properties.getParticipantA().getParticipantCode()
            + "</ReqBranch><ReqUser>TRADER1</ReqUser></CxlPropsr>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        return send(
            "CES.031.002",
            body,
            properties.getParticipantA().getChannelCode()
        );
    }

    /**
     * 构造`clickBuyQuote`样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：按目标 XSD 的节点顺序拼接业务主体、参与者、票据和签名占位字段。
     *
     * @param autoRespond 是否自动应答的开关。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    public InboundResult clickBuyQuote(boolean autoRespond) {
        String messageId = messageIdService.nextParticipantAMessageId();
        LocalDateTime now = LocalDateTime.now(clock);
        StringBuilder body = new StringBuilder(XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>")
            .append("<MsgId><Id>").append(messageId).append("</Id><CreDtTm>")
            .append(DATE_TIME.format(now)).append("</CreDtTm></MsgId>")
            .append("<QuoteInf><BusiType>BT01</BusiType><TrdDir>TDD01</TrdDir>")
            .append("<IsAno>0</IsAno><TrdScope>TS03</TrdScope></QuoteInf>")
            .append("<SlfInf><ReqBranch>")
            .append(properties.getParticipantA().getParticipantCode())
            .append("</ReqBranch><ReqUser>TRADER1</ReqUser></SlfInf>")
            .append("<QuoteFctInf><CdType>AC01</CdType><CdMedia>ME02</CdMedia>")
            .append("<TrdRate>0.02</TrdRate><SubDeal>0</SubDeal>")
            .append("<QuoteTime>23:00:00</QuoteTime><SetTime>23:59:00</SetTime>")
            .append("<SetSpeed>CS00</SetSpeed><SetDate>")
            .append(DATE.format(businessDateProvider.currentDate())).append("</SetDate>")
            .append("<SetMode>ST01</SetMode><ClrTp>CT01</ClrTp>")
            .append("<Paycfm>0</Paycfm><TenorDaysB>1</TenorDaysB>")
            .append("<TenorDaysE>730</TenorDaysE><DueDtB>")
            .append(DATE.format(businessDateProvider.currentDate())).append("</DueDtB>")
            .append("<DueDtE>").append(DATE.format(businessDateProvider.currentDate().plusYears(2)))
            .append("</DueDtE><SumAmt Ccy=\"CNY\">100000.00</SumAmt>")
            .append("<MinCdAmt Ccy=\"CNY\">1.00</MinCdAmt></QuoteFctInf>");
        if (!autoRespond) {
            body.append("<ExtInfs><ExtInf><Name>SimulatorAutoRespond</Name>")
                .append("<Value>0</Value></ExtInf></ExtInfs>");
        }
        body.append("</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>");
        return send(
            "CES.028.002",
            body.toString(),
            properties.getParticipantB().getChannelCode()
        );
    }

    /**
     * 构造`anonymousRepoQuote`样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：按目标 XSD 的节点顺序拼接业务主体、参与者、票据和签名占位字段。
     *
     * @param autoMatch 是否自动match的开关。
     * @param sameParticipant 交易双方是否映射为同一参与机构。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    public InboundResult anonymousRepoQuote(
        boolean autoMatch,
        boolean sameParticipant
    ) {
        String messageId = messageIdService.nextParticipantAMessageId();
        LocalDateTime now = LocalDateTime.now(clock);
        String firstDate = DATE.format(businessDateProvider.currentDate());
        String secondDate = DATE.format(businessDateProvider.currentDate().plusDays(7));
        StringBuilder body = new StringBuilder(XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>")
            .append("<MsgId><Id>").append(messageId).append("</Id><CreDtTm>")
            .append(DATE_TIME.format(now)).append("</CreDtTm></MsgId>")
            .append("<QuoteInf><BusiType>BT02</BusiType><TrdDir>CRD02</TrdDir>")
            .append("</QuoteInf><SlfInf><ReqBranch>")
            .append(properties.getParticipantA().getParticipantCode())
            .append("</ReqBranch><ReqUser>TRADER1</ReqUser></SlfInf>")
            .append("<QuoteFctInf><CdType>AC01</CdType><CdMedia>ME02</CdMedia>")
            .append("<TrdRate>0.02</TrdRate>")
            .append("<BuyAmt Ccy=\"CNY\">100000.00</BuyAmt>")
            .append("<TenorDays>7</TenorDays><TenorCode>TM007</TenorCode>")
            .append("<SetDate>").append(firstDate).append("</SetDate>")
            .append("<SetDate2>").append(secondDate).append("</SetDate2>")
            .append("<SetSpeed>CS00</SetSpeed><SetMode>ST01</SetMode>")
            .append("<ClrTp>CT01</ClrTp><AcceptType>201</AcceptType>")
            .append("<AcptbhType>201</AcptbhType></QuoteFctInf>");
        if (!autoMatch) {
            body.append("<ExtInfs><ExtInf><Name>SimulatorAutoMatch</Name>")
                .append("<Value>0</Value></ExtInf></ExtInfs>");
        }
        body.append("</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>");
        return send(
            "CES.033.002",
            body.toString(),
            sameParticipant
                ? properties.getParticipantA().getChannelCode()
                : properties.getParticipantB().getChannelCode()
        );
    }

    /**
     * 构造`anonymousRepoSubmit`样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：按目标 XSD 的节点顺序拼接业务主体、参与者、票据和签名占位字段。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param applicationMessageInstanceId 申请相关报文实例数据库主键。
     * @param packageNos 参与本次业务的多个 CPES 票据包号。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    public InboundResult anonymousRepoSubmit(
        Long applicationMessageInstanceId,
        String packageNos
    ) {
        TradeAnonymousQuoteRecord quote = tradeFamilyMapper
            .findAnonymousQuoteByApplicationMessageId(applicationMessageInstanceId);
        if (quote == null) {
            throw new BusinessValidationException(
                "ANONYMOUS_QUOTE_NOT_FOUND",
                "匿名点击报价不存在"
            );
        }
        List<BillRecord> bills = requireBills(packageNos);
        String messageId = messageIdService.nextParticipantAMessageId();
        LocalDateTime now = LocalDateTime.now(clock);
        BigDecimal totalFace = BigDecimal.ZERO;
        for (BillRecord bill : bills) {
            totalFace = totalFace.add(bill.getFaceAmount());
        }
        StringBuilder body = new StringBuilder(XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>")
            .append("<MsgId><Id>").append(messageId).append("</Id><CreDtTm>")
            .append(DATE_TIME.format(now)).append("</CreDtTm></MsgId>")
            .append("<DealInf><DealId>").append(quote.getDealId()).append("</DealId>")
            .append("<BusiType>BT02</BusiType><TrdDir>CRD02</TrdDir></DealInf>")
            .append("<SlfInf><ReqBranch>")
            .append(properties.getParticipantA().getParticipantCode())
            .append("</ReqBranch><ReqUser>TRADER1</ReqUser></SlfInf>")
            .append("<BillInf><CdType>AC01</CdType><CdMedia>ME02</CdMedia>")
            .append("<AcceptType>201</AcceptType><AcptbhType>201</AcptbhType>")
            .append("<SumAmt Ccy=\"CNY\">").append(money(totalFace)).append("</SumAmt>")
            .append("<DrftNm>").append(bills.size()).append("</DrftNm></BillInf><Blist>");
        BigDecimal buyAmt = quote.getBuyAmount() == null ? totalFace : quote.getBuyAmount();
        int tenorDays = quote.getTenorDays() == null || quote.getTenorDays() <= 0
            ? 7 : quote.getTenorDays();
        BigDecimal rate = quote.getTradeRate() == null
            ? new BigDecimal("0.02") : quote.getTradeRate();
        for (BillRecord bill : bills) {
            BigDecimal billBuyAmt = totalFace.signum() > 0
                ? buyAmt.multiply(bill.getFaceAmount())
                    .divide(totalFace, 2, BigDecimal.ROUND_HALF_UP)
                : buyAmt;
            BigDecimal payInt = billBuyAmt.multiply(rate)
                .multiply(BigDecimal.valueOf(tenorDays))
                .divide(BigDecimal.valueOf(360), 2, BigDecimal.ROUND_HALF_UP);
            BigDecimal setAmt = billBuyAmt.subtract(payInt);
            body.append("<Bill><CdNo>").append(bill.getPackageNo()).append("</CdNo>")
                .append("<CdRange>").append(range(bill)).append("</CdRange>")
                .append("<CdAmt Ccy=\"CNY\">").append(money(bill.getFaceAmount()))
                .append("</CdAmt><StdAmt Ccy=\"CNY\">")
                .append(money(bill.getStandardAmount())).append("</StdAmt>")
                .append("<DueDt>").append(DATE.format(bill.getDueDate()))
                .append("</DueDt><MatDt>").append(DATE.format(bill.getDueDate()))
                .append("</MatDt><PayInt Ccy=\"CNY\">").append(money(payInt))
                .append("</PayInt><SetAmt Ccy=\"CNY\">").append(money(setAmt))
                .append("</SetAmt><SetAmt2 Ccy=\"CNY\">").append(money(billBuyAmt))
                .append("</SetAmt2></Bill>");
        }
        body.append("</Blist></MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>");
        return send(
            "CES.035.002",
            body.toString(),
            properties.getParticipantA().getChannelCode()
        );
    }

    /**
     * 构造`anonymousRepoCancel`样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：按目标 XSD 的节点顺序拼接业务主体、参与者、票据和签名占位字段。
     *
     * @param quoteId 交易报价业务标识。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    public InboundResult anonymousRepoCancel(String quoteId) {
        String messageId = messageIdService.nextParticipantAMessageId();
        LocalDateTime now = LocalDateTime.now(clock);
        String body = XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + "<MsgId><Id>" + messageId + "</Id><CreDtTm>"
            + DATE_TIME.format(now) + "</CreDtTm></MsgId>"
            + "<CxlPropsr><ReqId>" + quoteId + "</ReqId>"
            + "<BusiType>BT02</BusiType><TrdDir>CRD02</TrdDir>"
            + "<CdType>AC01</CdType><CdMedia>ME02</CdMedia>"
            + "<TenorCode>TM007</TenorCode><ReqBranch>"
            + properties.getParticipantA().getParticipantCode()
            + "</ReqBranch><UserId>TRADER1</UserId></CxlPropsr>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        return send(
            "CES.036.002",
            body,
            properties.getParticipantA().getChannelCode()
        );
    }

    /**
     * 构造询价样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：按目标 XSD 的节点顺序拼接业务主体、参与者、票据和签名占位字段。
     *
     * @param reqId req业务标识。
     * @param addBill add票据对象，类型为 `BillRecord`，作为“sendInquiry”处理的输入。
     * @param operation operation字符串值，具体格式由对应协议字段约束。
     * @param firstBill 首条票据对象，类型为 `BillRecord`，作为“sendInquiry”处理的输入。
     * @param deletePackageNo deletepackageno号码。
     * @param sameParticipant 交易双方是否映射为同一参与机构。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    private InboundResult sendInquiry(
        String reqId,
        BillRecord addBill,
        String operation,
        BillRecord firstBill,
        String deletePackageNo,
        boolean sameParticipant
    ) {
        String messageId = messageIdService.nextParticipantAMessageId();
        LocalDateTime now = LocalDateTime.now(clock);
        StringBuilder body = new StringBuilder(XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>")
            .append("<MsgId><Id>").append(messageId).append("</Id><CreDtTm>")
            .append(DATE_TIME.format(now)).append("</CreDtTm></MsgId>")
            .append("<IoiReqInf>");
        if (reqId != null) {
            body.append("<ReqId>").append(reqId).append("</ReqId>");
        }
        body.append("<ReqTime>").append(DATE.format(businessDateProvider.currentDate()))
            .append("</ReqTime><QuoteOp>").append(operation).append("</QuoteOp>");
        if ("1".equals(operation)) {
            body.append("<ModTimes>1</ModTimes>");
        }
        body.append("<BusiType>BT01</BusiType><TrdDir>TDD02</TrdDir>")
            .append("<SendRange>1</SendRange></IoiReqInf>")
            .append("<ReqInf><BranchId>")
            .append(properties.getParticipantA().getParticipantCode())
            .append("</BranchId><UserId>TRADER1</UserId></ReqInf>")
            .append("<ReqFctInf><CdType>AC01</CdType><CdMedia>ME02</CdMedia>")
            .append("<SumAmt Ccy=\"CNY\">")
            .append(money(firstBill == null ? new BigDecimal("100000.00")
                : firstBill.getFaceAmount()))
            .append("</SumAmt><MinTenorDays>TM000</MinTenorDays>")
            .append("<MaxTenorDays>TM360</MaxTenorDays>")
            .append("<TrdRate>0.02</TrdRate><TradeCpType>0</TradeCpType>")
            .append("<AcceptType>201</AcceptType><AcptbhType>201</AcptbhType>")
            .append("<Notes>转贴现意向询价</Notes></ReqFctInf>");
        if (addBill != null) {
            body.append("<AddBlist><Bill><CdNo>").append(addBill.getPackageNo())
                .append("</CdNo><CdRange>").append(range(addBill))
                .append("</CdRange><CdAmt Ccy=\"CNY\">")
                .append(money(addBill.getFaceAmount()))
                .append("</CdAmt><StdAmt Ccy=\"CNY\">")
                .append(money(addBill.getStandardAmount()))
                .append("</StdAmt><DueDt>").append(DATE.format(addBill.getDueDate()))
                .append("</DueDt><MatDt>").append(DATE.format(addBill.getDueDate()))
                .append("</MatDt></Bill></AddBlist>");
        }
        if (deletePackageNo != null && !deletePackageNo.isEmpty()) {
            BillRecord deleteBill = requireBill(deletePackageNo);
            body.append("<DelBlist><Bill><CdNo>").append(deleteBill.getPackageNo())
                .append("</CdNo><CdRange>").append(range(deleteBill))
                .append("</CdRange></Bill></DelBlist>");
        }
        body.append("</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>");
        return send(
            "CES.013.002",
            body.toString(),
            sameParticipant
                ? properties.getParticipantA().getChannelCode()
                : properties.getParticipantB().getChannelCode()
        );
    }

    /**
     * 把已组装样例报文交给统一入站入口或目标渠道，并返回受理结果。
     *
     * <p>实现要点：返回前先生成符合样例业务场景的报文，再把原始字节交给统一入站流程完成协议和业务处理。
     *
     * @param code 业务或协议结果代码。
     * @param body 待解析或组装的 XML/报文正文字节。
     * @param receiverChannel 接收报文的参与机构渠道代码。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    private InboundResult send(String code, String body, String receiverChannel) {
        String prefix = "<MsgId><Id>";
        int start = body.indexOf(prefix) + prefix.length();
        int end = body.indexOf("</Id>", start);
        String xmlMessageId = body.substring(start, end);
        TransportHeader header = headerFactory.outgoing(
            code,
            xmlMessageId,
            properties.getParticipantA().getChannelCode(),
            properties.getExchangeChannelCode(),
            properties.getParticipantA().getChannelCode(),
            receiverChannel,
            "U"
        );
        return inboundMessageService.handle(
            headerCodec.assemble(header, body.getBytes(StandardCharsets.UTF_8))
        );
    }

    /**
     * 构造`clickBillXml`样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param bill 票据对象，类型为 `BillRecord`，作为“clickBillXml”处理的输入。
     * @param payInterest pay利息金额或比例，必须使用金融精度。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String clickBillXml(BillRecord bill, BigDecimal payInterest) {
        return "<Bill><CdNo>" + bill.getPackageNo() + "</CdNo><CdRange>"
            + range(bill) + "</CdRange><CdAmt Ccy=\"CNY\">"
            + money(bill.getFaceAmount())
            + "</CdAmt><StdAmt Ccy=\"CNY\">" + money(bill.getStandardAmount())
            + "</StdAmt><DueDt>" + DATE.format(bill.getDueDate())
            + "</DueDt><MatDt>" + DATE.format(bill.getDueDate())
            + "</MatDt><TenorDays>100</TenorDays>"
            + "<PayInt Ccy=\"CNY\">" + money(payInterest)
            + "</PayInt><SetAmt Ccy=\"CNY\">"
            + money(bill.getFaceAmount().subtract(payInterest))
            + "</SetAmt></Bill>";
    }

    /**
     * 构造`range`样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：直接执行精确计算并返回结果，不产生持久化副作用。
     *
     * @param bill 票据对象，类型为 `BillRecord`，作为“range”处理的输入。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String range(BillRecord bill) {
        return bill.getRangeStartNo() == null || bill.getRangeEndNo() == null
            ? "0"
            : String.format(
                "%012d,%012d",
                bill.getRangeStartNo(),
                bill.getRangeEndNo()
            );
    }

    /**
     * 构造票据集合样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param packageNos 参与本次业务的多个 CPES 票据包号。
     *
     * @return 返回票据记录结果列表；空集合表示查询成功但无匹配记录。
     */
    private List<BillRecord> requireBills(String packageNos) {
        List<BillRecord> bills = new ArrayList<BillRecord>();
        for (String packageNo : packageNos.split(",")) {
            if (!packageNo.trim().isEmpty()) {
                bills.add(requireBill(packageNo.trim()));
            }
        }
        if (bills.isEmpty()) {
            throw new BusinessValidationException(
                "BILL_NOT_FOUND",
                "票据包清单不能为空"
            );
        }
        return bills;
    }

    /**
     * 构造金额样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * @param value 待规范化、拼接或编码的输入值。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String money(BigDecimal value) {
        return value.setScale(2, BigDecimal.ROUND_HALF_UP).toPlainString();
    }

    /**
     * 构造票据样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param packageNo 30 位 CPES 票据包号。
     *
     * @return 返回读取、创建或更新后的 `BillRecord` 记录。
     */
    private BillRecord requireBill(String packageNo) {
        BillRecord bill = businessMapper.findBillByPackageNo(packageNo);
        if (bill == null) {
            throw new BusinessValidationException("BILL_NOT_FOUND", "票据包不存在：" + packageNo);
        }
        return bill;
    }
}
