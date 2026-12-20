package com.finance.billsim.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.finance.billsim.config.DatabaseCompatibilityProperties;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class DatabaseCompatibilityServiceTest {

    @Test
    void acceptsPostgresqlProductNamesForGaussDbProfile() {
        DatabaseCompatibilityService service = service();

        assertThat(service.supportsProduct("gaussdb", "GaussDB")).isTrue();
        assertThat(service.supportsProduct("gaussdb", "openGauss")).isTrue();
        assertThat(service.supportsProduct("gaussdb", "PostgreSQL")).isTrue();
        assertThat(service.supportsProduct("gaussdb", "MySQL")).isFalse();
    }

    @Test
    void acceptsOnlyPostgresqlForDefaultProfile() {
        DatabaseCompatibilityService service = service();

        assertThat(service.supportsProduct("postgresql", "PostgreSQL")).isTrue();
        assertThat(service.supportsProduct("postgresql", "GaussDB")).isFalse();
    }

    @Test
    void acceptsDamengProductNamesForDmProfile() {
        DatabaseCompatibilityService service = service();

        assertThat(service.supportsProduct("dameng", "DM DBMS")).isTrue();
        assertThat(service.supportsProduct("dameng", "Dameng")).isTrue();
        assertThat(service.supportsProduct("dameng", "DM8")).isTrue();
        assertThat(service.supportsProduct("dameng", "Oracle")).isTrue();
        assertThat(service.supportsProduct("dm", "DM DBMS")).isTrue();
        assertThat(service.supportsProduct("dameng", "PostgreSQL")).isFalse();
    }

    private DatabaseCompatibilityService service() {
        DatabaseCompatibilityProperties properties =
            new DatabaseCompatibilityProperties();
        DriverManagerDataSource dataSource = new DriverManagerDataSource();
        return new DatabaseCompatibilityService(dataSource, properties);
    }
}
