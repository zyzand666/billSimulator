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
 * 贴现和回购赎回联调样例。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `DATE`、`DATE_TIME`、`businessMapper`、`messageIdService`、`headerFactory`、`headerCodec`、`inboundMessageService`、`properties`；主要入口包括 `SampleDiscountService`、`discount`、`discount`、`discount`、`redeem`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class SampleDiscountService {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter DATE_TIME =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS");
    /** 样例贴现利率固定为 2%，与报文 `DsctRt` 保持一致。 */
    private static final BigDecimal SAMPLE_DISCOUNT_RATE = new BigDecimal("0.02");
    /** 贴现计息基数：一年 360 天，期限按 30/360 规则折算月数。 */
    private static final int DISCOUNT_YEAR_DAYS = 360;
    /** 缺少票据到期日时使用的兜底期限天数（6 个月）。 */
    private static final long FALLBACK_TERM_DAYS = 180L;

    private final BusinessMapper businessMapper;
    private final MessageIdService messageIdService;
    private final TransportHeaderFactory headerFactory;
    private final TransportHeaderCodec headerCodec;
    private final InboundMessageService inboundMessageService;
    private final SimulatorProperties properties;
    private final BusinessDateProvider businessDateProvider;
    private final Clock clock;

    /**
     * 构造 `SampleDiscountService` 并保存运行期协作者。注入内容包括：业务持久化接口，用于读取或写入相关表、报文id业务组件，用于完成对应的校验、编排或持久化、传输报文头工厂，用于生成方向、参与机构和关联报文信息、报文传输格式编解码器，负责定长协议与摘要边界、inbound报文业务组件，用于完成对应的校验、编排或持久化、properties对象，类型为 `SimulatorProperties`，作为“SampleDiscountService”处理的输入、统一业务时钟，测试可注入固定时间
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param businessMapper 业务持久化接口，用于读取或写入相关表。
     * @param messageIdService 报文id业务组件，用于完成对应的校验、编排或持久化。
     * @param headerFactory 传输报文头工厂，用于生成方向、参与机构和关联报文信息。
     * @param headerCodec 报文传输格式编解码器，负责定长协议与摘要边界。
     * @param inboundMessageService inbound报文业务组件，用于完成对应的校验、编排或持久化。
     * @param properties properties对象，类型为 `SimulatorProperties`，作为“SampleDiscountService”处理的输入。
     * @param businessDateProvider 票交所业务日期提供者。
     * @param clock 统一业务时钟，测试可注入固定时间。
     */
    public SampleDiscountService(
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
     * 构造贴现样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param packageNo 30 位 CPES 票据包号。
     * @param businessCategory 票据业务类别。
     * @param sameParticipant 交易双方是否映射为同一参与机构。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    public InboundResult discount(
        String packageNo,
        String businessCategory,
        boolean sameParticipant
    ) {
        return discount(packageNo, businessCategory, sameParticipant, "ST02");
    }

    /**
     * 构造贴现样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param packageNo 30 位 CPES 票据包号。
     * @param businessCategory 票据业务类别。
     * @param sameParticipant 交易双方是否映射为同一参与机构。
     * @param settlementMode 结算mode字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    public InboundResult discount(
        String packageNo,
        String businessCategory,
        boolean sameParticipant,
        String settlementMode
    ) {
        return discount(
            packageNo,
            businessCategory,
            sameParticipant,
            settlementMode,
            null,
            null
        );
    }

    /**
     * 构造贴现样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：按目标 XSD 的节点顺序拼接业务主体、参与者、票据和签名占位字段。
     *
     * @param packageNo 30 位 CPES 票据包号。
     * @param businessCategory 票据业务类别。
     * @param sameParticipant 交易双方是否映射为同一参与机构。
     * @param settlementMode 结算mode字符串值，具体格式由对应协议字段约束。
     * @param guaranteeEnhancerChannelCode 保证enhancer相关 CPES 渠道代码。
     * @param discountGuarantorChannelCode 贴现guarantor相关 CPES 渠道代码。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    public InboundResult discount(
        String packageNo,
        String businessCategory,
        boolean sameParticipant,
        String settlementMode,
        String guaranteeEnhancerChannelCode,
        String discountGuarantorChannelCode
    ) {
        BillRecord bill = requireBill(packageNo);
        String messageId = messageIdService.nextParticipantAMessageId();
        LocalDateTime now = LocalDateTime.now(clock);
        BigDecimal discountAmount = billAmount(bill);
        BigDecimal interest = discountInterest(
            discountAmount,
            businessDateProvider.currentDate(),
            bill.getDueDate()
        );
        BigDecimal settlement = discountAmount.subtract(interest);
        LocalDate businessDate = businessDateProvider.currentDate();
        LocalDate openDate = businessDate.plusDays(1);
        LocalDate dueDate = businessDateProvider.currentDate().plusDays(30);
        String investorChannel = sameParticipant
            ? properties.getParticipantA().getChannelCode()
            : properties.getParticipantB().getChannelCode();
        String investorId = sameParticipant ? "A-DISCOUNT-INVESTOR" : "B-DISCOUNT-INVESTOR";
        String body = XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + msgId(messageId, now)
            + "<DsctOutInf>"
            + SampleParticipantXml.enterprise(
                properties.getParticipantA().getChannelCode(),
                bill.getCurrentHolderParticipantIdentifier()
            )
            + "</DsctOutInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + draftBasic(bill)
            + "<BusiInf><Dt>" + DATE.format(businessDate) + "</Dt>"
            + "<BusiCategory>" + businessCategory + "</BusiCategory>"
            + "<BnedMtmrkInf><BnedMtmrk>EM00</BnedMtmrk></BnedMtmrkInf>"
            + "<DsctRt>" + SAMPLE_DISCOUNT_RATE.toPlainString()
            + "</DsctRt><DsctInt Ccy=\"CNY\">" + money(interest) + "</DsctInt>"
            + ("BC09".equals(businessCategory)
                ? "<DsctBBOpenDt>" + DATE.format(openDate) + "</DsctBBOpenDt>"
                    + "<DsctBBDueDt>" + DATE.format(dueDate) + "</DsctBBDueDt>"
                : "")
            + "</BusiInf>"
            + "<DsctInInf>"
            + SampleParticipantXml.enterprise(investorChannel, investorId)
            + "</DsctInInf>"
            + "<SettleInf><SetMode>" + settlementMode + "</SetMode><ClrTp>CT01</ClrTp>"
            + "<SetDate>" + DATE.format(businessDateProvider.currentDate()) + "</SetDate>"
            + "<SetAmt Ccy=\"CNY\">" + money(settlement) + "</SetAmt></SettleInf>"
            + postDiscountExtensions(
                guaranteeEnhancerChannelCode,
                discountGuarantorChannelCode
            )
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        return submit("NES.007.001", body, messageId, investorChannel);
    }

    /**
     * 构造`postDiscountExtensions`样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param guaranteeEnhancerChannelCode 保证enhancer相关 CPES 渠道代码。
     * @param discountGuarantorChannelCode 贴现guarantor相关 CPES 渠道代码。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String postDiscountExtensions(
        String guaranteeEnhancerChannelCode,
        String discountGuarantorChannelCode
    ) {
        StringBuilder extensions = new StringBuilder();
        appendPostDiscountExtension(
            extensions,
            "GuaranteeEnhancerChannelCode",
            guaranteeEnhancerChannelCode
        );
        appendPostDiscountExtension(
            extensions,
            "GuaranteeEnhancerIdentifier",
            identifierFor(
                guaranteeEnhancerChannelCode,
                "GUARANTEE-ENHANCER"
            )
        );
        appendPostDiscountExtension(
            extensions,
            "DiscountGuarantorChannelCode",
            discountGuarantorChannelCode
        );
        appendPostDiscountExtension(
            extensions,
            "DiscountGuarantorIdentifier",
            identifierFor(discountGuarantorChannelCode, "DISCOUNT-GUARANTOR")
        );
        return extensions.length() == 0
            ? ""
            : "<ExtInfs>" + extensions + "</ExtInfs>";
    }

    /**
     * 构造`PostDiscountExtension`样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param xml xml对象，类型为 `StringBuilder`，作为“appendPostDiscountExtension”处理的输入。
     * @param name 名称字符串值，具体格式由对应协议字段约束。
     * @param value 待规范化、拼接或编码的输入值。
     */
    private void appendPostDiscountExtension(
        StringBuilder xml,
        String name,
        String value
    ) {
        if (value == null || value.trim().isEmpty()) {
            return;
        }
        xml.append("<ExtInf><Name>").append(name)
            .append("</Name><Value>").append(value.trim())
            .append("</Value></ExtInf>");
    }

    /**
     * 构造标识样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param channelCode CPES 参与机构渠道代码。
     * @param suffix suffix字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String identifierFor(String channelCode, String suffix) {
        if (channelCode == null || channelCode.trim().isEmpty()) {
            return null;
        }
        String prefix = properties.getParticipantA().getChannelCode()
            .equals(channelCode.trim())
            ? "A-"
            : "B-";
        return prefix + suffix;
    }

    /**
     * 构造赎回样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：按目标 XSD 的节点顺序拼接业务主体、参与者、票据和签名占位字段。
     *
     * @param packageNo 30 位 CPES 票据包号。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    public InboundResult redeem(String packageNo) {
        BillRecord bill = requireBill(packageNo);
        String investorChannel = properties.getParticipantB().getChannelCode();
        String messageId = messageIdService.nextChannelMessageId(
            investorChannel,
            properties.getParticipantB().getParticipantCode()
        );
        LocalDateTime now = LocalDateTime.now(clock);
        BigDecimal discountAmount = billAmount(bill);
        BigDecimal interest = discountInterest(
            discountAmount,
            businessDateProvider.currentDate(),
            bill.getDueDate()
        );
        BigDecimal settlement = discountAmount.subtract(interest);
        String body = XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + msgId(messageId, now)
            + "<DsctInInf>"
            + SampleParticipantXml.direct(
                properties.getParticipantB().getChannelCode(),
                "B-DISCOUNT-INVESTOR"
            )
            + "</DsctInInf>"
            + draftBasic(bill)
            + "<BusiInf><Dt>" + DATE.format(businessDateProvider.currentDate()) + "</Dt>"
            + "<BusiCategory>BC10</BusiCategory>"
            + "<BnedMtmrkInf><BnedMtmrk>EM00</BnedMtmrk></BnedMtmrkInf>"
            + "<DsctBBRt>" + SAMPLE_DISCOUNT_RATE.toPlainString() + "</DsctBBRt>"
            + "<DsctBBInt Ccy=\"CNY\">" + money(interest) + "</DsctBBInt></BusiInf>"
            + "<SettleInf><SetMode>ST02</SetMode><ClrTp>CT01</ClrTp>"
            + "<SetDate>" + DATE.format(businessDateProvider.currentDate()) + "</SetDate>"
            + "<SetAmt Ccy=\"CNY\">" + money(settlement) + "</SetAmt></SettleInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        TransportHeader redemptionHeader = headerFactory.outgoing(
            "NES.008.001",
            messageId,
            investorChannel,
            properties.getExchangeChannelCode(),
            investorChannel,
            properties.getParticipantA().getChannelCode(),
            "U"
        );
        return inboundMessageService.handle(
            headerCodec.assemble(
                redemptionHeader,
                body.getBytes(StandardCharsets.UTF_8)
            )
        );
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
    private InboundResult submit(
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

    /**
     * 构造`Basic`样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * @param bill 票据对象，类型为 `BillRecord`，作为“draftBasic”处理的输入。
     *
     * @return 返回生成的报文文本或业务标识。
     */
    /**
     * 发送部分贴现样例，拆出低序号区间。
     *
     * @param packageNo 票据包号。
     * @param businessCategory 业务类别。
     * @param rangeEnd 贴现子票区间结束序号。
     *
     * @return 返回处理结果。
     */
    public InboundResult discountPartial(
        String packageNo,
        String businessCategory,
        long rangeEnd
    ) {
        BillRecord bill = requireBill(packageNo);
        long start = bill.getRangeStartNo();
        BigDecimal standard = bill.getStandardAmount();
        BigDecimal amount = standard.multiply(
            BigDecimal.valueOf(rangeEnd - start + 1)
        );
        String messageId = messageIdService.nextParticipantAMessageId();
        LocalDateTime now = LocalDateTime.now(clock);
        BigDecimal interest = discountInterest(
            amount,
            businessDateProvider.currentDate(),
            bill.getDueDate()
        );
        BigDecimal settlement = amount.subtract(interest);
        LocalDate businessDate = businessDateProvider.currentDate();
        String investorChannel = properties.getParticipantB().getChannelCode();
        String body = XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + msgId(messageId, now)
            + "<DsctOutInf>"
            + SampleParticipantXml.enterprise(
                properties.getParticipantA().getChannelCode(),
                bill.getCurrentHolderParticipantIdentifier()
            )
            + "</DsctOutInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + draftBasic(bill, start, rangeEnd)
            + "<BusiInf><Dt>" + DATE.format(businessDate) + "</Dt>"
            + "<BusiCategory>" + businessCategory + "</BusiCategory>"
            + "<BnedMtmrkInf><BnedMtmrk>EM00</BnedMtmrk></BnedMtmrkInf>"
            + "<DsctRt>" + SAMPLE_DISCOUNT_RATE.toPlainString()
            + "</DsctRt><DsctInt Ccy=\"CNY\">" + money(interest) + "</DsctInt>"
            + "</BusiInf>"
            + "<DsctInInf>"
            + SampleParticipantXml.enterprise(investorChannel, "B-DISCOUNT-INVESTOR")
            + "</DsctInInf>"
            + "<SettleInf><SetMode>ST02</SetMode><ClrTp>CT01</ClrTp>"
            + "<SetDate>" + DATE.format(businessDateProvider.currentDate()) + "</SetDate>"
            + "<SetAmt Ccy=\"CNY\">" + money(settlement)
            + "</SetAmt></SettleInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        return submit("NES.007.001", body, messageId, investorChannel);
    }

    private String draftBasic(BillRecord bill) {
        long start = bill.getRangeStartNo() == null ? 1L : bill.getRangeStartNo();
        long end = bill.getRangeEndNo() == null
            ? start
            : bill.getRangeEndNo();
        return draftBasic(bill, start, end);
    }

    /**
     * 构造指定区间的票据基本信息。
     *
     * @param bill 票据。
     * @param start 起始序号。
     * @param end 结束序号。
     *
     * @return 返回 XML 片段。
     */
    private String draftBasic(BillRecord bill, long start, long end) {
        String range = bill.getRangeStartNo() == null
            ? "0"
            : String.format("%012d,%012d", start, end);
        BigDecimal standard = bill.getStandardAmount() == null
            ? bill.getFaceAmount()
            : bill.getStandardAmount();
        BigDecimal amount = standard.multiply(BigDecimal.valueOf(end - start + 1));
        return "<DraftBasicInf><CdNo>" + bill.getPackageNo() + "</CdNo>"
            + "<CdRange>" + range + "</CdRange>"
            + "<CdAmt Ccy=\"CNY\">" + money(amount) + "</CdAmt>"
            + "<StdAmt Ccy=\"CNY\">" + money(standard) + "</StdAmt>"
            + "</DraftBasicInf>";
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

    /**
     * 按票据标准金额和区间长度计算整包票面金额。
     *
     * <p>实现要点：区间每增加 1 对应一个标准金额单位（0.01 元）；区间缺失时按单张票据处理，
     * 保证样例报文的 `CdAmt` 与 `StdAmt` 始终满足金额换算关系。
     *
     * @param bill 票据主档记录。
     *
     * @return 返回整包票面金额。
     */
    private BigDecimal billAmount(BillRecord bill) {
        long start = bill.getRangeStartNo() == null ? 1L : bill.getRangeStartNo();
        long end = bill.getRangeEndNo() == null ? start : bill.getRangeEndNo();
        BigDecimal standard = bill.getStandardAmount() == null
            ? bill.getFaceAmount()
            : bill.getStandardAmount();
        return standard.multiply(BigDecimal.valueOf(end - start + 1));
    }

    /**
     * 按 2% 样例利率和 30/360 计息规则计算贴现利息。
     *
     * <p>实现要点：期限取结算日到票据到期日的 30/360 折算天数，利息 = 金额 × 利率 × 天数 ÷ 360，
     * 按四舍五入保留两位小数。样例报文必须使用同一利息计算 `SetAmt`，保证
     * “实付金额 = 票面金额 - 贴现利息”，不得再写死 0.01 或按比例折算。
     *
     * @param amount 贴现范围内的票面金额。
     * @param settlementDate 贴现结算日。
     * @param dueDate 票据到期日。
     *
     * @return 返回保留两位小数的贴现利息。
     */
    private BigDecimal discountInterest(
        BigDecimal amount,
        LocalDate settlementDate,
        LocalDate dueDate
    ) {
        if (amount == null || amount.signum() <= 0) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        long days = dayCount30x360(settlementDate, dueDate);
        return amount
            .multiply(SAMPLE_DISCOUNT_RATE)
            .multiply(BigDecimal.valueOf(days))
            .divide(BigDecimal.valueOf(DISCOUNT_YEAR_DAYS), 2, RoundingMode.HALF_UP);
    }

    /**
     * 计算 30/360 规则下的期限天数。
     *
     * <p>实现要点：按每年 360 天、每月 30 天折算日期差；到期日缺失时使用 6 个月兜底，
     * 结算日缺失或日期倒挂时返回 0，避免产生负利息或反向结算金额。
     *
     * @param from 起始日期，通常为贴现结算日。
     * @param to 结束日期，通常为票据到期日。
     *
     * @return 返回折算后的期限天数。
     */
    private static long dayCount30x360(LocalDate from, LocalDate to) {
        if (from == null) {
            return 0L;
        }
        if (to == null) {
            return FALLBACK_TERM_DAYS;
        }
        long fromDays = from.getYear() * 360L
            + from.getMonthValue() * 30L
            + Math.min(from.getDayOfMonth(), 30);
        long toDays = to.getYear() * 360L
            + to.getMonthValue() * 30L
            + Math.min(to.getDayOfMonth(), 30);
        return Math.max(toDays - fromDays, 0L);
    }
}
