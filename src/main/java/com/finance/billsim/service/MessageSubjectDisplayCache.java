package com.finance.billsim.service;

import com.finance.billsim.domain.MessageRecord;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 报文列表收发方渠道与名称内存字典缓存。
 *
 * <p><b>职责契约：</b>将原先在 {@code MessageMapper.xml} 中逐行执行的 10 个
 * {@code sim_branch_participant} / {@code sim_business_channel} 关联子查询全部移至进程内存
 * O(1) 组装；主体主数据变更时通过 MyBatis 拦截器主动失效，兼顾零延迟展示与极速查询。
 */
@Component
public class MessageSubjectDisplayCache {
    private static final long TTL_MS = 30_000L;

    private final JdbcTemplate jdbcTemplate;
    private volatile Snapshot snapshot;

    public MessageSubjectDisplayCache(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * 主动失效当前主体展示快照，供主体主数据写入后调用。
     */
    public void invalidate() {
        this.snapshot = null;
    }

    /**
     * 根据参与方代码（9 位机构号或 6 位渠道号）解析所属 6 位业务渠道号。
     *
     * @param participantCode 参与方代码。
     * @return 6 位业务渠道号；无法识别时返回 {@code null}。
     */
    public String resolveChannelCode(String participantCode) {
        if (participantCode == null) {
            return null;
        }
        String code = participantCode.trim();
        if (code.isEmpty()) {
            return null;
        }
        if ("000000000".equals(code) || "000000".equals(code)) {
            return "000000";
        }
        Snapshot snap = currentSnapshot();
        BranchInfo branch = snap.branchesByParticipant.get(code);
        if (branch != null && branch.channelCode != null && !branch.channelCode.isEmpty()) {
            return branch.channelCode;
        }
        if (code.length() == 6) {
            return code;
        }
        return null;
    }

    /**
     * 判断接收方是否为内部模拟目标（票交所自身或 {@code internal_flag = 1} 的虚拟渠道/机构）。
     *
     * @param participantCode 接收方代码。
     * @return 内部模拟目标返回 {@code true}。
     */
    public boolean isInternalTarget(String participantCode) {
        if (participantCode == null) {
            return false;
        }
        String code = participantCode.trim();
        if (code.isEmpty()) {
            return false;
        }
        if ("000000000".equals(code) || "000000".equals(code)) {
            return true;
        }
        Snapshot snap = currentSnapshot();
        ChannelInfo directChannel = snap.channelsByCode.get(code);
        if (directChannel != null && directChannel.internalFlag) {
            return true;
        }
        BranchInfo branch = snap.branchesByParticipant.get(code);
        if (branch != null && branch.channelCode != null) {
            ChannelInfo ownerChannel = snap.channelsByCode.get(branch.channelCode);
            return ownerChannel != null && ownerChannel.internalFlag;
        }
        return false;
    }

    /**
     * 批量为查询返回的报文列表补齐收发渠道号、全称与简称展示字段。
     *
     * @param records 待补齐的报文列表。
     */
    public void enrichAll(List<MessageRecord> records) {
        if (records == null || records.isEmpty()) {
            return;
        }
        Snapshot snap = currentSnapshot();
        for (MessageRecord record : records) {
            if (record != null) {
                enrichWithSnapshot(record, snap);
            }
        }
    }

    /**
     * 为单条报文记录补齐收发渠道号、全称与简称展示字段。
     *
     * @param record 待补齐的报文记录。
     */
    public void enrich(MessageRecord record) {
        if (record == null) {
            return;
        }
        enrichWithSnapshot(record, currentSnapshot());
    }

    private void enrichWithSnapshot(MessageRecord record, Snapshot snap) {
        String senderCode = record.getSenderParticipantCode();
        String receiverCode = record.getReceiverParticipantCode();

        if (record.getSenderChannelCode() == null || record.getSenderChannelCode().isEmpty()) {
            record.setSenderChannelCode(resolveChannelWithSnapshot(senderCode, snap));
        }
        if (record.getReceiverChannelCode() == null || record.getReceiverChannelCode().isEmpty()) {
            record.setReceiverChannelCode(resolveChannelWithSnapshot(receiverCode, snap));
        }

        record.setSenderDisplayName(resolveDisplayName(senderCode, false, snap));
        record.setReceiverDisplayName(resolveDisplayName(receiverCode, true, snap));
        record.setSenderShortName(resolveShortName(senderCode, false, snap));
        record.setReceiverShortName(resolveShortName(receiverCode, true, snap));
    }

    private String resolveChannelWithSnapshot(String participantCode, Snapshot snap) {
        if (participantCode == null || participantCode.isEmpty()) {
            return null;
        }
        BranchInfo branch = snap.branchesByParticipant.get(participantCode);
        if (branch != null && branch.channelCode != null && !branch.channelCode.isEmpty()) {
            return branch.channelCode;
        }
        return participantCode.length() == 6 ? participantCode : null;
    }

    private String resolveDisplayName(String code, boolean allowBroadcastLabel, Snapshot snap) {
        if (code == null || code.isEmpty()) {
            return code;
        }
        BranchInfo branch = snap.branchesByParticipant.get(code);
        if (branch != null) {
            if (nonBlank(branch.fullNameZh)) {
                return branch.fullNameZh;
            }
            if (nonBlank(branch.shortNameZh)) {
                return branch.shortNameZh;
            }
            return code;
        }
        ChannelInfo channel = snap.channelsByCode.get(code);
        if (channel != null && nonBlank(channel.channelName)) {
            return channel.channelName;
        }
        if (allowBroadcastLabel && ("999999".equals(code) || "999999999".equals(code))) {
            return "全市场广播";
        }
        return code;
    }

    private String resolveShortName(String code, boolean allowBroadcastLabel, Snapshot snap) {
        if (code == null || code.isEmpty()) {
            return code;
        }
        BranchInfo branch = snap.branchesByParticipant.get(code);
        if (branch != null) {
            if (nonBlank(branch.shortNameZh)) {
                return branch.shortNameZh;
            }
            if (nonBlank(branch.fullNameZh)) {
                return branch.fullNameZh;
            }
            return code;
        }
        ChannelInfo channel = snap.channelsByCode.get(code);
        if (channel != null && nonBlank(channel.channelName)) {
            return channel.channelName;
        }
        if (allowBroadcastLabel && ("999999".equals(code) || "999999999".equals(code))) {
            return "全市场广播";
        }
        return code;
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
        Map<String, ChannelInfo> channels = new HashMap<String, ChannelInfo>();
        try {
            jdbcTemplate.query(
                "SELECT channel_code, channel_name, internal_flag FROM sim_business_channel",
                rs -> {
                    String code = rs.getString("channel_code");
                    if (code != null && !code.isEmpty()) {
                        channels.put(
                            code,
                            new ChannelInfo(
                                rs.getString("channel_name"),
                                rs.getInt("internal_flag") == 1
                            )
                        );
                    }
                }
            );
        } catch (RuntimeException ignored) {
            // 测试或未初始化场景下保持降级空集合。
        }

        Map<String, BranchInfo> branches = new HashMap<String, BranchInfo>();
        try {
            jdbcTemplate.query(
                "SELECT participant_code, business_channel_code, full_name_zh, short_name_zh "
                    + "FROM sim_branch_participant ORDER BY id",
                rs -> {
                    String code = rs.getString("participant_code");
                    if (code != null && !code.isEmpty() && !branches.containsKey(code)) {
                        branches.put(
                            code,
                            new BranchInfo(
                                rs.getString("business_channel_code"),
                                rs.getString("full_name_zh"),
                                rs.getString("short_name_zh")
                            )
                        );
                    }
                }
            );
        } catch (RuntimeException ignored) {
            // 测试或未初始化场景下保持降级空集合。
        }

        return new Snapshot(
            loadedAtMs,
            Collections.unmodifiableMap(channels),
            Collections.unmodifiableMap(branches)
        );
    }

    private static boolean nonBlank(String value) {
        return value != null && !value.trim().isEmpty();
    }

    private static final class Snapshot {
        final long loadedAtMs;
        final Map<String, ChannelInfo> channelsByCode;
        final Map<String, BranchInfo> branchesByParticipant;

        Snapshot(
            long loadedAtMs,
            Map<String, ChannelInfo> channelsByCode,
            Map<String, BranchInfo> branchesByParticipant
        ) {
            this.loadedAtMs = loadedAtMs;
            this.channelsByCode = channelsByCode;
            this.branchesByParticipant = branchesByParticipant;
        }
    }

    private static final class ChannelInfo {
        final String channelName;
        final boolean internalFlag;

        ChannelInfo(String channelName, boolean internalFlag) {
            this.channelName = channelName;
            this.internalFlag = internalFlag;
        }
    }

    private static final class BranchInfo {
        final String channelCode;
        final String fullNameZh;
        final String shortNameZh;

        BranchInfo(String channelCode, String fullNameZh, String shortNameZh) {
            this.channelCode = channelCode;
            this.fullNameZh = fullNameZh;
            this.shortNameZh = shortNameZh;
        }
    }
}
