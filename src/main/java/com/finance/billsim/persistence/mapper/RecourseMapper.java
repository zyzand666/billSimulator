package com.finance.billsim.persistence.mapper;

import com.finance.billsim.domain.RecourseRecord;
import com.finance.billsim.domain.RecourseResponsibilityRecord;
import com.finance.billsim.domain.RecourseSettlementRecord;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 追索、责任链和同意清偿关系持久化。
 *
 * <p><b>职责契约：</b>持久化边界：本类只声明 SQL 查询和写入契约，不自行组合跨表业务决策；条件更新的受影响行数由调用方用于存在性、幂等或并发冲突判断。
 * <p><b>结构说明：</b>对外 SQL 契约包括 `insertRecourse`、`findRecourseByApplicationMessageInstanceId`、`findRecourseById`、`updateRecourseStatus`、`insertResponsibility`、`findResponsibilities`、`updateResponsibilitySettlement`、`insertSettlement`；查询是否为空、更新是否命中由调用方按受影响行数处理。
 * <p><b>关键不变量：</b>SQL 的条件、排序和受影响行数是业务语义的一部分，Mapper 不得隐式改写调用方条件。
 */
@Mapper
public interface RecourseMapper {
    /**
     * 向数据库写入追索记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     */
    void insertRecourse(RecourseRecord record);

    /**
     * 从数据库读取`RecourseByApplicationMessageInstanceId`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param applicationMessageInstanceId 申请相关报文实例数据库主键。
     *
     * @return 返回匹配的 `RecourseRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    RecourseRecord findRecourseByApplicationMessageInstanceId(
        @Param("applicationMessageInstanceId") Long applicationMessageInstanceId
    );

    /**
     * 从数据库读取`RecourseById`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     *
     * @return 返回匹配的 `RecourseRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    RecourseRecord findRecourseById(@Param("id") Long id);

    /**
     * 按 SQL 条件更新追索状态字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     * @param recourseStatus 追索状态码。
     * @param responseMessageInstanceId 应答相关报文实例数据库主键。
     */
    void updateRecourseStatus(
        @Param("id") Long id,
        @Param("recourseStatus") String recourseStatus,
        @Param("responseMessageInstanceId") Long responseMessageInstanceId
    );

    /**
     * 向数据库写入责任记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     */
    void insertResponsibility(RecourseResponsibilityRecord record);

    /**
     * 从数据库读取`Responsibilities`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param recourseId 追索业务标识。
     *
     * @return 返回追索责任记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<RecourseResponsibilityRecord> findResponsibilities(
        @Param("recourseId") Long recourseId
    );

    /**
     * 按 SQL 条件更新责任结算字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param recourseId 追索业务标识。
     * @param participantCode 参与者代码字符串值，具体格式由对应协议字段约束。
     * @param liabilityStatus liability状态码。
     * @param settledAmount settledamount对象，类型为 `java.math.BigDecimal`，作为“updateResponsibilitySettlement”处理的输入。
     */
    void updateResponsibilitySettlement(
        @Param("recourseId") Long recourseId,
        @Param("participantCode") String participantCode,
        @Param("liabilityStatus") String liabilityStatus,
        @Param("settledAmount") java.math.BigDecimal settledAmount
    );

    /**
     * 向数据库写入结算记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     */
    void insertSettlement(RecourseSettlementRecord record);

    /**
     * 从数据库读取`SettlementByApplicationMessageInstanceId`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param applicationMessageInstanceId 申请相关报文实例数据库主键。
     *
     * @return 返回匹配的 `RecourseSettlementRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    RecourseSettlementRecord findSettlementByApplicationMessageInstanceId(
        @Param("applicationMessageInstanceId") Long applicationMessageInstanceId
    );

    /**
     * 从数据库读取`SettlementByBusinessCaseId`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param businessCaseId 业务案例主键。
     *
     * @return 返回匹配的 `RecourseSettlementRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    RecourseSettlementRecord findSettlementByBusinessCaseId(
        @Param("businessCaseId") Long businessCaseId
    );

    /**
     * 按 SQL 条件更新结算决定字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     * @param settlementStatus 结算状态码。
     * @param responseMessageInstanceId 应答相关报文实例数据库主键。
     * @param failureCode 失败代码字符串值，具体格式由对应协议字段约束。
     * @param failureReason 失败reason字符串值，具体格式由对应协议字段约束。
     */
    void updateSettlementDecision(
        @Param("id") Long id,
        @Param("settlementStatus") String settlementStatus,
        @Param("responseMessageInstanceId") Long responseMessageInstanceId,
        @Param("failureCode") String failureCode,
        @Param("failureReason") String failureReason
    );

    /**
     * 按 SQL 条件更新结算清算字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     * @param settlementStatus 结算状态码。
     * @param clearingMessageInstanceId 清算相关报文实例数据库主键。
     */
    void updateSettlementClearing(
        @Param("id") Long id,
        @Param("settlementStatus") String settlementStatus,
        @Param("clearingMessageInstanceId") Long clearingMessageInstanceId
    );

    /**
     * 从数据库读取`LatestSettledRecourseForApplicant`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param billId 票据主档数据库主键。
     * @param participantCode 参与者代码字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回匹配的 `RecourseRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    RecourseRecord findLatestSettledRecourseForApplicant(
        @Param("billId") Long billId,
        @Param("participantCode") String participantCode
    );

    /**
     * 从数据库读取`RecentRecourses`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param limit 查询结果最大返回条数。
     *
     * @return 返回追索记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<RecourseRecord> findRecentRecourses(@Param("limit") int limit);

    /**
     * 从数据库读取`SettlementsByRecourseId`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param recourseId 追索业务标识。
     *
     * @return 返回追索结算记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<RecourseSettlementRecord> findSettlementsByRecourseId(
        @Param("recourseId") Long recourseId
    );

    /**
     * 从数据库读取`RecoursesForApplicant`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param billId 票据主档数据库主键。
     * @param recourserParticipantCode recourser相关直接参与者代码。
     *
     * @return 返回追索记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<RecourseRecord> findRecoursesForApplicant(
        @Param("billId") Long billId,
        @Param("recourserParticipantCode") String recourserParticipantCode
    );
}
