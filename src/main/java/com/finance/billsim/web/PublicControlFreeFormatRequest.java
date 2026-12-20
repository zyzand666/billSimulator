package com.finance.billsim.web;

import java.util.ArrayList;
import java.util.List;
import lombok.Data;

/**
 * 管理端代表渠道上送 CCM008 自由格式信息的请求。
 *
 * <p><b>职责契约：</b>HTTP 边界：本类只承载发起方、接收方、正文、附件和扩展属性字段，
 * 服务层负责报文组装、统一入站、业务校验、CIM001 确认和点对点转发。
 * <p><b>结构说明：</b>发起方和接收方均为 6 位渠道代码，参与者代码可为空；
 * `attachmentBase64` 为原始 Base64 文本，`fileSuffix` 有附件时必填；
 * `extensions` 复用公共控制扩展属性行结构。
 * <p><b>关键不变量：</b>请求对象不决定内部/外部路由，也不预先判定附件或广播是否合法；
 * 这些业务检查必须在统一入站处理器中执行，以便失败时仍生成 CIM001。
 */
@Data
public class PublicControlFreeFormatRequest {
    private String senderChannelCode;
    private String senderParticipantCode;
    private String receiverChannelCode;
    private String receiverParticipantCode;
    private String content;
    private String attachmentBase64;
    private String fileSuffix;
    private List<PublicControlExtensionRequest> extensions =
        new ArrayList<PublicControlExtensionRequest>();
}
