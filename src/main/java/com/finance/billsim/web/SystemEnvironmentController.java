package com.finance.billsim.web;

import com.finance.billsim.config.SimulatorProperties;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 运行环境信息只读接口。
 *
 * <p><b>职责契约：</b>HTTP 边界只暴露部署环境名称，不读取或修改任何票据业务状态。
 * <p><b>结构说明：</b>返回 `environmentName`，供前端左侧品牌区标识 DEV、ST、UAT、REPRD 等标准测试环境，也支持“中开财司DEV”“TMS3.0 ST”等任意项目自定义名称。
 * <p><b>关键不变量：</b>环境名称为空或空白时回退为 `DEV`；该值不参与业务校验，也不得用于鉴权。
 */
@RestController
@RequestMapping("/api/system")
public class SystemEnvironmentController {
    private static final String DEFAULT_ENVIRONMENT_NAME = "DEV";

    private final SimulatorProperties properties;

    /**
     * 构造环境信息接口并保存运行参数。
     *
     * <p>实现要点：只保存只读配置对象，构造器不执行数据库或网络副作用。
     *
     * @param properties 模拟器运行参数。
     */
    public SystemEnvironmentController(SimulatorProperties properties) {
        this.properties = properties;
    }

    /**
     * 返回当前部署环境名称。
     *
     * <p>实现要点：读取 `simulator.environment-name`，去除首尾空白；未配置或空白时返回 `DEV`。
     *
     * @return 返回包含 `environmentName` 的只读结果。
     */
    @GetMapping("/environment")
    public Map<String, Object> environment() {
        String configured = properties.getEnvironmentName();
        String name = configured == null ? "" : configured.trim();
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put(
            "environmentName",
            name.isEmpty() ? DEFAULT_ENVIRONMENT_NAME : name
        );
        return result;
    }
}
