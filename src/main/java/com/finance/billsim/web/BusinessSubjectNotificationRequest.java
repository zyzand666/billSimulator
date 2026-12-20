package com.finance.billsim.web;

import lombok.Data;

/**
 * 业务主体通知页面提交的原始表单字段。
 *
 * <p><b>职责契约：</b>HTTP 边界：本类只承载 MEM001–MEM005 发起弹窗提交的字符串与开关字段，
 * 日期格式、枚举值和条件必输性由服务层统一校验并转换为领域数据。
 * <p><b>结构说明：</b>支持五类业务主体通知字段：
 * `MEM.001.002`（渠道主数据，全市场广播）、`MEM.002.002`（机构参与者公开主数据，全市场广播）、
 * `MEM.003.002`（交易员主数据，非平台直连渠道广播）、`MEM.004.002`（机构新原承接关系，全市场广播）、
 * `MEM.005.002`（机构参与者全量主数据，定向发往所属渠道并可选联动广播 MEM002）。
 * <p><b>关键不变量：</b>广播类报文固定使用 `999999` 接收方，不依赖页面指定单一信封接收方；
 * `MEM.005.002` 定向发往机构所属渠道。
 */
@Data
public class BusinessSubjectNotificationRequest {
    private String messageCode;
    /** 兼容历史入参；MEM001/002/003/005 优先取 channelCode，缺省时回退 targetChannelCode。 */
    private String targetChannelCode;
    /** 被变更业务办理渠道代码（MEM001）或机构/交易员所属渠道代码（MEM002/003/005）。 */
    private String channelCode;
    private String changeType;
    private String effectiveTime;
    private String effectiveDate;

    // MEM.001.002 渠道字段
    private String channelName;
    private String channelType;
    private String channelStatus;
    private String socCode;
    private String clearingBankCode;
    private String clearingMode;
    private String settlementConfirmation;

    // MEM.004.002 承接关系字段
    private String originalParticipantCode;
    private String currentParticipantCode;

    // MEM.002.002 / MEM.005.002 机构参与者字段
    private String participantCode;
    private String participantBusinessCode;
    private String branchType;
    private String branchClass;
    private String fullNameZh;
    private String fullNameEn;
    private String shortNameZh;
    private String shortNameEn;
    private String provinceCode;
    private String corporateClass;
    private String branchLevel;
    private String operatorType;
    private String productBeginDate;
    private String productEndDate;
    private String branchStatus;
    private String transactionAccountStatus;
    private String custodyAccountStatus;
    private String legalRepresentative;
    private String registeredCapital;
    private String address;
    private String contactName;
    private String contactPhone;
    private String fax;
    private String postCode;
    private String systemBankCode;
    private String ecdsAcctSvcr;
    private String ecdsAcctId;
    private String note;
    private String leiCode;
    private String branchAccountSvcr;
    private String branchAccountName;
    private String branchAccountId;
    private String transactionAccountId;
    private String custodyAccountId;
    private String fundAccountNo;
    private String nonBankAcctSvcr;
    private String nonBankWithdrawalAcctName;
    private String nonBankWithdrawalAcctId;
    private String admin1Id;
    private String admin1Name;
    private String admin1Status;
    private String admin2Id;
    private String admin2Name;
    private String admin2Status;
    /** MEM.005.002 发起时是否同事务联动广播一条 MEM.002.002 全市场通知。 */
    private Boolean alsoBroadcastMem002;

    // MEM.003.002 交易员字段
    private String userId;
    private String userType;
    private String userRole;
    private String userName;
    private String userStatus;
    private String telephone;
    private String mobilePublicFlag;
    private String mobile;
    private String email;
    private String personalized;
    private String note1;
    private String note2;
}
