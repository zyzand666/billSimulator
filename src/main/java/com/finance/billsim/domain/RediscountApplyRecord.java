package com.finance.billsim.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 再贴现申请单领域记录（覆盖再贴现质押式回购 RBT02 与再贴现买断 RBT01）。
 *
 * <p><b>职责契约：</b>数据载体边界：本类只保存数据库与管理接口传递的再贴现申请单字段，
 * 审批流转、票据锁定与权属转移统一由再贴现业务服务协调。
 * <p><b>结构说明：</b>包含申请单号 `applyId`、修改关联号 `applyRelId`、申请机构与人行信息、
 * 首期/到期金额日期、状态 `applyStatus` 及人行受理/复核/审批人留痕。
 * <p><b>关键不变量：</b>退回后修改重发或作废必须校验 `applyRelId` 一致性，状态转换受版本锁保护。
 */
@Data
public class RediscountApplyRecord {
    private Long id;
    private Long businessCaseId;
    private Long applicationMessageInstanceId;
    private Long lastMessageInstanceId;
    private Long responseMessageInstanceId;
    private String applyId;
    private String applyRelId;
    private String actType;
    private String businessType;
    private String rqBranch;
    private String rqUser;
    private String confirmUser;
    private String cpBranch;
    private String billType;
    private String mediaCode;
    private Integer draftNumber;
    private BigDecimal sumAmount;
    private BigDecimal buyAmount;
    private Integer tenorDays;
    private String settlementSpeed;
    private String clearType;
    private String settlementMode;
    private BigDecimal firstSettlementAmount;
    private BigDecimal secondSettlementAmount;
    private LocalDate firstSettlementDate;
    private LocalDate secondSettlementDate;
    private BigDecimal tradeRate;
    private BigDecimal payInterest;
    private String applyStatus;
    private String dealId;
    private LocalDateTime dealTime;
    private String apprResult;
    private String acptUsrId;
    private String acptUsrName;
    private String acptUsrNote;
    private String completeUsrId;
    private String completeUsrName;
    private String completeUsrNote;
    private String approvalUsrId;
    private String approvalUsrName;
    private String approvalUsrNote;
    private String voidNote;
    private Integer versionNo;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
