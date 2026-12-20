package com.finance.billsim.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Map;
import lombok.Data;

/**
 * CIM.019.001 通用票据信息变更通知的报文字段集合。
 *
 * <p><b>职责契约：</b>数据载体边界：本类只保存数据库、Jackson 或内部调用传递的字段，通过 Lombok 提供访问器；跨字段金额、子票区间、状态和权属判断由业务服务统一完成。
 * <p><b>结构说明：</b>持久化/传输字段包括 `messageId`、`createdAt`、`packageNo`、`subrange`、`amount`、`standardAmount`、`mediaCode`、`billType`、`billSource`、`issueDate`等 28 个字段；字段默认值和必输性由 SQL 表结构、报文 XSD 或构造调用方共同保证。
 * <p><b>关键不变量：</b>金额和区间字段由服务层按 0.01 元单位校验，状态和权属不得由 DTO 自动推导。
 */
@Data
public class Cim019Notification {
    private String messageId;
    private LocalDateTime createdAt;
    private String packageNo;
    private String subrange;
    private BigDecimal amount;
    private BigDecimal standardAmount;
    private String mediaCode;
    private String billType;
    private String billSource;
    private LocalDate issueDate;
    private LocalDate dueDate;
    private String note;
    private String instruction;
    private String transferabilityMark;
    private String riskStatus;
    private String billStatus;
    private String circulationFlag;
    private String inventoryStatus;
    private LocalDate changeDate;
    private String changeReason;
    private String attachmentType;
    private String attachmentBatchNo;
    private String note1;
    private String note2;
    private String changeType;
    private String actorChannelCode;
    private String actorIdentifier;
    private Map<String, String> extensions;
}
