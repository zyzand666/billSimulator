package com.finance.billsim.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import lombok.Data;

/**
 * 机构参与者主数据及产品有效期记录。
 *
 * <p><b>职责契约：</b>数据载体边界：本类只保存数据库、Jackson 或内部调用传递的字段，通过 Lombok 提供访问器；跨字段金额、子票区间、状态和权属判断由业务服务统一完成。
 * <p><b>结构说明：</b>持久化/传输字段包括 `id`、`businessChannelCode`、`participantCode`、`participantBusinessCode`、`branchType`、`branchClass`、`fullNameZh`、`fullNameEn`、`shortNameZh`、`shortNameEn`、内部账户与管理员字段等；字段默认值和必输性由 SQL 表结构、报文 XSD 或构造调用方共同保证。
 * <p><b>关键不变量：</b>金额和区间字段由服务层按 0.01 元单位校验，状态和权属不得由 DTO 自动推导。
 */
@Data
public class BranchParticipantRecord {
    private Long id;
    private String businessChannelCode;
    private String participantCode;
    private String participantBusinessCode;
    private String branchType;
    private String branchClass;
    private String fullNameZh;
    private String fullNameEn;
    private String shortNameZh;
    private String shortNameEn;
    private String socCode;
    private String provinceCode;
    private String corporateClass;
    private LocalDate productBeginDate;
    private LocalDate productEndDate;
    private String branchStatus;
    private String transactionAccountStatus;
    private String custodyAccountStatus;
    private String legalRepresentative;
    private BigDecimal registeredCapital;
    private String address;
    private String contactName;
    private String contactPhone;
    private String fax;
    private String postCode;
    private String systemBankCode;
    private String note;
    private String email;
    private String leiCode;
    private String ecdsAcctSvcr;
    private String ecdsAcctId;
    private String branchAccountSvcr;
    private String branchAccountName;
    private String branchAccountId;
    private String transactionAccountId;
    private String custodyAccountId;
    private String fundAccountNo;
    private String nonBankAcctSvcr;
    private String nonBankWithdrawalAcctName;
    private String nonBankWithdrawalAcctId;
    private String branchLevel;
    private String operatorType;
    private String changeType;
    private String admin1Id;
    private String admin1Name;
    private String admin1Status;
    private String admin2Id;
    private String admin2Name;
    private String admin2Status;
}
