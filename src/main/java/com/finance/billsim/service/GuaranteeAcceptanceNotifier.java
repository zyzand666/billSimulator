package com.finance.billsim.service;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.GuaranteeRecord;
import com.finance.billsim.domain.MessageRecord;
import org.springframework.stereotype.Service;

/**
 * 承兑保证成功后的出票人通知。
 *
 * <p><b>职责契约：</b>只负责判断保证类型并调用统一通知服务，不修改票据、保证记录或业务案例状态。
 * <p><b>结构说明：</b>依赖 `CommonNotificationService` 生成 CIM.019.001；仅当被保证人等于票据承兑人且票据处于已承兑/待收票时发送 AR05。
 * <p><b>关键不变量：</b>保证申请和业务状态已由调用方完成持久化；重复调用由统一通知服务的幂等键去重。
 */
@Service
public class GuaranteeAcceptanceNotifier {
    private final CommonNotificationService notificationService;

    /**
     * 构造通知器并保存统一通知服务。
     *
     * <p>实现要点：只做依赖注入，不执行数据库或网络副作用。
     *
     * @param notificationService 统一 CIM.018/CIM.019 通知服务。
     */
    public GuaranteeAcceptanceNotifier(CommonNotificationService notificationService) {
        this.notificationService = notificationService;
    }

    /**
     * 承兑保证成功时通知出票人；其他保证类型或状态不发送。
     *
     * <p>实现要点：比较保证记录中的被保证人与票据承兑人，并校验票据已恢复为已承兑/待收票，
     * 命中后以原保证申请为源报文生成 AR05 通知。
     *
     * @param application 原保证申请报文实例。
     * @param bill 保证成功后恢复的票据快照。
     * @param guarantee 保证记录，包含被保证人和保证人信息。
     * @param businessCaseId 保证业务案例主键。
     * @param note 业务备注或处理说明。
     */
    public void notifyAccepted(
        MessageRecord application,
        BillRecord bill,
        GuaranteeRecord guarantee,
        Long businessCaseId,
        String note
    ) {
        if (application == null || bill == null || guarantee == null) {
            return;
        }
        if (!isAcceptanceGuarantee(bill, guarantee)) {
            return;
        }
        if (bill.getDrawerChannelCode() == null) {
            return;
        }
        // 规范要求 AR05 的业务行为人为承兑保证人，备注1为被保证人备注、备注2为保证人备注。
        notificationService.notifyBillChange(
            application,
            bill,
            businessCaseId,
            "AR05",
            guarantee.getGuarantorChannelCode(),
            guarantee.getGuarantorParticipantIdentifier(),
            null,
            note,
            "保证人同意承兑保证",
            "guarantee:" + application.getId(),
            bill.getDrawerChannelCode()
        );
    }

    /**
     * 判断当前保证是否为承兑保证。
     *
     * <p>实现要点：被保证人必须与票据承兑人的渠道和识别代码一致，且票据已恢复为
     * 已承兑/待收票；承兑保证发生在提示承兑后、提示收票前。
     *
     * @param bill 保证成功后的票据快照。
     * @param guarantee 保证记录，提供被保证人渠道和主体识别代码。
     *
     * @return 命中承兑保证时返回 `true`。
     */
    private boolean isAcceptanceGuarantee(BillRecord bill, GuaranteeRecord guarantee) {
        return same(bill.getAcceptorChannelCode(), guarantee.getGuaranteedPartyChannelCode())
            && same(
                bill.getAcceptorParticipantIdentifier(),
                guarantee.getGuaranteedPartyParticipantIdentifier()
            )
            && "已承兑".equals(bill.getBillStatus())
            && "待收票".equals(bill.getCirculationFlag());
    }

    /**
     * 比较两个业务标识是否完全一致。
     *
     * <p>实现要点：空值不相等，避免缺失主体被误判为承兑保证。
     *
     * @param left 票据承兑人的渠道或主体识别代码。
     * @param right 保证记录中的被保证人渠道或主体识别代码。
     *
     * @return 两边均非空且相等时返回 `true`。
     */
    private boolean same(String left, String right) {
        return left != null && left.equals(right);
    }
}
