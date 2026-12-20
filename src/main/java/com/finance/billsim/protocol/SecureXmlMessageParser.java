package com.finance.billsim.protocol;

import com.finance.billsim.domain.PublicControlExtensionInfo;
import com.finance.billsim.domain.TradeBillDetail;
import java.io.ByteArrayInputStream;
import java.io.StringWriter;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import org.springframework.stereotype.Component;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * 禁用外部实体后解析 XML 并建立统一业务 DTO。
 *
 * <p><b>职责契约：</b>协议边界：字段解析和生成必须服从 191 字节传输头、方向 XSD、XML 安全限制和字段基数；本类不得绕过统一入站校验直接调用业务处理器。
 * <p><b>结构说明：</b>协议处理入口/辅助操作包括 `parse`；格式错误必须转换为统一协议异常。
 * <p><b>关键不变量：</b>长度、摘要、XSD、命名空间和外部实体限制必须先于业务字段使用。
 */
@Component
public class SecureXmlMessageParser {

    /**
     * 校验 XML 报文字节首部：禁止 UTF-8 BOM、禁止首位空白字符，且必须以
     * {@code <?xml version="1.0" encoding="UTF-8"?>} 开始。
     *
     * <p>失败语义：不满足概述分册 2.1/2.5.2 约束时抛出 {@code XML_*} 协议异常。
     *
     * @param body 待校验的 XML 报文正文字节。
     */
    public void validateProlog(byte[] body) {
        XmlDeclarations.validateProlog(body);
    }

    /**
     * 在禁用 DTD、外部实体和外部 Schema 的解析器中读取 XML，建立供 XSD 后的业务层使用的 ParsedXmlMessage。方法同时提取报文标识、参与角色、金额、子票区间、付款和交易字段；容器、根节点或类型错误会转换为协议异常。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * <p>失败语义：长度、摘要、XSD 或 XML 安全错误会抛出 ProtocolException。
     *
     * @param body 待解析或组装的 XML/报文正文字节。
     *
     * @return 返回 `ParsedXmlMessage` 类型的处理结果。
     */
    public ParsedXmlMessage parse(byte[] body) {
        validateProlog(body);
        try {
            // 所有安全开关必须在解析前设置，禁止 DTD、外部实体和外部 Schema。
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            factory.setNamespaceAware(false);

            Document document = factory.newDocumentBuilder()
                .parse(new ByteArrayInputStream(body));
            Element root = document.getDocumentElement();
            if (!"Document".equals(root.getTagName())) {
                throw new ProtocolException("XML_ROOT_INVALID", "XML 根节点必须为 Document");
            }
            Element mainBody = firstElement(root, "MainBody");
            if (mainBody == null) {
                throw new ProtocolException("XML_MAIN_BODY_MISSING", "缺少 MainBody");
            }

            ParsedXmlMessage result = new ParsedXmlMessage();
            result.setMessageId(text(mainBody, "MsgId", "Id"));
            result.setMessageCreatedAt(dateTime(text(mainBody, "MsgId", "CreDtTm")));
            result.setOriginalMessageId(optionalText(mainBody, "OrgnlMsgId", "Id"));
            result.setOriginalMessageCreatedAt(dateTime(optionalText(mainBody, "OrgnlMsgId", "CreDtTm")));
            result.setMbrId(optionalText(mainBody, "MbrId"));
            result.setMbrPk(optionalText(mainBody, "MbrPk"));
            result.setQueryInitiatorChannelCode(
                optionalText(mainBody, "Qryr", "MbrId")
            );
            result.setQueryInitiatorParticipantCode(
                optionalText(mainBody, "Qryr", "BrId")
            );
            result.setQueryResponderChannelCode(
                optionalText(mainBody, "Rspnr", "MbrId")
            );
            result.setQueryResponderParticipantCode(
                optionalText(mainBody, "Rspnr", "BrId")
            );
            result.setQueryDate(date(optionalText(mainBody, "BizQryInf", "QryDt")));
            result.setQueryId(optionalText(mainBody, "BizQryInf", "QryId"));
            result.setQueryContent(
                optionalText(mainBody, "BizQryInf", "Cnts")
            );
            result.setReplyDate(
                date(optionalText(mainBody, "BizRspnInf", "RspnDt"))
            );
            result.setReplyId(optionalText(mainBody, "BizRspnInf", "RspnId"));
            result.setReplyContent(
                optionalText(mainBody, "BizRspnInf", "Cnts")
            );
            result.setFreeFormatSenderChannelCode(
                optionalText(mainBody, "Sndr", "MbrId")
            );
            result.setFreeFormatSenderParticipantCode(
                optionalText(mainBody, "Sndr", "BrId")
            );
            result.setFreeFormatReceiverChannelCode(
                optionalText(mainBody, "Rcvr", "MbrId")
            );
            result.setFreeFormatReceiverParticipantCode(
                optionalText(mainBody, "Rcvr", "RvBrId")
            );
            result.setFreeFormatContent(
                optionalText(mainBody, "MsgCnts", "Cnts")
            );
            result.setFreeFormatAttachment(
                optionalText(mainBody, "MsgCnts", "Att")
            );
            result.setFreeFormatFileSuffix(
                optionalText(mainBody, "MsgCnts", "FileSuffix")
            );
            result.setProcessingResultCode(
                optionalText(mainBody, "BizCtrlInf", "PrcCd")
            );
            result.setActionType(optionalText(mainBody, "ActnTp", "TpMk"));
            result.setProcessMessage(
                optionalText(mainBody, "BizCtrlInf", "PrcMsg")
            );
            result.setCertificateChangeType(
                optionalText(mainBody, "CertNtfctnInf", "ChngTp")
            );
            // CCM013 的签名节点位于 Document 下、MainBody 之外，必须从根节点读取。
            result.setParticipantSignature(
                optionalText(root, "PtcptSgntr")
            );
            result.setExchangeSignature(
                optionalText(root, "CdesSgntr")
            );
            Element signatureMark = firstChild(mainBody, "SgntrMk");
            if (signatureMark != null) {
                result.setProxySignatureCode(
                    optionalText(signatureMark, "PrxySgntr")
                );
                result.setEnterpriseSignature(
                    optionalText(signatureMark, "PtcptSgntr")
                );
            }
            result.setSystemDate(
                date(optionalText(mainBody, "SysStsInf", "SysDt"))
            );
            result.setSystemStatus(
                optionalText(mainBody, "SysStsInf", "CurSysSts")
            );
            result.setMainBodyXml(innerXml(mainBody));

            // 报文族共享若干参与者容器；不存在的容器不会写入角色映射。
            applyParticipant(result, ParticipantRole.ENDORSER, mainBody, "BedInf");
            applyParticipant(result, ParticipantRole.ENDORSEE, mainBody, "BBedInf");
            applyParticipant(result, ParticipantRole.DRAWER, mainBody, "DwrInf");
            applyParticipant(result, ParticipantRole.ACCEPTOR, mainBody, "AcptPsnInf");
            applyParticipant(result, ParticipantRole.PAYEE, mainBody, "PyeeInf");
            applyParticipant(
                result,
                ParticipantRole.GUARANTEED_PARTY,
                mainBody,
                "WrntInf"
            );
            applyParticipant(result, ParticipantRole.GUARANTOR, mainBody, "GrntInf");
            applyParticipant(result, ParticipantRole.PLEDGOR, mainBody, "PlgorInf");
            applyParticipant(result, ParticipantRole.PLEDGEE, mainBody, "PlgePsnInf");
            applyParticipant(
                result,
                ParticipantRole.DISCOUNT_APPLICANT,
                mainBody,
                "DsctOutInf"
            );
            applyParticipant(
                result,
                ParticipantRole.DISCOUNT_INVESTOR,
                mainBody,
                "DsctInInf"
            );
            applyParticipant(
                result,
                ParticipantRole.CREDIT_ENHANCER,
                mainBody,
                "CdtPsnInf"
            );
            applyParticipant(
                result,
                ParticipantRole.ENHANCED_PARTY,
                mainBody,
                "BCdtPsnInf"
            );
            applyParticipant(
                result,
                ParticipantRole.PAYMENT_APPLICANT,
                mainBody,
                "PstPsnInf"
            );
            applyParticipant(result, ParticipantRole.PAYMENT_PAYER, mainBody, "PayInf");
            applyParticipant(
                result,
                ParticipantRole.PAYMENT_RECEIVER,
                mainBody,
                "RcvInf"
            );
            applyParticipant(
                result,
                ParticipantRole.RECOURSER,
                mainBody,
                "RecerInf"
            );
            applyParticipant(
                result,
                ParticipantRole.RECOURSEE,
                mainBody,
                "RecorInf"
            );
            applyParticipant(
                result,
                ParticipantRole.MAINTAINER,
                mainBody,
                "MaintInf"
            );
            applyParticipant(
                result,
                ParticipantRole.APPLICANT,
                mainBody,
                "MaintInf"
            );
            applyParticipant(
                result,
                ParticipantRole.APPLICANT,
                mainBody,
                "ApplyInf"
            );
            applyParticipant(
                result,
                ParticipantRole.APPLICANT,
                mainBody,
                "AplPsnInf"
            );

            Element draft = firstChild(mainBody, "DraftBasicInf");
            if (draft != null) {
                result.setPackageNo(text(draft, "CdNo"));
                result.setSubrange(text(draft, "CdRange"));
                result.setPackageAmount(decimal(text(draft, "CdAmt")));
                result.setStandardAmount(decimal(text(draft, "StdAmt")));
            }

            Element business = firstChild(mainBody, "BusiInf");
            if (business != null) {
                result.setBusinessDate(date(text(business, "Dt")));
                result.setBusinessCategory(text(business, "BusiCategory"));
                result.setNotes(optionalText(business, "Note"));
                result.setTransferabilityMark(text(business, "BnedMtmrkInf", "BnedMtmrk"));
                result.setSplitFlag(text(business, "CdSplit"));
                result.setUnconditionalCommitmentMark(text(business, "UcondlConsgnmtMrk"));
                result.setCreditAmount(decimal(text(business, "CdtAmt")));
                String registrationType = optionalText(business, "RgtType");
                result.setRegistrationType(
                    registrationType == null
                        ? optionalText(business, "RgstType")
                        : registrationType
                );
                result.setFreezeDate(date(optionalText(business, "StpRlvDt")));
                result.setDiscountRate(decimal(optionalText(business, "DsctRt")));
                result.setDiscountInterest(decimal(optionalText(business, "DsctInt")));
                result.setRedemptionOpenDate(date(optionalText(business, "DsctBBOpenDt")));
                result.setRedemptionDueDate(date(optionalText(business, "DsctBBDueDt")));
                result.setRedemptionRate(decimal(optionalText(business, "DsctBBRt")));
                result.setRedemptionInterest(decimal(optionalText(business, "DsctBBInt")));
            }

            Element draftInfo = firstChild(mainBody, "DraftInf");
            if (draftInfo != null) {
                result.setMediaCode(text(draftInfo, "CdMedia"));
                result.setBillType(text(draftInfo, "CdType"));
                result.setBillSource(text(draftInfo, "CdSource"));
                result.setIssueDate(date(text(draftInfo, "IssDt")));
                result.setDueDate(date(text(draftInfo, "DueDt")));
            }

            Element tradeRegistration = firstChild(mainBody, "RgstInf");
            if (tradeRegistration != null) {
                result.setTradeRegistrationDate(
                    date(optionalText(tradeRegistration, "RgstDt"))
                );
                result.setTradeRegistrationType(
                    optionalText(tradeRegistration, "RgstType")
                );
                result.setTradeAmount(
                    decimal(optionalText(tradeRegistration, "TraAmt"))
                );
                result.setTradeMode(
                    optionalText(tradeRegistration, "TraMod")
                );
            }
            Element tradeDraft = firstChild(mainBody, "DraftBasicInf");
            if (tradeDraft != null) {
                result.setTradeBillBehavior(optionalText(tradeDraft, "BillBeh"));
                result.setTradeBillBehaviorSeq(
                    optionalText(tradeDraft, "BillBehSeq")
                );
            }
            Element registrant = firstChild(mainBody, "RgstPsnInf");
            if (registrant != null) {
                result.setTradeRegistrant(parseParticipant(registrant));
            }
            Element buyer = firstChild(mainBody, "SlfInf");
            if (buyer != null) {
                result.setTradeBuyer(parseParticipant(buyer));
            }
            Element seller = firstChild(mainBody, "CpInf");
            if (seller != null) {
                result.setTradeSeller(parseParticipant(seller));
            }
            Element queryParty = firstChild(mainBody, "QryPsnInf");
            if (queryParty != null) {
                result.setTradeQueryParty(parseParticipant(queryParty));
            }
            Element busiQry = firstChild(mainBody, "BusiQry");
            if (busiQry != null) {
                result.setBillQueryType(optionalText(busiQry, "QryType"));
                result.setBillQueryDate(date(optionalText(busiQry, "QryDt")));
            }
            result.setTradeContracts(parseTradeContracts(mainBody));
            result.setTradeInvoices(parseTradeInvoices(mainBody));
            result.setTradeOtherVouchers(parseTradeOtherVouchers(mainBody));
            result.setTradeVerified(optionalText(mainBody, "IsVeriFic"));
            result.setTradeNotes(optionalText(mainBody, "Notes"));

            result.setSignUpMark(text(mainBody, "SgnUpInf", "SgnUpMk"));
            result.setSignUpCode(optionalText(mainBody, "SgnUpInf", "SgnUpCode"));
            result.setSignUpNote(optionalText(mainBody, "SgnUpInf", "OtherInf"));
            result.setSignUpUnconditionalCommitmentMark(
                optionalText(mainBody, "SgnUpInf", "UcondlConsgnmtMrk")
            );
            result.setSignUpBatchNo(optionalText(mainBody, "SgnUpInf", "BtNo"));

            Element settlement = firstChild(mainBody, "SettleInf");
            if (settlement != null) {
                result.setSettlementMode(optionalText(settlement, "SetMode"));
                result.setClearingType(optionalText(settlement, "ClrTp"));
                result.setSettlementDate(date(optionalText(settlement, "SetDate")));
                result.setSettlementAmount(decimal(optionalText(settlement, "SetAmt")));
                Element paymentAccount = firstChild(settlement, "AcctInf");
                if (paymentAccount != null) {
                    result.setPaymentAccountName(optionalText(paymentAccount, "AcctName"));
                    result.setPaymentAccountNo(optionalText(paymentAccount, "AcctNo"));
                    result.setPaymentOpenBranchId(optionalText(paymentAccount, "BrId"));
                }
            }

            Element quote = firstChild(mainBody, "QuoteInf");
            if (quote != null) {
                result.setQuoteId(optionalText(quote, "QuoteId"));
                result.setQuoteOperation(optionalText(quote, "QuoteOp"));
                result.setTradeBusinessType(optionalText(quote, "BusiType"));
                result.setTradeDirection(optionalText(quote, "TrdDir"));
                result.setAnonymousFlag(optionalText(quote, "IsAno"));
                result.setTradeScope(optionalText(quote, "TrdScope"));
                result.setQuoteRelationId(optionalText(quote, "QuoteRelId"));
                result.setForwardNumber(optionalText(quote, "ForwardNum"));
                result.setTradeType(optionalText(quote, "TrdType"));
                result.setQuoteStatus(optionalText(quote, "QuoteSta"));
                result.setDealId(optionalText(quote, "DealId"));
                Integer quoteDraftNumber = integer(optionalText(quote, "DrftNm"));
                if (quoteDraftNumber != null) {
                    result.setDraftNumber(quoteDraftNumber);
                }
                BigDecimal quoteSumAmount = decimal(optionalText(quote, "SumAmt"));
                if (quoteSumAmount != null) {
                    result.setTradeSumAmount(quoteSumAmount);
                }
                BigDecimal quotePayInterest = decimal(optionalText(quote, "PayInt"));
                if (quotePayInterest != null) {
                    result.setPayInterest(quotePayInterest);
                }
                BigDecimal quoteSetAmount = decimal(optionalText(quote, "SetAmt"));
                if (quoteSetAmount != null) {
                    result.setTradeSetAmount(quoteSetAmount);
                }
                Integer quoteTenorAvg = integer(optionalText(quote, "TenorAvDays"));
                if (quoteTenorAvg != null) {
                    result.setTenorAverageDays(quoteTenorAvg);
                }
                BigDecimal quoteYieldRate = decimal(optionalText(quote, "YieldRate"));
                if (quoteYieldRate != null) {
                    result.setYieldRate(quoteYieldRate);
                }
            }
            Element inquiry = firstChild(mainBody, "IoiReqInf");
            if (inquiry != null) {
                result.setRequestId(optionalText(inquiry, "ReqId"));
                result.setRequestDate(date(optionalText(inquiry, "ReqTime")));
                result.setQuoteOperation(optionalText(inquiry, "QuoteOp"));
                result.setModificationCount(optionalText(inquiry, "ModTimes"));
                result.setTradeBusinessType(optionalText(inquiry, "BusiType"));
                result.setTradeDirection(optionalText(inquiry, "TrdDir"));
                result.setSendRange(optionalText(inquiry, "SendRange"));
                Element sendList = firstChild(inquiry, "SndList");
                if (sendList != null) {
                    NodeList users = sendList.getElementsByTagName("UserId");
                    List<String> values = new ArrayList<String>();
                    for (int index = 0; index < users.getLength(); index++) {
                        values.add(users.item(index).getTextContent().trim());
                    }
                    result.setSendUsers(values);
                }
            }
            Element self = firstChild(mainBody, "SlfInf");
            if (self != null) {
                result.setSelfBranch(text(self, "ReqBranch"));
                result.setSelfUser(text(self, "ReqUser"));
                result.setProductId(optionalText(self, "ProductId"));
            }
            Element requestParty = firstChild(mainBody, "ReqInf");
            if (requestParty != null) {
                result.setSelfBranch(text(requestParty, "BranchId"));
                result.setSelfUser(text(requestParty, "UserId"));
                result.setProductId(optionalText(requestParty, "ProductId"));
            }
            Element counterparty = firstChild(mainBody, "CpInf");
            if (counterparty != null) {
                result.setCounterpartyBranch(text(counterparty, "CpBranch"));
                result.setCounterpartyUser(text(counterparty, "CpUser"));
                result.setCounterpartyProductId(optionalText(counterparty, "CpProductId"));
            }
            Element quoteFacts = firstChild(mainBody, "QuoteFctInf");
            if (quoteFacts != null) {
                result.setTradeCdType(optionalText(quoteFacts, "CdType"));
                result.setTradeCdMedia(optionalText(quoteFacts, "CdMedia"));
                result.setDraftNumber(integer(optionalText(quoteFacts, "DrftNm")));
                result.setTradeSumAmount(decimal(optionalText(quoteFacts, "SumAmt")));
                result.setTradeTenorDays(integer(optionalText(quoteFacts, "TenorDays")));
                result.setPartialDeal(optionalText(quoteFacts, "SubDeal"));
                result.setQuoteTime(optionalText(quoteFacts, "QuoteTime"));
                result.setSettlementSpeed(optionalText(quoteFacts, "SetSpeed"));
                result.setTradeClearType(optionalText(quoteFacts, "ClrTp"));
                result.setLatestSetTime(optionalText(quoteFacts, "SetTime"));
                result.setTradeSetMode(optionalText(quoteFacts, "SetMode"));
                result.setTradeSetAmount(decimal(optionalText(quoteFacts, "SetAmt")));
                result.setTradeSetDate(date(optionalText(quoteFacts, "SetDate")));
                result.setTradeRate(decimal(optionalText(quoteFacts, "TrdRate")));
                result.setPayInterest(decimal(optionalText(quoteFacts, "PayInt")));
                result.setYieldRate(decimal(optionalText(quoteFacts, "YieldRate")));
                result.setMinimumTenorCode(optionalText(quoteFacts, "MinTenorDays"));
                result.setMaximumTenorCode(optionalText(quoteFacts, "MaxTenorDays"));
                if (result.getMinimumTenorCode() == null) {
                    result.setMinimumTenorCode(optionalText(quoteFacts, "TenorCode"));
                }
                result.setTradeCounterpartyType(optionalText(quoteFacts, "TradeCpType"));
                result.setAcceptType(optionalText(quoteFacts, "AcceptType"));
                result.setAcceptingBranchType(optionalText(quoteFacts, "AcptbhType"));
                result.setNotes(optionalText(quoteFacts, "Notes"));
                result.setPaymentConfirmation(optionalText(quoteFacts, "Paycfm"));
                result.setTenorDaysBegin(integer(optionalText(quoteFacts, "TenorDaysB")));
                result.setTenorDaysEnd(integer(optionalText(quoteFacts, "TenorDaysE")));
                result.setDueDateBegin(date(optionalText(quoteFacts, "DueDtB")));
                result.setDueDateEnd(date(optionalText(quoteFacts, "DueDtE")));
                result.setMinimumBillAmount(decimal(optionalText(quoteFacts, "MinCdAmt")));
                result.setTenorAverageDays(integer(optionalText(quoteFacts, "TenorAvDays")));
                result.setClearMode(optionalText(quoteFacts, "ClearMode"));
                result.setAcceptCode(optionalText(quoteFacts, "AcceptCode"));
                result.setAcceptingBranchCode(optionalText(quoteFacts, "AcptbhCode"));
                result.setCreditEnhancerType(optionalText(quoteFacts, "AddcrtType"));
                result.setCreditEnhancerCode(optionalText(quoteFacts, "AddcrtCode"));
                if (result.getTradeSumAmount() == null) {
                    result.setTradeSumAmount(decimal(optionalText(quoteFacts, "BuyAmt")));
                }
                result.setBuyAmount(decimal(optionalText(quoteFacts, "BuyAmt")));
                result.setSecondTradeRate(decimal(optionalText(quoteFacts, "TrdRate2")));
                result.setSecondPayInterest(decimal(optionalText(quoteFacts, "PayInt2")));
                result.setSelectType(optionalText(quoteFacts, "SelType"));
                result.setPackSeq(optionalText(quoteFacts, "PackSeq"));
                if (result.getSettlementDate() == null) {
                    result.setSettlementDate(date(optionalText(quoteFacts, "SetDate")));
                }
                result.setSecondSettlementDate(date(optionalText(quoteFacts, "SetDate2")));
                if (result.getSecondSettlementAmount() == null) {
                    result.setSecondSettlementAmount(
                        decimal(optionalText(quoteFacts, "SetAmt2"))
                    );
                }
            }
            Element inquiryFacts = firstChild(mainBody, "ReqFctInf");
            if (inquiryFacts != null) {
                result.setTradeCdType(optionalText(inquiryFacts, "CdType"));
                result.setTradeCdMedia(optionalText(inquiryFacts, "CdMedia"));
                result.setTradeSumAmount(decimal(optionalText(inquiryFacts, "SumAmt")));
                result.setBuyAmount(decimal(optionalText(inquiryFacts, "BuyAmt")));
                if (result.getTradeSumAmount() == null && result.getBuyAmount() != null) {
                    result.setTradeSumAmount(result.getBuyAmount());
                }
                result.setMinimumTenorCode(optionalText(inquiryFacts, "MinTenorDays"));
                result.setMaximumTenorCode(optionalText(inquiryFacts, "MaxTenorDays"));
                result.setTradeRate(decimal(optionalText(inquiryFacts, "TrdRate")));
                result.setSecondTradeRate(decimal(optionalText(inquiryFacts, "TrdRate2")));
                result.setYieldRate(decimal(optionalText(inquiryFacts, "YieldRate")));
                result.setTradeCounterpartyType(
                    optionalText(inquiryFacts, "TradeCpType")
                );
                result.setAcceptType(optionalText(inquiryFacts, "AcceptType"));
                result.setAcceptingBranchType(optionalText(inquiryFacts, "AcptbhType"));
                result.setSelectType(optionalText(inquiryFacts, "SelType"));
                result.setPackSeq(optionalText(inquiryFacts, "PackSeq"));
                result.setNotes(optionalText(inquiryFacts, "Notes"));
            }
            Element applyAppInf = firstChild(mainBody, "ApplyAppInf");
            if (applyAppInf != null) {
                result.setApplyId(optionalText(applyAppInf, "ApplyId"));
                result.setActType(optionalText(applyAppInf, "ActType"));
                result.setApplyRelId(optionalText(applyAppInf, "ApplyRelId"));
                result.setTradeBusinessType(optionalText(applyAppInf, "BusiType"));
            }
            Element rqBrInf = firstChild(mainBody, "RqBrInf");
            if (rqBrInf != null) {
                result.setSelfBranch(optionalText(rqBrInf, "RqBrId"));
                String rqUser = optionalText(rqBrInf, "UsrId");
                if (rqUser == null) {
                    rqUser = optionalText(rqBrInf, "RqUsrId");
                }
                result.setSelfUser(rqUser);
                result.setConfirmUserId(optionalText(rqBrInf, "ComfirmUsrId"));
                result.setVoidNote(optionalText(rqBrInf, "Note"));
            }
            Element cpBrInf = firstChild(mainBody, "CpBrInf");
            if (cpBrInf != null) {
                result.setCounterpartyBranch(optionalText(cpBrInf, "CpBrId"));
            }
            Element rqInf = firstChild(mainBody, "RqInf");
            if (rqInf != null) {
                result.setTradeCdType(optionalText(rqInf, "CdType"));
                result.setTradeCdMedia(optionalText(rqInf, "CdMedia"));
                result.setDraftNumber(integer(optionalText(rqInf, "DrftNm")));
                result.setTradeSumAmount(decimal(optionalText(rqInf, "SumAmt")));
                result.setBuyAmount(decimal(optionalText(rqInf, "BuyAmt")));
                result.setTradeTenorDays(integer(optionalText(rqInf, "TenorDays")));
                result.setSettlementSpeed(optionalText(rqInf, "SetSpeed"));
                result.setTradeClearType(optionalText(rqInf, "ClrTp"));
                result.setTradeSetMode(optionalText(rqInf, "SetMode"));
                result.setTradeSetAmount(decimal(optionalText(rqInf, "SetAmt")));
                result.setSecondSettlementAmount(decimal(optionalText(rqInf, "SetAmt2")));
                result.setTradeSetDate(date(optionalText(rqInf, "SetDate")));
                result.setSecondSettlementDate(date(optionalText(rqInf, "SetDate2")));
                result.setTradeRate(decimal(optionalText(rqInf, "TrdRate")));
                result.setPayInterest(decimal(optionalText(rqInf, "PayInt")));
            }
            Element response = firstChild(mainBody, "RecInf");
            if (response != null) {
                result.setResponseBranch(text(response, "RecBranch"));
                result.setResponseUser(text(response, "RecUser"));
                result.setResponseCommand(optionalText(response, "RecCmd"));
                result.setResponseProductId(optionalText(response, "RecProductId"));
            }
            Element cancellation = firstChild(mainBody, "CxlPropsr");
            if (cancellation != null) {
                result.setRequestId(optionalText(cancellation, "ReqId"));
                result.setQuoteId(optionalText(cancellation, "QuoteId"));
                result.setQuoteRelationId(optionalText(cancellation, "QuoteRelId"));
                result.setTradeBusinessType(optionalText(cancellation, "BusiType"));
                result.setTradeDirection(optionalText(cancellation, "TrdDir"));
                result.setTradeCdType(optionalText(cancellation, "CdType"));
                result.setTradeCdMedia(optionalText(cancellation, "CdMedia"));
                result.setMinimumTenorCode(optionalText(cancellation, "TenorCode"));
                String cancellationBranch = optionalText(cancellation, "BranchId");
                if (cancellationBranch == null) {
                    cancellationBranch = optionalText(cancellation, "ReqBranch");
                }
                result.setSelfBranch(cancellationBranch);
                String cancellationUser = optionalText(cancellation, "UserId");
                if (cancellationUser == null) {
                    cancellationUser = optionalText(cancellation, "ReqUser");
                }
                result.setSelfUser(cancellationUser);
                result.setProductId(optionalText(cancellation, "ProductId"));
                result.setNotes(optionalText(cancellation, "Notes"));
            }
            Element deal = firstChild(mainBody, "DealInf");
            if (deal != null) {
                result.setDealId(optionalText(deal, "DealId"));
                result.setTradeType(optionalText(deal, "TrdType"));
                result.setTradeBusinessType(optionalText(deal, "BusiType"));
                result.setTradeDirection(optionalText(deal, "TrdDir"));
                result.setDealStatus(optionalText(deal, "DealSta"));
            }
            Element billFacts = firstChild(mainBody, "BillInf");
            if (billFacts != null) {
                result.setTradeCdType(optionalText(billFacts, "CdType"));
                result.setTradeCdMedia(optionalText(billFacts, "CdMedia"));
                result.setAcceptType(optionalText(billFacts, "AcceptType"));
                result.setAcceptingBranchType(optionalText(billFacts, "AcptbhType"));
                result.setTradeSumAmount(decimal(optionalText(billFacts, "SumAmt")));
                result.setDraftNumber(integer(optionalText(billFacts, "DrftNm")));
            }

            List<TradeBillDetail> bills = parseBills(firstChild(mainBody, "Blist"));
            if (!bills.isEmpty()) {
                result.setTradeBills(bills);
                TradeBillDetail bill = bills.get(0);
                result.setPackageNo(bill.getPackageNo());
                result.setSubrange(bill.getSubrange());
                result.setPackageAmount(bill.getFaceAmount());
                result.setStandardAmount(bill.getStandardAmount());
                result.setTradeDueDate(bill.getDueDate());
                result.setMaturityDate(bill.getMaturityDate());
                if (result.getTradeTenorDays() == null) {
                    result.setTradeTenorDays(bill.getTenorDays());
                }
                if (result.getPayInterest() == null) {
                    result.setPayInterest(bill.getPayInterest());
                }
                if (result.getTradeSetAmount() == null) {
                    result.setTradeSetAmount(bill.getSettlementAmount());
                }
            }
            result.setAddBills(parseBills(firstChild(mainBody, "AddBlist")));
            result.setDeleteBills(parseBills(firstChild(mainBody, "DelBlist")));

            applyParticipant(result, ParticipantRole.SIGNER, mainBody, "SgnPsnInf");

            Map<String, String> extensions = new LinkedHashMap<String, String>();
            List<PublicControlExtensionInfo> freeFormatExtensions =
                new ArrayList<PublicControlExtensionInfo>();
            Element extensionRoot = firstChild(mainBody, "ExtInfs");
            if (extensionRoot != null) {
                NodeList extensionNodes = extensionRoot.getElementsByTagName("ExtInf");
                for (int index = 0; index < extensionNodes.getLength(); index++) {
                    Element extension = (Element) extensionNodes.item(index);
                    String name = text(extension, "Name");
                    String value = text(extension, "Value");
                    if (name != null) {
                        extensions.put(name, value);
                        // CCM008 转发必须保留扩展属性的原始顺序和重复项，不能只依赖去重 Map。
                        PublicControlExtensionInfo freeFormatExtension =
                            new PublicControlExtensionInfo();
                        freeFormatExtension.setName(name);
                        freeFormatExtension.setValue(value);
                        freeFormatExtensions.add(freeFormatExtension);
                    }
                }
            }
            result.setExtensions(extensions);
            result.setFreeFormatExtensions(freeFormatExtensions);
            return result;
        } catch (ProtocolException exception) {
            throw exception;
        } catch (Exception exception) {
            // 统一收敛 DOM、日期、数字等底层异常，避免不一致的运行时异常越过协议边界。
            throw new ProtocolException("XML_PARSE_FAILED", "XML 解析失败：" + exception.getMessage(), exception);
        }
    }

    /**
     * 从父节点子树中查找名称匹配的首个 XML 元素，没有匹配节点时返回空。
     *
     * <p>实现要点：调用 DOM 的子树查询取得首个同名节点，并通过元素数量判断是否返回空。
     *
     * @param parent 当前 XML 查找操作的父节点。
     * @param tagName 需要在 XML 中匹配的元素名称。
     *
     * @return 返回匹配的 DOM 元素；没有匹配节点时返回 `null`。
     */
    private Element firstElement(Element parent, String tagName) {
        NodeList nodes = parent.getElementsByTagName(tagName);
        return nodes.getLength() == 0 ? null : (Element) nodes.item(0);
    }

    /**
     * 只在父节点的直接子元素中查找名称匹配项，避免误取更深层同名节点。
     *
     * <p>实现要点：遍历直接子节点，仅匹配 Element 类型和指定标签名，避免跨层误命中。
     *
     * @param parent 当前 XML 查找操作的父节点。
     * @param tagName 需要在 XML 中匹配的元素名称。
     *
     * @return 返回匹配的 DOM 元素；没有匹配节点时返回 `null`。
     */
    private Element firstChild(Element parent, String tagName) {
        NodeList children = parent.getChildNodes();
        for (int index = 0; index < children.getLength(); index++) {
            Node child = children.item(index);
            if (child instanceof Element && tagName.equals(((Element) child).getTagName())) {
                return (Element) child;
            }
        }
        return null;
    }

    /**
     * 沿标签路径逐级读取 XML 文本，任一节点缺失时返回空，并对结果去除首尾空白。
     *
     * <p>实现要点：沿标签路径逐级下钻，任一节点缺失即返回空，最后读取文本并去除首尾空白。
     *
     * @param parent 当前 XML 查找操作的父节点。
     * @param path 从父节点向目标字段逐级查找的 XML 标签路径。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String text(Element parent, String... path) {
        if (parent == null) {
            return null;
        }
        Element current = parent;
        for (String tagName : path) {
            current = firstChild(current, tagName);
            if (current == null) {
                return null;
            }
        }
        String value = current.getTextContent();
        return value == null ? null : value.trim();
    }

    /**
     * 读取可选 XML 文本，并把空字符串规范化为 null，供可选业务字段使用。
     *
     * <p>实现要点：复用必输文本读取逻辑，再把空字符串统一转换为 null。
     *
     * @param parent 当前 XML 查找操作的父节点。
     * @param path 从父节点向目标字段逐级查找的 XML 标签路径。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String optionalText(Element parent, String... path) {
        String value = text(parent, path);
        return value == null || value.isEmpty() ? null : value;
    }

    /**
     * 解析一个参与者容器并写入对应业务角色。角色映射仅供统一主体门禁和路由使用，企业主体、直接参与者主体和账户标识仍分别保留，不能压缩成同一个字段。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param message 待处理或解析的报文对象。
     * @param role 报文参与者业务角色。
     * @param mainBody 已定位到报文根节点下的业务主体主节点。
     * @param elementName 需要从报文体中读取的参与者容器标签名。
     */
    private void applyParticipant(
        ParsedXmlMessage message,
        ParticipantRole role,
        Element mainBody,
        String elementName
    ) {
        Element participantElement = firstChild(mainBody, elementName);
        if (participantElement == null) {
            return;
        }
        ParticipantReference participant = parseParticipant(participantElement);
        message.setParticipant(role, participant);
        // 角色映射用于统一解析和准入校验，不改变原始主体字段结构。
        switch (role) {
            case ENDORSER:
                message.setEndorserChannelCode(participant.getChannelCode());
                message.setEndorserParticipantIdentifier(participant.getIdentifier());
                break;
            case ENDORSEE:
                message.setEndorseeChannelCode(participant.getChannelCode());
                message.setEndorseeParticipantIdentifier(participant.getIdentifier());
                break;
            case DRAWER:
                message.setDrawerChannelCode(participant.getChannelCode());
                message.setDrawerParticipantIdentifier(participant.getIdentifier());
                break;
            case ACCEPTOR:
                message.setAcceptorChannelCode(participant.getChannelCode());
                message.setAcceptorParticipantIdentifier(participant.getIdentifier());
                break;
            case PAYEE:
                message.setPayeeChannelCode(participant.getChannelCode());
                message.setPayeeParticipantIdentifier(participant.getIdentifier());
                break;
            case GUARANTEED_PARTY:
                message.setGuaranteedPartyChannelCode(participant.getChannelCode());
                message.setGuaranteedPartyParticipantIdentifier(participant.getIdentifier());
                break;
            case GUARANTOR:
                message.setGuarantorChannelCode(participant.getChannelCode());
                message.setGuarantorParticipantIdentifier(participant.getIdentifier());
                break;
            case PLEDGOR:
                message.setPledgorChannelCode(participant.getChannelCode());
                message.setPledgorParticipantIdentifier(participant.getIdentifier());
                break;
            case PLEDGEE:
                message.setPledgeeChannelCode(participant.getChannelCode());
                message.setPledgeeParticipantIdentifier(participant.getIdentifier());
                break;
            case DISCOUNT_APPLICANT:
                message.setDiscountApplicantChannelCode(participant.getChannelCode());
                message.setDiscountApplicantParticipantIdentifier(participant.getIdentifier());
                break;
            case DISCOUNT_INVESTOR:
                message.setDiscountInvestorChannelCode(participant.getChannelCode());
                message.setDiscountInvestorParticipantIdentifier(participant.getIdentifier());
                break;
            case CREDIT_ENHANCER:
                message.setCreditEnhancerChannelCode(participant.getChannelCode());
                message.setCreditEnhancerParticipantIdentifier(participant.getIdentifier());
                break;
            case ENHANCED_PARTY:
                message.setEnhancedPartyChannelCode(participant.getChannelCode());
                message.setEnhancedPartyParticipantIdentifier(participant.getIdentifier());
                break;
            case PAYMENT_APPLICANT:
                message.setPaymentApplicantChannelCode(participant.getChannelCode());
                message.setPaymentApplicantParticipantIdentifier(participant.getIdentifier());
                message.setPaymentApplicantSocCode(participant.getSocialCode());
                break;
            case PAYMENT_PAYER:
                message.setPaymentPayerChannelCode(participant.getChannelCode());
                message.setPaymentPayerParticipantIdentifier(participant.getIdentifier());
                message.setPaymentPayerSocCode(participant.getSocialCode());
                break;
            case PAYMENT_RECEIVER:
                message.setPaymentReceiverChannelCode(participant.getChannelCode());
                message.setPaymentReceiverParticipantIdentifier(participant.getIdentifier());
                message.setPaymentReceiverSocCode(participant.getSocialCode());
                break;
            case RECOURSER:
            case RECOURSEE:
            case MAINTAINER:
                break;
            case APPLICANT:
                message.setApplicantChannelCode(participant.getChannelCode());
                message.setApplicantParticipantIdentifier(participant.getIdentifier());
                message.setApplicantSocCode(participant.getSocialCode());
                break;
            case SIGNER:
                message.setSignerChannelCode(participant.getChannelCode());
                message.setSignerParticipantIdentifier(participant.getIdentifier());
                break;
            default:
                throw new IllegalStateException("未处理的参与者角色：" + role);
        }
    }

    /**
     * 读取参与者容器中的机构代码、主体标识和参与者类型，形成统一参与者引用。
     *
     * <p>实现要点：逐个读取参与者类型、机构代码和主体标识，并封装为统一参与者引用。
     *
     * @param participantElement 参与者element对象，类型为 `Element`，作为“parseParticipant”处理的输入。
     *
     * @return 返回 `ParticipantReference` 类型的处理结果。
     */
    private ParticipantReference parseParticipant(Element participantElement) {
        ParticipantReference result = new ParticipantReference();
        result.setChannelCode(optionalText(participantElement, "AppBrId"));

        Element direct = firstChild(participantElement, "DrtPtcptInf");
        if (direct != null) {
            String identifier = optionalText(direct, "PtcptId");
            result.setIdentificationType(
                ParticipantReference.IdentificationType.DIRECT_SUBJECT_IDENTIFIER
            );
            result.setDirectParticipantIdentifier(identifier);
            result.setIdentifier(identifier);
            return result;
        }

        Element indirect = firstChild(participantElement, "NoDrtPtcptInf");
        if (indirect == null) {
            return result;
        }
        result.setName(optionalText(indirect, "Name"));
        result.setSocialCode(optionalText(indirect, "SocCode"));
        result.setDistributionType(optionalText(indirect, "DistTp"));
        result.setTicketAccountNo(
            optionalText(indirect, "CdAcctInf", "Acct")
        );
        result.setBankAccountName(
            optionalText(indirect, "BrAcctInf", "AcctName")
        );
        result.setBankAccountNo(
            optionalText(indirect, "BrAcctInf", "Acct")
        );
        result.setBankOpenBranchId(
            optionalText(indirect, "BrAcctInf", "OpenBrId")
        );

        if ("DT01".equals(result.getDistributionType()) && result.getTicketAccountNo() != null) {
            result.setIdentificationType(
                ParticipantReference.IdentificationType.TICKET_ACCOUNT
            );
            result.setIdentifier(result.getTicketAccountNo());
        } else if ("DT02".equals(result.getDistributionType())
            && result.getBankAccountNo() != null) {
            result.setIdentificationType(
                ParticipantReference.IdentificationType.BANK_ACCOUNT
            );
            result.setIdentifier(result.getBankAccountNo());
        } else if (result.getSocialCode() != null) {
            result.setIdentificationType(
                ParticipantReference.IdentificationType.SOCIAL_CODE
            );
            result.setIdentifier(result.getSocialCode());
        } else if (result.getTicketAccountNo() != null) {
            result.setIdentificationType(
                ParticipantReference.IdentificationType.TICKET_ACCOUNT
            );
            result.setIdentifier(result.getTicketAccountNo());
        } else if (result.getBankAccountNo() != null) {
            result.setIdentificationType(
                ParticipantReference.IdentificationType.BANK_ACCOUNT
            );
            result.setIdentifier(result.getBankAccountNo());
        }
        return result;
    }

    /**
     * 把 XML 文本转换为`dateTime`；格式非法时抛出统一协议解析异常。
     *
     * <p>实现要点：空文本保持为空；非空文本按目标类型解析，格式错误转换为协议异常。
     *
     * @param value 待规范化、拼接或编码的输入值。
     *
     * @return 返回 `LocalDateTime` 类型的处理结果。
     */
    private LocalDateTime dateTime(String value) {
        return value == null || value.isEmpty() ? null : LocalDateTime.parse(value);
    }

    /**
     * 把 XML 文本转换为日期；格式非法时抛出统一协议解析异常。
     *
     * <p>实现要点：空文本保持为空；非空文本按目标类型解析，格式错误转换为协议异常。
     *
     * @param value 待规范化、拼接或编码的输入值。
     *
     * @return 返回 `LocalDate` 类型的处理结果。
     */
    private LocalDate date(String value) {
        return value == null || value.isEmpty() ? null : LocalDate.parse(value);
    }

    /**
     * 把 XML 文本转换为小数；格式非法时抛出统一协议解析异常。
     *
     * <p>实现要点：空文本保持为空；非空文本按目标类型解析，格式错误转换为协议异常。
     *
     * @param value 待规范化、拼接或编码的输入值。
     *
     * @return 返回按金融精度计算的金额。
     */
    private BigDecimal decimal(String value) {
        // 业务金额必须保留十进制文本精度，不能先经过 double 再转 BigDecimal。
        return value == null || value.isEmpty() ? null : new BigDecimal(value);
    }

    /**
     * 把 XML 文本转换为`integer`；格式非法时抛出统一协议解析异常。
     *
     * <p>实现要点：空文本保持为空；非空文本按目标类型解析，格式错误转换为协议异常。
     *
     * @param value 待规范化、拼接或编码的输入值。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    private Integer integer(String value) {
        return value == null || value.isEmpty() ? null : Integer.valueOf(value);
    }

    /**
     * 遍历票据列表节点，逐条解析交易票据字段并返回明细集合。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * @param list list对象，类型为 `Element`，作为“parseBills”处理的输入。
     *
     * @return 返回交易票据detail结果列表；空集合表示查询成功但无匹配记录。
     */
    private List<TradeBillDetail> parseBills(Element list) {
        List<TradeBillDetail> bills = new ArrayList<TradeBillDetail>();
        if (list == null) {
            return bills;
        }
        NodeList nodes = list.getChildNodes();
        for (int index = 0; index < nodes.getLength(); index++) {
            Node node = nodes.item(index);
            // 跳过空白文本和扩展节点，只处理协议定义的 Bill 明细。
            if (!(node instanceof Element) || !"Bill".equals(((Element) node).getTagName())) {
                continue;
            }
            Element bill = (Element) node;
            TradeBillDetail detail = new TradeBillDetail();
            detail.setPackageNo(optionalText(bill, "CdNo"));
            detail.setSubrange(optionalText(bill, "CdRange"));
            detail.setFaceAmount(decimal(optionalText(bill, "CdAmt")));
            detail.setStandardAmount(decimal(optionalText(bill, "StdAmt")));
            detail.setDueDate(date(optionalText(bill, "DueDt")));
            detail.setMaturityDate(date(optionalText(bill, "MatDt")));
            detail.setDiscountDate(date(optionalText(bill, "DsctDt")));
            detail.setIssueDate(date(optionalText(bill, "IssDt")));
            detail.setDrawerName(optionalText(bill, "DwrName"));
            detail.setAcceptorName(optionalText(bill, "PayName"));
            detail.setAcceptorServiceBranch(optionalText(bill, "AcptSvcrBrId"));
            detail.setDiscountBranch(optionalText(bill, "DsctBrId"));
            detail.setTenorDays(integer(optionalText(bill, "TenorDays")));
            detail.setSecondTenorDays(integer(optionalText(bill, "TenorDays2")));
            detail.setPayInterest(decimal(optionalText(bill, "PayInt")));
            detail.setSecondPayInterest(decimal(optionalText(bill, "PayInt2")));
            detail.setSettlementAmount(decimal(optionalText(bill, "SetAmt")));
            detail.setSecondSettlementAmount(decimal(optionalText(bill, "SetAmt2")));
            detail.setIsDiscount(optionalText(bill, "IsDiscount"));
            detail.setIsAllopatric(optionalText(bill, "IsAllopatric"));
            detail.setIsMeetPolicy(optionalText(bill, "IsMeetPolicy"));
            detail.setImgInfoJson(parseImageInfos(firstChild(bill, "ImgInfs")));
            bills.add(detail);
        }
        return bills;
    }

    /**
     * 解析再贴现票据的影像信息集合并序列化为简明 JSON 数组，用于台账留痕。
     *
     * <p>实现要点：按节点顺序提取影像类型与影像批次号，节点缺失时返回空。
     *
     * @param imgInfs 影像信息容器节点。
     * @return 影像信息 JSON 字符串；无影像时返回 {@code null}。
     */
    private String parseImageInfos(Element imgInfs) {
        if (imgInfs == null) {
            return null;
        }
        NodeList nodes = imgInfs.getElementsByTagName("ImgInf");
        if (nodes.getLength() == 0) {
            return null;
        }
        StringBuilder builder = new StringBuilder("[");
        int count = 0;
        for (int index = 0; index < nodes.getLength(); index++) {
            Element item = (Element) nodes.item(index);
            String imgType = optionalText(item, "ImgType");
            String imgBtNo = optionalText(item, "ImgBtNo");
            if (imgType == null && imgBtNo == null) {
                continue;
            }
            if (count > 0) {
                builder.append(",");
            }
            builder.append("{\"imgType\":\"")
                .append(imgType == null ? "" : imgType.replace("\"", ""))
                .append("\",\"imgBtNo\":\"")
                .append(imgBtNo == null ? "" : imgBtNo.replace("\"", ""))
                .append("\"}");
            count++;
        }
        builder.append("]");
        return count == 0 ? null : builder.toString();
    }

    /**
     * 解析 CIM.031.001 的合同/订单明细。
     *
     * <p>实现要点：按 ContInf 子节点顺序读取分类、贸易方式、编号、日期、金额
     * 和附件编号；缺失字段保持 null，由登记服务统一校验。
     *
     * @param mainBody 报文体根节点。
     * @return 返回合同/订单明细列表；没有节点时返回空列表。
     */
    private List<TradeContractInfo> parseTradeContracts(Element mainBody) {
        List<TradeContractInfo> contracts = new ArrayList<TradeContractInfo>();
        NodeList nodes = mainBody.getElementsByTagName("ContInf");
        for (int index = 0; index < nodes.getLength(); index++) {
            Element element = (Element) nodes.item(index);
            TradeContractInfo contract = new TradeContractInfo();
            contract.setContType(optionalText(element, "ContType"));
            contract.setContTradeMode(optionalText(element, "ContTraMod"));
            contract.setContNo(optionalText(element, "ContNo"));
            contract.setContDate(date(optionalText(element, "Dt")));
            contract.setContAmount(decimal(optionalText(element, "ContAmt")));
            contract.setAttachmentNos(
                attachmentNos(element, "AnxNos", "AnxNo")
            );
            contracts.add(contract);
        }
        return contracts;
    }

    /**
     * 解析 CIM.031.001 的发票明细。
     *
     * <p>实现要点：读取校验码、发票号码/代码、三类金额、开票日期、发票种类
     * 和附件编号。
     *
     * @param mainBody 报文体根节点。
     * @return 返回发票明细列表；没有节点时返回空列表。
     */
    private List<TradeInvoiceInfo> parseTradeInvoices(Element mainBody) {
        List<TradeInvoiceInfo> invoices = new ArrayList<TradeInvoiceInfo>();
        NodeList nodes = mainBody.getElementsByTagName("InvInf");
        for (int index = 0; index < nodes.getLength(); index++) {
            Element element = (Element) nodes.item(index);
            TradeInvoiceInfo invoice = new TradeInvoiceInfo();
            invoice.setCheckCode(optionalText(element, "CheckCode"));
            invoice.setInvoiceNo(optionalText(element, "InvNum"));
            invoice.setInvoiceCode(optionalText(element, "InvCd"));
            invoice.setInvoiceAmount(decimal(optionalText(element, "InvAmt")));
            invoice.setAmountWithTax(
                decimal(optionalText(element, "InvAmtTax"))
            );
            invoice.setAmountWithoutTax(
                decimal(optionalText(element, "InvAmtNoTax"))
            );
            invoice.setInvoiceDate(date(optionalText(element, "InvDt")));
            invoice.setInvoiceType(optionalText(element, "InvTyp"));
            invoice.setAttachmentNos(
                attachmentNos(element, "InvAnxNos", "InvAnxNo")
            );
            invoices.add(invoice);
        }
        return invoices;
    }

    /**
     * 解析 CIM.031.001 的其他凭证明细。
     *
     * <p>实现要点：读取凭证编号、用途和附件编号；附件是否必填由登记服务校验。
     *
     * @param mainBody 报文体根节点。
     * @return 返回其他凭证明细列表；没有节点时返回空列表。
     */
    private List<TradeOtherVoucherInfo> parseTradeOtherVouchers(Element mainBody) {
        List<TradeOtherVoucherInfo> vouchers =
            new ArrayList<TradeOtherVoucherInfo>();
        NodeList nodes = mainBody.getElementsByTagName("OthVouInf");
        for (int index = 0; index < nodes.getLength(); index++) {
            Element element = (Element) nodes.item(index);
            TradeOtherVoucherInfo voucher = new TradeOtherVoucherInfo();
            voucher.setVoucherNo(optionalText(element, "OthVouNum"));
            voucher.setPurpose(optionalText(element, "OthVouPur"));
            voucher.setAttachmentNos(
                attachmentNos(element, "OthVouNos", "OthVouNo")
            );
            vouchers.add(voucher);
        }
        return vouchers;
    }

    /**
     * 读取指定容器下的附件编号列表。
     *
     * <p>实现要点：只取当前明细节点的直接子容器，避免把其他明细的附件串入；
     * 空白编号不进入结果。
     *
     * @param parent 当前明细节点。
     * @param containerName 附件容器标签名。
     * @param itemName 附件编号标签名。
     * @return 返回附件编号列表；没有附件时返回空列表。
     */
    private List<String> attachmentNos(
        Element parent,
        String containerName,
        String itemName
    ) {
        List<String> values = new ArrayList<String>();
        Element container = firstChild(parent, containerName);
        if (container == null) {
            return values;
        }
        NodeList nodes = container.getElementsByTagName(itemName);
        for (int index = 0; index < nodes.getLength(); index++) {
            String value = nodes.item(index).getTextContent();
            if (value != null && !value.trim().isEmpty()) {
                values.add(value.trim());
            }
        }
        return values;
    }

    /**
     * 序列化指定 XML 元素的内部节点，用于保留扩展业务片段原文。
     *
     * <p>实现要点：使用安全的转换器序列化目标元素内部节点，避免重新解析整个报文。
     *
     * <p>失败语义：长度、摘要、XSD 或 XML 安全错误会抛出 ProtocolException。
     *
     * @param element element对象，类型为 `Element`，作为“innerXml”处理的输入。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String innerXml(Element element) {
        try {
            TransformerFactory factory = TransformerFactory.newInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            Transformer transformer = factory.newTransformer();
            transformer.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "yes");
            NodeList children = element.getChildNodes();
            StringBuilder result = new StringBuilder();
            for (int index = 0; index < children.getLength(); index++) {
                Node child = children.item(index);
                if (child instanceof Element) {
                    StringWriter writer = new StringWriter();
                    transformer.transform(new DOMSource(child), new StreamResult(writer));
                    result.append(writer.toString());
                }
            }
            return result.toString();
        } catch (Exception exception) {
            throw new ProtocolException("XML_SERIALIZE_FAILED", "XML 正文序列化失败", exception);
        }
    }
}
