package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BranchParticipantRecord;
import com.finance.billsim.domain.BusinessChannelRecord;
import com.finance.billsim.domain.DevWorkstationRecord;
import com.finance.billsim.domain.DiscountRecord;
import com.finance.billsim.domain.EnterpriseCustomerRecord;
import com.finance.billsim.domain.EnterpriseSettlementAccountRecord;
import com.finance.billsim.domain.EnterpriseTicketAccountRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.ScenarioFactoryRunRecord;
import com.finance.billsim.domain.ScenarioFactoryStepRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.ScenarioFactoryMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import com.finance.billsim.service.BackEndorsementDetectionService;
import com.finance.billsim.service.BusinessDateProvider;
import com.finance.billsim.service.BusinessValidationException;
import com.finance.billsim.service.DownlinkSmartRoutingService;
import com.finance.billsim.service.InboundMessageService;
import com.finance.billsim.service.MessageIdService;
import com.finance.billsim.service.RecourseLiabilityMapService;
import com.finance.billsim.service.ResponsePolicyService;
import com.finance.billsim.service.ScenarioExecutionContext;
import com.finance.billsim.service.ScenarioFactoryService;
import com.finance.billsim.service.SingleBillTimeWarpService;
import com.finance.billsim.service.TransportHeaderFactory;
import com.finance.billsim.protocol.SimulatorXmlWriter;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.protocol.TransportHeaderCodec;
import com.finance.billsim.web.ScenarioFactoryRequest;
import com.finance.billsim.web.ScenarioRecipeStep;
import com.finance.billsim.web.SingleBillTimeWarpRequest;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/**
 * 第一期「场景造票工厂 + 单票时空机」全场景端到端集成测试。
 *
 * <p>刻意开启全部三级安全门禁（证书/登录/PKM）以验证外部未登录/未实现前置功能渠道在
 * {@code INTERNAL_BUILD_HANDOFF}、{@code PROXY_AUTO_SIGN}、{@code WAIT_REAL_EXTERNAL}
 * 三种策略及三档终态同步模式下的受控代签、补推 CIM.025、工作站自动认领与单票时空机行为。
 */
@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "simulator.default-response-auto-accept=true",
    "simulator.inbound-validation.require-certificate-binding=true",
    "simulator.inbound-validation.require-login=true",
    "simulator.inbound-validation.require-pkm-registration=true",
    "spring.datasource.url=jdbc:h2:mem:billsim-scenario-factory-p1;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
@AutoConfigureMockMvc
class ScenarioFactoryAndTimeWarpIntegrationTest {
    private static final String EXT_CHANNEL = "100888";
    private static final String EXT_BRANCH_CODE = "100888001";
    private static final String EXT_ENT_ACCOUNT = "EXT-888-ACCT";

    @Autowired
    private ScenarioFactoryService scenarioFactoryService;

    @Autowired
    private SingleBillTimeWarpService timeWarpService;

    @Autowired
    private DownlinkSmartRoutingService smartRoutingService;

    @Autowired
    private RecourseLiabilityMapService recourseLiabilityMapService;

    @Autowired
    private BackEndorsementDetectionService backEndorsementDetectionService;

    @Autowired
    private BusinessSubjectMapper subjectMapper;

    @Autowired
    private ScenarioFactoryMapper scenarioFactoryMapper;

    @Autowired
    private BusinessMapper businessMapper;

    @Autowired
    private MessageMapper messageMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private BusinessDateProvider businessDateProvider;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private InboundMessageService inboundMessageService;

    @Autowired
    private MessageIdService messageIdService;

    @Autowired
    private SimulatorXmlWriter xmlWriter;

    @Autowired
    private TransportHeaderFactory headerFactory;

    @Autowired
    private TransportHeaderCodec headerCodec;

    @Autowired
    private ResponsePolicyService responsePolicyService;

    @BeforeEach
    void ensureExternalChannelSeeded() {
        if (subjectMapper.findChannel(EXT_CHANNEL) == null) {
            BusinessChannelRecord ch = new BusinessChannelRecord();
            ch.setChannelCode(EXT_CHANNEL);
            ch.setChannelName("外部被测票据系统888");
            ch.setChannelType("CT01");
            ch.setChannelStatus("ACTIVE");
            subjectMapper.insertChannel(ch);
        }
        if (subjectMapper.findBranch(EXT_CHANNEL, EXT_BRANCH_CODE) == null) {
            BranchParticipantRecord br = new BranchParticipantRecord();
            br.setBusinessChannelCode(EXT_CHANNEL);
            br.setParticipantCode(EXT_BRANCH_CODE);
            br.setFullNameZh("外部测试直参行888");
            br.setShortNameZh("外部行888");
            br.setBranchType("BT01");
            br.setBranchClass("BC01");
            br.setBranchStatus("ACTIVE");
            br.setTransactionAccountStatus("ACTIVE");
            br.setCustodyAccountStatus("ACTIVE");
            subjectMapper.insertBranch(br);
        }
        boolean hasTicket = subjectMapper.findTicketAccounts().stream()
            .anyMatch(a -> EXT_CHANNEL.equals(a.getBusinessChannelCode())
                && EXT_ENT_ACCOUNT.equals(a.getAccountNo()));
        if (!hasTicket) {
            EnterpriseCustomerRecord ent = new EnterpriseCustomerRecord();
            ent.setBusinessChannelCode(EXT_CHANNEL);
            ent.setCustomerName("外部联调测试企业888");
            ent.setSocCode("91310000MA1EXT888X");
            ent.setSubjectIdentifier(EXT_ENT_ACCOUNT);
            ent.setCustomerStatus("ACTIVE");
            ent.setReportedDate(businessDateProvider.currentDate());
            subjectMapper.insertEnterprise(ent);

            EnterpriseTicketAccountRecord ta = new EnterpriseTicketAccountRecord();
            ta.setEnterpriseId(ent.getId());
            ta.setBusinessChannelCode(EXT_CHANNEL);
            ta.setAccountNo(EXT_ENT_ACCOUNT);
            ta.setAccountStatus("ACTIVE");
            subjectMapper.insertTicketAccount(ta);

            EnterpriseSettlementAccountRecord sa = new EnterpriseSettlementAccountRecord();
            sa.setEnterpriseId(ent.getId());
            sa.setBusinessChannelCode(EXT_CHANNEL);
            sa.setAccountNo("6228880000008881");
            sa.setAccountName("外部888结算户");
            sa.setOpenBankId(EXT_BRANCH_CODE);
            sa.setAccountType("AT01");
            sa.setRegistrationDate(businessDateProvider.currentDate());
            sa.setBackupClearingFlag("0");
            sa.setAccountStatus("ACTIVE");
            subjectMapper.insertSettlementAccount(sa);
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void catalogExposesAll8PresetsPoliciesAndExternalChannel() {
        Map<String, Object> catalog = scenarioFactoryService.catalog();
        List<Map<String, Object>> presets = (List<Map<String, Object>>) catalog.get("presets");
        List<Map<String, Object>> policies = (List<Map<String, Object>>) catalog.get("externalPolicies");
        List<Map<String, Object>> syncModes = (List<Map<String, Object>>) catalog.get("externalSyncModes");
        List<Map<String, Object>> extChannels = (List<Map<String, Object>>) catalog.get("externalChannels");

        assertThat(presets).hasSize(10);
        assertThat(policies).hasSize(4);
        assertThat(syncModes).hasSize(3);
        assertThat(extChannels)
            .anyMatch(ch -> EXT_CHANNEL.equals(ch.get("channelCode")));
    }

    @Test
    @SuppressWarnings("unchecked")
    void internalBuildHandoffStopBeforeLastSignThenProxyContinueSucceedsEvenWithAllGatesOn() {
        ScenarioFactoryRequest req = new ScenarioFactoryRequest();
        req.setPresetCode(ScenarioFactoryService.PRESET_SPLIT_MULTI_ENDORSE);
        req.setAmount(new BigDecimal("500000.00"));
        req.setEndorseHops(2);
        req.setSplitAmounts(Arrays.asList(new BigDecimal("200000.00")));
        req.setTargetChannelCode(EXT_CHANNEL);
        req.setTargetParticipantCode(EXT_ENT_ACCOUNT);
        req.setExternalPolicy(ScenarioFactoryService.POLICY_INTERNAL_BUILD_HANDOFF);
        req.setExternalSyncMode(ScenarioFactoryService.SYNC_STOP_BEFORE_LAST_SIGN);

        Map<String, Object> detail = scenarioFactoryService.createAndRun(req);
        ScenarioFactoryRunRecord run = (ScenarioFactoryRunRecord) detail.get("run");
        List<ScenarioFactoryStepRecord> steps = (List<ScenarioFactoryStepRecord>) detail.get("steps");
        List<BillRecord> bills = (List<BillRecord>) detail.get("bills");

        assertThat(run.getRunStatus()).isEqualTo("WAITING_EXTERNAL");
        assertThat(run.getPackageNo()).hasSize(30);
        // 拆包后至少产生 2 张活跃子票（20万 + 30万剩余）
        assertThat(bills.size()).isGreaterThanOrEqualTo(2);
        assertThat(steps).anyMatch(s -> "WAITING_EXTERNAL".equals(s.getStepStatus()));

        // 外部渠道未实现背书签收，点击「一键转为代签继续」接管
        Map<String, Object> resumed = scenarioFactoryService.proxyContinue(run.getId());
        ScenarioFactoryRunRecord doneRun = (ScenarioFactoryRunRecord) resumed.get("run");
        List<ScenarioFactoryStepRecord> doneSteps = (List<ScenarioFactoryStepRecord>) resumed.get("steps");
        List<BillRecord> doneBills = (List<BillRecord>) resumed.get("bills");

        assertThat(doneRun.getRunStatus()).isEqualTo("COMPLETED");
        assertThat(doneSteps).anyMatch(s -> "PROXY_SIGNED".equals(s.getStepStatus())
            && Integer.valueOf(1).equals(s.getProxySigned()));
        assertThat(doneBills).anyMatch(b ->
            EXT_CHANNEL.equals(b.getCurrentHolderChannelCode())
                && EXT_ENT_ACCOUNT.equals(b.getCurrentHolderParticipantIdentifier())
                && new BigDecimal("200000.00").compareTo(b.getFaceAmount()) == 0
        );
    }

    @Test
    @SuppressWarnings("unchecked")
    void internalBuildHandoffWithSyncFinalCim025AndAutoWorkstationClaim() {
        DevWorkstationRecord ws = smartRoutingService.saveWorkstation(
            null,
            "联调开发A",
            "10.88.88.88",
            EXT_CHANNEL,
            "http://10.88.88.88:9090/callback",
            true,
            true,
            "场景造票自动认领测试"
        );

        ScenarioFactoryRequest req = new ScenarioFactoryRequest();
        req.setPresetCode(ScenarioFactoryService.PRESET_READY_SPLITTABLE);
        req.setAmount(new BigDecimal("120000.00"));
        req.setTargetChannelCode(EXT_CHANNEL);
        req.setTargetParticipantCode(EXT_ENT_ACCOUNT);
        req.setExternalPolicy(ScenarioFactoryService.POLICY_INTERNAL_BUILD_HANDOFF);
        req.setExternalSyncMode(ScenarioFactoryService.SYNC_FINAL_CIM025);
        req.setClaimWorkstationId(ws.getId());

        Map<String, Object> detail = scenarioFactoryService.createAndRun(req);
        ScenarioFactoryRunRecord run = (ScenarioFactoryRunRecord) detail.get("run");
        List<ScenarioFactoryStepRecord> steps = (List<ScenarioFactoryStepRecord>) detail.get("steps");
        List<BillRecord> bills = (List<BillRecord>) detail.get("bills");

        assertThat(run.getRunStatus()).isEqualTo("COMPLETED");
        assertThat(bills).anyMatch(b ->
            EXT_CHANNEL.equals(b.getCurrentHolderChannelCode())
                && EXT_ENT_ACCOUNT.equals(b.getCurrentHolderParticipantIdentifier())
        );
        // 验证自动登记了 V64 票据包认领
        assertThat(smartRoutingService.findBillClaims(run.getPackageNo()))
            .anyMatch(rule -> ws.getId().equals(rule.getWorkstationId()));
        // 验证补推了真实 XSD 校验通过的终态 CIM.025.001
        ScenarioFactoryStepRecord syncStep = steps.stream()
            .filter(s -> "SYNC_FINAL_CIM025".equals(s.getStepCode()))
            .findFirst()
            .orElseThrow(AssertionError::new);
        assertThat(syncStep.getStepStatus()).isEqualTo("COMPLETED");
        MessageRecord cim025Msg = messageMapper.findById(syncStep.getMessageInstanceId());
        assertThat(cim025Msg).isNotNull();
        assertThat(cim025Msg.getMessageCode()).isEqualTo("CIM.025.001");
        assertThat(cim025Msg.getReceiverChannelCode()).isEqualTo(EXT_CHANNEL);
        Integer outboxCount = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sim_outbox WHERE message_instance_id = ?",
            Integer.class,
            cim025Msg.getId()
        );
        assertThat(outboxCount).isEqualTo(1);
    }

    @Test
    @SuppressWarnings("unchecked")
    void proxyAutoSignWithSilentProxyBuildsPledgedBillWithZeroExternalOutboxNoise() {
        ScenarioFactoryRequest req = new ScenarioFactoryRequest();
        req.setPresetCode(ScenarioFactoryService.PRESET_PLEDGED_ACTIVE);
        req.setAmount(new BigDecimal("200000.00"));
        req.setTargetChannelCode(EXT_CHANNEL);
        req.setTargetParticipantCode(EXT_ENT_ACCOUNT);
        req.setExternalPolicy(ScenarioFactoryService.POLICY_PROXY_AUTO_SIGN);
        req.setExternalSyncMode(ScenarioFactoryService.SYNC_SILENT_PROXY);

        Map<String, Object> detail = scenarioFactoryService.createAndRun(req);
        ScenarioFactoryRunRecord run = (ScenarioFactoryRunRecord) detail.get("run");
        List<ScenarioFactoryStepRecord> steps = (List<ScenarioFactoryStepRecord>) detail.get("steps");
        List<BillRecord> bills = (List<BillRecord>) detail.get("bills");

        assertThat(run.getRunStatus()).isEqualTo("COMPLETED");
        assertThat(steps).anyMatch(s -> Integer.valueOf(1).equals(s.getProxySigned()));
        assertThat(bills).anyMatch(b -> "已质押".equals(b.getCirculationFlag()));
        // SILENT_PROXY 模式下，所有涉及该票据的生成报文不应向外部入队 HTTP Outbox 任务
        Integer externalOutboxCount = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sim_outbox o JOIN sim_message m ON o.message_instance_id = m.id "
                + "WHERE m.business_package_no = ?",
            Integer.class,
            run.getPackageNo()
        );
        assertThat(externalOutboxCount).isEqualTo(0);
    }

    @Test
    @SuppressWarnings("unchecked")
    void commercialAcceptanceAc02AndAllRemainingPresetsCompleteCleanly() {
        // 1. 商票 AC02
        ScenarioFactoryRequest ac02 = new ScenarioFactoryRequest();
        ac02.setPresetCode(ScenarioFactoryService.PRESET_READY_SPLITTABLE);
        ac02.setBillType("AC02");
        ac02.setAmount(new BigDecimal("88000.00"));
        ac02.setExternalPolicy(ScenarioFactoryService.POLICY_INTERNAL_ONLY);
        Map<String, Object> ac02Res = scenarioFactoryService.createAndRun(ac02);
        List<BillRecord> ac02Bills = (List<BillRecord>) ac02Res.get("bills");
        assertThat(ac02Bills.get(0).getBillType()).isEqualTo("AC02");
        assertThat(ac02Bills.get(0).getBillStatus()).isEqualTo("已收票");
        assertThat(ac02Bills.get(0).getCirculationFlag()).isEqualTo("可流通");

        // 2. 买断式贴现 BC08
        ScenarioFactoryRequest buyout = new ScenarioFactoryRequest();
        buyout.setPresetCode(ScenarioFactoryService.PRESET_DISCOUNT_BUYOUT);
        buyout.setAmount(new BigDecimal("300000.00"));
        buyout.setExternalPolicy(ScenarioFactoryService.POLICY_INTERNAL_ONLY);
        Map<String, Object> buyoutRes = scenarioFactoryService.createAndRun(buyout);
        assertThat(((ScenarioFactoryRunRecord) buyoutRes.get("run")).getRunStatus()).isEqualTo("COMPLETED");

        // 3. 回购式贴现临期 BC09 + 单票时空机打开赎回窗口
        ScenarioFactoryRequest repo = new ScenarioFactoryRequest();
        repo.setPresetCode(ScenarioFactoryService.PRESET_DISCOUNT_REPO_NEAR_DUE);
        repo.setAmount(new BigDecimal("250000.00"));
        repo.setExternalPolicy(ScenarioFactoryService.POLICY_INTERNAL_ONLY);
        Map<String, Object> repoRes = scenarioFactoryService.createAndRun(repo);
        ScenarioFactoryRunRecord repoRun = (ScenarioFactoryRunRecord) repoRes.get("run");
        assertThat(repoRun.getRunStatus()).isEqualTo("COMPLETED");
        List<DiscountRecord> activeRepos = scenarioFactoryMapper.findActiveRepoDiscountsByPackageNo(repoRun.getPackageNo());
        assertThat(activeRepos).hasSize(1);
        LocalDate today = businessDateProvider.currentDate();
        assertThat(activeRepos.get(0).getRedemptionOpenDate()).isEqualTo(today.minusDays(1));
        assertThat(activeRepos.get(0).getRedemptionDueDate()).isEqualTo(today.plusDays(1));

        // 4. T-1 明日到期（全局营业日绝不变动）
        ScenarioFactoryRequest t1 = new ScenarioFactoryRequest();
        t1.setPresetCode(ScenarioFactoryService.PRESET_DUE_TOMORROW);
        t1.setAmount(new BigDecimal("150000.00"));
        t1.setExternalPolicy(ScenarioFactoryService.POLICY_INTERNAL_ONLY);
        Map<String, Object> t1Res = scenarioFactoryService.createAndRun(t1);
        List<BillRecord> t1Bills = (List<BillRecord>) t1Res.get("bills");
        assertThat(t1Bills.get(0).getDueDate()).isEqualTo(today.plusDays(1));
        assertThat(businessDateProvider.currentDate()).isEqualTo(today);

        // 5. 已拒付待追索票 → 直接激活追索权连带责任地图 ELIGIBLE_RECOURSE 模式
        ScenarioFactoryRequest recourse = new ScenarioFactoryRequest();
        recourse.setPresetCode(ScenarioFactoryService.PRESET_DISHONORED_RECOURSE);
        recourse.setAmount(new BigDecimal("180000.00"));
        recourse.setEndorseHops(2);
        recourse.setExternalPolicy(ScenarioFactoryService.POLICY_INTERNAL_ONLY);
        Map<String, Object> recourseRes = scenarioFactoryService.createAndRun(recourse);
        List<BillRecord> recourseBills = (List<BillRecord>) recourseRes.get("bills");
        BillRecord dishonored = recourseBills.get(recourseBills.size() - 1);
        Map<String, Object> recourseMap = recourseLiabilityMapService.buildForBill(dishonored.getId());
        Map<String, Object> recourseSummary = (Map<String, Object>) recourseMap.get("summary");
        assertThat(recourseSummary.get("mode")).isEqualTo("ELIGIBLE_RECOURSE");
        assertThat(recourseSummary.get("canInitiateNow")).isEqualTo(true);

        // 6. 转贴现/再贴现前置合规票
        ScenarioFactoryRequest tradeReady = new ScenarioFactoryRequest();
        tradeReady.setPresetCode(ScenarioFactoryService.PRESET_TRADE_READY);
        tradeReady.setAmount(new BigDecimal("1000000.00"));
        tradeReady.setExternalPolicy(ScenarioFactoryService.POLICY_INTERNAL_ONLY);
        Map<String, Object> tradeRes = scenarioFactoryService.createAndRun(tradeReady);
        assertThat(((ScenarioFactoryRunRecord) tradeRes.get("run")).getRunStatus()).isEqualTo("COMPLETED");
    }

    @Test
    @SuppressWarnings("unchecked")
    void singleBillTimeWarpShiftsSplitPackageDatesAndTriggersRepoMaturityWithoutMovingGlobalDate() {
        LocalDate globalBefore = businessDateProvider.currentDate();

        // 1. 造一张回购贴现票，再通过单票时空机将其回购截止日调至昨日并立即触发单票回购逾期解押
        ScenarioFactoryRequest repoReq = new ScenarioFactoryRequest();
        repoReq.setPresetCode(ScenarioFactoryService.PRESET_DISCOUNT_REPO_NEAR_DUE);
        repoReq.setAmount(new BigDecimal("210000.00"));
        repoReq.setExternalPolicy(ScenarioFactoryService.POLICY_INTERNAL_ONLY);
        Map<String, Object> repoCreated = scenarioFactoryService.createAndRun(repoReq);
        String repoPkg = ((ScenarioFactoryRunRecord) repoCreated.get("run")).getPackageNo();

        SingleBillTimeWarpRequest warpRepo = new SingleBillTimeWarpRequest();
        warpRepo.setPackageNo(repoPkg);
        warpRepo.setMode("SET_DUE_OFFSET");
        warpRepo.setDueOffsetDays(15);
        warpRepo.setRepoOpenOffsetDays(-5);
        warpRepo.setRepoDueOffsetDays(-1);
        warpRepo.setTriggerRepoMaturity(true);
        warpRepo.setOperatorSource("TEST_SUITE");

        Map<String, Object> warpResult = timeWarpService.warp(warpRepo);
        assertThat(warpResult.get("globalBusinessDateChanged")).isEqualTo(false);
        assertThat(businessDateProvider.currentDate()).isEqualTo(globalBefore);
        List<Map<String, Object>> repoMaturity = (List<Map<String, Object>>) warpResult.get("repoMaturityResults");
        assertThat(repoMaturity).hasSize(1);
        assertThat(repoMaturity.get(0).get("status")).isEqualTo("SUCCEEDED");
        // 确认回购贴现已释放，不再有 ACTIVE 回购记录
        assertThat(scenarioFactoryMapper.findActiveRepoDiscountsByPackageNo(repoPkg)).isEmpty();

        // 2. 造一张拆包票，通过 SHIFT_DAYS 调期并确认整包所有子票日期同步一致且写入 TIME_WARP 事件
        ScenarioFactoryRequest splitReq = new ScenarioFactoryRequest();
        splitReq.setPresetCode(ScenarioFactoryService.PRESET_SPLIT_MULTI_ENDORSE);
        splitReq.setAmount(new BigDecimal("400000.00"));
        splitReq.setExternalPolicy(ScenarioFactoryService.POLICY_INTERNAL_ONLY);
        Map<String, Object> splitCreated = scenarioFactoryService.createAndRun(splitReq);
        String splitPkg = ((ScenarioFactoryRunRecord) splitCreated.get("run")).getPackageNo();

        SingleBillTimeWarpRequest warpSplit = new SingleBillTimeWarpRequest();
        warpSplit.setPackageNo(splitPkg);
        warpSplit.setMode("EXACT_DATES");
        warpSplit.setTargetIssueDate(globalBefore.minusDays(20).toString());
        warpSplit.setTargetDueDate(globalBefore.toString());
        warpSplit.setTriggerPromptPayment(true);
        Map<String, Object> splitWarpRes = timeWarpService.warp(warpSplit);

        List<BillRecord> warpedChildren = scenarioFactoryMapper.findBillsByPackageNo(splitPkg);
        assertThat(warpedChildren.size()).isGreaterThanOrEqualTo(2);
        for (BillRecord child : warpedChildren) {
            assertThat(child.getIssueDate()).isEqualTo(globalBefore.minusDays(20));
            assertThat(child.getDueDate()).isEqualTo(globalBefore);
        }
        assertThat((List<?>) splitWarpRes.get("promptPaymentResults")).isNotEmpty();
        assertThat(businessDateProvider.currentDate()).isEqualTo(globalBefore);
    }

    @Test
    void validationGuardsRejectInvalidInputsCleanly() {
        ScenarioFactoryRequest badAmount = new ScenarioFactoryRequest();
        badAmount.setPresetCode(ScenarioFactoryService.PRESET_READY_SPLITTABLE);
        badAmount.setAmount(new BigDecimal("0.10"));
        assertThatThrownBy(() -> scenarioFactoryService.createAndRun(badAmount))
            .isInstanceOf(BusinessValidationException.class)
            .hasMessageContaining("1.00");

        ScenarioFactoryRequest badChannel = new ScenarioFactoryRequest();
        badChannel.setPresetCode(ScenarioFactoryService.PRESET_READY_SPLITTABLE);
        badChannel.setTargetChannelCode("999111");
        badChannel.setExternalPolicy(ScenarioFactoryService.POLICY_INTERNAL_BUILD_HANDOFF);
        assertThatThrownBy(() -> scenarioFactoryService.createAndRun(badChannel))
            .isInstanceOf(BusinessValidationException.class)
            .hasMessageContaining("999111");

        SingleBillTimeWarpRequest badWarp = new SingleBillTimeWarpRequest();
        badWarp.setMode("EXACT_DATES");
        assertThatThrownBy(() -> timeWarpService.warp(badWarp))
            .isInstanceOf(BusinessValidationException.class);
    }

    @Test
    void httpEndpointsServePresetsCreateListDetailAndTimeWarp() throws Exception {
        mockMvc.perform(get("/api/test-tools/scenario-factory/presets"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.presets.length()").value(10))
            .andExpect(jsonPath("$.externalPolicies.length()").value(4));

        ScenarioFactoryRequest req = new ScenarioFactoryRequest();
        req.setPresetCode(ScenarioFactoryService.PRESET_READY_SPLITTABLE);
        req.setAmount(new BigDecimal("100000.00"));
        req.setExternalPolicy(ScenarioFactoryService.POLICY_INTERNAL_ONLY);

        String createBody = mockMvc.perform(post("/api/test-tools/scenario-factory/runs")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(req)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.run.runStatus").value("COMPLETED"))
            .andExpect(jsonPath("$.run.packageNo").isNotEmpty())
            .andReturn()
            .getResponse()
            .getContentAsString();

        Map<?, ?> created = objectMapper.readValue(createBody, Map.class);
        Map<?, ?> runMap = (Map<?, ?>) created.get("run");
        String packageNo = String.valueOf(runMap.get("packageNo"));
        String runId = String.valueOf(runMap.get("id"));

        mockMvc.perform(get("/api/test-tools/scenario-factory/runs").param("packageNo", packageNo))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(1));

        mockMvc.perform(get("/api/test-tools/scenario-factory/runs/" + runId))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.steps.length()").value(3));

        SingleBillTimeWarpRequest warpReq = new SingleBillTimeWarpRequest();
        warpReq.setPackageNo(packageNo);
        warpReq.setMode("SET_DUE_OFFSET");
        warpReq.setDueOffsetDays(1);

        mockMvc.perform(post("/api/test-tools/time-warp/bill")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(warpReq)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.globalBusinessDateChanged").value(false))
            .andExpect(jsonPath("$.updatedBillCount").value(1));
    }

    @Test
    @SuppressWarnings("unchecked")
    void waitRealExternalDetectsAlreadySignedExternalCim004WithoutDoubleSigning() {
        ScenarioFactoryRequest req = new ScenarioFactoryRequest();
        req.setPresetCode(ScenarioFactoryService.PRESET_READY_SPLITTABLE);
        req.setAmount(new BigDecimal("160000.00"));
        req.setTargetChannelCode(EXT_CHANNEL);
        req.setTargetParticipantCode(EXT_ENT_ACCOUNT);
        req.setExternalPolicy(ScenarioFactoryService.POLICY_WAIT_REAL_EXTERNAL);
        req.setExternalSyncMode(ScenarioFactoryService.SYNC_FINAL_CIM025);

        Map<String, Object> paused = scenarioFactoryService.createAndRun(req);
        ScenarioFactoryRunRecord run = (ScenarioFactoryRunRecord) paused.get("run");
        List<ScenarioFactoryStepRecord> steps = (List<ScenarioFactoryStepRecord>) paused.get("steps");
        assertThat(run.getRunStatus()).isEqualTo("WAITING_EXTERNAL");

        ScenarioFactoryStepRecord waitingStep = steps.stream()
            .filter(s -> "WAITING_EXTERNAL".equals(s.getStepStatus()))
            .findFirst()
            .orElseThrow(AssertionError::new);
        MessageRecord appMsg = messageMapper.findById(waitingStep.getMessageInstanceId());
        assertThat(appMsg).isNotNull();

        // 模拟外部系统已自己发出真实 CIM.004.002 (SU00) 签收
        String responseId = messageIdService.nextChannelMessageId(EXT_CHANNEL, EXT_BRANCH_CODE);
        String body = xmlWriter.cim004(
            responseId,
            LocalDateTime.now(),
            appMsg.getMessageId(),
            appMsg.getMessageCreatedAt(),
            EXT_CHANNEL,
            EXT_BRANCH_CODE,
            "SU00",
            null,
            "外部系统真实签收",
            null,
            false
        );
        TransportHeader header = headerFactory.outgoing(
            "CIM.004.002",
            responseId,
            EXT_CHANNEL,
            "000000",
            appMsg.getSenderChannelCode(),
            EXT_CHANNEL,
            "U"
        );
        byte[] payload = headerCodec.assemble(header, body.getBytes(StandardCharsets.UTF_8));
        try (ScenarioExecutionContext.Scope ignored = ScenarioExecutionContext.enter(run.getId(), true, true)) {
            assertThat(inboundMessageService.handle(payload).getStatus()).isEqualTo("COMPLETED");
        }

        // 调用 proxyContinue 应自动识别外部已完成真实签收，直接标记 COMPLETED 并补推终态 CIM.025
        Map<String, Object> resumed = scenarioFactoryService.proxyContinue(run.getId());
        ScenarioFactoryRunRecord done = (ScenarioFactoryRunRecord) resumed.get("run");
        List<ScenarioFactoryStepRecord> doneSteps = (List<ScenarioFactoryStepRecord>) resumed.get("steps");
        assertThat(done.getRunStatus()).isEqualTo("COMPLETED");
        ScenarioFactoryStepRecord resolvedStep = doneSteps.stream()
            .filter(s -> waitingStep.getId().equals(s.getId()))
            .findFirst()
            .orElseThrow(AssertionError::new);
        assertThat(resolvedStep.getStepStatus()).isEqualTo("COMPLETED");
        assertThat(resolvedStep.getProxySigned()).isEqualTo(0);
    }

    @Test
    void scenarioFactoryRemainsDeterministicEvenWhenGlobalAutoRespondIsOff() {
        responsePolicyService.setAutoRespond(false);
        try {
            ScenarioFactoryRequest req = new ScenarioFactoryRequest();
            req.setPresetCode(ScenarioFactoryService.PRESET_SPLIT_MULTI_ENDORSE);
            req.setAmount(new BigDecimal("350000.00"));
            req.setExternalPolicy(ScenarioFactoryService.POLICY_INTERNAL_ONLY);
            Map<String, Object> res = scenarioFactoryService.createAndRun(req);
            assertThat(((ScenarioFactoryRunRecord) res.get("run")).getRunStatus()).isEqualTo("COMPLETED");
        } finally {
            responsePolicyService.setAutoRespond(true);
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void backEndorsementLoopPresetGeneratesAllFourRealBackEndorsementTypes() {
        String[] types = new String[] {
            ScenarioFactoryService.BACK_TYPE_DRAWER,
            ScenarioFactoryService.BACK_TYPE_PRIOR,
            ScenarioFactoryService.BACK_TYPE_ACCEPTOR,
            ScenarioFactoryService.BACK_TYPE_MULTI
        };
        for (String backType : types) {
            ScenarioFactoryRequest req = new ScenarioFactoryRequest();
            req.setPresetCode(ScenarioFactoryService.PRESET_BACK_ENDORSEMENT);
            req.setBackEndorseType(backType);
            req.setAmount(new BigDecimal("200000.00"));
            req.setEndorseHops(2);
            req.setExternalPolicy(ScenarioFactoryService.POLICY_INTERNAL_ONLY);

            Map<String, Object> res = scenarioFactoryService.createAndRun(req);
            ScenarioFactoryRunRecord run = (ScenarioFactoryRunRecord) res.get("run");
            assertThat(run.getRunStatus()).isEqualTo("COMPLETED");

            List<BillRecord> bills = scenarioFactoryMapper.findBillsByPackageNo(run.getPackageNo());
            assertThat(bills).isNotEmpty();
            backEndorsementDetectionService.enrichBills(bills);
            BillRecord target = bills.get(bills.size() - 1);
            assertThat(target.getBackEndorsed())
                .as("backEndorseType=" + backType + " should be detected as back-endorsed")
                .isTrue();
            assertThat(target.getCurrentlyBackEndorsed()).isTrue();
            assertThat(target.getBackEndorseType()).isEqualTo(backType);
            if (ScenarioFactoryService.BACK_TYPE_MULTI.equals(backType)) {
                assertThat(target.getBackEndorseCount()).isGreaterThanOrEqualTo(2);
            }
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void customMultiSplitPresetGeneratesTenMixedCascadePledgeAndDiscountSplits() {
        // 1. 混合轮转 10 次拆包（背书 / 质押 / 贴现交替）
        ScenarioFactoryRequest mixedReq = new ScenarioFactoryRequest();
        mixedReq.setPresetCode(ScenarioFactoryService.PRESET_CUSTOM_MULTI_SPLIT);
        mixedReq.setAmount(new BigDecimal("1000000.00"));
        mixedReq.setSplitCount(10);
        mixedReq.setSplitBusinessType(ScenarioFactoryService.SPLIT_BIZ_MIXED);
        mixedReq.setSplitMode(ScenarioFactoryService.SPLIT_MODE_REMAINDER);
        mixedReq.setExternalPolicy(ScenarioFactoryService.POLICY_INTERNAL_ONLY);

        Map<String, Object> mixedRes = scenarioFactoryService.createAndRun(mixedReq);
        ScenarioFactoryRunRecord mixedRun = (ScenarioFactoryRunRecord) mixedRes.get("run");
        assertThat(mixedRun.getRunStatus()).isEqualTo("COMPLETED");
        List<BillRecord> mixedBills = scenarioFactoryMapper.findBillsByPackageNo(mixedRun.getPackageNo());
        assertThat(mixedBills).hasSize(11);
        BigDecimal mixedSum = BigDecimal.ZERO;
        long pledgedCount = 0;
        for (BillRecord b : mixedBills) {
            mixedSum = mixedSum.add(b.getFaceAmount());
            if ("已质押".equals(b.getCirculationFlag())) {
                pledgedCount++;
            }
        }
        assertThat(mixedSum).isEqualByComparingTo(new BigDecimal("1000000.00"));
        assertThat(pledgedCount).isGreaterThanOrEqualTo(3);

        // 2. 背书级联深拆 10 层基因树
        ScenarioFactoryRequest cascadeReq = new ScenarioFactoryRequest();
        cascadeReq.setPresetCode(ScenarioFactoryService.PRESET_CUSTOM_MULTI_SPLIT);
        cascadeReq.setAmount(new BigDecimal("500000.00"));
        cascadeReq.setSplitCount(10);
        cascadeReq.setSplitBusinessType(ScenarioFactoryService.SPLIT_BIZ_ENDORSEMENT);
        cascadeReq.setSplitMode(ScenarioFactoryService.SPLIT_MODE_CASCADE);
        cascadeReq.setExternalPolicy(ScenarioFactoryService.POLICY_INTERNAL_ONLY);

        Map<String, Object> cascadeRes = scenarioFactoryService.createAndRun(cascadeReq);
        ScenarioFactoryRunRecord cascadeRun = (ScenarioFactoryRunRecord) cascadeRes.get("run");
        assertThat(cascadeRun.getRunStatus()).isEqualTo("COMPLETED");
        List<BillRecord> cascadeBills = scenarioFactoryMapper.findBillsByPackageNo(cascadeRun.getPackageNo());
        assertThat(cascadeBills).hasSize(11);
        Map<Long, BillRecord> byId = new java.util.HashMap<Long, BillRecord>();
        for (BillRecord b : cascadeBills) {
            byId.put(b.getId(), b);
        }
        int maxDepth = 0;
        for (BillRecord b : cascadeBills) {
            int depth = 0;
            BillRecord cur = b;
            while (cur != null && cur.getParentBillId() != null) {
                depth++;
                cur = byId.get(cur.getParentBillId());
            }
            if (depth > maxDepth) {
                maxDepth = depth;
            }
        }
        assertThat(maxDepth).isEqualTo(10);

        // 3. 质押拆包 10 次
        ScenarioFactoryRequest pledgeReq = new ScenarioFactoryRequest();
        pledgeReq.setPresetCode(ScenarioFactoryService.PRESET_CUSTOM_MULTI_SPLIT);
        pledgeReq.setAmount(new BigDecimal("300000.00"));
        pledgeReq.setSplitCount(10);
        pledgeReq.setSplitBusinessType(ScenarioFactoryService.SPLIT_BIZ_PLEDGE);
        pledgeReq.setExternalPolicy(ScenarioFactoryService.POLICY_INTERNAL_ONLY);

        Map<String, Object> pledgeRes = scenarioFactoryService.createAndRun(pledgeReq);
        ScenarioFactoryRunRecord pledgeRun = (ScenarioFactoryRunRecord) pledgeRes.get("run");
        assertThat(pledgeRun.getRunStatus()).isEqualTo("COMPLETED");
        List<BillRecord> pledgeBills = scenarioFactoryMapper.findBillsByPackageNo(pledgeRun.getPackageNo());
        assertThat(pledgeBills).hasSize(11);
        assertThat(pledgeBills.stream().filter(b -> "已质押".equals(b.getCirculationFlag())).count())
            .isEqualTo(10);

        // 4. 贴现拆包 10 次
        ScenarioFactoryRequest discReq = new ScenarioFactoryRequest();
        discReq.setPresetCode(ScenarioFactoryService.PRESET_CUSTOM_MULTI_SPLIT);
        discReq.setAmount(new BigDecimal("400000.00"));
        discReq.setSplitCount(10);
        discReq.setSplitBusinessType(ScenarioFactoryService.SPLIT_BIZ_DISCOUNT);
        discReq.setExternalPolicy(ScenarioFactoryService.POLICY_INTERNAL_ONLY);

        Map<String, Object> discRes = scenarioFactoryService.createAndRun(discReq);
        ScenarioFactoryRunRecord discRun = (ScenarioFactoryRunRecord) discRes.get("run");
        assertThat(discRun.getRunStatus()).isEqualTo("COMPLETED");
        List<BillRecord> discBills = scenarioFactoryMapper.findBillsByPackageNo(discRun.getPackageNo());
        assertThat(discBills).hasSize(11);
    }

    @Test
    @SuppressWarnings("unchecked")
    void composableRecipeWishParseBatchAndPartyConstraintsWorkEndToEnd() throws Exception {
        LocalDate originalDate = businessDateProvider.currentDate();

        // 1. 解析自然语言许愿造票 API
        mockMvc.perform(post("/api/test-tools/scenario-factory/parse-wish")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"wishText\":\"出2张50万银票，背书2手，出票人回头，拆包3笔，明日到期\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.request.presetCode").value("COMPOSABLE_RECIPE"))
            .andExpect(jsonPath("$.request.quantity").value(2))
            .andExpect(jsonPath("$.request.billType").value("AC01"))
            .andExpect(jsonPath("$.request.amount").value(500000.0))
            .andExpect(jsonPath("$.request.steps.length()").value(4))
            .andExpect(jsonPath("$.estimatedPackageCount").value(2))
            .andExpect(jsonPath("$.estimatedBillCount").value(8))
            .andExpect(jsonPath("$.humanSummary").isNotEmpty());

        // 2. 执行自由组合批量造票（出2张 + 背书2手 + 出票人回头 + 拆包3笔 + 明日到期）
        ScenarioFactoryRequest batchWishReq = new ScenarioFactoryRequest();
        batchWishReq.setWishText("出2张50万银票，背书2手，出票人回头，拆包3笔，明日到期");
        batchWishReq.setExternalPolicy(ScenarioFactoryService.POLICY_INTERNAL_ONLY);

        Map<String, Object> batchRes = scenarioFactoryService.createAndRun(batchWishReq);
        assertThat(batchRes.get("batchCount")).isEqualTo(2);
        List<String> packageNos = (List<String>) batchRes.get("packageNos");
        assertThat(packageNos).hasSize(2);
        assertThat(packageNos.get(0)).isNotEqualTo(packageNos.get(1));
        assertThat(businessDateProvider.currentDate()).isEqualTo(originalDate);

        for (String pkgNo : packageNos) {
            List<BillRecord> bills = scenarioFactoryMapper.findBillsByPackageNo(pkgNo);
            assertThat(bills).hasSize(4); // 3 次拆包产出 4 张子票/尾票
            assertThat(bills.get(0).getDueDate()).isEqualTo(originalDate.plusDays(1));
            backEndorsementDetectionService.enrichBills(bills);
            assertThat(bills.stream().anyMatch(b -> Boolean.TRUE.equals(b.getBackEndorsed()))).isTrue();
        }

        // 3. 承兑人回头许愿自动联动为商票 AC02 + dryRun 预演不落库
        ScenarioFactoryRequest dryReq = new ScenarioFactoryRequest();
        dryReq.setWishText("出1张20万银票，承兑人回头");
        dryReq.setDryRun(Boolean.TRUE);
        Map<String, Object> dryRes = scenarioFactoryService.createAndRun(dryReq);
        assertThat(dryRes.get("dryRun")).isEqualTo(Boolean.TRUE);
        ScenarioFactoryRequest parsedReq = (ScenarioFactoryRequest) dryRes.get("request");
        assertThat(parsedReq.getBillType()).isEqualTo("AC02");
        assertThat((List<String>) dryRes.get("complianceAdjustments")).isNotEmpty();

        // 4. 结构化 steps 自由组合：背书 + 质押 + 时空机
        ScenarioFactoryRequest structuredReq = new ScenarioFactoryRequest();
        structuredReq.setPresetCode(ScenarioFactoryService.PRESET_COMPOSABLE_RECIPE);
        structuredReq.setAmount(new BigDecimal("200000.00"));
        ScenarioRecipeStep s1 = new ScenarioRecipeStep();
        s1.setStepType("ENDORSE");
        s1.setHops(1);
        ScenarioRecipeStep s2 = new ScenarioRecipeStep();
        s2.setStepType("PLEDGE");
        ScenarioRecipeStep s3 = new ScenarioRecipeStep();
        s3.setStepType("TIME_WARP");
        s3.setDueOffsetDays(1);
        structuredReq.setSteps(Arrays.asList(s1, s2, s3));
        Map<String, Object> pledgedRes = scenarioFactoryService.createAndRun(structuredReq);
        ScenarioFactoryRunRecord pledgedRun = (ScenarioFactoryRunRecord) pledgedRes.get("run");
        assertThat(pledgedRun.getRunStatus()).isEqualTo("COMPLETED");
        List<BillRecord> pledgedBills = scenarioFactoryMapper.findBillsByPackageNo(pledgedRun.getPackageNo());
        assertThat(pledgedBills.get(0).getCirculationFlag()).isEqualTo("已质押");
        assertThat(pledgedBills.get(0).getDueDate()).isEqualTo(originalDate.plusDays(1));
    }

    @Test
    @SuppressWarnings("unchecked")
    void trickyWishParsingAndSplitBackEndorseOrdersAreAccurate() throws Exception {
        // 1. 复杂口语许愿解析精度回归
        mockMvc.perform(post("/api/test-tools/scenario-factory/parse-wish")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"wishText\":\"出2张20w商票，承兑人回头，拆3手，明天到期\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.request.quantity").value(2))
            .andExpect(jsonPath("$.request.billType").value("AC02"))
            .andExpect(jsonPath("$.request.amount").value(200000.0))
            .andExpect(jsonPath("$.request.acceptorKeyword").doesNotExist())
            .andExpect(jsonPath("$.request.steps.length()").value(3))
            .andExpect(jsonPath("$.request.steps[0].stepType").value("BACK_ENDORSE"))
            .andExpect(jsonPath("$.request.steps[0].backEndorseType").value("ACCEPTOR_RETURN"))
            .andExpect(jsonPath("$.request.steps[1].stepType").value("SPLIT"))
            .andExpect(jsonPath("$.request.steps[1].splitCount").value(3))
            .andExpect(jsonPath("$.request.steps[2].stepType").value("TIME_WARP"))
            .andExpect(jsonPath("$.request.steps[2].dueOffsetDays").value(1));

        mockMvc.perform(post("/api/test-tools/scenario-factory/parse-wish")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"wishText\":\"来一张一百万银票，质押，今天到期\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.request.quantity").value(1))
            .andExpect(jsonPath("$.request.amount").value(1000000.0))
            .andExpect(jsonPath("$.request.steps.length()").value(2))
            .andExpect(jsonPath("$.request.steps[0].stepType").value("PLEDGE"))
            .andExpect(jsonPath("$.request.steps[1].stepType").value("TIME_WARP"))
            .andExpect(jsonPath("$.request.steps[1].dueOffsetDays").value(0));

        mockMvc.perform(post("/api/test-tools/scenario-factory/parse-wish")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"wishText\":\"出五张500,000元银票，不要拆，回头背书2手\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.request.quantity").value(5))
            .andExpect(jsonPath("$.request.amount").value(500000.0))
            .andExpect(jsonPath("$.request.splitFlag").value("0"))
            .andExpect(jsonPath("$.request.steps.length()").value(1))
            .andExpect(jsonPath("$.request.steps[0].stepType").value("BACK_ENDORSE"))
            .andExpect(jsonPath("$.request.steps[0].hops").value(2));

        mockMvc.perform(post("/api/test-tools/scenario-factory/parse-wish")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"wishText\":\"出银票，拆包3笔，出票人回头\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.request.quantity").value(1))
            .andExpect(jsonPath("$.request.drawerKeyword").doesNotExist())
            .andExpect(jsonPath("$.request.steps[0].stepType").value("SPLIT"))
            .andExpect(jsonPath("$.request.steps[0].splitCount").value(3))
            .andExpect(jsonPath("$.request.steps[1].stepType").value("BACK_ENDORSE"));

        // 2. 先拆包再回头：母票主尾票必须精准完成回头闭环，且 getRunDetail 直接返回 backEndorsed=true
        ScenarioFactoryRequest splitThenBack = new ScenarioFactoryRequest();
        splitThenBack.setPresetCode(ScenarioFactoryService.PRESET_COMPOSABLE_RECIPE);
        splitThenBack.setAmount(new BigDecimal("100000.00"));
        ScenarioRecipeStep splitStep = new ScenarioRecipeStep();
        splitStep.setStepType("SPLIT");
        splitStep.setSplitCount(3);
        splitStep.setSplitBusinessType(ScenarioFactoryService.SPLIT_BIZ_ENDORSEMENT);
        ScenarioRecipeStep backStep = new ScenarioRecipeStep();
        backStep.setStepType("BACK_ENDORSE");
        backStep.setBackEndorseType(ScenarioFactoryService.BACK_TYPE_DRAWER);
        backStep.setHops(2);
        splitThenBack.setSteps(Arrays.asList(splitStep, backStep));

        Map<String, Object> splitThenBackRes = scenarioFactoryService.createAndRun(splitThenBack);
        ScenarioFactoryRunRecord stbRun = (ScenarioFactoryRunRecord) splitThenBackRes.get("run");
        List<BillRecord> stbBills = (List<BillRecord>) splitThenBackRes.get("bills");
        assertThat(stbBills).hasSize(4);
        BillRecord rootBill = stbBills.stream()
            .filter(b -> b.getId().equals(stbRun.getRootBillId()))
            .findFirst()
            .orElseThrow(AssertionError::new);
        assertThat(rootBill.getBackEndorsed()).isTrue();
        assertThat(rootBill.getBackEndorseType()).isEqualTo(ScenarioFactoryService.BACK_TYPE_DRAWER);

        // 3. 先回头再拆包：全部 4 张子票（母票 + 3 张子票）均继承回头票血缘
        ScenarioFactoryRequest backThenSplit = new ScenarioFactoryRequest();
        backThenSplit.setPresetCode(ScenarioFactoryService.PRESET_COMPOSABLE_RECIPE);
        backThenSplit.setAmount(new BigDecimal("100000.00"));
        backThenSplit.setSteps(Arrays.asList(backStep, splitStep));

        Map<String, Object> backThenSplitRes = scenarioFactoryService.createAndRun(backThenSplit);
        List<BillRecord> btsBills = (List<BillRecord>) backThenSplitRes.get("bills");
        assertThat(btsBills).hasSize(4);
        assertThat(btsBills).allMatch(b -> Boolean.TRUE.equals(b.getBackEndorsed()));
    }
}
