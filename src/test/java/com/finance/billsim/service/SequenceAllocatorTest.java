package com.finance.billsim.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.finance.billsim.config.DatabaseCompatibilityProperties;
import com.finance.billsim.domain.BusinessDateState;
import com.finance.billsim.persistence.mapper.BusinessDateMapper;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.jdbc.DataSourceProperties;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;

class SequenceAllocatorTest {

    @Test
    void usesBoundedHikariSubPoolWithZeroMinIdleAndClosesCleanly() throws Exception {
        String dbName = "seq_pool_test_" + System.nanoTime();
        String url = "jdbc:h2:mem:" + dbName + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1";
        DataSourceProperties dsProps = new DataSourceProperties();
        dsProps.setUrl(url);
        dsProps.setUsername("sa");
        dsProps.setPassword("");
        dsProps.setDriverClassName("org.h2.Driver");

        DatabaseCompatibilityProperties dbProps = new DatabaseCompatibilityProperties();
        dbProps.setVendor("h2");
        dbProps.setSchema("public");

        SequenceAllocator allocator = new SequenceAllocator(dsProps, dbProps);
        try {
            HikariDataSource pool = allocator.sequenceDataSource();
            assertThat(pool.getPoolName()).isEqualTo("HikariPool-Sequence");
            assertThat(pool.getMaximumPoolSize()).isEqualTo(2);
            assertThat(pool.getMinimumIdle()).isEqualTo(0);
            assertThat(pool.getIdleTimeout()).isEqualTo(60_000L);
            assertThat(pool.getMaxLifetime()).isEqualTo(600_000L);
            assertThat(pool.getConnectionTimeout()).isEqualTo(15_000L);

            try (Connection conn = pool.getConnection();
                 Statement stmt = conn.createStatement()) {
                stmt.execute(
                    "CREATE TABLE sim_sequence ("
                        + "sequence_name VARCHAR(64) PRIMARY KEY, "
                        + "sequence_value BIGINT NOT NULL)"
                );
            }

            long first = allocator.next("UNIT_SEQ");
            long second = allocator.next("UNIT_SEQ");
            assertThat(first).isEqualTo(1L);
            assertThat(second).isEqualTo(2L);

            allocator.ensureAtLeast("UNIT_SEQ", 500L);
            long afterFloor = allocator.next("UNIT_SEQ");
            assertThat(afterFloor).isEqualTo(501L);
            assertThat(pool.getHikariPoolMXBean().getTotalConnections()).isLessThanOrEqualTo(2);
        } finally {
            allocator.close();
        }
        assertThat(allocator.sequenceDataSource().isClosed()).isTrue();
    }

    @Test
    void configuresDamengConnectionInitSqlOnlyWhenSchemaNotInUrl() {
        DataSourceProperties dsProps = new DataSourceProperties();
        dsProps.setUrl("jdbc:h2:mem:dm_cfg_test_" + System.nanoTime() + ";DB_CLOSE_DELAY=-1");
        dsProps.setUsername("sa");
        dsProps.setPassword("");
        dsProps.setDriverClassName("org.h2.Driver");

        DatabaseCompatibilityProperties dbProps = new DatabaseCompatibilityProperties();
        dbProps.setVendor("dameng");
        dbProps.setSchema("TMSDB");

        SequenceAllocator withoutSchemaInUrl = new SequenceAllocator(dsProps, dbProps);
        try {
            assertThat(withoutSchemaInUrl.sequenceDataSource().getConnectionInitSql())
                .isEqualTo("SET SCHEMA \"TMSDB\"");
        } finally {
            withoutSchemaInUrl.close();
        }

        dsProps.setUrl("jdbc:h2:mem:dm_cfg_test2_" + System.nanoTime() + ";schema=TMSDB;DB_CLOSE_DELAY=-1");
        SequenceAllocator withSchemaInUrl = new SequenceAllocator(dsProps, dbProps);
        try {
            assertThat(withSchemaInUrl.sequenceDataSource().getConnectionInitSql()).isNull();
        } finally {
            withSchemaInUrl.close();
        }
    }

    @Test
    void businessDateStoreSkipsTransactionOnNormalReadAndUsesTransactionOnSentinelInit() {
        BusinessDateMapper mapper = mock(BusinessDateMapper.class);
        PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
        Clock clock = Clock.fixed(Instant.parse("2026-12-10T02:00:00Z"), ZoneId.of("Asia/Shanghai"));
        BusinessDateStore store = new BusinessDateStore(mapper, clock, txManager);

        BusinessDateState normal = new BusinessDateState();
        normal.setBusinessDate(LocalDate.of(2026, 12, 10));
        when(mapper.findState()).thenReturn(normal);

        BusinessDateState loaded = store.loadOrInitialize(LocalDate.of(2026, 12, 10));
        assertThat(loaded.getBusinessDate()).isEqualTo(LocalDate.of(2026, 12, 10));
        verify(txManager, never()).getTransaction(any(TransactionDefinition.class));

        BusinessDateState sentinel = new BusinessDateState();
        sentinel.setBusinessDate(LocalDate.of(1900, 1, 1));
        when(mapper.findState()).thenReturn(sentinel, normal);
        when(txManager.getTransaction(any(TransactionDefinition.class)))
            .thenReturn(new SimpleTransactionStatus());

        BusinessDateState initialized = store.loadOrInitialize(LocalDate.of(2026, 12, 10));
        assertThat(initialized.getBusinessDate()).isEqualTo(LocalDate.of(2026, 12, 10));
        verify(txManager, times(1)).getTransaction(any(TransactionDefinition.class));
        verify(mapper, times(1)).initializeState(any(LocalDate.class), any());
    }
}
