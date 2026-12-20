package com.finance.billsim.domain;

import lombok.Data;

/**
 * 协议异常快捷筛选汇总计数。
 *
 * <p><b>职责契约：</b>数据载体边界：仅承载数据库聚合查询返回的只读计数字段，
 * 供异常处理页快捷筛选芯片展示全量与各阶段/待补收条数，不参与业务状态流转。
 * <p><b>结构说明：</b>包含基础查询条件下的总条数 `total`、待补收条数 `unresolved`
 * （涵盖 `OPEN`、`STILL_FAILED`、`FAILED`）以及五个异常阶段计数 `header`、`xsd`、
 * `xml`、`protocol`、`system`。
 * <p><b>关键不变量：</b>聚合查询始终使用独立字段映射，避免跨数据库 Map 键大小写差异。
 */
@Data
public class ProtocolFailureSummary {
    private long total;
    private long unresolved;
    private long header;
    private long xsd;
    private long xml;
    private long protocol;
    private long system;
}
