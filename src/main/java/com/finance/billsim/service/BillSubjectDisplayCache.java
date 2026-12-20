package com.finance.billsim.service;

import com.finance.billsim.domain.BillQueryCriteria;
import com.finance.billsim.domain.BillRecord;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 票据参与方主体名称内存字典缓存与名称反查服务。
 *
 * <p><b>职责契约：</b>
 * <ul>
 *   <li>完整映射原 SQL {@code subjectNameCte}（企业客户、票据账户、结算账户、直连机构 4 表联合并按
 *       {@code (business_channel_code, lookup_code)} 取 {@code MAX(display_name)}）到进程内存（30s TTL，
 *       主体写入时由 MyBatis 拦截器实时失效）；</li>
 *   <li>列表查询后在内存 O(1) 补齐出票人、承兑人、收款人、当前持票人名称，彻底消灭 4 表 CTE 与 5 次 LEFT JOIN；</li>
 *   <li>按名称模糊筛选时在内存反查命中的 {@code (channel_code, lookup_code)} 集合，转为 SARGable 索引条件
 *       或 0ms 空集短路，同时为回头票识别服务提供零 DB 扫描的名称索引。</li>
 * </ul>
 */
@Component
public class BillSubjectDisplayCache {
    private static final long TTL_MS = 30_000L;
    private static final int MAX_DIRECT_MATCH_CODES = 200;
    private static final int MAX_EXCLUDED_IDENTIFIERS_PER_CHANNEL = 150;

    private final JdbcTemplate jdbcTemplate;
    private volatile Snapshot snapshot;

    public BillSubjectDisplayCache(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * 主动失效主体名称快照，供主体主数据写入后调用。
     */
    public void invalidate() {
        this.snapshot = null;
    }

    /**
     * 批量在内存 O(1) 补齐票据列表的四方展示名称。
     */
    public void enrichAll(List<BillRecord> bills) {
        if (bills == null || bills.isEmpty()) {
            return;
        }
        Snapshot snap = currentSnapshot();
        for (BillRecord bill : bills) {
            if (bill != null) {
                enrichWithSnapshot(bill, snap);
            }
        }
    }

    /**
     * 为单张票据补齐四方展示名称。
     */
    public void enrich(BillRecord bill) {
        if (bill == null) {
            return;
        }
        enrichWithSnapshot(bill, currentSnapshot());
    }

    /**
     * 为回头票血缘分析提供进程内名称字典（替代每次全表扫描企业/机构表）。
     */
    public Map<String, String> getFlatPartyNameIndex() {
        return currentSnapshot().flatPartyNameIndex;
    }

    /**
     * 将出票人/承兑人/当前持票人名称模糊条件反查为 SARGable 渠道分组键集合。
     */
    public void populatePartyNameFilters(BillQueryCriteria criteria) {
        if (criteria == null) {
            return;
        }
        String drawerKw = trimToNull(criteria.getDrawerName());
        String acceptorKw = trimToNull(criteria.getAcceptorName());
        String holderKw = trimToNull(criteria.getCurrentHolderName());
        if (drawerKw == null && acceptorKw == null && holderKw == null) {
            return;
        }

        Snapshot snap = currentSnapshot();
        if (drawerKw != null) {
            LookupResult res = findMatches(snap, drawerKw, false);
            if (res.tooMany) {
                criteria.setUseLegacyPartyNameCte(true);
                return;
            }
            if (res.groups.isEmpty()) {
                criteria.setShortCircuitEmpty(true);
                return;
            }
            criteria.setDrawerKeyGroups(res.groups);
        }

        if (acceptorKw != null) {
            LookupResult res = findMatches(snap, acceptorKw, false);
            if (res.tooMany) {
                criteria.setUseLegacyPartyNameCte(true);
                return;
            }
            if (res.groups.isEmpty()) {
                criteria.setShortCircuitEmpty(true);
                return;
            }
            criteria.setAcceptorKeyGroups(res.groups);
        }

        if (holderKw != null) {
            LookupResult res = findMatches(snap, holderKw, true);
            if (res.tooMany) {
                criteria.setUseLegacyPartyNameCte(true);
                return;
            }
            if (res.groups.isEmpty() && res.holderCodeFallbackGroups.isEmpty()) {
                criteria.setShortCircuitEmpty(true);
                return;
            }
            criteria.setHolderKeyGroups(res.groups);
            criteria.setHolderCodeFallbackGroups(res.holderCodeFallbackGroups);
        }
    }

    private void enrichWithSnapshot(BillRecord bill, Snapshot snap) {
        if (bill.getDrawerName() == null) {
            bill.setDrawerName(
                resolveName(snap, bill.getDrawerChannelCode(), bill.getDrawerParticipantIdentifier())
            );
        }
        if (bill.getAcceptorName() == null) {
            bill.setAcceptorName(
                resolveName(snap, bill.getAcceptorChannelCode(), bill.getAcceptorParticipantIdentifier())
            );
        }
        if (bill.getPayeeName() == null) {
            bill.setPayeeName(
                resolveName(snap, bill.getPayeeChannelCode(), bill.getPayeeParticipantIdentifier())
            );
        }
        if (bill.getCurrentHolderName() == null) {
            String holderName = resolveName(
                snap,
                bill.getCurrentHolderChannelCode(),
                bill.getCurrentHolderParticipantIdentifier()
            );
            if (holderName == null) {
                holderName = resolveName(
                    snap,
                    bill.getCurrentHolderChannelCode(),
                    bill.getCurrentHolderParticipantCode()
                );
            }
            bill.setCurrentHolderName(holderName);
        }
    }

    private LookupResult findMatches(Snapshot snap, String keyword, boolean includeHolderCodeFallback) {
        String lower = keyword.toLowerCase(Locale.ROOT);
        Map<String, LinkedHashSet<String>> matchedByChannel = new LinkedHashMap<String, LinkedHashSet<String>>();
        Map<String, LinkedHashSet<String>> matchedBranchByChannel = new LinkedHashMap<String, LinkedHashSet<String>>();
        int totalMatched = 0;

        for (SubjectEntry entry : snap.entries) {
            if (!entry.displayNameLower.contains(lower)) {
                continue;
            }
            totalMatched++;
            if (totalMatched > MAX_DIRECT_MATCH_CODES) {
                return LookupResult.tooMany();
            }
            LinkedHashSet<String> set = matchedByChannel.get(entry.channelCode);
            if (set == null) {
                set = new LinkedHashSet<String>();
                matchedByChannel.put(entry.channelCode, set);
            }
            set.add(entry.lookupCode);

            if (includeHolderCodeFallback && entry.branchCode) {
                LinkedHashSet<String> bset = matchedBranchByChannel.get(entry.channelCode);
                if (bset == null) {
                    bset = new LinkedHashSet<String>();
                    matchedBranchByChannel.put(entry.channelCode, bset);
                }
                bset.add(entry.lookupCode);
            }
        }

        List<BillQueryCriteria.ChannelCodesGroup> groups = new ArrayList<BillQueryCriteria.ChannelCodesGroup>();
        for (Map.Entry<String, LinkedHashSet<String>> entry : matchedByChannel.entrySet()) {
            groups.add(new BillQueryCriteria.ChannelCodesGroup(
                entry.getKey(),
                new ArrayList<String>(entry.getValue())
            ));
        }

        List<BillQueryCriteria.HolderCodeFallbackGroup> fallbacks =
            new ArrayList<BillQueryCriteria.HolderCodeFallbackGroup>();
        if (includeHolderCodeFallback && !matchedBranchByChannel.isEmpty()) {
            for (Map.Entry<String, LinkedHashSet<String>> entry : matchedBranchByChannel.entrySet()) {
                String channelCode = entry.getKey();
                Set<String> allKnownInChannel = snap.knownCodesByChannel.get(channelCode);
                Set<String> matchedInChannel = matchedByChannel.get(channelCode);
                List<String> excludedKnown = new ArrayList<String>();
                if (allKnownInChannel != null) {
                    for (String known : allKnownInChannel) {
                        if (matchedInChannel == null || !matchedInChannel.contains(known)) {
                            excludedKnown.add(known);
                        }
                    }
                }
                if (excludedKnown.size() > MAX_EXCLUDED_IDENTIFIERS_PER_CHANNEL) {
                    return LookupResult.tooMany();
                }
                fallbacks.add(new BillQueryCriteria.HolderCodeFallbackGroup(
                    channelCode,
                    new ArrayList<String>(entry.getValue()),
                    excludedKnown
                ));
            }
        }

        return new LookupResult(false, groups, fallbacks);
    }

    private static String resolveName(Snapshot snap, String channelCode, String lookupCode) {
        if (channelCode == null || lookupCode == null || channelCode.isEmpty() || lookupCode.isEmpty()) {
            return null;
        }
        return snap.nameByCompositeKey.get(compositeKey(channelCode, lookupCode));
    }

    private Snapshot currentSnapshot() {
        long now = System.currentTimeMillis();
        Snapshot current = this.snapshot;
        if (current != null && (now - current.loadedAtMs) < TTL_MS) {
            return current;
        }
        synchronized (this) {
            current = this.snapshot;
            if (current != null && (now - current.loadedAtMs) < TTL_MS) {
                return current;
            }
            Snapshot fresh = loadSnapshot(now);
            this.snapshot = fresh;
            return fresh;
        }
    }

    private Snapshot loadSnapshot(long loadedAtMs) {
        Map<String, String> nameByCompositeKey = new HashMap<String, String>();
        Map<String, String> flatIndex = new HashMap<String, String>();
        Set<String> branchCompositeKeys = new HashSet<String>();

        // 1. 企业客户主体
        try {
            jdbcTemplate.query(
                "SELECT business_channel_code, subject_identifier, soc_code, customer_name "
                    + "FROM sim_enterprise_customer",
                rs -> {
                    String ch = rs.getString("business_channel_code");
                    String sub = rs.getString("subject_identifier");
                    String soc = rs.getString("soc_code");
                    String name = rs.getString("customer_name");
                    mergeMaxName(nameByCompositeKey, ch, sub, name);
                    if (nonBlank(name)) {
                        String trimmedName = name.trim();
                        if (nonBlank(sub)) {
                            flatIndex.put(sub.trim(), trimmedName);
                        }
                        if (nonBlank(soc)) {
                            flatIndex.putIfAbsent(soc.trim(), trimmedName);
                        }
                    }
                }
            );
        } catch (RuntimeException ignored) {
            // 降级空集合
        }

        // 2. 企业票据账户
        try {
            jdbcTemplate.query(
                "SELECT a.business_channel_code, a.account_no, e.customer_name "
                    + "FROM sim_enterprise_ticket_account a "
                    + "JOIN sim_enterprise_customer e ON e.id = a.enterprise_id",
                rs -> {
                    mergeMaxName(
                        nameByCompositeKey,
                        rs.getString("business_channel_code"),
                        rs.getString("account_no"),
                        rs.getString("customer_name")
                    );
                }
            );
        } catch (RuntimeException ignored) {
            // 降级
        }

        // 3. 企业结算账户
        try {
            jdbcTemplate.query(
                "SELECT a.business_channel_code, a.account_no, e.customer_name "
                    + "FROM sim_enterprise_settlement_account a "
                    + "JOIN sim_enterprise_customer e ON e.id = a.enterprise_id",
                rs -> {
                    mergeMaxName(
                        nameByCompositeKey,
                        rs.getString("business_channel_code"),
                        rs.getString("account_no"),
                        rs.getString("customer_name")
                    );
                }
            );
        } catch (RuntimeException ignored) {
            // 降级
        }

        // 4. 直连分支机构
        try {
            jdbcTemplate.query(
                "SELECT business_channel_code, participant_code, full_name_zh, short_name_zh "
                    + "FROM sim_branch_participant",
                rs -> {
                    String ch = rs.getString("business_channel_code");
                    String code = rs.getString("participant_code");
                    String full = rs.getString("full_name_zh");
                    String shortName = rs.getString("short_name_zh");
                    if (ch != null && code != null && full != null) {
                        mergeMaxName(nameByCompositeKey, ch, code, full);
                        branchCompositeKeys.add(compositeKey(ch, code));
                    }
                    String flatName = nonBlank(shortName) ? shortName.trim() : trimToNull(full);
                    if (nonBlank(code) && flatName != null) {
                        flatIndex.putIfAbsent(code.trim(), flatName);
                    }
                }
            );
        } catch (RuntimeException ignored) {
            // 降级
        }

        List<SubjectEntry> entries = new ArrayList<SubjectEntry>(nameByCompositeKey.size());
        Map<String, Set<String>> knownCodesByChannel = new HashMap<String, Set<String>>();
        for (Map.Entry<String, String> entry : nameByCompositeKey.entrySet()) {
            String key = entry.getKey();
            int sep = key.indexOf('\u0000');
            if (sep <= 0) {
                continue;
            }
            String ch = key.substring(0, sep);
            String code = key.substring(sep + 1);
            String displayName = entry.getValue();
            entries.add(new SubjectEntry(
                ch,
                code,
                displayName.toLowerCase(Locale.ROOT),
                branchCompositeKeys.contains(key)
            ));
            Set<String> known = knownCodesByChannel.get(ch);
            if (known == null) {
                known = new HashSet<String>();
                knownCodesByChannel.put(ch, known);
            }
            known.add(code);
        }

        return new Snapshot(
            loadedAtMs,
            Collections.unmodifiableMap(nameByCompositeKey),
            Collections.unmodifiableList(entries),
            Collections.unmodifiableMap(knownCodesByChannel),
            Collections.unmodifiableMap(flatIndex)
        );
    }

    private static void mergeMaxName(
        Map<String, String> map,
        String channelCode,
        String lookupCode,
        String displayName
    ) {
        if (channelCode == null || lookupCode == null || displayName == null) {
            return;
        }
        String key = compositeKey(channelCode, lookupCode);
        String existing = map.get(key);
        if (existing == null || displayName.compareTo(existing) > 0) {
            map.put(key, displayName);
        }
    }

    private static String compositeKey(String channelCode, String lookupCode) {
        return channelCode + "\u0000" + lookupCode;
    }

    private static boolean nonBlank(String value) {
        return value != null && !value.trim().isEmpty();
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static final class SubjectEntry {
        final String channelCode;
        final String lookupCode;
        final String displayNameLower;
        final boolean branchCode;

        SubjectEntry(String channelCode, String lookupCode, String displayNameLower, boolean branchCode) {
            this.channelCode = channelCode;
            this.lookupCode = lookupCode;
            this.displayNameLower = displayNameLower;
            this.branchCode = branchCode;
        }
    }

    private static final class Snapshot {
        final long loadedAtMs;
        final Map<String, String> nameByCompositeKey;
        final List<SubjectEntry> entries;
        final Map<String, Set<String>> knownCodesByChannel;
        final Map<String, String> flatPartyNameIndex;

        Snapshot(
            long loadedAtMs,
            Map<String, String> nameByCompositeKey,
            List<SubjectEntry> entries,
            Map<String, Set<String>> knownCodesByChannel,
            Map<String, String> flatPartyNameIndex
        ) {
            this.loadedAtMs = loadedAtMs;
            this.nameByCompositeKey = nameByCompositeKey;
            this.entries = entries;
            this.knownCodesByChannel = knownCodesByChannel;
            this.flatPartyNameIndex = flatPartyNameIndex;
        }
    }

    private static final class LookupResult {
        final boolean tooMany;
        final List<BillQueryCriteria.ChannelCodesGroup> groups;
        final List<BillQueryCriteria.HolderCodeFallbackGroup> holderCodeFallbackGroups;

        LookupResult(
            boolean tooMany,
            List<BillQueryCriteria.ChannelCodesGroup> groups,
            List<BillQueryCriteria.HolderCodeFallbackGroup> holderCodeFallbackGroups
        ) {
            this.tooMany = tooMany;
            this.groups = groups;
            this.holderCodeFallbackGroups = holderCodeFallbackGroups;
        }

        static LookupResult tooMany() {
            return new LookupResult(
                true,
                Collections.<BillQueryCriteria.ChannelCodesGroup>emptyList(),
                Collections.<BillQueryCriteria.HolderCodeFallbackGroup>emptyList()
            );
        }
    }
}
