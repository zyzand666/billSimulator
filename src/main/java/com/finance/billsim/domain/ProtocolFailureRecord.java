package com.finance.billsim.domain;

import java.time.LocalDateTime;
import lombok.Data;

/**
 * 协议头、XML 或 XSD 校验失败留痕。
 *
 * <p><b>职责契约：</b>数据载体边界：本类只保存数据库、Jackson 或内部调用传递的字段，通过 Lombok 提供访问器；跨字段金额、子票区间、状态和权属判断由业务服务统一完成。
 * <p><b>结构说明：</b>持久化/传输字段包括 `id`、`correlationId`、`messageCode`、`messageId`、`originalMessageId`、`originalMessageCode`、`businessPackageNo`、`direction`、`transportMessageId`、`bodyLength`等；另外包含从 `rawHeader` 和渠道主数据解析出的发送方/接收方展示字段，不写入失败表。
 * <p><b>关键不变量：</b>金额和区间字段由服务层按 0.01 元单位校验，状态和权属不得由 DTO 自动推导。
 */
@Data
public class ProtocolFailureRecord {
    private Long id;
    private String correlationId;
    private String messageCode;
    private String messageId;
    private String originalMessageId;
    private String originalMessageCode;
    private String businessPackageNo;
    private String businessSubrange;
    private String direction;
    /**
     * 协议失败方向展示字段：发送方/接收方 6 位渠道代码、渠道名称和传输头方向。
     *
     * <p>字段由异常分页查询从定长 `raw_header` 解析并关联 `sim_business_channel` 带出，
     * 只用于前端按报文查询相同逻辑展示“发送方 → 接收方”，不写回失败记录。
     */
    private String headerDirection;
    private String senderChannelCode;
    private String receiverChannelCode;
    private String senderDisplayName;
    private String receiverDisplayName;
    private String senderShortName;
    private String receiverShortName;
    private String transportMessageId;
    private Integer bodyLength;
    private String bodySha256;
    private byte[] rawTransportBytes;
    /**
     * 列表分页只读标记：是否存在可用于补收的原始传输字节（1 有 / 0 无）。
     *
     * <p>分页接口不直接返回大体积 {@code rawTransportBytes}，改为返回该整型标记供前端控制补收按钮状态。
     */
    private Integer hasRawPayload;
    /**
     * 列表分页只读关联：该异常已成功补收或识别为已入站时的目标报文实例主键。
     */
    private Long reprocessedMessageId;
    private String rawHeader;
    private String rawXml;
    private String failureStage;
    private String errorCode;
    private String errorMessage;
    private String resolutionStatus;
    private Integer reprocessCount;
    private LocalDateTime lastReprocessedAt;
    private LocalDateTime createdAt;
}
