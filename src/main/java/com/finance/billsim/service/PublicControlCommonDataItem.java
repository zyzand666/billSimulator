package com.finance.billsim.service;

import lombok.Data;

/**
 * 公共控制弹窗中的单个公共数据项定义。
 *
 * <p><b>职责契约：</b>接口边界：本类只承载《附录2 基础数据清单》中的一个公共数据代码、
 * 名称、类型、示例值和备注，供前端下拉展示和默认值回填，不参与报文校验。
 * <p><b>结构说明：</b>{@code dataCode} 对应 CCM.002 的 {@code CmonDtCd}，
 * {@code dataType} 对应 {@code CmonDtTp}，{@code sampleValue} 仅作为输入提示。
 * <p><b>关键不变量：</b>代码和类型必须来自附录2且类型限定在 CCM.002 XSD 支持的 CT00—CT04。
 */
@Data
public class PublicControlCommonDataItem {
    private String dataCode;
    private String dataName;
    private String dataType;
    private String sampleValue;
    private String remark;
    /** 附录2中「是否适用于供应链平台」标识。 */
    private boolean supplyChainApplicable;
}
