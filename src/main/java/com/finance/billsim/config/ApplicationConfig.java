package com.finance.billsim.config;

import java.time.Clock;
import java.util.concurrent.TimeUnit;
import org.apache.http.client.config.RequestConfig;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.impl.client.HttpClients;
import org.apache.http.impl.conn.PoolingHttpClientConnectionManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 注册业务时钟、HTTP 客户端和本地前端 CORS 配置。
 *
 * <p><b>职责契约：</b>配置边界：本类只描述进程级参数或装配基础组件，不承载票据业务状态；配置值缺失时应使用明确缺省值或在启动阶段快速失败。
 * <p><b>结构说明：</b>可配置字段包括 配置属性；缺省值应适合本地仿真，同时允许生产部署覆盖。
 * <p><b>关键不变量：</b>敏感凭据不得写入日志；运行参数应可通过外部配置覆盖。
 */
@Configuration
public class ApplicationConfig {

    /**
     * 创建统一业务时钟 Bean，供各服务取当前日期和时间。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @return 返回 `Clock` 类型的处理结果。
     */
    @Bean
    public Clock clock() {
        return Clock.system(java.time.ZoneId.of("Asia/Shanghai"));
    }

    /**
     * 创建带连接和读取超时的下行 HTTP 客户端，供 Outbox 投递复用。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @return 返回 `RestTemplate` 类型的处理结果。
     */
    @Bean
    public RestTemplate restTemplate(SimulatorProperties properties) {
        // 下行接口使用带连接池与明确超时的 HTTP 客户端，避免多渠道投递互相阻塞或连接无法复用。
        int connectTimeoutMs = (int) properties.getOutboxConnectTimeoutMs();
        int readTimeoutMs = (int) properties.getOutboxReadTimeoutMs();
        PoolingHttpClientConnectionManager connectionManager =
            new PoolingHttpClientConnectionManager();
        connectionManager.setMaxTotal(128);
        connectionManager.setDefaultMaxPerRoute(64);
        RequestConfig requestConfig = RequestConfig.custom()
            .setConnectTimeout(connectTimeoutMs)
            .setConnectionRequestTimeout(connectTimeoutMs)
            .setSocketTimeout(readTimeoutMs)
            .build();
        CloseableHttpClient httpClient = HttpClients.custom()
            .setConnectionManager(connectionManager)
            .setDefaultRequestConfig(requestConfig)
            .evictIdleConnections(30, TimeUnit.SECONDS)
            .evictExpiredConnections()
            .disableAutomaticRetries()
            .build();
        return new RestTemplate(new HttpComponentsClientHttpRequestFactory(httpClient));
    }

    /**
     * 配置 Web 跨域规则，开放管理端所需的 HTTP 方法和来源。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @return 返回 `WebMvcConfigurer` 类型的处理结果。
     */
    @Bean
    public WebMvcConfigurer corsConfigurer() {
        return new WebMvcConfigurer() {
            /**
             * 新增`CorsMappings`记录，并补齐主键、时间或状态等持久化字段。
             *
             * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
             *
             * @param registry registry对象，类型为 `CorsRegistry`，作为“addCorsMappings”处理的输入。
             */
            @Override
            public void addCorsMappings(CorsRegistry registry) {
                registry.addMapping("/api/**")
                    .allowedOrigins(
                        "http://localhost:5173",
                        "http://127.0.0.1:5173"
                    )
                    .allowedMethods("GET", "POST", "PUT", "DELETE", "OPTIONS");
                registry.addMapping("/dev/**")
                    .allowedOrigins(
                        "http://localhost:5173",
                        "http://127.0.0.1:5173"
                    )
                    .allowedMethods("GET", "POST", "OPTIONS");
            }
        };
    }
}
