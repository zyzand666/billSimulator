package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.finance.billsim.config.BusinessWindowPolicy;
import com.finance.billsim.service.BusinessValidationException;
import com.finance.billsim.service.RuntimeParameterStore;
import com.finance.billsim.web.ParameterConfigController;
import java.time.LocalTime;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "spring.datasource.url=jdbc:h2:mem:billsim-business-window;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
class BusinessWindowConfigIntegrationTest {
    private static final String DAYTIME_KEY = "business.window.daytime";
    private static final String CUTOFF_KEY = "business.window.cutoff";

    @Autowired
    private ParameterConfigController controller;

    @Autowired
    private BusinessWindowPolicy windowPolicy;

    @Autowired
    private RuntimeParameterStore store;

    /**
     * 参数配置接口保存窗口和截止时点后写入运行参数表，并能被新建策略重新加载。
     */
    @Test
    void savesBusinessWindowToDatabaseAndReloads() {
        Map<String, Object> saved = controller.updateBusinessWindow(
            "09:30",
            "16:45",
            "16:20"
        );

        assertThat(saved.get("daytimeStart")).isEqualTo("09:30");
        assertThat(saved.get("daytimeEnd")).isEqualTo("16:45");
        assertThat(saved.get("settlementCutoff")).isEqualTo("16:20");
        assertThat(store.find(DAYTIME_KEY)).isEqualTo("09:30-16:45");
        assertThat(store.find(CUTOFF_KEY)).isEqualTo("16:20");

        BusinessWindowPolicy reloaded = new BusinessWindowPolicy(
            store,
            "08:00",
            "17:30",
            "17:00"
        );
        assertThat(reloaded.getDaytimeStart()).isEqualTo(LocalTime.of(9, 30));
        assertThat(reloaded.getDaytimeEnd()).isEqualTo(LocalTime.of(16, 45));
        assertThat(reloaded.getSettlementCutoff())
            .isEqualTo(LocalTime.of(16, 20));
    }

    /**
     * 开始时间晚于结束时间时接口必须拒绝，且不覆盖已保存的窗口。
     */
    @Test
    void rejectsInvalidBusinessWindow() {
        assertThatThrownBy(() ->
            controller.updateBusinessWindow("18:00", "09:00", "17:00")
        )
            .isInstanceOf(BusinessValidationException.class)
            .satisfies(exception -> assertThat(
                ((BusinessValidationException) exception).getCode()
            ).isEqualTo("BUSINESS_WINDOW_INVALID"));
        assertThat(store.find(DAYTIME_KEY)).isNotEqualTo("18:00-09:00");
    }
}
