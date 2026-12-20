package com.finance.billsim.domain;

import com.finance.billsim.service.MessageMaterializer;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.regex.Pattern;
import lombok.Data;

/**
 * 报文高性能分页查询条件对象（支持 SARGable 索引路由、尾号反查、Keyset 游标分页与封顶计数）。
 *
 * <p><b>职责契约：</b>封装报文查询页所有筛选条件及执行模式判定（精确 / 前缀 / 尾号反转 / 包含模糊），
 * 确保 SQL 层无需对索引列套用 {@code LOWER()} 或 {@code COALESCE()} 函数。
 */
@Data
public class MessageQueryCriteria {
    private static final Pattern FULL_MESSAGE_CODE = Pattern.compile("^[A-Z]{3}\\.[0-9]{3}\\.[0-9]{3}$");
    private static final Pattern PREFIX_MESSAGE_CODE = Pattern.compile("^[A-Z]{2,3}(?:\\.[0-9]{0,3}(?:\\.[0-9]{0,3})?)?$");

    private String messageCode;
    /** EXACT / PREFIX / CONTAINS */
    private String messageCodeMode;

    private String originalMessageCode;
    /** EXACT / PREFIX / CONTAINS */
    private String originalMessageCodeMode;

    private String packageNo;
    private String packageNoRev;
    /** EXACT / PREFIX_OR_SUFFIX / CONTAINS */
    private String packageNoMode;

    private Long subrangeStart;
    private Long subrangeEnd;
    private String billType;

    private String messageId;
    private String messageIdRev;
    /** EXACT / PREFIX_OR_SUFFIX / CONTAINS */
    private String messageIdMode;

    private String originalMessageId;
    private String originalMessageIdRev;
    /** EXACT / PREFIX_OR_SUFFIX / CONTAINS */
    private String originalMessageIdMode;

    private String channelCode;
    private String direction;
    private String processingStatus;
    private String sendStatus;
    private String deliveryEndpoint;
    private String routeMatchType;
    private LocalDateTime timeFrom;
    private LocalDateTime timeToExclusive;

    private boolean fuzzyMatch;

    /** 分页参数：游标或偏移模式。 */
    private Long cursorId;
    /** NEXT / PREV / LAST / ANCHOR / OFFSET */
    private String cursorDirection;
    private int offset;
    private int limit;
    /** 渠道双路 UNION 归并时单路拉取上限。 */
    private int channelMergeLimit;
    /** 封顶计数阈值（如 10001）；为 null 时执行全量精确统计。 */
    private Integer countCap;
    /** 跨页聚焦定位主键。 */
    private Long focusMessageId;

    /**
     * 判断当前查询是否没有任何有效筛选条件（用于走统计表 0ms fast-path）。
     *
     * @return 无任何筛选条件时返回 {@code true}。
     */
    public boolean isUnfiltered() {
        return isBlank(messageCode)
            && isBlank(originalMessageCode)
            && isBlank(packageNo)
            && subrangeStart == null
            && subrangeEnd == null
            && isBlank(billType)
            && isBlank(messageId)
            && isBlank(originalMessageId)
            && isBlank(channelCode)
            && isBlank(direction)
            && isBlank(processingStatus)
            && isBlank(sendStatus)
            && isBlank(deliveryEndpoint)
            && isBlank(routeMatchType)
            && timeFrom == null
            && timeToExclusive == null;
    }

    /**
     * 判断是否命中渠道筛选且可走发送/接收双路 B-Tree UNION ALL 归并路径。
     *
     * @return 适合走双路索引归并时返回 {@code true}。
     */
    public boolean useChannelUnionMerge() {
        return !isBlank(channelCode);
    }

    /**
     * 按输入特征与模糊开关计算各字段最优索引匹配模式。
     */
    public void resolveMatchModes() {
        if (!isBlank(messageCode)) {
            String upper = messageCode.trim().toUpperCase(Locale.ROOT);
            this.messageCode = upper;
            if (!fuzzyMatch && FULL_MESSAGE_CODE.matcher(upper).matches()) {
                this.messageCodeMode = "EXACT";
            } else if (!fuzzyMatch && PREFIX_MESSAGE_CODE.matcher(upper).matches()) {
                this.messageCodeMode = "PREFIX";
            } else {
                this.messageCodeMode = "CONTAINS";
            }
        } else {
            this.messageCode = "";
            this.messageCodeMode = null;
        }

        if (!isBlank(originalMessageCode)) {
            String upper = originalMessageCode.trim().toUpperCase(Locale.ROOT);
            this.originalMessageCode = upper;
            if (!fuzzyMatch && FULL_MESSAGE_CODE.matcher(upper).matches()) {
                this.originalMessageCodeMode = "EXACT";
            } else if (!fuzzyMatch && PREFIX_MESSAGE_CODE.matcher(upper).matches()) {
                this.originalMessageCodeMode = "PREFIX";
            } else {
                this.originalMessageCodeMode = "CONTAINS";
            }
        } else {
            this.originalMessageCode = "";
            this.originalMessageCodeMode = null;
        }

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

        if (!isBlank(messageId)) {
            String trimmed = messageId.trim();
            this.messageId = trimmed;
            this.messageIdRev = MessageMaterializer.reverse(trimmed);
            if (!fuzzyMatch && trimmed.length() == 33) {
                this.messageIdMode = "EXACT";
            } else if (!fuzzyMatch) {
                this.messageIdMode = "PREFIX_OR_SUFFIX";
            } else {
                this.messageIdMode = "CONTAINS";
            }
        } else {
            this.messageId = "";
            this.messageIdRev = null;
            this.messageIdMode = null;
        }

        if (!isBlank(originalMessageId)) {
            String trimmed = originalMessageId.trim();
            this.originalMessageId = trimmed;
            this.originalMessageIdRev = MessageMaterializer.reverse(trimmed);
            if (!fuzzyMatch && trimmed.length() == 33) {
                this.originalMessageIdMode = "EXACT";
            } else if (!fuzzyMatch) {
                this.originalMessageIdMode = "PREFIX_OR_SUFFIX";
            } else {
                this.originalMessageIdMode = "CONTAINS";
            }
        } else {
            this.originalMessageId = "";
            this.originalMessageIdRev = null;
            this.originalMessageIdMode = null;
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
