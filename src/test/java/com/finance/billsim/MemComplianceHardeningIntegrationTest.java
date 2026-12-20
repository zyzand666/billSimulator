package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BranchParticipantRecord;
import com.finance.billsim.domain.BranchTraderRecord;
import com.finance.billsim.domain.BusinessChannelRecord;
import com.finance.billsim.domain.EnterpriseCustomerRecord;
import com.finance.billsim.domain.EnterpriseSettlementAccountRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.protocol.TransportHeaderCodec;
import com.finance.billsim.protocol.XsdValidationService;
import com.finance.billsim.service.BusinessDateProvider;
import com.finance.billsim.service.BusinessSubjectNotificationResult;
import com.finance.billsim.service.BusinessSubjectNotificationService;
import com.finance.billsim.service.BusinessSubjectNotificationTarget;
import com.finance.billsim.service.BusinessSubjectUplinkAdminService;
import com.finance.billsim.service.BusinessValidationException;
import com.finance.billsim.service.InboundMessageService;
import com.finance.billsim.service.InboundResult;
import com.finance.billsim.service.MessageIdService;
import com.finance.billsim.service.TransportHeaderFactory;
import com.finance.billsim.web.BusinessSubjectNotificationRequest;
import com.finance.billsim.web.Mem006UplinkRequest;
import com.finance.billsim.web.Mem007UplinkRequest;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;

/**
 * 业务主体分册（MEM.001–MEM.013）合规加固集成测试。
 *
 * <p>覆盖 P0/P1/P2 全部 17 项规范核查缺陷的后端回归验证。
 */
@SpringBootTest
@TestPropertySource(properties = {
    "simulator.downlink-endpoint-url=http://127.0.0.1:65535/callback",
    "spring.datasource.url=jdbc:h2:mem:billsim-mem-hardening;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
class MemComplianceHardeningIntegrationTest {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter DATE_TIME =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS");

    @Autowired
    private BusinessSubjectNotificationService notificationService;

    @Autowired
    private BusinessSubjectMapper subjectMapper;

    @Autowired
    private BusinessMapper businessMapper;

    @Autowired
    private MessageMapper messageMapper;

    @Autowired
    private InboundMessageService inboundMessageService;

    @Autowired
    private MessageIdService messageIdService;

    @Autowired
    private TransportHeaderFactory headerFactory;

    @Autowired
    private TransportHeaderCodec headerCodec;

    @Autowired
    private XsdValidationService xsdValidationService;

    @Autowired
    private BusinessDateProvider businessDateProvider;

    @Autowired
    private BusinessSubjectUplinkAdminService uplinkAdminService;

    @Test
    @Transactional
    void mem001NewZeroBranchChannelIsImmediatelyTargetableAndStrictConditionalFieldsEnforced() {
        // 1. MT03 资管类不允许填写 SocCode 或 MbrAcctSvcr（直接入站校验）
        String badMt03Id = messageIdService.nextExchangeMessageId();
        String badMt03Xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + msgId(badMt03Id)
            + "<MbrInfElmt><AltrnTp>AT01</AltrnTp><AltrnTm>" + DATE_TIME.format(LocalDateTime.now())
            + "</AltrnTm><MbrId>880101</MbrId><MbrTp>MT03</MbrTp><MbrNm>资管测试渠道</MbrNm>"
            + "<MbrSts>ST01</MbrSts><SocCode>91310000MA1K880101</SocCode><ClearMode>CLE003</ClearMode>"
            + "</MbrInfElmt></MainBody><CdesSgntr>SIMULATED</CdesSgntr></Document>";
        TransportHeader badHeader = headerFactory.outgoing(
            "MEM.001.002", badMt03Id, "000000", "999999", "000000", "999999", "D"
        );
        InboundResult badResult = inboundMessageService.handle(
            headerCodec.assemble(badHeader, badMt03Xml.getBytes(StandardCharsets.UTF_8))
        );
        assertThat(badResult.getStatus()).isEqualTo("REJECTED");
        assertThat(badResult.getResultMessage()).contains("统一社会信用代码仅在供应链平台/B2B 平台下发");

        // 2. 通过 MEM.001.002 新增一个 0 机构银行渠道，应立即出现在 targets() 中并可新建首个机构
        BusinessSubjectNotificationRequest chReq = new BusinessSubjectNotificationRequest();
        chReq.setMessageCode("MEM.001.002");
        chReq.setChannelCode("880102");
        chReq.setChangeType("AT01");
        chReq.setChannelName("新接入测试商行");
        chReq.setChannelType("MT01");
        chReq.setChannelStatus("ST01");
        chReq.setClearingBankCode("880102000001");
        chReq.setClearingMode("CLE001");
        notificationService.send(chReq);

        List<BusinessSubjectNotificationTarget> targets = notificationService.targets();
        assertThat(targets)
            .extracting(BusinessSubjectNotificationTarget::getChannelCode)
            .contains("880102");

        // 3. 在该新渠道下立即通过 MEM.002.002 新增首个机构（携带 LEIcode，验证落库；非产品留空产品有效期）
        BusinessSubjectNotificationRequest brReq = new BusinessSubjectNotificationRequest();
        brReq.setMessageCode("MEM.002.002");
        brReq.setChannelCode("880102");
        brReq.setParticipantCode("880102001");
        brReq.setChangeType("AT01");
        brReq.setFullNameZh("新接入测试商行总行");
        brReq.setShortNameZh("新测试商行");
        brReq.setBranchType("2");
        brReq.setBranchClass("204");
        brReq.setCorporateClass("CC00");
        brReq.setProvinceCode("31");
        brReq.setBranchStatus("ST01");
        brReq.setLeiCode("5493001KJTIIGC8Y1R12");
        notificationService.send(brReq);

        BranchParticipantRecord branch = subjectMapper.findBranch("880102", "880102001");
        assertThat(branch).isNotNull();
        assertThat(branch.getLeiCode()).isEqualTo("5493001KJTIIGC8Y1R12");
        assertThat(branch.getProductBeginDate()).isNull();
        assertThat(branch.getProductEndDate()).isNull();

        // 4. 显式传空串清空 LEIcode
        brReq.setChangeType("AT02");
        brReq.setLeiCode("");
        notificationService.send(brReq);
        assertThat(subjectMapper.findBranch("880102", "880102001").getLeiCode()).isNull();

        // 5. 虚拟资管参与者（BrTp=5）允许交易/托管账户状态为空，且 BrClss/PrCd/类别不匹配应报 422 业务错误
        BusinessSubjectNotificationRequest virtualBr = new BusinessSubjectNotificationRequest();
        virtualBr.setMessageCode("MEM.002.002");
        virtualBr.setChannelCode("880102");
        virtualBr.setParticipantCode("880102005");
        virtualBr.setChangeType("AT01");
        virtualBr.setFullNameZh("虚拟资管测试参与者");
        virtualBr.setShortNameZh("虚拟资管");
        virtualBr.setBranchType("5");
        virtualBr.setBranchClass("501");
        virtualBr.setCorporateClass("CC00");
        virtualBr.setProvinceCode("31");
        virtualBr.setBranchStatus("ST01");
        virtualBr.setTransactionAccountStatus("");
        virtualBr.setCustodyAccountStatus("");
        notificationService.send(virtualBr);

        BranchParticipantRecord savedVirtual = subjectMapper.findBranch("880102", "880102005");
        assertThat(savedVirtual.getTransactionAccountStatus()).isNull();
        assertThat(savedVirtual.getCustodyAccountStatus()).isNull();

        BusinessSubjectNotificationRequest badClass = new BusinessSubjectNotificationRequest();
        badClass.setMessageCode("MEM.002.002");
        badClass.setChannelCode("880102");
        badClass.setParticipantCode("880102009");
        badClass.setChangeType("AT01");
        badClass.setFullNameZh("非法分类测试");
        badClass.setBranchType("2");
        badClass.setBranchClass("301");
        badClass.setProvinceCode("31");
        assertThatThrownBy(() -> notificationService.send(badClass))
            .isInstanceOfSatisfying(
                BusinessValidationException.class,
                ex -> assertThat(ex.getCode()).isEqualTo("BRANCH_CLASS_TYPE_MISMATCH")
            );
    }

    @Test
    @Transactional
    void mem003DefaultsUt04PreservesUs03Us04AndRejectsUr02() {
        BusinessSubjectNotificationRequest req = new BusinessSubjectNotificationRequest();
        req.setMessageCode("MEM.003.002");
        req.setChannelCode("100596");
        req.setParticipantCode("000023129");
        req.setChangeType("AT01");
        req.setUserId("TRUS03");
        req.setUserName("锁定测试交易员");
        req.setUserStatus("US03");
        notificationService.send(req);

        BranchTraderRecord saved = subjectMapper.findTrader("100596", "000023129", "TRUS03");
        assertThat(saved).isNotNull();
        assertThat(saved.getUserType()).isEqualTo("UT04");
        assertThat(saved.getUserRole()).isEqualTo("UR01");
        assertThat(saved.getUserStatus()).isEqualTo("US03");

        req.setChangeType("AT02");
        req.setUserStatus("US04");
        notificationService.send(req);
        assertThat(subjectMapper.findTrader("100596", "000023129", "TRUS03").getUserStatus())
            .isEqualTo("US04");

        req.setUserRole("UR02");
        assertThatThrownBy(() -> notificationService.send(req))
            .isInstanceOfSatisfying(
                BusinessValidationException.class,
                ex -> assertThat(ex.getCode()).isEqualTo("TRADER_USER_ROLE_INVALID")
            );
    }

    @Test
    @Transactional
    void mem004RejectsCc01WhenRelationDoesNotExist() {
        BusinessSubjectNotificationRequest req = new BusinessSubjectNotificationRequest();
        req.setMessageCode("MEM.004.002");
        req.setChangeType("CC01");
        req.setOriginalParticipantCode("000023131");
        req.setCurrentParticipantCode("000023132");
        assertThatThrownBy(() -> notificationService.send(req))
            .isInstanceOfSatisfying(
                BusinessValidationException.class,
                ex -> assertThat(ex.getCode()).isEqualTo("BRANCH_RELATION_NOT_FOUND")
            );
    }

    @Test
    @Transactional
    void mem007Ft09Ft10RoundTripsMem009CrossChannelAccountAndWindControlFixed() {
        // 1. 报备带 FT09/FT10 附件的企业，再查 MEM.008 (CT02)，应生成 XSD 合法的 MEM.009
        String socCode = "91310000MA1KMEM009";
        String acct1 = "6222880000000001001";
        String acct2 = "6222880000000001002";
        String addId = messageIdService.nextParticipantAMessageId();
        String addXml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + msgId(addId)
            + "<RgstInf><AppBrId>100000</AppBrId></RgstInf>"
            + "<BusiInf><Dt>" + today() + "</Dt><ChgCtgy>CC00</ChgCtgy></BusiInf>"
            + "<CorpAttr><Name>合规测试多账户企业</Name><SocCode>" + socCode + "</SocCode></CorpAttr>"
            + "<CorpAcctInf><AcctOperTp>OT01</AcctOperTp><AcctNm>基本户</AcctNm>"
            + "<Acct>" + acct1 + "</Acct><AcctSvcr>100000000001</AcctSvcr><AcctType>AT01</AcctType></CorpAcctInf>"
            + "<CorpAcctInf><AcctOperTp>OT01</AcctOperTp><AcctNm>一般户</AcctNm>"
            + "<Acct>" + acct2 + "</Acct><AcctSvcr>100000000001</AcctSvcr><AcctType>AT02</AcctType></CorpAcctInf>"
            + "<AttInfCol><AttInf><AttType>FT09</AttType><AttBtNo>BATCHFT0900000000000000000000001</AttBtNo></AttInf>"
            + "<AttInf><AttType>FT10</AttType><AttBtNo>BATCHFT1000000000000000000000002</AttBtNo></AttInf></AttInfCol>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        InboundResult added = submitUp("MEM.007.001", addId, "100000", addXml);
        assertThat(added.getStatus()).as(added.getResultMessage()).isEqualTo("COMPLETED");

        String qryId = messageIdService.nextParticipantAMessageId();
        String qryXml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + msgId(qryId)
            + "<PrtPtInf><AppBrId>100000</AppBrId><DrtPtcptInf><PtcptId>100000001</PtcptId></DrtPtcptInf></PrtPtInf>"
            + "<PrtPtInfs><SocCode>" + socCode + "</SocCode></PrtPtInfs>"
            + "<BusiQry><QryType>CT02</QryType><QryDt>" + today() + "</QryDt></BusiQry>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        InboundResult queried = submitUp("MEM.008.001", qryId, "100000", qryXml);
        assertThat(queried.getStatus()).as(queried.getResultMessage()).isEqualTo("COMPLETED");
        MessageRecord mem009 = messageMapper.findByCorrelationId(queried.getTraceId()).stream()
            .filter(m -> "MEM.009.001".equals(m.getMessageCode()))
            .findFirst()
            .orElseThrow(AssertionError::new);
        String mem009Xml = messageMapper.findPayload(mem009.getId()).getRawXml();
        assertThat(mem009Xml).contains("<AttType>FT09</AttType>").contains("<AttType>FT10</AttType>");
        xsdValidationService.validate("MEM.009.001", "D", mem009Xml.getBytes(StandardCharsets.UTF_8));

        // 2. 跨渠道报备相同 (acct1, 100000000001) 到供应链平台渠道，应允许成功
        BusinessChannelRecord scChannel = new BusinessChannelRecord();
        scChannel.setChannelCode("880501");
        scChannel.setChannelType("MT05");
        scChannel.setChannelName("合规测试供应链平台");
        scChannel.setChannelStatus("ACTIVE");
        scChannel.setSocCode("91310000MA1K880501");
        scChannel.setEffectiveFrom(businessDateProvider.currentDate());
        subjectMapper.insertChannel(scChannel);

        String scAddId = messageIdService.nextChannelMessageId("880501", "000000000");
        String scAddXml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + msgId(scAddId)
            + "<RgstInf><AppBrId>880501</AppBrId></RgstInf>"
            + "<BusiInf><Dt>" + today() + "</Dt><ChgCtgy>CC00</ChgCtgy></BusiInf>"
            + "<CorpAttr><Name>合规测试多账户企业</Name><SocCode>" + socCode + "</SocCode></CorpAttr>"
            + "<CorpAcctInf><AcctOperTp>OT01</AcctOperTp><AcctNm>基本户</AcctNm>"
            + "<Acct>" + acct1 + "</Acct><AcctSvcr>100000000001</AcctSvcr><AcctType>AT01</AcctType>"
            + "<AutoClsFlag>1</AutoClsFlag></CorpAcctInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        InboundResult scAdded = submitUp("MEM.007.001", scAddId, "880501", scAddXml);
        assertThat(scAdded.getStatus()).as(scAdded.getResultMessage()).isEqualTo("COMPLETED");
        EnterpriseSettlementAccountRecord scAcct =
            subjectMapper.findSettlementAccountByChannel("880501", acct1, "100000000001");
        assertThat(scAcct).isNotNull();

        // 3. 供应链渠道 MEM.008 缺省 DrtPtcptInf 应被拒绝
        String badScQryId = messageIdService.nextChannelMessageId("880501", "000000000");
        String badScQryXml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + msgId(badScQryId)
            + "<PrtPtInf><AppBrId>880501</AppBrId></PrtPtInf>"
            + "<PrtPtInfs><SocCode>" + socCode + "</SocCode></PrtPtInfs>"
            + "<BusiQry><QryType>CT01</QryType><QryDt>" + today() + "</QryDt></BusiQry>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        InboundResult badScQry = submitUp("MEM.008.001", badScQryId, "880501", badScQryXml);
        assertThat(badScQry.getStatus()).isEqualTo("REJECTED");
        assertThat(badScQry.getResultMessage()).contains("供应链平台直接业务主体识别代码必须填写且为 0");

        // 4. 金融机构多账户企业在有未结清持票时，删除其中任一结算账户应被拦截（P0-5 修复）
        EnterpriseCustomerRecord ent = subjectMapper.findEnterpriseBySoc("100000", socCode);
        BillRecord bill = new BillRecord();
        bill.setPackageNo("500000000000000000000000088001");
        bill.setRangeStartNo(1L);
        bill.setRangeEndNo(100L);
        bill.setStandardAmount(new BigDecimal("1.00"));
        bill.setFaceAmount(new BigDecimal("100.00"));
        bill.setMediaCode("ME02");
        bill.setBillType("AC01");
        bill.setBillSource("CS01");
        bill.setIssueDate(businessDateProvider.currentDate().minusDays(2));
        bill.setDueDate(businessDateProvider.currentDate().plusMonths(3));
        bill.setBillStatus("已承兑");
        bill.setCirculationFlag("可流转");
        bill.setTransferabilityMark("EM00");
        bill.setDrawerChannelCode("100000");
        bill.setDrawerParticipantCode("100000001");
        bill.setDrawerParticipantIdentifier("A-CORP");
        bill.setAcceptorChannelCode("100000");
        bill.setAcceptorParticipantCode("100000001");
        bill.setAcceptorParticipantIdentifier("100000001");
        bill.setPayeeChannelCode("100000");
        bill.setPayeeParticipantCode("100000001");
        bill.setPayeeParticipantIdentifier(ent.getSubjectIdentifier());
        bill.setCurrentHolderChannelCode("100000");
        bill.setCurrentHolderParticipantCode("100000001");
        bill.setCurrentHolderParticipantIdentifier(ent.getSubjectIdentifier());
        bill.setSplitFlag(1);
        bill.setFrozenFlag(0);
        bill.setStopPaymentFlag(0);
        bill.setSettledFlag(0);
        bill.setOverdueFlag(0);
        businessMapper.insertBill(bill);

        String delAcctId = messageIdService.nextParticipantAMessageId();
        String delAcctXml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + msgId(delAcctId)
            + "<RgstInf><AppBrId>100000</AppBrId></RgstInf>"
            + "<BusiInf><Dt>" + today() + "</Dt><ChgCtgy>CC01</ChgCtgy>"
            + "<SubChgCtgy>SC04</SubChgCtgy><SCOperTp>OT02</SCOperTp></BusiInf>"
            + "<CorpAttr><SocCode>" + socCode + "</SocCode></CorpAttr>"
            + "<CorpAcctInf><AcctOperTp>OT03</AcctOperTp><AcctNm>一般户</AcctNm>"
            + "<Acct>" + acct2 + "</Acct><AcctSvcr>100000000001</AcctSvcr><AcctType>AT02</AcctType></CorpAcctInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        InboundResult delBlocked = submitUp("MEM.007.001", delAcctId, "100000", delAcctXml);
        assertThat(delBlocked.getStatus()).isEqualTo("REJECTED");
        assertThat(delBlocked.getResultMessage()).contains("不能删除");

        // 5. CC02 注销携带冗余节点应被拒绝
        String badCc02Id = messageIdService.nextParticipantAMessageId();
        String badCc02Xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + msgId(badCc02Id)
            + "<RgstInf><AppBrId>100000</AppBrId></RgstInf>"
            + "<BusiInf><Dt>" + today() + "</Dt><ChgCtgy>CC02</ChgCtgy></BusiInf>"
            + "<CorpAttr><SocCode>" + socCode + "</SocCode></CorpAttr>"
            + "<CorpProp><CorpScale>SC01</CorpScale></CorpProp>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        InboundResult badCc02 = submitUp("MEM.007.001", badCc02Id, "100000", badCc02Xml);
        assertThat(badCc02.getStatus()).isEqualTo("REJECTED");
        assertThat(badCc02.getResultMessage()).contains("不允许填写维护子类或客户明细节点");
    }

    @Test
    @Transactional
    void mem011RejectsUnacceptedCi04AndMissingPriorEndorserCi02() {
        BillRecord unaccepted = new BillRecord();
        unaccepted.setPackageNo("500000000000000000000000088002");
        unaccepted.setRangeStartNo(1L);
        unaccepted.setRangeEndNo(100L);
        unaccepted.setStandardAmount(new BigDecimal("1.00"));
        unaccepted.setFaceAmount(new BigDecimal("100.00"));
        unaccepted.setMediaCode("ME02");
        unaccepted.setBillType("AC01");
        unaccepted.setBillSource("CS01");
        unaccepted.setIssueDate(businessDateProvider.currentDate().minusDays(1));
        unaccepted.setDueDate(businessDateProvider.currentDate().plusMonths(3));
        unaccepted.setBillStatus("已出票");
        unaccepted.setCirculationFlag("可流转");
        unaccepted.setTransferabilityMark("EM00");
        unaccepted.setDrawerChannelCode("100000");
        unaccepted.setDrawerParticipantCode("100000001");
        unaccepted.setDrawerParticipantIdentifier("A-CORP");
        unaccepted.setAcceptorChannelCode("100000");
        unaccepted.setAcceptorParticipantCode("100000001");
        unaccepted.setAcceptorParticipantIdentifier("100000001");
        unaccepted.setPayeeChannelCode("100000");
        unaccepted.setPayeeParticipantCode("100000001");
        unaccepted.setPayeeParticipantIdentifier("C-CORP");
        unaccepted.setCurrentHolderChannelCode("100000");
        unaccepted.setCurrentHolderParticipantCode("100000001");
        unaccepted.setCurrentHolderParticipantIdentifier("ENT91310000MA1K3A001X");
        unaccepted.setSplitFlag(1);
        unaccepted.setFrozenFlag(0);
        unaccepted.setStopPaymentFlag(0);
        unaccepted.setSettledFlag(0);
        unaccepted.setOverdueFlag(0);
        businessMapper.insertBill(unaccepted);

        String ci04Id = messageIdService.nextParticipantAMessageId();
        String ci04Xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + msgId(ci04Id)
            + "<PrtPtInf><AppBrId>100000</AppBrId><DrtPtcptInf><PtcptId>100000001</PtcptId></DrtPtcptInf></PrtPtInf>"
            + "<CdtInfType>CI04</CdtInfType>"
            + "<DraftBasicInf><CdNo>500000000000000000000000088002</CdNo>"
            + "<CdRange>000000000001,000000000100</CdRange>"
            + "<CdAmt Ccy=\"CNY\">100.00</CdAmt></DraftBasicInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        InboundResult ci04 = submitUp("MEM.011.001", ci04Id, "100000", ci04Xml);
        assertThat(ci04.getStatus()).isEqualTo("REJECTED");
        assertThat(ci04.getResultMessage()).contains("票据尚未承兑或已失效");

        String ci02Id = messageIdService.nextParticipantAMessageId();
        String ci02Xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + msgId(ci02Id)
            + "<PrtPtInf><AppBrId>100000</AppBrId><NoDrtPtcptInf><DistTp>DT01</DistTp>"
            + "<CdAcctInf><Acct>ENT91310000MA1K3A001X</Acct></CdAcctInf></NoDrtPtcptInf></PrtPtInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + "<CdtInfType>CI02</CdtInfType>"
            + "<DraftBasicInf><CdNo>500000000000000000000000088002</CdNo>"
            + "<CdRange>000000000001,000000000100</CdRange>"
            + "<CdAmt Ccy=\"CNY\">100.00</CdAmt></DraftBasicInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        InboundResult ci02 = submitUp("MEM.011.001", ci02Id, "100000", ci02Xml);
        assertThat(ci02.getStatus()).isEqualTo("REJECTED");
        assertThat(ci02.getResultMessage()).contains("不存在已签收的上一手背书记录");
    }

    @Test
    @Transactional
    void mem013RejectsMismatchedNameAndAllowsLateReportedChannelSs02() {
        String socCode = "91310000MA1KLR0088";
        // 先在 100000 报备并签署 SS01
        String add1Id = messageIdService.nextParticipantAMessageId();
        String add1Xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + msgId(add1Id)
            + "<RgstInf><AppBrId>100000</AppBrId></RgstInf>"
            + "<BusiInf><Dt>" + today() + "</Dt><ChgCtgy>CC00</ChgCtgy></BusiInf>"
            + "<CorpAttr><Name>有限追索晚报备企业</Name><SocCode>" + socCode + "</SocCode></CorpAttr>"
            + "<CorpAcctInf><AcctOperTp>OT01</AcctOperTp><AcctNm>基本户</AcctNm>"
            + "<Acct>6222880000000088001</Acct><AcctSvcr>100000000001</AcctSvcr><AcctType>AT01</AcctType></CorpAcctInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        assertThat(submitUp("MEM.007.001", add1Id, "100000", add1Xml).getStatus()).isEqualTo("COMPLETED");

        // 名称不一致应被拒绝
        String badNameId = messageIdService.nextParticipantAMessageId();
        String badNameXml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + msgId(badNameId)
            + "<PsnInf><AppBrId>100000</AppBrId><NoDrtPtcptInf><Name>错误企业名</Name><DistTp>DT01</DistTp>"
            + "<CdAcctInf><Acct>ENT" + socCode + "</Acct></CdAcctInf></NoDrtPtcptInf></PsnInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + "<BusiInf><BusiItem>LMTREC</BusiItem><BusiValue>SS01</BusiValue></BusiInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        InboundResult badName = submitUp("MEM.013.001", badNameId, "100000", badNameXml);
        assertThat(badName.getStatus()).isEqualTo("REJECTED");
        assertThat(badName.getResultMessage()).contains("企业名称与渠道已报备企业名称不一致");

        // 正确名称签署 SS01
        String ss01Id = messageIdService.nextParticipantAMessageId();
        String ss01Xml = badNameXml.replace(badNameId, ss01Id).replace("错误企业名", "有限追索晚报备企业");
        InboundResult ss01 = submitUp("MEM.013.001", ss01Id, "100000", ss01Xml);
        assertThat(ss01.getStatus()).as(ss01.getResultMessage()).isEqualTo("COMPLETED");
        // 转发给银行渠道 100000 的 MEM.013.001 应使用 DT02（BrAcctInf）并通过下行 XSD 校验
        MessageRecord forwarded = messageMapper.findByCorrelationId(ss01.getTraceId()).stream()
            .filter(m -> "MEM.013.001".equals(m.getMessageCode()) && "D".equals(m.getDirection()))
            .findFirst()
            .orElseThrow(AssertionError::new);
        String forwardedXml = messageMapper.findPayload(forwarded.getId()).getRawXml();
        assertThat(forwardedXml).contains("<DistTp>DT02</DistTp>").contains("<BrAcctInf>");
        xsdValidationService.validate("MEM.013.001", "D", forwardedXml.getBytes(StandardCharsets.UTF_8));

        // 事后在渠道 200000 报备同一企业，并直接确认 SS02
        String add2Id = messageIdService.nextChannelMessageId("200000", "200000001");
        String add2Xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + msgId(add2Id)
            + "<RgstInf><AppBrId>200000</AppBrId></RgstInf>"
            + "<BusiInf><Dt>" + today() + "</Dt><ChgCtgy>CC00</ChgCtgy></BusiInf>"
            + "<CorpAttr><Name>有限追索晚报备企业</Name><SocCode>" + socCode + "</SocCode></CorpAttr>"
            + "<CorpAcctInf><AcctOperTp>OT01</AcctOperTp><AcctNm>基本户</AcctNm>"
            + "<Acct>6222880000000088002</Acct><AcctSvcr>200000000001</AcctSvcr><AcctType>AT01</AcctType></CorpAcctInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        assertThat(submitUp("MEM.007.001", add2Id, "200000", add2Xml).getStatus()).isEqualTo("COMPLETED");

        String ss02Id = messageIdService.nextChannelMessageId("200000", "200000001");
        String ss02Xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + msgId(ss02Id)
            + "<PsnInf><AppBrId>200000</AppBrId><NoDrtPtcptInf><Name>有限追索晚报备企业</Name><DistTp>DT01</DistTp>"
            + "<CdAcctInf><Acct>ENT" + socCode + "</Acct></CdAcctInf></NoDrtPtcptInf></PsnInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + "<BusiInf><BusiItem>LMTREC</BusiItem><BusiValue>SS02</BusiValue></BusiInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        InboundResult ss02 = submitUp("MEM.013.001", ss02Id, "200000", ss02Xml);
        assertThat(ss02.getStatus()).as(ss02.getResultMessage()).isEqualTo("COMPLETED");
    }

    @Test
    @Transactional
    void mem008Ct01IsolatesSubBranchAccountsAndMem006MarksInternalMem002Completed() {
        // 1. 在 100000 渠道下新增 CC01 分支机构 100000009（行号 100000000009）
        BranchParticipantRecord subBranch = new BranchParticipantRecord();
        subBranch.setBusinessChannelCode("100000");
        subBranch.setParticipantCode("100000009");
        subBranch.setParticipantBusinessCode("221000003110000000900");
        subBranch.setBranchType("2");
        subBranch.setBranchClass("202");
        subBranch.setFullNameZh("华东商行徐汇支行");
        subBranch.setShortNameZh("徐汇支行");
        subBranch.setProvinceCode("31");
        subBranch.setCorporateClass("CC01");
        subBranch.setBranchStatus("ST01");
        subBranch.setTransactionAccountStatus("ST01");
        subBranch.setCustodyAccountStatus("ST01");
        subBranch.setSystemBankCode("100000000009");
        subjectMapper.insertBranch(subBranch);

        // 2. 报备企业在总行（100000000001）与徐汇支行（100000000009）各开 1 个账户
        String socCode = "91310000MA1KSUB009";
        String addId = messageIdService.nextParticipantAMessageId();
        String addXml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + msgId(addId)
            + "<RgstInf><AppBrId>100000</AppBrId></RgstInf>"
            + "<BusiInf><Dt>" + today() + "</Dt><ChgCtgy>CC00</ChgCtgy></BusiInf>"
            + "<CorpAttr><Name>分级权限查询企业</Name><SocCode>" + socCode + "</SocCode></CorpAttr>"
            + "<CorpAcctInf><AcctOperTp>OT01</AcctOperTp><AcctNm>总行基本户</AcctNm>"
            + "<Acct>6222990000000000001</Acct><AcctSvcr>100000000001</AcctSvcr><AcctType>AT01</AcctType></CorpAcctInf>"
            + "<CorpAcctInf><AcctOperTp>OT01</AcctOperTp><AcctNm>支行一般户</AcctNm>"
            + "<Acct>6222990000000000009</Acct><AcctSvcr>100000000009</AcctSvcr><AcctType>AT02</AcctType></CorpAcctInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        assertThat(submitUp("MEM.007.001", addId, "100000", addXml).getStatus()).isEqualTo("COMPLETED");

        // 3. 徐汇支行（CC01）发起 CT01 查询，应只返回支行账户 6222990000000000009
        String subQryId = messageIdService.nextParticipantAMessageId();
        String subQryXml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + msgId(subQryId)
            + "<PrtPtInf><AppBrId>100000</AppBrId><DrtPtcptInf><PtcptId>100000009</PtcptId></DrtPtcptInf></PrtPtInf>"
            + "<PrtPtInfs><SocCode>" + socCode + "</SocCode></PrtPtInfs>"
            + "<BusiQry><QryType>CT01</QryType><QryDt>" + today() + "</QryDt></BusiQry>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        InboundResult subQry = submitUp("MEM.008.001", subQryId, "100000", subQryXml);
        assertThat(subQry.getStatus()).isEqualTo("COMPLETED");
        MessageRecord subResp = messageMapper.findByCorrelationId(subQry.getTraceId()).stream()
            .filter(m -> "MEM.009.001".equals(m.getMessageCode()))
            .findFirst()
            .orElseThrow(AssertionError::new);
        String subRespXml = messageMapper.findPayload(subResp.getId()).getRawXml();
        assertThat(subRespXml).contains("6222990000000000009").doesNotContain("6222990000000000001");

        // 4. 总行（CC00）发起 CT01 查询，应返回全部 2 个账户
        String hqQryId = messageIdService.nextParticipantAMessageId();
        String hqQryXml = subQryXml.replace(subQryId, hqQryId).replace("100000009", "100000001");
        InboundResult hqQry = submitUp("MEM.008.001", hqQryId, "100000", hqQryXml);
        assertThat(hqQry.getStatus()).isEqualTo("COMPLETED");
        MessageRecord hqResp = messageMapper.findByCorrelationId(hqQry.getTraceId()).stream()
            .filter(m -> "MEM.009.001".equals(m.getMessageCode()))
            .findFirst()
            .orElseThrow(AssertionError::new);
        String hqRespXml = messageMapper.findPayload(hqResp.getId()).getRawXml();
        assertThat(hqRespXml).contains("6222990000000000001").contains("6222990000000000009");

        // 5. MEM.006 维护机构联系方式时，发往内部渠道 200000 的 MEM.002 状态应为 COMPLETED
        String m6Id = messageIdService.nextParticipantAMessageId();
        String m6Xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + msgId(m6Id)
            + "<Brinfo><MbrId>100000</MbrId><MainBrId>100000001</MainBrId></Brinfo>"
            + "<InfElmt><Attn>合规联调联系人</Attn></InfElmt>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        InboundResult m6 = submitUp("MEM.006.001", m6Id, "100000", m6Xml);
        assertThat(m6.getStatus()).isEqualTo("COMPLETED");
        List<MessageRecord> m6Msgs = messageMapper.findByCorrelationId(m6.getTraceId());
        assertThat(m6Msgs)
            .anyMatch(m -> "MEM.002.002".equals(m.getMessageCode())
                && "200000".equals(m.getReceiverChannelCode())
                && "COMPLETED".equals(m.getProcessingStatus()));
        // P2-3: MEM.006 维护后 DB 中 opr_tp 同步落为 OT02
        assertThat(subjectMapper.findBranch("100000", "100000001").getOperatorType())
            .isEqualTo("OT02");
        // P0-1: MEM.009 成功应答的 191 字节传输头标识与 XML MsgId 尾 20 位严格一致
        assertThat(subResp.getTransportMessageId())
            .isEqualTo(subResp.getMessageId().substring(subResp.getMessageId().length() - 20));
        assertThat(hqResp.getTransportMessageId())
            .isEqualTo(hqResp.getMessageId().substring(hqResp.getMessageId().length() - 20));
    }

    @Test
    @Transactional
    void memComplianceBatchTwoFixesAndUplinkAdminEndpoints() {
        // 1. P2-4: MEM.001 禁止保留渠道 000000/999999，AT01/AT02 存在性校验，MT01 必传 ClearMode 且禁止 SocCode
        BusinessSubjectNotificationRequest reserved = new BusinessSubjectNotificationRequest();
        reserved.setMessageCode("MEM.001.002");
        reserved.setChannelCode("000000");
        reserved.setChangeType("AT02");
        reserved.setChannelName("非法保留号");
        reserved.setChannelType("MT01");
        reserved.setChannelStatus("ST01");
        reserved.setClearingBankCode("100000000001");
        reserved.setClearingMode("CLE001");
        assertThatThrownBy(() -> notificationService.send(reserved))
            .isInstanceOfSatisfying(BusinessValidationException.class,
                ex -> assertThat(ex.getCode()).isEqualTo("CHANNEL_CODE_RESERVED"));

        BusinessSubjectNotificationRequest dupAt01 = new BusinessSubjectNotificationRequest();
        dupAt01.setMessageCode("MEM.001.002");
        dupAt01.setChannelCode("100000");
        dupAt01.setChangeType("AT01");
        dupAt01.setChannelName("重复新增渠道");
        dupAt01.setChannelType("MT01");
        dupAt01.setChannelStatus("ST01");
        dupAt01.setClearingBankCode("100000000001");
        dupAt01.setClearingMode("CLE001");
        assertThatThrownBy(() -> notificationService.send(dupAt01))
            .isInstanceOfSatisfying(BusinessValidationException.class,
                ex -> assertThat(ex.getCode()).isEqualTo("CHANNEL_ALREADY_EXISTS"));

        BusinessSubjectNotificationRequest missingClearMode = new BusinessSubjectNotificationRequest();
        missingClearMode.setMessageCode("MEM.001.002");
        missingClearMode.setChannelCode("880901");
        missingClearMode.setChangeType("AT01");
        missingClearMode.setChannelName("缺清算模式渠道");
        missingClearMode.setChannelType("MT01");
        missingClearMode.setChannelStatus("ST01");
        missingClearMode.setClearingBankCode("880901000001");
        assertThatThrownBy(() -> notificationService.send(missingClearMode))
            .isInstanceOfSatisfying(BusinessValidationException.class,
                ex -> assertThat(ex.getCode()).isEqualTo("CHANNEL_CLEARING_MODE_REQUIRED"));

        // 2. P2-5: MEM.002 非虚拟资管不允许清空交易账户状态；MEM.005 管理员三元组不完整被拒
        BusinessSubjectNotificationRequest emptyTx = new BusinessSubjectNotificationRequest();
        emptyTx.setMessageCode("MEM.002.002");
        emptyTx.setChannelCode("100596");
        emptyTx.setParticipantCode("100596091");
        emptyTx.setChangeType("AT01");
        emptyTx.setFullNameZh("非虚拟空账户状态机构");
        emptyTx.setShortNameZh("空账户机构");
        emptyTx.setBranchType("2");
        emptyTx.setBranchClass("202");
        emptyTx.setCorporateClass("CC00");
        emptyTx.setProvinceCode("31");
        emptyTx.setBranchStatus("ST01");
        emptyTx.setTransactionAccountStatus("");
        assertThatThrownBy(() -> notificationService.send(emptyTx))
            .isInstanceOfSatisfying(BusinessValidationException.class,
                ex -> assertThat(ex.getCode()).isEqualTo("TX_ACCOUNT_STATUS_REQUIRED"));

        BusinessSubjectNotificationRequest badAdmin = new BusinessSubjectNotificationRequest();
        badAdmin.setMessageCode("MEM.005.002");
        badAdmin.setChannelCode("100596");
        badAdmin.setParticipantCode("100596092");
        badAdmin.setChangeType("AT01");
        badAdmin.setFullNameZh("管理员不完整机构");
        badAdmin.setShortNameZh("管理员测试");
        badAdmin.setBranchType("2");
        badAdmin.setBranchClass("202");
        badAdmin.setCorporateClass("CC00");
        badAdmin.setProvinceCode("31");
        badAdmin.setBranchStatus("ST01");
        badAdmin.setAdmin1Id("ADM01");
        assertThatThrownBy(() -> notificationService.send(badAdmin))
            .isInstanceOfSatisfying(BusinessValidationException.class,
                ex -> assertThat(ex.getCode()).isEqualTo("ADMIN_INFO_INCOMPLETE"));

        // 3. P2-6: MEM.003 非法邮箱与已注销机构拒绝
        BusinessSubjectNotificationRequest badEmailTrader = new BusinessSubjectNotificationRequest();
        badEmailTrader.setMessageCode("MEM.003.002");
        badEmailTrader.setChannelCode("100596");
        badEmailTrader.setParticipantCode("000023129");
        badEmailTrader.setChangeType("AT01");
        badEmailTrader.setUserId("TRBADMAIL");
        badEmailTrader.setUserName("邮箱非法交易员");
        badEmailTrader.setUserStatus("US01");
        badEmailTrader.setEmail("中文@example.com");
        assertThatThrownBy(() -> notificationService.send(badEmailTrader))
            .isInstanceOfSatisfying(BusinessValidationException.class,
                ex -> assertThat(ex.getCode()).isEqualTo("EMAIL_INVALID"));

        // 4. P1-2: MEM.008 银行渠道缺失或伪造 DrtPtcptInf/PtcptId 被拒
        String missingPtcptId = messageIdService.nextParticipantAMessageId();
        String missingPtcptXml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + msgId(missingPtcptId)
            + "<PrtPtInf><AppBrId>100000</AppBrId></PrtPtInf>"
            + "<PrtPtInfs><SocCode>91310000MA1K3A001X</SocCode></PrtPtInfs>"
            + "<BusiQry><QryType>CT01</QryType><QryDt>" + today() + "</QryDt></BusiQry>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        InboundResult missingPtcptRes = submitUp("MEM.008.001", missingPtcptId, "100000", missingPtcptXml);
        assertThat(missingPtcptRes.getStatus()).isEqualTo("REJECTED");
        assertThat(missingPtcptRes.getResultMessage()).contains("9 位机构参与者代码");

        String forgedPtcptId = messageIdService.nextParticipantAMessageId();
        String forgedPtcptXml = missingPtcptXml
            .replace(missingPtcptId, forgedPtcptId)
            .replace("</PrtPtInf>", "<DrtPtcptInf><PtcptId>999888777</PtcptId></DrtPtcptInf></PrtPtInf>");
        InboundResult forgedRes = submitUp("MEM.008.001", forgedPtcptId, "100000", forgedPtcptXml);
        assertThat(forgedRes.getStatus()).isEqualTo("REJECTED");
        assertThat(forgedRes.getResultMessage()).contains("查询申请人机构参与者不存在");

        // 5. P1-5: MEM.007 禁止 MT03 资管渠道及未报备渠道
        BusinessChannelRecord mt03 = new BusinessChannelRecord();
        mt03.setChannelCode("880301");
        mt03.setChannelType("MT03");
        mt03.setChannelName("测试资管渠道");
        mt03.setChannelStatus("ACTIVE");
        mt03.setClearingMode("CLE003");
        mt03.setEffectiveFrom(businessDateProvider.currentDate());
        subjectMapper.insertChannel(mt03);

        Mem007UplinkRequest mt03Req = new Mem007UplinkRequest();
        mt03Req.setChannelCode("880301");
        mt03Req.setChangeCategory("CC00");
        mt03Req.setSocCode("91310000MA1KMT0301");
        mt03Req.setCustomerName("资管非法报备企业");
        Mem007UplinkRequest.AccountItem mt03Acct = new Mem007UplinkRequest.AccountItem();
        mt03Acct.setAcctOperTp("OT01");
        mt03Acct.setAcctName("测试户");
        mt03Acct.setAcctNo("6222000000000880301");
        mt03Acct.setAcctSvcr("100000000001");
        mt03Acct.setAcctType("AT01");
        mt03Req.setAccounts(Collections.singletonList(mt03Acct));
        Map<String, Object> mt03Res = uplinkAdminService.submitMem007(mt03Req);
        assertThat(mt03Res.get("status")).isEqualTo("REJECTED");
        assertThat(String.valueOf(mt03Res.get("resultMessage"))).contains("不允许发起企业客户信息维护报文");

        // 6. 上行可视化服务：MEM.006 & MEM.007（CC00 新增 + CC01 SC01 修改）端到端通过
        Mem006UplinkRequest m6Req = new Mem006UplinkRequest();
        m6Req.setChannelCode("100596");
        m6Req.setParticipantCode("000023129");
        m6Req.setContactName("上行可视化联系人");
        m6Req.setContactPhone("021-68889999");
        Map<String, Object> m6Res = uplinkAdminService.submitMem006(m6Req);
        assertThat(m6Res.get("status")).isEqualTo("COMPLETED");
        assertThat(m6Res.get("confirmationMessageInstanceId")).isNotNull();
        assertThat(subjectMapper.findBranch("100596", "000023129").getContactName())
            .isEqualTo("上行可视化联系人");

        Mem007UplinkRequest m7Req = new Mem007UplinkRequest();
        m7Req.setChannelCode("100596");
        m7Req.setChangeCategory("CC00");
        m7Req.setSocCode("91310000MA1KUPLK01");
        m7Req.setCustomerName("上行可视化新增企业有限公司");
        m7Req.setCorpScale("SC02");
        m7Req.setCorpType("CT05");
        Mem007UplinkRequest.AccountItem acct = new Mem007UplinkRequest.AccountItem();
        acct.setAcctOperTp("OT01");
        acct.setAcctName("上行可视化新增企业基本户");
        acct.setAcctNo("6222000000000990001");
        acct.setAcctSvcr("000000023129");
        acct.setAcctType("AT01");
        m7Req.setAccounts(Collections.singletonList(acct));
        Map<String, Object> m7Res = uplinkAdminService.submitMem007(m7Req);
        assertThat(m7Res.get("status")).isEqualTo("COMPLETED");
        assertThat(m7Res.get("confirmationMessageInstanceId")).isNotNull();
        assertThat(subjectMapper.findEnterpriseBySoc("100596", "91310000MA1KUPLK01")).isNotNull();
    }

    @Test
    @Transactional
    void memDialogComplianceHardeningRulesEnforcedEndToEnd() {
        // 1. MEM.001: 银行渠道不可用 CLE003，资管渠道不可用 CLE001
        BusinessSubjectNotificationRequest bankCle003 = new BusinessSubjectNotificationRequest();
        bankCle003.setMessageCode("MEM.001.002");
        bankCle003.setChannelCode("880911");
        bankCle003.setChangeType("AT01");
        bankCle003.setChannelName("模式不匹配银行");
        bankCle003.setChannelType("MT01");
        bankCle003.setChannelStatus("ST01");
        bankCle003.setClearingBankCode("880911000001");
        bankCle003.setClearingMode("CLE003");
        assertThatThrownBy(() -> notificationService.send(bankCle003))
            .isInstanceOfSatisfying(BusinessValidationException.class,
                ex -> assertThat(ex.getCode()).isEqualTo("CHANNEL_CLEARING_MODE_MISMATCH"));

        BusinessSubjectNotificationRequest amCle001 = new BusinessSubjectNotificationRequest();
        amCle001.setMessageCode("MEM.001.002");
        amCle001.setChannelCode("880912");
        amCle001.setChangeType("AT01");
        amCle001.setChannelName("模式不匹配资管");
        amCle001.setChannelType("MT03");
        amCle001.setChannelStatus("ST01");
        amCle001.setClearingMode("CLE001");
        assertThatThrownBy(() -> notificationService.send(amCle001))
            .isInstanceOfSatisfying(BusinessValidationException.class,
                ex -> assertThat(ex.getCode()).isEqualTo("CHANNEL_CLEARING_MODE_MISMATCH"));

        // 2. MEM.002/005: AT01 重复机构 / AT02 不存在机构 / BrTp 与 BrCorpClss 不匹配 / 注销机构带有效账户
        BusinessSubjectNotificationRequest dupBranch = new BusinessSubjectNotificationRequest();
        dupBranch.setMessageCode("MEM.002.002");
        dupBranch.setChannelCode("100596");
        dupBranch.setParticipantCode("000023129");
        dupBranch.setChangeType("AT01");
        dupBranch.setFullNameZh("重复新增机构");
        assertThatThrownBy(() -> notificationService.send(dupBranch))
            .isInstanceOfSatisfying(BusinessValidationException.class,
                ex -> assertThat(ex.getCode()).isEqualTo("BRANCH_ALREADY_EXISTS"));

        BusinessSubjectNotificationRequest missingBranch = new BusinessSubjectNotificationRequest();
        missingBranch.setMessageCode("MEM.002.002");
        missingBranch.setChannelCode("100596");
        missingBranch.setParticipantCode("889900112");
        missingBranch.setChangeType("AT02");
        missingBranch.setFullNameZh("不存在机构");
        assertThatThrownBy(() -> notificationService.send(missingBranch))
            .isInstanceOfSatisfying(BusinessValidationException.class,
                ex -> assertThat(ex.getCode()).isEqualTo("BRANCH_NOT_FOUND"));

        BusinessSubjectNotificationRequest badCorpClass = new BusinessSubjectNotificationRequest();
        badCorpClass.setMessageCode("MEM.002.002");
        badCorpClass.setChannelCode("100596");
        badCorpClass.setParticipantCode("889900113");
        badCorpClass.setChangeType("AT01");
        badCorpClass.setFullNameZh("非法人产品错配法人级别");
        badCorpClass.setBranchType("4");
        badCorpClass.setBranchClass("401");
        badCorpClass.setCorporateClass("CC00");
        assertThatThrownBy(() -> notificationService.send(badCorpClass))
            .isInstanceOfSatisfying(BusinessValidationException.class,
                ex -> assertThat(ex.getCode()).isEqualTo("BRANCH_CORPORATE_CLASS_MISMATCH"));

        BusinessSubjectNotificationRequest canceledWithActiveAcct = new BusinessSubjectNotificationRequest();
        canceledWithActiveAcct.setMessageCode("MEM.002.002");
        canceledWithActiveAcct.setChannelCode("100596");
        canceledWithActiveAcct.setParticipantCode("000023129");
        canceledWithActiveAcct.setChangeType("AT02");
        canceledWithActiveAcct.setBranchStatus("ST03");
        canceledWithActiveAcct.setTransactionAccountStatus("ST01");
        assertThatThrownBy(() -> notificationService.send(canceledWithActiveAcct))
            .isInstanceOfSatisfying(BusinessValidationException.class,
                ex -> assertThat(ex.getCode()).isEqualTo("CANCELED_BRANCH_ACCOUNT_ACTIVE"));

        // 3. MEM.005: BrTp=5 虚拟资管清空 TxAcctId/RegAcctId；非银出金三元组不全、BrAcctNm >30 字、管理员 ID 重复拒绝
        BusinessSubjectNotificationRequest virtualMem005 = new BusinessSubjectNotificationRequest();
        virtualMem005.setMessageCode("MEM.005.002");
        virtualMem005.setChannelCode("100596");
        virtualMem005.setParticipantCode("889900115");
        virtualMem005.setChangeType("AT01");
        virtualMem005.setFullNameZh("虚拟资管机构MEM005");
        virtualMem005.setShortNameZh("虚拟资管005");
        virtualMem005.setBranchType("5");
        virtualMem005.setBranchClass("501");
        virtualMem005.setCorporateClass("CC00");
        virtualMem005.setProvinceCode("31");
        virtualMem005.setBranchStatus("ST01");
        virtualMem005.setTransactionAccountId("T151005963188990011500");
        virtualMem005.setCustodyAccountId("C151005963188990011500");
        notificationService.send(virtualMem005);
        BranchParticipantRecord savedVirtual005 = subjectMapper.findBranch("100596", "889900115");
        assertThat(savedVirtual005.getTransactionAccountId()).isNull();
        assertThat(savedVirtual005.getCustodyAccountId()).isNull();

        BusinessSubjectNotificationRequest longAcctNm = new BusinessSubjectNotificationRequest();
        longAcctNm.setMessageCode("MEM.005.002");
        longAcctNm.setChannelCode("100596");
        longAcctNm.setParticipantCode("889900116");
        longAcctNm.setChangeType("AT01");
        longAcctNm.setFullNameZh("超长户名机构");
        longAcctNm.setBranchAccountName("零一二三四五六七八九零一二三四五六七八九零一二三四五六七八九超");
        assertThatThrownBy(() -> notificationService.send(longAcctNm))
            .isInstanceOfSatisfying(BusinessValidationException.class,
                ex -> assertThat(ex.getCode()).isEqualTo("BRANCH_ACCOUNT_NAME_TOO_LONG"));

        BusinessSubjectNotificationRequest partialNonBank = new BusinessSubjectNotificationRequest();
        partialNonBank.setMessageCode("MEM.005.002");
        partialNonBank.setChannelCode("100596");
        partialNonBank.setParticipantCode("889900117");
        partialNonBank.setChangeType("AT01");
        partialNonBank.setFullNameZh("出金账户不完整机构");
        partialNonBank.setNonBankAcctSvcr("100596000001");
        assertThatThrownBy(() -> notificationService.send(partialNonBank))
            .isInstanceOfSatisfying(BusinessValidationException.class,
                ex -> assertThat(ex.getCode()).isEqualTo("NON_BANK_ACCOUNT_INCOMPLETE"));

        BusinessSubjectNotificationRequest dupAdmin = new BusinessSubjectNotificationRequest();
        dupAdmin.setMessageCode("MEM.005.002");
        dupAdmin.setChannelCode("100596");
        dupAdmin.setParticipantCode("889900118");
        dupAdmin.setChangeType("AT01");
        dupAdmin.setFullNameZh("管理员重号机构");
        dupAdmin.setAdmin1Id("SAMEADM");
        dupAdmin.setAdmin1Name("甲");
        dupAdmin.setAdmin1Status("US01");
        dupAdmin.setAdmin2Id("SAMEADM");
        dupAdmin.setAdmin2Name("乙");
        dupAdmin.setAdmin2Status("US01");
        assertThatThrownBy(() -> notificationService.send(dupAdmin))
            .isInstanceOfSatisfying(BusinessValidationException.class,
                ex -> assertThat(ex.getCode()).isEqualTo("ADMIN_ID_DUPLICATE"));

        // 4. MEM.003: 限制 UT04；无手机号不可设 CelPubMk
        BusinessSubjectNotificationRequest ut03Trader = new BusinessSubjectNotificationRequest();
        ut03Trader.setMessageCode("MEM.003.002");
        ut03Trader.setChannelCode("100596");
        ut03Trader.setParticipantCode("000023129");
        ut03Trader.setChangeType("AT01");
        ut03Trader.setUserId("TRUT03");
        ut03Trader.setUserType("UT03");
        ut03Trader.setUserName("非法管理员类交易员");
        assertThatThrownBy(() -> notificationService.send(ut03Trader))
            .isInstanceOfSatisfying(BusinessValidationException.class,
                ex -> assertThat(ex.getCode()).isEqualTo("TRADER_USER_TYPE_INVALID"));

        BusinessSubjectNotificationRequest pubNoMobile = new BusinessSubjectNotificationRequest();
        pubNoMobile.setMessageCode("MEM.003.002");
        pubNoMobile.setChannelCode("100596");
        pubNoMobile.setParticipantCode("000023129");
        pubNoMobile.setChangeType("AT01");
        pubNoMobile.setUserId("TRNOPHONE");
        pubNoMobile.setUserName("无手机公开标识交易员");
        pubNoMobile.setMobilePublicFlag("1");
        assertThatThrownBy(() -> notificationService.send(pubNoMobile))
            .isInstanceOfSatisfying(BusinessValidationException.class,
                ex -> assertThat(ex.getCode()).isEqualTo("MOBILE_PUBLIC_FLAG_WITHOUT_MOBILE"));

        // 5. MEM.007 上行服务：携带 AcctFctvDt/AcctDueDt 新增，随后 SC04 + OT03 留空 AcctType 删除账户通过
        Mem007UplinkRequest addReq = new Mem007UplinkRequest();
        addReq.setChannelCode("100596");
        addReq.setChangeCategory("CC00");
        addReq.setSocCode("91310000MA1KACCT99");
        addReq.setCustomerName("账户有效期与删户测试企业");
        addReq.setMainBusinessAddress("上海市浦东新区测试路99号");
        addReq.setTechFlag("1");
        Mem007UplinkRequest.AccountItem acct = new Mem007UplinkRequest.AccountItem();
        acct.setAcctOperTp("OT01");
        acct.setAcctName("有效期测试基本户");
        acct.setAcctNo("6222000000000999901");
        acct.setAcctSvcr("000000023129");
        acct.setAcctType("AT01");
        acct.setAcctFctvDt("2026-01-01");
        acct.setAcctDueDt("2030-12-31");
        addReq.setAccounts(Collections.singletonList(acct));
        Map<String, Object> added = uplinkAdminService.submitMem007(addReq);
        assertThat(added.get("status")).isEqualTo("COMPLETED");
        EnterpriseCustomerRecord savedEnt = subjectMapper.findEnterpriseBySoc("100596", "91310000MA1KACCT99");
        assertThat(savedEnt.getBusinessAddress()).isEqualTo("上海市浦东新区测试路99号");
        assertThat(savedEnt.getTechnologyFlag()).isEqualTo("1");
        EnterpriseSettlementAccountRecord savedAcct =
            subjectMapper.findSettlementAccountByChannel("100596", "6222000000000999901", "000000023129");
        assertThat(savedAcct.getEffectiveFrom()).isEqualTo(LocalDate.of(2026, 1, 1));
        assertThat(savedAcct.getEffectiveTo()).isEqualTo(LocalDate.of(2030, 12, 31));

        Mem007UplinkRequest delReq = new Mem007UplinkRequest();
        delReq.setChannelCode("100596");
        delReq.setChangeCategory("CC01");
        delReq.setSubChangeCategory("SC04");
        delReq.setSubOperType("OT02");
        delReq.setSocCode("91310000MA1KACCT99");
        Mem007UplinkRequest.AccountItem delAcct = new Mem007UplinkRequest.AccountItem();
        delAcct.setAcctOperTp("OT03");
        delAcct.setAcctName("有效期测试基本户");
        delAcct.setAcctNo("6222000000000999901");
        delAcct.setAcctSvcr("000000023129");
        delAcct.setAcctType(null);
        delReq.setAccounts(Collections.singletonList(delAcct));
        Map<String, Object> deleted = uplinkAdminService.submitMem007(delReq);
        assertThat(deleted.get("status")).isEqualTo("COMPLETED");
    }

    private InboundResult submitUp(String messageCode, String messageId, String channelCode, String xml) {
        TransportHeader header = headerFactory.outgoing(
            messageCode, messageId, channelCode, "000000", channelCode, "000000", "U"
        );
        return inboundMessageService.handle(
            headerCodec.assemble(header, xml.getBytes(StandardCharsets.UTF_8))
        );
    }

    private String msgId(String id) {
        return "<MsgId><Id>" + id + "</Id><CreDtTm>" + DATE_TIME.format(LocalDateTime.now())
            + "</CreDtTm></MsgId>";
    }

    private String today() {
        return DATE.format(businessDateProvider.currentDate());
    }
}
