package com.finance.billsim.service;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BusinessCaseRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 日终清退未应答业务，并生成 CIM.018/NT06 或 NT07 清退通知。
 *
 * <p><b>职责契约：</b>根据日终候选的业务案例主键加载案例，交由 CIM.004 的撤销分支
 * 恢复票据和业务关系；清退成功后按清退时点生成 NT06（到期前一日）或 NT07（日终不应答），
 * 通知原业务申请人和应答人。
 * <p><b>结构说明：</b>依赖票据/报文 Mapper、CIM.004 结果服务、统一通知服务和通知目标解析器；
 * 不直接拼接 XML，也不在业务处理器内重复实现通知目标判断。
 * <p><b>关键不变量：</b>清退通知只能基于真实存在的原申请报文生成；清退、状态恢复和通知处于
 * 同一事务，任一步失败都必须回滚，不能留下“已清退但没有通知”的部分状态。
 */
@Service
public class PendingBusinessExpiryService {
    private final BusinessMapper businessMapper;
    private final MessageMapper messageMapper;
    private final Cim004ResponseService responseService;
    private final CommonNotificationService notificationService;
    private final NotificationTargetResolver targetResolver;
    private final BusinessDateService businessDateService;

    /**
     * 构造未应答业务清退服务。
     *
     * <p>实现要点：只做依赖注入，不执行数据库、通知或外部网络副作用。
     *
     * @param businessMapper 业务持久化接口。
     * @param messageMapper 报文持久化接口。
     * @param responseService CIM.004 业务结果处理服务。
     * @param notificationService 统一 CIM.018/CIM.019 通知服务。
     * @param targetResolver 通知目标解析器。
     * @param businessDateService 业务日期服务，用于按下一营业日判断 T-1 顺延清退。
     */
    public PendingBusinessExpiryService(
        BusinessMapper businessMapper,
        MessageMapper messageMapper,
        Cim004ResponseService responseService,
        CommonNotificationService notificationService,
        NotificationTargetResolver targetResolver,
        BusinessDateService businessDateService
    ) {
        this.businessMapper = businessMapper;
        this.messageMapper = messageMapper;
        this.responseService = responseService;
        this.notificationService = notificationService;
        this.targetResolver = targetResolver;
        this.businessDateService = businessDateService;
    }

    /**
     * 清退指定业务案例，并按业务日期生成对应清退通知。
     *
     * <p>实现要点：先读取业务案例和根申请报文，再调用 CIM.004 撤销分支恢复票据；只有返回
     * `PENDING_BUSINESS_EXPIRED` 时才生成 NT06/NT07，其他结果原样返回，避免误报已清退。
     *
     * @param businessCaseId 业务案例主键。
     * @param businessDate 日终业务日期，写入通知的 `NtInf/Dt`。
     *
     * @return 返回清退结果。
     */
    @Transactional
    public String expire(Long businessCaseId, LocalDate businessDate) {
        // 先锁业务案例再锁票据，与 CIM.002/CIM.004 锁顺序一致，避免并发签收或撤回造成状态覆盖或死锁。
        BusinessCaseRecord businessCase =
            businessMapper.findBusinessCaseByIdForUpdate(businessCaseId);
        MessageRecord application = businessCase == null
            || businessCase.getRootMessageInstanceId() == null
            ? null
            : messageMapper.findById(businessCase.getRootMessageInstanceId());
        String result = responseService.expirePendingBusiness(businessCase);
        if (result == null || !result.startsWith("PENDING_BUSINESS_EXPIRED")) {
            return result;
        }
        notifyExpired(businessCase, application, businessDate);
        return result;
    }

    /**
     * 生成未应答业务清退通知。
     *
     * <p>实现要点：票据到期日为业务日期次日时使用 NT06（到期前一日清理），其余使用 NT07
     * （业务日终清理）；清退原因分别填写 CR03、CR02。通知对象为原申请人和应答人，同一渠道
     * 只生成一个通知。
     *
     * @param businessCase 被清退的业务案例。
     * @param application 原业务申请报文。
     * @param businessDate 日终业务日期。
     */
    private void notifyExpired(
        BusinessCaseRecord businessCase,
        MessageRecord application,
        LocalDate businessDate
    ) {
        if (businessCase == null || application == null) {
            return;
        }
        BillRecord bill = responseService.lockTargetBill(
            businessCase,
            application.getBusinessPackageNo()
        );
        if (bill == null) {
            return;
        }
        LocalDate nextBusinessDate = businessDate == null
            ? null
            : businessDateService.nextBusinessDate(businessDate);
        boolean dueTomorrow = businessDate != null
            && bill.getDueDate() != null
            && bill.getDueDate().isAfter(businessDate)
            && !bill.getDueDate().isAfter(nextBusinessDate);
        String notificationType = dueTomorrow ? "NT06" : "NT07";
        String clearanceReason = dueTomorrow ? "CR03" : "CR02";
        List<String> targets = new ArrayList<String>();
        addTarget(targets, application.getSenderChannelCode());
        addTarget(
            targets,
            targetResolver.channelForParticipant(
                businessCase.getCounterpartyParticipantCode(),
                null
            )
        );
        if (targets.isEmpty()) {
            return;
        }
        notificationService.notifyBusiness(
            application,
            bill,
            notificationType,
            clearanceReason,
            null,
            null,
            null,
            null,
            dueTomorrow
                ? "票据到期前一日，未应答业务自动清退"
                : "业务日终未应答，自动清退",
            businessDate,
            "pending-expiry:" + businessCase.getId(),
            targets.toArray(new String[targets.size()])
        );
    }

    /**
     * 向目标列表追加非空且未重复的渠道。
     *
     * <p>实现要点：先去首尾空白再判重，空渠道直接忽略，保证申请人和应答人为空时不会生成
     * 无目标的清退通知。
     *
     * @param targets 通知目标列表。
     * @param channel 待追加渠道。
     */
    private void addTarget(List<String> targets, String channel) {
        if (channel == null || channel.trim().isEmpty()) {
            return;
        }
        String normalized = channel.trim();
        if (!targets.contains(normalized)) {
            targets.add(normalized);
        }
    }
}
