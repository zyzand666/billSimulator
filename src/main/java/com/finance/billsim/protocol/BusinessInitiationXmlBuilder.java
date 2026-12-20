package com.finance.billsim.protocol;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.service.BusinessDateProvider;
import com.finance.billsim.service.BusinessInitiationBill;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import org.springframework.stereotype.Component;

/**
 * 业务发起页面的 NES 上行报文体组装器。
 *
 * <p><b>职责契约：</b>协议边界：本类按 up XSD 顺序拼接九类业务 XML，所有参与方、
 * 票据、金额和日期由调用方提供；本类不校验业务状态，也不读取数据库。
 * <p><b>结构说明：</b>直接参与者使用 {@code AppBrId + DrtPtcptInf}，非 9 位企业标识
 * 使用 {@code NoDrtPtcptInf}；签名节点统一写 SIMULATED 以通过 XSD。
 * <p><b>关键不变量：</b>字段顺序、金额精度、子票区间格式和报文标识必须符合 XSD。
 */
@Component
public class BusinessInitiationXmlBuilder {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter DATE_TIME =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS");
    private static final BigDecimal STANDARD_AMOUNT = new BigDecimal("0.01");
    private static final int DISCOUNT_YEAR_DAYS = 360;

    private final BusinessDateProvider businessDateProvider;

    /**
     * 构造 NES 上行报文体组装器。
     *
     * <p>实现要点：保存业务日期提供者，使所有报文业务日期都取票交所业务日期。
     *
     * @param businessDateProvider 票交所业务日期提供者，用于写入 `BusiInf/Dt` 和 `IssDt`。
     */
    public BusinessInitiationXmlBuilder(BusinessDateProvider businessDateProvider) {
        this.businessDateProvider = businessDateProvider;
    }

    /**
     * 组装出票登记上行报文。
     *
     * @param messageId 报文标识号。
     * @param now 报文创建时间。
     * @param drawerChannel 出票人渠道。
     * @param drawerCode 出票人机构参与者代码。
     * @param acceptorChannel 承兑人渠道。
     * @param acceptorCode 承兑人机构参与者代码。
     * @param payeeChannel 收款人渠道。
     * @param payeeCode 收款人机构参与者代码。
     * @param amount 票面金额。
     * @param dueDate 到期日。
     * @param splitFlag 分包标识。
     * @param transferabilityMark 转让标记。
     *
     * @return 返回出票登记 XML。
     */
    public String issue(
        String messageId,
        LocalDateTime now,
        String drawerChannel,
        String drawerCode,
        String acceptorChannel,
        String acceptorCode,
        String payeeChannel,
        String payeeCode,
        BigDecimal amount,
        LocalDate dueDate,
        String splitFlag,
        String transferabilityMark
    ) {
        return issue(
            messageId,
            now,
            drawerChannel,
            drawerCode,
            acceptorChannel,
            acceptorCode,
            payeeChannel,
            payeeCode,
            amount,
            dueDate,
            splitFlag,
            transferabilityMark,
            "AC01"
        );
    }

    /**
     * 组装指定票据类型（AC01 银票/财票，AC02 商票）的出票登记上行报文。
     */
    public String issue(
        String messageId,
        LocalDateTime now,
        String drawerChannel,
        String drawerCode,
        String acceptorChannel,
        String acceptorCode,
        String payeeChannel,
        String payeeCode,
        BigDecimal amount,
        LocalDate dueDate,
        String splitFlag,
        String transferabilityMark,
        String billType
    ) {
        String safeBillType = "AC02".equalsIgnoreCase(billType) ? "AC02" : "AC01";
        return XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + msgId(messageId, now)
            + "<DwrInf>" + participant(drawerChannel, drawerCode) + "</DwrInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + "<BusiInf><Dt>" + DATE.format(businessDateProvider.currentDate()) + "</Dt>"
            + "<BusiCategory>BC01</BusiCategory>"
            + "<BnedMtmrkInf><BnedMtmrk>" + transferabilityMark + "</BnedMtmrk></BnedMtmrkInf>"
            + "<CdSplit>" + splitFlag + "</CdSplit></BusiInf>"
            + "<DraftBasicInf><CdAmt Ccy=\"CNY\">"
            + amount.setScale(2, RoundingMode.HALF_UP).toPlainString()
            + "</CdAmt><StdAmt Ccy=\"CNY\">0.01</StdAmt></DraftBasicInf>"
            + "<DraftInf><CdMedia>ME02</CdMedia><CdType>" + safeBillType + "</CdType>"
            + "<CdSource>CS02</CdSource><IssDt>" + DATE.format(businessDateProvider.currentDate()) + "</IssDt>"
            + "<DueDt>" + DATE.format(dueDate) + "</DueDt></DraftInf>"
            + "<AcptPsnInf>" + participant(acceptorChannel, acceptorCode) + "</AcptPsnInf>"
            + "<PyeeInf>" + participant(payeeChannel, payeeCode) + "</PyeeInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
    }

    /**
     * 组装提示承兑上行报文。
     *
     * @param messageId 报文标识号。
     * @param now 报文创建时间。
     * @param bill 票据主档。
     *
     * @return 返回提示承兑 XML。
     */
    public String acceptance(String messageId, LocalDateTime now, BillRecord bill) {
        return XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + msgId(messageId, now)
            + "<DwrInf>" + participant(
                bill.getDrawerChannelCode(),
                bill.getDrawerParticipantIdentifier()
            ) + "</DwrInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + draftBasic(bill)
            + "<BusiInf><Dt>" + DATE.format(businessDateProvider.currentDate()) + "</Dt>"
            + "<BusiCategory>BC02</BusiCategory>"
            + "<UcondlConsgnmtMrk>CC00</UcondlConsgnmtMrk></BusiInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
    }

    /**
     * 组装提示收票上行报文。
     *
     * @param messageId 报文标识号。
     * @param now 报文创建时间。
     * @param bill 票据主档。
     *
     * @return 返回提示收票 XML。
     */
    public String collection(String messageId, LocalDateTime now, BillRecord bill) {
        return XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + msgId(messageId, now)
            + "<DwrInf>" + participant(
                bill.getDrawerChannelCode(),
                bill.getDrawerParticipantIdentifier()
            ) + "</DwrInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + draftBasic(bill)
            + "<BusiInf><Dt>" + DATE.format(businessDateProvider.currentDate()) + "</Dt>"
            + "<BusiCategory>BC03</BusiCategory></BusiInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
    }

    /**
     * 组装背书申请上行报文。
     *
     * @param messageId 报文标识号。
     * @param now 报文创建时间。
     * @param bill 票据主档。
     * @param holderChannel 背书人渠道。
     * @param holderCode 背书人机构参与者代码。
     * @param receiverChannel 被背书人渠道。
     * @param receiverCode 被背书人机构参与者代码。
     *
     * @return 返回背书申请 XML。
     */
    public String endorsement(
        String messageId,
        LocalDateTime now,
        BillRecord bill,
        String holderChannel,
        String holderCode,
        String receiverChannel,
        String receiverCode,
        BigDecimal amount,
        String subrange
    ) {
        return XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + msgId(messageId, now)
            + "<BedInf>" + participant(holderChannel, holderCode) + "</BedInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + draftBasic(bill, amount, subrange)
            + "<BusiInf><Dt>" + DATE.format(businessDateProvider.currentDate()) + "</Dt>"
            + "<BusiCategory>BC07</BusiCategory>"
            + "<BnedMtmrkInf><BnedMtmrk>EM00</BnedMtmrk></BnedMtmrkInf></BusiInf>"
            + "<BBedInf>" + participant(receiverChannel, receiverCode) + "</BBedInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
    }

    /**
     * 组装贴现申请上行报文。
     *
     * @param messageId 报文标识号。
     * @param now 报文创建时间。
     * @param bill 票据主档。
     * @param holderChannel 贴现申请人渠道。
     * @param holderCode 贴现申请人机构参与者代码。
     * @param receiverChannel 贴入人渠道。
     * @param receiverCode 贴入人机构参与者代码。
     * @param rate 贴现利率。
     *
     * @return 返回贴现申请 XML。
     */
    public String discount(
        String messageId,
        LocalDateTime now,
        BillRecord bill,
        String holderChannel,
        String holderCode,
        String receiverChannel,
        String receiverCode,
        BigDecimal rate,
        BigDecimal amount,
        String subrange
    ) {
        return discountWithCategory(
            messageId,
            now,
            bill,
            holderChannel,
            holderCode,
            receiverChannel,
            receiverCode,
            rate,
            amount,
            subrange,
            "BC08",
            null,
            null,
            "ST02"
        );
    }

    /**
     * 组装买断式（BC08）或回购式（BC09）贴现申请上行报文。
     */
    public String discountWithCategory(
        String messageId,
        LocalDateTime now,
        BillRecord bill,
        String holderChannel,
        String holderCode,
        String receiverChannel,
        String receiverCode,
        BigDecimal rate,
        BigDecimal amount,
        String subrange,
        String businessCategory,
        LocalDate redemptionOpenDate,
        LocalDate redemptionDueDate,
        String settlementMode
    ) {
        BigDecimal interest = discountInterest(
            bill,
            amount,
            rate,
            businessDateProvider.currentDate()
        );
        BigDecimal settlement = amount.subtract(interest);
        String safeCategory = "BC09".equalsIgnoreCase(businessCategory) ? "BC09" : "BC08";
        String safeSetMode = "ST01".equalsIgnoreCase(settlementMode) ? "ST01" : "ST02";
        String repoDates = "BC09".equals(safeCategory)
            ? "<DsctBBOpenDt>" + DATE.format(
                redemptionOpenDate != null ? redemptionOpenDate : businessDateProvider.currentDate().plusDays(1)
            ) + "</DsctBBOpenDt><DsctBBDueDt>" + DATE.format(
                redemptionDueDate != null ? redemptionDueDate : businessDateProvider.currentDate().plusDays(30)
            ) + "</DsctBBDueDt>"
            : "";
        return XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + msgId(messageId, now)
            + "<DsctOutInf>" + participant(holderChannel, holderCode) + "</DsctOutInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + draftBasic(bill, amount, subrange)
            + "<BusiInf><Dt>" + DATE.format(businessDateProvider.currentDate()) + "</Dt>"
            + "<BusiCategory>" + safeCategory + "</BusiCategory>"
            + "<BnedMtmrkInf><BnedMtmrk>EM00</BnedMtmrk></BnedMtmrkInf>"
            + "<DsctRt>" + rate.stripTrailingZeros().toPlainString() + "</DsctRt>"
            + "<DsctInt Ccy=\"CNY\">" + interest.toPlainString() + "</DsctInt>"
            + repoDates
            + "</BusiInf>"
            + "<DsctInInf>" + participant(receiverChannel, receiverCode) + "</DsctInInf>"
            + "<SettleInf><SetMode>" + safeSetMode + "</SetMode><ClrTp>CT01</ClrTp>"
            + "<SetDate>" + DATE.format(businessDateProvider.currentDate()) + "</SetDate>"
            + "<SetAmt Ccy=\"CNY\">" + settlement.toPlainString() + "</SetAmt></SettleInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
    }

    /**
     * 组装质押申请上行报文。
     *
     * @param messageId 报文标识号。
     * @param now 报文创建时间。
     * @param bill 票据主档。
     * @param holderChannel 出质人渠道。
     * @param holderCode 出质人机构参与者代码。
     * @param receiverChannel 质权人渠道。
     * @param receiverCode 质权人机构参与者代码。
     *
     * @return 返回质押申请 XML。
     */
    public String pledge(
        String messageId,
        LocalDateTime now,
        BillRecord bill,
        String holderChannel,
        String holderCode,
        String receiverChannel,
        String receiverCode,
        BigDecimal amount,
        String subrange
    ) {
        return XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + msgId(messageId, now)
            + "<PlgorInf>" + participant(holderChannel, holderCode) + "</PlgorInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + draftBasic(bill, amount, subrange)
            + "<BusiInf><Dt>" + DATE.format(businessDateProvider.currentDate()) + "</Dt>"
            + "<BusiCategory>BC11</BusiCategory></BusiInf>"
            + "<PlgePsnInf>" + participant(receiverChannel, receiverCode) + "</PlgePsnInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
    }

    /**
     * 组装解质押申请上行报文。
     *
     * @param messageId 报文标识号。
     * @param now 报文创建时间。
     * @param bill 票据主档。
     * @param pledgeeChannel 质权人渠道。
     * @param pledgeeCode 质权人机构参与者代码。
     *
     * @return 返回解质押申请 XML。
     */
    public String pledgeRelease(
        String messageId,
        LocalDateTime now,
        BillRecord bill,
        String pledgeeChannel,
        String pledgeeCode,
        BigDecimal amount,
        String subrange
    ) {
        return XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + msgId(messageId, now)
            + "<PlgePsnInf>" + participant(pledgeeChannel, pledgeeCode) + "</PlgePsnInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + draftBasic(bill, amount, subrange)
            + "<BusiInf><Dt>" + DATE.format(businessDateProvider.currentDate()) + "</Dt>"
            + "<BusiCategory>BC12</BusiCategory></BusiInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
    }

    /**
     * 组装不得转让标记撤销上行报文。
     *
     * @param messageId 报文标识号。
     * @param now 报文创建时间。
     * @param bill 票据主档。
     * @param holderChannel 当前持票人渠道。
     * @param holderCode 当前持票人机构参与者代码。
     *
     * @return 返回不得转让标记撤销 XML。
     */
    public String transferabilityRevoke(
        String messageId,
        LocalDateTime now,
        BillRecord bill,
        String holderChannel,
        String holderCode
    ) {
        return XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + msgId(messageId, now)
            + "<ApplyInf>" + participant(holderChannel, holderCode) + "</ApplyInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + draftBasic(bill)
            + "<BusiInf><Dt>" + DATE.format(businessDateProvider.currentDate()) + "</Dt>"
            + "<BusiCategory>BC18</BusiCategory>"
            + "<Note>业务发起页面不得转让撤销</Note></BusiInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
    }

    /**
     * 组装撤票申请上行报文。
     *
     * <p>实现要点：按 NES.014.001 的 XSD 顺序写入 {@code MsgId}、{@code MaintInf}、
     * 签名占位、票据基本信息、{@code BusiInf}（业务种类固定 BC19）和参与方签名；
     * 申请人为出票人，报文由出票人发往票交所。
     *
     * @param messageId 报文标识号。
     * @param now 报文创建时间。
     * @param bill 票据主档，提供包号、票面金额、标准金额和当前子票区间。
     * @param drawerChannel 出票人渠道。
     * @param drawerCode 出票人机构参与者代码或企业账户识别码。
     *
     * @return 返回撤票申请 XML。
     */
    public String withdraw(
        String messageId,
        LocalDateTime now,
        BillRecord bill,
        String drawerChannel,
        String drawerCode
    ) {
        return XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + msgId(messageId, now)
            + "<MaintInf>" + participant(drawerChannel, drawerCode) + "</MaintInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + draftBasic(bill)
            + "<BusiInf><Dt>" + DATE.format(businessDateProvider.currentDate()) + "</Dt>"
            + "<BusiCategory>BC19</BusiCategory>"
            + "<Note>业务发起页面撤票申请</Note></BusiInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
    }

    /**
     * 组装提示付款申请上行报文（NES.011.001）。
     *
     * @param messageId 报文标识号。
     * @param now 报文创建时间。
     * @param bill 票据主档。
     * @param holderChannel 提示付款人渠道。
     * @param holderCode 提示付款人标识。
     * @param settlementMode 结算方式（ST01 线上清算 / ST02 线下清算）。
     * @param accountName 收款账户名称。
     * @param accountNo 收款账号。
     * @param accountBranchId 开户行参与者代码。
     *
     * @return 返回提示付款 XML。
     */
    public String promptPayment(
        String messageId,
        LocalDateTime now,
        BillRecord bill,
        String holderChannel,
        String holderCode,
        String settlementMode,
        String accountName,
        String accountNo,
        String accountBranchId
    ) {
        LocalDate businessDate = businessDateProvider.currentDate();
        String safeMode = "ST02".equals(settlementMode) ? "ST02" : "ST01";
        return XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + msgId(messageId, now)
            + "<PstPsnInf>" + participant(holderChannel, holderCode) + "</PstPsnInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + draftBasic(bill)
            + "<BusiInf><Dt>" + DATE.format(businessDate) + "</Dt>"
            + "<BusiCategory>BC13</BusiCategory>"
            + "<BtNoInf><BtNo>PAY" + businessDate.toString().replace("-", "")
            + "</BtNo></BtNoInf></BusiInf>"
            + settlementBlock(bill.getFaceAmount(), safeMode, businessDate, accountName, accountNo, accountBranchId)
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
    }

    /**
     * 组装追索通知上行报文（NES.012.001）。
     *
     * @param messageId 报文标识号。
     * @param now 报文创建时间。
     * @param bill 票据主档。
     * @param recourserChannel 追索人渠道。
     * @param recourserCode 追索人标识。
     * @param recourseeChannel 被追索人渠道。
     * @param recourseeCode 被追索人标识。
     * @param businessCategory 追索类型（BC14 拒付追索 / BC15 非拒付追索）。
     *
     * @return 返回追索通知 XML。
     */
    public String recourseNotice(
        String messageId,
        LocalDateTime now,
        BillRecord bill,
        String recourserChannel,
        String recourserCode,
        String recourseeChannel,
        String recourseeCode,
        String businessCategory
    ) {
        LocalDate businessDate = businessDateProvider.currentDate();
        String safeCategory = "BC15".equals(businessCategory) ? "BC15" : "BC14";
        return XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + msgId(messageId, now)
            + "<RecerInf>" + participant(recourserChannel, recourserCode) + "</RecerInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + draftBasic(bill)
            + "<BusiInf><Dt>" + DATE.format(businessDate) + "</Dt>"
            + "<BusiCategory>" + safeCategory + "</BusiCategory></BusiInf>"
            + "<RecorInf>" + participant(recourseeChannel, recourseeCode) + "</RecorInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
    }

    /**
     * 组装追索同意清偿申请上行报文（NES.013.001）。
     *
     * @param messageId 报文标识号。
     * @param now 报文创建时间。
     * @param originalRecourseMsg 原追索通知报文记录。
     * @param bill 票据主档。
     * @param recourseeChannel 清偿人（被追索人）渠道。
     * @param recourseeCode 清偿人标识。
     * @param settlementMode 结算方式（ST01 / ST02）。
     * @param accountName 付款账户名称。
     * @param accountNo 付款账号。
     * @param accountBranchId 付款开户行参与者代码。
     *
     * @return 返回追索同意清偿 XML。
     */
    public String recourseSettlement(
        String messageId,
        LocalDateTime now,
        MessageRecord originalRecourseMsg,
        BillRecord bill,
        String recourseeChannel,
        String recourseeCode,
        String settlementMode,
        String accountName,
        String accountNo,
        String accountBranchId
    ) {
        LocalDate businessDate = businessDateProvider.currentDate();
        String safeMode = "ST02".equals(settlementMode) ? "ST02" : "ST01";
        LocalDateTime origCreated = originalRecourseMsg.getMessageCreatedAt() == null
            ? now
            : originalRecourseMsg.getMessageCreatedAt();
        return XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + msgId(messageId, now)
            + "<OrgnlMsgId><Id>" + escapeXml(originalRecourseMsg.getMessageId()) + "</Id>"
            + "<CreDtTm>" + DATE_TIME.format(origCreated) + "</CreDtTm></OrgnlMsgId>"
            + "<RecorInf>" + participant(recourseeChannel, recourseeCode) + "</RecorInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + draftBasic(bill)
            + "<BusiInf><Dt>" + DATE.format(businessDate) + "</Dt>"
            + "<BusiCategory>BC16</BusiCategory></BusiInf>"
            + settlementBlock(bill.getFaceAmount(), safeMode, businessDate, accountName, accountNo, accountBranchId)
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
    }

    /**
     * 组装主动付款申请上行报文（NES.016.001）。
     *
     * @param messageId 报文标识号。
     * @param now 报文创建时间。
     * @param bill 票据主档。
     * @param payerChannel 付款人（承兑人）渠道。
     * @param payerCode 付款人标识。
     * @param receiverChannel 收款人（当前持票人）渠道。
     * @param receiverCode 收款人标识。
     * @param accountName 付款账户名称。
     * @param accountNo 付款账号。
     * @param accountBranchId 付款开户行参与者代码。
     *
     * @return 返回主动付款 XML。
     */
    public String activePayment(
        String messageId,
        LocalDateTime now,
        BillRecord bill,
        String payerChannel,
        String payerCode,
        String receiverChannel,
        String receiverCode,
        String accountName,
        String accountNo,
        String accountBranchId
    ) {
        LocalDate businessDate = businessDateProvider.currentDate();
        return XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + msgId(messageId, now)
            + "<PayInf>" + participant(payerChannel, payerCode) + "</PayInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + draftBasic(bill)
            + "<BusiInf><Dt>" + DATE.format(businessDate) + "</Dt></BusiInf>"
            + "<RcvInf>" + participant(receiverChannel, receiverCode) + "</RcvInf>"
            + settlementBlock(bill.getFaceAmount(), "ST01", businessDate, accountName, accountNo, accountBranchId)
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
    }

    /**
     * 组装票据冻结/解除冻结登记上行报文（CIM.023.001）。
     *
     * @param messageId 报文标识号。
     * @param now 报文创建时间。
     * @param bill 票据主档。
     * @param maintainerChannel 维护人（承兑人）渠道。
     * @param maintainerCode 维护人标识。
     * @param registrationType 登记类型（ST01 冻结 / ST02 解除冻结）。
     *
     * @return 返回冻结/解冻登记 XML。
     */
    public String billFreeze(
        String messageId,
        LocalDateTime now,
        BillRecord bill,
        String maintainerChannel,
        String maintainerCode,
        String registrationType
    ) {
        LocalDate businessDate = businessDateProvider.currentDate();
        String safeAction = "ST02".equals(registrationType) ? "ST02" : "ST01";
        String batchNo = "FT" + safeAction
            + businessDate.toString().replace("-", "")
            + "000001000000000000";
        return XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + msgId(messageId, now)
            + "<MaintInf>" + participant(maintainerChannel, maintainerCode) + "</MaintInf>"
            + draftBasic(bill)
            + "<BusiInf><Dt>" + DATE.format(businessDate) + "</Dt>"
            + "<BusiCategory>BC17</BusiCategory>"
            + "<RgtType>" + safeAction + "</RgtType>"
            + "<StpRlvDt>" + DATE.format(businessDate) + "</StpRlvDt>"
            + "<AttInfs><AttInf><AttType>FT07</AttType>"
            + "<AttBtNo>" + batchNo + "</AttBtNo></AttInf></AttInfs></BusiInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
    }

    private String settlementBlock(
        BigDecimal amount,
        String settlementMode,
        LocalDate businessDate,
        String accountName,
        String accountNo,
        String accountBranchId
    ) {
        return "<SettleInf><SetMode>" + settlementMode + "</SetMode>"
            + "<ClrTp>CT01</ClrTp>"
            + "<SetDate>" + DATE.format(businessDate) + "</SetDate>"
            + "<SetAmt Ccy=\"CNY\">" + amount.setScale(2, RoundingMode.HALF_UP).toPlainString() + "</SetAmt>"
            + "<AcctInf><AcctName>" + escapeXml(accountName) + "</AcctName>"
            + "<AcctNo>" + escapeXml(accountNo) + "</AcctNo>"
            + "<BrId>" + escapeXml(accountBranchId) + "</BrId></AcctInf></SettleInf>";
    }

    private String escapeXml(String value) {
        if (value == null) {
            return "";
        }
        return value
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;");
    }

    /**
     * 计算贴现利息：票面金额 × 利率 × 实际天数 ÷ 360，保留两位小数。
     *
     * <p>实现要点：业务日期不早于当前日期；到期日不足一天按一天计。
     *
     * @param bill 票据主档。
     * @param rate 贴现利率。
     * @param businessDate 贴现计息起始的票交所业务日期。
     *
     * @return 返回贴现利息。
     */
    private BigDecimal discountInterest(
        BillRecord bill,
        BigDecimal amount,
        BigDecimal rate,
        LocalDate businessDate
    ) {
        long days = bill.getDueDate() == null
            ? 1L
            : Math.max(1L, java.time.temporal.ChronoUnit.DAYS.between(
                businessDate,
                bill.getDueDate()
            ));
        return amount
            .multiply(rate)
            .multiply(BigDecimal.valueOf(days))
            .divide(BigDecimal.valueOf(DISCOUNT_YEAR_DAYS), 2, RoundingMode.HALF_UP);
    }

    /**
     * 生成直接参与者或企业参与者 XML。
     *
     * @param channelCode 渠道代码。
     * @param identifier 9 位机构代码或企业标识。
     *
     * @return 返回参与者 XML 片段。
     */
    private String participant(String channelCode, String identifier) {
        String code = identifier == null ? "" : identifier.trim();
        if (code.matches("[0-9]{9}")) {
            return "<AppBrId>" + channelCode + "</AppBrId>"
                + "<DrtPtcptInf><PtcptId>" + code + "</PtcptId></DrtPtcptInf>";
        }
        return "<AppBrId>" + channelCode + "</AppBrId>"
            + "<NoDrtPtcptInf><Name>" + code + "</Name><SocCode>" + code
            + "</SocCode><DistTp>DT01</DistTp><CdAcctInf><Acct>" + code
            + "</Acct></CdAcctInf></NoDrtPtcptInf>";
    }

    /**
     * 生成票据基本信息和子票区间节点。
     *
     * @param bill 票据主档。
     *
     * @return 返回 DraftBasicInf XML。
     */
    private String draftBasic(BillRecord bill) {
        String subrange = bill.getRangeStartNo() == null || bill.getRangeEndNo() == null
            ? "0"
            : String.format("%012d,%012d", bill.getRangeStartNo(), bill.getRangeEndNo());
        return draftBasic(bill, bill.getFaceAmount(), subrange);
    }

    /**
     * 生成指定业务金额和子票区间的基本信息节点。
     *
     * <p>实现要点：拆包时 CdRange 使用申请区间、CdAmt 使用申请金额，
     * StdAmt 仍取票据主档标准金额，供拆分处理器校验金额与区间匹配。
     *
     * @param bill 票据主档。
     * @param amount 申请金额。
     * @param subrange 申请子票区间。
     *
     * @return 返回 DraftBasicInf XML。
     */
    private String draftBasic(BillRecord bill, BigDecimal amount, String subrange) {
        return "<DraftBasicInf><CdNo>" + bill.getPackageNo() + "</CdNo>"
            + "<CdRange>" + subrange + "</CdRange>"
            + "<CdAmt Ccy=\"CNY\">" + amount.setScale(2).toPlainString()
            + "</CdAmt>"
            + "<StdAmt Ccy=\"CNY\">" + bill.getStandardAmount().setScale(2).toPlainString()
            + "</StdAmt></DraftBasicInf>";
    }

    /**
     * 生成报文标识节点。
     *
     * @param messageId 报文标识号。
     * @param now 报文创建时间。
     *
     * @return 返回 MsgId XML。
     */
    private String msgId(String messageId, LocalDateTime now) {
        return "<MsgId><Id>" + messageId + "</Id><CreDtTm>"
            + DATE_TIME.format(now) + "</CreDtTm></MsgId>";
    }
}
