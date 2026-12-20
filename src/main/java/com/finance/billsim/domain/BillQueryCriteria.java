package com.finance.billsim.domain;

import com.finance.billsim.service.MessageMaterializer;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import lombok.Data;

/**
 * 票据高性能分页查询条件对象（支持 SARGable 索引路由、尾号反转检索、主体字典反查、Keyset 游标分页与封顶计数）。
 *
 * <p><b>职责契约：</b>封装票据查询页全部筛选条件与索引执行模式，保证常用检索无需全表扫描、
 * 无需实时构建 4 表 {@code subjectNameCte}，且在 PostgreSQL / DM8 / GaussDB / H2 下行为一致。
 */
@Data
public class BillQueryCriteria {
    private String packageNo;
    private String packageNoRev;
    /** EXACT / PREFIX_OR_SUFFIX / CONTAINS */
    private String packageNoMode;

    private String billType;
    private String billStatus;
    private String circulationFlag;
    private Long subrangeStart;
    private Long subrangeEnd;
    private String restriction;
    private LocalDate dueDateFrom;
    private LocalDate dueDateTo;

    private String drawerName;
    private String acceptorName;
    private String currentHolderName;

    /** 主体名称内存字典反查分组（按渠道聚合 lookup_code，激活复合索引）。 */
    private List<ChannelCodesGroup> drawerKeyGroups = Collections.emptyList();
    private List<ChannelCodesGroup> acceptorKeyGroups = Collections.emptyList();
    private List<ChannelCodesGroup> holderKeyGroups = Collections.emptyList();
    private List<HolderCodeFallbackGroup> holderCodeFallbackGroups = Collections.emptyList();
    /** 任一名称筛选在主体字典中零命中时置为 true，直接 0ms 短路返回空结果。 */
    private boolean shortCircuitEmpty;
    /** 仅当主体字典命中数超过阈值时回退传统 CTE 路径，保证极端场景不丢结果。 */
    private boolean useLegacyPartyNameCte;

    private boolean fuzzyMatch;

    /** Keyset 复合游标（按 created_at DESC, id DESC 排序）。 */
    private Long cursorId;
    private LocalDateTime cursorCreatedAt;
    /** NEXT / PREV / LAST / ANCHOR / "" */
    private String cursorDirection;
    private int offset;
    private int limit;
    /** 封顶计数阈值（如 10001）；为 null 时执行精确计数。 */
    private Integer countCap;

    /** 跨列表跳转聚焦定位目标主键与入库时间。 */
    private Long focusBillId;
    private LocalDateTime focusCreatedAt;

    /**
     * 判断当前查询是否没有任何有效筛选条件（可直接读汇总表 O(1) 返回总数）。
     */
    public boolean isUnfiltered() {
        return isBlank(packageNo)
            && isBlank(billType)
            && isBlank(billStatus)
            && isBlank(circulationFlag)
            && subrangeStart == null
            && subrangeEnd == null
            && isBlank(restriction)
            && dueDateFrom == null
            && dueDateTo == null
            && isBlank(drawerName)
            && isBlank(acceptorName)
            && isBlank(currentHolderName);
    }

    /**
     * 若当前查询恰好命中某个可由 {@code sim_bill_stats} 直接提供的单一汇总维度
     * （无筛选、任一快捷状态/限制芯片、或单一票据状态），返回对应的 {@code stat_key}；
     * 否则返回 {@code null}。
     */
    public String resolveSingleStatKey() {
        if (!isBlank(packageNo)
            || !isBlank(billType)
            || subrangeStart != null
            || subrangeEnd != null
            || dueDateFrom != null
            || dueDateTo != null
            || !isBlank(drawerName)
            || !isBlank(acceptorName)
            || !isBlank(currentHolderName)) {
            return null;
        }
        boolean hasStatus = !isBlank(billStatus);
        boolean hasCirc = !isBlank(circulationFlag);
        boolean hasRestriction = !isBlank(restriction);
        int active = (hasStatus ? 1 : 0) + (hasCirc ? 1 : 0) + (hasRestriction ? 1 : 0);
        if (active == 0) {
            return "TOTAL";
        }
        if (active > 1) {
            return null;
        }
        if (hasStatus) {
            return "STATUS:" + billStatus.trim();
        }
        if (hasCirc && "可流通".equals(circulationFlag.trim())) {
            return "CIRCULABLE";
        }
        if (hasRestriction) {
            String r = restriction.trim();
            if ("FROZEN".equals(r)
                || "STOP_PAYMENT".equals(r)
                || "OVERDUE".equals(r)
                || "SETTLED".equals(r)
                || "BACK_ENDORSED".equals(r)) {
                return r;
            }
        }
        return null;
    }

    /**
     * 按输入特征计算票据包号最优索引路由模式。
     */
    public void resolveMatchModes() {
        if (!isBlank(packageNo)) {
            String trimmed = packageNo.trim();
            this.packageNo = trimmed;
            this.packageNoRev = MessageMaterializer.reverse(trimmed);
            if (!fuzzyMatch && trimmed.length() == 30) {
                this.packageNoMode = "EXACT";
            } else if (!fuzzyMatch) {
                this.packageNoMode = "PREFIX_OR_SUFFIX";
            } else {
                this.packageNoMode = "CONTAINS";
            }
        } else {
            this.packageNo = "";
            this.packageNoRev = null;
            this.packageNoMode = null;
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    /**
     * 按渠道分组的主体标识集合，供 SQL 生成 SARGable 的 `(channel = ? AND id IN (...))`。
     */
    @Data
    public static class ChannelCodesGroup {
        private final String channelCode;
        private final List<String> codes;
    }

    /**
     * 当前持票人机构代码回退分组：当 `current_holder_participant_identifier` 未命中已知主体字典时，
     * 按 `current_holder_participant_code` 精确模拟 `COALESCE(holder.display_name, holder_code.display_name)`。
     */
    @Data
    public static class HolderCodeFallbackGroup {
        private final String channelCode;
        private final List<String> matchedBranchCodes;
        private final List<String> excludedKnownIdentifiers;
    }
}
