package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;

import com.finance.billsim.persistence.mapper.GraphTraceMapper;
import com.finance.billsim.service.BillCirculationGraphService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "spring.datasource.url=jdbc:h2:mem:billsim-circ-graph;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
@Transactional
class BillCirculationGraphIntegrationTest {

    @Autowired
    private GraphTraceMapper graphTraceMapper;

    @Autowired
    private BillCirculationGraphService billCirculationGraphService;

    @Test
    void executesPledgeReleaseAndDiscountRedemptionQueriesWithoutError() {
        String missingPkg = "631329009992120261130000008010";
        List<Map<String, Object>> releases = graphTraceMapper.findPledgeReleasesByPackageNo(missingPkg);
        List<Map<String, Object>> redemptions = graphTraceMapper.findDiscountRedemptionsByPackageNo(missingPkg);
        assertThat(releases).isEmpty();
        assertThat(redemptions).isEmpty();
        assertThat(billCirculationGraphService.buildForBill(-999L, "SUB_BILL")).isNull();
    }
}
