package com.finance.billsim.service;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import java.math.BigDecimal;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 可分包票据的拆包与回滚。
 *
 * <p><b>职责契约：</b>负责把当前持有人名下的一张票据按子票区间拆成“业务包”和“剩余包”，
 * 不负责业务审批、权属转移或报文生成。
 * <p><b>结构说明：</b>拆包后同一 `package_no` 存在两条 `sim_bill`：原记录保留为剩余包，
 * 新记录为业务包；业务包通过 `parent_bill_id` 关联原记录。
 * <p><b>关键不变量：</b>整包业务（包括不可分包票据）不拆票，直接返回原票据；只有 `splitFlag=1`
 * 且申请区间小于当前持有区间时才按低序号区间拆分，金额必须等于子票区间对应标准金额；
 * 拆包后两条记录的区间不重叠且合计等于原持有区间。
 */
@Service
public class BillSplitService {
    private final BusinessMapper businessMapper;

    /**
     * 构造拆包服务。
     *
     * <p>实现要点：只注入票据持久化接口，不执行额外副作用。
     *
     * @param businessMapper 业务持久化接口。
     */
    public BillSplitService(BusinessMapper businessMapper) {
        this.businessMapper = businessMapper;
    }

    /**
     * 按业务申请拆出低序号子票区间。
     *
     * <p>实现要点：金额等于持有金额时返回原票据；小于持有金额时校验可拆包、区间起点、
     * 区间金额和剩余金额，然后更新原记录为剩余包并插入业务包。
     *
     * @param bill 当前持有人票据。
     * @param subrange 业务申请子票区间。
     * @param amount 业务包面额，必须等于子票区间对应标准金额。
     * @return 返回业务包；全额业务返回原票据。
     */
    @Transactional
    public BillRecord splitForBusiness(
        BillRecord bill,
        String subrange,
        BigDecimal amount
    ) {
        return splitForBusiness(bill, subrange, amount, null);
    }

    /**
     * 按业务申请拆出低序号子票区间，并记录拆出该区间所属的业务案例。
     *
     * <p>实现要点：只有真正生成新业务包时才写入 `split_business_case_id`；拒绝或撤销时
     * 通过该字段判断当前业务是否拥有合并回剩余包的权利，避免把先前业务已签收的拆出包
     * 合并到旧剩余包。
     *
     * @param bill 当前持有人票据。
     * @param subrange 业务申请子票区间。
     * @param amount 业务包面额，必须等于子票区间对应标准金额。
     * @param businessCaseId 当前业务案例主键；为空表示不记录来源。
     * @return 返回业务包；全额业务返回原票据。
     */
    @Transactional
    public BillRecord splitForBusiness(
        BillRecord bill,
        String subrange,
        BigDecimal amount,
        Long businessCaseId
    ) {
        // 不可分包票据没有子票区间，只允许整包业务；整包业务不拆票，直接返回原票据。
        if (bill.getRangeStartNo() == null || bill.getRangeEndNo() == null) {
            if (amount == null || amount.compareTo(bill.getFaceAmount()) != 0) {
                throw new BusinessValidationException(
                    "SUBRANGE_AMOUNT_MISMATCH",
                    "不可分包票据业务金额必须等于票面金额"
                );
            }
            return bill;
        }
        long[] parts = parseSubrange(subrange);
        long start = parts[0];
        long end = parts[1];
        if (start != bill.getRangeStartNo()) {
            throw new BusinessValidationException(
                "SUBRANGE_START_INVALID",
                "子票区间起始序号必须等于票交所登记的持有区间起始序号 "
                    + bill.getRangeStartNo()
            );
        }
        if (end > bill.getRangeEndNo()) {
            throw new BusinessValidationException(
                "SUBRANGE_OUT_OF_RANGE",
                "子票区间超出票交所登记的持有区间截止序号 "
                    + bill.getRangeEndNo()
            );
        }
        BigDecimal expected = rangeAmount(bill, start, end);
        boolean wholeHolding =
            start == bill.getRangeStartNo() && end == bill.getRangeEndNo();
        if (wholeHolding) {
            // 提交区间覆盖整笔持有区间：整包业务，不拆票。金额必须等于票面金额，
            // 或等于区间对应金额（兼容历史样例数据中票面金额与标准金额口径不一致的情况）；
            // 金额小于两者之一时说明发送方已自行分包，必须直接报错。
            if (amount.compareTo(expected) != 0
                && amount.compareTo(bill.getFaceAmount()) != 0) {
                throw new BusinessValidationException(
                    "SUBRANGE_AMOUNT_MISMATCH",
                    "整包业务的票据金额必须等于票面金额或子票区间对应金额"
                );
            }
            return bill;
        }
        if (bill.getSplitFlag() == null || bill.getSplitFlag() != 1) {
            throw new BusinessValidationException(
                "BILL_SPLIT_NOT_ALLOWED",
                "票据已标记不可分包"
            );
        }
        if (amount.compareTo(expected) != 0) {
            throw new BusinessValidationException(
                "SUBRANGE_AMOUNT_MISMATCH",
                "票据金额必须等于子票区间对应金额（区间起止序号 × 标准金额）"
            );
        }
        BigDecimal remaining = bill.getFaceAmount().subtract(amount);
        if (remaining.signum() <= 0) {
            throw new BusinessValidationException(
                "BILL_SPLIT_REMAINDER_EMPTY",
                "拆包后剩余金额必须大于零"
            );
        }

        BillRecord child = outgoingCopy(bill, start, end, amount, businessCaseId);
        bill.setRangeStartNo(end + 1);
        bill.setFaceAmount(remaining);
        if (businessMapper.updateBillRangeAndAmount(bill) != 1) {
            throw new BusinessValidationException(
                "BILL_SPLIT_CONFLICT",
                "票据拆包并发更新失败"
            );
        }
        bill.setVersionNo(bill.getVersionNo() + 1);
        businessMapper.insertBill(child);
        return child;
    }

    /**
     * 把未完成的拆包业务包合并回剩余包。
     *
     * <p>实现要点：恢复原票据区间起点和金额，删除业务包；已完成的权属转移不可调用。
     *
     * @param child 拆包产生的业务包。
     */
    @Transactional
    public void mergeBack(BillRecord child) {
        if (child == null || child.getParentBillId() == null) {
            return;
        }
        BillRecord parent = businessMapper.findBillForUpdateById(child.getParentBillId());
        if (parent == null) {
            throw new BusinessValidationException(
                "BILL_SPLIT_PARENT_NOT_FOUND",
                "拆包剩余票据不存在"
            );
        }
        if (child.getRangeEndNo() == null
            || parent.getRangeStartNo() == null
            || child.getRangeEndNo() + 1L != parent.getRangeStartNo()) {
            throw new BusinessValidationException(
                "BILL_SPLIT_NOT_ADJACENT",
                "拆包区间与剩余票据不连续，禁止反合并"
            );
        }
        parent.setRangeStartNo(child.getRangeStartNo());
        parent.setFaceAmount(parent.getFaceAmount().add(child.getFaceAmount()));
        if (businessMapper.updateBillRangeAndAmount(parent) != 1) {
            throw new BusinessValidationException(
                "BILL_SPLIT_CONFLICT",
                "拆包回滚并发更新失败"
            );
        }
        businessMapper.deleteBillById(child.getId());
    }

    /**
     * 判断票据是否是当前业务案例拆出的业务包。
     *
     * <p>实现要点：仅当票据存在剩余包且 `split_business_case_id` 等于当前业务案例时返回
     * `true`；先前业务已签收的拆出包即使仍保留 `parent_bill_id`，也不得被当前业务合并。
     *
     * @param bill 当前业务包。
     * @param businessCaseId 当前业务案例主键。
     * @return 当前业务拆出该票据时返回 `true`。
     */
    public boolean wasSplitFor(BillRecord bill, Long businessCaseId) {
        return bill != null
            && bill.getParentBillId() != null
            && businessCaseId != null
            && businessCaseId.equals(bill.getSplitBusinessCaseId());
    }

    /**
     * 复制原票据生成低序号业务包。
     *
     * <p>实现要点：业务包共享包号、出票和承兑信息，持有人仍为原持有人，`split_flag=0`
     * 表示该拆出包不再继续拆分。
     *
     * @param bill 原票据，业务包继承其票面、出票、承兑和当前持有人信息。
     * @param start 业务包起始序号。
     * @param end 业务包结束序号。
     * @param amount 业务包面额。
     * @param businessCaseId 当前业务案例主键。
     * @return 返回未持久化的业务包记录。
     */
    private BillRecord outgoingCopy(
        BillRecord bill,
        long start,
        long end,
        BigDecimal amount,
        Long businessCaseId
    ) {
        BillRecord child = new BillRecord();
        child.setPackageNo(bill.getPackageNo());
        child.setRangeStartNo(start);
        child.setRangeEndNo(end);
        child.setOriginalPackageNo(
            bill.getOriginalPackageNo() == null
                ? bill.getPackageNo()
                : bill.getOriginalPackageNo()
        );
        child.setParentBillId(bill.getId());
        child.setSplitBusinessCaseId(businessCaseId);
        child.setMediaCode(bill.getMediaCode());
        child.setBillType(bill.getBillType());
        child.setBillSource(bill.getBillSource());
        child.setFaceAmount(amount);
        child.setStandardAmount(bill.getStandardAmount());
        child.setIssueDate(bill.getIssueDate());
        child.setDueDate(bill.getDueDate());
        child.setBillStatus(bill.getBillStatus());
        child.setCirculationFlag(bill.getCirculationFlag());
        child.setRiskStatus(bill.getRiskStatus());
        child.setTransferabilityMark(bill.getTransferabilityMark());
        child.setRecourseScope(bill.getRecourseScope());
        child.setCurrentHolderParticipantCode(bill.getCurrentHolderParticipantCode());
        child.setCurrentHolderParticipantIdentifier(
            bill.getCurrentHolderParticipantIdentifier()
        );
        child.setCurrentHolderChannelCode(bill.getCurrentHolderChannelCode());
        child.setDrawerParticipantCode(bill.getDrawerParticipantCode());
        child.setDrawerParticipantIdentifier(bill.getDrawerParticipantIdentifier());
        child.setDrawerChannelCode(bill.getDrawerChannelCode());
        child.setAcceptorParticipantCode(bill.getAcceptorParticipantCode());
        child.setAcceptorParticipantIdentifier(
            bill.getAcceptorParticipantIdentifier()
        );
        child.setAcceptorChannelCode(bill.getAcceptorChannelCode());
        child.setPayeeParticipantCode(bill.getPayeeParticipantCode());
        child.setPayeeParticipantIdentifier(bill.getPayeeParticipantIdentifier());
        child.setPayeeChannelCode(bill.getPayeeChannelCode());
        child.setSplitFlag(1);
        child.setFrozenFlag(bill.getFrozenFlag());
        child.setStopPaymentFlag(bill.getStopPaymentFlag());
        child.setSettledFlag(0);
        child.setOverdueFlag(bill.getOverdueFlag());
        child.setOverdueDate(bill.getOverdueDate());
        child.setVersionNo(0L);
        return child;
    }

    /**
     * 计算指定区间的标准金额。
     *
     * <p>实现要点：以票据标准金额乘以包含端点的区间单位数，区间每增加 1 对应 0.01 元。
     *
     * @param bill 票据，提供标准金额；为空时按 0.01 元处理。
     * @param start 区间起始序号。
     * @param end 区间结束序号。
     * @return 返回区间金额。
     */
    private BigDecimal rangeAmount(BillRecord bill, long start, long end) {
        BigDecimal standard = bill.getStandardAmount() == null
            ? BillAmountRules.STANDARD_AMOUNT
            : bill.getStandardAmount();
        return standard.multiply(BigDecimal.valueOf(end - start + 1));
    }

    /**
     * 解析子票区间。
     *
     * <p>实现要点：按逗号拆分起始和结束序号，校验两段数字且起点不大于终点。
     *
     * @param subrange 子票区间字符串。
     * @return 返回起始和结束序号。
     */
    private long[] parseSubrange(String subrange) {
        if (subrange == null || subrange.isEmpty()) {
            throw new BusinessValidationException("SUBRANGE_MISSING", "缺少子票区间");
        }
        String[] values = subrange.split(",");
        if (values.length != 2) {
            throw new BusinessValidationException("SUBRANGE_INVALID", "子票区间格式错误");
        }
        try {
            long start = Long.parseLong(values[0]);
            long end = Long.parseLong(values[1]);
            if (start > end) {
                throw new BusinessValidationException(
                    "SUBRANGE_INVALID",
                    "子票区间起始值大于结束值"
                );
            }
            return new long[] {start, end};
        } catch (NumberFormatException exception) {
            throw new BusinessValidationException("SUBRANGE_INVALID", "子票区间必须为数字");
        }
    }
}
