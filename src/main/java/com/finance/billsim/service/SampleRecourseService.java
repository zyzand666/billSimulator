package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.RecourseRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.RecourseMapper;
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
 * 追索、同意清偿和冻结联调样例。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `DATE`、`DATE_TIME`、`businessMapper`、`subjectMapper`、`messageMapper`、`recourseMapper`、`messageIdService`、`headerFactory`、`headerCodec`；主要入口包括 `SampleRecourseService`、`createEligibleBill`、`recourseSample`、`recourseSample`、`settlementSample`、`settlementSample`、`settlementSample`、`freezeSample`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class SampleRecourseService {
    private static final DateTimeFormatter DATE =
        DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter DATE_TIME =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS");

    private final BusinessMapper businessMapper;
    private final BusinessSubjectMapper subjectMapper;
    private final MessageMapper messageMapper;
    private final RecourseMapper recourseMapper;
    private final MessageIdService messageIdService;
    private final TransportHeaderFactory headerFactory;
    private final TransportHeaderCodec headerCodec;
    private final InboundMessageService inboundMessageService;
    private final SimulatorProperties properties;
    private final BusinessDateProvider businessDateProvider;
    private final Clock clock;

    /**
     * 构造 `SampleRecourseService` 并保存运行期协作者。注入内容包括：业务持久化接口，用于读取或写入相关表、报文持久化接口，用于读取或写入相关表、追索持久化接口，用于读取或写入相关表、报文id业务组件，用于完成对应的校验、编排或持久化、传输报文头工厂，用于生成方向、参与机构和关联报文信息、报文传输格式编解码器，负责定长协议与摘要边界、inbound报文业务组件，用于完成对应的校验、编排或持久化、properties对象，类型为 `SimulatorProperties`，作为“SampleRecourseService”处理的输入、统一业务时钟，测试可注入固定时间
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param businessMapper 业务持久化接口，用于读取或写入相关表。
     * @param subjectMapper 主体持久化接口，用于区分企业承兑人和直接机构参与者。
     * @param messageMapper 报文持久化接口，用于读取或写入相关表。
     * @param recourseMapper 追索持久化接口，用于读取或写入相关表。
     * @param messageIdService 报文id业务组件，用于完成对应的校验、编排或持久化。
     * @param headerFactory 传输报文头工厂，用于生成方向、参与机构和关联报文信息。
     * @param headerCodec 报文传输格式编解码器，负责定长协议与摘要边界。
     * @param inboundMessageService inbound报文业务组件，用于完成对应的校验、编排或持久化。
     * @param properties properties对象，类型为 `SimulatorProperties`，作为“SampleRecourseService”处理的输入。
     * @param businessDateProvider 票交所业务日期提供者。
     * @param clock 统一业务时钟，测试可注入固定时间。
     */
    public SampleRecourseService(
        BusinessMapper businessMapper,
        BusinessSubjectMapper subjectMapper,
        MessageMapper messageMapper,
        RecourseMapper recourseMapper,
        MessageIdService messageIdService,
        TransportHeaderFactory headerFactory,
        TransportHeaderCodec headerCodec,
        InboundMessageService inboundMessageService,
        SimulatorProperties properties,
        BusinessDateProvider businessDateProvider,
        Clock clock
    ) {
        this.businessMapper = businessMapper;
        this.subjectMapper = subjectMapper;
        this.messageMapper = messageMapper;
        this.recourseMapper = recourseMapper;
        this.messageIdService = messageIdService;
        this.headerFactory = headerFactory;
        this.headerCodec = headerCodec;
        this.inboundMessageService = inboundMessageService;
        this.properties = properties;
        this.businessDateProvider = businessDateProvider;
        this.clock = clock;
    }

    /**
     * 构造`EligibleBill`样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系；计算并写入新的业务状态、流通标志、持票人或限制字段；按 0.01 元标准金额和包含端点的子票区间规则处理金融数值；把新建记录写入数据库并保留业务关联。
     *
     * @return 返回读取、创建或更新后的 `BillRecord` 记录。
     */
    public BillRecord createEligibleBill() {
        LocalDate today = businessDateProvider.currentDate();
        BillRecord bill = new BillRecord();
        bill.setPackageNo(messageIdService.nextBillPackageNo(
            '5',
            properties.getParticipantA().getSystemBankCode()
        ));
        bill.setOriginalPackageNo(bill.getPackageNo());
        bill.setRangeStartNo(1L);
        bill.setRangeEndNo(50000L);
        bill.setMediaCode("ME02");
        bill.setBillType("AC01");
        bill.setBillSource("CS02");
        bill.setFaceAmount(new BigDecimal("500.00"));
        bill.setStandardAmount(BillAmountRules.STANDARD_AMOUNT);
        bill.setIssueDate(today.minusMonths(1));
        bill.setDueDate(today.plusMonths(1));
        bill.setBillStatus("已收票");
        bill.setCirculationFlag("可流通");
        bill.setRiskStatus("RS00");
        bill.setTransferabilityMark("EM00");
        bill.setCurrentHolderParticipantCode(properties.getParticipantA().getParticipantCode());
        bill.setCurrentHolderParticipantIdentifier("A-CORP");
        bill.setCurrentHolderChannelCode(properties.getParticipantA().getChannelCode());
        bill.setDrawerParticipantCode(properties.getParticipantA().getParticipantCode());
        bill.setDrawerParticipantIdentifier("A-CORP");
        bill.setDrawerChannelCode(properties.getParticipantA().getChannelCode());
        bill.setAcceptorParticipantCode(properties.getParticipantB().getParticipantCode());
        bill.setAcceptorParticipantIdentifier(
            properties.getParticipantB().getParticipantCode()
        );
        bill.setAcceptorChannelCode(properties.getParticipantB().getChannelCode());
        bill.setPayeeParticipantCode(properties.getParticipantA().getParticipantCode());
        bill.setPayeeParticipantIdentifier("A-CORP");
        bill.setPayeeChannelCode(properties.getParticipantA().getChannelCode());
        bill.setSplitFlag(1);
        bill.setFrozenFlag(0);
        bill.setStopPaymentFlag(0);
        bill.setSettledFlag(0);
        businessMapper.insertBill(bill);
        return businessMapper.findBillById(bill.getId());
    }

    /**
     * 构造追索样例样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param packageNo 30 位 CPES 票据包号。
     * @param businessCategory 票据业务类别。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    public InboundResult recourseSample(String packageNo, String businessCategory) {
        return recourseSample(packageNo, businessCategory, false);
    }

    /**
     * 构造追索样例样例报文并提交到统一入站入口，返回受理状态、消息实例和业务错误说明。
     *
     * <p>实现要点：返回前先生成符合样例业务场景的报文，再把原始字节交给统一入站流程完成协议和业务处理。
     *
     * @param packageNo 30 位 CPES 票据包号。
     * @param businessCategory 票据业务类别。
     * @param autoRecoursee 是否自动recoursee的开关。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    public InboundResult recourseSample(
        String packageNo,
        String businessCategory,
        boolean autoRecoursee
    ) {
        BillRecord bill = packageNo == null || packageNo.isEmpty()
            ? createEligibleBill()
            : requireBill(packageNo);
        String recourserChannel = bill.getCurrentHolderChannelCode();
        String recourserIdentifier = bill.getCurrentHolderParticipantIdentifier();
        String messageParticipant = recourserIdentifier != null
            && recourserIdentifier.matches("[0-9]{9}")
            ? recourserIdentifier
            : "000000000";
        String messageId = messageIdService.nextChannelMessageId(
            recourserChannel,
            messageParticipant
        );
        LocalDateTime now = LocalDateTime.now(clock);
        String body = XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + msgId(messageId, now)
            + "<RecerInf>"
            + SampleParticipantXml.enterprise(
                recourserChannel,
                bill.getCurrentHolderParticipantIdentifier()
            )
            + "</RecerInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + draftBasic(bill)
            + "<BusiInf><Dt>" + DATE.format(businessDateProvider.currentDate()) + "</Dt>"
            + "<BusiCategory>" + businessCategory + "</BusiCategory></BusiInf>"
            + (autoRecoursee
                ? ""
                : "<RecorInf>"
                    + participantXml(
                        bill.getAcceptorChannelCode(),
                        bill.getAcceptorParticipantIdentifier()
                    )
                    + "</RecorInf>")
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        TransportHeader header = headerFactory.outgoing(
            "NES.012.001",
            messageId,
            recourserChannel,
            properties.getExchangeChannelCode(),
            recourserChannel,
            properties.getExchangeChannelCode(),
            "U"
        );
        return inboundMessageService.handle(
            headerCodec.assemble(header, body.getBytes(StandardCharsets.UTF_8))
        );
    }

    /**
     * 构造`tlementSample`样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param originalMessageId 需要关联或应答的原报文标识。
     * @param partial 是否仅处理部分子票区间或部分金额。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    public InboundResult settlementSample(String originalMessageId, boolean partial) {
        return settlementSample(
            originalMessageId,
            partial,
            "ST01",
            PaymentClearingService.SUCCEEDED
        );
    }

    /**
     * 构造`tlementSample`样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param originalMessageId 需要关联或应答的原报文标识。
     * @param partial 是否仅处理部分子票区间或部分金额。
     * @param settlementMode 结算mode字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    public InboundResult settlementSample(
        String originalMessageId,
        boolean partial,
        String settlementMode
    ) {
        return settlementSample(
            originalMessageId,
            partial,
            settlementMode,
            PaymentClearingService.SUCCEEDED
        );
    }

    /**
     * 构造`tlementSample`样例报文并提交到统一入站入口，返回受理状态、消息实例和业务错误说明。
     *
     * <p>实现要点：返回前先生成符合样例业务场景的报文，再把原始字节交给统一入站流程完成协议和业务处理。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param originalMessageId 需要关联或应答的原报文标识。
     * @param partial 是否仅处理部分子票区间或部分金额。
     * @param settlementMode 结算mode字符串值，具体格式由对应协议字段约束。
     * @param clearingOutcome 清算结果，用于模拟成功或失败分支。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    public InboundResult settlementSample(
        String originalMessageId,
        boolean partial,
        String settlementMode,
        String clearingOutcome
    ) {
        MessageRecord application = messageMapper.findByMessageId(originalMessageId);
        if (application == null || !"NES.012.001".equals(application.getMessageCode())) {
            throw new BusinessValidationException(
                "RECOURSE_APPLICATION_NOT_FOUND",
                "追索通知报文不存在"
            );
        }
        BillRecord bill = requireBill(application.getBusinessPackageNo());
        RecourseRecord recourse = recourseMapper
            .findRecourseByApplicationMessageInstanceId(application.getId());
        if (recourse == null) {
            throw new BusinessValidationException(
                "RECOURSE_RECORD_NOT_FOUND",
                "追索主记录不存在"
            );
        }
        String messageId = messageIdService.nextVirtualBMessageId();
        LocalDateTime now = LocalDateTime.now(clock);
        long end = partial ? 100L : bill.getRangeEndNo();
        String subrange = String.format("%012d,%012d", 1L, end);
        BigDecimal amount = BillAmountRules.amountForRange(subrange);
        String body = XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + msgId(messageId, now)
            + "<OrgnlMsgId><Id>" + application.getMessageId() + "</Id>"
            + "<CreDtTm>" + DATE_TIME.format(application.getMessageCreatedAt())
            + "</CreDtTm></OrgnlMsgId>"
            + "<RecorInf>"
            + participantXml(
                recourse.getRecourseeChannelCode(),
                recourse.getRecourseeIdentifier()
            )
            + "</RecorInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + "<DraftBasicInf><CdNo>" + bill.getPackageNo() + "</CdNo>"
            + "<CdRange>" + subrange + "</CdRange>"
            + "<CdAmt Ccy=\"CNY\">" + money(amount) + "</CdAmt>"
            + "<StdAmt Ccy=\"CNY\">0.01</StdAmt></DraftBasicInf>"
            + "<BusiInf><Dt>" + DATE.format(businessDateProvider.currentDate()) + "</Dt>"
            + "<BusiCategory>BC16</BusiCategory></BusiInf>"
            + "<SettleInf><SetMode>" + settlementMode
            + "</SetMode><ClrTp>CT01</ClrTp>"
            + "<SetDate>" + DATE.format(businessDateProvider.currentDate()) + "</SetDate>"
            + "<SetAmt Ccy=\"CNY\">" + money(amount) + "</SetAmt>"
            + "<AcctInf><AcctName>"
            + settlementAccountName(recourse)
            + "</AcctName><AcctNo>"
            + settlementAccountNo(recourse)
            + "</AcctNo><BrId>"
            + recourse.getRecourseeParticipantCode()
            + "</BrId></AcctInf></SettleInf>"
            + "<ExtInfs><ExtInf><Name>ClearingOutcome</Name><Value>"
            + clearingOutcome
            + "</Value></ExtInf></ExtInfs>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        TransportHeader header = headerFactory.outgoing(
            "NES.013.001",
            messageId,
            recourse.getRecourseeChannelCode(),
            properties.getExchangeChannelCode(),
            recourse.getRecourseeChannelCode(),
            recourse.getRecourserChannelCode(),
            "U"
        );
        return inboundMessageService.handle(
            headerCodec.assemble(header, body.getBytes(StandardCharsets.UTF_8))
        );
    }

    /**
     * 构造冻结样例样例报文并提交到统一入站入口，返回受理状态、消息实例和业务错误说明。
     *
     * <p>实现要点：返回前先生成符合样例业务场景的报文，再把原始字节交给统一入站流程完成协议和业务处理。
     *
     * @param packageNo 30 位 CPES 票据包号。
     * @param release 是否执行解冻而非冻结。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    public InboundResult freezeSample(String packageNo, boolean release) {
        BillRecord bill = requireBill(packageNo);
        String messageId = messageIdService.nextVirtualBMessageId();
        LocalDateTime now = LocalDateTime.now(clock);
        String action = release ? "ST02" : "ST01";
        String body = XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + msgId(messageId, now)
            + "<MaintInf>"
            + participantXml(
                bill.getAcceptorChannelCode(),
                bill.getAcceptorParticipantIdentifier()
            )
            + "</MaintInf>"
            + draftBasic(bill)
            + "<BusiInf><Dt>" + DATE.format(businessDateProvider.currentDate()) + "</Dt>"
            + "<BusiCategory>BC17</BusiCategory>"
            + "<RgtType>" + action + "</RgtType>"
            + "<StpRlvDt>" + DATE.format(businessDateProvider.currentDate()) + "</StpRlvDt>"
            + "<AttInfs><AttInf><AttType>FT07</AttType>"
            + "<AttBtNo>FT" + action + now.format(DateTimeFormatter.ofPattern("yyyyMMdd"))
            + "000001000000000000"
            + "</AttBtNo></AttInf></AttInfs></BusiInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        TransportHeader header = headerFactory.outgoing(
            "CIM.023.001",
            messageId,
            properties.getParticipantB().getChannelCode(),
            properties.getExchangeChannelCode(),
            properties.getParticipantB().getChannelCode(),
            properties.getParticipantB().getChannelCode(),
            "U"
        );
        return inboundMessageService.handle(
            headerCodec.assemble(header, body.getBytes(StandardCharsets.UTF_8))
        );
    }

    /**
     * 按主数据类型生成企业或直接机构参与者 XML 片段。
     *
     * <p>实现要点：按渠道和识别代码查询机构主数据，命中时生成直接参与者节点，
     * 否则按企业客户节点生成样例报文。
     *
     * @param channelCode 业务办理渠道代码。
     * @param identifier 企业或机构参与者识别代码。
     *
     * @return 返回可直接写入参与者容器的 XML 片段。
     */
    private String participantXml(String channelCode, String identifier) {
        return subjectMapper.findBranch(channelCode, identifier) == null
            ? SampleParticipantXml.enterprise(channelCode, identifier)
            : SampleParticipantXml.direct(channelCode, identifier);
    }

    /**
     * 解析追索清偿账户名称，银行承兑人使用机构名称。
     *
     * <p>实现要点：按追索对象渠道和识别代码查询机构主数据，命中时取机构全称，
     * 否则使用企业客户识别代码作为测试账户名称。
     *
     * @param recourse 追索主记录。
     *
     * @return 返回企业客户名称或机构全称。
     */
    private String settlementAccountName(RecourseRecord recourse) {
        if (subjectMapper.findBranch(
            recourse.getRecourseeChannelCode(),
            recourse.getRecourseeIdentifier()
        ) != null) {
            return subjectMapper.findBranch(
                recourse.getRecourseeChannelCode(),
                recourse.getRecourseeIdentifier()
            ).getFullNameZh();
        }
        return recourse.getRecourseeIdentifier();
    }

    /**
     * 解析追索清偿账号；直接机构参与者使用其参与者代码作为测试账号。
     *
     * <p>实现要点：返回追索对象中已持久化的被追索人参与者代码，不另行生成账号。
     *
     * @param recourse 追索主记录。
     *
     * @return 返回清算账户号码。
     */
    private String settlementAccountNo(RecourseRecord recourse) {
        return recourse.getRecourseeParticipantCode();
    }

    /**
     * 构造`Basic`样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param bill 票据对象，类型为 `BillRecord`，作为“draftBasic”处理的输入。
     *
     * @return 返回生成的报文文本或业务标识。
     */
    private String draftBasic(BillRecord bill) {
        return "<DraftBasicInf><CdNo>" + bill.getPackageNo() + "</CdNo>"
            + "<CdRange>" + String.format(
                "%012d,%012d",
                bill.getRangeStartNo(),
                bill.getRangeEndNo()
            ) + "</CdRange>"
            + "<CdAmt Ccy=\"CNY\">" + money(bill.getFaceAmount()) + "</CdAmt>"
            + "<StdAmt Ccy=\"CNY\">0.01</StdAmt></DraftBasicInf>";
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
            throw new BusinessValidationException(
                "BILL_NOT_FOUND",
                "票据不存在：" + packageNo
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
}
