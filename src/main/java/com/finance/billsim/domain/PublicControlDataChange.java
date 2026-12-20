package com.finance.billsim.domain;

import java.time.LocalDate;
import lombok.Data;

/**
 * 公共控制基础数据变更中的单个数据项。
 *
 * <p><b>职责契约：</b>数据载体边界：本类只保存 CCM.002.002 的一个 CmonDt 内容，
 * 枚举、日期、长度和业务键重复性由公共控制服务统一校验。
 * <p><b>结构说明：</b>字段覆盖变更类型、生效类型、生效日期、公共数据类别/代码/类型和值，
 * 生成报文时按 XSD 顺序映射为 CmonDt 的七个子节点。
 * <p><b>关键不变量：</b>生效日期不得为空；立即生效必须使用当天；数据类别和代码长度为 1 至 8。
 */
@Data
public class PublicControlDataChange {
    private String changeType;
    private String effectiveType;
    private LocalDate effectiveDate;
    private String dataClass;
    private String dataCode;
    private String dataType;
    private String dataValue;
}
