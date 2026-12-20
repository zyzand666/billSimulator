package com.finance.billsim.domain;

import java.time.LocalDateTime;
import lombok.Data;

/**
 * 日终运行中单个票据、业务案例或清算对象的处理明细。
 *
 * <p><b>职责契约：</b>数据载体边界：本类只保存数据库、Jackson 或内部调用传递的字段，通过 Lombok 提供访问器；跨字段金额、子票区间、状态和权属判断由业务服务统一完成。
 * <p><b>结构说明：</b>持久化/传输字段包括 `id`、`runId`、`businessType`、`businessKey`、`billId`、`businessCaseId`、`itemStatus`、`resultCode`、`resultMessage`、`messageInstanceId`、`packageNo`、`rangeStartNo`、`rangeEndNo`等 18 个字段；字段默认值和必输性由 SQL 表结构、报文 XSD 或构造调用方共同保证。
 * <p><b>关键不变量：</b>金额和区间字段由服务层按 0.01 元单位校验，状态和权属不得由 DTO 自动推导。
 */
@Data
public class DayEndItemRecord {
    private Long id;
    private Long runId;
    private String businessType;
    private String businessKey;
    private Long billId;
    private Long businessCaseId;
    private String itemStatus;
    private String resultCode;
    private String resultMessage;
    private Long messageInstanceId;
    private String packageNo;
    private Long rangeStartNo;
    private Long rangeEndNo;
    private Integer attemptCount;
    private LocalDateTime startedAt;
    private LocalDateTime completedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
