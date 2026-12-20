package com.finance.billsim.web;

import java.util.List;
import lombok.Data;

/**
 * 公共控制页“渠道 → 票交所”CCM.013.002 上送请求。
 *
 * <p><b>职责契约：</b>HTTP 边界：本类只承载渠道代码、证书变更类型和可选扩展属性；
 * 证书生成、报文标识号、签名、传输头、入站处理和 CIM001 确认由服务层统一完成。
 * <p><b>结构说明：</b>{@code channelCode} 为 6 位业务办理渠道代码；{@code changeType} 只允许
 * `CC00` 新增/更换和 `CC02` 撤销；{@code extensions} 写入可选的 `ExtInfs`。
 * <p><b>关键不变量：</b>本请求只代表渠道上送，不得携带目标渠道或票交所下行字段；
 * 证书私钥不得出现在请求体中。
 */
@Data
public class PublicControlCertificateRequest {
    private String channelCode;
    private String changeType;
    private List<PublicControlExtensionRequest> extensions;
}
