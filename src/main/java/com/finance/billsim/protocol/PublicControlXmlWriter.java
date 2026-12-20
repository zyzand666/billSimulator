package com.finance.billsim.protocol;

import com.finance.billsim.domain.PublicControlBusinessDay;
import com.finance.billsim.domain.PublicControlDataChange;
import com.finance.billsim.domain.PublicControlExtensionInfo;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * 公共控制下行报文 XML 组装器。
 *
 * <p><b>职责契约：</b>协议边界：本类只按 down/CCM.001.002、down/CCM.002.002、
 * down/CCM.004.002、up/CCM.005.002、down/CCM.006.002、down/CCM.007.002、
 * up/down CCM.009.002、CCM.010.002、up/down CCM.013.002 和 down/CCM.014.002 的 XSD
 * 顺序拼接 XML，不校验页面字段、不决定内部/外部路由，也不写数据库。
 * <p><b>结构说明：</b>对外入口为 {@code ccm001}、{@code ccm002}、{@code ccm004}、
 * {@code ccm005Up}、{@code ccm006Down}、{@code ccm007}、{@code ccm013Up}、
 * {@code ccm013Down}、{@code ccm014} 和查询/查复的 up/down 方法；公共节点由
 * {@code documentStart}、{@code appendMsgId} 和 documentEnd 变体生成，文本统一转义。
 * <p><b>关键不变量：</b>节点顺序必须与对应方向 XSD 一致；CCM013 的签名节点承载真实
 * PKCS#7 文本，其它报文仍使用 `SIMULATED` 占位；所有文本不得拼接未转义的用户输入。
 */
@Component
public class PublicControlXmlWriter {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter DATE_TIME =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS");

    /**
     * 按 down/CCM.001.002 组装营业日调整通知。
     *
     * <p>实现要点：先写 MsgId，再按传入顺序为每个营业日写一个 DtInf，最后补 CdesSgntr；
     * 节假日标识由调用方规范为 0 或 1，本方法只负责转义和节点拼接。
     *
     * @param messageId 本次报文标识号。
     * @param createdAt 报文创建时间。
     * @param days 营业日列表，至少一项。
     *
     * @return 返回可直接交给 XSD 校验和报文留痕的完整 XML。
     */
    public String ccm001(
        String messageId,
        LocalDateTime createdAt,
        List<PublicControlBusinessDay> days
    ) {
        return ccm001(messageId, createdAt, days, null);
    }

    /**
     * 按 down/CCM.001.002 组装营业日调整通知（支持可选 ExtInfs）。
     */
    public String ccm001(
        String messageId,
        LocalDateTime createdAt,
        List<PublicControlBusinessDay> days,
        List<PublicControlExtensionInfo> extensions
    ) {
        StringBuilder xml = documentStart(messageId, createdAt);
        for (PublicControlBusinessDay day : days) {
            xml.append("<DtInf>")
                .append(dateElement("Dt", day.getDate()))
                .append(element("HldyMk", day.getHolidayMark()))
                .append("</DtInf>");
        }
        appendExtensions(xml, extensions);
        return documentEnd(xml);
    }

    /**
     * 按 down/CCM.002.002 组装基础数据变更通知。
     *
     * <p>实现要点：先写 MsgId，再按传入顺序为每个数据项写一个 CmonDt，七个字段严格按
     * AltrnTp、FctvTp、FctvDt、CmonDtClss、CmonDtCd、CmonDtTp、CmonDtVal 的顺序输出。
     *
     * @param messageId 本次报文标识号。
     * @param createdAt 报文创建时间。
     * @param changes 基础数据变更列表，至少一项。
     *
     * @return 返回可直接交给 XSD 校验和报文留痕的完整 XML。
     */
    public String ccm002(
        String messageId,
        LocalDateTime createdAt,
        List<PublicControlDataChange> changes
    ) {
        return ccm002(messageId, createdAt, changes, null);
    }

    /**
     * 按 down/CCM.002.002 组装基础数据变更通知（支持可选 ExtInfs）。
     */
    public String ccm002(
        String messageId,
        LocalDateTime createdAt,
        List<PublicControlDataChange> changes,
        List<PublicControlExtensionInfo> extensions
    ) {
        StringBuilder xml = documentStart(messageId, createdAt);
        for (PublicControlDataChange change : changes) {
            xml.append("<CmonDt>")
                .append(element("AltrnTp", change.getChangeType()))
                .append(element("FctvTp", change.getEffectiveType()))
                .append(dateElement("FctvDt", change.getEffectiveDate()))
                .append(element("CmonDtClss", change.getDataClass()))
                .append(element("CmonDtCd", change.getDataCode()))
                .append(element("CmonDtTp", change.getDataType()))
                .append(element("CmonDtVal", change.getDataValue()))
                .append("</CmonDt>");
        }
        appendExtensions(xml, extensions);
        return documentEnd(xml);
    }

    /**
     * 按 down/CCM.004.002 组装系统状态变更通知。
     *
     * <p>实现要点：`SysStsInf` 严格按 OrgnlSysDt、SysDt、OrgnlSysSts、CurSysSts 顺序输出；
     * 日切场景原状态为 `SS01` 日终阶段，当前状态为 `SS00` 营业阶段。
     *
     * @param messageId 本次报文标识号。
     * @param createdAt 报文创建时间。
     * @param originalDate 切日前系统日期。
     * @param currentDate 切日后系统日期。
     * @param originalStatus 原系统状态。
     * @param currentStatus 当前系统状态。
     *
     * @return 返回可直接交给 XSD 校验和报文留痕的完整 XML。
     */
    public String ccm004(
        String messageId,
        LocalDateTime createdAt,
        LocalDate originalDate,
        LocalDate currentDate,
        String originalStatus,
        String currentStatus
    ) {
        StringBuilder xml = documentStart(messageId, createdAt);
        xml.append("<SysStsInf>")
            .append(dateElement("OrgnlSysDt", originalDate))
            .append(dateElement("SysDt", currentDate))
            .append(element("OrgnlSysSts", originalStatus))
            .append(element("CurSysSts", currentStatus))
            .append("</SysStsInf>");
        return documentEnd(xml);
    }

    /**
     * 按 down/CCM.007.002 组装强制退出登录通知。
     *
     * <p>实现要点：MainBody 只包含 MsgId 和 NtInf/Cnts，退出原因由调用方校验为
     * 1—150 字；CCM007 的 down XSD 没有签名节点，不能追加 CdesSgntr。
     *
     * @param messageId 本次报文标识号。
     * @param createdAt 报文创建时间。
     * @param content 强制退出原因，写入 NtInf/Cnts。
     *
     * @return 返回完整的下行 CCM007 XML。
     */
    public String ccm007(
        String messageId,
        LocalDateTime createdAt,
        String content
    ) {
        return ccm007(messageId, createdAt, content, null);
    }

    /**
     * 按 down/CCM.007.002 组装强制退出登录通知（支持可选 ExtInfs）。
     */
    public String ccm007(
        String messageId,
        LocalDateTime createdAt,
        String content,
        List<PublicControlExtensionInfo> extensions
    ) {
        StringBuilder xml = documentStart(messageId, createdAt);
        xml.append("<NtInf>")
            .append(element("Cnts", content))
            .append("</NtInf>");
        appendExtensions(xml, extensions);
        return documentEndWithoutSignature(xml);
    }

    /**
     * 按 up/CCM.008.002 组装渠道上送的自由格式信息报文。
     *
     * <p>实现要点：MainBody 严格按 MsgId、Sndr、Rcvr、MsgCnts、ExtInfs 的顺序输出；
     * `Sndr/BrId`、`Rcvr/RvBrId`、`Att`、`FileSuffix` 和 `ExtInfs` 均可缺省；
     * CCM008 的 up XSD 没有签名节点，不能追加 `PtcptSgntr`。
     *
     * @param messageId 本次报文标识号。
     * @param createdAt 报文创建时间。
     * @param senderChannelCode 发起方 6 位业务办理渠道代码。
     * @param senderParticipantCode 发起方参与者代码，可为空。
     * @param receiverChannelCode 接收方 6 位业务办理渠道代码。
     * @param receiverParticipantCode 接收方参与者代码，可为空。
     * @param content 自由格式正文，1—1000 字符。
     * @param attachment Base64 附件文本，可为空。
     * @param fileSuffix 附件扩展名，有附件时必输。
     * @param extensions 可选扩展属性列表。
     *
     * @return 返回完整的上行 CCM008 XML。
     */
    public String ccm008Up(
        String messageId,
        LocalDateTime createdAt,
        String senderChannelCode,
        String senderParticipantCode,
        String receiverChannelCode,
        String receiverParticipantCode,
        String content,
        String attachment,
        String fileSuffix,
        List<PublicControlExtensionInfo> extensions
    ) {
        return ccm008(
            messageId,
            createdAt,
            senderChannelCode,
            senderParticipantCode,
            receiverChannelCode,
            receiverParticipantCode,
            content,
            attachment,
            fileSuffix,
            extensions
        );
    }

    /**
     * 按 down/CCM.008.002 组装票交所转发的自由格式信息报文。
     *
     * <p>实现要点：报文体结构与上行完全一致，业务字段保留原发起方、接收方和内容；
     * down XSD 同样没有签名节点，不能追加 `CdesSgntr`。附件上限差异由入口 XSD 校验负责。
     *
     * @param messageId 本次报文标识号。
     * @param createdAt 报文创建时间。
     * @param senderChannelCode 发起方 6 位业务办理渠道代码。
     * @param senderParticipantCode 发起方参与者代码，可为空。
     * @param receiverChannelCode 接收方 6 位业务办理渠道代码。
     * @param receiverParticipantCode 接收方参与者代码，可为空。
     * @param content 自由格式正文，1—1000 字符。
     * @param attachment Base64 附件文本，可为空。
     * @param fileSuffix 附件扩展名，有附件时必输。
     * @param extensions 可选扩展属性列表。
     *
     * @return 返回完整的下行 CCM008 XML。
     */
    public String ccm008Down(
        String messageId,
        LocalDateTime createdAt,
        String senderChannelCode,
        String senderParticipantCode,
        String receiverChannelCode,
        String receiverParticipantCode,
        String content,
        String attachment,
        String fileSuffix,
        List<PublicControlExtensionInfo> extensions
    ) {
        return ccm008(
            messageId,
            createdAt,
            senderChannelCode,
            senderParticipantCode,
            receiverChannelCode,
            receiverParticipantCode,
            content,
            attachment,
            fileSuffix,
            extensions
        );
    }

    /**
     * 组装 CCM008 公共报文体，保留原始发起方、接收方、正文、附件和扩展属性。
     *
     * <p>实现要点：上下行只差附件长度上限，节点顺序相同；扩展属性值即使为空也写出
     * `<Value/>`，让入库后的业务校验统一给出可读错误，而不是把结构缺失误报成 XSD 错误。
     *
     * @param messageId 本次报文标识号。
     * @param createdAt 报文创建时间。
     * @param senderChannelCode 发起方 6 位业务办理渠道代码。
     * @param senderParticipantCode 发起方参与者代码，可为空。
     * @param receiverChannelCode 接收方 6 位业务办理渠道代码。
     * @param receiverParticipantCode 接收方参与者代码，可为空。
     * @param content 自由格式正文。
     * @param attachment Base64 附件文本，可为空。
     * @param fileSuffix 附件扩展名，可为空。
     * @param extensions 可选扩展属性列表。
     *
     * @return 返回完整的 CCM008 XML。
     */
    private String ccm008(
        String messageId,
        LocalDateTime createdAt,
        String senderChannelCode,
        String senderParticipantCode,
        String receiverChannelCode,
        String receiverParticipantCode,
        String content,
        String attachment,
        String fileSuffix,
        List<PublicControlExtensionInfo> extensions
    ) {
        StringBuilder xml = documentStart(messageId, createdAt);
        xml.append("<Sndr>")
            .append(element("MbrId", senderChannelCode))
            .append(element("BrId", senderParticipantCode))
            .append("</Sndr>")
            .append("<Rcvr>")
            .append(element("MbrId", receiverChannelCode))
            .append(element("RvBrId", receiverParticipantCode))
            .append("</Rcvr>")
            .append("<MsgCnts>")
            .append(element("Cnts", content))
            .append(element("Att", attachment))
            .append(element("FileSuffix", fileSuffix))
            .append("</MsgCnts>");
        if (extensions != null && !extensions.isEmpty()) {
            xml.append("<ExtInfs>");
            for (PublicControlExtensionInfo extension : extensions) {
                xml.append("<ExtInf>")
                    .append(element("Name", extension.getName()))
                    .append(requiredElement("Value", extension.getValue()))
                    .append("</ExtInf>");
            }
            xml.append("</ExtInfs>");
        }
        return documentEndWithoutSignature(xml);
    }

    /**
     * 按 down/CCM.014.002 组装故障通知。
     *
     * <p>实现要点：节点严格按 `StsInf/Tp`、`NdInf/MbrId`、可选 `ExtInfs/ExtInf` 的顺序输出；
     * 状态类型由调用方规范为 `FA00` 故障或 `FA01` 正常，渠道代码由调用方规范为 6 位数字；
     * CCM014 的 down XSD 没有签名节点，不能追加 `CdesSgntr`。
     *
     * @param messageId 本次报文标识号。
     * @param createdAt 报文创建时间。
     * @param statusType 状态变更类型：`FA00` 故障、`FA01` 正常。
     * @param channelCodes 被通知的 6 位业务办理渠道代码列表，至少一项。
     * @param extensions 可选的扩展属性列表；为空时不生成 `ExtInfs`。
     *
     * @return 返回完整的下行 CCM014 XML。
     */
    public String ccm014(
        String messageId,
        LocalDateTime createdAt,
        String statusType,
        List<String> channelCodes,
        List<PublicControlExtensionInfo> extensions
    ) {
        StringBuilder xml = documentStart(messageId, createdAt);
        xml.append("<StsInf>")
            .append(element("Tp", statusType))
            .append("</StsInf>")
            .append("<NdInf>");
        for (String channelCode : channelCodes) {
            xml.append(element("MbrId", channelCode));
        }
        xml.append("</NdInf>");
        if (extensions != null && !extensions.isEmpty()) {
            xml.append("<ExtInfs>");
            for (PublicControlExtensionInfo extension : extensions) {
                xml.append("<ExtInf>")
                    .append(element("Name", extension.getName()))
                    .append(element("Value", extension.getValue()))
                    .append("</ExtInf>");
            }
            xml.append("</ExtInfs>");
        }
        return documentEndWithoutSignature(xml);
    }

    /**
     * 按 up/CCM.013.002 组装数字证书绑定通知上行报文。
     *
     * <p>实现要点：MainBody 只包含 MsgId、CertNtfctnInf/ChngTp 和可选扩展属性，
     * 根节点下的签名节点为 `PtcptSgntr`；XSD 没有独立公钥字段，证书公钥随 PKCS#7 签名值携带。
     * 调用方负责先校验 `ChngTp` 只取 `CC00` 或 `CC02`，并在组装后用渠道证书替换签名占位。
     *
     * @param messageId 本次报文标识号。
     * @param createdAt 报文创建时间。
     * @param changeType 变更类型：`CC00` 新增/更换、`CC02` 撤销。
     * @param extensions 可选的扩展属性列表；为空时不生成 `ExtInfs`。
     * @param signature 已生成的 PKCS#7 签名；为空时写入结构占位 `SIMULATED`。
     *
     * @return 返回完整的上行 CCM013 XML。
     */
    public String ccm013Up(
        String messageId,
        LocalDateTime createdAt,
        String changeType,
        List<PublicControlExtensionInfo> extensions,
        String signature
    ) {
        return ccm013(
            messageId,
            createdAt,
            changeType,
            extensions,
            "PtcptSgntr",
            signature
        );
    }

    /**
     * 按 down/CCM.013.002 组装数字证书绑定通知下行报文。
     *
     * <p>实现要点：业务字段与上行完全一致，仅签名节点改为 `CdesSgntr`，表示票交所数字证书签名；
     * 接收渠道由 191 字节报文头决定，XML 内不携带渠道代码。
     *
     * @param messageId 本次报文标识号。
     * @param createdAt 报文创建时间。
     * @param changeType 变更类型：`CC00` 新增/更换、`CC02` 撤销。
     * @param extensions 可选的扩展属性列表；为空时不生成 `ExtInfs`。
     * @param signature 已生成的 PKCS#7 签名；为空时写入结构占位 `SIMULATED`。
     *
     * @return 返回完整的下行 CCM013 XML。
     */
    public String ccm013Down(
        String messageId,
        LocalDateTime createdAt,
        String changeType,
        List<PublicControlExtensionInfo> extensions,
        String signature
    ) {
        return ccm013(
            messageId,
            createdAt,
            changeType,
            extensions,
            "CdesSgntr",
            signature
        );
    }

    /**
     * 组装 CCM013 公共报文体并按指定签名节点收尾。
     *
     * <p>实现要点：节点顺序严格按 MsgId、CertNtfctnInf/ChngTp、可选 ExtInfs 输出；
     * 扩展属性与 CCM014 使用同一结构，文本统一转义；签名值由调用方生成后传入，
     * 未传入时只写占位以满足 XSD。
     *
     * @param messageId 本次报文标识号。
     * @param createdAt 报文创建时间。
     * @param changeType 变更类型：`CC00` 或 `CC02`。
     * @param extensions 可选的扩展属性列表。
     * @param signatureName `PtcptSgntr` 或 `CdesSgntr`。
     * @param signature PKCS#7 签名 Base64 或占位文本。
     *
     * @return 返回完整的 CCM013 XML。
     */
    private String ccm013(
        String messageId,
        LocalDateTime createdAt,
        String changeType,
        List<PublicControlExtensionInfo> extensions,
        String signatureName,
        String signature
    ) {
        StringBuilder xml = documentStart(messageId, createdAt);
        xml.append("<CertNtfctnInf>")
            .append(element("ChngTp", changeType))
            .append("</CertNtfctnInf>");
        if (extensions != null && !extensions.isEmpty()) {
            xml.append("<ExtInfs>");
            for (PublicControlExtensionInfo extension : extensions) {
                xml.append("<ExtInf>")
                    .append(element("Name", extension.getName()))
                    .append(element("Value", extension.getValue()))
                    .append("</ExtInf>");
            }
            xml.append("</ExtInfs>");
        }
        String signatureValue = signature == null || signature.isEmpty()
            ? "SIMULATED"
            : signature;
        return documentEnd(xml, signatureName, signatureValue);
    }

    /**
     * 按 up/CCM.005.002 组装登录/退出申请上行报文。
     *
     * <p>实现要点：MainBody 包含 MsgId、ActnTp/TpMk 与可选 ExtInfs；登录与退出共用同一结构，
     * 由调用方保证 actionType 只取 TM00 或 TM01；最后补 PtcptSgntr 结构占位。
     *
     * @param messageId 本次报文标识号。
     * @param createdAt 报文创建时间。
     * @param actionType 操作类型：TM00 登录、TM01 退出。
     *
     * @return 返回完整的上行 CCM005 XML。
     */
    public String ccm005Up(
        String messageId,
        LocalDateTime createdAt,
        String actionType
    ) {
        return ccm005Up(messageId, createdAt, actionType, null);
    }

    /**
     * 按 up/CCM.005.002 组装登录/退出申请上行报文（支持可选 ExtInfs 扩展属性）。
     *
     * <p>实现要点：严格按 up/CCM.005.002 XSD 顺序输出 MsgId、ActnTp/TpMk、可选 ExtInfs 与 PtcptSgntr。
     *
     * @param messageId 本次报文标识号。
     * @param createdAt 报文创建时间。
     * @param actionType 操作类型：TM00 登录、TM01 退出。
     * @param extensions 可选扩展属性列表，为空时省略 ExtInfs 节点。
     *
     * @return 返回完整的上行 CCM005 XML。
     */
    public String ccm005Up(
        String messageId,
        LocalDateTime createdAt,
        String actionType,
        List<PublicControlExtensionInfo> extensions
    ) {
        StringBuilder xml = documentStart(messageId, createdAt);
        xml.append("<ActnTp>")
            .append(element("TpMk", actionType))
            .append("</ActnTp>");
        appendExtensions(xml, extensions);
        return documentEnd(xml, "PtcptSgntr");
    }

    /**
     * 按 down/CCM.006.002 组装登录/退出应答下行报文。
     *
     * <p>实现要点：严格按 MsgId、OrgnlMsgId、BizCtrlInf、ActnTp、SysStsInf 的顺序输出；
     * CCM006 的 down XSD 没有签名节点，因此不能追加 CdesSgntr。
     *
     * @param messageId 本次票交所应答报文标识号。
     * @param createdAt 应答报文创建时间。
     * @param originalMessageId 原 CCM005 报文标识号。
     * @param originalCreatedAt 原 CCM005 报文创建时间。
     * @param processCode 9 位处理结果码。
     * @param processMessage 处理结果说明，可为空。
     * @param actionType 原操作类型：TM00 登录、TM01 退出。
     * @param systemDate 当前票交所业务日期。
     * @param systemStatus 当前系统状态：SS00 营业阶段、SS01 日终阶段。
     *
     * @return 返回完整的下行 CCM006 XML。
     */
    public String ccm006Down(
        String messageId,
        LocalDateTime createdAt,
        String originalMessageId,
        LocalDateTime originalCreatedAt,
        String processCode,
        String processMessage,
        String actionType,
        LocalDate systemDate,
        String systemStatus
    ) {
        StringBuilder xml = documentStart(messageId, createdAt);
        xml.append("<OrgnlMsgId>")
            .append(element("Id", originalMessageId))
            .append(element("CreDtTm", DATE_TIME.format(originalCreatedAt)))
            .append("</OrgnlMsgId>")
            .append("<BizCtrlInf>")
            .append(element("PrcCd", processCode))
            .append(element("PrcMsg", processMessage))
            .append("</BizCtrlInf>")
            .append("<ActnTp>")
            .append(element("TpMk", actionType))
            .append("</ActnTp>")
            .append("<SysStsInf>")
            .append(dateElement("SysDt", systemDate))
            .append(element("CurSysSts", systemStatus))
            .append("</SysStsInf>");
        return documentEndWithoutSignature(xml);
    }

    /**
     * 生成 Document 和 MainBody 起始节点，并写入 MsgId。
     *
     * <p>实现要点：根节点不带命名空间，与现有下行报文和 XSD 保持一致；
     * 时间格式由 {@code appendMsgId} 统一处理。
     *
     * @param messageId 本次报文标识号。
     * @param createdAt 报文创建时间。
     *
     * @return 返回已包含 Document、MainBody 和 MsgId 起始内容的构建器。
     */
    private StringBuilder documentStart(String messageId, LocalDateTime createdAt) {
        StringBuilder xml = new StringBuilder(XmlDeclarations.UTF8_XML_DECLARATION)
            .append("<Document><MainBody>");
        appendMsgId(xml, messageId, createdAt);
        return xml;
    }

    /**
     * 按 XSD 顺序写入 MsgId 的 Id 和 CreDtTm 子节点。
     *
     * <p>实现要点：Id 使用调用方生成的报文标识号，CreDtTm 固定使用带毫秒的 ISO 日期时间，
     * 避免不同 Writer 产生不同精度导致报文比对困难。
     *
     * @param xml 正在构建的 XML。
     * @param messageId 本次报文标识号。
     * @param createdAt 报文创建时间。
     */
    private void appendMsgId(
        StringBuilder xml,
        String messageId,
        LocalDateTime createdAt
    ) {
        xml.append("<MsgId>")
            .append(element("Id", messageId))
            .append(element("CreDtTm", DATE_TIME.format(createdAt)))
            .append("</MsgId>");
    }

    /**
     * 按 up/CCM.009.002 组装业务查询上行报文。
     *
     * <p>实现要点：Qryr/Rspnr 使用调用方校验后的 6 位渠道和 9 位机构参与者代码，
     * BizQryInf 按 QryDt、QryId、Cnts 顺序输出，签名节点使用 PtcptSgntr 占位。
     *
     * @param messageId 本次报文标识号。
     * @param createdAt 报文创建时间。
     * @param queryChannelCode 查询方 6 位渠道代码。
     * @param queryParticipantCode 查询方 9 位机构参与者代码。
     * @param responderChannelCode 查复方 6 位渠道代码。
     * @param responderParticipantCode 查复方 9 位机构参与者代码。
     * @param queryDate 查询日期，写入 BizQryInf/QryDt。
     * @param queryId 8 位查询书号。
     * @param content 查询内容，写入 BizQryInf/Cnts。
     *
     * @return 返回完整的上行 CCM009 XML。
     */
    public String ccm009Up(
        String messageId,
        LocalDateTime createdAt,
        String queryChannelCode,
        String queryParticipantCode,
        String responderChannelCode,
        String responderParticipantCode,
        LocalDate queryDate,
        String queryId,
        String content
    ) {
        return ccm009Up(
            messageId,
            createdAt,
            queryChannelCode,
            queryParticipantCode,
            responderChannelCode,
            responderParticipantCode,
            queryDate,
            queryId,
            content,
            null
        );
    }

    /**
     * 按 up/CCM.009.002 组装业务查询上行报文（支持可选 ExtInfs）。
     */
    public String ccm009Up(
        String messageId,
        LocalDateTime createdAt,
        String queryChannelCode,
        String queryParticipantCode,
        String responderChannelCode,
        String responderParticipantCode,
        LocalDate queryDate,
        String queryId,
        String content,
        List<PublicControlExtensionInfo> extensions
    ) {
        return ccm009(
            messageId,
            createdAt,
            queryChannelCode,
            queryParticipantCode,
            responderChannelCode,
            responderParticipantCode,
            queryDate,
            queryId,
            content,
            extensions,
            "PtcptSgntr"
        );
    }

    /**
     * 按 down/CCM.009.002 组装业务查询下行转发报文。
     */
    public String ccm009Down(
        String messageId,
        LocalDateTime createdAt,
        String queryChannelCode,
        String queryParticipantCode,
        String responderChannelCode,
        String responderParticipantCode,
        LocalDate queryDate,
        String queryId,
        String content
    ) {
        return ccm009Down(
            messageId,
            createdAt,
            queryChannelCode,
            queryParticipantCode,
            responderChannelCode,
            responderParticipantCode,
            queryDate,
            queryId,
            content,
            null
        );
    }

    /**
     * 按 down/CCM.009.002 组装业务查询下行转发报文（支持可选 ExtInfs）。
     */
    public String ccm009Down(
        String messageId,
        LocalDateTime createdAt,
        String queryChannelCode,
        String queryParticipantCode,
        String responderChannelCode,
        String responderParticipantCode,
        LocalDate queryDate,
        String queryId,
        String content,
        List<PublicControlExtensionInfo> extensions
    ) {
        return ccm009(
            messageId,
            createdAt,
            queryChannelCode,
            queryParticipantCode,
            responderChannelCode,
            responderParticipantCode,
            queryDate,
            queryId,
            content,
            extensions,
            "CdesSgntr"
        );
    }

    /**
     * 按 up/CCM.010.002 组装业务查复上行报文。
     */
    public String ccm010Up(
        String messageId,
        LocalDateTime createdAt,
        String originalMessageId,
        LocalDateTime originalCreatedAt,
        String queryChannelCode,
        String queryParticipantCode,
        String responderChannelCode,
        String responderParticipantCode,
        LocalDate queryDate,
        String queryId,
        LocalDate replyDate,
        String replyId,
        String content
    ) {
        return ccm010Up(
            messageId,
            createdAt,
            originalMessageId,
            originalCreatedAt,
            queryChannelCode,
            queryParticipantCode,
            responderChannelCode,
            responderParticipantCode,
            queryDate,
            queryId,
            replyDate,
            replyId,
            content,
            null
        );
    }

    /**
     * 按 up/CCM.010.002 组装业务查复上行报文（支持可选 ExtInfs）。
     */
    public String ccm010Up(
        String messageId,
        LocalDateTime createdAt,
        String originalMessageId,
        LocalDateTime originalCreatedAt,
        String queryChannelCode,
        String queryParticipantCode,
        String responderChannelCode,
        String responderParticipantCode,
        LocalDate queryDate,
        String queryId,
        LocalDate replyDate,
        String replyId,
        String content,
        List<PublicControlExtensionInfo> extensions
    ) {
        return ccm010(
            messageId,
            createdAt,
            originalMessageId,
            originalCreatedAt,
            queryChannelCode,
            queryParticipantCode,
            responderChannelCode,
            responderParticipantCode,
            queryDate,
            queryId,
            replyDate,
            replyId,
            content,
            extensions,
            "PtcptSgntr"
        );
    }

    /**
     * 按 down/CCM.010.002 组装业务查复下行转发报文。
     */
    public String ccm010Down(
        String messageId,
        LocalDateTime createdAt,
        String originalMessageId,
        LocalDateTime originalCreatedAt,
        String queryChannelCode,
        String queryParticipantCode,
        String responderChannelCode,
        String responderParticipantCode,
        LocalDate queryDate,
        String queryId,
        LocalDate replyDate,
        String replyId,
        String content
    ) {
        return ccm010Down(
            messageId,
            createdAt,
            originalMessageId,
            originalCreatedAt,
            queryChannelCode,
            queryParticipantCode,
            responderChannelCode,
            responderParticipantCode,
            queryDate,
            queryId,
            replyDate,
            replyId,
            content,
            null
        );
    }

    /**
     * 按 down/CCM.010.002 组装业务查复下行转发报文（支持可选 ExtInfs）。
     */
    public String ccm010Down(
        String messageId,
        LocalDateTime createdAt,
        String originalMessageId,
        LocalDateTime originalCreatedAt,
        String queryChannelCode,
        String queryParticipantCode,
        String responderChannelCode,
        String responderParticipantCode,
        LocalDate queryDate,
        String queryId,
        LocalDate replyDate,
        String replyId,
        String content,
        List<PublicControlExtensionInfo> extensions
    ) {
        return ccm010(
            messageId,
            createdAt,
            originalMessageId,
            originalCreatedAt,
            queryChannelCode,
            queryParticipantCode,
            responderChannelCode,
            responderParticipantCode,
            queryDate,
            queryId,
            replyDate,
            replyId,
            content,
            extensions,
            "CdesSgntr"
        );
    }

    private String ccm009(
        String messageId,
        LocalDateTime createdAt,
        String queryChannelCode,
        String queryParticipantCode,
        String responderChannelCode,
        String responderParticipantCode,
        LocalDate queryDate,
        String queryId,
        String content,
        List<PublicControlExtensionInfo> extensions,
        String signatureName
    ) {
        StringBuilder xml = documentStart(messageId, createdAt);
        xml.append("<Qryr>")
            .append(element("MbrId", queryChannelCode))
            .append(element("BrId", queryParticipantCode))
            .append("</Qryr>")
            .append("<Rspnr>")
            .append(element("MbrId", responderChannelCode))
            .append(element("BrId", responderParticipantCode))
            .append("</Rspnr>")
            .append("<BizQryInf>")
            .append(dateElement("QryDt", queryDate))
            .append(element("QryId", queryId))
            .append(element("Cnts", content))
            .append("</BizQryInf>");
        appendExtensions(xml, extensions);
        return documentEnd(xml, signatureName);
    }

    private String ccm010(
        String messageId,
        LocalDateTime createdAt,
        String originalMessageId,
        LocalDateTime originalCreatedAt,
        String queryChannelCode,
        String queryParticipantCode,
        String responderChannelCode,
        String responderParticipantCode,
        LocalDate queryDate,
        String queryId,
        LocalDate replyDate,
        String replyId,
        String content,
        List<PublicControlExtensionInfo> extensions,
        String signatureName
    ) {
        StringBuilder xml = documentStart(messageId, createdAt);
        xml.append("<OrgnlMsgId>")
            .append(element("Id", originalMessageId))
            .append(element("CreDtTm", DATE_TIME.format(originalCreatedAt)))
            .append("</OrgnlMsgId>")
            .append("<Qryr>")
            .append(element("MbrId", queryChannelCode))
            .append(element("BrId", queryParticipantCode))
            .append("</Qryr>")
            .append("<Rspnr>")
            .append(element("MbrId", responderChannelCode))
            .append(element("BrId", responderParticipantCode))
            .append("</Rspnr>")
            .append("<BizQryInf>")
            .append(dateElement("QryDt", queryDate))
            .append(element("QryId", queryId))
            .append("</BizQryInf>")
            .append("<BizRspnInf>")
            .append(dateElement("RspnDt", replyDate))
            .append(element("RspnId", replyId))
            .append(element("Cnts", content))
            .append("</BizRspnInf>");
        appendExtensions(xml, extensions);
        return documentEnd(xml, signatureName);
    }

    private void appendExtensions(
        StringBuilder xml,
        List<PublicControlExtensionInfo> extensions
    ) {
        if (extensions == null || extensions.isEmpty()) {
            return;
        }
        xml.append("<ExtInfs>");
        for (PublicControlExtensionInfo extension : extensions) {
            xml.append("<ExtInf>")
                .append(element("Name", extension.getName()))
                .append(requiredElement("Value", extension.getValue()))
                .append("</ExtInf>");
        }
        xml.append("</ExtInfs>");
    }

    /**
     * 补齐 MainBody 结束标签、指定签名占位和 Document 结束标签。
     *
     * <p>实现要点：按报文方向选择 PtcptSgntr 或 CdesSgntr，签名值固定 SIMULATED，
     * 只满足 XSD 结构要求，不代表真实签名。
     *
     * @param xml 正在构建的 XML。
     * @param signatureName 签名节点名。
     *
     * @return 返回完整的 XML 字符串。
     */
    private String documentEnd(StringBuilder xml, String signatureName) {
        return documentEnd(xml, signatureName, "SIMULATED");
    }

    /**
     * 补齐 MainBody 结束标签、指定签名值和 Document 结束标签。
     *
     * <p>实现要点：签名值由调用方按 PKCS#7 生成后传入，CCM013 使用该重载写入
     * `PtcptSgntr` 或 `CdesSgntr`；普通报文继续使用 `SIMULATED` 占位。
     *
     * @param xml 正在构建的 XML。
     * @param signatureName 签名节点名。
     * @param signatureValue 已生成的签名文本。
     *
     * @return 返回完整的 XML 字符串。
     */
    private String documentEnd(
        StringBuilder xml,
        String signatureName,
        String signatureValue
    ) {
        xml.append("</MainBody><")
            .append(signatureName)
            .append(">")
            .append(escape(signatureValue))
            .append("</")
            .append(signatureName)
            .append("></Document>");
        return xml.toString();
    }

    /**
     * 补齐 MainBody 结束标签、票交所签名占位和 Document 结束标签。
     *
     * <p>实现要点：供 CCM001/CCM002 等下行报文复用，签名值固定 SIMULATED。
     *
     * @param xml 正在构建的 XML。
     *
     * @return 返回完整的 XML 字符串。
     */
    private String documentEnd(StringBuilder xml) {
        return documentEnd(xml, "CdesSgntr");
    }

    /**
     * 补齐 MainBody 结束标签和 Document 结束标签，不写任何签名节点。
     *
     * <p>实现要点：供 down/CCM.006.002 使用，其 XSD 根结构只有 MainBody；
     * 追加 CdesSgntr 会导致 XSD 校验失败。
     *
     * @param xml 正在构建的 XML。
     *
     * @return 返回不包含签名节点的完整 XML。
     */
    private String documentEndWithoutSignature(StringBuilder xml) {
        return xml.append("</MainBody></Document>").toString();
    }

    /**
     * 生成带日期格式的 XML 元素。
     *
     * <p>实现要点：日期按 yyyy-MM-dd 输出；空值不写节点，由上游校验保证必填日期不会为空。
     *
     * @param name XML 元素名。
     * @param value 需要格式化为 yyyy-MM-dd 的日期值。
     *
     * @return 返回日期元素；值为空时返回空串。
     */
    private String dateElement(String name, java.time.LocalDate value) {
        return value == null ? "" : element(name, DATE.format(value));
    }

    /**
     * 生成带转义的 XML 元素。
     *
     * <p>实现要点：空值或空串不写节点；非空值先做 XML 特殊字符转义，再拼接开始和结束标签。
     *
     * @param name XML 元素名。
     * @param value 需要写入 XML 文本节点的原始内容。
     *
     * @return 返回 XML 元素；值为空时返回空串。
     */
    private String element(String name, String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        return "<" + name + ">" + escape(value) + "</" + name + ">";
    }

    /**
     * 生成必须出现的 XML 元素，空值也写成空元素。
     *
     * <p>实现要点：用于 `ExtInf/Value` 这类基数必输但内容可能为空的字段；空值输出
     * `<Value></Value>`，保留结构后由业务层判定属性值是否有效，避免 XSD 结构错误掩盖业务错误。
     *
     * @param name XML 元素名。
     * @param value 需要写入 XML 文本节点的原始内容，可为空。
     *
     * @return 返回始终包含开始和结束标签的 XML 元素。
     */
    private String requiredElement(String name, String value) {
        return "<" + name + ">" + (value == null ? "" : escape(value)) + "</" + name + ">";
    }

    /**
     * 转义 XML 文本中的五个特殊字符。
     *
     * <p>实现要点：按 &、<、>、双引号、单引号的顺序替换，避免用户输入破坏报文结构；
     * 转义只针对文本节点，不用于标签名。
     *
     * @param value 待转义的文本。
     *
     * @return 返回转义后的文本。
     */
    private String escape(String value) {
        return value.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;");
    }
}
