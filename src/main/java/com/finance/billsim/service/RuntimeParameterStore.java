package com.finance.billsim.service;

import com.finance.billsim.domain.RuntimeParameterRecord;
import com.finance.billsim.persistence.mapper.RuntimeParameterMapper;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

/**
 * 运行参数的数据库存储。
 *
 * <p><b>职责契约：</b>持久化编排边界：本类只负责 `sim_runtime_parameter` 的读取和写入，
 * 不解释参数含义；参数默认值、取值范围和业务开关由 `InboundValidationPolicy`、
 * `SchedulerRuntimePolicy` 解释。
 * <p><b>结构说明：</b>`find` 按参数键读取字符串值；`put` 先更新、未命中再插入，并刷新
 * `updated_at`。参数配置页和自动任务开关都通过本类落库，不再写运行目录下的 properties 文件。
 * <p><b>关键不变量：</b>数据库写入失败必须抛给调用方，页面不得显示未生效的成功状态；
 * 参数键唯一，并发插入撞唯一键时回退为更新。
 */
@Service
public class RuntimeParameterStore {
    private static final long CACHE_TTL_MS = 5_000L;

    private final RuntimeParameterMapper mapper;
    private final Clock clock;
    private final ConcurrentHashMap<String, CachedValue> keyCache =
        new ConcurrentHashMap<String, CachedValue>();
    private final ConcurrentHashMap<String, CachedPrefixMap> prefixCache =
        new ConcurrentHashMap<String, CachedPrefixMap>();

    /**
     * 构造运行参数存储。
     *
     * <p>实现要点：保存持久化接口和统一时钟；构造阶段不访问数据库。
     *
     * @param mapper 运行参数 MyBatis 映射。
     * @param clock 统一业务时钟，用于刷新 `updated_at`。
     */
    public RuntimeParameterStore(RuntimeParameterMapper mapper, Clock clock) {
        this.mapper = mapper;
        this.clock = clock;
    }

    /**
     * 按参数键读取字符串值。
     *
     * <p>实现要点：键不存在时返回 null，由调用方应用配置默认值。
     *
     * @param key 运行参数键。
     *
     * @return 参数值；未保存时返回 null。
     */
    public String find(String key) {
        if (key == null || key.isEmpty()) {
            return null;
        }
        long nowMs = System.currentTimeMillis();
        CachedValue cached = keyCache.get(key);
        if (cached != null && nowMs - cached.loadedAtMs < CACHE_TTL_MS) {
            return cached.value;
        }
        RuntimeParameterRecord record = mapper.findByKey(key);
        String value = record == null ? null : record.getParamValue();
        keyCache.put(key, new CachedValue(value, nowMs));
        return value;
    }

    /**
     * 按参数键前缀读取全部匹配的参数键值对。
     *
     * <p>实现要点：返回有序键值对映射拷贝；前缀为空时返回空映射；内置 5 秒本地缓存，写入时即时失效。
     *
     * @param prefix 参数键前缀。
     *
     * @return 匹配的键值映射。
     */
    public Map<String, String> findByPrefix(String prefix) {
        Map<String, String> result = new LinkedHashMap<String, String>();
        if (prefix == null || prefix.isEmpty()) {
            return result;
        }
        long nowMs = System.currentTimeMillis();
        CachedPrefixMap cached = prefixCache.get(prefix);
        if (cached != null && nowMs - cached.loadedAtMs < CACHE_TTL_MS) {
            result.putAll(cached.values);
            return result;
        }
        List<RuntimeParameterRecord> records = mapper.findByKeyPrefix(prefix);
        if (records != null) {
            for (RuntimeParameterRecord record : records) {
                if (record != null && record.getParamKey() != null && record.getParamValue() != null) {
                    result.put(record.getParamKey(), record.getParamValue());
                }
            }
        }
        prefixCache.put(prefix, new CachedPrefixMap(new LinkedHashMap<String, String>(result), nowMs));
        return result;
    }

    /** 主动清空本地运行参数缓存。 */
    public void clearCache() {
        keyCache.clear();
        prefixCache.clear();
    }

    /**
     * 删除指定运行参数键，用于清空运行时覆盖项。
     *
     * <p>实现要点：在同步块内直接执行按主键删除，兼容达梦等将空串视为 NULL 的数据库；删除后立即更新本地缓存。
     *
     * @param key 待删除的运行参数键。
     */
    public synchronized void delete(String key) {
        if (key == null || key.isEmpty()) {
            return;
        }
        mapper.deleteByKey(key);
        keyCache.put(key, new CachedValue(null, System.currentTimeMillis()));
        prefixCache.clear();
    }

    /**
     * 保存参数值，存在则更新、不存在则插入；值为空时删除对应键。
     *
     * <p>实现要点：在同步块内先处理空值删除，再尝试更新，受影响行数为 0 时插入；并发插入撞上唯一键时
     * 回退为更新。数据库异常直接抛给调用方，成功后立即刷新本地缓存。
     *
     * @param key 运行参数键。
     * @param value 参数值字符串。
     */
    public synchronized void put(String key, String value) {
        if (value == null || value.isEmpty()) {
            delete(key);
            return;
        }
        LocalDateTime now = LocalDateTime.now(clock);
        int updated = mapper.updateValue(key, value, now);
        if (updated > 0) {
            keyCache.put(key, new CachedValue(value, System.currentTimeMillis()));
            prefixCache.clear();
            return;
        }
        RuntimeParameterRecord record = new RuntimeParameterRecord();
        record.setParamKey(key);
        record.setParamValue(value);
        record.setUpdatedAt(now);
        try {
            mapper.insert(record);
        } catch (DuplicateKeyException exception) {
            mapper.updateValue(key, value, now);
        }
        keyCache.put(key, new CachedValue(value, System.currentTimeMillis()));
        prefixCache.clear();
    }

    private static final class CachedValue {
        final String value;
        final long loadedAtMs;

        CachedValue(String value, long loadedAtMs) {
            this.value = value;
            this.loadedAtMs = loadedAtMs;
        }
    }

    private static final class CachedPrefixMap {
        final Map<String, String> values;
        final long loadedAtMs;

        CachedPrefixMap(Map<String, String> values, long loadedAtMs) {
            this.values = values;
            this.loadedAtMs = loadedAtMs;
        }
    }
}
