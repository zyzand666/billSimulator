package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;

import com.finance.billsim.service.DatabaseCompatibilityService;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "simulator.day-end.enabled=false",
    "simulator.database.vendor=h2",
    "simulator.database.schema=public",
    "spring.datasource.url=jdbc:h2:mem:billsim-database-compatibility;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
class DatabaseCompatibilityIntegrationTest {
    @Autowired
    private DatabaseCompatibilityService compatibilityService;

    @Test
    void reportsConnectedProductSchemaAndCompatibility() {
        Map<String, Object> status = compatibilityService.status();

        assertThat(status.get("configuredVendor")).isEqualTo("h2");
        assertThat(String.valueOf(status.get("productName"))).containsIgnoringCase("H2");
        assertThat(status.get("jdbcProtocol")).isEqualTo("jdbc:h2");
        assertThat(status.get("currentSchema")).isEqualTo("public");
        assertThat(status.get("schemaMatches")).isEqualTo(true);
        assertThat(status.get("compatible")).isEqualTo(true);
        assertThat(status).doesNotContainKeys("username", "password", "url");
    }
}
