package com.finance.billsim;

import com.finance.billsim.config.BusinessDateProperties;
import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.config.DayEndProperties;
import java.util.TimeZone;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 票据业务仿真模拟器启动入口。
 *
 * <p><b>职责契约：</b>本类型必须保持单一职责，调用方通过公开契约协作，不得依赖未声明的副作用。
 * <p><b>结构说明：</b>本类型通过 `BillSimulatorApplication` 暴露其声明职责，调用方应依赖稳定契约而不是内部实现细节。
 * <p><b>关键不变量：</b>公开契约、状态变化和失败语义必须与实现保持一致。
 */
@SpringBootApplication
@EnableScheduling
@EnableConfigurationProperties({
    SimulatorProperties.class,
    DayEndProperties.class,
    BusinessDateProperties.class
})
@MapperScan("com.finance.billsim.persistence.mapper")
public class BillSimulatorApplication {
    private static final TimeZone CHINA_TIME_ZONE = TimeZone.getTimeZone("Asia/Shanghai");

    static {
        TimeZone.setDefault(CHINA_TIME_ZONE);
    }

    /**
     * 启动 Spring Boot 进程，装配配置、数据库、业务处理器和 HTTP 服务。
     *
     * <p>实现要点：在 JVM 启动早期把默认时区固定为 Asia/Shanghai，避免 Linux 服务器
     * 因缺少 `-Duser.timezone` 参数导致日终、报文时间和业务日期偏移。
     *
     * @param args args对象，类型为 `String[]`，作为“main”处理的输入。
     */
    public static void main(String[] args) {
        TimeZone.setDefault(CHINA_TIME_ZONE);
        SpringApplication.run(BillSimulatorApplication.class, args);
    }
}
