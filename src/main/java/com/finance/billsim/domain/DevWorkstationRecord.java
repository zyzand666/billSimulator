package com.finance.billsim.domain;

import java.time.LocalDateTime;
import lombok.Data;

/**
 * 开发者联调工作站名片，用于同渠道多开发机下行染色与规则目标复用。
 */
@Data
public class DevWorkstationRecord {
    private Long id;
    private String devName;
    private String workstationIp;
    private String channelCode;
    private String callbackUrl;
    private Integer lineageEnabled;
    private Integer enabled;
    private String remark;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
