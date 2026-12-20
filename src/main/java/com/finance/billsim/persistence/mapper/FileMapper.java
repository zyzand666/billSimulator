package com.finance.billsim.persistence.mapper;

import com.finance.billsim.domain.FileArtifactRecord;
import com.finance.billsim.domain.FileDefinitionRecord;
import com.finance.billsim.domain.FileJobRecord;
import com.finance.billsim.domain.FileTransferRecord;
import com.finance.billsim.domain.ReconciliationDetailRecord;
import com.finance.billsim.domain.ReconciliationRunRecord;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 批量文件、文件产物、传输和对账差异持久化契约。
 *
 * <p><b>职责契约：</b>持久化边界：本类只声明 SQL 查询和写入契约，不自行组合跨表业务决策；条件更新的受影响行数由调用方用于存在性、幂等或并发冲突判断。
 * <p><b>结构说明：</b>对外 SQL 契约包括 `findDefinitions`、`findDefinition`、`findNextSequence`、`insertJob`、`updateJob`、`findJobs`、`countJobs`、`findJobById`；查询是否为空、更新是否命中由调用方按受影响行数处理。
 * <p><b>关键不变量：</b>SQL 的条件、排序和受影响行数是业务语义的一部分，Mapper 不得隐式改写调用方条件。
 */
@Mapper
public interface FileMapper {
    /**
     * 从数据库读取`Definitions`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @return 返回filedefinition记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<FileDefinitionRecord> findDefinitions();

    /**
     * 从数据库读取`Definition`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param fileType file类型代码。
     *
     * @return 返回匹配的 `FileDefinitionRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    FileDefinitionRecord findDefinition(@Param("fileType") String fileType);

    /**
     * 从数据库读取`NextSequence`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param fileType file类型代码。
     * @param businessDate 业务日期业务日期。
     * @param formatVersion format版本字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    int findNextSequence(
        @Param("fileType") String fileType,
        @Param("businessDate") LocalDate businessDate,
        @Param("formatVersion") String formatVersion
    );

    /**
     * 向数据库写入`Job`记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     */
    void insertJob(FileJobRecord record);

    /**
     * 按 SQL 条件更新`Job`字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     * @param status 需要写入或查询的业务状态。
     * @param artifactId artifact业务标识。
     * @param errorMessage error报文字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    int updateJob(
        @Param("id") Long id,
        @Param("status") String status,
        @Param("artifactId") Long artifactId,
        @Param("errorMessage") String errorMessage
    );

    /**
     * 从数据库读取`Jobs`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param offset 分页查询的 SQL 行偏移量。
     * @param limit 查询结果最大返回条数。
     * @param businessDate 业务日期业务日期。
     * @param fileType file类型代码。
     * @param jobStatus job状态码。
     *
     * @return 返回filejob记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<FileJobRecord> findJobs(
        @Param("offset") int offset,
        @Param("limit") int limit,
        @Param("businessDate") LocalDate businessDate,
        @Param("fileType") String fileType,
        @Param("jobStatus") String jobStatus
    );

    /**
     * 从数据库读取`Jobs`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param businessDate 业务日期业务日期。
     * @param fileType file类型代码。
     * @param jobStatus job状态码。
     *
     * @return 返回计算得到的数量、序号或汇总值。
     */
    long countJobs(
        @Param("businessDate") LocalDate businessDate,
        @Param("fileType") String fileType,
        @Param("jobStatus") String jobStatus
    );

    /**
     * 从数据库读取`JobById`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     *
     * @return 返回匹配的 `FileJobRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    FileJobRecord findJobById(@Param("id") Long id);

    /**
     * 记录一次日终运行实际使用的文件任务，包括复用的任务。
     *
     * <p>实现要点：按运行号与任务主键插入关联，已有对应关系时跳过。
     *
     * @param runId 日终文件运行号。
     * @param jobId 文件任务主键。
     * @return 新建关联数，已关联时为零。
     */
    int linkDayEndFileJob(@Param("runId") Long runId, @Param("jobId") Long jobId);

    /**
     * 按运行关联和精确历史生成原因查询文件任务。
     *
     * <p>实现要点：限定业务日期，显式关系优先于历史生成原因。
     *
     * @param runId 日终文件运行号。
     * @param businessDate 该运行的票交所业务日期。
     * @param reason 历史运行写入的完整生成原因。
     * @return 文件任务摘要，显式关联在前，同组按任务主键倒序。
     */
    List<FileJobRecord> findDayEndFileJobs(
        @Param("runId") Long runId,
        @Param("businessDate") LocalDate businessDate,
        @Param("reason") String reason
    );

    /**
     * 从数据库读取`AvailableArtifact`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param fileType file类型代码。
     * @param businessDate 业务日期业务日期。
     *
     * @return 返回匹配的 `FileArtifactRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    FileArtifactRecord findAvailableArtifact(
        @Param("fileType") String fileType,
        @Param("businessDate") LocalDate businessDate
    );

    /**
     * 从数据库读取`ImportedArtifactByHash`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param fileType file类型代码。
     * @param businessDate 业务日期业务日期。
     * @param contentSha256 contentsha256字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回匹配的 `FileArtifactRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    FileArtifactRecord findImportedArtifactByHash(
        @Param("fileType") String fileType,
        @Param("businessDate") LocalDate businessDate,
        @Param("contentSha256") String contentSha256
    );

    /**
     * 向数据库写入`Artifact`记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     */
    void insertArtifact(FileArtifactRecord record);

    /**
     * 从数据库读取`ArtifactById`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     *
     * @return 返回匹配的 `FileArtifactRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    FileArtifactRecord findArtifactById(@Param("id") Long id);

    /**
     * 按主键仅读取文件产物元数据（不加载 content BLOB），用于详情页和存在性检查。
     *
     * @param id 文件产物主键。
     * @return 文件产物元数据（content 为 null）。
     */
    FileArtifactRecord findArtifactMetaById(@Param("id") Long id);

    /**
     * 向数据库写入转让记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     */
    void insertTransfer(FileTransferRecord record);

    /**
     * 从数据库读取`Transfers`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param artifactId artifact业务标识。
     *
     * @return 返回file转让记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<FileTransferRecord> findTransfers(@Param("artifactId") Long artifactId);

    /**
     * 从数据库读取`Transfers`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param artifactId artifact业务标识。
     *
     * @return 返回计算得到的数量、序号或汇总值。
     */
    int countTransfers(@Param("artifactId") Long artifactId);

    /**
     * 从数据库读取`SuccessfulTransfers`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param artifactId artifact业务标识。
     * @param transferType 转让类型代码。
     *
     * @return 返回计算得到的数量、序号或汇总值。
     */
    int countSuccessfulTransfers(
        @Param("artifactId") Long artifactId,
        @Param("transferType") String transferType
    );

    /**
     * 向数据库写入`ReconciliationRun`记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     */
    void insertReconciliationRun(ReconciliationRunRecord record);

    /**
     * 按 SQL 条件更新`ReconciliationRun`字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     * @param status 需要写入或查询的业务状态。
     * @param localCount localcount数值，用于方法中的计数、序号或状态判断。
     * @param externalCount externalcount数值，用于方法中的计数、序号或状态判断。
     * @param differenceCount differencecount数值，用于方法中的计数、序号或状态判断。
     * @param errorMessage error报文字符串值，具体格式由对应协议字段约束。
     * @param finishedAt finishedat业务时间。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    int updateReconciliationRun(
        @Param("id") Long id,
        @Param("status") String status,
        @Param("localCount") int localCount,
        @Param("externalCount") int externalCount,
        @Param("differenceCount") int differenceCount,
        @Param("errorMessage") String errorMessage,
        @Param("finishedAt") LocalDateTime finishedAt
    );

    /**
     * 从数据库读取`ReconciliationRun`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     *
     * @return 返回匹配的 `ReconciliationRunRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    ReconciliationRunRecord findReconciliationRun(@Param("id") Long id);

    /**
     * 从数据库读取`ReconciliationByExternalFile`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param externalFileId externalfile业务标识。
     *
     * @return 返回匹配的 `ReconciliationRunRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    ReconciliationRunRecord findReconciliationByExternalFile(
        @Param("externalFileId") Long externalFileId
    );

    /**
     * 从数据库读取`ReconciliationRuns`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param offset 分页查询的 SQL 行偏移量。
     * @param limit 查询结果最大返回条数。
     * @param businessDate 业务日期业务日期。
     * @param reconStatus recon状态码。
     *
     * @return 返回reconciliationrun记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<ReconciliationRunRecord> findReconciliationRuns(
        @Param("offset") int offset,
        @Param("limit") int limit,
        @Param("businessDate") LocalDate businessDate,
        @Param("reconStatus") String reconStatus
    );

    /**
     * 从数据库读取`ReconciliationRuns`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param businessDate 业务日期业务日期。
     * @param reconStatus recon状态码。
     *
     * @return 返回计算得到的数量、序号或汇总值。
     */
    long countReconciliationRuns(
        @Param("businessDate") LocalDate businessDate,
        @Param("reconStatus") String reconStatus
    );

    /**
     * 向数据库写入`ReconciliationDetail`记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     */
    void insertReconciliationDetail(ReconciliationDetailRecord record);

    /**
     * 从数据库读取`ReconciliationDetails`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param runId run业务标识。
     *
     * @return 返回reconciliationdetail记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<ReconciliationDetailRecord> findReconciliationDetails(
        @Param("runId") Long runId
    );

    List<ReconciliationDetailRecord> findReconciliationDetailsPage(
        @Param("runId") Long runId,
        @Param("offset") int offset,
        @Param("limit") int limit
    );

    long countReconciliationDetails(@Param("runId") Long runId);

    int handleReconciliationDetailsBatch(
        @Param("runId") Long runId,
        @Param("ids") List<Long> ids,
        @Param("status") String status,
        @Param("reason") String reason,
        @Param("handledAt") LocalDateTime handledAt
    );

    /**
     * 从数据库读取`ReconciliationDetail`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     *
     * @return 返回匹配的 `ReconciliationDetailRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    ReconciliationDetailRecord findReconciliationDetail(@Param("id") Long id);

    /**
     * 完成`ReconciliationDetail`对应的 MyBatis SQL 映射，并返回查询或更新的结果。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     * @param status 需要写入或查询的业务状态。
     * @param reason 拒绝、失败或状态恢复原因。
     * @param handledAt handledat业务时间。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    int handleReconciliationDetail(
        @Param("id") Long id,
        @Param("status") String status,
        @Param("reason") String reason,
        @Param("handledAt") LocalDateTime handledAt
    );

    /**
     * 从数据库读取`MessageReconciliationData`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param start 定长字段或子字符串的起始下标，按 0 开始计算。
     * @param end 子票区间的结束序号。
     *
     * @return 返回mapstring结果列表；空集合表示查询成功但无匹配记录。
     */
    List<Map<String, Object>> findMessageReconciliationData(
        @Param("start") LocalDateTime start,
        @Param("end") LocalDateTime end
    );

    /**
     * 从数据库读取`ClearingSettlementData`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param start 定长字段或子字符串的起始下标，按 0 开始计算。
     * @param end 子票区间的结束序号。
     *
     * @return 返回mapstring结果列表；空集合表示查询成功但无匹配记录。
     */
    List<Map<String, Object>> findClearingSettlementData(
        @Param("start") LocalDateTime start,
        @Param("end") LocalDateTime end
    );

    /**
     * 从数据库读取`PromptPaymentUnpaidData`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param businessDate 业务日期业务日期。
     *
     * @return 返回mapstring结果列表；空集合表示查询成功但无匹配记录。
     */
    List<Map<String, Object>> findPromptPaymentUnpaidData(
        @Param("businessDate") LocalDate businessDate
    );

    /**
     * 从数据库读取`BatchClearingPredictionData`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param start 定长字段或子字符串的起始下标，按 0 开始计算。
     * @param end 子票区间的结束序号。
     *
     * @return 返回mapstring结果列表；空集合表示查询成功但无匹配记录。
     */
    List<Map<String, Object>> findBatchClearingPredictionData(
        @Param("start") LocalDateTime start,
        @Param("end") LocalDateTime end
    );

    /**
     * 查询业务日期当天有到期票据的承兑人业务办理渠道。
     *
     * @param businessDate 业务日期。
     *
     * @return 渠道代码、承兑人参与者代码和机构名称。
     */
    List<Map<String, Object>> findDueAcceptorChannels(
        @Param("businessDate") LocalDate businessDate
    );

    /**
     * 查询指定承兑人渠道下到期票据的历史行为明细。
     *
     * @param businessDate 业务日期。
     * @param channelCode 承兑人业务办理渠道代码。
     *
     * @return 文件行数据。
     */
    List<Map<String, Object>> findAcceptedMaturityHistoryForChannel(
        @Param("businessDate") LocalDate businessDate,
        @Param("channelCode") String channelCode
    );

    /**
     * 按文件名查询已生成文件产物，用于到期日初文件幂等。
     *
     * @param fileName 文件名。
     *
     * @return 文件产物；不存在时返回 null。
     */
    FileArtifactRecord findArtifactByFileName(@Param("fileName") String fileName);

    /**
     * 按文件类型、业务日期和文件名渠道片段查询已生成文件产物。
     *
     * <p>实现要点：用于多渠道路由的文件类型，在同一类型下按
     * `%-渠道-YYYYMMDD%` 片段定位该渠道的可用产物，避免复用其他渠道的文件。
     *
     * @param fileType file类型代码。
     * @param businessDate 业务日期。
     * @param pattern 文件名匹配片段，包含百分号通配符。
     *
     * @return 文件产物；不存在时返回 null。
     */
    FileArtifactRecord findArtifactByChannel(
        @Param("fileType") String fileType,
        @Param("businessDate") LocalDate businessDate,
        @Param("pattern") String pattern
    );

    /**
     * 查询业务日期当天已结清票据及其付款/收款渠道，用于按渠道生成结清票据文件。
     *
     * <p>实现要点：以 `sim_payment.settlement_date` 和 `sim_recourse_settlement.business_date`
     * 为主取数口径；仅对没有完成结算流水、但已置结清标志的历史票据使用 `updated_at` 兼容取数。
     *
     * @param businessDate 结清流水所属的票交所业务日期。
     * @param start 兼容取数的实际时间下界。
     * @param end 兼容取数的实际时间上界。
     *
     * @return 结清票据行，包含付款人/收款人渠道和是否已贴现标记。
     */
    List<Map<String, Object>> findSettledBillSettlementData(
        @Param("businessDate") LocalDate businessDate,
        @Param("start") LocalDateTime start,
        @Param("end") LocalDateTime end
    );

    /**
     * 查询票据的通知参与方渠道，用于附录 10-8 的通知范围过滤。
     *
     * <p>实现要点：从票据主档、保证、背书、质押、贴现和追索记录汇集渠道，
     * 由服务层按票据类型、付款人/收款人和贴现前企业规则过滤。
     *
     * @param billId 票据主档数据库主键。
     *
     * @return 渠道代码和参与方角色；同一渠道只返回一次。
     */
    List<Map<String, Object>> findBillNotificationParties(
        @Param("billId") Long billId
    );

    /**
     * 批量查询多张票据的通知参与方渠道，消除逐票 15 路 UNION N+1。
     *
     * @param billIds 票据主键集合（调用方按 200 条分片）。
     * @return 每行包含 bill_id、channel_code、party_role。
     */
    List<Map<String, Object>> findBillNotificationPartiesBatch(
        @Param("billIds") List<Long> billIds
    );

    /**
     * 按渠道和主体识别代码查询企业客户及其票据账户、结算账户、开户行参与者代码。
     *
     * <p>实现要点：按渠道和主体识别代码（或统一社会信用代码）定位企业，聚合票据账户、
     * 结算账户和开户行参与者代码；未命中企业时返回 null。
     *
     * @param channelCode 业务办理渠道代码，可为空。
     * @param identifier 主体识别代码或统一社会信用代码。
     *
     * @return 企业客户信息；未命中时返回 null。
     */
    Map<String, Object> findEnterpriseParty(
        @Param("channelCode") String channelCode,
        @Param("identifier") String identifier
    );

    /**
     * 按参与者代码或主体识别代码反查业务办理渠道。
     *
     * <p>实现要点：先按参与者代码查机构参与者，再按主体识别代码查企业客户，
     * 取首个可用渠道；两者都未命中时返回 null。
     *
     * @param participantCode 参与者代码。
     * @param identifier 主体识别代码。
     *
     * @return 渠道代码；未命中时返回 null。
     */
    String findPartyChannel(
        @Param("participantCode") String participantCode,
        @Param("identifier") String identifier
    );
}
