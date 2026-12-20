package com.finance.billsim.service;

import com.sun.management.OperatingSystemMXBean;
import com.zaxxer.hikari.HikariDataSource;
import com.zaxxer.hikari.HikariPoolMXBean;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.lang.management.MemoryUsage;
import java.lang.management.RuntimeMXBean;
import java.lang.management.ThreadMXBean;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * 模拟器进程与数据库连接池的只读资源快照。
 *
 * <p><b>职责契约：</b>展示边界：只读取 JVM、操作系统和连接池的运行时指标并组装成页面可展示的
 * 结构，不采集业务数据、不修改任何状态，也不依赖特定操作系统。
 * <p><b>结构说明：</b>指标来源为 {@link ManagementFactory} 的运行时/内存/线程 MXBean、
 * {@code com.sun.management.OperatingSystemMXBean} 的 CPU 与物理内存，以及 Hikari 的
 * {@link HikariPoolMXBean}；进程常驻内存优先读 Linux 的 {@code /proc/self/status}，
 * 读不到时回退 JDK 提供的虚拟内存大小并标记来源。
 * <p><b>采样说明：</b>页面 5 秒轮询只能看到瞬时值，而单次查询通常只占用连接几毫秒，
 * 连接池“活跃”在快照里往往就是 0。为此本服务额外用 1 秒定时采样维护活跃连接峰值，
 * 提供“最近 1 分钟峰值”和“累计峰值”，让一次真实查询也能在监控里留下痕迹。
 * <p><b>关键不变量：</b>所有接口返回值为纯只读快照；单项指标不可用时返回 null 而不是抛出异常，
 * 避免监控组件拖垮页面；不读取也不暴露任何密钥、连接串或业务数据。
 */
@Service
public class SystemMetricsService {
    private static final long BYTES_PER_MB = 1024L * 1024L;
    private static final String PROCESS_MEMORY_PATH = "/proc/self/status";
    private static final int RECENT_SAMPLE_SIZE = 60;

    private final DataSource dataSource;
    private final AtomicInteger activePeak = new AtomicInteger();
    private final AtomicInteger recentCursor = new AtomicInteger();
    private final int[] recentActiveSamples = new int[RECENT_SAMPLE_SIZE];

    /**
     * 构造资源快照服务并保存数据源。
     *
     * <p>实现要点：只保存注入的数据源引用，构造器不建立连接、不读取文件。
     *
     * @param dataSource 应用数据源，用于读取连接池运行指标。
     */
    public SystemMetricsService(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    /**
     * 每秒采样一次连接池活跃数，维护近期峰值。
     *
     * <p>实现要点：页面轮询是 5 秒一次的点采样，单条查询只有几毫秒，几乎采不到活跃连接；
     * 这里以 1 秒粒度记录峰值，供快照展示“最近 1 分钟峰值”和“累计峰值”。
     */
    @Scheduled(fixedDelayString = "${simulator.metrics-sample-interval-ms:1000}")
    public void capturePoolActivity() {
        HikariPoolMXBean pool = poolBean();
        if (pool == null) {
            return;
        }
        int active = pool.getActiveConnections();
        activePeak.accumulateAndGet(active, Math::max);
        int index = recentCursor.getAndUpdate(
            current -> (current + 1) % RECENT_SAMPLE_SIZE
        );
        recentActiveSamples[index] = active;
    }

    /**
     * 采集一次进程、操作系统和连接池的资源快照。
     *
     * <p>实现要点：逐项读取 JVM MXBean 和连接池计数，任何单项异常都退化为 null，
     * 保证接口始终返回可用结构。
     *
     * @return 返回资源快照字段，键名固定供前端直接展示。
     */
    public Map<String, Object> snapshot() {
        java.lang.management.OperatingSystemMXBean base =
            ManagementFactory.getOperatingSystemMXBean();
        RuntimeMXBean runtime = ManagementFactory.getRuntimeMXBean();
        MemoryMXBean memory = ManagementFactory.getMemoryMXBean();
        ThreadMXBean threads = ManagementFactory.getThreadMXBean();

        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("osName", base.getName());
        result.put("osArch", base.getArch());
        result.put("osVersion", base.getVersion());
        result.put("processorCount", base.getAvailableProcessors());
        result.put("javaVersion", System.getProperty("java.version"));
        result.put("uptimeSeconds", runtime.getUptime() / 1000L);
        result.put("threadCount", threads.getThreadCount());
        result.put("peakThreadCount", threads.getPeakThreadCount());
        result.put("systemLoadAverage", positive(base.getSystemLoadAverage()));

        MemoryUsage heap = memory.getHeapMemoryUsage();
        MemoryUsage nonHeap = memory.getNonHeapMemoryUsage();
        long heapUsed = heap.getUsed();
        long heapMax = heap.getMax();
        result.put("heapUsedMb", toMb(heapUsed));
        result.put("heapCommittedMb", toMb(heap.getCommitted()));
        result.put("heapMaxMb", heapMax > 0 ? toMb(heapMax) : null);
        result.put("heapUsedPercent", percent(heapUsed, heapMax));
        result.put("nonHeapUsedMb", toMb(nonHeap.getUsed()));

        OperatingSystemMXBean operatingSystem = base instanceof OperatingSystemMXBean
            ? (OperatingSystemMXBean) base
            : null;
        if (operatingSystem != null) {
            result.put(
                "processCpuPercent",
                percent(operatingSystem.getProcessCpuLoad())
            );
            result.put(
                "systemCpuPercent",
                percent(operatingSystem.getSystemCpuLoad())
            );
            result.put(
                "systemMemoryTotalMb",
                toMb(operatingSystem.getTotalPhysicalMemorySize())
            );
            result.put(
                "systemMemoryFreeMb",
                toMb(operatingSystem.getFreePhysicalMemorySize())
            );
        } else {
            result.put("processCpuPercent", null);
            result.put("systemCpuPercent", null);
            result.put("systemMemoryTotalMb", null);
            result.put("systemMemoryFreeMb", null);
        }

        Long residentMb = readResidentMemoryMb();
        if (residentMb != null) {
            result.put("processMemoryMb", residentMb);
            result.put("processMemorySource", "RSS");
        } else if (operatingSystem != null) {
            result.put(
                "processMemoryMb",
                toMb(operatingSystem.getCommittedVirtualMemorySize())
            );
            result.put("processMemorySource", "VIRTUAL");
        } else {
            result.put("processMemoryMb", null);
            result.put("processMemorySource", null);
        }

        result.put("db", databasePool());
        result.put("collectedAt", System.currentTimeMillis());
        return result;
    }

    /**
     * 读取连接池运行指标。
     *
     * <p>实现要点：数据源可能是 {@link DelegatingDataSource} 包装，先逐层解包再判断是否为
     * {@link HikariDataSource}；非 Hikari 数据源返回空对象而不是报错。
     *
     * @return 返回连接池的活跃、空闲、总数、上限和等待线程数。
     */
    private Map<String, Object> databasePool() {
        Map<String, Object> pool = new LinkedHashMap<String, Object>();
        DataSource target = unwrap(dataSource);
        if (!(target instanceof HikariDataSource)) {
            return pool;
        }
        HikariDataSource hikari = (HikariDataSource) target;
        pool.put("poolName", hikari.getPoolName());
        pool.put("maximumPoolSize", hikari.getMaximumPoolSize());
        pool.put("minimumIdle", hikari.getMinimumIdle());
        HikariPoolMXBean mxBean = hikari.getHikariPoolMXBean();
        if (mxBean == null) {
            return pool;
        }
        pool.put("active", mxBean.getActiveConnections());
        pool.put("idle", mxBean.getIdleConnections());
        pool.put("total", mxBean.getTotalConnections());
        pool.put("waiting", mxBean.getThreadsAwaitingConnection());
        pool.put("activePeak", activePeak.get());
        pool.put("activeRecentPeak", recentActivePeak());
        return pool;
    }

    /**
     * 返回最近一分钟窗口内采样到的最大活跃连接数。
     *
     * <p>实现要点：只读取环形数组，不做精确排序；并发写入时取到稍旧的值不影响展示。
     *
     * @return 最近采样窗口内的活跃连接峰值。
     */
    private int recentActivePeak() {
        int peak = 0;
        for (int sample : recentActiveSamples) {
            if (sample > peak) {
                peak = sample;
            }
        }
        return peak;
    }

    /**
     * 取出连接池 MXBean，非 Hikari 数据源返回 null。
     *
     * @return 返回 Hikari 连接池 MXBean；不可用时返回 null。
     */
    private HikariPoolMXBean poolBean() {
        DataSource target = unwrap(dataSource);
        if (!(target instanceof HikariDataSource)) {
            return null;
        }
        return ((HikariDataSource) target).getHikariPoolMXBean();
    }

    /**
     * 逐层解包 Spring 的数据源代理。
     *
     * <p>实现要点：只处理 {@link DelegatingDataSource} 链，遇到其他类型立即返回，避免死循环。
     *
     * @param source 原始数据源。
     *
     * @return 返回最内层可识别的数据源。
     */
    private DataSource unwrap(DataSource source) {
        DataSource current = source;
        int guard = 0;
        while (current instanceof DelegatingDataSource && guard < 8) {
            current = ((DelegatingDataSource) current).getTargetDataSource();
            guard++;
        }
        return current;
    }

    /**
     * 读取当前进程的常驻内存（RSS）。
     *
     * <p>实现要点：仅 Linux 提供 `/proc/self/status`，解析 `VmRSS` 的 kB 值；文件不存在、
     * 无权限或格式不符时返回 null，由调用方回退到 JDK 虚拟内存指标。
     *
     * @return 返回常驻内存 MB 数；不可用时返回 null。
     */
    private Long readResidentMemoryMb() {
        Path path = Paths.get(PROCESS_MEMORY_PATH);
        if (!Files.isReadable(path)) {
            return null;
        }
        try {
            List<String> lines = Files.readAllLines(path, StandardCharsets.UTF_8);
            for (String line : lines) {
                if (!line.startsWith("VmRSS:")) {
                    continue;
                }
                String digits = line.replaceAll("[^0-9]", "");
                if (digits.isEmpty()) {
                    return null;
                }
                return Long.parseLong(digits) / 1024L;
            }
            return null;
        } catch (IOException exception) {
            return null;
        }
    }

    /**
     * 把字节数换算为 MB。
     *
     * @param bytes 字节数，允许为负数表示不可用。
     *
     * @return 返回四舍五入后的 MB 数；负数返回 null。
     */
    private Long toMb(long bytes) {
        if (bytes < 0) {
            return null;
        }
        return bytes / BYTES_PER_MB;
    }

    /**
     * 把 0~1 的占用率换算为保留一位小数的百分比。
     *
     * @param load 0~1 的占用率，负数或 NaN 表示不可用。
     *
     * @return 返回百分比数值；不可用时返回 null。
     */
    private Double percent(double load) {
        if (Double.isNaN(load) || load < 0) {
            return null;
        }
        return Math.round(load * 1000.0) / 10.0;
    }

    /**
     * 计算已用与上限的百分比。
     *
     * @param used 已用字节数。
     * @param max 上限字节数，非正数表示没有上限。
     *
     * @return 返回百分比数值；没有上限时返回 null。
     */
    private Double percent(long used, long max) {
        if (max <= 0 || used < 0) {
            return null;
        }
        return Math.round(used * 1000.0 / max) / 10.0;
    }

    /**
     * 过滤不可用的负载值。
     *
     * @param value 系统平均负载，Windows 返回 -1。
     *
     * @return 返回非负负载；不可用时返回 null。
     */
    private Double positive(double value) {
        return value < 0 ? null : value;
    }
}
