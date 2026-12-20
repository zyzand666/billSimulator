package com.finance.billsim.web;

import java.util.List;
import lombok.Data;

/**
 * 公共控制页面主动发送请求。
 *
 * <p><b>职责契约：</b>HTTP 边界：本类只承载 CCM.001.002、CCM.002.002、CCM.007.002、
 * CCM.013.002 或 CCM.014.002 的页面字段，报文编号、目标渠道、明细校验和内部/外部路由由
 * 公共控制服务统一处理。
 * <p><b>结构说明：</b>{@code messageCode} 区分五类通知；{@code targetChannelCode} 用于
 * CCM001/CCM002/CCM007 和 CCM013 的单渠道下发，CCM014 和 CCM013 广播不得携带；
 * {@code businessDays} 用于 CCM001，{@code commonData} 用于 CCM002，
 * {@code noticeContent} 用于 CCM007，{@code statusType}、{@code notifiedChannelCodes} 和
 * {@code extensions} 用于 CCM014，{@code certificateChangeType}、{@code deliveryScope} 和
 * {@code extensions} 用于 CCM013；各类载荷互斥，未使用的一侧可以为空。
 * <p><b>关键不变量：</b>请求不能同时携带两类及以上载荷；目标渠道、退出原因、状态类型、
 * 被通知渠道、证书变更类型、下发范围和扩展属性由服务层校验；广播报文携带目标渠道时返回
 * 稳定错误码。
 */
@Data
public class PublicControlMessageRequest {
    private String messageCode;
    private String targetChannelCode;
    private String targetParticipantCode;
    private List<PublicControlBusinessDayRequest> businessDays;
    private List<PublicControlCommonDataRequest> commonData;
    private String noticeContent;
    private String statusType;
    private List<String> notifiedChannelCodes;
    private List<PublicControlExtensionRequest> extensions;
    private String certificateChangeType;
    private String deliveryScope;
    private Boolean rotateExchangeCertificate;
    private String freeFormatContent;
    private String attachmentBase64;
    private String fileSuffix;
}
