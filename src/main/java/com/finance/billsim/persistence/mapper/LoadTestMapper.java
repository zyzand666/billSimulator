package com.finance.billsim.persistence.mapper;

import com.finance.billsim.domain.LoadTestItemRecord;
import com.finance.billsim.domain.LoadTestRunRecord;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 批量压测造票与下行洪峰发射批次及明细持久化接口。
 */
@Mapper
public interface LoadTestMapper {
    void insertRun(LoadTestRunRecord record);

    void updateRun(LoadTestRunRecord record);

    LoadTestRunRecord findRunById(@Param("id") Long id);

    List<LoadTestRunRecord> findRuns(
        @Param("mode") String mode,
        @Param("runStatus") String runStatus,
        @Param("offset") int offset,
        @Param("limit") int limit
    );

    long countRuns(
        @Param("mode") String mode,
        @Param("runStatus") String runStatus
    );

    void insertItem(LoadTestItemRecord record);

    void updateItemResult(
        @Param("id") Long id,
        @Param("endpointUrl") String endpointUrl,
        @Param("itemStatus") String itemStatus,
        @Param("httpStatus") Integer httpStatus,
        @Param("latencyMs") Long latencyMs,
        @Param("errorCode") String errorCode,
        @Param("errorMessage") String errorMessage,
        @Param("responseSummary") String responseSummary,
        @Param("sentAt") LocalDateTime sentAt,
        @Param("updatedAt") LocalDateTime updatedAt
    );

    List<LoadTestItemRecord> findItems(
        @Param("runId") Long runId,
        @Param("itemStatus") String itemStatus,
        @Param("offset") int offset,
        @Param("limit") int limit
    );

    long countItems(
        @Param("runId") Long runId,
        @Param("itemStatus") String itemStatus
    );

    List<LoadTestItemRecord> findItemsByRunAndStatus(
        @Param("runId") Long runId,
        @Param("itemStatus") String itemStatus
    );

    int cancelPendingItemsByRunId(
        @Param("runId") Long runId,
        @Param("updatedAt") LocalDateTime updatedAt
    );

    int deleteItemsByRunId(@Param("runId") Long runId);

    int deleteRunById(@Param("id") Long id);
}
