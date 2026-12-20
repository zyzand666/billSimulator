package com.finance.billsim.service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class PackageNumberValidatorTest {
    private final PackageNumberValidator validator = new PackageNumberValidator();

    @Test
    void acceptsBankAndFinanceCompanyAcceptancePrefix() {
        validator.validate("500000000000000000000000000001", "AC01");
    }

    @Test
    void acceptsCommercialAcceptancePrefix() {
        validator.validate("600000000000000000000000000001", "AC02");
    }

    @Test
    void rejectsIncorrectPrefixForBankAcceptance() {
        assertThatThrownBy(() ->
            validator.validate("300000000000000000000000000001", "AC01")
        )
            .isInstanceOf(BusinessValidationException.class)
            .hasMessageContaining("5（银票/财票）或 6");
    }

    @Test
    void rejectsCommercialBillWithBankPrefix() {
        assertThatThrownBy(() ->
            validator.validate("500000000000000000000000000001", "AC02")
        )
            .isInstanceOf(BusinessValidationException.class)
            .hasMessageContaining("商票票据包号必须以 6 开头");
    }
}
