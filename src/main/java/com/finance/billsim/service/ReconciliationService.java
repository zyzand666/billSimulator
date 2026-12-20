package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.FileArtifactRecord;
import com.finance.billsim.domain.FileDefinitionRecord;
import com.finance.billsim.domain.FileJobRecord;
import com.finance.billsim.domain.FileTransferRecord;
import com.finance.billsim.domain.MessageReconciliationEntry;
import com.finance.billsim.domain.ReconciliationDetailRecord;
import com.finance.billsim.domain.ReconciliationRunRecord;
import com.finance.billsim.persistence.mapper.FileMapper;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * 外部批量文件导入、报文对账和差异处理服务。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `MAX_IMPORT_BYTES`、`MESSAGE_TIME`、`fileMapper`、`generationService`、`properties`、`clock`、`fileNameChannel`、`reconcileArtifact`；主要入口包括 `ReconciliationService`、`importMessageFile`、`importFile`、`rerun`、`rerunExternalFile`、`handleDifference`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class ReconciliationService {
    public static final String MESSAGE_RECONCILIATION = "MESSAGE_RECONCILIATION";
    private static final int MAX_IMPORT_BYTES = 20 * 1024 * 1024;
    private static final DateTimeFormatter MESSAGE_TIME =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS");

    private final FileMapper fileMapper;
    private final FileGenerationService generationService;
    private final FileSequenceCoordinator sequenceCoordinator;
    private final SimulatorProperties properties;
    private final Clock clock;

    /**
     * 构造 `ReconciliationService` 并保存运行期协作者。
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param fileMapper file持久化接口，用于读取或写入相关表。
     * @param generationService generation业务组件，用于完成对应的校验、编排或持久化。
     * @param sequenceCoordinator 批量文件序号并发协调器。
     * @param properties properties对象，类型为 `SimulatorProperties`，作为“ReconciliationService”处理的输入。
     * @param clock 统一业务时钟，测试可注入固定时间。
     */
    public ReconciliationService(
        FileMapper fileMapper,
        FileGenerationService generationService,
        FileSequenceCoordinator sequenceCoordinator,
        SimulatorProperties properties,
        Clock clock
    ) {
        this.fileMapper = fileMapper;
        this.generationService = generationService;
        this.sequenceCoordinator = sequenceCoordinator;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * 按业务不变量处理`importMessageFile`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param businessDate 业务日期业务日期。
     * @param fileName file名称字符串值，具体格式由对应协议字段约束。
     * @param content 上游补充或维护报文的 XML 正文。
     *
     * @return 返回读取、创建或更新后的 `ReconciliationRunRecord` 记录。
     */
    public ReconciliationRunRecord importMessageFile(
        LocalDate businessDate,
        String fileName,
        byte[] content
    ) {
        return importFile(
            MESSAGE_RECONCILIATION,
            businessDate,
            fileName,
            content
        );
    }

    /**
     * 按业务不变量处理`importFile`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param fileType file类型代码。
     * @param businessDate 业务日期业务日期。
     * @param fileName file名称字符串值，具体格式由对应协议字段约束。
     * @param content 上游补充或维护报文的 XML 正文。
     *
     * @return 返回读取、创建或更新后的 `ReconciliationRunRecord` 记录。
     */
    public ReconciliationRunRecord importFile(
        String fileType,
        LocalDate businessDate,
        String fileName,
        byte[] content
    ) {
        if (businessDate == null) {
            throw new BusinessValidationException("RECON_DATE_REQUIRED", "对账业务日期不能为空");
        }
        if (content == null || content.length == 0) {
            throw new BusinessValidationException("RECON_FILE_EMPTY", "导入文件不能为空");
        }
        if (content.length > MAX_IMPORT_BYTES) {
            throw new BusinessValidationException("RECON_FILE_TOO_LARGE", "导入文件超过 20MB");
        }
        String hash = BatchFileCodec.sha256(content);
        FileArtifactRecord existing = fileMapper.findImportedArtifactByHash(
            fileType,
            businessDate,
            hash
        );
        if (existing != null) {
            recordReceive(existing, fileName);
            ReconciliationRunRecord existingRun =
                fileMapper.findReconciliationByExternalFile(existing.getId());
            if (existingRun != null) {
                return existingRun;
            }
            if (existing.getContent() == null) {
                existing.setContent(content);
            }
            return reconcileArtifact(fileType, businessDate, existing);
        }
        FileArtifactRecord external = saveImportedArtifact(
            fileType,
            businessDate,
            fileName,
            content,
            hash
        );
        recordReceive(external, fileName);
        return reconcileArtifact(fileType, businessDate, external);
    }

    /**
     * 按业务不变量处理`rerun`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param runId run业务标识。
     *
     * @return 返回读取、创建或更新后的 `ReconciliationRunRecord` 记录。
     */
    public ReconciliationRunRecord rerun(Long runId) {
        ReconciliationRunRecord source = fileMapper.findReconciliationRun(runId);
        if (source == null || source.getExternalFileId() == null) {
            throw new BusinessValidationException(
                "RECON_RUN_NOT_FOUND",
                "对账运行或外部文件不存在"
            );
        }
        FileArtifactRecord external =
            fileMapper.findArtifactById(source.getExternalFileId());
        return reconcileArtifact(
            source.getReconType(),
            source.getBusinessDate(),
            external
        );
    }

    /**
     * 按业务不变量处理`rerunExternalFile`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param externalFileId externalfile业务标识。
     *
     * @return 返回读取、创建或更新后的 `ReconciliationRunRecord` 记录。
     */
    public ReconciliationRunRecord rerunExternalFile(Long externalFileId) {
        FileArtifactRecord external =
            fileMapper.findArtifactById(externalFileId);
        if (external == null || !"IMPORTED_DB".equals(external.getStorageKind())) {
            throw new BusinessValidationException(
                "RECON_EXTERNAL_FILE_NOT_FOUND",
                "外部对账文件不存在"
            );
        }
        return reconcileArtifact(
            external.getFileType(),
            external.getBusinessDate(),
            external
        );
    }

    /**
     * 处理`Difference`相关业务分支，并返回该分支的处理状态或应答说明。
     *
     * <p>实现要点：检查关键分支；约束不满足时直接抛出带错误码的异常；读取处理所需的票据、报文、业务案例或交易关系。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param detailId detail业务标识。
     * @param status 需要写入或查询的业务状态。
     * @param reason 拒绝、失败或状态恢复原因。
     *
     * @return 返回读取、创建或更新后的 `ReconciliationDetailRecord` 记录。
     */
    public ReconciliationDetailRecord handleDifference(
        Long detailId,
        String status,
        String reason
    ) {
        String normalized = status == null ? "" : status.trim().toUpperCase();
        if (!"ACKNOWLEDGED".equals(normalized)
            && !"CORRECTED".equals(normalized)
            && !"IGNORED".equals(normalized)) {
            throw new BusinessValidationException(
                "RECON_HANDLE_STATUS_INVALID",
                "差异处理状态不合法"
            );
        }
        if (reason == null || reason.trim().isEmpty()) {
            throw new BusinessValidationException(
                "RECON_HANDLE_REASON_REQUIRED",
                "差异处理原因不能为空"
            );
        }
        if (fileMapper.handleReconciliationDetail(
            detailId,
            normalized,
            truncate(reason.trim(), 1000),
            LocalDateTime.now(clock)
        ) != 1) {
            throw new BusinessValidationException(
                "RECON_DIFFERENCE_ALREADY_HANDLED",
                "差异不存在或已处理"
            );
        }
        return fileMapper.findReconciliationDetail(detailId);
    }

    /**
     * 批量处理同一次对账运行下的多条 OPEN 差异，单次请求分片提交，避免前端 N 次串行 POST。
     */
    public Map<String, Object> handleDifferencesBatch(
        Long runId,
        List<Long> ids,
        String status,
        String reason
    ) {
        String normalized = status == null ? "" : status.trim().toUpperCase();
        if (!"ACKNOWLEDGED".equals(normalized)
            && !"CORRECTED".equals(normalized)
            && !"IGNORED".equals(normalized)) {
            throw new BusinessValidationException(
                "RECON_HANDLE_STATUS_INVALID",
                "差异处理状态不合法"
            );
        }
        if (reason == null || reason.trim().isEmpty()) {
            throw new BusinessValidationException(
                "RECON_HANDLE_REASON_REQUIRED",
                "差异处理原因不能为空"
            );
        }
        List<Long> cleanIds = new ArrayList<Long>();
        if (ids != null) {
            java.util.LinkedHashSet<Long> dedup = new java.util.LinkedHashSet<Long>();
            for (Long id : ids) {
                if (id != null) {
                    dedup.add(id);
                }
            }
            cleanIds.addAll(dedup);
        }
        if (cleanIds.isEmpty()) {
            throw new BusinessValidationException(
                "RECON_HANDLE_IDS_REQUIRED",
                "请选择至少一条待处理差异"
            );
        }
        LocalDateTime now = LocalDateTime.now(clock);
        String truncatedReason = truncate(reason.trim(), 1000);
        int updated = 0;
        final int chunkSize = 200;
        for (int start = 0; start < cleanIds.size(); start += chunkSize) {
            int end = Math.min(cleanIds.size(), start + chunkSize);
            updated += fileMapper.handleReconciliationDetailsBatch(
                runId,
                cleanIds.subList(start, end),
                normalized,
                truncatedReason,
                now
            );
        }
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("runId", runId);
        result.put("status", normalized);
        result.put("requestedCount", cleanIds.size());
        result.put("updatedCount", updated);
        result.put("skippedCount", Math.max(0, cleanIds.size() - updated));
        return result;
    }

    /**
     * 按业务不变量处理`reconcileArtifact`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param fileType file类型代码。
     * @param businessDate 业务日期业务日期。
     * @param external external对象，类型为 `FileArtifactRecord`，作为“reconcileArtifact”处理的输入。
     *
     * @return 返回读取、创建或更新后的 `ReconciliationRunRecord` 记录。
     */
    private ReconciliationRunRecord reconcileArtifact(
        String fileType,
        LocalDate businessDate,
        FileArtifactRecord external
    ) {
        if (MESSAGE_RECONCILIATION.equals(fileType)) {
            return reconcileMessageArtifact(
                businessDate,
                localArtifact(fileType, businessDate, external.getFileName()),
                external
            );
        }
        FileArtifactRecord local = localArtifact(
            fileType,
            businessDate,
            external.getFileName()
        );
        if ("CLEARING_SETTLEMENT_DETAIL".equals(fileType)) {
            return reconcileDelimitedArtifact(
                fileType,
                businessDate,
                local,
                external,
                7,
                new int[] {0},
                new String[] {
                    "deliveryOrderNo", "settlementType", "settlementMode",
                    "clearingType", "settlementAmount", "payReceiveFlag",
                    "settlementResult"
                }
            );
        }
        if ("SETTLED_BILL".equals(fileType)) {
            return reconcileDelimitedArtifact(
                fileType,
                businessDate,
                local,
                external,
                4,
                new int[] {0, 1},
                new String[] {
                    "packageNo", "subrange", "faceAmount", "standardAmount"
                }
            );
        }
        if ("PROMPT_PAYMENT_UNPAID".equals(fileType)) {
            return reconcileDelimitedArtifact(
                fileType,
                businessDate,
                local,
                external,
                16,
                new int[] {2, 3},
                new String[] {
                    "mediaCode", "billType", "packageNo", "subrange",
                    "faceAmount", "standardAmount", "billSource", "issueDate",
                    "dueDate", "holderChannel", "holderDirectId",
                    "holderName", "holderIdentifier", "historyType",
                    "unpaidDate", "responseMark"
                }
            );
        }
        throw new BusinessValidationException(
            "RECON_FILE_TYPE_UNSUPPORTED",
            "当前不支持该文件类型对账：" + fileType
        );
    }

    /**
     * 按外部文件所属业务办理渠道查找本地快照，必要时先生成本地文件。
     *
     * <p>实现要点：从外部文件名解析 6 位业务办理渠道，按文件类型、业务日期和渠道查找本地产物；
     * 文件名不含渠道时退回最新生成的本地产物。找不到对应渠道文件时返回明确错误，不回退机构 A。
     *
     * @param fileType file类型代码。
     * @param businessDate 业务日期业务日期。
     * @param externalFileName 外部导入文件名。
     *
     * @return 返回匹配该渠道的本地文件产物。
     */
    private FileArtifactRecord localArtifact(
        String fileType,
        LocalDate businessDate,
        String externalFileName
    ) {
        String channel = fileNameChannel(externalFileName);
        FileJobRecord localJob = generationService.generate(
            fileType,
            businessDate,
            "RECONCILIATION",
            "对账本地快照",
            false
        );
        if (channel == null) {
            return fileMapper.findArtifactById(localJob.getArtifactId());
        }
        FileArtifactRecord artifact = fileMapper.findArtifactByChannel(
            fileType,
            businessDate,
            "%-" + channel + "-" + businessDate.toString().replace("-", "") + "%"
        );
        if (artifact != null) {
            return fileMapper.findArtifactById(artifact.getId());
        }
        throw new BusinessValidationException(
            "RECON_LOCAL_FILE_NOT_FOUND",
            "本地没有渠道 " + channel + " 的 " + fileType + " 文件"
        );
    }

    /**
     * 从外部文件名中提取业务办理渠道代码。
     *
     * <p>实现要点：文件名第二段是 6 位业务办理渠道（如 DRAFTLIST-100596-20261122-...），
     * 只接受被分隔符包围的 6 位数字，避免把 8 位日期误判为渠道。
     *
     * @param fileName 外部文件名。
     *
     * @return 6 位渠道代码；文件名不含渠道时返回 null。
     */
    private String fileNameChannel(String fileName) {
        if (fileName == null) {
            return null;
        }
        java.util.regex.Matcher matcher = java.util.regex.Pattern
            .compile("(?:^|[-_])(\\d{6})(?:[-_.]|$)")
            .matcher(fileName);
        return matcher.find() ? matcher.group(1) : null;
    }

    /**
     * 按业务不变量处理`reconcileDelimitedArtifact`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系；把新建记录写入数据库并保留业务关联；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * @param fileType file类型代码。
     * @param businessDate 业务日期业务日期。
     * @param local local对象，类型为 `FileArtifactRecord`，作为“reconcileDelimitedArtifact”处理的输入。
     * @param external external对象，类型为 `FileArtifactRecord`，作为“reconcileDelimitedArtifact”处理的输入。
     * @param expectedFields expectedfields数值，用于方法中的计数、序号或状态判断。
     * @param keyIndexes keyindexes对象，类型为 `int[]`，作为“reconcileDelimitedArtifact”处理的输入。
     * @param fieldNames fieldnames对象，类型为 `String[]`，作为“reconcileDelimitedArtifact”处理的输入。
     *
     * @return 返回读取、创建或更新后的 `ReconciliationRunRecord` 记录。
     */
    private ReconciliationRunRecord reconcileDelimitedArtifact(
        String fileType,
        LocalDate businessDate,
        FileArtifactRecord local,
        FileArtifactRecord external,
        int expectedFields,
        int[] keyIndexes,
        String[] fieldNames
    ) {
        ReconciliationRunRecord run = new ReconciliationRunRecord();
        run.setReconType(fileType);
        run.setBusinessDate(businessDate);
        run.setLocalFileId(local.getId());
        run.setExternalFileId(external.getId());
        run.setStartedAt(LocalDateTime.now(clock));
        fileMapper.insertReconciliationRun(run);
        try {
            Map<String, List<String>> localRecords = parseKeyedRecords(
                innerContent(fileType, local.getContent()),
                expectedFields,
                keyIndexes
            );
            Map<String, List<String>> externalRecords = parseKeyedRecords(
                innerContent(fileType, external.getContent()),
                expectedFields,
                keyIndexes
            );
            List<ReconciliationDetailRecord> differences =
                compareKeyedRecords(
                    run.getId(),
                    localRecords,
                    externalRecords,
                    fieldNames
                );
            for (ReconciliationDetailRecord difference : differences) {
                fileMapper.insertReconciliationDetail(difference);
            }
            fileMapper.updateReconciliationRun(
                run.getId(),
                differences.isEmpty() ? "BALANCED" : "MISMATCHED",
                localRecords.size(),
                externalRecords.size(),
                differences.size(),
                null,
                LocalDateTime.now(clock)
            );
        } catch (RuntimeException exception) {
            fileMapper.updateReconciliationRun(
                run.getId(),
                "FAILED",
                0,
                0,
                0,
                truncate(exception.getMessage(), 2000),
                LocalDateTime.now(clock)
            );
        }
        return fileMapper.findReconciliationRun(run.getId());
    }

    /**
     * 从输入内容中解析`KeyedRecords`，并完成类型转换与缺失值处理。
     *
     * <p>实现要点：检查关键分支；约束不满足时直接抛出带错误码的异常。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param content 上游补充或维护报文的 XML 正文。
     * @param expectedFields expectedfields数值，用于方法中的计数、序号或状态判断。
     * @param keyIndexes keyindexes对象，类型为 `int[]`，作为“parseKeyedRecords”处理的输入。
     *
     * @return 返回 `Map<String, List<String>>` 类型的处理结果。
     */
    private Map<String, List<String>> parseKeyedRecords(
        byte[] content,
        int expectedFields,
        int[] keyIndexes
    ) {
        String text = decodeUtf8(content);
        Map<String, List<String>> records =
            new LinkedHashMap<String, List<String>>();
        for (String line : text.split("\\r\\n", -1)) {
            if (line.isEmpty()) {
                continue;
            }
            String[] fields = BatchFileCodec.splitFields(line);
            if (fields.length != expectedFields) {
                throw new BusinessValidationException(
                    "RECON_FIELD_COUNT_INVALID",
                    "文件字段数应为 " + expectedFields + "，实际为 " + fields.length
                );
            }
            StringBuilder key = new StringBuilder();
            for (int index : keyIndexes) {
                if (key.length() > 0) {
                    key.append('|');
                }
                key.append(fields[index]);
            }
            if (records.put(key.toString(), new ArrayList<String>(
                java.util.Arrays.asList(fields)
            )) != null) {
                throw new BusinessValidationException(
                    "RECON_DUPLICATE_RECORD",
                    "对账文件存在重复业务键：" + key
                );
            }
        }
        return records;
    }

    /**
     * 按业务不变量处理`compareKeyedRecords`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param runId run业务标识。
     * @param local 以业务键组织的lo映射。
     * @param external 以业务键组织的exter映射。
     * @param fieldNames fieldnames对象，类型为 `String[]`，作为“compareKeyedRecords”处理的输入。
     *
     * @return 返回reconciliationdetail记录结果列表；空集合表示查询成功但无匹配记录。
     */
    private List<ReconciliationDetailRecord> compareKeyedRecords(
        Long runId,
        Map<String, List<String>> local,
        Map<String, List<String>> external,
        String[] fieldNames
    ) {
        List<ReconciliationDetailRecord> differences =
            new ArrayList<ReconciliationDetailRecord>();
        for (Map.Entry<String, List<String>> entry : local.entrySet()) {
            List<String> externalRecord = external.get(entry.getKey());
            if (externalRecord == null) {
                differences.add(difference(
                    runId,
                    entry.getKey(),
                    "MISSING_EXTERNAL",
                    "",
                    summary(entry.getValue()),
                    ""
                ));
                continue;
            }
            List<String> changed = new ArrayList<String>();
            for (int index = 0; index < fieldNames.length; index++) {
                if (!fieldAt(entry.getValue(), index).equals(
                    fieldAt(externalRecord, index)
                )) {
                    changed.add(fieldNames[index]);
                }
            }
            if (!changed.isEmpty()) {
                differences.add(difference(
                    runId,
                    entry.getKey(),
                    "FIELD_MISMATCH",
                    changed.toString(),
                    summary(entry.getValue()),
                    summary(externalRecord)
                ));
            }
        }
        for (Map.Entry<String, List<String>> entry : external.entrySet()) {
            if (!local.containsKey(entry.getKey())) {
                differences.add(difference(
                    runId,
                    entry.getKey(),
                    "MISSING_LOCAL",
                    "",
                    "",
                    summary(entry.getValue())
                ));
            }
        }
        return differences;
    }

    /**
     * 按业务不变量处理`innerContent`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：检查关键分支；约束不满足时直接抛出带错误码的异常。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param fileType file类型代码。
     * @param content 上游补充或维护报文的 XML 正文。
     *
     * @return 返回按传输协议组装的完整报文字节，包含定长头和 XML 正文。
     */
    private byte[] innerContent(String fileType, byte[] content) {
        if (!"SETTLED_BILL".equals(fileType)
            && !"PROMPT_PAYMENT_UNPAID".equals(fileType)
            && !"ACCEPTED_MATURITY_HISTORY".equals(fileType)) {
            return content;
        }
        if (content.length < 512) {
            throw new BusinessValidationException("RECON_TAR_INVALID", "TAR 文件头不完整");
        }
        String sizeText = new String(
            java.util.Arrays.copyOfRange(content, 124, 136),
            StandardCharsets.US_ASCII
        ).replace("\0", "").trim();
        int size;
        try {
            size = Integer.parseInt(sizeText, 8);
        } catch (NumberFormatException exception) {
            throw new BusinessValidationException("RECON_TAR_INVALID", "TAR 文件长度字段无效");
        }
        if (size < 0 || 512L + size > content.length) {
            throw new BusinessValidationException("RECON_TAR_INVALID", "TAR 文件正文长度无效");
        }
        return java.util.Arrays.copyOfRange(content, 512, 512 + size);
    }

    /**
     * 按业务不变量处理`fieldAt`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param values 待处理的va集合。
     * @param index index数值，用于方法中的计数、序号或状态判断。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String fieldAt(List<String> values, int index) {
        return index < values.size() ? values.get(index) : "";
    }

    /**
     * 计算或汇总`mary`，使用项目约定的金额、比例和计息精度。
     *
     * <p>实现要点：直接执行精确计算并返回结果，不产生持久化副作用。
     *
     * @param values 待处理的va集合。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String summary(List<String> values) {
        StringBuilder result = new StringBuilder();
        for (String value : values) {
            if (result.length() > 0) {
                result.append('|');
            }
            result.append(value);
        }
        return truncate(result.toString(), 4000);
    }

    /**
     * 保存`saveImportedArtifact`记录，并在写入前补齐业务案例、报文实例和状态关联。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系；按 0.01 元标准金额和包含端点的子票区间规则处理金融数值；把新建记录写入数据库并保留业务关联；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * @param fileType file类型代码。
     * @param businessDate 业务日期业务日期。
     * @param originalName original名称字符串值，具体格式由对应协议字段约束。
     * @param content 上游补充或维护报文的 XML 正文。
     * @param hash hash字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回读取、创建或更新后的 `FileArtifactRecord` 记录。
     */
    private FileArtifactRecord saveImportedArtifact(
        String fileType,
        LocalDate businessDate,
        String originalName,
        byte[] content,
        String hash
    ) {
        FileDefinitionRecord definition = fileMapper.findDefinition(fileType);
        FileJobRecord job = new FileJobRecord();
        job.setFileType(fileType);
        job.setBusinessDate(businessDate);
        job.setFormatVersion(definition.getFormatVersion());
        job.setRunMode("IMPORT");
        job.setJobStatus("PLANNED");
        job.setGenerationReason("外部对账文件导入");
        int sequence = sequenceCoordinator.allocateAndInsertJob(job);
        FileArtifactRecord artifact = new FileArtifactRecord();
        artifact.setFileJobId(job.getId());
        artifact.setFileType(fileType);
        artifact.setFormatVersion(definition.getFormatVersion());
        artifact.setBusinessDate(businessDate);
        artifact.setSequenceNo(sequence);
        artifact.setFileName(safeFileName(originalName, businessDate, sequence));
        artifact.setStorageKind("IMPORTED_DB");
        artifact.setContent(content);
        artifact.setContentSha256(hash);
        artifact.setByteSize((long) content.length);
        artifact.setRecordCount(0);
        artifact.setTotalAmount(BigDecimal.ZERO);
        artifact.setArtifactStatus("AVAILABLE");
        artifact.setGeneratedAt(LocalDateTime.now(clock));
        artifact.setAvailableAt(LocalDateTime.now(clock));
        fileMapper.insertArtifact(artifact);
        fileMapper.updateJob(job.getId(), "AVAILABLE", artifact.getId(), null);
        return artifact;
    }

    /**
     * 按业务不变量处理`recordReceive`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：把新建记录写入数据库并保留业务关联。
     *
     * @param artifact artifact对象，类型为 `FileArtifactRecord`，作为“recordReceive”处理的输入。
     * @param originalName original名称字符串值，具体格式由对应协议字段约束。
     */
    private void recordReceive(
        FileArtifactRecord artifact,
        String originalName
    ) {
        FileTransferRecord transfer = new FileTransferRecord();
        transfer.setArtifactId(artifact.getId());
        transfer.setTransferType("RECEIVE");
        transfer.setTargetParticipant("EXTERNAL");
        transfer.setTransferNo(
            "RECEIVE-" + artifact.getId() + "-"
                + BatchFileCodec.randomTransferToken()
        );
        transfer.setTransferStatus("SUCCEEDED");
        transfer.setContentSha256(artifact.getContentSha256());
        String receivedName = originalName == null || originalName.trim().isEmpty()
            ? artifact.getFileName()
            : originalName;
        transfer.setResultMessage(truncate(
            "已接收外部文件：" + receivedName,
            1000
        ));
        transfer.setTransferredAt(LocalDateTime.now(clock));
        fileMapper.insertTransfer(transfer);
    }

    /**
     * 按业务不变量处理`reconcileMessageArtifact`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系；把新建记录写入数据库并保留业务关联；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * @param businessDate 业务日期业务日期。
     * @param local local对象，类型为 `FileArtifactRecord`，作为“reconcileMessageArtifact”处理的输入。
     * @param external external对象，类型为 `FileArtifactRecord`，作为“reconcileMessageArtifact”处理的输入。
     *
     * @return 返回读取、创建或更新后的 `ReconciliationRunRecord` 记录。
     */
    private ReconciliationRunRecord reconcileMessageArtifact(
        LocalDate businessDate,
        FileArtifactRecord local,
        FileArtifactRecord external
    ) {
        ReconciliationRunRecord run = new ReconciliationRunRecord();
        run.setReconType(MESSAGE_RECONCILIATION);
        run.setBusinessDate(businessDate);
        run.setLocalFileId(local.getId());
        run.setExternalFileId(external.getId());
        run.setStartedAt(LocalDateTime.now(clock));
        fileMapper.insertReconciliationRun(run);
        try {
            Map<String, MessageReconciliationEntry> localRecords =
                parseMessageFile(local.getContent());
            Map<String, MessageReconciliationEntry> externalRecords =
                parseMessageFile(external.getContent());
            List<ReconciliationDetailRecord> differences = compareMessageRecords(
                run.getId(),
                localRecords,
                externalRecords
            );
            for (ReconciliationDetailRecord difference : differences) {
                fileMapper.insertReconciliationDetail(difference);
            }
            fileMapper.updateReconciliationRun(
                run.getId(),
                differences.isEmpty() ? "BALANCED" : "MISMATCHED",
                localRecords.size(),
                externalRecords.size(),
                differences.size(),
                null,
                LocalDateTime.now(clock)
            );
        } catch (RuntimeException exception) {
            fileMapper.updateReconciliationRun(
                run.getId(),
                "FAILED",
                0,
                0,
                0,
                truncate(exception.getMessage(), 2000),
                LocalDateTime.now(clock)
            );
        }
        return fileMapper.findReconciliationRun(run.getId());
    }

    /**
     * 从输入内容中解析`MessageFile`，并完成类型转换与缺失值处理。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param content 上游补充或维护报文的 XML 正文。
     *
     * @return 返回 `Map<String, MessageReconciliationEntry>` 类型的处理结果。
     */
    private Map<String, MessageReconciliationEntry> parseMessageFile(byte[] content) {
        String text = decodeUtf8(content);
        String[] lines = text.split("\\r\\n", -1);
        Map<String, MessageReconciliationEntry> entries =
            new LinkedHashMap<String, MessageReconciliationEntry>();
        for (String line : lines) {
            if (line.isEmpty()) {
                continue;
            }
            String[] fields = BatchFileCodec.splitFields(line);
            if (fields.length != 6) {
                throw new BusinessValidationException(
                    "RECON_FIELD_COUNT_INVALID",
                    "报文对账文件字段数必须为 6"
                );
            }
            int direction;
            LocalDateTime messageTime;
            try {
                direction = Integer.parseInt(fields[2]);
                messageTime = LocalDateTime.parse(fields[5], MESSAGE_TIME);
            } catch (RuntimeException exception) {
                throw new BusinessValidationException(
                    "RECON_FIELD_FORMAT_INVALID",
                    "报文方向或时间格式不正确：" + fields[4]
                );
            }
            if (direction != 1 && direction != 2) {
                throw new BusinessValidationException(
                    "RECON_DIRECTION_INVALID",
                    "报文方向只能为 1 或 2"
                );
            }
            MessageReconciliationEntry entry = new MessageReconciliationEntry(
                fields[0],
                fields[1],
                direction,
                fields[3],
                fields[4],
                messageTime
            );
            if (entries.put(entry.key(), entry) != null) {
                throw new BusinessValidationException(
                    "RECON_DUPLICATE_MESSAGE",
                    "报文对账文件存在重复报文：" + entry.key()
                );
            }
        }
        return entries;
    }

    /**
     * 按业务不变量处理`compareMessageRecords`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param runId run业务标识。
     * @param local 以业务键组织的lo映射。
     * @param external 以业务键组织的exter映射。
     *
     * @return 返回reconciliationdetail记录结果列表；空集合表示查询成功但无匹配记录。
     */
    private List<ReconciliationDetailRecord> compareMessageRecords(
        Long runId,
        Map<String, MessageReconciliationEntry> local,
        Map<String, MessageReconciliationEntry> external
    ) {
        List<ReconciliationDetailRecord> differences =
            new ArrayList<ReconciliationDetailRecord>();
        for (Map.Entry<String, MessageReconciliationEntry> entry : local.entrySet()) {
            MessageReconciliationEntry externalEntry = external.get(entry.getKey());
            if (externalEntry == null) {
                differences.add(difference(
                    runId,
                    entry.getKey(),
                    "MISSING_EXTERNAL",
                    "",
                    summary(entry.getValue()),
                    ""
                ));
                continue;
            }
            String fields = mismatchFields(entry.getValue(), externalEntry);
            if (!fields.isEmpty()) {
                differences.add(difference(
                    runId,
                    entry.getKey(),
                    "FIELD_MISMATCH",
                    fields,
                    summary(entry.getValue()),
                    summary(externalEntry)
                ));
            }
        }
        for (Map.Entry<String, MessageReconciliationEntry> entry : external.entrySet()) {
            if (!local.containsKey(entry.getKey())) {
                differences.add(difference(
                    runId,
                    entry.getKey(),
                    "MISSING_LOCAL",
                    "",
                    "",
                    summary(entry.getValue())
                ));
            }
        }
        return differences;
    }

    /**
     * 按业务不变量处理`difference`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param runId run业务标识。
     * @param businessKey 业务key字符串值，具体格式由对应协议字段约束。
     * @param differenceType difference类型代码。
     * @param fields fields字符串值，具体格式由对应协议字段约束。
     * @param localSummary localsummary字符串值，具体格式由对应协议字段约束。
     * @param externalSummary externalsummary字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回读取、创建或更新后的 `ReconciliationDetailRecord` 记录。
     */
    private ReconciliationDetailRecord difference(
        Long runId,
        String businessKey,
        String differenceType,
        String fields,
        String localSummary,
        String externalSummary
    ) {
        ReconciliationDetailRecord detail = new ReconciliationDetailRecord();
        detail.setReconciliationRunId(runId);
        detail.setBusinessKey(businessKey);
        detail.setDifferenceType(differenceType);
        detail.setDifferenceFields(fields);
        detail.setLocalSummary(localSummary);
        detail.setExternalSummary(externalSummary);
        detail.setHandleStatus("OPEN");
        return detail;
    }

    /**
     * 按业务不变量处理`mismatchFields`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param local local对象，类型为 `MessageReconciliationEntry`，作为“mismatchFields”处理的输入。
     * @param external external对象，类型为 `MessageReconciliationEntry`，作为“mismatchFields”处理的输入。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String mismatchFields(
        MessageReconciliationEntry local,
        MessageReconciliationEntry external
    ) {
        List<String> fields = new ArrayList<String>();
        if (!local.getChannelCode().equals(external.getChannelCode())) {
            fields.add("channelCode");
        }
        if (!local.getReconciliationDate().equals(external.getReconciliationDate())) {
            fields.add("reconciliationDate");
        }
        if (!local.getMessageType().equals(external.getMessageType())) {
            fields.add("messageType");
        }
        if (!local.getMessageTime().equals(external.getMessageTime())) {
            fields.add("messageTime");
        }
        StringBuilder result = new StringBuilder();
        for (String field : fields) {
            if (result.length() > 0) {
                result.append(',');
            }
            result.append(field);
        }
        return result.toString();
    }

    /**
     * 计算或汇总`mary`，使用项目约定的金额、比例和计息精度。
     *
     * <p>实现要点：直接执行精确计算并返回结果，不产生持久化副作用。
     *
     * @param entry entry对象，类型为 `MessageReconciliationEntry`，作为“summary”处理的输入。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String summary(MessageReconciliationEntry entry) {
        return entry.getChannelCode() + "|" + entry.getReconciliationDate() + "|"
            + entry.getMessageType() + "|" + BatchFileCodec.formatMessageTime(
                entry.getMessageTime()
            );
    }

    /**
     * 按业务不变量处理`decodeUtf8`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param content 上游补充或维护报文的 XML 正文。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String decodeUtf8(byte[] content) {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(content))
                .toString();
        } catch (CharacterCodingException exception) {
            throw new BusinessValidationException(
                "RECON_ENCODING_INVALID",
                "对账文件必须为 UTF-8 编码"
            );
        }
    }

    /**
     * 确定`FileName`的规范值，处理空值、优先级或匹配关系。
     *
     * <p>实现要点：对输入做纯转换、比较或空值保护，不访问数据库，也不改变业务状态。
     *
     * @param originalName original名称字符串值，具体格式由对应协议字段约束。
     * @param businessDate 业务日期业务日期。
     * @param sequence sequence数值，用于方法中的计数、序号或状态判断。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String safeFileName(
        String originalName,
        LocalDate businessDate,
        int sequence
    ) {
        String name = originalName == null ? "" : originalName.trim();
        name = name.replace('\\', '/');
        if (name.contains("/")) {
            name = name.substring(name.lastIndexOf('/') + 1);
        }
        if (name.isEmpty()) {
            name = "DRAFTLIST-import-" + businessDate + "-" + sequence + ".dat";
        }
        return truncate(name, 200);
    }

    /**
     * 按业务不变量处理`truncate`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param value 待规范化、拼接或编码的输入值。
     * @param maxLength maxlength数值，用于方法中的计数、序号或状态判断。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String truncate(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength);
    }
}
