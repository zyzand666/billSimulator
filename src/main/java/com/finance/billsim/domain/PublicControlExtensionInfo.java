package com.finance.billsim.domain;

import lombok.Data;

/**
 * 公共控制报文中的单个扩展属性。
 *
 * <p><b>职责契约：</b>数据载体边界：本类只保存 `ExtInfs/ExtInf` 的属性名和属性值，
 * 名称长度、值长度和行数由公共控制服务统一校验。
 * <p><b>结构说明：</b>{@code name} 对应 `ExtInf/Name`（1—150 字符），
 * {@code value} 对应 `ExtInf/Value`；CCM.014.002 的扩展信息整体可选。
 * <p><b>关键不变量：</b>属性名和属性值都不得为空；多个扩展属性按页面顺序输出。
 */
@Data
public class PublicControlExtensionInfo {
    private String name;
    private String value;
}
