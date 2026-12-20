package com.finance.billsim.domain;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 再贴现授信额度台账记录（对应 CES.026.002 下发的授信余额与当月累计发生额）。
 *
 * <p><b>职责契约：</b>数据载体边界：本类只保存机构参与者的再贴现授信配置，
 * 额度校验和下发通知由再贴现服务统一完成。
 * <p><b>结构说明：</b>主键由序列生成，业务唯一键为 `(branchCode, authType)`，
 * 其中 `authType` 取 `2`（授信余额）或 `3`（授信当月累计发生额）。
 * <p><b>关键不变量：</b>生效标志 `isValid` 取 `1`（生效）或 `0`（失效）。
 */
@Data
public class RediscountCreditRecord {
    private Long id;
    private String branchCode;
    private String authType;
    private BigDecimal authAmount;
    private String isValid;
    private Long lastMessageInstanceId;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
