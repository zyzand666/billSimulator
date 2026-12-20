package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BranchParticipantRecord;
import com.finance.billsim.domain.EnterpriseCustomerRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.protocol.TransportHeaderCodec;
import com.finance.billsim.protocol.XmlDeclarations;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/**
 * 业务主体报文联调样例生成器。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `DATE`、`DATE_TIME`、`MESSAGE_ID`、`inboundMessageService`、`messageIdService`、`headerFactory`、`headerCodec`、`properties`；主要入口包括 `BusinessSubjectSampleService`、`sendMasterDataNotifications`、`addEnterprise`、`queryEnterprise`、`queryCredit`、`supplement`、`openPrimaryAccountManagement`、`maintainBranchContact`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class BusinessSubjectSampleService {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter DATE_TIME =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS");
    private static final Pattern MESSAGE_ID = Pattern.compile("<MsgId><Id>(\\d+)</Id>");

    private final InboundMessageService inboundMessageService;
    private final MessageIdService messageIdService;
    private final TransportHeaderFactory headerFactory;
    private final TransportHeaderCodec headerCodec;
    private final SimulatorProperties properties;
    private final BusinessMapper businessMapper;
    private final BusinessSubjectMapper subjectMapper;
    private final BusinessDateProvider businessDateProvider;
    private final Clock clock;

    /**
     * 构造 `BusinessSubjectSampleService` 并保存运行期协作者。
     */
    public BusinessSubjectSampleService(
        InboundMessageService inboundMessageService,
        MessageIdService messageIdService,
        TransportHeaderFactory headerFactory,
        TransportHeaderCodec headerCodec,
        SimulatorProperties properties,
        BusinessMapper businessMapper,
        BusinessSubjectMapper subjectMapper,
        BusinessDateProvider businessDateProvider,
        Clock clock
    ) {
        this.inboundMessageService = inboundMessageService;
        this.messageIdService = messageIdService;
        this.headerFactory = headerFactory;
        this.headerCodec = headerCodec;
        this.properties = properties;
        this.businessMapper = businessMapper;
        this.subjectMapper = subjectMapper;
        this.businessDateProvider = businessDateProvider;
        this.clock = clock;
    }

    /**
     * 构造`MasterDataNotifications`样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @return 返回inbound结果结果列表；空集合表示查询成功但无匹配记录。
     */
    public List<InboundResult> sendMasterDataNotifications() {
        List<InboundResult> results = new ArrayList<InboundResult>();
        results.add(sendChannelNotification());
        results.add(sendNotification("MEM.002.002", mem002()));
        results.add(sendNotification("MEM.003.002", mem003()));
        results.add(sendBranchRelationNotification());
        results.add(sendNotification("MEM.005.002", mem005()));
        return results;
    }

    /**
     * 单独下发一条 `MEM.001.002` 业务办理渠道信息通知，供业务主体页面的发起入口使用。
     *
     * <p>实现要点：复用与合并样例完全相同的报文构造和统一入站流程，只处理渠道主数据。
     *
     * @return 返回本次处理的统一结果，包含报文实例、状态和说明。
     */
    public InboundResult sendChannelNotification() {
        return sendNotification("MEM.001.002", mem001());
    }

    /**
     * 单独下发一条 `MEM.004.002` 机构参与者新原关系通知，供业务主体页面的发起入口使用。
     *
     * <p>实现要点：复用与合并样例完全相同的报文构造和统一入站流程，只处理承接关系主数据。
     *
     * @return 返回本次处理的统一结果，包含报文实例、状态和说明。
     */
    public InboundResult sendBranchRelationNotification() {
        ensureSampleOriginalBranch("299999999");
        return sendNotification("MEM.004.002", mem004());
    }

    /**
     * 确保新原承接关系样例使用的虚拟被承接机构已在主数据登记，满足 MEM.004.002 存在性校验。
     */
    private void ensureSampleOriginalBranch(String participantCode) {
        if (subjectMapper == null || subjectMapper.findBranchByParticipantCode(participantCode) != null) {
            return;
        }
        String channelCode = properties.getParticipantB().getChannelCode();
        BranchParticipantRecord sampleBranch = new BranchParticipantRecord();
        sampleBranch.setBusinessChannelCode(channelCode);
        sampleBranch.setParticipantCode(participantCode);
        sampleBranch.setParticipantBusinessCode("12" + channelCode + "31" + participantCode + "00");
        sampleBranch.setBranchType("2");
        sampleBranch.setBranchClass("202");
        sampleBranch.setFullNameZh("样例待承接虚拟机构");
        sampleBranch.setShortNameZh("样例待承接机构");
        sampleBranch.setProvinceCode("31");
        sampleBranch.setCorporateClass("CC00");
        sampleBranch.setBranchStatus("ST01");
        sampleBranch.setTransactionAccountStatus("ST01");
        sampleBranch.setCustodyAccountStatus("ST01");
        sampleBranch.setSystemBankCode("000" + participantCode);
        subjectMapper.insertBranch(sampleBranch);
    }

    /**
     * 构造企业样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：按目标 XSD 的节点顺序拼接业务主体、参与者、票据和签名占位字段。
     *
     * @param socCode 社会统一信用代码。
     * @param customerName 企业客户名称。
     * @param accountNo 结算或票据账户号码。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    public InboundResult addEnterprise(
        String socCode,
        String customerName,
        String accountNo
    ) {
        String messageId = messageIdService.nextParticipantAMessageId();
        LocalDateTime now = LocalDateTime.now(clock);
        String body = XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + msgId(messageId, now)
            + "<RgstInf><AppBrId>" + channelA() + "</AppBrId></RgstInf>"
            + "<BusiInf><Dt>" + DATE.format(businessDateProvider.currentDate()) + "</Dt>"
            + "<ChgCtgy>CC00</ChgCtgy></BusiInf>"
            + "<CorpAttr><Name>" + escape(customerName) + "</Name>"
            + "<SocCode>" + socCode + "</SocCode></CorpAttr>"
            + "<CorpProp><CorpScale>SC02</CorpScale><IndCls>C0000</IndCls>"
            + "<DrAcg>0</DrAcg><IsGr>0</IsGr><CorpTp>CT01</CorpTp>"
            + "<IsTech>0</IsTech></CorpProp>"
            + "<CorpAcctInf><AcctOperTp>OT01</AcctOperTp>"
            + "<AcctNm>" + escape(customerName) + "</AcctNm>"
            + "<Acct>" + accountNo + "</Acct>"
            + "<AcctSvcr>100000000001</AcctSvcr><AcctType>AT01</AcctType>"
            + "<AcctFctvDt>" + DATE.format(businessDateProvider.currentDate()) + "</AcctFctvDt>"
            + "</CorpAcctInf>"
            + "<PsnInf><Name>测试法人</Name><DocTp>DC01</DocTp>"
            + "<DocNb>310101199001010001</DocNb></PsnInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        return submitUp("MEM.007.001", messageId, body);
    }

    /**
     * 构造企业样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：按目标 XSD 的节点顺序拼接业务主体、参与者、票据和签名占位字段。
     *
     * @param socCode 社会统一信用代码。
     * @param queryType query类型代码。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    public InboundResult queryEnterprise(String socCode, String queryType) {
        String messageId = messageIdService.nextParticipantAMessageId();
        LocalDateTime now = LocalDateTime.now(clock);
        String branchCode = resolveActiveBranchCode(channelA(), "100000001");
        String body = XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + msgId(messageId, now)
            + "<PrtPtInf><AppBrId>" + channelA() + "</AppBrId>"
            + "<DrtPtcptInf><PtcptId>" + branchCode + "</PtcptId></DrtPtcptInf></PrtPtInf>"
            + "<PrtPtInfs><SocCode>" + socCode + "</SocCode></PrtPtInfs>"
            + "<BusiQry><QryType>" + queryType + "</QryType>"
            + "<QryDt>" + DATE.format(businessDateProvider.currentDate()) + "</QryDt></BusiQry>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        return submitUp("MEM.008.001", messageId, body);
    }

    /**
     * 解析指定渠道下有效的 9 位机构参与者代码，优先取状态正常的机构，缺失时回退默认编码。
     */
    private String resolveActiveBranchCode(String channelCode, String fallbackCode) {
        if (subjectMapper != null) {
            for (BranchParticipantRecord branch : subjectMapper.findBranches()) {
                if (channelCode.equals(branch.getBusinessChannelCode())
                    && !"ST03".equals(branch.getBranchStatus())
                    && !"ST02".equals(branch.getBranchStatus())
                    && branch.getParticipantCode() != null
                    && branch.getParticipantCode().matches("[0-9]{9}")) {
                    return branch.getParticipantCode();
                }
            }
        }
        return fallbackCode;
    }

    /**
     * 构造授信样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：按目标 XSD 的节点顺序拼接业务主体、参与者、票据和签名占位字段。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param packageNo 30 位 CPES 票据包号。
     * @param creditType 授信类型代码。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    public InboundResult queryCredit(String packageNo, String creditType) {
        BillRecord bill = businessMapper.findBillByPackageNo(packageNo);
        if (bill == null) {
            throw new BusinessValidationException("BILL_NOT_FOUND", "票据包不存在：" + packageNo);
        }
        String messageId;
        LocalDateTime now = LocalDateTime.now(clock);
        String applicant = "CI04".equals(creditType)
            ? bill.getAcceptorParticipantIdentifier()
            : "A-CORP";
        String applicantChannel = "CI04".equals(creditType)
            ? bill.getAcceptorChannelCode()
            : channelA();
        String messageParticipant = applicant != null && applicant.matches("[0-9]{9}")
            ? applicant
            : "000000000";
        messageId = messageIdService.nextChannelMessageId(
            applicantChannel,
            messageParticipant
        );
        String faceAmountText = bill.getFaceAmount() == null
            ? "100000.00"
            : bill.getFaceAmount().setScale(2, java.math.BigDecimal.ROUND_HALF_UP).toPlainString();
        String body = XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + msgId(messageId, now)
            + "<PrtPtInf><AppBrId>" + applicantChannel + "</AppBrId>"
            + "<DrtPtcptInf><PtcptId>" + applicant + "</PtcptId></DrtPtcptInf>"
            + "</PrtPtInf><SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + "<CdtInfType>" + creditType + "</CdtInfType>"
            + "<DraftBasicInf><CdNo>" + packageNo + "</CdNo>"
            + "<CdAmt Ccy=\"CNY\">" + faceAmountText + "</CdAmt></DraftBasicInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        return submitUpFrom("MEM.011.001", messageId, body, applicantChannel);
    }

    /**
     * 构造`supplement`样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：按目标 XSD 的节点顺序拼接业务主体、参与者、票据和签名占位字段。
     *
     * @param content 上游补充或维护报文的 XML 正文。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    public InboundResult supplement(String content) {
        String messageId = messageIdService.nextParticipantAMessageId();
        LocalDateTime now = LocalDateTime.now(clock);
        EnterpriseCustomerRecord enterprise =
            subjectMapper.findEnterpriseByIdentifier(channelA(), "A-CORP");
        String enterpriseName = enterprise != null && enterprise.getCustomerName() != null
            ? enterprise.getCustomerName()
            : "机构A客户有限公司";
        String body = XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + msgId(messageId, now)
            + "<PsnInf><AppBrId>" + channelA() + "</AppBrId>"
            + "<NoDrtPtcptInf><Name>" + enterpriseName + "</Name>"
            + "<DistTp>DT01</DistTp>"
            + "<CdAcctInf><Acct>A-CORP</Acct></CdAcctInf>"
            + "</NoDrtPtcptInf></PsnInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + "<BusiInf><BusiItem>LMTREC</BusiItem><BusiValue>" + content
            + "</BusiValue></BusiInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        return submitUp("MEM.013.001", messageId, body);
    }

    /**
     * 构造`openPrimaryAccountManagement`样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：按目标 XSD 的节点顺序拼接业务主体、参与者、票据和签名占位字段。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    public InboundResult openPrimaryAccountManagement() {
        String messageId = messageIdService.nextParticipantAMessageId();
        LocalDateTime now = LocalDateTime.now(clock);
        String body = XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + msgId(messageId, now)
            + "<AcmtBizInfo><AcmtOperTp>1</AcmtOperTp><AcmtAcctTp>1</AcmtAcctTp>"
            + "<DistTp>DT02</DistTp></AcmtBizInfo>"
            + "<CorpAttr><Name>机构A客户有限公司</Name>"
            + "<SocCode>91310000MA1K3A001X</SocCode></CorpAttr>"
            + "<AcmtAcctInfo><AppBrId>" + channelA() + "</AppBrId>"
            + "<AcctNm>机构A客户有限公司</AcctNm>"
            + "<Acct>6222000000000000001</Acct><OpenBrId>100000001</OpenBrId>"
            + "</AcmtAcctInfo><PrpserInfo><PrpserUser>测试经办人</PrpserUser>"
            + "<PrpserBrId>100000001</PrpserBrId></PrpserInfo>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        return submitUp("PAM.001.001", messageId, body);
    }

    /**
     * 构造分支机构联系人样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：按目标 XSD 的节点顺序拼接业务主体、参与者、票据和签名占位字段。
     *
     * @param contactName 联系人名称字符串值，具体格式由对应协议字段约束。
     * @param phone 联系人电话。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    public InboundResult maintainBranchContact(String contactName, String phone) {
        String messageId = messageIdService.nextParticipantAMessageId();
        LocalDateTime now = LocalDateTime.now(clock);
        String body = XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + msgId(messageId, now)
            + "<Brinfo><MbrId>" + channelA() + "</MbrId>"
            + "<MainBrId>100000001</MainBrId></Brinfo><InfElmt>"
            + "<Attn>" + escape(contactName) + "</Attn>"
            + "<Tel>" + escape(phone) + "</Tel>"
            + "</InfElmt>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        return submitUp("MEM.006.001", messageId, body);
    }

    /**
     * 构造客户名称样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：按目标 XSD 的节点顺序拼接业务主体、参与者、票据和签名占位字段。
     *
     * @param customerName 企业客户名称。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    public InboundResult maintainCustomerName(String customerName) {
        String messageId = messageIdService.nextParticipantAMessageId();
        LocalDateTime now = LocalDateTime.now(clock);
        String body = XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + msgId(messageId, now)
            + "<AcmtBizInfo><MdfTp>1</MdfTp></AcmtBizInfo>"
            + "<CorpAttr><Name>" + escape(customerName) + "</Name>"
            + "<SocCode>91310000MA1K3A001X</SocCode></CorpAttr>"
            + "<PrpserInfo><PrpserUser>测试经办人</PrpserUser>"
            + "<PrpserBrId>100000001</PrpserBrId></PrpserInfo>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        return submitUp("PAM.002.001", messageId, body);
    }

    /**
     * 构造`deleteSettlementAccount`样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：按目标 XSD 的节点顺序拼接业务主体、参与者、票据和签名占位字段。
     *
     * @param socCode 社会统一信用代码。
     * @param accountNo 结算或票据账户号码。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    public InboundResult deleteSettlementAccount(String socCode, String accountNo) {
        String messageId = messageIdService.nextParticipantAMessageId();
        LocalDateTime now = LocalDateTime.now(clock);
        String body = XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + msgId(messageId, now)
            + "<RgstInf><AppBrId>" + channelA() + "</AppBrId></RgstInf>"
            + "<BusiInf><Dt>" + DATE.format(businessDateProvider.currentDate()) + "</Dt>"
            + "<ChgCtgy>CC01</ChgCtgy><SubChgCtgy>SC04</SubChgCtgy>"
            + "<SCOperTp>OT02</SCOperTp></BusiInf>"
            + "<CorpAttr><Name>待注销企业</Name><SocCode>" + socCode
            + "</SocCode></CorpAttr>"
            + "<CorpAcctInf><AcctOperTp>OT03</AcctOperTp>"
            + "<AcctNm>待注销企业</AcctNm><Acct>" + accountNo + "</Acct>"
            + "<AcctSvcr>100000000001</AcctSvcr></CorpAcctInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        return submitUp("MEM.007.001", messageId, body);
    }

    /**
     * 构造企业样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：按目标 XSD 的节点顺序拼接业务主体、参与者、票据和签名占位字段。
     *
     * @param socCode 社会统一信用代码。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    public InboundResult cancelEnterprise(String socCode) {
        String messageId = messageIdService.nextParticipantAMessageId();
        LocalDateTime now = LocalDateTime.now(clock);
        String body = XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + msgId(messageId, now)
            + "<RgstInf><AppBrId>" + channelA() + "</AppBrId></RgstInf>"
            + "<BusiInf><Dt>" + DATE.format(businessDateProvider.currentDate()) + "</Dt>"
            + "<ChgCtgy>CC02</ChgCtgy></BusiInf>"
            + "<CorpAttr><SocCode>" + socCode + "</SocCode></CorpAttr>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        return submitUp("MEM.007.001", messageId, body);
    }

    /**
     * 构造主动管理权限集合样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：按目标 XSD 的节点顺序拼接业务主体、参与者、票据和签名占位字段。
     *
     * @param permissions 主动管理权限代码集合。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    public InboundResult maintainActiveManagementPermissions(String permissions) {
        String messageId = messageIdService.nextParticipantAMessageId();
        LocalDateTime now = LocalDateTime.now(clock);
        String body = XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + msgId(messageId, now)
            + "<AcmtBizInfo><DistTp>DT02</DistTp></AcmtBizInfo>"
            + "<CorpAttr><Name>机构A客户有限公司</Name>"
            + "<SocCode>91310000MA1K3A001X</SocCode></CorpAttr>"
            + "<AcmtAcctInfo><AppBrId>" + channelA() + "</AppBrId>"
            + "<AcctNm>机构A客户有限公司</AcctNm>"
            + "<Acct>6222000000000000001</Acct><OpenBrId>100000001</OpenBrId>"
            + "</AcmtAcctInfo><AcctGrantInfs>" + escape(permissions)
            + "</AcctGrantInfs><PrpserInfo><PrpserUser>测试经办人</PrpserUser>"
            + "<PrpserBrId>100000001</PrpserBrId></PrpserInfo>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        return submitUp("PAM.003.001", messageId, body);
    }

    /**
     * 构造`Notification`样例报文并提交到统一入站入口，返回受理状态、消息实例和业务错误说明。
     *
     * <p>实现要点：返回前先生成符合样例业务场景的报文，再把原始字节交给统一入站流程完成协议和业务处理。
     *
     * @param code 业务或协议结果代码。
     * @param body 待解析或组装的 XML/报文正文字节。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    private InboundResult sendNotification(String code, String body) {
        Matcher matcher = MESSAGE_ID.matcher(body);
        if (!matcher.find()) {
            throw new IllegalStateException("业务主体通知缺少 MsgId/Id");
        }
        String messageId = matcher.group(1);
        TransportHeader header = headerFactory.outgoing(
            code,
            messageId,
            properties.getExchangeChannelCode(),
            channelA(),
            properties.getExchangeChannelCode(),
            channelA(),
            "D"
        );
        return inboundMessageService.handle(
            headerCodec.assemble(header, body.getBytes(StandardCharsets.UTF_8))
        );
    }

    /**
     * 把已组装样例报文交给统一入站入口或目标渠道，并返回受理结果。
     *
     * <p>实现要点：返回前先生成符合样例业务场景的报文，再把原始字节交给统一入站流程完成协议和业务处理。
     *
     * @param code 业务或协议结果代码。
     * @param messageId 本次报文或传输消息的业务标识。
     * @param body 待解析或组装的 XML/报文正文字节。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    private InboundResult submitUp(String code, String messageId, String body) {
        return submitUpFrom(code, messageId, body, channelA());
    }

    /**
     * 以指定业务办理渠道身份提交上行报文。
     *
     * <p>实现要点：MEM.011 的 CI04 查询申请人是承兑人，报文头 OrigSender 必须与
     * `PrtPtInf/AppBrId` 一致，不能固定使用机构 A。
     *
     * @param code 报文编号。
     * @param messageId 报文标识。
     * @param body XML 正文。
     * @param senderChannel 发送渠道。
     *
     * @return 返回入站处理结果。
     */
    private InboundResult submitUpFrom(
        String code,
        String messageId,
        String body,
        String senderChannel
    ) {
        TransportHeader header = headerFactory.outgoing(
            code,
            messageId,
            senderChannel,
            properties.getExchangeChannelCode(),
            senderChannel,
            properties.getExchangeChannelCode(),
            "U"
        );
        return inboundMessageService.handle(
            headerCodec.assemble(header, body.getBytes(StandardCharsets.UTF_8))
        );
    }

    /**
     * 构造 `MEM001` 主数据通报报文正文，并引用当前机构与业务日期。
     *
     * <p>实现要点：按目标 XSD 的节点顺序拼接业务主体、参与者、票据和签名占位字段。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String mem001() {
        LocalDateTime now = LocalDateTime.now(clock);
        return XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + msgId(messageIdService.nextExchangeMessageId(), now)
            + "<MbrInfElmt><AltrnTp>AT02</AltrnTp>"
            + "<AltrnTm>" + DATE_TIME.format(now) + "</AltrnTm>"
            + "<MbrId>" + channelA() + "</MbrId><MbrTp>MT01</MbrTp>"
            + "<MbrNm>华东商业银行业务渠道（机构A）</MbrNm><MbrSts>ST01</MbrSts>"
            + "<MbrAcctSvcr>100000000001</MbrAcctSvcr>"
            + "<ClearMode>CLE001</ClearMode></MbrInfElmt>"
            + "</MainBody><CdesSgntr>SIMULATED</CdesSgntr></Document>";
    }

    /**
     * 构造 `MEM002` 主数据通报报文正文，并引用当前机构与业务日期。
     *
     * <p>实现要点：按目标 XSD 的节点顺序拼接业务主体、参与者、票据和签名占位字段。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String mem002() {
        LocalDateTime now = LocalDateTime.now(clock);
        return XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + msgId(messageIdService.nextExchangeMessageId(), now)
            + "<BrInfElmt><AltrnTp>AT02</AltrnTp>"
            + "<AltrnTm>" + DATE_TIME.format(now) + "</AltrnTm>"
            + "<MbrId>" + channelA() + "</MbrId><BrId>100000001</BrId>"
            + "<BrCd>121000003110000000100</BrCd><BrTp>2</BrTp><BrClss>202</BrClss>"
            + "<FullNmZh>华东商业银行股份有限公司（机构A）</FullNmZh><ShrtNmZh>华东商行A</ShrtNmZh>"
            + "<SocCode>91310000MA1K000001</SocCode><PrCd>31</PrCd>"
            + "<BrCorpClss>CC00</BrCorpClss><ProdBegDt>2020-01-01</ProdBegDt>"
            + "<ProdEndDt>2099-12-31</ProdEndDt><BrSts>ST01</BrSts>"
            + "<TxAcctSts>ST01</TxAcctSts><RegAcctSts>ST01</RegAcctSts>"
            + "<CorpRep>张三</CorpRep><Addr>上海市浦东新区</Addr><Attn>李明</Attn>"
            + "<Tel>021-10000000</Tel><FxCd>021-10000000</FxCd><ZpCd>200120</ZpCd>"
            + "<SysPartyAcctSvcr>100000000001</SysPartyAcctSvcr></BrInfElmt>"
            + "</MainBody><CdesSgntr>SIMULATED</CdesSgntr></Document>";
    }

    /**
     * 构造 `MEM003` 主数据通报报文正文，并引用当前机构与业务日期。
     *
     * <p>实现要点：按目标 XSD 的节点顺序拼接业务主体、参与者、票据和签名占位字段。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String mem003() {
        LocalDateTime now = LocalDateTime.now(clock);
        return XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + msgId(messageIdService.nextExchangeMessageId(), now)
            + "<TrdrInfElmt><AltrnTp>AT02</AltrnTp>"
            + "<AltrnTm>" + DATE_TIME.format(now) + "</AltrnTm>"
            + "<MbrId>" + channelA() + "</MbrId><BrId>100000001</BrId>"
            + "<UsrId>TRADER1</UsrId><UsrTp>UT04</UsrTp><UsrRole>UR01</UsrRole>"
            + "<UsrNm>华东商行A交易员</UsrNm><UsrSts>US01</UsrSts>"
            + "<Addr>上海</Addr><Tel>021-10000000</Tel><CelPubMk>1</CelPubMk>"
            + "<Cel>13800000001</Cel><Email>trader1@example.test</Email>"
            + "</TrdrInfElmt></MainBody><CdesSgntr>SIMULATED</CdesSgntr></Document>";
    }

    /**
     * 构造 `MEM004` 主数据通报报文正文，并引用当前机构与业务日期。
     *
     * <p>实现要点：按目标 XSD 的节点顺序拼接业务主体、参与者、票据和签名占位字段。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String mem004() {
        LocalDateTime now = LocalDateTime.now(clock);
        return XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + msgId(messageIdService.nextExchangeMessageId(), now)
            + "<SbstitnInfElmt><AltrnTp>CC00</AltrnTp>"
            + "<AltrnTm>" + DATE.format(businessDateProvider.currentDate()) + "</AltrnTm>"
            + "<OrgnlBrId>299999999</OrgnlBrId><CurBrId>100000001</CurBrId>"
            + "</SbstitnInfElmt></MainBody><CdesSgntr>SIMULATED</CdesSgntr></Document>";
    }

    /**
     * 构造 `MEM005` 主数据通报报文正文，并引用当前机构与业务日期。
     *
     * <p>实现要点：按目标 XSD 的节点顺序拼接业务主体、参与者、票据和签名占位字段。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String mem005() {
        LocalDateTime now = LocalDateTime.now(clock);
        return XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>"
            + msgId(messageIdService.nextExchangeMessageId(), now)
            + "<BrInfElmt><AltrnTp>AT02</AltrnTp>"
            + "<AltrnTm>" + DATE_TIME.format(now) + "</AltrnTm><OprTp>OT01</OprTp>"
            + "<MbrId>" + channelA() + "</MbrId><BrId>100000001</BrId>"
            + "<BrCd>121000003110000000100</BrCd><BrTp>2</BrTp><BrClss>202</BrClss>"
            + "<FullNmZh>华东商业银行股份有限公司（机构A）</FullNmZh><ShrtNmZh>华东商行A</ShrtNmZh>"
            + "<SocCode>91310000MA1K000001</SocCode><PrCd>31</PrCd>"
            + "<BrCorpClss>CC00</BrCorpClss><BrLv>1</BrLv>"
            + "<ProdBegDt>2020-01-01</ProdBegDt><ProdEndDt>2099-12-31</ProdEndDt>"
            + "<BrSts>ST01</BrSts><BrAcctSvcr>100000000001</BrAcctSvcr><TxAcctSts>ST01</TxAcctSts>"
            + "<RegAcctSts>ST01</RegAcctSts><CorpRep>张三</CorpRep>"
            + "<Addr>上海市浦东新区</Addr><Attn>李明</Attn><Tel>021-10000000</Tel>"
            + "<FxCd>021-10000000</FxCd><ZpCd>200120</ZpCd></BrInfElmt>"
            + "</MainBody><CdesSgntr>SIMULATED</CdesSgntr></Document>";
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
     * 构造渠道样例所需的 XML 节点、业务字段或发送参数，供样例接口完成后续提交。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String channelA() {
        return properties.getParticipantA().getChannelCode();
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
