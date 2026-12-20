package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.web.BillAdminController;
import java.sql.Timestamp;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/**
 * 票据查询跨列表定位的持久化集成测试。
 *
 * <p>报文查询、异常处理、异步下行和撤销业务点击票据包号后，票据查询接口需要按包号和
 * 子票区间解析目标票据，并在当前筛选条件和“创建时间倒序、主键倒序”的排序下换算出
 * 目标页。本测试直接执行 Mapper SQL，校验精确定位、筛选排除和包号回退三种路径。
 */
@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "simulator.runtime-config-path=target/bill-focus-test-runtime.properties",
    "simulator.downlink-endpoint-url=http://127.0.0.1:65535/downlink",
    "spring.datasource.url=jdbc:h2:mem:billsim-bill-focus;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
class BillFocusQueryIntegrationTest {

    private static final String PACKAGE_PREFIX = "5999999999999999999999999991";
    private static final String PACKAGE_A = "599999999999999999999999999101";
    private static final String PACKAGE_B = "599999999999999999999999999102";
    private static final String PACKAGE_C = "599999999999999999999999999103";

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private BillAdminController controller;

    /**
     * 目标票据在当前筛选结果内时，按排序键换算出目标页并返回目标主键。
     */
    @Test
    @Transactional
    void focusResolvesPackageAndSubrangeToTargetPage() {
        seedBill(PACKAGE_A, 1L, 100L, "2026-01-01 10:00:00");
        seedBill(PACKAGE_B, 1L, 100L, "2026-01-01 11:00:00");
        seedBill(PACKAGE_C, 1L, 100L, "2026-01-01 12:00:00");
        Long billA = billId(PACKAGE_A);

        Map<String, Object> page = controller.page(
            0,
            2,
            PACKAGE_PREFIX,
            "",
            "",
            "",
            "",
            "",
            "",
            null,
            null,
            PACKAGE_A,
            1L,
            100L
        );

        assertThat(page.get("focusBillId")).isEqualTo(billA);
        assertThat(page.get("focusBillFound")).isEqualTo(Boolean.TRUE);
        // 两张更新的票据排在目标之前，页大小为 2，因此目标在第 2 页（从 0 开始）。
        assertThat(page.get("focusBillPage")).isEqualTo(1);
    }

    /**
     * 当前筛选条件排除目标票据时只返回未命中，由前端决定清空筛选后重试。
     */
    @Test
    @Transactional
    void focusReportsMissingWhenCurrentFilterExcludesTarget() {
        seedBill(PACKAGE_A, 1L, 100L, "2026-01-01 10:00:00");
        seedBill(PACKAGE_B, 1L, 100L, "2026-01-01 11:00:00");
        Long billA = billId(PACKAGE_A);

        Map<String, Object> page = controller.page(
            0,
            20,
            PACKAGE_B,
            "",
            "",
            "",
            "",
            "",
            "",
            null,
            null,
            PACKAGE_A,
            1L,
            100L
        );

        assertThat(page.get("focusBillId")).isEqualTo(billA);
        assertThat(page.get("focusBillFound")).isEqualTo(Boolean.FALSE);
        assertThat(page.get("focusBillPage")).isEqualTo(0);
    }

    /**
     * 报文里的历史子票区间在票据主档中不存在时，退化为按包号定位最近一张票据。
     */
    @Test
    @Transactional
    void focusFallsBackToLatestBillOfPackageWhenSubrangeMissing() {
        seedBill(PACKAGE_A, 1L, 100L, "2026-01-01 10:00:00");
        Long billA = billId(PACKAGE_A);

        Map<String, Object> page = controller.page(
            0,
            20,
            PACKAGE_A,
            "",
            "",
            "",
            "",
            "",
            "",
            null,
            null,
            PACKAGE_A,
            200L,
            300L
        );

        assertThat(page.get("focusBillId")).isEqualTo(billA);
        assertThat(page.get("focusBillFound")).isEqualTo(Boolean.TRUE);
        assertThat(page.get("focusBillPage")).isEqualTo(0);
        List<?> items = (List<?>) page.get("items");
        assertThat(items).hasSize(1);
        assertThat(((BillRecord) items.get(0)).getPackageNo()).isEqualTo(PACKAGE_A);
    }

    /**
     * 插入一张满足 `sim_bill` 必输字段的测试票据。
     *
     * @param packageNo 票据包号。
     * @param rangeStartNo 子票区间起始序号。
     * @param rangeEndNo 子票区间截止序号。
     * @param createdAt 入库时间文本，格式 `yyyy-MM-dd HH:mm:ss`。
     */
    private void seedBill(
        String packageNo,
        Long rangeStartNo,
        Long rangeEndNo,
        String createdAt
    ) {
        jdbcTemplate.update(
            "INSERT INTO sim_bill ("
                + "package_no, range_start_no, range_end_no, media_code, bill_type, "
                + "face_amount, bill_status, circulation_flag, created_at, updated_at"
                + ") VALUES (?, ?, ?, 'ME02', 'AC01', 100.00, '已收票', '可流通', ?, ?)",
            packageNo,
            rangeStartNo,
            rangeEndNo,
            Timestamp.valueOf(createdAt),
            Timestamp.valueOf(createdAt)
        );
    }

    /**
     * 读取测试票据的数据库主键。
     *
     * @param packageNo 票据包号。
     *
     * @return 返回票据主键。
     */
    private Long billId(String packageNo) {
        return jdbcTemplate.queryForObject(
            "SELECT id FROM sim_bill WHERE package_no = ?",
            Long.class,
            packageNo
        );
    }
}
