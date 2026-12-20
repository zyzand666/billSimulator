package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.service.BusinessInitiationAccount;
import com.finance.billsim.service.BusinessInitiationBill;
import com.finance.billsim.service.BusinessInitiationBillPage;
import com.finance.billsim.service.BusinessInitiationDefinition;
import com.finance.billsim.service.BusinessInitiationService;
import com.finance.billsim.service.InitiationSummaryCache;
import com.finance.billsim.web.BusinessInitiationRequest;
import java.math.BigDecimal;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

/**
 * 业务发起聚合统计、事务感知缓存失效、分页搜索与大票量性能回归测试。
 */
@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "simulator.downlink-endpoint-url=http://127.0.0.1:9/ticket-system/downlink",
    "spring.datasource.url=jdbc:h2:mem:billsim-initiation-perf;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
@AutoConfigureMockMvc
class BusinessInitiationPerformanceIntegrationTest {

    @Autowired
    private BusinessInitiationService initiationService;

    @Autowired
    private InitiationSummaryCache summaryCache;

    @Autowired
    private BusinessMapper businessMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private MockMvc mockMvc;

    @Test
    void supportsNonBlockingCatalogCountsCacheInvalidationAndPagedSearchAtScale() throws Exception {
        BusinessInitiationAccount drawer = account("100596", true);
        BusinessInitiationAccount acceptor = account("100598", false);
        BusinessInitiationAccount payee = account("100597", true);

        // 1. 静态目录 includeCounts=false 返回 16 类业务且不带计数
        mockMvc.perform(get("/api/business-initiation/catalog").param("includeCounts", "false"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(16))
            .andExpect(jsonPath("$[2].eligibleBillCount").doesNotExist());

        Map<String, Integer> beforeCounts = initiationService.counts();
        int endorsementBefore = beforeCounts.getOrDefault("ENDORSEMENT", 0);
        int payeeBefore = initiationService.bills(
            "ENDORSEMENT",
            payee.getChannelCode(),
            payee.getParticipantCode()
        ).size();

        // 2. 通过正常业务流三合一出票，验证拦截器自动失效缓存并即时反映新计数
        BusinessInitiationRequest threeInOne = new BusinessInitiationRequest();
        threeInOne.setBusinessCode("THREE_IN_ONE");
        threeInOne.setInitiatorChannelCode(drawer.getChannelCode());
        threeInOne.setInitiatorParticipantCode(drawer.getParticipantCode());
        threeInOne.setReceiverChannelCode(acceptor.getChannelCode());
        threeInOne.setReceiverParticipantCode(acceptor.getParticipantCode());
        threeInOne.setPayeeChannelCode(payee.getChannelCode());
        threeInOne.setPayeeParticipantCode(payee.getParticipantCode());
        threeInOne.setAmount(new BigDecimal("8888.88"));
        threeInOne.setDueDate(LocalDate.now().plusMonths(4).toString());
        threeInOne.setSplitFlag("1");
        threeInOne.setTransferabilityMark("EM00");
        String focusPkg = initiationService.initiateThreeInOne(threeInOne).getPackageNo();
        assertThat(focusPkg).isNotBlank();

        Map<String, Integer> afterOne = initiationService.counts();
        assertThat(afterOne.get("ENDORSEMENT")).isEqualTo(endorsementBefore + 1);
        assertThat(afterOne.get("DISCOUNT")).isEqualTo(endorsementBefore + 1);
        assertThat(afterOne.get("PLEDGE")).isEqualTo(endorsementBefore + 1);

        // 3. 批量写入 2,500 张票据（2,000 张活跃可流通 + 500 张已结清冷数据）验证大票量性能与分页检索
        final int activeBatch = 2000;
        final int settledBatch = 500;
        final LocalDate issueDate = LocalDate.now();
        final LocalDate dueDate = issueDate.plusMonths(3);
        final LocalDate specialDueDate = issueDate.plusDays(45);
        jdbcTemplate.batchUpdate(
            "INSERT INTO sim_bill ("
                + "package_no, range_start_no, range_end_no, media_code, bill_type, bill_source, "
                + "face_amount, standard_amount, issue_date, due_date, bill_status, circulation_flag, "
                + "risk_status, transferability_mark, current_holder_participant_code, "
                + "current_holder_participant_identifier, current_holder_channel_code, "
                + "drawer_participant_code, drawer_participant_identifier, drawer_channel_code, "
                + "acceptor_participant_code, acceptor_participant_identifier, acceptor_channel_code, "
                + "payee_participant_code, payee_participant_identifier, payee_channel_code, "
                + "split_flag, frozen_flag, stop_payment_flag, settled_flag, overdue_flag, "
                + "version_no, created_at, updated_at"
                + ") VALUES ("
                + "?, 1, 100000, 'ME02', 'AC01', 'CS01', ?, 0.01, ?, ?, ?, ?, 'RS00', 'EM00', "
                + "?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 1, 0, 0, ?, 0, 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP"
                + ")",
            new BatchPreparedStatementSetter() {
                @Override
                public void setValues(PreparedStatement ps, int i) throws SQLException {
                    boolean settled = i >= activeBatch;
                    String pkg = String.format("59990000000000000000000%07d", i);
                    ps.setString(1, pkg);
                    ps.setBigDecimal(2, i == 1234 ? new BigDecimal("77777.77") : new BigDecimal("1000.00"));
                    ps.setDate(3, Date.valueOf(issueDate));
                    ps.setDate(4, Date.valueOf(i == 1234 ? specialDueDate : dueDate));
                    ps.setString(5, settled ? "已结清" : "已收票");
                    ps.setString(6, settled ? "已结束" : "可流通");
                    ps.setString(7, "000023131");
                    ps.setString(8, payee.getParticipantCode());
                    ps.setString(9, payee.getChannelCode());
                    ps.setString(10, "000023129");
                    ps.setString(11, drawer.getParticipantCode());
                    ps.setString(12, drawer.getChannelCode());
                    ps.setString(13, acceptor.getParticipantCode());
                    ps.setString(14, acceptor.getParticipantCode());
                    ps.setString(15, acceptor.getChannelCode());
                    ps.setString(16, "000023131");
                    ps.setString(17, payee.getParticipantCode());
                    ps.setString(18, payee.getChannelCode());
                    ps.setInt(19, settled ? 1 : 0);
                }

                @Override
                public int getBatchSize() {
                    return activeBatch + settledBatch;
                }
            }
        );
        // 模拟直连 SQL 批量造数后的主动失效
        summaryCache.invalidateAll();

        long coldStart = System.nanoTime();
        Map<String, Integer> coldCounts = initiationService.counts();
        long coldMs = (System.nanoTime() - coldStart) / 1_000_000L;
        assertThat(coldCounts.get("ENDORSEMENT")).isEqualTo(endorsementBefore + 1 + activeBatch);
        assertThat(coldMs).isLessThan(2000L);

        long warmStart = System.nanoTime();
        List<BusinessInitiationDefinition> warmCatalog = initiationService.catalog(true);
        List<BusinessInitiationAccount> warmAccounts = initiationService.accounts("ENDORSEMENT");
        long warmMs = (System.nanoTime() - warmStart) / 1_000_000L;
        assertThat(warmCatalog).hasSize(16);
        assertThat(warmAccounts).anySatisfy(acct -> {
            assertThat(acct.getChannelCode()).isEqualTo(payee.getChannelCode());
            assertThat(acct.getParticipantCode()).isEqualTo(payee.getParticipantCode());
            assertThat(acct.getEligibleBillCount()).isEqualTo(payeeBefore + 1 + activeBatch);
        });
        assertThat(warmMs).isLessThan(100L);

        // 4. 分页检索 + focusPackageNo 置顶 + 金额/包号/日期检索
        BusinessInitiationBillPage page0 = initiationService.billsPage(
            "ENDORSEMENT",
            payee.getChannelCode(),
            payee.getParticipantCode(),
            null,
            focusPkg,
            0,
            50
        );
        assertThat(page0.getTotal()).isEqualTo(payeeBefore + 1 + activeBatch);
        assertThat(page0.getItems()).hasSize(50);
        assertThat(page0.isHasMore()).isTrue();
        assertThat(page0.getItems().get(0).getPackageNo()).isEqualTo(focusPkg);

        // 按金额精准搜索
        BusinessInitiationBillPage byAmount = initiationService.billsPage(
            "ENDORSEMENT",
            payee.getChannelCode(),
            payee.getParticipantCode(),
            "77777.77",
            null,
            0,
            50
        );
        assertThat(byAmount.getTotal()).isEqualTo(1L);
        assertThat(byAmount.getItems().get(0).getPackageNo()).endsWith("0001234");

        // 按到期日精准搜索
        BusinessInitiationBillPage byDueDate = initiationService.billsPage(
            "ENDORSEMENT",
            payee.getChannelCode(),
            payee.getParticipantCode(),
            specialDueDate.toString(),
            null,
            0,
            50
        );
        assertThat(byDueDate.getTotal()).isEqualTo(1L);

        // HTTP 边界验证 /counts 与 /bills/page
        mockMvc.perform(get("/api/business-initiation/counts"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.ENDORSEMENT").value(endorsementBefore + 1 + activeBatch));

        mockMvc.perform(get("/api/business-initiation/bills/page")
                .param("businessCode", "ENDORSEMENT")
                .param("channelCode", payee.getChannelCode())
                .param("participantCode", payee.getParticipantCode())
                .param("keyword", "0001234")
                .param("page", "0")
                .param("size", "20"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.total").value(1))
            .andExpect(jsonPath("$.hasMore").value(false))
            .andExpect(jsonPath("$.items[0].faceAmount").value(77777.77));

        // 5. MyBatis 写操作自动触发缓存失效（标记票据结清后余量立即 -1）
        BillRecord target = businessMapper.findBillByPackageNo(focusPkg);
        businessMapper.updateBillState(
            target.getId(),
            "已结清",
            "已结束",
            target.getTransferabilityMark(),
            target.getCurrentHolderParticipantCode(),
            target.getCurrentHolderParticipantIdentifier(),
            target.getCurrentHolderChannelCode(),
            target.getVersionNo()
        );
        assertThat(initiationService.counts().get("ENDORSEMENT"))
            .isEqualTo(endorsementBefore + activeBatch);
    }

    private BusinessInitiationAccount account(String channel, boolean enterprise) {
        return initiationService.accounts().stream()
            .filter(acct -> channel.equals(acct.getChannelCode())
                && acct.isEnterprise() == enterprise)
            .findFirst()
            .orElseThrow(AssertionError::new);
    }
}
