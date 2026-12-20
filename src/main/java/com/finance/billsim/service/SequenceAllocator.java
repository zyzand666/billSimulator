package com.finance.billsim.service;

import com.finance.billsim.config.DatabaseCompatibilityProperties;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import javax.annotation.PreDestroy;
import org.springframework.boot.autoconfigure.jdbc.DataSourceProperties;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 使用独立有界数据库连接池按块分配业务编号，避免序列行锁被业务事务长期持有。
 *
 * <p><b>职责契约：</b>业务边界：本类只负责 `sim_sequence` 的块分配和内存发号，不参与票据状态、
 * 报文幂等或 Outbox 事务；块分配使用独立极小 Hikari 子池，既不占用请求线程上已经绑定的业务事务连接，
 * 又严格限制物理会话上限并支持排队复用。
 * <p><b>结构说明：</b>核心协作者包括独立 `sequenceDataSource`（上限 2、空闲自动归零）、
 * `jdbcTemplate`、`transactionTemplate` 和按序列名缓存的 `blocks`；主要入口为 `next`。
 * 每个序列每次从数据库领取 100 个值，进程重启会丢弃未使用的号段。
 * <p><b>关键不变量：</b>同一序列返回值唯一且递增；业务事务回滚不会回滚已分配号段，允许编号空洞，
 * 但不能重复；序列子池物理连接数始终不超过上限且在容器关闭时释放。
 */
@Service
public class SequenceAllocator implements SequenceSource, AutoCloseable {
    private static final int BLOCK_SIZE = 100;
    private static final String SEQUENCE_POOL_NAME = "HikariPool-Sequence";
    private static final int SEQUENCE_MAX_POOL_SIZE = 2;
    private static final int SEQUENCE_MIN_IDLE = 0;
    private static final long SEQUENCE_IDLE_TIMEOUT_MS = 60_000L;
    private static final long SEQUENCE_MAX_LIFETIME_MS = 600_000L;
    private static final long SEQUENCE_CONNECTION_TIMEOUT_MS = 15_000L;
    private static final long SEQUENCE_VALIDATION_TIMEOUT_MS = 5_000L;
    private static final Pattern SAFE_SEQUENCE_NAME = Pattern.compile("[A-Za-z0-9_]{1,64}");

    private final HikariDataSource sequenceDataSource;
    private final JdbcTemplate jdbcTemplate;
    private final TransactionTemplate transactionTemplate;
    private final Map<String, Block> blocks = new ConcurrentHashMap<String, Block>();
    private final ConcurrentHashMap<String, Object> sequenceLocks =
        new ConcurrentHashMap<String, Object>();

    /**
     * 使用主数据源相同的 JDBC 参数创建独立有界发号子池。
     *
     * <p>实现要点：独立子池不进入主 Hikari 池，避免持有业务事务连接时再申请连接造成池死锁；
     * 同时把最大连接数严格收敛为 2、最小空闲设为 0（空闲 60 秒自动释放），避免无池化直连在
     * 达梦 DM8 等会话配额偏紧环境下瞬时打满会话或直接抛 `Exceed maximum session limitation`。
     * PostgreSQL/GaussDB 使用 JDBC 连接属性 `currentSchema`；达梦 DM8 在 URL 未带 `schema=`
     * 时通过 `connectionInitSql` 执行 `SET SCHEMA`。
     *
     * @param properties 主数据源配置。
     * @param databaseProperties 数据库 schema 配置；独立子池必须显式使用同一个
     *     `currentSchema` 或 `SET SCHEMA`，不能只依赖主池的 `connection-init-sql`。
     */
    public SequenceAllocator(
        DataSourceProperties properties,
        DatabaseCompatibilityProperties databaseProperties
    ) {
        HikariConfig config = new HikariConfig();
        config.setPoolName(SEQUENCE_POOL_NAME);
        if (properties.getDriverClassName() != null
            && !properties.getDriverClassName().trim().isEmpty()) {
            config.setDriverClassName(properties.getDriverClassName());
        }
        config.setJdbcUrl(properties.getUrl());
        config.setUsername(properties.getUsername());
        config.setPassword(properties.getPassword());
        config.setMaximumPoolSize(SEQUENCE_MAX_POOL_SIZE);
        config.setMinimumIdle(SEQUENCE_MIN_IDLE);
        config.setIdleTimeout(SEQUENCE_IDLE_TIMEOUT_MS);
        config.setMaxLifetime(SEQUENCE_MAX_LIFETIME_MS);
        config.setConnectionTimeout(SEQUENCE_CONNECTION_TIMEOUT_MS);
        config.setValidationTimeout(SEQUENCE_VALIDATION_TIMEOUT_MS);
        // 延迟建连：启动期不预占物理会话，仅在首次发号时按需建连。
        config.setInitializationFailTimeout(-1L);

        String schema = databaseProperties == null
            ? null
            : databaseProperties.getSchema();
        String vendor = databaseProperties == null
            ? ""
            : databaseProperties.getVendor();
        boolean dameng = "dameng".equalsIgnoreCase(vendor) || "dm".equalsIgnoreCase(vendor);
        boolean schemaInUrl = properties.getUrl() != null
            && properties.getUrl().toLowerCase(Locale.ROOT).contains("schema=");
        if (dameng && !schemaInUrl && schema != null && !schema.trim().isEmpty()) {
            config.setConnectionInitSql(
                "SET SCHEMA \"" + schema.trim().replace("\"", "\"\"") + "\""
            );
        } else if (!dameng && schema != null && !schema.trim().isEmpty()) {
            config.addDataSourceProperty("currentSchema", schema.trim());
        }

        this.sequenceDataSource = new HikariDataSource(config);
        this.jdbcTemplate = new JdbcTemplate(this.sequenceDataSource);
        this.transactionTemplate = new TransactionTemplate(
            new DataSourceTransactionManager(this.sequenceDataSource)
        );
    }

    /**
     * 容器关闭时释放独立发号连接池，避免重启或测试上下文切换残留数据库连接与后台线程。
     */
    @Override
    @PreDestroy
    public void close() {
        if (!sequenceDataSource.isClosed()) {
            sequenceDataSource.close();
        }
    }

    /**
     * 供同包单测核验序列子池上限与生命周期配置。
     *
     * @return 序列专用独立 HikariDataSource。
     */
    HikariDataSource sequenceDataSource() {
        return sequenceDataSource;
    }

    /**
     * 取得指定序列的下一个值。
     *
     * <p>实现要点：优先从当前号段取值；号段耗尽时在独立事务中锁定 `sim_sequence` 行并一次性
     * 前进 100，随后在内存中发号。序列名来自应用常量或日期，调用前仍做白名单校验。
     *
     * <p>失败语义：序列名非法时抛出 IllegalArgumentException；数据库分配失败时向上抛出，
     * 由上层业务事务回滚。
     *
     * @param sequenceName 序列名称；调用前已按 `[A-Za-z0-9_]` 白名单校验，长度不超过 64。
     *
     * @return 下一个序列值。
     */
    @Override
    public long next(String sequenceName) {
        if (sequenceName == null
            || !SAFE_SEQUENCE_NAME.matcher(sequenceName).matches()) {
            throw new IllegalArgumentException("非法序列名：" + sequenceName);
        }
        Object lock = sequenceLocks.computeIfAbsent(sequenceName, key -> new Object());
        synchronized (lock) {
            Block block = blocks.get(sequenceName);
            if (block == null || !block.hasNext()) {
                block = allocate(sequenceName);
                blocks.put(sequenceName, block);
            }
            return block.next();
        }
    }

    /**
     * 校准指定序列的持久化水位，使其不低于目标表当前最大主键，避免存量数据触发唯一主键冲突。
     *
     * <p>实现要点：在独立事务中确保序列行存在并锁定行记录，仅当数据库当前值小于 `minimumValue` 时推进水位；
     * 若进程内已缓存的号段下一待发值不大于 `minimumValue`，同步移除旧号段，强制下次发号重新分配。
     *
     * <p>失败语义：序列名非法时抛出 IllegalArgumentException；数据库首次竞争插行失败时重试一次。
     *
     * @param sequenceName 序列名称；按 `[A-Za-z0-9_]` 白名单校验，长度不超过 64。
     * @param minimumValue 需要保证的最小水位；小于等于 0 时不执行数据库写入。
     */
    @Override
    public void ensureAtLeast(String sequenceName, long minimumValue) {
        if (sequenceName == null
            || !SAFE_SEQUENCE_NAME.matcher(sequenceName).matches()) {
            throw new IllegalArgumentException("非法序列名：" + sequenceName);
        }
        if (minimumValue <= 0L) {
            return;
        }
        Object lock = sequenceLocks.computeIfAbsent(sequenceName, key -> new Object());
        synchronized (lock) {
            try {
                advanceFloorOnce(sequenceName, minimumValue);
            } catch (DataAccessException firstFailure) {
                advanceFloorOnce(sequenceName, minimumValue);
            }
            Block cached = blocks.get(sequenceName);
            if (cached != null && cached.next <= minimumValue) {
                blocks.remove(sequenceName);
            }
        }
    }

    /**
     * 在独立事务内把指定序列水位推进到不低于 `minimumValue`。
     *
     * <p>实现要点：兼容 PostgreSQL、GaussDB、达梦 DM8 和 H2；使用 `FOR UPDATE` 行锁保护水位推进，
     * 绝不把已有高水位向低值回退。
     *
     * @param sequenceName 已校验的序列名称。
     * @param minimumValue 目标最小水位。
     */
    private void advanceFloorOnce(String sequenceName, long minimumValue) {
        transactionTemplate.execute(status -> {
            jdbcTemplate.update(
                "INSERT INTO sim_sequence (sequence_name, sequence_value) "
                    + "SELECT ?, ? WHERE NOT EXISTS ("
                    + "SELECT 1 FROM sim_sequence WHERE sequence_name = ?)",
                sequenceName,
                minimumValue,
                sequenceName
            );
            Long current = jdbcTemplate.queryForObject(
                "SELECT sequence_value FROM sim_sequence "
                    + "WHERE sequence_name = ? FOR UPDATE",
                Long.class,
                sequenceName
            );
            if (current == null || current < minimumValue) {
                jdbcTemplate.update(
                    "UPDATE sim_sequence SET sequence_value = ? WHERE sequence_name = ?",
                    minimumValue,
                    sequenceName
                );
            }
            return null;
        });
    }

    /**
     * 在独立事务中为指定序列领取一个号段。
     *
     * <p>实现要点：先确保序列行存在，再用 `FOR UPDATE` 锁定并读取当前值，把数据库值一次性
     * 前进一个号段后提交；并发进程只会拿到不同号段。首次插入竞争失败时重试一次。
     *
     * @param sequenceName 序列名称；调用前已按 `[A-Za-z0-9_]` 白名单校验，长度不超过 64。
     *
     * @return 新领取的号段。
     */
    private Block allocate(String sequenceName) {
        try {
            return allocateOnce(sequenceName);
        } catch (DataAccessException firstFailure) {
            // 多进程同时首次创建序列行时，唯一键冲突后重试即可命中已存在的行。
            return allocateOnce(sequenceName);
        }
    }

    /**
     * 执行一次号段分配事务。
     *
     * <p>实现要点：`INSERT ... WHERE NOT EXISTS` 兼容 PostgreSQL、GaussDB 和 H2；`FOR UPDATE`
     * 只在此短事务内持有，不会延伸到业务事务提交。
     *
     * @param sequenceName 序列名称；调用前已按 `[A-Za-z0-9_]` 白名单校验，长度不超过 64。
     *
     * @return 新领取的号段。
     */
    private Block allocateOnce(String sequenceName) {
        Block block = transactionTemplate.execute(status -> {
            jdbcTemplate.update(
                "INSERT INTO sim_sequence (sequence_name, sequence_value) "
                    + "SELECT ?, 0 WHERE NOT EXISTS ("
                    + "SELECT 1 FROM sim_sequence WHERE sequence_name = ?)",
                sequenceName,
                sequenceName
            );
            Long current = jdbcTemplate.queryForObject(
                "SELECT sequence_value FROM sim_sequence "
                    + "WHERE sequence_name = ? FOR UPDATE",
                Long.class,
                sequenceName
            );
            long base = current == null ? 0L : current;
            long end = base + BLOCK_SIZE;
            jdbcTemplate.update(
                "UPDATE sim_sequence SET sequence_value = ? WHERE sequence_name = ?",
                end,
                sequenceName
            );
            return new Block(base + 1, end);
        });
        if (block == null) {
            throw new IllegalStateException("序列号段分配失败：" + sequenceName);
        }
        return block;
    }

    /**
     * 进程内号段，负责把数据库号段逐个发完。
     *
     * <p><b>职责契约：</b>业务边界：本类型只保存号段起止和下一个待发值，不访问数据库。
     * <p><b>结构说明：</b>字段包括 `next` 和 `end`；主要入口为 `hasNext` 和 `next`。
     * <p><b>关键不变量：</b>发号不超过号段上界；超出后返回大于上界的值，由调用方重新分配。
     */
    private static final class Block {
        private long next;
        private final long end;

        /**
         * 构造一个号段。
         *
         * @param start 号段起始值。
         * @param end 号段结束值（含）。
         */
        Block(long start, long end) {
            this.next = start;
            this.end = end;
        }

        /**
         * 判断号段是否还有未发放的值。
         *
         * @return 还有剩余值时返回 true。
         */
        boolean hasNext() {
            return next <= end;
        }

        /**
         * 取出下一个值。
         *
         * @return 下一个值。
         */
        long next() {
            return next++;
        }
    }
}
