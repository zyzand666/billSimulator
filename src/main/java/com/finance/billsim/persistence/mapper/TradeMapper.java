package com.finance.billsim.persistence.mapper;

import com.finance.billsim.domain.TradeQuoteRecord;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 转贴现对话报价和成交状态持久化。
 *
 * <p><b>职责契约：</b>持久化边界：本类只声明 SQL 查询和写入契约，不自行组合跨表业务决策；条件更新的受影响行数由调用方用于存在性、幂等或并发冲突判断。
 * <p><b>结构说明：</b>对外 SQL 契约包括 `insertQuote`、`findQuoteByBusinessCaseId`、`findQuoteByApplicationMessageId`、`findQuoteByQuoteId`、`updateQuoteReceived`、`updateQuoteAccepted`、`updateQuoteTerminated`、`updateQuoteForModification`；查询是否为空、更新是否命中由调用方按受影响行数处理。
 * <p><b>关键不变量：</b>SQL 的条件、排序和受影响行数是业务语义的一部分，Mapper 不得隐式改写调用方条件。
 */
@Mapper
public interface TradeMapper {
    /**
     * 向数据库写入报价记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param quote 报价对象，类型为 `TradeQuoteRecord`，作为“insertQuote”处理的输入。
     */
    void insertQuote(TradeQuoteRecord quote);

    /**
     * 从数据库读取`QuoteByBusinessCaseId`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param businessCaseId 业务案例主键。
     *
     * @return 返回匹配的 `TradeQuoteRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    TradeQuoteRecord findQuoteByBusinessCaseId(@Param("businessCaseId") Long businessCaseId);

    /**
     * 从数据库读取`QuoteByApplicationMessageId`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param applicationMessageInstanceId 申请相关报文实例数据库主键。
     *
     * @return 返回匹配的 `TradeQuoteRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    TradeQuoteRecord findQuoteByApplicationMessageId(
        @Param("applicationMessageInstanceId") Long applicationMessageInstanceId
    );

    /**
     * 从数据库读取`QuoteByQuoteId`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param quoteId 交易报价业务标识。
     *
     * @return 返回匹配的 `TradeQuoteRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    TradeQuoteRecord findQuoteByQuoteId(@Param("quoteId") String quoteId);

    /**
     * 按转发报文标识（CES.002/005/008 的 MsgId）查询对应报价记录。
     *
     * @param forwardMessageId 转发报文标识号。
     * @return 匹配的报价记录；未命中返回 null。
     */
    TradeQuoteRecord findQuoteByForwardMessageId(
        @Param("forwardMessageId") String forwardMessageId
    );

    /**
     * 更新最近一次下发给对手方的转发报文标识与最后发送方机构代码。
     *
     * @param id 报价记录主键。
     * @param forwardMessageId 转发报文标识号。
     * @param lastSenderBranch 最近一次发送方的机构参与者代码。
     */
    void updateQuoteForwardContext(
        @Param("id") Long id,
        @Param("forwardMessageId") String forwardMessageId,
        @Param("lastSenderBranch") String lastSenderBranch
    );

    /**
     * 查询所有未终结的对话报价，供日终未应答清退任务处理。
     *
     * @return 状态为 SENT 或 RECEIVED 的报价列表。
     */
    List<TradeQuoteRecord> findOpenQuotes();

    /**
     * 查询有界数量的未终结对话报价，供日终未应答清退任务及预览使用。
     *
     * @param limit 最大返回条数。
     * @return 状态为 SENT 或 RECEIVED 的报价列表。
     */
    List<TradeQuoteRecord> findOpenQuotesLimited(@Param("limit") int limit);

    /**
     * 按 SQL 条件更新`QuoteReceived`字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     * @param quoteId 交易报价业务标识。
     * @param quoteMessageId 报价报文业务标识。
     */
    void updateQuoteReceived(
        @Param("id") Long id,
        @Param("quoteId") String quoteId,
        @Param("quoteMessageId") String quoteMessageId
    );

    /**
     * 按 SQL 条件更新`QuoteAccepted`字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     * @param responseMessageInstanceId 应答相关报文实例数据库主键。
     * @param dealId 成交业务标识。
     */
    void updateQuoteAccepted(
        @Param("id") Long id,
        @Param("responseMessageInstanceId") Long responseMessageInstanceId,
        @Param("dealId") String dealId
    );

    /**
     * 按 SQL 条件更新`QuoteTerminated`字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     * @param status 需要写入或查询的业务状态。
     * @param responseMessageInstanceId 应答相关报文实例数据库主键。
     */
    void updateQuoteTerminated(
        @Param("id") Long id,
        @Param("status") String status,
        @Param("responseMessageInstanceId") Long responseMessageInstanceId
    );

    /**
     * 按 SQL 条件更新`QuoteForModification`字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     * @param applicationMessageInstanceId 申请相关报文实例数据库主键。
     * @param quoteMessageId 报价报文业务标识。
     * @param subrange 12 位起止序号组成的包含端点子票区间。
     * @param sumAmount sumamount对象，类型为 `java.math.BigDecimal`，作为“updateQuoteForModification”处理的输入。
     * @param tenorDays tenordays数值，用于方法中的计数、序号或状态判断。
     * @param partialDeal 是否允许部分成交。
     * @param quoteTime 报价time业务时间。
     * @param settlementSpeed 结算speed字符串值，具体格式由对应协议字段约束。
     * @param clearType clear类型代码。
     * @param latestSettlementTime latest结算time业务时间。
     * @param settlementMode 结算mode字符串值，具体格式由对应协议字段约束。
     * @param settlementAmount 结算amount对象，类型为 `java.math.BigDecimal`，作为“updateQuoteForModification”处理的输入。
     * @param settlementDate 结算日期业务日期。
     * @param tradeRate 交易rate对象，类型为 `java.math.BigDecimal`，作为“updateQuoteForModification”处理的输入。
     * @param payInterest pay利息对象，类型为 `java.math.BigDecimal`，作为“updateQuoteForModification”处理的输入。
     * @param yieldRate yieldrate对象，类型为 `java.math.BigDecimal`，作为“updateQuoteForModification”处理的输入。
     */
    void updateQuoteForModification(
        @Param("id") Long id,
        @Param("applicationMessageInstanceId") Long applicationMessageInstanceId,
        @Param("quoteMessageId") String quoteMessageId,
        @Param("packageNo") String packageNo,
        @Param("subrange") String subrange,
        @Param("draftNumber") Integer draftNumber,
        @Param("standardAmount") java.math.BigDecimal standardAmount,
        @Param("dueDate") java.time.LocalDate dueDate,
        @Param("maturityDate") java.time.LocalDate maturityDate,
        @Param("sumAmount") java.math.BigDecimal sumAmount,
        @Param("tenorDays") Integer tenorDays,
        @Param("partialDeal") String partialDeal,
        @Param("quoteTime") String quoteTime,
        @Param("settlementSpeed") String settlementSpeed,
        @Param("clearType") String clearType,
        @Param("latestSettlementTime") String latestSettlementTime,
        @Param("settlementMode") String settlementMode,
        @Param("settlementAmount") java.math.BigDecimal settlementAmount,
        @Param("settlementDate") java.time.LocalDate settlementDate,
        @Param("tradeRate") java.math.BigDecimal tradeRate,
        @Param("payInterest") java.math.BigDecimal payInterest,
        @Param("yieldRate") java.math.BigDecimal yieldRate,
        @Param("lastSenderBranch") String lastSenderBranch
    );

    /**
     * 从数据库读取`RecentQuotes`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @return 返回交易报价记录结果列表；空集合表示查询成功但无匹配记录。
     */
    /**
     * 更新回购式对话报价（BT02/BT03）的扩展双期与挑票字段。
     *
     * @param id 报价记录主键。
     * @param buyAmount 回购金额。
     * @param secondSettlementAmount 到期结算金额。
     * @param secondSettlementDate 到期结算日。
     * @param secondTradeRate 到期利率。
     * @param secondPayInterest 到期应付利息。
     * @param selectType 挑票类型。
     * @param packSeq 票据包编号。
     */
    void updateRepoQuoteFields(
        @Param("id") Long id,
        @Param("buyAmount") java.math.BigDecimal buyAmount,
        @Param("secondSettlementAmount") java.math.BigDecimal secondSettlementAmount,
        @Param("secondSettlementDate") java.time.LocalDate secondSettlementDate,
        @Param("secondTradeRate") java.math.BigDecimal secondTradeRate,
        @Param("secondPayInterest") java.math.BigDecimal secondPayInterest,
        @Param("selectType") String selectType,
        @Param("packSeq") String packSeq
    );

    List<TradeQuoteRecord> findRecentQuotes();
}
