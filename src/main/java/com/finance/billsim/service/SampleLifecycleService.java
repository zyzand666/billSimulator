package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.protocol.TransportHeaderCodec;
import com.finance.billsim.protocol.XmlDeclarations;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import org.springframework.stereotype.Service;

/**
 * 出票登记和提示承兑联调样例。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `DATE`、`DATE_TIME`、`businessMapper`、`messageIdService`、`headerFactory`、`headerCodec`、`inboundMessageService`、`properties`；主要入口包括 `SampleLifecycleService`、`issueBankBill`、`issueBill`、`promptAcceptance`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class SampleLifecycleService {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS");

    private final BusinessMapper businessMapper;
    private final MessageIdService messageIdService;
    private final TransportHeaderFactory headerFactory;
    private final TransportHeaderCodec headerCodec;
    private final InboundMessageService inboundMessageService;
    private final SimulatorProperties properties;
    private final BusinessDateProvider businessDateProvider;
    private final Clock clock;

    /**
     * 构造 `SampleLifecycleService` 并保存运行期协作者。注入内容包括：业务持久化接口，用于读取或写入相关表、报文id业务组件，用于完成对应的校验、编排或持久化、传输报文头工厂，用于生成方向、参与机构和关联报文信息、报文传输格式编解码器，负责定长协议与摘要边界、inbound报文业务组件，用于完成对应的校验、编排或持久化、properties对象，类型为 `SimulatorProperties`，作为“SampleLifecycleService”处理的输入、统一业务时钟，测试可注入固定时间
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param businessMapper 业务持久化接口，用于读取或写入相关表。
     * @param messageIdService 报文id业务组件，用于完成对应的校验、编排或持久化。
     * @param headerFactory 传输报文头工厂，用于生成方向、参与机构和关联报文信息。
     * @param headerCodec 报文传输格式编解码器，负责定长协议与摘要边界。
     * @param inboundMessageService inbound报文业务组件，用于完成对应的校验、编排或持久化。
     * @param properties properties对象，类型为 `SimulatorProperties`，作为“SampleLifecycleService”处理的输入。
     * @param businessDateProvider 票交所业务日期提供者。
     * @param clock 统一业务时钟，测试可注入固定时间。
     */
    public SampleLifecycleService(
        BusinessMapper businessMapper,
        MessageIdService messageIdService,
        TransportHeaderFactory headerFactory,
        TransportHeaderCodec headerCodec,
        InboundMessageService inboundMessageService,
        SimulatorProperties properties,
        BusinessDateProvider businessDateProvider,
        Clock clock
    ) {
        this.businessMapper = businessMapper;
        this.messageIdService = messageIdService;
        this.headerFactory = headerFactory;
        this.headerCodec = headerCodec;
        this.inboundMessageService = inboundMessageService;
        this.properties = properties;
        this.businessDateProvider = businessDateProvider;
        this.clock = clock;
    }

    /**
     * 构造默认银票出票样例（AC01、1000.00、可转让）。
     *
     * <p>实现要点：委托 {@link #issueBill(String, BigDecimal, boolean)} 使用默认参数，
     * 保持原有联调入口行为不变。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    public InboundResult issueBankBill() {
        return issueBill("AC01", new BigDecimal("1000.00"), false);
    }

    /**
     * 构造指定票据种类、金额和转让标记的出票样例。
     *
     * <p>实现要点：按目标 XSD 的节点顺序拼接业务主体、参与者、票据和签名占位字段；
     * 票据种类支持 AC01 银票/财票、AC02 商票；不可转让时写 EM01，否则写 EM00；
     * 金额为 null 时使用默认 1000.00。金额和票据种类的业务校验仍由入站处理器完成。
     *
     * @param billType 票据种类代码，空值按 AC01 处理。
     * @param amount 票面金额，null 时使用 1000.00。
     * @param nonTransferable 是否在出票时登记不得转让（EM01）。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    public InboundResult issueBill(
        String billType,
        BigDecimal amount,
        boolean nonTransferable
    ) {
        String safeBillType = billType == null || billType.trim().isEmpty()
            ? "AC01"
            : billType.trim();
        BigDecimal safeAmount = amount == null
            ? new BigDecimal("1000.00")
            : amount;
        String transferabilityMark = nonTransferable ? "EM01" : "EM00";
        String acceptorXml = "AC02".equals(safeBillType)
            ? SampleParticipantXml.enterprise(
                properties.getParticipantB().getChannelCode(),
                "B-CORP"
            )
            : SampleParticipantXml.direct(
                properties.getParticipantB().getChannelCode(),
                properties.getParticipantB().getParticipantCode()
            );
        // 银票/财票的出票人和收款人、商票的承兑人和收款人都不能为同一人。
        // 不可转让样例仍需收款人落在机构 A，因此改用渠道 A 下的另一企业 C-CORP。
        String payeeXml;
        if ("AC02".equals(safeBillType)) {
            // 商票允许出票人和收款人相同，但承兑人 B-CORP 不能同时是收款人。
            payeeXml = SampleParticipantXml.enterprise(
                properties.getParticipantA().getChannelCode(),
                "A-CORP"
            );
        } else if (nonTransferable) {
            payeeXml = SampleParticipantXml.enterprise(
                properties.getParticipantA().getChannelCode(),
                "C-CORP"
            );
        } else {
            payeeXml = SampleParticipantXml.enterprise(
                properties.getParticipantB().getChannelCode(),
                "B-CORP"
            );
        }
        String messageId = messageIdService.nextParticipantAMessageId();
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDate issueDate = businessDateProvider.currentDate();
        LocalDate dueDate = issueDate.plusMonths(6);
        String body = XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + "<MsgId><Id>" + messageId + "</Id><CreDtTm>" + DATE_TIME.format(now) + "</CreDtTm></MsgId>"
            + "<DwrInf>"
            + SampleParticipantXml.enterprise(
                properties.getParticipantA().getChannelCode(),
                "A-CORP"
            )
            + "</DwrInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + "<BusiInf><Dt>" + DATE.format(issueDate) + "</Dt>"
            + "<BusiCategory>BC01</BusiCategory>"
            + "<BnedMtmrkInf><BnedMtmrk>" + transferabilityMark + "</BnedMtmrk></BnedMtmrkInf>"
            + "<CdSplit>1</CdSplit></BusiInf>"
            + "<DraftBasicInf><CdAmt Ccy=\"CNY\">"
            + safeAmount.setScale(2, RoundingMode.HALF_UP).toPlainString()
            + "</CdAmt>"
            + "<StdAmt Ccy=\"CNY\">0.01</StdAmt></DraftBasicInf>"
            + "<DraftInf><CdMedia>ME02</CdMedia><CdType>" + safeBillType + "</CdType>"
            + "<CdSource>CS02</CdSource><IssDt>" + DATE.format(issueDate) + "</IssDt>"
            + "<DueDt>" + DATE.format(dueDate) + "</DueDt></DraftInf>"
            + "<AcptPsnInf>" + acceptorXml + "</AcptPsnInf>"
            + "<PyeeInf>" + payeeXml + "</PyeeInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        return send("NES.001.001", body, messageId, properties.getParticipantB().getChannelCode());
    }

    /**
     * 构造提示承兑样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：按目标 XSD 的节点顺序拼接业务主体、参与者、票据和签名占位字段。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    public InboundResult promptAcceptance() {
        BillRecord bill = businessMapper.findFirstBillByStatus("已出票");
        if (bill == null) {
            throw new BusinessValidationException("NO_ISSUED_BILL", "请先发送一条出票登记示例");
        }
        String messageId = messageIdService.nextParticipantAMessageId();
        LocalDateTime now = LocalDateTime.now(clock);
        String subrange = bill.getRangeStartNo() == null || bill.getRangeEndNo() == null
            ? "0"
            : String.format("%012d,%012d", bill.getRangeStartNo(), bill.getRangeEndNo());
        String body = XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + "<MsgId><Id>" + messageId + "</Id><CreDtTm>" + DATE_TIME.format(now) + "</CreDtTm></MsgId>"
            + "<DwrInf>"
            + SampleParticipantXml.enterprise(
                bill.getDrawerChannelCode(),
                bill.getDrawerParticipantIdentifier()
            )
            + "</DwrInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + "<DraftBasicInf><CdNo>" + bill.getPackageNo() + "</CdNo>"
            + "<CdRange>" + subrange + "</CdRange>"
            + "<CdAmt Ccy=\"CNY\">" + bill.getFaceAmount().setScale(2).toPlainString() + "</CdAmt>"
            + "<StdAmt Ccy=\"CNY\">" + bill.getStandardAmount().setScale(2).toPlainString() + "</StdAmt></DraftBasicInf>"
            + "<BusiInf><Dt>" + DATE.format(businessDateProvider.currentDate()) + "</Dt>"
            + "<BusiCategory>BC02</BusiCategory>"
            + "<UcondlConsgnmtMrk>CC00</UcondlConsgnmtMrk></BusiInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        return send("NES.002.001", body, messageId, bill.getAcceptorChannelCode());
    }

    /**
     * 把已组装样例报文交给统一入站入口或目标渠道，并返回受理结果。
     *
     * <p>实现要点：返回前先生成符合样例业务场景的报文，再把原始字节交给统一入站流程完成协议和业务处理。
     *
     * @param messageCode CPES 报文编号。
     * @param body 待解析或组装的 XML/报文正文字节。
     * @param messageId 本次报文或传输消息的业务标识。
     * @param originalReceiver originalreceiver字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    private InboundResult send(
        String messageCode,
        String body,
        String messageId,
        String originalReceiver
    ) {
        TransportHeader header = headerFactory.outgoing(
            messageCode,
            messageId,
            properties.getParticipantA().getChannelCode(),
            properties.getExchangeChannelCode(),
            properties.getParticipantA().getChannelCode(),
            originalReceiver,
            "U"
        );
        return inboundMessageService.handle(
            headerCodec.assemble(header, body.getBytes(StandardCharsets.UTF_8))
        );
    }
}
