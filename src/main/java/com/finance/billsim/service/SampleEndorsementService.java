package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.protocol.TransportHeaderCodec;
import com.finance.billsim.protocol.XmlDeclarations;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import org.springframework.stereotype.Service;

/**
 * 背书转让联调样例。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `DATE`、`DATE_TIME`、`businessMapper`、`messageIdService`、`headerFactory`、`headerCodec`、`inboundMessageService`、`properties`；主要入口包括 `SampleEndorsementService`、`send`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class SampleEndorsementService {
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
     * 构造 `SampleEndorsementService` 并保存运行期协作者。注入内容包括：业务持久化接口，用于读取或写入相关表、报文id业务组件，用于完成对应的校验、编排或持久化、传输报文头工厂，用于生成方向、参与机构和关联报文信息、报文传输格式编解码器，负责定长协议与摘要边界、inbound报文业务组件，用于完成对应的校验、编排或持久化、properties对象，类型为 `SimulatorProperties`，作为“SampleEndorsementService”处理的输入、统一业务时钟，测试可注入固定时间
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param businessMapper 业务持久化接口，用于读取或写入相关表。
     * @param messageIdService 报文id业务组件，用于完成对应的校验、编排或持久化。
     * @param headerFactory 传输报文头工厂，用于生成方向、参与机构和关联报文信息。
     * @param headerCodec 报文传输格式编解码器，负责定长协议与摘要边界。
     * @param inboundMessageService inbound报文业务组件，用于完成对应的校验、编排或持久化。
     * @param properties properties对象，类型为 `SimulatorProperties`，作为“SampleEndorsementService”处理的输入。
     * @param businessDateProvider 票交所业务日期提供者。
     * @param clock 统一业务时钟，测试可注入固定时间。
     */
    public SampleEndorsementService(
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
     * 把已组装样例报文交给统一入站入口或目标渠道，并返回受理结果。
     *
     * <p>实现要点：返回前先生成符合样例业务场景的报文，再把原始字节交给统一入站流程完成协议和业务处理。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param sameParticipant 交易双方是否映射为同一参与机构。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    public InboundResult send(boolean sameParticipant) {
        return send(null, sameParticipant);
    }

    /**
     * 发送指定票据的背书样例。
     *
     * <p>实现要点：packageNo 为空时沿用“第一张机构 A 可流通票据”；指定票据时直接读取该票，
     * 用于验证不得转让、部分背书和拆包等场景，票据状态和转让标记仍由入站处理器校验。
     *
     * @param packageNo 票据包号；为空时自动选择第一张机构 A 可流通票据。
     * @param sameParticipant 交易双方是否映射为同一参与机构。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    public InboundResult send(String packageNo, boolean sameParticipant) {
        BillRecord bill = resolveBill(packageNo);
        if (bill == null) {
            throw new BusinessValidationException("DEMO_BILL_EXHAUSTED", "没有可供演示的机构 A 可流通票据");
        }

        String messageId = messageIdService.nextParticipantAMessageId();
        LocalDateTime now = LocalDateTime.now(clock);
        String endorseeChannel = sameParticipant
            ? properties.getParticipantA().getChannelCode()
            : properties.getParticipantB().getChannelCode();
        String endorseeName = sameParticipant
            ? ("C-CORP".equals(bill.getCurrentHolderParticipantIdentifier()) ? "A-CORP" : "C-CORP")
            : "B-CORP";
        String body = sampleBody(
            messageId,
            now,
            bill,
            endorseeChannel,
            endorseeName,
            bill.getRangeEndNo(),
            bill.getFaceAmount()
        );
        TransportHeader header = headerFactory.outgoing(
            "NES.006.001",
            messageId,
            properties.getParticipantA().getChannelCode(),
            properties.getExchangeChannelCode(),
            properties.getParticipantA().getChannelCode(),
            endorseeChannel,
            "U"
        );
        byte[] payload = headerCodec.assemble(header, body.getBytes(StandardCharsets.UTF_8));
        return inboundMessageService.handle(payload);
    }

    /**
     * 发送部分背书样例，拆出从持有起始序号到指定结束序号的低序号区间。
     *
     * <p>实现要点：委托带包号的重载，默认选择第一张机构 A 可流通票据，保持原联调入口不变。
     *
     * @param rangeEnd 部分背书结束序号。
     *
     * @return 返回本次处理的统一结果。
     */
    public InboundResult sendPartial(long rangeEnd) {
        return sendPartial(null, rangeEnd);
    }

    /**
     * 发送指定票据的部分背书样例。
     *
     * <p>实现要点：按包号或默认规则选择票据，按起始序号到 rangeEnd 计算子票区间和金额，
     * 再交给统一入站流程校验状态、权属、转让标记和区间边界。
     *
     * @param packageNo 票据包号；为空时自动选择第一张机构 A 可流通票据。
     * @param rangeEnd 部分背书结束序号。
     *
     * @return 返回本次处理的统一结果。
     */
    public InboundResult sendPartial(String packageNo, long rangeEnd) {
        BillRecord bill = resolveBill(packageNo);
        if (bill == null || bill.getRangeStartNo() == null) {
            throw new BusinessValidationException("DEMO_BILL_EXHAUSTED", "没有可拆分的机构 A 流通票据");
        }
        long units = rangeEnd - bill.getRangeStartNo() + 1;
        BigDecimal standard = bill.getStandardAmount() == null
            ? BillAmountRules.STANDARD_AMOUNT
            : bill.getStandardAmount();
        BigDecimal amount = standard.multiply(BigDecimal.valueOf(units));
        String messageId = messageIdService.nextParticipantAMessageId();
        LocalDateTime now = LocalDateTime.now(clock);
        String endorseeChannel = properties.getParticipantB().getChannelCode();
        String body = sampleBody(
            messageId,
            now,
            bill,
            endorseeChannel,
            "B-CORP",
            rangeEnd,
            amount
        );
        TransportHeader header = headerFactory.outgoing(
            "NES.006.001",
            messageId,
            properties.getParticipantA().getChannelCode(),
            properties.getExchangeChannelCode(),
            properties.getParticipantA().getChannelCode(),
            endorseeChannel,
            "U"
        );
        return inboundMessageService.handle(
            headerCodec.assemble(header, body.getBytes(StandardCharsets.UTF_8))
        );
    }

    /**
     * 按包号或默认规则选择背书目标票据。
     *
     * <p>实现要点：packageNo 非空时按包号精确读取，用于不得转让和拆包场景；为空时沿用
     * 第一张机构 A 可流通票据。
     *
     * @param packageNo 票据包号，允许为空。
     *
     * @return 目标票据；不存在时返回 null。
     */
    private BillRecord resolveBill(String packageNo) {
        if (packageNo == null || packageNo.trim().isEmpty()) {
            return businessMapper.findFirstTransferableBill(
                properties.getParticipantA().getParticipantCode()
            );
        }
        return businessMapper.findBillByPackageNo(packageNo.trim());
    }

    /**
     * 构造样例报文体样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：按目标 XSD 的节点顺序拼接业务主体、参与者、票据和签名占位字段。
     *
     * @param messageId 本次报文或传输消息的业务标识。
     * @param now now业务时间。
     * @param bill 票据对象，类型为 `BillRecord`，作为“sampleBody”处理的输入。
     * @param endorseeChannel endorsee渠道字符串值，具体格式由对应协议字段约束。
     * @param endorseeIdentifier endorsee相关主体识别代码。
     * @param rangeEnd 背书本子票区间的截止序号。
     * @param amount 背书金额，按子票区间单位数乘以标准金额计算。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String sampleBody(
        String messageId,
        LocalDateTime now,
        BillRecord bill,
        String endorseeChannel,
        String endorseeIdentifier,
        long rangeEnd,
        BigDecimal amount
    ) {
        long start = bill.getRangeStartNo() == null ? 1L : bill.getRangeStartNo();
        String subrange = String.format("%012d,%012d", start, rangeEnd);
        return XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + "<MsgId><Id>" + messageId + "</Id><CreDtTm>" + DATE_TIME.format(now) + "</CreDtTm></MsgId>"
            + "<BedInf>"
            + SampleParticipantXml.enterprise(
                properties.getParticipantA().getChannelCode(),
                "A-CORP"
            )
            + "</BedInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + "<DraftBasicInf><CdNo>" + bill.getPackageNo() + "</CdNo>"
            + "<CdRange>" + subrange + "</CdRange>"
            + "<CdAmt Ccy=\"CNY\">" + amount.setScale(2).toPlainString()
            + "</CdAmt><StdAmt Ccy=\"CNY\">"
            + (bill.getStandardAmount() == null
                ? BillAmountRules.STANDARD_AMOUNT
                : bill.getStandardAmount()).setScale(2).toPlainString()
            + "</StdAmt></DraftBasicInf>"
            + "<BusiInf><Dt>" + DATE.format(businessDateProvider.currentDate()) + "</Dt>"
            + "<BusiCategory>BC07</BusiCategory>"
            + "<BnedMtmrkInf><BnedMtmrk>EM00</BnedMtmrk></BnedMtmrkInf></BusiInf>"
            + "<BBedInf>"
            + SampleParticipantXml.enterprise(endorseeChannel, endorseeIdentifier)
            + "</BBedInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
    }
}
