package com.finance.billsim.domain;

import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 撤票申请和不得转让标记撤销的处理记录。
 *
 * <p><b>职责契约：</b>数据载体边界：本类只保存数据库、Jackson 或内部调用传递的字段，通过 Lombok 提供访问器；跨字段金额、子票区间、状态和权属判断由业务服务统一完成。
 * <p><b>结构说明：</b>持久化/传输字段包括 `id`、`cancelType`、`businessCaseId`、`targetMessageInstanceId`、`cancelMessageInstanceId`、`billId`、`packageNo`、`businessDate`、`status`、`reasonCode`等 19 个字段；其中 `messageCode`、`messageId`、`businessSubrange`、`messageReceivedAt` 是列表查询按撤销报文联表带出的只读展示字段，不参与撤销业务写入；字段默认值和必输性由 SQL 表结构、报文 XSD 或构造调用方共同保证。
 * <p><b>关键不变量：</b>金额和区间字段由服务层按 0.01 元单位校验，状态和权属不得由 DTO 自动推导。
 */
@Data
public class CancellationRecord {
    private Long id;
    private String cancelType;
    private Long businessCaseId;
    private Long targetMessageInstanceId;
    private Long cancelMessageInstanceId;
    private Long billId;
    private String packageNo;
    private LocalDate businessDate;
    private String status;
    private String reasonCode;
    private String reasonText;
    private String oldBillStatus;
    private String newBillStatus;
    private LocalDateTime createdAt;
    private LocalDateTime completedAt;

    /** 撤销申请报文的报文号，由列表查询联表带出，仅用于展示。 */
    private String messageCode;

    /** 撤销申请报文的 30 位消息 ID，由列表查询联表带出，仅用于展示。 */
    private String messageId;

    /** 撤销申请报文声明的子票区间，由列表查询联表带出，仅用于展示。 */
    private String businessSubrange;

    /** 撤销申请报文的接收时间，由列表查询联表带出，仅用于展示。 */
    private LocalDateTime messageReceivedAt;

    /** 撤销申请报文的传输方向和收发渠道信息，由列表查询联表带出，仅用于展示。 */
    private String direction;
    private String senderChannelCode;
    private String receiverChannelCode;
    private String senderDisplayName;
    private String receiverDisplayName;
    private String senderShortName;
    private String receiverShortName;

    /** 被撤销原业务申请的报文号（例如 CIM.002 撤销的 NES.004.001），仅用于展示。 */
    private String targetMessageCode;
}
