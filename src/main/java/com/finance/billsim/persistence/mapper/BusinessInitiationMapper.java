package com.finance.billsim.persistence.mapper;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.InitiationAcceptorCountRow;
import com.finance.billsim.domain.InitiationCancelBillRow;
import com.finance.billsim.domain.InitiationCancelCountRow;
import com.finance.billsim.domain.InitiationHolderCountRow;
import com.finance.billsim.domain.InitiationPartyCountRow;
import com.finance.billsim.domain.InitiationPledgeBillRow;
import com.finance.billsim.domain.InitiationRecourseBillRow;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.apache.ibatis.annotations.Param;

/**
 * 业务发起页面专用聚合与分页检索 Mapper（全 ANSI SQL，兼容 PostgreSQL / DM8 / GaussDB / H2）。
 */
public interface BusinessInitiationMapper {

    List<InitiationHolderCountRow> aggregateHolderEligibleCounts();

    List<InitiationAcceptorCountRow> aggregateAcceptorEligibleCounts();

    List<InitiationPartyCountRow> aggregateActivePledgeCounts();

    List<InitiationPartyCountRow> aggregateOpenRecourseCounts();

    List<InitiationCancelCountRow> aggregateCancellableCaseCounts();

    long countEligibleHolderBills(
        @Param("businessCode") String businessCode,
        @Param("channelCode") String channelCode,
        @Param("participantCode") String participantCode,
        @Param("keyword") String keyword,
        @Param("keywordAmount") BigDecimal keywordAmount,
        @Param("keywordDate") LocalDate keywordDate,
        @Param("matchedCodes") List<String> matchedCodes
    );

    List<BillRecord> findEligibleHolderBills(
        @Param("businessCode") String businessCode,
        @Param("channelCode") String channelCode,
        @Param("participantCode") String participantCode,
        @Param("keyword") String keyword,
        @Param("keywordAmount") BigDecimal keywordAmount,
        @Param("keywordDate") LocalDate keywordDate,
        @Param("matchedCodes") List<String> matchedCodes,
        @Param("focusPackageNo") String focusPackageNo,
        @Param("offset") Integer offset,
        @Param("size") Integer size
    );

    long countEligibleAcceptorBills(
        @Param("businessCode") String businessCode,
        @Param("channelCode") String channelCode,
        @Param("participantCode") String participantCode,
        @Param("keyword") String keyword,
        @Param("keywordAmount") BigDecimal keywordAmount,
        @Param("keywordDate") LocalDate keywordDate,
        @Param("matchedCodes") List<String> matchedCodes
    );

    List<BillRecord> findEligibleAcceptorBills(
        @Param("businessCode") String businessCode,
        @Param("channelCode") String channelCode,
        @Param("participantCode") String participantCode,
        @Param("keyword") String keyword,
        @Param("keywordAmount") BigDecimal keywordAmount,
        @Param("keywordDate") LocalDate keywordDate,
        @Param("matchedCodes") List<String> matchedCodes,
        @Param("focusPackageNo") String focusPackageNo,
        @Param("offset") Integer offset,
        @Param("size") Integer size
    );

    long countEligiblePledgeReleaseBills(
        @Param("channelCode") String channelCode,
        @Param("participantCode") String participantCode,
        @Param("keyword") String keyword,
        @Param("keywordAmount") BigDecimal keywordAmount,
        @Param("keywordDate") LocalDate keywordDate,
        @Param("matchedCodes") List<String> matchedCodes
    );

    List<InitiationPledgeBillRow> findEligiblePledgeReleaseBills(
        @Param("channelCode") String channelCode,
        @Param("participantCode") String participantCode,
        @Param("keyword") String keyword,
        @Param("keywordAmount") BigDecimal keywordAmount,
        @Param("keywordDate") LocalDate keywordDate,
        @Param("matchedCodes") List<String> matchedCodes,
        @Param("focusPackageNo") String focusPackageNo,
        @Param("offset") Integer offset,
        @Param("size") Integer size
    );

    long countEligibleRecourseSettlementBills(
        @Param("channelCode") String channelCode,
        @Param("participantCode") String participantCode,
        @Param("keyword") String keyword,
        @Param("keywordAmount") BigDecimal keywordAmount,
        @Param("keywordDate") LocalDate keywordDate,
        @Param("matchedCodes") List<String> matchedCodes
    );

    List<InitiationRecourseBillRow> findEligibleRecourseSettlementBills(
        @Param("channelCode") String channelCode,
        @Param("participantCode") String participantCode,
        @Param("keyword") String keyword,
        @Param("keywordAmount") BigDecimal keywordAmount,
        @Param("keywordDate") LocalDate keywordDate,
        @Param("matchedCodes") List<String> matchedCodes,
        @Param("focusPackageNo") String focusPackageNo,
        @Param("offset") Integer offset,
        @Param("size") Integer size
    );

    long countEligibleCancelBills(
        @Param("channelCode") String channelCode,
        @Param("participantCode") String participantCode,
        @Param("keyword") String keyword,
        @Param("keywordAmount") BigDecimal keywordAmount,
        @Param("keywordDate") LocalDate keywordDate,
        @Param("matchedCodes") List<String> matchedCodes
    );

    List<InitiationCancelBillRow> findEligibleCancelBills(
        @Param("channelCode") String channelCode,
        @Param("participantCode") String participantCode,
        @Param("keyword") String keyword,
        @Param("keywordAmount") BigDecimal keywordAmount,
        @Param("keywordDate") LocalDate keywordDate,
        @Param("matchedCodes") List<String> matchedCodes,
        @Param("focusPackageNo") String focusPackageNo,
        @Param("offset") Integer offset,
        @Param("size") Integer size
    );
}
