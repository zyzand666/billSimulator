package com.finance.billsim.domain;

import java.time.LocalDateTime;
import lombok.Data;

/**
 * 业务血缘自动染色记录：将发起上行或业务操作的开发工作站绑定到业务案例与根报文。
 */
@Data
public class DownlinkLineageRecord {
    private Long id;
    private Long businessCaseId;
    private Long rootMessageInstanceId;
    private Long workstationId;
    private String sourceIp;
    private String sourceChannelCode;
    private String sourceMessageCode;
    private String businessPackageNo;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    /** 关联工作站显示名称（联查只读）。 */
    private String workstationName;
    /** 关联工作站回调地址（联查只读）。 */
    private String workstationCallbackUrl;
    /** 关联工作站渠道覆盖范围（联查只读）。 */
    private String workstationChannelCode;
    /** 关联工作站是否启用（联查只读）。 */
    private Integer workstationEnabled;
    /** 关联工作站是否开启血缘染色（联查只读）。 */
    private Integer workstationLineageEnabled;
}
