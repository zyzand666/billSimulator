package com.finance.billsim.persistence.mapper;

import com.finance.billsim.domain.RediscountApplyRecord;
import com.finance.billsim.domain.RediscountCreditRecord;
import com.finance.billsim.domain.RediscountRelationRecord;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 再贴现申请单、再贴现授信及再贴现受理关系持久化接口。
 *
 * <p><b>职责契约：</b>持久化边界：本类只声明 SQL 契约，状态校验、票据锁定及报文发送由服务层协调。
 * <p><b>结构说明：</b>覆盖 `sim_rediscount_apply`、`sim_rediscount_credit` 与 `sim_rediscount_relation` 三张表。
 * <p><b>关键不变量：</b>条件更新返回受影响行数供乐观锁与幂等性判定。
 */
@Mapper
public interface RediscountMapper {
    /**
     * 新增再贴现申请单记录。
     *
     * @param record 待插入的再贴现申请单。
     */
    void insertApply(RediscountApplyRecord record);

    /**
     * 按再贴现申请单编号查询申请单。
     *
     * @param applyId 17 位再贴现申请单编号。
     * @return 匹配的申请单，不存在时返回 null。
     */
    RediscountApplyRecord findApplyByApplyId(@Param("applyId") String applyId);

    /**
     * 按主键查询再贴现申请单。
     *
     * @param id 数据库主键。
     * @return 匹配的申请单，不存在时返回 null。
     */
    RediscountApplyRecord findApplyById(@Param("id") Long id);

    /**
     * 按业务案例主键查询再贴现申请单。
     *
     * @param businessCaseId 业务案例主键。
     * @return 匹配的申请单，不存在时返回 null。
     */
    RediscountApplyRecord findApplyByBusinessCaseId(@Param("businessCaseId") Long businessCaseId);

    /**
     * 查询最近的再贴现申请单列表。
     *
     * @return 申请单列表（按主键倒序）。
     */
    List<RediscountApplyRecord> findRecentApplies();

    /**
     * 查询所有未终结的再贴现申请单，供日终清退使用。
     *
     * @return 状态为 SUBMITTED、PENDING_APPROVAL 或 ABNORMAL 的申请单列表。
     */
    List<RediscountApplyRecord> findOpenApplies();

    List<RediscountApplyRecord> findOpenAppliesLimited(@Param("limit") int limit);

    /**
     * 汇总机构当前生效及在途再贴现余额（用于授信余额 authType=2 累计校验）。
     *
     * @param branchCode 机构参与者代码。
     * @param excludeApplyId 排除当前正在修改的申请单编号，可为空。
     * @return 在途及未到期存续再贴现金额总和。
     */
    BigDecimal sumActiveRediscountBalance(
        @Param("branchCode") String branchCode,
        @Param("excludeApplyId") String excludeApplyId
    );

    /**
     * 汇总机构当月累计再贴现发生额（用于月度累计发生额 authType=3 校验）。
     *
     * @param branchCode 机构参与者代码。
     * @param monthStart 当月首日。
     * @param monthEnd 当月末日。
     * @param excludeApplyId 排除当前正在修改的申请单编号，可为空。
     * @return 当月累计再贴现发生额总和。
     */
    BigDecimal sumMonthlyRediscountVolume(
        @Param("branchCode") String branchCode,
        @Param("monthStart") LocalDate monthStart,
        @Param("monthEnd") LocalDate monthEnd,
        @Param("excludeApplyId") String excludeApplyId
    );

    /**
     * 更新再贴现申请单内容与状态（修改重发、审批成交、退回或作废）。
     *
     * @param record 更新后的申请单对象。
     * @return 受影响行数。
     */
    int updateApply(RediscountApplyRecord record);

    /**
     * 查询机构指定授信类型的再贴现授信记录。
     *
     * @param branchCode 机构参与者代码。
     * @param authType 授信类型（2=授信余额，3=当月累计发生额）。
     * @return 匹配的授信记录，不存在时返回 null。
     */
    RediscountCreditRecord findCreditByKey(
        @Param("branchCode") String branchCode,
        @Param("authType") String authType
    );

    /**
     * 查询指定机构的全部生效再贴现授信记录。
     *
     * @param branchCode 机构参与者代码。
     * @return 生效授信记录列表。
     */
    List<RediscountCreditRecord> findValidCreditsByBranch(@Param("branchCode") String branchCode);

    /**
     * 查询全部再贴现授信台账。
     *
     * @return 授信台账列表。
     */
    List<RediscountCreditRecord> findAllCredits();

    /**
     * 新增再贴现授信记录。
     *
     * @param record 授信记录。
     */
    void insertCredit(RediscountCreditRecord record);

    /**
     * 更新再贴现授信记录。
     *
     * @param record 授信记录。
     */
    void updateCredit(RediscountCreditRecord record);

    /**
     * 查询人行与指定机构的再贴现受理关系。
     *
     * @param cpBranchCode 人行机构参与者代码。
     * @param branchCode 机构参与者代码。
     * @return 受理关系记录，不存在时返回 null。
     */
    RediscountRelationRecord findRelationByKey(
        @Param("cpBranchCode") String cpBranchCode,
        @Param("branchCode") String branchCode
    );

    /**
     * 查询指定机构参与者的全部受理关系记录。
     *
     * @param branchCode 机构参与者代码。
     * @return 受理关系列表。
     */
    List<RediscountRelationRecord> findRelationsByBranch(@Param("branchCode") String branchCode);

    /**
     * 查询全部再贴现受理关系台账。
     *
     * @return 受理关系列表。
     */
    List<RediscountRelationRecord> findAllRelations();

    /**
     * 新增再贴现受理关系记录。
     *
     * @param record 受理关系记录。
     */
    void insertRelation(RediscountRelationRecord record);

    /**
     * 更新再贴现受理关系记录。
     *
     * @param record 受理关系记录。
     */
    void updateRelation(RediscountRelationRecord record);
}
