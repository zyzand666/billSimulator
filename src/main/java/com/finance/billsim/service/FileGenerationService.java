package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.FileArtifactRecord;
import com.finance.billsim.domain.FileDefinitionRecord;
import com.finance.billsim.domain.FileJobRecord;
import com.finance.billsim.domain.FileTransferRecord;
import com.finance.billsim.domain.GeneratedFileContent;
import com.finance.billsim.domain.HistoryPartyInfo;
import com.finance.billsim.domain.HistoryPartyPair;
import com.finance.billsim.persistence.mapper.FileMapper;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/**
 * 日终批量文件生成、重试和下载审计服务。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `FILE_DATE`、`MAX_FILE_BYTES`、`fileMapper`、`properties`、`clock`、`recordTransfer`、`generateCompletionArtifact`、`generateContent`；主要入口包括 `FileGenerationService`、`definitions`、`generateDailySet`、`generate`、`retry`、`hasCompletionMarker`、`transmit`、`download`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class FileGenerationService {
    public static final String MESSAGE_RECONCILIATION = "MESSAGE_RECONCILIATION";
    public static final String COMPLETION_MARKER = "COMPLETION_MARKER";
    private static final DateTimeFormatter FILE_DATE = DateTimeFormatter.BASIC_ISO_DATE;
    private static final int MAX_FILE_BYTES = 20 * 1024 * 1024;

    private final FileMapper fileMapper;
    private final FileSequenceCoordinator sequenceCoordinator;
    private final SimulatorProperties properties;
    private final Clock clock;
    private final MaturityHistoryPartyResolver partyResolver;

    /**
     * 构造 `FileGenerationService` 并保存运行期协作者。
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param fileMapper file持久化接口，用于读取或写入相关表。
     * @param sequenceCoordinator 批量文件序号并发协调器。
     * @param properties properties对象，类型为 `SimulatorProperties`，作为“FileGenerationService”处理的输入。
     * @param clock 统一业务时钟，测试可注入固定时间。
     * @param partyResolver 历史行为参与方解析服务。
     */
    public FileGenerationService(
        FileMapper fileMapper,
        FileSequenceCoordinator sequenceCoordinator,
        SimulatorProperties properties,
        Clock clock,
        MaturityHistoryPartyResolver partyResolver
    ) {
        this.fileMapper = fileMapper;
        this.sequenceCoordinator = sequenceCoordinator;
        this.properties = properties;
        this.clock = clock;
        this.partyResolver = partyResolver;
    }

    /**
     * 按业务不变量处理`definitions`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * @return 返回filedefinition记录结果列表；空集合表示查询成功但无匹配记录。
     */
    public List<FileDefinitionRecord> definitions() {
        return fileMapper.findDefinitions();
    }

    /**
     * 生成`DailySet`所需的业务对象、XML 片段或执行结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param businessDate 业务日期业务日期。
     * @param reason 拒绝、失败或状态恢复原因。
     *
     * @return 返回 `Map<String, Object>` 类型的处理结果。
     */
    public Map<String, Object> generateDailySet(LocalDate businessDate, String reason) {
        return generateDailySet(businessDate, reason, null);
    }

    /**
     * 在日终业务事务内生成或复用文件，并记录运行实际选用的文件。
     *
     * @param businessDate 日终运行的票交所业务日期。
     * @param runId 日终文件运行号。
     * @return 本次运行的可用文件、失败项及完成标记。
     */
    Map<String, Object> generateDayEndSet(LocalDate businessDate, Long runId) {
        return generateDailySet(businessDate, dayEndGenerationReason(runId), runId);
    }

    /**
     * 生成可用于精确匹配历史日终文件的固定原因。
     *
     * @param runId 日终文件运行号。
     * @return 该运行对应的文件生成原因。
     */
    static String dayEndGenerationReason(Long runId) {
        return "日终运行 #" + runId + " 生成批量文件";
    }

    /**
     * 按文件定义逐类处理并核对完成标记条件。
     *
     * <p>实现要点：收集成功任务和失败项，文件全部处理成功后核验完成标记，
     * 有运行号时把可用任务关联到日终运行。
     *
     * @param businessDate 文件的票交所业务日期。
     * @param reason 调用方提供的生成原因。
     * @param runId 日终文件运行号，独立生成时为空。
     * @return 可用文件、失败项及完成标记。
     */
    private Map<String, Object> generateDailySet(
        LocalDate businessDate, String reason, Long runId
    ) {
        if (businessDate == null) {
            throw new BusinessValidationException("FILE_DATE_REQUIRED", "文件业务日期不能为空");
        }
        if (reason == null || reason.trim().isEmpty()) {
            throw new BusinessValidationException("FILE_REASON_REQUIRED", "文件生成原因不能为空");
        }
        List<FileJobRecord> generated = new ArrayList<FileJobRecord>();
        List<Map<String, Object>> errors = new ArrayList<Map<String, Object>>();
        for (FileDefinitionRecord definition : fileMapper.findDefinitions()) {
            if (COMPLETION_MARKER.equals(definition.getFileType())) {
                continue;
            }
            try {
                if ("SETTLED_BILL".equals(definition.getFileType())) {
                    generated.addAll(generateSettledBillFiles(
                        businessDate,
                        "BATCH",
                        reason.trim(),
                        false
                    ));
                } else if ("ACCEPTED_MATURITY_HISTORY".equals(definition.getFileType())) {
                    generated.addAll(findMaturityHistoryFiles(businessDate));
                } else if (isChannelFileType(definition.getFileType())) {
                    generated.addAll(generateChannelFiles(
                        definition.getFileType(),
                        businessDate,
                        "BATCH",
                        reason.trim(),
                        false
                    ));
                } else {
                    generated.add(generate(
                        definition.getFileType(),
                        businessDate,
                        "BATCH",
                        reason.trim(),
                        false
                    ));
                }
            } catch (RuntimeException exception) {
                Map<String, Object> error = new LinkedHashMap<String, Object>();
                error.put("fileType", definition.getFileType());
                error.put("message", exception.getMessage());
                errors.add(error);
            }
        }
        FileJobRecord marker = errors.isEmpty()
            ? generateCompletionMarker(businessDate, reason.trim())
            : null;
        if (runId != null) {
            for (FileJobRecord job : generated) {
                fileMapper.linkDayEndFileJob(runId, job.getId());
            }
            if (marker != null) {
                fileMapper.linkDayEndFileJob(runId, marker.getId());
            }
        }
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("files", generated);
        result.put("errors", errors);
        result.put("completionMarker", marker);
        return result;
    }

    /**
     * 生成生成所需的业务对象、XML 片段或执行结果。
     *
     * <p>实现要点：先校验输入、业务主体、票据状态或权限，失败时停止处理；读取处理所需的票据、报文、业务案例或交易关系；把新建记录写入数据库并保留业务关联；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * @param fileType file类型代码。
     * @param businessDate 业务日期业务日期。
     * @param runMode runmode字符串值，具体格式由对应协议字段约束。
     * @param reason 拒绝、失败或状态恢复原因。
     * @param force 是否force的开关。
     *
     * @return 返回读取、创建或更新后的 `FileJobRecord` 记录。
     */
    /**
     * 按承兑人业务办理渠道生成到期自动提示付款日初文件并登记下发。
     *
     * @param businessDate 业务日期。
     * @param reason 生成原因。
     *
     * @return 生成的文件任务列表。
     */
    public List<FileJobRecord> generateMaturityHistory(
        LocalDate businessDate,
        String reason
    ) {
        List<FileJobRecord> jobs = new ArrayList<FileJobRecord>();
        for (Map<String, Object> channel : fileMapper.findDueAcceptorChannels(businessDate)) {
            String channelCode = value(channel, "channel_code");
            if (channelCode == null || channelCode.trim().isEmpty()) {
                continue;
            }
            FileJobRecord job = generateMaturityHistoryForChannel(
                businessDate,
                channelCode,
                reason
            );
            if (job != null) {
                jobs.add(job);
            }
        }
        return jobs;
    }

    /**
     * 按承兑人业务办理渠道生成到期票据历史行为文件并登记 PUSH 下发。
     */
    private FileJobRecord generateMaturityHistoryForChannel(
        LocalDate businessDate,
        String channelCode,
        String reason
    ) {
        String fileName = "CDTRANSDTL_DATA-" + channelCode + "-"
            + FILE_DATE.format(businessDate) + ".tar";
        FileArtifactRecord existing = fileMapper.findArtifactByFileName(fileName);
        if (existing != null) {
            return fileMapper.findJobById(existing.getFileJobId());
        }
        List<Map<String, Object>> rows =
            fileMapper.findAcceptedMaturityHistoryForChannel(businessDate, channelCode);
        if (rows.isEmpty()) {
            return null;
        }
        FileDefinitionRecord definition = requireDefinition(
            "ACCEPTED_MATURITY_HISTORY"
        );
        GeneratedFileContent generated = encodeAcceptedMaturityHistoryRows(
            rows,
            businessDate,
            channelCode
        );
        validateContent(definition, generated);
        FileJobRecord job = new FileJobRecord();
        job.setFileType(definition.getFileType());
        job.setBusinessDate(businessDate);
        job.setFormatVersion(definition.getFormatVersion());
        job.setRunMode("MATURITY");
        job.setJobStatus("PLANNED");
        job.setGenerationReason(reason + ":" + channelCode);
        int sequenceNo = sequenceCoordinator.allocateAndInsertJob(job);
        fileMapper.updateJob(job.getId(), "GENERATING", null, null);
        try {
            byte[] content = generated.getContent();
            FileArtifactRecord artifact = new FileArtifactRecord();
            artifact.setFileJobId(job.getId());
            artifact.setFileType(definition.getFileType());
            artifact.setFormatVersion(definition.getFormatVersion());
            artifact.setBusinessDate(businessDate);
            artifact.setSequenceNo(sequenceNo);
            artifact.setFileName(fileName);
            artifact.setStorageKind("DATABASE");
            artifact.setContent(content);
            artifact.setContentSha256(BatchFileCodec.sha256(content));
            artifact.setByteSize((long) content.length);
            artifact.setRecordCount(generated.getRecordCount());
            artifact.setTotalAmount(generated.getTotalAmount());
            artifact.setArtifactStatus("AVAILABLE");
            artifact.setGeneratedAt(LocalDateTime.now(clock));
            artifact.setAvailableAt(LocalDateTime.now(clock));
            fileMapper.insertArtifact(artifact);
            fileMapper.updateJob(job.getId(), "AVAILABLE", artifact.getId(), null);
            FileTransferRecord transfer = new FileTransferRecord();
            transfer.setArtifactId(artifact.getId());
            transfer.setTransferType("PUSH");
            transfer.setTargetParticipant(channelCode);
            transfer.setTransferNo(
                sequenceNo <= 1
                    ? "MATURITY-" + FILE_DATE.format(businessDate) + "-" + channelCode
                    : "MATURITY-" + FILE_DATE.format(businessDate) + "-" + channelCode + "-S" + sequenceNo
            );
            transfer.setTransferStatus("SUCCEEDED");
            transfer.setContentSha256(artifact.getContentSha256());
            transfer.setResultMessage("到期自动提示付款日初文件已下发");
            transfer.setTransferredAt(LocalDateTime.now(clock));
            fileMapper.insertTransfer(transfer);
            return fileMapper.findJobById(job.getId());
        } catch (RuntimeException exception) {
            fileMapper.updateJob(
                job.getId(),
                "FAILED",
                null,
                truncate(exception.getMessage(), 2000)
            );
            throw exception;
        }
    }

    /**
     * 按业务办理渠道生成结清票据文件，并登记 PUSH 下发。
     *
     * <p>实现要点：以业务日期当天的结清流水取数，按附录 10-8 的通知范围过滤付款人/收款人
     * 和同渠道对象；每个有通知对象的渠道生成独立 TAR，不再只生成机构 A 的文件。
     *
     * @param businessDate 业务日期。
     * @param runMode 运行模式。
     * @param reason 生成原因。
     * @param force 是否强制重新生成。
     *
     * @return 生成的结清票据文件任务；没有通知对象时返回空列表。
     */
    public List<FileJobRecord> generateSettledBillFiles(
        LocalDate businessDate,
        String runMode,
        String reason,
        boolean force
    ) {
        if (businessDate == null) {
            throw new BusinessValidationException("FILE_DATE_REQUIRED", "文件业务日期不能为空");
        }
        if (reason == null || reason.trim().isEmpty()) {
            throw new BusinessValidationException("FILE_REASON_REQUIRED", "文件生成原因不能为空");
        }
        LocalDateTime start = businessDate.atStartOfDay();
        LocalDateTime end = businessDate.plusDays(1).atStartOfDay();
        List<Map<String, Object>> settlements =
            fileMapper.findSettledBillSettlementData(businessDate, start, end);
        Map<Long, List<Map<String, Object>>> partiesByBillId =
            loadBillNotificationPartiesMap(collectBillIds(settlements));
        Map<String, List<Map<String, Object>>> byChannel =
            new LinkedHashMap<String, List<Map<String, Object>>>();
        Map<String, java.util.Set<String>> seenByChannel =
            new LinkedHashMap<String, java.util.Set<String>>();
        for (Map<String, Object> settlement : settlements) {
            Long billId = asLong(settlement, "bill_id");
            if (billId == null) {
                continue;
            }
            String payerChannel = value(settlement, "payer_channel_code");
            String receiverChannel = value(settlement, "receiver_channel_code");
            boolean discounted = asInt(settlement, "discounted") == 1;
            String rowKey = value(settlement, "package_no") + "|"
                + value(settlement, "range_start_no") + "|"
                + value(settlement, "range_end_no") + "|"
                + value(settlement, "face_amount");
            List<Map<String, Object>> parties = partiesByBillId.get(billId);
            if (parties == null) {
                continue;
            }
            for (Map<String, Object> party : parties) {
                String channel = value(party, "channel_code").trim();
                String role = value(party, "party_role");
                if (channel.isEmpty()
                    || channel.equals(payerChannel)
                    || channel.equals(receiverChannel)) {
                    continue;
                }
                if ("GUARANTEED".equals(role)) {
                    continue;
                }
                if (discounted && isPreDiscountParty(role)) {
                    continue;
                }
                if (discounted && "DISCOUNT_APPLICANT".equals(role)) {
                    continue;
                }
                if (!discounted && role.startsWith("DISCOUNT_")) {
                    continue;
                }
                if ("RECOURSER".equals(role) || "RECOURSEE".equals(role)) {
                    continue;
                }
                java.util.Set<String> seen = seenByChannel.get(channel);
                if (seen == null) {
                    seen = new java.util.HashSet<String>();
                    seenByChannel.put(channel, seen);
                    byChannel.put(channel, new ArrayList<Map<String, Object>>());
                }
                if (seen.add(rowKey)) {
                    byChannel.get(channel).add(settlement);
                }
            }
        }
        List<FileJobRecord> jobs = new ArrayList<FileJobRecord>();
        for (Map.Entry<String, List<Map<String, Object>>> entry : byChannel.entrySet()) {
            jobs.add(createSettledBillFile(
                businessDate,
                entry.getKey(),
                entry.getValue(),
                runMode,
                reason.trim(),
                force
            ));
        }
        return jobs;
    }

    /**
     * 生成指定渠道的结清票据 TAR 文件。
     *
     * @param businessDate 业务日期。
     * @param channelCode 业务办理渠道代码。
     * @param rows 该渠道需要通知的结清票据行。
     * @param runMode 运行模式。
     * @param reason 生成原因。
     * @param force 是否强制重新生成。
     *
     * @return 文件任务。
     */
    /**
     * 判断文件类型是否按业务办理渠道分别生成。
     *
     * <p>实现要点：报文对账、清算结算明细、提示付款拒付和批量清算预测四类文件按渠道拆分；
     * 结清票据和承兑到期历史行为文件走各自的历史入口，不在本方法范围内。
     *
     * @param fileType 文件类型。
     *
     * @return 需要按渠道生成时返回 true。
     */
    private boolean isChannelFileType(String fileType) {
        return MESSAGE_RECONCILIATION.equals(fileType)
            || "CLEARING_SETTLEMENT_DETAIL".equals(fileType)
            || "PROMPT_PAYMENT_UNPAID".equals(fileType)
            || "BATCH_CLEARING_PREDICTION".equals(fileType);
    }

    /**
     * 判断渠道代码是否是需要生成文件的业务办理渠道。
     *
     * <p>实现要点：空值和票交所自身渠道不生成渠道文件，其余渠道代码原样使用。
     *
     * @param channelCode 渠道代码。
     *
     * @return 是有效业务办理渠道时返回 true。
     */
    private boolean isChannelCode(String channelCode) {
        return channelCode != null
            && !channelCode.trim().isEmpty()
            && !properties.getExchangeChannelCode().equals(channelCode.trim());
    }

    /**
     * 按业务办理渠道生成指定类型的文件任务集合。
     *
     * <p>实现要点：先按渠道聚合数据，再逐渠道生成独立文件；业务日期没有任何渠道数据时，
     * 仍为配置的机构 A 生成一份空文件，保证六类必备文件和完成标记可核验。
     *
     * @param fileType 文件类型。
     * @param businessDate 业务日期。
     * @param runMode 运行模式。
     * @param reason 生成原因。
     * @param force 是否强制重新生成。
     *
     * @return 生成的渠道文件任务列表。
     */
    private List<FileJobRecord> generateChannelFiles(
        String fileType,
        LocalDate businessDate,
        String runMode,
        String reason,
        boolean force
    ) {
        Map<String, GeneratedFileContent> contents;
        if (MESSAGE_RECONCILIATION.equals(fileType)) {
            contents = buildMessageReconciliationContents(businessDate);
        } else if ("CLEARING_SETTLEMENT_DETAIL".equals(fileType)) {
            contents = buildClearingSettlementContents(businessDate);
        } else if ("PROMPT_PAYMENT_UNPAID".equals(fileType)) {
            contents = buildPromptPaymentUnpaidContents(businessDate);
        } else if ("BATCH_CLEARING_PREDICTION".equals(fileType)) {
            contents = buildBatchClearingPredictionContents(businessDate);
        } else {
            throw new BusinessValidationException(
                "FILE_TYPE_NOT_CHANNEL_ROUTED",
                "该文件类型不按渠道生成：" + fileType
            );
        }
        if (contents.isEmpty()) {
            String placeholderChannel = properties.getParticipantA().getChannelCode();
            contents.put(
                placeholderChannel,
                emptyChannelContent(fileType, businessDate, placeholderChannel)
            );
        }
        return createChannelFiles(
            fileType,
            businessDate,
            contents,
            runMode,
            reason,
            force
        );
    }

    /**
     * 构造无渠道数据时的空文件内容。
     *
     * <p>实现要点：按文件类型选择对应编码器并传入空行集合，文件名和字段仍使用占位渠道，
     * 不使用机构 A 的业务数据。
     *
     * @param fileType 文件类型。
     * @param businessDate 业务日期。
     * @param channelCode 占位渠道代码。
     *
     * @return 空文件内容。
     */
    private GeneratedFileContent emptyChannelContent(
        String fileType,
        LocalDate businessDate,
        String channelCode
    ) {
        if (MESSAGE_RECONCILIATION.equals(fileType)) {
            return encodeMessageReconciliation(
                channelCode,
                businessDate,
                Collections.<Map<String, Object>>emptyList()
            );
        }
        if ("PROMPT_PAYMENT_UNPAID".equals(fileType)) {
            return encodePromptPaymentUnpaid(
                channelCode,
                businessDate,
                Collections.<Map<String, Object>>emptyList()
            );
        }
        return BatchFileCodec.encodeRows(
            Collections.<List<String>>emptyList(),
            BigDecimal.ZERO
        );
    }

    /**
     * 逐渠道生成文件任务。
     *
     * @param fileType 文件类型。
     * @param businessDate 业务日期。
     * @param contents 渠道到文件内容的映射。
     * @param runMode 运行模式。
     * @param reason 生成原因。
     * @param force 是否强制重新生成。
     *
     * @return 文件任务列表。
     */
    private List<FileJobRecord> createChannelFiles(
        String fileType,
        LocalDate businessDate,
        Map<String, GeneratedFileContent> contents,
        String runMode,
        String reason,
        boolean force
    ) {
        FileDefinitionRecord definition = requireDefinition(fileType);
        List<FileJobRecord> jobs = new ArrayList<FileJobRecord>();
        for (Map.Entry<String, GeneratedFileContent> entry : contents.entrySet()) {
            jobs.add(createChannelFile(
                definition,
                businessDate,
                entry.getKey(),
                entry.getValue(),
                runMode,
                reason,
                force,
                false
            ));
        }
        return jobs;
    }

    /**
     * 生成单个渠道的文件任务和产物，可选登记 PUSH 下发。
     *
     * <p>实现要点：非强制模式按"类型+业务日期+渠道"查找已有可用产物并复用；
     * 需要下发时登记一条成功 PUSH 传输记录，目标参与者为该渠道。
     *
     * @param definition 文件定义。
     * @param businessDate 业务日期。
     * @param channelCode 业务办理渠道代码。
     * @param generated 已编码的文件内容。
     * @param runMode 运行模式。
     * @param reason 生成原因。
     * @param force 是否强制重新生成。
     * @param push 是否登记 PUSH 下发。
     *
     * @return 文件任务。
     */
    private FileJobRecord createChannelFile(
        FileDefinitionRecord definition,
        LocalDate businessDate,
        String channelCode,
        GeneratedFileContent generated,
        String runMode,
        String reason,
        boolean force,
        boolean push
    ) {
        String pattern = "%-" + channelCode + "-" + FILE_DATE.format(businessDate) + "%";
        if (!force) {
            FileArtifactRecord existing = fileMapper.findArtifactByChannel(
                definition.getFileType(),
                businessDate,
                pattern
            );
            if (existing != null) {
                return fileMapper.findJobById(existing.getFileJobId());
            }
        }
        validateContent(definition, generated);
        FileJobRecord job = new FileJobRecord();
        job.setFileType(definition.getFileType());
        job.setBusinessDate(businessDate);
        job.setFormatVersion(definition.getFormatVersion());
        job.setRunMode(runMode);
        job.setJobStatus("PLANNED");
        job.setGenerationReason(reason + ":" + channelCode);
        int sequenceNo = sequenceCoordinator.allocateAndInsertJob(job);
        String fileName = channelFileName(
            definition,
            businessDate,
            channelCode,
            sequenceNo
        );
        fileMapper.updateJob(job.getId(), "GENERATING", null, null);
        try {
            byte[] content = generated.getContent();
            FileArtifactRecord artifact = new FileArtifactRecord();
            artifact.setFileJobId(job.getId());
            artifact.setFileType(definition.getFileType());
            artifact.setFormatVersion(definition.getFormatVersion());
            artifact.setBusinessDate(businessDate);
            artifact.setSequenceNo(sequenceNo);
            artifact.setFileName(fileName);
            artifact.setStorageKind("DATABASE");
            artifact.setContent(content);
            artifact.setContentSha256(BatchFileCodec.sha256(content));
            artifact.setByteSize((long) content.length);
            artifact.setRecordCount(generated.getRecordCount());
            artifact.setTotalAmount(generated.getTotalAmount());
            artifact.setArtifactStatus("AVAILABLE");
            artifact.setGeneratedAt(LocalDateTime.now(clock));
            artifact.setAvailableAt(LocalDateTime.now(clock));
            fileMapper.insertArtifact(artifact);
            fileMapper.updateJob(job.getId(), "AVAILABLE", artifact.getId(), null);
            if (push) {
                FileTransferRecord transfer = new FileTransferRecord();
                transfer.setArtifactId(artifact.getId());
                transfer.setTransferType("PUSH");
                transfer.setTargetParticipant(channelCode);
                transfer.setTransferNo(
                    pushTransferNo(businessDate, channelCode, sequenceNo)
                );
                transfer.setTransferStatus("SUCCEEDED");
                transfer.setContentSha256(artifact.getContentSha256());
                transfer.setResultMessage("日终文件已下发");
                transfer.setTransferredAt(LocalDateTime.now(clock));
                fileMapper.insertTransfer(transfer);
            }
            return fileMapper.findJobById(job.getId());
        } catch (RuntimeException exception) {
            fileMapper.updateJob(
                job.getId(),
                "FAILED",
                null,
                truncate(exception.getMessage(), 2000)
            );
            throw exception;
        }
    }

    /**
     * 构造渠道文件的下发传输编号。
     *
     * @param businessDate 业务日期。
     * @param channelCode 业务办理渠道代码。
     * @param sequenceNo 文件序号。
     *
     * @return 唯一传输编号。
     */
    private String pushTransferNo(
        LocalDate businessDate,
        String channelCode,
        int sequenceNo
    ) {
        return "DAYEND-" + FILE_DATE.format(businessDate) + "-"
            + channelCode + "-" + sequenceNo;
    }

    /**
     * 生成指定渠道的结清票据 TAR 文件，并登记 PUSH 下发。
     *
     * @param businessDate 业务日期。
     * @param channelCode 业务办理渠道代码。
     * @param rows 该渠道需要通知的结清票据行。
     * @param runMode 运行模式。
     * @param reason 生成原因。
     * @param force 是否强制重新生成。
     *
     * @return 文件任务。
     */
    private FileJobRecord createSettledBillFile(
        LocalDate businessDate,
        String channelCode,
        List<Map<String, Object>> rows,
        String runMode,
        String reason,
        boolean force
    ) {
        FileDefinitionRecord definition = requireDefinition("SETTLED_BILL");
        if (!force) {
            String pattern = "%-" + channelCode + "-" + FILE_DATE.format(businessDate) + "%";
            FileArtifactRecord existing = fileMapper.findArtifactByChannel(
                definition.getFileType(),
                businessDate,
                pattern
            );
            if (existing != null) {
                return fileMapper.findJobById(existing.getFileJobId());
            }
        }
        return createChannelFile(
            definition,
            businessDate,
            channelCode,
            encodeSettledBillRows(rows, businessDate, channelCode),
            runMode,
            reason,
            force,
            true
        );
    }

    /**
     * 判断参与方角色是否属于贴现前企业。
     *
     * @param role 附录 10-8 通知参与方角色。
     *
     * @return 出票人、背书人、被背书人返回 true。
     */
    private boolean isPreDiscountParty(String role) {
        return "DRAWER".equals(role)
            || "ENDORSER".equals(role)
            || "ENDORSEE".equals(role);
    }

    /**
     * 查找业务日期当天应有但已由日初批处理生成的到期历史行为文件。
     *
     * <p>实现要点：日终不补生成 10-7 文件；按到期承兑渠道逐一核对文件是否存在，
     * 缺失时抛出可定位到渠道的业务异常，阻止完成标记。
     *
     * @param businessDate 业务日期。
     *
     * @return 已存在的渠道文件任务。
     */
    private List<FileJobRecord> findMaturityHistoryFiles(LocalDate businessDate) {
        List<Map<String, Object>> channels =
            fileMapper.findDueAcceptorChannels(businessDate);
        List<FileJobRecord> jobs = new ArrayList<FileJobRecord>();
        List<String> missing = new ArrayList<String>();
        for (Map<String, Object> channel : channels) {
            String channelCode = value(channel, "channel_code");
            if (channelCode == null || channelCode.trim().isEmpty()) {
                continue;
            }
            String fileName = "CDTRANSDTL_DATA-" + channelCode + "-"
                + FILE_DATE.format(businessDate) + ".tar";
            FileArtifactRecord artifact = fileMapper.findArtifactByFileName(fileName);
            if (artifact == null) {
                missing.add(channelCode);
            } else {
                jobs.add(fileMapper.findJobById(artifact.getFileJobId()));
            }
        }
        if (!missing.isEmpty()) {
            throw new BusinessValidationException(
                "MATURITY_FILE_NOT_READY",
                "日初承兑到期票据历史行为文件未生成，缺少渠道：" + missing
            );
        }
        return jobs;
    }

    /**
     * 判断文件在无数据时是否允许缺失。
     *
     * @param fileType 文件类型。
     *
     * @return 结清票据文件和到期历史行为文件返回 true。
     */
    private boolean isOptionalWhenEmpty(String fileType) {
        return "SETTLED_BILL".equals(fileType)
            || "ACCEPTED_MATURITY_HISTORY".equals(fileType);
    }

    /**
     * 判断业务日期当天所有到期承兑渠道是否都已有日初文件。
     *
     * @param businessDate 业务日期。
     *
     * @return 无到期渠道或所有渠道文件均存在时返回 true。
     */
    private boolean hasMaturityHistoryFiles(LocalDate businessDate) {
        for (Map<String, Object> channel : fileMapper.findDueAcceptorChannels(businessDate)) {
            String channelCode = value(channel, "channel_code");
            if (channelCode == null || channelCode.trim().isEmpty()) {
                continue;
            }
            String fileName = "CDTRANSDTL_DATA-" + channelCode + "-"
                + FILE_DATE.format(businessDate) + ".tar";
            if (fileMapper.findArtifactByFileName(fileName) == null) {
                return false;
            }
        }
        return true;
    }

    /**
     * 生成指定类型的文件任务。
     *
     * <p>实现要点：结清票据和到期历史行为文件属于多渠道路由类型，分别委托
     * `generateSettledBillFiles` 和 `generateMaturityHistory`；其他类型按单文件生成，
     * 非强制模式优先复用业务日期已存在的可用产物。
     *
     * @param fileType 文件类型。
     * @param businessDate 业务日期。
     * @param runMode 运行模式。
     * @param reason 生成原因。
     * @param force 是否强制生成新版本。
     *
     * @return 生成的第一个文件任务；多渠道路由时返回第一个渠道任务。
     */
    public FileJobRecord generate(
        String fileType,
        LocalDate businessDate,
        String runMode,
        String reason,
        boolean force
    ) {
        if ("SETTLED_BILL".equals(fileType)) {
            List<FileJobRecord> jobs = generateSettledBillFiles(
                businessDate,
                runMode,
                reason,
                force
            );
            if (jobs.isEmpty()) {
                throw new BusinessValidationException(
                    "FILE_NO_SETTLEMENT_NOTICE",
                    "业务日期 " + businessDate + " 没有需要通知的结清票据渠道"
                );
            }
            return jobs.get(0);
        }
        if ("ACCEPTED_MATURITY_HISTORY".equals(fileType)) {
            List<FileJobRecord> jobs = generateMaturityHistory(businessDate, reason);
            if (jobs.isEmpty()) {
                throw new BusinessValidationException(
                    "FILE_NO_MATURITY_CHANNEL",
                    "业务日期 " + businessDate + " 没有到期承兑渠道"
                );
            }
            return jobs.get(0);
        }
        if (isChannelFileType(fileType)) {
            List<FileJobRecord> jobs = generateChannelFiles(
                fileType,
                businessDate,
                runMode,
                reason,
                force
            );
            if (jobs.isEmpty()) {
                throw new BusinessValidationException(
                    "FILE_NO_CHANNEL_DATA",
                    "业务日期 " + businessDate + " 没有可生成 "
                        + fileType + " 的业务办理渠道"
                );
            }
            return jobs.get(0);
        }
        FileDefinitionRecord definition = requireDefinition(fileType);
        if (!force) {
            FileArtifactRecord existing = fileMapper.findAvailableArtifact(
                definition.getFileType(),
                businessDate
            );
            if (existing != null) {
                return fileMapper.findJobById(existing.getFileJobId());
            }
        }
        FileJobRecord job = new FileJobRecord();
        job.setFileType(definition.getFileType());
        job.setBusinessDate(businessDate);
        job.setFormatVersion(definition.getFormatVersion());
        job.setRunMode(runMode);
        job.setJobStatus("PLANNED");
        job.setGenerationReason(reason);
        int sequenceNo = sequenceCoordinator.allocateAndInsertJob(job);
        fileMapper.updateJob(job.getId(), "GENERATING", null, null);
        try {
            GeneratedFileContent generated = generateContent(definition, businessDate);
            validateContent(definition, generated);
            byte[] content = generated.getContent();
            String fileName = channelFileName(
                definition,
                businessDate,
                properties.getParticipantA().getChannelCode(),
                sequenceNo
            );
            FileArtifactRecord artifact = new FileArtifactRecord();
            artifact.setFileJobId(job.getId());
            artifact.setFileType(definition.getFileType());
            artifact.setFormatVersion(definition.getFormatVersion());
            artifact.setBusinessDate(businessDate);
            artifact.setSequenceNo(sequenceNo);
            artifact.setFileName(fileName);
            artifact.setStorageKind("DATABASE");
            artifact.setContent(content);
            artifact.setContentSha256(BatchFileCodec.sha256(content));
            artifact.setByteSize((long) content.length);
            artifact.setRecordCount(generated.getRecordCount());
            artifact.setTotalAmount(generated.getTotalAmount());
            artifact.setArtifactStatus("AVAILABLE");
            artifact.setGeneratedAt(LocalDateTime.now(clock));
            artifact.setAvailableAt(LocalDateTime.now(clock));
            fileMapper.insertArtifact(artifact);
            fileMapper.updateJob(
                job.getId(),
                "AVAILABLE",
                artifact.getId(),
                null
            );
            return fileMapper.findJobById(job.getId());
        } catch (RuntimeException exception) {
            fileMapper.updateJob(
                job.getId(),
                "FAILED",
                null,
                truncate(exception.getMessage(), 2000)
            );
            throw exception;
        }
    }

    /**
     * 按业务不变量处理`retry`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param jobId job业务标识。
     * @param reason 拒绝、失败或状态恢复原因。
     *
     * @return 返回读取、创建或更新后的 `FileJobRecord` 记录。
     */
    public FileJobRecord retry(Long jobId, String reason) {
        FileJobRecord original = fileMapper.findJobById(jobId);
        if (original == null) {
            throw new BusinessValidationException("FILE_JOB_NOT_FOUND", "文件任务不存在");
        }
        return generate(
            original.getFileType(),
            original.getBusinessDate(),
            "RETRY",
            reason,
            true
        );
    }

    /**
     * 判断`hasCompletionMarker`条件并返回布尔结论，不修改任何业务状态。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * @param businessDate 业务日期业务日期。
     *
     * @return 条件成立或目标命中时返回 `true`，否则返回 `false`。
     */
    public boolean hasCompletionMarker(LocalDate businessDate) {
        return businessDate != null
            && fileMapper.findAvailableArtifact(
                COMPLETION_MARKER,
                businessDate
            ) != null;
    }

    /**
     * 按业务不变量处理`transmit`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：检查关键分支；约束不满足时直接抛出带错误码的异常；读取处理所需的票据、报文、业务案例或交易关系。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param jobId job业务标识。
     * @param targetParticipant target参与者字符串值，具体格式由对应协议字段约束。
     * @param transferType 转让类型代码。
     * @param reason 拒绝、失败或状态恢复原因。
     * @param simulateFailure 是否mulate失败的开关。
     *
     * @return 返回读取、创建或更新后的 `FileTransferRecord` 记录。
     */
    public synchronized FileTransferRecord transmit(
        Long jobId,
        String targetParticipant,
        String transferType,
        String reason,
        boolean simulateFailure
    ) {
        String type = transferType == null
            ? ""
            : transferType.trim().toUpperCase();
        if (!"PUSH".equals(type) && !"RETRY".equals(type)) {
            throw new BusinessValidationException(
                "FILE_TRANSFER_TYPE_INVALID",
                "文件传输类型只支持 PUSH 或 RETRY"
            );
        }
        String target = targetParticipant == null
            ? ""
            : targetParticipant.trim();
        if (target.isEmpty() || target.length() > 32) {
            throw new BusinessValidationException(
                "FILE_TARGET_REQUIRED",
                "接收机构不能为空且长度不能超过 32"
            );
        }
        if (reason == null || reason.trim().isEmpty()) {
            throw new BusinessValidationException(
                "FILE_TRANSFER_REASON_REQUIRED",
                "推送或重传原因不能为空"
            );
        }
        FileJobRecord job = fileMapper.findJobById(jobId);
        if (job == null || job.getArtifactId() == null) {
            throw new BusinessValidationException(
                "FILE_NOT_AVAILABLE",
                "文件尚不可推送"
            );
        }
        FileArtifactRecord artifact =
            fileMapper.findArtifactById(job.getArtifactId());
        if (artifact == null || !"AVAILABLE".equals(artifact.getArtifactStatus())) {
            throw new BusinessValidationException(
                "FILE_NOT_AVAILABLE",
                "文件尚不可推送"
            );
        }
        if (!"DATABASE".equals(artifact.getStorageKind())) {
            throw new BusinessValidationException(
                "FILE_TRANSFER_DIRECTION_INVALID",
                "外部接收文件不能通过本系统重新推送给交易对手"
            );
        }
        if (!artifact.getContentSha256().equals(
            BatchFileCodec.sha256(artifact.getContent())
        )) {
            String message = "文件摘要复核失败，拒绝传输：" + artifact.getFileName();
            recordTransfer(
                artifact,
                type,
                target,
                "FAILED",
                message
            );
            throw new BusinessValidationException(
                "FILE_DIGEST_MISMATCH",
                message
            );
        }
        if ("PUSH".equals(type)
            && fileMapper.countSuccessfulTransfers(
                artifact.getId(),
                "PUSH"
            ) > 0) {
            String message = "文件已成功推送，请使用重传入口：" + artifact.getFileName();
            recordTransfer(artifact, type, target, "REJECTED", message);
            throw new BusinessValidationException(
                "FILE_ALREADY_PUSHED",
                message
            );
        }
        if ("RETRY".equals(type)
            && fileMapper.countTransfers(artifact.getId()) == 0) {
            String message = "文件尚无前序传输，不能直接重传：" + artifact.getFileName();
            recordTransfer(artifact, type, target, "REJECTED", message);
            throw new BusinessValidationException(
                "FILE_RETRY_WITHOUT_TRANSFER",
                message
            );
        }
        if (simulateFailure) {
            return recordTransfer(
                artifact,
                type,
                target,
                "FAILED",
                reason.trim() + "；模拟传输失败"
            );
        }
        return recordTransfer(
            artifact,
            type,
            target,
            "SUCCEEDED",
            reason.trim() + "；传输成功"
        );
    }

    /**
     * 按业务不变量处理`download`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系；把新建记录写入数据库并保留业务关联。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param jobId job业务标识。
     * @param targetParticipant target参与者字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回读取、创建或更新后的 `FileArtifactRecord` 记录。
     */
    public FileArtifactRecord download(Long jobId, String targetParticipant) {
        FileJobRecord job = fileMapper.findJobById(jobId);
        if (job == null || job.getArtifactId() == null) {
            throw new BusinessValidationException("FILE_NOT_AVAILABLE", "文件尚不可下载");
        }
        FileArtifactRecord artifact = fileMapper.findArtifactById(job.getArtifactId());
        if (artifact == null || !"AVAILABLE".equals(artifact.getArtifactStatus())) {
            throw new BusinessValidationException("FILE_NOT_AVAILABLE", "文件尚不可下载");
        }
        String target = targetParticipant == null ? "" : targetParticipant.trim();
        if (target.isEmpty() || "PARTICIPANT_A".equals(target)) {
            // 下载方默认取文件自身的业务办理渠道，兼容历史前端未传接收方的调用。
            target = channelFromFileName(artifact.getFileName());
        }
        if (target == null || target.isEmpty()) {
            target = "EXTERNAL";
        }
        FileTransferRecord transfer = new FileTransferRecord();
        transfer.setArtifactId(artifact.getId());
        transfer.setTransferType("DOWNLOAD");
        transfer.setTargetParticipant(target);
        transfer.setTransferNo(
            "DOWNLOAD-" + artifact.getId() + "-" + BatchFileCodec.randomTransferToken()
        );
        transfer.setTransferStatus("SUCCEEDED");
        transfer.setContentSha256(artifact.getContentSha256());
        transfer.setResultMessage("文件下载已返回调用方");
        transfer.setTransferredAt(LocalDateTime.now(clock));
        fileMapper.insertTransfer(transfer);
        return artifact;
    }

    /**
     * 按业务不变量处理`recordTransfer`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：把新建记录写入数据库并保留业务关联。
     *
     * @param artifact artifact对象，类型为 `FileArtifactRecord`，作为“recordTransfer”处理的输入。
     * @param transferType 转让类型代码。
     * @param targetParticipant target参与者字符串值，具体格式由对应协议字段约束。
     * @param status 需要写入或查询的业务状态。
     * @param message 待处理或解析的报文对象。
     *
     * @return 返回读取、创建或更新后的 `FileTransferRecord` 记录。
     */
    private FileTransferRecord recordTransfer(
        FileArtifactRecord artifact,
        String transferType,
        String targetParticipant,
        String status,
        String message
    ) {
        FileTransferRecord transfer = new FileTransferRecord();
        transfer.setArtifactId(artifact.getId());
        transfer.setTransferType(transferType);
        transfer.setTargetParticipant(targetParticipant);
        transfer.setTransferNo(
            transferType + "-" + artifact.getId() + "-"
                + BatchFileCodec.randomTransferToken()
        );
        transfer.setTransferStatus(status);
        transfer.setContentSha256(artifact.getContentSha256());
        transfer.setResultMessage(truncate(message, 1000));
        transfer.setTransferredAt(LocalDateTime.now(clock));
        fileMapper.insertTransfer(transfer);
        return transfer;
    }

    /**
     * 生成`CompletionMarker`所需的业务对象、XML 片段或执行结果。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * @param businessDate 业务日期业务日期。
     * @param reason 拒绝、失败或状态恢复原因。
     *
     * @return 返回读取、创建或更新后的 `FileJobRecord` 记录。
     */
    public FileJobRecord generateCompletionMarker(LocalDate businessDate, String reason) {
        for (FileDefinitionRecord definition : fileMapper.findDefinitions()) {
            if (COMPLETION_MARKER.equals(definition.getFileType())) {
                continue;
            }
            if ("ACCEPTED_MATURITY_HISTORY".equals(definition.getFileType())
                && !hasMaturityHistoryFiles(businessDate)) {
                return null;
            }
            if (definition.getRequiredFlag() != null
                && definition.getRequiredFlag() == 1
                && fileMapper.findAvailableArtifact(
                    definition.getFileType(),
                    businessDate
                ) == null) {
                if (isOptionalWhenEmpty(definition.getFileType())) {
                    continue;
                }
                return null;
            }
        }
        return generateCompletionArtifact(businessDate, reason);
    }

    /**
     * 生成`CompletionArtifact`所需的业务对象、XML 片段或执行结果。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系；按 0.01 元标准金额和包含端点的子票区间规则处理金融数值；把新建记录写入数据库并保留业务关联；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * @param businessDate 业务日期业务日期。
     * @param reason 拒绝、失败或状态恢复原因。
     *
     * @return 返回读取、创建或更新后的 `FileJobRecord` 记录。
     */
    private FileJobRecord generateCompletionArtifact(
        LocalDate businessDate,
        String reason
    ) {
        FileDefinitionRecord definition = requireDefinition(COMPLETION_MARKER);
        FileArtifactRecord existing = fileMapper.findAvailableArtifact(
            COMPLETION_MARKER,
            businessDate
        );
        if (existing != null) {
            return fileMapper.findJobById(existing.getFileJobId());
        }
        FileJobRecord job = new FileJobRecord();
        job.setFileType(COMPLETION_MARKER);
        job.setBusinessDate(businessDate);
        job.setFormatVersion(definition.getFormatVersion());
        job.setRunMode("AUTO");
        job.setJobStatus("PLANNED");
        job.setGenerationReason(reason);
        int sequenceNo = sequenceCoordinator.allocateAndInsertJob(job);
        byte[] content = new byte[0];
        FileArtifactRecord artifact = new FileArtifactRecord();
        artifact.setFileJobId(job.getId());
        artifact.setFileType(COMPLETION_MARKER);
        artifact.setFormatVersion(definition.getFormatVersion());
        artifact.setBusinessDate(businessDate);
        artifact.setSequenceNo(sequenceNo);
        artifact.setFileName(FILE_DATE.format(businessDate) + "_SUC.chk");
        artifact.setStorageKind("DATABASE");
        artifact.setContent(content);
        artifact.setContentSha256(BatchFileCodec.sha256(content));
        artifact.setByteSize(0L);
        artifact.setRecordCount(0);
        artifact.setTotalAmount(BigDecimal.ZERO);
        artifact.setArtifactStatus("AVAILABLE");
        artifact.setGeneratedAt(LocalDateTime.now(clock));
        artifact.setAvailableAt(LocalDateTime.now(clock));
        fileMapper.insertArtifact(artifact);
        fileMapper.updateJob(job.getId(), "AVAILABLE", artifact.getId(), null);
        return fileMapper.findJobById(job.getId());
    }

    /**
     * 生成`Content`所需的业务对象、XML 片段或执行结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param definition definition对象，类型为 `FileDefinitionRecord`，作为“generateContent”处理的输入。
     * @param businessDate 业务日期业务日期。
     *
     * @return 返回 `GeneratedFileContent` 类型的处理结果。
     */
    private GeneratedFileContent generateContent(
        FileDefinitionRecord definition,
        LocalDate businessDate
    ) {
        if (MESSAGE_RECONCILIATION.equals(definition.getFileType())
            || "CLEARING_SETTLEMENT_DETAIL".equals(definition.getFileType())
            || "PROMPT_PAYMENT_UNPAID".equals(definition.getFileType())
            || "BATCH_CLEARING_PREDICTION".equals(definition.getFileType())) {
            throw new BusinessValidationException(
                "FILE_TYPE_MULTI_CHANNEL",
                "该文件类型必须按业务办理渠道分别生成：" + definition.getFileType()
            );
        }
        if ("SETTLED_BILL".equals(definition.getFileType())) {
            throw new BusinessValidationException(
                "FILE_TYPE_MULTI_CHANNEL",
                "结清票据文件必须按业务办理渠道生成"
            );
        }
        if ("ACCEPTED_MATURITY_HISTORY".equals(definition.getFileType())) {
            throw new BusinessValidationException(
                "FILE_TYPE_MULTI_CHANNEL",
                "承兑到期票据历史行为文件必须按承兑渠道在日初生成"
            );
        }
        throw new BusinessValidationException(
            "FILE_TYPE_NOT_IMPLEMENTED",
            "当前切片尚未实现文件类型：" + definition.getFileType()
        );
    }

    /**
     * 按报文实际所属业务办理渠道分组构造报文对账文件内容。
     *
     * <p>实现要点：上行报文取发送渠道，下行报文取接收渠道；票交所自身和无法解析渠道的行不生成文件。
     * 每个渠道一份 DRAFTLIST，每条记录的业务办理渠道代码使用该渠道，供附录 10-1 分渠道对账。
     *
     * @param businessDate 业务日期。
     *
     * @return 渠道代码到文件内容的映射，按渠道升序。
     */
    private Map<String, GeneratedFileContent> buildMessageReconciliationContents(
        LocalDate businessDate
    ) {
        LocalDateTime start = businessDate.atStartOfDay();
        LocalDateTime end = businessDate.plusDays(1).atStartOfDay();
        Map<String, List<Map<String, Object>>> byChannel =
            new TreeMap<String, List<Map<String, Object>>>();
        for (Map<String, Object> row : fileMapper.findMessageReconciliationData(start, end)) {
            String channel = value(row, "channel_code").trim();
            if (!isChannelCode(channel)) {
                continue;
            }
            List<Map<String, Object>> rows = byChannel.get(channel);
            if (rows == null) {
                rows = new ArrayList<Map<String, Object>>();
                byChannel.put(channel, rows);
            }
            rows.add(row);
        }
        Map<String, GeneratedFileContent> contents =
            new LinkedHashMap<String, GeneratedFileContent>();
        for (Map.Entry<String, List<Map<String, Object>>> entry : byChannel.entrySet()) {
            contents.put(
                entry.getKey(),
                encodeMessageReconciliation(entry.getKey(), businessDate, entry.getValue())
            );
        }
        return contents;
    }

    /**
     * 把指定渠道的报文对账行按附录 10-1 编码为分号分隔文本。
     *
     * @param channelCode 业务办理渠道代码。
     * @param businessDate 业务日期。
     * @param rows 该渠道的报文行。
     *
     * @return 文件正文和记录数。
     */
    private GeneratedFileContent encodeMessageReconciliation(
        String channelCode,
        LocalDate businessDate,
        List<Map<String, Object>> rows
    ) {
        List<List<String>> fields = new ArrayList<List<String>>();
        for (Map<String, Object> row : rows) {
            String direction = value(row, "direction");
            fields.add(Arrays.asList(
                channelCode,
                businessDate.toString(),
                "U".equals(direction) ? "2" : "1",
                value(row, "message_code"),
                value(row, "message_id"),
                BatchFileCodec.formatMessageTime(asDateTime(row, "message_created_at"))
            ));
        }
        return BatchFileCodec.encodeRows(fields);
    }

    /**
     * 按业务办理渠道分组构造清算结算明细对账文件内容。
     *
     * <p>实现要点：清算请求按付款方渠道和收款方渠道各生成一行，收付款方向以该渠道自身视角判定；
     * 同一渠道内部清算只生成付款方视角一行。每个渠道一份 CDCS_STL_DETAIL_DATA 文件。
     *
     * @param businessDate 业务日期。
     *
     * @return 渠道代码到文件内容的映射，按渠道升序。
     */
    private Map<String, GeneratedFileContent> buildClearingSettlementContents(
        LocalDate businessDate
    ) {
        LocalDateTime start = businessDate.atStartOfDay();
        LocalDateTime end = businessDate.plusDays(1).atStartOfDay();
        Map<String, List<List<String>>> fieldsByChannel =
            new TreeMap<String, List<List<String>>>();
        Map<String, BigDecimal> totals = new LinkedHashMap<String, BigDecimal>();
        for (Map<String, Object> row : fileMapper.findClearingSettlementData(start, end)) {
            String debtorChannel = value(row, "debtor_channel_code").trim();
            String creditorChannel = value(row, "creditor_channel_code").trim();
            BigDecimal amount = decimal(row, "settlement_amount");
            List<String> channels = new ArrayList<String>();
            List<String> flags = new ArrayList<String>();
            if (isChannelCode(debtorChannel)) {
                channels.add(debtorChannel);
                flags.add("PR01");
            }
            if (isChannelCode(creditorChannel) && !creditorChannel.equals(debtorChannel)) {
                channels.add(creditorChannel);
                flags.add("PR00");
            }
            for (int index = 0; index < channels.size(); index++) {
                String channel = channels.get(index);
                List<List<String>> fields = fieldsByChannel.get(channel);
                if (fields == null) {
                    fields = new ArrayList<List<String>>();
                    fieldsByChannel.put(channel, fields);
                    totals.put(channel, BigDecimal.ZERO);
                }
                fields.add(Arrays.asList(
                    value(row, "delivery_order_no"),
                    value(row, "settlement_type"),
                    value(row, "settlement_mode"),
                    value(row, "clearing_type"),
                    BatchFileCodec.amount(amount),
                    flags.get(index),
                    value(row, "stl_result")
                ));
                totals.put(channel, totals.get(channel).add(amount));
            }
        }
        Map<String, GeneratedFileContent> contents =
            new LinkedHashMap<String, GeneratedFileContent>();
        for (Map.Entry<String, List<List<String>>> entry : fieldsByChannel.entrySet()) {
            contents.put(
                entry.getKey(),
                BatchFileCodec.encodeRows(entry.getValue(), totals.get(entry.getKey()))
            );
        }
        return contents;
    }

    /**
     * 把指定渠道的结清票据行编码为 TAR 文件。
     *
     * <p>实现要点：按附录 10-8 的 4 字段顺序组装，内层文件名使用
     * `SETTLE_CD_DATA-渠道-YYYYMMDD_0_1_1.dat`。
     *
     * @param rows 该渠道需要通知的结清票据行。
     * @param businessDate 业务日期。
     * @param channelCode 业务办理渠道代码。
     *
     * @return 文件正文、记录数和总金额。
     */
    private GeneratedFileContent encodeSettledBillRows(
        List<Map<String, Object>> rows,
        LocalDate businessDate,
        String channelCode
    ) {
        List<List<String>> fields = new ArrayList<List<String>>();
        BigDecimal total = BigDecimal.ZERO;
        for (Map<String, Object> row : rows) {
            BigDecimal amount = decimal(row, "face_amount");
            total = total.add(amount);
            fields.add(Arrays.asList(
                value(row, "package_no"),
                BatchFileCodec.range(
                    asLong(row, "range_start_no"),
                    asLong(row, "range_end_no")
                ),
                BatchFileCodec.amount(amount),
                amountOrEmpty(row, "standard_amount")
            ));
        }
        requireFieldCount(fields, 4);
        GeneratedFileContent inner = BatchFileCodec.encodeRows(fields, total);
        String innerName = "SETTLE_CD_DATA-" + channelCode + "-"
            + FILE_DATE.format(businessDate) + "_0_1_1.dat";
        return new GeneratedFileContent(
            BatchFileCodec.tar(innerName, inner.getContent()),
            inner.getRecordCount(),
            total
        );
    }

    /**
     * 按附录 10-13 通知范围分组构造提示付款拒付文件内容。
     *
     * <p>实现要点：每张拒付票据向所有应被通知的前手渠道各生成一行；持票人（含质权人）、承兑人、
     * 贴现行和贴现保证人不接收本文件。同一渠道同一票据只保留一行，每个渠道一个 TAR。
     *
     * @param businessDate 业务日期。
     *
     * @return 渠道代码到文件内容的映射，按渠道升序。
     */
    private Map<String, GeneratedFileContent> buildPromptPaymentUnpaidContents(
        LocalDate businessDate
    ) {
        List<Map<String, Object>> unpaidRows =
            fileMapper.findPromptPaymentUnpaidData(businessDate);
        Map<Long, List<Map<String, Object>>> partiesByBillId =
            loadBillNotificationPartiesMap(collectBillIds(unpaidRows));
        Map<String, List<Map<String, Object>>> byChannel =
            new TreeMap<String, List<Map<String, Object>>>();
        Map<String, java.util.Set<String>> seenByChannel =
            new LinkedHashMap<String, java.util.Set<String>>();
        for (Map<String, Object> row : unpaidRows) {
            Long billId = asLong(row, "bill_id");
            if (billId == null) {
                continue;
            }
            String rowKey = value(row, "package_no") + "|"
                + value(row, "range_start_no") + "|"
                + value(row, "range_end_no");
            List<Map<String, Object>> parties = partiesByBillId.get(billId);
            if (parties == null) {
                continue;
            }
            for (Map<String, Object> party : parties) {
                String channel = value(party, "channel_code").trim();
                String role = value(party, "party_role");
                if (!isChannelCode(channel) || !notifiesPromptUnpaidParty(role)) {
                    continue;
                }
                java.util.Set<String> seen = seenByChannel.get(channel);
                if (seen == null) {
                    seen = new java.util.HashSet<String>();
                    seenByChannel.put(channel, seen);
                    byChannel.put(channel, new ArrayList<Map<String, Object>>());
                }
                if (seen.add(rowKey)) {
                    byChannel.get(channel).add(row);
                }
            }
        }
        Map<String, GeneratedFileContent> contents =
            new LinkedHashMap<String, GeneratedFileContent>();
        for (Map.Entry<String, List<Map<String, Object>>> entry : byChannel.entrySet()) {
            contents.put(
                entry.getKey(),
                encodePromptPaymentUnpaid(
                    entry.getKey(),
                    businessDate,
                    entry.getValue()
                )
            );
        }
        return contents;
    }

    /**
     * 判断该参与方角色是否属于提示付款拒付文件的通知对象。
     *
     * <p>实现要点：按附录 10-13 排除持票人（含质权人）、承兑人、贴现行和贴现保证人；
     * 出票人、背书人、被背书人、保证人、出质人、贴现申请人和追索双方仍需通知。
     *
     * @param role 附录 10-8/10-13 参与方角色。
     *
     * @return 需要通知时返回 true。
     */
    private boolean notifiesPromptUnpaidParty(String role) {
        return !"HOLDER".equals(role)
            && !"ACCEPTOR".equals(role)
            && !"PLEDGEE".equals(role)
            && !"DISCOUNT_INVESTOR".equals(role)
            && !"DISCOUNT_GUARANTOR".equals(role);
    }

    /**
     * 把指定渠道的提示付款拒付行编码为 TAR 文件。
     *
     * @param channelCode 业务办理渠道代码。
     * @param businessDate 业务日期。
     * @param rows 该渠道需要通知的拒付票据行。
     *
     * @return 文件正文、记录数和总金额。
     */
    private GeneratedFileContent encodePromptPaymentUnpaid(
        String channelCode,
        LocalDate businessDate,
        List<Map<String, Object>> rows
    ) {
        List<List<String>> fields = new ArrayList<List<String>>();
        BigDecimal total = BigDecimal.ZERO;
        for (Map<String, Object> row : rows) {
            BigDecimal amount = decimal(row, "face_amount");
            total = total.add(amount);
            fields.add(Arrays.asList(
                value(row, "media_code"),
                value(row, "bill_type"),
                value(row, "package_no"),
                BatchFileCodec.range(
                    asLong(row, "range_start_no"),
                    asLong(row, "range_end_no")
                ),
                BatchFileCodec.amount(amount),
                amountOrEmpty(row, "standard_amount"),
                value(row, "bill_source"),
                value(row, "issue_date"),
                value(row, "due_date"),
                value(row, "current_holder_channel_code"),
                value(row, "current_holder_participant_identifier"),
                "",
                "",
                "ET09",
                asDateString(row, "updated_at"),
                "SU01"
            ));
        }
        GeneratedFileContent inner = BatchFileCodec.encodeRows(fields, total);
        String innerName = "DUE_PREST_UNPAID-" + channelCode + "-"
            + FILE_DATE.format(businessDate) + "_1.dat";
        return new GeneratedFileContent(
            BatchFileCodec.tar(innerName, inner.getContent()),
            inner.getRecordCount(),
            total
        );
    }

    /**
     * 按业务办理渠道分组构造批量清算预测文件内容。
     *
     * <p>实现要点：逐笔排队清算请求按付款方渠道和收款方渠道分摊；同一渠道内部清算同时计入
     * 内部付款和内部收款。每个渠道一行业务汇总，文件中的渠道和机构字段使用该渠道自身的值。
     *
     * @param businessDate 业务日期。
     *
     * @return 渠道代码到文件内容的映射，按渠道升序。
     */
    private Map<String, GeneratedFileContent> buildBatchClearingPredictionContents(
        LocalDate businessDate
    ) {
        LocalDateTime start = businessDate.atStartOfDay();
        LocalDateTime end = businessDate.plusDays(1).atStartOfDay();
        Map<String, int[]> counts = new TreeMap<String, int[]>();
        Map<String, BigDecimal[]> amounts = new LinkedHashMap<String, BigDecimal[]>();
        Map<String, String> participants = new LinkedHashMap<String, String>();
        for (Map<String, Object> row : fileMapper.findBatchClearingPredictionData(start, end)) {
            String debtorChannel = value(row, "debtor_channel_code").trim();
            String creditorChannel = value(row, "creditor_channel_code").trim();
            BigDecimal amount = decimal(row, "settlement_amount");
            boolean sameChannel = isChannelCode(debtorChannel)
                && debtorChannel.equals(creditorChannel);
            if (isChannelCode(debtorChannel)) {
                int[] payerCounts = counts.get(debtorChannel);
                if (payerCounts == null) {
                    payerCounts = new int[4];
                    counts.put(debtorChannel, payerCounts);
                    amounts.put(debtorChannel, new BigDecimal[] {
                        BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                        BigDecimal.ZERO, BigDecimal.ZERO
                    });
                    participants.put(
                        debtorChannel,
                        value(row, "debtor_participant_code")
                    );
                }
                BigDecimal[] payerAmounts = amounts.get(debtorChannel);
                payerCounts[0] = payerCounts[0] + 1;
                payerAmounts[0] = payerAmounts[0].add(amount);
                payerAmounts[4] = payerAmounts[4].add(amount);
                if (sameChannel) {
                    payerCounts[1] = payerCounts[1] + 1;
                    payerAmounts[1] = payerAmounts[1].add(amount);
                }
            }
            if (!isChannelCode(creditorChannel)) {
                continue;
            }
            if (!sameChannel) {
                int[] receiverCounts = counts.get(creditorChannel);
                if (receiverCounts == null) {
                    receiverCounts = new int[4];
                    counts.put(creditorChannel, receiverCounts);
                    amounts.put(creditorChannel, new BigDecimal[] {
                        BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                        BigDecimal.ZERO, BigDecimal.ZERO
                    });
                    participants.put(
                        creditorChannel,
                        value(row, "creditor_participant_code")
                    );
                }
                BigDecimal[] receiverAmounts = amounts.get(creditorChannel);
                receiverCounts[2] = receiverCounts[2] + 1;
                receiverAmounts[2] = receiverAmounts[2].add(amount);
                receiverAmounts[4] = receiverAmounts[4].add(amount);
            } else {
                int[] sameCounts = counts.get(creditorChannel);
                BigDecimal[] sameAmounts = amounts.get(creditorChannel);
                sameCounts[2] = sameCounts[2] + 1;
                sameCounts[3] = sameCounts[3] + 1;
                sameAmounts[2] = sameAmounts[2].add(amount);
                sameAmounts[3] = sameAmounts[3].add(amount);
            }
        }
        Map<String, GeneratedFileContent> contents =
            new LinkedHashMap<String, GeneratedFileContent>();
        for (Map.Entry<String, int[]> entry : counts.entrySet()) {
            String channel = entry.getKey();
            int[] channelCounts = entry.getValue();
            BigDecimal[] channelAmounts = amounts.get(channel);
            List<String> fields = Arrays.asList(
                businessDate.toString(),
                "1",
                channel,
                channel,
                participants.get(channel),
                participants.get(channel),
                String.valueOf(channelCounts[0]),
                String.valueOf(channelCounts[1]),
                String.valueOf(channelCounts[0] - channelCounts[1]),
                BatchFileCodec.amount(channelAmounts[0]),
                BatchFileCodec.amount(channelAmounts[1]),
                BatchFileCodec.amount(channelAmounts[0].subtract(channelAmounts[1])),
                String.valueOf(channelCounts[2]),
                String.valueOf(channelCounts[3]),
                String.valueOf(channelCounts[2] - channelCounts[3]),
                BatchFileCodec.amount(channelAmounts[2]),
                BatchFileCodec.amount(channelAmounts[3]),
                BatchFileCodec.amount(channelAmounts[2].subtract(channelAmounts[3]))
            );
            contents.put(
                channel,
                BatchFileCodec.encodeRows(
                    Collections.singletonList(fields),
                    channelAmounts[4]
                )
            );
        }
        return contents;
    }

    /**
     * 把到期票据历史行为行编码为 TAR 文件。
     */
    private List<Long> collectBillIds(List<Map<String, Object>> rows) {
        java.util.LinkedHashSet<Long> ids = new java.util.LinkedHashSet<Long>();
        if (rows != null) {
            for (Map<String, Object> row : rows) {
                Long billId = asLong(row, "bill_id");
                if (billId != null) {
                    ids.add(billId);
                }
            }
        }
        return new ArrayList<Long>(ids);
    }

    private Map<Long, List<Map<String, Object>>> loadBillNotificationPartiesMap(
        List<Long> billIds
    ) {
        Map<Long, List<Map<String, Object>>> result =
            new LinkedHashMap<Long, List<Map<String, Object>>>();
        if (billIds == null || billIds.isEmpty()) {
            return result;
        }
        final int chunkSize = 200;
        for (int start = 0; start < billIds.size(); start += chunkSize) {
            int end = Math.min(billIds.size(), start + chunkSize);
            List<Long> chunk = billIds.subList(start, end);
            for (Map<String, Object> row : fileMapper.findBillNotificationPartiesBatch(chunk)) {
                Long billId = asLong(row, "bill_id");
                if (billId == null) {
                    continue;
                }
                List<Map<String, Object>> list = result.get(billId);
                if (list == null) {
                    list = new ArrayList<Map<String, Object>>();
                    result.put(billId, list);
                }
                list.add(row);
            }
        }
        return result;
    }

    private GeneratedFileContent encodeAcceptedMaturityHistoryRows(
        List<Map<String, Object>> rows,
        LocalDate businessDate,
        String channelCode
    ) {
        List<List<String>> fields = new ArrayList<List<String>>();
        BigDecimal total = BigDecimal.ZERO;
        partyResolver.beginBatchCache();
        try {
            for (Map<String, Object> row : rows) {
                BigDecimal amount = decimal(row, "face_amount");
                total = total.add(amount);
                String eventType = value(row, "event_type");
                String newStatus = value(row, "new_bill_status");
                HistoryPartyPair parties = partyResolver.resolve(row);
                List<String> values = new ArrayList<String>();
                values.add(value(row, "media_code"));
                values.add(value(row, "bill_type"));
                values.add(value(row, "package_no"));
                values.add(BatchFileCodec.range(
                    asLong(row, "range_start_no"),
                    asLong(row, "range_end_no")
                ));
                values.add(BatchFileCodec.amount(amount));
                values.add(amountOrEmpty(row, "standard_amount"));
                values.add(value(row, "bill_source"));
                values.add(asDateString(row, "issue_date"));
                values.add(asDateString(row, "due_date"));
                addParty(values, parties.getApplicant());
                addParty(values, parties.getRespondent());
                values.add(endorType(eventType));
                values.add(asDateString(row, "event_time"));
                values.add(
                    newStatus.contains("拒绝") || newStatus.contains("拒付") ? "SU01" : "SU00"
                );
                values.add("");
                values.add("");
                values.add("");
                values.add(
                    eventType + ":" + value(row, "old_bill_status") + "->" + newStatus
                );
                values.add("");
                values.add(value(row, "transferability_mark"));
                values.add("");
                values.add("");
                values.add(String.format("%05d", asLong(row, "event_id") % 100000L));
                values.add("");
                fields.add(values);
            }
        } finally {
            partyResolver.endBatchCache();
        }
        requireFieldCount(fields, 38);
        GeneratedFileContent inner = BatchFileCodec.encodeRows(fields, total);
        String innerName = "CDTRANSDTL_DATA-" + channelCode + "-"
            + FILE_DATE.format(businessDate) + "-1-1.dat";
        return new GeneratedFileContent(
            BatchFileCodec.tar(innerName, inner.getContent()),
            inner.getRecordCount(),
            total
        );
    }

    /**
     * 追加一个参与方的 8 个文件字段（10–17 或 18–25）。
     *
     * <p>实现要点：直接业务主体识别代码优先取参与者代码；非直接业务主体字段
     * 只在解析服务命中企业客户主数据时输出，避免把银行名称误填为企业名称。
     *
     * @param values 当前记录字段列表。
     * @param party 参与方信息。
     */
    private void addParty(List<String> values, HistoryPartyInfo party) {
        if (party == null) {
            for (int index = 0; index < 8; index++) {
                values.add("");
            }
            return;
        }
        String distType = nullToEmpty(party.getDistType());
        values.add(nullToEmpty(party.getChannelCode()));
        values.add(firstNonBlank(party.getParticipantCode(), party.getIdentifier()));
        values.add(nullToEmpty(party.getNonDirectName()));
        values.add(nullToEmpty(party.getNonDirectIdentifier()));
        values.add(distType);
        values.add("DT01".equals(distType)
            ? nullToEmpty(party.getTicketAccountNo())
            : "");
        values.add("DT02".equals(distType)
            ? nullToEmpty(party.getBankAccountNo())
            : "");
        values.add(nullToEmpty(party.getOpenBankParticipantCode()));
    }

    /**
     * 返回第一个非空字符串。
     *
     * @param first 首选值。
     * @param second 备选值。
     *
     * @return 首选值非空时返回首选值，否则返回备选值。
     */
    private String firstNonBlank(String first, String second) {
        String left = first == null ? "" : first.trim();
        return left.isEmpty()
            ? (second == null ? "" : second.trim())
            : left;
    }

    /**
     * 把空值转为空串。
     *
     * @param value 原始值。
     *
     * @return 非空值或空串。
     */
    private String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    /**
     * 校验`Content`涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。
     *
     * <p>实现要点：先校验输入、业务主体、票据状态或权限，失败时停止处理。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param definition definition对象，类型为 `FileDefinitionRecord`，作为“validateContent”处理的输入。
     * @param generated 生成对象，类型为 `GeneratedFileContent`，作为“validateContent”处理的输入。
     */
    private void validateContent(
        FileDefinitionRecord definition,
        GeneratedFileContent generated
    ) {
        if (generated.getContent() == null) {
            throw new BusinessValidationException("FILE_CONTENT_EMPTY", "文件正文为空");
        }
        if (generated.getContent().length > MAX_FILE_BYTES) {
            throw new BusinessValidationException("FILE_TOO_LARGE", "文件超过 20MB 限制");
        }
        if (MESSAGE_RECONCILIATION.equals(definition.getFileType())) {
            validateDelimitedContent(generated, 6);
        } else if ("CLEARING_SETTLEMENT_DETAIL".equals(definition.getFileType())) {
            validateDelimitedContent(generated, 7);
        } else if ("BATCH_CLEARING_PREDICTION".equals(definition.getFileType())) {
            validateDelimitedContent(generated, 18);
        }
    }

    /**
     * 按文件定义和业务办理渠道构造文件名。
     *
     * <p>实现要点：报文对账文件在日期后追加 10 位序号；其余渠道文件按
     * `前缀-渠道-YYYYMMDD.扩展名` 命名，与附录 10-2、10-8、10-13、10-14 的文件名规范一致。
     * 文件名第二段始终是该文件所属渠道，不使用机构 A 兜底。
     *
     * @param definition 文件定义。
     * @param businessDate 业务日期。
     * @param channelCode 业务办理渠道代码。
     * @param sequenceNo 文件序号。
     *
     * @return 带渠道的文件名。
     */
    private String channelFileName(
        FileDefinitionRecord definition,
        LocalDate businessDate,
        String channelCode,
        int sequenceNo
    ) {
        String date = FILE_DATE.format(businessDate);
        // DM8 Oracle 兼容模式下空串等于 NULL，COMPLETION_MARKER 的前缀读回为 null，按空串处理。
        String prefix = definition.getFileNamePrefix() == null
            ? ""
            : definition.getFileNamePrefix();
        if (MESSAGE_RECONCILIATION.equals(definition.getFileType())) {
            return prefix + "-" + channelCode + "-" + date
                + "-" + String.format("%010d", sequenceNo)
                + definition.getFileExtension();
        }
        return prefix + "-" + channelCode + "-" + date
            + definition.getFileExtension();
    }

    /**
     * 从文件名中提取业务办理渠道代码。
     *
     * <p>实现要点：只接受被分隔符包围的 6 位数字，避免把 8 位业务日期误判为渠道；
     * 文件名不含渠道时返回 null。
     *
     * @param fileName 文件名。
     *
     * @return 6 位渠道代码或 null。
     */
    private String channelFromFileName(String fileName) {
        if (fileName == null) {
            return null;
        }
        java.util.regex.Matcher matcher = java.util.regex.Pattern
            .compile("(?:^|[-_])(\\d{6})(?:[-_.]|$)")
            .matcher(fileName);
        return matcher.find() ? matcher.group(1) : null;
    }

    /**
     * 校验每条记录字段数，防止文件结构在编码阶段静默偏移。
     *
     * @param fields 已组装的文件行。
     * @param expectedFields 规范要求的字段数。
     */
    private void requireFieldCount(List<List<String>> fields, int expectedFields) {
        for (List<String> row : fields) {
            if (row.size() != expectedFields) {
                throw new BusinessValidationException(
                    "FILE_FIELD_COUNT_INVALID",
                    "文件字段数必须为 " + expectedFields + "，实际为 " + row.size()
                );
            }
        }
    }

    /**
     * 校验`DelimitedContent`涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param generated 生成对象，类型为 `GeneratedFileContent`，作为“validateDelimitedContent”处理的输入。
     * @param expectedFields expectedfields数值，用于方法中的计数、序号或状态判断。
     */
    private void validateDelimitedContent(
        GeneratedFileContent generated,
        int expectedFields
    ) {
        String text = new String(generated.getContent(), StandardCharsets.UTF_8);
        if (text.isEmpty()) {
            return;
        }
        String[] lines = text.split("\\r\\n", -1);
        int nonEmpty = 0;
        for (String line : lines) {
            if (line.isEmpty()) {
                continue;
            }
            nonEmpty++;
            if (BatchFileCodec.splitFields(line).length != expectedFields) {
                throw new BusinessValidationException(
                    "FILE_FIELD_COUNT_INVALID",
                    "文件字段数必须为 " + expectedFields
                );
            }
        }
        if (nonEmpty != generated.getRecordCount()) {
            throw new BusinessValidationException(
                "FILE_RECORD_COUNT_INVALID",
                "文件记录数校验失败"
            );
        }
    }

    /**
     * 校验`Definition`涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。
     *
     * <p>实现要点：检查关键分支；约束不满足时直接抛出带错误码的异常；读取处理所需的票据、报文、业务案例或交易关系。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param fileType file类型代码。
     *
     * @return 返回读取、创建或更新后的 `FileDefinitionRecord` 记录。
     */
    private FileDefinitionRecord requireDefinition(String fileType) {
        FileDefinitionRecord definition = fileMapper.findDefinition(fileType);
        if (definition == null
            || definition.getEnabled() == null
            || definition.getEnabled() != 1) {
            throw new BusinessValidationException(
                "FILE_DEFINITION_NOT_FOUND",
                "文件定义不存在或未启用：" + fileType
            );
        }
        return definition;
    }

    /**
     * 生成值的协议文本或调试快照，避免空值影响输出结构。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param row 以业务键组织的映射。
     * @param name 名称字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String value(Map<String, Object> row, String name) {
        Object value = row.get(name);
        if (value == null) {
            value = row.get(name.toUpperCase());
        }
        return value == null ? "" : String.valueOf(value);
    }

    /**
     * 从 XML 节点读取并转换小数，缺失或格式错误时按调用契约返回空值或协议异常。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * @param row 以业务键组织的映射。
     * @param name 名称字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回按金融精度计算的金额。
     */
    private BigDecimal decimal(Map<String, Object> row, String name) {
        Object value = row.get(name);
        if (value == null) {
            value = row.get(name.toUpperCase());
        }
        if (value == null) {
            return BigDecimal.ZERO;
        }
        return value instanceof BigDecimal
            ? (BigDecimal) value
            : new BigDecimal(String.valueOf(value));
    }

    /**
     * 计算或汇总`OrEmpty`，使用项目约定的金额、比例和计息精度。
     *
     * <p>实现要点：直接执行精确计算并返回结果，不产生持久化副作用。
     *
     * @param row 以业务键组织的映射。
     * @param name 名称字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String amountOrEmpty(Map<String, Object> row, String name) {
        Object value = row.get(name);
        if (value == null) {
            value = row.get(name.toUpperCase());
        }
        return value == null ? "" : BatchFileCodec.amount(decimal(row, name));
    }

    /**
     * 按业务不变量处理`asLong`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param row 以业务键组织的映射。
     * @param name 名称字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    private Long asLong(Map<String, Object> row, String name) {
        Object value = row.get(name);
        if (value == null) {
            value = row.get(name.toUpperCase());
        }
        return value == null ? 0L : Long.valueOf(String.valueOf(value));
    }

    /**
     * 按业务不变量处理`asInt`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param row 以业务键组织的映射。
     * @param name 名称字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    private int asInt(Map<String, Object> row, String name) {
        Object value = row.get(name);
        if (value == null) {
            value = row.get(name.toUpperCase());
        }
        return value == null ? 0 : Integer.parseInt(String.valueOf(value));
    }

    /**
     * 按业务不变量处理`asDateTime`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param row 以业务键组织的映射。
     * @param name 名称字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回 `LocalDateTime` 类型的处理结果。
     */
    private LocalDateTime asDateTime(Map<String, Object> row, String name) {
        Object value = row.get(name);
        if (value == null) {
            value = row.get(name.toUpperCase());
        }
        if (value instanceof LocalDateTime) {
            return (LocalDateTime) value;
        }
        if (value instanceof java.sql.Timestamp) {
            return ((java.sql.Timestamp) value).toLocalDateTime();
        }
        return null;
    }

    /**
     * 按业务不变量处理`asDateString`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param row 以业务键组织的映射。
     * @param name 名称字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String asDateString(Map<String, Object> row, String name) {
        Object value = row.get(name);
        if (value == null) {
            value = row.get(name.toUpperCase());
        }
        if (value == null) {
            return "";
        }
        if (value instanceof java.sql.Date) {
            return ((java.sql.Date) value).toLocalDate().toString();
        }
        if (value instanceof java.sql.Timestamp) {
            return ((java.sql.Timestamp) value).toLocalDateTime().toLocalDate().toString();
        }
        if (value instanceof LocalDate) {
            return value.toString();
        }
        if (value instanceof LocalDateTime) {
            return ((LocalDateTime) value).toLocalDate().toString();
        }
        return String.valueOf(value);
    }

    /**
     * 按业务不变量处理`endorType`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param eventType 票据状态事件类型。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String endorType(String eventType) {
        if (eventType == null) {
            return "";
        }
        String value = eventType.toUpperCase();
        if ("REDISCOUNT_PLEDGE_MATURED".equals(value)) {
            return "ET22";
        }
        if ("REDISCOUNT_PLEDGE_DEAL".equals(value)) {
            return "ET21";
        }
        if ("REDISCOUNT_BUYOUT_DEAL".equals(value)) {
            return "ET05";
        }
        if ("TRADE_REPO_PLEDGE_MATURED".equals(value)) {
            return "ET20";
        }
        if ("TRADE_REPO_PLEDGE_ACCEPTED".equals(value)
            || "TRADE_ANONYMOUS_CLEARING_SUCCEEDED".equals(value)
            || "TRADE_ANONYMOUS_PLEDGED".equals(value)) {
            return "ET19";
        }
        if ("TRADE_REPO_BUYOUT_MATURED".equals(value)) {
            return "ET17";
        }
        if ("TRADE_REPO_BUYOUT_ACCEPTED".equals(value)) {
            return "ET13";
        }
        if ("TRADE_QUOTE_ACCEPTED".equals(value) || "TRADE_CLICK_ACCEPTED".equals(value)) {
            return "ET05";
        }
        if (value.startsWith("REDISCOUNT_") || value.startsWith("TRADE_")) {
            return "";
        }
        if (value.contains("REPO_REDEMPTION")) {
            return "ET15";
        }
        if (value.contains("PLEDGE_RELEASE")) {
            return "ET04";
        }
        if (value.contains("PLEDGE")) {
            return "ET03";
        }
        if (value.contains("GUARANTEE")) {
            return "ET02";
        }
        if (value.contains("ENDORSEMENT")) {
            return "ET05";
        }
        if (value.contains("FREEZE_RELEASE") || value.contains("RELEASE_FREEZE")) {
            return "ET07";
        }
        if (value.contains("FREEZE")) {
            return "ET06";
        }
        if (value.contains("CREDIT_ENHANCE")) {
            return "ET08";
        }
        if (value.contains("PAYMENT") || value.contains("PROMPT")) {
            return "ET09";
        }
        if (value.contains("RECOURSE")) {
            return "ET10";
        }
        if (value.contains("ACCEPT")) {
            return "ET01";
        }
        if (value.contains("ISSUE")) {
            return "ET18";
        }
        return "";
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
