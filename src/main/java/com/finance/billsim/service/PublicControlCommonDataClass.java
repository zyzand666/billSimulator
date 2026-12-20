package com.finance.billsim.service;

import java.util.List;
import lombok.Data;

/**
 * 公共控制弹窗中的公共数据类别及其数据项集合。
 *
 * <p><b>职责契约：</b>接口边界：本类按《附录2 基础数据清单》的公共数据类别代码归组，
 * 供前端先选类别、再选数据代码，并自动带出数据类型和示例值。
 * <p><b>结构说明：</b>{@code dataClass} 对应 CCM.002 的 {@code CmonDtClss}，
 * {@code dataClassName} 用于中文展示，{@code items} 是该类别下的公共数据代码列表。
 * <p><b>关键不变量：</b>同一类别内数据代码不得重复；类别代码长度不超过 8。
 */
@Data
public class PublicControlCommonDataClass {
    private String dataClass;
    private String dataClassName;
    /** 附录2中是否属于「公共类基础数据（下发）」；CDS00018/00019/00021 属于「不下发」参考类。 */
    private boolean distributed = true;
    private List<PublicControlCommonDataItem> items;
}
