package com.finance.billsim.persistence.mapper;

import com.finance.billsim.domain.TradeAnonymousQuoteRecord;
import com.finance.billsim.domain.TradeBillRecord;
import com.finance.billsim.domain.TradeClickQuoteRecord;
import com.finance.billsim.domain.TradeDealRecord;
import com.finance.billsim.domain.TradeInquiryRecord;
import java.time.LocalDate;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 交易族报价、询价、成交和票据明细持久化。
 *
 * <p><b>职责契约：</b>持久化边界：本类只声明 SQL 查询和写入契约，不自行组合跨表业务决策；条件更新的受影响行数由调用方用于存在性、幂等或并发冲突判断。
 * <p><b>结构说明：</b>对外 SQL 契约包括 `insertTradeBill`、`findTradeBills`、`deleteTradeBills`、`deleteTradeBill`、`updateTradeBillStatus`、`updateTradeBillStatusByPackageOnly`、`updateTradeBillStatusByPackage`、`insertInquiry`；查询是否为空、更新是否命中由调用方按受影响行数处理。
 * <p><b>关键不变量：</b>SQL 的条件、排序和受影响行数是业务语义的一部分，Mapper 不得隐式改写调用方条件。
 */
@Mapper
public interface TradeFamilyMapper {
    /**
     * 向数据库写入交易票据记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     */
    void insertTradeBill(TradeBillRecord record);

    /**
     * 从数据库读取交易票据集合，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param tradeObjectType 交易object类型代码。
     * @param tradeObjectId 交易object业务标识。
     *
     * @return 返回交易票据记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<TradeBillRecord> findTradeBills(
        @Param("tradeObjectType") String tradeObjectType,
        @Param("tradeObjectId") Long tradeObjectId
    );

    /**
     * 按主键或业务键删除`deleteTradeBills`关联数据。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param tradeObjectType 交易object类型代码。
     * @param tradeObjectId 交易object业务标识。
     */
    void deleteTradeBills(
        @Param("tradeObjectType") String tradeObjectType,
        @Param("tradeObjectId") Long tradeObjectId
    );

    /**
     * 按主键或业务键删除`deleteTradeBill`关联数据。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param tradeObjectType 交易object类型代码。
     * @param tradeObjectId 交易object业务标识。
     * @param packageNo 30 位 CPES 票据包号。
     * @param subrange 12 位起止序号组成的包含端点子票区间。
     */
    void deleteTradeBill(
        @Param("tradeObjectType") String tradeObjectType,
        @Param("tradeObjectId") Long tradeObjectId,
        @Param("packageNo") String packageNo,
        @Param("subrange") String subrange
    );

    /**
     * 按 SQL 条件更新交易票据状态字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     * @param instrumentStatus instrument状态码。
     */
    void updateTradeBillStatus(
        @Param("id") Long id,
        @Param("instrumentStatus") String instrumentStatus
    );

    /**
     * 按 SQL 条件更新`TradeBillStatusByPackageOnly`字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param tradeObjectType 交易object类型代码。
     * @param tradeObjectId 交易object业务标识。
     * @param packageNo 30 位 CPES 票据包号。
     * @param instrumentStatus instrument状态码。
     */
    void updateTradeBillStatusByPackageOnly(
        @Param("tradeObjectType") String tradeObjectType,
        @Param("tradeObjectId") Long tradeObjectId,
        @Param("packageNo") String packageNo,
        @Param("instrumentStatus") String instrumentStatus
    );

    /**
     * 按 SQL 条件更新`TradeBillStatusByPackage`字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param tradeObjectType 交易object类型代码。
     * @param tradeObjectId 交易object业务标识。
     * @param packageNo 30 位 CPES 票据包号。
     * @param subrange 12 位起止序号组成的包含端点子票区间。
     * @param instrumentStatus instrument状态码。
     */
    void updateTradeBillStatusByPackage(
        @Param("tradeObjectType") String tradeObjectType,
        @Param("tradeObjectId") Long tradeObjectId,
        @Param("packageNo") String packageNo,
        @Param("subrange") String subrange,
        @Param("instrumentStatus") String instrumentStatus
    );

    /**
     * 向数据库写入询价记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     */
    void insertInquiry(TradeInquiryRecord record);

    /**
     * 从数据库读取`InquiryByReqId`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param reqId req业务标识。
     *
     * @return 返回匹配的 `TradeInquiryRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    TradeInquiryRecord findInquiryByReqId(@Param("reqId") String reqId);

    /**
     * 从数据库读取`InquiryByApplicationMessageId`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param applicationMessageInstanceId 申请相关报文实例数据库主键。
     *
     * @return 返回匹配的 `TradeInquiryRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    TradeInquiryRecord findInquiryByApplicationMessageId(
        @Param("applicationMessageInstanceId") Long applicationMessageInstanceId
    );

    /**
     * 从数据库读取`RecentInquiries`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @return 返回交易询价记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<TradeInquiryRecord> findRecentInquiries();

    /**
     * 按 SQL 条件更新询价字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     */
    void updateInquiry(TradeInquiryRecord record);

    /**
     * 向数据库写入点击成交报价记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     */
    void insertClickQuote(TradeClickQuoteRecord record);

    /**
     * 从数据库读取`ClickQuoteByQuoteId`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param quoteId 交易报价业务标识。
     *
     * @return 返回匹配的 `TradeClickQuoteRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    TradeClickQuoteRecord findClickQuoteByQuoteId(@Param("quoteId") String quoteId);

    /**
     * 从数据库读取`ClickQuoteByApplicationMessageId`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param applicationMessageInstanceId 申请相关报文实例数据库主键。
     *
     * @return 返回匹配的 `TradeClickQuoteRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    TradeClickQuoteRecord findClickQuoteByApplicationMessageId(
        @Param("applicationMessageInstanceId") Long applicationMessageInstanceId
    );

    /**
     * 从数据库读取`RecentClickQuotes`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @return 返回交易点击成交报价记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<TradeClickQuoteRecord> findRecentClickQuotes();

    /**
     * 按 SQL 条件更新点击成交报价字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     */
    void updateClickQuote(TradeClickQuoteRecord record);

    /**
     * 向数据库写入匿名报价记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     */
    void insertAnonymousQuote(TradeAnonymousQuoteRecord record);

    /**
     * 从数据库读取`AnonymousQuoteById`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     *
     * @return 返回匹配的 `TradeAnonymousQuoteRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    TradeAnonymousQuoteRecord findAnonymousQuoteById(@Param("id") Long id);

    /**
     * 从数据库读取`AnonymousQuoteByQuoteId`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param quoteId 交易报价业务标识。
     *
     * @return 返回匹配的 `TradeAnonymousQuoteRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    TradeAnonymousQuoteRecord findAnonymousQuoteByQuoteId(@Param("quoteId") String quoteId);

    /**
     * 从数据库读取`AnonymousQuoteByApplicationMessageId`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param applicationMessageInstanceId 申请相关报文实例数据库主键。
     *
     * @return 返回匹配的 `TradeAnonymousQuoteRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    TradeAnonymousQuoteRecord findAnonymousQuoteByApplicationMessageId(
        @Param("applicationMessageInstanceId") Long applicationMessageInstanceId
    );

    /**
     * 从数据库读取`RecentAnonymousQuotes`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @return 返回交易匿名报价记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<TradeAnonymousQuoteRecord> findRecentAnonymousQuotes();

    /**
     * 按 SQL 条件更新匿名报价字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     */
    void updateAnonymousQuote(TradeAnonymousQuoteRecord record);

    /**
     * 向数据库写入成交记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     */
    void insertDeal(TradeDealRecord record);

    /**
     * 从数据库读取`DealByDealId`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param dealId 成交业务标识。
     *
     * @return 返回匹配的 `TradeDealRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    TradeDealRecord findDealByDealId(@Param("dealId") String dealId);

    /**
     * 按业务案例主键查询关联交易成交单（用于 CIM.025/10-7 历史行为当事方反查）。
     *
     * @param businessCaseId 业务案例主键。
     * @return 最新一条成交单；不存在时返回 null。
     */
    TradeDealRecord findDealByBusinessCaseId(@Param("businessCaseId") Long businessCaseId);

    /**
     * 按成交单号查询同笔撮合关联的全部匿名点击报价记录（含正/逆回购双方）。
     *
     * @param dealId 成交单编号。
     * @return 关联匿名点击报价列表。
     */
    List<TradeAnonymousQuoteRecord> findAnonymousQuotesByDealId(@Param("dealId") String dealId);

    /**
     * 从数据库读取`DealsByObject`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param tradeObjectType 交易object类型代码。
     * @param tradeObjectId 交易object业务标识。
     *
     * @return 返回交易成交记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<TradeDealRecord> findDealsByObject(
        @Param("tradeObjectType") String tradeObjectType,
        @Param("tradeObjectId") Long tradeObjectId
    );

    /**
     * 从数据库读取`RecentDeals`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @return 返回交易成交记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<TradeDealRecord> findRecentDeals();

    /**
     * 从数据库读取`RecentTradeBills`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @return 返回交易票据记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<TradeBillRecord> findRecentTradeBills();

    /**
     * 按 SQL 条件更新成交清算字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     * @param clearingStatus 清算状态码。
     * @param dealStatus 成交状态码。
     * @param failureReason 失败reason字符串值，具体格式由对应协议字段约束。
     * @param responseMessageInstanceId 应答相关报文实例数据库主键。
     */
    void updateDealClearing(
        @Param("id") Long id,
        @Param("clearingStatus") String clearingStatus,
        @Param("dealStatus") String dealStatus,
        @Param("failureReason") String failureReason,
        @Param("responseMessageInstanceId") Long responseMessageInstanceId
    );

    /**
     * 查询所有在途意向询价，供日终清退使用。
     *
     * @return 状态为 SENT 或 MODIFIED 的意向询价列表。
     */
    List<TradeInquiryRecord> findOpenInquiries();

    List<TradeInquiryRecord> findOpenInquiriesLimited(@Param("limit") int limit);

    /**
     * 查询所有未终结点击成交报价，供日终清退使用。
     *
     * @return 状态为 SENT、RECEIVED 或 PARTIALLY_FILLED 的报价列表。
     */
    List<TradeClickQuoteRecord> findOpenClickQuotes();

    List<TradeClickQuoteRecord> findOpenClickQuotesLimited(@Param("limit") int limit);

    /**
     * 查询所有未终结匿名点击报价（包括待匹配及已匹配待提票），供日终清退使用。
     *
     * @return 状态为 SENT 或 MATCHED 且未结清的匿名报价列表。
     */
    List<TradeAnonymousQuoteRecord> findOpenAnonymousQuotes();

    List<TradeAnonymousQuoteRecord> findOpenAnonymousQuotesLimited(@Param("limit") int limit);

    /**
     * 查找可与当前匿名点击报价撮合的对手方挂单。
     *
     * @param oppositeDirection 对手方交易方向（CRD01/CRD02）。
     * @param billType 票据种类（AC01/AC02）。
     * @param tenorCode 期限代码（如 1D、7D）。
     * @param firstSettlementDate 首期结算日。
     * @param secondSettlementDate 到期结算日。
     * @param excludeBranch 排除本方机构代码，禁止自成交。
     * @return 按价格优先、时间优先排列的候选对手方挂单列表。
     */
    List<TradeAnonymousQuoteRecord> findOpenAnonymousQuotesForMatch(
        @Param("oppositeDirection") String oppositeDirection,
        @Param("billType") String billType,
        @Param("tenorCode") String tenorCode,
        @Param("firstSettlementDate") LocalDate firstSettlementDate,
        @Param("secondSettlementDate") LocalDate secondSettlementDate,
        @Param("excludeBranch") String excludeBranch,
        @Param("acceptType") String acceptType,
        @Param("acceptingBranchType") String acceptingBranchType
    );

    /**
     * 查询到期结算日不晚于当前营业日的在途回购成交单（质押式/买断式/再贴现质押回购）。
     *
     * @param businessDate 当前营业日。
     * @return 待到期解押或返还的回购成交单列表。
     */
    List<TradeDealRecord> findDueRepoDeals(@Param("businessDate") LocalDate businessDate);

    List<TradeDealRecord> findDueRepoDealsLimited(
        @Param("businessDate") LocalDate businessDate,
        @Param("limit") int limit
    );
}
