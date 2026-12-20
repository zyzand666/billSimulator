package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finance.billsim.service.AiAccessPolicyService;
import com.finance.billsim.service.BusinessDateProvider;
import com.finance.billsim.service.ChaosEngineService;
import com.finance.billsim.service.CpesRulesKnowledgeService;
import com.finance.billsim.service.DownlinkEndpointPolicy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * 第三期「双模 AI 接入层（MCP / OpenAPI + Skill / CLI + 37 项统一原子工具）」全场景端到端集成测试。
 */
@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "simulator.default-response-auto-accept=true",
    "simulator.inbound-validation.require-certificate-binding=false",
    "simulator.inbound-validation.require-login=false",
    "simulator.inbound-validation.require-pkm-registration=false",
    "spring.datasource.url=jdbc:h2:mem:billsim-ai-p3;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
@AutoConfigureMockMvc
class AiPlatformIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private AiAccessPolicyService accessPolicyService;

    @Autowired
    private BusinessDateProvider businessDateProvider;

    @Autowired
    private CpesRulesKnowledgeService rulesKnowledgeService;

    @Autowired
    private ChaosEngineService chaosEngineService;

    @Autowired
    private DownlinkEndpointPolicy downlinkEndpointPolicy;

    @AfterEach
    void cleanupAfterEach() {
        accessPolicyService.updateConfig(true, null, true);
        chaosEngineService.emergencyStop();
    }

    @Test
    void overviewCatalogOpenApiSkillAndCliScriptsAreCompleteAndValid() throws Exception {
        MvcResult overviewRes = mockMvc.perform(get("/api/ai/overview"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalToolCount").value(76))
            .andExpect(jsonPath("$.readToolCount").value(53))
            .andExpect(jsonPath("$.controlledWriteToolCount").value(23))
            .andExpect(jsonPath("$.smartToolCount").value(30))
            .andExpect(jsonPath("$.smartReadToolCount").value(15))
            .andExpect(jsonPath("$.smartWriteToolCount").value(15))
            .andExpect(jsonPath("$.activeProfile").value("smart"))
            .andExpect(jsonPath("$.activeToolCount").value(30))
            .andExpect(jsonPath("$.activeReadToolCount").value(15))
            .andExpect(jsonPath("$.activeWriteToolCount").value(15))
            .andExpect(jsonPath("$.profiles.length()").value(7))
            .andExpect(jsonPath("$.playbookPresets.length()").value(4))
            .andExpect(jsonPath("$.config.enabled").value(true))
            .andExpect(jsonPath("$.config.tokenRequired").value(false))
            .andExpect(jsonPath("$.endpoints.mcpStreamableHttp").exists())
            .andExpect(jsonPath("$.endpoints.mcpSse").exists())
            .andExpect(jsonPath("$.endpoints.skillBundleZip").exists())
            .andExpect(jsonPath("$.samplePlaybook.steps.length()").value(3))
            .andReturn();
        assertThat(overviewRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
            .contains("cpes_create_scenario_bill");

        mockMvc.perform(get("/api/ai/overview").param("profile", "readonly"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.activeProfile").value("readonly"))
            .andExpect(jsonPath("$.activeToolCount").value(53))
            .andExpect(jsonPath("$.activeReadToolCount").value(53))
            .andExpect(jsonPath("$.activeWriteToolCount").value(0));

        mockMvc.perform(get("/api/ai/tools").param("category", "BILLS_AND_GRAPHS"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.total").value(8));

        mockMvc.perform(get("/api/ai/tools").param("accessMode", "CONTROLLED_WRITE"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.total").value(23));

        MvcResult openApiRes = mockMvc.perform(get("/api/ai/openapi.json"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.openapi").value("3.0.3"))
            .andExpect(jsonPath("$.components.securitySchemes.BearerAuth.scheme").value("bearer"))
            .andExpect(jsonPath("$.components.schemas.AiToolExecutionResult.properties.recoveryHint").exists())
            .andReturn();
        JsonNode openApi = objectMapper.readTree(openApiRes.getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertThat(openApi.path("paths").size()).isEqualTo(78);
        assertThat(openApi.path("paths").has("/api/ai/tools/cpes_load_test_catalog")).isTrue();
        assertThat(openApi.path("paths").has("/api/ai/tools/cpes_load_test_query")).isTrue();
        assertThat(openApi.path("paths").has("/api/ai/tools/cpes_load_test_create_run")).isTrue();
        assertThat(openApi.path("paths").has("/api/ai/tools/cpes_load_test_control")).isTrue();
        assertThat(openApi.path("paths").has("/api/ai/playbooks/run")).isTrue();
        assertThat(openApi.path("paths").has("/api/ai/diagnostic-bundle")).isTrue();
        assertThat(openApi.path("paths").has("/api/ai/tools/cpes_protocol_crypto_helper")).isTrue();
        assertThat(openApi.path("paths").has("/api/ai/tools/cpes_diff_xml")).isTrue();
        assertThat(openApi.path("paths").has("/api/ai/tools/cpes_calculate_cpes_formula")).isTrue();
        assertThat(openApi.path("paths").has("/api/ai/tools/cpes_wait_and_assert")).isTrue();
        assertThat(openApi.path("paths").has("/api/ai/tools/cpes_run_playbook")).isTrue();
        assertThat(openApi.path("paths").has("/api/ai/tools/cpes_query_bills")).isTrue();
        assertThat(openApi.path("paths").has("/api/ai/tools/cpes_protocol_assistant")).isTrue();
        assertThat(openApi.path("paths").has("/api/ai/tools/cpes_query_rules_and_flows")).isTrue();
        assertThat(openApi.path("paths").has("/api/ai/tools/cpes_kb_search")).isTrue();
        assertThat(openApi.path("paths").has("/api/ai/tools/cpes_kb_read_section")).isTrue();
        assertThat(openApi.path("paths").has("/api/ai/tools/cpes_kb_lookup_appendix_code")).isTrue();
        assertThat(openApi.path("paths").has("/api/ai/tools/cpes_query_channel_sessions")).isTrue();
        assertThat(openApi.path("paths").has("/api/ai/tools/cpes_trade_and_rediscount_action")).isTrue();
        assertThat(openApi.path("paths").has("/api/ai/tools/cpes_manage_workstation")).isTrue();
        assertThat(openApi.path("paths").has("/api/ai/tools/cpes_manage_smart_routing_rules")).isTrue();
        assertThat(openApi.path("paths").has("/api/ai/tools/cpes_channel_security_onboarding")).isTrue();
        assertThat(openApi.path("paths").has("/api/ai/tools/cpes_manage_business_subjects")).isTrue();
        assertThat(openApi.path("paths").has("/api/ai/tools/cpes_send_raw_inbound")).isTrue();

        MvcResult skillRes = mockMvc.perform(get("/api/ai/skill.md").param("download", "true"))
            .andExpect(status().isOk())
            .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("SKILL.md")))
            .andReturn();
        String skillMd = skillRes.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(skillMd)
            .contains("INTERNAL_BUILD_HANDOFF")
            .contains("PROXY_AUTO_SIGN")
            .contains("cpes_chaos_clear_rules")
            .contains("cpes_query_bills")
            .contains("cpes_protocol_assistant")
            .contains("cpes_manage_workstation")
            .contains("cpes_channel_security_onboarding")
            .contains("cpes_send_raw_inbound")
            .contains("cpes_query_rules_and_flows")
            .contains("cpes_kb_search")
            .contains("cpes_kb_lookup_appendix_code")
            .contains(businessDateProvider.currentDate().toString());

        MvcResult psRes = mockMvc.perform(get("/api/ai/cli/cpes-ai.ps1").param("download", "true"))
            .andExpect(status().isOk())
            .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("cpes-ai.ps1")))
            .andReturn();
        assertThat(psRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
            .contains("Invoke-RestMethod")
            .contains("X-CPES-AI-Channel")
            .contains("cpes_create_scenario_bill")
            .contains("cpes_manage_workstation")
            .contains("cpes_channel_security_onboarding")
            .contains("cpes_send_raw_inbound")
            .contains("cpes_query_bills");

        MvcResult shRes = mockMvc.perform(get("/api/ai/cli/cpes-ai.sh").param("download", "true"))
            .andExpect(status().isOk())
            .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("cpes-ai.sh")))
            .andReturn();
        assertThat(shRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
            .contains("#!/usr/bin/env bash")
            .contains("X-CPES-AI-Channel: AI_CLI")
            .contains("call_tool");
    }

    @Test
    void mcpStreamableHttpFullLifecycleAndBillCreationTimeWarpFlow() throws Exception {
        LocalDate originalBusinessDate = businessDateProvider.currentDate();

        // 1. initialize
        MvcResult initRes = mockMvc.perform(post("/mcp")
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonRpc(1, "initialize", Collections.<String, Object>singletonMap("protocolVersion", "2025-03-26"))))
            .andExpect(status().isOk())
            .andExpect(header().exists("Mcp-Session-Id"))
            .andExpect(jsonPath("$.jsonrpc").value("2.0"))
            .andExpect(jsonPath("$.result.protocolVersion").value("2025-03-26"))
            .andExpect(jsonPath("$.result.serverInfo.name").value("cpes-bill-simulator"))
            .andReturn();
        String sessionId = initRes.getResponse().getHeader("Mcp-Session-Id");

        // 2. notifications/initialized -> 202 Accepted
        mockMvc.perform(post("/mcp")
                .header("Mcp-Session-Id", sessionId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}"))
            .andExpect(status().isAccepted());

        // 3. ping
        mockMvc.perform(post("/mcp")
                .header("Mcp-Session-Id", sessionId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonRpc(2, "ping", Collections.<String, Object>emptyMap())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.result").isMap());

        // 4. tools/list -> all 76 tools
        MvcResult listRes = mockMvc.perform(post("/mcp")
                .header("Mcp-Session-Id", sessionId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonRpc(3, "tools/list", Collections.<String, Object>emptyMap())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.result.tools.length()").value(76))
            .andReturn();
        assertThat(listRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
            .contains("cpes_query_bills")
            .contains("cpes_manage_workstation")
            .contains("cpes_manage_smart_routing_rules")
            .contains("cpes_channel_security_onboarding")
            .contains("cpes_manage_business_subjects")
            .contains("cpes_send_raw_inbound")
            .contains("cpes_query_rules_and_flows")
            .contains("cpes_kb_search")
            .contains("cpes_kb_read_section")
            .contains("cpes_kb_lookup_appendix_code")
            .contains("cpes_get_recourse_liability_map");

        // 5. tools/call -> create split multi-endorse scenario bill
        Map<String, Object> createArgs = new LinkedHashMap<String, Object>();
        createArgs.put("presetCode", "SPLIT_MULTI_ENDORSE");
        createArgs.put("amount", 100000);
        createArgs.put("externalPolicy", "INTERNAL_ONLY");
        createArgs.put("endorseHops", 2);
        JsonNode createPayload = callMcpTool(sessionId, 4, "cpes_create_scenario_bill", createArgs);
        assertThat(createPayload.path("ok").asBoolean()).isTrue();
        assertThat(createPayload.path("channelType").asText()).isEqualTo("MCP_HTTP");
        String packageNo = createPayload.path("data").path("run").path("packageNo").asText();
        long rootBillId = createPayload.path("data").path("run").path("rootBillId").asLong();
        assertThat(packageNo).hasSize(30);
        assertThat(rootBillId).isPositive();

        // 6. tools/call -> time warp single bill to T-1 tomorrow without modifying global business date
        Map<String, Object> warpArgs = new LinkedHashMap<String, Object>();
        warpArgs.put("packageNo", packageNo);
        warpArgs.put("mode", "SET_DUE_OFFSET");
        warpArgs.put("dueOffsetDays", 1);
        JsonNode warpPayload = callMcpTool(sessionId, 5, "cpes_time_warp_bill", warpArgs);
        assertThat(warpPayload.path("ok").asBoolean()).isTrue();
        assertThat(businessDateProvider.currentDate()).isEqualTo(originalBusinessDate);

        // 7. tools/call -> inspect bill, graph, specimen, recourse map, diagnose trace
        JsonNode inspectPayload = callMcpTool(
            sessionId, 6, "cpes_inspect_bill", Collections.<String, Object>singletonMap("packageNo", packageNo)
        );
        assertThat(inspectPayload.path("ok").asBoolean()).isTrue();
        assertThat(inspectPayload.path("data").path("packageBillCount").asInt()).isGreaterThanOrEqualTo(2);

        JsonNode graphPayload = callMcpTool(
            sessionId, 7, "cpes_get_bill_circulation_graph", Collections.<String, Object>singletonMap("packageNo", packageNo)
        );
        assertThat(graphPayload.path("ok").asBoolean()).isTrue();
        assertThat(graphPayload.path("data").path("circulationGraph").isObject()).isTrue();

        JsonNode specimenPayload = callMcpTool(
            sessionId, 8, "cpes_get_bill_specimen", Collections.<String, Object>singletonMap("packageNo", packageNo)
        );
        assertThat(specimenPayload.path("ok").asBoolean()).isTrue();

        JsonNode recourseMapPayload = callMcpTool(
            sessionId, 9, "cpes_get_recourse_liability_map", Collections.<String, Object>singletonMap("packageNo", packageNo)
        );
        assertThat(recourseMapPayload.path("ok").asBoolean()).isTrue();

        JsonNode diagPayload = callMcpTool(
            sessionId, 10, "cpes_diagnose_trace", Collections.<String, Object>singletonMap("target", packageNo)
        );
        assertThat(diagPayload.path("ok").asBoolean()).isTrue();
        assertThat(diagPayload.path("data").path("markdown").asText()).contains("CPES 电票模拟器实景诊断报告");

        // 8. Unknown JSON-RPC method -> -32601
        mockMvc.perform(post("/mcp")
                .header("Mcp-Session-Id", sessionId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonRpc(11, "unknown/method", Collections.<String, Object>emptyMap())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.error.code").value(-32601));

        // 9. DELETE /mcp -> 204
        mockMvc.perform(delete("/mcp").header("Mcp-Session-Id", sessionId))
            .andExpect(status().isNoContent());
    }

    @Test
    void mcpLegacySseSessionAndMessagesFlow() throws Exception {
        MvcResult sseResult = mockMvc.perform(get("/mcp/sse"))
            .andExpect(status().isOk())
            .andReturn();
        String sseBody = sseResult.getResponse().getContentAsString(StandardCharsets.UTF_8);
        Matcher matcher = Pattern.compile("/mcp/messages\\?sessionId=([a-fA-F0-9-]+)").matcher(sseBody);
        assertThat(matcher.find()).as("SSE stream should emit endpoint with sessionId, got: " + sseBody).isTrue();
        String sessionId = matcher.group(1);

        mockMvc.perform(post("/mcp/messages")
                .param("sessionId", sessionId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonRpc(101, "initialize", Collections.<String, Object>emptyMap())))
            .andExpect(status().isAccepted())
            .andExpect(jsonPath("$.result.serverInfo.name").value("cpes-bill-simulator"));

        Map<String, Object> callParams = new LinkedHashMap<String, Object>();
        callParams.put("name", "cpes_list_scenario_presets");
        callParams.put("arguments", Collections.<String, Object>emptyMap());
        mockMvc.perform(post("/mcp/messages")
                .param("sessionId", sessionId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonRpc(102, "tools/call", callParams)))
            .andExpect(status().isAccepted())
            .andExpect(jsonPath("$.result.isError").value(false));

        // Verify SSE channel recorded in audit log
        mockMvc.perform(get("/api/ai/audit").param("channelType", "MCP_SSE"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.total").value(org.hamcrest.Matchers.greaterThanOrEqualTo(1)))
            .andExpect(jsonPath("$.items[0].toolName").value("cpes_list_scenario_presets"));

        // Invalid session -> 404
        mockMvc.perform(post("/mcp/messages")
                .param("sessionId", "non-existent-session")
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonRpc(103, "ping", Collections.<String, Object>emptyMap())))
            .andExpect(status().isNotFound());
    }

    @Test
    void comprehensiveReadOnlyQueryToolsAndProtocolAssistant() throws Exception {
        // Seed a bill so queries have rich data
        Map<String, Object> createArgs = new LinkedHashMap<String, Object>();
        createArgs.put("presetCode", "READY_SPLITTABLE_BILL");
        createArgs.put("amount", 50000);
        createArgs.put("externalPolicy", "INTERNAL_ONLY");
        JsonNode created = invokeRestTool("cpes_create_scenario_bill", createArgs, "AI_CLI");
        String packageNo = created.path("data").path("run").path("packageNo").asText();
        long runId = created.path("data").path("run").path("id").asLong();

        // Query every read-only ledger & diagnostic tool
        assertThat(invokeRestTool("cpes_get_environment_overview", Collections.<String, Object>emptyMap(), "AI_REST").path("ok").asBoolean()).isTrue();
        assertThat(invokeRestTool("cpes_check_channel_readiness", Collections.<String, Object>emptyMap(), "AI_REST").path("ok").asBoolean()).isTrue();
        assertThat(invokeRestTool("cpes_query_subjects", Collections.<String, Object>singletonMap("scope", "summary"), "AI_REST").path("ok").asBoolean()).isTrue();
        assertThat(invokeRestTool("cpes_query_security_and_public_control", Collections.<String, Object>singletonMap("scope", "all"), "AI_REST").path("ok").asBoolean()).isTrue();
        assertThat(invokeRestTool("cpes_query_response_policies", Collections.<String, Object>emptyMap(), "AI_REST").path("ok").asBoolean()).isTrue();

        JsonNode billsRes = invokeRestTool("cpes_query_bills", Collections.<String, Object>singletonMap("packageNo", packageNo), "AI_CLI");
        assertThat(billsRes.path("ok").asBoolean()).isTrue();
        assertThat(billsRes.path("data").path("total").asInt()).isGreaterThanOrEqualTo(1);

        JsonNode msgsRes = invokeRestTool("cpes_query_messages", Collections.<String, Object>singletonMap("packageNo", packageNo), "AI_REST");
        assertThat(msgsRes.path("ok").asBoolean()).isTrue();
        assertThat(msgsRes.path("data").path("total").asInt()).isGreaterThanOrEqualTo(1);
        long firstMsgId = msgsRes.path("data").path("items").get(0).path("id").asLong();

        JsonNode msgDetail = invokeRestTool("cpes_get_message_detail", Collections.<String, Object>singletonMap("id", firstMsgId), "AI_REST");
        assertThat(msgDetail.path("ok").asBoolean()).isTrue();
        assertThat(msgDetail.path("data").path("message").path("id").asLong()).isEqualTo(firstMsgId);

        assertThat(invokeRestTool("cpes_query_protocol_failures", Collections.<String, Object>emptyMap(), "AI_REST").path("ok").asBoolean()).isTrue();
        assertThat(invokeRestTool("cpes_query_downlinks", Collections.<String, Object>emptyMap(), "AI_REST").path("ok").asBoolean()).isTrue();
        assertThat(invokeRestTool("cpes_query_trades", Collections.<String, Object>singletonMap("ledger", "all"), "AI_REST").path("ok").asBoolean()).isTrue();
        assertThat(invokeRestTool("cpes_query_rediscount", Collections.<String, Object>emptyMap(), "AI_REST").path("ok").asBoolean()).isTrue();
        assertThat(invokeRestTool("cpes_query_discounts", Collections.<String, Object>emptyMap(), "AI_REST").path("ok").asBoolean()).isTrue();
        assertThat(invokeRestTool("cpes_query_payments", Collections.<String, Object>emptyMap(), "AI_REST").path("ok").asBoolean()).isTrue();
        assertThat(invokeRestTool("cpes_query_trade_info", Collections.<String, Object>emptyMap(), "AI_REST").path("ok").asBoolean()).isTrue();
        assertThat(invokeRestTool("cpes_query_cancellations", Collections.<String, Object>emptyMap(), "AI_REST").path("ok").asBoolean()).isTrue();
        assertThat(invokeRestTool("cpes_query_recourses", Collections.<String, Object>emptyMap(), "AI_REST").path("ok").asBoolean()).isTrue();
        assertThat(invokeRestTool("cpes_query_day_end_and_files", Collections.<String, Object>singletonMap("scope", "all"), "AI_REST").path("ok").asBoolean()).isTrue();
        assertThat(invokeRestTool("cpes_query_business_initiation_candidates", Collections.<String, Object>singletonMap("businessCode", "ENDORSEMENT"), "AI_REST").path("ok").asBoolean()).isTrue();
        assertThat(invokeRestTool("cpes_query_scenario_runs", Collections.<String, Object>singletonMap("runId", runId), "AI_REST").path("ok").asBoolean()).isTrue();

        // Protocol assistant: SAMPLE -> VALIDATE valid & invalid -> DICTIONARY
        Map<String, Object> sampleArgs = new LinkedHashMap<String, Object>();
        sampleArgs.put("mode", "SAMPLE");
        sampleArgs.put("messageCode", "nes006");
        sampleArgs.put("direction", "U");
        JsonNode sampleRes = invokeRestTool("cpes_protocol_assistant", sampleArgs, "AI_REST");
        assertThat(sampleRes.path("ok").asBoolean()).isTrue();
        String sampleXml = sampleRes.path("data").path("compactXml").asText();
        assertThat(sampleXml).startsWith("<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document>");

        Map<String, Object> validateGoodArgs = new LinkedHashMap<String, Object>();
        validateGoodArgs.put("mode", "VALIDATE");
        validateGoodArgs.put("messageCode", "NES.006.001");
        validateGoodArgs.put("direction", "U");
        validateGoodArgs.put("payload", sampleXml);
        JsonNode validateGood = invokeRestTool("cpes_protocol_assistant", validateGoodArgs, "AI_REST");
        assertThat(validateGood.path("ok").asBoolean()).isTrue();
        assertThat(validateGood.path("data").path("valid").asBoolean()).isTrue();

        Map<String, Object> validateBadArgs = new LinkedHashMap<String, Object>();
        validateBadArgs.put("mode", "VALIDATE");
        validateBadArgs.put("messageCode", "NES.006.001");
        validateBadArgs.put("direction", "U");
        validateBadArgs.put("payload", "<Document><Broken/></Document>");
        JsonNode validateBad = invokeRestTool("cpes_protocol_assistant", validateBadArgs, "AI_REST");
        assertThat(validateBad.path("ok").asBoolean()).isTrue();
        assertThat(validateBad.path("data").path("valid").asBoolean()).isFalse();

        Map<String, Object> dictArgs = new LinkedHashMap<String, Object>();
        dictArgs.put("mode", "DICTIONARY");
        dictArgs.put("keyword", "NES.006");
        assertThat(invokeRestTool("cpes_protocol_assistant", dictArgs, "AI_REST").path("ok").asBoolean()).isTrue();
    }

    @Test
    void chaosGuardrailsWorkstationClaimPlaybookAndDiagnosticBundle() throws Exception {
        // 1. Unbounded chaos rule must be rejected with 400 + ERROR audit
        Map<String, Object> badChaos = new LinkedHashMap<String, Object>();
        badChaos.put("faultType", "DUPLICATE");
        badChaos.put("ttlSeconds", 120);
        mockMvc.perform(post("/api/ai/tools/cpes_chaos_inject_rule")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(badChaos)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.ok").value(false))
            .andExpect(jsonPath("$.errorCode").value("CHAOS_SCOPE_REQUIRED"));

        // 2. Scoped chaos rule succeeds -> list -> clear
        Map<String, Object> goodChaos = new LinkedHashMap<String, Object>();
        goodChaos.put("ruleName", "AI 集成测试幂等规则");
        goodChaos.put("faultType", "DUPLICATE");
        goodChaos.put("targetChannelCode", "100001");
        goodChaos.put("messageCodePattern", "CIM.004.*");
        goodChaos.put("ttlSeconds", 180);
        JsonNode injected = invokeRestTool("cpes_chaos_inject_rule", goodChaos, "AI_CLI");
        assertThat(injected.path("ok").asBoolean()).isTrue();
        assertThat(chaosEngineService.overview().get("activeRuleCount")).isEqualTo(1L);

        JsonNode cleared = invokeRestTool(
            "cpes_chaos_clear_rules", Collections.<String, Object>singletonMap("channelCode", "100001"), "AI_CLI"
        );
        assertThat(cleared.path("ok").asBoolean()).isTrue();
        assertThat(cleared.path("data").path("disabledCount").asInt()).isGreaterThanOrEqualTo(1);
        assertThat(chaosEngineService.overview().get("activeRuleCount")).isEqualTo(0L);

        // 3. Workstation LIST + DRY_RUN
        assertThat(invokeRestTool("cpes_workstation_claim_bill", Collections.<String, Object>singletonMap("action", "LIST"), "AI_REST").path("ok").asBoolean()).isTrue();

        // 4. Multi-step JSON Playbook with {{lastPackageNo}} variable chaining
        Map<String, Object> step1 = new LinkedHashMap<String, Object>();
        step1.put("label", "造票");
        step1.put("tool", "cpes_create_scenario_bill");
        Map<String, Object> step1Args = new LinkedHashMap<String, Object>();
        step1Args.put("presetCode", "SPLIT_MULTI_ENDORSE");
        step1Args.put("amount", 80000);
        step1Args.put("externalPolicy", "INTERNAL_ONLY");
        step1.put("arguments", step1Args);

        Map<String, Object> step2 = new LinkedHashMap<String, Object>();
        step2.put("label", "单票时空机");
        step2.put("tool", "cpes_time_warp_bill");
        Map<String, Object> step2Args = new LinkedHashMap<String, Object>();
        step2Args.put("packageNo", "{{lastPackageNo}}");
        step2Args.put("mode", "SET_DUE_OFFSET");
        step2Args.put("dueOffsetDays", 1);
        step2.put("arguments", step2Args);

        Map<String, Object> step3 = new LinkedHashMap<String, Object>();
        step3.put("label", "查票核验");
        step3.put("tool", "cpes_inspect_bill");
        step3.put("arguments", Collections.<String, Object>singletonMap("packageNo", "{{lastPackageNo}}"));

        Map<String, Object> playbook = new LinkedHashMap<String, Object>();
        playbook.put("name", "端到端集成剧本");
        playbook.put("steps", Arrays.asList(step1, step2, step3));

        MvcResult pbRes = mockMvc.perform(post("/api/ai/playbooks/run")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(playbook)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.ok").value(true))
            .andExpect(jsonPath("$.executedSteps").value(3))
            .andReturn();
        JsonNode pbNode = objectMapper.readTree(pbRes.getResponse().getContentAsString(StandardCharsets.UTF_8));
        String chainedPackageNo = pbNode.path("contextVariables").path("lastPackageNo").asText();
        assertThat(chainedPackageNo).hasSize(30);

        // 5. Diagnostic Markdown bundle
        mockMvc.perform(post("/api/ai/diagnostic-bundle")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Collections.singletonMap("target", chainedPackageNo))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.resolvedBy").value("PACKAGE_NO"))
            .andExpect(jsonPath("$.markdown").value(org.hamcrest.Matchers.containsString(chainedPackageNo)));
    }

    @Test
    void securityControlsHardDenyTokenAuthAndKillSwitch() throws Exception {
        // 1. Hard deny high-risk operation names
        mockMvc.perform(post("/api/ai/tools/switch_business_date")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.errorCode").value("AI_HARD_DENY"));

        mockMvc.perform(post("/api/ai/tools/non_existent_tool")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.errorCode").value("AI_TOOL_NOT_FOUND"));

        // 2. Enable token auth
        Map<String, Object> tokenCfg = new LinkedHashMap<String, Object>();
        tokenCfg.put("enabled", true);
        tokenCfg.put("token", "cpes-secret-2026");
        mockMvc.perform(put("/api/ai/config")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(tokenCfg)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.tokenRequired").value(true))
            .andExpect(jsonPath("$.tokenPreview").value("cp****26"));

        // Missing token -> 401
        mockMvc.perform(post("/mcp")
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonRpc(1, "ping", Collections.<String, Object>emptyMap())))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("AI_TOKEN_REQUIRED"));

        // Wrong token -> 401
        mockMvc.perform(post("/api/ai/tools/cpes_get_environment_overview")
                .header("Authorization", "Bearer wrong-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("AI_TOKEN_INVALID"));

        // Valid Bearer / Custom Header / Query token -> 200
        mockMvc.perform(post("/mcp")
                .header("Authorization", "Bearer cpes-secret-2026")
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonRpc(2, "ping", Collections.<String, Object>emptyMap())))
            .andExpect(status().isOk());

        mockMvc.perform(post("/api/ai/tools/cpes_get_environment_overview")
                .header("X-CPES-AI-Token", "cpes-secret-2026")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.ok").value(true));

        mockMvc.perform(post("/api/ai/tools/cpes_get_environment_overview")
                .param("token", "cpes-secret-2026")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.ok").value(true));

        // 3. Kill switch off -> 403 even with valid token
        mockMvc.perform(put("/api/ai/config")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"enabled\":false}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.enabled").value(false));

        mockMvc.perform(post("/mcp")
                .header("Authorization", "Bearer cpes-secret-2026")
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonRpc(3, "ping", Collections.<String, Object>emptyMap())))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("AI_ACCESS_DISABLED"));

        // 4. Audit stream captured DENIED records
        mockMvc.perform(get("/api/ai/audit").param("resultStatus", "DENIED"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.total").value(org.hamcrest.Matchers.greaterThanOrEqualTo(4)));

        // 5. Re-enable & clear token -> no-auth restored
        mockMvc.perform(put("/api/ai/config")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"enabled\":true,\"clearToken\":true}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.enabled").value(true))
            .andExpect(jsonPath("$.tokenRequired").value(false));

        mockMvc.perform(post("/mcp")
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonRpc(4, "ping", Collections.<String, Object>emptyMap())))
            .andExpect(status().isOk());
    }

    @Test
    void waitExternalProxyResumeAndRichLedgerQueriesAcrossPresets() throws Exception {
        // 1. DISHONORED_FOR_RECOURSE preset -> verify recourse liability map & bill specimen & circulation graph
        Map<String, Object> dishonorArgs = new LinkedHashMap<String, Object>();
        dishonorArgs.put("presetCode", "DISHONORED_FOR_RECOURSE");
        dishonorArgs.put("amount", 120000);
        dishonorArgs.put("externalPolicy", "INTERNAL_ONLY");
        JsonNode dishonorRes = invokeRestTool("cpes_create_scenario_bill", dishonorArgs, "AI_REST");
        assertThat(dishonorRes.path("ok").asBoolean()).isTrue();
        String dishonorPkg = dishonorRes.path("data").path("run").path("packageNo").asText();
        long dishonorBillId = dishonorRes.path("data").path("run").path("rootBillId").asLong();

        JsonNode mapRes = invokeRestTool(
            "cpes_get_recourse_liability_map",
            Collections.<String, Object>singletonMap("billId", dishonorBillId),
            "AI_REST"
        );
        assertThat(mapRes.path("ok").asBoolean()).isTrue();
        assertThat(mapRes.path("data").path("summary").path("billId").asLong()).isEqualTo(dishonorBillId);
        assertThat(mapRes.path("data").path("shields").isArray()).isTrue();
        assertThat(mapRes.path("data").path("shields").size()).isGreaterThan(0);

        // 2. DISCOUNT_BUYOUT_DONE preset -> verify cpes_query_discounts sees the real discount record and detail
        Map<String, Object> discArgs = new LinkedHashMap<String, Object>();
        discArgs.put("presetCode", "DISCOUNT_BUYOUT_DONE");
        discArgs.put("amount", 60000);
        discArgs.put("externalPolicy", "INTERNAL_ONLY");
        JsonNode discCreated = invokeRestTool("cpes_create_scenario_bill", discArgs, "AI_REST");
        assertThat(discCreated.path("ok").asBoolean()).isTrue();
        String discPkg = discCreated.path("data").path("run").path("packageNo").asText();

        JsonNode discLedger = invokeRestTool(
            "cpes_query_discounts",
            Collections.<String, Object>singletonMap("packageNo", discPkg),
            "AI_REST"
        );
        assertThat(discLedger.path("ok").asBoolean()).isTrue();
        assertThat(discLedger.path("data").path("total").asInt()).isGreaterThanOrEqualTo(1);
        long discountId = discLedger.path("data").path("items").get(0).path("id").asLong();

        JsonNode discDetail = invokeRestTool(
            "cpes_query_discounts",
            Collections.<String, Object>singletonMap("discountId", discountId),
            "AI_REST"
        );
        assertThat(discDetail.path("ok").asBoolean()).isTrue();

        // 3. Query subjects -> enterpriseId detail
        JsonNode entsRes = invokeRestTool(
            "cpes_query_subjects",
            Collections.<String, Object>singletonMap("scope", "enterprises"),
            "AI_REST"
        );
        assertThat(entsRes.path("ok").asBoolean()).isTrue();
        assertThat(entsRes.path("data").path("enterprises").size()).isGreaterThan(0);
        long firstEntId = entsRes.path("data").path("enterprises").get(0).path("id").asLong();

        JsonNode entDetail = invokeRestTool(
            "cpes_query_subjects",
            Collections.<String, Object>singletonMap("enterpriseId", firstEntId),
            "AI_REST"
        );
        assertThat(entDetail.path("ok").asBoolean()).isTrue();
        assertThat(entDetail.path("data").path("enterprise").path("id").asLong()).isEqualTo(firstEntId);

        // 4. Discover a real external channel via cpes_check_channel_readiness -> INTERNAL_BUILD_HANDOFF + STOP_BEFORE_LAST_SIGN -> resume with proxy
        JsonNode readyRes = invokeRestTool("cpes_check_channel_readiness", Collections.<String, Object>emptyMap(), "AI_CLI");
        assertThat(readyRes.path("ok").asBoolean()).isTrue();
        JsonNode extChannels = readyRes.path("data").path("channels");
        if (extChannels.isArray() && extChannels.size() > 0) {
            String extChannel = extChannels.get(0).path("channelCode").asText();
            Map<String, Object> waitArgs = new LinkedHashMap<String, Object>();
            waitArgs.put("presetCode", "SPLIT_MULTI_ENDORSE");
            waitArgs.put("amount", 90000);
            waitArgs.put("externalPolicy", "INTERNAL_BUILD_HANDOFF");
            waitArgs.put("externalSyncMode", "STOP_BEFORE_LAST_SIGN");
            waitArgs.put("targetChannelCode", extChannel);
            JsonNode waitRes = invokeRestTool("cpes_create_scenario_bill", waitArgs, "AI_CLI");
            assertThat(waitRes.path("ok").asBoolean()).isTrue();
            long waitRunId = waitRes.path("data").path("run").path("id").asLong();
            String waitStatus = waitRes.path("data").path("run").path("runStatus").asText();
            if ("WAITING_EXTERNAL".equals(waitStatus)) {
                JsonNode resumed = invokeRestTool(
                    "cpes_resume_scenario_with_proxy",
                    Collections.<String, Object>singletonMap("runId", waitRunId),
                    "AI_CLI"
                );
                assertThat(resumed.path("ok").asBoolean()).isTrue();
                assertThat(resumed.path("data").path("run").path("runStatus").asText()).isEqualTo("COMPLETED");
            }
        }

        // 5. Verify audit filtering by channelType + toolName + keyword
        mockMvc.perform(get("/api/ai/audit")
                .param("toolName", "cpes_query_discounts")
                .param("resultStatus", "SUCCESS"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.total").value(org.hamcrest.Matchers.greaterThanOrEqualTo(2)));

        assertThat(dishonorPkg).hasSize(30);
    }

    @Test
    void extended21ReadAndControlledWriteToolsEndToEnd() throws Exception {
        // Seed a bill and message for conversation & time-warp queries
        Map<String, Object> createArgs = new LinkedHashMap<String, Object>();
        createArgs.put("presetCode", "READY_SPLITTABLE_BILL");
        createArgs.put("amount", 70000);
        createArgs.put("externalPolicy", "INTERNAL_ONLY");
        JsonNode created = invokeRestTool("cpes_create_scenario_bill", createArgs, "AI_REST");
        String pkg = created.path("data").path("run").path("packageNo").asText();
        JsonNode msgs = invokeRestTool("cpes_query_messages", Collections.<String, Object>singletonMap("packageNo", pkg), "AI_REST");
        long msgId = msgs.path("data").path("items").get(0).path("id").asLong();

        // All 15 newly added READ tools
        assertThat(invokeRestTool("cpes_query_channel_sessions", Collections.<String, Object>emptyMap(), "AI_REST").path("ok").asBoolean()).isTrue();
        assertThat(invokeRestTool("cpes_query_channel_sessions", Collections.<String, Object>singletonMap("channelCode", "100596"), "AI_REST").path("ok").asBoolean()).isTrue();

        Map<String, Object> eligArgs = new LinkedHashMap<String, Object>();
        eligArgs.put("channelCode", "100596");
        eligArgs.put("identifier", "NON_EXISTENT_ENT");
        JsonNode eligRes = invokeRestTool("cpes_check_entity_eligibility", eligArgs, "AI_REST");
        assertThat(eligRes.path("ok").asBoolean()).isTrue();
        assertThat(eligRes.path("data").path("eligible").asBoolean()).isFalse();

        assertThat(invokeRestTool("cpes_query_subject_events", Collections.<String, Object>singletonMap("size", 10), "AI_REST").path("ok").asBoolean()).isTrue();
        assertThat(invokeRestTool("cpes_query_message_conversation", Collections.<String, Object>singletonMap("messageId", msgId), "AI_REST").path("ok").asBoolean()).isTrue();
        assertThat(invokeRestTool("cpes_query_protocol_failure_attempts", Collections.<String, Object>singletonMap("limit", 10), "AI_REST").path("ok").asBoolean()).isTrue();

        Map<String, Object> pkmArgs = new LinkedHashMap<String, Object>();
        pkmArgs.put("memberId", "100596");
        pkmArgs.put("keyType", "CHANNEL");
        assertThat(invokeRestTool("cpes_query_pkm_key_history", pkmArgs, "AI_REST").path("ok").asBoolean()).isTrue();

        assertThat(invokeRestTool("cpes_query_public_control_details", Collections.<String, Object>singletonMap("scope", "all"), "AI_REST").path("ok").asBoolean()).isTrue();
        assertThat(invokeRestTool("cpes_query_trade_eligible_bills", Collections.<String, Object>singletonMap("limit", 20), "AI_REST").path("ok").asBoolean()).isTrue();
        assertThat(invokeRestTool("cpes_query_rediscount_quota_summary", Collections.<String, Object>singletonMap("branchCode", "000023129"), "AI_REST").path("ok").asBoolean()).isTrue();
        assertThat(invokeRestTool("cpes_query_time_warp_eligible_bills", Collections.<String, Object>singletonMap("limit", 20), "AI_REST").path("ok").asBoolean()).isTrue();
        assertThat(invokeRestTool("cpes_query_scenario_rules", Collections.<String, Object>emptyMap(), "AI_REST").path("ok").asBoolean()).isTrue();
        assertThat(invokeRestTool("cpes_query_downlink_endpoints", Collections.<String, Object>singletonMap("probe", false), "AI_REST").path("ok").asBoolean()).isTrue();
        assertThat(invokeRestTool("cpes_query_reconciliation_and_file_meta", Collections.<String, Object>emptyMap(), "AI_REST").path("ok").asBoolean()).isTrue();

        JsonNode sysCfg = invokeRestTool("cpes_query_system_config_and_runtime", Collections.<String, Object>singletonMap("includeCommandCenter", true), "AI_REST");
        assertThat(sysCfg.path("ok").asBoolean()).isTrue();
        assertThat(sysCfg.path("data").has("inboundValidationAndGates")).isTrue();
        assertThat(sysCfg.path("data").has("database")).isTrue();
        assertThat(sysCfg.path("data").has("commandCenterSnapshot")).isTrue();

        // Day-end run detail not found -> clean 400 error with audit
        mockMvc.perform(post("/api/ai/tools/cpes_query_day_end_run_detail")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"runId\":999999}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errorCode").value("DAY_END_RUN_NOT_FOUND"));

        // Controlled write: CCM.008 free-format collaboration message to Exchange 000000
        Map<String, Object> ccm008Args = new LinkedHashMap<String, Object>();
        ccm008Args.put("type", "CCM008");
        ccm008Args.put("senderChannelCode", "100596");
        ccm008Args.put("receiverChannelCode", "000000");
        ccm008Args.put("content", "AI 方案B 自由格式协同通信集成测试");
        JsonNode ccmRes = invokeRestTool("cpes_send_ccm_collab_message", ccm008Args, "AI_REST");
        assertThat(ccmRes.path("ok").asBoolean()).isTrue();

        // Controlled write: trigger SM2-signed sample downlink -> manage created Outbox task (CANCEL)
        JsonNode readyRes = invokeRestTool("cpes_check_channel_readiness", Collections.<String, Object>emptyMap(), "AI_REST");
        JsonNode extChannels = readyRes.path("data").path("channels");
        if (extChannels.isArray() && extChannels.size() > 0) {
            String extCh = extChannels.get(0).path("channelCode").asText();
            downlinkEndpointPolicy.putChannelEndpoint(extCh, "http://127.0.0.1:19999/ai-test-downlink");
            try {
                Map<String, Object> sampleDlArgs = new LinkedHashMap<String, Object>();
                sampleDlArgs.put("messageCode", "CIM.018.001");
                sampleDlArgs.put("targetChannelCode", extCh);
                sampleDlArgs.put("packageNo", pkg);
                JsonNode sampleDl = invokeRestTool("cpes_trigger_sample_downlink", sampleDlArgs, "AI_REST");
                assertThat(sampleDl.path("ok").asBoolean()).isTrue();
                long outboxId = sampleDl.path("data").path("outboxId").asLong();
                if (outboxId > 0) {
                    Map<String, Object> cancelDl = new LinkedHashMap<String, Object>();
                    cancelDl.put("outboxId", outboxId);
                    cancelDl.put("action", "CANCEL");
                    cancelDl.put("reason", "AI 集成测试取消样例下行");
                    JsonNode canceled = invokeRestTool("cpes_manage_downlink_task", cancelDl, "AI_REST");
                    assertThat(canceled.path("ok").asBoolean()).isTrue();
                }
            } finally {
                downlinkEndpointPolicy.removeChannelEndpoint(extCh);
            }
        }
    }

    @Test
    void p0AndP1WorkstationOnboardingSubjectsTradeAndRawInboundEndToEnd() throws Exception {
        // 1. P0: Workstation card full CRUD (CREATE -> UPDATE -> LIST -> claim & unclaim -> pattern rule CRUD -> DELETE)
        Map<String, Object> wsCreate = new LinkedHashMap<String, Object>();
        wsCreate.put("action", "CREATE");
        wsCreate.put("devName", "MCP联调工作站A");
        wsCreate.put("bindCurrentClientIp", true);
        wsCreate.put("channelCode", "*");
        wsCreate.put("callbackUrl", "http://127.0.0.1:18901/dev-a/downlink");
        wsCreate.put("lineageEnabled", true);
        wsCreate.put("remark", "MCP P0 工作站名片绑定测试");
        JsonNode createdWs = invokeRestTool("cpes_manage_workstation", wsCreate, "MCP_HTTP");
        assertThat(createdWs.path("ok").asBoolean()).isTrue();
        long wsId = createdWs.path("data").path("workstation").path("id").asLong();
        assertThat(wsId).isPositive();
        assertThat(createdWs.path("data").path("workstation").path("devName").asText()).isEqualTo("MCP联调工作站A");

        Map<String, Object> wsUpdate = new LinkedHashMap<String, Object>();
        wsUpdate.put("action", "UPDATE");
        wsUpdate.put("workstationId", wsId);
        wsUpdate.put("devName", "MCP联调工作站A-已更新");
        wsUpdate.put("workstationIp", "10.99.88.77");
        wsUpdate.put("channelCode", "*");
        wsUpdate.put("callbackUrl", "http://127.0.0.1:18902/dev-a/downlink");
        wsUpdate.put("lineageEnabled", true);
        JsonNode updatedWs = invokeRestTool("cpes_manage_workstation", wsUpdate, "MCP_HTTP");
        assertThat(updatedWs.path("ok").asBoolean()).isTrue();
        assertThat(updatedWs.path("data").path("workstation").path("callbackUrl").asText())
            .isEqualTo("http://127.0.0.1:18902/dev-a/downlink");

        // Claim a bill package to this workstation -> list claims by package -> delete claim rule
        String samplePkg = "610020260000000000000000009988";
        Map<String, Object> claimArgs = new LinkedHashMap<String, Object>();
        claimArgs.put("action", "CLAIM");
        claimArgs.put("packageNo", samplePkg);
        claimArgs.put("workstationId", wsId);
        JsonNode claimRes = invokeRestTool("cpes_workstation_claim_bill", claimArgs, "MCP_HTTP");
        assertThat(claimRes.path("ok").asBoolean()).isTrue();
        long claimRuleId = claimRes.path("data").path("claim").path("id").asLong();

        Map<String, Object> listClaims = new LinkedHashMap<String, Object>();
        listClaims.put("action", "LIST_CLAIMS_BY_PACKAGE");
        listClaims.put("packageNo", samplePkg);
        JsonNode claimsByPkg = invokeRestTool("cpes_manage_smart_routing_rules", listClaims, "MCP_HTTP");
        assertThat(claimsByPkg.path("ok").asBoolean()).isTrue();
        assertThat(claimsByPkg.path("data").path("claims").size()).isEqualTo(1);

        Map<String, Object> unclaimArgs = new LinkedHashMap<String, Object>();
        unclaimArgs.put("action", "DELETE_RULE");
        unclaimArgs.put("ruleId", claimRuleId);
        assertThat(invokeRestTool("cpes_manage_smart_routing_rules", unclaimArgs, "MCP_HTTP").path("ok").asBoolean()).isTrue();
        assertThat(invokeRestTool("cpes_manage_smart_routing_rules", listClaims, "MCP_HTTP")
            .path("data").path("claims").size()).isEqualTo(0);

        // Pattern rule CREATE -> UPDATE -> TOGGLE -> DELETE
        Map<String, Object> createRule = new LinkedHashMap<String, Object>();
        createRule.put("action", "CREATE_PATTERN_RULE");
        createRule.put("channelCode", "*");
        createRule.put("messageCodePattern", "CIM.004.*");
        createRule.put("workstationId", wsId);
        createRule.put("priority", 50);
        JsonNode createdRule = invokeRestTool("cpes_manage_smart_routing_rules", createRule, "MCP_HTTP");
        assertThat(createdRule.path("ok").asBoolean()).isTrue();
        long patternRuleId = createdRule.path("data").path("rule").path("id").asLong();

        Map<String, Object> updateRule = new LinkedHashMap<String, Object>();
        updateRule.put("action", "UPDATE_PATTERN_RULE");
        updateRule.put("ruleId", patternRuleId);
        updateRule.put("channelCode", "*");
        updateRule.put("messageCodePattern", "CIM.004.*,CAS.001.*");
        updateRule.put("workstationId", wsId);
        updateRule.put("priority", 30);
        assertThat(invokeRestTool("cpes_manage_smart_routing_rules", updateRule, "MCP_HTTP").path("ok").asBoolean()).isTrue();

        Map<String, Object> toggleRule = new LinkedHashMap<String, Object>();
        toggleRule.put("action", "TOGGLE_RULE");
        toggleRule.put("ruleId", patternRuleId);
        toggleRule.put("enabled", false);
        JsonNode toggled = invokeRestTool("cpes_manage_smart_routing_rules", toggleRule, "MCP_HTTP");
        assertThat(toggled.path("ok").asBoolean()).isTrue();
        assertThat(toggled.path("data").path("rule").path("enabled").asInt()).isEqualTo(0);

        Map<String, Object> deletePatternRule = new LinkedHashMap<String, Object>();
        deletePatternRule.put("action", "DELETE_RULE");
        deletePatternRule.put("ruleId", patternRuleId);
        assertThat(invokeRestTool("cpes_manage_smart_routing_rules", deletePatternRule, "MCP_HTTP").path("ok").asBoolean()).isTrue();

        Map<String, Object> wsDelete = new LinkedHashMap<String, Object>();
        wsDelete.put("action", "DELETE");
        wsDelete.put("workstationId", wsId);
        JsonNode deletedWs = invokeRestTool("cpes_manage_workstation", wsDelete, "MCP_HTTP");
        assertThat(deletedWs.path("ok").asBoolean()).isTrue();
        assertThat(deletedWs.path("data").path("deletedWorkstationId").asLong()).isEqualTo(wsId);

        // 2. P0: Rediscount credit/relation notice actions via cpes_trade_and_rediscount_action
        Map<String, Object> creditNoticePayload = new LinkedHashMap<String, Object>();
        creditNoticePayload.put("branchCode", "000023129");
        creditNoticePayload.put("targetChannelCode", "100596");
        creditNoticePayload.put("authType", "2");
        creditNoticePayload.put("authAmount", "5000000.00");
        creditNoticePayload.put("isValid", "1");
        Map<String, Object> creditAction = new LinkedHashMap<String, Object>();
        creditAction.put("action", "REDISCOUNT_CREDIT_NOTICE");
        creditAction.put("payload", creditNoticePayload);
        assertThat(invokeRestTool("cpes_trade_and_rediscount_action", creditAction, "MCP_HTTP").path("ok").asBoolean()).isTrue();

        // 3. P1: Channel 3-stage security onboarding + hard-deny guardrails
        Map<String, Object> certArgs = new LinkedHashMap<String, Object>();
        certArgs.put("action", "ANNOUNCE_CERT");
        certArgs.put("channelCode", "100596");
        certArgs.put("changeType", "CC00");
        assertThat(invokeRestTool("cpes_channel_security_onboarding", certArgs, "MCP_HTTP").path("ok").asBoolean()).isTrue();

        Map<String, Object> loginArgs = new LinkedHashMap<String, Object>();
        loginArgs.put("action", "LOGIN");
        loginArgs.put("channelCode", "100596");
        assertThat(invokeRestTool("cpes_channel_security_onboarding", loginArgs, "MCP_HTTP").path("ok").asBoolean()).isTrue();

        Map<String, Object> pkmRegArgs = new LinkedHashMap<String, Object>();
        pkmRegArgs.put("action", "PKM_REGISTER");
        pkmRegArgs.put("channelCode", "100596");
        assertThat(invokeRestTool("cpes_channel_security_onboarding", pkmRegArgs, "MCP_HTTP").path("ok").asBoolean()).isTrue();

        Map<String, Object> pkm004Args = new LinkedHashMap<String, Object>();
        pkm004Args.put("action", "PKM_004_SINGLE");
        pkm004Args.put("channelCode", "100596");
        assertThat(invokeRestTool("cpes_channel_security_onboarding", pkm004Args, "MCP_HTTP").path("ok").asBoolean()).isTrue();

        Map<String, Object> ccmSingleArgs = new LinkedHashMap<String, Object>();
        ccmSingleArgs.put("action", "SEND_CCM_SINGLE");
        ccmSingleArgs.put("channelCode", "100596");
        ccmSingleArgs.put("messageCode", "CCM.013.002");
        assertThat(invokeRestTool("cpes_channel_security_onboarding", ccmSingleArgs, "MCP_HTTP").path("ok").asBoolean()).isTrue();

        // Guardrails: CCM.007 / CCM.014 / broadcast 999999 must be 403 FORBIDDEN
        Map<String, Object> forbiddenCcm007 = new LinkedHashMap<String, Object>();
        forbiddenCcm007.put("action", "SEND_CCM_SINGLE");
        forbiddenCcm007.put("channelCode", "100596");
        forbiddenCcm007.put("messageCode", "CCM.007.002");
        mockMvc.perform(post("/api/ai/tools/cpes_channel_security_onboarding")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(forbiddenCcm007)))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.errorCode").value("AI_CCM_FORBIDDEN"));

        Map<String, Object> forbiddenBroadcast = new LinkedHashMap<String, Object>();
        forbiddenBroadcast.put("action", "LOGIN");
        forbiddenBroadcast.put("channelCode", "999999");
        mockMvc.perform(post("/api/ai/tools/cpes_channel_security_onboarding")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(forbiddenBroadcast)))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.errorCode").value("AI_BROADCAST_FORBIDDEN"));

        // 4. P1: Business subjects reporting & notification targets
        JsonNode targetsRes = invokeRestTool(
            "cpes_manage_business_subjects",
            Collections.<String, Object>singletonMap("action", "LIST_NOTIFICATION_TARGETS"),
            "MCP_HTTP"
        );
        assertThat(targetsRes.path("ok").asBoolean()).isTrue();
        assertThat(targetsRes.path("data").path("targets").isArray()).isTrue();

        Map<String, Object> mem006Payload = new LinkedHashMap<String, Object>();
        mem006Payload.put("channelCode", "100596");
        mem006Payload.put("participantCode", "000023129");
        mem006Payload.put("contactName", "AI联调联系人");
        mem006Payload.put("contactPhone", "021-88886666");
        Map<String, Object> mem006Args = new LinkedHashMap<String, Object>();
        mem006Args.put("action", "SUBMIT_MEM006");
        mem006Args.put("payload", mem006Payload);
        assertThat(invokeRestTool("cpes_manage_business_subjects", mem006Args, "MCP_HTTP").path("ok").asBoolean()).isTrue();

        // 5. P1: Raw inbound submission via cpes_send_raw_inbound (invalid header -> exact HEADER_TOO_SHORT; valid pure XML with autoWrapHeader -> 200)
        Map<String, Object> badRaw = new LinkedHashMap<String, Object>();
        badRaw.put("payload", "SHORT_PAYLOAD");
        mockMvc.perform(post("/api/ai/tools/cpes_send_raw_inbound")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(badRaw)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errorCode").value("HEADER_TOO_SHORT"));

        String bizDateStr = businessDateProvider.currentDate().toString().replace("-", "");
        String rawMsgId = "100596" + bizDateStr + "000000000" + "9000000001";
        String ccm005Xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
            + "<Document>"
            + "<MainBody>"
            + "<MsgId><Id>" + rawMsgId + "</Id><CreDtTm>" + businessDateProvider.currentDate() + "T10:00:00</CreDtTm></MsgId>"
            + "<ActnTp><TpMk>TM00</TpMk></ActnTp>"
            + "</MainBody>"
            + "<PtcptSgntr>AI_RAW_TEST_SIGNATURE</PtcptSgntr>"
            + "</Document>";
        Map<String, Object> goodRaw = new LinkedHashMap<String, Object>();
        goodRaw.put("payload", ccm005Xml);
        goodRaw.put("autoWrapHeader", true);
        goodRaw.put("messageCode", "CCM.005.002");
        JsonNode rawRes = invokeRestTool("cpes_send_raw_inbound", goodRaw, "MCP_HTTP");
        assertThat(rawRes.path("ok").asBoolean()).isTrue();
        assertThat(rawRes.path("data").path("httpStatus").asInt()).isEqualTo(200);
        assertThat(rawRes.path("data").path("wrappedHeader").asBoolean()).isTrue();
    }

    @Test
    void protocolSchemaInspectionAndRulesKnowledgeBaseEndToEnd() throws Exception {
        // 1. cpes_protocol_assistant mode=SCHEMA (full XSD tree + optional/choice/facets + rawXsd)
        Map<String, Object> schemaArgs = new LinkedHashMap<String, Object>();
        schemaArgs.put("mode", "SCHEMA");
        schemaArgs.put("messageCode", "nes006");
        schemaArgs.put("direction", "U");
        schemaArgs.put("includeRawXsd", true);
        JsonNode schemaRes = invokeRestTool("cpes_protocol_assistant", schemaArgs, "MCP_HTTP");
        assertThat(schemaRes.path("ok").asBoolean()).isTrue();
        assertThat(schemaRes.path("data").path("messageCode").asText()).isEqualTo("NES.006.001");
        assertThat(schemaRes.path("data").path("totalNodeCount").asInt()).isGreaterThan(10);
        assertThat(schemaRes.path("data").path("optionalLeafCount").asInt()).isGreaterThan(0);
        assertThat(schemaRes.path("data").path("rawXsd").asText()).contains("xs:schema");

        // Verify corrected dictionary catalog (NES.014=撤票申请, NES.016=主动付款申请, MEM.007 present)
        Map<String, Object> dictArgs = new LinkedHashMap<String, Object>();
        dictArgs.put("mode", "DICTIONARY");
        dictArgs.put("keyword", "NES.014");
        JsonNode dictNes014 = invokeRestTool("cpes_protocol_assistant", dictArgs, "MCP_HTTP");
        assertThat(dictNes014.path("ok").asBoolean()).isTrue();
        assertThat(dictNes014.path("data").toString()).contains("撤票申请");

        // 2. cpes_query_rules_and_flows across all 7 topics + filters
        JsonNode overview = invokeRestTool(
            "cpes_query_rules_and_flows",
            Collections.<String, Object>singletonMap("topic", "OVERVIEW"),
            "MCP_HTTP"
        );
        assertThat(overview.path("ok").asBoolean()).isTrue();
        assertThat(overview.path("data").path("counts").path("notificationScenariosTotal").asInt()).isEqualTo(27);
        assertThat(overview.path("data").path("counts").path("errorCodes").asInt()).isGreaterThanOrEqualTo(40);

        JsonNode protoSpec = invokeRestTool(
            "cpes_query_rules_and_flows",
            Collections.<String, Object>singletonMap("topic", "PROTOCOL_SPEC"),
            "MCP_HTTP"
        );
        assertThat(protoSpec.path("ok").asBoolean()).isTrue();
        assertThat(protoSpec.path("data").path("protocolSpec").path("transportHeader191B").path("fields").size()).isEqualTo(20);

        Map<String, Object> smArgs = new LinkedHashMap<String, Object>();
        smArgs.put("topic", "STATE_MACHINE");
        smArgs.put("domain", "NES");
        smArgs.put("keyword", "背书");
        JsonNode smRes = invokeRestTool("cpes_query_rules_and_flows", smArgs, "MCP_HTTP");
        assertThat(smRes.path("ok").asBoolean()).isTrue();
        assertThat(smRes.path("data").path("transitionCount").asInt()).isGreaterThanOrEqualTo(1);
        assertThat(smRes.path("data").path("splitRetentionRules").size()).isGreaterThanOrEqualTo(2);

        Map<String, Object> flowArgs = new LinkedHashMap<String, Object>();
        flowArgs.put("topic", "BUSINESS_FLOWS");
        flowArgs.put("domain", "CES_TRADE");
        JsonNode flowRes = invokeRestTool("cpes_query_rules_and_flows", flowArgs, "MCP_HTTP");
        assertThat(flowRes.path("ok").asBoolean()).isTrue();
        assertThat(flowRes.path("data").path("total").asInt()).isGreaterThanOrEqualTo(2);

        Map<String, Object> valArgs = new LinkedHashMap<String, Object>();
        valArgs.put("topic", "VALIDATION_RULES");
        valArgs.put("domain", "TRADE_AND_REPO");
        JsonNode valRes = invokeRestTool("cpes_query_rules_and_flows", valArgs, "MCP_HTTP");
        assertThat(valRes.path("ok").asBoolean()).isTrue();
        assertThat(valRes.path("data").toString()).contains("SetAmt = BuyAmt - PayInt");

        JsonNode notifRes = invokeRestTool(
            "cpes_query_rules_and_flows",
            Collections.<String, Object>singletonMap("topic", "NOTIFICATION_SCENARIOS"),
            "MCP_HTTP"
        );
        assertThat(notifRes.path("ok").asBoolean()).isTrue();
        assertThat(notifRes.path("data").path("total").asInt()).isEqualTo(27);
        assertThat(notifRes.path("data").path("triggeredCount").asInt()).isEqualTo(16);
        assertThat(notifRes.path("data").path("capabilityCount").asInt()).isEqualTo(11);

        Map<String, Object> errArgs = new LinkedHashMap<String, Object>();
        errArgs.put("topic", "ERROR_CODES");
        errArgs.put("keyword", "DVP_ON_HOLIDAY");
        JsonNode errRes = invokeRestTool("cpes_query_rules_and_flows", errArgs, "MCP_HTTP");
        assertThat(errRes.path("ok").asBoolean()).isTrue();
        assertThat(errRes.path("data").path("total").asInt()).isEqualTo(1);
    }

    @Test
    void fullTextKnowledgeBaseAppendix2AndMcpResourcesPromptsEndToEnd() throws Exception {
        // 1. cpes_kb_read_section LIST_DOCS -> OUTLINE -> READ
        Map<String, Object> listCore = new LinkedHashMap<String, Object>();
        listCore.put("mode", "LIST_DOCS");
        listCore.put("category", "CORE");
        JsonNode coreDocs = invokeRestTool("cpes_kb_read_section", listCore, "MCP_HTTP");
        assertThat(coreDocs.path("ok").asBoolean()).isTrue();
        assertThat(coreDocs.path("data").path("total").asInt()).isGreaterThanOrEqualTo(30);
        assertThat(coreDocs.path("data").path("totalIndexedDocs").asInt()).isGreaterThanOrEqualTo(300);

        Map<String, Object> outlineArgs = new LinkedHashMap<String, Object>();
        outlineArgs.put("mode", "OUTLINE");
        outlineArgs.put("docId", "spec/trade");
        JsonNode outlineRes = invokeRestTool("cpes_kb_read_section", outlineArgs, "MCP_HTTP");
        assertThat(outlineRes.path("ok").asBoolean()).isTrue();
        assertThat(outlineRes.path("data").path("sectionCount").asInt()).isGreaterThan(5);

        Map<String, Object> readArgs = new LinkedHashMap<String, Object>();
        readArgs.put("mode", "READ");
        readArgs.put("docId", "spec/trade");
        readArgs.put("sectionIndex", 0);
        readArgs.put("maxChars", 4000);
        JsonNode readRes = invokeRestTool("cpes_kb_read_section", readArgs, "MCP_HTTP");
        assertThat(readRes.path("ok").asBoolean()).isTrue();
        assertThat(readRes.path("data").path("content").asText()).isNotEmpty();

        // 2. cpes_kb_search full-text multi-term search
        Map<String, Object> searchArgs = new LinkedHashMap<String, Object>();
        searchArgs.put("query", "质押式回购 结算金额");
        searchArgs.put("category", "CORE");
        searchArgs.put("limit", 8);
        JsonNode searchRes = invokeRestTool("cpes_kb_search", searchArgs, "MCP_HTTP");
        assertThat(searchRes.path("ok").asBoolean()).isTrue();
        assertThat(searchRes.path("data").path("totalMatches").asInt()).isGreaterThan(0);
        assertThat(searchRes.path("data").path("hits").get(0).path("resourceUri").asText()).startsWith("cpes://kb/");

        // 3. cpes_kb_lookup_appendix_code (categories + exact RE1021 + CDS00017)
        JsonNode catRes = invokeRestTool(
            "cpes_kb_lookup_appendix_code",
            Collections.<String, Object>singletonMap("listCategories", true),
            "MCP_HTTP"
        );
        assertThat(catRes.path("ok").asBoolean()).isTrue();
        assertThat(catRes.path("data").path("totalCategories").asInt()).isGreaterThanOrEqualTo(15);
        assertThat(catRes.path("data").path("totalCodeRows").asInt()).isGreaterThanOrEqualTo(500);

        JsonNode re1021 = invokeRestTool(
            "cpes_kb_lookup_appendix_code",
            Collections.<String, Object>singletonMap("code", "RE1021"),
            "MCP_HTTP"
        );
        assertThat(re1021.path("ok").asBoolean()).isTrue();
        assertThat(re1021.path("data").path("items").toString()).contains("质押式回购首期");

        JsonNode cds17 = invokeRestTool(
            "cpes_kb_lookup_appendix_code",
            Collections.<String, Object>singletonMap("categoryCode", "CDS00017"),
            "MCP_HTTP"
        );
        assertThat(cds17.path("ok").asBoolean()).isTrue();
        assertThat(cds17.path("data").path("totalMatched").asInt()).isGreaterThanOrEqualTo(15);

        // 4. Native MCP initialize capabilities + resources/list + resources/templates/list + resources/read
        MvcResult initRes = mockMvc.perform(post("/mcp")
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonRpc(100, "initialize", Collections.<String, Object>singletonMap("protocolVersion", "2025-03-26"))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.result.capabilities.tools").exists())
            .andExpect(jsonPath("$.result.capabilities.resources").exists())
            .andExpect(jsonPath("$.result.capabilities.prompts").exists())
            .andReturn();
        String sessionId = initRes.getResponse().getHeader("Mcp-Session-Id");

        mockMvc.perform(post("/mcp")
                .header("Mcp-Session-Id", sessionId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonRpc(101, "resources/list", Collections.<String, Object>emptyMap())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.result.resources[0].uri").value("cpes://live/environment"))
            .andExpect(jsonPath("$.result.resources.length()").value(org.hamcrest.Matchers.greaterThanOrEqualTo(30)));

        mockMvc.perform(post("/mcp")
                .header("Mcp-Session-Id", sessionId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonRpc(102, "resources/templates/list", Collections.<String, Object>emptyMap())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.result.resourceTemplates.length()").value(4));

        mockMvc.perform(post("/mcp")
                .header("Mcp-Session-Id", sessionId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonRpc(103, "resources/read", Collections.<String, Object>singletonMap("uri", "cpes://live/environment"))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.result.contents[0].mimeType").value("application/json"))
            .andExpect(jsonPath("$.result.contents[0].text").value(org.hamcrest.Matchers.containsString("businessDate")));

        mockMvc.perform(post("/mcp")
                .header("Mcp-Session-Id", sessionId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonRpc(104, "resources/read", Collections.<String, Object>singletonMap("uri", "cpes://kb/guide/knowledge-map"))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.result.contents[0].mimeType").value("text/markdown"));

        mockMvc.perform(post("/mcp")
                .header("Mcp-Session-Id", sessionId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonRpc(105, "resources/read", Collections.<String, Object>singletonMap("uri", "cpes://schema/up/NES.006.001"))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.result.contents[0].text").value(org.hamcrest.Matchers.containsString("xs:schema")));

        mockMvc.perform(post("/mcp")
                .header("Mcp-Session-Id", sessionId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonRpc(106, "resources/read", Collections.<String, Object>singletonMap("uri", "cpes://appendix2/CDS00019"))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.result.contents[0].text").value(org.hamcrest.Matchers.containsString("RE1021")));

        mockMvc.perform(post("/mcp")
                .header("Mcp-Session-Id", sessionId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonRpc(107, "resources/read", Collections.<String, Object>singletonMap("uri", "cpes://kb/does-not-exist"))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.error.code").value(-32002));

        // 5. Native MCP prompts/list + prompts/get
        mockMvc.perform(post("/mcp")
                .header("Mcp-Session-Id", sessionId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonRpc(108, "prompts/list", Collections.<String, Object>emptyMap())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.result.prompts.length()").value(12));

        Map<String, Object> promptGetParams = new LinkedHashMap<String, Object>();
        promptGetParams.put("name", "cpes_implement_message");
        Map<String, Object> promptArgs = new LinkedHashMap<String, Object>();
        promptArgs.put("messageCode", "CES.004.002");
        promptArgs.put("direction", "U");
        promptArgs.put("language", "Java");
        promptGetParams.put("arguments", promptArgs);
        mockMvc.perform(post("/mcp")
                .header("Mcp-Session-Id", sessionId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonRpc(109, "prompts/get", promptGetParams)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.result.messages[0].role").value("user"))
            .andExpect(jsonPath("$.result.messages[0].content.text").value(org.hamcrest.Matchers.containsString("CES.004.002")));

        // 6. Native MCP 许愿式造票 prompt + cpes_create_scenario_bill(wishText + dryRun + real batch)
        Map<String, Object> wishPromptParams = new LinkedHashMap<String, Object>();
        wishPromptParams.put("name", "cpes_wish_make_bills");
        wishPromptParams.put("arguments", Collections.<String, Object>singletonMap("wish", "出2张30万银票，背书2手，回头票，明日到期"));
        mockMvc.perform(post("/mcp")
                .header("Mcp-Session-Id", sessionId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonRpc(110, "prompts/get", wishPromptParams)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.result.messages[0].content.text").value(org.hamcrest.Matchers.containsString("cpes_create_scenario_bill")));

        Map<String, Object> dryWishArgs = new LinkedHashMap<String, Object>();
        dryWishArgs.put("wishText", "出2张30万银票，背书2手，回头票，明日到期");
        dryWishArgs.put("dryRun", true);
        JsonNode dryWishRes = callMcpTool(sessionId, 111, "cpes_create_scenario_bill", dryWishArgs);
        assertThat(dryWishRes.path("ok").asBoolean()).isTrue();
        assertThat(dryWishRes.path("data").path("dryRun").asBoolean()).isTrue();
        assertThat(dryWishRes.path("data").path("estimatedPackageCount").asInt()).isEqualTo(2);

        Map<String, Object> realWishArgs = new LinkedHashMap<String, Object>();
        realWishArgs.put("wishText", "出2张30万银票，背书2手，回头票，拆包2笔，明日到期");
        JsonNode realWishRes = callMcpTool(sessionId, 112, "cpes_create_scenario_bill", realWishArgs);
        assertThat(realWishRes.path("ok").asBoolean()).isTrue();
        assertThat(realWishRes.path("data").path("batchCount").asInt()).isEqualTo(2);
        assertThat(realWishRes.path("data").path("packageNos").size()).isEqualTo(2);
    }

    @Test
    void highRoiDevQaToolsProfilesResourcesPlaybookAndSkillBundleWorkEndToEnd() throws Exception {
        // 1. Profile-filtered MCP session: readonly blocks CONTROLLED_WRITE
        MvcResult roInit = mockMvc.perform(post("/mcp").param("profile", "readonly")
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonRpc(201, "initialize", Collections.<String, Object>emptyMap())))
            .andExpect(status().isOk())
            .andExpect(header().string("X-CPES-AI-Profile", "readonly"))
            .andExpect(jsonPath("$.result.serverInfo.profile").value("readonly"))
            .andReturn();
        String roSession = roInit.getResponse().getHeader("Mcp-Session-Id");

        mockMvc.perform(post("/mcp").header("Mcp-Session-Id", roSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonRpc(202, "tools/list", Collections.<String, Object>emptyMap())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.result.tools.length()").value(53));

        JsonNode roWriteDenied = callMcpTool(
            roSession, 203, "cpes_create_scenario_bill",
            Collections.<String, Object>singletonMap("presetCode", "READY_SPLITTABLE_BILL")
        );
        assertThat(roWriteDenied.path("ok").asBoolean()).isFalse();
        assertThat(roWriteDenied.path("errorCode").asText()).isEqualTo("AI_READONLY_PROFILE_DENIED");

        // 2. Profile-filtered dev OpenAPI & skill-bundle.zip
        MvcResult devOpenApi = mockMvc.perform(get("/api/ai/openapi.json").param("profile", "dev"))
            .andExpect(status().isOk())
            .andReturn();
        JsonNode devSpec = objectMapper.readTree(devOpenApi.getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertThat(devSpec.path("paths").size()).isLessThan(40);
        assertThat(devSpec.path("paths").has("/api/ai/tools/cpes_protocol_crypto_helper")).isTrue();
        assertThat(devSpec.path("paths").has("/api/ai/tools/cpes_diff_xml")).isTrue();

        MvcResult zipRes = mockMvc.perform(get("/api/ai/skill-bundle.zip").param("profile", "dev"))
            .andExpect(status().isOk())
            .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("cpes-ai-skill-dev.zip")))
            .andReturn();
        java.util.List<String> zipNames = new java.util.ArrayList<String>();
        try (java.util.zip.ZipInputStream zis = new java.util.zip.ZipInputStream(
            new java.io.ByteArrayInputStream(zipRes.getResponse().getContentAsByteArray()))) {
            java.util.zip.ZipEntry ze;
            while ((ze = zis.getNextEntry()) != null) {
                zipNames.add(ze.getName());
            }
        }
        assertThat(zipNames).contains(
            "cpes-bill-simulator-dev/SKILL.md",
            "cpes-bill-simulator-dev/scripts/cpes-ai.ps1",
            "cpes-bill-simulator-dev/scripts/cpes-ai.sh",
            "cpes-bill-simulator-dev/references/mcp-config.json",
            "cpes-bill-simulator-dev/references/sample-playbook.json"
        );

        // Check enhanced SKILL.md & Bash CLI token fix
        String skillMd = mockMvc.perform(get("/api/ai/skill.md"))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(skillMd).contains("意图 → 工具快速路由决策表").contains("实时账号与核心枚举速查卡片").contains("标准多步 SOP 实战配方");
        String shScript = mockMvc.perform(get("/api/ai/cli/cpes-ai.sh"))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(shScript).contains("run-playbook").contains("diff-xml").contains("AUTH_ARGS=(-H \"Authorization: Bearer $TOKEN\")");

        // 3. New MCP Live Resources & Rules Resource & Prompts
        mockMvc.perform(post("/mcp").header("Mcp-Session-Id", roSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonRpc(204, "resources/read", Collections.<String, Object>singletonMap("uri", "cpes://live/channels"))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.result.contents[0].text").value(org.hamcrest.Matchers.containsString("sessions")));

        mockMvc.perform(post("/mcp").header("Mcp-Session-Id", roSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonRpc(205, "resources/read", Collections.<String, Object>singletonMap("uri", "cpes://live/enterprises"))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.result.contents[0].text").value(org.hamcrest.Matchers.containsString("enterprises")));

        mockMvc.perform(post("/mcp").header("Mcp-Session-Id", roSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonRpc(206, "resources/read", Collections.<String, Object>singletonMap("uri", "cpes://live/pending-tasks"))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.result.contents[0].text").value(org.hamcrest.Matchers.containsString("pendingApprovals")));

        mockMvc.perform(post("/mcp").header("Mcp-Session-Id", roSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonRpc(207, "resources/read", Collections.<String, Object>singletonMap("uri", "cpes://rules/STATE_MACHINE"))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.result.contents[0].text").value(org.hamcrest.Matchers.containsString("transitions")));

        Map<String, Object> debugPrompt = new LinkedHashMap<String, Object>();
        debugPrompt.put("name", "cpes_downlink_callback_debug");
        debugPrompt.put("arguments", Collections.<String, Object>singletonMap("channelCode", "100001"));
        mockMvc.perform(post("/mcp").header("Mcp-Session-Id", roSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonRpc(208, "prompts/get", debugPrompt)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.result.messages[0].content.text").value(org.hamcrest.Matchers.containsString("cpes_query_downlink_endpoints")));

        // 4. cpes_calculate_cpes_formula (PLEDGED_REPO + SUBRANGE)
        Map<String, Object> repoCalcArgs = new LinkedHashMap<String, Object>();
        repoCalcArgs.put("formulaType", "PLEDGED_REPO");
        repoCalcArgs.put("buyAmount", 1000000);
        repoCalcArgs.put("annualRate", 0.036);
        repoCalcArgs.put("repoDays", 30);
        JsonNode repoCalc = invokeRestTool("cpes_calculate_cpes_formula", repoCalcArgs, "AI_REST");
        assertThat(repoCalc.path("ok").asBoolean()).isTrue();
        assertThat(repoCalc.path("data").path("payInterest").decimalValue()).isEqualByComparingTo("3000.00");
        assertThat(repoCalc.path("data").path("firstSettlementAmount").decimalValue()).isEqualByComparingTo("997000.00");
        assertThat(repoCalc.path("data").path("secondSettlementAmount").decimalValue()).isEqualByComparingTo("1000000.00");

        Map<String, Object> subCalcArgs = new LinkedHashMap<String, Object>();
        subCalcArgs.put("formulaType", "SUBRANGE");
        subCalcArgs.put("faceAmount", 100000);
        subCalcArgs.put("splitAmounts", Arrays.asList(30000, 20000));
        JsonNode subCalc = invokeRestTool("cpes_calculate_cpes_formula", subCalcArgs, "AI_REST");
        assertThat(subCalc.path("ok").asBoolean()).isTrue();
        assertThat(subCalc.path("data").path("slices").size()).isEqualTo(2);
        assertThat(subCalc.path("data").path("remainderAmount").decimalValue()).isEqualByComparingTo("50000.00");

        // 5. cpes_protocol_crypto_helper (GENERATE_IDS + ENCODE_HEADER + DECODE_HEADER + SIGN_PREVIEW + VERIFY_SIGNATURE)
        Map<String, Object> genArgs = new LinkedHashMap<String, Object>();
        genArgs.put("mode", "GENERATE_IDS");
        genArgs.put("senderChannelCode", "100596");
        genArgs.put("participantCode", "000000000");
        JsonNode genRes = invokeRestTool("cpes_protocol_crypto_helper", genArgs, "AI_REST");
        assertThat(genRes.path("ok").asBoolean()).isTrue();
        assertThat(genRes.path("data").path("generatedMsgId").asText()).hasSize(33);

        String sampleXml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody><MsgId><Id>"
            + genRes.path("data").path("generatedMsgId").asText()
            + "</Id></MsgId></MainBody></Document>";
        Map<String, Object> encArgs = new LinkedHashMap<String, Object>();
        encArgs.put("mode", "ENCODE_HEADER");
        encArgs.put("xml", sampleXml);
        encArgs.put("senderChannelCode", "100596");
        encArgs.put("messageCode", "CIM.024.001");
        JsonNode encRes = invokeRestTool("cpes_protocol_crypto_helper", encArgs, "AI_REST");
        assertThat(encRes.path("ok").asBoolean()).isTrue();
        String transportPayload = encRes.path("data").path("transportPayload").asText();

        Map<String, Object> decArgs = new LinkedHashMap<String, Object>();
        decArgs.put("mode", "DECODE_HEADER");
        decArgs.put("payload", transportPayload);
        JsonNode decRes = invokeRestTool("cpes_protocol_crypto_helper", decArgs, "AI_REST");
        assertThat(decRes.path("ok").asBoolean()).isTrue();
        assertThat(decRes.path("data").path("integrityOk").asBoolean()).isTrue();

        Map<String, Object> signArgs = new LinkedHashMap<String, Object>();
        signArgs.put("mode", "SIGN_PREVIEW");
        signArgs.put("xml", sampleXml);
        signArgs.put("signatureType", "CDES_NAKED");
        JsonNode signRes = invokeRestTool("cpes_protocol_crypto_helper", signArgs, "AI_REST");
        assertThat(signRes.path("ok").asBoolean()).isTrue();

        Map<String, Object> verArgs = new LinkedHashMap<String, Object>();
        verArgs.put("mode", "VERIFY_SIGNATURE");
        verArgs.put("xml", signRes.path("data").path("signedXml").asText());
        verArgs.put("signatureType", "CDES_NAKED");
        JsonNode verRes = invokeRestTool("cpes_protocol_crypto_helper", verArgs, "AI_REST");
        assertThat(verRes.path("ok").asBoolean()).isTrue();
        assertThat(verRes.path("data").path("valid").asBoolean()).isTrue();

        // 6. cpes_diff_xml (order difference + missing tag detection)
        Map<String, Object> diffArgs = new LinkedHashMap<String, Object>();
        diffArgs.put("leftXml", "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody><B>2</B><A>1</A></MainBody></Document>");
        diffArgs.put("rightXml", "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody><A>1</A><B>2</B><C>3</C></MainBody></Document>");
        JsonNode diffRes = invokeRestTool("cpes_diff_xml", diffArgs, "AI_REST");
        assertThat(diffRes.path("ok").asBoolean()).isTrue();
        assertThat(diffRes.path("data").path("identical").asBoolean()).isFalse();
        assertThat(diffRes.path("data").path("orderDifferenceCount").asInt()).isEqualTo(1);
        assertThat(diffRes.path("data").path("missingInLeftCount").asInt()).isEqualTo(1);

        // 7. cpes_run_playbook (nested variable resolution + saveAs + negative assert + finallySteps cleanup + wait_and_assert)
        Map<String, Object> pb = new LinkedHashMap<String, Object>();
        pb.put("name", "端到端回归剧本：造票+精简查票+等待断言+混沌兜底清理");
        List<Map<String, Object>> steps = new java.util.ArrayList<Map<String, Object>>();

        Map<String, Object> st1 = new LinkedHashMap<String, Object>();
        st1.put("label", "造票并提取变量");
        st1.put("tool", "cpes_create_scenario_bill");
        Map<String, Object> st1Args = new LinkedHashMap<String, Object>();
        st1Args.put("presetCode", "READY_SPLITTABLE_BILL");
        st1Args.put("amount", 100000);
        st1Args.put("externalPolicy", "INTERNAL_ONLY");
        st1.put("arguments", st1Args);
        st1.put("saveAs", Collections.singletonMap("myPkg", "data.run.packageNo"));
        steps.add(st1);

        Map<String, Object> st2 = new LinkedHashMap<String, Object>();
        st2.put("label", "精简模式查票并断言状态");
        st2.put("tool", "cpes_inspect_bill");
        Map<String, Object> st2Args = new LinkedHashMap<String, Object>();
        st2Args.put("packageNo", "{{myPkg}}");
        st2Args.put("compact", true);
        st2.put("arguments", st2Args);
        Map<String, Object> st2Assert = new LinkedHashMap<String, Object>();
        st2Assert.put("expectOk", true);
        st2Assert.put("expectFieldEquals", Collections.singletonMap("data.compact", "true"));
        st2.put("assert", st2Assert);
        steps.add(st2);

        Map<String, Object> st3 = new LinkedHashMap<String, Object>();
        st3.put("label", "等待断言票据已收票");
        st3.put("tool", "cpes_wait_and_assert");
        Map<String, Object> st3Args = new LinkedHashMap<String, Object>();
        st3Args.put("targetType", "BILL_STATE");
        st3Args.put("packageNo", "{{myPkg}}");
        st3Args.put("expectedBillStatus", "已收票");
        st3Args.put("timeoutSeconds", 2);
        st3.put("arguments", st3Args);
        Map<String, Object> st3Assert = new LinkedHashMap<String, Object>();
        st3Assert.put("expectOk", true);
        st3Assert.put("expectFieldEquals", Collections.singletonMap("data.matched", "true"));
        st3.put("assert", st3Assert);
        steps.add(st3);

        Map<String, Object> st4 = new LinkedHashMap<String, Object>();
        st4.put("label", "负向断言硬拦截红线工具");
        st4.put("tool", "switch_business_date_force");
        st4.put("arguments", Collections.<String, Object>emptyMap());
        Map<String, Object> st4Assert = new LinkedHashMap<String, Object>();
        st4Assert.put("expectOk", false);
        st4Assert.put("expectErrorCode", "AI_HARD_DENY");
        st4.put("assert", st4Assert);
        steps.add(st4);

        pb.put("steps", steps);
        Map<String, Object> finStep = new LinkedHashMap<String, Object>();
        finStep.put("label", "finally 清理现场");
        finStep.put("tool", "cpes_chaos_clear_rules");
        finStep.put("arguments", Collections.singletonMap("emergencyStopAll", true));
        pb.put("finallySteps", Collections.singletonList(finStep));

        JsonNode pbRes = invokeRestTool("cpes_run_playbook", pb, "AI_REST");
        assertThat(pbRes.path("ok").asBoolean()).isTrue();
        assertThat(pbRes.path("data").path("ok").asBoolean()).isTrue();
        assertThat(pbRes.path("data").path("executedSteps").asInt()).isEqualTo(4);
        assertThat(pbRes.path("data").path("finallySteps").size()).isEqualTo(1);
        assertThat(pbRes.path("data").path("contextVariables").path("myPkg").asText()).hasSize(30);

        // 8. Enhanced diagnose_trace includes pendingApprovals/queuedClearings/downlinkOutbox/channelGateStatus
        String createdPkg = pbRes.path("data").path("contextVariables").path("myPkg").asText();
        JsonNode diagRes = invokeRestTool("cpes_diagnose_trace", Collections.<String, Object>singletonMap("target", createdPkg), "AI_REST");
        assertThat(diagRes.path("ok").asBoolean()).isTrue();
        assertThat(diagRes.path("data").has("pendingApprovals")).isTrue();
        assertThat(diagRes.path("data").has("queuedClearings")).isTrue();
        assertThat(diagRes.path("data").has("downlinkOutbox")).isTrue();
        assertThat(diagRes.path("data").has("channelGateStatus")).isTrue();

        // 9. Enhanced inspect_bill compact mode + query_subjects new scopes + playbook preset dryRun
        Map<String, Object> compactArgs = new LinkedHashMap<String, Object>();
        compactArgs.put("packageNo", createdPkg);
        compactArgs.put("compact", true);
        compactArgs.put("includeActionHints", true);
        JsonNode compactInspect = invokeRestTool("cpes_inspect_bill", compactArgs, "AI_REST");
        assertThat(compactInspect.path("ok").asBoolean()).isTrue();
        assertThat(compactInspect.path("data").path("compact").asBoolean()).isTrue();
        assertThat(compactInspect.path("data").has("actionHints")).isTrue();

        Map<String, Object> amaArgs = new LinkedHashMap<String, Object>();
        amaArgs.put("scope", "activeManagementAccounts");
        amaArgs.put("limit", 10);
        JsonNode amaRes = invokeRestTool("cpes_query_subjects", amaArgs, "AI_REST");
        assertThat(amaRes.path("ok").asBoolean()).isTrue();
        assertThat(amaRes.path("data").has("activeManagementAccounts")).isTrue();

        Map<String, Object> cqArgs = new LinkedHashMap<String, Object>();
        cqArgs.put("scope", "creditQueries");
        cqArgs.put("limit", 10);
        JsonNode cqRes = invokeRestTool("cpes_query_subjects", cqArgs, "AI_REST");
        assertThat(cqRes.path("ok").asBoolean()).isTrue();
        assertThat(cqRes.path("data").has("creditQueries")).isTrue();

        Map<String, Object> presetDryRun = new LinkedHashMap<String, Object>();
        presetDryRun.put("presetName", "SPLIT_ENDORSE_TIMEWARP");
        presetDryRun.put("dryRun", true);
        JsonNode presetRes = invokeRestTool("cpes_run_playbook", presetDryRun, "AI_REST");
        assertThat(presetRes.path("ok").asBoolean()).isTrue();
        assertThat(presetRes.path("data").path("dryRun").asBoolean()).isTrue();
        assertThat(presetRes.path("data").path("valid").asBoolean()).isTrue();
        assertThat(presetRes.path("data").path("mainStepCount").asInt()).isEqualTo(3);

        // 10. ScenarioFactory new composable steps: PLEDGE -> PLEDGE_RELEASE -> FREEZE
        Map<String, Object> pledgeReleaseArgs = new LinkedHashMap<String, Object>();
        pledgeReleaseArgs.put("billType", "AC01");
        pledgeReleaseArgs.put("amount", 100000);
        pledgeReleaseArgs.put("externalPolicy", "INTERNAL_ONLY");
        pledgeReleaseArgs.put("steps", Arrays.asList(
            Collections.<String, Object>singletonMap("stepType", "PLEDGE"),
            Collections.<String, Object>singletonMap("stepType", "PLEDGE_RELEASE"),
            Collections.<String, Object>singletonMap("stepType", "FREEZE")
        ));
        JsonNode prRes = invokeRestTool("cpes_create_scenario_bill", pledgeReleaseArgs, "AI_REST");
        assertThat(prRes.path("ok").asBoolean()).isTrue();
        String prPkg = prRes.path("data").path("run").path("packageNo").asText();
        assertThat(prPkg).hasSize(30);
        JsonNode prInspect = invokeRestTool("cpes_inspect_bill", Collections.<String, Object>singletonMap("packageNo", prPkg), "AI_REST");
        assertThat(prInspect.path("ok").asBoolean()).isTrue();
        assertThat(prInspect.path("data").path("bill").path("frozenFlag").asInt()).isEqualTo(1);
    }

    @Test
    void mcpLoadTestToolsResourcePromptAndReadonlyGuardWorkEndToEnd() throws Exception {
        // 1. qa profile exposes all 4 load-test tools
        MvcResult qaInit = mockMvc.perform(post("/mcp").param("profile", "qa")
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonRpc(801, "initialize", Collections.<String, Object>emptyMap())))
            .andExpect(status().isOk())
            .andReturn();
        String qaSession = qaInit.getResponse().getHeader("Mcp-Session-Id");

        MvcResult qaTools = mockMvc.perform(post("/mcp").header("Mcp-Session-Id", qaSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonRpc(802, "tools/list", Collections.<String, Object>emptyMap())))
            .andExpect(status().isOk())
            .andReturn();
        assertThat(qaTools.getResponse().getContentAsString(StandardCharsets.UTF_8))
            .contains("cpes_load_test_catalog")
            .contains("cpes_load_test_query")
            .contains("cpes_load_test_create_run")
            .contains("cpes_load_test_control");

        // 2. readonly profile blocks create_run & control, allows catalog
        MvcResult roInit = mockMvc.perform(post("/mcp").param("profile", "readonly")
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonRpc(803, "initialize", Collections.<String, Object>emptyMap())))
            .andExpect(status().isOk())
            .andReturn();
        String roSession = roInit.getResponse().getHeader("Mcp-Session-Id");

        JsonNode roCatalog = callMcpTool(roSession, 804, "cpes_load_test_catalog", Collections.<String, Object>emptyMap());
        assertThat(roCatalog.path("ok").asBoolean()).isTrue();
        assertThat(roCatalog.path("data").path("businessTemplates").size()).isGreaterThanOrEqualTo(6);
        assertThat(roCatalog.path("data").path("burstTemplates").size()).isGreaterThanOrEqualTo(6);

        JsonNode roDenied = callMcpTool(
            roSession,
            805,
            "cpes_load_test_create_run",
            Collections.<String, Object>singletonMap("mode", "DOWNLINK_BURST")
        );
        assertThat(roDenied.path("ok").asBoolean()).isFalse();
        assertThat(roDenied.path("errorCode").asText()).isEqualTo("AI_READONLY_PROFILE_DENIED");

        // 3. Live resource cpes://live/load-test & prompt cpes_load_test_orchestrate
        mockMvc.perform(post("/mcp").header("Mcp-Session-Id", qaSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonRpc(806, "resources/read", Collections.<String, Object>singletonMap("uri", "cpes://live/load-test"))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.result.contents[0].mimeType").value("application/json"))
            .andExpect(jsonPath("$.result.contents[0].text").value(org.hamcrest.Matchers.containsString("businessTemplates")));

        Map<String, Object> promptParams = new LinkedHashMap<String, Object>();
        promptParams.put("name", "cpes_load_test_orchestrate");
        promptParams.put("arguments", Collections.<String, Object>singletonMap("mode", "DOWNLINK_BURST"));
        mockMvc.perform(post("/mcp").header("Mcp-Session-Id", qaSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonRpc(807, "prompts/get", promptParams)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.result.messages[0].content.text").value(org.hamcrest.Matchers.containsString("cpes_load_test_create_run")));

        // 4. Sink config & reset via cpes_load_test_control
        Map<String, Object> updateSinkArgs = new LinkedHashMap<String, Object>();
        updateSinkArgs.put("action", "UPDATE_SINK");
        updateSinkArgs.put("simulatedDelayMs", 0);
        updateSinkArgs.put("jitterMs", 0);
        updateSinkArgs.put("failureRatePercent", 0);
        JsonNode sinkRes = callMcpTool(qaSession, 808, "cpes_load_test_control", updateSinkArgs);
        assertThat(sinkRes.path("ok").asBoolean()).isTrue();
        assertThat(sinkRes.path("data").path("simulatedDelayMs").asInt()).isEqualTo(0);

        // 5. Create staged DOWNLINK_BURST run -> poll READY -> query with items & sink -> cleanup
        Map<String, Object> createArgs = new LinkedHashMap<String, Object>();
        createArgs.put("runName", "MCP压测回归");
        createArgs.put("mode", "DOWNLINK_BURST");
        createArgs.put("templateCode", "BURST_CIM018");
        createArgs.put("fireMode", "STAGED_BURST");
        createArgs.put("targetCount", 3);
        createArgs.put("targetTps", 100);
        createArgs.put("destinationMode", "LOCAL_SINK");
        JsonNode createRes = callMcpTool(qaSession, 809, "cpes_load_test_create_run", createArgs);
        assertThat(createRes.path("ok").asBoolean()).isTrue();
        long runId = createRes.path("data").path("run").path("id").asLong();
        assertThat(runId).isGreaterThan(0L);

        String runStatus = "";
        JsonNode detailRes = null;
        for (int i = 0; i < 40; i++) {
            Map<String, Object> queryArgs = new LinkedHashMap<String, Object>();
            queryArgs.put("runId", runId);
            queryArgs.put("includeItems", true);
            queryArgs.put("includeSink", true);
            detailRes = callMcpTool(qaSession, 810 + i, "cpes_load_test_query", queryArgs);
            assertThat(detailRes.path("ok").asBoolean()).isTrue();
            runStatus = detailRes.path("data").path("run").path("runStatus").asText();
            if ("READY_TO_FIRE".equals(runStatus) || "COMPLETED".equals(runStatus) || "FAILED".equals(runStatus)) {
                break;
            }
            Thread.sleep(100L);
        }
        assertThat(runStatus).isEqualTo("READY_TO_FIRE");
        assertThat(detailRes.path("data").path("run").path("preparedMessages").asInt()).isEqualTo(3);
        assertThat(detailRes.path("data").path("items").has("total")).isTrue();
        assertThat(detailRes.path("data").has("sink")).isTrue();

        JsonNode resetSinkRes = callMcpTool(
            qaSession,
            898,
            "cpes_load_test_control",
            Collections.<String, Object>singletonMap("action", "RESET_SINK")
        );
        assertThat(resetSinkRes.path("ok").asBoolean()).isTrue();

        Map<String, Object> cleanupArgs = new LinkedHashMap<String, Object>();
        cleanupArgs.put("action", "CLEANUP");
        cleanupArgs.put("runId", runId);
        JsonNode cleanupRes = callMcpTool(qaSession, 899, "cpes_load_test_control", cleanupArgs);
        assertThat(cleanupRes.path("ok").asBoolean()).isTrue();
    }

    @Test
    void smartProfile29ToolsPersonalContextWishLoadTestAndAutoOnboardWorkEndToEnd() throws Exception {
        // 1. profile=smart -> initialize carries personal context hint, tools/list has exact 29 tools (14 READ + 15 WRITE)
        MvcResult smartInit = mockMvc.perform(post("/mcp").param("profile", "smart")
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonRpc(901, "initialize", Collections.<String, Object>emptyMap())))
            .andExpect(status().isOk())
            .andExpect(header().string("X-CPES-AI-Profile", "smart"))
            .andExpect(jsonPath("$.result.serverInfo.profile").value("smart"))
            .andExpect(jsonPath("$.result.instructions").value(org.hamcrest.Matchers.containsString("当前实时联调画像")))
            .andReturn();
        String smartSession = smartInit.getResponse().getHeader("Mcp-Session-Id");

        MvcResult smartListRes = mockMvc.perform(post("/mcp").header("Mcp-Session-Id", smartSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonRpc(902, "tools/list", Collections.<String, Object>emptyMap())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.result.tools.length()").value(30))
            .andReturn();
        JsonNode smartTools = objectMapper.readTree(smartListRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
            .path("result").path("tools");
        int readHintCount = 0;
        int writeHintCount = 0;
        for (JsonNode t : smartTools) {
            assertThat(t.path("annotations").has("readOnlyHint")).isTrue();
            if (t.path("annotations").path("readOnlyHint").asBoolean()) {
                readHintCount++;
            } else {
                writeHintCount++;
            }
        }
        assertThat(readHintCount).isEqualTo(15);
        assertThat(writeHintCount).isEqualTo(15);

        // 2. cpes://live/my-context live resource
        mockMvc.perform(post("/mcp").header("Mcp-Session-Id", smartSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonRpc(903, "resources/read", Collections.<String, Object>singletonMap("uri", "cpes://live/my-context"))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.result.contents[0].mimeType").value("application/json"))
            .andExpect(jsonPath("$.result.contents[0].text").value(org.hamcrest.Matchers.containsString("businessDate")));

        // 3. Smart facade calls + legacy tool backward compatibility
        JsonNode envRes = callMcpTool(smartSession, 904, "cpes_smart_environment", Collections.<String, Object>emptyMap());
        assertThat(envRes.path("ok").asBoolean()).isTrue();
        assertThat(envRes.path("data").has("overview")).isTrue();
        assertThat(envRes.path("data").has("myContext")).isTrue();

        JsonNode chRes = callMcpTool(smartSession, 905, "cpes_smart_inspect_channel", Collections.<String, Object>emptyMap());
        assertThat(chRes.path("ok").asBoolean()).isTrue();
        assertThat(chRes.path("data").has("readiness")).isTrue();

        JsonNode ledgerRes = callMcpTool(smartSession, 906, "cpes_smart_query_ledger",
            Collections.<String, Object>singletonMap("ledgerType", "TRADES"));
        assertThat(ledgerRes.path("ok").asBoolean()).isTrue();

        JsonNode kbRes = callMcpTool(smartSession, 907, "cpes_smart_knowledge",
            new LinkedHashMap<String, Object>() {{ put("mode", "APPENDIX2"); put("code", "RE1021"); }});
        assertThat(kbRes.path("ok").asBoolean()).isTrue();

        JsonNode protoRes = callMcpTool(smartSession, 908, "cpes_smart_protocol_tools",
            new LinkedHashMap<String, Object>() {{ put("mode", "SAMPLE"); put("messageCode", "NES.006.001"); put("direction", "U"); }});
        assertThat(protoRes.path("ok").asBoolean()).isTrue();

        JsonNode ltCatalog = callMcpTool(smartSession, 909, "cpes_smart_load_test_query",
            Collections.<String, Object>singletonMap("view", "CATALOG"));
        assertThat(ltCatalog.path("ok").asBoolean()).isTrue();
        assertThat(ltCatalog.path("data").path("burstTemplates").size()).isGreaterThanOrEqualTo(6);

        // Legacy atomic tool remains callable inside smart session
        JsonNode legacyOk = callMcpTool(smartSession, 910, "cpes_get_environment_overview", Collections.<String, Object>emptyMap());
        assertThat(legacyOk.path("ok").asBoolean()).isTrue();

        // 4. Load-test natural-language wishText + waitSeconds one-shot closed loop
        Map<String, Object> wishLtArgs = new LinkedHashMap<String, Object>();
        wishLtArgs.put("wishText", "向内置靶机发 3 条 CIM.018 洪峰，50 TPS，先蓄水");
        wishLtArgs.put("waitSeconds", 5);
        JsonNode wishLtRes = callMcpTool(smartSession, 911, "cpes_load_test_create_run", wishLtArgs);
        assertThat(wishLtRes.path("ok").asBoolean()).isTrue();
        assertThat(wishLtRes.path("data").path("wishParsed").path("resolvedTemplateCode").asText()).isEqualTo("BURST_CIM018");
        assertThat(wishLtRes.path("data").path("run").path("runStatus").asText()).isEqualTo("READY_TO_FIRE");
        assertThat(wishLtRes.path("data").path("run").path("preparedMessages").asInt()).isEqualTo(3);
        assertThat(wishLtRes.path("data").path("nextAction").path("arguments").path("action").asText()).isEqualTo("FIRE");
        long wishRunId = wishLtRes.path("data").path("run").path("id").asLong();

        Map<String, Object> cleanupArgs = new LinkedHashMap<String, Object>();
        cleanupArgs.put("action", "CLEANUP");
        cleanupArgs.put("runId", wishRunId);
        assertThat(callMcpTool(smartSession, 912, "cpes_load_test_control", cleanupArgs).path("ok").asBoolean()).isTrue();

        // 5. One-click AUTO_ONBOARD_ALL on channel 100596
        Map<String, Object> onboardArgs = new LinkedHashMap<String, Object>();
        onboardArgs.put("action", "AUTO_ONBOARD_ALL");
        onboardArgs.put("channelCode", "100596");
        JsonNode onboardRes = callMcpTool(smartSession, 913, "cpes_channel_security_onboarding", onboardArgs);
        assertThat(onboardRes.path("ok").asBoolean()).isTrue();
        assertThat(onboardRes.path("data").path("action").asText()).isEqualTo("AUTO_ONBOARD_ALL");
        assertThat(onboardRes.path("data").has("finalReadiness")).isTrue();

        // 6. Full UI-synced BUSINESS_FLOWS atlas (NES.006 natural-language query -> all 7 message hops + receipts + failureBranch + relatedNotifications)
        Map<String, Object> flowArgs = new LinkedHashMap<String, Object>();
        flowArgs.put("mode", "RULES");
        flowArgs.put("topic", "BUSINESS_FLOWS");
        flowArgs.put("query", "背书转让报文流程");
        JsonNode endorseFlowRes = callMcpTool(smartSession, 914, "cpes_smart_knowledge", flowArgs);
        assertThat(endorseFlowRes.path("ok").asBoolean()).isTrue();
        assertThat(endorseFlowRes.path("data").path("detailMode").asText()).isEqualTo("FULL_HOP_BY_HOP");
        assertThat(endorseFlowRes.path("data").path("total").asInt()).isGreaterThanOrEqualTo(1);
        JsonNode nes006 = endorseFlowRes.path("data").path("flows").get(0);
        assertThat(nes006.path("flowId").asText()).isEqualTo("NES.006");
        assertThat(nes006.path("messageCount").asInt()).isEqualTo(7);
        assertThat(nes006.path("steps").size()).isGreaterThanOrEqualTo(7);
        assertThat(nes006.toString())
            .contains("NES.006.001")
            .contains("CIM.001.002")
            .contains("CIM.003.002")
            .contains("CIM.025.001")
            .contains("CIM.004.002");
        assertThat(nes006.path("failureBranch").path("chain").size()).isGreaterThanOrEqualTo(3);
        assertThat(nes006.path("relatedNotifications").size()).isGreaterThanOrEqualTo(1);

        // Full index mode returns all 53 flows (36 UI atlas + 17 complete backend flows)
        Map<String, Object> allFlowsArgs = new LinkedHashMap<String, Object>();
        allFlowsArgs.put("mode", "RULES");
        allFlowsArgs.put("topic", "BUSINESS_FLOWS");
        JsonNode allFlowsRes = callMcpTool(smartSession, 915, "cpes_smart_knowledge", allFlowsArgs);
        assertThat(allFlowsRes.path("ok").asBoolean()).isTrue();
        assertThat(allFlowsRes.path("data").path("detailMode").asText()).isEqualTo("INDEX_SUMMARY");
        assertThat(allFlowsRes.path("data").path("total").asInt()).isGreaterThanOrEqualTo(50);

        // Explain business flow prompt
        Map<String, Object> explainPromptParams = new LinkedHashMap<String, Object>();
        explainPromptParams.put("name", "cpes_explain_business_flow");
        explainPromptParams.put("arguments", Collections.<String, Object>singletonMap("business", "质押式回购"));
        mockMvc.perform(post("/mcp").header("Mcp-Session-Id", smartSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonRpc(916, "prompts/get", explainPromptParams)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.result.messages[0].content.text").value(org.hamcrest.Matchers.containsString("BUSINESS_FLOWS")));
    }

    /**
     * 强制漂移防线：确保前端「业务流程展示」页面的全部业务流程（businessFlows.js）与
     * AR/NT 通知场景（notificationScenarios.js）已 100% 同步到后端 MCP 图谱与知识库。
     */
    @Test
    void businessFlowsAtlasMatchesFrontendSourceOfTruth() throws Exception {
        Path flowsJsPath = Paths.get("frontend", "src", "constants", "businessFlows.js");
        Path atlasJsonPath = Paths.get("src", "main", "resources", "cpes-flows", "business-flows-atlas.json");
        assertThat(atlasJsonPath)
            .withFailMessage("缺少 MCP 业务流程图谱资源 %s，请先运行: cd frontend && npm run sync:flow-atlas", atlasJsonPath)
            .exists();

        JsonNode atlasRoot = objectMapper.readTree(Files.readAllBytes(atlasJsonPath));
        Set<String> atlasFlowIds = new LinkedHashSet<String>();
        for (JsonNode flow : atlasRoot.path("flows")) {
            atlasFlowIds.add(flow.path("id").asText());
        }

        if (Files.exists(flowsJsPath)) {
            String jsText = new String(Files.readAllBytes(flowsJsPath), StandardCharsets.UTF_8);
            Pattern flowIdPattern = Pattern.compile("(?m)^\\s{2,4}id:\\s*\"([^\"]+)\",\\s*\\r?\\n\\s{2,4}(?:code|shortCode|title):");
            Matcher m = flowIdPattern.matcher(jsText);
            Set<String> uiFlowIds = new LinkedHashSet<String>();
            while (m.find()) {
                uiFlowIds.add(m.group(1));
            }
            assertThat(uiFlowIds).isNotEmpty();
            assertThat(atlasFlowIds)
                .withFailMessage(
                    "前端 businessFlows.js 与 MCP 图谱 business-flows-atlas.json 不一致！"
                        + "新增或修改业务流程展示页面内容后，必须同步更新 MCP："
                        + "请执行 `cd frontend && npm run sync:flow-atlas`。UI=%s, Atlas=%s",
                    uiFlowIds,
                    atlasFlowIds
                )
                .containsExactlyInAnyOrderElementsOf(uiFlowIds);
        }

        // Verify every UI atlas flow is loaded into CpesRulesKnowledgeService for MCP queries
        Map<String, Object> mcpFlowsIndex = rulesKnowledgeService.query("BUSINESS_FLOWS", null, null, null);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> loadedFlows = (List<Map<String, Object>>) mcpFlowsIndex.get("flows");
        Set<String> loadedFlowIds = new LinkedHashSet<String>();
        for (Map<String, Object> flow : loadedFlows) {
            loadedFlowIds.add(String.valueOf(flow.get("flowId")));
        }
        assertThat(loadedFlowIds)
            .withFailMessage("MCP CpesRulesKnowledgeService 未完整加载 business-flows-atlas.json 中的全部 UI 流程！")
            .containsAll(atlasFlowIds);

        // Verify all AR/NT notification scenarios in frontend notificationScenarios.js exist in MCP
        Path notifJsPath = Paths.get("frontend", "src", "constants", "notificationScenarios.js");
        if (Files.exists(notifJsPath)) {
            String notifText = new String(Files.readAllBytes(notifJsPath), StandardCharsets.UTF_8);
            Pattern notifPattern = Pattern.compile("(?m)^\\s+code:\\s*\"((?:AR|NT)\\d+)\"");
            Matcher nm = notifPattern.matcher(notifText);
            Set<String> uiScenarioCodes = new LinkedHashSet<String>();
            while (nm.find()) {
                uiScenarioCodes.add(nm.group(1));
            }
            assertThat(uiScenarioCodes).isNotEmpty();

            Map<String, Object> mcpNotif = rulesKnowledgeService.query("NOTIFICATION_SCENARIOS", null, null, null);
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> loadedNotifs = (List<Map<String, Object>>) mcpNotif.get("scenarios");
            Set<String> loadedNotifCodes = new LinkedHashSet<String>();
            for (Map<String, Object> item : loadedNotifs) {
                loadedNotifCodes.add(String.valueOf(item.get("code")));
            }
            assertThat(loadedNotifCodes)
                .withFailMessage(
                    "前端 notificationScenarios.js 与 MCP CpesRulesKnowledgeService.buildNotificationScenarios() 不一致！"
                        + "新增或修改 AR/NT 通知场景后必须同步更新后端 MCP 知识库。UI=%s, MCP=%s",
                    uiScenarioCodes,
                    loadedNotifCodes
                )
                .containsAll(uiScenarioCodes);
        }
    }

    private JsonNode callMcpTool(String sessionId, int id, String name, Map<String, Object> arguments) throws Exception {
        Map<String, Object> params = new LinkedHashMap<String, Object>();
        params.put("name", name);
        params.put("arguments", arguments);
        MvcResult res = mockMvc.perform(post("/mcp")
                .header("Mcp-Session-Id", sessionId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonRpc(id, "tools/call", params)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.result.content[0].type").value("text"))
            .andReturn();
        JsonNode root = objectMapper.readTree(res.getResponse().getContentAsString(StandardCharsets.UTF_8));
        String innerText = root.path("result").path("content").get(0).path("text").asText();
        return objectMapper.readTree(innerText);
    }

    private JsonNode invokeRestTool(String toolName, Map<String, Object> args, String channel) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/ai/tools/" + toolName)
                .header("X-CPES-AI-Channel", channel)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(args)))
            .andExpect(status().isOk())
            .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private String jsonRpc(int id, String method, Map<String, Object> params) throws Exception {
        Map<String, Object> rpc = new LinkedHashMap<String, Object>();
        rpc.put("jsonrpc", "2.0");
        rpc.put("id", id);
        rpc.put("method", method);
        rpc.put("params", params);
        return objectMapper.writeValueAsString(rpc);
    }
}
