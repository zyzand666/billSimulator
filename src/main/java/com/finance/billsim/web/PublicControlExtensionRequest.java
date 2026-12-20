package com.finance.billsim.web;

import lombok.Data;

/**
 * 公共控制弹窗中的单个扩展属性请求。
 *
 * <p><b>职责契约：</b>HTTP 边界：本类只承载页面提交的 `ExtInf/Name` 和 `ExtInf/Value`，
 * 长度、空值和重复性由公共控制服务统一校验。
 * <p><b>结构说明：</b>仅 CCM.014.002 使用；CCM.001/CCM.002/CCM.007 不读取该字段。
 * <p><b>关键不变量：</b>提交行只要存在，属性名和属性值都必须非空。
 */
@Data
public class PublicControlExtensionRequest {
    private String name;
    private String value;
}
