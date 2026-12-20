package com.finance.billsim.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.finance.billsim.config.SimulatorProperties;
import org.junit.jupiter.api.Test;

/**
 * 运行环境名称接口单元测试。
 *
 * <p>覆盖默认值、标准环境覆盖、项目自定义名称和空白值回退四种情况，不启动 Spring 上下文。
 */
class SystemEnvironmentControllerTest {

    @Test
    void returnsConfiguredEnvironmentNameWithDevFallback() {
        SimulatorProperties properties = new SimulatorProperties();
        SystemEnvironmentController controller =
            new SystemEnvironmentController(properties);

        assertThat(controller.environment().get("environmentName"))
            .isEqualTo("DEV");

        properties.setEnvironmentName(" UAT ");
        assertThat(controller.environment().get("environmentName"))
            .isEqualTo("UAT");

        properties.setEnvironmentName(" 中开财司DEV ");
        assertThat(controller.environment().get("environmentName"))
            .isEqualTo("中开财司DEV");

        properties.setEnvironmentName("TMS3.0 ST");
        assertThat(controller.environment().get("environmentName"))
            .isEqualTo("TMS3.0 ST");

        properties.setEnvironmentName("   ");
        assertThat(controller.environment().get("environmentName"))
            .isEqualTo("DEV");
    }
}
