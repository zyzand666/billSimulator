package com.finance.billsim.service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import lombok.Data;
import org.springframework.stereotype.Service;

/**
 * 日切系统状态变更通知下发器。
 *
 * <p><b>职责契约：</b>业务边界：本类只把切日前后系统日期和状态组装为 `CCM.004.002` 并交给公共控制服务投递，
 * 不修改业务日期状态，也不决定是否允许切日；`CCM.001.002` 仅用于营业日/节假日日历调整，不复用于日切。
 * <p><b>结构说明：</b>目标渠道复用公共控制目标列表：有效业务渠道、配置的机构 A/B 和静态对手渠道；
 * 内部虚拟渠道只留报文，外部渠道需要配置下行回调地址。
 * <p><b>关键不变量：</b>一条通知只包含一次 `SS01 -> SS00` 状态切换和切日前后系统日期；同一渠道只发送一次；
 * 未配置外部回调地址时跳过外部渠道而非阻断切日。
 */
@Service
public class BusinessDateNoticeService {
    private final PublicControlMessageService publicControlMessageService;

    /**
     * 构造切日通知下发器。
     *
     * <p>实现要点：保存公共控制发送服务，构造器不读取渠道或报文数据。
     *
     * @param publicControlMessageService 公共控制报文发送服务。
     */
    public BusinessDateNoticeService(PublicControlMessageService publicControlMessageService) {
        this.publicControlMessageService = publicControlMessageService;
    }

    /**
     * 向可用目标渠道下发日切系统状态变更通知。
     *
     * <p>实现要点：按票交所口径发送 `CCM.004.002`，携带切日前系统日期、切日后系统日期、
     * 原状态 `SS01` 日终阶段和当前状态 `SS00` 营业阶段；内部虚拟渠道全部下发，外部渠道仅在
     * 配置了回调地址时下发，否则计入跳过数。
     *
     * @param originalDate 变更前业务日期。
     * @param currentDate 变更后业务日期。
     * @param originalStatus 变更前系统状态。
     * @param currentStatus 变更后系统状态。
     *
     * @return 返回通知数量、跳过数量和状态。
     */
    public BusinessDateNoticeResult publish(
        LocalDate originalDate,
        LocalDate currentDate,
        String originalStatus,
        String currentStatus
    ) {
        BusinessDateNoticeResult result = new BusinessDateNoticeResult();
        for (PublicControlTarget target : publicControlMessageService.targets()) {
            if (!target.isInternal()
                && !publicControlMessageService.externalDownlinkConfigured(
                    target.getChannelCode()
                )) {
                result.setSkippedCount(result.getSkippedCount() + 1);
                continue;
            }
            PublicControlSendResult sent =
                publicControlMessageService.sendSystemStatusChange(
                    target.getChannelCode(),
                    originalDate,
                    currentDate,
                    originalStatus,
                    currentStatus
                );
            result.getMessageIds().add(sent.getMessageId());
            result.setCount(result.getCount() + 1);
            if (target.isInternal()) {
                result.setInternalCount(result.getInternalCount() + 1);
            } else {
                result.setExternalCount(result.getExternalCount() + 1);
            }
        }
        if (result.getCount() == 0) {
            result.setStatus("SKIPPED");
        } else if (result.getExternalCount() == 0) {
            result.setStatus("INTERNAL_ONLY");
        } else {
            result.setStatus("SENT");
        }
        return result;
    }

    /**
     * 切日通知统计。
     *
     * <p><b>职责契约：</b>只承载一次切日通知的数量和状态，不保存报文正文。
     * <p><b>结构说明：</b>字段包括总数、内部渠道数、外部渠道数、跳过数、通知状态和报文标识列表。
     * <p><b>关键不变量：</b>总数等于内部渠道数与外部渠道数之和；状态由总数和外部渠道数派生。
     */
    @Data
    public static class BusinessDateNoticeResult {
        private int count;
        private int internalCount;
        private int externalCount;
        private int skippedCount;
        private String status = "SKIPPED";
        private List<String> messageIds = new ArrayList<String>();

        /**
         * 合并另一次状态通知的统计。
         *
         * <p>实现要点：日切可能包含“进入日终”和“切到新业务日”两次 CCM004，本方法累加数量、
         * 跳过数和报文标识，状态取最后一次非跳过结果。
         *
         * @param other 另一次通知统计。
         */
        public void merge(BusinessDateNoticeResult other) {
            if (other == null) {
                return;
            }
            count += other.count;
            internalCount += other.internalCount;
            externalCount += other.externalCount;
            skippedCount += other.skippedCount;
            messageIds.addAll(other.messageIds);
            if (!"SKIPPED".equals(other.status)) {
                status = other.status;
            }
        }
    }
}
