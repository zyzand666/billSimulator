package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.finance.billsim.domain.FileArtifactRecord;
import com.finance.billsim.domain.FileJobRecord;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.DayEndItemRecord;
import com.finance.billsim.domain.DayEndRunRecord;
import com.finance.billsim.domain.FileTransferRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.ReconciliationDetailRecord;
import com.finance.billsim.domain.ReconciliationRunRecord;
import com.finance.billsim.persistence.mapper.DayEndMapper;
import com.finance.billsim.persistence.mapper.FileMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.service.BatchFileCodec;
import com.finance.billsim.service.BusinessValidationException;
import com.finance.billsim.service.DayEndBatchService;
import com.finance.billsim.service.FileGenerationService;
import com.finance.billsim.service.FilePreviewService;
import com.finance.billsim.service.FileQueryService;
import com.finance.billsim.service.ReconciliationService;
import java.nio.charset.StandardCharsets;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.UUID;
import java.util.Map;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "simulator.day-end.enabled=false",
    "spring.datasource.url=jdbc:h2:mem:billsim-files;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
class FileReconciliationIntegrationTest {
    @Autowired
    private FileGenerationService generationService;

    @Autowired
    private FileQueryService fileQueryService;

    @Autowired
    private FilePreviewService previewService;

    @Autowired
    private ReconciliationService reconciliationService;

    @Autowired
    private DayEndBatchService dayEndBatchService;

    @Autowired
    private FileMapper fileMapper;

    @Autowired
    private DayEndMapper dayEndMapper;

    @Autowired
    private MessageMapper messageMapper;

    @Autowired
    private BusinessMapper businessMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private Clock clock;

    private int syntheticSequence = 900;

    /**
     * 清理文件和对账测试数据。
     *
     * <p>实现要点：先删除对账明细和运行，再清理文件和报文测试数据。
     */
    @BeforeEach
    void resetData() {
        for (String table : Arrays.asList(
            "sim_day_end_item",
            "sim_day_end_run",
            "sim_reconciliation_detail",
            "sim_reconciliation_run",
            "sim_file_transfer",
            "sim_file_artifact",
            "sim_file_job",
            "sim_clearing_request",
            "sim_bill_state_event",
            "sim_bill",
            "sim_message"
        )) {
            jdbcTemplate.update("DELETE FROM " + table);
        }
        jdbcTemplate.update(
            "DELETE FROM sim_file_definition WHERE file_type = ?",
            "BROKEN_TEST_FILE"
        );
        syntheticSequence = 900;
    }

    @Test
    void generatesDelimitedMessageFileWithChecksumAndIdempotentJob() {
        LocalDate date = LocalDate.now(clock);
        insertMessage("MSG-UP-001", "NES.006.001", "U", date, "COMPLETED");
        insertMessage("MSG-DOWN-001", "CIM.003.002", "D", date, "COMPLETED");
        insertMessage("MSG-FAILED-001", "NES.001.001", "U", date, "FAILED");
        insertMessage("MSG-PKM-001", "PKM.001.001", "U", date, "COMPLETED");
        insertMessage("MSG-CCM005-001", "CCM.005.002", "U", date, "COMPLETED");
        insertMessage("MSG-CIM001-001", "CIM.001.002", "D", date, "COMPLETED");
        insertMessage("MSG-MEM008-001", "MEM.008.001", "U", date, "COMPLETED");

        FileJobRecord first = generationService.generate(
            FileGenerationService.MESSAGE_RECONCILIATION,
            date,
            "MANUAL",
            "生成报文对账文件",
            false
        );
        FileJobRecord second = generationService.generate(
            FileGenerationService.MESSAGE_RECONCILIATION,
            date,
            "MANUAL",
            "重复生成应复用",
            false
        );
        FileArtifactRecord artifact = fileMapper.findArtifactById(first.getArtifactId());
        String text = new String(artifact.getContent(), StandardCharsets.UTF_8);

        assertThat(second.getId()).isEqualTo(first.getId());
        assertThat(artifact.getRecordCount()).isEqualTo(2);
        assertThat(text).contains("\r\n");
        assertThat(text).contains(String.valueOf(BatchFileCodec.FIELD_SEPARATOR));
        assertThat(text).doesNotContain("MSG-FAILED-001");
        assertThat(text).doesNotContain("MSG-PKM-001");
        assertThat(text).doesNotContain("MSG-CCM005-001");
        assertThat(text).doesNotContain("MSG-CIM001-001");
        assertThat(text).doesNotContain("MSG-MEM008-001");
        assertThat(artifact.getContentSha256())
            .isEqualTo(BatchFileCodec.sha256(artifact.getContent()));
        assertThat(first.getFileName()).startsWith("DRAFTLIST-100000-");
        assertThat(first.getFileName()).endsWith("-0000000001.dat");
    }

    @Test
    void importsLocalCopyAsBalancedAndRepeatedImportIsIdempotent() {
        LocalDate date = LocalDate.now(clock);
        insertMessage("MSG-BALANCED-001", "NES.006.001", "U", date, "COMPLETED");
        FileJobRecord local = generationService.generate(
            FileGenerationService.MESSAGE_RECONCILIATION,
            date,
            "MANUAL",
            "生成本地对账快照",
            false
        );
        FileArtifactRecord localArtifact =
            fileMapper.findArtifactById(local.getArtifactId());

        ReconciliationRunRecord first = reconciliationService.importMessageFile(
            date,
            "DRAFTLIST-100000-" + date.toString().replace("-", "") + "-0000000001.dat",
            localArtifact.getContent()
        );
        ReconciliationRunRecord second = reconciliationService.importMessageFile(
            date,
            "duplicate.dat",
            localArtifact.getContent()
        );

        assertThat(first.getReconStatus()).isEqualTo("BALANCED");
        assertThat(first.getDifferenceCount()).isZero();
        assertThat(second.getId()).isEqualTo(first.getId());
    }

    @Test
    void reportsFieldMismatchAndAllowsAuditedIgnore() {
        LocalDate date = LocalDate.now(clock);
        insertMessage("MSG-MISMATCH-001", "NES.006.001", "U", date, "COMPLETED");
        FileJobRecord local = generationService.generate(
            FileGenerationService.MESSAGE_RECONCILIATION,
            date,
            "MANUAL",
            "生成对账快照",
            false
        );
        FileArtifactRecord localArtifact =
            fileMapper.findArtifactById(local.getArtifactId());
        String externalText = new String(
            localArtifact.getContent(),
            StandardCharsets.UTF_8
        ).replace("NES.006.001", "NES.999.001");

        ReconciliationRunRecord run = reconciliationService.importMessageFile(
            date,
            "external.dat",
            externalText.getBytes(StandardCharsets.UTF_8)
        );
        ReconciliationDetailRecord difference =
            fileMapper.findReconciliationDetails(run.getId()).get(0);
        ReconciliationDetailRecord handled = reconciliationService.handleDifference(
            difference.getId(),
            "IGNORED",
            "联调环境确认外部报文号为构造差异"
        );

        assertThat(run.getReconStatus()).isEqualTo("MISMATCHED");
        assertThat(difference.getDifferenceType()).isEqualTo("FIELD_MISMATCH");
        assertThat(difference.getDifferenceFields()).contains("messageType");
        assertThat(fileQueryService.reconciliationSource(run.getId(), difference.getId()))
            .containsEntry("messageInstanceId", messageMapper.findByMessageId("MSG-MISMATCH-001").getId());
        assertThat(fileQueryService.reconciliationSource(0L, difference.getId())).isEmpty();
        assertThat(handled.getHandleStatus()).isEqualTo("IGNORED");
        assertThat(handled.getHandleReason()).contains("构造差异");
    }

    @Test
    void completionMarkerWaitsForEveryRequiredFile() {
        LocalDate date = LocalDate.now(clock);
        FileJobRecord marker = generationService.generateCompletionMarker(
            date,
            "验证完成标记前置条件"
        );

        assertThat(marker).isNull();
    }

    @Test
    void generatesFirstFileGroupAndCompletionMarkerWhenAllRequiredFilesExist() {
        LocalDate date = LocalDate.now(clock);
        insertMessage("MSG-GROUP-001", "NES.006.001", "U", date, "COMPLETED");
        BillRecord settled = insertBill("FILE-SETTLED-001", "已结清", 1, date);
        BillRecord unpaid = insertBill("FILE-UNPAID-001", "已拒付", 0, date);
        BillRecord historyBill = insertBill("FILE-HISTORY-001", "已到期", 0, date);
        jdbcTemplate.update(
            "INSERT INTO sim_bill_state_event ("
                + "bill_id, event_type, old_bill_status, new_bill_status, "
                + "old_circulation_flag, new_circulation_flag, event_time, "
                + "operator_type, operator_id"
                + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
            historyBill.getId(),
            "ACCEPTANCE_COMPLETED",
            "处理中",
            "已到期",
            "处理中",
            "可流通",
            LocalDateTime.now(clock),
            "SYSTEM",
            "test"
        );
        jdbcTemplate.update(
            "INSERT INTO sim_clearing_request ("
                + "payment_id, delivery_order_no, request_no, settlement_type, "
                + "settlement_mode, clearing_type, settlement_amount, package_no, "
                + "debtor_participant_code, creditor_participant_code, "
                + "clearing_status, created_at, updated_at"
                + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
            1L,
            "CLR-GROUP-001",
            "CLR-GROUP-001",
            "RE2011",
            "ST01",
            "CT01",
            new BigDecimal("500.00"),
            unpaid.getPackageNo(),
            "100000001",
            "200000001",
            "QUEUED",
            LocalDateTime.now(clock),
            LocalDateTime.now(clock)
        );

        generationService.generateMaturityHistory(date, "测试日初到期文件");
        Map<String, Object> result = generationService.generateDailySet(
            date,
            "生成第一批全部日终文件"
        );

        @SuppressWarnings("unchecked")
        List<FileJobRecord> files = (List<FileJobRecord>) result.get("files");
        assertThat((List<?>) result.get("errors")).isEmpty();
        // 报文对账、清算明细、拒付和批量清算预测按业务办理渠道各生成一份，文件数不再固定为六份。
        assertThat(files.size()).isGreaterThanOrEqualTo(6);
        assertThat(files)
            .extracting(FileJobRecord::getFileType)
            .contains(
                "MESSAGE_RECONCILIATION",
                "CLEARING_SETTLEMENT_DETAIL",
                "SETTLED_BILL",
                "PROMPT_PAYMENT_UNPAID",
                "BATCH_CLEARING_PREDICTION",
                "ACCEPTED_MATURITY_HISTORY"
            );
        assertThat(files.stream()
            .filter(file -> "ACCEPTED_MATURITY_HISTORY".equals(file.getFileType()))
            .findFirst()
            .orElseThrow(AssertionError::new)
            .getRecordCount()).isEqualTo(1);
        FileJobRecord marker = (FileJobRecord) result.get("completionMarker");
        assertThat(marker).isNotNull();
        assertThat(marker.getFileName()).endsWith("_SUC.chk");
        assertThat(settled.getSettledFlag()).isEqualTo(1);
    }

    @Test
    void reconcilesClearingAndTarballSettledFiles() {
        LocalDate date = LocalDate.now(clock);
        BillRecord settled = insertBill("FILE-SETTLE-RECON-001", "已结清", 1, date);
        jdbcTemplate.update(
            "INSERT INTO sim_clearing_request ("
                + "payment_id, delivery_order_no, request_no, settlement_type, "
                + "settlement_mode, clearing_type, settlement_amount, package_no, "
                + "debtor_participant_code, creditor_participant_code, "
                + "clearing_status, created_at, updated_at"
                + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
            2L,
            "CLR-RECON-001",
            "CLR-RECON-001",
            "RE2011",
            "ST01",
            "CT01",
            new BigDecimal("500.00"),
            settled.getPackageNo(),
            "100000001",
            "200000001",
            "SUCCEEDED",
            LocalDateTime.now(clock),
            LocalDateTime.now(clock)
        );
        FileJobRecord clearing = generationService.generate(
            "CLEARING_SETTLEMENT_DETAIL",
            date,
            "MANUAL",
            "清算对账准备",
            false
        );
        FileJobRecord settledFile = generationService.generate(
            "SETTLED_BILL",
            date,
            "MANUAL",
            "结清对账准备",
            false
        );
        FileArtifactRecord clearingArtifact =
            fileMapper.findArtifactById(clearing.getArtifactId());
        FileArtifactRecord settledArtifact =
            fileMapper.findArtifactById(settledFile.getArtifactId());

        ReconciliationRunRecord clearingRun = reconciliationService.importFile(
            "CLEARING_SETTLEMENT_DETAIL",
            date,
            "clearing.dat",
            clearingArtifact.getContent()
        );
        ReconciliationRunRecord settledRun = reconciliationService.importFile(
            "SETTLED_BILL",
            date,
            "settled.tar",
            settledArtifact.getContent()
        );

        assertThat(clearingRun.getReconStatus()).isEqualTo("BALANCED");
        assertThat(settledRun.getReconStatus()).isEqualTo("BALANCED");
        assertThat(settledRun.getExternalRecordCount()).isEqualTo(1);
    }

    @Test
    void tracesSettledDifferenceToExactSubrangeWithinTheSamePackage() {
        LocalDate date = LocalDate.now(clock);
        String packageNo = "500000000000000000000000009999";
        BillRecord lower = insertBill(packageNo, "已结清", 1, date);
        jdbcTemplate.update(
            "UPDATE sim_bill SET range_end_no = ?, face_amount = ? WHERE id = ?",
            10000L, new BigDecimal("100.00"), lower.getId()
        );
        BillRecord upper = insertBill(packageNo, "已结清", 1, date);
        jdbcTemplate.update(
            "UPDATE sim_bill SET range_start_no = ?, face_amount = ? WHERE id = ?",
            10001L, new BigDecimal("400.00"), upper.getId()
        );
        String innerName = "settled-difference.dat";
        byte[] external = BatchFileCodec.tar(innerName, BatchFileCodec.encodeRows(Arrays.asList(
            Arrays.asList(packageNo, BatchFileCodec.range(1L, 10000L), "100.00", "0.01"),
            Arrays.asList(packageNo, BatchFileCodec.range(10001L, 50000L), "399.00", "0.01")
        )).getContent());
        ReconciliationRunRecord run = reconciliationService.importFile(
            "SETTLED_BILL", date, "settled-difference.tar", external
        );
        assertThat(run.getReconStatus()).isEqualTo("MISMATCHED");
        assertThat(fileMapper.findReconciliationDetails(run.getId())).singleElement()
            .satisfies(difference -> assertThat(fileQueryService.reconciliationSource(run.getId(), difference.getId()))
                .containsEntry("billId", upper.getId()));
    }

    @Test
    void dayEndGeneratesCompleteFileSetThenExternalReconciliationBalances() {
        LocalDate date = LocalDate.now(clock);
        insertMessage("MSG-DAY-END-RECON-001", "NES.006.001", "U", date, "COMPLETED");
        FileJobRecord local = generationService.generate(
            FileGenerationService.MESSAGE_RECONCILIATION,
            date,
            "MANUAL",
            "准备外部文件",
            false
        );
        FileArtifactRecord localArtifact =
            fileMapper.findArtifactById(local.getArtifactId());
        ReconciliationRunRecord imported = reconciliationService.importMessageFile(
            date,
            "day-end-external.dat",
            localArtifact.getContent()
        );

        DayEndRunRecord run = dayEndBatchService.trigger(
            date,
            Arrays.asList("DAY_END_FILE_GENERATION"),
            "验证日终文件生成"
        ).get(0);

        assertThat(run.getJobCode()).isEqualTo("DAY_END_FILE_GENERATION");
        assertThat(run.getRunStatus()).isEqualTo("SUCCEEDED");
        assertThat(generationService.hasCompletionMarker(date)).isTrue();
        assertThat(fileMapper.findDayEndFileJobs(run.getId(), date, "仅查询显式关联"))
            .hasSize(5)
            .extracting(FileJobRecord::getId)
            .contains(local.getId());
        DayEndRunRecord nextRun = dayEndBatchService.trigger(
            date,
            Arrays.asList("DAY_END_FILE_GENERATION"),
            "验证同业务日文件复用关联"
        ).get(0);
        assertThat(nextRun.getId()).isNotEqualTo(run.getId());
        assertThat(fileMapper.findDayEndFileJobs(nextRun.getId(), date, "仅查询显式关联"))
            .extracting(FileJobRecord::getId)
            .containsExactlyElementsOf(fileMapper.findDayEndFileJobs(run.getId(), date, "仅查询显式关联")
                .stream().map(FileJobRecord::getId).collect(java.util.stream.Collectors.toList()));

        ReconciliationRunRecord rerun = reconciliationService.rerunExternalFile(
            imported.getExternalFileId()
        );
        assertThat(rerun.getReconStatus()).isEqualTo("BALANCED");
        assertThat(fileMapper.findTransfers(imported.getExternalFileId()))
            .extracting(FileTransferRecord::getTransferType)
            .contains("RECEIVE");
    }

    @Test
    void dayEndFileFailureBlocksMarkerAndRetryCanComplete() {
        LocalDate date = LocalDate.now(clock);
        jdbcTemplate.update(
            "INSERT INTO sim_file_definition ("
                + "file_type, file_name_prefix, file_extension, format_version, "
                + "specification_ref, display_name, required_flag, sort_order, enabled"
                + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
            "BROKEN_TEST_FILE",
            "BROKEN",
            ".dat",
            "1.0",
            "TEST",
            "故意失败的测试文件",
            1,
            90,
            1
        );

        DayEndRunRecord failed = dayEndBatchService.trigger(
            date,
            Arrays.asList("DAY_END_FILE_GENERATION"),
            "制造单文件生成失败"
        ).get(0);

        assertThat(failed.getRunStatus()).isEqualTo("FAILED");
        assertThat(generationService.hasCompletionMarker(date)).isFalse();
        assertThat(dayEndMapper.findItems(failed.getId()).get(0).getResultCode())
            .isEqualTo("DAY_END_FILE_GENERATION_PARTIAL");
        assertThat(fileMapper.findDayEndFileJobs(failed.getId(), date,
            "日终运行 #" + failed.getId() + " 生成批量文件"))
            .filteredOn(job -> "FAILED".equals(job.getJobStatus()))
            .extracting(FileJobRecord::getFileType)
            .containsExactly("BROKEN_TEST_FILE");

        jdbcTemplate.update(
            "DELETE FROM sim_file_definition WHERE file_type = ?",
            "BROKEN_TEST_FILE"
        );
        DayEndRunRecord retried = dayEndBatchService.retry(
            failed.getId(),
            "移除无效文件定义"
        );

        assertThat(retried.getRunStatus()).isEqualTo("SUCCEEDED");
        assertThat(retried.getSourceRunId()).isEqualTo(failed.getId());
        assertThat(generationService.hasCompletionMarker(date)).isTrue();
    }

    @Test
    void pushAndRetransferPersistEveryAttemptWithoutOverwritingArtifact() {
        LocalDate date = LocalDate.now(clock);
        insertMessage("MSG-TRANSFER-001", "NES.006.001", "U", date, "COMPLETED");
        FileJobRecord job = generationService.generate(
            FileGenerationService.MESSAGE_RECONCILIATION,
            date,
            "MANUAL",
            "准备传输文件",
            false
        );

        FileTransferRecord pushed = generationService.transmit(
            job.getId(),
            "PARTICIPANT_A",
            "PUSH",
            "首次推送",
            false
        );
        assertThat(pushed.getTransferStatus()).isEqualTo("SUCCEEDED");
        assertThatThrownBy(() -> generationService.transmit(
            job.getId(),
            "PARTICIPANT_A",
            "PUSH",
            "重复首次推送",
            false
        ))
            .isInstanceOf(BusinessValidationException.class)
            .hasMessageContaining("请使用重传");

        FileTransferRecord failedRetry = generationService.transmit(
            job.getId(),
            "PARTICIPANT_A",
            "RETRY",
            "模拟重传失败",
            true
        );
        FileTransferRecord successfulRetry = generationService.transmit(
            job.getId(),
            "PARTICIPANT_A",
            "RETRY",
            "重传成功",
            false
        );

        assertThat(failedRetry.getTransferStatus()).isEqualTo("FAILED");
        assertThat(successfulRetry.getTransferStatus()).isEqualTo("SUCCEEDED");
        assertThat(fileMapper.findTransfers(job.getArtifactId()))
            .extracting(FileTransferRecord::getTransferStatus)
            .containsExactly("SUCCEEDED", "FAILED", "REJECTED", "SUCCEEDED");
        assertThat(fileMapper.findArtifactById(job.getArtifactId()).getContentSha256())
            .isEqualTo(pushed.getContentSha256());
    }

    @Test
    void previewsTextFileContentAndKeepsDetailPayloadWithoutBlob() {
        LocalDate date = LocalDate.now(clock);
        insertMessage("MSG-PREVIEW-UP-001", "NES.006.001", "U", date, "COMPLETED");
        insertMessage("MSG-PREVIEW-DOWN-001", "CIM.003.002", "D", date, "COMPLETED");
        FileJobRecord job = generationService.generate(
            FileGenerationService.MESSAGE_RECONCILIATION,
            date,
            "MANUAL",
            "生成预览文本文件",
            false
        );

        Map<String, Object> preview = previewService.preview(job.getId());

        assertThat(preview)
            .containsEntry("available", true)
            .containsEntry("contentType", "TEXT")
            .containsEntry("encoding", "UTF-8")
            .containsEntry("truncated", false)
            .containsEntry("lineCount", 2)
            .containsEntry("recordCount", 2)
            .containsEntry("fieldSeparatorReplaced", true);
        assertThat((String) preview.get("content"))
            .contains("MSG-PREVIEW-UP-001")
            .contains("MSG-PREVIEW-DOWN-001")
            .contains("|")
            .doesNotContain("\u001b");
        assertThat(preview.get("byteSize"))
            .isEqualTo(fileMapper.findArtifactById(job.getArtifactId()).getByteSize());

        FileArtifactRecord detailArtifact = (FileArtifactRecord) fileQueryService
            .fileDetail(job.getId())
            .get("artifact");
        assertThat(detailArtifact.getContent()).isNull();

        FileJobRecord planned = persistJob("MESSAGE_RECONCILIATION", "PLANNED");
        assertThat(previewService.preview(planned.getId()))
            .containsEntry("available", false)
            .containsEntry("contentType", "NONE");
        assertThat(previewService.preview(999999L)).isEmpty();
    }

    @Test
    void messageReconciliationIncludesSentOutboxDownlinksAndExcludesPendingAndBroadcast() {
        LocalDate date = LocalDate.now(clock);
        insertMessage("MSG-OUTBOX-SENT-001", "CIM.003.002", "D", date, "GENERATED");
        Long sentMsgId = jdbcTemplate.queryForObject(
            "SELECT id FROM sim_message WHERE message_id = 'MSG-OUTBOX-SENT-001'",
            Long.class
        );
        jdbcTemplate.update(
            "INSERT INTO sim_outbox (message_instance_id, target_participant_code, target_kind, endpoint_url, sequence_no, send_status, scheduled_at, retry_count, max_retry_count, created_at, updated_at) "
                + "VALUES (?, '100000001', 'EXTERNAL', 'http://127.0.0.1:9/downlink', 1, 'SENT', CURRENT_TIMESTAMP, 0, 5, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
            sentMsgId
        );
        insertMessage("MSG-OUTBOX-PEND-001", "CIM.003.002", "D", date, "GENERATED");
        Long pendingMsgId = jdbcTemplate.queryForObject(
            "SELECT id FROM sim_message WHERE message_id = 'MSG-OUTBOX-PEND-001'",
            Long.class
        );
        jdbcTemplate.update(
            "INSERT INTO sim_outbox (message_instance_id, target_participant_code, target_kind, endpoint_url, sequence_no, send_status, scheduled_at, retry_count, max_retry_count, created_at, updated_at) "
                + "VALUES (?, '100000001', 'EXTERNAL', 'http://127.0.0.1:9/downlink', 1, 'PENDING', CURRENT_TIMESTAMP, 0, 5, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
            pendingMsgId
        );
        // 广播报文 receiver=999999 和不参与核对的 CCM.005/PKM.003/CIM.001 应被排除
        insertMessage("MSG-NON-RECON-PKM", "PKM.003.001", "U", date, "COMPLETED");
        insertMessage("MSG-NON-RECON-CIM", "CIM.001.002", "D", date, "COMPLETED");
        MessageRecord broadcast = new MessageRecord();
        broadcast.setMessageCode("CCM.001.002");
        broadcast.setMessageVersion("002");
        broadcast.setDirection("D");
        broadcast.setLogicalDirection("EX_TO_ALL");
        broadcast.setSenderChannelCode("000000");
        broadcast.setReceiverChannelCode("999999");
        broadcast.setSenderParticipantCode("000000000");
        broadcast.setReceiverParticipantCode("999999999");
        broadcast.setMessageId("MSG-BROADCAST-999");
        broadcast.setMessageCreatedAt(date.atTime(10, 30));
        broadcast.setCorrelationId(UUID.randomUUID().toString());
        broadcast.setProcessingStatus("COMPLETED");
        broadcast.setVersionNo(0L);
        broadcast.setCreatedAt(LocalDateTime.now(clock));
        broadcast.setUpdatedAt(LocalDateTime.now(clock));
        messageMapper.insert(broadcast);

        FileJobRecord job = generationService.generate(
            FileGenerationService.MESSAGE_RECONCILIATION,
            date,
            "MANUAL",
            "核对已发送 Outbox 下行与排除清单",
            false
        );
        Map<String, Object> preview = previewService.preview(job.getId());
        String content = (String) preview.get("content");
        assertThat(content)
            .contains("MSG-OUTBOX-SENT-001")
            .doesNotContain("MSG-OUTBOX-PEND-001")
            .doesNotContain("MSG-NON-RECON-PKM")
            .doesNotContain("MSG-NON-RECON-CIM")
            .doesNotContain("MSG-BROADCAST-999");
    }

    @Test
    void previewsTarInnerFileAndEmptyCompletionMarker() {
        LocalDate date = LocalDate.now(clock);
        insertBill("PREVIEW-TAR-001", "已结清", 1, date);
        FileJobRecord tarJob = generationService.generate(
            "SETTLED_BILL",
            date,
            "MANUAL",
            "生成预览TAR",
            false
        );

        Map<String, Object> preview = previewService.preview(tarJob.getId());

        assertThat(preview)
            .containsEntry("container", "TAR")
            .containsEntry("contentType", "TEXT");
        assertThat((String) preview.get("innerFileName"))
            .startsWith("SETTLE_CD_DATA-")
            .endsWith(".dat");
        assertThat((String) preview.get("content")).contains("PREVIEW-TAR-001");

        FileJobRecord marker = persistArtifact(
            "COMPLETION_MARKER",
            date + "_SUC.chk",
            new byte[0]
        );
        assertThat(previewService.preview(marker.getId()))
            .containsEntry("available", true)
            .containsEntry("contentType", "EMPTY")
            .containsEntry("lineCount", 0);
    }

    @Test
    void previewsBinaryContentAndTruncatesOversizedText() {
        FileJobRecord binary = persistArtifact(
            "MESSAGE_RECONCILIATION",
            "binary.dat",
            new byte[] {0, 1, 2, 3}
        );
        Map<String, Object> binaryPreview = previewService.preview(binary.getId());

        assertThat(binaryPreview).containsEntry("contentType", "BINARY");
        assertThat(binaryPreview.get("content")).isNull();

        byte[] oversized = new byte[300000];
        Arrays.fill(oversized, (byte) 'A');
        FileJobRecord large = persistArtifact(
            "MESSAGE_RECONCILIATION",
            "large.dat",
            oversized
        );
        Map<String, Object> largePreview = previewService.preview(large.getId());

        assertThat(largePreview).containsEntry("contentType", "TEXT");
        assertThat(largePreview).containsEntry("truncated", true);
        assertThat(((String) largePreview.get("content")).length()).isEqualTo(262144);
    }

    /**
     * 直接写入不带产物的文件任务，用于覆盖预览的不可用分支。
     *
     * <p>实现要点：使用递增的合成序号插入任务，避免与生成服务创建的任务发生唯一键冲突。
     *
     * @param fileType 文件类型代码。
     * @param jobStatus 任务状态。
     * @return 已持久化的文件任务。
     */
    private FileJobRecord persistJob(String fileType, String jobStatus) {
        LocalDate date = LocalDate.now(clock);
        FileJobRecord job = new FileJobRecord();
        job.setFileType(fileType);
        job.setBusinessDate(date);
        job.setFormatVersion("1.0");
        job.setSequenceNo(syntheticSequence);
        syntheticSequence++;
        job.setRunMode("MANUAL");
        job.setJobStatus(jobStatus);
        job.setGenerationReason("预览边界测试");
        fileMapper.insertJob(job);
        return fileMapper.findJobById(job.getId());
    }

    /**
     * 直接写入带指定正文的文件产物，用于覆盖二进制、空文件和超大文本分支。
     *
     * <p>实现要点：先创建无产物任务，再写入摘要、字节数和可用状态一致的产物并回写任务关联。
     *
     * @param fileType 文件类型代码。
     * @param fileName 产物文件名。
     * @param content 产物原始字节。
     * @return 已关联产物的文件任务。
     */
    private FileJobRecord persistArtifact(
        String fileType,
        String fileName,
        byte[] content
    ) {
        FileJobRecord job = persistJob(fileType, "PLANNED");
        FileArtifactRecord artifact = new FileArtifactRecord();
        artifact.setFileJobId(job.getId());
        artifact.setFileType(fileType);
        artifact.setFormatVersion(job.getFormatVersion());
        artifact.setBusinessDate(job.getBusinessDate());
        artifact.setSequenceNo(job.getSequenceNo());
        artifact.setFileName(fileName);
        artifact.setStorageKind("DATABASE");
        artifact.setContent(content);
        artifact.setContentSha256(BatchFileCodec.sha256(content));
        artifact.setByteSize((long) content.length);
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
     * 插入指定业务日期和状态的测试报文。
     *
     * @param messageId 报文业务标识。
     * @param messageCode 报文编号。
     * @param direction 上行或下行标志。
     * @param date 业务日期。
     * @param status 处理状态。
     */
    private void insertMessage(
        String messageId,
        String messageCode,
        String direction,
        LocalDate date,
        String status
    ) {
        MessageRecord message = new MessageRecord();
        message.setMessageCode(messageCode);
        message.setMessageVersion("001");
        message.setDirection(direction);
        message.setLogicalDirection("U".equals(direction) ? "A_TO_EX" : "EX_TO_A");
        message.setSenderParticipantCode("U".equals(direction) ? "100000001" : "000000000");
        message.setReceiverParticipantCode("U".equals(direction) ? "000000000" : "100000001");
        message.setMessageId(messageId);
        message.setMessageCreatedAt(date.atTime(10, 30));
        message.setCorrelationId(UUID.randomUUID().toString());
        message.setProcessingStatus(status);
        message.setVersionNo(0L);
        message.setCreatedAt(LocalDateTime.now(clock));
        message.setUpdatedAt(LocalDateTime.now(clock));
        messageMapper.insert(message);
    }

    /**
     * 插入日终文件测试票据。
     *
     * @param packageNo 票据包号。
     * @param status 票据状态。
     * @param settledFlag 是否已结清。
     * @param date 业务日期。
     * @return 已持久化票据。
     */
    private BillRecord insertBill(
        String packageNo,
        String status,
        int settledFlag,
        LocalDate date
    ) {
        BillRecord bill = new BillRecord();
        bill.setPackageNo(packageNo);
        bill.setRangeStartNo(1L);
        bill.setRangeEndNo(50000L);
        bill.setMediaCode("ME02");
        bill.setBillType("AC01");
        bill.setBillSource("CS02");
        bill.setFaceAmount(new BigDecimal("500.00"));
        bill.setStandardAmount(new BigDecimal("0.01"));
        bill.setIssueDate(date.minusDays(20));
        bill.setDueDate(date);
        bill.setBillStatus(status);
        bill.setCirculationFlag("可流通");
        bill.setTransferabilityMark("EM00");
        bill.setCurrentHolderParticipantCode("100000001");
        bill.setCurrentHolderParticipantIdentifier("A-FILE");
        bill.setCurrentHolderChannelCode("100000");
        bill.setDrawerParticipantCode("100596001");
        bill.setDrawerParticipantIdentifier("ENT-FILE-DRAWER");
        bill.setDrawerChannelCode("100596");
        bill.setAcceptorParticipantCode("200000001");
        bill.setAcceptorParticipantIdentifier("B-FILE-ACCEPTOR");
        bill.setAcceptorChannelCode("200000");
        bill.setPayeeParticipantCode("100000001");
        bill.setPayeeParticipantIdentifier("A-FILE");
        bill.setPayeeChannelCode("100000");
        bill.setSplitFlag(1);
        bill.setFrozenFlag(0);
        bill.setStopPaymentFlag(0);
        bill.setSettledFlag(settledFlag);
        businessMapper.insertBill(bill);
        return businessMapper.findBillById(bill.getId());
    }
}
