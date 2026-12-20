package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.EnterpriseCustomerRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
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
 * 提示收票、保证、质押、增信和追索基础样例。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `DATE`、`DATE_TIME`、`businessMapper`、`messageIdService`、`headerFactory`、`headerCodec`、`inboundMessageService`、`properties`；主要入口包括 `SampleApprovalService`、`issueAcceptedBill`、`collect`、`collectionPayload`、`guarantee`、`guaranteePayload`、`pledge`、`pledgePayload`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class SampleApprovalService {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS");

    private final BusinessMapper businessMapper;
    private final BusinessSubjectMapper subjectMapper;
    private final MessageIdService messageIdService;
    private final TransportHeaderFactory headerFactory;
    private final TransportHeaderCodec headerCodec;
    private final InboundMessageService inboundMessageService;
    private final SimulatorProperties properties;
    private final BusinessDateProvider businessDateProvider;
    private final Clock clock;

    /**
     * 构造 `SampleApprovalService` 并保存运行期协作者。注入内容包括：业务持久化接口，用于读取或写入相关表、报文id业务组件，用于完成对应的校验、编排或持久化、传输报文头工厂，用于生成方向、参与机构和关联报文信息、报文传输格式编解码器，负责定长协议与摘要边界、inbound报文业务组件，用于完成对应的校验、编排或持久化、properties对象，类型为 `SimulatorProperties`，作为“SampleApprovalService”处理的输入、统一业务时钟，测试可注入固定时间
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param businessMapper 业务持久化接口，用于读取或写入相关表。
     * @param subjectMapper 业务主体持久化接口，用于解析已报备企业和机构。
     * @param messageIdService 报文id业务组件，用于完成对应的校验、编排或持久化。
     * @param headerFactory 传输报文头工厂，用于生成方向、参与机构和关联报文信息。
     * @param headerCodec 报文传输格式编解码器，负责定长协议与摘要边界。
     * @param inboundMessageService inbound报文业务组件，用于完成对应的校验、编排或持久化。
     * @param properties properties对象，类型为 `SimulatorProperties`，作为“SampleApprovalService”处理的输入。
     * @param businessDateProvider 票交所业务日期提供者。
     * @param clock 统一业务时钟，测试可注入固定时间。
     */
    public SampleApprovalService(
        BusinessMapper businessMapper,
        BusinessSubjectMapper subjectMapper,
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
        this.messageIdService = messageIdService;
        this.headerFactory = headerFactory;
        this.headerCodec = headerCodec;
        this.inboundMessageService = inboundMessageService;
        this.properties = properties;
        this.businessDateProvider = businessDateProvider;
        this.clock = clock;
    }

    /**
     * 构造`issueAcceptedBill`样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：按目标 XSD 的节点顺序拼接业务主体、参与者、票据和签名占位字段。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param payeeSameParticipant 是否payeesame参与者的开关。
     *
     * @return 返回读取、创建或更新后的 `BillRecord` 记录。
     */
    public BillRecord issueAcceptedBill(boolean payeeSameParticipant) {
        String messageId = messageIdService.nextParticipantAMessageId();
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDate issueDate = businessDateProvider.currentDate();
        LocalDate dueDate = issueDate.plusMonths(6);
        String payeeChannel = payeeSameParticipant
            ? properties.getParticipantA().getChannelCode()
            : properties.getParticipantB().getChannelCode();
        String payeeIdentifier = payeeSameParticipant ? "A-CORP" : "B-CORP";
        // 银票/财票的出票人与收款人不能为同一人；同机构样例改由渠道 A 的 C-CORP 出票。
        String drawerIdentifier = payeeSameParticipant ? "C-CORP" : "A-CORP";
        String issueBody = XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + msgId(messageId, now)
            + "<DwrInf>"
            + SampleParticipantXml.enterprise(
                properties.getParticipantA().getChannelCode(),
                drawerIdentifier
            )
            + "</DwrInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + "<BusiInf><Dt>" + DATE.format(issueDate) + "</Dt>"
            + "<BusiCategory>BC01</BusiCategory>"
            + "<BnedMtmrkInf><BnedMtmrk>EM00</BnedMtmrk></BnedMtmrkInf>"
            + "<CdSplit>1</CdSplit></BusiInf>"
            + "<DraftBasicInf><CdAmt Ccy=\"CNY\">1000.00</CdAmt>"
            + "<StdAmt Ccy=\"CNY\">0.01</StdAmt></DraftBasicInf>"
            + "<DraftInf><CdMedia>ME02</CdMedia><CdType>AC01</CdType>"
            + "<CdSource>CS02</CdSource><IssDt>" + DATE.format(issueDate) + "</IssDt>"
            + "<DueDt>" + DATE.format(dueDate) + "</DueDt></DraftInf>"
            + "<AcptPsnInf>"
            + SampleParticipantXml.direct(
                properties.getParticipantB().getChannelCode(),
                properties.getParticipantB().getParticipantCode()
            )
            + "</AcptPsnInf>"
            + "<PyeeInf>"
            + SampleParticipantXml.enterprise(payeeChannel, payeeIdentifier)
            + "</PyeeInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        com.finance.billsim.service.InboundResult issueResult = submit(
            "NES.001.001",
            issueBody,
            messageId,
            properties.getParticipantB().getChannelCode()
        );
        BillRecord bill = businessMapper.findFirstBillByStatus("已出票");
        if (bill == null) {
            throw new BusinessValidationException(
                "SAMPLE_ISSUE_FAILED",
                "示例出票未生成票据：" + issueResult.getResultMessage()
            );
        }
        promptAcceptance(bill);
        return businessMapper.findBillById(bill.getId());
    }

    /**
     * 构造收集样例报文并提交到统一入站入口，返回受理状态、消息实例和业务错误说明。
     *
     * <p>实现要点：返回前先生成符合样例业务场景的报文，再把原始字节交给统一入站流程完成协议和业务处理。
     *
     * @param packageNo 30 位 CPES 票据包号。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    public InboundResult collect(String packageNo) {
        return inboundMessageService.handle(collectionPayload(packageNo));
    }

    /**
     * 构造提示付款报文载荷样例 XML 正文，并生成带 191 字节传输头、正文长度和 SHA-256 的完整报文字节。
     *
     * <p>实现要点：按报文顺序拼接 XML 正文，再调用传输头工厂和编解码器补齐长度、摘要及定长头。
     *
     * @param packageNo 30 位 CPES 票据包号。
     *
     * @return 返回按传输协议组装的完整报文字节，包含定长头和 XML 正文。
     */
    public byte[] collectionPayload(String packageNo) {
        BillRecord bill = requireBill(packageNo);
        String messageId = messageIdService.nextParticipantAMessageId();
        LocalDateTime now = LocalDateTime.now(clock);
        String drawerChannel = bill.getDrawerChannelCode() == null
            ? properties.getParticipantA().getChannelCode()
            : bill.getDrawerChannelCode();
        String drawerIdentifier = bill.getDrawerParticipantIdentifier() == null
            ? bill.getCurrentHolderParticipantIdentifier()
            : bill.getDrawerParticipantIdentifier();
        String body = XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + msgId(messageId, now)
            + "<DwrInf>"
            + SampleParticipantXml.enterprise(drawerChannel, drawerIdentifier)
            + "</DwrInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + draftBasic(bill)
            + "<BusiInf><Dt>" + DATE.format(businessDateProvider.currentDate()) + "</Dt>"
            + "<BusiCategory>BC03</BusiCategory></BusiInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        return payload(
            "NES.003.001",
            body,
            messageId,
            bill.getPayeeChannelCode()
        );
    }

    /**
     * 构造保证样例报文并提交到统一入站入口，返回受理状态、消息实例和业务错误说明。
     *
     * <p>实现要点：返回前先生成符合样例业务场景的报文，再把原始字节交给统一入站流程完成协议和业务处理。
     *
     * @param packageNo 30 位 CPES 票据包号。
     * @param sameParticipant 交易双方是否映射为同一参与机构。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    public InboundResult guarantee(String packageNo, boolean sameParticipant) {
        return inboundMessageService.handle(guaranteePayload(packageNo, sameParticipant));
    }

    /**
     * 构造并提交承兑保证样例，被保证人为票据承兑人，保证人为机构 A。
     *
     * <p>实现要点：读取已承兑/待收票票据，按 NES.004.001 组装 WrntInf（承兑人）和 GrntInf（保证人），
     * 以承兑人渠道作为报文发送方提交统一入站流程。
     *
     * @param packageNo 30 位 CPES 票据包号；为空时选择第一张已承兑票据。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    public InboundResult acceptanceGuarantee(String packageNo) {
        BillRecord bill = packageNo == null || packageNo.trim().isEmpty()
            ? businessMapper.findFirstBillByStatus("已承兑")
            : businessMapper.findBillByPackageNo(packageNo.trim());
        if (bill == null) {
            throw new BusinessValidationException(
                "SAMPLE_ACCEPTANCE_GUARANTEE_BILL_NOT_FOUND",
                "没有可用于承兑保证样例的票据"
            );
        }
        if (!"已承兑".equals(bill.getBillStatus())
            || !"待收票".equals(bill.getCirculationFlag())) {
            throw new BusinessValidationException(
                "SAMPLE_ACCEPTANCE_GUARANTEE_STATE_INVALID",
                "承兑保证样例要求票据处于已承兑/待收票"
            );
        }
        String senderChannel = bill.getAcceptorChannelCode();
        String guaranteedIdentifier = bill.getAcceptorParticipantIdentifier();
        String messageParticipant = guaranteedIdentifier != null
            && guaranteedIdentifier.matches("[0-9]{9}")
            ? guaranteedIdentifier
            : "000000000";
        String messageId = messageIdService.nextChannelMessageId(
            senderChannel,
            messageParticipant
        );
        LocalDateTime now = LocalDateTime.now(clock);
        EnterpriseCustomerRecord guarantor = sampleGuarantor(senderChannel);
        if (guarantor == null) {
            throw new BusinessValidationException(
                "SAMPLE_GUARANTOR_NOT_FOUND",
                "没有可用于承兑保证样例的已报备企业"
            );
        }
        String guarantorChannel = guarantor.getBusinessChannelCode();
        String guarantorIdentifier = guarantor.getSocCode();
        String body = XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + msgId(messageId, now)
            + "<WrntInf>"
            + SampleParticipantXml.direct(senderChannel, guaranteedIdentifier)
            + "</WrntInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + draftBasic(bill)
            + "<BusiInf><Dt>" + DATE.format(businessDateProvider.currentDate()) + "</Dt>"
            + "<BusiCategory>BC04</BusiCategory></BusiInf>"
            + "<GrntInf>"
            + SampleParticipantXml.enterprise(guarantorChannel, guarantorIdentifier)
            + "</GrntInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        return inboundMessageService.handle(
            payloadFrom("NES.004.001", body, messageId, senderChannel, guarantorChannel)
        );
    }

    /**
     * 选择承兑保证样例的保证企业。
     *
     * <p>实现要点：从已报备且有效的企业中挑选内部虚拟渠道的企业，优先 100596，排除承兑人自身渠道；
     * 找不到时返回 null，由调用方报业务错误，不再写死渠道和统一社会信用代码。
     *
     * @param acceptorChannel 承兑人渠道代码。
     *
     * @return 保证企业；没有可用企业时返回 null。
     */
    private EnterpriseCustomerRecord sampleGuarantor(String acceptorChannel) {
        EnterpriseCustomerRecord fallback = null;
        for (EnterpriseCustomerRecord enterprise : subjectMapper.findEnterprises()) {
            if (!"ACTIVE".equals(enterprise.getCustomerStatus())
                || enterprise.getSocCode() == null
                || !properties.isInternalSimulatedChannel(
                    enterprise.getBusinessChannelCode())
                || enterprise.getBusinessChannelCode().equals(acceptorChannel)) {
                continue;
            }
            if ("100596".equals(enterprise.getBusinessChannelCode())) {
                return enterprise;
            }
            if (fallback == null) {
                fallback = enterprise;
            }
        }
        return fallback;
    }

    /**
     * 构造指定发送渠道的完整报文载荷。
     *
     * <p>实现要点：按上行方向组装 191 字节报文头，正文使用 UTF-8 编码并计算摘要。
     *
     * @param messageCode CPES 报文编号。
     * @param body 报文体 XML。
     * @param messageId 本次报文标识。
     * @param senderChannel 发送渠道代码。
     * @param originalReceiver 原接收方渠道代码。
     *
     * @return 返回完整传输报文字节。
     */
    private byte[] payloadFrom(
        String messageCode,
        String body,
        String messageId,
        String senderChannel,
        String originalReceiver
    ) {
        TransportHeader header = headerFactory.outgoing(
            messageCode,
            messageId,
            senderChannel,
            properties.getExchangeChannelCode(),
            senderChannel,
            originalReceiver,
            "U"
        );
        return headerCodec.assemble(header, body.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * 构造保证报文载荷样例 XML 正文，并生成带 191 字节传输头、正文长度和 SHA-256 的完整报文字节。
     *
     * <p>实现要点：按报文顺序拼接 XML 正文，再调用传输头工厂和编解码器补齐长度、摘要及定长头。
     *
     * @param packageNo 30 位 CPES 票据包号。
     * @param sameParticipant 交易双方是否映射为同一参与机构。
     *
     * @return 返回按传输协议组装的完整报文字节，包含定长头和 XML 正文。
     */
    public byte[] guaranteePayload(String packageNo, boolean sameParticipant) {
        BillRecord bill = requireBill(packageNo);
        String messageId = messageIdService.nextParticipantAMessageId();
        LocalDateTime now = LocalDateTime.now(clock);
        String guarantorChannel = sameParticipant
            ? properties.getParticipantA().getChannelCode()
            : properties.getParticipantB().getChannelCode();
        String guarantorIdentifier = sameParticipant ? "A-GUARANTOR" : "B-GUARANTOR";
        String body = XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + msgId(messageId, now)
            + "<WrntInf>"
            + SampleParticipantXml.enterprise(
                properties.getParticipantA().getChannelCode(),
                bill.getCurrentHolderParticipantIdentifier()
            )
            + "</WrntInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + draftBasic(bill)
            + "<BusiInf><Dt>" + DATE.format(businessDateProvider.currentDate()) + "</Dt>"
            + "<BusiCategory>BC04</BusiCategory></BusiInf>"
            + "<GrntInf>"
            + SampleParticipantXml.enterprise(guarantorChannel, guarantorIdentifier)
            + "</GrntInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        return payload("NES.004.001", body, messageId, guarantorChannel);
    }

    /**
     * 构造质押样例报文并提交到统一入站入口，返回受理状态、消息实例和业务错误说明。
     *
     * <p>实现要点：返回前先生成符合样例业务场景的报文，再把原始字节交给统一入站流程完成协议和业务处理。
     *
     * @param packageNo 30 位 CPES 票据包号。
     * @param sameParticipant 交易双方是否映射为同一参与机构。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    public InboundResult pledge(String packageNo, boolean sameParticipant) {
        return inboundMessageService.handle(pledgePayload(packageNo, sameParticipant));
    }

    /**
     * 构造质押报文载荷样例 XML 正文，并生成带 191 字节传输头、正文长度和 SHA-256 的完整报文字节。
     *
     * <p>实现要点：按报文顺序拼接 XML 正文，再调用传输头工厂和编解码器补齐长度、摘要及定长头。
     *
     * @param packageNo 30 位 CPES 票据包号。
     * @param sameParticipant 交易双方是否映射为同一参与机构。
     *
     * @return 返回按传输协议组装的完整报文字节，包含定长头和 XML 正文。
     */
    public byte[] pledgePayload(String packageNo, boolean sameParticipant) {
        BillRecord bill = requireBill(packageNo);
        String messageId = messageIdService.nextParticipantAMessageId();
        LocalDateTime now = LocalDateTime.now(clock);
        String pledgeeChannel = sameParticipant
            ? properties.getParticipantA().getChannelCode()
            : properties.getParticipantB().getChannelCode();
        String pledgeeIdentifier = sameParticipant ? "A-PLEDGEE" : "B-PLEDGEE";
        String body = XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + msgId(messageId, now)
            + "<PlgorInf>"
            + SampleParticipantXml.enterprise(
                properties.getParticipantA().getChannelCode(),
                bill.getCurrentHolderParticipantIdentifier()
            )
            + "</PlgorInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + draftBasic(bill)
            + "<BusiInf><Dt>" + DATE.format(businessDateProvider.currentDate()) + "</Dt>"
            + "<BusiCategory>BC11</BusiCategory></BusiInf>"
            + "<PlgePsnInf>"
            + SampleParticipantXml.enterprise(pledgeeChannel, pledgeeIdentifier)
            + "</PlgePsnInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        return payload("NES.009.001", body, messageId, pledgeeChannel);
    }

    /**
     * 构造解除样例报文并提交到统一入站入口，返回受理状态、消息实例和业务错误说明。
     *
     * <p>实现要点：返回前先生成符合样例业务场景的报文，再把原始字节交给统一入站流程完成协议和业务处理。
     *
     * @param packageNo 30 位 CPES 票据包号。
     * @param pledgeeChannel pledgee渠道字符串值，具体格式由对应协议字段约束。
     * @param pledgeeIdentifier pledgee相关主体识别代码。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    public InboundResult release(
        String packageNo,
        String pledgeeChannel,
        String pledgeeIdentifier
    ) {
        return inboundMessageService.handle(
            releasePayload(packageNo, pledgeeChannel, pledgeeIdentifier)
        );
    }

    /**
     * 构造报文载荷样例 XML 正文，并生成带 191 字节传输头、正文长度和 SHA-256 的完整报文字节。
     *
     * <p>实现要点：按报文顺序拼接 XML 正文，再调用传输头工厂和编解码器补齐长度、摘要及定长头。
     *
     * @param packageNo 30 位 CPES 票据包号。
     * @param pledgeeChannel pledgee渠道字符串值，具体格式由对应协议字段约束。
     * @param pledgeeIdentifier pledgee相关主体识别代码。
     *
     * @return 返回按传输协议组装的完整报文字节，包含定长头和 XML 正文。
     */
    public byte[] releasePayload(
        String packageNo,
        String pledgeeChannel,
        String pledgeeIdentifier
    ) {
        BillRecord bill = requireBill(packageNo);
        String messageId = messageIdService.nextParticipantAMessageId();
        LocalDateTime now = LocalDateTime.now(clock);
        String body = XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + msgId(messageId, now)
            + "<PlgePsnInf>"
            + SampleParticipantXml.enterprise(pledgeeChannel, pledgeeIdentifier)
            + "</PlgePsnInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + draftBasic(bill)
            + "<BusiInf><Dt>" + DATE.format(businessDateProvider.currentDate()) + "</Dt>"
            + "<BusiCategory>BC12</BusiCategory></BusiInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        return payload("NES.010.001", body, messageId, pledgeeChannel);
    }

    /**
     * 构造`creditEnhancement`样例报文并提交到统一入站入口，返回受理状态、消息实例和业务错误说明。
     *
     * <p>实现要点：返回前先生成符合样例业务场景的报文，再把原始字节交给统一入站流程完成协议和业务处理。
     *
     * @param businessCategory 票据业务类别。
     * @param registrationType 登记类型代码。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    public InboundResult creditEnhancement(
        String businessCategory,
        String registrationType
    ) {
        return inboundMessageService.handle(
            creditEnhancementPayload(businessCategory, registrationType)
        );
    }

    /**
     * 构造`creditEnhancementPayload`样例 XML 正文，并生成带 191 字节传输头、正文长度和 SHA-256 的完整报文字节。
     *
     * <p>实现要点：按报文顺序拼接 XML 正文，再调用传输头工厂和编解码器补齐长度、摘要及定长头。
     *
     * @param businessCategory 票据业务类别。
     * @param registrationType 登记类型代码。
     *
     * @return 返回按传输协议组装的完整报文字节，包含定长头和 XML 正文。
     */
    public byte[] creditEnhancementPayload(
        String businessCategory,
        String registrationType
    ) {
        String messageId = messageIdService.nextParticipantAMessageId();
        LocalDateTime now = LocalDateTime.now(clock);
        String body = XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + msgId(messageId, now)
            + "<CdtPsnInf>"
            + SampleParticipantXml.enterprise(
                properties.getParticipantA().getChannelCode(),
                "A-ENHANCER"
            )
            + "</CdtPsnInf>"
            + "<BusiInf><Dt>" + DATE.format(businessDateProvider.currentDate()) + "</Dt>"
            + "<BusiCategory>" + businessCategory + "</BusiCategory>"
            + "<CdtAmt Ccy=\"CNY\">5000000.00</CdtAmt>"
            + "<RgstType>" + registrationType + "</RgstType></BusiInf>"
            + "<BCdtPsnInf>"
            + SampleParticipantXml.enterprise(
                properties.getParticipantB().getChannelCode(),
                "B-ENHANCED"
            )
            + "</BCdtPsnInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        return payload(
            "NES.005.001",
            body,
            messageId,
            properties.getParticipantB().getChannelCode()
        );
    }

    /**
     * 构造提示承兑样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：按目标 XSD 的节点顺序拼接业务主体、参与者、票据和签名占位字段。
     *
     * @param bill 票据对象，类型为 `BillRecord`，作为“promptAcceptance”处理的输入。
     */
    private void promptAcceptance(BillRecord bill) {
        String messageId = messageIdService.nextParticipantAMessageId();
        LocalDateTime now = LocalDateTime.now(clock);
        String body = XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + msgId(messageId, now)
            + "<DwrInf>"
            + SampleParticipantXml.enterprise(
                bill.getDrawerChannelCode(),
                bill.getDrawerParticipantIdentifier()
            )
            + "</DwrInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + draftBasic(bill)
            + "<BusiInf><Dt>" + DATE.format(businessDateProvider.currentDate()) + "</Dt>"
            + "<BusiCategory>BC02</BusiCategory>"
            + "<UcondlConsgnmtMrk>CC00</UcondlConsgnmtMrk></BusiInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        submit("NES.002.001", body, messageId, bill.getAcceptorChannelCode());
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
        return inboundMessageService.handle(payload(messageCode, body, messageId, originalReceiver));
    }

    /**
     * 构造报文载荷样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param messageCode CPES 报文编号。
     * @param body 待解析或组装的 XML/报文正文字节。
     * @param messageId 本次报文或传输消息的业务标识。
     * @param originalReceiver originalreceiver字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回按传输协议组装的完整报文字节，包含定长头和 XML 正文。
     */
    private byte[] payload(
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
        return headerCodec.assemble(header, body.getBytes(StandardCharsets.UTF_8));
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
        if (bill.getRangeStartNo() == null || bill.getRangeEndNo() == null) {
            return "<DraftBasicInf><CdNo>" + bill.getPackageNo() + "</CdNo>"
                + "<CdRange>0</CdRange>"
                + "<CdAmt Ccy=\"CNY\">" + money(bill.getFaceAmount()) + "</CdAmt>"
                + standardAmount(bill)
                + "</DraftBasicInf>";
        }
        long start = bill.getRangeStartNo() == null ? 1L : bill.getRangeStartNo();
        long end = bill.getRangeEndNo() == null ? start : bill.getRangeEndNo();
        long count = end - start + 1;
        String subrange = String.format("%012d,%012d", start, end);
        BigDecimal standard = bill.getStandardAmount() == null
            ? bill.getFaceAmount()
            : bill.getStandardAmount();
        BigDecimal amount = standard.multiply(BigDecimal.valueOf(count));
        return "<DraftBasicInf><CdNo>" + bill.getPackageNo() + "</CdNo>"
            + "<CdRange>" + subrange + "</CdRange>"
            + "<CdAmt Ccy=\"CNY\">" + money(amount) + "</CdAmt>"
            + standardAmount(bill)
            + "</DraftBasicInf>";
    }

    /**
     * 返回样例报文使用的固定标准金额 0.01 元。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param bill 票据对象，类型为 `BillRecord`，作为“standardAmount”处理的输入。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String standardAmount(BillRecord bill) {
        return bill.getStandardAmount() == null
            ? ""
            : "<StdAmt Ccy=\"CNY\">" + money(bill.getStandardAmount()) + "</StdAmt>";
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
        return value == null ? "0.00" : value.setScale(2, BigDecimal.ROUND_HALF_UP).toPlainString();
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
