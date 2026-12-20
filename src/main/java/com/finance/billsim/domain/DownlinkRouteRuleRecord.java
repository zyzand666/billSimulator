package com.finance.billsim.domain;

import java.time.LocalDateTime;
import lombok.Data;

/**
 * 同渠道细粒度下行分流规则（报文/业务类型分流 PATTERN 与票据包认领 BILL_CLAIM）。
 */
@Data
public class DownlinkRouteRuleRecord {
    private Long id;
    private String ruleType;
    private String ruleName;
    private String channelCode;
    private String packageNo;
    private String messageCodePattern;
    private String businessType;
    private Long workstationId;
    private String overrideEndpointUrl;
    private Integer priority;
    private Integer enabled;
    private String remark;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    /** 关联工作站显示名称（联查只读）。 */
    private String workstationName;
    /** 关联工作站 IP（联查只读）。 */
    private String workstationIp;
    /** 关联工作站回调地址（联查只读）。 */
    private String workstationCallbackUrl;
    /** 关联工作站是否启用（联查只读）。 */
    private Integer workstationEnabled;
    /** 关联工作站绑定的渠道代码（6 位或 *，联查只读）。 */
    private String workstationChannelCode;
}
