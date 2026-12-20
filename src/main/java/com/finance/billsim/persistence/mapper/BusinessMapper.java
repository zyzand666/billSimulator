package com.finance.billsim.persistence.mapper;

import com.finance.billsim.domain.BillQueryCriteria;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BillStateEventRecord;
import com.finance.billsim.domain.BusinessCaseRecord;
import com.finance.billsim.domain.EndorsementRecord;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 票据、业务案例、背书、状态事件和虚拟动作持久化。
 *
 * <p><b>职责契约：</b>持久化边界：本类只声明 SQL 查询和写入契约，不自行组合跨表业务决策；条件更新的受影响行数由调用方用于存在性、幂等或并发冲突判断。
 * <p><b>结构说明：</b>对外 SQL 契约包括 `insertBusinessCase`、`findBusinessCaseById`、`insertBill`、`insertBillPartyRole`、`updateBusinessCaseStatus`、`updateBusinessCaseResponseRouting`、`insertEndorsement`、`findEndorsementByBusinessCaseId`；查询是否为空、更新是否命中由调用方按受影响行数处理。
 * <p><b>关键不变量：</b>SQL 的条件、排序和受影响行数是业务语义的一部分，Mapper 不得隐式改写调用方条件。
 */
@Mapper
public interface BusinessMapper {
    /**
     * 向数据库写入业务案例记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     */
    void insertBusinessCase(BusinessCaseRecord record);

    /**
     * 从数据库读取`BusinessCaseById`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     *
     * @return 返回匹配的 `BusinessCaseRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    BusinessCaseRecord findBusinessCaseById(@Param("id") Long id);

    /**
     * 按业务幂等键查询业务案例，用于到期自动提示付款的重复批处理保护。
     *
     * @param businessKey 业务幂等键。
     *
     * @return 匹配的业务案例；不存在时返回 null。
     */
    /**
     * 按主键加行锁读取业务案例，供 CIM.002 撤销与 CIM.004 应答串行化并发控制。
     *
     * @param id 业务案例主键。
     * @return 加锁后的业务案例记录；不存在时返回 null。
     */
    BusinessCaseRecord findBusinessCaseByIdForUpdate(@Param("id") Long id);

    /**
     * 将指定票据的结清标记置为 1。
     *
     * @param billId 票据主键。
     */
    void markBillSettled(@Param("billId") Long billId);

    BusinessCaseRecord findBusinessCaseByKey(@Param("businessKey") String businessKey);

    /**
     * 向数据库写入票据记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     */
    void insertBill(BillRecord record);

    /**
     * 向数据库写入`BillPartyRole`记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param billId 票据主档数据库主键。
     * @param partyRole 参与方role字符串值，具体格式由对应协议字段约束。
     * @param participantCode 参与者代码字符串值，具体格式由对应协议字段约束。
     * @param businessChannelCode 业务渠道代码。
     * @param subjectIdentifier 主体相关主体识别代码。
     */
    void insertBillPartyRole(
        @Param("billId") Long billId,
        @Param("partyRole") String partyRole,
        @Param("participantCode") String participantCode,
        @Param("businessChannelCode") String businessChannelCode,
        @Param("subjectIdentifier") String subjectIdentifier
    );

    /**
     * 按 SQL 条件更新业务案例状态字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     * @param businessStatus 业务案例的最新状态。
     * @param currentStep 业务案例当前处理步骤。
     */
    void updateBusinessCaseStatus(
        @Param("id") Long id,
        @Param("businessStatus") String businessStatus,
        @Param("currentStep") String currentStep
    );

    /**
     * 登记业务案例的根报文实例，供后续通知或自动拒付追溯原发起信息。
     *
     * <p>实现要点：自动到期提示付款没有 NES.011.001 申请报文，生成 CIM.018 NT01 后
     * 把该通知登记为根报文；后续 NT05 以它为原报文来源。
     *
     * @param id 业务案例主键。
     * @param rootMessageInstanceId 根报文实例主键。
     */
    void updateBusinessCaseRootMessage(
        @Param("id") Long id,
        @Param("rootMessageInstanceId") Long rootMessageInstanceId
    );

    /**
     * 按 SQL 条件更新`BusinessCaseResponseRouting`字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     * @param counterpartyParticipantCode 交易对手直接参与者代码。
     * @param sameParticipantFlag same参与者状态标志。
     */
    void updateBusinessCaseResponseRouting(
        @Param("id") Long id,
        @Param("counterpartyParticipantCode") String counterpartyParticipantCode,
        @Param("sameParticipantFlag") Integer sameParticipantFlag
    );

    /**
     * 向数据库写入背书记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     */
    void insertEndorsement(EndorsementRecord record);

    /**
     * 从数据库读取`EndorsementByBusinessCaseId`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param businessCaseId 业务案例主键。
     *
     * @return 返回匹配的 `EndorsementRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    EndorsementRecord findEndorsementByBusinessCaseId(
        @Param("businessCaseId") Long businessCaseId
    );

    /**
     * 按票据包号和子票区间查询已签收背书，供贸易信息登记校验买卖双方。
     *
     * <p>实现要点：只接受 application_status 为 ACCEPTED 的背书，按主键倒序取最近一笔。
     *
     * @param packageNo 票据包号。
     * @param subrange 子票区间。
     *
     * @return 返回已签收背书；未命中时返回 null。
     */
    EndorsementRecord findAcceptedEndorsementByPackageAndSubrange(
        @Param("packageNo") String packageNo,
        @Param("subrange") String subrange
    );

    /**
     * 按票据包号和行为流水号查询已签收背书。
     *
     * <p>实现要点：行为流水号在背书签收时按票据包递增写入，同一包号内唯一。
     *
     * @param packageNo 票据包号。
     * @param behaviorSeq 票据行为流水号。
     * @return 返回已签收背书；未命中时返回 null。
     */
    EndorsementRecord findAcceptedEndorsementBySequence(
        @Param("packageNo") String packageNo,
        @Param("behaviorSeq") String behaviorSeq
    );

    /**
     * 查询票据包内全部已签收背书，按受理顺序排列。
     *
     * <p>实现要点：用于历史背书没有行为流水号时按顺序回退匹配。
     *
     * @param packageNo 票据包号。
     * @return 返回已签收背书列表。
     */
    java.util.List<EndorsementRecord> findAcceptedEndorsements(
        @Param("packageNo") String packageNo
    );

    /**
     * 统计票据包内已签收的背书数量，用于分配下一个行为流水号。
     *
     * @param packageNo 票据包号。
     * @return 返回已签收背书数量。
     */
    int countAcceptedEndorsements(@Param("packageNo") String packageNo);

    /**
     * 写入背书的行为流水号。
     *
     * @param id 背书主键。
     * @param behaviorSeq 票据行为流水号。
     */
    void updateEndorsementBehaviorSeq(
        @Param("id") Long id,
        @Param("behaviorSeq") String behaviorSeq
    );

    /**
     * 按票据包号和子票区间查询票据主档，供贸易信息登记定位具体子票据。
     *
     * <p>实现要点：包号和起止序号精确匹配，不按持有区间包含关系放宽。
     *
     * @param packageNo 票据包号。
     * @param rangeStartNo 子票区间起始序号。
     * @param rangeEndNo 子票区间截止序号。
     *
     * @return 返回票据；未命中时返回 null。
     */
    BillRecord findBillByPackageNoAndRange(
        @Param("packageNo") String packageNo,
        @Param("rangeStartNo") Long rangeStartNo,
        @Param("rangeEndNo") Long rangeEndNo
    );

    /**
     * 查询指定票据上最近一笔带指定不得转让标记的背书记录。
     *
     * <p>实现要点：按主键倒序取第一条，用于确定不得转让撤销申请的应答背书人。
     *
     * @param packageNo 30 位 CPES 票据包号。
     * @param transferabilityMark 不得转让标记，例如 EM01。
     *
     * @return 返回匹配的背书记录；未命中时返回 `null`。
     */
    EndorsementRecord findLatestMarkedEndorsement(
        @Param("packageNo") String packageNo,
        @Param("transferabilityMark") String transferabilityMark
    );

    /**
     * 从数据库读取`BillForUpdate`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param packageNo 30 位 CPES 票据包号。
     *
     * @return 返回匹配的 `BillRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    /**
     * 按主键加行锁读取票据主档，用于拆包子票场景的精确并发更新。
     *
     * @param id 票据主键。
     * @return 加锁后的票据记录；不存在时返回 null。
     */
    BillRecord findBillForUpdateById(@Param("id") Long id);

    /**
     * 按票据包号和子票起止序号加行锁读取票据主档。
     *
     * @param packageNo 票据包号。
     * @param rangeStartNo 子票起始序号。
     * @param rangeEndNo 子票截止序号。
     * @return 匹配的票据记录；不存在时返回 null。
     */
    BillRecord findBillForUpdateByPackageAndRange(
        @Param("packageNo") String packageNo,
        @Param("rangeStartNo") Long rangeStartNo,
        @Param("rangeEndNo") Long rangeEndNo
    );

    BillRecord findBillForUpdate(@Param("packageNo") String packageNo);

    /**
     * 按票据包号、当前持有人和子票区间起始值锁定票据。
     *
     * <p>实现要点：拆包后同一包号存在多条区间记录，必须用持有人和区间起点定位；
     * 未提供起始值时回退为持有人名下最早区间。
     *
     * @param packageNo 30 位 CPES 票据包号。
     * @param holderChannelCode 当前持有人渠道代码。
     * @param holderIdentifier 当前持有人主体识别代码。
     * @param rangeStartNo 子票区间起始序号；为空时取持有人名下任意区间。
     *
     * @return 返回匹配的票据记录；未命中时返回 null。
     */
    BillRecord findBillForUpdateByHolder(
        @Param("packageNo") String packageNo,
        @Param("holderChannelCode") String holderChannelCode,
        @Param("holderIdentifier") String holderIdentifier,
        @Param("rangeStartNo") Long rangeStartNo
    );

    /**
     * 按票据包号、当前持有人和子票区间尾号锁定票据。
     *
     * <p>批量背书只填写子票区间尾号，用尾号定位持票人名下的具体票据（包）。
     *
     * @param packageNo 30 位 CPES 票据包号。
     * @param holderChannelCode 当前持有人渠道代码。
     * @param holderIdentifier 当前持有人主体识别代码。
     * @param rangeEndNo 子票区间尾号。
     * @return 返回匹配的票据；未命中时返回 null。
     */
    BillRecord findBillForUpdateByHolderAndTail(
        @Param("packageNo") String packageNo,
        @Param("holderChannelCode") String holderChannelCode,
        @Param("holderIdentifier") String holderIdentifier,
        @Param("rangeEndNo") Long rangeEndNo
    );

    /**
     * 按主键删除拆包产生的子票据记录。
     *
     * <p>实现要点：仅用于拆包撤销/拒绝时回滚子区间，不物理删除原始票据。
     *
     * @param id 票据主键。
     *
     * @return 返回受影响行数。
     */
    int deleteBillById(@Param("id") Long id);

    /**
     * 从数据库读取`BillByPackageNo`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param packageNo 30 位 CPES 票据包号。
     *
     * @return 返回匹配的 `BillRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    BillRecord findBillByPackageNo(@Param("packageNo") String packageNo);

    /**
     * 从数据库读取`BillById`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     *
     * @return 返回匹配的 `BillRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    BillRecord findBillById(@Param("id") Long id);

    /**
     * 按主键查询票据详情，并带出出票人、承兑人、收款人和当前持票人的账户名称。
     *
     * <p>实现要点：在票据主档基础上复用票据分页的账户名称解析规则，按渠道和主体识别代码
     * 关联企业客户、票据账户、结算账户或分支机构；名称缺失时保留机构号。
     *
     * @param id 业务记录数据库主键。
     *
     * @return 返回带参与方名称的票据详情；未命中时返回 `null`。
     */
    BillRecord findBillDetailById(@Param("id") Long id);

    /**
     * 从数据库读取`BillsByPackageNo`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param packageNo 30 位 CPES 票据包号。
     *
     * @return 返回票据记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<BillRecord> findBillsByPackageNo(@Param("packageNo") String packageNo);

    /**
     * 按当前持票渠道和机构参与者读取票据，供业务发起页面筛选可发起票据。
     *
     * <p>实现要点：同时匹配渠道代码和机构参与者代码；状态、流通标志、冻结/止付
     * 和业务类型过滤由服务层按具体 NES 业务完成，SQL 只负责账户归属。
     *
     * @param channelCode 当前持票渠道代码。
     * @param participantCode 当前持票机构参与者代码。
     *
     * @return 返回该账户持有的票据列表。
     */
    List<BillRecord> findBillsByHolder(
        @Param("channelCode") String channelCode,
        @Param("participantCode") String participantCode
    );

    /**
     * 查询指定承兑人（渠道与机构/企业标识）承兑的全部票据，供主动付款与司法冻结发起筛选。
     *
     * @param channelCode 承兑人渠道代码。
     * @param participantCode 承兑人机构参与者代码或企业识别码。
     *
     * @return 按主键倒序排列的承兑票据列表。
     */
    List<BillRecord> findBillsByAcceptor(
        @Param("channelCode") String channelCode,
        @Param("participantCode") String participantCode
    );

    /**
     * 查询处于可撤销待应答状态的业务案例，供通用业务撤销（CIM.002）发起筛选。
     *
     * @param limit 返回上限条数。
     *
     * @return 按主键倒序排列的可撤销业务案例列表。
     */
    List<BusinessCaseRecord> findCancellableBusinessCases(@Param("limit") int limit);

    /**
     * 按质权人读取存在 ACTIVE 质押的票据，供解质押业务发起页面选择。
     *
     * <p>实现要点：只返回质押状态为 ACTIVE 的票据；质押解除申请人必须是原质权人，
     * 出质人和质押金额由后续处理器从质押记录中复核。
     *
     * @param channelCode 质权人渠道代码。
     * @param participantCode 质权人机构参与者代码。
     *
     * @return 返回该质权人名下仍处于 ACTIVE 质押的票据列表。
     */
    List<BillRecord> findActivePledgeBillsByPledgee(
        @Param("channelCode") String channelCode,
        @Param("participantCode") String participantCode
    );

    /**
     * 统计符合票据主档查询条件的记录总数（含限制标记与到期日范围）。
     *
     * <p>实现要点：筛选条件与分页查询共用同一段 SQL；未传入参与方名称条件时跳过主体名称 CTE，
     * 直接在 `sim_bill` 单表计数以降低高频轮询开销。
     *
     * @param packageNo 票据包号模糊查询条件。
     * @param billType 票据种类精确查询条件（AC01/AC02）。
     * @param billStatus 票据业务状态精确查询条件。
     * @param circulationFlag 票据流通状态精确查询条件（待收票/可流通/处理中/已质押/不可转让）。
     * @param drawerName 出票人账户名称模糊查询条件。
     * @param acceptorName 承兑人账户名称模糊查询条件。
     * @param currentHolderName 当前持票人账户名称模糊查询条件。
     * @param subrangeStart 子票区间起始序号下限。
     * @param subrangeEnd 子票区间截止序号上限。
     * @param restriction 限制/状态快捷筛选码（FROZEN/STOP_PAYMENT/OVERDUE/SETTLED/NON_TRANSFERABLE/NON_SPLITTABLE/HAS_RISK）。
     * @param dueDateFrom 到期日下界（含）。
     * @param dueDateTo 到期日上界（含）。
     *
     * @return 返回符合条件的票据总数。
     */
    long countBillPageFiltered(
        @Param("packageNo") String packageNo,
        @Param("billType") String billType,
        @Param("billStatus") String billStatus,
        @Param("circulationFlag") String circulationFlag,
        @Param("drawerName") String drawerName,
        @Param("acceptorName") String acceptorName,
        @Param("currentHolderName") String currentHolderName,
        @Param("subrangeStart") Long subrangeStart,
        @Param("subrangeEnd") Long subrangeEnd,
        @Param("restriction") String restriction,
        @Param("dueDateFrom") LocalDate dueDateFrom,
        @Param("dueDateTo") LocalDate dueDateTo
    );

    /**
     * 高性能票据分页查询（V71）：支持 SARGable 索引路由、尾号反转、主体字典反查、
     * Keyset 复合游标、末页反序、锚点定位与延迟关联偏移分页。
     */
    List<BillRecord> searchBillPage(@Param("c") BillQueryCriteria criteria);

    /**
     * 高性能封顶/精确筛选计数（V71）：设置 {@code countCap} 时最多扫描上限行数。
     */
    Long countBillSearch(@Param("c") BillQueryCriteria criteria);

    /**
     * 校验聚焦票据主键是否满足当前筛选条件（V71）。
     */
    Long countBillSearchById(@Param("c") BillQueryCriteria criteria);

    /**
     * 封顶统计排在聚焦票据之前的行数，用于判断是否可常规翻页或切换主键锚点模式（V71）。
     */
    Long countBillSearchBefore(@Param("c") BillQueryCriteria criteria);

    /**
     * 按包号与可选子票区间解析跨列表跳转目标票据主键与入库时间（V71）。
     */
    BillRecord findFocusBillAnchor(
        @Param("packageNo") String packageNo,
        @Param("subrangeStart") Long subrangeStart,
        @Param("subrangeEnd") Long subrangeEnd
    );

    /**
     * 兼容既有调用方的 9 参数票据计数方法，委托到全条件计数 SQL。
     *
     * @param packageNo 票据包号模糊查询条件。
     * @param billType 票据种类精确查询条件。
     * @param billStatus 票据业务状态精确查询条件。
     * @param circulationFlag 票据流通状态精确查询条件。
     * @param drawerName 出票人账户名称模糊查询条件。
     * @param acceptorName 承兑人账户名称模糊查询条件。
     * @param currentHolderName 当前持票人账户名称模糊查询条件。
     * @param subrangeStart 子票区间起始序号下限。
     * @param subrangeEnd 子票区间截止序号上限。
     *
     * @return 返回符合条件的票据总数。
     */
    default long countBillPage(
        String packageNo,
        String billType,
        String billStatus,
        String circulationFlag,
        String drawerName,
        String acceptorName,
        String currentHolderName,
        Long subrangeStart,
        Long subrangeEnd
    ) {
        return countBillPageFiltered(
            packageNo,
            billType,
            billStatus,
            circulationFlag,
            drawerName,
            acceptorName,
            currentHolderName,
            subrangeStart,
            subrangeEnd,
            "",
            null,
            null
        );
    }

    /**
     * 分页读取符合查询条件的票据主档（含限制标记与到期日范围）。
     *
     * <p>实现要点：按最近创建时间和主键倒序排列；无参与方名称过滤时先在单表分页取当页主键再回表关联主体名称。
     *
     * @param offset SQL 偏移量。
     * @param size 每页记录数。
     * @param packageNo 票据包号模糊查询条件。
     * @param billType 票据种类精确查询条件（AC01/AC02）。
     * @param billStatus 票据业务状态精确查询条件。
     * @param circulationFlag 票据流通状态精确查询条件。
     * @param drawerName 出票人账户名称模糊查询条件。
     * @param acceptorName 承兑人账户名称模糊查询条件。
     * @param currentHolderName 当前持票人账户名称模糊查询条件。
     * @param subrangeStart 子票区间起始序号下限。
     * @param subrangeEnd 子票区间截止序号上限。
     * @param restriction 限制/状态快捷筛选码。
     * @param dueDateFrom 到期日下界（含）。
     * @param dueDateTo 到期日上界（含）。
     *
     * @return 返回当前页票据记录；空集合表示查询成功但无匹配记录。
     */
    List<BillRecord> findBillPageFiltered(
        @Param("offset") int offset,
        @Param("size") int size,
        @Param("packageNo") String packageNo,
        @Param("billType") String billType,
        @Param("billStatus") String billStatus,
        @Param("circulationFlag") String circulationFlag,
        @Param("drawerName") String drawerName,
        @Param("acceptorName") String acceptorName,
        @Param("currentHolderName") String currentHolderName,
        @Param("subrangeStart") Long subrangeStart,
        @Param("subrangeEnd") Long subrangeEnd,
        @Param("restriction") String restriction,
        @Param("dueDateFrom") LocalDate dueDateFrom,
        @Param("dueDateTo") LocalDate dueDateTo
    );

    /**
     * 兼容既有调用方的 11 参数票据分页方法，委托到全条件分页 SQL。
     *
     * @param offset SQL 偏移量。
     * @param size 每页记录数。
     * @param packageNo 票据包号模糊查询条件。
     * @param billType 票据种类精确查询条件。
     * @param billStatus 票据业务状态精确查询条件。
     * @param circulationFlag 票据流通状态精确查询条件。
     * @param drawerName 出票人账户名称模糊查询条件。
     * @param acceptorName 承兑人账户名称模糊查询条件。
     * @param currentHolderName 当前持票人账户名称模糊查询条件。
     * @param subrangeStart 子票区间起始序号下限。
     * @param subrangeEnd 子票区间截止序号上限。
     *
     * @return 返回当前页票据记录列表。
     */
    /**
     * 高性能查询转贴现/回购/再贴现候选可流通电票（命中 V72 复合索引，直接返回 V71 物化回头票列，消除 300+ N+1）。
     */
    List<BillRecord> findTradeEligibleBills(
        @Param("today") LocalDate today,
        @Param("limit") int limit
    );

    default List<BillRecord> findBillPage(
        int offset,
        int size,
        String packageNo,
        String billType,
        String billStatus,
        String circulationFlag,
        String drawerName,
        String acceptorName,
        String currentHolderName,
        Long subrangeStart,
        Long subrangeEnd
    ) {
        return findBillPageFiltered(
            offset,
            size,
            packageNo,
            billType,
            billStatus,
            circulationFlag,
            drawerName,
            acceptorName,
            currentHolderName,
            subrangeStart,
            subrangeEnd,
            "",
            null,
            null
        );
    }

    /**
     * 按票据包号和子票区间解析跨列表跳转的目标票据主键。
     *
     * <p>实现要点：包号精确匹配；同时提供子票区间起止时要求区间完全一致，未命中时由调用方
     * 退化为仅按包号查找。结果按创建时间和主键倒序取第一条，与票据列表的排序键一致。
     *
     * @param packageNo 票据包号精确查询条件。
     * @param subrangeStart 子票区间起始序号；为空时只按包号定位。
     * @param subrangeEnd 子票区间截止序号；为空时只按包号定位。
     *
     * @return 返回匹配的票据主键；没有匹配票据时返回 null。
     */
    Long findFocusBillId(
        @Param("packageNo") String packageNo,
        @Param("subrangeStart") Long subrangeStart,
        @Param("subrangeEnd") Long subrangeEnd
    );

    /**
     * 统计目标票据是否仍落在当前筛选条件内（含限制标记与到期日范围）。
     *
     * <p>实现要点：复用票据列表筛选条件并追加主键条件；未传入名称筛选时跳过主体名称 CTE。
     *
     * @param focusBillId 需要定位的票据主键。
     * @param packageNo 票据包号模糊查询条件。
     * @param billType 票据种类精确查询条件。
     * @param billStatus 票据业务状态精确查询条件。
     * @param circulationFlag 票据流通状态精确查询条件。
     * @param drawerName 出票人账户名称模糊查询条件。
     * @param acceptorName 承兑人账户名称模糊查询条件。
     * @param currentHolderName 当前持票人账户名称模糊查询条件。
     * @param subrangeStart 子票区间起始序号下限。
     * @param subrangeEnd 子票区间截止序号上限。
     * @param restriction 限制/状态快捷筛选码。
     * @param dueDateFrom 到期日下界（含）。
     * @param dueDateTo 到期日上界（含）。
     *
     * @return 返回当前筛选条件下的目标票据数量，只能为 0 或 1。
     */
    long countBillPageByIdFiltered(
        @Param("focusBillId") Long focusBillId,
        @Param("packageNo") String packageNo,
        @Param("billType") String billType,
        @Param("billStatus") String billStatus,
        @Param("circulationFlag") String circulationFlag,
        @Param("drawerName") String drawerName,
        @Param("acceptorName") String acceptorName,
        @Param("currentHolderName") String currentHolderName,
        @Param("subrangeStart") Long subrangeStart,
        @Param("subrangeEnd") Long subrangeEnd,
        @Param("restriction") String restriction,
        @Param("dueDateFrom") LocalDate dueDateFrom,
        @Param("dueDateTo") LocalDate dueDateTo
    );

    /**
     * 兼容既有调用方的目标票据命中计数方法。
     *
     * @param focusBillId 需要定位的票据主键。
     * @param packageNo 票据包号模糊查询条件。
     * @param billType 票据种类精确查询条件。
     * @param billStatus 票据业务状态精确查询条件。
     * @param circulationFlag 票据流通状态精确查询条件。
     * @param drawerName 出票人账户名称模糊查询条件。
     * @param acceptorName 承兑人账户名称模糊查询条件。
     * @param currentHolderName 当前持票人账户名称模糊查询条件。
     * @param subrangeStart 子票区间起始序号下限。
     * @param subrangeEnd 子票区间截止序号上限。
     *
     * @return 返回当前筛选条件下的目标票据数量（0 或 1）。
     */
    default long countBillPageById(
        Long focusBillId,
        String packageNo,
        String billType,
        String billStatus,
        String circulationFlag,
        String drawerName,
        String acceptorName,
        String currentHolderName,
        Long subrangeStart,
        Long subrangeEnd
    ) {
        return countBillPageByIdFiltered(
            focusBillId,
            packageNo,
            billType,
            billStatus,
            circulationFlag,
            drawerName,
            acceptorName,
            currentHolderName,
            subrangeStart,
            subrangeEnd,
            "",
            null,
            null
        );
    }

    /**
     * 统计当前筛选条件下排在目标票据之前的记录数，用于换算目标票据所在页码。
     *
     * <p>实现要点：通过单次 `JOIN sim_bill focus_bill` 读取目标创建时间，避免重复标量子查询；
     * 未传入名称筛选时跳过主体名称 CTE。
     *
     * @param focusBillId 需要定位的票据主键。
     * @param packageNo 票据包号模糊查询条件。
     * @param billType 票据种类精确查询条件。
     * @param billStatus 票据业务状态精确查询条件。
     * @param circulationFlag 票据流通状态精确查询条件。
     * @param drawerName 出票人账户名称模糊查询条件。
     * @param acceptorName 承兑人账户名称模糊查询条件。
     * @param currentHolderName 当前持票人账户名称模糊查询条件。
     * @param subrangeStart 子票区间起始序号下限。
     * @param subrangeEnd 子票区间截止序号上限。
     * @param restriction 限制/状态快捷筛选码。
     * @param dueDateFrom 到期日下界（含）。
     * @param dueDateTo 到期日上界（含）。
     *
     * @return 返回筛选结果中排在目标票据之前的记录数。
     */
    long countBillPageBeforeFiltered(
        @Param("focusBillId") Long focusBillId,
        @Param("packageNo") String packageNo,
        @Param("billType") String billType,
        @Param("billStatus") String billStatus,
        @Param("circulationFlag") String circulationFlag,
        @Param("drawerName") String drawerName,
        @Param("acceptorName") String acceptorName,
        @Param("currentHolderName") String currentHolderName,
        @Param("subrangeStart") Long subrangeStart,
        @Param("subrangeEnd") Long subrangeEnd,
        @Param("restriction") String restriction,
        @Param("dueDateFrom") LocalDate dueDateFrom,
        @Param("dueDateTo") LocalDate dueDateTo
    );

    /**
     * 兼容既有调用方的目标票据前置记录计数方法。
     *
     * @param focusBillId 需要定位的票据主键。
     * @param packageNo 票据包号模糊查询条件。
     * @param billType 票据种类精确查询条件。
     * @param billStatus 票据业务状态精确查询条件。
     * @param circulationFlag 票据流通状态精确查询条件。
     * @param drawerName 出票人账户名称模糊查询条件。
     * @param acceptorName 承兑人账户名称模糊查询条件。
     * @param currentHolderName 当前持票人账户名称模糊查询条件。
     * @param subrangeStart 子票区间起始序号下限。
     * @param subrangeEnd 子票区间截止序号上限。
     *
     * @return 返回筛选结果中排在目标票据之前的记录数。
     */
    default long countBillPageBefore(
        Long focusBillId,
        String packageNo,
        String billType,
        String billStatus,
        String circulationFlag,
        String drawerName,
        String acceptorName,
        String currentHolderName,
        Long subrangeStart,
        Long subrangeEnd
    ) {
        return countBillPageBeforeFiltered(
            focusBillId,
            packageNo,
            billType,
            billStatus,
            circulationFlag,
            drawerName,
            acceptorName,
            currentHolderName,
            subrangeStart,
            subrangeEnd,
            "",
            null,
            null
        );
    }

    /**
     * 按票据业务状态统计全量票据数量。
     *
     * <p>实现要点：执行对应 Mapper SQL，聚合 `sim_bill.bill_status` 并返回状态及数量列表。
     *
     * @return 返回包含 `bill_status` 和 `status_count` 的状态统计列表。
     */
    List<Map<String, Object>> countBillStatuses();

    /**
     * 汇总全量票据的流通、冻结、止付、逾期和结清数量。
     *
     * <p>实现要点：对全量票据执行单条聚合查询，同时返回总数和各类限制标记计数。
     *
     * @return 返回包含 `total`、`in_circulation_count`、`frozen_count`、`stop_payment_count`、`overdue_count` 和 `settled_count` 的统计结果。
     */
    Map<String, Object> summarizeBills();

    /**
     * 从数据库读取`FirstTransferableBill`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param holderParticipantCode 当前持票直接参与者代码。
     *
     * @return 返回匹配的 `BillRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    BillRecord findFirstTransferableBill(@Param("holderParticipantCode") String holderParticipantCode);

    /**
     * 从数据库读取首条票据状态，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param billStatus 票据当前业务状态码。
     *
     * @return 返回匹配的 `BillRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    BillRecord findFirstBillByStatus(@Param("billStatus") String billStatus);

    /**
     * 按 SQL 条件更新`BillState`字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     * @param billStatus 票据当前业务状态码。
     * @param circulationFlag circulation状态标志。
     * @param transferabilityMark transferability标记字符串值，具体格式由对应协议字段约束。
     * @param holderParticipantCode 当前持票直接参与者代码。
     * @param holderParticipantIdentifier 当前持票主体识别代码。
     * @param holderChannelCode 当前持票机构渠道代码。
     * @param versionNo 票据乐观锁版本号。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    int updateBillState(
        @Param("id") Long id,
        @Param("billStatus") String billStatus,
        @Param("circulationFlag") String circulationFlag,
        @Param("transferabilityMark") String transferabilityMark,
        @Param("holderParticipantCode") String holderParticipantCode,
        @Param("holderParticipantIdentifier") String holderParticipantIdentifier,
        @Param("holderChannelCode") String holderChannelCode,
        @Param("versionNo") Long versionNo
    );

    /**
     * 场务变更票据状态和风险状态，按乐观锁版本写回。
     *
     * <p>实现要点：票据状态、流通标志和风险状态在同一语句内更新，版本号加一；
     * 调用方必须按受影响行数判断并发冲突。
     *
     * @param id 票据主键。
     * @param billStatus 变更后的票据状态。
     * @param circulationFlag 变更后的流通标志。
     * @param riskStatus 变更后的风险票据状态。
     * @param versionNo 当前乐观锁版本号。
     *
     * @return 返回受影响行数。
     */
    int updateBillStatusAndRisk(
        @Param("id") Long id,
        @Param("billStatus") String billStatus,
        @Param("circulationFlag") String circulationFlag,
        @Param("riskStatus") String riskStatus,
        @Param("versionNo") Long versionNo
    );

    /**
     * 按 SQL 条件更新`BillRangeAndAmount`字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param bill 票据对象，类型为 `BillRecord`，作为“updateBillRangeAndAmount”处理的输入。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    int updateBillRangeAndAmount(BillRecord bill);

    /**
     * 按乐观锁更新票据的冻结、止付标志及联动风险状态。
     *
     * <p>实现要点：在同一更新语句内原子写入冻结/止付标志与风险状态并递增版本号，
     * 调用方按受影响行数判断并发冲突。
     *
     * @param id 业务记录数据库主键。
     * @param frozenFlag 票据冻结标志，非零表示当前票据处于冻结状态。
     * @param stopPaymentFlag 票据止付标志，非零表示当前票据禁止继续流转或付款。
     * @param riskStatus 联动后的风险票据状态（如 `RS03` 司法冻结、`RS00` 非风险票据）。
     * @param versionNo 票据乐观锁版本号。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    int updateBillRestriction(
        @Param("id") Long id,
        @Param("frozenFlag") Integer frozenFlag,
        @Param("stopPaymentFlag") Integer stopPaymentFlag,
        @Param("riskStatus") String riskStatus,
        @Param("versionNo") Long versionNo
    );

    /**
     * 按 SQL 条件更新背书状态字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     * @param status 需要写入或查询的业务状态。
     * @param acceptanceMessageInstanceId 承兑相关报文实例数据库主键。
     * @param reason 拒绝、失败或状态恢复原因。
     */
    void updateEndorsementStatus(
        @Param("id") Long id,
        @Param("status") String status,
        @Param("acceptanceMessageInstanceId") Long acceptanceMessageInstanceId,
        @Param("reason") String reason
    );

    /**
     * 向数据库写入`BillStateEvent`记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     */
    void insertBillStateEvent(BillStateEventRecord record);

    /**
     * 按票据主键读取全部状态事件，供 CIM.025 组装票据历史行为信息。
     *
     * <p>实现要点：事件按发生时间和主键升序返回，并携带票据当事人字段作为无法命中
     * 业务表时的兜底；查询不修改业务状态。
     *
     * @param billId 票据主档数据库主键。
     *
     * @return 事件行集合；空集合表示该票据尚无历史行为。
     */
    List<Map<String, Object>> findBillHistoryRows(@Param("billId") Long billId);

    /**
     * 按 30 位票据包号查询同包下全部子票主档及参与方展示名称，供子票基因谱系图聚合使用。
     *
     * <p>实现要点：按子票区间起点和主键升序返回，不修改任何票据状态。
     *
     * @param packageNo 30 位 CPES 票据包号。
     *
     * @return 同包全部票据详情列表；未命中时返回空列表。
     */
    List<BillRecord> findBillDetailsByPackageNo(@Param("packageNo") String packageNo);

    /**
     * 按 30 位票据包号查询所有触发过拆包的业务案例，用于标注每段子票的拆出原因与业务结果。
     *
     * @param packageNo 30 位 CPES 票据包号。
     *
     * @return 拆票关联的业务案例列表。
     */
    List<BusinessCaseRecord> findSplitBusinessCasesByPackageNo(
        @Param("packageNo") String packageNo
    );

    /**
     * 按 30 位票据包号统计各子票已登记的状态事件数量，供谱系图卡片展示活跃度。
     *
     * @param packageNo 30 位 CPES 票据包号。
     *
     * @return 每行包含 `bill_id` 与 `event_count` 的统计列表。
     */
    List<Map<String, Object>> findBillEventCountsByPackageNo(
        @Param("packageNo") String packageNo
    );

    /**
     * 按 30 位票据包号查询全包所有子票的状态流转事件及触发报文信息，供子票谱系图血缘演化时间轴回放使用。
     *
     * @param packageNo 30 位 CPES 票据包号。
     * @return 按事件发生时间与主键正序排列的事件列表。
     */
    List<Map<String, Object>> findBillLifecycleEventsByPackageNo(
        @Param("packageNo") String packageNo
    );

    /**
     * 向数据库写入`VirtualAction`记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param businessCaseId 业务案例主键。
     * @param actionType 虚拟动作类型。
     * @param actorParticipantCode actor相关直接参与者代码。
     * @param triggerMessageInstanceId 触发相关报文实例数据库主键。
     * @param generatedMessageInstanceId 生成相关报文实例数据库主键。
     * @param actionMode actionmode字符串值，具体格式由对应协议字段约束。
     * @param actionStatus action状态码。
     * @param idempotencyKey idempotencykey字符串值，具体格式由对应协议字段约束。
     */
    void insertVirtualAction(
        @Param("businessCaseId") Long businessCaseId,
        @Param("actionType") String actionType,
        @Param("actorParticipantCode") String actorParticipantCode,
        @Param("triggerMessageInstanceId") Long triggerMessageInstanceId,
        @Param("generatedMessageInstanceId") Long generatedMessageInstanceId,
        @Param("actionMode") String actionMode,
        @Param("actionStatus") String actionStatus,
        @Param("idempotencyKey") String idempotencyKey
    );
}
