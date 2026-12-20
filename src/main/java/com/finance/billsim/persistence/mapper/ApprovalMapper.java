package com.finance.billsim.persistence.mapper;

import com.finance.billsim.domain.CollectionRecord;
import com.finance.billsim.domain.CreditEnhancementRecord;
import com.finance.billsim.domain.GuaranteeRecord;
import com.finance.billsim.domain.PledgeRecord;
import com.finance.billsim.domain.PledgeReleaseRecord;
import java.math.BigDecimal;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 提示收票、保证、质押、质押解除和增信关系持久化。
 *
 * <p><b>职责契约：</b>持久化边界：本类只声明 SQL 查询和写入契约，不自行组合跨表业务决策；条件更新的受影响行数由调用方用于存在性、幂等或并发冲突判断。
 * <p><b>结构说明：</b>对外 SQL 契约包括 `insertCollection`、`updateCollectionStatus`、`findCollectionByBusinessCaseId`、`insertGuarantee`、`findActiveGuarantee`、`updateGuaranteeStatus`、`findGuaranteeByBusinessCaseId`、`insertPledge`；查询是否为空、更新是否命中由调用方按受影响行数处理。
 * <p><b>关键不变量：</b>SQL 的条件、排序和受影响行数是业务语义的一部分，Mapper 不得隐式改写调用方条件。
 */
@Mapper
public interface ApprovalMapper {
    /**
     * 向数据库写入提示付款记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     */
    void insertCollection(CollectionRecord record);

    /**
     * 按 SQL 条件更新提示付款状态字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     * @param status 需要写入或查询的业务状态。
     * @param responseMessageInstanceId 应答相关报文实例数据库主键。
     */
    void updateCollectionStatus(
        @Param("id") Long id,
        @Param("status") String status,
        @Param("responseMessageInstanceId") Long responseMessageInstanceId
    );

    /**
     * 从数据库读取`CollectionByBusinessCaseId`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param businessCaseId 业务案例主键。
     *
     * @return 返回匹配的 `CollectionRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    CollectionRecord findCollectionByBusinessCaseId(
        @Param("businessCaseId") Long businessCaseId
    );

    /**
     * 向数据库写入保证记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     */
    void insertGuarantee(GuaranteeRecord record);

    /**
     * 从数据库读取主动保证，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param packageNo 30 位 CPES 票据包号。
     * @param subrange 12 位起止序号组成的包含端点子票区间。
     * @param guarantorParticipantCode guarantor相关直接参与者代码。
     *
     * @return 返回匹配的 `GuaranteeRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    GuaranteeRecord findActiveGuarantee(
        @Param("packageNo") String packageNo,
        @Param("subrange") String subrange,
        @Param("guarantorParticipantCode") String guarantorParticipantCode
    );

    /**
     * 查询票据包下所有生效保证。
     *
     * <p>实现要点：按票据包号筛选 `ACTIVE` 保证，用于撤票成功后通知所有保证人。
     *
     * @param packageNo 30 位 CPES 票据包号。
     *
     * @return 返回生效保证列表；无保证时返回空列表。
     */
    List<GuaranteeRecord> findActiveGuaranteesByPackage(
        @Param("packageNo") String packageNo
    );

    /**
     * 按 SQL 条件更新保证状态字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     * @param status 需要写入或查询的业务状态。
     * @param responseMessageInstanceId 应答相关报文实例数据库主键。
     */
    void updateGuaranteeStatus(
        @Param("id") Long id,
        @Param("status") String status,
        @Param("responseMessageInstanceId") Long responseMessageInstanceId
    );

    /**
     * 从数据库读取`GuaranteeByBusinessCaseId`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param businessCaseId 业务案例主键。
     *
     * @return 返回匹配的 `GuaranteeRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    GuaranteeRecord findGuaranteeByBusinessCaseId(
        @Param("businessCaseId") Long businessCaseId
    );

    /**
     * 向数据库写入质押记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     */
    void insertPledge(PledgeRecord record);

    /**
     * 从数据库读取`ActivePledgeForUpdate`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param packageNo 30 位 CPES 票据包号。
     *
     * @return 返回匹配的 `PledgeRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    PledgeRecord findActivePledgeForUpdate(@Param("packageNo") String packageNo);

    /**
     * 按质权人读取仍处于 ACTIVE 的质押记录，供解质押业务发起页面选择。
     *
     * <p>实现要点：同时匹配质权人渠道和机构参与者代码；结果按质押主键倒序，
     * 出质人和质押金额由页面展示，最终仍由解质押处理器复核。
     *
     * @param channelCode 质权人渠道代码。
     * @param participantCode 质权人机构参与者代码。
     *
     * @return 返回该质权人名下的 ACTIVE 质押记录。
     */
    /**
     * 按票据包号加行锁查询所有有效质押记录，支持拆包多笔质押按区间精确匹配。
     *
     * @param packageNo 票据包号。
     * @return 有效质押列表。
     */
    List<PledgeRecord> findActivePledgesForUpdate(@Param("packageNo") String packageNo);

    /**
     * 部分质押解除后同步缩减质押记录的剩余子票区间。
     *
     * @param id 质押记录主键。
     * @param subrange 剩余有效子票区间。
     */
    void updatePledgeSubrange(
        @Param("id") Long id,
        @Param("subrange") String subrange
    );

    List<PledgeRecord> findActivePledgesByPledgee(
        @Param("channelCode") String channelCode,
        @Param("participantCode") String participantCode
    );

    /**
     * 从数据库读取`PledgeById`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     *
     * @return 返回匹配的 `PledgeRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    PledgeRecord findPledgeById(@Param("id") Long id);

    /**
     * 按 SQL 条件更新质押状态字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     * @param status 需要写入或查询的业务状态。
     * @param responseMessageInstanceId 应答相关报文实例数据库主键。
     */
    void updatePledgeStatus(
        @Param("id") Long id,
        @Param("status") String status,
        @Param("responseMessageInstanceId") Long responseMessageInstanceId
    );

    /**
     * 从数据库读取`PledgeByBusinessCaseId`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param businessCaseId 业务案例主键。
     *
     * @return 返回匹配的 `PledgeRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    PledgeRecord findPledgeByBusinessCaseId(
        @Param("businessCaseId") Long businessCaseId
    );

    /**
     * 按 SQL 条件更新质押之后解除字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     * @param releasedAmount released金额，必须保持金融精度。
     * @param status 需要写入或查询的业务状态。
     * @param responseMessageInstanceId 应答相关报文实例数据库主键。
     */
    void updatePledgeAfterRelease(
        @Param("id") Long id,
        @Param("releasedAmount") BigDecimal releasedAmount,
        @Param("status") String status,
        @Param("responseMessageInstanceId") Long responseMessageInstanceId
    );

    /**
     * 向数据库写入质押解除记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     */
    void insertPledgeRelease(PledgeReleaseRecord record);

    /**
     * 按 SQL 条件更新质押解除状态字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     * @param status 需要写入或查询的业务状态。
     * @param responseMessageInstanceId 应答相关报文实例数据库主键。
     */
    void updatePledgeReleaseStatus(
        @Param("id") Long id,
        @Param("status") String status,
        @Param("responseMessageInstanceId") Long responseMessageInstanceId
    );

    /**
     * 从数据库读取`PledgeReleaseByBusinessCaseId`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param businessCaseId 业务案例主键。
     *
     * @return 返回匹配的 `PledgeReleaseRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    PledgeReleaseRecord findPledgeReleaseByBusinessCaseId(
        @Param("businessCaseId") Long businessCaseId
    );

    /**
     * 向数据库写入`CreditEnhancement`记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     */
    void insertCreditEnhancement(CreditEnhancementRecord record);

    /**
     * 从数据库读取`ActiveCreditEnhancement`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param businessCategory 票据业务类别。
     * @param enhancerCode enhancer代码字符串值，具体格式由对应协议字段约束。
     * @param enhancedPartyCode enhanced参与方代码字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回匹配的 `CreditEnhancementRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    CreditEnhancementRecord findActiveCreditEnhancement(
        @Param("businessCategory") String businessCategory,
        @Param("enhancerCode") String enhancerCode,
        @Param("enhancedPartyCode") String enhancedPartyCode
    );

    /**
     * 按 SQL 条件更新`CreditEnhancementAmount`字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     * @param creditAmount 授信金额，必须保持金融精度。
     * @param businessCaseId 业务案例主键。
     * @param applicationMessageInstanceId 申请相关报文实例数据库主键。
     * @param versionNo 票据乐观锁版本号。
     */
    void updateCreditEnhancementAmount(
        @Param("id") Long id,
        @Param("creditAmount") BigDecimal creditAmount,
        @Param("businessCaseId") Long businessCaseId,
        @Param("applicationMessageInstanceId") Long applicationMessageInstanceId,
        @Param("versionNo") Long versionNo
    );

    /**
     * 按主键或业务键删除`deleteCreditEnhancement`关联数据。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     * @param businessCaseId 业务案例主键。
     * @param applicationMessageInstanceId 申请相关报文实例数据库主键。
     * @param versionNo 票据乐观锁版本号。
     */
    void deleteCreditEnhancement(
        @Param("id") Long id,
        @Param("businessCaseId") Long businessCaseId,
        @Param("applicationMessageInstanceId") Long applicationMessageInstanceId,
        @Param("versionNo") Long versionNo
    );
}
