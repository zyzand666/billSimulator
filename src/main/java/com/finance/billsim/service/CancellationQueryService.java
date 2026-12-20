package com.finance.billsim.service;

import com.finance.billsim.domain.CancellationRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.CancellationMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import java.time.LocalDate;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * 撤销类业务查询服务。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `cancellationMapper`、`messageMapper`、`trim`；主要入口包括 `CancellationQueryService`、`page`、`detail`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class CancellationQueryService {
    private final CancellationMapper cancellationMapper;
    private final MessageMapper messageMapper;

    /**
     * 构造 `CancellationQueryService` 并保存运行期协作者。注入内容包括：cancellation持久化接口，用于读取或写入相关表、报文持久化接口，用于读取或写入相关表
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param cancellationMapper cancellation持久化接口，用于读取或写入相关表。
     * @param messageMapper 报文持久化接口，用于读取或写入相关表。
     */
    public CancellationQueryService(
        CancellationMapper cancellationMapper,
        MessageMapper messageMapper
    ) {
        this.cancellationMapper = cancellationMapper;
        this.messageMapper = messageMapper;
    }

    /**
     * 按业务不变量处理`page`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * @param page 分页页码，从 0 开始并用于计算 SQL 偏移量。
     * @param size 分页每页记录数。
     * @param businessDate 业务日期业务日期。
     * @param cancelType 撤销类型代码。
     * @param packageNo 30 位 CPES 票据包号。
     * @param subrangeStart 子票区间起始序号下限。
     * @param subrangeEnd 子票区间截止序号上限。
     * @param status 需要写入或查询的业务状态。
     *
     * @return 返回 `Map<String, Object>` 类型的处理结果。
     */
    public Map<String, Object> page(
        int page,
        int size,
        LocalDate businessDate,
        String cancelType,
        String packageNo,
        Long subrangeStart,
        Long subrangeEnd,
        String status
    ) {
        return page(
            page,
            size,
            businessDate,
            cancelType,
            packageNo,
            subrangeStart,
            subrangeEnd,
            status,
            "",
            ""
        );
    }

    /**
     * 分页查询撤销类业务记录，并返回当前基础筛选范围下的结果状态汇总计数。
     *
     * @param page 分页页码，从 0 开始并用于计算 SQL 偏移量。
     * @param size 分页每页记录数。
     * @param businessDate 业务日期。
     * @param cancelType 撤销类型代码。
     * @param packageNo 30 位 CPES 票据包号片段。
     * @param subrangeStart 子票区间起始序号下限。
     * @param subrangeEnd 子票区间截止序号上限。
     * @param status 结果状态码。
     * @param messageId 撤销报文消息 ID 片段。
     * @param reasonKeyword 原因码或结果说明关键词。
     *
     * @return 返回包含分页列表 `items`、总数 `total` 与状态汇总 `summary` 的映射结果。
     */
    public Map<String, Object> page(
        int page,
        int size,
        LocalDate businessDate,
        String cancelType,
        String packageNo,
        Long subrangeStart,
        Long subrangeEnd,
        String status,
        String messageId,
        String reasonKeyword
    ) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 500);
        String safeType = trim(cancelType);
        String safePackage = trim(packageNo);
        String safeStatus = trim(status);
        String safeMessageId = trim(messageId);
        String safeReasonKeyword = trim(reasonKeyword);
        long total = cancellationMapper.count(
            businessDate,
            safeType,
            safePackage,
            subrangeStart,
            subrangeEnd,
            safeStatus,
            safeMessageId,
            safeReasonKeyword
        );
        List<CancellationRecord> items = total == 0
            ? Collections.<CancellationRecord>emptyList()
            : cancellationMapper.findPage(
                safePage * safeSize,
                safeSize,
                businessDate,
                safeType,
                safePackage,
                subrangeStart,
                subrangeEnd,
                safeStatus,
                safeMessageId,
                safeReasonKeyword
            );
        List<Map<String, Object>> statusRows = cancellationMapper.countStatusSummary(
            businessDate,
            safeType,
            safePackage,
            subrangeStart,
            subrangeEnd,
            safeMessageId,
            safeReasonKeyword
        );
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("items", items);
        result.put("total", total);
        result.put("page", safePage);
        result.put("size", safeSize);
        result.put("summary", summarizeStatuses(statusRows));
        return result;
    }

    /**
     * 规范化按结果状态分组的计数结果，兼容达梦等数据库大写列名。
     */
    private Map<String, Long> summarizeStatuses(List<Map<String, Object>> rows) {
        Map<String, Long> summary = new LinkedHashMap<String, Long>();
        long total = 0L;
        if (rows != null) {
            for (Map<String, Object> row : rows) {
                Object statusObj = row.get("status_name");
                if (statusObj == null) {
                    statusObj = row.get("STATUS_NAME");
                }
                Object countObj = row.get("status_count");
                if (countObj == null) {
                    countObj = row.get("STATUS_COUNT");
                }
                long count = 0L;
                if (countObj instanceof Number) {
                    count = ((Number) countObj).longValue();
                } else if (countObj != null) {
                    try {
                        count = Long.parseLong(String.valueOf(countObj));
                    } catch (NumberFormatException ignored) {
                        count = 0L;
                    }
                }
                if (statusObj != null) {
                    summary.put(String.valueOf(statusObj), count);
                }
                total += count;
            }
        }
        summary.put("TOTAL", total);
        return summary;
    }

    /**
     * 按业务不变量处理`detail`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * @param id 业务记录数据库主键。
     *
     * @return 返回 `Map<String, Object>` 类型的处理结果。
     */
    public Map<String, Object> detail(Long id) {
        CancellationRecord record = cancellationMapper.findById(id);
        if (record == null) {
            return Collections.emptyMap();
        }
        MessageRecord cancelMessage = messageMapper.findById(
            record.getCancelMessageInstanceId()
        );
        List<MessageRecord> conversation = cancelMessage == null
            ? Collections.<MessageRecord>emptyList()
            : messageMapper.findByCorrelationId(cancelMessage.getCorrelationId());
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("cancellation", record);
        result.put("message", cancelMessage);
        result.put("conversation", conversation);
        return result;
    }

    /**
     * 处理`trim`，保证定长协议字段的补齐、截断和空白字符符合要求。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param value 待规范化、拼接或编码的输入值。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String trim(String value) {
        return value == null ? "" : value.trim();
    }
}
