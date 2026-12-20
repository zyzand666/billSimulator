package com.finance.billsim.protocol;

import com.finance.billsim.domain.Cim018Notification;
import com.finance.billsim.domain.Cim019Notification;
import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * CIM.018 通用业务通知和 CIM.019 票据信息变更通知 XML 组装器。
 *
 * <p><b>职责契约：</b>协议边界：字段解析和生成必须服从 191 字节传输头、方向 XSD、XML 安全限制和字段基数；本类不得绕过统一入站校验直接调用业务处理器。
 * <p><b>结构说明：</b>协议处理入口/辅助操作包括 `cim018`、`cim019`；格式错误必须转换为统一协议异常。
 * <p><b>关键不变量：</b>长度、摘要、XSD、命名空间和外部实体限制必须先于业务字段使用。
 */
@Component
public class CommonNotificationXmlWriter {
    private static final DateTimeFormatter DATE_TIME =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS");
    private static final DateTimeFormatter DATE =
        DateTimeFormatter.ofPattern("yyyy-MM-dd");

    /**
     * 按目标 XSD 结构生成`cim018`节点或报文片段。
     *
     * <p>实现要点：按目标 XSD 的节点顺序拼接业务主体、参与者、票据和签名占位字段。
     *
     * @param notification notification对象，类型为 `Cim018Notification`，作为“cim018”处理的输入。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String cim018(Cim018Notification notification) {
        StringBuilder xml = new StringBuilder(XmlDeclarations.UTF8_XML_DECLARATION);
        xml.append("<Document><MainBody>");
        appendMsgId(xml, notification.getMessageId(), notification.getCreatedAt());
        appendOriginalMsgId(
            xml,
            notification.getOriginalMessageId(),
            notification.getOriginalCreatedAt()
        );
        xml.append("<NtInf>")
            .append(element("NtType", notification.getNotificationType()))
            .append(element(
                "Dt",
                notification.getBusinessDate() == null
                    ? null
                    : DATE.format(notification.getBusinessDate())
            ))
            .append(element("ClrRsn", notification.getClearanceReason()))
            .append(element("SgnUpMk", notification.getSignUpMark()))
            .append(element("StlRst", notification.getSettlementResult()))
            .append(element("SgnUpCode", notification.getResultCode()))
            .append(element("ApvOpi", notification.getApprovalOpinion()))
            .append(element("Note", notification.getNote()))
            .append("</NtInf>");
        if (notification.getPackageNo() != null
            || notification.getAmount() != null) {
            xml.append("<DraftBasicInf>")
                .append(element("CdNo", notification.getPackageNo()))
                .append(element("CdRange", notification.getSubrange()))
                .append(moneyElement("CdAmt", notification.getAmount()))
                .append(moneyElement("StdAmt", notification.getStandardAmount()))
                .append("</DraftBasicInf>");
        }
        appendExtensions(xml, notification.getExtensions());
        xml.append("</MainBody><CdesSgntr>SIMULATED</CdesSgntr></Document>");
        return xml.toString();
    }

    /**
     * 按目标 XSD 结构生成`cim019`节点或报文片段。
     *
     * <p>实现要点：按目标 XSD 的节点顺序拼接业务主体、参与者、票据和签名占位字段。
     *
     * @param notification notification对象，类型为 `Cim019Notification`，作为“cim019”处理的输入。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String cim019(Cim019Notification notification) {
        StringBuilder xml = new StringBuilder(XmlDeclarations.UTF8_XML_DECLARATION);
        xml.append("<Document><MainBody>");
        appendMsgId(xml, notification.getMessageId(), notification.getCreatedAt());
        xml.append("<DraftBasicInf>")
            .append(element("CdNo", notification.getPackageNo()))
            .append(element("CdRange", notification.getSubrange()))
            .append(moneyElement("CdAmt", notification.getAmount()))
            .append(moneyElement("StdAmt", notification.getStandardAmount()))
            .append("</DraftBasicInf>");
        xml.append("<DraftInf>")
            .append(element("CdMedia", defaultText(notification.getMediaCode(), "ME02")))
            .append(element("CdType", defaultText(notification.getBillType(), "AC01")))
            .append(element("CdSource", defaultText(notification.getBillSource(), "CS02")))
            .append(element(
                "IssDt",
                notification.getIssueDate() == null
                    ? null
                    : DATE.format(notification.getIssueDate())
            ))
            .append(element(
                "DueDt",
                notification.getDueDate() == null
                    ? null
                    : DATE.format(notification.getDueDate())
            ))
            .append(element("Note", notification.getNote()))
            .append(element("Instr", notification.getInstruction()))
            .append("</DraftInf>");
        xml.append("<DraftStatusInf>")
            .append(element(
                "BnedMtmrk",
                defaultText(notification.getTransferabilityMark(), "EM00")
            ))
            .append(element(
                "RiskStatus",
                defaultText(notification.getRiskStatus(), "RS00")
            ))
            .append(element(
                "CdStatus",
                billStatusCode(notification.getBillStatus())
            ))
            .append(element(
                "CdTransFlag",
                circulationFlagCode(notification.getCirculationFlag())
            ))
            .append(element("IntStatus", notification.getInventoryStatus()))
            .append("</DraftStatusInf>");
        xml.append("<DrftStsAltrnInf>")
            .append(element(
                "Dt",
                notification.getChangeDate() == null
                    ? null
                    : DATE.format(notification.getChangeDate())
            ))
            .append(element("Rsn", notification.getChangeReason()));
        if (notification.getAttachmentType() != null
            && notification.getAttachmentBatchNo() != null) {
            xml.append("<AttInfs><AttInf>")
                .append(element("AttType", notification.getAttachmentType()))
                .append(element("AttBtNo", notification.getAttachmentBatchNo()))
                .append("</AttInf></AttInfs>");
        }
        xml.append(element("Note1", notification.getNote1()))
            .append(element("Note2", notification.getNote2()))
            .append(element("AltrnTp", notification.getChangeType()))
            .append("</DrftStsAltrnInf>");
        if (notification.getActorChannelCode() != null
            && notification.getActorIdentifier() != null) {
            xml.append("<BusiRlnPsnInf>")
                .append(element("AppBrId", notification.getActorChannelCode()))
                .append("<DrtPtcptInf>")
                .append(element("PtcptId", notification.getActorIdentifier()))
                .append("</DrtPtcptInf>")
                .append("</BusiRlnPsnInf>");
        }
        appendExtensions(xml, notification.getExtensions());
        xml.append("</MainBody><CdesSgntr>SIMULATED</CdesSgntr></Document>");
        return xml.toString();
    }

    /**
     * 按目标 XSD 结构生成`MsgId`节点或报文片段。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param xml xml对象，类型为 `StringBuilder`，作为“appendMsgId”处理的输入。
     * @param messageId 本次报文或传输消息的业务标识。
     * @param createdAt 报文创建时间。
     */
    private void appendMsgId(
        StringBuilder xml,
        String messageId,
        java.time.LocalDateTime createdAt
    ) {
        xml.append("<MsgId>")
            .append(element("Id", messageId))
            .append(element("CreDtTm", DATE_TIME.format(createdAt)))
            .append("</MsgId>");
    }

    /**
     * 按目标 XSD 结构生成`OriginalMsgId`节点或报文片段。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param xml xml对象，类型为 `StringBuilder`，作为“appendOriginalMsgId”处理的输入。
     * @param messageId 本次报文或传输消息的业务标识。
     * @param createdAt 报文创建时间。
     */
    private void appendOriginalMsgId(
        StringBuilder xml,
        String messageId,
        java.time.LocalDateTime createdAt
    ) {
        xml.append("<OrgnlMsgId>")
            .append(element("Id", messageId))
            .append(element("CreDtTm", DATE_TIME.format(createdAt)))
            .append("</OrgnlMsgId>");
    }

    /**
     * 按目标 XSD 结构生成`Extensions`节点或报文片段。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param xml xml对象，类型为 `StringBuilder`，作为“appendExtensions”处理的输入。
     * @param extensions 以业务键组织的extensi映射。
     */
    private void appendExtensions(
        StringBuilder xml,
        Map<String, String> extensions
    ) {
        if (extensions == null || extensions.isEmpty()) {
            return;
        }
        xml.append("<ExtInfs>");
        for (Map.Entry<String, String> entry : extensions.entrySet()) {
            xml.append("<ExtInf>")
                .append(element("Name", entry.getKey()))
                .append(element("Value", entry.getValue()))
                .append("</ExtInf>");
        }
        xml.append("</ExtInfs>");
    }

    /**
     * 生成 XML 公共内容 `element`，负责可选值、字符转义和文本规范化。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param name 名称字符串值，具体格式由对应协议字段约束。
     * @param value 待规范化、拼接或编码的输入值。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String element(String name, String value) {
        return value == null
            ? ""
            : "<" + name + ">" + escape(value) + "</" + name + ">";
    }

    /**
     * 生成 `moneyElement` 金额节点或字段，固定使用两位小数并满足 XSD 数字格式。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * @param name 名称字符串值，具体格式由对应协议字段约束。
     * @param value 待规范化、拼接或编码的输入值。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String moneyElement(String name, BigDecimal value) {
        if (value == null) {
            return "";
        }
        return "<" + name + " Ccy=\"CNY\">"
            + value.setScale(2, BigDecimal.ROUND_HALF_UP).toPlainString()
            + "</" + name + ">";
    }

    /**
     * 按目标 XSD 结构生成票据状态代码节点或报文片段。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param billStatus 票据当前业务状态码。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String billStatusCode(String billStatus) {
        if ("已出票".equals(billStatus)) {
            return "CS01";
        }
        if ("已承兑".equals(billStatus)) {
            return "CS02";
        }
        if ("已收票".equals(billStatus)) {
            return "CS03";
        }
        if ("已到期".equals(billStatus) || "已拒付".equals(billStatus)) {
            return "CS04";
        }
        if ("已终止".equals(billStatus)
            || "已撤销".equals(billStatus)
            || "已作废".equals(billStatus)) {
            return "CS05";
        }
        if ("已结清".equals(billStatus) || "已结束".equals(billStatus)) {
            return "CS06";
        }
        return billStatus;
    }

    /**
     * 按目标 XSD 结构生成`circulationFlagCode`节点或报文片段。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param circulationFlag circulation状态标志。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String circulationFlagCode(String circulationFlag) {
        if ("待收票".equals(circulationFlag)) {
            return "TF0101";
        }
        if ("可流通".equals(circulationFlag)) {
            return "TF0301";
        }
        if ("处理中".equals(circulationFlag)) {
            return "TF0302";
        }
        if ("不可转让".equals(circulationFlag)) {
            return "TF0303";
        }
        if ("已质押".equals(circulationFlag)) {
            return "TF0304";
        }
        if ("待赎回".equals(circulationFlag)) {
            return "TF0305";
        }
        if ("托收在途".equals(circulationFlag)) {
            return "TF0401";
        }
        if ("追索中".equals(circulationFlag)) {
            return "TF0402";
        }
        if ("已结束".equals(circulationFlag)) {
            return "TF0501";
        }
        return circulationFlag;
    }

    /**
     * 生成 XML 公共内容 `defaultText`，负责可选值、字符转义和文本规范化。
     *
     * <p>实现要点：对输入做纯转换、比较或空值保护，不访问数据库，也不改变业务状态。
     *
     * @param value 待规范化、拼接或编码的输入值。
     * @param fallback 输入为空时使用的协议缺省值。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String defaultText(String value, String fallback) {
        return value == null || value.trim().isEmpty() ? fallback : value;
    }

    /**
     * 生成 XML 公共内容 `escape`，负责可选值、字符转义和文本规范化。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param value 待规范化、拼接或编码的输入值。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String escape(String value) {
        return value.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;");
    }
}
