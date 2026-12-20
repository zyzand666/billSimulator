package com.finance.billsim.persistence.mapper;

import com.finance.billsim.domain.MessagePayloadRecord;
import com.finance.billsim.domain.MessageQueryCriteria;
import com.finance.billsim.domain.MessageRecord;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 报文实例、载荷、处理状态和对话关系持久化。
 *
 * <p><b>职责契约：</b>持久化边界：本类只声明 SQL 查询和写入契约，不自行组合跨表业务决策；条件更新的受影响行数由调用方用于存在性、幂等或并发冲突判断。
 * <p><b>结构说明：</b>对外 SQL 契约包括 `insert`、`insertPayload`、`insertRelation`、`findById`、`findPayload`、`findByMessageId`、`findRecent`、`findPage`；查询是否为空、更新是否命中由调用方按受影响行数处理。
 * <p><b>关键不变量：</b>SQL 的条件、排序和受影响行数是业务语义的一部分，Mapper 不得隐式改写调用方条件。
 */
@Mapper
public interface MessageMapper {
    /**
     * 向数据库写入`insert`记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     */
    void insert(MessageRecord record);

    /**
     * 向数据库写入报文载荷记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     */
    void insertPayload(MessagePayloadRecord record);

    /**
     * 更新已持久化报文载荷的签名验证/加签结果。
     *
     * @param messageInstanceId 报文实例主键。
     * @param signatureResult 签名审计结果（如 `VERIFIED`、`SIGNED_SM2`、`VERIFY_FAILED:...`）。
     */
    void updatePayloadSignatureResult(
        @Param("messageInstanceId") Long messageInstanceId,
        @Param("signatureResult") String signatureResult
    );

    /**
     * 向数据库写入`Relation`记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param parentMessageInstanceId parent相关报文实例数据库主键。
     * @param childMessageInstanceId child相关报文实例数据库主键。
     * @param relationType 父子报文在业务流程中的关系类型。
     */
    void insertRelation(
        @Param("parentMessageInstanceId") Long parentMessageInstanceId,
        @Param("childMessageInstanceId") Long childMessageInstanceId,
        @Param("relationType") String relationType
    );

    /**
     * 从数据库读取`Id`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     *
     * @return 返回匹配的 `MessageRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    MessageRecord findById(@Param("id") Long id);

    /**
     * 从数据库读取报文载荷，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param messageInstanceId 报文instance业务标识。
     *
     * @return 返回匹配的 `MessagePayloadRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    MessagePayloadRecord findPayload(@Param("messageInstanceId") Long messageInstanceId);

    /**
     * 批量仅读取原始 XML 文本（不拉取 raw_transport_bytes 二进制大对象），消除 N+1 载荷查询。
     */
    List<Map<String, Object>> findRawXmlByMessageIds(@Param("ids") List<Long> ids);

    /**
     * 按精确原消息 ID 集合批量查询最新已受理应答报文主键（命中 V72 idx_sim_msg_code_orig_id 索引）。
     */
    List<Map<String, Object>> findLatestRepliesByOriginalMessageIds(
        @Param("messageCode") String messageCode,
        @Param("direction") String direction,
        @Param("processingStatus") String processingStatus,
        @Param("originalMessageIds") List<String> originalMessageIds
    );

    /**
     * 从数据库读取`MessageId`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param messageId 本次报文或传输消息的业务标识。
     *
     * @return 返回匹配的 `MessageRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    MessageRecord findByMessageId(@Param("messageId") String messageId);

    /**
     * 统计指定 MsgId 已存在的报文数量，用于入站唯一性快速检查和并发拒绝。
     *
     * <p>实现要点：SQL 使用计数而不是布尔表达式，避免 DM8 不支持把布尔值作为查询列；
     * 并发窗口由 `sim_message.message_id` 唯一索引兜底。只统计数量，不加载报文详情。
     *
     * @param messageId 本次报文或传输消息的业务标识。
     *
     * @return 已存在的报文数量，0 表示不存在。
     */
    long countByMessageId(@Param("messageId") String messageId);

    /**
     * 从数据库读取`Recent`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param offset 分页查询的 SQL 行偏移量。
     * @param limit 查询结果最大返回条数。
     *
     * @return 返回报文记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<MessageRecord> findRecent(
        @Param("offset") int offset,
        @Param("limit") int limit
    );

    /**
     * 从数据库读取`Page`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param offset 分页查询的 SQL 行偏移量。
     * @param limit 查询结果最大返回条数。
     * @param messageCode CPES 报文编号。
     * @param originalMessageCode 当前处理的原报文编号。
     * @param packageNo 30 位 CPES 票据包号。
     * @param subrangeStart 子票区间起始序号下限。
     * @param subrangeEnd 子票区间截止序号上限。
     * @param billType 票据种类精确匹配条件，例如银票 `AC01`、商票 `AC02`。
     * @param messageId 本次报文或传输消息的业务标识。
     * @param originalMessageId 需要关联或应答的原报文标识。
     * @param channelCode 渠道号，匹配发送或接收渠道；`000000` 表示票交所。
     * @param direction 传输方向：`U` 上行、`D` 下行。
     * @param processingStatus 报文处理状态，按状态码精确匹配。
     * @param timeFrom 时间下界（含），按接收时间或创建时间比较。
     * @param timeToExclusive 时间上界（不含），按接收时间或创建时间比较。
     *
     * @return 返回报文记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<MessageRecord> findPage(
        @Param("offset") int offset,
        @Param("limit") int limit,
        @Param("messageCode") String messageCode,
        @Param("originalMessageCode") String originalMessageCode,
        @Param("packageNo") String packageNo,
        @Param("subrangeStart") Long subrangeStart,
        @Param("subrangeEnd") Long subrangeEnd,
        @Param("billType") String billType,
        @Param("messageId") String messageId,
        @Param("originalMessageId") String originalMessageId,
        @Param("channelCode") String channelCode,
        @Param("direction") String direction,
        @Param("processingStatus") String processingStatus,
        @Param("timeFrom") LocalDateTime timeFrom,
        @Param("timeToExclusive") LocalDateTime timeToExclusive
    );

    /**
     * 从数据库读取`Matching`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param messageCode CPES 报文编号。
     * @param originalMessageCode 当前处理的原报文编号。
     * @param packageNo 30 位 CPES 票据包号。
     * @param subrangeStart 子票区间起始序号下限。
     * @param subrangeEnd 子票区间截止序号上限。
     * @param billType 票据种类精确匹配条件，例如银票 `AC01`、商票 `AC02`。
     * @param messageId 本次报文或传输消息的业务标识。
     * @param originalMessageId 需要关联或应答的原报文标识。
     * @param channelCode 渠道号，匹配发送或接收渠道；`000000` 表示票交所。
     * @param direction 传输方向：`U` 上行、`D` 下行。
     * @param processingStatus 报文处理状态，按状态码精确匹配。
     * @param timeFrom 时间下界（含），按接收时间或创建时间比较。
     * @param timeToExclusive 时间上界（不含），按接收时间或创建时间比较。
     *
     * @return 返回计算得到的数量、序号或汇总值。
     */
    Long countMatching(
        @Param("messageCode") String messageCode,
        @Param("originalMessageCode") String originalMessageCode,
        @Param("packageNo") String packageNo,
        @Param("subrangeStart") Long subrangeStart,
        @Param("subrangeEnd") Long subrangeEnd,
        @Param("billType") String billType,
        @Param("messageId") String messageId,
        @Param("originalMessageId") String originalMessageId,
        @Param("channelCode") String channelCode,
        @Param("direction") String direction,
        @Param("processingStatus") String processingStatus,
        @Param("timeFrom") LocalDateTime timeFrom,
        @Param("timeToExclusive") LocalDateTime timeToExclusive
    );

    /**
     * 判断指定主键的报文是否落在当前分页筛选结果内。
     *
     * <p>实现要点：复用与 `findPage` 完全一致的筛选条件，仅附加主键等值过滤，
     * 供跨页跳转定位目标报文是否被当前筛选排除。
     *
     * @param focusMessageId 需要定位的目标报文主键。
     * @param messageCode CPES 报文编号片段。
     * @param originalMessageCode 原报文编号片段。
     * @param packageNo 30 位 CPES 票据包号片段。
     * @param subrangeStart 子票区间起始序号下限。
     * @param subrangeEnd 子票区间截止序号上限。
     * @param billType 票据种类精确匹配条件。
     * @param messageId 本次报文消息标识片段。
     * @param originalMessageId 原报文消息标识片段。
     * @param channelCode 渠道号筛选条件。
     * @param direction 传输方向筛选条件。
     * @param processingStatus 报文处理状态筛选条件。
     * @param timeFrom 时间下界（含）。
     * @param timeToExclusive 时间上界（不含）。
     *
     * @return 命中返回 1，未命中返回 0。
     */
    Long countMatchingById(
        @Param("focusMessageId") Long focusMessageId,
        @Param("messageCode") String messageCode,
        @Param("originalMessageCode") String originalMessageCode,
        @Param("packageNo") String packageNo,
        @Param("subrangeStart") Long subrangeStart,
        @Param("subrangeEnd") Long subrangeEnd,
        @Param("billType") String billType,
        @Param("messageId") String messageId,
        @Param("originalMessageId") String originalMessageId,
        @Param("channelCode") String channelCode,
        @Param("direction") String direction,
        @Param("processingStatus") String processingStatus,
        @Param("timeFrom") LocalDateTime timeFrom,
        @Param("timeToExclusive") LocalDateTime timeToExclusive
    );

    /**
     * 统计在当前筛选和 `id DESC` 排序下排在目标报文之前的记录数，用于换算目标所在页码。
     *
     * <p>实现要点：与 `findPage` 使用相同的筛选条件与 `id DESC` 排序口径，统计 `m.id > focusMessageId`
     * 的条数，再由调用方按页大小取整得到 0 基页码。
     *
     * @param focusMessageId 需要定位的目标报文主键。
     * @param messageCode CPES 报文编号片段。
     * @param originalMessageCode 原报文编号片段。
     * @param packageNo 30 位 CPES 票据包号片段。
     * @param subrangeStart 子票区间起始序号下限。
     * @param subrangeEnd 子票区间截止序号上限。
     * @param billType 票据种类精确匹配条件。
     * @param messageId 本次报文消息标识片段。
     * @param originalMessageId 原报文消息标识片段。
     * @param channelCode 渠道号筛选条件。
     * @param direction 传输方向筛选条件。
     * @param processingStatus 报文处理状态筛选条件。
     * @param timeFrom 时间下界（含）。
     * @param timeToExclusive 时间上界（不含）。
     *
     * @return 排在目标报文之前的匹配记录总数。
     */
    Long countMatchingBefore(
        @Param("focusMessageId") Long focusMessageId,
        @Param("messageCode") String messageCode,
        @Param("originalMessageCode") String originalMessageCode,
        @Param("packageNo") String packageNo,
        @Param("subrangeStart") Long subrangeStart,
        @Param("subrangeEnd") Long subrangeEnd,
        @Param("billType") String billType,
        @Param("messageId") String messageId,
        @Param("originalMessageId") String originalMessageId,
        @Param("channelCode") String channelCode,
        @Param("direction") String direction,
        @Param("processingStatus") String processingStatus,
        @Param("timeFrom") LocalDateTime timeFrom,
        @Param("timeToExclusive") LocalDateTime timeToExclusive
    );

    /**
     * 叠加发送状态筛选条件分页查询报文实例。
     *
     * @return 符合筛选与发送状态条件的报文记录列表。
     */
    List<MessageRecord> findPageWithSendStatus(
        @Param("offset") int offset,
        @Param("limit") int limit,
        @Param("messageCode") String messageCode,
        @Param("originalMessageCode") String originalMessageCode,
        @Param("packageNo") String packageNo,
        @Param("subrangeStart") Long subrangeStart,
        @Param("subrangeEnd") Long subrangeEnd,
        @Param("billType") String billType,
        @Param("messageId") String messageId,
        @Param("originalMessageId") String originalMessageId,
        @Param("channelCode") String channelCode,
        @Param("direction") String direction,
        @Param("processingStatus") String processingStatus,
        @Param("sendStatus") String sendStatus,
        @Param("deliveryEndpoint") String deliveryEndpoint,
        @Param("routeMatchType") String routeMatchType,
        @Param("timeFrom") LocalDateTime timeFrom,
        @Param("timeToExclusive") LocalDateTime timeToExclusive
    );

    /**
     * 叠加发送状态、投递地址与路由命中级别筛选条件统计报文实例总数。
     *
     * @return 符合条件的记录数。
     */
    Long countMatchingWithSendStatus(
        @Param("messageCode") String messageCode,
        @Param("originalMessageCode") String originalMessageCode,
        @Param("packageNo") String packageNo,
        @Param("subrangeStart") Long subrangeStart,
        @Param("subrangeEnd") Long subrangeEnd,
        @Param("billType") String billType,
        @Param("messageId") String messageId,
        @Param("originalMessageId") String originalMessageId,
        @Param("channelCode") String channelCode,
        @Param("direction") String direction,
        @Param("processingStatus") String processingStatus,
        @Param("sendStatus") String sendStatus,
        @Param("deliveryEndpoint") String deliveryEndpoint,
        @Param("routeMatchType") String routeMatchType,
        @Param("timeFrom") LocalDateTime timeFrom,
        @Param("timeToExclusive") LocalDateTime timeToExclusive
    );

    /**
     * 叠加发送状态、投递地址与路由命中级别筛选条件判断目标报文主键是否命中。
     *
     * @return 命中返回 1，否则返回 0。
     */
    Long countMatchingByIdWithSendStatus(
        @Param("focusMessageId") Long focusMessageId,
        @Param("messageCode") String messageCode,
        @Param("originalMessageCode") String originalMessageCode,
        @Param("packageNo") String packageNo,
        @Param("subrangeStart") Long subrangeStart,
        @Param("subrangeEnd") Long subrangeEnd,
        @Param("billType") String billType,
        @Param("messageId") String messageId,
        @Param("originalMessageId") String originalMessageId,
        @Param("channelCode") String channelCode,
        @Param("direction") String direction,
        @Param("processingStatus") String processingStatus,
        @Param("sendStatus") String sendStatus,
        @Param("deliveryEndpoint") String deliveryEndpoint,
        @Param("routeMatchType") String routeMatchType,
        @Param("timeFrom") LocalDateTime timeFrom,
        @Param("timeToExclusive") LocalDateTime timeToExclusive
    );

    /**
     * 叠加发送状态、投递地址与路由命中级别筛选条件统计排在目标报文之前的记录数。
     *
     * @return 排在目标报文之前的匹配条数。
     */
    Long countMatchingBeforeWithSendStatus(
        @Param("focusMessageId") Long focusMessageId,
        @Param("messageCode") String messageCode,
        @Param("originalMessageCode") String originalMessageCode,
        @Param("packageNo") String packageNo,
        @Param("subrangeStart") Long subrangeStart,
        @Param("subrangeEnd") Long subrangeEnd,
        @Param("billType") String billType,
        @Param("messageId") String messageId,
        @Param("originalMessageId") String originalMessageId,
        @Param("channelCode") String channelCode,
        @Param("direction") String direction,
        @Param("processingStatus") String processingStatus,
        @Param("sendStatus") String sendStatus,
        @Param("deliveryEndpoint") String deliveryEndpoint,
        @Param("routeMatchType") String routeMatchType,
        @Param("timeFrom") LocalDateTime timeFrom,
        @Param("timeToExclusive") LocalDateTime timeToExclusive
    );

    /**
     * 从数据库读取`DistinctMessageCodes`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @return 返回string结果列表；空集合表示查询成功但无匹配记录。
     */
    List<String> findDistinctMessageCodes();

    /**
     * 从数据库读取`CorrelationId`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param correlationId correlation业务标识。
     *
     * @return 返回报文记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<MessageRecord> findByCorrelationId(@Param("correlationId") String correlationId);

    /**
     * 按报文编号集合读取最近的报文实例，供安全控制页面展示。
     *
     * <p>实现要点：按接收/创建时间倒序，最多返回指定条数；不改变原始报文状态。
     *
     * @param codes 报文编号集合。
     *
     * @return 最近的报文列表。
     */
    List<MessageRecord> findRecentByCodes(@Param("codes") List<String> codes);

    /**
     * 按报文编号集合分页读取报文实例，供公共控制记录表使用。
     *
     * <p>实现要点：按接收/创建时间倒序、主键倒序保证分页稳定；偏移量和条数由服务层
     * 规范化后传入，SQL 只执行分页查询，不改变报文状态。
     *
     * @param codes 报文编号集合。
     * @param offset 从 0 开始的行偏移量。
     * @param limit 当前页最大条数。
     *
     * @return 返回当前页报文列表；无匹配时返回空集合。
     */
    List<MessageRecord> findPageByCodes(
        @Param("codes") List<String> codes,
        @Param("offset") int offset,
        @Param("limit") int limit
    );

    /**
     * 统计指定报文编号集合的记录总数，供公共控制分页条使用。
     *
     * <p>实现要点：与分页查询使用同一组报文编号，保证总数和当前页口径一致；
     * 不读取报文载荷，避免大字段影响计数性能。
     *
     * @param codes 报文编号集合。
     *
     * @return 返回匹配的报文总数。
     */
    long countByCodes(@Param("codes") List<String> codes);

    /**
     * 按报文编号集合、传输方向和关键字分页读取公共控制报文。
     *
     * @param codes 报文编号集合。
     * @param direction 可选传输方向（`U`、`D`、`B`），为空时不限方向。
     * @param keywordPattern 可选小写模糊匹配串（如 `%ccm%`），为空时不限关键字。
     * @param offset 从 0 开始的行偏移量。
     * @param limit 当前页最大条数。
     *
     * @return 返回当前页报文列表；无匹配时返回空集合。
     */
    List<MessageRecord> findPageByCodesFiltered(
        @Param("codes") List<String> codes,
        @Param("direction") String direction,
        @Param("keywordPattern") String keywordPattern,
        @Param("offset") int offset,
        @Param("limit") int limit
    );

    /**
     * 按报文编号集合、传输方向和关键字统计公共控制报文总数。
     *
     * @param codes 报文编号集合。
     * @param direction 可选传输方向（`U`、`D`、`B`），为空时不限方向。
     * @param keywordPattern 可选小写模糊匹配串（如 `%ccm%`），为空时不限关键字。
     *
     * @return 返回匹配的报文总数。
     */
    long countByCodesFiltered(
        @Param("codes") List<String> codes,
        @Param("direction") String direction,
        @Param("keywordPattern") String keywordPattern
    );

    /**
     * 按票据包号读取该票据生命周期内的全部报文实例。
     *
     * <p>实现要点：按接收时间或创建时间升序返回，保证对话链顺序稳定；这是 MyBatis
     * Mapper 接口声明，SQL 在映射文件中执行。
     *
     * @param packageNo 30 位 CPES 票据包号。
     *
     * @return 返回报文记录结果列表；空集合表示该票据暂无报文。
     */
    List<MessageRecord> findByBusinessPackageNo(@Param("packageNo") String packageNo);

    /**
     * 按票据包号和选中子票区间读取覆盖该区间的报文。
     *
     * <p>实现要点：报文子票区间起止必须包住选中票据区间；整包标识 `0` 和空区间按
     * 包级报文保留。区间为空时退化为按包号查询，兼容不可分包票据。选中票据作为剩余包
     * 继续持有时，拆出其子票的业务申请报文区间不再覆盖剩余区间，因此额外按子票记录的
     * `split_business_case_id` 补充每个拆票步骤的首条业务报文，供前端标注拆票位置。
     *
     * @param packageNo 30 位 CPES 票据包号。
     * @param billId 选中票据的数据库主键，用于定位从该票据拆出的子票。
     * @param rangeStartNo 选中票据的子票区间起始序号。
     * @param rangeEndNo 选中票据的子票区间截止序号。
     *
     * @return 返回覆盖该区间的报文列表，按接收或创建时间升序排列。
     */
    List<MessageRecord> findByPackageAndSubrangeCoverage(
        @Param("packageNo") String packageNo,
        @Param("billId") Long billId,
        @Param("rangeStartNo") Long rangeStartNo,
        @Param("rangeEndNo") Long rangeEndNo
    );

    /**
     * 按 SQL 条件更新状态字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     * @param status 需要写入或查询的业务状态。
     * @param processingResultCode 处理中结果代码字符串值，具体格式由对应协议字段约束。
     * @param externalResultCode external结果代码字符串值，具体格式由对应协议字段约束。
     */
    void updateStatus(
        @Param("id") Long id,
        @Param("status") String status,
        @Param("processingResultCode") String processingResultCode,
        @Param("externalResultCode") String externalResultCode
    );

    /**
     * 按 SQL 条件更新`Processed`字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     * @param status 需要写入或查询的业务状态。
     * @param processingResultCode 处理中结果代码字符串值，具体格式由对应协议字段约束。
     * @param externalResultCode external结果代码字符串值，具体格式由对应协议字段约束。
     * @param businessCaseId 业务案例主键。
     */
    void markProcessed(
        @Param("id") Long id,
        @Param("status") String status,
        @Param("processingResultCode") String processingResultCode,
        @Param("externalResultCode") String externalResultCode,
        @Param("businessCaseId") Long businessCaseId
    );

    /**
     * 将出票生成的票据包号、子票区间和业务案例回写到报文索引。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；只更新可空的业务索引字段，不修改原始报文载荷。
     *
     * @param id 报文实例数据库主键。
     * @param businessPackageNo 30 位票据包号。
     * @param businessSubrange 子票起止区间。
     * @param businessCaseId 业务案例主键。
     */
    void attachBusinessReference(
        @Param("id") Long id,
        @Param("businessPackageNo") String businessPackageNo,
        @Param("businessSubrange") String businessSubrange,
        @Param("businessCaseId") Long businessCaseId
    );

    /**
     * 按 SQL 条件更新`Conversation`字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     * @param correlationId correlation业务标识。
     * @param rootMessageId 根报文业务标识。
     * @param businessCaseId 业务案例主键。
     */
    void associateConversation(
        @Param("id") Long id,
        @Param("correlationId") String correlationId,
        @Param("rootMessageId") Long rootMessageId,
        @Param("businessCaseId") Long businessCaseId
    );

    /**
     * 从数据库读取全部，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @return 返回计算得到的数量、序号或汇总值。
     */
    Long countAll();

    /**
     * 从数据库读取状态，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @return 返回mapstring结果列表；空集合表示查询成功但无匹配记录。
     */
    List<Map<String, Object>> countByStatus();

    /**
     * 高性能报文分页查询（支持 Keyset 游标分页、末页反序、锚点定位、延迟关联偏移分页与渠道双路索引归并）。
     *
     * @param criteria 已规范化并完成索引模式路由的查询条件。
     * @return 符合条件的报文列表。
     */
    List<MessageRecord> searchPage(@Param("c") MessageQueryCriteria criteria);

    /**
     * 高性能封顶/精确计数查询（设置 {@code countCap} 时最多扫描上限条数，防止百万级全索引 COUNT）。
     *
     * @param criteria 已规范化的查询条件。
     * @return 匹配记录数（封顶模式下最大为 {@code countCap}）。
     */
    Long countSearch(@Param("c") MessageQueryCriteria criteria);

    /**
     * 判断指定报文主键是否命中当前 {@link MessageQueryCriteria} 筛选条件。
     *
     * @param criteria 包含 {@code focusMessageId} 与筛选条件的查询对象。
     * @return 命中返回 1，未命中返回 0。
     */
    Long countSearchById(@Param("c") MessageQueryCriteria criteria);

    /**
     * 统计在当前筛选条件下排在 {@code focusMessageId} 之前的记录数（带封顶保护）。
     *
     * @param criteria 包含 {@code focusMessageId} 与筛选条件的查询对象。
     * @return 排在目标报文之前的记录数。
     */
    Long countSearchBefore(@Param("c") MessageQueryCriteria criteria);
}
