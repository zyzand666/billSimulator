package com.finance.billsim.persistence.mapper;

import com.finance.billsim.domain.BillPartyRoleRecord;
import com.finance.billsim.domain.DiscountRecord;
import com.finance.billsim.domain.EndorsementRecord;
import com.finance.billsim.domain.GuaranteeRecord;
import com.finance.billsim.domain.PledgeRecord;
import com.finance.billsim.domain.RecourseRecord;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 为责任顺序解析读取保证、质押、背书和票据角色历史。
 *
 * <p><b>职责契约：</b>持久化边界：本类只声明 SQL 查询和写入契约，不自行组合跨表业务决策；条件更新的受影响行数由调用方用于存在性、幂等或并发冲突判断。
 * <p><b>结构说明：</b>对外 SQL 契约包括 `findActiveGuarantees`、`findActivePledge`、`findAcceptedEndorsements`、`findBillPartyRoles`、`findLatestDiscountForBill`、`findRecoursesForApplicant`；查询是否为空、更新是否命中由调用方按受影响行数处理。
 * <p><b>关键不变量：</b>SQL 的条件、排序和受影响行数是业务语义的一部分，Mapper 不得隐式改写调用方条件。
 */
@Mapper
public interface RecourseHistoryMapper {
    /**
     * 从数据库读取`ActiveGuarantees`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param billId 票据主档数据库主键。
     *
     * @return 返回保证记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<GuaranteeRecord> findActiveGuarantees(@Param("billId") Long billId);

    /**
     * 从数据库读取主动质押，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param billId 票据主档数据库主键。
     *
     * @return 返回匹配的 `PledgeRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    PledgeRecord findActivePledge(@Param("billId") Long billId);

    /**
     * 从数据库读取`AcceptedEndorsements`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param billId 票据主档数据库主键。
     *
     * @return 返回背书记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<EndorsementRecord> findAcceptedEndorsements(@Param("billId") Long billId);

    /**
     * 从数据库读取`BillPartyRoles`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param billId 票据主档数据库主键。
     *
     * @return 返回票据参与方role记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<BillPartyRoleRecord> findBillPartyRoles(@Param("billId") Long billId);

    /**
     * 从数据库读取`LatestDiscountForBill`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param billId 票据主档数据库主键。
     *
     * @return 返回匹配的 `DiscountRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    DiscountRecord findLatestDiscountForBill(@Param("billId") Long billId);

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
