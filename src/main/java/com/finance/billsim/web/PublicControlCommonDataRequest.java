package com.finance.billsim.web;

import lombok.Data;

/**
 * 公共控制页面提交的单个基础数据变更项。
 *
 * <p><b>职责契约：</b>HTTP 边界：本类只承载 CCM.002.002 弹窗中一行 CmonDt 输入的字符串，
 * 枚举、日期、长度和业务键重复性由服务层校验并转换为领域数据。
 * <p><b>结构说明：</b>字段覆盖变更类型、生效类型、生效日期、公共数据类别/代码/类型和值；
 * 页面以动态行方式提交，允许一次发送多个数据项。
 * <p><b>关键不变量：</b>请求对象不直接进入 XML；所有字段必须经过服务层规范化后才能组装报文。
 */
@Data
public class PublicControlCommonDataRequest {
    private String changeType;
    private String effectiveType;
    private String effectiveDate;
    private String dataClass;
    private String dataCode;
    private String dataType;
    private String dataValue;
}
