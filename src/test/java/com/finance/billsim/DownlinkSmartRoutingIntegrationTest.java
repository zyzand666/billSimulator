package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;

import com.finance.billsim.domain.DevWorkstationRecord;
import com.finance.billsim.domain.DownlinkRouteRuleRecord;
import com.finance.billsim.service.DevLaneContext;
import com.finance.billsim.service.DownlinkEndpointPolicy;
import com.finance.billsim.service.DownlinkSmartRoutingService;
import com.finance.billsim.service.DownlinkSmartRoutingService.ResolvedRoute;
import com.finance.billsim.service.DownlinkSmartRoutingService.RouteContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "spring.datasource.url=jdbc:h2:mem:billsim-smart-routing;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
@Transactional
class DownlinkSmartRoutingIntegrationTest {
    private static final String CHANNEL_A = "100001";
    private static final String CHANNEL_OTHER = "100099";
    private static final String PKG_1 = "610997700000120261130000003300";

    @Autowired
    private DownlinkSmartRoutingService smartRoutingService;

    @Autowired
    private DownlinkEndpointPolicy endpointPolicy;

    @AfterEach
    void tearDown() {
        DevLaneContext.clear();
    }

    @Test
    void enforcesFourTierPriorityAndCrossChannelIsolation() {
        endpointPolicy.updateDefaultEndpoint("http://10.0.0.100:8080/default");
        endpointPolicy.putChannelEndpoint(CHANNEL_A, "http://10.0.0.101:8080/st-channel-a");

        DevWorkstationRecord zhang = smartRoutingService.saveWorkstation(
            null,
            "张三",
            "10.1.2.11",
            CHANNEL_A,
            "http://10.1.2.11:8081/cpes/downlink",
            true,
            true,
            "负责贴现联调"
        );
        DevWorkstationRecord li = smartRoutingService.saveWorkstation(
            null,
            "李四",
            "10.1.2.22",
            "*",
            "http://10.1.2.22:8082/cpes/downlink",
            true,
            true,
            "负责转贴现联调"
        );

        // 1. 报文/业务类型分流：同渠道 100001 下，CES.* 给李四，贴现（DISCOUNT）给张三
        smartRoutingService.savePatternRule(
            null,
            "转贴现给李四",
            CHANNEL_A,
            "CES.*",
            "",
            li.getId(),
            "",
            50,
            true,
            null
        );
        smartRoutingService.savePatternRule(
            null,
            "贴现全套下行给张三",
            CHANNEL_A,
            "",
            "DISCOUNT",
            zhang.getId(),
            "",
            60,
            true,
            null
        );

        // 贴现派生的 CIM.003.002 应命中 DISCOUNT 规则发给张三
        RouteContext discountCtx = new RouteContext();
        discountCtx.setRoutingTarget(CHANNEL_A);
        discountCtx.setMessageCode("CIM.003.002");
        discountCtx.setOriginalMessageCode("NES.007.001");
        discountCtx.setBusinessType("DISCOUNT");
        ResolvedRoute discountRoute = smartRoutingService.resolveRoute(discountCtx);
        assertThat(discountRoute.getMatchType()).isEqualTo("RULE_PATTERN");
        assertThat(discountRoute.getEndpointUrl()).isEqualTo("http://10.1.2.11:8081/cpes/downlink");

        // CES.003.002 命中 CES.* 规则发给李四
        RouteContext cesCtx = new RouteContext();
        cesCtx.setRoutingTarget(CHANNEL_A);
        cesCtx.setMessageCode("CES.003.002");
        cesCtx.setBusinessType("TRADE_QUOTE");
        ResolvedRoute cesRoute = smartRoutingService.resolveRoute(cesCtx);
        assertThat(cesRoute.getMatchType()).isEqualTo("RULE_PATTERN");
        assertThat(cesRoute.getEndpointUrl()).isEqualTo("http://10.1.2.22:8082/cpes/downlink");

        // 2. 血缘自动染色：张三发起了 Case #9001，后续即使报文是 CES.003.002，血缘优先级高于通配规则
        DevLaneContext.set("10.1.2.11", null);
        smartRoutingService.captureLineage(9001L, 8001L, CHANNEL_A, "CES.001.002", PKG_1);
        // 李四后续审批同一 Case #9001，不得覆盖张三的原始血缘
        DevLaneContext.set("10.1.2.22", null);
        smartRoutingService.captureLineage(9001L, 8001L, CHANNEL_A, "CES.011.002", PKG_1);
        DevLaneContext.clear();

        RouteContext lineageCtx = new RouteContext();
        lineageCtx.setRoutingTarget(CHANNEL_A);
        lineageCtx.setMessageCode("CES.003.002");
        lineageCtx.setBusinessCaseId(9001L);
        ResolvedRoute lineageRoute = smartRoutingService.resolveRoute(lineageCtx);
        assertThat(lineageRoute.getMatchType()).isEqualTo("LINEAGE");
        assertThat(lineageRoute.getEndpointUrl()).isEqualTo("http://10.1.2.11:8081/cpes/downlink");

        // 跨渠道保护：同一 Case #9001 发往外部渠道 100099 的下行不得被张三的 100001 血缘劫持
        RouteContext otherChannelCtx = new RouteContext();
        otherChannelCtx.setRoutingTarget(CHANNEL_OTHER);
        otherChannelCtx.setMessageCode("CES.003.002");
        otherChannelCtx.setBusinessCaseId(9001L);
        ResolvedRoute otherChannelRoute = smartRoutingService.resolveRoute(otherChannelCtx);
        assertThat(otherChannelRoute.getMatchType()).isEqualTo("GLOBAL_DEFAULT");
        assertThat(otherChannelRoute.getEndpointUrl()).isEqualTo("http://10.0.0.100:8080/default");

        // 3. 票据包认领：李四显式认领 PKG_1，优先级高于血缘染色与规则分流
        DownlinkRouteRuleRecord claim = smartRoutingService.claimBillPackage(
            PKG_1,
            CHANNEL_A,
            li.getId(),
            "",
            "李四正在调试此票"
        );
        assertThat(claim.getId()).isNotNull();

        RouteContext claimCtx = new RouteContext();
        claimCtx.setRoutingTarget(CHANNEL_A);
        claimCtx.setMessageCode("CES.003.002");
        claimCtx.setBusinessCaseId(9001L);
        claimCtx.setPackageNo(PKG_1);
        ResolvedRoute claimRoute = smartRoutingService.resolveRoute(claimCtx);
        assertThat(claimRoute.getMatchType()).isEqualTo("BILL_CLAIM");
        assertThat(claimRoute.getEndpointUrl()).isEqualTo("http://10.1.2.22:8082/cpes/downlink");

        // 4. 关闭智能分流总开关 → 立即退回渠道专属地址
        smartRoutingService.setSmartRoutingEnabled(false);
        ResolvedRoute fallbackRoute = smartRoutingService.resolveRoute(claimCtx);
        assertThat(fallbackRoute.getMatchType()).isEqualTo("CHANNEL_DEFAULT");
        assertThat(fallbackRoute.getEndpointUrl()).isEqualTo("http://10.0.0.101:8080/st-channel-a");

        // 5. 验证无 sim_business_case 行的报文家族（如 MEM_SUBJECT / PKM_KEY）按业务类型亦可自动命中
        smartRoutingService.setSmartRoutingEnabled(true);
        smartRoutingService.savePatternRule(
            null,
            "主体报备给张三",
            CHANNEL_A,
            "",
            "MEM_SUBJECT",
            zhang.getId(),
            "",
            70,
            true,
            null
        );
        RouteContext memCtx = new RouteContext();
        memCtx.setRoutingTarget(CHANNEL_A);
        memCtx.setMessageCode("MEM.009.002");
        ResolvedRoute memRoute = smartRoutingService.resolveRoute(memCtx);
        assertThat(memRoute.getMatchType()).isEqualTo("RULE_PATTERN");
        assertThat(memRoute.getEndpointUrl()).isEqualTo("http://10.1.2.11:8081/cpes/downlink");
    }
}
