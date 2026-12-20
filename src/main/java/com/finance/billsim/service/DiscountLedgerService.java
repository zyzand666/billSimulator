package com.finance.billsim.service;

import com.finance.billsim.domain.DiscountLedgerRecord;
import com.finance.billsim.domain.DiscountLedgerSummary;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.DiscountLedgerMapper;
import com.finance.billsim.persistence.mapper.DiscountMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import java.time.LocalDate;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * 贴现台账分页、汇总和详情查询服务。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `ledgerMapper`、`discountMapper`、`messageMapper`、`trim`；主要入口包括 `DiscountLedgerService`、`page`、`summary`、`detail`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class DiscountLedgerService {
    private final DiscountLedgerMapper ledgerMapper;
    private final DiscountMapper discountMapper;
    private final MessageMapper messageMapper;

    /**
     * 构造 `DiscountLedgerService` 并保存运行期协作者。注入内容包括：ledger持久化接口，用于读取或写入相关表、贴现持久化接口，用于读取或写入相关表、报文持久化接口，用于读取或写入相关表
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param ledgerMapper ledger持久化接口，用于读取或写入相关表。
     * @param discountMapper 贴现持久化接口，用于读取或写入相关表。
     * @param messageMapper 报文持久化接口，用于读取或写入相关表。
     */
    public DiscountLedgerService(
        DiscountLedgerMapper ledgerMapper,
        DiscountMapper discountMapper,
        MessageMapper messageMapper
    ) {
        this.ledgerMapper = ledgerMapper;
        this.discountMapper = discountMapper;
        this.messageMapper = messageMapper;
    }

    /**
     * 按业务不变量处理`page`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * @param page 分页页码，从 0 开始并用于计算 SQL 偏移量。
     * @param size 分页每页记录数。
     * @param dateFrom 日期from业务日期。
     * @param dateTo 日期至业务日期。
     * @param businessCategory 票据业务类别。
     * @param businessStatus 业务案例的最新状态。
     * @param packageNo 30 位 CPES 票据包号。
     * @param subrangeStart 子票区间起始序号下限。
     * @param subrangeEnd 子票区间截止序号上限。
     * @param applicantParticipantCode applicant相关直接参与者代码。
     * @param investorParticipantCode investor相关直接参与者代码。
     * @param clearingOrderNo 清算orderno号码。
     *
     * @return 返回 `Map<String, Object>` 类型的处理结果。
     */
    public Map<String, Object> page(
        int page,
        int size,
        LocalDate dateFrom,
        LocalDate dateTo,
        String businessCategory,
        String businessStatus,
        String packageNo,
        Long subrangeStart,
        Long subrangeEnd,
        String applicantParticipantCode,
        String investorParticipantCode,
        String clearingOrderNo
    ) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 500);
        String category = trim(businessCategory);
        String status = trim(businessStatus);
        String safePackage = trim(packageNo);
        String applicant = trim(applicantParticipantCode);
        String investor = trim(investorParticipantCode);
        String clearing = trim(clearingOrderNo);
        long total = ledgerMapper.count(
            dateFrom,
            dateTo,
            category,
            status,
            safePackage,
            subrangeStart,
            subrangeEnd,
            applicant,
            investor,
            clearing
        );
        List<DiscountLedgerRecord> items = total == 0
            ? Collections.<DiscountLedgerRecord>emptyList()
            : ledgerMapper.findPage(
                safePage * safeSize,
                safeSize,
                dateFrom,
                dateTo,
                category,
                status,
                safePackage,
                subrangeStart,
                subrangeEnd,
                applicant,
                investor,
                clearing
            );
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("items", items);
        result.put("total", total);
        result.put("page", safePage);
        result.put("size", safeSize);
        return result;
    }

    /**
     * 计算或汇总`mary`，使用项目约定的金额、比例和计息精度。
     *
     * <p>实现要点：直接执行精确计算并返回结果，不产生持久化副作用。
     *
     * @param dateFrom 日期from业务日期。
     * @param dateTo 日期至业务日期。
     * @param businessCategory 票据业务类别。
     * @param businessStatus 业务案例的最新状态。
     * @param packageNo 30 位 CPES 票据包号。
     * @param subrangeStart 子票区间起始序号下限。
     * @param subrangeEnd 子票区间截止序号上限。
     * @param applicantParticipantCode applicant相关直接参与者代码。
     * @param investorParticipantCode investor相关直接参与者代码。
     * @param clearingOrderNo 清算orderno号码。
     *
     * @return 返回 `DiscountLedgerSummary` 类型的处理结果。
     */
    public DiscountLedgerSummary summary(
        LocalDate dateFrom,
        LocalDate dateTo,
        String businessCategory,
        String businessStatus,
        String packageNo,
        Long subrangeStart,
        Long subrangeEnd,
        String applicantParticipantCode,
        String investorParticipantCode,
        String clearingOrderNo
    ) {
        return ledgerMapper.summarize(
            dateFrom,
            dateTo,
            trim(businessCategory),
            trim(businessStatus),
            trim(packageNo),
            subrangeStart,
            subrangeEnd,
            trim(applicantParticipantCode),
            trim(investorParticipantCode),
            trim(clearingOrderNo)
        );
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
        DiscountLedgerRecord discount = ledgerMapper.findById(id);
        if (discount == null) {
            return Collections.emptyMap();
        }
        MessageRecord application = messageMapper.findById(
            discount.getApplicationMessageInstanceId()
        );
        List<MessageRecord> conversation = application == null
            ? Collections.<MessageRecord>emptyList()
            : messageMapper.findByCorrelationId(application.getCorrelationId());
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("discount", discount);
        result.put(
            "redemption",
            discount.getId() == null
                ? null
                : discountMapper.findRedemptionByDiscountId(discount.getId())
        );
        result.put("message", application);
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
