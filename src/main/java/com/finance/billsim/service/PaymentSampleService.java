package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BranchParticipantRecord;
import com.finance.billsim.domain.EnterpriseCustomerRecord;
import com.finance.billsim.domain.EnterpriseSettlementAccountRecord;
import com.finance.billsim.domain.PaymentRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import com.finance.billsim.persistence.mapper.PaymentMapper;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.protocol.TransportHeaderCodec;
import com.finance.billsim.protocol.XmlDeclarations;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import org.springframework.stereotype.Service;

/**
 * 提示付款、主动付款和清算联调样例。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `DATE`、`DATE_TIME`、`inboundMessageService`、`messageIdService`、`headerFactory`、`headerCodec`、`businessMapper`、`subjectMapper`；主要入口包括 `PaymentSampleService`、`promptPayment`、`activePayment`、`completeClearing`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class PaymentSampleService {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter DATE_TIME =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS");

    private final InboundMessageService inboundMessageService;
    private final MessageIdService messageIdService;
    private final TransportHeaderFactory headerFactory;
    private final TransportHeaderCodec headerCodec;
    private final BusinessMapper businessMapper;
    private final BusinessSubjectMapper subjectMapper;
    private final PaymentMapper paymentMapper;
    private final PaymentClearingService clearingService;
    private final SimulatorProperties properties;
    private final BusinessDateProvider businessDateProvider;
    private final Clock clock;

    /**
     * 构造 `PaymentSampleService` 并保存运行期协作者。注入内容包括：inbound报文业务组件，用于完成对应的校验、编排或持久化、报文id业务组件，用于完成对应的校验、编排或持久化、传输报文头工厂，用于生成方向、参与机构和关联报文信息、报文传输格式编解码器，负责定长协议与摘要边界、业务持久化接口，用于读取或写入相关表、主体持久化接口，用于读取或写入相关表、付款持久化接口，用于读取或写入相关表、清算业务组件，用于完成对应的校验、编排或持久化、properties对象，类型为 `SimulatorProperties`，作为“PaymentSampleService”处理的输入、统一业务时钟，测试可注入固定时间
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param inboundMessageService inbound报文业务组件，用于完成对应的校验、编排或持久化。
     * @param messageIdService 报文id业务组件，用于完成对应的校验、编排或持久化。
     * @param headerFactory 传输报文头工厂，用于生成方向、参与机构和关联报文信息。
     * @param headerCodec 报文传输格式编解码器，负责定长协议与摘要边界。
     * @param businessMapper 业务持久化接口，用于读取或写入相关表。
     * @param subjectMapper 主体持久化接口，用于读取或写入相关表。
     * @param paymentMapper 付款持久化接口，用于读取或写入相关表。
     * @param clearingService 清算业务组件，用于完成对应的校验、编排或持久化。
     * @param properties properties对象，类型为 `SimulatorProperties`，作为“PaymentSampleService”处理的输入。
     * @param businessDateProvider 票交所业务日期提供者。
     * @param clock 统一业务时钟，测试可注入固定时间。
     */
    public PaymentSampleService(
        InboundMessageService inboundMessageService,
        MessageIdService messageIdService,
        TransportHeaderFactory headerFactory,
        TransportHeaderCodec headerCodec,
        BusinessMapper businessMapper,
        BusinessSubjectMapper subjectMapper,
        PaymentMapper paymentMapper,
        PaymentClearingService clearingService,
        SimulatorProperties properties,
        BusinessDateProvider businessDateProvider,
        Clock clock
    ) {
        this.inboundMessageService = inboundMessageService;
        this.messageIdService = messageIdService;
        this.headerFactory = headerFactory;
        this.headerCodec = headerCodec;
        this.businessMapper = businessMapper;
        this.subjectMapper = subjectMapper;
        this.paymentMapper = paymentMapper;
        this.clearingService = clearingService;
        this.properties = properties;
        this.businessDateProvider = businessDateProvider;
        this.clock = clock;
    }

    /**
     * 构造提示付款样例报文并提交到统一入站入口，返回受理状态、消息实例和业务错误说明。
     *
     * <p>实现要点：返回前先生成符合样例业务场景的报文，再把原始字节交给统一入站流程完成协议和业务处理。
     *
     * @param packageNo 30 位 CPES 票据包号。
     * @param matured 票据是否已到期。
     * @param clearingOutcome 清算结果，用于模拟成功或失败分支。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    public InboundResult promptPayment(
        String packageNo,
        boolean matured,
        String clearingOutcome
    ) {
        BillRecord bill = prepareBill(packageNo, matured);
        EnterpriseCustomerRecord holder = subjectMapper.findEnterpriseByIdentifier(
            bill.getCurrentHolderChannelCode(),
            bill.getCurrentHolderParticipantIdentifier()
        );
        EnterpriseSettlementAccountRecord account = account(holder);
        // 提示付款由当前持票渠道发起，报文号也按该渠道生成，不再固定以机构 A 身份发送。
        String holderChannel = bill.getCurrentHolderChannelCode();
        String holderParticipant = bill.getCurrentHolderParticipantCode();
        String messageParticipant = holderParticipant != null
            && holderParticipant.matches("[0-9]{9}")
            ? holderParticipant
            : "000000000";
        String messageId = messageIdService.nextChannelMessageId(
            holderChannel,
            messageParticipant
        );
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDate businessDate = businessDateProvider.currentDate();
        String body = XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + msgId(messageId, now)
            + "<PstPsnInf>"
            + SampleParticipantXml.enterprise(
                bill.getCurrentHolderChannelCode(),
                bill.getCurrentHolderParticipantIdentifier()
            )
            + "</PstPsnInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + draftBasic(bill)
            + "<BusiInf><Dt>" + DATE.format(businessDate) + "</Dt>"
            + "<BusiCategory>BC13</BusiCategory>"
            + "<BtNoInf><BtNo>PAY" + businessDate.toString().replace("-", "")
            + "</BtNo></BtNoInf></BusiInf>"
            + settlement(bill, account)
            + extensions(clearingOutcome)
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        return inboundMessageService.handle(payload(
            "NES.011.001",
            messageId,
            holderChannel,
            properties.getExchangeChannelCode(),
            holderChannel,
            bill.getAcceptorChannelCode(),
            body
        ));
    }

    /**
     * 构造主动付款样例报文并提交到统一入站入口，返回受理状态、消息实例和业务错误说明。
     *
     * <p>实现要点：返回前先生成符合样例业务场景的报文，再把原始字节交给统一入站流程完成协议和业务处理。
     *
     * @param packageNo 30 位 CPES 票据包号。
     * @param matured 票据是否已到期。
     * @param clearingOutcome 清算结果，用于模拟成功或失败分支。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    public InboundResult activePayment(
        String packageNo,
        boolean matured,
        String clearingOutcome
    ) {
        BillRecord bill = prepareBill(packageNo, matured);
        seedPriorPromptPayment(bill);
        EnterpriseCustomerRecord payer = subjectMapper.findEnterpriseByIdentifier(
            bill.getAcceptorChannelCode(),
            bill.getAcceptorParticipantIdentifier()
        );
        BranchParticipantRecord payerInstitution = payer == null
            ? subjectMapper.findBranch(
                bill.getAcceptorChannelCode(),
                bill.getAcceptorParticipantIdentifier()
            )
            : null;
        EnterpriseCustomerRecord receiver = subjectMapper.findEnterpriseByIdentifier(
            bill.getCurrentHolderChannelCode(),
            bill.getCurrentHolderParticipantIdentifier()
        );
        EnterpriseSettlementAccountRecord payerAccount = payer == null
            ? institutionAccount(payerInstitution)
            : account(payer);
        String senderChannel = properties.getParticipantB().getChannelCode();
        String messageId = messageIdService.nextChannelMessageId(
            senderChannel,
            properties.getParticipantB().getParticipantCode()
        );
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDate businessDate = businessDateProvider.currentDate();
        String body = XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + msgId(messageId, now)
            + "<PayInf>"
            + (payer == null
                ? SampleParticipantXml.direct(
                    bill.getAcceptorChannelCode(),
                    bill.getAcceptorParticipantIdentifier()
                )
                : SampleParticipantXml.enterprise(
                    bill.getAcceptorChannelCode(),
                    bill.getAcceptorParticipantIdentifier()
                ))
            + "</PayInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + draftBasic(bill)
            + "<BusiInf><Dt>" + DATE.format(businessDate) + "</Dt></BusiInf>"
            + "<RcvInf>"
            + SampleParticipantXml.enterprise(
                bill.getCurrentHolderChannelCode(),
                bill.getCurrentHolderParticipantIdentifier()
            )
            + "</RcvInf>"
            + settlement(bill, payerAccount)
            + extensions(clearingOutcome)
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        return inboundMessageService.handle(payload(
            "NES.016.001",
            messageId,
            properties.getParticipantB().getChannelCode(),
            properties.getExchangeChannelCode(),
            properties.getParticipantB().getChannelCode(),
            receiver.getBusinessChannelCode(),
            body
        ));
    }

    public PaymentClearingService.PaymentClearingResult completeClearing(
        Long clearingRequestId,
        boolean success,
        boolean crossChannelNotice
    ) {
        return clearingService.completeQueued(
            clearingRequestId,
            success,
            crossChannelNotice
        );
    }

    /**
     * 构造票据样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param packageNo 30 位 CPES 票据包号。
     * @param matured 票据是否已到期。
     *
     * @return 返回读取、创建或更新后的 `BillRecord` 记录。
     */
    /**
     * 为主动付款样例补一条已完成的历史提示付款记录。
     *
     * <p>规范要求主动付款前已发起过到期提示付款；样例接口不经过完整提示付款链路，
     * 因此直接登记一条已拒付的历史记录，仅用于满足前置条件，不产生额外报文。
     *
     * @param bill 当前票据。
     */
    private void seedPriorPromptPayment(BillRecord bill) {
        PaymentRecord latest = paymentMapper.findLatestPaymentByBill(bill.getId());
        if (latest != null && "PROMPT".equals(latest.getPaymentType())) {
            return;
        }
        PaymentRecord prompt = new PaymentRecord();
        com.finance.billsim.domain.BusinessCaseRecord sampleCase =
            new com.finance.billsim.domain.BusinessCaseRecord();
        sampleCase.setBusinessType("PROMPT_PAYMENT");
        sampleCase.setBusinessStatus("REJECTED");
        sampleCase.setBusinessKey(
            "SAMPLE_PROMPT_PAYMENT:" + bill.getPackageNo() + ":" + bill.getId()
        );
        sampleCase.setInitiatorParticipantCode(
            participantCode(bill.getCurrentHolderChannelCode())
        );
        sampleCase.setCounterpartyParticipantCode(
            participantCode(bill.getAcceptorChannelCode())
        );
        sampleCase.setSameParticipantFlag(0);
        sampleCase.setCurrentStep("SAMPLE_PROMPT_REJECTED");
        businessMapper.insertBusinessCase(sampleCase);
        prompt.setBusinessCaseId(sampleCase.getId());
        prompt.setPaymentType("PROMPT");
        prompt.setBillId(bill.getId());
        prompt.setPackageNo(bill.getPackageNo());
        prompt.setSubrange(fullRange(bill));
        prompt.setPaymentAmount(bill.getFaceAmount());
        prompt.setStandardAmount(bill.getStandardAmount());
        prompt.setSettlementMode("ST01");
        prompt.setClearingType("CT01");
        prompt.setSettlementDate(businessDateProvider.currentDate());
        prompt.setPayerChannelCode(bill.getAcceptorChannelCode());
        prompt.setPayerParticipantCode(participantCode(bill.getAcceptorChannelCode()));
        prompt.setPayerSubjectIdentifier(bill.getAcceptorParticipantIdentifier());
        prompt.setReceiverChannelCode(bill.getCurrentHolderChannelCode());
        prompt.setReceiverParticipantCode(
            participantCode(bill.getCurrentHolderChannelCode())
        );
        prompt.setReceiverSubjectIdentifier(bill.getCurrentHolderParticipantIdentifier());
        prompt.setOriginalBillStatus(bill.getBillStatus());
        prompt.setOriginalCirculationFlag(bill.getCirculationFlag());
        prompt.setPaymentStatus("REJECTED");
        prompt.setFailureCode("CP07");
        prompt.setFailureReason("到期提示付款已拒付（样例前置记录）");
        paymentMapper.insertPayment(prompt);
    }

    /**
     * 按包号和到期标识准备样例票据。
     *
     * @param packageNo 30 位 CPES 票据包号。
     * @param matured 票据是否已到期。
     * @return 返回准备后的票据。
     */
    private BillRecord prepareBill(String packageNo, boolean matured) {
        BillRecord bill = businessMapper.findBillByPackageNo(packageNo);
        if (bill == null) {
            throw new BusinessValidationException("BILL_NOT_FOUND", "票据不存在：" + packageNo);
        }
        if (matured) {
            paymentMapper.prepareMaturedBill(
                packageNo,
                businessDateProvider.currentDate().minusDays(1)
            );
            bill = businessMapper.findBillByPackageNo(packageNo);
        }
        return bill;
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
            + "<CdRange>" + fullRange(bill) + "</CdRange>"
            + money("CdAmt", bill.getFaceAmount())
            + (bill.getStandardAmount() == null ? ""
                : money("StdAmt", bill.getStandardAmount()))
            + "</DraftBasicInf>";
    }

    /**
     * 构造`tlement`样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param bill 票据对象，类型为 `BillRecord`，作为“settlement”处理的输入。
     * @param account 账户对象，类型为 `EnterpriseSettlementAccountRecord`，作为“settlement”处理的输入。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String settlement(
        BillRecord bill,
        EnterpriseSettlementAccountRecord account
    ) {
        return "<SettleInf><SetMode>ST01</SetMode><ClrTp>CT01</ClrTp>"
            + "<SetDate>" + DATE.format(businessDateProvider.currentDate()) + "</SetDate>"
            + money("SetAmt", bill.getFaceAmount())
            + "<AcctInf><AcctName>" + escape(account.getAccountName()) + "</AcctName>"
            + "<AcctNo>" + account.getAccountNo() + "</AcctNo>"
            + "<BrId>" + participantCode(account.getBusinessChannelCode())
            + "</BrId></AcctInf></SettleInf>";
    }

    /**
     * 构造`extensions`样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param clearingOutcome 清算结果，用于模拟成功或失败分支。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String extensions(String clearingOutcome) {
        if (clearingOutcome == null
            || PaymentClearingService.SUCCEEDED.equals(clearingOutcome)) {
            return "";
        }
        return "<ExtInfs><ExtInf><Name>ClearingOutcome</Name><Value>"
            + escape(clearingOutcome) + "</Value></ExtInf></ExtInfs>";
    }

    /**
     * 构造账户样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：检查关键分支；约束不满足时直接抛出带错误码的异常。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param enterprise 企业对象，类型为 `EnterpriseCustomerRecord`，作为“account”处理的输入。
     *
     * @return 返回读取、创建或更新后的 `EnterpriseSettlementAccountRecord` 记录。
     */
    private EnterpriseSettlementAccountRecord account(EnterpriseCustomerRecord enterprise) {
        for (EnterpriseSettlementAccountRecord account : subjectMapper.findSettlementAccounts()) {
            if (enterprise.getId().equals(account.getEnterpriseId())
                && "ACTIVE".equals(account.getAccountStatus())) {
                return account;
            }
        }
        throw new BusinessValidationException(
            "SETTLEMENT_ACCOUNT_NOT_FOUND",
            "付款企业没有有效结算账户"
        );
    }

    /**
     * 为直接机构承兑人构造测试结算账户投影。
     *
     * <p>实现要点：银行机构没有企业结算账户表记录，使用机构全称、参与者代码和支付系统行号组成结算账户字段。
     *
     * <p>失败语义：机构主数据不存在时拒绝生成主动付款样例。
     *
     * @param institution 直接机构参与者。
     *
     * @return 返回用于报文生成的机构结算账户投影。
     */
    private EnterpriseSettlementAccountRecord institutionAccount(
        BranchParticipantRecord institution
    ) {
        if (institution == null) {
            throw new BusinessValidationException(
                "ACCEPTOR_PARTICIPANT_NOT_FOUND",
                "承兑机构主数据不存在"
            );
        }
        EnterpriseSettlementAccountRecord account = new EnterpriseSettlementAccountRecord();
        account.setBusinessChannelCode(institution.getBusinessChannelCode());
        account.setAccountName(institution.getFullNameZh());
        account.setAccountNo(institution.getParticipantCode());
        account.setOpenBankId(institution.getSystemBankCode());
        account.setAccountStatus(institution.getBranchStatus());
        return account;
    }

    /**
     * 构造报文载荷样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param messageCode CPES 报文编号。
     * @param messageId 本次报文或传输消息的业务标识。
     * @param sender sender字符串值，具体格式由对应协议字段约束。
     * @param receiver receiver字符串值，具体格式由对应协议字段约束。
     * @param originalSender originalsender字符串值，具体格式由对应协议字段约束。
     * @param originalReceiver originalreceiver字符串值，具体格式由对应协议字段约束。
     * @param body 待解析或组装的 XML/报文正文字节。
     *
     * @return 返回按传输协议组装的完整报文字节，包含定长头和 XML 正文。
     */
    private byte[] payload(
        String messageCode,
        String messageId,
        String sender,
        String receiver,
        String originalSender,
        String originalReceiver,
        String body
    ) {
        TransportHeader header = headerFactory.outgoing(
            messageCode,
            messageId,
            sender,
            receiver,
            originalSender,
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
        return "<MsgId><Id>" + messageId + "</Id><CreDtTm>" + DATE_TIME.format(now)
            + "</CreDtTm></MsgId>";
    }

    /**
     * 按票据总一分钱单位数生成完整的 12 位包含端点子票区间。
     *
     * <p>实现要点：按 0.01 元单位精确解析或组装包含端点的子票区间，不进行舍入。
     *
     * @param bill 票据对象，类型为 `BillRecord`，作为“fullRange”处理的输入。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String fullRange(BillRecord bill) {
        return String.format("%012d,%012d", bill.getRangeStartNo(), bill.getRangeEndNo());
    }

    /**
     * 构造金额样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * @param name 名称字符串值，具体格式由对应协议字段约束。
     * @param value 待规范化、拼接或编码的输入值。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String money(String name, java.math.BigDecimal value) {
        return "<" + name + " Ccy=\"CNY\">"
            + value.setScale(2, java.math.BigDecimal.ROUND_HALF_UP).toPlainString()
            + "</" + name + ">";
    }

    /**
     * 构造参与者代码样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param channelCode CPES 参与机构渠道代码。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String participantCode(String channelCode) {
        if (properties.getParticipantA().getChannelCode().equals(channelCode)) {
            return properties.getParticipantA().getParticipantCode();
        }
        if (properties.getParticipantB().getChannelCode().equals(channelCode)) {
            return properties.getParticipantB().getParticipantCode();
        }
        return channelCode;
    }

    /**
     * 转义 XML 文本中的保留字符，避免样例值破坏报文结构。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param value 待规范化、拼接或编码的输入值。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String escape(String value) {
        return value.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;");
    }
}
