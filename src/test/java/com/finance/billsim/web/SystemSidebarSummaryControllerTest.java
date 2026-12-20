package com.finance.billsim.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.finance.billsim.domain.ProtocolFailureSummary;
import com.finance.billsim.persistence.mapper.DownlinkMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.SimulationMapper;
import com.finance.billsim.service.ChaosEngineService;
import com.finance.billsim.service.ManualApprovalService;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class SystemSidebarSummaryControllerTest {

    @Test
    @SuppressWarnings("unchecked")
    void aggregatesSidebarBadgesAndMessageTotalInSingleResponse() {
        DownlinkMapper downlinkMapper = mock(DownlinkMapper.class);
        SimulationMapper simulationMapper = mock(SimulationMapper.class);
        MessageMapper messageMapper = mock(MessageMapper.class);
        ManualApprovalService manualApprovalService = mock(ManualApprovalService.class);
        ChaosEngineService chaosEngineService = mock(ChaosEngineService.class);

        Map<String, Object> failedRow = new LinkedHashMap<String, Object>();
        failedRow.put("STATUS_NAME", "FAILED");
        failedRow.put("STATUS_COUNT", 3L);
        when(downlinkMapper.countTaskStatuses()).thenReturn(Collections.singletonList(failedRow));

        ProtocolFailureSummary failureSummary = new ProtocolFailureSummary();
        failureSummary.setTotal(10L);
        failureSummary.setUnresolved(4L);
        failureSummary.setProtocol(2L);
        when(
            simulationMapper.summarizeProtocolFailures(
                anyString(),
                anyString(),
                anyString(),
                any(),
                any(),
                anyString(),
                anyString(),
                anyString(),
                anyString(),
                any(),
                any()
            )
        ).thenReturn(failureSummary);

        when(manualApprovalService.pendingCount()).thenReturn(2L);
        when(messageMapper.countAll()).thenReturn(128L);

        Map<String, Object> chaos = new LinkedHashMap<String, Object>();
        chaos.put("globalEnabled", true);
        chaos.put("activeRuleCount", 1L);
        when(chaosEngineService.sidebarBadge()).thenReturn(chaos);

        SystemSidebarSummaryController controller = new SystemSidebarSummaryController(
            downlinkMapper,
            simulationMapper,
            messageMapper,
            manualApprovalService
        );
        controller.setChaosEngineService(chaosEngineService);

        Map<String, Object> body = controller.sidebarSummary();
        assertNotNull(body);
        Map<String, Long> dlCounts = (Map<String, Long>) body.get("downlinkStatusCounts");
        assertEquals(3L, dlCounts.get("FAILED").longValue());
        Map<String, Long> failMap = (Map<String, Long>) body.get("failureSummary");
        assertEquals(4L, failMap.get("unresolved").longValue());
        assertEquals(2, body.get("pendingApprovalCount"));
        assertEquals(128L, ((Number) body.get("messageTotal")).longValue());
        Map<String, Object> chaosOut = (Map<String, Object>) body.get("chaosOverview");
        assertEquals(1L, ((Number) chaosOut.get("activeRuleCount")).longValue());

        // 短缓存生效：连续第二次调用不应重复查库
        Map<String, Object> second = controller.sidebarSummary();
        assertEquals(2, second.get("pendingApprovalCount"));
        verify(manualApprovalService, times(1)).pendingCount();
        verify(downlinkMapper, times(1)).countTaskStatuses();

        // 主动失效后重新查询
        controller.invalidateCache();
        controller.sidebarSummary();
        verify(manualApprovalService, times(2)).pendingCount();
    }
}
