package com.finance.billsim.service;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.protocol.ParsedXmlMessage;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class ApprovalValidationServiceTest {
    private final ApprovalValidationService service =
        new ApprovalValidationService(new PackageNumberValidator(), null);

    @Test
    void acceptsWholePackageZeroSubrangeForNonSplitBill() {
        BillRecord bill = nonSplitBill();
        ParsedXmlMessage request = request("0", "1000.00");

        assertThatCode(() -> service.validateAmountAndSubrange(request, bill))
            .doesNotThrowAnyException();
    }

    @Test
    void rejectsWholePackageZeroForSplitBill() {
        BillRecord bill = nonSplitBill();
        bill.setRangeStartNo(1L);
        bill.setRangeEndNo(10L);

        assertThatThrownBy(() -> service.validateAmountAndSubrange(
            request("0", "1000.00"),
            bill
        ))
            .isInstanceOf(BusinessValidationException.class)
            .hasMessageContaining("不得使用整包标识");
    }

    private BillRecord nonSplitBill() {
        BillRecord bill = new BillRecord();
        bill.setPackageNo("500000000000000000000000000001");
        bill.setBillType("AC01");
        bill.setMediaCode("ME02");
        bill.setFaceAmount(new BigDecimal("1000.00"));
        bill.setStandardAmount(new BigDecimal("100.00"));
        return bill;
    }

    private ParsedXmlMessage request(String subrange, String amount) {
        ParsedXmlMessage request = new ParsedXmlMessage();
        request.setPackageNo("500000000000000000000000000001");
        request.setSubrange(subrange);
        request.setPackageAmount(new BigDecimal(amount));
        request.setStandardAmount(new BigDecimal("100.00"));
        return request;
    }
}
