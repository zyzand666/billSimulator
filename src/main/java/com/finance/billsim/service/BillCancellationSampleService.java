package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.protocol.TransportHeaderCodec;
import com.finance.billsim.protocol.XmlDeclarations;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import org.springframework.stereotype.Service;

/**
 * 构造撤票和不得转让标记撤销的联调样例。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `DATE`、`DATE_TIME`、`businessMapper`、`messageIdService`、`headerFactory`、`headerCodec`、`inboundMessageService`、`properties`；主要入口包括 `BillCancellationSampleService`、`withdraw`、`revokeTransferability`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class BillCancellationSampleService {
    private static final DateTimeFormatter DATE =
        DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter DATE_TIME =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");

    private final BusinessMapper businessMapper;
    private final MessageIdService messageIdService;
    private final TransportHeaderFactory headerFactory;
    private final TransportHeaderCodec headerCodec;
    private final InboundMessageService inboundMessageService;
    private final SimulatorProperties properties;
    private final BusinessDateProvider businessDateProvider;
    private final Clock clock;

    /**
     * 构造 `BillCancellationSampleService` 并保存运行期协作者。注入内容包括：业务持久化接口，用于读取或写入相关表、报文id业务组件，用于完成对应的校验、编排或持久化、传输报文头工厂，用于生成方向、参与机构和关联报文信息、报文传输格式编解码器，负责定长协议与摘要边界、inbound报文业务组件，用于完成对应的校验、编排或持久化、properties对象，类型为 `SimulatorProperties`，作为“BillCancellationSampleService”处理的输入、统一业务时钟，测试可注入固定时间
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param businessMapper 业务持久化接口，用于读取或写入相关表。
     * @param messageIdService 报文id业务组件，用于完成对应的校验、编排或持久化。
     * @param headerFactory 传输报文头工厂，用于生成方向、参与机构和关联报文信息。
     * @param headerCodec 报文传输格式编解码器，负责定长协议与摘要边界。
     * @param inboundMessageService inbound报文业务组件，用于完成对应的校验、编排或持久化。
     * @param properties properties对象，类型为 `SimulatorProperties`，作为“BillCancellationSampleService”处理的输入。
     * @param businessDateProvider 票交所业务日期提供者。
     * @param clock 统一业务时钟，测试可注入固定时间。
     */
    public BillCancellationSampleService(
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
     * 构造`withdraw`样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：按目标 XSD 的节点顺序拼接业务主体、参与者、票据和签名占位字段。
     *
     * @param packageNo 30 位 CPES 票据包号。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    public InboundResult withdraw(String packageNo) {
        BillRecord bill = resolveBill(packageNo, "已出票");
        String messageId = messageIdService.nextParticipantAMessageId();
        LocalDateTime now = LocalDateTime.now(clock);
        String body = XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + msgId(messageId, now)
            + "<MaintInf>"
            + SampleParticipantXml.enterprise(
                bill.getDrawerChannelCode(),
                bill.getDrawerParticipantIdentifier()
            )
            + "</MaintInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + draftBasic(bill)
            + "<BusiInf><Dt>" + DATE.format(businessDateProvider.currentDate()) + "</Dt>"
            + "<BusiCategory>BC19</BusiCategory>"
            + "<Note>联调撤票样例</Note></BusiInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        return send("NES.014.001", body, messageId);
    }

    /**
     * 构造`revokeTransferability`样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：按目标 XSD 的节点顺序拼接业务主体、参与者、票据和签名占位字段。
     *
     * @param packageNo 30 位 CPES 票据包号。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    public InboundResult revokeTransferability(String packageNo) {
        BillRecord bill = resolveBill(packageNo, null);
        String messageId = messageIdService.nextParticipantAMessageId();
        LocalDateTime now = LocalDateTime.now(clock);
        String body = XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + msgId(messageId, now)
            + "<ApplyInf>"
            + SampleParticipantXml.enterprise(
                bill.getCurrentHolderChannelCode(),
                bill.getCurrentHolderParticipantIdentifier()
            )
            + "</ApplyInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + draftBasic(bill)
            + "<BusiInf><Dt>" + DATE.format(businessDateProvider.currentDate()) + "</Dt>"
            + "<BusiCategory>BC18</BusiCategory>"
            + "<Note>联调不得转让撤销样例</Note></BusiInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        return send("NES.015.001", body, messageId);
    }

    /**
     * 构造票据样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param packageNo 30 位 CPES 票据包号。
     * @param status 需要写入或查询的业务状态。
     *
     * @return 返回读取、创建或更新后的 `BillRecord` 记录。
     */
    private BillRecord resolveBill(String packageNo, String status) {
        BillRecord bill = packageNo == null || packageNo.trim().isEmpty()
            ? (status == null
                ? businessMapper.findFirstBillByStatus("已收票")
                : businessMapper.findFirstBillByStatus(status))
            : businessMapper.findBillByPackageNo(packageNo.trim());
        if (bill == null) {
            throw new BusinessValidationException(
                "CANCEL_SAMPLE_BILL_NOT_FOUND",
                "没有可用于撤销样例的票据"
            );
        }
        return bill;
    }

    /**
     * 构造报文标识节点，组合调用方标识与毫秒级时间。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param messageId 本次报文或传输消息的业务标识。
     * @param now now业务时间。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String msgId(String messageId, LocalDateTime now) {
        return "<MsgId><Id>" + messageId + "</Id><CreDtTm>"
            + DATE_TIME.format(now) + "</CreDtTm></MsgId>";
    }

    /**
     * 构造`Basic`样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * @param bill 票据对象，类型为 `BillRecord`，作为“draftBasic”处理的输入。
     *
     * @return 返回生成的报文文本或业务标识。
     */
    private String draftBasic(BillRecord bill) {
        String subrange = bill.getRangeStartNo() == null || bill.getRangeEndNo() == null
            ? "0"
            : String.format("%012d,%012d", bill.getRangeStartNo(), bill.getRangeEndNo());
        return "<DraftBasicInf><CdNo>" + bill.getPackageNo() + "</CdNo>"
            + "<CdRange>" + subrange + "</CdRange>"
            + "<CdAmt Ccy=\"CNY\">" + bill.getFaceAmount().setScale(2).toPlainString()
            + "</CdAmt>"
            + "<StdAmt Ccy=\"CNY\">" + bill.getStandardAmount().setScale(2).toPlainString()
            + "</StdAmt></DraftBasicInf>";
    }

    /**
     * 把已组装样例报文交给统一入站入口或目标渠道，并返回受理结果。
     *
     * <p>实现要点：返回前先生成符合样例业务场景的报文，再把原始字节交给统一入站流程完成协议和业务处理。
     *
     * @param messageCode CPES 报文编号。
     * @param body 待解析或组装的 XML/报文正文字节。
     * @param messageId 本次报文或传输消息的业务标识。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    private InboundResult send(String messageCode, String body, String messageId) {
        TransportHeader header = headerFactory.outgoing(
            messageCode,
            messageId,
            properties.getParticipantA().getChannelCode(),
            properties.getExchangeChannelCode(),
            properties.getParticipantA().getChannelCode(),
            properties.getParticipantA().getChannelCode(),
            "U"
        );
        return inboundMessageService.handle(
            headerCodec.assemble(header, body.getBytes(StandardCharsets.UTF_8))
        );
    }
}
