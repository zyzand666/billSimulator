package com.finance.billsim.domain;

import java.time.LocalDateTime;
import lombok.Data;

/**
 * 再贴现受理关系台账记录（对应 CES.027.002 下发的人行机构参与者与商业银行受理关系）。
 *
 * <p><b>职责契约：</b>数据载体边界：本类只保存人行与申请机构之间的受理对应关系，
 * 关系变更和前置校验由再贴现服务统一处理。
 * <p><b>结构说明：</b>业务唯一键为 `(cpBranchCode, branchCode)`，`relationStatus` 取 `ACTIVE` 或 `DELETED`。
 * <p><b>关键不变量：</b>删除关系保留记录并更新为 `DELETED`，便于追踪最近一次通知报文。
 */
@Data
public class RediscountRelationRecord {
    private Long id;
    private String cpBranchCode;
    private String branchCode;
    private String relationStatus;
    private Long lastMessageInstanceId;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
