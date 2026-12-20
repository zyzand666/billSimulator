package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.RecourseRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.RecourseMapper;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.protocol.TransportHeaderCodec;
import com.finance.billsim.service.BusinessDateProvider;
import com.finance.billsim.service.InboundMessageService;
import com.finance.billsim.service.InboundResult;
import com.finance.billsim.service.TransportHeaderFactory;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/**
 * 动态新接入渠道全链路回归集成测试，覆盖三个真实动态渠道缺陷修复：
 * 1. 动态渠道使用 DT01 票据账户出票（NES.001.001）解析 12 位支付系统行号；
 * 2. 动态渠道背书签收（NES.006.001 + CIM.004.002）正确写入 9 位持票人参与者代码；
 * 3. 动态渠道显式 RecorInf 追索通知（NES.012.001）同时兼容 9 位参与者代码与历史 6 位渠道号持票记录。
 */
@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "simulator.approval-scheduler-enabled=false",
    "simulator.business-window-daytime=00:00-23:59",
    "simulator.business-window-cutoff=23:59",
    "spring.datasource.url=jdbc:h2:mem:billsim-dynamic-channel;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
@Transactional
class DynamicChannelFlowIntegrationTest {
    private static final String CHANNEL = "109977";
    private static final String BRANCH = "109977001";
    private static final String SYS_BANK = "109977000001";
    private static final String EXCHANGE_CHANNEL = "000000";
    private static final String P_ZERO = "000000000";
    private static final String E1_SOC = "91310000MA9977001X";
    private static final String E2_SOC = "91310000MA9977002X";
    private static final String E3_SOC = "91310000MA9977003X";
    private static final String E1_NAME = "动态测试企业一";
    private static final String E2_NAME = "动态测试企业二";
    private static final String E3_NAME = "动态测试企业三";
    private static final DateTimeFormatter BASIC_DATE = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final DateTimeFormatter ISO_DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter ISO_DT =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");

    private final AtomicLong seq = new AtomicLong(9977000001L);

    @Autowired
    private InboundMessageService inboundMessageService;

    @Autowired
    private TransportHeaderFactory headerFactory;

    @Autowired
    private TransportHeaderCodec headerCodec;

    @Autowired
    private BusinessDateProvider businessDateProvider;

    @Autowired
    private BusinessMapper businessMapper;

    @Autowired
    private RecourseMapper recourseMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private String e1TicketAcct;
    private String e2TicketAcct;
    private String e3TicketAcct;

    @Test
    void dynamicChannelSupportsDt01IssueNineDigitEndorsementHolderAndExplicitRecorInf() {
        LocalDate bizDate = businessDateProvider.currentDate();
        onboardDynamicChannel(bizDate);

        // 缺陷 1 回归：动态渠道使用 DT01 票据账户（不携带 BrAcctInf）成功出票
        String issueMsgId = nextMsgId(CHANNEL, BRANCH);
        InboundResult issueResult = sendUplink(
            "NES.001.001",
            issueMsgId,
            CHANNEL,
            buildNes001Dt01(issueMsgId, bizDate)
        );
        assertThat(issueResult.getStatus()).isEqualTo("COMPLETED");
        String packageNo = jdbcTemplate.queryForObject(
            "SELECT package_no FROM sim_bill WHERE drawer_channel_code = ? ORDER BY id DESC LIMIT 1",
            String.class,
            CHANNEL
        );
        assertThat(packageNo).isNotNull();
        assertThat(packageNo).hasSize(30);
        assertThat(packageNo).startsWith("6" + SYS_BANK);

        BillRecord rootBill = findSingleBill(packageNo, 1L, 100000L);
        assertThat(rootBill.getCurrentHolderParticipantCode()).isEqualTo(BRANCH);

        // 提示承兑 + 承兑签收（E3）
        String acptMsgId = nextMsgId(CHANNEL, BRANCH);
        LocalDateTime acptTime = LocalDateTime.now();
        InboundResult acptApply = sendUplink(
            "NES.002.001",
            acptMsgId,
            CHANNEL,
            buildNes002(acptMsgId, acptTime, bizDate, packageNo)
        );
        assertThat(acptApply.getStatus()).isEqualTo("APPLICATION_ACCEPTED");
        String acptSignId = nextMsgId(CHANNEL, BRANCH);
        InboundResult acptSign = sendUplink(
            "CIM.004.002",
            acptSignId,
            CHANNEL,
            buildCim004(acptSignId, acptMsgId, acptTime, bizDate, e3TicketAcct, "CC00")
        );
        assertThat(acptSign.getStatus()).isEqualTo("COMPLETED");

        // 提示收票 + 收票签收（E1）
        String colMsgId = nextMsgId(CHANNEL, BRANCH);
        LocalDateTime colTime = LocalDateTime.now();
        InboundResult colApply = sendUplink(
            "NES.003.001",
            colMsgId,
            CHANNEL,
            buildNes003(colMsgId, colTime, bizDate, packageNo)
        );
        assertThat(colApply.getStatus()).isEqualTo("APPLICATION_ACCEPTED");
        String colSignId = nextMsgId(CHANNEL, BRANCH);
        InboundResult colSign = sendUplink(
            "CIM.004.002",
            colSignId,
            CHANNEL,
            buildCim004(colSignId, colMsgId, colTime, bizDate, e1TicketAcct, null)
        );
        assertThat(colSign.getStatus()).isEqualTo("COMPLETED");

        // 缺陷 2 回归：动态渠道拆分背书（E1 -> E2，三段子票）后，持票人参与者代码必须为 9 位机构码 109977001
        endorseSplit(bizDate, packageNo, "000000000001,000000030000", "300.00");
        endorseSplit(bizDate, packageNo, "000000030001,000000060000", "300.00");
        endorseSplit(bizDate, packageNo, "000000060001,000000090000", "300.00");

        BillRecord child1 = findSingleBill(packageNo, 1L, 30000L);
        BillRecord child2 = findSingleBill(packageNo, 30001L, 60000L);
        BillRecord child3 = findSingleBill(packageNo, 60001L, 90000L);
        assertThat(child1.getCurrentHolderChannelCode()).isEqualTo(CHANNEL);
        assertThat(child1.getCurrentHolderParticipantCode()).isEqualTo(BRANCH);
        assertThat(child1.getCurrentHolderParticipantIdentifier()).isEqualTo(e2TicketAcct);

        // 缺陷 3 回归 A：显式 RecorInf 指定动态渠道前手背书人 E1
        String rec1MsgId = nextMsgId(CHANNEL, BRANCH);
        InboundResult rec1 = sendUplink(
            "NES.012.001",
            rec1MsgId,
            CHANNEL,
            buildNes012(rec1MsgId, bizDate, packageNo, "000000000001,000000030000", "300.00",
                e2Party(), e1Party())
        );
        assertThat(rec1.getStatus()).isEqualTo("APPLICATION_ACCEPTED");
        RecourseRecord rec1Record =
            recourseMapper.findRecourseByApplicationMessageInstanceId(rec1.getMessageInstanceId());
        assertThat(rec1Record.getRecourseeChannelCode()).isEqualTo(CHANNEL);
        assertThat(rec1Record.getRecourseeParticipantCode()).isEqualTo(BRANCH);
        assertThat(rec1Record.getRecourseeIdentifier()).isEqualTo(e1TicketAcct);

        // 缺陷 3 回归 B：显式 RecorInf 指定动态渠道承兑人 E3
        String rec2MsgId = nextMsgId(CHANNEL, BRANCH);
        InboundResult rec2 = sendUplink(
            "NES.012.001",
            rec2MsgId,
            CHANNEL,
            buildNes012(rec2MsgId, bizDate, packageNo, "000000030001,000000060000", "300.00",
                e2Party(), e3Party())
        );
        assertThat(rec2.getStatus()).isEqualTo("APPLICATION_ACCEPTED");
        RecourseRecord rec2Record =
            recourseMapper.findRecourseByApplicationMessageInstanceId(rec2.getMessageInstanceId());
        assertThat(rec2Record.getRecourseeChannelCode()).isEqualTo(CHANNEL);
        assertThat(rec2Record.getRecourseeParticipantCode()).isEqualTo(BRANCH);
        assertThat(rec2Record.getRecourseeIdentifier()).isEqualTo(e3TicketAcct);

        // 历史数据兼容回归：若存量动态渠道背书票据的 current_holder_participant_code 为 6 位渠道号，追索仍可通过
        jdbcTemplate.update(
            "UPDATE sim_bill SET current_holder_participant_code = ? WHERE id = ?",
            CHANNEL,
            child3.getId()
        );
        jdbcTemplate.update(
            "UPDATE sim_endorsement SET endorser_participant_code = ?, endorsee_participant_code = ? WHERE bill_id = ?",
            CHANNEL,
            CHANNEL,
            child3.getId()
        );
        String rec3MsgId = nextMsgId(CHANNEL, BRANCH);
        InboundResult rec3 = sendUplink(
            "NES.012.001",
            rec3MsgId,
            CHANNEL,
            buildNes012(rec3MsgId, bizDate, packageNo, "000000060001,000000090000", "300.00",
                e2Party(), e1Party())
        );
        assertThat(rec3.getStatus()).isEqualTo("APPLICATION_ACCEPTED");
        RecourseRecord rec3Record =
            recourseMapper.findRecourseByApplicationMessageInstanceId(rec3.getMessageInstanceId());
        assertThat(rec3Record.getRecourseeChannelCode()).isEqualTo(CHANNEL);
        assertThat(rec3Record.getRecourseeParticipantCode()).isEqualTo(BRANCH);
        assertThat(rec3Record.getRecourseeIdentifier()).isEqualTo(e1TicketAcct);
    }

    private void onboardDynamicChannel(LocalDate bizDate) {
        String m1 = nextMsgId(EXCHANGE_CHANNEL, P_ZERO);
        assertThat(sendDownNotification("MEM.001.002", m1, buildMem001(m1)).getStatus())
            .isEqualTo("COMPLETED");
        String m2 = nextMsgId(EXCHANGE_CHANNEL, P_ZERO);
        assertThat(sendDownNotification("MEM.002.002", m2, buildMem002(m2)).getStatus())
            .isEqualTo("COMPLETED");
        e1TicketAcct = registerEnterprise(bizDate, E1_NAME, E1_SOC, "6222997700000000001", "1");
        e2TicketAcct = registerEnterprise(bizDate, E2_NAME, E2_SOC, "6222997700000000002", "2");
        e3TicketAcct = registerEnterprise(bizDate, E3_NAME, E3_SOC, "6222997700000000003", "3");
    }

    private String registerEnterprise(
        LocalDate bizDate,
        String name,
        String soc,
        String acctNo,
        String suffix
    ) {
        String msgId = nextMsgId(CHANNEL, BRANCH);
        String bdStr = bizDate.format(ISO_DATE);
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>" + msgIdXml(msgId, LocalDateTime.now())
            + "<RgstInf><AppBrId>" + CHANNEL + "</AppBrId></RgstInf>"
            + "<BusiInf><Dt>" + bdStr + "</Dt><ChgCtgy>CC00</ChgCtgy></BusiInf>"
            + "<CorpAttr><Name>" + name + "</Name><SocCode>" + soc + "</SocCode></CorpAttr>"
            + "<CorpProp><CorpScale>SC02</CorpScale><IndCls>C0000</IndCls>"
            + "<DrAcg>0</DrAcg><IsGr>0</IsGr><CorpTp>CT01</CorpTp><IsTech>0</IsTech></CorpProp>"
            + "<CorpAcctInf><AcctOperTp>OT01</AcctOperTp><AcctNm>" + name + "</AcctNm>"
            + "<Acct>" + acctNo + "</Acct><AcctSvcr>" + SYS_BANK + "</AcctSvcr>"
            + "<AcctType>AT01</AcctType><AcctFctvDt>" + bdStr + "</AcctFctvDt></CorpAcctInf>"
            + "<PsnInf><Name>法人代表" + suffix + "</Name><DocTp>DC01</DocTp>"
            + "<DocNb>31010119900101099" + suffix + "</DocNb></PsnInf>"
            + "</MainBody><PtcptSgntr>DYNAMIC-TEST-SIG</PtcptSgntr></Document>";
        assertThat(sendUplink("MEM.007.001", msgId, EXCHANGE_CHANNEL, xml).getStatus())
            .isEqualTo("COMPLETED");
        return jdbcTemplate.queryForObject(
            "SELECT account_no FROM sim_enterprise_ticket_account "
                + "WHERE business_channel_code = ? ORDER BY id DESC LIMIT 1",
            String.class,
            CHANNEL
        );
    }

    private void endorseSplit(
        LocalDate bizDate,
        String packageNo,
        String range,
        String amount
    ) {
        String applyId = nextMsgId(CHANNEL, BRANCH);
        LocalDateTime applyTime = LocalDateTime.now();
        InboundResult apply = sendUplink(
            "NES.006.001",
            applyId,
            CHANNEL,
            buildNes006(applyId, applyTime, bizDate, packageNo, range, amount)
        );
        assertThat(apply.getStatus()).isEqualTo("APPLICATION_ACCEPTED");
        String signId = nextMsgId(CHANNEL, BRANCH);
        InboundResult sign = sendUplink(
            "CIM.004.002",
            signId,
            CHANNEL,
            buildCim004(signId, applyId, applyTime, bizDate, e2TicketAcct, null)
        );
        assertThat(sign.getStatus()).isEqualTo("COMPLETED");
    }

    private BillRecord findSingleBill(String packageNo, long start, long end) {
        List<BillRecord> bills = businessMapper.findBillsByPackageNo(packageNo);
        return bills.stream()
            .filter(b -> Long.valueOf(start).equals(b.getRangeStartNo())
                && Long.valueOf(end).equals(b.getRangeEndNo()))
            .findFirst()
            .orElseThrow(AssertionError::new);
    }

    private InboundResult sendUplink(
        String messageCode,
        String messageId,
        String origReceiver,
        String xml
    ) {
        TransportHeader header = headerFactory.outgoing(
            messageCode,
            messageId,
            CHANNEL,
            EXCHANGE_CHANNEL,
            CHANNEL,
            origReceiver,
            "U"
        );
        byte[] frame = headerCodec.assemble(header, xml.getBytes(StandardCharsets.UTF_8));
        return inboundMessageService.handle(frame);
    }

    private InboundResult sendDownNotification(String messageCode, String messageId, String xml) {
        TransportHeader header = headerFactory.outgoing(
            messageCode,
            messageId,
            EXCHANGE_CHANNEL,
            CHANNEL,
            EXCHANGE_CHANNEL,
            CHANNEL,
            "D"
        );
        byte[] frame = headerCodec.assemble(header, xml.getBytes(StandardCharsets.UTF_8));
        return inboundMessageService.handle(frame);
    }

    private String nextMsgId(String senderChannel, String participant) {
        String datePart = businessDateProvider.currentDate().format(BASIC_DATE);
        return senderChannel + participant + datePart + String.format("%010d", seq.getAndIncrement());
    }

    private String msgIdXml(String msgId, LocalDateTime now) {
        return "<MsgId><Id>" + msgId + "</Id><CreDtTm>" + now.format(ISO_DT) + "</CreDtTm></MsgId>";
    }

    private String buildMem001(String msgId) {
        LocalDateTime now = LocalDateTime.now();
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>" + msgIdXml(msgId, now)
            + "<MbrInfElmt><AltrnTp>AT01</AltrnTp>"
            + "<AltrnTm>" + now.format(ISO_DT) + "</AltrnTm>"
            + "<MbrId>" + CHANNEL + "</MbrId><MbrTp>MT01</MbrTp>"
            + "<MbrNm>动态渠道回归测试机构</MbrNm><MbrSts>ST01</MbrSts>"
            + "<MbrAcctSvcr>" + SYS_BANK + "</MbrAcctSvcr>"
            + "<ClearMode>CLE001</ClearMode></MbrInfElmt>"
            + "</MainBody><CdesSgntr>SIMULATED</CdesSgntr></Document>";
    }

    private String buildMem002(String msgId) {
        LocalDateTime now = LocalDateTime.now();
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>" + msgIdXml(msgId, now)
            + "<BrInfElmt><AltrnTp>AT01</AltrnTp>"
            + "<AltrnTm>" + now.format(ISO_DT) + "</AltrnTm>"
            + "<MbrId>" + CHANNEL + "</MbrId><BrId>" + BRANCH + "</BrId>"
            + "<BrCd>121000003110997700100</BrCd><BrTp>2</BrTp><BrClss>202</BrClss>"
            + "<FullNmZh>动态渠道测试直连分行</FullNmZh><ShrtNmZh>动态测试分行</ShrtNmZh>"
            + "<SocCode>91310000MA9977000X</SocCode><PrCd>31</PrCd>"
            + "<BrCorpClss>CC00</BrCorpClss><ProdBegDt>2020-01-01</ProdBegDt>"
            + "<ProdEndDt>2099-12-31</ProdEndDt><BrSts>ST01</BrSts>"
            + "<TxAcctSts>ST01</TxAcctSts><RegAcctSts>ST01</RegAcctSts>"
            + "<CorpRep>测试法人</CorpRep><Addr>上海</Addr><Attn>测试经办</Attn>"
            + "<Tel>021-69977001</Tel><FxCd>021-69977001</FxCd><ZpCd>200120</ZpCd>"
            + "<SysPartyAcctSvcr>" + SYS_BANK + "</SysPartyAcctSvcr></BrInfElmt>"
            + "</MainBody><CdesSgntr>SIMULATED</CdesSgntr></Document>";
    }

    private String enterpriseParty(String name, String soc, String ticketAcct) {
        return "<AppBrId>" + CHANNEL + "</AppBrId>"
            + "<NoDrtPtcptInf>"
            + "<Name>" + name + "</Name>"
            + "<SocCode>" + soc + "</SocCode>"
            + "<DistTp>DT01</DistTp>"
            + "<CdAcctInf><Acct>" + ticketAcct + "</Acct></CdAcctInf>"
            + "</NoDrtPtcptInf>";
    }

    private String e1Party() {
        return enterpriseParty(E1_NAME, E1_SOC, e1TicketAcct);
    }

    private String e2Party() {
        return enterpriseParty(E2_NAME, E2_SOC, e2TicketAcct);
    }

    private String e3Party() {
        return enterpriseParty(E3_NAME, E3_SOC, e3TicketAcct);
    }

    private String draftBasic(String packageNo, String range, String amount) {
        return "<DraftBasicInf><CdNo>" + packageNo + "</CdNo><CdRange>" + range + "</CdRange>"
            + "<CdAmt Ccy=\"CNY\">" + amount + "</CdAmt><StdAmt Ccy=\"CNY\">0.01</StdAmt>"
            + "</DraftBasicInf>";
    }

    private String buildNes001Dt01(String msgId, LocalDate bizDate) {
        String bdStr = bizDate.format(ISO_DATE);
        String dueStr = bizDate.plusMonths(6).format(ISO_DATE);
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>" + msgIdXml(msgId, LocalDateTime.now())
            + "<DwrInf>" + e1Party() + "</DwrInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + "<BusiInf><Dt>" + bdStr + "</Dt><BusiCategory>BC01</BusiCategory>"
            + "<BnedMtmrkInf><BnedMtmrk>EM00</BnedMtmrk></BnedMtmrkInf><CdSplit>1</CdSplit></BusiInf>"
            + "<DraftBasicInf><CdAmt Ccy=\"CNY\">1000.00</CdAmt><StdAmt Ccy=\"CNY\">0.01</StdAmt></DraftBasicInf>"
            + "<DraftInf><CdMedia>ME02</CdMedia><CdType>AC02</CdType><CdSource>CS02</CdSource>"
            + "<IssDt>" + bdStr + "</IssDt><DueDt>" + dueStr + "</DueDt></DraftInf>"
            + "<AcptPsnInf>" + e3Party() + "</AcptPsnInf>"
            + "<PyeeInf>" + e1Party() + "</PyeeInf>"
            + "</MainBody><PtcptSgntr>DYNAMIC-TEST-SIG</PtcptSgntr></Document>";
    }

    private String buildNes002(String msgId, LocalDateTime time, LocalDate bizDate, String packageNo) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>" + msgIdXml(msgId, time)
            + "<DwrInf>" + e1Party() + "</DwrInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + draftBasic(packageNo, "000000000001,000000100000", "1000.00")
            + "<BusiInf><Dt>" + bizDate.format(ISO_DATE) + "</Dt><BusiCategory>BC02</BusiCategory>"
            + "<UcondlConsgnmtMrk>CC00</UcondlConsgnmtMrk></BusiInf>"
            + "</MainBody><PtcptSgntr>DYNAMIC-TEST-SIG</PtcptSgntr></Document>";
    }

    private String buildNes003(String msgId, LocalDateTime time, LocalDate bizDate, String packageNo) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>" + msgIdXml(msgId, time)
            + "<DwrInf>" + e1Party() + "</DwrInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + draftBasic(packageNo, "000000000001,000000100000", "1000.00")
            + "<BusiInf><Dt>" + bizDate.format(ISO_DATE) + "</Dt><BusiCategory>BC03</BusiCategory></BusiInf>"
            + "</MainBody><PtcptSgntr>DYNAMIC-TEST-SIG</PtcptSgntr></Document>";
    }

    private String buildNes006(
        String msgId,
        LocalDateTime time,
        LocalDate bizDate,
        String packageNo,
        String range,
        String amount
    ) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>" + msgIdXml(msgId, time)
            + "<BedInf>" + e1Party() + "</BedInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + draftBasic(packageNo, range, amount)
            + "<BusiInf><Dt>" + bizDate.format(ISO_DATE) + "</Dt><BusiCategory>BC07</BusiCategory>"
            + "<BnedMtmrkInf><BnedMtmrk>EM00</BnedMtmrk></BnedMtmrkInf></BusiInf>"
            + "<BBedInf>" + e2Party() + "</BBedInf>"
            + "</MainBody><PtcptSgntr>DYNAMIC-TEST-SIG</PtcptSgntr></Document>";
    }

    private String buildNes012(
        String msgId,
        LocalDate bizDate,
        String packageNo,
        String range,
        String amount,
        String recourserXml,
        String recourseeXml
    ) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>" + msgIdXml(msgId, LocalDateTime.now())
            + "<RecerInf>" + recourserXml + "</RecerInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + draftBasic(packageNo, range, amount)
            + "<BusiInf><Dt>" + bizDate.format(ISO_DATE) + "</Dt><BusiCategory>BC15</BusiCategory></BusiInf>"
            + "<RecorInf>" + recourseeXml + "</RecorInf>"
            + "</MainBody><PtcptSgntr>DYNAMIC-TEST-SIG</PtcptSgntr></Document>";
    }

    private String buildCim004(
        String msgId,
        String origMsgId,
        LocalDateTime origTime,
        LocalDate bizDate,
        String signerId,
        String ucondl
    ) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>" + msgIdXml(msgId, LocalDateTime.now())
            + "<OrgnlMsgId><Id>" + origMsgId + "</Id><CreDtTm>" + origTime.format(ISO_DT)
            + "</CreDtTm></OrgnlMsgId>"
            + "<SgnPsnInf><AppBrId>" + CHANNEL + "</AppBrId><DrtPtcptInf><PtcptId>"
            + signerId + "</PtcptId></DrtPtcptInf></SgnPsnInf>"
            + "<SgnUpInf><Dt>" + bizDate.format(ISO_DATE) + "</Dt><SgnUpMk>SU00</SgnUpMk>"
            + (ucondl != null ? "<UcondlConsgnmtMrk>" + ucondl + "</UcondlConsgnmtMrk>" : "")
            + "</SgnUpInf></MainBody><PtcptSgntr>DYNAMIC-TEST-SIG</PtcptSgntr></Document>";
    }
}
