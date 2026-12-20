package com.finance.billsim.domain;

import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 业务主体通知报文的组装数据。
 *
 * <p><b>职责契约：</b>数据载体边界：本类只保存页面提交、服务校验后用于组装 MEM001/MEM004 的字段，
 * 不参与内部/外部路由判断；路由和持久化由业务服务统一完成。
 * <p><b>结构说明：</b>字段包括目标渠道、变更类型、生效时间和 MEM001/MEM004 各自的业务字段；
 * 未使用的字段保持为空，不写入报文。
 * <p><b>关键不变量：</b>目标渠道决定传输头接收方；MEM001 的成员机构代码与目标渠道保持一致。
 */
@Data
public class MasterDataNotificationData {
    private String messageCode;
    private String targetChannelCode;
    private String changeType;
    private LocalDateTime changeTime;
    private LocalDate changeDate;
    private String channelName;
    private String channelType;
    private String channelStatus;
    private String socCode;
    private String clearingBankCode;
    private String clearingMode;
    private String settlementConfirmation;
    private String originalParticipantCode;
    private String currentParticipantCode;
}
