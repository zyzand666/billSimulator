package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.service.BusinessInitiationAccount;
import com.finance.billsim.service.BusinessInitiationBill;
import com.finance.billsim.service.BusinessInitiationDefinition;
import com.finance.billsim.service.BusinessInitiationService;
import com.finance.billsim.service.InboundResult;
import com.finance.billsim.service.ThreeInOneResult;
import com.finance.billsim.web.BusinessInitiationRequest;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "simulator.downlink-endpoint-url=http://127.0.0.1:9/ticket-system/downlink",
    "spring.datasource.url=jdbc:h2:mem:billsim-initiation;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
class BusinessInitiationFlowIntegrationTest {
    @Autowired
    private BusinessInitiationService initiationService;

    @Autowired
    private BusinessMapper businessMapper;

    @Autowired
    private MessageMapper messageMapper;

    @Test
    void catalogsWithdrawalAfterTransferabilityRevoke() {
        List<BusinessInitiationDefinition> catalog = initiationService.catalog();
        assertThat(catalog)
            .extracting(BusinessInitiationDefinition::getCode)
            .containsSubsequence("TRANSFERABILITY_REVOKE", "BILL_WITHDRAW");

        BusinessInitiationDefinition withdrawal = catalog.stream()
            .filter(item -> "BILL_WITHDRAW".equals(item.getCode()))
            .findFirst()
            .orElseThrow(AssertionError::new);
        assertThat(withdrawal.getMessageCode()).isEqualTo("NES.014.001");
        assertThat(withdrawal.getReceiverMode()).isEqualTo("EXCHANGE");
        assertThat(initiationService.receivers("BILL_WITHDRAW", null, null, null).getMode())
            .isEqualTo("EXCHANGE");
        assertThat(initiationService.receivers("BILL_WITHDRAW", null, null, null).getOptions())
            .isEmpty();
    }

    @Test
    void withdrawsIssuedBillForInternalDrawer() {
        BusinessInitiationAccount drawer = account("100596", true);
        BusinessInitiationAccount acceptor = account("100598", false);
        BusinessInitiationAccount payee = account("100597", true);
        BusinessInitiationBill bill = issueBill("201.00", drawer, acceptor, payee);
        assertState(bill.getId(), "已出票", "待收票");
        assertThat(initiationService.bills(
            "BILL_WITHDRAW",
            drawer.getChannelCode(),
            drawer.getParticipantCode()
        )).extracting(BusinessInitiationBill::getId).contains(bill.getId());

        InboundResult result = withdraw(bill.getId(), drawer);

        assertThat(result.getStatus()).isEqualTo("COMPLETED");
        assertThat(result.getMessageCode()).isEqualTo("NES.014.001");
        assertState(bill.getId(), "已终止", "已结束");
        assertThat(initiationService.bills(
            "BILL_WITHDRAW",
            drawer.getChannelCode(),
            drawer.getParticipantCode()
        )).extracting(BusinessInitiationBill::getId).doesNotContain(bill.getId());
        assertThat(receiptChannel(result)).isEqualTo("100596");
    }

    @Test
    void withdrawsAcceptedBillForInternalDrawer() {
        BusinessInitiationAccount drawer = account("100596", true);
        BusinessInitiationAccount acceptor = account("100598", false);
        BusinessInitiationAccount payee = account("100597", true);
        BusinessInitiationBill bill = issueBill("202.00", drawer, acceptor, payee);

        BusinessInitiationRequest acceptance = new BusinessInitiationRequest();
        acceptance.setBusinessCode("ACCEPTANCE");
        acceptance.setInitiatorChannelCode(drawer.getChannelCode());
        acceptance.setInitiatorParticipantCode(drawer.getParticipantCode());
        acceptance.setBillId(bill.getId());
        assertThat(initiationService.initiate(acceptance).getStatus()).isEqualTo("COMPLETED");
        assertState(bill.getId(), "已承兑", "待收票");
        assertThat(initiationService.bills(
            "BILL_WITHDRAW",
            drawer.getChannelCode(),
            drawer.getParticipantCode()
        )).extracting(BusinessInitiationBill::getId).contains(bill.getId());

        InboundResult result = withdraw(bill.getId(), drawer);

        assertThat(result.getStatus()).isEqualTo("COMPLETED");
        assertState(bill.getId(), "已终止", "已结束");
        MessageRecord ar02 = messageMapper.findByBusinessPackageNo(bill.getPackageNo())
            .stream()
            .filter(message -> "CIM.019.001".equals(message.getMessageCode()))
            .filter(message -> "AR02".equals(message.getBusinessSubtype()))
            .findFirst()
            .orElseThrow(AssertionError::new);
        assertThat(ar02.getReceiverChannelCode()).isEqualTo(acceptor.getChannelCode());
        assertThat(messageMapper.findPayload(ar02.getId()).getRawXml())
            .contains("<Rsn>AR02</Rsn>")
            .contains("<AppBrId>" + drawer.getChannelCode() + "</AppBrId>")
            .doesNotContain("<Note2>");
    }

    @Test
    void routesExternalDrawerWithdrawalToDownlink() {        BusinessInitiationAccount drawer = accountByCode("100000", "A-CORP");
        BusinessInitiationAccount acceptor = account("100598", false);
        BusinessInitiationAccount payee = account("100597", true);
        BusinessInitiationBill bill = issueBill("203.00", drawer, acceptor, payee);
        assertState(bill.getId(), "已出票", "待收票");

        InboundResult result = withdraw(bill.getId(), drawer);

        assertThat(result.getStatus()).isEqualTo("COMPLETED");
        assertState(bill.getId(), "已终止", "已结束");
        assertThat(receiptChannel(result)).isEqualTo("100000");
    }

    @Test
    void issuesBillFromSelectedAccountsAndListsAcceptanceCandidates() {
        BusinessInitiationAccount drawer = account("100596", true);
        BusinessInitiationAccount acceptor = account("100598", false);
        BusinessInitiationAccount payee = account("100597", true);

        BusinessInitiationRequest issue = new BusinessInitiationRequest();
        issue.setBusinessCode("ISSUE");
        issue.setInitiatorChannelCode(drawer.getChannelCode());
        issue.setInitiatorParticipantCode(drawer.getParticipantCode());
        issue.setReceiverChannelCode(acceptor.getChannelCode());
        issue.setReceiverParticipantCode(acceptor.getParticipantCode());
        issue.setPayeeChannelCode(payee.getChannelCode());
        issue.setPayeeParticipantCode(payee.getParticipantCode());
        issue.setAmount(new BigDecimal("1000.00"));
        issue.setDueDate(LocalDate.now().plusMonths(3).toString());
        issue.setSplitFlag("1");
        issue.setTransferabilityMark("EM00");

        InboundResult issued = initiationService.initiate(issue);
        assertThat(issued.getStatus()).isEqualTo("COMPLETED");
        assertThat(issued.getMessageCode()).isEqualTo("NES.001.001");

        List<BusinessInitiationBill> bills = initiationService.bills(
            "ACCEPTANCE",
            drawer.getChannelCode(),
            drawer.getParticipantCode()
        );
        assertThat(bills).hasSize(1);
        assertThat(bills.get(0).getBillStatus()).isEqualTo("已出票");
        assertThat(bills.get(0).getReceiverDisplayName()).isNotBlank();

        BusinessInitiationRequest acceptance = new BusinessInitiationRequest();
        acceptance.setBusinessCode("ACCEPTANCE");
        acceptance.setInitiatorChannelCode(drawer.getChannelCode());
        acceptance.setInitiatorParticipantCode(drawer.getParticipantCode());
        acceptance.setBillId(bills.get(0).getId());
        InboundResult accepted = initiationService.initiate(acceptance);
        assertThat(accepted.getStatus()).isEqualTo("COMPLETED");

        assertThat(initiationService.bills(
            "COLLECTION",
            drawer.getChannelCode(),
            drawer.getParticipantCode()
        )).hasSize(1);
    }

    @Test
    void filtersInitiatorAccountsToThoseWithEligibleBills() {
        BusinessInitiationAccount drawer = account("100596", true);
        BusinessInitiationAccount acceptor = account("100598", false);
        BusinessInitiationAccount payee = account("100597", true);

        BusinessInitiationBill bill = issueBill("255.00", drawer, acceptor, payee);
        assertState(bill.getId(), "已出票", "待收票");

        List<BusinessInitiationAccount> acceptanceAccounts =
            initiationService.accounts("ACCEPTANCE");
        assertThat(acceptanceAccounts)
            .isNotEmpty()
            .allSatisfy(item -> {
                assertThat(item.isEnterprise()).isTrue();
                assertThat(item.getEligibleBillCount()).isNotNull().isGreaterThan(0);
            });
        assertThat(acceptanceAccounts)
            .anySatisfy(item -> {
                assertThat(item.getChannelCode()).isEqualTo(drawer.getChannelCode());
                assertThat(item.getParticipantCode()).isEqualTo(drawer.getParticipantCode());
                assertThat(item.getEligibleBillCount()).isGreaterThanOrEqualTo(1);
            });
        assertThat(acceptanceAccounts)
            .noneMatch(item -> payee.getChannelCode().equals(item.getChannelCode())
                && payee.getParticipantCode().equals(item.getParticipantCode()));
        assertThat(initiationService.accounts("ISSUE"))
            .hasSameSizeAs(initiationService.accounts());
    }

    @Test
    void rejectsBusinessWithoutRequiredBill() {
        BusinessInitiationRequest request = new BusinessInitiationRequest();
        request.setBusinessCode("ENDORSEMENT");
        request.setInitiatorChannelCode("100596");
        request.setInitiatorParticipantCode("000023129");

        assertThat(org.assertj.core.api.Assertions.catchThrowable(
            () -> initiationService.initiate(request)
        )).isInstanceOf(com.finance.billsim.service.BusinessValidationException.class);
    }

    @Test
    void endorsesPartOfBillAndLeavesRemainderWithHolder() {
        BusinessInitiationBill bill = issueAcceptAndCollect("10.00");
        BusinessInitiationAccount holder = account("100597", true);
        BusinessInitiationAccount receiver = account("100596", true);

        BusinessInitiationRequest endorsement = new BusinessInitiationRequest();
        endorsement.setBusinessCode("ENDORSEMENT");
        endorsement.setInitiatorChannelCode(holder.getChannelCode());
        endorsement.setInitiatorParticipantCode(holder.getParticipantCode());
        endorsement.setBillId(bill.getId());
        endorsement.setReceiverChannelCode(receiver.getChannelCode());
        endorsement.setReceiverParticipantCode(receiver.getParticipantCode());
        endorsement.setAmount(new BigDecimal("4.00"));

        InboundResult result = initiationService.initiate(endorsement);
        assertThat(result.getStatus()).isEqualTo("COMPLETED");
        BusinessInitiationBill child = initiationService.bills(
            "ENDORSEMENT",
            receiver.getChannelCode(),
            receiver.getParticipantCode()
        ).stream()
            .filter(item -> item.getFaceAmount().compareTo(new BigDecimal("4.00")) == 0)
            .findFirst()
            .orElseThrow(AssertionError::new);
        assertState(child.getId(), "已收票", "可流通");
        BigDecimal parentAmount = businessMapper.findBillById(bill.getId()).getFaceAmount();
        assertThat(parentAmount).isEqualByComparingTo(new BigDecimal("6.00"));
        assertState(bill.getId(), "已收票", "可流通");
        String[] childRange = child.getSubrange().split(",");
        assertThat(businessMapper.findBillById(bill.getId()).getRangeStartNo())
            .isEqualTo(Long.parseLong(childRange[1]) + 1);
    }

    @Test
    void discountsPartOfBillUsingSelectedAmount() {
        BusinessInitiationBill bill = issueAcceptAndCollect("10.00");
        BusinessInitiationAccount holder = account("100597", true);
        BusinessInitiationAccount investor = account("100596", false);

        assertThat(initiationService.receivers(
            "DISCOUNT",
            bill.getId(),
            holder.getChannelCode(),
            holder.getParticipantCode()
        ).getOptions())
            .isNotEmpty()
            .allSatisfy(option -> {
                assertThat(option.isEnterprise()).isFalse();
                assertThat(option.isDiscountInvestor()).isTrue();
            });

        BusinessInitiationRequest enterpriseDiscount = new BusinessInitiationRequest();
        enterpriseDiscount.setBusinessCode("DISCOUNT");
        enterpriseDiscount.setInitiatorChannelCode(holder.getChannelCode());
        enterpriseDiscount.setInitiatorParticipantCode(holder.getParticipantCode());
        enterpriseDiscount.setBillId(bill.getId());
        BusinessInitiationAccount enterpriseReceiver = account("100596", true);
        enterpriseDiscount.setReceiverChannelCode(enterpriseReceiver.getChannelCode());
        enterpriseDiscount.setReceiverParticipantCode(enterpriseReceiver.getParticipantCode());
        enterpriseDiscount.setAmount(new BigDecimal("4.00"));
        enterpriseDiscount.setDiscountRate(new BigDecimal("0.02"));
        org.assertj.core.api.Assertions.assertThatThrownBy(
            () -> initiationService.initiate(enterpriseDiscount)
        ).hasMessageContaining("机构参与者");

        BusinessInitiationRequest discount = new BusinessInitiationRequest();
        discount.setBusinessCode("DISCOUNT");
        discount.setInitiatorChannelCode(holder.getChannelCode());
        discount.setInitiatorParticipantCode(holder.getParticipantCode());
        discount.setBillId(bill.getId());
        discount.setReceiverChannelCode(investor.getChannelCode());
        discount.setReceiverParticipantCode(investor.getParticipantCode());
        discount.setAmount(new BigDecimal("4.00"));
        discount.setDiscountRate(new BigDecimal("0.02"));

        InboundResult result = initiationService.initiate(discount);
        assertThat(result.getStatus()).isEqualTo("COMPLETED");
    }

    @Test
    void pledgesAndReleasesPartOfBill() {
        BusinessInitiationBill bill = issueAcceptAndCollect("10.00");
        BusinessInitiationAccount holder = account("100597", true);
        BusinessInitiationAccount pledgee = account("100596", true);

        BusinessInitiationRequest pledge = new BusinessInitiationRequest();
        pledge.setBusinessCode("PLEDGE");
        pledge.setInitiatorChannelCode(holder.getChannelCode());
        pledge.setInitiatorParticipantCode(holder.getParticipantCode());
        pledge.setBillId(bill.getId());
        pledge.setReceiverChannelCode(pledgee.getChannelCode());
        pledge.setReceiverParticipantCode(pledgee.getParticipantCode());
        pledge.setAmount(new BigDecimal("4.00"));
        assertThat(initiationService.initiate(pledge).getStatus()).isEqualTo("COMPLETED");

        BusinessInitiationBill pledgedBill = initiationService.bills(
            "PLEDGE_RELEASE",
            pledgee.getChannelCode(),
            pledgee.getParticipantCode()
        ).stream()
            .filter(item -> item.getAvailableAmount().compareTo(new BigDecimal("4.00")) == 0)
            .findFirst()
            .orElseThrow(AssertionError::new);

        BusinessInitiationRequest release = new BusinessInitiationRequest();
        release.setBusinessCode("PLEDGE_RELEASE");
        release.setInitiatorChannelCode(pledgee.getChannelCode());
        release.setInitiatorParticipantCode(pledgee.getParticipantCode());
        release.setBillId(pledgedBill.getId());
        release.setAmount(new BigDecimal("1.00"));
        assertThat(initiationService.initiate(release).getStatus()).isEqualTo("COMPLETED");
    }

    @Test
    void runsFullInternalPledgeReleaseAndDiscountWithCpesStates() {
        BusinessInitiationBill bill = issueAcceptAndCollect("20.00");
        BusinessInitiationAccount holder = account("100597", true);
        BusinessInitiationAccount internal = account("100596", true);
        assertState(bill.getId(), "已收票", "可流通");

        BusinessInitiationRequest pledge = new BusinessInitiationRequest();
        pledge.setBusinessCode("PLEDGE");
        pledge.setInitiatorChannelCode(holder.getChannelCode());
        pledge.setInitiatorParticipantCode(holder.getParticipantCode());
        pledge.setBillId(bill.getId());
        pledge.setReceiverChannelCode(internal.getChannelCode());
        pledge.setReceiverParticipantCode(internal.getParticipantCode());
        pledge.setAmount(new BigDecimal("20.00"));
        assertThat(initiationService.initiate(pledge).getStatus()).isEqualTo("COMPLETED");
        assertState(bill.getId(), "已收票", "已质押");

        BusinessInitiationBill releaseCandidate = initiationService.bills(
            "PLEDGE_RELEASE",
            internal.getChannelCode(),
            internal.getParticipantCode()
        ).stream()
            .filter(item -> item.getPackageNo().equals(bill.getPackageNo()))
            .filter(item -> item.getAvailableAmount().compareTo(new BigDecimal("20.00")) == 0)
            .findFirst()
            .orElseThrow(AssertionError::new);
        BusinessInitiationRequest release = new BusinessInitiationRequest();
        release.setBusinessCode("PLEDGE_RELEASE");
        release.setInitiatorChannelCode(internal.getChannelCode());
        release.setInitiatorParticipantCode(internal.getParticipantCode());
        release.setBillId(releaseCandidate.getId());
        release.setAmount(new BigDecimal("20.00"));
        assertThat(initiationService.initiate(release).getStatus()).isEqualTo("COMPLETED");
        assertState(bill.getId(), "已收票", "可流通");

        BusinessInitiationAccount investor = account("100596", false);
        BusinessInitiationRequest discount = new BusinessInitiationRequest();
        discount.setBusinessCode("DISCOUNT");
        discount.setInitiatorChannelCode(holder.getChannelCode());
        discount.setInitiatorParticipantCode(holder.getParticipantCode());
        discount.setBillId(bill.getId());
        discount.setReceiverChannelCode(investor.getChannelCode());
        discount.setReceiverParticipantCode(investor.getParticipantCode());
        discount.setAmount(new BigDecimal("20.00"));
        discount.setDiscountRate(new BigDecimal("0.02"));
        assertThat(initiationService.initiate(discount).getStatus()).isEqualTo("COMPLETED");
        assertState(bill.getId(), "已收票", "可流通");
        assertThat(businessMapper.findBillById(bill.getId()).getCurrentHolderParticipantIdentifier())
            .isEqualTo(investor.getParticipantCode());
    }

    @Test
    void externalPledgeWaitsForMaintainedChannel() {
        BusinessInitiationBill bill = issueAcceptAndCollect("30.00");
        BusinessInitiationAccount holder = account("100597", true);
        BusinessInitiationAccount external = accountByCode("100000", "A-PLEDGEE");

        BusinessInitiationRequest pledge = new BusinessInitiationRequest();
        pledge.setBusinessCode("PLEDGE");
        pledge.setInitiatorChannelCode(holder.getChannelCode());
        pledge.setInitiatorParticipantCode(holder.getParticipantCode());
        pledge.setBillId(bill.getId());
        pledge.setReceiverChannelCode(external.getChannelCode());
        pledge.setReceiverParticipantCode(external.getParticipantCode());
        pledge.setAmount(new BigDecimal("30.00"));

        InboundResult result = initiationService.initiate(pledge);
        assertThat(result.getStatus()).isEqualTo("APPLICATION_ACCEPTED");
        assertThat(result.getResultMessage()).containsIgnoringCase("WAIT");
        assertState(bill.getId(), "已收票", "处理中");
    }

    @Test
    void runsThreeInOneForSplittableTransferableBankBill() {
        BusinessInitiationAccount acceptor = account("100598", false);
        BusinessInitiationAccount payee = account("100597", true);
        ThreeInOneResult result = initiationService.initiateThreeInOne(
            threeInOne("120.00", "1", "EM00", acceptor, payee)
        );

        assertThat(result.getStatus()).isEqualTo("COMPLETED");
        assertThat(result.getStages()).hasSize(3);
        assertThat(result.getStages()).allMatch(stage -> "COMPLETED".equals(stage.getStatus()));
        assertThat(result.getPackageNo()).startsWith("5");
        BillRecord bill = businessMapper.findBillByPackageNo(result.getPackageNo());
        assertThat(bill.getSplitFlag()).isEqualTo(1);
        assertState(bill.getId(), "已收票", "可流通");
    }

    @Test
    void runsThreeInOneForNonSplittableUntransferableBankBill() {
        BusinessInitiationAccount acceptor = account("100598", false);
        BusinessInitiationAccount payee = account("100597", true);
        ThreeInOneResult result = initiationService.initiateThreeInOne(
            threeInOne("130.00", "0", "EM01", acceptor, payee)
        );

        assertThat(result.getStatus()).isEqualTo("COMPLETED");
        assertThat(result.getStages()).allMatch(stage -> "COMPLETED".equals(stage.getStatus()));
        BillRecord bill = businessMapper.findBillByPackageNo(result.getPackageNo());
        assertThat(bill.getSplitFlag()).isZero();
        assertState(bill.getId(), "已收票", "不可转让");
    }

    @Test
    void rejectsZeroAmountBeforeThreeInOneStarts() {
        BusinessInitiationAccount acceptor = account("100598", false);
        BusinessInitiationAccount payee = account("100597", true);
        BusinessInitiationRequest request = threeInOne("0.00", "1", "EM00", acceptor, payee);

        assertThat(org.assertj.core.api.Assertions.catchThrowable(
            () -> initiationService.initiateThreeInOne(request)
        )).isInstanceOf(com.finance.billsim.service.BusinessValidationException.class);
    }

    @Test
    void stopsThreeInOneAtExternalAcceptor() {
        BusinessInitiationAccount acceptor = accountByCode("100000", "100000001");
        BusinessInitiationAccount payee = account("100597", true);
        ThreeInOneResult result = initiationService.initiateThreeInOne(
            threeInOne("140.00", "1", "EM00", acceptor, payee)
        );

        assertThat(result.getStatus()).isEqualTo("PENDING");
        assertThat(result.getStages()).hasSize(3);
        assertThat(result.getStages().get(0).getStatus()).isEqualTo("COMPLETED");
        assertThat(result.getStages().get(1).getStatus()).isEqualTo("APPLICATION_ACCEPTED");
        assertThat(result.getStages().get(2).getStatus()).isEqualTo("WAITING");
    }

    @Test
    void stopsThreeInOneAtExternalPayee() {
        BusinessInitiationAccount acceptor = account("100598", false);
        BusinessInitiationAccount payee = accountByCode("100000", "A-CORP");
        ThreeInOneResult result = initiationService.initiateThreeInOne(
            threeInOne("150.00", "1", "EM00", acceptor, payee)
        );

        assertThat(result.getStatus()).isEqualTo("PENDING");
        assertThat(result.getStages()).hasSize(3);
        assertThat(result.getStages().get(0).getStatus()).isEqualTo("COMPLETED");
        assertThat(result.getStages().get(1).getStatus()).isEqualTo("COMPLETED");
        assertThat(result.getStages().get(2).getStatus()).isEqualTo("APPLICATION_ACCEPTED");
    }

    /**
     * 通过业务发起页面登记一张票据并返回票据摘要。
     *
     * @param amount 票面金额。
     * @param drawer 出票人账户。
     * @param acceptor 承兑人账户。
     * @param payee 收款人账户。
     *
     * @return 返回已出票状态的票据摘要。
     */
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

    /**
     * 以指定出票人账户提交撤票申请。
     *
     * @param billId 票据主键。
     * @param drawer 出票人账户。
     *
     * @return 返回统一入站处理结果。
     */
    private InboundResult withdraw(Long billId, BusinessInitiationAccount drawer) {
        BusinessInitiationRequest request = new BusinessInitiationRequest();
        request.setBusinessCode("BILL_WITHDRAW");
        request.setInitiatorChannelCode(drawer.getChannelCode());
        request.setInitiatorParticipantCode(drawer.getParticipantCode());
        request.setBillId(billId);
        return initiationService.initiate(request);
    }

    /**
     * 从撤票对话链中读取受理确认报文的接收渠道。
     *
     * @param result 撤票处理结果。
     *
     * @return 返回 CIM.001 受理确认的接收渠道。
     */
    private String receiptChannel(InboundResult result) {
        return messageMapper.findByCorrelationId(result.getTraceId()).stream()
            .filter(message -> "CIM.001.002".equals(message.getMessageCode()))
            .map(MessageRecord::getReceiverChannelCode)
            .findFirst()
            .orElseThrow(AssertionError::new);
    }

    private BusinessInitiationRequest threeInOne(
        String amount,
        String splitFlag,
        String transferabilityMark,
        BusinessInitiationAccount acceptor,
        BusinessInitiationAccount payee
    ) {
        BusinessInitiationRequest request = new BusinessInitiationRequest();
        request.setBusinessCode("THREE_IN_ONE");
        BusinessInitiationAccount drawer = account("100596", true);
        request.setInitiatorChannelCode(drawer.getChannelCode());
        request.setInitiatorParticipantCode(drawer.getParticipantCode());
        request.setReceiverChannelCode(acceptor.getChannelCode());
        request.setReceiverParticipantCode(acceptor.getParticipantCode());
        request.setPayeeChannelCode(payee.getChannelCode());
        request.setPayeeParticipantCode(payee.getParticipantCode());
        request.setAmount(new BigDecimal(amount));
        request.setDueDate(LocalDate.now().plusMonths(3).toString());
        request.setSplitFlag(splitFlag);
        request.setTransferabilityMark(transferabilityMark);
        return request;
    }

    /**
     * 创建指定金额票据并完成承兑、收票，返回处于可背书/可贴现/可质押状态的票。
     *
     * @param amount 票据金额。
     *
     * @return 返回收票后的票据摘要。
     */
    private BusinessInitiationBill issueAcceptAndCollect(String amount) {
        BusinessInitiationAccount drawer = account("100596", true);
        BusinessInitiationAccount acceptor = account("100598", false);
        BusinessInitiationAccount payee = account("100597", true);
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

        BusinessInitiationBill bill = initiationService.bills(
            "ACCEPTANCE",
            drawer.getChannelCode(),
            drawer.getParticipantCode()
        ).stream()
            .filter(item -> item.getFaceAmount().compareTo(new BigDecimal(amount)) == 0)
            .findFirst()
            .orElseThrow(AssertionError::new);
        assertState(bill.getId(), "已出票", "待收票");
        BusinessInitiationRequest acceptance = new BusinessInitiationRequest();
        acceptance.setBusinessCode("ACCEPTANCE");
        acceptance.setInitiatorChannelCode(drawer.getChannelCode());
        acceptance.setInitiatorParticipantCode(drawer.getParticipantCode());
        acceptance.setBillId(bill.getId());
        assertThat(initiationService.initiate(acceptance).getStatus()).isEqualTo("COMPLETED");

        BusinessInitiationBill collectable = initiationService.bills(
            "COLLECTION",
            drawer.getChannelCode(),
            drawer.getParticipantCode()
        ).stream()
            .filter(item -> item.getFaceAmount().compareTo(new BigDecimal(amount)) == 0)
            .findFirst()
            .orElseThrow(AssertionError::new);
        assertState(collectable.getId(), "已承兑", "待收票");
        BusinessInitiationRequest collection = new BusinessInitiationRequest();
        collection.setBusinessCode("COLLECTION");
        collection.setInitiatorChannelCode(drawer.getChannelCode());
        collection.setInitiatorParticipantCode(drawer.getParticipantCode());
        collection.setBillId(collectable.getId());
        assertThat(initiationService.initiate(collection).getStatus()).isEqualTo("COMPLETED");

        BusinessInitiationBill collected = initiationService.bills(
            "ENDORSEMENT",
            payee.getChannelCode(),
            payee.getParticipantCode()
        ).stream()
            .filter(item -> item.getFaceAmount().compareTo(new BigDecimal(amount)) == 0)
            .findFirst()
            .orElseThrow(AssertionError::new);
        assertState(collected.getId(), "已收票", "可流通");
        return collected;
    }

    private BusinessInitiationAccount account(String channel, boolean enterprise) {
        return initiationService.accounts().stream()
            .filter(account -> channel.equals(account.getChannelCode())
                && account.isEnterprise() == enterprise)
            .findFirst()
            .orElseThrow(AssertionError::new);
    }

    private BusinessInitiationAccount accountByCode(String channel, String participantCode) {
        return initiationService.accounts().stream()
            .filter(account -> channel.equals(account.getChannelCode())
                && participantCode.equals(account.getParticipantCode()))
            .findFirst()
            .orElseThrow(AssertionError::new);
    }

    private void assertState(Long billId, String billStatus, String circulationFlag) {
        BillRecord bill = businessMapper.findBillById(billId);
        assertThat(bill.getBillStatus()).isEqualTo(billStatus);
        assertThat(bill.getCirculationFlag()).isEqualTo(circulationFlag);
    }
}
