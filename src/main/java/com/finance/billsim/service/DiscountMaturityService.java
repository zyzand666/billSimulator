package com.finance.billsim.service;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BillStateEventRecord;
import com.finance.billsim.domain.BusinessCaseRecord;
import com.finance.billsim.domain.DayEndItemResult;
import com.finance.billsim.domain.DiscountRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.DiscountMapper;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 回购式贴现到期未赎回时的状态恢复任务。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `discountMapper`、`businessMapper`、`notificationService`、`clock`、`processLockedDiscount`；主要入口包括 `DiscountMaturityService`、`releaseOverdueRepoDiscounts`、`processOverdueRepoDiscount`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class DiscountMaturityService {
    private final DiscountMapper discountMapper;
    private final BusinessMapper businessMapper;
    private final CommonNotificationService notificationService;
    private final BusinessDateProvider businessDateProvider;
    private final Clock clock;

    /**
     * 构造 `DiscountMaturityService` 并保存运行期协作者。注入内容包括：贴现持久化接口，用于读取或写入相关表、业务持久化接口，用于读取或写入相关表、notification业务组件，用于完成对应的校验、编排或持久化、统一业务时钟，测试可注入固定时间
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param discountMapper 贴现持久化接口，用于读取或写入相关表。
     * @param businessMapper 业务持久化接口，用于读取或写入相关表。
     * @param notificationService notification业务组件，用于完成对应的校验、编排或持久化。
     * @param businessDateProvider 票交所业务日期提供者。
     * @param clock 统一业务时钟，测试可注入固定时间。
     */
    public DiscountMaturityService(
        DiscountMapper discountMapper,
        BusinessMapper businessMapper,
        CommonNotificationService notificationService,
        BusinessDateProvider businessDateProvider,
        Clock clock
    ) {
        this.discountMapper = discountMapper;
        this.businessMapper = businessMapper;
        this.notificationService = notificationService;
        this.businessDateProvider = businessDateProvider;
        this.clock = clock;
    }

    /**
     * 处理`OverdueRepoDiscounts`涉及的主数据、权属或并发状态变更。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     */
    @Transactional
    public void releaseOverdueRepoDiscounts() {
        LocalDate today = businessDateProvider.currentDate();
        List<DiscountRecord> overdue = discountMapper.findRepoDiscountsDueBefore(today);
        for (DiscountRecord discount : overdue) {
            processLockedDiscount(null, discount, today, "discount-maturity-legacy");
        }
    }

    /**
     * 执行`OverdueRepoDiscount`的完整业务步骤，协调业务记录、票据状态和应答；任一步失败都会终止当前处理。
     *
     * <p>实现要点：使用行锁或锁定查询取得当前业务记录，为并发状态变更建立一致性基础。
     *
     * @param discountId 贴现业务标识。
     * @param businessDate 业务日期业务日期。
     * @param runReference runreference字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    @Transactional
    public DayEndItemResult processOverdueRepoDiscount(
        Long discountId,
        LocalDate businessDate,
        String runReference
    ) {
        DiscountRecord snapshot = discountMapper.findDiscountById(discountId);
        if (snapshot == null) {
            return DayEndItemResult.skipped(
                "REPO_DISCOUNT_ALREADY_PROCESSED",
                "回购贴现已赎回、已逾期或不存在"
            );
        }
        // 统一按 sim_business_case -> sim_bill -> sim_discount 顺序加锁，避免与 CIM.004/NES.008 死锁。
        if (snapshot.getBusinessCaseId() != null) {
            businessMapper.findBusinessCaseByIdForUpdate(snapshot.getBusinessCaseId());
        }
        BillRecord bill = snapshot.getBillId() != null
            ? businessMapper.findBillForUpdateById(snapshot.getBillId())
            : businessMapper.findBillForUpdate(snapshot.getPackageNo());
        DiscountRecord discount = discountMapper.findRepoDiscountByIdForUpdate(discountId);
        if (discount == null) {
            return DayEndItemResult.skipped(
                "REPO_DISCOUNT_ALREADY_PROCESSED",
                "回购贴现已赎回、已逾期或不存在"
            );
        }
        if (discount.getRedemptionDueDate() == null
            || discount.getRedemptionDueDate().isAfter(businessDate)) {
            return DayEndItemResult.skipped(
                "REPO_REDEMPTION_NOT_DUE",
                "回购赎回截止日尚未到达"
            );
        }
        return processLockedDiscount(bill, discount, businessDate, "day-end:" + runReference);
    }

    /**
     * 执行`LockedDiscount`的完整业务步骤，协调业务记录、票据状态和应答；任一步失败都会终止当前处理。
     *
     * <p>实现要点：使用行锁或锁定查询取得当前业务记录，为并发状态变更建立一致性基础；把新建记录写入数据库并保留业务关联；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param discount 贴现对象，类型为 `DiscountRecord`，作为“processLockedDiscount”处理的输入。
     * @param businessDate 业务日期业务日期。
     * @param operatorId operator业务标识。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    private DayEndItemResult processLockedDiscount(
        BillRecord lockedBill,
        DiscountRecord discount,
        LocalDate businessDate,
        String operatorId
    ) {
        BillRecord bill = lockedBill != null
            ? lockedBill
            : (discount.getBillId() != null
                ? businessMapper.findBillForUpdateById(discount.getBillId())
                : businessMapper.findBillForUpdate(discount.getPackageNo()));
        if (bill == null) {
            throw new BusinessValidationException(
                "REPO_DISCOUNT_BILL_NOT_FOUND",
                "回购贴现关联票据不存在：" + discount.getPackageNo()
            );
        }
        if (!"待赎回".equals(bill.getCirculationFlag())) {
            return DayEndItemResult.skipped(
                "REPO_BILL_NOT_WAITING_REDEMPTION",
                "票据已不处于待赎回状态"
            );
        }
        int updated = businessMapper.updateBillState(
            bill.getId(),
            bill.getBillStatus(),
            discount.getOriginalCirculationFlag(),
            bill.getTransferabilityMark(),
            bill.getCurrentHolderParticipantCode(),
            bill.getCurrentHolderParticipantIdentifier(),
            bill.getCurrentHolderChannelCode(),
            bill.getVersionNo()
        );
        if (updated != 1) {
            throw new BusinessValidationException(
                "REPO_DISCOUNT_CONCURRENT_UPDATE",
                "回购贴现到期处理发生并发冲突"
            );
        }
        BillStateEventRecord event = new BillStateEventRecord();
        event.setBillId(bill.getId());
        event.setBusinessCaseId(discount.getBusinessCaseId());
        event.setTriggerMessageInstanceId(null);
        event.setEventType("DISCOUNT_REPO_REDEMPTION_OVERDUE");
        event.setOldBillStatus(bill.getBillStatus());
        event.setNewBillStatus(bill.getBillStatus());
        event.setOldCirculationFlag("待赎回");
        event.setNewCirculationFlag(discount.getOriginalCirculationFlag());
        event.setOldHolderParticipantCode(bill.getCurrentHolderParticipantCode());
        event.setNewHolderParticipantCode(bill.getCurrentHolderParticipantCode());
        event.setEventTime(LocalDateTime.now(clock));
        event.setOperatorType("SYSTEM");
        event.setOperatorId(operatorId);
        businessMapper.insertBillStateEvent(event);
        discountMapper.markDiscountOverdue(discount.getId());
        BillRecord refreshedBill = businessMapper.findBillById(bill.getId());
        notificationService.notifyBillChange(
            null,
            refreshedBill,
            discount.getBusinessCaseId(),
            "AR11",
            discount.getInvestorChannelCode(),
            discount.getInvestorParticipantIdentifier(),
            null,
            "回购式贴现已逾赎回截止日",
            null,
            "discount-overdue:" + discount.getId(),
            discount.getInvestorChannelCode(),
            discount.getApplicantChannelCode()
        );
        BusinessCaseRecord businessCase =
            businessMapper.findBusinessCaseById(discount.getBusinessCaseId());
        if (businessCase != null) {
            businessMapper.updateBusinessCaseStatus(
                businessCase.getId(),
                "OVERDUE",
                "REPO_REDEMPTION_DUE_DATE_PASSED"
            );
        }
        return DayEndItemResult.succeeded(
            "REPO_DISCOUNT_OVERDUE",
            "回购贴现已标记逾期并恢复原流通状态，业务日期 " + businessDate,
            null
        );
    }
}
