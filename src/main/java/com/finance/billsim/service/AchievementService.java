package com.finance.billsim.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finance.billsim.domain.AchievementBadgeRecord;
import com.finance.billsim.domain.AchievementProfileRecord;
import com.finance.billsim.domain.DevWorkstationRecord;
import com.finance.billsim.persistence.mapper.AchievementMapper;
import com.finance.billsim.persistence.mapper.DownlinkRoutingMapper;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 按工位固定 IP 保存成就徽章的服务。
 *
 * <p><b>职责契约：</b>业务边界：本类按服务端解析的客户端 IP 创建/读取成就档案，合并本地与服务端的徽章，
 * 并只在更早时间到达时前移解锁时间；不判断徽章业务条件，也不修改报文、票据和测试结果。
 * <p><b>结构说明：</b>核心协作者为 `achievementMapper` 和 `clock`；主要入口为 `load`、`sync` 和 `reset`，
 * 返回 `clientIp` 与按徽章标识组织的解锁时间映射；档案和徽章通过数据库唯一约束保持幂等。
 * <p><b>关键不变量：</b>一个客户端 IP 只对应一份档案；同一徽章只保留一行且解锁时间只能前移；
 * 客户端传入的徽章数量不超过 64 个、标识长度不超过 64；重置只影响当前 IP，不触碰其他工位。
 */
@Service
public class AchievementService {
    private static final int MAX_BADGES = 64;
    private static final int MAX_BADGE_ID_LENGTH = 64;
    private static final int MAX_CONTEXT_LENGTH = 200;
    private static final int MAX_PROGRESS_KEYS = 32;
    private static final int MAX_PROGRESS_ITEMS = 64;
    private static final int MAX_PROGRESS_ITEM_LENGTH = 64;
    private static final String PROFILE_SEQUENCE = "achievement_profile";
    private static final String BADGE_SEQUENCE = "achievement_badge";
    private static final ObjectMapper JSON = new ObjectMapper();

    private final AchievementMapper achievementMapper;
    private final DownlinkRoutingMapper downlinkRoutingMapper;
    private final SequenceSource sequenceSource;
    private final Clock clock;
    private final TransactionTemplate transactionTemplate;
    private final ConcurrentHashMap<String, Object> ipLocks =
        new ConcurrentHashMap<String, Object>();

    /**
     * 构造 `AchievementService` 并保存运行期协作者（供单元测试直接构造）。
     *
     * <p>实现要点：按依赖倒置原则接收成就持久化接口、应用编号序列和时钟，构造器不执行数据库或网络副作用。
     *
     * @param achievementMapper 成就档案和徽章持久化接口。
     * @param sequenceSource 应用编号序列，用于分配档案和徽章主键。
     * @param clock 业务时间来源，用于补全缺失或非法的解锁时间。
     */
    public AchievementService(
        AchievementMapper achievementMapper,
        SequenceSource sequenceSource,
        Clock clock
    ) {
        this(achievementMapper, sequenceSource, clock, null, null);
    }

    /**
     * 构造 `AchievementService` 并装配事务模板（兼容无工作站映射表的单测构造）。
     */
    public AchievementService(
        AchievementMapper achievementMapper,
        SequenceSource sequenceSource,
        Clock clock,
        PlatformTransactionManager transactionManager
    ) {
        this(achievementMapper, sequenceSource, clock, transactionManager, null);
    }

    /**
     * 构造 `AchievementService` 并装配事务模板与工作站名片查询映射器，使按 IP 的并发互斥锁严格包裹在事务边界之外。
     *
     * @param achievementMapper 成就档案和徽章持久化接口。
     * @param sequenceSource 应用编号序列。
     * @param clock 业务时间来源。
     * @param transactionManager Spring 事务管理器；单测可为 null。
     * @param downlinkRoutingMapper 工作站名片持久化接口（用于排行榜按 IP 匹配工作站卡片名称）；单测可为 null。
     */
    @Autowired
    public AchievementService(
        AchievementMapper achievementMapper,
        SequenceSource sequenceSource,
        Clock clock,
        PlatformTransactionManager transactionManager,
        @Autowired(required = false) DownlinkRoutingMapper downlinkRoutingMapper
    ) {
        this.achievementMapper = achievementMapper;
        this.downlinkRoutingMapper = downlinkRoutingMapper;
        this.sequenceSource = sequenceSource;
        this.clock = clock;
        this.transactionTemplate = transactionManager == null
            ? null
            : new TransactionTemplate(transactionManager);
    }

    /**
     * 读取指定工位 IP 的成就档案和徽章。
     *
     * <p>实现要点：按 IP 查找档案，不存在时返回空徽章映射而不创建档案；查询失败不吞掉异常。
     *
     * @param clientIp 服务端归一化后的工位 IP。
     * @return 含 `clientIp` 和 `badges` 的只读结果。
     */
    @Transactional(readOnly = true)
    public Map<String, Object> load(String clientIp) {
        AchievementProfileRecord profile =
            achievementMapper.findProfileByIp(clientIp);
        if (profile == null) {
            return result(
                clientIp,
                Collections.<AchievementBadgeRecord>emptyList(),
                Collections.<String, List<String>>emptyMap()
            );
        }
        return result(
            clientIp,
            achievementMapper.findBadges(profile.getId()),
            parseProgressJson(profile.getProgressJson())
        );
    }

    /**
     * 查询工位成就排行榜（按点亮卡片数降序，同数量按更早达成排序），返回 Top N 及当前工位排名。
     *
     * @param currentClientIp 当前请求工位 IP。
     * @param limit Top 数量上限（默认 5，范围 1–20）。
     * @return 包含 `clientIp`、`totalRanked`、`inTop`、`top`、`myRank` 的只读结果。
     */
    @Transactional(readOnly = true)
    public Map<String, Object> leaderboard(String currentClientIp, int limit) {
        int safeLimit = Math.max(1, Math.min(20, limit));
        List<Map<String, Object>> rows = achievementMapper.findLeaderboardEntries();
        Map<String, String> workstationNamesByIp = loadWorkstationNamesByIp();
        List<Map<String, Object>> top = new ArrayList<Map<String, Object>>();
        Map<String, Object> myRank = null;
        boolean inTop = false;
        int rank = 0;

        for (Map<String, Object> row : rows) {
            rank++;
            String ip = rowString(row, "client_ip");
            int unlockedCount = rowInt(row, "unlocked_count");
            boolean isSelf = currentClientIp != null && currentClientIp.equals(ip);
            String normalizedIp = DevLaneContext.normalizeIp(ip);
            String workstationName = workstationNamesByIp.get(normalizedIp);
            if (workstationName == null) {
                workstationName = workstationNamesByIp.get(ip);
            }

            Map<String, Object> entry = new LinkedHashMap<String, Object>();
            entry.put("rank", rank);
            entry.put("clientIp", ip);
            entry.put("workstationName", workstationName);
            entry.put("unlockedCount", unlockedCount);
            entry.put("self", isSelf);

            if (rank <= safeLimit) {
                top.add(entry);
                if (isSelf) {
                    inTop = true;
                    myRank = entry;
                }
            } else if (isSelf) {
                myRank = entry;
            }
        }

        Map<String, Object> payload = new LinkedHashMap<String, Object>();
        payload.put("clientIp", currentClientIp);
        payload.put("totalRanked", rows.size());
        payload.put("inTop", inTop);
        payload.put("top", top);
        payload.put("myRank", myRank);
        return payload;
    }

    /**
     * 按归一化后的工作站 IP 建立「IP -> 工作站卡片名称」映射。
     *
     * <p>`findAllWorkstations()` 已按 `enabled DESC, id DESC` 排序，同一 IP 配置多条名片时
     * 优先取启用状态且最新的一条非空名称。
     */
    private Map<String, String> loadWorkstationNamesByIp() {
        if (downlinkRoutingMapper == null) {
            return Collections.emptyMap();
        }
        List<DevWorkstationRecord> workstations = downlinkRoutingMapper.findAllWorkstations();
        if (workstations == null || workstations.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<String, String> namesByIp = new LinkedHashMap<String, String>();
        for (DevWorkstationRecord ws : workstations) {
            if (ws == null) {
                continue;
            }
            String ip = DevLaneContext.normalizeIp(ws.getWorkstationIp());
            String devName = ws.getDevName() == null ? "" : ws.getDevName().trim();
            if (!ip.isEmpty() && !devName.isEmpty() && !namesByIp.containsKey(ip)) {
                namesByIp.put(ip, devName);
            }
        }
        return namesByIp;
    }

    /**
     * 合并本地徽章和服务端徽章（兼容两参调用）。
     */
    public Map<String, Object> sync(String clientIp, Map<String, String> badges) {
        return sync(clientIp, badges, null, null);
    }

    /**
     * 合并本地与服务端的徽章、解锁上下文及未解锁多步进度，并返回当前工位的完整成就。
     *
     * <p>实现要点：档案不存在时先确保创建；徽章按最早解锁时间合并，上下文缺失时补填；
     * 多步进度按集合并集持久化到 `sim_achievement_profile.progress_json`，避免换浏览器或清缓存后丢失。
     *
     * @param clientIp 服务端归一化后的工位 IP。
     * @param badges 前端本地徽章标识到解锁时间的映射，可为空。
     * @param contexts 前端本地徽章标识到解锁上下文的映射，可为空。
     * @param progress 前端本地多步进度映射（badgeId -> 已完成步骤集合），可为空。
     * @return 合并后含 `clientIp`、`badges`、`contexts`、`progress` 的结果。
     */
    public Map<String, Object> sync(
        String clientIp,
        Map<String, String> badges,
        Map<String, String> contexts,
        Map<String, List<String>> progress
    ) {
        Map<String, String> incoming = badges == null
            ? Collections.<String, String>emptyMap()
            : badges;
        if (incoming.size() > MAX_BADGES) {
            throw new BusinessValidationException(
                "ACHIEVEMENT_PAYLOAD_TOO_LARGE",
                "成就同步数量不能超过 " + MAX_BADGES + " 个"
            );
        }
        // 按 badgeId 升序归一化，避免同 IP 并发同步因更新顺序不同产生行锁死锁。
        TreeMap<String, LocalDateTime> ordered = new TreeMap<String, LocalDateTime>();
        for (Map.Entry<String, String> entry : incoming.entrySet()) {
            String badgeId = normalizeBadgeId(entry.getKey());
            if (badgeId == null) {
                throw new BusinessValidationException(
                    "ACHIEVEMENT_BADGE_INVALID",
                    "成就标识不能为空且不能超过 " + MAX_BADGE_ID_LENGTH + " 个字符"
                );
            }
            LocalDateTime unlockedAt = parseUnlockedAt(entry.getValue());
            LocalDateTime existingTime = ordered.get(badgeId);
            if (existingTime == null || unlockedAt.isBefore(existingTime)) {
                ordered.put(badgeId, unlockedAt);
            }
        }
        Map<String, String> normalizedContexts = normalizeContexts(contexts);
        Map<String, List<String>> normalizedProgress = normalizeProgress(progress);

        Object lock = ipLocks.computeIfAbsent(clientIp, ignored -> new Object());
        synchronized (lock) {
            try {
                return executeInTransaction(
                    () -> doSync(clientIp, ordered, normalizedContexts, normalizedProgress)
                );
            } catch (DuplicateKeyException conflict) {
                // 多实例并发首次创建同 IP 档案或徽章时，在新事务重试一次即可命中已提交记录。
                return executeInTransaction(
                    () -> doSync(clientIp, ordered, normalizedContexts, normalizedProgress)
                );
            }
        }
    }

    /**
     * 在单次事务内完成成就档案初始化、按序写入徽章、合并最早解锁时间与多步进度。
     */
    private Map<String, Object> doSync(
        String clientIp,
        TreeMap<String, LocalDateTime> ordered,
        Map<String, String> contexts,
        Map<String, List<String>> incomingProgress
    ) {
        LocalDateTime now = LocalDateTime.now(clock);
        AchievementProfileRecord profile =
            achievementMapper.findProfileByIp(clientIp);
        if (profile == null) {
            achievementMapper.ensureProfile(
                sequenceSource.next(PROFILE_SEQUENCE),
                clientIp,
                now
            );
            profile = achievementMapper.findProfileByIp(clientIp);
        }
        if (profile == null) {
            throw new IllegalStateException("成就档案创建失败：" + clientIp);
        }
        for (Map.Entry<String, LocalDateTime> entry : ordered.entrySet()) {
            String badgeId = entry.getKey();
            LocalDateTime unlockedAt = entry.getValue();
            String context = contexts.get(badgeId);
            achievementMapper.insertBadgeIfAbsent(
                sequenceSource.next(BADGE_SEQUENCE),
                profile.getId(),
                badgeId,
                unlockedAt,
                context
            );
            achievementMapper.updateBadgeIfEarlier(
                profile.getId(),
                badgeId,
                unlockedAt,
                context
            );
            if (context != null) {
                achievementMapper.fillBadgeContextIfMissing(
                    profile.getId(),
                    badgeId,
                    context
                );
            }
        }
        Map<String, List<String>> existingProgress = parseProgressJson(profile.getProgressJson());
        Map<String, List<String>> mergedProgress = mergeProgress(existingProgress, incomingProgress);
        if (!mergedProgress.equals(existingProgress)) {
            achievementMapper.updateProfileProgress(
                profile.getId(),
                serializeProgress(mergedProgress),
                now
            );
        } else {
            achievementMapper.touchProfile(profile.getId(), now);
        }
        return result(
            clientIp,
            achievementMapper.findBadges(profile.getId()),
            mergedProgress
        );
    }

    /**
     * 清空当前工位的全部成就徽章与未解锁进度。
     *
     * <p>实现要点：与同 IP 的 `sync` 共享锁并在事务内执行，避免并发重置与同步交错。
     *
     * @param clientIp 服务端归一化后的工位 IP。
     * @return 清空后的空徽章与空进度结果。
     */
    public Map<String, Object> reset(String clientIp) {
        Object lock = ipLocks.computeIfAbsent(clientIp, ignored -> new Object());
        synchronized (lock) {
            return executeInTransaction(() -> {
                AchievementProfileRecord profile =
                    achievementMapper.findProfileByIp(clientIp);
                if (profile != null) {
                    achievementMapper.deleteBadges(profile.getId());
                    achievementMapper.updateProfileProgress(
                        profile.getId(),
                        null,
                        LocalDateTime.now(clock)
                    );
                }
                return result(
                    clientIp,
                    Collections.<AchievementBadgeRecord>emptyList(),
                    Collections.<String, List<String>>emptyMap()
                );
            });
        }
    }

    /**
     * 在事务模板可用时执行事务回调，单测未注入事务管理器时直接执行。
     *
     * @param supplier 数据库操作。
     * @param <T> 返回值类型。
     *
     * @return 操作结果。
     */
    private <T> T executeInTransaction(java.util.function.Supplier<T> supplier) {
        if (transactionTemplate == null) {
            return supplier.get();
        }
        return transactionTemplate.execute(status -> supplier.get());
    }

    /**
     * 组装成就接口的统一返回结构。
     *
     * <p>实现要点：把徽章列表转换为按标识索引的映射，保留查询排序并输出 ISO 本地时间字符串。
     *
     * @param clientIp 当前工位 IP。
     * @param badges 已按解锁时间排序的徽章记录。
     * @return 含 `clientIp` 和 `badges` 的映射。
     */
    private Map<String, Object> result(
        String clientIp,
        List<AchievementBadgeRecord> badges,
        Map<String, List<String>> progress
    ) {
        Map<String, String> mapped = new LinkedHashMap<String, String>();
        Map<String, String> contexts = new LinkedHashMap<String, String>();
        for (AchievementBadgeRecord badge : badges) {
            mapped.put(badge.getBadgeId(), badge.getUnlockedAt().toString());
            if (badge.getUnlockContext() != null && !badge.getUnlockContext().trim().isEmpty()) {
                contexts.put(badge.getBadgeId(), badge.getUnlockContext().trim());
            }
        }
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("clientIp", clientIp);
        result.put("badges", mapped);
        result.put("contexts", contexts);
        result.put("progress", progress == null ? Collections.<String, List<String>>emptyMap() : progress);
        return result;
    }

    private Map<String, String> normalizeContexts(Map<String, String> raw) {
        if (raw == null || raw.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<String, String> result = new LinkedHashMap<String, String>();
        for (Map.Entry<String, String> entry : raw.entrySet()) {
            String badgeId = normalizeBadgeId(entry.getKey());
            if (badgeId == null || entry.getValue() == null) {
                continue;
            }
            String text = entry.getValue().trim();
            if (text.isEmpty()) {
                continue;
            }
            if (text.length() > MAX_CONTEXT_LENGTH) {
                text = text.substring(0, MAX_CONTEXT_LENGTH);
            }
            result.put(badgeId, text);
            if (result.size() >= MAX_BADGES) {
                break;
            }
        }
        return result;
    }

    private Map<String, List<String>> normalizeProgress(Map<String, List<String>> raw) {
        if (raw == null || raw.isEmpty()) {
            return Collections.emptyMap();
        }
        TreeMap<String, List<String>> result = new TreeMap<String, List<String>>();
        for (Map.Entry<String, List<String>> entry : raw.entrySet()) {
            String key = normalizeBadgeId(entry.getKey());
            if (key == null || entry.getValue() == null) {
                continue;
            }
            TreeSet<String> items = new TreeSet<String>();
            for (String item : entry.getValue()) {
                if (item == null) {
                    continue;
                }
                String trimmed = item.trim();
                if (!trimmed.isEmpty() && trimmed.length() <= MAX_PROGRESS_ITEM_LENGTH) {
                    items.add(trimmed);
                    if (items.size() >= MAX_PROGRESS_ITEMS) {
                        break;
                    }
                }
            }
            if (!items.isEmpty()) {
                result.put(key, new ArrayList<String>(items));
                if (result.size() >= MAX_PROGRESS_KEYS) {
                    break;
                }
            }
        }
        return result;
    }

    private Map<String, List<String>> mergeProgress(
        Map<String, List<String>> existing,
        Map<String, List<String>> incoming
    ) {
        TreeMap<String, List<String>> merged = new TreeMap<String, List<String>>();
        if (existing != null) {
            for (Map.Entry<String, List<String>> entry : existing.entrySet()) {
                merged.put(entry.getKey(), new ArrayList<String>(entry.getValue()));
            }
        }
        if (incoming != null) {
            for (Map.Entry<String, List<String>> entry : incoming.entrySet()) {
                if (!merged.containsKey(entry.getKey()) && merged.size() >= MAX_PROGRESS_KEYS) {
                    continue;
                }
                TreeSet<String> union = new TreeSet<String>();
                List<String> current = merged.get(entry.getKey());
                if (current != null) {
                    union.addAll(current);
                }
                for (String item : entry.getValue()) {
                    if (union.size() >= MAX_PROGRESS_ITEMS) {
                        break;
                    }
                    union.add(item);
                }
                if (!union.isEmpty()) {
                    merged.put(entry.getKey(), new ArrayList<String>(union));
                }
            }
        }
        return merged;
    }

    private Map<String, List<String>> parseProgressJson(String json) {
        if (json == null || json.trim().isEmpty()) {
            return Collections.emptyMap();
        }
        try {
            Map<String, List<String>> parsed = JSON.readValue(
                json,
                new TypeReference<Map<String, List<String>>>() {
                }
            );
            return normalizeProgress(parsed);
        } catch (Exception ignored) {
            return Collections.emptyMap();
        }
    }

    private String serializeProgress(Map<String, List<String>> progress) {
        if (progress == null || progress.isEmpty()) {
            return null;
        }
        try {
            return JSON.writeValueAsString(progress);
        } catch (Exception ignored) {
            return null;
        }
    }

    private String rowString(Map<String, Object> row, String key) {
        Object value = rowValue(row, key);
        return value == null ? "" : String.valueOf(value);
    }

    private int rowInt(Map<String, Object> row, String key) {
        Object value = rowValue(row, key);
        if (value instanceof Number) {
            return ((Number) value).intValue();
        }
        if (value == null) {
            return 0;
        }
        try {
            return Integer.parseInt(String.valueOf(value).trim());
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private Object rowValue(Map<String, Object> row, String key) {
        if (row == null) {
            return null;
        }
        if (row.containsKey(key)) {
            return row.get(key);
        }
        String normalized = key.replace("_", "").toLowerCase();
        for (Map.Entry<String, Object> entry : row.entrySet()) {
            if (entry.getKey() != null
                && entry.getKey().replace("_", "").toLowerCase().equals(normalized)) {
                return entry.getValue();
            }
        }
        return null;
    }

    /**
     * 校验并规范化徽章标识。
     *
     * <p>实现要点：去除首尾空白，空值或超长标识返回 null，由调用方转换为稳定业务错误码。
     *
     * @param badgeId 客户端提交的徽章标识。
     * @return 规范化后的标识；不合法时返回 null。
     */
    private String normalizeBadgeId(String badgeId) {
        if (badgeId == null) {
            return null;
        }
        String normalized = badgeId.trim();
        if (normalized.isEmpty()
            || normalized.length() > MAX_BADGE_ID_LENGTH) {
            return null;
        }
        return normalized;
    }

    /**
     * 解析前端提交的解锁时间。
     *
     * <p>实现要点：优先按本地日期时间解析；失败后按 UTC ISO 时间解析并转换为服务器时区；
     * 空值或仍非法时使用当前时间，保证同步不中断。
     *
     * @param value 前端提交的时间字符串。
     * @return 可写入数据库的本地解锁时间。
     */
    private LocalDateTime parseUnlockedAt(String value) {
        if (value == null || value.trim().isEmpty()) {
            return LocalDateTime.now(clock);
        }
        String text = value.trim();
        try {
            return LocalDateTime.parse(text);
        } catch (DateTimeParseException ignored) {
            // 继续尝试 UTC ISO 时间。
        }
        try {
            return LocalDateTime.ofInstant(
                Instant.parse(text),
                ZoneId.systemDefault()
            );
        } catch (DateTimeParseException ignored) {
            return LocalDateTime.now(clock);
        }
    }
}
