package com.finance.billsim.domain;

import java.time.LocalDate;
import lombok.Data;

/**
 * 企业参与者附件信息记录。
 *
 * <p><b>职责契约：</b>数据载体边界：本类只保存 MEM.007 附件集合和 MEM.009 查询结果所需字段，
 * 不保存附件文件内容；附件类型和批次号由报文提供。
 * <p><b>结构说明：</b>字段包括企业、渠道、附件类型、附件批次号、状态和登记日期。
 * <p><b>关键不变量：</b>企业与附件类型、批次号组合唯一；维护附件集合时整体覆盖。
 */
@Data
public class EnterpriseAttachmentRecord {
    private Long enterpriseId;
    private String businessChannelCode;
    private String attType;
    private String attBatchNo;
    private String attachmentStatus;
    private LocalDate registrationDate;
}
