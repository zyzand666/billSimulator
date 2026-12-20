package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.ProtocolFailureRecord;
import com.finance.billsim.domain.ProtocolFailureSummary;
import com.finance.billsim.persistence.mapper.SimulationMapper;
import com.finance.billsim.service.ProtocolFailureReprocessService;
import com.finance.billsim.service.ProtocolFailureRecorder;
import com.finance.billsim.service.ProtocolReprocessResult;
import com.finance.billsim.service.SampleApprovalService;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "simulator.approval-scheduler-enabled=false",
    "spring.datasource.url=jdbc:h2:mem:billsim-reprocess;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
class ProtocolFailureReprocessIntegrationTest {

    @Autowired
    private SampleApprovalService sampleApprovalService;

    @Autowired
    private SimulationMapper simulationMapper;

    @Autowired
    private ProtocolFailureReprocessService reprocessService;

    @Autowired
    private ProtocolFailureRecorder failureRecorder;

    @Test
    void replaysStoredPayloadAndKeepsAttemptHistory() {
        BillRecord bill = sampleApprovalService.issueAcceptedBill(true);
        byte[] payload = sampleApprovalService.collectionPayload(bill.getPackageNo());
        Long failureId = insertFailure(payload, "XSD_TEST", "测试异常原始报文");
        assertThat(simulationMapper.countProtocolFailures(
            "", "", "", null, null, "", "", "", "", "", "", null, null))
            .isGreaterThanOrEqualTo(1);
        assertThat(simulationMapper.findProtocolFailurePage(
            0,
            20,
            "",
            "",
            "",
            1L,
            30000L,
            "",
            "",
            "",
            "",
            "",
            "",
            null,
            null
        )).isNotNull();
        List<ProtocolFailureRecord> failurePage = simulationMapper.findProtocolFailurePage(
            0,
            20,
            "NES.003",
            "NES.002",
            "500000000000000000000000000001",
            null,
            null,
            "",
            "",
            "",
            "UNRESOLVED",
            "测试异常原始报文",
            "",
            null,
            null
        );
        assertThat(failurePage)
            .extracting(ProtocolFailureRecord::getId)
            .contains(failureId);
        ProtocolFailureRecord enriched = failurePage.stream()
            .filter(record -> failureId.equals(record.getId()))
            .findFirst()
            .orElse(null);
        // 异常分页按定长报文头解析方向，且不返回二进制 rawTransportBytes，改以 hasRawPayload 标识。
        assertThat(enriched).isNotNull();
        assertThat(enriched.getSenderChannelCode()).isNotBlank();
        assertThat(enriched.getReceiverChannelCode()).isNotNull();
        assertThat(enriched.getHeaderDirection()).isIn("U", "D");
        assertThat(enriched.getSenderDisplayName()).isNotBlank();
        assertThat(enriched.getHasRawPayload()).isEqualTo(1);
        assertThat(enriched.getRawTransportBytes()).isNull();
        assertThat(enriched.getReprocessedMessageId()).isNull();

        ProtocolReprocessResult first = reprocessService.reprocess(failureId);

        assertThat(first.getStatus()).isEqualTo("REPROCESSED");
        assertThat(first.getMessageInstanceId()).isNotNull();
        assertThat(first.getAttempt().getAttemptNo()).isEqualTo(1);
        ProtocolFailureRecord updated =
            simulationMapper.findProtocolFailureById(failureId);
        assertThat(updated.getResolutionStatus()).isEqualTo("REPROCESSED");
        assertThat(updated.getReprocessCount()).isEqualTo(1);

        List<ProtocolFailureRecord> reprocessedPage = simulationMapper.findProtocolFailurePage(
            0,
            20,
            "",
            "",
            "",
            null,
            null,
            "",
            "",
            "",
            "REPROCESSED",
            "XSD_TEST",
            enriched.getSenderChannelCode(),
            null,
            null
        );
        ProtocolFailureRecord reprocessedRow = reprocessedPage.stream()
            .filter(record -> failureId.equals(record.getId()))
            .findFirst()
            .orElse(null);
        assertThat(reprocessedRow).isNotNull();
        assertThat(reprocessedRow.getReprocessedMessageId())
            .isEqualTo(first.getMessageInstanceId());

        ProtocolReprocessResult duplicate = reprocessService.reprocess(failureId);
        // 同一消息已成功入站后再次补收：识别为“已处理”，不再伪装成新的失败。
        assertThat(duplicate.getStatus()).isEqualTo("ALREADY_PROCESSED");
        assertThat(duplicate.getMessageInstanceId()).isNotNull();
        assertThat(duplicate.getAttempt().getResultCode())
            .isEqualTo("DUPLICATE_MESSAGE_ID");
        assertThat(duplicate.getAttempt().getAttemptNo()).isEqualTo(2);
        assertThat(reprocessService.attempts(failureId)).hasSize(2);
    }

    @Test
    void recordsFailedAttemptWhenOriginalPayloadIsStillInvalid() {
        long failureCountBefore =
            simulationMapper.countProtocolFailures(
                "", "", "", null, null, "", "", "", "", "", "", null, null);
        Long failureId = insertFailure(
            "INVALID-PAYLOAD".getBytes(StandardCharsets.UTF_8),
            "HEADER_TOO_SHORT",
            "原始报文长度不足"
        );
        long failureCountAfterInsert =
            simulationMapper.countProtocolFailures(
                "", "", "", null, null, "", "", "", "", "", "", null, null);

        ProtocolReprocessResult result = reprocessService.reprocess(failureId);

        assertThat(result.getStatus()).isEqualTo("STILL_FAILED");
        assertThat(result.getAttempt().getResultCode())
            .isEqualTo("HEADER_TOO_SHORT");
        assertThat(reprocessService.attempts(failureId)).hasSize(1);
        assertThat(simulationMapper.findProtocolFailureById(failureId)
            .getResolutionStatus()).isEqualTo("STILL_FAILED");
        assertThat(simulationMapper.countProtocolFailures(
            "", "", "", null, null, "", "", "", "", "", "", null, null))
            .isEqualTo(failureCountAfterInsert)
            .isEqualTo(failureCountBefore + 1);
    }

    @Test
    void recordsUnexpectedProcessingErrorForExceptionPage() {
        byte[] payload = "UNEXPECTED-ERROR-PAYLOAD".getBytes(StandardCharsets.UTF_8);

        failureRecorder.recordUnexpected(
            payload,
            null,
            null,
            new IllegalStateException("模拟系统处理异常")
        );

        ProtocolFailureRecord failure =
            simulationMapper.findRecentProtocolFailures(1).get(0);
        assertThat(failure.getFailureStage()).isEqualTo("SYSTEM");
        assertThat(failure.getErrorCode()).isEqualTo("INTERNAL_PROCESSING_ERROR");
        assertThat(failure.getErrorMessage()).contains("模拟系统处理异常");
        assertThat(failure.getRawTransportBytes()).isEqualTo(payload);

        ProtocolFailureSummary summary = simulationMapper.summarizeProtocolFailures(
            "", "", "", null, null, "", "", "模拟系统处理异常", "", null, null
        );
        assertThat(summary).isNotNull();
        assertThat(summary.getTotal()).isGreaterThanOrEqualTo(1L);
        assertThat(summary.getUnresolved()).isGreaterThanOrEqualTo(1L);
        assertThat(summary.getSystem()).isGreaterThanOrEqualTo(1L);
        assertThat(simulationMapper.countProtocolFailures(
            "", "", "", null, null, "", "", "SYSTEM", "UNRESOLVED", "模拟系统处理异常", "", null, null
        )).isGreaterThanOrEqualTo(1L);
    }

    private Long insertFailure(
        byte[] payload,
        String errorCode,
        String errorMessage
    ) {
        ProtocolFailureRecord failure = new ProtocolFailureRecord();
        failure.setCorrelationId(UUID.randomUUID().toString());
        failure.setMessageCode("NES.003.001");
        // 异常现场的 message_id 必须与载荷里的 MsgId 一致，补收时才能识别“已入站”。
        failure.setMessageId(messageIdOf(payload));
        failure.setOriginalMessageId("100000100000001202611120000000000");
        failure.setOriginalMessageCode("NES.002.001");
        failure.setBusinessPackageNo("500000000000000000000000000001");
        failure.setFailureStage("TEST");
        failure.setErrorCode(errorCode);
        failure.setErrorMessage(errorMessage);
        failure.setRawTransportBytes(payload);
        if (payload.length > 191) {
            failure.setRawHeader(new String(
                Arrays.copyOfRange(payload, 0, 191),
                StandardCharsets.US_ASCII
            ));
            failure.setRawXml(new String(
                Arrays.copyOfRange(payload, 191, payload.length),
                StandardCharsets.UTF_8
            ));
        }
        simulationMapper.insertProtocolFailure(failure);
        return failure.getId();
    }

    /**
     * 从完整传输报文字节中提取 XML 里的消息 ID。
     *
     * <p>实现要点：载荷前 191 字节是定长头，按 UTF-8 解码后正则匹配 {@code MsgId/Id}；
     * 匹配不到时回退为空串，由调用方按“无法识别”处理。
     *
     * @param payload 完整传输报文字节。
     *
     * @return 返回报文 XML 中的消息 ID。
     */
    private String messageIdOf(byte[] payload) {
        String text = new String(payload, StandardCharsets.UTF_8);
        java.util.regex.Matcher matcher = java.util.regex.Pattern
            .compile("<MsgId>\\s*<Id>([^<]+)</Id>")
            .matcher(text);
        return matcher.find() ? matcher.group(1).trim() : "";
    }
}
