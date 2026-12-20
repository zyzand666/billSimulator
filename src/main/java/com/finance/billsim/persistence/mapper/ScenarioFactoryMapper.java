package com.finance.billsim.persistence.mapper;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.DiscountRecord;
import com.finance.billsim.domain.ScenarioFactoryRunRecord;
import com.finance.billsim.domain.ScenarioFactoryStepRecord;
import java.time.LocalDate;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 场景造票工厂运行记录、步骤明细与单票时空机日期调整持久化接口。
 */
@Mapper
public interface ScenarioFactoryMapper {
    void insertRun(ScenarioFactoryRunRecord record);

    void updateRun(ScenarioFactoryRunRecord record);

    ScenarioFactoryRunRecord findRunById(@Param("id") Long id);

    List<ScenarioFactoryRunRecord> findRuns(
        @Param("runStatus") String runStatus,
        @Param("presetCode") String presetCode,
        @Param("packageNo") String packageNo,
        @Param("offset") int offset,
        @Param("limit") int limit
    );

    long countRuns(
        @Param("runStatus") String runStatus,
        @Param("presetCode") String presetCode,
        @Param("packageNo") String packageNo
    );

    void insertStep(ScenarioFactoryStepRecord record);

    void updateStep(ScenarioFactoryStepRecord record);

    List<ScenarioFactoryStepRecord> findStepsByRunId(@Param("runId") Long runId);

    List<BillRecord> findBillsByPackageNo(@Param("packageNo") String packageNo);

    List<BillRecord> findActiveUnsettledBills(
        @Param("keywordPattern") String keywordPattern,
        @Param("exactKeyword") String exactKeyword,
        @Param("revPrefix") String revPrefix,
        @Param("limit") int limit
    );

    int updateBillDatesByPackageNo(
        @Param("packageNo") String packageNo,
        @Param("issueDate") LocalDate issueDate,
        @Param("dueDate") LocalDate dueDate
    );

    int updateBillDatesById(
        @Param("billId") Long billId,
        @Param("issueDate") LocalDate issueDate,
        @Param("dueDate") LocalDate dueDate
    );

    List<DiscountRecord> findActiveRepoDiscountsByPackageNo(@Param("packageNo") String packageNo);

    /** 批量查询多个票据包的在途回购贴现记录，消灭时光机选票 N+1。 */
    List<DiscountRecord> findActiveRepoDiscountsByPackageNos(@Param("packageNos") List<String> packageNos);

    int updateRepoDiscountDates(
        @Param("discountId") Long discountId,
        @Param("redemptionOpenDate") LocalDate redemptionOpenDate,
        @Param("redemptionDueDate") LocalDate redemptionDueDate
    );
}
