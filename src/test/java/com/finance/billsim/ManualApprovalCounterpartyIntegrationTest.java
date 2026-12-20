package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.service.BusinessInitiationAccount;
import com.finance.billsim.service.BusinessInitiationBill;
import com.finance.billsim.service.BusinessInitiationService;
import com.finance.billsim.service.InboundResult;
import com.finance.billsim.service.ManualApprovalService;
import com.finance.billsim.service.ResponsePolicyService;
import com.finance.billsim.web.BusinessInitiationRequest;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * 人工应答的签名机构回归测试。
 *
 * <p><b>职责契约：</b>待签收方可能是虚拟机构 B，也可能是 100596/100598 这类动态报备渠道。
 * 人工同意必须由业务案例的对手机构签名，否则 CIM004 会因“签收机构与待办任务不匹配”被拒，
 * 待办永远留在列表里，这也是本类要守住的回归点。
 */
@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "simulator.downlink-endpoint-url=http://127.0.0.1:9/ticket-system/downlink",
    "spring.datasource.url=jdbc:h2:mem:billsim-approval-counterparty;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
class ManualApprovalCounterpartyIntegrationTest {
    @Autowired
    private BusinessInitiationService initiationService;

    @Autowired
    private ManualApprovalService manualApprovalService;

    @Autowired
    private ResponsePolicyService responsePolicyService;

    @Autowired
    private BusinessMapper businessMapper;

    @Autowired
    private MessageMapper messageMapper;

    /**
     * 关闭自动应答后，对手机构在动态报备渠道的提示承兑必须能被人为同意并关闭待办。
     *
     * <p>实现要点：出票人在 100596、承兑人在 100598，人工同意后 CIM004 由 100598 签名，
     * 待办从列表消失且票据进入已承兑。
     */
    @Test
    void completesManualAcceptanceSignedByCounterpartyChannel() {
        responsePolicyService.setAutoRespond(false);
        try {
            BusinessInitiationAccount drawer = account("100596", true);
            BusinessInitiationAccount acceptor = account("100598", false);
            BusinessInitiationAccount payee = account("100597", true);
            BusinessInitiationBill bill = issueBill(
                "205.00",
                drawer,
                acceptor,
                payee
            );

            BusinessInitiationRequest acceptance = new BusinessInitiationRequest();
            acceptance.setBusinessCode("ACCEPTANCE");
            acceptance.setInitiatorChannelCode(drawer.getChannelCode());
            acceptance.setInitiatorParticipantCode(drawer.getParticipantCode());
            acceptance.setBillId(bill.getId());
            initiationService.initiate(acceptance);

            Long taskId = pendingTaskId(bill.getPackageNo());

            InboundResult decision = manualApprovalService.decide(
                taskId,
                true,
                "渠道人工签收"
            );

            assertThat(decision.getStatus()).isEqualTo("COMPLETED");
            assertThat(decision.getResultMessage()).contains("manual approval");
            assertThat(manualApprovalService.pending())
                .noneMatch(row -> bill.getPackageNo().equals(text(row, "package_no")));
            BillRecord accepted = businessMapper.findBillById(bill.getId());
            assertThat(accepted.getBillStatus()).isEqualTo("已承兑");
            assertThat(accepted.getCirculationFlag()).isEqualTo("待收票");
        } finally {
            responsePolicyService.setAutoRespond(true);
        }
    }

    /**
     * 同渠道业务的签收渠道必须按申请方实际渠道解析，不能固定成机构 A。
     *
     * <p>实现要点：出票人与承兑人同在 100596 时，提示承兑形成"同机构"业务案例；人工同意
     * 后 CIM004 由 100596 签名。修复前签收门把同机构等同机构 A，报文会被
     * "签收机构与待办任务不匹配"拒绝，待办永远留在列表里。
     */
    @Test
    void completesSameChannelAcceptanceSignedByNonParticipantChannel() {
        BusinessInitiationAccount drawer = account("100596", true);
        BusinessInitiationAccount acceptor = account("100596", false);
        BusinessInitiationAccount payee = account("100597", true);

        BusinessInitiationBill bill = issueBill(
            "211.00",
            drawer,
            acceptor,
            payee
        );

        BusinessInitiationRequest acceptance = new BusinessInitiationRequest();
        acceptance.setBusinessCode("ACCEPTANCE");
        acceptance.setInitiatorChannelCode(drawer.getChannelCode());
        acceptance.setInitiatorParticipantCode(drawer.getParticipantCode());
        acceptance.setBillId(bill.getId());
        InboundResult application = initiationService.initiate(acceptance);
        assertThat(application.getStatus()).isEqualTo("APPLICATION_ACCEPTED");

        Long taskId = pendingTaskId(bill.getPackageNo());
        InboundResult decision = manualApprovalService.decide(
            taskId,
            true,
            "同渠道人工签收"
        );

        assertThat(decision.getStatus()).isEqualTo("COMPLETED");
        assertThat(decision.getResultMessage()).contains("manual approval");
        assertThat(manualApprovalService.pending())
            .noneMatch(row -> bill.getPackageNo().equals(text(row, "package_no")));
        BillRecord accepted = businessMapper.findBillById(bill.getId());
        assertThat(accepted.getBillStatus()).isEqualTo("已承兑");
        assertThat(accepted.getCirculationFlag()).isEqualTo("待收票");
        MessageRecord response = messageMapper
            .findByCorrelationId(application.getTraceId()).stream()
            .filter(message -> "CIM.004.002".equals(message.getMessageCode()))
            .filter(message -> "U".equals(message.getDirection()))
            .findFirst()
            .orElseThrow(AssertionError::new);
        assertThat(response.getSenderChannelCode()).isEqualTo("100596");
    }

    private BusinessInitiationAccount account(String channel, boolean enterprise) {
        return initiationService.accounts().stream()
            .filter(account -> channel.equals(account.getChannelCode())
                && account.isEnterprise() == enterprise)
            .findFirst()
            .orElseThrow(AssertionError::new);
    }

    private BusinessInitiationBill issueBill(
        String amount,
        BusinessInitiationAccount drawer,
        BusinessInitiationAccount acceptor,
        BusinessInitiationAccount payee
    ) {
        BusinessInitiationRequest issue = new BusinessInitiationRequest();
        issue.setBusinessCode("ISSUE");
        issue.setInitiatorChannelCode(drawer.getChannelCode());
        issue.setInitiatorParticipantCode(drawer.getParticipantCode());
        issue.setReceiverChannelCode(acceptor.getChannelCode());
        issue.setReceiverParticipantCode(acceptor.getParticipantCode());
        issue.setPayeeChannelCode(payee.getChannelCode());
        issue.setPayeeParticipantCode(payee.getParticipantCode());
        issue.setAmount(new BigDecimal(amount));
        issue.setDueDate(LocalDate.now().plusMonths(3).toString());
        issue.setSplitFlag("1");
        issue.setTransferabilityMark("EM00");
        assertThat(initiationService.initiate(issue).getStatus()).isEqualTo("COMPLETED");

        return initiationService.bills(
            "ACCEPTANCE",
            drawer.getChannelCode(),
            drawer.getParticipantCode()
        ).stream()
            .filter(item -> item.getFaceAmount().compareTo(new BigDecimal(amount)) == 0)
            .findFirst()
            .orElseThrow(AssertionError::new);
    }

    private Long pendingTaskId(String packageNo) {
        return manualApprovalService.pending().stream()
            .filter(row -> packageNo.equals(text(row, "package_no")))
            .map(row -> Long.valueOf(text(row, "task_id")))
            .findFirst()
            .orElseThrow(() -> new AssertionError("未生成人工应答待办：" + packageNo));
    }

    private static String text(Map<String, Object> row, String name) {
        Object value = row.get(name);
        if (value == null) {
            value = row.get(name.toUpperCase());
        }
        return value == null ? null : String.valueOf(value);
    }
}
