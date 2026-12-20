package com.finance.billsim.service;

import com.finance.billsim.config.DatabaseCompatibilityProperties;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import javax.sql.DataSource;
import org.springframework.stereotype.Service;

/**
 * 数据库产品、驱动和当前 schema 的只读兼容性诊断服务。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `dataSource`、`properties`、`resolveCurrentSchema`、`jdbcProtocol`、`normalize`；主要入口包括 `DatabaseCompatibilityService`、`status`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class DatabaseCompatibilityService {
    private final DataSource dataSource;
    private final DatabaseCompatibilityProperties properties;

    /**
     * 构造 `DatabaseCompatibilityService` 并保存运行期协作者。注入内容包括：datasource对象，类型为 `DataSource`，作为“DatabaseCompatibilityService”处理的输入、properties对象，类型为 `DatabaseCompatibilityProperties`，作为“DatabaseCompatibilityService”处理的输入
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param dataSource datasource对象，类型为 `DataSource`，作为“DatabaseCompatibilityService”处理的输入。
     * @param properties properties对象，类型为 `DatabaseCompatibilityProperties`，作为“DatabaseCompatibilityService”处理的输入。
     */
    public DatabaseCompatibilityService(
        DataSource dataSource,
        DatabaseCompatibilityProperties properties
    ) {
        this.dataSource = dataSource;
        this.properties = properties;
    }

    /**
     * 按业务不变量处理`status`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @return 返回 `Map<String, Object>` 类型的处理结果。
     */
    public Map<String, Object> status() {
        try (Connection connection = dataSource.getConnection()) {
            DatabaseMetaData metadata = connection.getMetaData();
            String productName = metadata.getDatabaseProductName();
            String configuredVendor = normalize(properties.getVendor());
            String currentSchema = resolveCurrentSchema(connection, configuredVendor);
            boolean compatible = supportsProduct(configuredVendor, productName);
            Map<String, Object> result = new LinkedHashMap<String, Object>();
            result.put("configuredVendor", configuredVendor);
            result.put("productName", productName);
            result.put("productVersion", metadata.getDatabaseProductVersion());
            result.put("driverName", metadata.getDriverName());
            result.put("driverVersion", metadata.getDriverVersion());
            result.put("jdbcProtocol", jdbcProtocol(metadata.getURL()));
            result.put("configuredSchema", properties.getSchema());
            result.put("currentSchema", currentSchema);
            result.put(
                "schemaMatches",
                currentSchema == null
                    ? null
                    : properties.getSchema() != null
                        && properties.getSchema().equalsIgnoreCase(currentSchema)
            );
            result.put("compatible", compatible);
            return result;
        } catch (SQLException exception) {
            throw new BusinessValidationException(
                "DATABASE_METADATA_UNAVAILABLE",
                "无法读取数据库兼容性信息：" + exception.getMessage()
            );
        }
    }

    /**
     * 判断 JDBC 产品名是否属于配置声明的数据库族。
     *
     * <p>实现要点：GaussDB 和 openGauss 在 PostgreSQL 兼容模式下可能分别报告
     * 自身名称或 `PostgreSQL`，因此三种名称均视为兼容；达梦 DM8 报告
     * `DM DBMS`，旧驱动或个别版本可能报告 `Dameng`、`DM8`；连接串设置
     * `compatibleMode=Oracle` 时驱动会报告 `Oracle`，同样按达梦兼容处理。
     *
     * @param vendor 配置的数据库族名称。
     * @param productName JDBC 驱动返回的数据库产品名。
     *
     * @return 产品名属于目标数据库族时返回 `true`。
     */
    boolean supportsProduct(String vendor, String productName) {
        String normalizedVendor = normalize(vendor);
        String normalizedProduct = normalize(productName);
        if ("dameng".equals(normalizedVendor) || "dm".equals(normalizedVendor)) {
            return normalizedProduct.contains("dm dbms")
                || normalizedProduct.contains("dameng")
                || normalizedProduct.contains("dm8")
                || normalizedProduct.contains("oracle");
        }
        if ("gaussdb".equals(normalizedVendor)) {
            return normalizedProduct.contains("gauss")
                || normalizedProduct.contains("postgresql");
        }
        if ("postgresql".equals(normalizedVendor)) {
            return normalizedProduct.contains("postgresql");
        }
        if ("h2".equals(normalizedVendor)) {
            return normalizedProduct.contains("h2");
        }
        return true;
    }

    /**
     * 确定`CurrentSchema`的规范值，处理空值、优先级或匹配关系。
     *
     * <p>实现要点：达梦 DM8 的 `Connection.getSchema()` 在部分驱动版本上不一定反映
     * `SET SCHEMA` 之后的会话状态，因此先查 `SYS_CONTEXT('USERENV','CURRENT_SCHEMA')`，
     * 再回退 `SF_GET_SCHEMA_NAME_BY_ID(CURRENT_SCHID)`；PostgreSQL、GaussDB 和 H2
     * 继续使用 JDBC 4.1 的 `getSchema()` 与 `current_schema()`。
     *
     * @param connection connection对象，类型为 `Connection`，作为“resolveCurrentSchema”处理的输入。
     * @param vendor 已规范化的数据库族名称。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String resolveCurrentSchema(Connection connection, String vendor) {
        if ("dameng".equals(vendor) || "dm".equals(vendor)) {
            String schema = querySingleString(
                connection,
                "SELECT SYS_CONTEXT('USERENV','CURRENT_SCHEMA') FROM DUAL"
            );
            if (schema != null && !schema.trim().isEmpty()) {
                return schema;
            }
            schema = querySingleString(
                connection,
                "SELECT SF_GET_SCHEMA_NAME_BY_ID(CURRENT_SCHID) FROM DUAL"
            );
            if (schema != null && !schema.trim().isEmpty()) {
                return schema;
            }
        }
        try {
            String schema = connection.getSchema();
            if (schema != null && !schema.trim().isEmpty()) {
                return schema;
            }
        } catch (SQLException exception) {
            // Some GaussDB driver versions do not implement JDBC 4.1 getSchema.
        }
        return querySingleString(connection, "SELECT current_schema()");
    }

    /**
     * 执行只返回一个字符串值的诊断查询。
     *
     * <p>实现要点：查询失败或没有结果时返回 `null`，由调用方继续尝试下一种兼容写法；
     * 该方法只用于只读诊断，不修改会话或业务数据。
     *
     * @param connection 当前数据库连接。
     * @param sql 只返回单列单行的查询语句。
     *
     * @return 查询结果字符串；失败或无结果时返回 `null`。
     */
    private String querySingleString(Connection connection, String sql) {
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            return resultSet.next() ? resultSet.getString(1) : null;
        } catch (SQLException exception) {
            return null;
        }
    }

    /**
     * 按业务不变量处理`jdbcProtocol`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param url url字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String jdbcProtocol(String url) {
        if (url == null) {
            return null;
        }
        int parameterIndex = url.indexOf('?');
        String base = parameterIndex < 0 ? url : url.substring(0, parameterIndex);
        int firstColon = base.indexOf(':');
        int secondColon = firstColon < 0 ? -1 : base.indexOf(':', firstColon + 1);
        return secondColon < 0 ? base : base.substring(0, secondColon);
    }

    /**
     * 确定`normalize`的规范值，处理空值、优先级或匹配关系。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param value 待规范化、拼接或编码的输入值。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String normalize(String value) {
        return value == null
            ? ""
            : value.trim().toLowerCase(Locale.ROOT);
    }
}
