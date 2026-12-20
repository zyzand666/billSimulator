package com.finance.billsim.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BranchParticipantRecord;
import com.finance.billsim.domain.Cim025Detail;
import com.finance.billsim.domain.Cim025History;
import com.finance.billsim.domain.HistoryPartyInfo;
import com.finance.billsim.domain.TradeContractRecord;
import com.finance.billsim.domain.TradeInfoRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import com.finance.billsim.persistence.mapper.TradeInfoMapper;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class BillSpecimenServiceTest {

    /**
     * 未完成承兑的票据必须标记 accepted=false，同时带出当前业务日期和参与方信息。
     */
    @Test
    void loadSpecimenMarksIssuedBillAsUnaccepted() {
        BusinessMapper businessMapper = mock(BusinessMapper.class);
        BusinessSubjectMapper subjectMapper = mock(BusinessSubjectMapper.class);
        TradeInfoMapper tradeInfoMapper = mock(TradeInfoMapper.class);
        Cim025Assembler cim025Assembler = mock(Cim025Assembler.class);
        BusinessDateProvider dateProvider = () -> LocalDate.of(2026, 11, 28);

        BillRecord bill = new BillRecord();
        bill.setId(11L);
        bill.setPackageNo("610510000501220261128000002054");
        bill.setBillType("AC02");
        bill.setBillStatus("已出票");
        bill.setFaceAmount(new BigDecimal("200000.00"));
        bill.setDrawerName("北方能源建设有限公司");
        bill.setDrawerParticipantIdentifier("91110108MA0399990P");

        Cim025Detail detail = new Cim025Detail();
        HistoryPartyInfo drawer = new HistoryPartyInfo();
        drawer.setNonDirectName("北方能源建设有限公司");
        drawer.setNonDirectIdentifier("91110108MA0399990P");
        drawer.setBankAccountNo("12008800011002345678");
        drawer.setOpenBankParticipantCode("105100005");
        detail.setDrawer(drawer);

        BranchParticipantRecord openBank = new BranchParticipantRecord();
        openBank.setParticipantCode("105100005");
        openBank.setFullNameZh("中国建设银行北京中关村支行");
        openBank.setSystemBankCode("105100005012");

        when(businessMapper.findBillDetailById(11L)).thenReturn(bill);
        when(cim025Assembler.assemble(bill)).thenReturn(detail);
        when(subjectMapper.findBranchByParticipantCode("105100005")).thenReturn(openBank);
        when(tradeInfoMapper.countActiveByPackageAndBehavior(bill.getPackageNo(), "BB01"))
            .thenReturn(0);
        when(tradeInfoMapper.countActiveByPackageAndBehavior(bill.getPackageNo(), "BB02"))
            .thenReturn(0);

        BillSpecimenService service = new BillSpecimenService(
            businessMapper,
            subjectMapper,
            tradeInfoMapper,
            cim025Assembler,
            dateProvider
        );

        Map<String, Object> result = service.loadSpecimen(11L);
        assertThat(result).isNotNull();
        assertThat(result.get("displayDate")).isEqualTo("2026-11-28");
        assertThat(result.get("accepted")).isEqualTo(Boolean.FALSE);
        assertThat(result.get("acceptDate")).isNull();

        @SuppressWarnings("unchecked")
        Map<String, Object> drawerView = (Map<String, Object>) result.get("drawer");
        assertThat(drawerView.get("name")).isEqualTo("北方能源建设有限公司");
        assertThat(drawerView.get("accountNo")).isEqualTo("12008800011002345678");
        assertThat(drawerView.get("openBankName")).isEqualTo("中国建设银行北京中关村支行");
        assertThat(drawerView.get("openBankCode")).isEqualTo("105100005012");
    }

    /**
     * 已承兑票据应提取 ET01 作为正面承兑日期，过滤 ET18/ET01，把保证与背书保留到背面列表并带出贸易合同号。
     */
    @Test
    void loadSpecimenExtractsAcceptDateBackHistoryAndTradeContract() {
        BusinessMapper businessMapper = mock(BusinessMapper.class);
        BusinessSubjectMapper subjectMapper = mock(BusinessSubjectMapper.class);
        TradeInfoMapper tradeInfoMapper = mock(TradeInfoMapper.class);
        Cim025Assembler cim025Assembler = mock(Cim025Assembler.class);
        BusinessDateProvider dateProvider = () -> LocalDate.of(2026, 11, 28);

        BillRecord bill = new BillRecord();
        bill.setId(22L);
        bill.setPackageNo("510210000003020261101000001888");
        bill.setBillType("AC01");
        bill.setBillStatus("已收票");
        bill.setFaceAmount(new BigDecimal("500000.00"));

        Cim025History issue = new Cim025History();
        issue.setEndorType("ET18");
        issue.setDate(LocalDate.of(2026, 11, 1));

        Cim025History accept = new Cim025History();
        accept.setEndorType("ET01");
        accept.setDate(LocalDate.of(2026, 11, 2));

        HistoryPartyInfo guarantor = new HistoryPartyInfo();
        guarantor.setNonDirectName("粤信担保有限公司");
        Cim025History guarantee = new Cim025History();
        guarantee.setEndorType("ET02");
        guarantee.setDate(LocalDate.of(2026, 11, 2));
        guarantee.setApplicant(guarantor);
        guarantee.setSignUpMark("SU00");
        guarantee.setBillBehaviorSeq("00003");

        HistoryPartyInfo endorser = new HistoryPartyInfo();
        endorser.setNonDirectName("华东精密制造股份有限公司");
        HistoryPartyInfo endorsee = new HistoryPartyInfo();
        endorsee.setNonDirectName("苏州智联供应链科技有限公司");
        Cim025History endorse = new Cim025History();
        endorse.setEndorType("ET05");
        endorse.setDate(LocalDate.of(2026, 11, 5));
        endorse.setApplicant(endorser);
        endorse.setRespondent(endorsee);
        endorse.setSignUpMark("SU00");
        endorse.setBillBehaviorSeq("00004");

        Cim025Detail detail = new Cim025Detail();
        detail.setHistory(Arrays.asList(issue, accept, guarantee, endorse));

        TradeInfoRecord tradeInfo = new TradeInfoRecord();
        tradeInfo.setId(77L);
        TradeContractRecord contract = new TradeContractRecord();
        contract.setContNo("HT-2026-1101-0088");

        when(businessMapper.findBillDetailById(22L)).thenReturn(bill);
        when(cim025Assembler.assemble(bill)).thenReturn(detail);
        when(tradeInfoMapper.countActiveByPackageAndBehavior(bill.getPackageNo(), "BB01"))
            .thenReturn(1);
        when(tradeInfoMapper.countActiveByPackageAndBehavior(bill.getPackageNo(), "BB02"))
            .thenReturn(1);
        when(tradeInfoMapper.findFirstActiveByPackageAndBehavior(bill.getPackageNo(), "BB01"))
            .thenReturn(tradeInfo);
        when(tradeInfoMapper.findContracts(77L))
            .thenReturn(Collections.singletonList(contract));

        BillSpecimenService service = new BillSpecimenService(
            businessMapper,
            subjectMapper,
            tradeInfoMapper,
            cim025Assembler,
            dateProvider
        );

        Map<String, Object> result = service.loadSpecimen(22L);
        assertThat(result).isNotNull();
        assertThat(result.get("accepted")).isEqualTo(Boolean.TRUE);
        assertThat(result.get("acceptDate")).isEqualTo("2026-11-02");

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> history = (List<Map<String, Object>>) result.get("history");
        assertThat(history).hasSize(2);
        assertThat(history.get(0).get("endorType")).isEqualTo("ET02");
        assertThat(history.get(1).get("endorType")).isEqualTo("ET05");
        assertThat(history.get(1).get("applicantName")).isEqualTo("华东精密制造股份有限公司");
        assertThat(history.get(1).get("respondentName")).isEqualTo("苏州智联供应链科技有限公司");

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> guarantees =
            (List<Map<String, Object>>) result.get("guarantees");
        assertThat(guarantees).hasSize(1);

        @SuppressWarnings("unchecked")
        Map<String, Object> tradeSummary = (Map<String, Object>) result.get("tradeInfo");
        assertThat(tradeSummary.get("activeCount")).isEqualTo(2);
        assertThat(tradeSummary.get("contractNo")).isEqualTo("HT-2026-1101-0088");
    }

    /**
     * 票据不存在时返回 null，便于控制器输出 404。
     */
    @Test
    void loadSpecimenReturnsNullWhenBillMissing() {
        BusinessMapper businessMapper = mock(BusinessMapper.class);
        BillSpecimenService service = new BillSpecimenService(
            businessMapper,
            mock(BusinessSubjectMapper.class),
            mock(TradeInfoMapper.class),
            mock(Cim025Assembler.class),
            () -> LocalDate.of(2026, 11, 28)
        );
        when(businessMapper.findBillDetailById(999L)).thenReturn(null);

        assertThat(service.loadSpecimen(999L)).isNull();
    }
}
