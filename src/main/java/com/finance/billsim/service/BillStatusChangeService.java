package com.finance.billsim.service;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BillStateEventRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 场务变更票据状态、流通标志或风险状态，并生成 CIM.019/AR10 通知。
 *
 * <p><b>职责契约：</b>只处理场务状态类变更，不改变票据权属、金额、到期日或业务关系；
 * 状态写入、票据状态事件和 AR10 通知在同一事务内完成。
 * <p><b>结构说明：</b>依赖票据主档、通知服务和通知目标解析器；风险状态限制为
 * `RS00/RS01/RS02/RS03/RS05/RS06`，票据状态限制为仿真器已使用的状态集合。
 * <p><b>关键不变量：</b>必须使用乐观锁版本更新；变更类型 01 为票据状态、02 为风险状态、
 * 03 为应急状态；通知对象为权属机构、库存机构和质权机构。
 */
@Service
public class BillStatusChangeService {
    private static final Set<String> ALLOWED_BILL_STATUS = new HashSet<String>(
        Arrays.asList(
            "已出票", "已承兑", "已收票", "已到期", "已拒付",
            "已结清", "已终止", "已撤销", "已作废", "已取消"
        )
    );
    private static final Set<String> ALLOWED_RISK_STATUS = new HashSet<String>(
        Arrays.asList("RS00", "RS01", "RS02", "RS03", "RS05", "RS06")
    );

    private final BusinessMapper businessMapper;
    private final CommonNotificationService notificationService;
    private final NotificationTargetResolver targetResolver;
    private final Clock clock;

    /**
     * 构造场务状态变更服务。
     *
     * <p>实现要点：只做依赖注入，不执行数据库、通知或外部网络副作用。
     *
     * @param businessMapper 票据主档持久化接口。
     * @param notificationService 统一 CIM.019 通知服务。
     * @param targetResolver 通知目标解析器。
     * @param clock 统一业务时钟。
     */
    public BillStatusChangeService(
        BusinessMapper businessMapper,
        CommonNotificationService notificationService,
        NotificationTargetResolver targetResolver,
        Clock clock
    ) {
        this.businessMapper = businessMapper;
        this.notificationService = notificationService;
        this.targetResolver = targetResolver;
        this.clock = clock;
    }

    /**
     * 场务变更票据状态和/或风险状态。
     *
     * <p>实现要点：至少提供一个变更字段；票据状态和风险状态必须属于 CPES 基础数据枚举；
     * 状态变为结清、终止、撤销、作废或取消时同步把流通标志置为已结束。变更后按变更类型
     * 生成 AR10，通知当前权属机构、库存机构和质权机构。
     *
     * @param packageNo 30 位 CPES 票据包号。
     * @param billStatus 变更后的票据状态，可为空表示不变。
     * @param riskStatus 变更后的风险状态，可为空表示不变。
     * @param changeType 变更类型：01 票据状态、02 风险状态、03 应急状态；为空时自动推导。
     * @param note 场务备注，可为空。
     *
     * @return 返回生成的 CIM.019 报文列表；重复变更返回空列表。
     */
    @Transactional
    public List<MessageRecord> change(
        String packageNo,
        String billStatus,
        String riskStatus,
        String changeType,
        String note
    ) {
        if ((billStatus == null || billStatus.trim().isEmpty())
            && (riskStatus == null || riskStatus.trim().isEmpty())) {
            throw new BusinessValidationException(
                "BILL_STATE_CHANGE_REQUIRED",
                "场务状态变更至少需要指定票据状态或风险状态"
            );
        }
        BillRecord bill = businessMapper.findBillForUpdate(packageNo);
        if (bill == null) {
            throw new BusinessValidationException(
                "BILL_STATE_CHANGE_BILL_NOT_FOUND",
                "场务状态变更票据不存在：" + packageNo
            );
        }
        String newStatus = normalizedStatus(billStatus, bill.getBillStatus());
        String newRisk = normalizedRisk(riskStatus, bill.getRiskStatus());
        String newFlag = targetCirculationFlag(bill, newStatus);
        if (newStatus.equals(bill.getBillStatus())
            && newRisk.equals(bill.getRiskStatus())
            && newFlag.equals(bill.getCirculationFlag())) {
            return java.util.Collections.emptyList();
        }
        String normalizedChangeType = normalizedChangeType(
            changeType,
            bill,
            newStatus,
            newRisk
        );
        int updated = businessMapper.updateBillStatusAndRisk(
            bill.getId(),
            newStatus,
            newFlag,
            newRisk,
            bill.getVersionNo()
        );
        if (updated != 1) {
            throw new BusinessValidationException(
                "BILL_STATE_CHANGE_CONCURRENT_UPDATE",
                "场务状态变更发生并发冲突"
            );
        }
        int currentFrozen = bill.getFrozenFlag() == null ? 0 : bill.getFrozenFlag();
        int currentStop = bill.getStopPaymentFlag() == null ? 0 : bill.getStopPaymentFlag();
        int nextFrozen = "RS03".equals(newRisk) ? 1 : ("RS00".equals(newRisk) ? 0 : currentFrozen);
        int nextStop = "RS01".equals(newRisk) ? 1 : ("RS00".equals(newRisk) ? 0 : currentStop);
        if (nextFrozen != currentFrozen || nextStop != currentStop) {
            int restricted = businessMapper.updateBillRestriction(
                bill.getId(),
                nextFrozen,
                nextStop,
                newRisk,
                bill.getVersionNo() + 1
            );
            if (restricted != 1) {
                throw new BusinessValidationException(
                    "BILL_STATE_CHANGE_CONCURRENT_UPDATE",
                    "场务同步冻结止付标志发生并发冲突"
                );
            }
        }
        insertEvent(bill, normalizedChangeType, newStatus, newFlag, newRisk);
        BillRecord refreshed = businessMapper.findBillById(bill.getId());
        return notificationService.notifyBillChange(
            null,
            refreshed,
            null,
            "AR10",
            null,
            null,
            normalizedChangeType,
            "0",
            note,
            "bill-state-change:" + bill.getId() + ":"
                + normalizedChangeType + ":"
                + bill.getBillStatus() + "->" + newStatus + ":"
                + bill.getRiskStatus() + "->" + newRisk,
            targetResolver.custodyChannels(refreshed).toArray(new String[0])
        );
    }

    /**
     * 归一化票据状态并校验枚举。
     *
     * <p>实现要点：空白值表示不修改，回退当前状态；非空值必须属于仿真器已使用的 CPES 状态集合，
     * 防止场务入口写入无法映射到 `CdStatus` 的任意文本。
     *
     * @param requested 请求中的票据状态。
     * @param current 当前票据状态。
     *
     * @return 返回最终票据状态。
     */
    private String normalizedStatus(String requested, String current) {
        if (requested == null || requested.trim().isEmpty()) {
            return current;
        }
        String value = requested.trim();
        if (!ALLOWED_BILL_STATUS.contains(value)) {
            throw new BusinessValidationException(
                "BILL_STATE_CHANGE_STATUS_INVALID",
                "不支持的票据状态：" + value
            );
        }
        return value;
    }

    /**
     * 归一化风险状态并校验枚举。
     *
     * <p>实现要点：空白值表示不修改，当前值为空时回退 `RS00`；非空值必须属于
     * `RS00/RS01/RS02/RS03/RS05/RS06`，避免 `RiskStatus` 超出 XSD 枚举。
     *
     * @param requested 请求中的风险状态。
     * @param current 当前风险状态。
     *
     * @return 返回最终风险状态。
     */
    private String normalizedRisk(String requested, String current) {
        if (requested == null || requested.trim().isEmpty()) {
            return current == null ? "RS00" : current;
        }
        String value = requested.trim();
        if (!ALLOWED_RISK_STATUS.contains(value)) {
            throw new BusinessValidationException(
                "BILL_STATE_CHANGE_RISK_STATUS_INVALID",
                "不支持的风险票据状态：" + value
            );
        }
        return value;
    }

    /**
     * 按票据状态推导流通标志。
     *
     * <p>实现要点：结清、终止、撤销、作废和取消必须同步置为「已结束」；其他状态保留原流通标志，
     * 不因场务变更风险状态而擅自改变票据流转阶段。
     *
     * @param bill 变更前的票据主档，提供原流通标志。
     * @param newStatus 变更后的票据状态。
     *
     * @return 返回最终流通标志。
     */
    private String targetCirculationFlag(BillRecord bill, String newStatus) {
        if ("已结清".equals(newStatus)
            || "已终止".equals(newStatus)
            || "已撤销".equals(newStatus)
            || "已作废".equals(newStatus)
            || "已取消".equals(newStatus)) {
            return "已结束";
        }
        return bill.getCirculationFlag();
    }

    /**
     * 按实际变化的字段推导场务变更类型。
     *
     * <p>实现要点：显式传入 01/02/03 时优先使用；否则先看票据状态、再看风险状态，最后回退 03。
     * 这样调用方只传风险状态时也能生成正确的 `AltrnTp`。
     *
     * @param requested 请求指定的变更类型。
     * @param bill 变更前票据。
     * @param newStatus 变更后票据状态。
     * @param newRisk 变更后风险状态。
     *
     * @return 返回 01/02/03。
     */
    private String normalizedChangeType(
        String requested,
        BillRecord bill,
        String newStatus,
        String newRisk
    ) {
        if ("01".equals(requested) || "02".equals(requested) || "03".equals(requested)) {
            return requested;
        }
        if (!newStatus.equals(bill.getBillStatus())) {
            return "01";
        }
        if (!newRisk.equals(bill.getRiskStatus())) {
            return "02";
        }
        return "03";
    }

    /**
     * 写入场务状态变更事件。
     *
     * <p>实现要点：事件保留变更前后的票据状态、流通标志和持票人，操作人类型固定为 ADMIN，
     * 操作人标识编码变更类型、风险状态和备注，供票据对话链审计。
     *
     * @param bill 变更前的票据主档，提供旧状态和旧持票人。
     * @param changeType 场务变更类型 01/02/03。
     * @param newStatus 变更后票据状态。
     * @param newFlag 变更后流通标志。
     * @param newRisk 变更后风险状态。
     */
    private void insertEvent(
        BillRecord bill,
        String changeType,
        String newStatus,
        String newFlag,
        String newRisk
    ) {
        BillStateEventRecord event = new BillStateEventRecord();
        event.setBillId(bill.getId());
        event.setEventType("ADMIN_BILL_STATE_CHANGED");
        event.setOldBillStatus(bill.getBillStatus());
        event.setNewBillStatus(newStatus);
        event.setOldCirculationFlag(bill.getCirculationFlag());
        event.setNewCirculationFlag(newFlag);
        event.setOldHolderParticipantCode(bill.getCurrentHolderParticipantCode());
        event.setNewHolderParticipantCode(bill.getCurrentHolderParticipantCode());
        event.setEventTime(LocalDateTime.now(clock));
        event.setOperatorType("ADMIN");
        event.setOperatorId("AR10:" + changeType + ":" + newRisk);
        businessMapper.insertBillStateEvent(event);
    }
}
