package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.FileArtifactRecord;
import com.finance.billsim.domain.FileJobRecord;
import com.finance.billsim.domain.FileTransferRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.FileMapper;
import com.finance.billsim.service.FileGenerationService;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 票据到期相关日终文件的渠道拆分、通知范围和参与方字段回归测试。
 *
 * <p><b>职责契约：</b>测试边界：构造最小票据、付款和企业主数据，验证文件生成结果，
 * 不修改生产代码中的默认应答或业务日期。
 * <p><b>结构说明：</b>覆盖结清票据文件按渠道生成、付款人/收款人排除、到期历史行为文件
 * 日终校验和申请方/应答方直接主体识别代码。
 * <p><b>关键不变量：</b>同一渠道只收到一份文件；付款人和收款人渠道不得收到结清通知；
 * 10-7 字段 11/19 必须是参与者代码，企业明细只在命中主数据时填写。
 */
@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "spring.datasource.url=jdbc:h2:mem:billsim-p0-files;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
class MaturitySettlementFileConformanceTest {
    @Autowired
    private FileGenerationService generationService;

    @Autowired
    private FileMapper fileMapper;

    @Autowired
    private BusinessMapper businessMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private Clock clock;

    @Test
    void generatesSettledBillFileForNotifiedChannelButNotPayerOrPayee() {
        LocalDate date = LocalDate.now(clock).plusDays(1);
        BillRecord bill = insertBill("P0-SETTLE-001", date, "100596", "200000", "100000");
        insertPayment(bill, date, "200000", "100000", 9101L);

        List<FileJobRecord> jobs = generationService.generateSettledBillFiles(
            date,
            "TEST",
            "结清渠道测试",
            false
        );

        assertThat(jobs).hasSize(1);
        FileJobRecord job = jobs.get(0);
        assertThat(job.getFileName()).isEqualTo(
            "SETTLE_CD_DATA-100596-" + yyyymmdd(date) + ".tar"
        );
        assertThat(job.getRecordCount()).isEqualTo(1);
        assertThat(fileMapper.findArtifactByFileName(
            "SETTLE_CD_DATA-100000-" + yyyymmdd(date) + ".tar"
        )).isNull();
        assertThat(fileMapper.findArtifactByFileName(
            "SETTLE_CD_DATA-200000-" + yyyymmdd(date) + ".tar"
        )).isNull();
        assertThat(fileMapper.findTransfers(job.getArtifactId()))
            .singleElement()
            .satisfies(transfer -> {
                assertThat(transfer.getTransferType()).isEqualTo("PUSH");
                assertThat(transfer.getTargetParticipant()).isEqualTo("100596");
            });

        String[] fields = settledFields(job);
        assertThat(fields).containsExactly(
            bill.getPackageNo(),
            "000000000001,000000050000",
            "500.00",
            "0.01"
        );
    }

    @Test
    void generatesOneSettledBillFilePerNotifiedChannel() {
        LocalDate date = LocalDate.now(clock).plusDays(2);
        BillRecord bill = insertBill("P0-SETTLE-002", date, "100596", "200000", "100000");
        insertPayment(bill, date, "200000", "100000", 9102L);
        insertGuarantee(bill, "100597", "100596");

        List<FileJobRecord> jobs = generationService.generateSettledBillFiles(
            date,
            "TEST",
            "多渠道结清测试",
            false
        );

        assertThat(jobs).extracting(FileJobRecord::getFileName)
            .containsExactlyInAnyOrder(
                "SETTLE_CD_DATA-100596-" + yyyymmdd(date) + ".tar",
                "SETTLE_CD_DATA-100597-" + yyyymmdd(date) + ".tar"
            );
    }

    @Test
    void dayEndRequiresMaturityFilesGeneratedByDayStartBatchAndLinksAllChannels() {
        LocalDate date = LocalDate.now(clock).plusDays(3);
        BillRecord first = insertBill("P0-MAT-001", date, "100596", "200000", "100000");
        BillRecord second = insertBill("P0-MAT-002", date, "100596", "100597", "100000");
        insertEvent(first, date, "ACCEPTANCE_COMPLETED");
        insertEvent(second, date, "ACCEPTANCE_COMPLETED");

        Map<String, Object> before = generationService.generateDailySet(
            date,
            "日终校验前"
        );
        assertThat((List<?>) before.get("errors"))
            .extracting(error -> String.valueOf(
                ((Map<?, ?>) error).get("fileType")
            ))
            .contains("ACCEPTED_MATURITY_HISTORY");
        assertThat(before.get("completionMarker")).isNull();

        List<FileJobRecord> maturityJobs =
            generationService.generateMaturityHistory(date, "日初到期文件");
        assertThat(maturityJobs).hasSize(2);

        Map<String, Object> after = generationService.generateDailySet(
            date,
            "日终校验后"
        );
        assertThat((List<?>) after.get("errors")).isEmpty();
        assertThat(after.get("completionMarker")).isNotNull();
        assertThat((List<FileJobRecord>) after.get("files"))
            .extracting(FileJobRecord::getId)
            .contains(maturityJobs.get(0).getId(), maturityJobs.get(1).getId());
    }

    @Test
    void writesDirectPartyCodeAndEnterpriseDetailsIntoMaturityHistoryFile() {
        LocalDate date = LocalDate.now(clock).plusDays(4);
        long enterpriseId = insertEnterprise(
            "100596",
            "91310000TEST000001",
            "测试出票企业",
            "ENT-P0-DRAWER"
        );
        insertTicketAccount(enterpriseId, "100596", "TICKET-P0-001");
        insertSettlementAccount(
            enterpriseId,
            "100596",
            "测试出票企业",
            "BANK-P0-001",
            "000000023129"
        );
        BillRecord bill = insertBill(
            "P0-MAT-003",
            date,
            "100596",
            "200000",
            "100000"
        );
        jdbcTemplate.update(
            "UPDATE sim_bill SET drawer_participant_code = ?, "
                + "drawer_participant_identifier = ?, drawer_channel_code = ? WHERE id = ?",
            "000023129",
            "ENT-P0-DRAWER",
            "100596",
            bill.getId()
        );
        insertEvent(bill, date, "ACCEPTANCE_COMPLETED");

        List<FileJobRecord> jobs =
            generationService.generateMaturityHistory(date, "参与方字段测试");
        assertThat(jobs).hasSize(1);

        String[] fields = maturityFields(jobs.get(0));
        assertThat(fields).hasSize(38);
        assertThat(fields[9]).isEqualTo("100596");
        assertThat(fields[10]).isEqualTo("000023129");
        assertThat(fields[11]).isEqualTo("测试出票企业");
        assertThat(fields[12]).isEqualTo("91310000TEST000001");
        assertThat(fields[13]).isEqualTo("DT01");
        assertThat(fields[14]).isEqualTo("TICKET-P0-001");
        assertThat(fields[16]).isEqualTo("000023129");
        assertThat(fields[18]).isEqualTo("200000001");
    }

    @Test
    void generatesMessageReconciliationFilePerParticipantChannel() {
        LocalDate date = LocalDate.now(clock).plusDays(5);
        insertCompletedMessage("MSG-CH-A-001", "NES.006.001", "U", date, "100000001", "000000000");
        insertCompletedMessage("MSG-CH-B-001", "NES.006.001", "U", date, "000023229", "000000000");
        insertCompletedMessage("MSG-CH-B-002", "CIM.003.002", "D", date, "000000000", "000023229");

        Map<String, Object> result = generationService.generateDailySet(date, "渠道报文对账测试");
        List<FileJobRecord> messageFiles = filesOfType(result, "MESSAGE_RECONCILIATION");

        assertThat(messageFiles).extracting(FileJobRecord::getFileName)
            .containsExactlyInAnyOrder(
                "DRAFTLIST-100000-" + yyyymmdd(date) + "-0000000001.dat",
                "DRAFTLIST-100597-" + yyyymmdd(date) + "-0000000002.dat"
            );
        FileJobRecord channelA = messageFiles.stream()
            .filter(file -> file.getFileName().contains("-100000-"))
            .findFirst()
            .orElseThrow(AssertionError::new);
        FileJobRecord channelC = messageFiles.stream()
            .filter(file -> file.getFileName().contains("-100597-"))
            .findFirst()
            .orElseThrow(AssertionError::new);
        String textA = new String(
            fileMapper.findArtifactById(channelA.getArtifactId()).getContent(),
            StandardCharsets.UTF_8
        );
        String textC = new String(
            fileMapper.findArtifactById(channelC.getArtifactId()).getContent(),
            StandardCharsets.UTF_8
        );
        assertThat(textA).contains("MSG-CH-A-001").doesNotContain("MSG-CH-B-001");
        assertThat(textC).contains("MSG-CH-B-001", "MSG-CH-B-002").doesNotContain("MSG-CH-A-001");
        assertThat(textC.split("\\r\\n")[0]).startsWith("100597");

        generationService.download(channelC.getId(), "");
        assertThat(fileMapper.findTransfers(channelC.getArtifactId()))
            .filteredOn(transfer -> "DOWNLOAD".equals(transfer.getTransferType()))
            .extracting(FileTransferRecord::getTargetParticipant)
            .contains("100597");
    }

    @Test
    void generatesClearingDetailAndBatchPredictionPerChannel() {
        LocalDate date = LocalDate.now(clock).plusDays(6);
        insertClearingRequest("CLR-CH-001", date, "100000001", "200000001", "SUCCEEDED");
        insertClearingRequest("CLR-CH-002", date, "000023129", "000023229", "QUEUED");

        Map<String, Object> result = generationService.generateDailySet(date, "渠道清算文件测试");
        List<FileJobRecord> clearingFiles = filesOfType(result, "CLEARING_SETTLEMENT_DETAIL");
        List<FileJobRecord> predictionFiles = filesOfType(result, "BATCH_CLEARING_PREDICTION");

        assertThat(clearingFiles).extracting(FileJobRecord::getFileName)
            .contains(
                "CDCS_STL_DETAIL_DATA-100000-" + yyyymmdd(date) + ".dat",
                "CDCS_STL_DETAIL_DATA-200000-" + yyyymmdd(date) + ".dat",
                "CDCS_STL_DETAIL_DATA-100596-" + yyyymmdd(date) + ".dat",
                "CDCS_STL_DETAIL_DATA-100597-" + yyyymmdd(date) + ".dat"
            );
        FileJobRecord clearingA = clearingFiles.stream()
            .filter(file -> file.getFileName().contains("-100000-"))
            .findFirst()
            .orElseThrow(AssertionError::new);
        String textA = new String(
            fileMapper.findArtifactById(clearingA.getArtifactId()).getContent(),
            StandardCharsets.UTF_8
        );
        assertThat(textA).contains("CLR-CH-001", "PR01").doesNotContain("CLR-CH-002");

        assertThat(predictionFiles).extracting(FileJobRecord::getFileName)
            .contains(
                "CDCS_BAT_CLR_CAL_CHECK-100596-" + yyyymmdd(date) + ".dat",
                "CDCS_BAT_CLR_CAL_CHECK-100597-" + yyyymmdd(date) + ".dat"
            );
        FileJobRecord predictionC = predictionFiles.stream()
            .filter(file -> file.getFileName().contains("-100596-"))
            .findFirst()
            .orElseThrow(AssertionError::new);
        String predictionText = new String(
            fileMapper.findArtifactById(predictionC.getArtifactId()).getContent(),
            StandardCharsets.UTF_8
        );
        assertThat(predictionText).contains("100596", "000023129");
    }

    @Test
    void generatesPromptPaymentUnpaidFilePerNotifiedChannel() {
        LocalDate date = LocalDate.now(clock).plusDays(7);
        BillRecord bill = insertBill("P0-UNPAID-CH-001", date, "100596", "200000", "100000");
        insertGuarantee(bill, "100597", "100596");
        jdbcTemplate.update(
            "UPDATE sim_bill SET bill_status = ?, settled_flag = 0 WHERE id = ?",
            "已拒付",
            bill.getId()
        );

        Map<String, Object> result = generationService.generateDailySet(date, "渠道拒付文件测试");
        List<FileJobRecord> unpaidFiles = filesOfType(result, "PROMPT_PAYMENT_UNPAID");

        assertThat(unpaidFiles).extracting(FileJobRecord::getFileName)
            .containsExactlyInAnyOrder(
                "DUE_PREST_UNPAID-100596-" + yyyymmdd(date) + ".tar",
                "DUE_PREST_UNPAID-100597-" + yyyymmdd(date) + ".tar"
            );
    }

    @SuppressWarnings("unchecked")
    private List<FileJobRecord> filesOfType(Map<String, Object> result, String fileType) {
        return ((List<FileJobRecord>) result.get("files")).stream()
            .filter(file -> fileType.equals(file.getFileType()))
            .collect(java.util.stream.Collectors.toList());
    }

    private void insertCompletedMessage(
        String messageId,
        String messageCode,
        String direction,
        LocalDate date,
        String senderParticipant,
        String receiverParticipant
    ) {
        jdbcTemplate.update(
            "INSERT INTO sim_message ("
                + "message_code, message_version, direction, logical_direction, "
                + "message_id, message_created_at, correlation_id, "
                + "sender_participant_code, receiver_participant_code, "
                + "processing_status, version_no, created_at, updated_at"
                + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
            messageCode,
            "001",
            direction,
            "U".equals(direction) ? "A_TO_EX" : "EX_TO_A",
            messageId,
            date.atTime(10, 30),
            java.util.UUID.randomUUID().toString(),
            senderParticipant,
            receiverParticipant,
            "COMPLETED",
            0L
        );
    }

    private void insertClearingRequest(
        String deliveryOrderNo,
        LocalDate date,
        String debtorParticipant,
        String creditorParticipant,
        String status
    ) {
        jdbcTemplate.update(
            "INSERT INTO sim_clearing_request ("
                + "payment_id, delivery_order_no, request_no, settlement_type, "
                + "settlement_mode, clearing_type, settlement_amount, package_no, "
                + "debtor_participant_code, creditor_participant_code, "
                + "clearing_status, created_at, updated_at"
                + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
            99L,
            deliveryOrderNo,
            deliveryOrderNo,
            "RE2011",
            "ST01",
            "CT01",
            new BigDecimal("100.00"),
            "P0-CLR-" + deliveryOrderNo,
            debtorParticipant,
            creditorParticipant,
            status,
            date.atTime(11, 0),
            date.atTime(11, 0)
        );
    }

    private BillRecord insertBill(
        String packageNo,
        LocalDate date,
        String drawerChannel,
        String acceptorChannel,
        String holderChannel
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
        bill.setBillStatus("已结清");
        bill.setCirculationFlag("已结束");
        bill.setTransferabilityMark("EM00");
        bill.setCurrentHolderParticipantCode("100000001");
        bill.setCurrentHolderParticipantIdentifier("HOLDER-P0");
        bill.setCurrentHolderChannelCode(holderChannel);
        bill.setDrawerParticipantCode("000023129");
        bill.setDrawerParticipantIdentifier("DRAWER-P0");
        bill.setDrawerChannelCode(drawerChannel);
        bill.setAcceptorParticipantCode(acceptorChannel + "001");
        bill.setAcceptorParticipantIdentifier("ACCEPTOR-P0");
        bill.setAcceptorChannelCode(acceptorChannel);
        bill.setPayeeParticipantCode("100000001");
        bill.setPayeeParticipantIdentifier("PAYEE-P0");
        bill.setPayeeChannelCode(holderChannel);
        bill.setSplitFlag(1);
        bill.setFrozenFlag(0);
        bill.setStopPaymentFlag(0);
        bill.setSettledFlag(1);
        businessMapper.insertBill(bill);
        return businessMapper.findBillById(bill.getId());
    }

    private void insertPayment(
        BillRecord bill,
        LocalDate date,
        String payerChannel,
        String receiverChannel,
        Long applicationMessageId
    ) {
        jdbcTemplate.update(
            "INSERT INTO sim_payment ("
                + "business_case_id, application_message_instance_id, payment_type, "
                + "bill_id, package_no, subrange, payment_amount, standard_amount, "
                + "settlement_mode, clearing_type, settlement_date, "
                + "payer_channel_code, payer_participant_code, receiver_channel_code, "
                + "receiver_participant_code, original_bill_status, "
                + "original_circulation_flag, payment_status, version_no, "
                + "created_at, updated_at"
                + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, "
                + "CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
            1L,
            applicationMessageId,
            "PROMPT",
            bill.getId(),
            bill.getPackageNo(),
            "000000000001,000000050000",
            new BigDecimal("500.00"),
            new BigDecimal("0.01"),
            "SM01",
            "CT01",
            date,
            payerChannel,
            payerChannel + "001",
            receiverChannel,
            receiverChannel + "001",
            "已收票",
            "可流通",
            "COMPLETED",
            0L
        );
    }

    private void insertEvent(BillRecord bill, LocalDate date, String eventType) {
        jdbcTemplate.update(
            "INSERT INTO sim_bill_state_event ("
                + "bill_id, event_type, old_bill_status, new_bill_status, "
                + "old_circulation_flag, new_circulation_flag, event_time, "
                + "operator_type, operator_id"
                + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
            bill.getId(),
            eventType,
            "已收票",
            "已结清",
            "可流通",
            "已结束",
            LocalDateTime.now(clock),
            "SYSTEM",
            "p0-test"
        );
    }

    private void insertGuarantee(BillRecord bill, String guarantorChannel, String guaranteedChannel) {
        jdbcTemplate.update(
            "INSERT INTO sim_guarantee ("
                + "business_case_id, application_message_instance_id, bill_id, "
                + "package_no, guarantee_amount, standard_amount, "
                + "guaranteed_party_channel_code, guarantor_channel_code, "
                + "original_bill_status, original_circulation_flag, application_status"
                + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
            2L,
            9201L,
            bill.getId(),
            bill.getPackageNo(),
            new BigDecimal("500.00"),
            new BigDecimal("0.01"),
            guaranteedChannel,
            guarantorChannel,
            "已收票",
            "可流通",
            "ACCEPTED"
        );
    }

    private long insertEnterprise(
        String channel,
        String socCode,
        String name,
        String subjectIdentifier
    ) {
        jdbcTemplate.update(
            "INSERT INTO sim_enterprise_customer ("
                + "business_channel_code, soc_code, customer_name, "
                + "subject_identifier, customer_status, reported_date, version_no"
                + ") VALUES (?, ?, ?, ?, ?, ?, ?)",
            channel,
            socCode,
            name,
            subjectIdentifier,
            "ACTIVE",
            LocalDate.now(clock),
            0L
        );
        return jdbcTemplate.queryForObject(
            "SELECT id FROM sim_enterprise_customer WHERE "
                + "business_channel_code = ? AND subject_identifier = ?",
            Long.class,
            channel,
            subjectIdentifier
        );
    }

    private void insertTicketAccount(long enterpriseId, String channel, String accountNo) {
        jdbcTemplate.update(
            "INSERT INTO sim_enterprise_ticket_account ("
                + "enterprise_id, business_channel_code, account_no, "
                + "account_status, version_no"
                + ") VALUES (?, ?, ?, ?, ?)",
            enterpriseId,
            channel,
            accountNo,
            "ACTIVE",
            0L
        );
    }

    private void insertSettlementAccount(
        long enterpriseId,
        String channel,
        String accountName,
        String accountNo,
        String openBankId
    ) {
        jdbcTemplate.update(
            "INSERT INTO sim_enterprise_settlement_account ("
                + "enterprise_id, business_channel_code, account_name, account_no, "
                + "open_bank_id, registration_date, account_status, version_no"
                + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
            enterpriseId,
            channel,
            accountName,
            accountNo,
            openBankId,
            LocalDate.now(clock),
            "ACTIVE",
            0L
        );
    }

    private String[] settledFields(FileJobRecord job) {
        FileArtifactRecord artifact = fileMapper.findArtifactById(job.getArtifactId());
        String content = innerText(artifact.getContent());
        String[] lines = content.split("\r\n", -1);
        assertThat(lines).isNotEmpty();
        return lines[0].split("\u001b", -1);
    }

    private String[] maturityFields(FileJobRecord job) {
        FileArtifactRecord artifact = fileMapper.findArtifactById(job.getArtifactId());
        String content = innerText(artifact.getContent());
        String[] lines = content.split("\r\n", -1);
        assertThat(lines).isNotEmpty();
        return lines[0].split("\u001b", -1);
    }

    private String innerText(byte[] tar) {
        String sizeText = new String(
            Arrays.copyOfRange(tar, 124, 136),
            StandardCharsets.US_ASCII
        ).replace("\0", "").trim();
        int size = Integer.parseInt(sizeText, 8);
        return new String(
            Arrays.copyOfRange(tar, 512, 512 + size),
            StandardCharsets.UTF_8
        );
    }

    private String yyyymmdd(LocalDate date) {
        return date.toString().replace("-", "");
    }
}
