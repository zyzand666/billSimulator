package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * AI / MCP 智能防呆与自愈引导（单步业务发起 + 转贴现/回购/再贴现）端到端集成测试。
 */
@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "simulator.default-response-auto-accept=true",
    "simulator.inbound-validation.require-certificate-binding=false",
    "simulator.inbound-validation.require-login=false",
    "simulator.inbound-validation.require-pkm-registration=false",
    "spring.datasource.url=jdbc:h2:mem:billsim-ai-ergo;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
@AutoConfigureMockMvc
class AiToolErgonomicsIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void mcpInitializeInstructionsAndOneStepDiscountPrepToExecuteSucceeds() throws Exception {
        // 1. MCP initialize 握手应携带账号口径铁律与自愈说明
        MvcResult initRes = mockMvc.perform(post("/mcp")
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonRpc(1, "initialize", Collections.<String, Object>singletonMap("protocolVersion", "2025-03-26"))))
            .andExpect(status().isOk())
            .andReturn();
        JsonNode initRoot = objectMapper.readTree(initRes.getResponse().getContentAsString(StandardCharsets.UTF_8));
        String instructions = initRoot.path("result").path("instructions").asText();
        assertThat(instructions)
            .contains("currentHolderParticipantIdentifier")
            .contains("autoSelectReceiver")
            .contains("recoveryHint");
        String sessionId = initRes.getResponse().getHeader("Mcp-Session-Id");

        // 2. 造一张已收票可流通电票
        JsonNode created = createInternalReadyBill(sessionId, 2, 100000);
        long billId = created.path("data").path("run").path("rootBillId").asLong();
        assertThat(billId).isPositive();

        // 3. 一步查询 DISCOUNT 候选：返回 roleGuide、可办票据（自带企业发起账号）、金融机构贴入人与 readyToCallArguments
        Map<String, Object> prepArgs = new LinkedHashMap<String, Object>();
        prepArgs.put("businessCode", "DISCOUNT");
        prepArgs.put("billId", billId);
        JsonNode prepRes = callMcpTool(sessionId, 3, "cpes_query_business_initiation_candidates", prepArgs);
        assertThat(prepRes.path("ok").asBoolean()).isTrue();
        JsonNode prepData = prepRes.path("data");
        assertThat(prepData.has("catalog")).isFalse();
        assertThat(prepData.path("roleGuide").path("messageCode").asText()).isEqualTo("NES.007.001");
        assertThat(prepData.path("billCount").asInt()).isGreaterThanOrEqualTo(1);
        assertThat(prepData.path("bills").get(0).path("initiatorAccountType").asText())
            .isEqualTo("ENTERPRISE_TICKET_ACCOUNT");
        assertThat(prepData.path("receivers").path("mode").asText()).isEqualTo("SELECT");
        assertThat(prepData.path("receivers").path("options").size()).isGreaterThanOrEqualTo(1);
        assertThat(prepData.path("receivers").path("options").get(0).path("discountInvestor").asBoolean()).isTrue();
        assertThat(prepData.path("receivers").path("options").get(0).path("accountType").asText())
            .isEqualTo("FINANCIAL_INSTITUTION_BRANCH");

        JsonNode readyArgsNode = prepData.path("readyToCallArguments");
        assertThat(readyArgsNode.isObject()).isTrue();
        assertThat(readyArgsNode.path("businessCode").asText()).isEqualTo("DISCOUNT");
        assertThat(readyArgsNode.path("billId").asLong()).isEqualTo(billId);

        // 4. 直接照抄 readyToCallArguments 发起贴现，一次成功
        Map<String, Object> readyMap = objectMapper.convertValue(
            readyArgsNode,
            new TypeReference<Map<String, Object>>() { }
        );
        JsonNode discountRes = callMcpTool(sessionId, 4, "cpes_initiate_business", readyMap);
        assertThat(discountRes.path("ok").asBoolean()).isTrue();
        assertThat(discountRes.path("data").path("messageCode").asText()).isEqualTo("NES.007.001");
        assertThat(discountRes.path("data").path("status").asText()).isIn("COMPLETED", "APPLICATION_ACCEPTED");
    }

    @Test
    void confusedAiRecoveryHintAutoBranchCorrectionAndZeroParamDerivationFlow() throws Exception {
        String sessionId = openMcpSession();
        JsonNode created = createInternalReadyBill(sessionId, 10, 80000);
        long billId = created.path("data").path("run").path("rootBillId").asLong();
        String packageNo = created.path("data").path("run").path("packageNo").asText();

        // 1. cpes_inspect_bill 应附带结构化 actionHints（含准确发起账号与 readyToCallArguments）
        JsonNode inspectRes = callMcpTool(
            sessionId, 11, "cpes_inspect_bill", Collections.<String, Object>singletonMap("billId", billId)
        );
        assertThat(inspectRes.path("ok").asBoolean()).isTrue();
        JsonNode billNode = inspectRes.path("data").path("bill");
        String holderChannel = billNode.path("currentHolderChannelCode").asText();
        String holderBranchCode = billNode.path("currentHolderParticipantCode").asText();
        String holderTicketAccount = billNode.path("currentHolderParticipantIdentifier").asText();
        assertThat(holderBranchCode).isNotEqualTo(holderTicketAccount);

        JsonNode actionHints = inspectRes.path("data").path("actionHints");
        assertThat(actionHints.isArray()).isTrue();
        boolean hasDiscountHint = false;
        for (JsonNode item : actionHints) {
            if ("DISCOUNT".equals(item.path("businessCode").asText())) {
                hasDiscountHint = true;
                assertThat(item.path("initiatorParticipantCode").asText()).isEqualTo(holderTicketAccount);
                assertThat(item.path("readyToCallArguments").path("businessCode").asText()).isEqualTo("DISCOUNT");
            }
        }
        assertThat(hasDiscountHint).isTrue();

        // 2. 模拟内网 AI 踩坑：贴现接收方误传企业票据账号 -> 报错并附带结构化 recoveryHint
        Map<String, Object> wrongDiscount = new LinkedHashMap<String, Object>();
        wrongDiscount.put("businessCode", "DISCOUNT");
        wrongDiscount.put("billId", billId);
        wrongDiscount.put("initiatorChannelCode", holderChannel);
        wrongDiscount.put("initiatorParticipantCode", holderTicketAccount);
        wrongDiscount.put("receiverChannelCode", billNode.path("drawerChannelCode").asText());
        wrongDiscount.put("receiverParticipantCode", billNode.path("drawerParticipantIdentifier").asText());
        JsonNode errRes = callMcpTool(sessionId, 12, "cpes_initiate_business", wrongDiscount);
        assertThat(errRes.path("ok").asBoolean()).isFalse();
        JsonNode hint = errRes.path("recoveryHint");
        assertThat(hint.isObject()).isTrue();
        assertThat(hint.path("correctInitiator").path("initiatorParticipantCode").asText())
            .isEqualTo(holderTicketAccount);
        assertThat(hint.path("validReceivers").isArray()).isTrue();
        assertThat(hint.path("validReceivers").size()).isGreaterThanOrEqualTo(1);
        assertThat(hint.path("validReceivers").get(0).path("discountInvestor").asBoolean()).isTrue();
        assertThat(hint.path("readyToCallExample").path("businessCode").asText()).isEqualTo("DISCOUNT");

        // 3. 模拟内网 AI 只传 packageNo + autoSelectReceiver=true 做背书（零账号手填），一次成功
        Map<String, Object> zeroParamEndorse = new LinkedHashMap<String, Object>();
        zeroParamEndorse.put("businessCode", "ENDORSEMENT");
        zeroParamEndorse.put("packageNo", packageNo);
        zeroParamEndorse.put("autoSelectReceiver", true);
        JsonNode endorseRes = callMcpTool(sessionId, 13, "cpes_initiate_business", zeroParamEndorse);
        assertThat(endorseRes.path("ok").asBoolean()).isTrue();
        assertThat(endorseRes.path("data").path("messageCode").asText()).isEqualTo("NES.006.001");
        assertThat(endorseRes.path("data").path("status").asText()).isIn("COMPLETED", "APPLICATION_ACCEPTED");
        assertThat(endorseRes.path("data").path("autoResolvedNotes").size()).isGreaterThanOrEqualTo(2);

        // 4. 模拟质押 -> 解质押（解质押只需传 billId，自动反推原质权人）
        Map<String, Object> pledgeArgs = new LinkedHashMap<String, Object>();
        pledgeArgs.put("businessCode", "PLEDGE");
        pledgeArgs.put("billId", billId);
        pledgeArgs.put("autoSelectReceiver", true);
        JsonNode pledgeRes = callMcpTool(sessionId, 14, "cpes_initiate_business", pledgeArgs);
        assertThat(pledgeRes.path("ok").asBoolean()).isTrue();
        assertThat(pledgeRes.path("data").path("status").asText()).isIn("COMPLETED", "APPLICATION_ACCEPTED");

        Map<String, Object> releaseArgs = new LinkedHashMap<String, Object>();
        releaseArgs.put("businessCode", "PLEDGE_RELEASE");
        releaseArgs.put("billId", billId);
        JsonNode releaseRes = callMcpTool(sessionId, 15, "cpes_initiate_business", releaseArgs);
        assertThat(releaseRes.path("ok").asBoolean()).isTrue();
        assertThat(releaseRes.path("data").path("messageCode").asText()).isEqualTo("NES.010.001");
        assertThat(releaseRes.path("data").path("status").asText()).isIn("COMPLETED", "APPLICATION_ACCEPTED");

        // 5. 模拟内网 AI 发起贴现时把 9 位直连行号误填到 initiatorParticipantCode + autoSelectReceiver=true -> 自动纠偏并成功
        JsonNode afterReleaseInspect = callMcpTool(
            sessionId, 16, "cpes_inspect_bill", Collections.<String, Object>singletonMap("billId", billId)
        );
        JsonNode latestBill = afterReleaseInspect.path("data").path("bill");
        Map<String, Object> mistakenBranchDiscount = new LinkedHashMap<String, Object>();
        mistakenBranchDiscount.put("businessCode", "DISCOUNT");
        mistakenBranchDiscount.put("billId", billId);
        mistakenBranchDiscount.put("initiatorChannelCode", latestBill.path("currentHolderChannelCode").asText());
        mistakenBranchDiscount.put("initiatorParticipantCode", latestBill.path("currentHolderParticipantCode").asText());
        mistakenBranchDiscount.put("autoSelectReceiver", true);
        JsonNode fixedDiscountRes = callMcpTool(sessionId, 17, "cpes_initiate_business", mistakenBranchDiscount);
        assertThat(fixedDiscountRes.path("ok").asBoolean()).isTrue();
        assertThat(fixedDiscountRes.path("data").path("messageCode").asText()).isEqualTo("NES.007.001");
        assertThat(fixedDiscountRes.path("data").path("status").asText()).isIn("COMPLETED", "APPLICATION_ACCEPTED");
        assertThat(fixedDiscountRes.path("data").path("autoResolvedNotes").toString()).contains("自动修正为票据账号");
    }

    @Test
    void tradeAndRediscountGuidanceAutoFillTargetIdExtractionAndRecoveryHintFlow() throws Exception {
        String sessionId = openMcpSession();

        // 1. 造票并贴现到金融机构名下，使其成为可进行转贴现/再贴现的标的票据
        JsonNode created = createInternalReadyBill(sessionId, 20, 120000);
        long billId = created.path("data").path("run").path("rootBillId").asLong();
        Map<String, Object> discountArgs = new LinkedHashMap<String, Object>();
        discountArgs.put("businessCode", "DISCOUNT");
        discountArgs.put("billId", billId);
        discountArgs.put("autoSelectReceiver", true);
        JsonNode discounted = callMcpTool(sessionId, 21, "cpes_initiate_business", discountArgs);
        assertThat(discounted.path("ok").asBoolean()).isTrue();

        // 2. 查询转贴现对话报价模板（cpes_query_trade_eligible_bills + action=DIALOGUE_INITIATE）
        Map<String, Object> tradePrepArgs = new LinkedHashMap<String, Object>();
        tradePrepArgs.put("action", "DIALOGUE_INITIATE");
        tradePrepArgs.put("billId", billId);
        JsonNode tradePrep = callMcpTool(sessionId, 22, "cpes_query_trade_eligible_bills", tradePrepArgs);
        assertThat(tradePrep.path("ok").asBoolean()).isTrue();
        assertThat(tradePrep.path("data").path("activeParticipants").size()).isGreaterThanOrEqualTo(1);
        JsonNode actionGuide = tradePrep.path("data").path("actionGuide");
        assertThat(actionGuide.path("payloadFields").has("counterpartyBranch")).isTrue();
        assertThat(actionGuide.path("readyToCallArguments").path("action").asText()).isEqualTo("DIALOGUE_INITIATE");
        assertThat(actionGuide.path("readyToCallArguments").path("payload").path("billId").asLong()).isEqualTo(billId);

        // 3. 发起对话报价（故意省略 counterpartyBranch，并设 autoRespond=false 进入待人工应答）
        Map<String, Object> initPayload = new LinkedHashMap<String, Object>();
        initPayload.put("billId", billId);
        initPayload.put("autoRespond", false);
        Map<String, Object> initTradeArgs = new LinkedHashMap<String, Object>();
        initTradeArgs.put("action", "DIALOGUE_INITIATE");
        initTradeArgs.put("payload", initPayload);
        JsonNode quoteRes = callMcpTool(sessionId, 23, "cpes_trade_and_rediscount_action", initTradeArgs);
        assertThat(quoteRes.path("ok").asBoolean()).isTrue();
        assertThat(quoteRes.path("data").path("autoResolvedNotes").toString()).contains("counterpartyBranch");

        // 4. 模拟 AI 调用 DIALOGUE_RESPOND 时漏传 targetId -> 返回 recoveryHint.actionGuide.openTargets
        Map<String, Object> missingTarget = new LinkedHashMap<String, Object>();
        missingTarget.put("action", "DIALOGUE_RESPOND");
        missingTarget.put("payload", Collections.<String, Object>singletonMap("accepted", true));
        JsonNode missingErr = callMcpTool(sessionId, 24, "cpes_trade_and_rediscount_action", missingTarget);
        assertThat(missingErr.path("ok").asBoolean()).isFalse();
        JsonNode openTargets = missingErr.path("recoveryHint").path("actionGuide").path("openTargets");
        assertThat(openTargets.isArray()).isTrue();
        assertThat(openTargets.size()).isGreaterThanOrEqualTo(1);
        String quoteId = openTargets.get(0).path("quoteId").asText();
        assertThat(quoteId).isNotBlank();

        // 5. 模拟 AI 把 quoteId 写进了 payload 而不是顶层 targetId -> 自动提取并成交
        Map<String, Object> nestedTargetPayload = new LinkedHashMap<String, Object>();
        nestedTargetPayload.put("quoteId", quoteId);
        nestedTargetPayload.put("accepted", true);
        Map<String, Object> respondArgs = new LinkedHashMap<String, Object>();
        respondArgs.put("action", "DIALOGUE_RESPOND");
        respondArgs.put("payload", nestedTargetPayload);
        JsonNode respondRes = callMcpTool(sessionId, 25, "cpes_trade_and_rediscount_action", respondArgs);
        assertThat(respondRes.path("ok").asBoolean()).isTrue();
        assertThat(respondRes.path("data").path("resolvedTargetId").asText()).isEqualTo(quoteId);

        // 6. 验证再贴现 REDISCOUNT_APPLY 模板查询 + dryRun 预演
        Map<String, Object> rediscountPrepArgs = new LinkedHashMap<String, Object>();
        rediscountPrepArgs.put("action", "REDISCOUNT_APPLY");
        rediscountPrepArgs.put("businessType", "RBT02");
        JsonNode rediscountPrep = callMcpTool(sessionId, 26, "cpes_query_trade_eligible_bills", rediscountPrepArgs);
        assertThat(rediscountPrep.path("ok").asBoolean()).isTrue();
        assertThat(rediscountPrep.path("data").path("actionGuide").path("payloadFields").has("cpBranch")).isTrue();

        Map<String, Object> dryRunArgs = new LinkedHashMap<String, Object>();
        dryRunArgs.put("action", "REDISCOUNT_APPLY");
        dryRunArgs.put("dryRun", true);
        dryRunArgs.put("payload", Collections.<String, Object>singletonMap("billId", billId));
        JsonNode dryRunRes = callMcpTool(sessionId, 27, "cpes_trade_and_rediscount_action", dryRunArgs);
        assertThat(dryRunRes.path("ok").asBoolean()).isTrue();
        assertThat(dryRunRes.path("data").path("dryRun").asBoolean()).isTrue();
        assertThat(dryRunRes.path("data").path("resolvedPayload").path("businessType").asText()).isEqualTo("RBT02");
    }

    @Test
    void extendedWriteToolsSmartDefaultsAndRecoveryHintsFlow() throws Exception {
        String sessionId = openMcpSession();

        // 1. cpes_query_bills 携带轻量 _aiTip
        JsonNode billsPage = callMcpTool(
            sessionId, 30, "cpes_query_bills", Collections.<String, Object>singletonMap("size", 5)
        );
        assertThat(billsPage.path("ok").asBoolean()).isTrue();
        assertThat(billsPage.path("data").path("_aiTip").asText())
            .contains("currentHolderParticipantIdentifier");

        // 2. cpes_manage_business_subjects: LIST 返回 actionGuides；漏传 payload 返回 recoveryHint；MEM006 省略行号自动补全
        JsonNode subjectList = callMcpTool(
            sessionId, 31, "cpes_manage_business_subjects",
            Collections.<String, Object>singletonMap("action", "LIST_NOTIFICATION_TARGETS")
        );
        assertThat(subjectList.path("ok").asBoolean()).isTrue();
        assertThat(subjectList.path("data").path("actionGuides").has("SUBMIT_MEM007")).isTrue();
        assertThat(subjectList.path("data").path("actionGuides").has("SUBMIT_MEM006")).isTrue();

        JsonNode subjectMissing = callMcpTool(
            sessionId, 32, "cpes_manage_business_subjects",
            Collections.<String, Object>singletonMap("action", "SUBMIT_MEM007")
        );
        assertThat(subjectMissing.path("ok").asBoolean()).isFalse();
        assertThat(subjectMissing.path("recoveryHint").path("actionGuide").path("payloadFields").has("socCode")).isTrue();

        // 3. cpes_create_scenario_bill: 仅传 splitAmounts 省略 amount 时自动求和；报错返回 presetCodes 提示
        Map<String, Object> splitScenario = new LinkedHashMap<String, Object>();
        splitScenario.put("presetCode", "SPLIT_MULTI_ENDORSE");
        splitScenario.put("externalPolicy", "INTERNAL_ONLY");
        splitScenario.put("splitAmounts", java.util.Arrays.asList(30000, 70000));
        splitScenario.put("endorseHops", 1);
        JsonNode scenarioOk = callMcpTool(sessionId, 33, "cpes_create_scenario_bill", splitScenario);
        assertThat(scenarioOk.path("ok").asBoolean()).isTrue();
        long billId = scenarioOk.path("data").path("run").path("rootBillId").asLong();
        String packageNo = scenarioOk.path("data").path("run").path("packageNo").asText();

        // 4. cpes_time_warp_bill: 传 deltaDays 省略 mode 自动推断 SHIFT_DAYS；漏传票号返回 eligiblePackages
        Map<String, Object> warpArgs = new LinkedHashMap<String, Object>();
        warpArgs.put("packageNo", packageNo);
        warpArgs.put("deltaDays", -2);
        JsonNode warpOk = callMcpTool(sessionId, 34, "cpes_time_warp_bill", warpArgs);
        assertThat(warpOk.path("ok").asBoolean()).isTrue();

        JsonNode warpErr = callMcpTool(
            sessionId, 35, "cpes_time_warp_bill", Collections.<String, Object>emptyMap()
        );
        assertThat(warpErr.path("ok").asBoolean()).isFalse();
        assertThat(warpErr.path("recoveryHint").has("eligiblePackages")).isTrue();

        // 5. cpes_chaos_inject_rule: 缺作用域返回 configGuide；传 billId 自动反查 targetPackageNo 注入并清理
        Map<String, Object> badChaos = new LinkedHashMap<String, Object>();
        badChaos.put("faultType", "DUPLICATE");
        JsonNode chaosErr = callMcpTool(sessionId, 36, "cpes_chaos_inject_rule", badChaos);
        assertThat(chaosErr.path("ok").asBoolean()).isFalse();
        assertThat(chaosErr.path("recoveryHint").path("configGuide").has("DUPLICATE")).isTrue();

        Map<String, Object> billIdChaos = new LinkedHashMap<String, Object>();
        billIdChaos.put("faultType", "DUPLICATE");
        billIdChaos.put("billId", billId);
        billIdChaos.put("ttlSeconds", 120);
        JsonNode chaosOk = callMcpTool(sessionId, 37, "cpes_chaos_inject_rule", billIdChaos);
        assertThat(chaosOk.path("ok").asBoolean()).isTrue();
        callMcpTool(sessionId, 38, "cpes_chaos_clear_rules", Collections.<String, Object>singletonMap("emergencyStopAll", true));

        // 6. cpes_send_ccm_collab_message: CCM009 仅传渠道号自动反推双方 9 位行号
        Map<String, Object> ccm009 = new LinkedHashMap<String, Object>();
        ccm009.put("type", "CCM009");
        ccm009.put("senderChannelCode", "100596");
        ccm009.put("receiverChannelCode", "100597");
        ccm009.put("content", "AI 自动推导 9 位行号查询测试");
        JsonNode ccm009Res = callMcpTool(sessionId, 39, "cpes_send_ccm_collab_message", ccm009);
        assertThat(ccm009Res.path("ok").asBoolean()).isTrue();

        // CCM010 漏传 originalQueryInstanceId -> 返回 replyableQueries，随后仅传 originalQueryInstanceId + content 自动反推查复方成功
        Map<String, Object> badCcm010 = new LinkedHashMap<String, Object>();
        badCcm010.put("type", "CCM010");
        badCcm010.put("content", "查复测试");
        JsonNode badCcm010Res = callMcpTool(sessionId, 40, "cpes_send_ccm_collab_message", badCcm010);
        assertThat(badCcm010Res.path("ok").asBoolean()).isFalse();
        JsonNode replyable = badCcm010Res.path("recoveryHint").path("replyableQueries");
        assertThat(replyable.isArray()).isTrue();
        assertThat(replyable.size()).isGreaterThanOrEqualTo(1);
        long queryId = replyable.get(0).path("originalQueryInstanceId").asLong();

        Map<String, Object> autoCcm010 = new LinkedHashMap<String, Object>();
        autoCcm010.put("type", "CCM010");
        autoCcm010.put("originalQueryInstanceId", queryId);
        autoCcm010.put("content", "AI 自动反推查复方回复测试");
        JsonNode ccm010Res = callMcpTool(sessionId, 41, "cpes_send_ccm_collab_message", autoCcm010);
        assertThat(ccm010Res.path("ok").asBoolean()).isTrue();

        // 7. cpes_send_raw_inbound: 传纯 XML 未开 autoWrapHeader 抛出报头错误并附带 autoWrapHeader=true 自愈提示
        Map<String, Object> rawPureXml = new LinkedHashMap<String, Object>();
        rawPureXml.put("payload", "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document/>");
        JsonNode rawRes = callMcpTool(sessionId, 42, "cpes_send_raw_inbound", rawPureXml);
        assertThat(rawRes.path("ok").asBoolean()).isFalse();
        assertThat(rawRes.path("recoveryHint").path("nextStep").asText()).contains("autoWrapHeader=true");

        // 8. ID 类写工具报错返回 recoveryHint（审批 / 清算 / 下行 / 入网）
        Map<String, Object> badApproval = new LinkedHashMap<String, Object>();
        badApproval.put("taskId", 999999);
        badApproval.put("action", "APPROVE");
        assertThat(callMcpTool(sessionId, 43, "cpes_decide_manual_approval", badApproval).path("recoveryHint").has("pendingApprovals")).isTrue();

        assertThat(callMcpTool(sessionId, 44, "cpes_complete_pending_clearing", Collections.<String, Object>singletonMap("clearingRequestId", 999999)).path("recoveryHint").has("queuedClearings")).isTrue();
        assertThat(callMcpTool(sessionId, 45, "cpes_resend_failed_downlink", Collections.<String, Object>singletonMap("outboxId", 999999)).path("recoveryHint").has("recentDownlinks")).isTrue();

        Map<String, Object> badOnboard = new LinkedHashMap<String, Object>();
        badOnboard.put("action", "SEND_CCM_SINGLE");
        badOnboard.put("channelCode", "100596");
        assertThat(callMcpTool(sessionId, 46, "cpes_channel_security_onboarding", badOnboard).path("recoveryHint").has("activeChannelBranches")).isTrue();

        // 9. 通过 MCP 调用新增的「回头票」与「自定义 10 次拆包」造票模板
        Map<String, Object> backArgs = new LinkedHashMap<String, Object>();
        backArgs.put("presetCode", "BACK_ENDORSEMENT_LOOP");
        backArgs.put("backEndorseType", "DRAWER_RETURN");
        backArgs.put("amount", 200000);
        backArgs.put("externalPolicy", "INTERNAL_ONLY");
        JsonNode backRes = callMcpTool(sessionId, 47, "cpes_create_scenario_bill", backArgs);
        assertThat(backRes.path("ok").asBoolean()).isTrue();
        assertThat(backRes.path("data").path("run").path("runStatus").asText()).isEqualTo("COMPLETED");

        Map<String, Object> split10Args = new LinkedHashMap<String, Object>();
        split10Args.put("presetCode", "CUSTOM_MULTI_SPLIT");
        split10Args.put("amount", 1000000);
        split10Args.put("splitCount", 10);
        split10Args.put("splitBusinessType", "MIXED");
        split10Args.put("externalPolicy", "INTERNAL_ONLY");
        JsonNode split10Res = callMcpTool(sessionId, 48, "cpes_create_scenario_bill", split10Args);
        assertThat(split10Res.path("ok").asBoolean()).isTrue();
        assertThat(split10Res.path("data").path("bills").size()).isEqualTo(11);
    }

    @Test
    void smartFacadeToolsDeepErgonomicsAliasesSafetyGuardsAndRecoveryHintsFlow() throws Exception {
        // 1. profile=smart 初始化：instructions 与 prompts/get 均对齐 29 个 smart 工具
        MvcResult initRes = mockMvc.perform(post("/mcp").param("profile", "smart")
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonRpc(100, "initialize", Collections.<String, Object>singletonMap("protocolVersion", "2025-03-26"))))
            .andExpect(status().isOk())
            .andReturn();
        String smartSession = initRes.getResponse().getHeader("Mcp-Session-Id");
        JsonNode initRoot = objectMapper.readTree(initRes.getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertThat(initRoot.path("result").path("instructions").asText())
            .contains("cpes_smart_knowledge")
            .contains("cpes_smart_approve_and_clear")
            .contains("cpes_smart_chaos");

        Map<String, Object> promptParams = new LinkedHashMap<String, Object>();
        promptParams.put("name", "cpes_downlink_callback_debug");
        promptParams.put("arguments", Collections.<String, Object>singletonMap("channelCode", "100001"));
        MvcResult promptRes = mockMvc.perform(post("/mcp").header("Mcp-Session-Id", smartSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonRpc(101, "prompts/get", promptParams)))
            .andExpect(status().isOk())
            .andReturn();
        String promptText = objectMapper.readTree(promptRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
            .path("result").path("messages").get(0).path("content").path("text").asText();
        assertThat(promptText)
            .contains("cpes_smart_inspect_channel")
            .contains("cpes_smart_query_messages")
            .contains("cpes_smart_chaos")
            .contains("cpes_smart_ops_recover");

        // 2. cpes_smart_environment 非法分片拒绝静默空返，附带 recoveryHint.validSections
        JsonNode badEnv = callMcpTool(
            smartSession, 102, "cpes_smart_environment",
            Collections.<String, Object>singletonMap("sections", Arrays.asList("nonexistent"))
        );
        assertThat(badEnv.path("ok").asBoolean()).isFalse();
        assertThat(badEnv.path("recoveryHint").path("validSections").isArray()).isTrue();

        // 3. cpes_smart_inspect_channel: channelCode 自动映射到 pkmHistory(memberId) 与 publicControlView -> scope
        Map<String, Object> chArgs = new LinkedHashMap<String, Object>();
        chArgs.put("channelCode", "100596");
        chArgs.put("sections", Arrays.asList("pkmHistory", "publicControl"));
        chArgs.put("publicControlView", "QUERIES");
        JsonNode chRes = callMcpTool(smartSession, 103, "cpes_smart_inspect_channel", chArgs);
        assertThat(chRes.path("ok").asBoolean()).isTrue();
        assertThat(chRes.path("data").has("pkmHistory")).isTrue();
        assertThat(chRes.path("data").path("publicControl").has("downlinkQueries")).isTrue();

        // 4. cpes_smart_query_subjects 兼容 snake_case scope (ticket_accounts) 与 size -> limit
        Map<String, Object> subjArgs = new LinkedHashMap<String, Object>();
        subjArgs.put("view", "LIST");
        subjArgs.put("scope", "ticket_accounts");
        subjArgs.put("size", 5);
        JsonNode subjRes = callMcpTool(smartSession, 104, "cpes_smart_query_subjects", subjArgs);
        assertThat(subjRes.path("ok").asBoolean()).isTrue();

        // 5. cpes_smart_knowledge: READ 省略 docId 自动 LIST_DOCS；仅传 docId 自动 OUTLINE；APPENDIX2 兼容 query -> keyword
        JsonNode kbList = callMcpTool(
            smartSession, 105, "cpes_smart_knowledge",
            Collections.<String, Object>singletonMap("mode", "READ")
        );
        assertThat(kbList.path("ok").asBoolean()).isTrue();
        assertThat(kbList.path("data").path("documents").isArray()).isTrue();

        Map<String, Object> kbOutlineArgs = new LinkedHashMap<String, Object>();
        kbOutlineArgs.put("mode", "READ");
        kbOutlineArgs.put("docId", "spec/trade");
        JsonNode kbOutline = callMcpTool(smartSession, 106, "cpes_smart_knowledge", kbOutlineArgs);
        assertThat(kbOutline.path("ok").asBoolean()).isTrue();

        Map<String, Object> kbAppArgs = new LinkedHashMap<String, Object>();
        kbAppArgs.put("mode", "APPENDIX2");
        kbAppArgs.put("query", "回购");
        JsonNode kbApp = callMcpTool(smartSession, 107, "cpes_smart_knowledge", kbAppArgs);
        assertThat(kbApp.path("ok").asBoolean()).isTrue();
        assertThat(kbApp.path("data").path("totalMatched").asInt()).isGreaterThan(0);

        // 6. cpes_smart_protocol_tools: SAMPLE -> VALIDATE(xml) -> CRYPTO(GENERATE_IDS) -> FORMULA 别名与直通
        Map<String, Object> sampleArgs = new LinkedHashMap<String, Object>();
        sampleArgs.put("mode", "SAMPLE");
        sampleArgs.put("messageCode", "NES.006.001");
        sampleArgs.put("direction", "U");
        JsonNode sampleRes = callMcpTool(smartSession, 108, "cpes_smart_protocol_tools", sampleArgs);
        assertThat(sampleRes.path("ok").asBoolean()).isTrue();
        String sampleXml = sampleRes.path("data").path("compactXml").asText();
        assertThat(sampleXml).contains("<Document");

        Map<String, Object> validateArgs = new LinkedHashMap<String, Object>();
        validateArgs.put("mode", "VALIDATE");
        validateArgs.put("messageCode", "NES.006.001");
        validateArgs.put("direction", "U");
        validateArgs.put("xml", sampleXml);
        JsonNode validateRes = callMcpTool(smartSession, 109, "cpes_smart_protocol_tools", validateArgs);
        assertThat(validateRes.path("ok").asBoolean()).isTrue();
        assertThat(validateRes.path("data").path("valid").asBoolean()).isTrue();

        Map<String, Object> cryptoArgs = new LinkedHashMap<String, Object>();
        cryptoArgs.put("mode", "CRYPTO");
        cryptoArgs.put("cryptoAction", "GENERATE_IDS");
        cryptoArgs.put("payload", Collections.<String, Object>singletonMap("senderChannelCode", "100596"));
        JsonNode cryptoRes = callMcpTool(smartSession, 110, "cpes_smart_protocol_tools", cryptoArgs);
        assertThat(cryptoRes.path("ok").asBoolean()).isTrue();
        assertThat(cryptoRes.path("data").path("generatedMsgId").asText()).hasSize(33);

        Map<String, Object> formulaArgs = new LinkedHashMap<String, Object>();
        formulaArgs.put("mode", "FORMULA");
        formulaArgs.put("formulaType", "BUYOUT_TRANSFER");
        Map<String, Object> formulaPayload = new LinkedHashMap<String, Object>();
        formulaPayload.put("amount", 100000);
        formulaPayload.put("rate", 0.025);
        formulaPayload.put("tenorDays", 30);
        formulaArgs.put("payload", formulaPayload);
        JsonNode formulaRes = callMcpTool(smartSession, 111, "cpes_smart_protocol_tools", formulaArgs);
        assertThat(formulaRes.path("ok").asBoolean()).isTrue();

        // 7. cpes_smart_time_warp 支持仅传 billId 调期（不会误进候选列表）
        JsonNode billCreated = createInternalReadyBill(smartSession, 112, 60000);
        long billId = billCreated.path("data").path("run").path("rootBillId").asLong();
        Map<String, Object> warpById = new LinkedHashMap<String, Object>();
        warpById.put("billId", billId);
        warpById.put("dueOffsetDays", 1);
        warpById.put("openRepoWindow", true);
        JsonNode warpRes = callMcpTool(smartSession, 113, "cpes_smart_time_warp", warpById);
        assertThat(warpRes.path("ok").asBoolean()).isTrue();
        assertThat(warpRes.path("data").path("newDueDate").asText()).isNotBlank();

        // 8. cpes_smart_chaos: 扁平参数自动归集 config + CLEAR 缺作用域防误清拦截 + 按 targetChannelCode 精准清理
        Map<String, Object> chaosInject = new LinkedHashMap<String, Object>();
        chaosInject.put("action", "INJECT");
        chaosInject.put("faultType", "DUPLICATE");
        chaosInject.put("targetChannelCode", "100001");
        chaosInject.put("messageCodePattern", "CIM.004.*");
        chaosInject.put("ttlSeconds", 180);
        chaosInject.put("payload", Collections.<String, Object>singletonMap("duplicateCount", 3));
        JsonNode chaosInRes = callMcpTool(smartSession, 114, "cpes_smart_chaos", chaosInject);
        assertThat(chaosInRes.path("ok").asBoolean()).isTrue();

        // 无作用域且未传 emergencyStopAll=true 必须硬拦截，并附带 activeRules 自愈提示
        JsonNode unsafeClear = callMcpTool(
            smartSession, 115, "cpes_smart_chaos",
            Collections.<String, Object>singletonMap("action", "CLEAR")
        );
        assertThat(unsafeClear.path("ok").asBoolean()).isFalse();
        assertThat(unsafeClear.path("errorCode").asText()).isEqualTo("AI_CHAOS_CLEAR_SCOPE_REQUIRED");
        assertThat(unsafeClear.path("recoveryHint").has("activeRules")).isTrue();

        // 按 targetChannelCode 精准清理（自动映射为 channelCode，不会误触全局 emergencyStop）
        Map<String, Object> safeClear = new LinkedHashMap<String, Object>();
        safeClear.put("action", "CLEAR");
        safeClear.put("targetChannelCode", "100001");
        JsonNode safeClearRes = callMcpTool(smartSession, 116, "cpes_smart_chaos", safeClear);
        assertThat(safeClearRes.path("ok").asBoolean()).isTrue();
        assertThat(safeClearRes.path("data").path("disabledCount").asInt()).isEqualTo(1);

        // 9. cpes_smart_workstation_routing: CLAIM(SNAPSHOT) 与 RULES(LIST) 兼容
        Map<String, Object> wsClaimSnap = new LinkedHashMap<String, Object>();
        wsClaimSnap.put("scope", "CLAIM");
        wsClaimSnap.put("action", "SNAPSHOT");
        assertThat(callMcpTool(smartSession, 117, "cpes_smart_workstation_routing", wsClaimSnap).path("ok").asBoolean()).isTrue();

        Map<String, Object> wsRulesList = new LinkedHashMap<String, Object>();
        wsRulesList.put("scope", "RULES");
        wsRulesList.put("action", "LIST");
        assertThat(callMcpTool(smartSession, 118, "cpes_smart_workstation_routing", wsRulesList).path("ok").asBoolean()).isTrue();

        // 10. cpes_smart_approve_and_clear 缺参 / 无排队清算返回专属 recoveryHint
        JsonNode missingApprove = callMcpTool(smartSession, 119, "cpes_smart_approve_and_clear", Collections.<String, Object>emptyMap());
        assertThat(missingApprove.path("ok").asBoolean()).isFalse();
        assertThat(missingApprove.path("recoveryHint").path("validTargets").size()).isEqualTo(2);

        Map<String, Object> missingClearing = new LinkedHashMap<String, Object>();
        missingClearing.put("target", "CLEARING");
        missingClearing.put("packageNo", "610000000000000000000000000000");
        JsonNode missingClrRes = callMcpTool(smartSession, 120, "cpes_smart_approve_and_clear", missingClearing);
        assertThat(missingClrRes.path("ok").asBoolean()).isFalse();
        assertThat(missingClrRes.path("errorCode").asText()).isEqualTo("QUEUED_CLEARING_NOT_FOUND");
        assertThat(missingClrRes.path("recoveryHint").has("queuedClearings")).isTrue();

        // 11. cpes_smart_ops_recover: MANAGE_DOWNLINK 缺 manageAction 返回 validManageActions；CCM_COLLAB 支持 ccmType+channelCode
        Map<String, Object> badManageDl = new LinkedHashMap<String, Object>();
        badManageDl.put("action", "MANAGE_DOWNLINK");
        badManageDl.put("taskId", 999999);
        JsonNode badManageRes = callMcpTool(smartSession, 121, "cpes_smart_ops_recover", badManageDl);
        assertThat(badManageRes.path("ok").asBoolean()).isFalse();
        assertThat(badManageRes.path("recoveryHint").path("validManageActions").size()).isEqualTo(3);

        Map<String, Object> ccmArgs = new LinkedHashMap<String, Object>();
        ccmArgs.put("action", "CCM_COLLAB");
        ccmArgs.put("ccmType", "CCM008");
        ccmArgs.put("channelCode", "100596");
        ccmArgs.put("receiverChannelCode", "000000");
        ccmArgs.put("content", "Smart ops recover CCM008 test");
        JsonNode ccmRes = callMcpTool(smartSession, 122, "cpes_smart_ops_recover", ccmArgs);
        assertThat(ccmRes.path("ok").asBoolean()).isTrue();

        // 12. cpes_smart_query_messages(CONVERSATION) 自动把 33 位 messageId 转数据库主键；cpes_smart_query_ledger 错参带 validLedgerTypes
        JsonNode msgList = callMcpTool(
            smartSession, 123, "cpes_smart_query_messages",
            Collections.<String, Object>singletonMap("size", 5)
        );
        assertThat(msgList.path("ok").asBoolean()).isTrue();
        JsonNode firstMsg = msgList.path("data").path("items").get(0);
        String msgId33 = firstMsg.path("messageId").asText();
        Map<String, Object> convArgs = new LinkedHashMap<String, Object>();
        convArgs.put("scope", "CONVERSATION");
        convArgs.put("messageId", msgId33);
        JsonNode convRes = callMcpTool(smartSession, 124, "cpes_smart_query_messages", convArgs);
        assertThat(convRes.path("ok").asBoolean()).isTrue();

        JsonNode badLedger = callMcpTool(
            smartSession, 125, "cpes_smart_query_ledger",
            Collections.<String, Object>singletonMap("ledgerType", "INVALID_LEDGER")
        );
        assertThat(badLedger.path("ok").asBoolean()).isFalse();
        assertThat(badLedger.path("recoveryHint").path("validLedgerTypes").size()).isEqualTo(9);
    }

    @Test
    void smartReadOnlyProfileBugFixesCompactSchemasStructuredContentAndSmartHintsFlow() throws Exception {
        // 1. smart-readonly profile: exact 15 pure READ tools, zero confirmation popups, hard-blocks write tools
        MvcResult roInit = mockMvc.perform(post("/mcp").param("profile", "smart-readonly")
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonRpc(200, "initialize", Collections.<String, Object>singletonMap("protocolVersion", "2025-06-18"))))
            .andExpect(status().isOk())
            .andReturn();
        String roSession = roInit.getResponse().getHeader("Mcp-Session-Id");
        JsonNode roInitRoot = objectMapper.readTree(roInit.getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertThat(roInitRoot.path("result").path("protocolVersion").asText()).isEqualTo("2025-06-18");
        assertThat(roInitRoot.path("result").path("instructions").asText()).contains("cpes_smart_query_ops");

        MvcResult roListRes = mockMvc.perform(post("/mcp").header("Mcp-Session-Id", roSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonRpc(201, "tools/list", Collections.<String, Object>emptyMap())))
            .andExpect(status().isOk())
            .andReturn();
        JsonNode roTools = objectMapper.readTree(roListRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
            .path("result").path("tools");
        assertThat(roTools.size()).isEqualTo(15);
        for (JsonNode t : roTools) {
            assertThat(t.path("annotations").path("readOnlyHint").asBoolean()).isTrue();
            assertThat(t.path("annotations").path("destructiveHint").asBoolean()).isFalse();
        }

        // Write tool hard-denied in smart-readonly
        JsonNode deniedWrite = callMcpTool(
            roSession, 202, "cpes_smart_chaos", Collections.<String, Object>singletonMap("action", "LIST")
        );
        assertThat(deniedWrite.path("ok").asBoolean()).isFalse();
        assertThat(deniedWrite.path("errorCode").asText()).isEqualTo("AI_READONLY_PROFILE_DENIED");

        // All 7 pure-READ scopes of cpes_smart_query_ops succeed in smart-readonly!
        for (String scope : Arrays.asList(
            "CHAOS_RULES", "SCENARIO_PRESETS", "SCENARIO_RUNS",
            "TIME_WARP_CANDIDATES", "WORKSTATIONS", "ROUTING_DRY_RUN", "SUBJECT_TARGETS"
        )) {
            Map<String, Object> opsArgs = new LinkedHashMap<String, Object>();
            opsArgs.put("scope", scope);
            if ("ROUTING_DRY_RUN".equals(scope)) {
                opsArgs.put("channelCode", "100001");
            }
            JsonNode opsRes = callMcpTool(roSession, 210, "cpes_smart_query_ops", opsArgs);
            assertThat(opsRes.path("ok").asBoolean()).as("scope=" + scope).isTrue();
        }

        // 2. Bug fix #1: cpes_smart_environment defaults includeMetrics=false (no systemMetrics unless requested)
        JsonNode envDefault = callMcpTool(roSession, 220, "cpes_smart_environment", Collections.<String, Object>emptyMap());
        assertThat(envDefault.path("ok").asBoolean()).isTrue();
        assertThat(envDefault.path("data").path("overview").has("systemMetrics")).isFalse();

        JsonNode envWithMetrics = callMcpTool(
            roSession, 221, "cpes_smart_environment", Collections.<String, Object>singletonMap("includeMetrics", true)
        );
        assertThat(envWithMetrics.path("ok").asBoolean()).isTrue();
        assertThat(envWithMetrics.path("data").path("overview").has("systemMetrics")).isTrue();

        // 3. Smart session: verify compact smart schemas (cpes_create_scenario_bill 12 props with structured steps/parties/options)
        MvcResult smartInit = mockMvc.perform(post("/mcp").param("profile", "smart")
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonRpc(230, "initialize", Collections.<String, Object>singletonMap("protocolVersion", "2025-03-26"))))
            .andExpect(status().isOk())
            .andReturn();
        String smartSession = smartInit.getResponse().getHeader("Mcp-Session-Id");

        MvcResult smartListRes = mockMvc.perform(post("/mcp").header("Mcp-Session-Id", smartSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonRpc(231, "tools/list", Collections.<String, Object>emptyMap())))
            .andExpect(status().isOk())
            .andReturn();
        JsonNode smartTools = objectMapper.readTree(smartListRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
            .path("result").path("tools");
        assertThat(smartTools.size()).isEqualTo(30);
        boolean foundCompactScenario = false;
        boolean foundEnumInitiate = false;
        for (JsonNode t : smartTools) {
            if ("cpes_create_scenario_bill".equals(t.path("name").asText())) {
                foundCompactScenario = true;
                assertThat(t.path("inputSchema").path("properties").size()).isEqualTo(12);
                assertThat(t.path("inputSchema").path("properties").path("steps").path("items").path("properties").has("stepType")).isTrue();
                assertThat(t.path("inputSchema").path("properties").path("options").path("properties").has("endorseHops")).isTrue();
            }
            if ("cpes_initiate_business".equals(t.path("name").asText())) {
                foundEnumInitiate = true;
                assertThat(t.path("inputSchema").path("properties").path("businessCode").path("enum").size()).isEqualTo(16);
            }
            if ("cpes_smart_approve_and_clear".equals(t.path("name").asText())) {
                assertThat(t.path("inputSchema").has("required")).isFalse();
            }
        }
        assertThat(foundCompactScenario).isTrue();
        assertThat(foundEnumInitiate).isTrue();

        // 4. Create bill via nested options + verify Bug fix #2: cpes_smart_inspect_bill defaults includeConversation=true
        Map<String, Object> nestedScenario = new LinkedHashMap<String, Object>();
        nestedScenario.put("presetCode", "READY_SPLITTABLE_BILL");
        nestedScenario.put("amount", 90000);
        nestedScenario.put("externalPolicy", "INTERNAL_ONLY");
        nestedScenario.put("options", Collections.<String, Object>singletonMap("tenorDays", 60));
        Map<String, Object> rawRpcParams = new LinkedHashMap<String, Object>();
        rawRpcParams.put("name", "cpes_create_scenario_bill");
        rawRpcParams.put("arguments", nestedScenario);
        MvcResult rawCreateRes = mockMvc.perform(post("/mcp")
                .header("Mcp-Session-Id", smartSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonRpc(232, "tools/call", rawRpcParams)))
            .andExpect(status().isOk())
            .andReturn();
        JsonNode rawCreateRpc = objectMapper.readTree(rawCreateRes.getResponse().getContentAsString(StandardCharsets.UTF_8));
        // MCP 2025 structuredContent present alongside text content
        assertThat(rawCreateRpc.path("result").path("structuredContent").path("ok").asBoolean()).isTrue();
        long billId = rawCreateRpc.path("result").path("structuredContent").path("data").path("run").path("rootBillId").asLong();
        String pkgNo = rawCreateRpc.path("result").path("structuredContent").path("data").path("run").path("packageNo").asText();

        JsonNode inspectSmart = callMcpTool(
            smartSession, 233, "cpes_smart_inspect_bill", Collections.<String, Object>singletonMap("billId", billId)
        );
        assertThat(inspectSmart.path("ok").asBoolean()).isTrue();
        assertThat(inspectSmart.path("data").path("summary").path("conversation").isArray()).isTrue();
        assertThat(inspectSmart.path("data").path("summary").path("conversation").size()).isGreaterThanOrEqualTo(1);
        assertThat(inspectSmart.path("summary").asText()).contains("关联票据包号");

        // 5. Bug fix #3d: cpes_smart_chaos CLEAR supports billId resolution
        Map<String, Object> injectByBill = new LinkedHashMap<String, Object>();
        injectByBill.put("action", "INJECT");
        injectByBill.put("faultType", "DELAY");
        injectByBill.put("billId", billId);
        injectByBill.put("minDelayMs", 200);
        injectByBill.put("maxDelayMs", 400);
        injectByBill.put("ttlSeconds", 120);
        assertThat(callMcpTool(smartSession, 234, "cpes_smart_chaos", injectByBill).path("ok").asBoolean()).isTrue();

        Map<String, Object> clearByBill = new LinkedHashMap<String, Object>();
        clearByBill.put("action", "CLEAR");
        clearByBill.put("billId", billId);
        JsonNode clearBillRes = callMcpTool(smartSession, 235, "cpes_smart_chaos", clearByBill);
        assertThat(clearBillRes.path("ok").asBoolean()).isTrue();
        assertThat(clearBillRes.path("data").path("disabledCount").asInt()).isGreaterThanOrEqualTo(1);

        // 6. Bug fix #3b/#3c: cpes_smart_query_ledger resolves 6-digit channelCode to 9-digit branchCode
        Map<String, Object> quotaByCh = new LinkedHashMap<String, Object>();
        quotaByCh.put("ledgerType", "REDISCOUNT_QUOTA");
        quotaByCh.put("channelCode", "100596");
        assertThat(callMcpTool(smartSession, 236, "cpes_smart_query_ledger", quotaByCh).path("ok").asBoolean()).isTrue();

        // 7. Missing 5 flagship recoveryHints + smart tool-name adaptation (no leaked old atomic names)
        JsonNode badRawInbound = callMcpTool(
            smartSession, 237, "cpes_send_raw_inbound", Collections.<String, Object>singletonMap("payload", "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document/>")
        );
        assertThat(badRawInbound.path("ok").asBoolean()).isFalse();
        assertThat(badRawInbound.path("recoveryHint").path("nextStep").asText())
            .contains("cpes_smart_protocol_tools")
            .doesNotContain("cpes_protocol_assistant");

        JsonNode badPlaybook = callMcpTool(smartSession, 238, "cpes_run_playbook", Collections.<String, Object>emptyMap());
        assertThat(badPlaybook.path("ok").asBoolean()).isFalse();
        assertThat(badPlaybook.path("recoveryHint").path("validPresetNames").size()).isEqualTo(4);

        JsonNode badLtCtrl = callMcpTool(
            smartSession, 239, "cpes_load_test_control",
            new LinkedHashMap<String, Object>() {{ put("action", "FIRE"); put("runId", 999999); }}
        );
        assertThat(badLtCtrl.path("ok").asBoolean()).isFalse();
        assertThat(badLtCtrl.path("recoveryHint").path("validActions").size()).isEqualTo(9);

        JsonNode badDiag = callMcpTool(smartSession, 240, "cpes_diagnose_trace", Collections.<String, Object>emptyMap());
        assertThat(badDiag.path("ok").asBoolean()).isFalse();
        assertThat(badDiag.path("recoveryHint").has("recentEligiblePackages")).isTrue();

        // 8. AiPlaybookService extracts lastPackageNo & lastBillId from cpes_smart_inspect_bill
        Map<String, Object> smartPbStep1 = new LinkedHashMap<String, Object>();
        smartPbStep1.put("tool", "cpes_smart_inspect_bill");
        smartPbStep1.put("arguments", Collections.<String, Object>singletonMap("packageNo", pkgNo));
        Map<String, Object> smartPb = new LinkedHashMap<String, Object>();
        smartPb.put("name", "smart提取变量测试");
        smartPb.put("steps", Collections.singletonList(smartPbStep1));
        JsonNode pbRes = callMcpTool(smartSession, 241, "cpes_run_playbook", smartPb);
        assertThat(pbRes.path("ok").asBoolean()).isTrue();
        assertThat(pbRes.path("data").path("contextVariables").path("lastPackageNo").asText()).isEqualTo(pkgNo);
        assertThat(pbRes.path("data").path("contextVariables").path("lastBillId").asLong()).isEqualTo(billId);

        // 9. SKILL.md?profile=smart adapts to 30 smart tools & lists 12 prompts / 6 live resources
        MvcResult smartSkillRes = mockMvc.perform(get("/api/ai/skill.md").param("profile", "smart"))
            .andExpect(status().isOk())
            .andReturn();
        String smartSkillMd = smartSkillRes.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(smartSkillMd)
            .contains("smart-readonly")
            .contains("cpes://live/my-context")
            .contains("内置 MCP Prompts（12 个）")
            .contains("cpes_smart_query_ops")
            .contains("cpes_smart_protocol_tools");
    }

    private String openMcpSession() throws Exception {
        MvcResult initRes = mockMvc.perform(post("/mcp")
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonRpc(1, "initialize", Collections.<String, Object>singletonMap("protocolVersion", "2025-03-26"))))
            .andExpect(status().isOk())
            .andReturn();
        return initRes.getResponse().getHeader("Mcp-Session-Id");
    }

    private JsonNode createInternalReadyBill(String sessionId, int rpcId, int amount) throws Exception {
        Map<String, Object> args = new LinkedHashMap<String, Object>();
        args.put("presetCode", "READY_SPLITTABLE_BILL");
        args.put("amount", amount);
        args.put("externalPolicy", "INTERNAL_ONLY");
        JsonNode res = callMcpTool(sessionId, rpcId, "cpes_create_scenario_bill", args);
        assertThat(res.path("ok").asBoolean()).isTrue();
        return res;
    }

    private JsonNode callMcpTool(
        String sessionId,
        int rpcId,
        String toolName,
        Map<String, Object> arguments
    ) throws Exception {
        Map<String, Object> params = new LinkedHashMap<String, Object>();
        params.put("name", toolName);
        params.put("arguments", arguments);
        MvcResult res = mockMvc.perform(post("/mcp")
                .header("Mcp-Session-Id", sessionId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonRpc(rpcId, "tools/call", params)))
            .andExpect(status().isOk())
            .andReturn();
        JsonNode rpc = objectMapper.readTree(res.getResponse().getContentAsString(StandardCharsets.UTF_8));
        String text = rpc.path("result").path("content").get(0).path("text").asText();
        return objectMapper.readTree(text);
    }

    private String jsonRpc(int id, String method, Map<String, Object> params) throws Exception {
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("jsonrpc", "2.0");
        body.put("id", id);
        body.put("method", method);
        body.put("params", params);
        return objectMapper.writeValueAsString(body);
    }
}
