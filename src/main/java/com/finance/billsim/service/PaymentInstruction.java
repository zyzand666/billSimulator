package com.finance.billsim.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import lombok.Data;

/**
 * 付款报文解析后的统一付款指令 DTO。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `applicantChannelCode`、`applicantIdentifier`、`applicantSocCode`、`payerChannelCode`、`payerIdentifier`、`payerSocCode`、`receiverChannelCode`、`receiverIdentifier`；主要入口包括 内部辅助方法。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Data
public class PaymentInstruction {
    private String applicantChannelCode;
    private String applicantIdentifier;
    private String applicantSocCode;
    private String payerChannelCode;
    private String payerIdentifier;
    private String payerSocCode;
    private String receiverChannelCode;
    private String receiverIdentifier;
    private String receiverSocCode;
    private String packageNo;
    private String subrange;
    private BigDecimal packageAmount;
    private BigDecimal standardAmount;
    private LocalDate businessDate;
    private String businessCategory;
    private String note;
    private String settlementMode;
    private String clearingType;
    private LocalDate settlementDate;
    private BigDecimal settlementAmount;
    private String accountName;
    private String accountNo;
    private String openBranchId;

}
