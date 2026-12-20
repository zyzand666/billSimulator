package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finance.billsim.service.CommandCenterEventBus;
import com.finance.billsim.service.CommandCenterPulseEvent;
import com.finance.billsim.service.SampleApprovalService;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "simulator.day-end.enabled=false",
    "spring.datasource.url=jdbc:h2:mem:billsim-command-center;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
@AutoConfigureMockMvc
class CommandCenterIntegrationTest {
    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private CommandCenterEventBus eventBus;

    @Autowired
    private SampleApprovalService sampleApprovalService;

    @Test
    @SuppressWarnings("unchecked")
    void returnsSnapshotWithProtocolMatrixTopologyAndLivePulses() throws Exception {
        com.finance.billsim.domain.BillRecord bill = sampleApprovalService.issueAcceptedBill(false);
        assertThat(bill).isNotNull();

        List<CommandCenterPulseEvent> recentPulses = eventBus.recentPulses(20);
        assertThat(recentPulses).isNotEmpty();
        assertThat(recentPulses)
            .anyMatch(event -> "NES.001.001".equals(event.getMessageCode()));

        MvcResult result = mockMvc.perform(get("/api/command-center/snapshot?force=true"))
            .andExpect(status().isOk())
            .andReturn();
        Map<String, Object> snapshot = objectMapper.readValue(
            result.getResponse().getContentAsString(),
            new TypeReference<Map<String, Object>>() {}
        );

        Map<String, Object> kpi = (Map<String, Object>) snapshot.get("kpi");
        assertThat(((Number) kpi.get("todayMessageCount")).longValue()).isGreaterThan(0L);
        assertThat(((Number) kpi.get("totalBillCount")).longValue()).isGreaterThan(0L);

        Map<String, Object> matrix = (Map<String, Object>) snapshot.get("protocolMatrix");
        assertThat(((Number) matrix.get("registeredHandlerCount")).intValue()).isEqualTo(59);
        assertThat(((Number) matrix.get("activeTodayHandlerCount")).intValue()).isGreaterThan(0);

        Map<String, Object> topology = (Map<String, Object>) snapshot.get("topology");
        List<Map<String, Object>> nodes = (List<Map<String, Object>>) topology.get("nodes");
        assertThat(nodes).isNotEmpty();

        List<Map<String, Object>> trend = (List<Map<String, Object>>) snapshot.get("throughputTrend");
        assertThat(trend).hasSize(60);

        MvcResult genResult = mockMvc.perform(
            get("/api/command-center/genealogy/" + bill.getPackageNo())
        ).andExpect(status().isOk()).andReturn();
        Map<String, Object> genealogy = objectMapper.readValue(
            genResult.getResponse().getContentAsString(),
            new TypeReference<Map<String, Object>>() {}
        );
        assertThat(genealogy.get("found")).isEqualTo(Boolean.TRUE);
        assertThat(genealogy.get("packageNo")).isEqualTo(bill.getPackageNo());
        assertThat((List<?>) genealogy.get("nodes")).isNotEmpty();
        assertThat((List<?>) genealogy.get("timeline")).isNotEmpty();
    }

    @Test
    void autopilotStartsRunsInternalDemoAndStopsCleanly() throws Exception {
        Map<String, Object> startBody = new LinkedHashMap<String, Object>();
        startBody.put("scenarioCode", "COMPLIANCE_SHIELD");
        startBody.put("intervalMs", 800);
        startBody.put("loop", false);

        MvcResult started = mockMvc.perform(
            post("/api/command-center/autopilot/start")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(startBody))
        ).andExpect(status().isOk()).andReturn();

        Map<String, Object> startState = objectMapper.readValue(
            started.getResponse().getContentAsString(),
            new TypeReference<Map<String, Object>>() {}
        );
        assertThat(startState.get("scenarioCode")).isEqualTo("COMPLIANCE_SHIELD");
        assertThat(startState.get("internalOnly")).isEqualTo(Boolean.TRUE);

        // 等待演练至少推进 1 步，然后发出 STOP 指令收口
        Thread.sleep(1000L);
        Map<String, Object> stopBody = new LinkedHashMap<String, Object>();
        stopBody.put("action", "STOP");
        mockMvc.perform(
            post("/api/command-center/autopilot/control")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(stopBody))
        ).andExpect(status().isOk());

        long deadline = System.currentTimeMillis() + 5000L;
        Map<String, Object> latest = null;
        while (System.currentTimeMillis() < deadline) {
            MvcResult snap = mockMvc.perform(get("/api/command-center/snapshot?force=true"))
                .andExpect(status().isOk())
                .andReturn();
            @SuppressWarnings("unchecked")
            Map<String, Object> body = objectMapper.readValue(
                snap.getResponse().getContentAsString(),
                new TypeReference<Map<String, Object>>() {}
            );
            @SuppressWarnings("unchecked")
            Map<String, Object> auto = (Map<String, Object>) body.get("autopilot");
            latest = auto;
            if (!Boolean.TRUE.equals(auto.get("running"))) {
                break;
            }
            Thread.sleep(200L);
        }
        assertThat(latest).isNotNull();
        assertThat(latest.get("running")).isEqualTo(Boolean.FALSE);
    }
}
