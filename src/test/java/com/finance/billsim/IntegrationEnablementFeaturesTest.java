package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.DevWorkstationRecord;
import com.finance.billsim.domain.DownlinkRouteRuleRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.OutboxRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.OutboxMapper;
import com.finance.billsim.service.BusinessDateProvider;
import com.finance.billsim.service.BusinessInitiationAccount;
import com.finance.billsim.service.BusinessInitiationDefinition;
import com.finance.billsim.service.BusinessInitiationService;
import com.finance.billsim.service.DownlinkEndpointPolicy;
import com.finance.billsim.service.DownlinkManagementService;
import com.finance.billsim.service.DownlinkSmartRoutingService;
import com.finance.billsim.service.DvpClearingPolicy;
import com.finance.billsim.service.InboundResult;
import com.finance.billsim.service.OutboxService;
import com.finance.billsim.service.PaymentClearingService;
import com.finance.billsim.web.BusinessInitiationRequest;
import com.finance.billsim.web.DownlinkAdminController;
import com.finance.billsim.web.OnboardingController;
import com.finance.billsim.web.PaymentAdminController;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpServletRequest;

/**
 * 联调增强特性集成测试：覆盖下行回调热配置与批量清理、DVP 清算失败/排队策略、
 * 扩展反向业务发起（NES.011/012/013/016、CIM.002/023）以及接入速查卡接口。
 */
@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "simulator.downlink-endpoint-url=http://127.0.0.1:9/ticket-system/downlink",
    "spring.datasource.url=jdbc:h2:mem:billsim-enablement;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
class IntegrationEnablementFeaturesTest {
    @Autowired
    private DownlinkEndpointPolicy endpointPolicy;

    @Autowired
    private DownlinkManagementService downlinkManagementService;

    @Autowired
    private DownlinkAdminController downlinkAdminController;

    @Autowired
    private OutboxService outboxService;

    @Autowired
    private OutboxMapper outboxMapper;

    @Autowired
    private DvpClearingPolicy dvpClearingPolicy;

    @Autowired
    private PaymentAdminController paymentAdminController;

    @Autowired
    private BusinessInitiationService initiationService;

    @Autowired
    private BusinessDateProvider businessDateProvider;

    @Autowired
    private BusinessMapper businessMapper;

    @Autowired
    private OnboardingController onboardingController;

    @Autowired
    private DownlinkSmartRoutingService smartRoutingService;

    @AfterEach
    void restorePolicies() {
        endpointPolicy.updateDefaultEndpoint("");
        endpointPolicy.removeChannelEndpoint("100000");
        endpointPolicy.removeChannelEndpoint("200001");
        dvpClearingPolicy.update(PaymentClearingService.SUCCEEDED, false);
    }

    @Test
    void downlinkEndpointPolicyRoutesByChannelAndCancelsFailedTasks() {
        endpointPolicy.updateDefaultEndpoint("http://127.0.0.1:19001/default");
        endpointPolicy.putChannelEndpoint("100000", "http://127.0.0.1:19002/dev-a");
        endpointPolicy.putChannelEndpoint("200001", "http://127.0.0.1:19003/dev-b");

        assertThat(endpointPolicy.resolveEndpoint("100000"))
            .isEqualTo("http://127.0.0.1:19002/dev-a");
        assertThat(endpointPolicy.resolveEndpoint("200001"))
            .isEqualTo("http://127.0.0.1:19003/dev-b");
        assertThat(endpointPolicy.resolveEndpoint("999001"))
            .isEqualTo("http://127.0.0.1:19001/default");

        Map<String, Object> endpointsView = downlinkAdminController.endpoints();
        assertThat(endpointsView.get("effectiveDefaultUrl"))
            .isEqualTo("http://127.0.0.1:19001/default");
        assertThat(endpointsView.get("channelOverrideCount")).isEqualTo(2);

        InboundResult issued = issueSampleBill("150.00");
        assertThat(issued.getStatus()).isEqualTo("COMPLETED");
        MessageRecord msg = new MessageRecord();
        msg.setId(issued.getMessageInstanceId());
        msg.setMessageCode("CIM.001.002");
        msg.setReceiverChannelCode("100000");
        msg.setReceiverParticipantCode("100000001");
        OutboxRecord outbox = outboxService.enqueueToA(msg, 1);
        assertThat(outbox.getEndpointUrl()).isEqualTo("http://127.0.0.1:19002/dev-a");

        outboxMapper.markFailed(
            outbox.getId(),
            "HTTP_503",
            "simulated failure",
            LocalDateTime.now()
        );
        Map<String, Object> cleanup = downlinkManagementService.cancelAllFailed(
            "集成测试批量清理失败任务",
            100,
            "",
            "",
            "100000",
            null,
            "",
            null,
            null,
            ""
        );
        assertThat(((Number) cleanup.get("canceled")).intValue()).isGreaterThanOrEqualTo(1);
    }

    @Test
    void dvpClearingPolicySupportsQueueFailAndAutoReset() {
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("outcome", PaymentClearingService.QUEUED);
        body.put("autoResetAfterOne", true);
        Map<String, Object> updated = paymentAdminController.updateDvpPolicy(body);
        assertThat(updated.get("outcome")).isEqualTo("QUEUED");
        assertThat(updated.get("autoResetAfterOne")).isEqualTo(true);

        assertThat(dvpClearingPolicy.consumeOutcomeForPayment()).isEqualTo("QUEUED");
        assertThat(dvpClearingPolicy.currentOutcome()).isEqualTo("SUCCEEDED");

        dvpClearingPolicy.update(PaymentClearingService.FAILED, true);
        assertThat(dvpClearingPolicy.consumeOutcomeForRecourse()).isEqualTo("FAILED");
        assertThat(dvpClearingPolicy.currentOutcome()).isEqualTo("SUCCEEDED");
    }

    @Test
    void businessInitiationCatalogIncludesExtendedTypesAndFreezeWorks() {
        List<String> codes = initiationService.catalog().stream()
            .map(BusinessInitiationDefinition::getCode)
            .collect(Collectors.toList());
        assertThat(codes).contains(
            "PROMPT_PAYMENT",
            "ACTIVE_PAYMENT",
            "RECOURSE_NOTICE",
            "RECOURSE_SETTLEMENT",
            "GENERAL_CANCEL",
            "BILL_FREEZE"
        );

        InboundResult issued = issueSampleBill("180.00");
        assertThat(issued.getStatus()).isEqualTo("COMPLETED");
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("\\d{30}")
            .matcher(String.valueOf(issued.getResultMessage()));
        assertThat(matcher.find()).isTrue();
        String packageNo = matcher.group();
        BillRecord bill = businessMapper.findBillByPackageNo(packageNo);
        assertThat(bill).isNotNull();

        BusinessInitiationRequest freezeReq = new BusinessInitiationRequest();
        freezeReq.setBusinessCode("BILL_FREEZE");
        freezeReq.setInitiatorChannelCode(bill.getAcceptorChannelCode());
        freezeReq.setInitiatorParticipantCode(bill.getAcceptorParticipantIdentifier());
        freezeReq.setBillId(bill.getId());
        freezeReq.setFreezeAction("ST01");
        InboundResult freezeResult = initiationService.initiate(freezeReq);
        assertThat(freezeResult.getStatus()).isEqualTo("COMPLETED");

        BillRecord frozenBill = businessMapper.findBillById(bill.getId());
        assertThat(frozenBill.getFrozenFlag()).isEqualTo(1);
        assertThat(frozenBill.getRiskStatus()).isEqualTo("RS03");

        freezeReq.setFreezeAction("ST02");
        InboundResult unfreezeResult = initiationService.initiate(freezeReq);
        assertThat(unfreezeResult.getStatus()).isEqualTo("COMPLETED");
        BillRecord unfrozenBill = businessMapper.findBillById(bill.getId());
        assertThat(unfrozenBill.getFrozenFlag()).isEqualTo(0);
    }

    @Test
    @SuppressWarnings("unchecked")
    void onboardingEndpointReturnsCompleteQuickstartSnapshot() {
        DevWorkstationRecord ws = smartRoutingService.saveWorkstation(
            null,
            "速查测试工作站",
            "10.88.1.9",
            "*",
            "http://10.88.1.9:8088/cpes/downlink",
            true,
            true,
            "onboarding test"
        );
        DownlinkRouteRuleRecord rule = smartRoutingService.savePatternRule(
            null,
            "速查测试规则",
            "*",
            "NES.007*",
            "DISCOUNT",
            ws.getId(),
            null,
            100,
            true,
            null
        );
        try {
            MockHttpServletRequest request = new MockHttpServletRequest();
            request.setRemoteAddr("10.88.1.9");
            request.addHeader("X-Dev-Ip", "10.99.9.9");

            Map<String, Object> onboarding = onboardingController.onboarding(request);
            assertThat(onboarding.get("inboundPath")).isEqualTo("/exchange/inbound");
            assertThat(onboarding.get("headerLengthBytes")).isEqualTo(191);
            assertThat(onboarding.get("sampleCcm005Xml")).asString().contains("<TpMk>TM00</TpMk>");
            assertThat(onboarding.get("gates")).isInstanceOf(Map.class);
            assertThat(onboarding.get("headerSegments")).isInstanceOf(List.class);

            Map<String, Object> smartRouting = (Map<String, Object>) onboarding.get("smartRouting");
            assertThat(smartRouting).isNotNull();
            assertThat(smartRouting.get("enabled")).isEqualTo(true);
            assertThat(smartRouting.get("currentClientIp")).isEqualTo("10.88.1.9");
            assertThat((Integer) smartRouting.get("lineageWorkstationCount")).isGreaterThanOrEqualTo(1);
            assertThat((Integer) smartRouting.get("activePatternRuleCount")).isGreaterThanOrEqualTo(1);
            assertThat(smartRouting).doesNotContainKey("dyeHeaders");

            Map<String, Object> myWs = (Map<String, Object>) smartRouting.get("myWorkstation");
            assertThat(myWs).isNotNull();
            assertThat(myWs.get("devName")).isEqualTo("速查测试工作站");
            assertThat(myWs.get("callbackUrl")).isEqualTo("http://10.88.1.9:8088/cpes/downlink");
            assertThat(myWs.get("lineageEnabled")).isEqualTo(true);

            List<Map<String, Object>> channels = (List<Map<String, Object>>) onboarding.get("externalChannels");
            assertThat(channels).isNotEmpty();
            Map<String, Object> firstChannel = channels.get(0);
            assertThat(firstChannel.get("downlinkFallbackSource")).isIn("CHANNEL_DEFAULT", "GLOBAL_DEFAULT", "NONE");
            Map<String, Object> chSummary = (Map<String, Object>) firstChannel.get("activeRoutingSummary");
            assertThat(chSummary.get("hasSmartOverride")).isEqualTo(true);
            assertThat((Integer) chSummary.get("lineageWorkstationCount")).isGreaterThanOrEqualTo(1);
            assertThat((Integer) chSummary.get("patternRuleCount")).isGreaterThanOrEqualTo(1);

            Map<String, Object> chGates = (Map<String, Object>) firstChannel.get("gateStatus");
            assertThat(chGates).isNotNull();
            assertThat(chGates.get("operatingStatus")).isIn("FA00", "FA01");
            assertThat(chGates.get("certificateStatus"))
                .isIn("ACTIVE", "NOT_BOUND", "NOT_YET_VALID", "EXPIRED");
            assertThat(chGates.get("sessionStatus"))
                .isIn("LOGGED_IN", "LOGGED_OUT", "FORCED_OUT");
            assertThat(chGates.get("pkmRegistered")).isInstanceOf(Boolean.class);
            assertThat(chGates.get("businessReady")).isInstanceOf(Boolean.class);
        } finally {
            smartRoutingService.deleteRule(rule.getId());
            smartRoutingService.deleteWorkstation(ws.getId());
        }
    }

    private InboundResult issueSampleBill(String amount) {
        BusinessInitiationAccount drawer = findAccount("100596", true);
        BusinessInitiationAccount acceptor = findAccount("100598", false);
        BusinessInitiationAccount payee = findAccount("100597", true);
        BusinessInitiationRequest req = new BusinessInitiationRequest();
        req.setBusinessCode("ISSUE");
        req.setInitiatorChannelCode(drawer.getChannelCode());
        req.setInitiatorParticipantCode(drawer.getParticipantCode());
        req.setReceiverChannelCode(acceptor.getChannelCode());
        req.setReceiverParticipantCode(acceptor.getParticipantCode());
        req.setPayeeChannelCode(payee.getChannelCode());
        req.setPayeeParticipantCode(payee.getParticipantCode());
        req.setAmount(new BigDecimal(amount));
        req.setDueDate(businessDateProvider.currentDate().plusDays(30).toString());
        req.setSplitFlag("1");
        req.setTransferabilityMark("EM00");
        return initiationService.initiate(req);
    }

    private BusinessInitiationAccount findAccount(String channelCode, boolean enterprise) {
        return initiationService.accounts().stream()
            .filter(a -> channelCode.equals(a.getChannelCode()) && a.isEnterprise() == enterprise)
            .findFirst()
            .orElseThrow(AssertionError::new);
    }
}
