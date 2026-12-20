package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.TradeAnonymousQuoteRecord;
import com.finance.billsim.domain.TradeBillRecord;
import com.finance.billsim.domain.TradeClickQuoteRecord;
import com.finance.billsim.domain.TradeDealRecord;
import com.finance.billsim.domain.TradeInquiryRecord;
import com.finance.billsim.domain.TradeQuoteRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.TradeFamilyMapper;
import com.finance.billsim.persistence.mapper.TradeMapper;
import com.finance.billsim.protocol.SimulatorXmlWriter;
import com.finance.billsim.protocol.TradeFamilyXmlWriter;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.protocol.TransportHeaderCodec;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * 票据交易前端页面（转贴现）统一发起、修改、撤销与人工应答编排服务。
 *
 * <p><b>职责契约：</b>所有前端交易动作均构造标准 CPES 上行 XML 与 191 字节报文头，
 * 经 {@link InboundMessageService} 走完整协议与业务处理流水线，不绕过处理器写表。
 * <p><b>结构说明：</b>覆盖对话报价（CES.001/004/007）、对话报价应答（CES.011）、
 * 意向询价（CES.013/015/017/019）、点击成交（CES.028/030/031）与匿名点击（CES.033/035/036）。
 * <p><b>关键不变量：</b>票据持有人、活跃交易员与上行发送渠道保持一致，且严格遵循票交所码表与利息公式。
 */
@Service
public class TradeUiInitiationService {
    private static final BigDecimal YEAR_DAYS = new BigDecimal("360");

    private final BusinessMapper businessMapper;
    private final TradeMapper tradeMapper;
    private final TradeFamilyMapper tradeFamilyMapper;
    private final MessageMapper messageMapper;
    private final MessageIdService messageIdService;
    private final TransportHeaderFactory headerFactory;
    private final TransportHeaderCodec headerCodec;
    private final SimulatorXmlWriter simulatorXmlWriter;
    private final TradeFamilyXmlWriter tradeFamilyXmlWriter;
    private final TradeSupportService supportService;
    private final TradeSettlementSupportService settlementSupportService;
    private final InboundMessageService inboundMessageService;
    private final BusinessDateProvider businessDateProvider;
    private final SimulatorProperties properties;
    private final Clock clock;

    /**
     * 构造前端交易发起编排服务。
     */
    public TradeUiInitiationService(
        BusinessMapper businessMapper,
        TradeMapper tradeMapper,
        TradeFamilyMapper tradeFamilyMapper,
        MessageMapper messageMapper,
        MessageIdService messageIdService,
        TransportHeaderFactory headerFactory,
        TransportHeaderCodec headerCodec,
        SimulatorXmlWriter simulatorXmlWriter,
        TradeFamilyXmlWriter tradeFamilyXmlWriter,
        TradeSupportService supportService,
        TradeSettlementSupportService settlementSupportService,
        InboundMessageService inboundMessageService,
        BusinessDateProvider businessDateProvider,
        SimulatorProperties properties,
        Clock clock
    ) {
        this.businessMapper = businessMapper;
        this.tradeMapper = tradeMapper;
        this.tradeFamilyMapper = tradeFamilyMapper;
        this.messageMapper = messageMapper;
        this.messageIdService = messageIdService;
        this.headerFactory = headerFactory;
        this.headerCodec = headerCodec;
        this.simulatorXmlWriter = simulatorXmlWriter;
        this.tradeFamilyXmlWriter = tradeFamilyXmlWriter;
        this.supportService = supportService;
        this.settlementSupportService = settlementSupportService;
        this.inboundMessageService = inboundMessageService;
        this.businessDateProvider = businessDateProvider;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * 兼容旧签名的对话报价发起入口。
     */
    public InboundResult initiateDialogueQuote(
        String businessType,
        String packageNo,
        String counterpartyBranch,
        BigDecimal buyAmount,
        Integer tenorDays,
        BigDecimal tradeRate,
        BigDecimal secondTradeRate,
        String settlementMode,
        String selectType,
        String packSeq
    ) {
        return initiateDialogueQuote(
            businessType,
            null,
            packageNo,
            counterpartyBranch,
            buyAmount,
            tenorDays,
            tradeRate,
            secondTradeRate,
            settlementMode,
            "CS00",
            "0",
            selectType,
            packSeq
        );
    }

    /**
     * 发起对话报价（默认遵循自动应答策略）。
     */
    public InboundResult initiateDialogueQuote(
        String businessType,
        Long billId,
        String packageNo,
        String counterpartyBranch,
        BigDecimal buyAmount,
        Integer tenorDays,
        BigDecimal tradeRate,
        BigDecimal secondTradeRate,
        String settlementMode,
        String settlementSpeed,
        String partialDeal,
        String selectType,
        String packSeq
    ) {
        return initiateDialogueQuote(
            businessType,
            billId,
            packageNo,
            counterpartyBranch,
            buyAmount,
            tenorDays,
            tradeRate,
            secondTradeRate,
            settlementMode,
            settlementSpeed,
            partialDeal,
            selectType,
            packSeq,
            true
        );
    }

    /**
     * 发起对话报价（支持 BT01 转贴现 CES.001、BT02 质押式回购 CES.004、BT03 买断式回购 CES.007；
     * autoRespond=false 时进入双机构人工博弈模式，等待对手机构手工还盘或应答）。
     */
    public InboundResult initiateDialogueQuote(
        String businessType,
        Long billId,
        String packageNo,
        String counterpartyBranch,
        BigDecimal buyAmount,
        Integer tenorDays,
        BigDecimal tradeRate,
        BigDecimal secondTradeRate,
        String settlementMode,
        String settlementSpeed,
        String partialDeal,
        String selectType,
        String packSeq,
        boolean autoRespond
    ) {
        String type = defaultText(businessType, "BT01");
        BillRecord bill = requireBill(billId, packageNo);
        String sellerBranch = resolveParticipantCode(bill.getCurrentHolderParticipantCode());
        String sellerChannel = resolveChannel(sellerBranch);
        String sellerUser = supportService.resolveActiveTrader(sellerBranch);
        String buyerBranch = defaultText(
            counterpartyBranch,
            properties.getParticipantB().getParticipantCode()
        );
        rejectPbocForNonRediscount(sellerBranch, buyerBranch);
        String buyerChannel = resolveChannel(buyerBranch);
        String buyerUser = supportService.resolveActiveTrader(buyerBranch);

        LocalDate today = businessDateProvider.currentDate();
        String speed = defaultText(settlementSpeed, "CS00");
        LocalDate setDate = "CS01".equals(speed)
            ? settlementSupportService.rollToBusinessDay(today.plusDays(1))
            : today;
        LocalDate matDate = settlementSupportService.rollToBusinessDay(bill.getDueDate());
        BigDecimal rate1 = tradeRate == null ? new BigDecimal("0.022000") : tradeRate;
        BigDecimal rate2 = secondTradeRate == null ? rate1 : secondTradeRate;
        BigDecimal sumAmt = bill.getFaceAmount();

        int remainingToMat = Math.max(1, (int) ChronoUnit.DAYS.between(setDate, matDate));
        int quoteTenorDays;
        LocalDate secondSetDate = null;
        BigDecimal resolvedBuyAmt = null;
        BigDecimal payInt1;
        BigDecimal setAmt1;
        BigDecimal payInt2 = null;
        BigDecimal setAmt2 = null;
        BigDecimal yieldRate;
        int billTenor1;
        Integer billTenor2 = null;

        if ("BT01".equals(type)) {
            quoteTenorDays = remainingToMat;
            billTenor1 = remainingToMat;
            payInt1 = computeInterest(sumAmt, rate1, remainingToMat);
            setAmt1 = sumAmt.subtract(payInt1);
            yieldRate = supportService.computeYieldRate(sumAmt, setAmt1, remainingToMat, rate1);
        } else if ("BT02".equals(type)) {
            int maxRepoDays = Math.max(1, remainingToMat - 1);
            int requested = tenorDays == null || tenorDays <= 0 ? Math.min(7, maxRepoDays) : tenorDays;
            quoteTenorDays = Math.min(requested, maxRepoDays);
            secondSetDate = settlementSupportService.rollToBusinessDay(setDate.plusDays(quoteTenorDays));
            if (!secondSetDate.isBefore(matDate)) {
                secondSetDate = setDate.plusDays(quoteTenorDays);
            }
            quoteTenorDays = Math.max(1, (int) ChronoUnit.DAYS.between(setDate, secondSetDate));
            billTenor1 = quoteTenorDays;
            resolvedBuyAmt = buyAmount == null || buyAmount.signum() <= 0 ? sumAmt : buyAmount;
            payInt1 = computeInterest(resolvedBuyAmt, rate1, quoteTenorDays);
            setAmt1 = resolvedBuyAmt.subtract(payInt1);
            setAmt2 = resolvedBuyAmt;
            yieldRate = supportService.computeYieldRate(setAmt2, setAmt1, quoteTenorDays, rate1);
        } else {
            int maxRepoDays = Math.max(1, remainingToMat - 1);
            int requested = tenorDays == null || tenorDays <= 0 ? Math.min(7, maxRepoDays) : tenorDays;
            quoteTenorDays = Math.min(requested, maxRepoDays);
            secondSetDate = settlementSupportService.rollToBusinessDay(setDate.plusDays(quoteTenorDays));
            if (!secondSetDate.isBefore(matDate)) {
                secondSetDate = setDate.plusDays(quoteTenorDays);
            }
            quoteTenorDays = Math.max(1, (int) ChronoUnit.DAYS.between(setDate, secondSetDate));
            billTenor1 = Math.max(1, (int) ChronoUnit.DAYS.between(setDate, matDate));
            billTenor2 = Math.max(1, (int) ChronoUnit.DAYS.between(secondSetDate, matDate));
            payInt1 = computeInterest(sumAmt, rate1, billTenor1);
            setAmt1 = sumAmt.subtract(payInt1);
            payInt2 = computeInterest(sumAmt, rate2, billTenor2);
            setAmt2 = sumAmt.subtract(payInt2);
            yieldRate = supportService.computeYieldRate(setAmt2, setAmt1, quoteTenorDays, rate1);
        }

        TradeQuoteRecord quote = new TradeQuoteRecord();
        quote.setBusinessType(type);
        quote.setTradeDirection("BT01".equals(type) ? "TDD02" : "CRD02");
        quote.setSellerBranch(sellerBranch);
        quote.setSellerUser(sellerUser);
        quote.setBuyerBranch(buyerBranch);
        quote.setBuyerUser(buyerUser);
        quote.setPackageNo(bill.getPackageNo());
        quote.setSubrange(formatBillSubrange(bill));
        quote.setBillType(bill.getBillType());
        quote.setMediaCode("ME02");
        quote.setDraftNumber(1);
        quote.setSumAmount(sumAmt);
        quote.setBuyAmount(resolvedBuyAmt);
        quote.setStandardAmount(bill.getStandardAmount());
        quote.setTenorDays(quoteTenorDays);
        quote.setPartialDeal(defaultText(partialDeal, "0"));
        quote.setQuoteTime("23:00:00");
        quote.setSettlementSpeed(speed);
        quote.setClearType("CT01");
        quote.setLatestSettlementTime("23:59:00");
        quote.setSettlementMode(defaultText(settlementMode, "ST02"));
        quote.setSettlementAmount(setAmt1);
        quote.setSecondSettlementAmount(setAmt2);
        quote.setSettlementDate(setDate);
        quote.setSecondSettlementDate(secondSetDate);
        quote.setTradeRate(rate1);
        quote.setSecondTradeRate("BT03".equals(type) ? rate2 : null);
        quote.setPayInterest(payInt1);
        quote.setSecondPayInterest(payInt2);
        quote.setYieldRate(yieldRate);
        quote.setDueDate(bill.getDueDate());
        quote.setMaturityDate(matDate);
        quote.setSelectType("BT02".equals(type) ? defaultText(selectType, "CSM01") : null);
        quote.setPackSeq("BT02".equals(type) && "CSM02".equals(selectType) ? packSeq : null);

        TradeBillRecord billItem = new TradeBillRecord();
        billItem.setPackageNo(bill.getPackageNo());
        billItem.setSubrange(formatBillSubrange(bill));
        billItem.setFaceAmount(bill.getFaceAmount());
        billItem.setStandardAmount(bill.getStandardAmount());
        billItem.setDueDate(bill.getDueDate());
        billItem.setMaturityDate(matDate);
        billItem.setTenorDays(billTenor1);
        billItem.setSecondTenorDays(billTenor2);
        billItem.setPayInterest(payInt1);
        billItem.setSecondPayInterest(payInt2);
        billItem.setSettlementAmount(setAmt1);
        billItem.setSecondSettlementAmount(setAmt2);
        List<TradeBillRecord> billList = Collections.singletonList(billItem);

        String messageCode = "BT02".equals(type)
            ? "CES.004.002" : ("BT03".equals(type) ? "CES.007.002" : "CES.001.002");
        String messageId = nextMsgId(sellerChannel, sellerBranch);
        LocalDateTime now = LocalDateTime.now(clock);
        String body;
        if ("BT02".equals(type)) {
            body = simulatorXmlWriter.ces004(messageId, now, null, null, quote, "0", billList, false);
        } else if ("BT03".equals(type)) {
            body = simulatorXmlWriter.ces007(messageId, now, null, null, quote, "0", billList, false);
        } else {
            body = simulatorXmlWriter.ces001(messageId, now, null, null, quote, "0", billList, false);
        }
        if (!autoRespond) {
            body = injectExtension(body, "SimulatorAutoRespond", "0");
        }
        TransportHeader header = headerFactory.outgoing(
            messageCode,
            messageId,
            sellerChannel,
            properties.getExchangeChannelCode(),
            sellerChannel,
            buyerChannel,
            "U"
        );
        return inboundMessageService.handle(
            headerCodec.assemble(header, body.getBytes(StandardCharsets.UTF_8))
        );
    }

    /**
     * 修改未成交对话报价（默认遵循自动应答策略）。
     */
    public InboundResult modifyDialogueQuote(
        String quoteId,
        BigDecimal buyAmount,
        Integer tenorDays,
        BigDecimal tradeRate,
        BigDecimal secondTradeRate,
        String settlementMode,
        boolean senderIsBuyer
    ) {
        return modifyDialogueQuote(
            quoteId,
            buyAmount,
            tenorDays,
            tradeRate,
            secondTradeRate,
            settlementMode,
            senderIsBuyer,
            true
        );
    }

    /**
     * 修改未成交对话报价（QuoteOp=1，支持卖方或买方修改并重新转发；autoRespond=false 时等待对手方手工应答或再次还盘）。
     */
    public InboundResult modifyDialogueQuote(
        String quoteId,
        BigDecimal buyAmount,
        Integer tenorDays,
        BigDecimal tradeRate,
        BigDecimal secondTradeRate,
        String settlementMode,
        boolean senderIsBuyer,
        boolean autoRespond
    ) {
        TradeQuoteRecord existing = tradeMapper.findQuoteByQuoteId(quoteId);
        if (existing == null) {
            throw new BusinessValidationException("TRADE_QUOTE_NOT_FOUND", "对话报价不存在：" + quoteId);
        }
        MessageRecord application = messageMapper.findById(existing.getApplicationMessageInstanceId());
        if (application == null) {
            throw new BusinessValidationException("TRADE_QUOTE_NOT_FOUND", "原报价报文不存在");
        }
        String type = defaultText(existing.getBusinessType(), "BT01");
        List<TradeBillRecord> bills = tradeFamilyMapper.findTradeBills("DIALOGUE_QUOTE", existing.getId());
        if (bills.isEmpty()) {
            bills = tradeFamilyMapper.findTradeBills("QUOTE", existing.getId());
        }
        if (bills.isEmpty()) {
            TradeBillRecord fallback = new TradeBillRecord();
            fallback.setPackageNo(existing.getPackageNo());
            fallback.setSubrange(existing.getSubrange());
            fallback.setFaceAmount(existing.getSumAmount());
            fallback.setStandardAmount(existing.getStandardAmount());
            fallback.setDueDate(existing.getDueDate());
            fallback.setMaturityDate(existing.getMaturityDate() == null
                ? existing.getDueDate() : existing.getMaturityDate());
            bills = new ArrayList<TradeBillRecord>();
            bills.add(fallback);
        }

        BigDecimal rate1 = tradeRate != null ? tradeRate : existing.getTradeRate();
        BigDecimal rate2 = secondTradeRate != null
            ? secondTradeRate
            : (existing.getSecondTradeRate() != null ? existing.getSecondTradeRate() : rate1);
        LocalDate setDate = existing.getSettlementDate() != null
            ? existing.getSettlementDate() : businessDateProvider.currentDate();
        int days = tenorDays != null && tenorDays > 0
            ? tenorDays : (existing.getTenorDays() == null ? 7 : existing.getTenorDays());

        TradeQuoteRecord updated = copyQuoteForModification(existing);
        updated.setTradeRate(rate1);
        if ("BT03".equals(type)) {
            updated.setSecondTradeRate(rate2);
        }
        if (settlementMode != null && !settlementMode.trim().isEmpty()) {
            updated.setSettlementMode(settlementMode.trim());
        }
        recalculateQuoteAmounts(updated, bills, type, setDate, days, buyAmount, rate1, rate2);

        String senderBranch = senderIsBuyer ? updated.getBuyerBranch() : updated.getSellerBranch();
        String receiverBranch = senderIsBuyer ? updated.getSellerBranch() : updated.getBuyerBranch();
        String senderChannel = resolveChannel(senderBranch);
        String receiverChannel = resolveChannel(receiverBranch);
        String origMsgId = senderIsBuyer && existing.getForwardMessageId() != null
            ? existing.getForwardMessageId()
            : application.getMessageId();
        LocalDateTime origCreatedAt = application.getMessageCreatedAt();
        String msgId = nextMsgId(senderChannel, senderBranch);
        LocalDateTime now = LocalDateTime.now(clock);
        String messageCode = "BT02".equals(type)
            ? "CES.004.002" : ("BT03".equals(type) ? "CES.007.002" : "CES.001.002");
        String body;
        if ("BT02".equals(type)) {
            body = simulatorXmlWriter.ces004(msgId, now, origMsgId, origCreatedAt, updated, "1", bills, senderIsBuyer);
        } else if ("BT03".equals(type)) {
            body = simulatorXmlWriter.ces007(msgId, now, origMsgId, origCreatedAt, updated, "1", bills, senderIsBuyer);
        } else {
            body = simulatorXmlWriter.ces001(msgId, now, origMsgId, origCreatedAt, updated, "1", bills, senderIsBuyer);
        }
        if (!autoRespond) {
            body = injectExtension(body, "SimulatorAutoRespond", "0");
        }
        TransportHeader header = headerFactory.outgoing(
            messageCode,
            msgId,
            senderChannel,
            properties.getExchangeChannelCode(),
            senderChannel,
            receiverChannel,
            "U"
        );
        return inboundMessageService.handle(
            headerCodec.assemble(header, body.getBytes(StandardCharsets.UTF_8))
        );
    }

    /**
     * 人工应答待处理对话报价（支持 BT01/BT02/BT03，生成 CES.011.002 入站）。
     */
    public InboundResult respondDialogueQuote(String quoteId, boolean accepted) {
        TradeQuoteRecord quote = tradeMapper.findQuoteByQuoteId(quoteId);
        if (quote == null) {
            throw new BusinessValidationException("TRADE_QUOTE_NOT_FOUND", "对话报价不存在：" + quoteId);
        }
        MessageRecord application = messageMapper.findById(quote.getApplicationMessageInstanceId());
        if (application == null) {
            throw new BusinessValidationException("TRADE_QUOTE_NOT_FOUND", "原报价报文不存在");
        }
        boolean buyerWasLastSender = quote.getLastSenderBranch() != null
            && quote.getLastSenderBranch().equals(quote.getBuyerBranch())
            && !quote.getSellerBranch().equals(quote.getBuyerBranch());
        String responderBranch = buyerWasLastSender ? quote.getSellerBranch() : quote.getBuyerBranch();
        String responderUser = supportService.resolveActiveTrader(responderBranch);
        String responderChannel = resolveChannel(responderBranch);
        String counterpartyChannel = resolveChannel(
            buyerWasLastSender ? quote.getBuyerBranch() : quote.getSellerBranch()
        );
        String originalMsgId = defaultText(quote.getForwardMessageId(), application.getMessageId());
        String msgId = nextMsgId(responderChannel, responderBranch);
        String body = simulatorXmlWriter.ces011(
            msgId,
            LocalDateTime.now(clock),
            originalMsgId,
            application.getMessageCreatedAt(),
            quote.getQuoteId(),
            quote.getBusinessType(),
            responderBranch,
            responderUser,
            accepted
        );
        TransportHeader header = headerFactory.outgoing(
            "CES.011.002",
            msgId,
            responderChannel,
            properties.getExchangeChannelCode(),
            counterpartyChannel,
            responderChannel,
            "U"
        );
        return inboundMessageService.handle(
            headerCodec.assemble(header, body.getBytes(StandardCharsets.UTF_8))
        );
    }

    /**
     * 兼容旧签名的意向询价发起入口。
     */
    public InboundResult initiateInquiry(
        String businessType,
        String tradeDirection,
        String packageNo,
        BigDecimal amount,
        BigDecimal tradeRate,
        BigDecimal secondTradeRate,
        String selectType,
        String packSeq,
        String notes
    ) {
        return initiateInquiry(
            businessType,
            tradeDirection,
            null,
            packageNo,
            amount,
            tradeRate,
            secondTradeRate,
            "1",
            null,
            null,
            "BT01".equals(defaultText(businessType, "BT01")) ? "TM000" : "TM001",
            "BT01".equals(defaultText(businessType, "BT01")) ? "TM360" : "TM007",
            selectType,
            packSeq,
            notes
        );
    }

    /**
     * 发起意向询价（支持 BT01 CES.013、BT02 CES.015、BT03 CES.017）。
     */
    public InboundResult initiateInquiry(
        String businessType,
        String tradeDirection,
        Long billId,
        String packageNo,
        BigDecimal amount,
        BigDecimal tradeRate,
        BigDecimal secondTradeRate,
        String sendRange,
        String sendUsers,
        String billType,
        String minTenorCode,
        String maxTenorCode,
        String selectType,
        String packSeq,
        String notes
    ) {
        String type = defaultText(businessType, "BT01");
        BillRecord bill = (billId != null || (packageNo != null && !packageNo.trim().isEmpty()))
            ? requireBill(billId, packageNo) : null;
        String branch = bill == null
            ? properties.getParticipantA().getParticipantCode()
            : resolveParticipantCode(bill.getCurrentHolderParticipantCode());
        rejectPbocForNonRediscount(branch);
        String channel = resolveChannel(branch);
        String activeUser = supportService.resolveActiveTrader(branch);
        String dir = defaultText(
            tradeDirection,
            "BT01".equals(type) ? "TDD02" : "CRD02"
        );
        String resolvedSendRange = defaultText(sendRange, "1");
        String resolvedSendUsers = "0".equals(resolvedSendRange)
            ? defaultText(sendUsers, supportService.resolveActiveTrader(
                properties.getParticipantB().getParticipantCode()))
            : null;
        BigDecimal sumAmt = amount != null && amount.signum() > 0
            ? amount
            : (bill == null
                ? new BigDecimal("10.00")
                : bill.getFaceAmount()
                    .divide(new BigDecimal("10000"), 2, RoundingMode.HALF_UP)
                    .max(new BigDecimal("0.01")));
        BigDecimal rate1 = tradeRate == null ? new BigDecimal("0.022000") : tradeRate;

        TradeInquiryRecord inquiry = new TradeInquiryRecord();
        inquiry.setReqTime(businessDateProvider.currentDate());
        inquiry.setQuoteOperation("0");
        inquiry.setBusinessType(type);
        inquiry.setTradeDirection(dir);
        inquiry.setSendRange(resolvedSendRange);
        inquiry.setSendUsers(resolvedSendUsers);
        inquiry.setInitiatorBranch(branch);
        inquiry.setInitiatorUser(activeUser);
        inquiry.setBillType(defaultText(billType, bill == null ? "AC01" : bill.getBillType()));
        inquiry.setMediaCode("ME02");
        inquiry.setSumAmount(sumAmt);
        inquiry.setBuyAmount("BT02".equals(type) ? sumAmt : null);
        inquiry.setMinTenorCode(defaultText(
            minTenorCode,
            "BT01".equals(type) ? "TM000" : "TM001"
        ));
        inquiry.setMaxTenorCode(defaultText(
            maxTenorCode,
            "BT01".equals(type) ? "TM360" : "TM007"
        ));
        inquiry.setTradeRate(rate1);
        inquiry.setSecondTradeRate("BT03".equals(type)
            ? (secondTradeRate == null ? rate1 : secondTradeRate) : null);
        inquiry.setYieldRate("BT03".equals(type) ? rate1 : null);
        inquiry.setSelectType("BT02".equals(type) ? defaultText(selectType, "CSM01") : null);
        inquiry.setPackSeq("BT02".equals(type) && "CSM02".equals(selectType) ? packSeq : null);
        inquiry.setNotes(notes);

        List<TradeBillRecord> addBills = new ArrayList<TradeBillRecord>();
        if (bill != null) {
            TradeBillRecord item = new TradeBillRecord();
            item.setPackageNo(bill.getPackageNo());
            item.setSubrange(formatBillSubrange(bill));
            item.setFaceAmount(bill.getFaceAmount());
            item.setStandardAmount(bill.getStandardAmount());
            item.setIssueDate(bill.getIssueDate());
            item.setDueDate(bill.getDueDate());
            item.setMaturityDate(settlementSupportService.rollToBusinessDay(bill.getDueDate()));
            addBills.add(item);
        }

        String messageCode = "BT02".equals(type)
            ? "CES.015.002" : ("BT03".equals(type) ? "CES.017.002" : "CES.013.002");
        String msgId = nextMsgId(channel, branch);
        String body = tradeFamilyXmlWriter.inquiry(
            msgId,
            LocalDateTime.now(clock),
            null,
            null,
            inquiry,
            addBills,
            Collections.<TradeBillRecord>emptyList()
        );
        TransportHeader header = headerFactory.outgoing(
            messageCode,
            msgId,
            channel,
            properties.getExchangeChannelCode(),
            channel,
            properties.getParticipantB().getChannelCode(),
            "U"
        );
        return inboundMessageService.handle(
            headerCodec.assemble(header, body.getBytes(StandardCharsets.UTF_8))
        );
    }

    /**
     * 修改已发送的意向询价（QuoteOp=1，递增 ModTimes，不可变字段保持原值）。
     */
    public InboundResult modifyInquiry(
        String reqId,
        BigDecimal amount,
        BigDecimal tradeRate,
        BigDecimal secondTradeRate,
        String notes
    ) {
        TradeInquiryRecord existing = tradeFamilyMapper.findInquiryByReqId(reqId);
        if (existing == null) {
            throw new BusinessValidationException("INQUIRY_NOT_FOUND", "意向询价单不存在：" + reqId);
        }
        String channel = resolveChannel(existing.getInitiatorBranch());
        TradeInquiryRecord modified = new TradeInquiryRecord();
        modified.setReqId(existing.getReqId());
        modified.setReqTime(existing.getReqTime() == null
            ? businessDateProvider.currentDate() : existing.getReqTime());
        modified.setQuoteOperation("1");
        modified.setModificationCount((existing.getModificationCount() == null
            ? 0 : existing.getModificationCount()) + 1);
        modified.setBusinessType(existing.getBusinessType());
        modified.setTradeDirection(existing.getTradeDirection());
        modified.setSendRange(existing.getSendRange());
        modified.setInitiatorBranch(existing.getInitiatorBranch());
        modified.setInitiatorUser(existing.getInitiatorUser());
        modified.setBillType(existing.getBillType());
        modified.setMediaCode(existing.getMediaCode());
        BigDecimal newAmt = amount != null && amount.signum() > 0 ? amount : existing.getSumAmount();
        modified.setSumAmount(newAmt);
        modified.setBuyAmount("BT02".equals(existing.getBusinessType()) ? newAmt : null);
        modified.setMinTenorCode(existing.getMinTenorCode());
        modified.setMaxTenorCode(existing.getMaxTenorCode());
        BigDecimal rate1 = tradeRate != null ? tradeRate : existing.getTradeRate();
        modified.setTradeRate(rate1);
        if ("BT03".equals(existing.getBusinessType())) {
            modified.setSecondTradeRate(secondTradeRate != null
                ? secondTradeRate : existing.getSecondTradeRate());
            modified.setYieldRate(rate1);
        }
        modified.setSelectType(existing.getSelectType());
        modified.setPackSeq(existing.getPackSeq());
        modified.setNotes(notes != null ? notes : existing.getNotes());

        String type = existing.getBusinessType();
        String messageCode = "BT02".equals(type)
            ? "CES.015.002" : ("BT03".equals(type) ? "CES.017.002" : "CES.013.002");
        String msgId = nextMsgId(channel, existing.getInitiatorBranch());
        String body = tradeFamilyXmlWriter.inquiry(
            msgId,
            LocalDateTime.now(clock),
            null,
            null,
            modified,
            Collections.<TradeBillRecord>emptyList(),
            Collections.<TradeBillRecord>emptyList()
        );
        TransportHeader header = headerFactory.outgoing(
            messageCode,
            msgId,
            channel,
            properties.getExchangeChannelCode(),
            channel,
            properties.getParticipantB().getChannelCode(),
            "U"
        );
        return inboundMessageService.handle(
            headerCodec.assemble(header, body.getBytes(StandardCharsets.UTF_8))
        );
    }

    /**
     * 撤销意向询价（支持 BT01/BT02/BT03，生成 CES.019.002 入站）。
     */
    public InboundResult cancelInquiry(String reqId, String notes) {
        TradeInquiryRecord inquiry = tradeFamilyMapper.findInquiryByReqId(reqId);
        if (inquiry == null) {
            throw new BusinessValidationException("INQUIRY_NOT_FOUND", "意向询价单不存在：" + reqId);
        }
        String channel = resolveChannel(inquiry.getInitiatorBranch());
        String msgId = nextMsgId(channel, inquiry.getInitiatorBranch());
        String body = tradeFamilyXmlWriter.inquiryCancel(
            msgId,
            LocalDateTime.now(clock),
            inquiry,
            defaultText(notes, "询价方撤销意向询价")
        );
        TransportHeader header = headerFactory.outgoing(
            "CES.019.002",
            msgId,
            channel,
            properties.getExchangeChannelCode(),
            channel,
            properties.getExchangeChannelCode(),
            "U"
        );
        return inboundMessageService.handle(
            headerCodec.assemble(header, body.getBytes(StandardCharsets.UTF_8))
        );
    }

    /**
     * 发起转贴现点击成交报价（CES.028.002，支持 TDD02 卖出与 TDD01 买入，参数全部透传）。
     */
    public InboundResult initiateClickQuote(
        String tradeDirection,
        Long billId,
        String packageNo,
        BigDecimal sumAmount,
        BigDecimal tradeRate,
        String settlementMode,
        String settlementSpeed,
        String tradeScope,
        boolean partialDeal,
        BigDecimal minimumBillAmount,
        boolean autoRespond,
        boolean sameParticipant,
        String initiatorBranch
    ) {
        return initiateClickQuote(
            tradeDirection,
            billId,
            packageNo,
            sumAmount,
            tradeRate,
            settlementMode,
            settlementSpeed,
            tradeScope,
            partialDeal,
            minimumBillAmount,
            autoRespond,
            sameParticipant,
            initiatorBranch,
            null
        );
    }

    /**
     * 发起转贴现点击成交报价（CES.028.002，支持 TDD02 卖出与 TDD01 买入，参数全部透传）。
     */
    public InboundResult initiateClickQuote(
        String tradeDirection,
        Long billId,
        String packageNo,
        BigDecimal sumAmount,
        BigDecimal tradeRate,
        String settlementMode,
        String settlementSpeed,
        String tradeScope,
        boolean partialDeal,
        BigDecimal minimumBillAmount,
        boolean autoRespond,
        boolean sameParticipant,
        String initiatorBranch,
        String billType
    ) {
        String dir = defaultText(tradeDirection, "TDD02");
        boolean isSell = "TDD02".equals(dir);
        LocalDate today = businessDateProvider.currentDate();
        String speed = defaultText(settlementSpeed, "CS00");
        LocalDate setDate = "CS01".equals(speed)
            ? settlementSupportService.rollToBusinessDay(today.plusDays(1)) : today;
        String scope = defaultText(tradeScope, "TS03");
        String resolvedSetMode = defaultText(
            settlementMode,
            "TS02".equals(scope) ? "ST02" : "ST01"
        );
        BigDecimal rate = tradeRate == null ? new BigDecimal("0.022000") : tradeRate;

        String branch;
        List<TradeBillRecord> bills = new ArrayList<TradeBillRecord>();
        TradeClickQuoteRecord quote = new TradeClickQuoteRecord();
        quote.setBusinessType("BT01");
        quote.setTradeDirection(dir);
        quote.setAnonymousFlag("0");
        quote.setTradeScope(scope);
        quote.setMediaCode("ME02");
        quote.setTradeRate(rate);
        quote.setPartialDeal(partialDeal ? "1" : "0");
        quote.setQuoteTime("23:00:00");
        quote.setLatestSettlementTime("23:59:00");
        quote.setSettlementSpeed(speed);
        quote.setSettlementDate(setDate);
        quote.setSettlementMode(resolvedSetMode);
        quote.setClearType("CT01");

        if (isSell) {
            BillRecord bill = requireBill(billId, packageNo);
            branch = resolveParticipantCode(bill.getCurrentHolderParticipantCode());
            LocalDate matDate = settlementSupportService.rollToBusinessDay(bill.getDueDate());
            int tenorDays = Math.max(1, (int) ChronoUnit.DAYS.between(setDate, matDate));
            BigDecimal payInt = computeInterest(bill.getFaceAmount(), rate, tenorDays);
            BigDecimal setAmt = bill.getFaceAmount().subtract(payInt);
            BigDecimal yieldRate = supportService.computeYieldRate(
                bill.getFaceAmount(), setAmt, tenorDays, rate
            );
            quote.setBillType(bill.getBillType());
            quote.setSumAmount(bill.getFaceAmount());
            quote.setDraftNumber(1);
            quote.setPayInterest(payInt);
            quote.setSettlementAmount(setAmt);
            quote.setTenorAverageDays(tenorDays);
            quote.setYieldRate(yieldRate);

            TradeBillRecord item = new TradeBillRecord();
            item.setPackageNo(bill.getPackageNo());
            item.setSubrange(formatBillSubrange(bill));
            item.setFaceAmount(bill.getFaceAmount());
            item.setStandardAmount(bill.getStandardAmount());
            item.setDueDate(bill.getDueDate());
            item.setMaturityDate(matDate);
            item.setTenorDays(tenorDays);
            item.setPayInterest(payInt);
            item.setSettlementAmount(setAmt);
            bills.add(item);
        } else {
            branch = defaultText(initiatorBranch, properties.getParticipantA().getParticipantCode());
            quote.setBillType(defaultText(billType, "AC01"));
            quote.setPaymentConfirmation("0");
            quote.setTenorDaysBegin(1);
            quote.setTenorDaysEnd(366);
            quote.setDueDateBegin(today);
            quote.setDueDateEnd(today.plusYears(2));
            quote.setSumAmount(sumAmount == null || sumAmount.signum() <= 0
                ? new BigDecimal("100000.00") : sumAmount);
            quote.setMinimumBillAmount(minimumBillAmount == null || minimumBillAmount.signum() <= 0
                ? new BigDecimal("1.00") : minimumBillAmount);
        }

        rejectPbocForNonRediscount(branch);
        String channel = resolveChannel(branch);
        String activeUser = supportService.resolveActiveTrader(branch);
        quote.setInitiatorBranch(branch);
        quote.setInitiatorUser(activeUser);

        String msgId = nextMsgId(channel, branch);
        String body = tradeFamilyXmlWriter.clickQuote(msgId, LocalDateTime.now(clock), quote, bills);
        if (!autoRespond) {
            body = injectExtension(body, "SimulatorAutoRespond", "0");
        }
        String targetChannel = sameParticipant
            ? channel
            : properties.getParticipantB().getChannelCode();
        TransportHeader header = headerFactory.outgoing(
            "CES.028.002",
            msgId,
            channel,
            properties.getExchangeChannelCode(),
            channel,
            targetChannel,
            "U"
        );
        return inboundMessageService.handle(
            headerCodec.assemble(header, body.getBytes(StandardCharsets.UTF_8))
        );
    }

    /**
     * 人工发送点击成交应答（CES.030.002），支持买入应答卖方挂单或卖方提票应答买方挂单。
     */
    public InboundResult respondClickQuote(
        String quoteId,
        String responderBranch,
        Long billId,
        String packageNo
    ) {
        TradeClickQuoteRecord quote = tradeFamilyMapper.findClickQuoteByQuoteId(quoteId);
        if (quote == null) {
            throw new BusinessValidationException("CLICK_QUOTE_NOT_FOUND", "点击成交报价不存在：" + quoteId);
        }
        String resolvedResponder = defaultText(
            responderBranch,
            properties.getParticipantB().getParticipantCode().equals(quote.getInitiatorBranch())
                ? properties.getParticipantA().getParticipantCode()
                : properties.getParticipantB().getParticipantCode()
        );
        rejectPbocForNonRediscount(resolvedResponder);
        String responderUser = supportService.resolveActiveTrader(resolvedResponder);
        String responderChannel = resolveChannel(resolvedResponder);
        LocalDate setDate = quote.getSettlementDate() == null
            ? businessDateProvider.currentDate() : quote.getSettlementDate();
        BigDecimal rate = quote.getTradeRate() == null
            ? new BigDecimal("0.020000") : quote.getTradeRate();

        List<TradeBillRecord> selectedBills = new ArrayList<TradeBillRecord>();
        if ("TDD02".equals(quote.getTradeDirection())) {
            List<TradeBillRecord> active = tradeFamilyMapper.findTradeBills("CLICK_QUOTE", quote.getId());
            for (TradeBillRecord item : active) {
                if (!"ACTIVE".equals(item.getInstrumentStatus())) {
                    continue;
                }
                if (packageNo != null && !packageNo.trim().isEmpty()
                    && !packageNo.trim().equals(item.getPackageNo())) {
                    continue;
                }
                selectedBills.add(item);
            }
            if (selectedBills.isEmpty()) {
                throw new BusinessValidationException("CLICK_QUOTE_NO_BILLS", "报价单无可用标的票据");
            }
        } else {
            BillRecord bill = requireBill(billId, packageNo);
            resolvedResponder = resolveParticipantCode(bill.getCurrentHolderParticipantCode());
            rejectPbocForNonRediscount(resolvedResponder);
            responderUser = supportService.resolveActiveTrader(resolvedResponder);
            responderChannel = resolveChannel(resolvedResponder);
            LocalDate matDate = settlementSupportService.rollToBusinessDay(bill.getDueDate());
            int tenorDays = Math.max(1, (int) ChronoUnit.DAYS.between(setDate, matDate));
            BigDecimal payInt = computeInterest(bill.getFaceAmount(), rate, tenorDays);
            TradeBillRecord item = new TradeBillRecord();
            item.setPackageNo(bill.getPackageNo());
            item.setSubrange(formatBillSubrange(bill));
            item.setFaceAmount(bill.getFaceAmount());
            item.setStandardAmount(bill.getStandardAmount());
            item.setDueDate(bill.getDueDate());
            item.setMaturityDate(matDate);
            item.setTenorDays(tenorDays);
            item.setPayInterest(payInt);
            item.setSettlementAmount(bill.getFaceAmount().subtract(payInt));
            selectedBills.add(item);
        }

        BigDecimal totalSum = BigDecimal.ZERO;
        BigDecimal totalPayInt = BigDecimal.ZERO;
        BigDecimal totalSetAmt = BigDecimal.ZERO;
        BigDecimal weightedDays = BigDecimal.ZERO;
        for (TradeBillRecord item : selectedBills) {
            BigDecimal face = item.getFaceAmount();
            int days = item.getTenorDays() == null || item.getTenorDays() <= 0 ? 1 : item.getTenorDays();
            BigDecimal payInt = item.getPayInterest() != null
                ? item.getPayInterest() : computeInterest(face, rate, days);
            BigDecimal setAmt = item.getSettlementAmount() != null
                ? item.getSettlementAmount() : face.subtract(payInt);
            item.setTenorDays(days);
            item.setPayInterest(payInt);
            item.setSettlementAmount(setAmt);
            totalSum = totalSum.add(face);
            totalPayInt = totalPayInt.add(payInt);
            totalSetAmt = totalSetAmt.add(setAmt);
            weightedDays = weightedDays.add(face.multiply(BigDecimal.valueOf(days)));
        }
        int avgTenor = totalSum.signum() > 0
            ? Math.max(1, weightedDays.divide(totalSum, 0, RoundingMode.HALF_UP).intValue()) : 1;
        BigDecimal yieldRate = supportService.computeYieldRate(totalSum, totalSetAmt, avgTenor, rate);

        String msgId = nextMsgId(responderChannel, resolvedResponder);
        String body = tradeFamilyXmlWriter.clickResponse(
            msgId,
            LocalDateTime.now(clock),
            quote,
            resolvedResponder,
            responderUser,
            null,
            selectedBills,
            totalSum,
            totalPayInt,
            totalSetAmt,
            avgTenor,
            yieldRate,
            false
        );
        TransportHeader header = headerFactory.outgoing(
            "CES.030.002",
            msgId,
            responderChannel,
            properties.getExchangeChannelCode(),
            resolveChannel(quote.getInitiatorBranch()),
            responderChannel,
            "U"
        );
        return inboundMessageService.handle(
            headerCodec.assemble(header, body.getBytes(StandardCharsets.UTF_8))
        );
    }

    /**
     * 撤销转贴现点击成交报价（CES.031.002），使用原报价发起机构及对应渠道发送。
     */
    public InboundResult cancelClickQuote(String quoteId) {
        TradeClickQuoteRecord quote = tradeFamilyMapper.findClickQuoteByQuoteId(quoteId);
        if (quote == null) {
            throw new BusinessValidationException("CLICK_QUOTE_NOT_FOUND", "点击成交报价不存在：" + quoteId);
        }
        String channel = resolveChannel(quote.getInitiatorBranch());
        String msgId = nextMsgId(channel, quote.getInitiatorBranch());
        String body = tradeFamilyXmlWriter.clickCancel(msgId, LocalDateTime.now(clock), quote);
        TransportHeader header = headerFactory.outgoing(
            "CES.031.002",
            msgId,
            channel,
            properties.getExchangeChannelCode(),
            channel,
            properties.getExchangeChannelCode(),
            "U"
        );
        return inboundMessageService.handle(
            headerCodec.assemble(header, body.getBytes(StandardCharsets.UTF_8))
        );
    }

    /**
     * 发起质押式回购匿名点击报价（CES.033.002），支持参数化方向、金额、期限、利率与承兑信用等级。
     */
    public InboundResult initiateAnonymousQuote(
        String initiatorBranch,
        String tradeDirection,
        BigDecimal buyAmount,
        String tenorCode,
        Integer tenorDays,
        BigDecimal tradeRate,
        String billType,
        String acceptType,
        String settlementSpeed,
        boolean autoMatch,
        boolean sameParticipant
    ) {
        return initiateAnonymousQuote(
            initiatorBranch,
            tradeDirection,
            buyAmount,
            tenorCode,
            tenorDays,
            tradeRate,
            billType,
            acceptType,
            acceptType,
            settlementSpeed,
            autoMatch,
            sameParticipant
        );
    }

    /**
     * 发起质押式回购匿名点击报价（CES.033.002），支持参数化方向、金额、期限、利率、票据种类、承兑行/贴现行类型。
     */
    public InboundResult initiateAnonymousQuote(
        String initiatorBranch,
        String tradeDirection,
        BigDecimal buyAmount,
        String tenorCode,
        Integer tenorDays,
        BigDecimal tradeRate,
        String billType,
        String acceptType,
        String acceptingBranchType,
        String settlementSpeed,
        boolean autoMatch,
        boolean sameParticipant
    ) {
        String branch = defaultText(initiatorBranch, properties.getParticipantA().getParticipantCode());
        rejectPbocForNonRediscount(branch);
        String channel = resolveChannel(branch);
        String activeUser = supportService.resolveActiveTrader(branch);
        String dir = defaultText(tradeDirection, "CRD02");
        String resolvedTenorCode = defaultText(tenorCode, "TM007");
        int requestedDays = tenorDays != null && tenorDays > 0
            ? tenorDays : parseTenorCodeDays(resolvedTenorCode);
        String speed = "CS00";
        LocalDate today = businessDateProvider.currentDate();
        LocalDate firstDate = today;
        LocalDate secondDate = settlementSupportService.rollToBusinessDay(
            firstDate.plusDays(requestedDays)
        );
        int actualDays = Math.max(1, (int) ChronoUnit.DAYS.between(firstDate, secondDate));
        BigDecimal amount = buyAmount == null || buyAmount.signum() <= 0
            ? new BigDecimal("100000.00") : buyAmount;
        BigDecimal rate = tradeRate == null ? new BigDecimal("0.020000") : tradeRate;

        TradeAnonymousQuoteRecord quote = new TradeAnonymousQuoteRecord();
        quote.setBusinessType("BT02");
        quote.setTradeDirection(dir);
        quote.setInitiatorBranch(branch);
        quote.setInitiatorUser(activeUser);
        quote.setBillType(defaultText(billType, "AC01"));
        quote.setMediaCode("ME02");
        quote.setTradeRate(rate);
        quote.setBuyAmount(amount);
        quote.setTenorDays(actualDays);
        quote.setTenorCode(resolvedTenorCode);
        quote.setFirstSettlementDate(firstDate);
        quote.setSecondSettlementDate(secondDate);
        quote.setSettlementSpeed(speed);
        quote.setSettlementMode("ST01");
        quote.setClearType("CT01");
        String resolvedAccept = defaultText(acceptType, "202");
        String resolvedAcptbh = defaultText(acceptingBranchType, resolvedAccept);
        quote.setAcceptType(resolvedAccept);
        quote.setAcceptingBranchType(resolvedAcptbh);

        String msgId = nextMsgId(channel, branch);
        String body = tradeFamilyXmlWriter.anonymousQuote(msgId, LocalDateTime.now(clock), quote);
        if (!autoMatch) {
            body = injectExtension(body, "SimulatorAutoMatch", "0");
        }
        String targetChannel = sameParticipant
            ? channel
            : properties.getParticipantB().getChannelCode();
        TransportHeader header = headerFactory.outgoing(
            "CES.033.002",
            msgId,
            channel,
            properties.getExchangeChannelCode(),
            channel,
            targetChannel,
            "U"
        );
        return inboundMessageService.handle(
            headerCodec.assemble(header, body.getBytes(StandardCharsets.UTF_8))
        );
    }

    /**
     * 匿名点击匹配成功后由正回购方提交标的票据（CES.035.002），支持按 billId 精准定位拆包票。
     */
    public InboundResult submitAnonymousBills(
        String quoteId,
        Long billId,
        String packageNo
    ) {
        TradeAnonymousQuoteRecord quote = tradeFamilyMapper.findAnonymousQuoteByQuoteId(quoteId);
        if (quote == null) {
            throw new BusinessValidationException("ANONYMOUS_QUOTE_NOT_FOUND", "匿名点击报价不存在：" + quoteId);
        }
        BillRecord bill = requireBill(billId, packageNo);
        TradeDealRecord deal = quote.getDealId() == null
            ? null : tradeFamilyMapper.findDealByDealId(quote.getDealId());
        String sellerBranch = deal != null && deal.getSellerBranch() != null
            ? deal.getSellerBranch()
            : ("CRD02".equals(quote.getTradeDirection())
                ? quote.getInitiatorBranch() : quote.getMatchedBranch());
        rejectPbocForNonRediscount(sellerBranch);
        String sellerUser = deal != null && deal.getSellerUser() != null
            ? deal.getSellerUser()
            : supportService.resolveActiveTrader(sellerBranch);
        String sellerChannel = resolveChannel(sellerBranch);

        TradeBillRecord billItem = new TradeBillRecord();
        billItem.setPackageNo(bill.getPackageNo());
        billItem.setSubrange(formatBillSubrange(bill));
        billItem.setFaceAmount(bill.getFaceAmount());
        billItem.setStandardAmount(bill.getStandardAmount());
        billItem.setDueDate(bill.getDueDate());
        billItem.setMaturityDate(settlementSupportService.rollToBusinessDay(bill.getDueDate()));

        String msgId = nextMsgId(sellerChannel, sellerBranch);
        String body = tradeFamilyXmlWriter.anonymousBills(
            msgId,
            LocalDateTime.now(clock),
            null,
            null,
            quote,
            Collections.singletonList(billItem),
            sellerBranch,
            sellerUser
        );
        TransportHeader header = headerFactory.outgoing(
            "CES.035.002",
            msgId,
            sellerChannel,
            properties.getExchangeChannelCode(),
            sellerChannel,
            properties.getExchangeChannelCode(),
            "U"
        );
        return inboundMessageService.handle(
            headerCodec.assemble(header, body.getBytes(StandardCharsets.UTF_8))
        );
    }

    /**
     * 撤销未匹配的匿名点击报价（CES.036.002），使用原报价发起机构与渠道发送。
     */
    public InboundResult cancelAnonymousQuote(String quoteId) {
        TradeAnonymousQuoteRecord quote = tradeFamilyMapper.findAnonymousQuoteByQuoteId(quoteId);
        if (quote == null) {
            throw new BusinessValidationException("ANONYMOUS_QUOTE_NOT_FOUND", "匿名点击报价不存在：" + quoteId);
        }
        String channel = resolveChannel(quote.getInitiatorBranch());
        String msgId = nextMsgId(channel, quote.getInitiatorBranch());
        String body = tradeFamilyXmlWriter.anonymousCancel(msgId, LocalDateTime.now(clock), quote);
        TransportHeader header = headerFactory.outgoing(
            "CES.036.002",
            msgId,
            channel,
            properties.getExchangeChannelCode(),
            channel,
            properties.getExchangeChannelCode(),
            "U"
        );
        return inboundMessageService.handle(
            headerCodec.assemble(header, body.getBytes(StandardCharsets.UTF_8))
        );
    }

    private void rejectPbocForNonRediscount(String... participantCodes) {
        if (participantCodes == null) {
            return;
        }
        for (String code : participantCodes) {
            if (code == null || code.trim().isEmpty()) {
                continue;
            }
            if (properties.isPbocParticipant(code) || properties.isPbocChannel(code)) {
                throw new BusinessValidationException(
                    "PBOC_REDISCOUNT_ONLY",
                    "中国人民银行再贴现专用内部渠道（"
                        + properties.getPbocParticipantCode()
                        + "）仅限办理再贴现业务，不得参与转贴现或回购交易"
                );
            }
        }
    }

    private TradeQuoteRecord copyQuoteForModification(TradeQuoteRecord source) {
        TradeQuoteRecord copy = new TradeQuoteRecord();
        copy.setQuoteId(source.getQuoteId());
        copy.setBusinessType(source.getBusinessType());
        copy.setTradeDirection(source.getTradeDirection());
        copy.setSellerBranch(source.getSellerBranch());
        copy.setSellerUser(source.getSellerUser());
        copy.setSellerProductId(source.getSellerProductId());
        copy.setBuyerBranch(source.getBuyerBranch());
        copy.setBuyerUser(source.getBuyerUser());
        copy.setBuyerProductId(source.getBuyerProductId());
        copy.setPackageNo(source.getPackageNo());
        copy.setSubrange(source.getSubrange());
        copy.setBillType(source.getBillType());
        copy.setMediaCode(source.getMediaCode());
        copy.setDraftNumber(source.getDraftNumber());
        copy.setSumAmount(source.getSumAmount());
        copy.setBuyAmount(source.getBuyAmount());
        copy.setStandardAmount(source.getStandardAmount());
        copy.setTenorDays(source.getTenorDays());
        copy.setPartialDeal(source.getPartialDeal());
        copy.setQuoteTime(source.getQuoteTime());
        copy.setSettlementSpeed(source.getSettlementSpeed());
        copy.setClearType(source.getClearType());
        copy.setLatestSettlementTime(source.getLatestSettlementTime());
        copy.setSettlementMode(source.getSettlementMode());
        copy.setSettlementDate(source.getSettlementDate());
        copy.setSecondSettlementDate(source.getSecondSettlementDate());
        copy.setDueDate(source.getDueDate());
        copy.setMaturityDate(source.getMaturityDate());
        copy.setSelectType(source.getSelectType());
        copy.setPackSeq(source.getPackSeq());
        return copy;
    }

    private void recalculateQuoteAmounts(
        TradeQuoteRecord quote,
        List<TradeBillRecord> bills,
        String type,
        LocalDate setDate,
        int days,
        BigDecimal buyAmount,
        BigDecimal rate1,
        BigDecimal rate2
    ) {
        BigDecimal sumAmt = quote.getSumAmount();
        if ("BT01".equals(type)) {
            BigDecimal totalPay = BigDecimal.ZERO;
            BigDecimal totalSet = BigDecimal.ZERO;
            BigDecimal weighted = BigDecimal.ZERO;
            for (TradeBillRecord item : bills) {
                LocalDate mat = item.getMaturityDate() != null ? item.getMaturityDate() : item.getDueDate();
                int d = Math.max(1, (int) ChronoUnit.DAYS.between(setDate, mat));
                BigDecimal pi = computeInterest(item.getFaceAmount(), rate1, d);
                BigDecimal sa = item.getFaceAmount().subtract(pi);
                item.setTenorDays(d);
                item.setPayInterest(pi);
                item.setSettlementAmount(sa);
                totalPay = totalPay.add(pi);
                totalSet = totalSet.add(sa);
                weighted = weighted.add(item.getFaceAmount().multiply(BigDecimal.valueOf(d)));
            }
            int avgDays = sumAmt.signum() > 0
                ? Math.max(1, weighted.divide(sumAmt, 0, RoundingMode.HALF_UP).intValue()) : 1;
            quote.setTenorDays(avgDays);
            quote.setPayInterest(totalPay);
            quote.setSettlementAmount(totalSet);
            quote.setYieldRate(supportService.computeYieldRate(sumAmt, totalSet, avgDays, rate1));
            return;
        }
        LocalDate secondDate = settlementSupportService.rollToBusinessDay(setDate.plusDays(days));
        int actualDays = Math.max(1, (int) ChronoUnit.DAYS.between(setDate, secondDate));
        quote.setTenorDays(actualDays);
        quote.setSecondSettlementDate(secondDate);
        if ("BT02".equals(type)) {
            BigDecimal effectiveBuy = buyAmount != null && buyAmount.signum() > 0
                ? buyAmount : (quote.getBuyAmount() != null ? quote.getBuyAmount() : sumAmt);
            quote.setBuyAmount(effectiveBuy);
            BigDecimal pi = computeInterest(effectiveBuy, rate1, actualDays);
            BigDecimal sa = effectiveBuy.subtract(pi);
            quote.setPayInterest(pi);
            quote.setSettlementAmount(sa);
            quote.setSecondSettlementAmount(effectiveBuy);
            quote.setYieldRate(supportService.computeYieldRate(effectiveBuy, sa, actualDays, rate1));
            allocatePledgeRepoBills(bills, sumAmt, effectiveBuy, pi, sa);
            return;
        }
        BigDecimal totalPay1 = BigDecimal.ZERO;
        BigDecimal totalSet1 = BigDecimal.ZERO;
        BigDecimal totalPay2 = BigDecimal.ZERO;
        BigDecimal totalSet2 = BigDecimal.ZERO;
        for (TradeBillRecord item : bills) {
            LocalDate mat = item.getMaturityDate() != null ? item.getMaturityDate() : item.getDueDate();
            int t1 = Math.max(1, (int) ChronoUnit.DAYS.between(setDate, mat));
            int t2 = Math.max(1, (int) ChronoUnit.DAYS.between(secondDate, mat));
            BigDecimal p1 = computeInterest(item.getFaceAmount(), rate1, t1);
            BigDecimal s1 = item.getFaceAmount().subtract(p1);
            BigDecimal p2 = computeInterest(item.getFaceAmount(), rate2, t2);
            BigDecimal s2 = item.getFaceAmount().subtract(p2);
            item.setTenorDays(t1);
            item.setSecondTenorDays(t2);
            item.setPayInterest(p1);
            item.setSettlementAmount(s1);
            item.setSecondPayInterest(p2);
            item.setSecondSettlementAmount(s2);
            totalPay1 = totalPay1.add(p1);
            totalSet1 = totalSet1.add(s1);
            totalPay2 = totalPay2.add(p2);
            totalSet2 = totalSet2.add(s2);
        }
        quote.setPayInterest(totalPay1);
        quote.setSettlementAmount(totalSet1);
        quote.setSecondPayInterest(totalPay2);
        quote.setSecondSettlementAmount(totalSet2);
        quote.setYieldRate(supportService.computeYieldRate(totalSet2, totalSet1, actualDays, rate1));
    }

    private void allocatePledgeRepoBills(
        List<TradeBillRecord> bills,
        BigDecimal sumAmt,
        BigDecimal totalBuyAmt,
        BigDecimal totalPayInt,
        BigDecimal totalSetAmt
    ) {
        if (bills.isEmpty()) {
            return;
        }
        int tailIdx = 0;
        String maxKey = "";
        BigDecimal allocatedBuy = BigDecimal.ZERO;
        BigDecimal allocatedPay = BigDecimal.ZERO;
        for (int i = 0; i < bills.size(); i++) {
            TradeBillRecord item = bills.get(i);
            String key = (item.getPackageNo() == null ? "" : item.getPackageNo())
                + "|" + (item.getSubrange() == null ? "" : item.getSubrange());
            if (key.compareTo(maxKey) >= 0) {
                maxKey = key;
                tailIdx = i;
            }
        }
        for (int i = 0; i < bills.size(); i++) {
            if (i == tailIdx) {
                continue;
            }
            TradeBillRecord item = bills.get(i);
            BigDecimal ratioFace = item.getFaceAmount() == null ? BigDecimal.ZERO : item.getFaceAmount();
            BigDecimal bBuy = sumAmt.signum() > 0
                ? totalBuyAmt.multiply(ratioFace).divide(sumAmt, 2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
            BigDecimal bPay = sumAmt.signum() > 0
                ? totalPayInt.multiply(ratioFace).divide(sumAmt, 2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
            item.setSecondSettlementAmount(bBuy);
            item.setPayInterest(bPay);
            item.setSettlementAmount(bBuy.subtract(bPay));
            allocatedBuy = allocatedBuy.add(bBuy);
            allocatedPay = allocatedPay.add(bPay);
        }
        TradeBillRecord tail = bills.get(tailIdx);
        BigDecimal tailBuy = totalBuyAmt.subtract(allocatedBuy);
        BigDecimal tailPay = totalPayInt.subtract(allocatedPay);
        tail.setSecondSettlementAmount(tailBuy);
        tail.setPayInterest(tailPay);
        tail.setSettlementAmount(tailBuy.subtract(tailPay));
    }

    private BigDecimal computeInterest(BigDecimal base, BigDecimal rate, int days) {
        if (base == null || rate == null || days <= 0) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        BigDecimal value = base.multiply(rate)
            .multiply(BigDecimal.valueOf(days))
            .divide(YEAR_DAYS, 2, RoundingMode.HALF_UP);
        return value.compareTo(base) >= 0
            ? base.subtract(new BigDecimal("0.01")).max(BigDecimal.ZERO)
            : value;
    }

    private String injectExtension(String xml, String name, String value) {
        String marker = "</MainBody>";
        int idx = xml.lastIndexOf(marker);
        if (idx < 0) {
            return xml;
        }
        return xml.substring(0, idx)
            + "<ExtInfs><ExtInf><Name>" + name + "</Name><Value>" + value + "</Value></ExtInf></ExtInfs>"
            + xml.substring(idx);
    }

    private int parseTenorCodeDays(String code) {
        if (code != null && code.startsWith("TM") && code.length() == 5) {
            try {
                int parsed = Integer.parseInt(code.substring(2));
                if (parsed > 0) {
                    return parsed;
                }
            } catch (NumberFormatException ignored) {
                return 7;
            }
        }
        return 7;
    }

    private BillRecord requireBill(Long billId, String packageNo) {
        BillRecord bill = billId != null
            ? businessMapper.findBillById(billId)
            : businessMapper.findBillByPackageNo(packageNo);
        if (bill == null) {
            throw new BusinessValidationException(
                "BILL_NOT_FOUND",
                "票据包不存在：" + (billId != null ? ("id=" + billId) : packageNo)
            );
        }
        return bill;
    }

    private String resolveParticipantCode(String code) {
        if (code != null && code.matches("\\d{9}")) {
            return code;
        }
        return properties.getParticipantA().getParticipantCode();
    }

    private String resolveChannel(String participantCode) {
        String channel = supportService.channelForParticipant(participantCode);
        if (channel != null && channel.length() == 6) {
            return channel;
        }
        return properties.getParticipantA().getChannelCode();
    }

    private String nextMsgId(String channelCode, String participantCode) {
        if (properties.getParticipantA().getChannelCode().equals(channelCode)) {
            return messageIdService.nextParticipantAMessageId();
        }
        if (properties.getParticipantB().getChannelCode().equals(channelCode)) {
            return messageIdService.nextVirtualBMessageId();
        }
        return messageIdService.nextChannelMessageId(channelCode, participantCode);
    }

    private String defaultText(String value, String fallback) {
        return value == null || value.trim().isEmpty() ? fallback : value.trim();
    }

    private String formatBillSubrange(BillRecord bill) {
        if (bill.getRangeStartNo() == null || bill.getRangeEndNo() == null) {
            return "0";
        }
        return String.format("%012d,%012d", bill.getRangeStartNo(), bill.getRangeEndNo());
    }
}
