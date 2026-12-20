package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;

import com.finance.billsim.config.InboundValidationPolicy;
import com.finance.billsim.service.RuntimeParameterStore;
import com.finance.billsim.service.SchedulerRuntimePolicy;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "spring.datasource.url=jdbc:h2:mem:billsim-runtime-parameter;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
class RuntimeParameterIntegrationTest {
    @Autowired
    private RuntimeParameterStore store;

    @Autowired
    private InboundValidationPolicy validationPolicy;

    @Autowired
    private SchedulerRuntimePolicy schedulerPolicy;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    /**
     * 验证参数配置页保存的显示和门禁参数写入数据库，并能被新建的策略对象重新加载。
     */
    @Test
    void persistsInboundParametersToDatabaseAndReloads() {
        validationPolicy.setFontOffsetPx(2);
        validationPolicy.setVerifyInboundSignature(false);
        validationPolicy.setRequireCertificateBinding(true);
        validationPolicy.setRequireLogin(true);

        assertThat(paramValue("display.fontOffsetPx")).isEqualTo("2");
        assertThat(paramValue("inbound.validation.verifyInboundSignature")).isEqualTo("false");
        assertThat(paramValue("inbound.validation.requireCertificateBinding")).isEqualTo("true");
        assertThat(paramValue("inbound.validation.requireLogin")).isEqualTo("true");

        InboundValidationPolicy reloaded = new InboundValidationPolicy(
            store,
            false,
            true,
            true,
            15,
            0,
            5,
            false,
            false,
            false
        );
        assertThat(reloaded.getFontOffsetPx()).isEqualTo(2);
        assertThat(reloaded.isVerifyInboundSignature()).isFalse();
        assertThat(reloaded.isRequireCertificateBinding()).isTrue();
        assertThat(reloaded.isRequireLogin()).isTrue();
    }

    /**
     * 验证自动任务开关写入数据库，并能被新建的策略对象重新加载。
     */
    @Test
    void persistsAutomationSwitchToDatabaseAndReloads() {
        schedulerPolicy.setDayEndEnabled(false);

        assertThat(paramValue("scheduler.day-end.enabled")).isEqualTo("false");

        SchedulerRuntimePolicy reloaded = new SchedulerRuntimePolicy(
            store,
            true,
            true
        );
        assertThat(reloaded.isDayEndEnabled()).isFalse();
    }

    /**
     * 读取单条运行参数值，供断言数据库落库结果。
     *
     * @param key 运行参数键。
     *
     * @return 数据库中的参数值。
     */
    private String paramValue(String key) {
        return jdbcTemplate.queryForObject(
            "SELECT param_value FROM sim_runtime_parameter WHERE param_key = ?",
            String.class,
            key
        );
    }
}
