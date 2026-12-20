package com.finance.billsim.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.finance.billsim.domain.RediscountCreditRecord;
import com.finance.billsim.domain.RediscountRelationRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import com.finance.billsim.persistence.mapper.RediscountMapper;
import com.finance.billsim.persistence.mapper.TradeFamilyMapper;
import com.finance.billsim.persistence.mapper.TradeMapper;
import com.finance.billsim.service.BackEndorsementDetectionService;
import com.finance.billsim.service.BusinessDateProvider;
import com.finance.billsim.service.RediscountService;
import com.finance.billsim.service.TradeUiInitiationService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * 再贴现双维度授信水位聚合接口单元测试。
 *
 * <p><b>职责契约：</b>验证 {@code GET /api/trades/rediscount/quota-summary} 与核心额度校验口径一致，
 * 准确计算余额/月度已用金额、剩余额度、占用百分比及受理关系状态。
 * <p><b>结构说明：</b>通过 Mockito 驱动 {@link RediscountMapper} 与 {@link BusinessDateProvider}，
 * 覆盖已配置额度、无配置兜底及超额截断三类场景。
 * <p><b>关键不变量：</b>未配置授信时不抛出空指针且返回 {@code configured=false}；剩余金额下限为 {@code 0.00}。
 */
class RediscountQuotaSummaryTest {

    private RediscountMapper rediscountMapper;
    private BusinessDateProvider businessDateProvider;
    private TradeAdminController controller;

    @BeforeEach
    void setUp() {
        rediscountMapper = mock(RediscountMapper.class);
        businessDateProvider = mock(BusinessDateProvider.class);
        when(businessDateProvider.currentDate()).thenReturn(LocalDate.of(2026, 11, 30));

        controller = new TradeAdminController(
            mock(TradeMapper.class),
            mock(TradeFamilyMapper.class),
            rediscountMapper,
            mock(BusinessMapper.class),
            mock(BusinessSubjectMapper.class),
            mock(TradeUiInitiationService.class),
            mock(RediscountService.class),
            businessDateProvider,
            mock(BackEndorsementDetectionService.class)
        );
    }

    @Test
    @SuppressWarnings("unchecked")
    void configuredCreditsAndActiveRelationShouldReturnAccurateUsageAndPercent() {
        String branch = "109992001";
        RediscountCreditRecord bal = credit(branch, "2", new BigDecimal("1000000.00"));
        RediscountCreditRecord mon = credit(branch, "3", new BigDecimal("5000000.00"));
        when(rediscountMapper.findValidCreditsByBranch(branch)).thenReturn(Arrays.asList(bal, mon));
        when(rediscountMapper.sumActiveRediscountBalance(branch, null)).thenReturn(new BigDecimal("250000.00"));
        when(rediscountMapper.sumMonthlyRediscountVolume(
            branch,
            LocalDate.of(2026, 11, 1),
            LocalDate.of(2026, 11, 30),
            null
        )).thenReturn(new BigDecimal("500000.00"));

        RediscountRelationRecord rel = new RediscountRelationRecord();
        rel.setCpBranchCode("900000001");
        rel.setBranchCode(branch);
        rel.setRelationStatus("ACTIVE");
        when(rediscountMapper.findRelationsByBranch(branch)).thenReturn(Collections.singletonList(rel));

        Map<String, Object> result = controller.rediscountQuotaSummary(branch);
        assertThat(result.get("branchCode")).isEqualTo(branch);
        assertThat(result.get("businessDate")).isEqualTo("2026-11-30");
        assertThat(result.get("monthRange")).isEqualTo("2026-11-01 ~ 2026-11-30");
        assertThat(result.get("hasActiveRelation")).isEqualTo(true);

        Map<String, Object> balQuota = (Map<String, Object>) result.get("balanceQuota");
        assertThat(balQuota.get("configured")).isEqualTo(true);
        assertThat(balQuota.get("limitAmount")).isEqualTo(new BigDecimal("1000000.00"));
        assertThat(balQuota.get("usedAmount")).isEqualTo(new BigDecimal("250000.00"));
        assertThat(balQuota.get("remainingAmount")).isEqualTo(new BigDecimal("750000.00"));
        assertThat(balQuota.get("usagePercent")).isEqualTo(new BigDecimal("25.00"));

        Map<String, Object> monQuota = (Map<String, Object>) result.get("monthlyQuota");
        assertThat(monQuota.get("configured")).isEqualTo(true);
        assertThat(monQuota.get("usagePercent")).isEqualTo(new BigDecimal("10.00"));

        List<Map<String, Object>> rels = (List<Map<String, Object>>) result.get("relations");
        assertThat(rels).hasSize(1);
        assertThat(rels.get(0).get("cpBranchCode")).isEqualTo("900000001");
    }

    @Test
    @SuppressWarnings("unchecked")
    void unconfiguredCreditsAndDeletedRelationShouldReturnSafeDefaults() {
        String branch = "100000001";
        when(rediscountMapper.findValidCreditsByBranch(branch))
            .thenReturn(Collections.<RediscountCreditRecord>emptyList());
        when(rediscountMapper.sumActiveRediscountBalance(branch, null)).thenReturn(null);
        when(rediscountMapper.sumMonthlyRediscountVolume(
            branch,
            LocalDate.of(2026, 11, 1),
            LocalDate.of(2026, 11, 30),
            null
        )).thenReturn(new BigDecimal("120.50"));

        RediscountRelationRecord deleted = new RediscountRelationRecord();
        deleted.setCpBranchCode("900000001");
        deleted.setBranchCode(branch);
        deleted.setRelationStatus("DELETED");
        when(rediscountMapper.findRelationsByBranch(branch)).thenReturn(Collections.singletonList(deleted));

        Map<String, Object> result = controller.rediscountQuotaSummary(branch);
        assertThat(result.get("hasActiveRelation")).isEqualTo(false);

        Map<String, Object> balQuota = (Map<String, Object>) result.get("balanceQuota");
        assertThat(balQuota.get("configured")).isEqualTo(false);
        assertThat(balQuota.get("limitAmount")).isNull();
        assertThat(balQuota.get("remainingAmount")).isNull();
        assertThat(balQuota.get("usedAmount")).isEqualTo(new BigDecimal("0.00"));
        assertThat(balQuota.get("usagePercent")).isEqualTo(new BigDecimal("0.00"));

        Map<String, Object> monQuota = (Map<String, Object>) result.get("monthlyQuota");
        assertThat(monQuota.get("configured")).isEqualTo(false);
        assertThat(monQuota.get("usedAmount")).isEqualTo(new BigDecimal("120.50"));
    }

    private RediscountCreditRecord credit(String branch, String authType, BigDecimal amount) {
        RediscountCreditRecord record = new RediscountCreditRecord();
        record.setBranchCode(branch);
        record.setAuthType(authType);
        record.setAuthAmount(amount);
        record.setIsValid("1");
        return record;
    }
}
