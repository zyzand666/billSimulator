package com.finance.billsim.service;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BusinessCaseRecord;
import com.finance.billsim.domain.DayEndItemResult;
import com.finance.billsim.domain.TradeBillRecord;
import com.finance.billsim.domain.TradeDealRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.TradeFamilyMapper;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * 质押式回购（BT02/匿名点击）、买断式回购（BT03）与再贴现质押式回购（RBT02）到期结算日日终自动解押/返还服务。
 *
 * <p><b>职责契约：</b>在日终 `BILL_DUE_TRANSITION` 任务内处理到期结算日不晚于当前营业日的回购成交单：
 * 质押式回购将标的票据从「已质押」恢复为「可流通」并下发 RE1022/RE3022 CAS.001.002；
 * 买断式回购将标的票据权属返还正回购方并下发 RE1032 CAS.001.002 与 CIM.025.001；
 * 成交单状态标记为 `MATURED` 实现幂等防重跑。
 */
@Service
public class TradeRepoMaturityService {
    private final TradeFamilyMapper tradeFamilyMapper;
    private final BusinessMapper businessMapper;
    private final TradeSupportService tradeSupportService;
    private final TradeSettlementSupportService settlementSupportService;
    private final ApprovalOrchestrationService orchestrationService;

    public TradeRepoMaturityService(
        TradeFamilyMapper tradeFamilyMapper,
        BusinessMapper businessMapper,
        TradeSupportService tradeSupportService,
        TradeSettlementSupportService settlementSupportService,
        ApprovalOrchestrationService orchestrationService
    ) {
        this.tradeFamilyMapper = tradeFamilyMapper;
        this.businessMapper = businessMapper;
        this.tradeSupportService = tradeSupportService;
        this.settlementSupportService = settlementSupportService;
        this.orchestrationService = orchestrationService;
    }

    /**
     * 处理单笔到期回购成交单的到期结算、解押或返还。
     *
     * @param dealId 成交单编号。
     * @param businessDate 当前日终业务日期。
     * @param runLabel 日终运行标识。
     * @return 单笔日终明细结果。
     */
    public DayEndItemResult processMatureRepoDeal(
        String dealId,
        LocalDate businessDate,
        String runLabel
    ) {
        TradeDealRecord deal = tradeFamilyMapper.findDealByDealId(dealId);
        if (deal == null) {
            return DayEndItemResult.skipped(
                "REPO_DEAL_NOT_FOUND",
                "回购成交单不存在：" + dealId
            );
        }
        if (!"COMPLETED".equals(deal.getDealStatus())) {
            return DayEndItemResult.skipped(
                "REPO_DEAL_ALREADY_PROCESSED",
                "回购成交单状态为 " + deal.getDealStatus() + "，跳过到期处理"
            );
        }
        if (deal.getSecondSettlementDate() == null
            || deal.getSecondSettlementDate().isAfter(businessDate)) {
            return DayEndItemResult.skipped(
                "REPO_DEAL_NOT_DUE",
                "回购成交单到期结算日为 " + deal.getSecondSettlementDate() + "，尚未到期"
            );
        }
        BusinessCaseRecord businessCase = deal.getBusinessCaseId() == null
            ? null
            : businessMapper.findBusinessCaseByIdForUpdate(deal.getBusinessCaseId());
        List<TradeBillRecord> tradeBills = tradeFamilyMapper.findTradeBills(
            deal.getTradeObjectType(),
            deal.getTradeObjectId()
        );
        boolean isBuyoutRepo = "BT03".equals(deal.getBusinessType());
        String sellerChannel = tradeSupportService.channelForParticipant(deal.getSellerBranch());
        if (sellerChannel == null || sellerChannel.isEmpty()) {
            sellerChannel = deal.getSellerBranch();
        }
        List<BillRecord> settledBills = new ArrayList<BillRecord>();
        for (TradeBillRecord tradeBill : tradeBills) {
            BillRecord bill = tradeSupportService.lockBill(
                businessMapper,
                tradeBill.getPackageNo(),
                tradeBill.getSubrange()
            );
            if (bill == null) {
                continue;
            }
            if (isBuyoutRepo) {
                // 买断式回购到期：将票据权属由逆回购方返还给正回购方
                if (!"已结清".equals(bill.getBillStatus()) && !"已终止".equals(bill.getBillStatus())) {
                    orchestrationService.transitionBill(
                        null,
                        bill,
                        businessCase,
                        bill.getBillStatus(),
                        "可流通",
                        bill.getTransferabilityMark(),
                        deal.getSellerBranch(),
                        deal.getSellerBranch(),
                        sellerChannel,
                        "TRADE_REPO_BUYOUT_MATURED",
                        "day-end:" + runLabel
                    );
                }
            } else if ("已质押".equals(bill.getCirculationFlag())) {
                // 质押式回购 / 再贴现质押回购到期：解除质押恢复为可流通
                String maturityEvent = "RBT02".equals(deal.getBusinessType())
                    ? "REDISCOUNT_PLEDGE_MATURED"
                    : "TRADE_REPO_PLEDGE_MATURED";
                orchestrationService.transitionBill(
                    null,
                    bill,
                    businessCase,
                    bill.getBillStatus(),
                    "可流通",
                    bill.getTransferabilityMark(),
                    bill.getCurrentHolderParticipantCode(),
                    bill.getCurrentHolderParticipantIdentifier(),
                    bill.getCurrentHolderChannelCode(),
                    maturityEvent,
                    "day-end:" + runLabel
                );
            }
            settledBills.add(businessMapper.findBillById(bill.getId()));
        }
        tradeFamilyMapper.updateDealClearing(
            deal.getId(),
            "COMPLETED",
            "MATURED",
            null,
            deal.getResponseMessageInstanceId()
        );
        String stlType = "RBT02".equals(deal.getBusinessType())
            ? "RE3022" : (isBuyoutRepo ? "RE1032" : "RE1022");
        BigDecimal maturityAmount = deal.getSecondSettlementAmount() != null
            ? deal.getSecondSettlementAmount() : deal.getDealAmount();
        String settlementMode = deal.getSettlementMode() != null && !deal.getSettlementMode().isEmpty()
            ? deal.getSettlementMode() : "ST01";
        String clearType = deal.getClearType() != null && !deal.getClearType().isEmpty()
            ? deal.getClearType() : "CT01";
        BigDecimal maturityPayInt = deal.getSecondPayInterest() != null
            ? deal.getSecondPayInterest() : BigDecimal.ZERO;
        String corrId = UUID.randomUUID().toString();
        String deliveryOrderNo = settlementSupportService.emitTradeCas001(
            null,
            corrId,
            deal.getBusinessCaseId(),
            deal.getDealId(),
            stlType,
            settlementMode,
            clearType,
            maturityAmount,
            maturityPayInt,
            settledBills,
            deal.getBuyerBranch(),
            deal.getSellerBranch(),
            true,
            null
        );
        if (isBuyoutRepo && !settledBills.isEmpty()) {
            settlementSupportService.emitCim025ForBills(
                null,
                null,
                null,
                deliveryOrderNo,
                corrId,
                deal.getBusinessCaseId(),
                deal.getSellerBranch(),
                settledBills
            );
        }
        return DayEndItemResult.succeeded(
            "REPO_DEAL_MATURED",
            "回购成交单 " + dealId + "（" + deal.getBusinessType() + "）已到期"
                + (isBuyoutRepo ? "返还" : "解押") + "，涉及票据 " + settledBills.size() + " 张",
            null
        );
    }
}
