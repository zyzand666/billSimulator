package com.finance.billsim.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class BillAmountRulesTest {

    @Test
    void convertsYuanToInclusiveCentSubrange() {
        assertThat(BillAmountRules.units(new BigDecimal("500.00"))).isEqualTo(50000L);
        assertThat(BillAmountRules.fullRange(50000L))
            .isEqualTo("000000000001,000000050000");
        assertThat(BillAmountRules.amountForRange("000000000001,000000050000"))
            .isEqualByComparingTo("500.00");
    }

    @Test
    void rejectsAnyStandardAmountOtherThanOneCent() {
        BillAmountRules.validateStandardAmount(new BigDecimal("0.01"));

        assertThatThrownBy(
            () -> BillAmountRules.validateStandardAmount(new BigDecimal("100.00"))
        )
            .isInstanceOf(BusinessValidationException.class)
            .hasMessageContaining("0.01");
    }
}
