package com.finance.billsim.domain;

import java.time.LocalDateTime;
import lombok.Data;

/**
 * 贸易信息登记的扩展属性。
 *
 * <p><b>职责契约：</b>保存 CIM.031.001 的 {@code ExtInfs/ExtInf} 属性名、属性值和原始顺序，
 * 供 CIM.033.001 原样回放；不解释属性含义。
 * <p><b>关键不变量：</b>同一贸易信息内按 {@code sort_no} 升序回放，不合并同名属性。
 */
@Data
public class TradeInfoExtensionRecord {
    private Long id;
    private Long tradeInfoId;
    private String extName;
    private String extValue;
    private Integer sortNo;
    private LocalDateTime createdAt;
}
