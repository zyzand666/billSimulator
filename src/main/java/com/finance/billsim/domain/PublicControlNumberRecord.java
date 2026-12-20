package com.finance.billsim.domain;

import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 公共控制查询/查复书号当日唯一登记。
 *
 * <p><b>职责契约：</b>数据载体边界：只保存一次书号登记所需的渠道、类型、业务日期、书号、
 * 来源报文实例和创建时间；不承载查询内容或业务状态。
 * <p><b>结构说明：</b>字段包括 `id`、`channelCode`、`numberType`、`businessDate`、
 * `numberValue`、`messageInstanceId`、`createdAt`；`numberType` 取 `QRY`/`RSPN`。
 * <p><b>关键不变量：</b>同一渠道、类型、业务日期和书号只能有一行`；主键由应用序列分配。
 */
@Data
public class PublicControlNumberRecord {
    private Long id;
    private String channelCode;
    private String numberType;
    private LocalDate businessDate;
    private String numberValue;
    private Long messageInstanceId;
    private LocalDateTime createdAt;
}
